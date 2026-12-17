# Pixel redesign profiles

The current profiles come from [Battery run 50048256098](https://github.com/DKurocl/battery/actions/runs/50048256098), commit `4310350`. The Android 15 emulator ran both startup and navigation with the redesigned UI. The navigation journey opens Settings and Charging. These are generated ART rules for the app and its local family UI module. The family module does not ship its own profile.

To reproduce the extraction from the `battery-emulator` artifact, run from the repository root with the ZIP in the current directory.

```sh
for kind in baseline startup; do
    unzip -p battery-emulator.zip "emulator-evidence/$kind-prof.txt" |
        grep -E '^[HSP]*Lua/olex/(battery|family)/' > "app/src/release/generated/baselineProfiles/$kind-prof.txt"
done
```

| Profile | Battery rules | Family rules |
| --- | ---: | ---: |
| Baseline | 854 | 662 |
| Startup | 635 | 662 |

The five debug cold starts in that run took 1374, 1266, 1305, 1316 and 1419 ms (median 1316 ms). These measurements precede installation of the new profiles. They cannot establish a speedup from the profiles or predict Pixel 10 Pro XL frame times.

## Earlier M6 profile and startup evidence

- Generated on the Android 15 CI emulator by `:app:generateBaselineProfile`,
  from startup, Settings, and Charging navigation in run 46395400011 at 8c487e52.
- The earlier profiles retained the generated rules for `ua.olex.battery`.
  Dependencies supply their own profiles. The generated originals are in the
  battery-emulator artifact of that run.
- Debug cold-start times in the same run (Android `am start -W` TotalTime):
  1621, 1428, 1579, 1486 and 1346 ms. Median 1486 ms. These are emulator results.
- Accessibility instrumentation and the light/dark gallery at 100 and 200
  percent font size passed. Physical Pixel and manual TalkBack remain untested.
