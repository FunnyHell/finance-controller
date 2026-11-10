#!/bin/sh
# Runs every on-device check against the booted emulator and keeps going after a failure,
# so one run reports all problems. Usage: device.sh <name> <run-module-tests: true|false>
name="$1"
module_tests="$2"
out="smoke-$name"
status=0
mkdir -p "$out"

if [ "$module_tests" = "true" ]; then
    ./gradlew :core:network:connectedDebugAndroidTest :core:data:connectedDebugAndroidTest --stacktrace || status=1
fi

./gradlew :app:connectedDebugAndroidTest --stacktrace || status=1
find app/build/outputs \( -name "*.png" -o -name "pin-request-*.xml" \) -exec cp {} "$out/" \;
adb logcat -d -s AndroidRuntime:E > "$out/instrumented-crash-log.txt"

if adb install -r apk/app-debug.apk; then
    python3 ci/smoke.py "$out" || status=1
else
    status=1
fi
exit $status
