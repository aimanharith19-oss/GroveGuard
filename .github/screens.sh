#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 12
for h in example.com doubleclick.net youtube.com facebook.com wikipedia.org github.com; do echo "$h: $(adb shell ping -c 1 -W 4 $h 2>&1 | head -1)" >> lists.txt; done
adb shell settings put global private_dns_specifier dns.google; adb shell settings put global private_dns_mode hostname; sleep 2
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 4; shot home
adb shell input swipe 160 560 160 160 400; sleep 2; shot home2
adb shell am start -n org.grove.guard/.MainActivity --ei tab 1; sleep 4; shot net
adb shell input swipe 160 560 160 160 400; sleep 2; shot net2
adb logcat -d | grep -iE "AndroidRuntime|FATAL|GroveHTTPS" -A14 | tail -60 > log.txt || true
