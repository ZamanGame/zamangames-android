#!/usr/bin/env bash
# Emulator regression: install, cold start, open-from-notification, update check, and the stall guards.
# No game file is used anywhere in this script.
set -uo pipefail
PKG=com.sanasoftware.zamangames
APK=$(ls app/build/outputs/apk/full/debug/*.apk 2>/dev/null | head -1)
mkdir -p artifacts
fail() { echo "FAIL: $*"; exit 1; }
ok() { echo "OK: $*"; }

[ -n "$APK" ] || fail "no debug APK built"
adb install -r -t "$APK" >/dev/null || fail "install"
adb shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS 2>/dev/null || true

# 1) cold start, screen comes up
adb logcat -c
adb shell am start -W -n "$PKG/.MainActivity" >/dev/null || fail "launch"
sleep 12
adb exec-out screencap -p > artifacts/1-launch.png
adb shell dumpsys activity activities | grep -m1 mResumedActivity | grep -q "$PKG" && ok "main screen resumed" || fail "main screen not resumed"
adb logcat -d | grep -q "mainthread stall_ms=" && fail "main thread stalled during launch"

# 2) opened from the update notification: the same extras the PendingIntent carries
adb logcat -c
adb shell am start -n "$PKG/.MainActivity" --es zg_open update --es code 999 >/dev/null || fail "notification intent"
sleep 10
adb exec-out screencap -p > artifacts/2-from-notification.png
adb logcat -d | grep -q "opened from notification code=999" && ok "notification tap reached the activity" || fail "notification extras not handled"
adb logcat -d | grep -q "notif boot openUpdate=true" && ok "update box requested by the page" || echo "NOTE: no openUpdate line (expected on builds before 1.0.16)"
adb logcat -d | grep -q "mainthread stall_ms=" && fail "main thread stalled opening from the notification"

# 3) update check actually reached the fast host
adb logcat -d | grep -E "UPDATE_METADATA_RECEIVED|UPDATE_VERSION_COMPARE" | tail -3
adb logcat -d | grep -q "UPDATE_METADATA_RECEIVED" && ok "update metadata received" || echo "NOTE: no update metadata line (network or host)"
adb logcat -d | grep -q "host=pages" && ok "served by the fast host (pages)"

# 4) the all-files settings screen must not block the main thread
adb logcat -c
adb shell am start -a android.settings.MANAGE_APP_ALL_FILES_ACCESS_PERMISSION -d "package:$PKG" >/dev/null 2>&1 || true
sleep 5
adb exec-out screencap -p > artifacts/3-storage-settings.png
adb logcat -d | grep -q "mainthread stall_ms=" && fail "main thread stalled around the storage settings screen" || ok "storage settings screen did not stall the main thread"

# 5) no ANR, no crash
adb logcat -d | grep -q "ANR in $PKG" && fail "ANR in app"
adb shell pidof "$PKG" >/dev/null && ok "process alive at the end" || fail "process died"
echo "SMOKE PASS"
