#!/bin/bash
adb install -r apk/Groveguard-*.apk
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 10
for h in example.com google.com doubleclick.net pornhub.com; do echo "$h: $(adb shell ping -c 1 -W 4 $h 2>&1 | head -1)" >> lists.txt; done
sleep 3
adb shell am start -n org.grove.guard/.MainActivity --ei tab 3; sleep 4
adb shell input tap 100 330; sleep 3; shot act
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A14 | tail -60 > log.txt || true
