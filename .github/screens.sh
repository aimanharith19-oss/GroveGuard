#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 40
echo "-- DNS filter" >> lists.txt
for h in wikipedia.org doubleclick.net; do echo "$h: $(adb shell ping -c1 -W3 $h 2>&1 | head -1)" >> lists.txt; done
for t in 0 1 3 7 23 22 20 21; do adb shell am start -n org.grove.guard/.MainActivity --ei tab $t; sleep 3; done; shot last
adb shell input keyevent KEYCODE_HOME; sleep 20
echo "-- CPU idle" >> lists.txt; adb shell top -b -n 2 -d 5 -o %CPU,ARGS | grep -i grove >> lists.txt
adb logcat -d | grep -E "FATAL|AndroidRuntime: " -A10 | grep -i "grove\|FATAL\|Exception" | head -30 > log.txt
echo "crashes: $(grep -c FATAL log.txt)" >> lists.txt
