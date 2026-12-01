#!/bin/bash
# Runs inside the emulator action: prepare the phone like the one of the user and use the app.
set -u
out="${1:-/tmp/screens}"
mkdir -p "$out"
adb shell input keyevent 82 || true
# same navigation bar as the phone of the user (3 buttons)
adb shell cmd overlay enable com.android.internal.systemui.navbar.threebutton || true
sleep 5
python3 .github/scripts/ui_full_check.py "$out"
