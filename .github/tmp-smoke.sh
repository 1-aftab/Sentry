P=com.aesterisks.sentry; exec > >(tee result.txt) 2>&1
shot(){ adb exec-out screencap -p > "docs/screenshots/$1.png"; }
tap(){ # tap element by exact text
  adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml u.xml >/dev/null
  xy=$(python3 - "$1" <<'P'
import re,sys
s=open('u.xml').read()
for n in re.findall(r'<node [^>]*>',s):
    if f'text="{sys.argv[1]}"' in n:
        a=list(map(int,re.search(r'bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',n).groups())); print((a[0]+a[2])//2,(a[1]+a[3])//2); break
P
)
  echo "tap '$1' -> ${xy:-NOT FOUND}"; [ -n "$xy" ] && adb shell input tap $xy; sleep 3; }
texts(){ adb shell uiautomator dump /sdcard/u.xml >/dev/null; adb pull /sdcard/u.xml u.xml >/dev/null; grep -oE ' text="[^"]+"' u.xml | tr '\n' ' '; echo; }
info(){ adb shell dumpsys package $P | grep -E "versionName|versionCode|firstInstallTime|lastUpdateTime|targetSdk" | sort -u; }
adb logcat -c
echo "== install 1.5.0"; adb install old.apk; info
adb shell pm grant $P android.permission.RECORD_AUDIO
adb shell pm grant $P android.permission.POST_NOTIFICATIONS
adb shell am start -W -n $P/.MainActivity; sleep 8
texts; shot chat
tap Replies; texts; tap Resume; echo "-- after Resume:"; texts; shot replies
tap Voice; sleep 6; shot voice; tap Stats; shot stats
tap Settings; shot settings; tap "AI & Personality"; tap "AI &amp; Personality"; shot ai; adb shell input keyevent 4
echo "== update to 1.6.0 over the top"; sleep 2; adb install -r new.apk; info
adb shell am start -W -n $P/.MainActivity; sleep 6
tap Replies; echo "-- after update:"; texts; tap Stats; texts
echo "== crashes"; adb logcat -d | grep -E "FATAL EXCEPTION|AndroidRuntime: |ANR in" | head -40; echo "== end"
adb shell dumpsys activity services $P | grep -E "ServiceRecord|isForeground" | head
adb shell pidof $P
exit 0
