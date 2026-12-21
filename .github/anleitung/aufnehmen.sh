#!/bin/bash
# Photo run for the quick guide in the emulator: install app and test, empty the status bar,
# run the test „AnleitungsBilder“ per language and fetch the photos. Invoked from .github/workflows/anleitungsbilder.yml.
set -u
paket=app.tryfolio
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk

# Status bar empty: no time, no network, no battery and no notifications. The content visibly runs through underneath
# when scrolling, so the icons are hidden instead of painting over the bar. Demo mode stays off,
# it fades in a satellite icon after a while. Existing notifications are cleared by „Alle löschen“ (clear all) in the shade.
adb shell settings put secure icon_blacklist clock,battery,wifi,mobile,airplane,cast,hotspot,location,alarm_clock,volume,zen,bluetooth,managed_profile,rotate,headset,vpn,ethernet,nfc,data_saver,satellite
adb shell am broadcast -a com.android.systemui.demo -e command exit || true
adb shell cmd statusbar expand-notifications
sleep 2
adb shell uiautomator dump /sdcard/leiste.xml >/dev/null
b=$(adb shell cat /sdcard/leiste.xml | tr '>' '\n' | grep 'content-desc="Clear all notifications' | grep -oE 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
if [ -n "$b" ]; then set -- $b; adb shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 )); sleep 2; fi
adb shell cmd statusbar collapse

# No system error dialogs („... isn't responding“): otherwise the slow emulator reports the launcher as
# hanging, and the dialog lies over the app. The photo run does not need the launcher.
adb shell settings put global hide_error_dialogs 1 || true
adb shell pm disable-user --user 0 com.google.android.apps.nexuslauncher || true
adb shell input keyevent KEYCODE_HOME || true
sleep 20

mkdir -p roh
for s in de en; do
  adb shell pm clear "$paket"
  # Without notifications from the app, otherwise its icon is in the status bar; „user-fixed“ suppresses the confirmation prompt
  adb shell pm revoke "$paket" android.permission.POST_NOTIFICATIONS || true
  adb shell pm set-permission-flags "$paket" android.permission.POST_NOTIFICATIONS user-fixed || true
  adb shell am instrument -w -e sprache "$s" -e class "$paket.AnleitungsBilder" "$paket.test/androidx.test.runner.AndroidJUnitRunner" | tee "roh/protokoll-$s.txt"
  adb pull "/sdcard/Android/data/$paket/files/anleitung/$s" "roh/" || echo "Keine Fotos fuer $s"
  mv "roh/$s/ablauf.txt" "roh/protokoll-$s-ablauf.txt" 2>/dev/null || true
done
ls -la roh roh/* || true
