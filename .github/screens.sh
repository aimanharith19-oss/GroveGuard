#!/bin/bash
adb install -r apk/Groveguard-*.apk
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard MANAGE_EXTERNAL_STORAGE allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 10; shot m0
adb shell am start -n org.grove.guard/org.grove.guard.installer.ui.activity.SettingsActivity; sleep 8; shot ix
adb shell input keyevent 4; sleep 1
adb shell input keyevent 3; sleep 1
adb push apk/Groveguard-*.apk /sdcard/Download/test.apk
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 3; shot i0; sleep 10; shot i1
adb shell am start -a android.intent.action.DELETE -d package:com.android.chrome; sleep 4; shot u1
adb shell am start -n org.grove.guard/.MainActivity --ei tab 3; sleep 4; shot act
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A14 | tail -80 > log.txt || true
touch lists.txt
