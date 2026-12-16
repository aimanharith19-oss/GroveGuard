#!/bin/bash
adb install -r "$(ls -v apk/Bastion-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard MANAGE_EXTERNAL_STORAGE allow || true
adb shell appops set org.grove.guard REQUEST_INSTALL_PACKAGES allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb shell am start -n org.grove.guard/.MainActivity; sleep 15
adb push "$(ls -v apk/Bastion-*.apk | tail -1)" /sdcard/Download/test.apk
adb logcat -c
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 25; shot inst1
sleep 30; shot inst2
PID=$(adb shell pidof org.grove.guard); adb shell kill -3 $PID; sleep 3
adb shell "cat /data/anr/* 2>/dev/null" | head -1 > /dev/null
adb logcat -d | grep -E "GroveFail|FATAL|AndroidRuntime|InstallActivity|ANR" | head -40 > log.txt
adb bugreport >/dev/null 2>&1 || true
adb shell "ls /data/anr/" > lists.txt 2>&1
adb logcat -d -b main | grep -A60 "\"pool\|\"main\"" | grep -E "^\"|at org.grove|at java.util.concurrent|waiting to lock|locked|held by" | head -120 >> lists.txt
