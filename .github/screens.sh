#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
web() { for h in example.com wikipedia.org; do echo "$h: $(adb shell "printf 'GET / HTTP/1.1\\r\\nHost: $h\\r\\nConnection: close\\r\\n\\r\\n' | toybox nc -w 8 $h 80 2>&1 | head -1")" >> lists.txt; done; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 40
echo "-- DNS filter" >> lists.txt; web; web
for h in doubleclick.net googleadservices.com; do echo "$h: $(adb shell ping -c1 -W2 $h 2>&1 | head -1)" >> lists.txt; done
adb shell input keyevent KEYCODE_HOME; sleep 60
echo "-- CPU idle (2 samples)" >> lists.txt
adb shell top -b -n 2 -d 5 -o %CPU,TIME+,ARGS | grep -i grove >> lists.txt
adb logcat -d | grep -iE "AndroidRuntime|FATAL|GroveDNS" -A8 | grep -v "RuntimeInit\|nativeloader\|Monkey" | tail -30 > log.txt || true
touch none.png
