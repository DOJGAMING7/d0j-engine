// Step 2b: the original hosting exception must be preserved and the framework
// lifecycle flag satisfied, then the prepared game context must be installed
// on the substituted Activity before its onCreate runs.

import { test } from 'node:test'
import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import { resolve } from 'node:path'

const root = resolve(import.meta.dirname, '..')
const read = relative => readFileSync(resolve(root, relative), 'utf8')
const vmDir = 'android/app/src/main/java/com/d0j/engine/vm/'

test('caught hosting failures keep the framework mCalled flag consistent', () => {
  const hook = read(vmDir + 'HookInstrumentation.java')
  assert.match(hook, /private static void markCalled\(Activity activity\)/)
  assert.match(hook, /getDeclaredField\("mCalled"\)/)
  assert.match(hook, /field\.setBoolean\(activity, true\)/)
  assert.match(hook, /callActivityOnCreate[\s\S]*markCalled\(activity\)/)
  assert.match(hook, /hostedLifecycleFailed[\s\S]*markCalled\(activity\)/)
  assert.ok(hook.includes('SuperNotCalledException'), 'documents the framework check we satisfy')
})

test('the original exception is saved, not just logged', () => {
  const hook = read(vmDir + 'HookInstrumentation.java')
  assert.match(hook, /private static void saveHostingError\(Context context, String stage, Throwable error\)/)
  assert.match(hook, /saveHostingError\(context, "callActivityOnCreate", e\)/)
  assert.match(hook, /saveHostingError\(context, stage, e\)/)
  assert.match(hook, /hostedLifecycleFailed\(activity, e, "onDestroy"\)/)
  assert.match(hook, /saveHostingError\(core\.context\(\), "newActivity", e\)/)

  const hosting = read(vmDir + 'VMHosting.java')
  assert.match(hosting, /ERROR_FILE = "vm_hosting_error\.txt"/)
  assert.match(hosting, /markError\(Context context, String error\)/)
  assert.match(hosting, /static String error\(Context context\)/)

  const provider = read(vmDir + 'SystemCallProvider.java')
  assert.ok(provider.includes('VMHosting.error(getContext())'))

  const settings = read('src/screens/Settings.jsx')
  assert.ok(settings.includes('hosting?.error'))
})

test('diagnostics keep every failure and use our own app context', () => {
  const hosting = read(vmDir + 'VMHosting.java')
  assert.match(hosting, /NEXT FAILURE/)
  assert.match(hosting, /System\.currentTimeMillis\(\)/)

  const host = read(vmDir + 'VMGameHost.java')
  assert.match(host, /private static Context reportContext\(Activity activity\)/)
  assert.match(host, /VMCore\.peek\(\)/)
  assert.match(host, /VMHosting\.markStage\(report, "ACTIVITY_SWAP_START"\)/)

  const hook = read(vmDir + 'HookInstrumentation.java')
  assert.match(hook, /SUBSTITUTE_ATTEMPT/)
  assert.match(hook, /if \(!"onDestroy"\.equals\(stage\)\)/)
})

test('game Resources come from the installed app, not a hand-built table', () => {
  const host = read(vmDir + 'VMGameHost.java')
  assert.match(host, /createPackageContext\(packageName, Context\.CONTEXT_IGNORE_SECURITY\)/)
  assert.match(host, /resources = gameContext\.getResources\(\)/)
  assert.match(host, /RESOURCES_SOURCE:GAME_CONTEXT/)
  assert.match(host, /RESOURCES_SOURCE:ASSET_PATH/)
  assert.match(host, /GAME_CONTEXT_FAIL/)
  assert.match(host, /new GameContext\(\s*gameContext == null \? host : gameContext/)
})

test('stage markers are appended and the resource table is verified', () => {
  const hosting = read(vmDir + 'VMHosting.java')
  assert.match(hosting, /HOSTING_RESET"\.equals\(previous\)/)
  assert.match(hosting, /previous \+ "\|" \+ value/)

  const host = read(vmDir + 'VMGameHost.java')
  assert.match(host, /ID_7F0B0015/)
  assert.match(host, /getResourceTypeName\(0x7f0b0015\)/)
})

test('the cached Activity inflater is rebound to the game context', () => {
  const host = read(vmDir + 'VMGameHost.java')
  assert.match(host, /getSystemService\(String name\)[\s\S]*LAYOUT_INFLATER_SERVICE/)
  assert.match(host, /cloneInContext\(target\)/)
  assert.match(host, /void setThemedContext\(Context context\)/)
  assert.match(host, /private static void installInflater\(Activity activity, Context gameBase\)/)
  assert.match(host, /setField\(activity, "mInflater", gameInflater\)/)
  assert.match(host, /installInflater\(activity, themedBase\)/)
  assert.match(host, /THEME_INFLATER_CONTEXT_BOUND/)
})

test('a stale host panel is removed when hosting fails', () => {
  const proxy = read(vmDir + 'VMProxyActivity.java')
  assert.match(proxy, /CopyOnWriteArrayList/)
  assert.match(proxy, /public static void finishAll\(\)/)
  assert.match(proxy, /LIVE\.add\(new WeakReference<VMProxyActivity>\(this\)\)/)

  const hook = read(vmDir + 'HookInstrumentation.java')
  assert.match(hook, /VMProxyActivity\.finishAll\(\)/)
})

test('status never claims a confirmed in-window host before proof', () => {
  const app = read('src/App.jsx')
  assert.ok(app.includes('In-window hosting unavailable ·'))
  assert.ok(!app.includes('in-window controls active'))
})

test('prepared game context is installed on the Activity before onCreate', () => {
  const hook = read(vmDir + 'HookInstrumentation.java')
  assert.match(hook, /callActivityOnCreate[\s\S]*VMGameHost\.apply\(activity, pkg\)/)
  assert.match(hook, /attachBaseContext\(\) would throw/)
  const newActivityBody = hook.slice(hook.indexOf('Activity newActivity('), hook.indexOf('void callActivityOnCreate('))
  assert.ok(!newActivityBody.includes('VMGameHost.apply('), 'context swap must not happen in newActivity()')

  const host = read(vmDir + 'VMGameHost.java')
  assert.match(host, /Context gameBase = wrap\(prepared, activity\.getBaseContext\(\)\)/)
  assert.match(host, /public static boolean apply\(Activity activity, String packageName\)/)
  assert.match(host, /setField\(activity, "mBase", gameBase\)/)
  assert.match(host, /setField\(activity, "mResources", prepared\.resources\)/)
  assert.match(host, /setField\(activity, "mApplication", prepared\.application\)/)
  assert.match(host, /installPackageInfo\(activity, prepared\)/)
  assert.match(host, /ACTIVITY_CONTEXT_SWAPPED/)
})

test('the floating HUD belongs to the game window, not the dark proxy panel', () => {
  const proxy = read(vmDir + 'VMProxyActivity.java')
  const hook = read(vmDir + 'HookInstrumentation.java')

  assert.ok(!proxy.includes('D0JGameHud.attach(this, pkg)'), 'proxy never owns the menu')
  assert.match(proxy, /PROXY_SUBSTITUTION_REQUESTED/)
  assert.match(proxy, /PROXY_SUBSTITUTION_STARTED/)
  assert.match(hook, /if \(gameHost && intent\.getStringExtra\("vmPackage"\) != null\)/)
  assert.match(hook, /D0JGameHud\.attach\(activity, intent\.getStringExtra\("vmPackage"\)\)/)
  assert.match(hook, /GAME_HUD_ATTACHED/)
  assert.match(hook, /VMProxyActivity\.finishAll\(\)/)
  assert.match(hook, /PROXY_PANEL_CLEARED/)
})

test('post-create lifecycle and background crashes are staged before the next failure', () => {
  const hook = read(vmDir + 'HookInstrumentation.java')
  const hosting = read(vmDir + 'VMHosting.java')

  assert.match(hook, /GAME_ONCREATE_OK/)
  assert.match(hook, /GAME_LIFECYCLE_OK:onPostCreate/)
  assert.match(hook, /GAME_LIFECYCLE_OK:onResume/)
  assert.match(hook, /GAME_LIFECYCLE_FAIL:/)
  assert.match(hook, /public static boolean recordUncaught\(Context context, Thread thread, Throwable error\)/)
  assert.match(hook, /UNCAUGHT:/)
  assert.match(hosting, /installCrashRecorder\(Context context\)/)
  assert.match(hosting, /Thread\.setDefaultUncaughtExceptionHandler/)
  assert.match(hosting, /fatal = HookInstrumentation\.recordUncaught\(app, thread, error\)/)
  assert.match(hosting, /if \(!fatal\) return/)
  assert.match(hosting, /previous\.uncaughtException\(thread, error\)/)
})

test('the GMS shortcut identity mismatch is non-fatal and keeps hosting alive', () => {
  const hook = read(vmDir + 'HookInstrumentation.java')
  const body = hook.slice(hook.indexOf('isShortcutIdentityMismatch'), hook.indexOf('/** Persist once'))

  assert.match(body, /initialize-shortcuts/)
  assert.match(body, /SecurityException/)
  assert.match(body, /Calling package name mismatch/)
  assert.match(body, /NONFATAL_SHORTCUT_SKIPPED/)
  assert.match(body, /return false/)
  assert.match(body, /saveHostingError\(report, "nonfatal:shortcut-identity", error\)/)
  const nonFatalBranch = body.slice(body.indexOf('if (isShortcutIdentityMismatch'), body.indexOf('return false'))
  assert.ok(!nonFatalBranch.includes('hostingFailed('), 'must not disable hosting for this helper thread')
})

test('host context reports our package identity so GMS stops mismatching', () => {
  const host = read(vmDir + 'VMGameHost.java')
  assert.match(host, /public final String hostPackageName/)
  assert.match(host, /host\.getPackageName\(\), packageName, info, loader, resources,/)
  assert.match(host, /prepared\.hostPackageName, prepared\.packageName, prepared\.info/)
  assert.match(host, /@Override public String getPackageName\(\) \{[\s\S]*?return hostPackageName;[\s\S]*?\}/)
  assert.match(host, /bootstrapIdentity && !gamePackageName\.isEmpty\(\)/)
  assert.match(host, /@Override public ApplicationInfo getApplicationInfo\(\) \{ return info; \}/)
  assert.match(host, /@Override public Resources getResources\(\) \{ return resources; \}/)
  assert.match(host, /@Override public ClassLoader getClassLoader\(\) \{ return loader; \}/)
})
