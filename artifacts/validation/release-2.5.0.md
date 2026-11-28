# D0J EnGine 2.5.0 validation

- Structural build check: **PASS**
- Live 8BP readiness: **NOT READY**

## Checks
- PASS package: package 2.5.0 = gradle 2.5.0 (code 33)
- PASS scripts: 2 scripts byte-identical in 4 locations
- PASS webAssets: 9 built files copied to native assets
- PASS java: 50 Java sources balanced, in-window HUD, no overlay/capture/VPN/accessibility
- PASS manifest: daemon, 4 child processes, mem/input providers, notification-only session declared
- PASS offline: 2 scripts bundled byte-identical; local-only runner; no key gate; no overlay/capture/VPN
- PASS bindings: honest UNMEASURED for com.miniclip.eightballpool 56.34.0 (code 4064)
- PASS versionMatrix: 3 version profiles; hook stub until device attach

## Limits
- Live 8BP offsets are UNMEASURED — live lines/autoplay cannot be trusted yet.
- Framework hook is a stub until attach succeeds on a device.
- No APK compilation or device verification is possible on this bench (no JDK/SDK/device).

## Device checklist
1. Install the signed APK over v24+ using the stable key (no root required).
2. Grant notification permission; confirm no Display-over-other-apps, VPN, Accessibility or capture prompt appears.
3. Confirm the official 8 Ball Pool package is never launched, hosted, read or modified by this client.
4. Tap START TRAINER and confirm the local table opens with LOCAL PREVIEW · SIMULATED.
5. Confirm the floating icon and menu stay inside this app window and disappear on Home.
6. Confirm the quick test reports core PASS with the exact FAIL format on a failed core step.
7. Run RUN ALL LINES and confirm multi-colour simulated guide lines on the local table.
8. Confirm AUTO PLAY ON/OFF and AUTO QUEUE ON/OFF from the floating rail update the menu state.
9. Fire one manual shot on the local table and confirm the table advances.
10. Confirm the persistent notification reads exactly "SNAKE ENGINE is running in background".
11. Confirm no remote script fetch, no key gate, no purchase UI and no live-game claim appears.
12. Confirm the binding for com.miniclip.eightballpool 56.34.0 (code 4064) stays UNMEASURED.
