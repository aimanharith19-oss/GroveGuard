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
for h in doubleclick.net googleadservices.com; do adb shell ping -c1 -W1 $h >/dev/null 2>&1; done
go 0; shot a00_score
go 7; up
adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml u.xml >/dev/null
P=$(grep -o 'text="White"[^>]*' u.xml | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' '); set -- $P; echo "white at $P" >> lists.txt
adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); sleep 5; shot a05_white
go 0; shot b01_whome; up; up; up; shot b02_wflow
go 3; adb shell input tap 540 1200; sleep 3; shot b03_wdlg; adb shell input keyevent KEYCODE_BACK; sleep 2
go 23; shot b04_wstats; go 1; shot b05_wnet; go 12; shot b06_wdns
adb push "$(ls -v apk/Bastion-*.apk | tail -1)" /sdcard/Download/test.apk >/dev/null
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 12; shot b07_winst; adb shell input keyevent KEYCODE_BACK; sleep 3; adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell am start -n org.grove.guard/.installer.ui.activity.SettingsActivity; sleep 6; adb shell input tap 860 265; sleep 3; shot b08_wiset
echo "failures:" >> lists.txt; adb logcat -d -s GroveFail:W | grep GroveFail | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-220 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; echo "crashes: $(grep -cE 'FATAL|ANR in' log.txt)" >> lists.txt
