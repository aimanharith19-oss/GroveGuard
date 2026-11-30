#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei warp 1 --ei dns_mode 1; sleep 50
for h in example.com doubleclick.net wikipedia.org; do echo "$h: $(adb shell ping -c 1 -W 5 $h 2>&1 | grep -E 'received|unknown' | tr '\n' ' ')" >> lists.txt; done
echo "-- wifi off" >> lists.txt; adb shell svc wifi disable; sleep 15
for h in example.com wikipedia.org; do echo "$h: $(adb shell ping -c 1 -W 5 $h 2>&1 | grep -E 'received|unknown' | tr '\n' ' ')" >> lists.txt; done
echo "-- wifi on" >> lists.txt; adb shell svc wifi enable; sleep 15
for h in example.com github.com; do echo "$h: $(adb shell ping -c 1 -W 5 $h 2>&1 | grep -E 'received|unknown' | tr '\n' ' ')" >> lists.txt; done
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 4; shot home
adb shell input swipe 160 560 160 160 400; sleep 2; shot home2
adb shell input swipe 160 560 160 160 400; sleep 2; shot home3
adb shell am start -n org.grove.guard/.MainActivity --ei tab 20; sleep 6; shot battery
adb shell am start -n org.grove.guard/.MainActivity --ei tab 3; sleep 4; shot act
adb shell am start -n org.grove.guard/.MainActivity --ei tab 9; sleep 4; shot net
adb logcat -d | grep -iE "AndroidRuntime|FATAL|GroveWARP" -A8 | tail -60 > log.txt || true
