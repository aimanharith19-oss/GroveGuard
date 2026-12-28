#!/bin/bash
A=org.grove.guard/.MainActivity
PK=org.grove.guard
adb install -r "$(ls -v apk/Bastion-*.apk | tail -1)"
adb shell pm grant $PK android.permission.POST_NOTIFICATIONS; adb shell appops set $PK ACTIVATE_VPN allow; adb shell appops set $PK MANAGE_EXTERNAL_STORAGE allow
adb shell wm size 1080x1920; adb shell wm density 420
adb shell cmd uimode night yes
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png" >/dev/null; }
go() { adb shell am start -n $A --ei tab $1 >/dev/null; sleep 4; }
up() { adb shell input swipe 540 1400 540 450 500; sleep 2; }
adb logcat -c
go 12; adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 28
for h in doubleclick.net googleadservices.com ads.tiktok.com example.org wikipedia.org doubleclick.net; do adb shell ping -c1 -W1 $h >/dev/null 2>&1; done
shot a0_dns
go 0; shot a1_home; up; shot a2_home; up; shot a3_home; up; shot a4_home
adb shell input tap 405 1830; sleep 3; shot a5_net
go 2; sleep 2; shot b1_apps; go 3; shot b2_act; adb shell input tap 540 1300; sleep 2; shot b3_dlg; adb shell input keyevent KEYCODE_BACK; sleep 1
go 7; shot b4_set; go 23; shot b5_stats; up; shot b6_stats
go 17; shot c1_tun; go 18; shot c2_fw; go 22; shot c3_rules
adb push "$(ls -v apk/Bastion-*.apk | tail -1)" /sdcard/Download/test.apk >/dev/null
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n $PK/.InstallActivity >/dev/null; sleep 14; shot c4_inst
adb shell input keyevent KEYCODE_BACK; sleep 2; adb shell am force-stop $PK
adb shell am start -n $PK/.installer.ui.activity.SettingsActivity >/dev/null; sleep 7; shot c5_inst; adb shell input tap 945 1830; sleep 3; shot c6_ipref
adb shell am force-stop $PK; adb shell cmd uimode night no; sleep 2
go 0; shot d1_light; up; up; shot d2_light; go 7; shot d3_light; go 23; shot d4_light; go 3; shot d5_light
adb shell am force-stop $PK; adb shell am start -n $PK/.installer.ui.activity.SettingsActivity >/dev/null; sleep 7; shot d6_light
adb shell cmd uimode night yes; adb shell am force-stop $PK; go 0
# how smooth: walk through the pages and count slow frames
adb shell dumpsys gfxinfo $PK reset >/dev/null
for x in 405 675 945 135 405 135; do adb shell input tap $x 1830; sleep 1; adb shell input swipe 540 1400 540 600 250; sleep 1; done
echo "frames:" >> lists.txt; adb shell dumpsys gfxinfo $PK | grep -E "Total frames|Janky frames:|50th|90th|95th" >> lists.txt
adb shell screenrecord --time-limit 9 --bit-rate 12000000 /sdcard/v.mp4 & sleep 1.5
adb shell input tap 405 1830; sleep 1.5; adb shell input tap 975 130; sleep 1.5; adb shell input keyevent KEYCODE_BACK; sleep 1.2; adb shell input tap 135 1830; sleep 4
adb pull /sdcard/v.mp4 v.mp4 >/dev/null; ffmpeg -v error -i v.mp4 -vf "fps=20,scale=216:-1,tile=12x6" -frames:v 1 e1_motion.png || echo "no ffmpeg" >> lists.txt
echo "failures:" >> lists.txt; adb logcat -d -s GroveFail:W | grep "GroveFail:" | grep -v "HttpsProxy" | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-220 | head -20 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; echo "crashes: $(grep -cE 'FATAL|ANR in' log.txt)" >> lists.txt
