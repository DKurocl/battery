#!/usr/bin/env bash
set -euo pipefail

capture() {
    mkdir -p emulator-evidence
    timeout 8 adb shell dumpsys battery unplug >/dev/null || true
    for service in jobscheduler alarm power; do
        timeout 8 adb shell dumpsys "$service" > "emulator-evidence/$service.txt" || true
    done
    timeout 8 adb logcat -d -s BatteryProof:I > emulator-evidence/charging.txt || true
    cat emulator-evidence/charging.txt
}
trap capture EXIT
./gradlew :app:connectedDebugAndroidTest

# The emulator retains the installation so SystemUI can discover and bind the real tile.
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell dumpsys battery set level 78
adb shell "settings put secure sysui_qs_tiles 'custom(ua.olex.battery/.surfaces.BatteryTile),internet,bt,flashlight'"
mkdir -p emulator-evidence
for theme in no yes; do
    adb shell cmd statusbar collapse
    adb shell cmd uimode night "$theme"
    adb shell cmd statusbar expand-settings
    found=0
    for attempt in $(seq 1 12); do
        sleep 2
        adb shell uiautomator dump /sdcard/battery-tile.xml > /dev/null || true
        if adb shell cat /sdcard/battery-tile.xml | grep -q 'Battery, 78%'; then
            found=1
            break
        fi
    done
    test "$found" -eq 1
    adb exec-out screencap -p > "emulator-evidence/tile-$theme.png"
done
adb shell cmd statusbar collapse
