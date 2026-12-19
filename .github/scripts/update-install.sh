#!/usr/bin/env bash
# Installs the last published Tally (1.5.0) and opens it, so its database exists, then the new signed build over it.
# Opening the new one runs the database upgrade on real tables; it must not crash.
# Passes only if Android accepts it as an update (same key, higher version).
set -euo pipefail
adb uninstall com.chanuka.tally >/dev/null 2>&1 || true
adb install old.apk
echo "Installed: $(adb shell dumpsys package com.chanuka.tally | grep -m1 versionName)"
adb shell am start -W -n com.chanuka.tally/.MainActivity
sleep 6
adb shell am force-stop com.chanuka.tally
out="$(adb install -r new.apk 2>&1)"
echo "$out"
echo "$out" | grep -q Success
echo "Updated to: $(adb shell dumpsys package com.chanuka.tally | grep -m1 versionName)"
adb shell am start -W -n com.chanuka.tally/.MainActivity
sleep 5
adb shell pidof com.chanuka.tally
