package com.d0j.engine.vm;

import android.app.Activity;
import android.app.Application;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.ApplicationInfo;
import android.content.res.AssetManager;
import android.content.res.Resources;
import android.os.Process;
import android.view.ContextThemeWrapper;
import android.view.LayoutInflater;

import java.io.File;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Builds the installed game's Resources and Application inside the hosting
 * process. This is preparation only: the Activity swap happens in a later
 * step, and any failure is recorded instead of being reported as a live host.
 */
public final class VMGameHost {
    private static final Map<String, Prepared> PREPARED = new ConcurrentHashMap<String, Prepared>();

    // True only while the guest Application's packer bootstrap runs. During
    // that window the packer must see the game package; afterwards hosted
    // GMS calls must see the host package again or Android rejects them.
    private static volatile boolean bootstrapIdentity = false;

    private VMGameHost() { }

    public static final class Prepared {
        public final String packageName;
        public final String hostPackageName;
        public final Resources resources;
        public final Application application;
        public final Context context;
        public final ApplicationInfo info;
        public final ClassLoader loader;
        public final Map<String, Integer> activityThemes;
        public final String stages;

        private Prepared(String packageName, String hostPackageName, Resources resources,
                         Application application, Context context, ApplicationInfo info,
                         ClassLoader loader, Map<String, Integer> activityThemes, String stages) {
            this.packageName = packageName;
            this.hostPackageName = hostPackageName;
            this.resources = resources;
            this.application = application;
            this.context = context;
            this.info = info;
            this.loader = loader;
            this.activityThemes = activityThemes;
            this.stages = stages;
        }
    }

    /** Prepared game context, or null when no in-window host was built. */
    public static Prepared get(String packageName) {
        return packageName == null ? null : PREPARED.get(packageName);
    }

    public static Prepared prepare(Context host, VMRegisteredApp entry, String[] apkPaths, ClassLoader loader) {
        String packageName = entry == null ? "" : entry.packageName;
        StringBuilder stages = new StringBuilder("HOST_PREPARE_START");
        // Flush a marker before any guest class is touched: building the
        // Application runs the game's static initializers, which can abort
        // natively. A stage file written only at the end would lose that step.
        VMHosting.markStage(host, "HOST_PREPARE_START:" + packageName);
        try {
            // A standalone APK has no PackageManager record. Build the identity
            // from the archive entry instead of getApplicationInfo(pkg), which
            // throws NameNotFoundException for a non-installed game.
            ApplicationInfo info = buildApplicationInfo(host, entry);
            stages.append("|PACKAGE_INFO_FROM_ARCHIVE");

            // The Bangcle/PGL packer does not read our GameContext. It reflects
            // ActivityThread.mBoundApplication.info.mApplicationInfo directly
            // (LloQPY7/ldv373/oQLNW6.getAppInfo) and derives its APK/data paths
            // from the HOST record. That is the record it must see as the game,
            // so adopt the synthesized game identity in the framework objects
            // before any guest class static initializer runs.
            installProcessIdentity(host, info, stages);

            // The framework builds Resources from ALL installed APK paths
            // (base + splits) with exactly the IDs the game was compiled
            // against. A hand-built AssetManager only sees the paths we pass
            // and resolves layout IDs to the wrong type (NotFoundException).
            Resources resources = null;
            Context gameContext = null;
            try {
                gameContext = host.createPackageContext(packageName, Context.CONTEXT_IGNORE_SECURITY);
                resources = gameContext.getResources();
                stages.append("|RESOURCES_SOURCE:GAME_CONTEXT");
            } catch (Throwable e) {
                stages.append("|GAME_CONTEXT_FAIL:").append(describe(e));
            }
            if (resources == null) {
                resources = buildResources(host, apkPaths, stages);
                stages.append("|RESOURCES_SOURCE:ASSET_PATH");
            }
            // Definitive check: the game expects 0x7f0b0015 to be a layout.
            // If this reports anything else, the table is wrong.
            try {
                stages.append("|ID_7F0B0015:").append(resources.getResourceTypeName(0x7f0b0015));
            } catch (Throwable e) {
                stages.append("|ID_7F0B0015:MISSING:").append(describe(e));
            }

            GameContext context = new GameContext(
                    gameContext == null ? host : gameContext,
                    host.getPackageName(), packageName, info, loader, resources,
                    entry == null ? null : entry.dataDir);
            // Build a plain, game-aware Application before the guest class is
            // resolved. The packer's JNI_OnLoad runs from the guest
            // Application's superclass <clinit> and may ask
            // ActivityThread.currentApplication() for its identity. Without
            // this, it sees our host Application and fails before the real
            // guest Application object exists.
            bootstrapIdentity = true;
            Application application;
            try {
                installBootstrapApplication(context, stages);
                VMHosting.markStage(host, "HOST_BOOTSTRAP_APPLICATION_READY");
                installContextClassLoader(loader, stages);
                VMHosting.markStage(host, "HOST_APPLICATION_BUILD_START");
                application = buildApplication(host, info, loader, context, stages);
                VMHosting.markStage(host, "HOST_APPLICATION_BUILD_DONE");
            } finally {
                // Back to host identity before the hosted Activity and GMS
                // helper threads start running under our UID.
                bootstrapIdentity = false;
            }
            context.application = application;
            installInitialApplication(host, application, stages);
            Prepared prepared = new Prepared(packageName, host.getPackageName(), resources,
                    application, context, info, loader,
                    entry == null ? new java.util.concurrent.ConcurrentHashMap<String, Integer>()
                            : entry.activityThemes, stages + "|HOST_PREPARE_OK");
            PREPARED.put(packageName, prepared);
            VMHosting.markStage(host, prepared.stages);
            return prepared;
        } catch (Throwable e) {
            String stage = stages + "|HOST_PREPARE_FAIL:" + describe(e);
            VMHosting.markStage(host, stage);
            VMHosting.markError(host, "HOST_PREPARE_FAIL\n" + stack(e));
            return null;
        }
    }

    /** Identity the framework would have read from PackageManager. */
    private static ApplicationInfo buildApplicationInfo(Context host, VMRegisteredApp entry) {
        ApplicationInfo info = new ApplicationInfo();
        if (entry == null) return info;
        info.packageName = entry.packageName;
        info.sourceDir = entry.apkPath;
        info.publicSourceDir = entry.apkPath;
        if (!entry.splitApkPaths.isEmpty()) {
            info.splitSourceDirs = entry.splitApkPaths.toArray(new String[0]);
            info.splitPublicSourceDirs = info.splitSourceDirs;
        }
        info.nativeLibraryDir = entry.extractedLibDir;
        info.dataDir = entry.dataDir;
        info.className = entry.applicationClass;
        info.theme = entry.applicationTheme;
        info.uid = Process.myUid();
        info.enabled = true;
        info.flags |= 1 << 2; // ApplicationInfo.FLAG_HAS_CODE
        info.targetSdkVersion = entry.targetSdk;
        if (android.os.Build.VERSION.SDK_INT >= 24) info.minSdkVersion = entry.minSdk;
        info.processName = entry.packageName;
        try {
            info.nonLocalizedLabel = entry.label;
        } catch (Throwable ignored) { }
        return info;
    }

    /**
     * Make the framework's own process record point at the game. The packer
     * reflects these exact fields to find the APK it must unpack, and the
     * framework uses them for the hosted Activity's LoadedApk.
     */
    private static void installProcessIdentity(Context host, ApplicationInfo info,
                                               StringBuilder stages) {
        VMHosting.markStage(host, "HOST_IDENTITY_PATCH_START");
        try {
            Object thread = currentActivityThread();
            if (thread == null) {
                stages.append("|IDENTITY_NO_THREAD");
                VMHosting.markStage(host, "HOST_IDENTITY_PATCH_MISS:NO_THREAD");
                return;
            }
            Object bind = tryGetField(thread, "mBoundApplication");
            if (bind == null) {
                stages.append("|IDENTITY_NO_BIND");
                VMHosting.markStage(host, "HOST_IDENTITY_PATCH_MISS:NO_BIND");
                return;
            }
            boolean patched = trySetField(bind, "appInfo", info);
            Object loaded = tryGetField(bind, "info");
            if (loaded != null) {
                patched |= trySetField(loaded, "mApplicationInfo", info);
                patched |= trySetField(loaded, "mResDir", info.sourceDir);
            }
            stages.append(patched ? "|IDENTITY_PATCHED" : "|IDENTITY_PATCH_MISS");
            VMHosting.markStage(host, patched
                    ? "HOST_IDENTITY_PATCHED" : "HOST_IDENTITY_PATCH_MISS:FIELDS");
        } catch (Throwable e) {
            stages.append("|IDENTITY_FAIL:").append(describe(e));
            VMHosting.markStage(host, "HOST_IDENTITY_PATCH_FAIL:" + describe(e));
        }
    }

    /**
     * A real app launch has an Application before any other class runs. The
     * packer's native initializer can query it through ActivityThread, so give
     * it a game-aware placeholder until the real guest Application is built.
     */
    private static void installBootstrapApplication(GameContext context, StringBuilder stages) {
        try {
            Application bootstrap = new Application();
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            attach.setAccessible(true);
            attach.invoke(bootstrap, context);
            context.application = bootstrap;
            stages.append("|BOOTSTRAP_APPLICATION_READY");
        } catch (Throwable e) {
            stages.append("|BOOTSTRAP_APPLICATION_BLOCKED:").append(describe(e));
        }
    }

    private static void installInitialApplication(Context host, Application application,
                                                  StringBuilder stages) {
        try {
            Object thread = currentActivityThread();
            if (thread == null) return;
            trySetField(thread, "mInitialApplication", application);
            stages.append("|INITIAL_APPLICATION_SET");
            VMHosting.markStage(host, "HOST_INITIAL_APPLICATION_SET");
        } catch (Throwable e) {
            stages.append("|INITIAL_APPLICATION_FAIL:").append(describe(e));
        }
    }

    private static void installContextClassLoader(ClassLoader loader, StringBuilder stages) {
        try {
            Thread.currentThread().setContextClassLoader(loader);
            stages.append("|CONTEXT_CLASSLOADER_SET");
        } catch (Throwable e) {
            stages.append("|CONTEXT_CLASSLOADER_FAIL:").append(describe(e));
        }
    }

    private static Object currentActivityThread() {
        try {
            Class<?> threadClass = Class.forName("android.app.ActivityThread");
            Method current = threadClass.getDeclaredMethod("currentActivityThread");
            current.setAccessible(true);
            return current.invoke(null);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean trySetField(Object target, String name, Object value) {
        try {
            setField(target, name, value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static Object tryGetField(Object target, String name) {
        try {
            return getField(target, name);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * Installs the prepared game context on a substituted Activity before
     * Android calls its onCreate. Returns false when the swap cannot be done,
     * so the caller can abandon substitution instead of running the game with
     * our resources and causing a black screen or a lifecycle crash.
     */
    public static boolean apply(Activity activity, String packageName) {
        Prepared prepared = get(packageName);
        Context report = reportContext(activity);
        if (activity == null || prepared == null) {
            VMHosting.markStage(report, "ACTIVITY_SWAP_NO_PREPARED:" + packageName);
            return false;
        }
        try {
            VMHosting.markStage(report, "ACTIVITY_SWAP_START");
            // The Activity theme was already built from the GAME's resource
            // table by applyThemeBeforeAttach(). Never rebuild it from our own
            // resources: the guest AppCompatDelegate uses game attribute IDs.
            // Keep the Activity's real ContextImpl as the delegation target so
            // window/system services still work; only game-facing values change.
            Context gameBase = wrap(prepared, activity.getBaseContext());
            setField(activity, "mBase", gameBase);
            setField(activity, "mResources", prepared.resources);
            setField(activity, "mApplication", prepared.application);
            int themeId = resolveThemeId(prepared, activity);
            // Do not touch the Activity theme here. It was built pre-attach
            // from the game's resources; the game's AppCompatDelegate reads
            // its attribute IDs from that same table.
            VMHosting.markStage(report, "THEME_ACTIVITY_KEPT_GAME_BUILT:" + themeId);
            // ContextThemeWrapper caches an inflater built at attach() time
            // from our app context. Rebind it to a game-themed context so view
            // constructors resolve game drawables, not our app's resources.
            Context themedBase = themeId == 0 ? gameBase
                    : new ContextThemeWrapper(gameBase, themeId);
            // Do NOT overwrite GameContext.theme here. It would replace the
            // base context theme with a raw style that has no copied attributes.
            // The Activity keeps the theme built pre-attach; only inflation is
            // rebound to the game-themed context below.
            VMHosting.markStage(report, "THEME_GAMECONTEXT_BASE_KEPT:" + themeId);
            // LayoutInflater.from(activity) goes through mBase.getSystemService,
            // not the mInflater field. Give GameContext the themed context so
            // that path also resolves game drawables.
            if (gameBase instanceof GameContext) {
                ((GameContext) gameBase).setThemedContext(themedBase);
                VMHosting.markStage(report, "THEME_INFLATER_CONTEXT_BOUND");
            }
            try { installInflater(activity, themedBase); } catch (Throwable ignored) { }
            try { installPackageInfo(activity, prepared); } catch (Throwable ignored) { }
            installTheme(activity, prepared, report);
            VMHosting.markStage(report, "ACTIVITY_CONTEXT_SWAPPED");
            return true;
        } catch (Throwable e) {
            VMHosting.markStage(report, "ACTIVITY_SWAP_FAIL:" + describe(e));
            VMHosting.markError(report, "ACTIVITY_SWAP_FAIL\n" + stack(e));
            return false;
        }
    }

    private static Context wrap(Prepared prepared, Context base) {
        GameContext context = new GameContext(
                base == null ? prepared.context : base,
                prepared.hostPackageName, prepared.packageName, prepared.info,
                prepared.loader, prepared.resources, prepared.info.dataDir);
        context.application = prepared.application;
        return context;
    }

    /** Never rely on a game Activity's getApplicationContext() for our files. */
    private static Context reportContext(Activity activity) {
        VMCore core = VMCore.peek();
        if (core != null && core.context() != null) return core.context();
        return activity == null ? null : activity.getApplicationContext();
    }

    /**
     * Build the Activity theme from the GAME's resource table before attach().
     * The guest-first classloader loads the game's own AppCompatDelegate, whose
     * styleable attribute IDs exist only in the game's resources. A theme built
     * from our app's table always fails createSubDecor. Before attach there is
     * no base context and no Window, so supply a temporary game-aware base,
     * call setTheme(), then restore the base so attach() still succeeds.
     */
    public static void applyThemeBeforeAttach(Activity activity, String packageName,
                                              String target, Context report) {
        int theme = 0;
        try {
            Prepared prepared = get(packageName);
            if (prepared != null) theme = resolveThemeId(prepared, target);
        } catch (Throwable e) {
            VMHosting.markStage(report, "THEME_LOOKUP_FAIL:" + describe(e));
        }
        VMHosting.markStage(report, "THEME_ID:" + theme);
        if (activity == null || theme == 0) {
            VMHosting.markStage(report, "THEME_MISSING");
            return;
        }
        Object originalBase = null;
        try {
            originalBase = getField(activity, "mBase");
        } catch (Throwable ignored) { }
        boolean baseSet = false;
        boolean built = false;
        try {
            Prepared prepared = get(packageName);
            if (prepared != null) {
                setField(activity, "mBase", wrap(prepared, report));
                baseSet = true;
                VMHosting.markStage(report, "THEME_TEMP_BASE_SET");
            }
            try {
                activity.setTheme(theme);
                built = true;
            } catch (Throwable e) {
                String detail = describe(e);
                if (detail != null && detail.contains("Window")) {
                    // Activity.setTheme() calls Window.setTheme() after
                    // ContextThemeWrapper has already built the theme.
                    built = true;
                    VMHosting.markStage(report, "THEME_PREATTACH_WINDOW_NOTE");
                } else {
                    VMHosting.markStage(report, "THEME_PREATTACH_FAIL:" + detail);
                }
            }
            if (built && baseSet) VMHosting.markStage(report, "THEME_PREATTACH_SET:" + theme);
        } catch (Throwable e) {
            VMHosting.markStage(report, "THEME_PREATTACH_FAIL:" + describe(e));
        } finally {
            try { setField(activity, "mBase", originalBase); } catch (Throwable ignored) { }
        }
    }

    private static int resolveThemeId(Prepared prepared, Activity activity) {
        Intent intent = activity == null ? null : activity.getIntent();
        String target = intent == null ? null : intent.getStringExtra("vmActivity");
        return resolveThemeId(prepared, target);
    }

    private static int resolveThemeId(Prepared prepared, String target) {
        int theme = 0;
        try {
            if (target != null && !target.trim().isEmpty()) {
                Integer mapped = prepared.activityThemes.get(target);
                if (mapped != null) theme = mapped.intValue();
            }
            if (theme == 0 && prepared.info != null) theme = prepared.info.theme;
        } catch (Throwable ignored) { }
        return theme;
    }

    /** Theme work is completed before attach(); nothing is left to do here. */
    private static void installTheme(Activity activity, Prepared prepared, Context report) {
        VMHosting.markStage(report, "THEME_PREATTACH_ONLY");
    }

    private static void installInflater(Activity activity, Context gameBase) throws Exception {
        Object cached = activity.getSystemService(Context.LAYOUT_INFLATER_SERVICE);
        LayoutInflater gameInflater = (cached instanceof LayoutInflater)
                ? ((LayoutInflater) cached).cloneInContext(gameBase)
                : LayoutInflater.from(gameBase);
        setField(activity, "mInflater", gameInflater);
    }

    private static void installPackageInfo(Activity activity, Prepared prepared) throws Exception {
        Class<?> threadClass = Class.forName("android.app.ActivityThread");
        Method current = threadClass.getDeclaredMethod("currentActivityThread");
        current.setAccessible(true);
        Object thread = current.invoke(null);
        Class<?> compatClass = Class.forName("android.content.res.CompatibilityInfo");
        Field defaultCompat = compatClass.getDeclaredField("DEFAULT_COMPATIBILITY_INFO");
        defaultCompat.setAccessible(true);
        Method getInfo = threadClass.getDeclaredMethod(
                "getPackageInfoNoCheck", ApplicationInfo.class, compatClass);
        getInfo.setAccessible(true);
        Object loaded = getInfo.invoke(thread, prepared.context.getApplicationInfo(), defaultCompat.get(null));
        setField(activity, "mPackageInfo", loaded);
    }

    private static Object getField(Object target, String name) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                return field.get(target);
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static void setField(Object target, String name, Object value) throws Exception {
        Class<?> type = target.getClass();
        while (type != null) {
            try {
                Field field = type.getDeclaredField(name);
                field.setAccessible(true);
                field.set(target, value);
                return;
            } catch (NoSuchFieldException e) {
                type = type.getSuperclass();
            }
        }
        throw new NoSuchFieldException(name);
    }

    private static String stack(Throwable error) {
        StringWriter writer = new StringWriter();
        PrintWriter out = new PrintWriter(writer);
        error.printStackTrace(out);
        out.flush();
        return writer.toString();
    }

    private static Resources buildResources(Context host, String[] apkPaths, StringBuilder stages) throws Exception {
        AssetManager assets = AssetManager.class.newInstance();
        Method add = AssetManager.class.getDeclaredMethod("addAssetPath", String.class);
        add.setAccessible(true);
        int added = 0;
        if (apkPaths != null) {
            for (String path : apkPaths) {
                if (path == null || path.trim().isEmpty()) continue;
                add.invoke(assets, path);
                added++;
            }
        }
        if (added == 0) throw new IllegalStateException("NO_APK_ASSET_PATH");
        Resources base = host.getResources();
        stages.append("|RESOURCES_OK:").append(added);
        return new Resources(assets, base.getDisplayMetrics(), base.getConfiguration());
    }

    private static Application buildApplication(Context host, ApplicationInfo info, ClassLoader loader,
                                                GameContext context, StringBuilder stages) throws Exception {
        String className = info.className;
        if (className == null || className.trim().isEmpty()) {
            stages.append("|APPLICATION_DEFAULT");
            return new Application();
        }
        // The guest Application's superclass is patched by the packer to load
        // librocket.so/libloader.so in <clinit>. Nothing in a Java catch can
        // see a native abort there, so every transition gets its own marker.
        VMHosting.markStage(host, "APPLICATION_CLASS_LOAD_START:" + className);
        Class<?> type;
        try {
            type = Class.forName(className, true, loader);
        } catch (Throwable e) {
            VMHosting.markStage(host, "APPLICATION_CLASS_LOAD_FAIL:" + describe(e));
            throw e;
        }
        VMHosting.markStage(host, "APPLICATION_CLASS_LOADED:" + className);
        stages.append("|APPLICATION_CLASS_LOADED");

        Constructor<?> constructor = type.getDeclaredConstructor();
        constructor.setAccessible(true);
        VMHosting.markStage(host, "APPLICATION_CONSTRUCTOR_START");
        Application application = (Application) constructor.newInstance();
        VMHosting.markStage(host, "APPLICATION_CONSTRUCTOR_DONE");
        stages.append("|APPLICATION_CONSTRUCTED");
        context.application = application;
        try {
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            attach.setAccessible(true);
            VMHosting.markStage(host, "APPLICATION_ATTACH_START");
            attach.invoke(application, context);
            VMHosting.markStage(host, "APPLICATION_ATTACHED");
            stages.append("|APPLICATION_ATTACHED");
        } catch (Throwable e) {
            // The Application object still exists; a later step can retry the
            // attach with a full Activity context instead of a wrapper.
            stages.append("|APPLICATION_ATTACH_BLOCKED:").append(describe(e));
            VMHosting.markStage(host, "APPLICATION_ATTACH_BLOCKED:" + describe(e));
        }
        // A real app launch calls onCreate() on the Application before the
        // Activity. Games often complete their own resource setup here.
        try {
            Method onCreate = Application.class.getDeclaredMethod("onCreate");
            onCreate.setAccessible(true);
            VMHosting.markStage(host, "APPLICATION_ONCREATE_START");
            onCreate.invoke(application);
            VMHosting.markStage(host, "APPLICATION_ONCREATE_OK");
            stages.append("|APPLICATION_ONCREATE_OK");
        } catch (Throwable e) {
            stages.append("|APPLICATION_ONCREATE_FAIL:").append(describe(e));
            VMHosting.markStage(host, "APPLICATION_ONCREATE_FAIL:" + describe(e));
        }
        return application;
    }

    private static String describe(Throwable e) {
        String message = String.valueOf(e.getMessage());
        return e.getClass().getSimpleName() + (message.isEmpty() ? "" : ":" + message);
    }

    /** Minimal game-aware context. Our own PM is read-only and stays untouched. */
    private static final class GameContext extends ContextWrapper {
        private final String hostPackageName;
        private final String gamePackageName;
        private final ApplicationInfo info;
        private final ClassLoader loader;
        private final Resources resources;
        private final File dataDir;
        private Application application;
        private Resources.Theme theme;
        private Context themedContext;

        void setThemedContext(Context context) { this.themedContext = context; }

        GameContext(Context base, String hostPackageName, String gamePackageName,
                    ApplicationInfo info, ClassLoader loader, Resources resources, String dataDir) {
            super(base);
            // Binder sees our UID, so every system/GMS package query must use
            // our package name. Game resources and classes stay untouched;
            // getApplicationInfo() still reports the game identity because the
            // framework reads it directly, not through Binder.
            this.hostPackageName = hostPackageName;
            this.gamePackageName = gamePackageName == null ? "" : gamePackageName;
            this.info = info;
            this.loader = loader;
            this.resources = resources;
            this.dataDir = dataDir == null || dataDir.trim().isEmpty() ? null : new File(dataDir);
        }

        /** Game identity for callers inside the guest (never for Binder). */
        public String gamePackageName() { return gamePackageName; }

        /** Host identity, for files/logs and binder-owned services. */
        public String hostPackageName() { return hostPackageName; }

        @Override public Resources getResources() { return resources; }
        @Override public Resources.Theme getTheme() {
            return theme == null ? super.getTheme() : theme;
        }
        @Override public AssetManager getAssets() { return resources.getAssets(); }
        // Guest code must see the game while its packer bootstraps; after
        // that, direct getPackageName() callers (notably GMS shortcut helpers)
        // must see the host package or Android rejects the UID mismatch.
        // Binder calls always use host identity through getOpPackageName().
        @Override public String getPackageName() {
            if (bootstrapIdentity && !gamePackageName.isEmpty()) return gamePackageName;
            return hostPackageName;
        }
        @Override public String getOpPackageName() { return hostPackageName; }
        @Override public String getPackageCodePath() {
            return info.sourceDir == null ? super.getPackageCodePath() : info.sourceDir;
        }
        @Override public String getPackageResourcePath() {
            String path = info.publicSourceDir == null ? info.sourceDir : info.publicSourceDir;
            return path == null ? super.getPackageResourcePath() : path;
        }
        @Override public ApplicationInfo getApplicationInfo() { return info; }
        @Override public ClassLoader getClassLoader() { return loader; }
        @Override public Context getApplicationContext() { return application == null ? this : application; }
        @Override public Context createPackageContext(String name, int flags)
                throws android.content.pm.PackageManager.NameNotFoundException {
            if (gamePackageName.equals(name)) return this;
            return super.createPackageContext(name, flags);
        }

        @Override public File getDataDir() {
            return dataDir == null ? super.getDataDir() : dataDir;
        }

        @Override public File getFilesDir() {
            if (dataDir == null) return super.getFilesDir();
            File dir = new File(dataDir, "files");
            if (!dir.isDirectory()) dir.mkdirs();
            return dir;
        }

        @Override public File getCacheDir() {
            if (dataDir == null) return super.getCacheDir();
            File dir = new File(dataDir, "cache");
            if (!dir.isDirectory()) dir.mkdirs();
            return dir;
        }

        /** Bind inflation to this context so IDs resolve against the game table. */
        @Override public Object getSystemService(String name) {
            Object service = super.getSystemService(name);
            if (Context.LAYOUT_INFLATER_SERVICE.equals(name) && service instanceof LayoutInflater) {
                Context target = themedContext == null ? this : themedContext;
                return ((LayoutInflater) service).cloneInContext(target);
            }
            return service;
        }
    }
}
