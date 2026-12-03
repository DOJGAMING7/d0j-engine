# Build 1 — in-window VM host

Target: `/sdcard/Download/8bp_test.apk`
`com.miniclip.eightballpool` 56.36.1 (4097), arm64-v8a, Android 17, non-rooted.

## v2.7.0: Home is the launcher

The Home hero button **OPEN 8 BALL POOL** now runs the host directly:
`vmList()` → if missing, system picker + `vmInstall()` → `vmAttach()` →
`vmLaunch(pkg, '')`. First use imports the APK once; later presses go straight into
`:pN`. The mod menu's **LAUNCH 8BP** uses the same path. `native.launchGame()` is
still not called anywhere, so there is no external fallback. The local simulator
remains behind **START TRAINER · LOCAL PREVIEW · SIMULATED**. Settings → VM keeps the
manual buttons and diagnostics.

## Rule

The game runs inside our own `:pN` process. Nothing is redirected to the
installed game, and no APK is patched. A host failure is a visible error with a
stage code, never a silent external launch.

## What changed in this build

### 1. The host no longer requires the game to be installed

`VMGameHost.prepare()` used `getPackageManager().getApplicationInfo(packageName)`,
which throws `NameNotFoundException` for a standalone APK. Identity now comes
from the archive `PackageInfo` parsed by `VMCore.install()`:

- `VMRegisteredApp` carries `applicationClass`, `applicationTheme`, `targetSdk`,
  `minSdk`, `dataDir`, `extractedLibDir` and `activityThemes`.
- `VMGameHost.buildApplicationInfo()` builds `ApplicationInfo` with
  `sourceDir`, `splitSourceDirs`, `nativeLibraryDir`, `dataDir`, theme and SDKs.
- `resolveThemeId()` reads the theme from the archive map instead of
  `getActivityInfo()`.

### 2. Native libraries are preloaded honestly

`VMNativeLibs.preload()` reads the first four bytes of every extracted `.so`:

- ELF (`7f 45 4c 46`) → `System.load()` in order: `libloader.so`, `libc++_shared.so`,
  then the rest.
- Anything else → `SKIP_NON_ELF:<name>` in the stage log, never handed to the
  dynamic linker.

The 8BP payload (`libgame-BPM-GooglePlay-Gold-Release-Module-4097.so`,
`libpglarmor.so`, `libbuffer_pgl.so`, `libgpdeku.so`) is not ELF at rest. Only
`libloader.so` is expected to load; it owns decryption of the rest.

### 3. Retry is no longer poisoned

- `VMCore.launch()` clears the sticky disabled file on an explicit launch and
  records `HOSTING_RETRY_AFTER_DISABLED:<previous>`.
- `VMCore.prepare()` now returns false when `VMGameHost.prepare()` fails, so the
  proxy does not start a substitution with no prepared context.
- `VMProxyActivity` shows the failure reason and stage with a **Retry
  in-window** button instead of finishing into the game.

### 4. Logs

- Client crash: `D0JApp` → `last_crash.txt` (+ prefs) → Settings **Diagnostics**.
- VM host: `VMHosting` stage/error files → `vmHostingStage()` → Settings.
- Settings now renders the stage log line by line and has
  **COPY CLIENT + VM LOG**.
- External open: `sessionWatch` returns `HOSTED_EXTERNALLY` when the game
  package is on top while our hosted activity is not resumed. The watchdog
  stops the session with that reason. The client cannot force-stop another app
  without root; it stops its own session and logs the evidence.
- Auto-kill: `VMAutoKill` kills our own `:pN` by `/proc` cmdline + signal 9
  (same UID). `AttachedInstrumentation.stop()` uses it and records
  `AUTO_KILL:<process>:<pid>`.

## Stage codes to look for

| Stage | Meaning |
|---|---|
| `PACKAGE_INFO_FROM_ARCHIVE` | identity built without PackageManager |
| `RESOURCES_SOURCE:GAME_CONTEXT` | installed package resources used |
| `RESOURCES_SOURCE:ASSET_PATH` | archive `addAssetPath` path used |
| `ID_7F0B0015:<type>` | resource-table sanity check |
| `LIBS_PRELOADED:n/m` | ELF libraries loaded |
| `SKIP_NON_ELF:<name>` | packed/encrypted payload skipped |
| `LOAD_FAIL:<name>:<error>` | linker refused a real ELF |
| `APPLICATION_ATTACHED` | guest Application attached |
| `APPLICATION_ONCREATE_OK` | guest Application.onCreate ran |
| `CLASSLOADER_GUEST_FIRST` | guest-first loader ready |
| `PROXY_SUBSTITUTION_STARTED` | second proxy started |
| `SUBSTITUTE_ATTEMPT:<activity>` | game Activity instantiated |
| `GAME_ONCREATE_OK` | game Activity.onCreate returned |
| `HOST_PREPARE_FAIL:<error>` | preparation wall |
| `ACTIVITY_SWAP_FAIL:<error>` | context swap wall |
| `HOSTED_EXTERNALLY:<pkg>` | game detected outside the VM |

## How to test

1. Install the APK.
2. Settings → VM → **Pick + Install APK**, choose `8bp_test.apk`.
3. Check **Registered** = 1, auto activity =
   `com.miniclip.eightballpool.EightBallPoolActivity`.
4. **Launch 8BP in VM**.
5. If it fails, open **Diagnostics** and copy the client + VM log. The first
   `*_FAIL` stage is the wall.

Expected first wall on a packed Play-signed game: `LOAD_FAIL:libloader.so` or
`SUBSTITUTE_ATTEMPT` followed by `CLASS_MISSING`/`newActivity` — those identify
linker namespace or packer identity, not an APK problem.

## Not in this build yet

- Step 4 self-patching: needs measured module offsets for 56.36.1 and an
  in-process patch path. The APK stays untouched; patching happens after the
  packer decrypts in memory.
- Step 5 brain URL: has no caller yet in the client; it lands with the bridge
  contract, not as a dead settings field.
