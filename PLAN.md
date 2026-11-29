# Battery: build plan

Build in this order. Do not start a milestone until the previous one's checks pass in CI. Each
milestone ends with a commit; the release happens once, at M6. What the app is: [SPEC.md](SPEC.md).

## Architecture

| Module | Kind | Holds |
|---|---|---|
| `:core:model` | pure Kotlin (JVM) | sessions, capacity estimator, time-to-full, charger ranking, drain math; no Android imports |
| `:core:data` | Android library | `BatteryReader` over BatteryManager, Room (sessions, samples, chargers), DataStore settings |
| `:app` | application | Compose UI, charging worker, QS tile, widget, notification |

Rules: only `BatteryReader` touches BatteryManager; the UI reads `StateFlow`s; no logic in composables.

## M0. Scaffold and delivery

- Copy the pixel-apk skill from DKurocl/pixel-apk into `.agents/skills/pixel-apk/`, scaffold with
  `new_app.py`, package `ua.olex.battery`, the modules above, the owner's pins.
- Bring in the family parts from DKurocl/music (fonts, symbols, theme, Family.kt, splash handoff).
- CI: build, unit tests, lint, R8 release, sign with the owner key from secrets, verify the
  certificate, publish `battery-v<versionCode>` on main.
- Done when: CI publishes a signed APK of an empty family-style screen.

## M1. Model (`:core:model`)

- Capacity estimator (median of sessions over 30%, spread), time to full and time left with the
  stability rule, watts, charger ranking, drain per hour.
- Tests from recorded tables: at least 20 synthetic sessions including noisy counters, a counter
  reset mid-session, unplug and replug within a minute (one session), sign-inverted current.
- Done when: tests pass on the JVM in under 2 seconds.

## M2. Reader and storage

- `BatteryReader` with the "Not available" rules of SPEC 2; one read probes protected properties
  once and remembers the answer.
- Room schema v1 with tests (Robolectric), export to CSV.
- Done when: tests pass.

## M3. Charging sessions

- WorkManager job with the charging constraint, 30 s sampling, session close on unplug, optional
  charging notification.
- Emulator test: simulate plug and unplug with `dumpsys battery set ac 1` / `unplug` and level
  changes; assert one session with the right start and end.
- Battery proof on the emulator after unplug: `dumpsys jobscheduler` shows no running job,
  `dumpsys alarm` and `dumpsys power` show nothing held by the app. Record the output in the commit.
- Done when: those checks pass in CI.

## M4. UI

- Now, Charging, session page, Charger check, Health, Drain, Settings, every state of SPEC 6.
- Design gallery renders (Robolectric), light and dark, 200% font; reviewed by eye.
- Done when: renders exist from real composables and UI tests pass.

## M5. Tile, widget, notifications

- QS tile, widget, level notification. Tests for their content builders.
- Done when: tests pass and the tile and widget render in the gallery.

## M6. Polish and release

- Accessibility (TalkBack, 48 dp targets, contrast), baseline profile, cold start measured, lint clean,
  no TODO or placeholder text.
- Release `battery-v<versionCode>`.
- Report in Ukrainian: Перевірено, Лише на папері, Не вдалося, with the M3 measurements.
