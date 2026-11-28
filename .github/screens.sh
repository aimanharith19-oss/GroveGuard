#!/bin/bash
adb install -r apk/Groveguard-*.apk
adb shell appops set org.grove.guard MANAGE_EXTERNAL_STORAGE allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell input keyevent 3; sleep 2
adb push apk/Groveguard-*.apk /sdcard/Download/test.apk
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 1; shot i0; sleep 10; shot i1
adb shell input swipe 500 1500 500 400; sleep 2; shot i2
adb shell input keyevent 4; sleep 2
adb shell am start -a android.intent.action.DELETE -d package:com.android.chrome -n org.grove.guard/.UninstallActivity; sleep 3; shot u1
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A12 | tail -60 > log.txt || true
touch lists.txt
