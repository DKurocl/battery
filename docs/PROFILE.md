# M6 profile and startup evidence

- Generated on the Android 15 CI emulator by `:app:generateBaselineProfile`,
  from startup, Settings, and Charging navigation in run 46395400011 at 8c487e52.
- The checked-in profiles retain the generated rules for `ua.olex.battery`.
  Dependencies supply their own profiles. The generated originals are in the
  battery-emulator artifact of that run.
- Debug cold-start times in the same run (Android `am start -W` TotalTime):
  1621, 1428, 1579, 1486 and 1346 ms. Median 1486 ms. These are emulator results.
- Accessibility instrumentation and the light/dark gallery at 100 and 200
  percent font size passed. Physical Pixel and manual TalkBack remain untested.
