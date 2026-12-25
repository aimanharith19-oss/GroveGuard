#!/bin/bash
A=org.grove.guard/.MainActivity
adb root; sleep 5; adb wait-for-device
run() {
  echo "=== $1" >> lists.txt
  adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS; adb shell appops set org.grove.guard ACTIVATE_VPN allow
  P=/data/data/org.grove.guard/shared_prefs/guard.xml
  adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 6
  if ! adb shell "grep -q https_filter $P"; then
    adb shell am force-stop org.grove.guard; sleep 1
    adb shell "sed -i 's#</map>#<boolean name=\"https_filter\" value=\"true\" /></map>#' $P"
  fi
  adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 40
  port
  adb exec-out cat /data/data/org.grove.guard/files/https/ca.der > ca.der; openssl x509 -inform der -in ca.der -out ca.pem
  timeout 240 python3 .github/proxytest.py >> lists.txt 2>&1
}
port() { X=$(adb shell netstat -tlnp 2>/dev/null | grep -i grove | grep 127.0.0.1 | sed 's/.*127.0.0.1:\([0-9]*\).*/\1/' | head -1); echo "proxy port $X" >> lists.txt; adb forward tcp:8899 tcp:$X; }
git fetch -q --depth 1 origin 2>/dev/null
adb install -r "$(ls -v apk/Bastion-*.apk | tail -1)"; adb logcat -c; run new
echo "-- restarted" >> lists.txt
adb shell am force-stop org.grove.guard; sleep 2; adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 15; port
adb shell am start -n $A --ei tab 8 >/dev/null; sleep 4; adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png a.png >/dev/null
adb logcat -d -s GroveHTTPS:I | grep "refused:\|hung up:" | cut -c30-230 >> lists.txt
echo "failures:" >> lists.txt; adb logcat -d -s GroveFail:W | grep GroveFail | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-200 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; echo "crashes: $(grep -cE 'FATAL|ANR in' log.txt)" >> lists.txt
