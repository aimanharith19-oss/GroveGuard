#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 1; sleep 8
adb shell input swipe 160 560 160 200 300; sleep 1; adb shell input swipe 160 560 160 200 300; sleep 2; shot netA
adb shell input keyevent KEYCODE_HOME; sleep 3
adb shell monkey -p org.grove.guard -c android.intent.category.LAUNCHER 1 >/dev/null; sleep 3; shot netB
adb shell input keyevent KEYCODE_APP_SWITCH; sleep 2; adb shell input keyevent KEYCODE_APP_SWITCH; sleep 3; shot netC
adb shell input tap 50 100; sleep 2; adb shell input tap 145 100; sleep 2; shot netD
echo "-- scroll smoothness (Home, Network, Activity)" >> lists.txt
adb shell dumpsys gfxinfo org.grove.guard reset >/dev/null
for x in 50 145 300; do adb shell input tap $x 100; sleep 1.5; for i in 1 2 3; do adb shell input swipe 160 560 160 160 250; sleep 0.6; adb shell input swipe 160 200 160 600 250; sleep 0.6; done; done
adb shell dumpsys gfxinfo org.grove.guard | grep -E "Total frames|Janky frames|50th|90th|95th|99th" >> lists.txt
echo "-- tab switching" >> lists.txt
adb shell dumpsys gfxinfo org.grove.guard reset >/dev/null
for i in 1 2 3; do for x in 145 300 50; do adb shell input tap $x 100; sleep 1.2; done; done
adb shell dumpsys gfxinfo org.grove.guard | grep -E "Total frames|Janky frames|50th|90th|95th|99th" >> lists.txt
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A8 | tail -40 > log.txt || true
