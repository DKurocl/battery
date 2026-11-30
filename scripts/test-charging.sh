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
