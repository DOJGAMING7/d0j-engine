# D0J EnGine V2 (2.0.0-v2 / 37)

Private, single-user Android client styled after the Snake Engine shell/layout language, rebuilt with a bright green and black theme. No seller panel, no licence server, no device binding, no premium gates, no orders and no payments.

The Home button **OPEN 8 BALL POOL** imports the APK once, then hosts 8 Ball Pool inside our own process; it never falls back to an external launch. **START TRAINER** stays as the local simulator.

**Settings is diagnostics only:** `VM LOGS`, `CLIENT LOGS`, `COPY ALL LOGS`, and the optional user-supplied `CHEAT RESPONSE URL`. No session/hosting/probe/input/usage controls live there.

**Start here:** `DOJ-SNAKE CHEATS.md` — full project state, beginner explanations, build/test commands, and the current next action. Update it after every step.

## What is included

- Clean `HOME` with the supplied snake lockup and `START TRAINER`.
- `LOCAL TRAINER` table rendered by this app with `LOCAL PREVIEW · SIMULATED`.
- Bright green/black portrait mod menu rebuilt from the reference screenshot labels:
  - `BASIC SETTINGS`: `Show lines`, `Keep lines after shot`, `Power lock`
  - `OTHER SETTINGS`: `Default power`, `Show pockets`
  - `AUTO PLAY SETTINGS`: `Enable auto play`, `Auto play mode`, `Failed break`
  - `8 BALL PLAY SETTINGS`: `Prioritize 9th ball`, `Paralysis opponent turn`, `Clean up shot`
  - `GOLDEN SHOT SETTINGS`: `Golden shot target` 1–4
  - `D0J AUTO QUEUE`: `ONE` / `SESSION` / `INFINITE`, delay, jitter, retries, counters
  - `TABLE / STATE`: table profile, phase, turn, result, power, aimError
  - `AUTO PLAY` and `AUTO QUEUE` floating rail toggles, in-window only
- Floating icon, menu and lines are ordinary child views of this app's window. No `SYSTEM_ALERT_WINDOW`, no `TYPE_APPLICATION_OVERLAY`, no Accessibility service, no MediaProjection, no VPN and no root.
- Local prediction engine draws multi-colour simulated guide lines; the cue line stays white with coloured endpoints in the overlay layer.
- Auto-play and Auto-queue entries shape locally planned shots with human-like timing. No injected taps into any official game.
- No access key, no login, no subscription and no purchase UI.
- GitHub OTA UI bundle updates, SHA-256 verification, rollback and update history.
  - Auto-check is OFF by default. Use Settings → `UI Updates` → `Check` / `Download & Apply`.
  - Existing broken `v2.0.0` cached bundles are cleared automatically on first launch of `v2.0.1`.
- No server. All features run inside the APK.

## Honest scope

This is a local table trainer. It does **not** attach to 8 Ball Pool memory, hook game functions, patch any APK, modify packets, spoof server responses or bypass any security check. The shipped scripts are kept as historical, locally bundled files and are not executed by the product flow.

## Build

GitHub Actions builds the APK on every push to `main`.

Artifact: `D0J-ENGINE-V2.apk`

Local web build:

```bash
npm install
npm test
npm run build
npx cap sync android
```

## OTA UI updates

Settings → `GitHub raw / Pages URL` defaults to:

```text
https://raw.githubusercontent.com/DOJGAMING7/d0j-engine/main/updates
```

The app downloads `ui-manifest.json`, verifies `sha256`, downloads `ui-bundle.zip`, caches it and reloads into the cached UI. Rollback restores the built-in assets.

## Scripts

Current scripts:

- `autoplay-ratimoda.js` v2.1.0 — waits for `YOUR_TURN`, takes 3 correction-aimed shots, handles `OPPONENT_TURN`/`RESULT`, retries timeouts, requeues then stops cleanly. Accepts `Pro Fast`, `Pro Player` and `Fast Mode`.
- `prediction-lines.js` v1.0.0 — 3-shot prediction guide test (`cuePath`, ghost ball, target line, pocket pick).

Runner API:

```text
getState(), getConfig(), setConfig(patch), setState(patch),
subscribe(fn), waitFor(predicate, timeout), tap(x,y,delay),
swipe(x1,y1,x2,y2,duration), predict(options), shoot(options),
sleep(ms), stopAll()
```

Scripts are executed with `window`, `document`, `fetch` and `XMLHttpRequest` shadowed to `undefined`.

## Colour system

| Role | Hex |
|---|---|
| Background | `#050705` |
| Panel | `#080D08` |
| Section header | `#102010` |
| Row | `#0D160D` |
| Active row | `#173017` |
| Border | `#1F4A1F` |
| Bright green | `#39FF14` |
| Secondary green | `#00E676` |
| Light green | `#B6FF9E` |
| Normal text | `#F5FFF5` |
| Muted text | `#A8BBA8` |
| Warning | `#FFD400` |
| Danger | `#FF4D4D` |
