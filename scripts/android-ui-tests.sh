#!/usr/bin/env bash
# Runs on the CI emulator: instrumented UI tests (including the screenshot tour), then pulls screenshots.
set -euo pipefail
adb shell settings put global hide_error_dialogs 1 || true
adb shell settings put secure show_ime_with_hard_keyboard 0 || true
sleep 20
./gradlew :app:connectedDebugAndroidTest -Pandroid.injected.androidTest.leaveApksInstalledAfterRun=true --stacktrace
mkdir -p docs/screenshots
adb pull /sdcard/Android/data/com.manihq.docmind/files/screenshots/. docs/screenshots/
ls -la docs/screenshots
