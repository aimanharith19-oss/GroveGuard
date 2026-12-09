#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb shell am start -n org.grove.guard/.MainActivity --ei tab 22; sleep 8; shot rules
adb shell am start -n org.grove.guard/.MainActivity --ei tab 1; sleep 4; adb shell input swipe 160 560 160 100 300; sleep 2; shot net
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A8 | tail -30 > log.txt; echo ok > lists.txt
