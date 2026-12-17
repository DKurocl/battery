# Battery: product and design spec

The owner's battery and charging monitor for his Pixel 10 Pro XL. This file says what the app is. [PLAN.md](PLAN.md) says in what order to
build it and how each step is proven.

UI text is English. Never put U+2013 or U+2014 in any file, string or commit message; use a plain
hyphen.

## 1. Product

Battery shows what the battery is doing right now (current, watts, temperature), how well each
charger charges, how the battery wears over months, and what drains it. It does nothing in the
background while the phone runs on battery, so it never costs the charge it measures.

- Name **Battery**, package `ua.olex.battery`, repository `DKurocl/battery`.
- minSdk and targetSdk per the pixel-apk skill, arm64-v8a only.
- Releases tagged and titled `battery-v<versionCode>`, signed with the owner key, installed through
  Obtainium (`^battery-`).
- No analytics, crash services, accounts, backend, ads or network permission at all.

## 2. What the platform gives (read it, never guess it)

All values come from public APIs. A value Android does not give to a normal app is shown as
"Not available", never estimated silently.

| Value | Source | Notes |
|---|---|---|
| Current now | `BatteryManager.BATTERY_PROPERTY_CURRENT_NOW` (µA) | Sign convention differs between devices: derive "charging" from status, not from the sign. |
| Current average | `BATTERY_PROPERTY_CURRENT_AVERAGE` | Shown only if the device returns a real value. |
| Charge counter | `BATTERY_PROPERTY_CHARGE_COUNTER` (µAh) | Basis of the capacity estimate. |
| Level, status, plug type, health, temperature, voltage | sticky `ACTION_BATTERY_CHANGED` | Plug type includes wireless (Qi2 / Pixelsnap). |
| Cycle count | `EXTRA_CYCLE_COUNT` | Public since API 34. |
| State of health, manufacture date, first use date | `BATTERY_PROPERTY_STATE_OF_HEALTH` and friends | Protected on Pixel (BATTERY_STATS). Try once, show "Not available" on SecurityException or a sentinel value. |
| Charging optimization (80% limit, adaptive charging) | system setting | Open the system page with an intent; do not reimplement it. |

Power in watts = voltage × current. Time to full is estimated from the last 2 minutes of charge
counter growth and shown only while it is stable (±10%).

## 3. Screens

### Now (home)
- Lead with a rolling charge percentage, a wide level indicator, status and an estimate to the next alert or full charge when supported by stable readings.
- Open Battery insights, drain history or system battery settings from one connected group.
- Show temperature, battery power, signed current and power source above a 60 second live graph. Keep voltage, average current, Android status and cycles in Details.
- Updates every second while visible, nothing while hidden.

### Battery insights
- Show daily connected time and compare the last seven local dates with the previous seven. Assign completed sessions and off-charger intervals to their end dates.
- Compare the same measured percentage ranges across charges. Report atypically slow charging, high drain and wireless heat only with enough observations. [Thresholds and limitations](docs/PIXEL-BETA.md#battery-insights).
- Compute all results locally. When multiple facts are available, offer an explicit Gemini Nano action to select and order observations. Require separate confirmation before requesting an AICore download. Never send measurements to a server or run inference in the background.

### Charging (history of charge sessions)
- One row per session: start and end level, duration, energy in Wh, peak and average watts, peak
  temperature, plug type, and a charger name if the owner named it.
- Session page: curves of watts, level and temperature over time.
- **Charger check**: the owner can name a charger or cable after a session ("Desk 45W", "Car");
  the list ranks chargers by median peak watts across their sessions.

### Health
- Estimated full capacity in mAh from charge sessions longer than 30% of the battery: Δ charge
  counter ÷ Δ level. Median of the last 10 such sessions, with the spread shown.
- Design capacity entered once by the owner (no hidden-API reads); health % = estimate ÷ design.
- Trend over months, cycle count, how often the phone charged above 90% or got hotter than 40 °C.

### Drain
- Between two charge sessions: average % per hour and mA, split into screen on and screen off
  where the platform tells it (`ACTION_SCREEN_ON/OFF` are recorded only while the app process
  already runs; otherwise the split is not shown).
- A link to the system Battery usage page for per-app usage (the app cannot read it).

### Settings
- Built as Alerts' Settings: a top level of sections, each a row with its coloured disc that opens its
  own page. Charging (charging progress Live Update, notify at level, off by default, hot battery
  warning, Android's battery settings); Units and capacity (temperature unit, design capacity);
  History (keep history for 3, 12 months or forever, export as CSV); About (version, source, storage).

## 4. System surfaces

- **Quick Settings tile**: subtitle with current watts and level; reads values only in
  `onStartListening`. Tap opens Now.
- **Widget** (family style, Music's widget rules): level, last charge rate, temperature; updated on
  charge events only, never periodically.
- **Notification while charging** (optional, off by default): live watts and time to full. It exists
  only while charging; the phone is plugged in, so it costs nothing.

## 5. Background and battery rules

- On battery: no services, no alarms, no periodic jobs, no wake locks. Zero.
- Charge sessions: a WorkManager job with the "requires charging" constraint starts when charging
  begins and samples every 30 s until unplugged (the phone is charging, so the cost is irrelevant).
  On unplug it closes the session and stops.
- The live screen polls `CURRENT_NOW` every second only while the app is visible.
- Room database, one write per sample while charging, nothing otherwise.

## 6. Design

Exactly the family style in [docs/FAMILY-STYLE.md](docs/FAMILY-STYLE.md): Google Sans Flex,
Material Symbols, segmented rows, Pixel switch, choices on their own radio page, the splash
handoff, MotionScheme.expressive springs, no idle loops. Build every screen from the `:family` kit.

Bottom navigation: Now, Charging, Health. Battery insights, Drain and Settings open from Now. Each tab icon morphs from
outline to filled and plays its own gesture when chosen. Launcher shortcuts open Charging and Health.
The splash charges the launcher battery and strikes its bolt (`drawable/splash_battery.xml`), then
hands off to the page.

Every state is designed: never charged since install (Health explains what it needs), unknown
current sign, sensor returning zeros, very hot battery (shown in words and colour, never colour
alone).
