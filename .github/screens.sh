#!/bin/bash
adb install -r apk/Groveguard-*.apk
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell appops set org.grove.guard MANAGE_EXTERNAL_STORAGE allow || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb shell am start -n org.grove.guard/.MainActivity --ei tab 0; sleep 9; shot p0
for t in 2 3 7 9 10 12; do adb shell am start -n org.grove.guard/.MainActivity --ei tab $t; sleep 4; shot p$t; done
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 6; shot dns_on
sleep 5; adb shell dumpsys connectivity | grep -iE "VPN|tun0" | head -8
adb shell ping -c 1 example.com || true
adb shell nslookup doubleclick.net 2>&1 | head -3 || true
adb shell ping -c 1 doubleclick.net || true
adb shell ping -c 1 www.google.com || true
sleep 3
adb shell am start -n org.grove.guard/.MainActivity --ei tab 3; sleep 4; shot act
adb push apk/Groveguard-*.apk /sdcard/Download/test.apk
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/test.apk -n org.grove.guard/.InstallActivity; sleep 12; shot inst
adb logcat -d | grep -iE "AndroidRuntime|FATAL|GroveDNS|VpnService|Vpn" | tail -60 > log.txt || true
