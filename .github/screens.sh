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
go 12; adb shell am start -n $A --ei tab 12 --ei dns_mode 1; sleep 30
for h in doubleclick.net googleadservices.com ads.tiktok.com example.org wikipedia.org; do adb shell ping -c1 -W1 $h >/dev/null 2>&1; done
up; shot a00_dns2
go 0; up; shot a01_home2; up; shot a02_home3; up; shot a03_home4
adb shell input tap 405 1840; sleep 4; shot a04_net; up; shot a05_net2
adb shell input tap 135 1840; sleep 2; shot a06_kept
go 2; sleep 2; shot b01_apps
go 3; adb shell input tap 540 1200; sleep 3; shot b02_actdlg; adb shell input keyevent KEYCODE_BACK; sleep 2
go 7; up; shot b03_set2; up; shot b04_set3; up; shot b05_set4
go 23; up; shot b06_stats2; up; shot b07_stats3
go 13; shot c01_pdns; go 16; shot c02_lists; up; shot c03_lists2
go 18; shot c04_fw; go 10; shot c05_lock; go 19; shot c06_scan; go 9; up; shot c07_chk2
go 21; adb shell input tap 540 1040; sleep 3; shot d01_dlg; adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell am start -n org.grove.guard/.installer.ui.activity.SettingsActivity; sleep 6; shot d02_isett; adb shell input tap 420 265; sleep 3; shot d03_iprof; adb shell input tap 960 265; sleep 3; shot d04_ipref
adb shell am force-stop org.grove.guard
go 0; sleep 2; shot e01_cold
echo "failures:" >> lists.txt; adb logcat -d -s GroveFail:W | grep GroveFail | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-220 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; echo "crashes: $(grep -cE 'FATAL|ANR in' log.txt)" >> lists.txt
