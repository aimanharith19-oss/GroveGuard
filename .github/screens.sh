#!/bin/bash
adb install -r apk/Groveguard-*.apk
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell pm grant org.grove.guard android.permission.WRITE_SECURE_SETTINGS || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 9
adb shell input swipe 500 1600 500 600; sleep 2; shot p0
for t in 13 15 14; do adb shell am start -n org.grove.guard/.MainActivity --ei tab $t; sleep 4; shot p$t; done
adb shell am start -n org.grove.guard/.MainActivity --ei tab 13; sleep 3
adb shell input swipe 500 1600 500 400; sleep 2; shot p13b
adb shell cmd statusbar expand-settings; sleep 2; shot qs; adb shell cmd statusbar collapse
adb shell am start -n org.grove.guard/.MainActivity --ei tab 3; sleep 4; shot act
adb push apk/Groveguard-*.apk /sdcard/Download/test.apk
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 12; shot inst
adb shell input swipe 500 1600 500 300; sleep 2; shot inst2
adb shell input swipe 500 1600 500 300; sleep 2; shot inst3
adb shell am start -a android.intent.action.DELETE -d package:com.android.chrome -n org.grove.guard/.UninstallActivity; sleep 4; shot un
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A12 | tail -80 > log.txt || true
