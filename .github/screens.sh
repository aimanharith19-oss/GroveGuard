#!/bin/bash
A=org.grove.guard/.MainActivity
P=/data/data/org.grove.guard/shared_prefs/guard.xml
adb root; sleep 5; adb wait-for-device
mkdir -p rt && echo "ROUTER PAGE" > rt/index.html; (cd rt && sudo python3 -m http.server 80 >/dev/null 2>&1 &) ; sleep 2
UA="Mozilla/5.0 Chrome/130 Mobile"
say() { echo "$*" >> lists.txt; }
web() { adb shell "printf 'GET / HTTP/1.0\r\nHost: $1\r\n\r\n' | timeout 12 nc -w 8 $1 80" 2>&1 | tail -1 | tr -d '\r' | cut -c1-80; }
port() { X=$(adb shell netstat -tlnp 2>/dev/null | grep -i grove | grep 127.0.0.1 | sed 's/.*127.0.0.1:\([0-9]*\).*/\1/' | head -1); adb forward tcp:8899 tcp:$X >/dev/null; }
prox() { curl -s -m 20 -A "$UA" -x http://127.0.0.1:8899 "$1" 2>&1 | head -c 90 | tr '\n' ' '; echo " (curl $?)"; }
setup() {
  adb shell pm grant org.grove.guard android.permission.POST_NOTIFICATIONS; adb shell appops set org.grove.guard ACTIVATE_VPN allow
  adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 6
  adb shell am force-stop org.grove.guard; sleep 1
  adb shell "grep -q https_filter $P || sed -i 's#</map>#<boolean name=\"https_filter\" value=\"true\" /></map>#' $P"
  adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 35; port
}
checks() {
  say "router, direct: $(web 10.0.2.2)"
  say "router, browser with HTTPS filter: $(prox http://10.0.2.2/)"
  say "my address, direct: $(web api.ipify.org)"
}
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png $1.png >/dev/null; }
say "runner address: $(curl -s -m 10 http://api.ipify.org)"
warp() { adb shell am start -n $A --ei tab 12 --ei warp $1 --ei dns_mode 1 >/dev/null; sleep 5; adb shell am force-stop org.grove.guard; sleep 1; adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 45; port; }
if [ -f old.apk ]; then adb install -r old.apk; setup; say "== 4.0.5"; checks; warp 1; say "== 4.0.5 + WARP"; checks; warp 0; fi
adb install -r "$(ls -v apk/Bastion-*.apk | tail -1)"; adb logcat -c; setup
say "== new"; checks
say "blocked name: $(adb shell ping -c1 -W2 doubleclick.net 2>&1 | head -1)"
adb shell wm size 1080x1920; adb shell wm density 420
adb shell am start -n $A --ei tab 17 >/dev/null; sleep 5; shot a1_apps
tap() { adb shell uiautomator dump /sdcard/u.xml >/dev/null; B=$(adb shell cat /sdcard/u.xml | tr '>' '\n' | grep -m1 "text=\"$1\"" | grep -o 'bounds="[^"]*"' | grep -o '[0-9]*' | tr '\n' ' '); set -- $B; adb shell input tap $((($1+$3)/2)) $((($2+$4)/2)); }
tap Websites; sleep 3; shot a2_web
warp 1; say "== new + WARP"; checks
adb shell am start -n $A --ei tab 17 >/dev/null; sleep 4; tap Websites; sleep 3
tap "example.com or 192.168.1.1"; sleep 2; adb shell input text "https://api.ipify.org/,doubleclick.net,bad!"; sleep 1; adb shell input keyevent KEYCODE_BACK; sleep 2; tap Add; sleep 2; shot a3_added; sleep 12
say "== new + WARP, api.ipify.org + doubleclick.net tunneled"; checks
say "other site still through WARP: $(web checkip.amazonaws.com)"
say "blocked name now allowed: $(adb shell ping -c1 -W2 doubleclick.net 2>&1 | head -1)"
say "routes:"; T=$(adb shell ip link | grep -o 'tun[0-9]*' | head -1); adb shell ip route show table $T | cut -c1-90 >> lists.txt
adb shell am start -n $A --ei tab 1 >/dev/null; sleep 4; adb shell input swipe 540 1450 540 450 500; sleep 2; shot a4_net
say "failures:"; adb logcat -d -s GroveFail:W | grep GroveFail | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-200 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; say "crashes: $(grep -cE 'FATAL|ANR in' log.txt)"
