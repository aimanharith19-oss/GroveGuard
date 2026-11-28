#!/bin/bash
adb install -r apk/Groveguard-*.apk
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell pm grant org.grove.guard android.permission.WRITE_SECURE_SETTINGS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 10
echo "vpn: $(adb shell dumpsys activity services org.grove.guard | grep -c 'Dns\$Service')" > lists.txt
echo "ping filter only: $(adb shell ping -c 1 -W 5 example.com 2>&1 | head -1)" >> lists.txt
adb shell settings put global private_dns_specifier dns.adguard-dns.com
adb shell settings put global private_dns_mode hostname; sleep 6
echo "mode after: $(adb shell settings get global private_dns_mode)" >> lists.txt
sleep 15
echo "ping both: $(adb shell ping -c 1 -W 5 example.com 2>&1 | head -1)" >> lists.txt
echo "ping both 2: $(adb shell ping -c 1 -W 5 google.com 2>&1 | head -1)" >> lists.txt
adb shell am force-stop org.grove.guard; adb shell settings put global private_dns_mode opportunistic; sleep 5
echo "ping no vpn: $(adb shell ping -c 1 -W 5 example.com 2>&1 | head -1)" >> lists.txt
adb shell am start -n org.grove.guard/.MainActivity --ei tab 13; sleep 5; shot pd
adb shell am start -n org.grove.guard/.MainActivity --ei tab 3; sleep 5; shot act
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A14 | tail -60 > log.txt || true
