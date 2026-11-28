#!/bin/bash
# check every DNS block list address
while read id url; do
  code=$(curl -sL -o /tmp/l.txt -w '%{http_code}' --max-time 60 -A Groveguard "$url"); echo "$code $(wc -l < /tmp/l.txt) $id" >> lists.txt
done < .github/dnslists-urls.txt
adb install -r apk/Groveguard-*.apk
adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS || true
adb shell pm grant org.grove.guard android.permission.WRITE_SECURE_SETTINGS || true
adb shell appops set org.grove.guard ACTIVATE_VPN allow || true
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png"; }
adb logcat -c
adb shell am start -n org.grove.guard/.MainActivity --ei tab 12 --ei dns_mode 1; sleep 8; shot dns
adb shell input swipe 500 1500 500 500; sleep 2; shot dns2
echo "always_on=$(adb shell settings get secure always_on_vpn_app)" >> lists.txt
adb shell am start -n org.grove.guard/.MainActivity --ei tab 16; sleep 4; shot l1
adb shell input swipe 500 1600 500 500; sleep 2; shot l2
adb shell input swipe 500 1600 500 500; sleep 2; shot l3
echo "before kill: $(adb shell dumpsys connectivity | grep -c 'VPN')" >> lists.txt
adb shell am force-stop org.grove.guard; sleep 3
echo "after kill: $(adb shell dumpsys activity services org.grove.guard | grep -c 'Dns\$Service')" >> lists.txt
adb shell monkey -p org.grove.guard -c android.intent.category.LAUNCHER 1; sleep 8
echo "after app start: $(adb shell dumpsys activity services org.grove.guard | grep -c 'Dns\$Service')" >> lists.txt
adb logcat -d | grep -iE "AndroidRuntime|FATAL" -A12 | tail -80 > log.txt || true
