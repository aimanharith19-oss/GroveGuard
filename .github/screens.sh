#!/bin/bash
adb install -r apk/Groveguard-*.apk
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard MANAGE_EXTERNAL_STORAGE allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 9; shot h1
adb shell input swipe 500 1600 500 500; sleep 2; shot h2
adb shell am start -n org.grove.guard/.MainActivity --ei tab 7; sleep 4; shot s1
adb shell input tap 540 330; sleep 1; adb shell input text dns; sleep 3; shot s2
adb shell input keyevent 4; adb shell input keyevent 4; sleep 1
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 3
adb shell input swipe 900 1200 100 1200; sleep 4; shot n1
adb shell input keyevent 3; sleep 1
adb push apk/Groveguard-*.apk /sdcard/Download/test.apk
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 1; shot i0; sleep 12; shot i1
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A14 | tail -60 > log.txt || true
touch lists.txt
