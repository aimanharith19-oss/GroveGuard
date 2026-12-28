#!/bin/bash
A=org.grove.guard/.MainActivity
PK=org.grove.guard
(sudo apt-get update -qq; sudo apt-get install -y -qq ffmpeg) >/dev/null 2>&1
NEW="$(ls -v apk/Bastion-*.apk | tail -1)"
perms() { adb shell pm grant $PK android.permission.POST_NOTIFICATIONS; adb shell appops set $PK ACTIVATE_VPN allow; adb shell appops set $PK MANAGE_EXTERNAL_STORAGE allow; }
adb shell wm size 1080x1920; adb shell wm density 420
adb shell cmd uimode night yes
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png" >/dev/null; }
go() { adb shell am start -n $A --ei tab $1 >/dev/null; sleep 4; }
up() { adb shell input swipe 540 1400 540 450 500; sleep 2; }
smooth() {
  go 12; adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 45; adb shell am force-stop $PK; go 0; sleep 20
  for x in 405 675 945 135; do adb shell input tap $x 1830; sleep 1.5; done
  adb shell dumpsys gfxinfo $PK reset >/dev/null
  for r in 1 2 3; do for x in 405 675 945 135; do adb shell input tap $x 1830; sleep 1; adb shell input swipe 540 1400 540 600 250; sleep 1; done; done
  echo "$1" >> lists.txt; adb shell dumpsys gfxinfo $PK | grep -E "Total frames|Janky frames:|50th perc|90th perc|95th perc" >> lists.txt
}
adb install -r old.apk; perms; smooth "4.1.0"; adb uninstall $PK
adb install -r "$NEW"; perms; adb logcat -c; smooth "new"
for h in doubleclick.net googleadservices.com ads.tiktok.com; do adb shell ping -c1 -W1 $h >/dev/null 2>&1; done
go 0; adb shell input swipe 540 600 540 1500 200; sleep 2; up; shot a1_home; up; up; shot a2_home; go 1; shot a3_net; go 18; shot a4_fw; go 23; shot a5_stats
adb push "$NEW" /sdcard/Download/test.apk >/dev/null
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n $PK/.InstallActivity >/dev/null; sleep 14; shot a6_inst
adb shell am force-stop $PK; adb shell am start -n $PK/.installer.ui.activity.SettingsActivity >/dev/null; sleep 7; shot b1_inst; adb shell input tap 945 1830; sleep 3; shot b2_ipref
adb shell am force-stop $PK; go 0; adb shell am start -n $A --ei tab 7 >/dev/null; sleep 4; up; up; shot b3_theme; adb shell input keyevent KEYCODE_BACK; sleep 2
adb shell am force-stop $PK; go 0; sleep 3
adb shell screenrecord --time-limit 10 --bit-rate 12000000 /sdcard/v.mp4 & sleep 2
adb shell input tap 405 1830; sleep 1.2; adb shell input tap 975 130; sleep 1.2; adb shell input keyevent KEYCODE_BACK; sleep 1.2; adb shell input tap 850 700; sleep 5
adb pull /sdcard/v.mp4 v.mp4 >/dev/null; ffmpeg -v error -y -i v.mp4 -vf "mpdecimate,fps=24,mpdecimate,scale=216:-1,tile=14x5" -frames:v 1 motion.png
echo "failures:" >> lists.txt; adb logcat -d -s GroveFail:W | grep "GroveFail:" | grep -v "HttpsProxy" | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-220 | head -20 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; echo "crashes: $(grep -cE 'FATAL|ANR in' log.txt)" >> lists.txt
