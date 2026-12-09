#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 40
for h in doubleclick.net googleadservices.com ads.tiktok.com wikipedia.org example.org graph.facebook.com; do adb shell ping -c1 -W2 $h >/dev/null 2>&1; done
adb shell am start -n org.grove.guard/.MainActivity --ei tab 23; sleep 6; shot st1
adb shell input swipe 160 560 160 100 300; sleep 2; shot st2
adb shell input swipe 160 560 160 100 300; sleep 2; shot st3
adb shell input swipe 160 560 160 100 300; sleep 2; shot st4
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A8 | grep grove | tail -20 > log.txt; echo ok > lists.txt
