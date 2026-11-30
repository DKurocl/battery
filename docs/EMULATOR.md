# Charging lifecycle check

Android API 35, GitHub Actions run 46337119211, commit 61454ca. The instrumentation test
started at 38 percent, changed the simulated battery to 42 percent, and unplugged it.
The assertion verified that the same stored session closed at 42 percent.

Output from the post-unplug assertion:

```text
BatteryProof: active=[], wakeLocks=[], pendingAlarms=[]
```

The CI artifact contains the test report and the diagnostic output. This is an emulator
result. It does not measure consumption on a physical phone.
