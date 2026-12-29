#!/usr/bin/env python3
"""1.9.0 -> 2.0.0 -> 2.0.1 on a real emulator: two updates in a row, nothing lost, and then the
plan filter, which is the only new reply rule in 2.0.1."""
import json, os, re, shutil, sqlite3, subprocess, sys, time

P = "com.aesterisks.sentry"
DB = "/data/data/%s/databases/sentry_activity.db" % P
XML = "/data/data/%s/shared_prefs/sentry_prefs.xml" % P
fails = []
checks = 0


def sh(cmd):
    return subprocess.run(cmd, shell=True, capture_output=True, text=True).stdout


DEVICE_COMMANDS = {"install", "uninstall", "push", "pull", "exec-out", "logcat", "devices", "wait-for-device",
                   "shell", "root", "unroot", "reboot", "emu", "forward", "kill-server", "start-server", "sideload"}


def adb(*args):
    """Runs a command on the phone, or an adb command like install when it is one of those.
    Every call survives a dropped connection: an emulator that comes back is not a failure."""
    cmd = " ".join(args)
    if cmd.split(" ")[0] not in DEVICE_COMMANDS:
        cmd = "shell " + cmd
    cmd = "adb " + cmd
    for _ in range(4):
        out = sh(cmd + " 2>&1")
        if "error: device" not in out and "device offline" not in out and "no devices" not in out:
            return out
        sh("adb wait-for-device")
        time.sleep(5)
    print("adb lost the device:", cmd, flush=True)
    return ""


def check(name, ok, info=""):
    global checks
    checks += 1
    print(("PASS " if ok else "FAIL ") + name, "" if ok else info, flush=True)
    if not ok:
        fails.append(name)
        # A workflow command becomes an annotation: the only part of this log the API can show us
        # when artifacts cannot be downloaded.
        line = " ".join(str(info).split())[:300]
        print("::warning::FAIL %s :: %s" % (name, line), flush=True)


def wait(fn, secs=60):
    end = time.time() + secs
    while time.time() < end:
        try:
            if fn():
                return True
        except Exception:
            pass
        time.sleep(2)
    return False


# ---------------------------------------------------------------- the database

def db(query):
    last = ""
    for _ in range(6):
        sh("adb exec-out run-as %s cat databases/sentry_activity.db > /tmp/d.db 2>/dev/null" % P)
        sh("adb exec-out run-as %s cat databases/sentry_activity.db-wal > /tmp/d.db-wal 2>/dev/null" % P)
        try:
            con = sqlite3.connect("/tmp/d.db")
            rows = con.execute(query).fetchall()
            con.close()
            return rows
        except sqlite3.Error as e:
            time.sleep(2)
            last = str(e)
    print("db retry", last, flush=True)
    return []


def count(q):
    r = db(q)
    return r[0][0] if r and r[0] else -1


# ---------------------------------------------------------------- the screen

def dump_xml():
    """The screen as Android describes it. Retried: a dump taken mid-layout comes back empty."""
    for _ in range(3):
        adb("shell uiautomator dump --compressed /sdcard/u.xml")
        x = adb("shell cat /sdcard/u.xml")
        if 'text="' in x:
            return x
        time.sleep(1)
    return ""


def visible():
    return re.findall(r'text="([^"]+)"', dump_xml())


def bounds(text, scroll=False):
    for _ in range(12 if scroll else 5):
        x = dump_xml()
        m = re.search(r'(?:text|content-desc)="%s"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % re.escape(text), x)
        if m:
            return tuple(map(int, m.groups()))
        if scroll:
            adb("input swipe 540 1400 540 700 300")
        time.sleep(1)
    return None


def tap(text, scroll=False):
    b = bounds(text, scroll)
    if b is None:
        check("tap " + text, False, visible())
        return False
    adb("input tap %d %d" % ((b[0] + b[2]) // 2, (b[1] + b[3]) // 2))
    time.sleep(1.2)
    return True


def toggle(text, scroll=False):
    """Flips the switch on the row with this label: the switch sits at the right end of the row."""
    b = bounds(text, scroll)
    if b is None:
        check("toggle " + text, False, visible())
        return False
    size = re.search(r"Physical size: (\d+)x(\d+)", adb("shell wm size"))
    width = int(size.group(1)) if size else 1080
    adb("input tap %d %d" % (width - 90, (b[1] + b[3]) // 2))
    time.sleep(1)
    return True


def set_switch(text, want, name, scroll=False, tries=3):
    """Turns one switch to the value it should have, waiting for the setting it writes."""
    def ok():
        now = pref(name)
        return now != "" and (now == "true") == want

    if ok():
        return True
    for _ in range(tries):
        toggle(text, scroll)
        if wait(ok, 8):
            return True
    return ok()


def app_switch(name):
    """The value one app stored for a feature, or None when it follows everyone."""
    m = re.search(r'&quot;%s&quot;:(true|false)' % name, pref("app_settings"))
    return None if m is None else m.group(1)


def set_app_switch(text, name, want, scroll=False, tries=3):
    """Turns one app's switch to the value it should have, waiting for what that app stored."""
    def ok():
        now = app_switch(name)
        return now is not None and (now == "true") == want

    if ok():
        return True
    for _ in range(tries):
        toggle(text, scroll)
        if wait(ok, 8):
            return True
    return ok()


def tap_below(text, dy=90, scroll=False):
    b = bounds(text, scroll)
    if b is None:
        check("tap below " + text, False, visible())
        return False
    adb("input tap %d %d" % ((b[0] + b[2]) // 2, b[3] + dy))
    time.sleep(1)
    return True


def back():
    adb("input keyevent 4")
    time.sleep(1)


def wake():
    adb("shell input keyevent KEYCODE_WAKEUP")
    adb("shell wm dismiss-keyguard")
    time.sleep(1)


def tabs_on_screen():
    shown = " ".join(visible())
    return "Chat" in shown and "Stats" in shown


def home():
    """Brings Sentry back to the front, out of any page, with its bottom tabs showing."""
    wake()
    for i in range(12):
        if tabs_on_screen():
            return True
        if not alive():
            start()
            time.sleep(2)
            continue
        if i % 2 == 0:
            adb("input keyevent 111")  # closes the keyboard first, or back only hides it
        adb("input keyevent 4")
        time.sleep(1.5)
    shot("e2e/not-in-front")
    print("not in front:", focused(), "|", visible()[:12], flush=True)
    return False


def to_replies():
    """A cold start always lands on the first tab, so the Replies tab is one tap away."""
    adb("shell am force-stop %s" % P)
    time.sleep(1)
    if not start():
        return False
    adb("shell cmd notification allow_listener %s/%s.data.automation.SentryNotificationListener" % (P, P))
    tap("Replies")
    time.sleep(1)
    return "Settings" in visible()


def events(n=6):
    return db("select type, reason, sender from events order by ts desc limit %d" % n)


def engine_log():
    return adb("logcat -d -s SentryAutoReply | tail -20")


def shot(name):
    sh("adb exec-out screencap -p > %s.png; convert %s.png -resize 540x -quality 60 %s.jpg; rm %s.png" % (name, name, name, name))


def focused():
    """What Android says is in front. pidof is restricted on Android 15, this is not."""
    return adb("shell dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'")


def alive():
    return "aesterisks" in focused()


def app_ui():
    shown = " ".join(visible())
    return "Replies" in shown or "Chat" in shown


def start():
    out = adb("shell am start -W -n %s/.MainActivity" % P)
    time.sleep(6)
    ok = wait(app_ui, 25)
    if not ok:
        print("the app did not show its screen:", out.strip(), flush=True)
        print("focus:", focused(), flush=True)
        print("logcat:", adb("logcat -d -t 200 | grep -iE 'aesterisk|AndroidRuntime|FATAL'")[-1500:], flush=True)
    return ok


def prefs_seed(values):
    """Writes the settings the test needs before the app is ever opened, with run-as so the file
    belongs to the app and is a valid SharedPreferences file."""
    lines = []
    for k, (t, v) in values.items():
        if t == "boolean":
            lines.append('    <boolean name="%s" value="%s" />' % (k, v))
        elif t == "int":
            lines.append('    <int name="%s" value="%s" />' % (k, v))
        elif t == "long":
            lines.append('    <long name="%s" value="%s" />' % (k, v))
        else:
            lines.append('    <string name="%s">%s</string>' % (k, v))
    xml = ("<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n" +
           "\n".join(lines) + "\n</map>\n")
    open("/tmp/prefs.xml", "w", encoding="utf-8").write(xml)
    adb("push /tmp/prefs.xml /data/local/tmp/prefs.xml")
    adb("shell run-as %s mkdir -p shared_prefs" % P)
    adb("shell run-as %s cp /data/local/tmp/prefs.xml shared_prefs/sentry_prefs.xml" % P)
    out = adb("shell run-as %s cat shared_prefs/sentry_prefs.xml" % P)
    print("seeded settings:", out.strip().replace("\n", " ")[:300], flush=True)
    if "hourly_limit" not in out:
        print("run-as diagnostics:", adb("shell run-as %s ls -l shared_prefs" % P), flush=True)
    return "hourly_limit" in out


def set_pref(name, kind, value):
    """Changes one setting in place, so the rest of the file the app wrote stays as it is."""
    x = adb("shell run-as %s cat shared_prefs/sentry_prefs.xml" % P)
    if kind == "boolean":
        entry = '<boolean name="%s" value="%s" />' % (name, value)
        pattern = r'<boolean name="%s"[^/]*/>' % name
    elif kind == "int":
        entry = '<int name="%s" value="%s" />' % (name, value)
        pattern = r'<int name="%s"[^/]*/>' % name
    else:
        entry = '<string name="%s">%s</string>' % (name, value)
        pattern = r'<string name="%s">[^<]*</string>' % name
    if re.search(pattern, x):
        x = re.sub(pattern, entry, x, count=1)
    else:
        x = x.replace("</map>", "    %s\n</map>" % entry)
    open("/tmp/prefs.xml", "w", encoding="utf-8").write(x)
    adb("push /tmp/prefs.xml /data/local/tmp/prefs.xml")
    adb("shell run-as %s cp /data/local/tmp/prefs.xml shared_prefs/sentry_prefs.xml" % P)
    time.sleep(1)
    return pref(name)


def restart():
    adb("shell am force-stop %s" % P)
    time.sleep(2)
    return start()


def pref(name):
    """Reads a setting whether SharedPreferences stored it as an attribute or as text."""
    x = adb("shell run-as %s cat shared_prefs/sentry_prefs.xml" % P)
    m = re.search(r'name="%s"[^>]*?(?:value="([^"]*)"|>([^<]*)<)' % name, x)
    if not m:
        return ""
    return m.group(1) if m.group(1) is not None else m.group(2)


def pref_json(name):
    """A stored JSON setting with the XML escaping undone, so it can be compared as text."""
    return pref(name).replace("&quot;", '"').replace("&amp;", "&")


def told(text):
    return text in adb("shell dumpsys notification --noredact")


def send(chat, text, i, own=""):
    """One notification from the fake chat app, which pretends to be WhatsApp."""
    def q(v):
        # The quotes must survive the host shell so the phone's shell keeps the spaces.
        return "\"'%s'\"" % v.replace('"', "")

    adb(
        "shell am broadcast -a fake.cmd -n com.whatsapp/fake.Cmd --es chat %s --es sender %s "
        "--es text %s --es own %s --ei id %d" % (q(chat), q(chat), q(text), q(own), i)
    )


def sent():
    """What the fake chat app received through its reply button. Stored encrypted in Sentry's
    own records, so the app that pretends to be WhatsApp is the witness."""
    out = adb("shell run-as com.whatsapp cat files/replies.txt").strip().splitlines()
    return [x for x in out if not x.startswith("cat:")]


def sent_count():
    return len(sent())


# ---------------------------------------------------------------- the run

sh("adb wait-for-device")


def shell_works():
    return adb("shell echo ok").strip() == "ok"


wait(shell_works, 240)
print("adb:", sh("which adb; adb version 2>&1 | head -2").strip().replace("\n", " | "), flush=True)
print("device:", sh("adb devices -l").strip().replace("\n", " | "), flush=True)
print("shell echo:", repr(adb("shell echo ok")), flush=True)
print("boot flag:", repr(adb("shell getprop sys.boot_completed")), flush=True)
print("props:", adb("shell getprop | head -20").strip().replace("\n", " | ")[:600], flush=True)
wait(lambda: adb("shell getprop sys.boot_completed").strip() == "1", 240)
print("android:", adb("shell getprop ro.build.version.release").strip(), flush=True)
adb("shell settings put global window_animation_scale 0")
adb("shell settings put global transition_animation_scale 0")
adb("shell settings put global animator_duration_scale 0")
adb("shell svc power stayon true")
adb("shell settings put system screen_off_timeout 2147483647")
adb("shell locksettings set-disabled true")
adb("shell wm dismiss-keyguard")

print("installing 1.9.0", flush=True)
install = adb("install -r old.apk").strip()
print(install.splitlines()[-1] if install else "no output", flush=True)
check("1.9.0 installs", "Success" in install, install)
print("installing the fake chat app", flush=True)
install_wa = adb("install -r wa.apk").strip()
print(install_wa.splitlines()[-1] if install_wa else "no output", flush=True)
check("the fake chat app installs", "Success" in install_wa, install_wa)
adb("shell pm grant com.whatsapp android.permission.POST_NOTIFICATIONS")

print("run-as:", adb("shell run-as %s id" % P).strip(), flush=True)
prefs_seed({
    "auto_reply_enabled": ("boolean", "true"),
    "owner_name": ("string", "Aftab"),
    "hourly_limit": ("int", "7"),
    "ask_me_line": ("string", "one moment, checking"),
    "live_api_key": ("string", "test-key"),
    "ask_me_enabled": ("boolean", "true"),
    "settings_version": ("int", "2"),
    "enabled_at": ("long", "1"),
    "ignore_before": ("long", "1"),
})
started_old = start()
adb("shell cmd notification allow_listener %s/%s.data.automation.SentryNotificationListener" % (P, P))
time.sleep(3)
check("the app created its database", wait(lambda: count("select count(*) from sqlite_master") > 0, 60),
      adb("shell run-as %s ls -l databases" % P))
print(adb("shell pm list packages | grep aesterisk"), flush=True)
print(adb("shell dumpsys package %s | grep -E 'versionName|versionCode'" % P), flush=True)
check("1.9.0 is on the phone", "1.9.0" in adb("shell dumpsys package %s | grep versionName" % P),
      adb("shell pm list packages | grep aesterisk"))
check("1.9.0 starts", started_old, focused())
check("the settings were seeded", pref("hourly_limit") == "7", pref("hourly_limit"))

send("Rahul", "hi", 1)
answered = wait(lambda: count("select count(*) from chat_messages where fromMe=1") > 0, 90)
check("1.9.0 answers a message", answered, visible())
before_events = count("select count(*) from events")
before_messages = count("select count(*) from chat_messages")
check("1.9.0 keeps records", before_messages > 0, (before_events, before_messages))
print("before the update", before_events, before_messages, flush=True)
shot("e2e/old")

# ---- the first update: 2.0.0 over 1.9.0
print("installing 2.0.0 over it", flush=True)
out = sh("adb install -r mid.apk | tail -2")
print(out, flush=True)
check("2.0.0 installs over 1.9.0", "Success" in out, out)
started_mid = start()
version = adb("shell dumpsys package %s | grep versionName" % P)
code = adb("shell dumpsys package %s | grep versionCode" % P)
check("the phone runs 2.0.0", "2.0.0" in version, version)
check("it is version code 14", "versionCode=14" in code, code)
check("2.0.0 starts", started_mid, focused())
mid_events = count("select count(*) from events")
mid_messages = count("select count(*) from chat_messages")
check("2.0.0 keeps the records of 1.9.0", mid_messages >= before_messages, (before_messages, mid_messages))
check("2.0.0 keeps the database at version 4", db("pragma user_version") == [(4,)], db("pragma user_version"))
check("2.0.0 keeps the hourly limit", pref("hourly_limit") == "7", pref("hourly_limit"))
check("2.0.0 keeps the owner name", pref("owner_name") == "Aftab", pref("owner_name"))
check("2.0.0 keeps the holding line", pref("ask_me_line") == "one moment, checking", pref("ask_me_line"))
shot("e2e/mid")

# ---- the second update: 2.0.1 over 2.0.0
print("installing 2.1.0 over it", flush=True)
out = sh("adb install -r new.apk | tail -2")
print(out, flush=True)
check("2.1.0 installs over 2.0.0", "Success" in out, out)
started_new = start()
version = adb("shell dumpsys package %s | grep versionName" % P)
code = adb("shell dumpsys package %s | grep versionCode" % P)
print("package:", version.strip(), code.strip(), flush=True)
check("the phone runs 2.1.0", "2.1.0" in version, version)
check("it is version code 16", "versionCode=16" in code, code)
check("2.1.0 starts", started_new, focused())
check("the records survive both updates", count("select count(*) from chat_messages") >= before_messages,
      (before_messages, count("select count(*) from chat_messages")))
check("the database is still version 4", db("pragma user_version") == [(4,)], db("pragma user_version"))
check("the hourly limit was kept", pref("hourly_limit") == "7", pref("hourly_limit"))
check("the owner name was kept", pref("owner_name") == "Aftab", pref("owner_name"))
check("the holding line was kept", pref("ask_me_line") == "one moment, checking", pref("ask_me_line"))
check("the plan filter is on to start with", pref("plan_filter") in ("", "true"), pref("plan_filter"))

# ---- the plan filter, on: a drafted plan is never sent, Ask me answers instead
print("the plan filter, on", flush=True)
lines_before = sent_count()
send("Amit", "kal milte hain?", 2)
time.sleep(2)
asked = wait(lambda: count("select count(*) from open_questions where answered=0") >= 1, 90)
out = "\n".join(sent())
check("the plan filter stopped the drafted reply", "yes I'll come tomorrow" not in out, sent())
check("the chat got the holding line", "one moment, checking" in out, sent())
check("the question reached the owner", asked, (db("select * from open_questions"), events(), engine_log()))
check("the records name the plan filter", wait(lambda: count(
    "select count(*) from events where type='asked_owner' and reason like '%plan filter%'") >= 1, 30),
    db("select type, reason from events order by ts desc limit 5"))
shot("e2e/filtered")

# ---- a second plan while the first is waiting: no second holding line
before_lines = sent_count()
send("Amit", "aur kal 7 baje milte hain?", 3)
time.sleep(25)
check("the holding line is not repeated", sent_count() == before_lines, (before_lines, sent()))
check("the chat is marked as waiting", wait(lambda: count(
    "select count(*) from events where reason like '%Already waiting%'") >= 1, 30),
    db("select type, reason from events order by ts desc limit 5"))

# ---- the answer goes out once, from the Replies tab
home()
shot("e2e/tabs")
tap("Replies")
opened = tap("Waiting for you", scroll=True)
check("the Replies tab shows the waiting question", opened and "WAITING FOR YOU" in " ".join(visible()), visible())
tap_below("Your answer", scroll=True)
adb("input text 'haan%s6%sbaje'")
time.sleep(1)
adb("input keyevent 111")
tap("Send to Amit", scroll=True)
time.sleep(3)
check("the answer is sent once",
      wait(lambda: count("select count(*) from open_questions where answered=1") == 1, 30),
      db("select * from open_questions"))
answers = [x for x in sent() if "haan 6 baje" in x]
check("the answer reached the chat once", len(answers) == 1, sent())
shot("e2e/answered")

# ---- the plan filter screen itself
home()
tap("Replies")
tap("AI replies", scroll=True)
time.sleep(1)
check("the AI replies page has the plan filter", bounds("Plan filter", scroll=True) is not None, visible())
check("nothing about stop drafting is left", "Stop drafting" not in " ".join(visible()), visible())
back()
tap("Settings")
time.sleep(1)
tap("Replies", scroll=True)
time.sleep(1)
opened = tap("Plan filter", scroll=True)
seen = " ".join(visible())
check("the plan filter screen opens", opened and "Stop replies that promise a plan" in seen, visible())
check("the built-in phrases are listed", "pakka, kal milte hain" in seen and "haan bhej dunga paise" in seen, visible())
check("my own phrases can be added", "Add a phrase" in " ".join(visible()) or
      bounds("Add a phrase", scroll=True) is not None, visible())
back()
back()

# ---- the plan filter, off: the same draft is sent
print("the plan filter, off", flush=True)
set_pref("plan_filter", "boolean", "false")
check("the plan filter can be switched off", pref("plan_filter") == "false", pref("plan_filter"))
restart()
lines_before = sent_count()
send("Vikram", "kal milte hain?", 4)
sent_off = wait(lambda: sent_count() > lines_before, 90)
check("with the filter off the drafted reply is sent", sent_off and
      any("yes I'll come tomorrow" in x for x in sent()), sent())

# ---- the plan filter, on but Ask me off: nothing is sent, the owner is told
print("the plan filter with Ask me off", flush=True)
set_pref("plan_filter", "boolean", "true")
set_pref("ask_me_enabled", "boolean", "false")
check("Ask me can be switched off", pref("ask_me_enabled") == "false", pref("ask_me_enabled"))
restart()
lines_before = sent_count()
questions_before = count("select count(*) from open_questions")
send("Neha", "kal milte hain?", 5)
told_off = wait(lambda: count(
    "select count(*) from events where type='send_failed' and reason like '%plan filter%'") >= 1, 90)
check("with Ask me off nothing is sent", sent_count() == lines_before, sent())
check("with Ask me off the owner is told", told_off,
      db("select type, reason from events order by ts desc limit 5"))
check("with Ask me off no question is opened", count("select count(*) from open_questions") == questions_before,
      db("select * from open_questions"))
shot("e2e/askme-off")
set_pref("ask_me_enabled", "boolean", "true")
restart()

# ---- the five settings groups
def open_hub():
    for _ in range(3):
        if bounds("SETTINGS") is not None:
            return True
        to_replies()
        tap("Settings")
        time.sleep(1)
    return False


open_hub()
shot("e2e/settings-hub")
groups = [g for g in ("You", "Replies", "AI", "System", "Advanced") if bounds(g, scroll=True) is not None]
check("the settings have five groups", len(groups) == 5, (groups, visible()))
adb("input swipe 540 800 540 1500 300")
time.sleep(1)
open_hub()
tap("You", scroll=True)
found = [x for x in ("Me", "Example replies", "Current status", "Corrections") if bounds(x, scroll=True)]
check("You holds me, examples, status and corrections", len(found) == 4, (found, visible()))
back()
open_hub()
tap("Advanced", scroll=True)
check("Advanced holds the rare options",
      bounds("VOICE CALLS", scroll=True) is not None and bounds("INSTAGRAM", scroll=True) is not None, visible())
back()
open_hub()
tap("System", scroll=True)
found = [x for x in ("Permissions", "Alerts", "Report and records", "Backup", "About") if bounds(x, scroll=True)]
check("System holds permissions, alerts, records, backup and about", len(found) == 5, (found, visible()))
shot("e2e/settings")

# ---- one switch for every feature
def open_group(group, row):
    """Lands on one page of the settings, without depending on how many backs it takes."""
    open_hub()
    tap(group, scroll=True)
    time.sleep(1)
    return tap(row, scroll=True)


opened = open_group("Replies", "Controls")
seen = " ".join(visible())
check("the Replies group opens Controls", opened and "WHAT SENTRY DOES" in seen, visible())
wanted = ["AI replies", "Fallback replies", "Intro messages", "Know when to stop", "Ask me",
          "Corrections", "Plan filter", "Chat summaries", "Status", "Quiet hours"]
found = [f for f in wanted if bounds(f, scroll=True)]
check("every feature has a switch in one place", len(found) == len(wanted), (found, visible()))
shot("e2e/controls")

check("the plan filter starts on", pref("plan_filter") in ("", "true"), pref("plan_filter"))
row = bounds("Plan filter", scroll=True)
print("::warning::DBG plan row %s, plan_filter=%r, switches=%s" % (
    row, pref("plan_filter"), re.findall(r'checked="(true|false)"', dump_xml())[:12]), flush=True)
off = set_switch("Plan filter", False, "plan_filter", scroll=True)
check("switching it off here turns it off for everyone", off and pref("plan_filter") == "false", pref("plan_filter"))
back_on = set_switch("Plan filter", True, "plan_filter", scroll=True)
check("and switching it back on does the same", back_on and pref("plan_filter") == "true", pref("plan_filter"))
shot("e2e/controls-off")

# ---- one app's own switch
check("the app page opens", open_group("Replies", "Apps") and tap("WhatsApp", scroll=True), visible())
check("the app page has a way in", tap("Every feature", scroll=True) and
      "WHAT SENTRY DOES HERE" in " ".join(visible()), visible())
check("the app's controls list the features", bounds("Plan filter", scroll=True) is not None, visible())
check("one app's switch says it follows everyone",
      any("Follows everyone" in v for v in visible()), visible())
everyone = pref("intro_enabled")
set_app_switch("Intro messages", "intro", True, scroll=True)
check("a switch set for this app is saved for that app alone",
      app_switch("intro") == "true", (app_switch("intro"), pref("app_settings")))
check("switching one app did not switch everyone", pref("intro_enabled") == everyone, (everyone, pref("intro_enabled")))
shot("e2e/app-controls")

# ---- and it is still there after a restart
restart()
check("the app's choice survives a restart", open_group("Replies", "Apps") and tap("WhatsApp", scroll=True) and
      tap("Every feature", scroll=True) and app_switch("intro") == "true", (app_switch("intro"), visible()))
tap("Follow everyone again in WhatsApp", scroll=True)
check("handing it back clears the app's choices", app_switch("intro") is None, pref("app_settings"))

home()
log = adb("logcat -d -t 400")
check("nothing crashed", "FATAL EXCEPTION" not in log, log[-1500:])
print("device at the end:", sh("adb devices").strip().replace("\n", " | "), flush=True)
check("the app is still running", alive(), focused())
summary = ("FAILED: %s" % fails) if fails else ("ALL PASSED (%d checks)" % checks)
print("\n" + summary, flush=True)
print("::%s::%s" % ("warning" if fails else "notice", "E2E " + summary[:400]), flush=True)
sys.exit(1 if fails else 0)
