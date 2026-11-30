#!/usr/bin/env bash
set -euo pipefail

mkdir -p signed-evidence
apk="delivery/battery-v$GITHUB_RUN_NUMBER.apk"
(cd delivery && sha256sum --check SHA256SUMS)
unzip -p "$apk" assets/dexopt/baseline.prof > signed-evidence/baseline.prof
test -s signed-evidence/baseline.prof
adb install "$apk"

adb shell dumpsys battery unplug
for iteration in $(seq 1 5); do
    adb shell am force-stop ua.olex.battery
    adb shell am start -W -n ua.olex.battery/.MainActivity
done | tee signed-evidence/cold-start.txt
test "$(grep -c '^TotalTime: [0-9][0-9]*' signed-evidence/cold-start.txt)" -eq 5
adb shell uiautomator dump /sdcard/battery-signed.xml
adb exec-out cat /sdcard/battery-signed.xml > signed-evidence/now.xml
grep -q 'text="Now"' signed-evidence/now.xml
adb exec-out screencap -p > signed-evidence/now.png
