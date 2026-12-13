#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
web() { for h in example.com wikipedia.org; do echo "$h: $(adb shell "printf 'GET / HTTP/1.1\\r\\nHost: $h\\r\\nConnection: close\\r\\n\\r\\n' | toybox nc -w 8 $h 80 2>&1 | head -1")" >> lists.txt; done; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 40
echo "-- DNS" >> lists.txt; web
for t in 0 1 2 3 7 12 13 16 17 18 19 20 21 22 23 24 0; do adb shell am start -n org.grove.guard/.MainActivity --ei tab $t; sleep 3; done
echo "-- WARP" >> lists.txt
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei warp 1; sleep 3
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 0; sleep 4
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 60; web
adb shell svc wifi disable; sleep 15; adb shell svc wifi enable; sleep 25; web
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei warp 0; sleep 3
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 0; sleep 4
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 30; web
adb shell am start -a android.intent.action.SEND -t text/plain --es android.intent.extra.TEXT "http://example.com/login" -n org.grove.guard/.CheckActivity; sleep 8
adb push "$(ls -v apk/Groveguard-*.apk | tail -1)" /sdcard/Download/test.apk; sleep 15
adb shell am start -n org.grove.guard/.MainActivity --ei tab 24; sleep 4; shot problems
adb shell input keyevent KEYCODE_HOME; sleep 10
adb logcat -d -s GroveFail:W | grep GroveFail | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn > fails.txt; echo "-- FAILURES" >> lists.txt; cat fails.txt >> lists.txt
adb logcat -d | grep -E "FATAL" -A10 | head -30 > log.txt
echo "crashes: $(grep -c FATAL log.txt)" >> lists.txt
