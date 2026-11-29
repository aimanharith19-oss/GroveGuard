#!/bin/bash
adb install -r "$(ls -v apk/Groveguard-*.apk | tail -1)"
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei warp 1 --ei dns_mode 1; sleep 30
adb shell ip route get 1.1.1.1 >> lists.txt 2>&1
for h in 1.1.1.1 example.com doubleclick.net wikipedia.org; do echo "$h: $(adb shell ping -c 2 -W 5 $h 2>&1 | grep -E 'PING|received|unknown' | tr '\n' ' ')" >> lists.txt; done
adb shell am start -n org.grove.guard/.MainActivity --ei tab 1; sleep 4; shot net
adb shell input swipe 160 560 160 160 400; sleep 2; shot net2
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 4; shot home
adb shell input swipe 160 560 160 200 400; sleep 2; shot home2
adb logcat -d | grep -iE "AndroidRuntime|FATAL|GroveWARP|GroveDNS" -A8 | tail -60 > log.txt || true
adb shell am start -n org.grove.guard/org.grove.guard.installer.ui.activity.SettingsActivity; sleep 5; shot ix1
adb shell input swipe 160 560 160 160 400; sleep 2; shot ix2
adb shell input tap 160 300; sleep 3; shot ix3
