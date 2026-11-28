#!/bin/bash
adb install -r apk/Groveguard-*.apk
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard MANAGE_EXTERNAL_STORAGE allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 10; shot p0
adb shell am start -n org.grove.guard/.MainActivity --ei tab 7; sleep 4; shot p7
adb shell input swipe 500 1500 500 500; sleep 2; shot p7b
adb shell am start -n org.grove.guard/com.rosan.installer.ui.activity.SettingsActivity; sleep 7; shot ix
adb shell am start -n org.grove.guard/com.eyalm.adns.MainActivity; sleep 7; shot adns
adb shell input keyevent 4; sleep 1
adb shell cmd uimode night yes; sleep 2
adb shell am start -n org.grove.guard/com.rosan.installer.ui.activity.SettingsActivity; sleep 5; shot ix_dark
adb shell cmd uimode night no
adb push apk/Groveguard-*.apk /sdcard/Download/test.apk
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d content://com.android.externalstorage.documents/document/primary%3ADownload%2Ftest.apk -n org.grove.guard/.InstallActivity; sleep 12; shot inst
adb logcat -d | grep -iE "AndroidRuntime|FATAL|Exception" | tail -80 > log.txt || true
