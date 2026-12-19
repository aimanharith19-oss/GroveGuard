#!/bin/bash
adb install -r "$(ls -v apk/Bastion-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
web() { for h in example.com wikipedia.org; do echo "$h: $(adb shell "printf 'GET / HTTP/1.1\\r\\nHost: $h\\r\\nConnection: close\\r\\n\\r\\n' | toybox nc -w 8 $h 80 2>&1 | head -1")" >> lists.txt; done; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 40; web
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei warp 1; sleep 3
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 0; sleep 4
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 50; web
adb shell svc wifi disable; sleep 15; adb shell svc wifi enable; sleep 25; web
for t in 0 1 3 7 23 24; do adb shell am start -n org.grove.guard/.MainActivity --ei tab $t; sleep 3; done
echo "-- FAILURES" >> lists.txt
adb logcat -d -s GroveFail:W | grep GroveFail | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn >> lists.txt
adb logcat -d | grep -E "FATAL|NetworkOnMainThread" -A6 | head -20 > log.txt; echo "crashes: $(grep -c FATAL log.txt)" >> lists.txt
touch none.png
