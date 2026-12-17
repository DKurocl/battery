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
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=ua.olex.battery.ChargingLifecycleTest
mkdir -p emulator-evidence/charging-test
cp -r app/build/outputs/androidTest-results/connected/debug/. emulator-evidence/charging-test/
adb shell dumpsys battery unplug
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.class=ua.olex.battery.AccessibilityFlowTest

# The emulator retains the installation so SystemUI can discover and bind the real tile.
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell am start -W -n ua.olex.battery/.MainActivity
adb shell input keyevent KEYCODE_HOME
adb shell wm dismiss-keyguard
adb shell dumpsys battery set level 78
adb shell "settings put secure sysui_qs_tiles 'custom(ua.olex.battery/.surfaces.BatteryTile),internet,bt,flashlight'"
adb shell cmd statusbar add-tile ua.olex.battery/.surfaces.BatteryTile
mkdir -p emulator-evidence
for theme in no yes; do
    adb shell cmd statusbar collapse
    adb shell cmd uimode night "$theme"
    found=0
    for attempt in $(seq 1 12); do
        # SystemUI may recreate the shade after a theme switch, leaving the
        # launcher in front. Reopen it before retrying the same tile assertions.
        adb shell cmd statusbar expand-settings
        sleep 2
        adb shell uiautomator dump /sdcard/battery-tile.xml > /dev/null || true
        adb exec-out cat /sdcard/battery-tile.xml > "emulator-evidence/tile-$theme.xml" || true
        if grep -q 'text="Battery"\|content-desc="Battery' "emulator-evidence/tile-$theme.xml" &&
            grep -q '78%' "emulator-evidence/tile-$theme.xml"; then
            found=1
            break
        fi
    done
    adb exec-out screencap -p > "emulator-evidence/tile-$theme.png"
    test "$found" -eq 1
done
adb shell cmd statusbar collapse

adb shell cmd uimode night no
adb shell dumpsys battery reset
for iteration in $(seq 1 5); do
    adb shell am force-stop ua.olex.battery
    adb shell am start -W -n ua.olex.battery/.MainActivity
done | tee emulator-evidence/cold-start-debug.txt
test "$(grep -c '^TotalTime: [0-9][0-9]*' emulator-evidence/cold-start-debug.txt)" -eq 5

adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
if ! ./gradlew :app:generateBaselineProfile; then
    python3 - <<'PY'
from pathlib import Path
from xml.etree import ElementTree as ET
for report in Path('benchmark/build/outputs').rglob('TEST-*.xml'):
    for failure in ET.parse(report).getroot().iter('failure'):
        print(failure.attrib.get('message', ''))
        print((failure.text or '')[:4000])
PY
    exit 1
fi
find app/src -path '*/generated/baselineProfiles/*.txt' -print -exec cp '{}' emulator-evidence/ ';'
test -s emulator-evidence/baseline-prof.txt

# Record the exact generated app rules in CI as well as the artifact.
for kind in baseline startup; do
    profile="emulator-evidence/$kind-prof.txt"
    if [[ -s "$profile" ]]; then
        echo "BATTERY_PROFILE_BEGIN $kind"
        cat "$profile"
        echo
        echo "BATTERY_PROFILE_END $kind"
    fi
done
