#!/bin/bash
A=org.grove.guard/.MainActivity
PK=org.grove.guard
NEW="$(ls -v apk/Bastion-*.apk | tail -1)"
perms() { adb shell pm grant $PK android.permission.POST_NOTIFICATIONS; adb shell appops set $PK ACTIVATE_VPN allow; adb shell appops set $PK MANAGE_EXTERNAL_STORAGE allow; adb shell appops set $PK REQUEST_INSTALL_PACKAGES allow; }
adb root; sleep 4; adb wait-for-device
adb shell wm size 1080x1920; adb shell wm density 420; adb shell cmd uimode night yes
shot() { adb shell screencap -p /sdcard/s.png; adb pull /sdcard/s.png "$1.png" >/dev/null; }
go() { adb shell am start -n $A --ei tab $1 >/dev/null; sleep 4; }
up() { adb shell input swipe 540 1400 540 450 500; sleep 2; }
tap() { adb shell uiautomator dump /sdcard/u.xml >/dev/null 2>&1; adb pull /sdcard/u.xml u.xml >/dev/null 2>&1; read -r X Y < <(python3 - "$1" <<'P'
import re,sys
s=open('u.xml').read()
for m in re.finditer(r'<node [^>]*>',s):
    n=m.group(0); t=re.search(r' text="([^"]*)"',n).group(1); b=re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n)
    if re.fullmatch(sys.argv[1],t): a=list(map(int,b.groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
P
); [ -n "$X" ] && adb shell input tap $X $Y || echo "no button: $1" >> lists.txt; sleep 2; }
# two empty test apps: one that matches the blocked-for-good rule, one that doesn't
BT=$(ls -d $ANDROID_HOME/build-tools/* | sort -V | tail -1); PJ=$(ls -d $ANDROID_HOME/platforms/android-3[0-9]* | sort -V | tail -1)/android.jar
keytool -genkeypair -keystore t.p12 -storetype PKCS12 -storepass testtest -alias t -keyalg RSA -dname CN=t >/dev/null 2>&1
for p in eu.kanade.tachiyomi.dummy com.example.control com.example.installme; do
  echo "<manifest xmlns:android='http://schemas.android.com/apk/res/android' package='$p' android:versionCode='1' android:versionName='1'><uses-sdk android:minSdkVersion='26' android:targetSdkVersion='34'/><uses-permission android:name='android.permission.INTERNET'/><application android:label='${p##*.}' android:hasCode='false'/></manifest>" > AndroidManifest.xml
  $BT/aapt2 link -I $PJ --manifest AndroidManifest.xml -o $p.apk && $BT/apksigner sign --ks t.p12 --ks-pass pass:testtest $p.apk
done
# --- old version with every removed feature switched on, then update
adb install -r old.apk; perms; go 0; adb shell am start -n $PK/.installer.ui.activity.SettingsActivity >/dev/null; sleep 6
adb shell am force-stop $PK; D=/data/data/$PK
adb pull $D/shared_prefs/guard.xml guard.xml
python3 - <<'P'
s=open('guard.xml').read(); add='''<boolean name="ld_installs" value="true" /><boolean name="ld_overlay" value="true" /><boolean name="ld_sms" value="true" /><boolean name="fw_on" value="true" /><set name="fw_applied"><string>com.android.chrome</string></set><set name="bg_restricted"><string>com.android.chrome</string></set></map>'''
open('guard.xml','w').write(s.replace('</map>',add))
P
O=$(adb shell stat -c %u:%g $D/shared_prefs/guard.xml); adb push guard.xml $D/shared_prefs/guard.xml; adb shell chown $O $D/shared_prefs/guard.xml; adb shell restorecon $D/shared_prefs/guard.xml
for f in $(adb shell "ls $D/files/datastore/*.preferences_pb"); do f=$(echo $f | tr -d '\r'); echo "store $f" >> lists.txt; adb pull $f ds.pb
python3 - <<'P'
k=b'authorizer'; v=b'shizuku'; val=bytes([0x2a,len(v)])+v; e=bytes([0x0a,len(k)])+k+bytes([0x12,len(val)])+val
open('ds.pb','ab').write(bytes([0x0a,len(e)])+e)
P
adb push ds.pb $f; adb shell chown $O $f; adb shell restorecon $f; done
for f in $(adb shell "ls $D/databases/*.db $D/databases/installer* 2>/dev/null" | sort -u); do f=$(echo $f | tr -d '\r'); case $f in *-wal|*-shm) continue;; esac; adb shell "sqlite3 $f \"update config set authorizer='shizuku'; select 'profiles set to shizuku: '||count(*) from config;\"" >> lists.txt 2>&1; adb shell "chown $O $f*"; done
adb logcat -c; adb install -r "$NEW" >> lists.txt; perms
go 0; sleep 4; shot a1_home; up; shot a2_home; up; shot a3_home
echo "prefs left:" >> lists.txt; adb shell "grep -oE 'name=\"(ld_|fw_|bg_|shizuku|scan_app|apps_f)[a-z_]*\"' $D/shared_prefs/guard.xml" >> lists.txt
go 1; shot b1_net; go 2; sleep 3; shot b2_apps; adb shell input tap 540 1000; sleep 2; shot b3_appdialog; adb shell input keyevent KEYCODE_BACK; sleep 1
go 20; shot b4_battery; go 13; shot b5_pdns; adb shell input keyevent KEYCODE_BACK; sleep 1; go 7; shot c1_set; up; shot c2_set; up; shot c3_set
adb shell am force-stop $PK; adb shell am start -n $PK/.installer.ui.activity.SettingsActivity >/dev/null; sleep 7; shot d1_inst; adb shell input tap 540 420; sleep 3; shot d2_priv; adb shell input keyevent KEYCODE_BACK; sleep 1; adb shell input tap 945 1830; sleep 3; shot d3_pref
# --- install an app through Bastion, without Shizuku
adb push com.example.installme.apk /sdcard/Download/ >/dev/null
adb shell am start -a android.intent.action.VIEW -t application/vnd.android.package-archive -d file:///sdcard/Download/com.example.installme.apk -n $PK/.InstallActivity >/dev/null; sleep 14; shot e1_inst; tap "Install"; sleep 5; shot e2_inst; tap "(?i)install|update"; sleep 6; shot e3_inst
echo "installed through Bastion: $(adb shell pm list packages com.example.installme)" >> lists.txt; adb shell input keyevent KEYCODE_HOME
# --- blocked for good, while the DNS filter runs
adb install eu.kanade.tachiyomi.dummy.apk; adb install com.example.control.apk
uid() { adb shell pm list packages -U $1 | sed 's/.*uid://' | tr -d '\r'; }
look() { adb shell "su $1,$1,3003 ping -c1 -W2 $2 2>&1" | head -1 | cut -c1-90; }
T=$(uid eu.kanade.tachiyomi.dummy); C=$(uid com.example.control)
echo "filter off  tachiyomi: $(look $T example.org)" >> lists.txt
adb shell am start -n $A --ei tab 12 --ei dns_mode 1 >/dev/null; sleep 50; shot f1_dns
for h in wikipedia.org github.com; do echo "filter on   tachiyomi $h: $(look $T $h)" >> lists.txt; echo "filter on   control   $h: $(look $C $h)" >> lists.txt; done
go 3; sleep 2; shot f2_activity; go 0; shot f3_home
echo "failures:" >> lists.txt; adb logcat -d -s GroveFail:W | grep "GroveFail:" | sed 's/^.*GroveFail: //' | sort | uniq -c | sort -rn | cut -c1-220 | head -20 >> lists.txt
adb logcat -d | grep -E "FATAL|ANR in" -A12 | head -40 > log.txt; echo "crashes: $(grep -cE 'FATAL|ANR in' log.txt)" >> lists.txt
