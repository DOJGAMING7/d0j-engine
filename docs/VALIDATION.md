# D0J EnGine release validation (step 8)

## On this bench

```sh
npm run release:local
```

This runs the test suite, builds the web bundle, copies it into the native
assets with Capacitor, then runs `scripts/validate-release.mjs`.

The validator checks:

- package version matches `android/app/build.gradle`
- each shipped script is byte-identical in `scripts/`, `public/scripts/`,
  `dist/scripts/` and `android/app/src/main/assets/public/scripts/`
- every built web file matches the native asset copy (catches stale assets)
- Java sources are structurally balanced and contain no Accessibility code
- the manifest declares the notification-only session service, the daemon and
  the four `:p0..:p3` provider processes; no overlay, capture, VPN or
  Accessibility permission is allowed
- the 8BP binding file remains honestly `UNMEASURED`; the client never claims
  live game reading or a measured hook
- supported-version matrix records which gates are still unverified

Reports are written to `artifacts/validation/release-<version>.json` and
`.md`. A structural failure exits non-zero.

## Device-only gates

This bench has no JDK, Android SDK or device. These cannot be proven here and
are reported as limits, never as passes:

1. Install the APK on a real Android device (root not required).
2. Grant notification permission; confirm no overlay/VPN/capture/Accessibility prompt.
3. Tap START TRAINER and confirm the local table with `LOCAL PREVIEW · SIMULATED`.
4. Confirm the official 8 Ball Pool package is never launched or modified.
5. Run RUN ALL LINES and confirm the simulated multi-colour guide lines.
6. Toggle Auto Play and Auto Queue from the floating rail and confirm they stick.
7. Confirm the persistent notification text is exactly `SNAKE ENGINE is running in background`.
7. Attach input; `inputStatus` must say `INPUT_READY`.
8. Fire one manual shot, then one auto shot; confirm the sent counter moves.
9. Exit the game and confirm the overlay, menu and line layer close within 8s.
10. Repeat the measurement steps for every other target build. Never reuse
    offsets across versions.

## Honest rule

`ok: true` in the report means the **local build inputs are consistent**.
`liveReady: true` additionally requires measured bindings and an attached hook.
Until then the app must label its state `demo-simulated` / `UNMEASURED` and
must never claim live 8BP lines or autoplay are verified.
