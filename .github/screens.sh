#!/bin/bash
adb install -r "$(ls -v apk/Bastion-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
adb shell appops set org.grove.guard MANAGE_EXTERNAL_STORAGE allow || true
adb shell wm size 1080x2340; adb shell wm density 420
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png" >/dev/null; }
go() { adb shell am start -n org.grove.guard/.MainActivity --ei tab $1 >/dev/null; sleep 4; }
adb logcat -c
go 12; adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 30; shot a06_dns
for h in doubleclick.net googleadservices.com ads.tiktok.com example.org wikipedia.org; do adb shell ping -c1 -W1 $h >/dev/null 2>&1; done
go 0; shot a01_home
adb shell input swipe 540 1900 540 500 400; sleep 2; shot a02_home2
adb shell input swipe 540 1900 540 500 400; sleep 2; shot a03_home3
adb shell input swipe 540 1900 540 300 400; sleep 2; shot a04_home4
adb shell input tap 405 2230; sleep 4; shot a05_net
adb shell input swipe 540 1900 540 500 400; sleep 2; shot a07_net2
go 2; sleep 3; shot b01_apps
go 3; shot b02_act
go 7; shot b03_set
adb shell input swipe 540 1900 540 300 400; sleep 2; shot b04_set2
go 23; shot b05_stats
adb shell input swipe 540 1900 540 300 400; sleep 2; shot b06_stats2
go 9; shot c01_check
go 18; shot c02_fw
go 13; shot c03_pdns
go 22; shot c04_rules
go 24; shot c05_prob
go 20; shot c06_bat
go 21; adb shell input swipe 540 1500 540 900 300; sleep 1; adb shell uiautomator dump /sdcard/u.xml >/dev/null; shot d01_wg
go 8; shot d02_web
go 16; shot d03_lists
adb push "$(ls -v apk/Bastion-*.apk | tail -1)" /sdcard/Download/test.apk >/dev/null
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 2; shot d04_inst1; sleep 14; shot d05_inst2
adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell am start -n org.grove.guard/.installer.ui.activity.SettingsActivity; sleep 6; shot d06_isett
adb shell input keyevent KEYCODE_HOME; sleep 2; adb shell input swipe 540 1900 540 400 300; sleep 3; shot e01_icon
echo "failures:" >> lists.txt; adb logcat -d -s GroveFail:W | grep GroveFail | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-220 >> lists.txt
adb logcat -d | grep -E "FATAL" -A12 | head -40 > log.txt; echo "crashes: $(grep -c FATAL log.txt)" >> lists.txt
