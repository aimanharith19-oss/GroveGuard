#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
web() { for h in example.com wikipedia.org; do echo "$h: $(adb shell "printf 'GET / HTTP/1.1\\r\\nHost: $h\\r\\nConnection: close\\r\\n\\r\\n' | toybox nc -w 8 $h 80 2>&1 | head -1")" >> lists.txt; done; }
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei warp 1 --ei dns_mode 1; sleep 40
web
echo "-- wifi off" >> lists.txt; adb shell svc wifi disable; sleep 15
web
echo "-- wifi on" >> lists.txt; adb shell svc wifi enable; sleep 15
web
sleep 15; echo "-- 30 s later" >> lists.txt
web
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 4; shot home
adb shell input swipe 160 560 160 160 400; sleep 2; shot home2
adb shell input swipe 160 560 160 160 400; sleep 2; shot home3
adb shell am start -n org.grove.guard/.MainActivity --ei tab 20; sleep 6; shot battery
adb shell am start -n org.grove.guard/.MainActivity --ei tab 3; sleep 4; shot act
adb shell am start -n org.grove.guard/.MainActivity --ei tab 9; sleep 4; shot net
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 6
adb shell dumpsys gfxinfo org.grove.guard reset >/dev/null
for i in 1 2 3; do for x in 145 300 50; do adb shell input tap $x 100; sleep 1.2; done; done
echo "-- tab switching smoothness" >> lists.txt
adb shell dumpsys gfxinfo org.grove.guard | grep -E "Total frames|Janky frames|50th|90th|95th|99th" >> lists.txt
adb shell input keyevent KEYCODE_HOME; sleep 30
echo "-- CPU after 30 s idle (2 samples)" >> lists.txt
adb shell top -b -n 2 -d 5 -o %CPU,TIME+,ARGS | grep -i grove >> lists.txt
adb logcat -d | grep -iE "AndroidRuntime|FATAL|GroveWARP|GroveDNS" -A8 | tail -60 > log.txt || true
