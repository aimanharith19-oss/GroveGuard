#!/bin/bash
A=org.grove.guard/.MainActivity
P=/data/data/org.grove.guard/shared_prefs/guard.xml
adb root; sleep 5; adb wait-for-device
mkdir -p rt && echo "ROUTER PAGE" > rt/index.html; sudo setsid nohup python3 -m http.server 80 --directory rt </dev/null >/dev/null 2>&1 & sleep 2
UA="Mozilla/5.0 Chrome/130 Mobile"
say() { echo "$*" >> lists.txt; }
web() { timeout 25 adb shell "(printf 'GET / HTTP/1.0\r\nHost: $1\r\n\r\n'; sleep 5) | timeout 15 nc -w 8 $1 80" 2>&1 | tail -1 | tr -d '\r' | cut -c1-80; }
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
adb install -r "$(ls -v apk/Bastion-*.apk | tail -1)"; adb logcat -c; setup
state() {
  say "tunnel address: $(adb shell ip -4 addr show 2>/dev/null | grep -A3 tun | grep inet | awk '{print $2}' | tr '\n' ' ')"
  T=$(adb shell ip -4 route show table all | grep -c throw); say "ranges left out: $T"
  for x in $1; do say "  $x -> $(adb shell ip route get $x uid 2000 2>&1 | head -1 | cut -c1-90)"; done
}
adb shell am start -n $A --ei tab 12 --ei warp 1 --ei dns_mode 1 >/dev/null; sleep 25
say "account: $(adb logcat -d -s GroveWARP:V | grep -o 'account:.*' | tail -1)"
adb shell am force-stop org.grove.guard; sleep 2
IP=$(getent ahostsv4 api.ipify.org | head -1 | cut -d' ' -f1); O=$(getent ahostsv4 checkip.amazonaws.com | head -1 | cut -d' ' -f1)
adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 12
say "== WARP tunnel up, nothing added"; state "10.0.2.2 192.168.1.1 $IP $O 1.1.1.1"
say "router: $(web 10.0.2.2)"; say "router via browser filter: $(port; prox http://10.0.2.2/)"; say "my address: $(web api.ipify.org)"
adb shell am force-stop org.grove.guard; sleep 2
adb shell "sed -i 's#</map>#<set name=\"tunnel_sites\"><string>api.ipify.org</string><string>doubleclick.net</string></set></map>#' $P"
adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 8
adb shell ping -c1 -W1 api.ipify.org >/dev/null 2>&1; sleep 7
say "== WARP tunnel up, api.ipify.org + doubleclick.net added"
N=$(adb shell ping -c1 -W1 api.ipify.org 2>&1 | grep -o '([0-9.]*)' | head -1 | tr -d '()')
state "10.0.2.2 $N $O 1.1.1.1"
say "site going around: $(web api.ipify.org)"; say "blocked name, now allowed: $(adb shell ping -c1 -W2 doubleclick.net 2>&1 | head -1)"
say "router: $(web 10.0.2.2)"
say "warp log:"; adb logcat -d -s GroveWARP:V | cut -c32-160 | tail -12 >> lists.txt
say "failures:"; adb logcat -d -s GroveFail:W | grep "GroveFail:" | grep -v "HttpsProxy\|error:1000" | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-200 | head -15 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; say "crashes: $(grep -cE 'FATAL|ANR in' log.txt)"
adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png a.png >/dev/null
sudo pkill -f http.server
