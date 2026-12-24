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
texts() { adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml u.xml >/dev/null; grep -o 'text="[^"]*"' u.xml | grep -E "sites|HaGeZi|OISD" >> lists.txt; rm -f u.xml; }
for n in 1 2 3; do
adb shell pm clear org.grove.guard >/dev/null; adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS; adb shell appops set org.grove.guard ACTIVATE_VPN allow
echo "== start $n" >> lists.txt
go 12; adb shell am start -n $A --ei tab 12 --ei dns_mode 1; sleep 30; go 16; texts
done
for h in doubleclick.net googleadservices.com ads.tiktok.com; do adb shell ping -c1 -W1 $h >/dev/null 2>&1; done
go 3; shot a01_act; go 0; up; shot a02_home2; go 16; shot a03_lists
adb shell appops set org.grove.guard MANAGE_EXTERNAL_STORAGE allow
adb push "$(ls -v apk/Bastion-*.apk | tail -1)" /sdcard/Download/test.apk >/dev/null
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 14; shot a04_inst
echo "failures:" >> lists.txt; adb logcat -d -s GroveFail:W | grep GroveFail | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-220 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; echo "crashes: $(grep -cE 'FATAL|ANR in' log.txt)" >> lists.txt
