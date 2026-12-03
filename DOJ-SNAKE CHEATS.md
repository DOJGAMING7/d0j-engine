# DOJ SNAKE CHEATS — Project Bible & Handoff

**Canonical location:** repo root of `DOJGAMING7/d0j-engine`
**Last updated:** 2026-12-03 (Home one-tap VM launch, v2.7.0 / 35)
**Build 1 status:** code complete for steps 1–3, **not verified in-game yet** (no device attached to the bench).
**If the chat glitched:** read this file top to bottom, then continue from **§15 Next actions**. Do not re-search the repo before reading §8 and §16.

---

## 0. TL;DR for a human in a hurry

- The app is `com.d0j.engine`, version **2.7.0 (35)**.
- The game target is `com.miniclip.eightballpool` **56.36.1 (4097)**, APK at `/sdcard/Download/8bp_test.apk`.
- The game is **not installed** on the phone. Only Carrom Disc Pool 19.7.0 is.
- The client must host 8BP **inside its own process** (`:p0`…`:p3`), never launch it externally.
- The old host path failed because it asked PackageManager for an app that was not installed, then fell back to an external launch.
- That path is removed. The host now builds identity from the APK archive, preloads only real ELF libraries, logs every stage, and shows a failure instead of redirecting.
- **Home is the launcher now:** the main button **OPEN 8 BALL POOL** imports `8bp_test.apk` once, then hosts it in `:pN`. Settings is diagnostics, not the normal flow.
- Install `/sdcard/Download/d0j-home-vm.apk`, open it, press **OPEN 8 BALL POOL**, then copy the log if it stops.
- Steps 4 (runtime self-patch) and 5 (brain URL) are **not started**.

---

## 1. What this project is (beginner explanation)

This is a personal Android cheat client for **8 Ball Pool**. It is not a modded copy of the game. The client is a separate app (`com.d0j.engine`) that:

1. Reads the game APK from storage.
2. Loads the game's code and resources **inside the client's own process**.
3. Reads game memory and draws an in-window menu/lines from there.
4. Will later patch the game **in memory only**, after the packer decrypts it.

The reason for hosting inside our process: on a non-rooted phone, one app cannot read another app's memory. `/proc/<pid>/mem` belongs to the game's UID. If the game runs inside our process, its memory is **our** memory, and `/proc/self/mem` is readable without root. That is the whole architectural trick.

The app also contains a local trainer/simulator (`com.d0j.engine.trainer`) used for UI testing. It is separate from the real 8BP host.

---

## 2. The target (measured facts, not guesses)

| Fact | Value |
|---|---|
| APK | `/sdcard/Download/8bp_test.apk` |
| Package | `com.miniclip.eightballpool` |
| Version | **56.36.1** |
| Version code | **4097** |
| ABI | `arm64-v8a` |
| minSdk | 23 |
| targetSdk | 36 |
| `debuggable` | `false` |
| `extractNativeLibs` | `true` |
| Launcher activity | `com.miniclip.eightballpool.EightBallPoolActivity` |
| Dex files | 19 |
| `global-metadata.dat` | **absent** |

Native libraries inside the APK:

| Library | State |
|---|---|
| `libgame-BPM-GooglePlay-Gold-Release-Module-4097.so` (~81.7 MB) | **NOT ELF** — starts `52 49 eb 30…` (packer magic) |
| `libpglarmor.so` | **NOT ELF** |
| `libbuffer_pgl.so` | **NOT ELF** |
| `libgpdeku.so` | **NOT ELF** |
| `libloader.so` | valid ELF — the unpacker |
| `libnms.so` | valid ELF |
| `libc++_shared.so` | valid ELF |

`libloader.so` strings include `android_dlopen_ext`, `JNI_OnLoad`, `getpid`/`getppid`,
`Failed to get installer package name`, `Failed to get initiating package name`,
certificate/signature checks and `anti_gg_packages_list`. It checks who is hosting it.

There is also an obfuscated asset tree:
`assets/a0rjgdfbjd8fhfglkew6/5c07dd1f00d24eb8/` plus a 625-byte blob
`k8f2m9n4p7q1r3s6t8u0v2w5x9y1z4`.

**Old APK:** `/sdcard/Download/8BP.apk` = 56.34.0 (4064). It is not the target. The old bindings file `8bp-56.34.0.json` is kept for history and is not used by the 56.36.1 build.

---

## 3. The device

| Fact | Value |
|---|---|
| Model | `moto g57 power` |
| Android | 17 |
| CPU | arm64 |
| Root | **none** |
| Installed Miniclip app | Carrom Disc Pool 19.7.0 (`com.miniclip.carrom`) |
| 8BP installed? | **No** |
| ADB from bench | **No device listed** (`adb devices` empty) |

Because 8BP is not installed, the host must work from an **APK file**, not from an installed package. This is the single most important fact in the project.

---

## 4. The core problem in plain words

The original host did this:

```java
ApplicationInfo info = host.getPackageManager().getApplicationInfo(packageName, 0);
```

For an APK that is not installed, this throws `NameNotFoundException`. The catch wrote
`HOST_PREPARE_FAIL`, the host returned false, and the client fell back to
`launchGame()` — which starts the **installed** game. That is why the game "opened externally".

The second problem: `VMHosting.markDisabled()` wrote a sticky file
(`vm_hosting_disabled.txt`). After one failure, every later attempt returned false
until the user found the reset button. Retry was poisoned.

The third problem: the game is packed and Play-signed. `libgame-…so` is encrypted at rest.
Handing encrypted bytes to the Android linker fails. The unpacker (`libloader.so`) must
load first and decrypt in memory. File-patching the APK breaks the packer's own decrypt
path, which is why the earlier 40 patched builds died.

---

## 5. The architecture we chose and why

**Rootless, in-process hosting.**

- The game Activity is created inside our app's `:pN` process via a framework
  `Instrumentation` hook (`HookInstrumentation`), not via a separate installed package.
- The game's classes come from a **guest-first** `DexClassLoader`
  (`VMGuestClassLoader`) so the game uses its own `R` IDs and AppCompat, not ours.
- The game's `Resources` are built from the APK paths (`AssetManager.addAssetPath`) or
  from an installed package context if available.
- The game's `ApplicationInfo` is built from the APK archive (`PackageManager.getPackageArchiveInfo`),
  never from `getApplicationInfo(pkg)`.
- Native libraries are extracted from the APK and only **real ELF** files are preloaded.
  Encrypted payloads are skipped and logged, waiting for `libloader.so` to decrypt them.
- The APK on disk is **never modified**. Any future patch happens in-process after decryption.
- A failure is a visible stage/error in Settings, never an external launch.

Why not patch the APK: packed `.so` files are encrypted; editing them invalidates the
packer's integrity/decrypt path. Runtime patching is the only route.

Why not install 8BP normally and read it externally: separate UID, no `/proc/<pid>/mem`
access without root. Hosting in-process is what makes the memory reader possible.

---

## 6. Repo, branches, builds (beginner explanation)

**GitHub repo:** `https://github.com/DOJGAMING7/d0j-engine` (public, default branch `main`).
A repo is the project's versioned source folder in the cloud. Every `git commit` is a saved
snapshot; every `git push` uploads it.

**Working branch for Build 1:** `build1/vm-host`.
A branch is a parallel copy of the code. We do not push to `main`, so the release line is
not touched until the build is proven.

**Commits for this build:**

| Commit | What |
|---|---|
| `75f5a5c` | build1: in-window VM host without PackageManager identity |
| `aa343d8` | build1: auto-attach framework hook on explicit VM launch |

**CI:** `.github/workflows/build-apk.yml`
On a manual run it installs Node/Java, runs `npm test`, builds the web UI, runs
`npx cap sync android`, builds `assembleDebug`, uploads the artifact, and attaches it to a
pre-release. It does **not** need a local Android SDK.

**CI run for `aa343d8`:** `47106760483` → success.
**Release tag:** `v2.1.0-62` (the `2.1.0-<run>` tag is legacy workflow naming; the app's real
version is **2.6.0 (34)**).

**APK files on the phone:**

| Path | Source | SHA-256 |
|---|---|---|
| `/sdcard/Download/d0j-home-vm.apk` | CI artifact, commit `95cc833`, **v2.7.0 (35)**, Home one-tap launch | `f527addb7a1b2eaf18ec0bcfadd46e9d65a7925340adeee19a7d681c0ba22757` |
| `/sdcard/Download/d0j-build1-ci.apk` | CI artifact, commit `aa343d8`, v2.6.0 (34), settings-only launch | `e706ba629cb60c9d68f4c6eca312168279a21d8e057aa95badc9d8f36a4afb88` |
| `/sdcard/Download/d0j-build1-vmhost.apk` | local bench build of `aa343d8` | `3a50435c0fa066bdc29b16c675eec6c7dee37570c37d3c211b9ca2403efb732b` |
| Local build of `95cc833` | `android/app/build/outputs/apk/debug/app-debug.apk` | `92ddf26f1bd519bac59dbb6528b96de00fcb840af91977937a836af8739881c9` |

Download the current one: https://github.com/DOJGAMING7/d0j-engine/releases/download/v2.1.0-63/D0J-ENGINE-V1.apk

Both are debug-signed with the repo's committed D0J debug key:
`C=US, O=D0J EnGine, CN=D0J EnGine`, SHA-256
`84ccdae4724dbd4a0a87cc7fd0793ae2a13c68264f25cf87eb3e63d8a2dcc1f9`.

**Local clone:** `/data/user/0/ai.antigem/files/home/projects/d0j-engine`

---

## 7. Build 1 contents and honest status

| Step | User's requirement | Code status | Verified in-game? |
|---|---|---|---|
| 1 | Game opens **inside** the client, not externally | **Done in code** | **No** |
| 2 | Client log visible in Settings (crashes/anything) | **Done in code** | **No** |
| 3 | VM logs: crash, external open, auto-kill | **Done in code** | **No** |
| 4 | Patch ourselves, never the game APK | **Not started** | No |
| 5 | Brain URL option in Settings, no baked endpoint | **Not started** | No |

"Done in code" means it compiles and the static tests pass. It does **not** mean the game
reached its table. Only the on-device stage log proves that.

**v2.7.0 entry point:** step 1 no longer starts in Settings. The Home screen's main button
(**OPEN 8 BALL POOL**) imports the APK on first use, registers it, attaches the hook and
calls `vmLaunch` — the game opens inside `:pN` from Home. Settings → VM keeps the manual
controls and the diagnostics; it is not the normal path anymore.

---

## 8. Exact changes made (file by file)

### `android/app/src/main/java/com/d0j/engine/vm/VMRegisteredApp.java`
Added `applicationClass`, `applicationTheme`, `targetSdk`, `minSdk`, `primaryCpuAbi`,
`dataDir`, `extractedLibDir`, `activityThemes`, plus JSON round-trip for all of them.
This is the archive identity the host now carries.

### `src/screens/Home.jsx` + `src/App.jsx` (v2.7.0 one-tap launch)
- Hero primary button is **OPEN 8 BALL POOL**; it calls `launchVmFromHome()` in `App.jsx`.
- `launchVmFromHome()` checks `vmList()` for `com.miniclip.eightballpool`; if absent it opens
  the system picker once, calls `vmInstall(path)`, then `vmAttach()` (best effort) and
  `vmLaunch(pkg, '')`.
- It never calls `native.launchGame()`. No external-launch fallback exists.
- The local simulator stays available as the small **START TRAINER · LOCAL PREVIEW · SIMULATED**
  link under the hero, and the `LAUNCH 8BP` button inside the mod menu now routes to the
  same VM launch.
- Status line reports the VM result (`HOSTING`, `LAUNCH_FAILED`, etc.) instead of silently
  switching to the trainer.

### `VMCore.java`
- `fillIdentity()` copies Application/Activity info from the archive `PackageInfo`.
- `prepare()` marks `PREPARE_SKIPPED_DISABLED` / `PREPARE_NO_ENTRY`, preloads ELF libs,
  and returns `VMGameHost.prepare(...) != null` instead of always `true`.
- `launch()` resets the sticky disabled flag on an explicit launch and logs
  `HOSTING_RETRY_AFTER_DISABLED:<old reason>`.
- `launch()` auto-attaches the framework hook if `VMRuntime` is not ready and logs
  `LAUNCH_AUTO_ATTACH:READY|STUB`.

### `VMGameHost.java`
- `prepare(Context host, VMRegisteredApp entry, String[] apkPaths, ClassLoader loader)`
  builds `ApplicationInfo` from the archive, not from PackageManager.
- `buildApplicationInfo()` sets `sourceDir`, `publicSourceDir`, splits, `nativeLibraryDir`,
  `dataDir`, class name, theme, UID, target/min SDK, process name.
- `resolveThemeId()` reads `prepared.activityThemes`, not `getActivityInfo()`.
- `Prepared` and `GameContext` carry `activityThemes` and `dataDir`.
- `GameContext.getPackageName()` still returns the **host** package for Binder/UID identity.
  `getApplicationInfo()` returns the game identity. `getDataDir()/getFilesDir()/getCacheDir()`
  point at the game's private data directory. `gamePackageName()` is available for guest code.
- Stage strings: `PACKAGE_INFO_FROM_ARCHIVE`, `RESOURCES_SOURCE:GAME_CONTEXT|ASSET_PATH`,
  `ID_7F0B0015:<type>`, `APPLICATION_ATTACHED`, `APPLICATION_ONCREATE_OK`,
  `HOST_PREPARE_OK`, `HOST_PREPARE_FAIL:<error>`.

### `VMNativeLibs.java`
Added `PreloadResult preload(File dir)`:
- reads the first 4 bytes; only `7f 45 4c 46` is loaded;
- sort order: `libloader.so` → `libc++_shared.so` → everything else;
- logs `SKIP_NON_ELF:<name>`, `LOAD_OK:<name>`, `LOAD_FAIL:<name>:<error>`,
  `LIBS_PRELOADED:<loaded>/<elf count>`.

### `VMProxyActivity.java`
- The disabled panel no longer says "Opening game externally". It shows the reason and
  stage, with a **Retry in-window** button that resets hosting and relaunches the same `:pN`.
- If `VMCore.prepare()` returns false, it does **not** start a substitution with no context;
  it shows the reason/stage.
- `attach()` + `prepare()` still happen inside the proxy process before substitution.

### `AttachedInstrumentation.java`
Remembers the process index per hosted package and implements `stop()`:
finish the proxy UI, then `VMAutoKill.killHostProcess(...)`.

### `VMAutoKill.java` (new)
Finds our own process by exact `/proc/<pid>/cmdline` match (`<pkg>:pN` or `:vmdaemon`),
sends signal 9 via `android.os.Process.sendSignal`, falls back to `kill -9`.
Logs `AUTO_KILL:<process>:<pid>` / `AUTO_KILL_FAIL:<pid>:<error>`.
This kills **our own** host, not another installed app.

### `SystemCallProvider.java`
- `sessionWatch` adds `HOSTED_EXTERNALLY` when the session package is on top but our hosted
  activity is not resumed (age < 15 s). Logs `HOSTED_EXTERNALLY:<pkg>` once and saves an
  error block. The app cannot force-stop another app without root; it stops its own session.

### `D0JSessionService.java`
- Watchdog uses `sessionVerdict()` instead of `gameExited()`.
- Stops with `HOSTED_EXTERNALLY` and logs `SESSION_STOP:HOSTED_EXTERNALLY`, or with
  `GAME_EXITED` as before.

### `src/screens/Settings.jsx`
- Diagnostics renders the host stage log line by line.
- Added **COPY CLIENT + VM LOG** which combines stage, reason, error and last crash.
- Reset hosting retry still works.

### `src/lib/sessionGuard.js`
`HOSTED_EXTERNALLY` now closes the session, like `GAME_EXITED`.

### `src/lib/config.js`
`TARGET_BUILD = '56.36.1'`, 8BP note says `56.36.1 · 4097 · in-window host`,
`inWindowHosting` comment documents the internal-only rule.

### `android/app/src/main/assets/vm/bindings/8bp-56.36.1.json` (new)
All offsets `null`, `status: "UNMEASURED"`, `usable: false`, versionCode 4097.
**Do not fill this with guessed values.** It exists so the validator can say "honest but
unmeasured" for the correct build.

### `docs/BUILD1.md` (new)
Short technical writeup of the host changes and stage codes.

### Version bump
`2.5.0 (33)` → **`2.6.0 (34)`** in `package.json`, `package-lock.json`,
`android/app/build.gradle`, `README.md`, and version tests.

### Tests updated
Static contract tests were updated for the new signatures and the new external-detection
behavior. They still assert the safety rules; they were not weakened. `npm test` = **113 pass**.

---

## 9. The failure chain, before and after

**Before**

1. `VMCore.launch()` → `AttachedInstrumentation.startActivity()` → proxy `:pN`.
2. Proxy `prepare()` → `VMGameHost.prepare()` → `getApplicationInfo(pkg)`.
3. `NameNotFoundException` → `HOST_PREPARE_FAIL` → `VMHosting.markDisabled()`.
4. `hostingFailed()` → session service → user sees the game open externally.
5. Sticky file blocks every retry.

**After**

1. `VMCore.launch()` auto-attaches hooks and resets the disabled flag.
2. Proxy `prepare()` → archive `ApplicationInfo` + `Resources` + ELF preload.
3. If a wall exists, the stage log names it: `HOST_PREPARE_FAIL`, `LOAD_FAIL:…`,
   `CLASS_MISSING`, `newActivity:…`, `ACTIVITY_SWAP_FAIL`, `callActivityOnCreate:…`.
4. The proxy shows the reason and a Retry button. There is no external launch branch.
5. `sessionWatch` can still detect a real external open and logs `HOSTED_EXTERNALLY`.

---

## 10. How to build on this bench

The bench is the phone itself (arm64 Android userland). No JDK/SDK was installed at the
start; these were installed for Build 1:

- `openjdk-17` (via `pkg install openjdk-17`)
- Android SDK cmdline-tools + `platforms;android-34`, `build-tools;34.0.0`, `platform-tools`
  in `$HOME/android-sdk`
- Gradle 8.2.1 via the repo wrapper (`android/gradlew`)
- `d8`, `apksigner` packages for local checks

**Critical gotcha:** Google's `build-tools/34.0.0/aapt2` is x86-64 and cannot run on this
arm64 device (`syntax error: unexpected '('`). Use the system arm64 aapt2 via a Gradle
property. Do **not** commit this override; CI does not need it.

```sh
cd /data/user/0/ai.antigem/files/home/projects/d0j-engine

# web bundle + capacitor assets
npm ci --no-audit --no-fund
npm run build
node node_modules/@capacitor/cli/bin/capacitor sync android

# android build
cd android
export JAVA_HOME=/data/data/ai.antigem/files/usr/lib/jvm/java-17-openjdk
export ANDROID_HOME=$HOME/android-sdk
export ANDROID_SDK_ROOT=$ANDROID_HOME
./gradlew :app:assembleDebug --no-daemon \
  -Pandroid.aapt2FromMavenOverride=/data/user/0/ai.antigem/files/usr/bin/aapt2
```

Output: `android/app/build/outputs/apk/debug/app-debug.apk`

Tests:

```sh
cd /data/user/0/ai.antigem/files/home/projects/d0j-engine
npm test
```

Current result: **113 pass, 0 fail**.

CI build (no local SDK needed):

```sh
gh workflow run "Build D0J EnGine APK" --ref build1/vm-host
gh run list --branch build1/vm-host --limit 3
gh run watch <run-id> --exit-status
gh run download <run-id> -n D0J-ENGINE-V1 -D <dir>
```

---

## 11. How to test on the phone (do this in order)

1. Install `/sdcard/Download/d0j-home-vm.apk`.
   Use the system installer or `adb install -r` if ADB is connected.
2. Open the app. You land on **Home**.
3. Press **OPEN 8 BALL POOL**.
4. First time only: the system file picker opens. Choose `8bp_test.apk`.
   The picker copies it into app-private storage; a typed `/sdcard/...` path will not work
   on Android 11+ due to scoped storage.
5. After the import, the app attaches the hook and launches the game inside `:pN` by itself.
6. Every later press of **OPEN 8 BALL POOL** skips the picker and goes straight to the host.
7. If the game does not appear, go to **Settings → Diagnostics**, press
   **COPY CLIENT + VM LOG**, and send that text.

Manual controls still exist in **Settings → VM** (Attach, Pick + Install, Launch, Reset
hosting retry) if the one-tap path needs to be inspected.

What success looks like: the 8BP loading screen appears inside the D0J window, the stage log
contains `GAME_ONCREATE_OK`, and the process list shows the game running in `:pN`.

What failure looks like: the Home status line reports the VM code, or the panel shows a
reason and stage. That is the data we need.

---

## 12. Reading the log (stage codes)

| Stage | Meaning |
|---|---|
| `HOST_PREPARE_START` | host preparation began |
| `PACKAGE_INFO_FROM_ARCHIVE` | identity built without PackageManager |
| `GAME_CONTEXT_FAIL:<error>` | `createPackageContext` failed (expected for a non-installed APK) |
| `RESOURCES_SOURCE:GAME_CONTEXT` | installed package resources used |
| `RESOURCES_SOURCE:ASSET_PATH` | archive `addAssetPath` path used |
| `ID_7F0B0015:<type>` | resource-table sanity check |
| `LIBS_PRELOAD_START` | native preload began |
| `SKIP_NON_ELF:<name>` | packed/encrypted payload skipped (expected) |
| `LOAD_OK:<name>` | ELF loaded |
| `LOAD_FAIL:<name>:<error>` | linker refused a real ELF (namespace/permission wall) |
| `LIBS_PRELOADED:n/m` | preload summary |
| `CLASSLOADER_GUEST_FIRST` | guest-first dex loader ready |
| `LAUNCH_AUTO_ATTACH:READY|STUB` | hook state at launch |
| `APPLICATION_ATTACHED` | guest Application attached |
| `APPLICATION_ONCREATE_OK` | guest Application.onCreate ran |
| `HOST_PREPARE_OK` | host preparation succeeded |
| `HOST_PREPARE_FAIL:<error>` | preparation wall |
| `PROXY_SUBSTITUTION_STARTED` | second proxy started |
| `SUBSTITUTE_ATTEMPT:<activity>` | game Activity instantiation attempted |
| `GAME_ONCREATE_OK` | game Activity.onCreate returned **← the milestone** |
| `ACTIVITY_SWAP_FAIL:<error>` | context/resource swap wall |
| `CLASS_MISSING:<activity>` | class not found in the game dex |
| `newActivity:<error>` | constructor/instantiation wall |
| `callActivityOnCreate:<error>` | game's own onCreate threw |
| `HOSTING_RETRY_AFTER_DISABLED:<reason>` | explicit retry after a previous failure |
| `PREPARE_SKIPPED_DISABLED` | prepare blocked by the sticky flag |
| `PREPARE_NO_ENTRY:<pkg>` | APK was not registered |
| `HOSTED_EXTERNALLY:<pkg>` | game detected on top outside the VM |
| `AUTO_KILL:<process>:<pid>` | our own host process killed |
| `SESSION_STOP:HOSTED_EXTERNALLY` | session stopped because the game ran outside |

---

## 13. Known walls (predictions, not facts)

These are the likely failure points, in order. They are **not confirmed** until the log says so.

1. **Linker namespace / writable path.** `System.load()` of `libloader.so` from app-private
   storage may be refused on Android 17. If so: `LOAD_FAIL:libloader.so:…`.
2. **Packer identity checks.** `libloader.so` checks installer/initiating package and
   signatures. Even if it loads, it may abort because it sees `com.d0j.engine` and the D0J
   certificate. If so: `APPLICATION_ONCREATE_FAIL`, `newActivity:…`, or a native abort.
3. **Resource table mismatch.** The `0x7f...` IDs must resolve against the game's table.
   `ID_7F0B0015:<type>` is the canary. A wrong type means the wrong resource table.
4. **Proxy form.** `AndroidManifest.xml` declares `:p0`…`:p3` with
   `android:screenOrientation="1"` and the proxy activities. If the game expects a
   different orientation/theme, the Activity may still create but render wrong.
5. **Google/Firebase providers.** The game's manifest providers are not instantiated by the
   host. If the game needs them before `onCreate`, expect a `newActivity` or `onCreate` throw.

---

## 14. What is NOT done

### Step 4 — runtime self-patching
Not started. It needs:
- the decrypted `libgame-…so` module name and base from `/proc/self/maps` at runtime;
- measured offsets for **56.36.1 (4097)** (none are known; the bindings JSON is null);
- an in-process patch path (mprotect + write + verify) after decryption;
- the APK on disk untouched.

Do not invent offsets. Do not patch files. Record module identity and size before writing.

### Step 5 — brain URL
Not started. It needs a real caller/contract. Do not add a dead settings field. Planned:
`brain_url`, optional HMAC, timeout, enable toggle, local fallback. No baked Cloudflare
endpoint. The user supplies the URL.

---

## 15. Next actions (strict order)

1. **User test:** install the new APK, press **OPEN 8 BALL POOL** on Home, pick `8bp_test.apk` once.
2. **Capture the log:** Settings → Diagnostics → COPY CLIENT + VM LOG.
3. **Classify the first failure stage** using §12.
4. If `LOAD_FAIL`: fix the linker path first (fd-based `dlopen`/memfd or a permitted lib dir).
   This is the step-1 blocker.
5. If `CLASS_MISSING`/`newActivity`: fix classloader/identity next.
6. If `callActivityOnCreate`: capture the Java stack from the error file; fix resources/theme.
7. Only after `GAME_ONCREATE_OK` is observed: move to step 4 (offsets), then step 5 (URL).
8. After each step: update §7 status, §18 change log, and the commit/release IDs in §6.

**Acceptance for step 1:** 8BP reaches its table inside `:pN`, or a single precise fatal stage
that names the wall. A hang with no stage is a bug in the logging, not a pass.

---

## 16. Rules for the next coder/AI (do not regress)

1. **Read this file first.** Then `docs/BUILD1.md`. Then the files in §8.
2. **Never reintroduce `getApplicationInfo(packageName)` for the game.** A standalone APK has
   no PackageManager record. Use the archive identity.
3. **Never launch the game externally as a fallback.** A failure must stay visible.
4. **Never patch the APK on disk.** The packer decrypts at runtime; file edits break it.
5. **Never hand encrypted `.so` files to `System.load`.** Check ELF magic first.
6. **Never bake a server endpoint.** The brain URL is user-configurable (step 5).
7. **Never fill `8bp-56.36.1.json` with guessed offsets.** `null` is the honest state.
8. **Never claim in-game success from a compile.** Only the device log proves it.
9. **Keep the host UID identity split:** system/Binder calls use the host package;
   game-facing `ApplicationInfo` uses the game identity. Do not "just return the game
   package" from `getPackageName()` — Binder will reject it.
10. **Do not push to `main`.** Work on `build1/vm-host` until the user says otherwise.
11. **Keep `npm test` green.** The static tests encode safety invariants. Update them to the
    new contract, never delete assertions to make a failure disappear.
12. **Build gotcha:** on this arm64 bench, pass
    `-Pandroid.aapt2FromMavenOverride=/data/user/0/ai.antigem/files/usr/bin/aapt2`.
    Do not commit it.

---

## 17. Beginner Q&A / glossary

**What is a GitHub repo?**
A cloud folder with full history. `git clone` copies it locally; `git commit` saves a
snapshot; `git push` uploads. `main` is the default branch; `build1/vm-host` is this build.

**What is an APK?**
The Android app package. It contains code (`.dex`), resources, native libraries (`.so`),
and a manifest. 8BP's APK is the game; D0J's APK is the client.

**What is the "VM host"?**
Not a real virtual machine. It is a technique that loads another app's code into our own
process and substitutes its Activity, so the game runs under our UID. VirtualApp-style.

**Why does UID matter?**
Android isolates apps by UID. Reading another app's memory requires root or a shared UID.
Hosting in-process makes the game's memory our memory.

**Why not root?**
The device is not rooted. The whole design avoids root.

**What is a packer?**
A protector that encrypts/compresses the real code and decrypts it at runtime. 8BP uses one.
`libloader.so` is the unpacker. The big `libgame-…so` is encrypted, so it is not ELF at rest.

**What is a stage code?**
A short breadcrumb written to a file at each host step, so a failure can be located without
a debugger. It is visible in Settings → Diagnostics.

**Why "guest-first" classloader?**
So the game loads its own `R` class and AppCompat. A parent-first loader gives the game our
resource IDs, which resolve to the wrong type and crash.

**What is `:p0`…`:p3`?**
Private Android processes of our app (`com.d0j.engine:p0`, etc.). The game Activity is
created in one of them. The manifest declares proxy activities bound to each.

**What is `HOSTED_EXTERNALLY`?**
Evidence that the game package is on top while our host is not resumed, i.e. the user (or
something) opened the installed game outside the VM. The client logs it and stops its own
session. It cannot kill the other app without root.

**What is "auto-kill" here?**
Killing **our own** hosted `:pN` process by PID, not another app. Same UID, so a signal is
allowed.

**What is the "brain URL"?**
The user-supplied endpoint for the later aim/AI logic. It is step 5 and does not exist yet.

**Why did 40 patched builds fail?**
Editing the encrypted game libraries breaks the packer's decrypt/integrity path. The fix is
runtime, in-memory patching after decryption, not file patching.

**Why is the target 56.36.1 and not 56.34.0?**
The user chose `8bp_test.apk` = 56.36.1 (4097). The older APK is only reference.

---

## 18. Change log (update this after every step)

| Date | Commit / run | What changed | Status |
|---|---|---|---|
| 2026-12-03 | `75f5a5c` | archive identity, ELF preload, retry reset, no external panel, external detection, auto-kill, Settings log | code complete, not in-game |
| 2026-12-03 | `aa343d8` | auto-attach hook on explicit launch | code complete, not in-game |
| 2026-12-03 | CI `47106760483` / `v2.1.0-62` | CI build of `aa343d8` | success |
| 2026-12-03 | `21f76fa` | add this project bible + README pointer | docs only |
| 2026-12-03 | _home-launch commit_ | Home one-tap VM launch (import once → attach → `vmLaunch`), v2.7.0 (35) | code complete, not in-game |
| 2026-12-03 | `95cc833` | Home one-tap VM launch, v2.7.0 (35) | code complete, not in-game |
| 2026-12-03 | CI `47110315949` / `v2.1.0-63` | CI build of `95cc833` | success |
| _next_ |  |  |  |

---

## 19. Integrity facts

- App: `com.d0j.engine` **2.7.0 (35)**
- Target: `com.miniclip.eightballpool` **56.36.1 (4097)**
- Local repo: `/data/user/0/ai.antigem/files/home/projects/d0j-engine`
- Branch: `build1/vm-host`
- Code HEAD for the built APK: `95cc833`
- CI APK (current, v2.1.0-63): `f527addb7a1b2eaf18ec0bcfadd46e9d65a7925340adeee19a7d681c0ba22757`
- Local APK (same commit): `92ddf26f1bd519bac59dbb6528b96de00fcb840af91977937a836af8739881c9`
- Tests: **113 pass, 0 fail**
- In-game: **not verified**

---

## 20. One-line message to paste if the chat breaks

> Read `/data/user/0/ai.antigem/files/home/projects/d0j-engine/DOJ-SNAKE CHEATS.md` (and `docs/BUILD1.md`), then continue Build 1 from §15. Do not re-search the repo first. Do not patch the APK, do not launch externally, do not invent offsets. The current APK is v2.7.0 (35), commit `95cc833`, release `v2.1.0-63`.
