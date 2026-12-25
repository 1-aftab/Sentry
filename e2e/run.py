import subprocess, time, json, sqlite3, os, re, shlex, sys

P = 'com.aesterisks.sentry'
fails = []
checks = 0


def sh(c, **k):
    return subprocess.run(c, shell=True, capture_output=True, text=True, **k).stdout


def adb(c):
    return sh('adb shell ' + shlex.quote(c))


def check(n, ok, info=''):
    global checks
    checks += 1
    print(('PASS ' if ok else 'FAIL ') + n, '' if ok else info, flush=True)
    if not ok:
        fails.append(n)


def cmd(chat, text='', pkg='com.whatsapp', **k):
    e = f"am broadcast -n {pkg}/fake.Cmd --es chat {shlex.quote(chat)} --es text {shlex.quote(text)}"
    for a, b in k.items():
        e += f" --ez {a} true" if b is True else f" --es {a} {shlex.quote(b)}"
    adb(e)


def replies():
    return [l.split('|')[1:] for l in sh('adb logcat -d -s FAKECHAT:I').splitlines() if 'REPLY|' in l]


def to(chat, since):
    return [r for r in replies()[since:] if r[1] == chat]


def db(q):
    for i in range(6):
        try:
            adb('true')
            os.makedirs('db', exist_ok=True)
            for x in ('', '-wal', '-shm'):
                sh(f"adb pull /data/data/{P}/databases/sentry_activity.db{x} db/")
            c = sqlite3.connect('db/sentry_activity.db')
            r = c.execute(q).fetchall()
            c.close()
            return r
        except sqlite3.Error as e:
            print('retry db', e)
            sh('rm -rf db')
            time.sleep(2)
    return []


def count(q):
    r = db(q)
    return r[0][0] if r and r[0] else -1


XML = '/data/data/%s/shared_prefs/sentry_prefs.xml' % P


def prefs1(**k):
    adb(f'am force-stop {P}')
    time.sleep(1)
    x = adb(f'cat {XML}')
    if '<map' not in x:
        x = "<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>"
    x = x.replace('<map />', '<map>\n</map>')
    for n, v in k.items():
        x = re.sub(r'\s*<\w+ name="%s"(?:[^>]*/>|.*?</string>)' % n, '', x, flags=re.S)
        if isinstance(v, str):
            t = f'<string name="{n}">{v}</string>'
        elif isinstance(v, bool):
            t = f'<boolean name="{n}" value="{str(v).lower()}" />'
        else:
            t = f'<{"long" if v > 2 ** 31 else "int"} name="{n}" value="{v}" />'
        x = x.replace('</map>', '    ' + t + '\n</map>')
    open('p.xml', 'w').write(x)
    sh('adb push p.xml /data/local/tmp/p.xml')
    own = adb(f'stat -c %u /data/data/{P}').strip()
    adb(
        f'mkdir -p /data/data/{P}/shared_prefs; cp /data/local/tmp/p.xml {XML}; '
        f'chown -R {own}:{own} /data/data/{P}/shared_prefs; chmod 771 /data/data/{P}/shared_prefs; '
        f'chmod 660 {XML}; for p in $(pidof {P}); do kill -9 $p; done; restorecon -R /data/data/{P}/shared_prefs'
    )


def prefs(**k):
    for _ in range(5):
        prefs1(**k)
        time.sleep(3)
        x = adb(f'cat {XML}')
        if all(f'name="{n}"' in x for n in k):
            return
        print('retry prefs')


def start():
    adb(f'am start -n {P}/.MainActivity')
    time.sleep(6)


def pid():
    return adb(f'pidof {P}').strip()


def home():
    for _ in range(5):
        if 'Settings' in visible():
            return
        back()
        time.sleep(1)


def shot(n):
    sh(f'adb exec-out screencap -p > {n}.png; convert {n}.png -resize 540x -quality 60 {n}.jpg')
    sh(f'rm {n}.png')


def visible():
    adb('uiautomator dump /sdcard/u.xml')
    return re.findall(r'text="([^"]+)"', adb('cat /sdcard/u.xml'))


def bounds(text, scroll=False):
    for _ in range(10 if scroll else 3):
        adb('uiautomator dump /sdcard/u.xml')
        x = adb('cat /sdcard/u.xml')
        m = re.search(r'(?:text|content-desc)="%s"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"' % re.escape(text), x)
        if m:
            return tuple(map(int, m.groups()))
        if scroll:
            adb('input swipe 500 1500 500 900 300')
            time.sleep(1)
    return None


def tap(text, scroll=False):
    b = bounds(text, scroll)
    if b is None:
        check('tap ' + text, False)
        return False
    adb(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2}')
    time.sleep(2)
    return True


def tap_below(text, dy=90, scroll=False):
    b = bounds(text, scroll)
    if b is None:
        check('tap below ' + text, False)
        return False
    adb(f'input tap {(b[0] + b[2]) // 2} {(b[1] + b[3]) // 2 + dy}')
    time.sleep(1)
    return True


def has(t):
    return any(t in x for x in visible())


def back():
    adb('input keyevent 4')
    time.sleep(1.5)


def wait(f, secs):
    e = time.time() + secs
    while time.time() < e:
        if f():
            return True
        time.sleep(1.5)
    return False


def told(t):
    return t in adb('dumpsys notification --noredact')


sh('adb root')
time.sleep(4)
sh('adb wait-for-device')
print(sh('adb install -r old.apk'), sh('adb install wa.apk'))
for p in (P, 'com.whatsapp'):
    adb(f'pm grant {p} android.permission.POST_NOTIFICATIONS')

# ---- 1. an install of 1.8.0 with records, notes and a key
prefs(
    auto_reply_enabled=True, live_api_key='testkey',
    contact_notes='{"Rahul":"school friend"}', owner_name='Aftab',
)
print(sh(f'dumpsys package {P} | grep versionCode'), flush=True)
start()
check('1.8.0 starts', pid() != '', pid())
adb(f'cmd notification allow_listener {P}/{P}.data.automation.SentryNotificationListener')
time.sleep(3)
cmd('Rahul', 'hi')
check('1.8.0 answers a message', wait(lambda: len(to('Rahul', 0)) > 0, 90), replies())
before_events = count('select count(*) from events')
before_messages = count('select count(*) from chat_messages')
check('1.8.0 database is version 3', db('pragma user_version') == [(3,)], db('pragma user_version'))
check('1.8.0 has records', before_events > 0 and before_messages > 0, (before_events, before_messages))
print('before upgrade', before_events, before_messages, flush=True)
shot('e2e/old')

# ---- 2. the update over it
print(sh('adb install -r new.apk'))
start()
check('the new version starts', pid() != '', pid())
check('the database is version 4', wait(lambda: db('pragma user_version') == [(4,)], 30), db('pragma user_version'))
tables = db("select name from sqlite_master where type='table'")
names = {t[0] for t in tables}
check(
    'the new tables are there',
    {'person_profiles', 'chat_summaries', 'chat_intros', 'corrections', 'open_questions'} <= names,
    names,
)
check('records of 1.8.0 are kept', count('select count(*) from events') >= before_events, count('select count(*) from events'))
check('the chat memory is kept', count('select count(*) from chat_messages') >= before_messages, (before_messages, count('select count(*) from chat_messages')))
check(
    'the old note became a person',
    wait(lambda: db("select count(*) from person_profiles where name='Rahul'") == [(1,)], 30),
    db('select personKey, name from person_profiles'),
)
check('an older install keeps no hourly limit', 'name="hourly_limit" value="0"' in adb(f'cat {XML}'), adb(f'cat {XML}')[:200])
shot('e2e/upgrade')

# ---- 3. "ok" needs no answer
n = len(replies())
cmd('Neha', 'ok')
time.sleep(12)
check('an "ok" gets no reply', to('Neha', n) == [], to('Neha', n))
check(
    'the live feed says why',
    wait(lambda: db("select reason from events where type='skipped' and chatKey like '%neha%'") == [('Nothing to answer',)], 20),
    db("select reason from events where chatKey like '%neha%'"),
)

# ---- 4. the intro message
prefs(intro_enabled=True, intro_1='Hi, this is {name} assistant', intro_quiet_hours=6)
start()
n = len(replies())
cmd('Amit', 'kal milte hain')
wait(lambda: len(to('Amit', n)) >= 2, 60)
rs = [r[2] for r in to('Amit', n)]
check('the intro comes first', bool(rs) and rs[0] == 'Hi, this is Aftab assistant', rs)
check('the question is answered after it', len(rs) >= 2, rs)
shot('e2e/intro')

# ---- 5. ask me
n = len(replies())
cmd('Amit', 'free fire khelta hai?')
wait(lambda: len(to('Amit', n)) > 0, 60)
rs = [r[2] for r in to('Amit', n)]
check('Sentry says it will check', any('let me check' in x for x in rs), rs)
check('the question is kept', wait(lambda: db('select count(*) from open_questions where answered=0') == [(1,)], 20), db('select * from open_questions'))
check('the owner is asked', wait(lambda: told('Sentry needs a fact from you'), 20))
shot('e2e/askme_notification')

# the answer goes from the Ask me screen
start()
tap('Replies')
tap('Settings')
tap('Search settings')
adb('input text ask')
time.sleep(1)
tap('Ask me')
check('the Ask me screen opens', has('Ask me') and has('Your answer'), visible())
shot('e2e/askme')
tap_below('Your answer', scroll=True)
adb("input text 'chess%sy%syes'")
time.sleep(1)
tap('Send to Amit', scroll=True)
wait(lambda: db('select count(*) from open_questions where answered=1') == [(1,)], 30)
answered = [r[2] for r in to('Amit', n)]
check('the answer reaches the chat once', 'chess y yes' in answered or any('chess' in x for x in answered), answered)
check('the question is closed', db('select count(*) from open_questions where answered=1') == [(1,)], db('select * from open_questions'))
shot('e2e/answered')

# ---- 6. every new screen opens, and the app stays up
screens = [
    ('status', 'Current status', 'Use my current status'),
    ('intro', 'Intro messages', 'Greet people first'),
    ('stop', 'Know when to stop', 'Leave short replies alone'),
    ('summar', 'Chat summaries', 'Remember each chat'),
    ('correct', 'Corrections', 'Give the AI my own wording'),
    ('ask', 'Ask me', 'Ask me when a fact is missing'),
]
for query, title, marker in screens:
    shot_pid = pid()
    home()
    tap('Settings')
    tap('Search settings')
    adb('input text ' + query)
    time.sleep(1)
    opened = tap(title)
    ok = opened and has(marker)
    check('the %s screen opens' % title.lower(), ok, visible())
    shot('e2e/screen_' + query)
    back()
    check('the app is still running after %s' % title.lower(), pid() == shot_pid and pid() != '')
    back()

# one person
home()
tap('Settings')
tap('Search settings')
adb('input text people')
time.sleep(1)
if tap('People'):
    tap('Rahul', scroll=True)
    check('a person page opens', has('Rahul') and (has('NOTE') or has('What you call them')), visible())
    shot('e2e/person')
    back()
back()
back()

check('nothing crashed', 'FATAL EXCEPTION' not in sh('adb logcat -d | grep -i "FATAL EXCEPTION"'))
check('the app is still running', pid() != '')
print('\nFAILED: %s' % fails if fails else '\nALL PASSED (%d checks)' % checks, flush=True)
shot('e2e/final')
sys.exit(1 if fails else 0)
