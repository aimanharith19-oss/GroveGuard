#!/bin/bash
adb install -r apk/Groveguard-*.apk
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 8
adb shell input swipe 500 1500 500 300; sleep 2; shot d1
adb shell am start -n org.grove.guard/.MainActivity --ei tab 17; sleep 6; shot b1
adb shell input tap 540 1350; sleep 4; shot b2
echo "vpn: $(adb shell dumpsys activity services org.grove.guard | grep -c 'Dns\$Service')" > lists.txt
adb shell dumpsys connectivity | grep -i 'disallowed\|UidRange' | head -5 >> lists.txt
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A12 | tail -60 > log.txt || true
