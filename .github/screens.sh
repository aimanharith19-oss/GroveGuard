#!/bin/bash
adb install -r "$(ls -v apk/Bastion-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
adb shell appops set org.grove.guard MANAGE_EXTERNAL_STORAGE allow || true
adb shell wm size 1080x1920; adb shell wm density 420
A=org.grove.guard/.MainActivity
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png" >/dev/null; }
go() { adb shell am start -n $A --ei tab $1 >/dev/null; sleep 4; }
up() { adb shell input swipe 540 1450 540 450 500; sleep 2; }
adb logcat -c
go 12; adb shell am start -n $A --ei tab 12 --ei dns_mode 1; sleep 25
go 0; up; up; up; shot a01_flow
S=org.grove.guard/.installer.ui.activity.SettingsActivity
adb shell am start -n $S; sleep 6; shot a02_ihome; adb shell input tap 300 265; sleep 3; shot a03_iprof; adb shell input tap 860 265; sleep 3; shot a04_ipref
adb shell input keyevent KEYCODE_HOME
go 7; up; adb shell input tap 338 833; sleep 5; shot a05_white
go 0; shot b01_whome; up; up; up; shot b02_wflow
go 3; adb shell input tap 540 1200; sleep 3; shot b03_wdlg; adb shell input keyevent KEYCODE_BACK; sleep 2
go 23; shot b04_wstats
adb push "$(ls -v apk/Bastion-*.apk | tail -1)" /sdcard/Download/test.apk >/dev/null
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 12; shot b05_winst; adb shell input keyevent KEYCODE_BACK
adb shell am start -n $S; sleep 6; shot b06_wiset
echo "failures:" >> lists.txt; adb logcat -d -s GroveFail:W | grep GroveFail | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-220 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; echo "crashes: $(grep -cE 'FATAL|ANR in' log.txt)" >> lists.txt
