import subprocess,time,json,sqlite3,os,re,base64,shlex,sys
P='com.aesterisks.sentry'; fails=[]
def sh(c,**k): return subprocess.run(c,shell=True,capture_output=True,text=True,**k).stdout
def adb(c): return sh('adb shell '+shlex.quote(c))
def check(n,ok,info=''):
    print(('PASS ' if ok else 'FAIL ')+n,'' if ok else info,flush=True)
    if not ok: fails.append(n)
def cmd(chat,text='',pkg='com.whatsapp',**k):
    e=f"am broadcast -n {pkg}/fake.Cmd --es chat {shlex.quote(chat)} --es text {shlex.quote(text)}"
    for a,b in k.items(): e+=f" --ez {a} true" if b is True else f" --es {a} {shlex.quote(b)}"
    adb(e)
def replies(): return [l.split('|')[1:] for l in sh('adb logcat -d -s FAKECHAT:I').splitlines() if 'REPLY|' in l]
def to(chat,since): return [r for r in replies()[since:] if r[1]==chat]
def prompts(): return [json.loads(l) for l in open('prompts.jsonl')] if os.path.exists('prompts.jsonl') else []
def db(q):
    adb('true'); os.makedirs('db',exist_ok=True)
    for x in('','-wal','-shm'): sh(f"adb pull /data/data/{P}/databases/sentry_activity.db{x} db/")
    c=sqlite3.connect('db/sentry_activity.db'); r=c.execute(q).fetchall(); c.close(); return r
db1=db
def db(q):
    for i in range(6):
        try: return db1(q)
        except sqlite3.Error as e: print('retry db',e); sh('rm -rf db'); time.sleep(2)
    return db1(q)
XML='/data/data/%s/shared_prefs/sentry_prefs.xml'%P
def prefs(**k):
    for _ in range(5):
        prefs1(**k); time.sleep(3); x=adb(f'cat {XML}')
        if all(f'name="{n}"' in x and (str(v).lower() in x.lower()) for n,v in k.items() if n!="ignored"): return
        print("retry prefs")
def prefs1(**k):
    adb(f'am force-stop {P}'); time.sleep(1)
    x=adb(f'cat {XML}')
    if '<map' not in x: x="<?xml version='1.0' encoding='utf-8' standalone='yes' ?>\n<map>\n</map>"
    x=x.replace('<map />','<map>\n</map>')
    for n,v in k.items():
        x=re.sub(r'\s*<\w+ name="%s"(?:[^>]*/>|.*?</string>)'%n,'',x,flags=re.S)
        t=f'<string name="{n}">{v}</string>' if isinstance(v,str) else f'<boolean name="{n}" value="{str(v).lower()}" />' if isinstance(v,bool) else f'<{"long" if v>2**31 or n in("report_since","ignore_before","enabled_at") else "int"} name="{n}" value="{v}" />'
        x=x.replace('</map>','    '+t+'\n</map>')
    open('p.xml','w').write(x); sh('adb push p.xml /data/local/tmp/p.xml')
    own=adb(f'stat -c %u /data/data/{P}').strip()
    adb(f'mkdir -p /data/data/{P}/shared_prefs; cp /data/local/tmp/p.xml {XML}; chown -R {own}:{own} /data/data/{P}/shared_prefs; chmod 771 /data/data/{P}/shared_prefs; chmod 660 {XML}; for p in $(pidof {P}); do kill -9 $p; done; restorecon -R /data/data/{P}/shared_prefs')
def start(): adb(f'am start -n {P}/.MainActivity'); time.sleep(6)
def pid(): return adb(f'pidof {P}').strip()
def shot(n):
    sh(f'adb exec-out screencap -p > {n}.png; convert {n}.png -resize 540x -quality 60 {n}.jpg')
    sh(f'rm {n}.png')
def tap(text,scroll=False):
    for _ in range(12 if scroll else 3):
        adb('uiautomator dump /sdcard/u.xml'); x=adb('cat /sdcard/u.xml')
        m=re.search(r'(?:text|content-desc)="%s"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"'%re.escape(text),x)
        if m:
            a=list(map(int,m.groups())); adb(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); time.sleep(2); return True
        if scroll: adb('input swipe 500 1500 500 900 300'); time.sleep(1)
    check('tap '+text,False); return False
def visible(): adb('uiautomator dump /sdcard/u.xml'); return re.findall(r'text="([^"]+)"',adb('cat /sdcard/u.xml'))

def note(i): return bool(re.search(r'NotificationRecord\([^)]*pkg=%s[^\n]*id=%d '%(P,i),adb('dumpsys notification --noredact')))
def told(t): return t in adb('dumpsys notification --noredact')
def wait(f,secs):
    e=time.time()+secs
    while time.time()<e:
        if f(): return True
        time.sleep(1.5)
    return False
def has(t): return any(t in x for x in visible())
def mode(m): open('mode','w').write(m)
def typ(t): tap('Message Sentry…'); adb('input text '+t.replace(' ','%s')); time.sleep(1)
def back(): adb('input keyevent 4'); time.sleep(1.5)

sh('adb root'); time.sleep(4); sh('adb wait-for-device')
print(sh('adb install -r old.apk'),sh('adb install wa.apk'),sh('adb install ig.apk'),sh('adb install dc.apk'))
for p in(P,'com.whatsapp','com.instagram.android','com.discord'): adb(f'pm grant {p} android.permission.POST_NOTIFICATIONS')
prefs(auto_reply_enabled=False,stat_sent=42,stat_held=3,stat_ignored=4,stat_blocked=5,quota_ai_ok=9,live_api_key='testkey',apps_enabled='com.whatsapp,com.whatsapp.w4b,com.instagram.android',pause_mins=5,only_allowed_contacts=True,allowed_contacts='Nobody',pending_queue_json='[secret]',excluded_contacts='Rahul',group_reply_mode='directed',cooldown_secs=0,style_examples='haan bhai bol'); start()
print(sh('adb install -r new.apk')); start()
adb(f'cmd notification allow_listener {P}/{P}.data.automation.SentryNotificationListener'); time.sleep(3)
t=dict(db('select name,value from totals')); check('legacy totals',(t.get('wa_auto_sent'),t.get('wa_safety'),t.get('wa_skipped'))==(42,3,9),t)
sx=adb(f'cat /data/data/{P}/shared_prefs/sentry_secret.xml'); check('key moved to its own file','testkey' in sx and 'testkey' not in adb(f'cat {XML}'),sx)
check('old queue and pause removed','secret' not in adb(f'cat {XML}') and 'pause_mins' not in adb(f'cat {XML}'))
x=adb(f'cat {XML}'); check('settings moved',all(a in x for a in('app_settings','haan bhai bol','>Aftab<','com.instagram.android')) and '"apps_enabled">-<' in x,x)
check('database upgraded',db('select count(*) from pending_messages')[0][0]==0)
check('today starts at zero',db('select count(*) from events')[0][0]==0)
cmd('Old','sent while off'); time.sleep(2)
prefs(auto_reply_enabled=True,enabled_at=int(time.time()*1000)); start(); time.sleep(3)
check('nothing answered from before switch-on',not replies(),replies())

FB='Abhi busy hoon'
tap('Replies')
mode('badkey'); cmd('Kia','what is wrong with the key?'); check('key alert',wait(lambda:note(47),15)); mode(''); cmd('Kia','is the key fine again?'); check('key alert clears',wait(lambda:not note(47),15))
mode('gone'); cmd('Kia','are all the models gone?'); check('models alert',wait(lambda:note(47),15)); adb('cmd statusbar expand-notifications'); time.sleep(2); shot('alerts'); tap('Gemini models are not available'); time.sleep(2); check('alert opens the right screen',has('GEMINI'),visible()); adb('cmd statusbar collapse'); back(); mode(''); adb(f'am force-stop {P}'); start(); cmd('Kia','and are the models back?'); check('models alert clears',wait(lambda:not note(47),15))
# ---- 1.8.0 backup providers
def bk(): return [json.loads(l) for l in open('backup.jsonl')] if os.path.exists('backup.jsonl') else []
def bmode(m): open('bmode','w').write(m)
def reset(): adb(f'am force-stop {P}'); start(); time.sleep(2)
def feedrow(name): return db(f"select type,trace,tookMs,reason from events where sender='{name}' and type in ('ai_reply','fallback_reply','send_failed','safety_blocked') order by id desc limit 1")
adb(f'am force-stop {P}'); adb(f"sqlite3 /data/data/{P}/databases/sentry_activity.db \"delete from quota_limits\"")
prefs(ai_providers='[{"id":"b1","name":"Testo","url":"https://10.0.2.2:8080/bk","model":"m-one","on":true},{"id":"b2","name":"Offo","url":"https://10.0.2.2:8080/off","model":"m-two","on":false}]'.replace('https','http'))
S=f'/data/data/{P}/shared_prefs/sentry_secret.xml'; adb(f"am force-stop {P}"); time.sleep(1); x=adb(f'cat {S}'); x=re.sub(r'\s*<string name="provider_keys">.*?</string>','',x,flags=re.S).replace('</map>','    <string name="provider_keys">{"b1@10.0.2.2":"bkkeysecret","b2@10.0.2.2":"otherkey"}</string>\n</map>'); open('s.xml','w').write(x); sh('adb push s.xml /data/local/tmp/s.xml'); own=adb(f'stat -c %u /data/data/{P}').strip(); adb(f'cp /data/local/tmp/s.xml {S}; chown {own}:{own} {S}; chmod 660 {S}; restorecon {S}; for p in $(pidof {P}); do kill -9 $p; done'); reset(); check('keys kept','bkkeysecret' in adb(f'cat {S}'),adb(f'cat {S}'))
mode(''); bmode(''); n=len(replies()); b=len(bk()); cmd('Bo','are you there today?'); check('quick Gemini answer',wait(lambda:len(to('Bo',n))==1,12),replies()[n:]); time.sleep(4); check('backup not asked when Gemini is quick',len(bk())==b,bk()[b:]); r=feedrow('Bo'); print('ROW',r); check('time and provider recorded',r and r[0][1].startswith('Gemini ') and 0<r[0][2]<4000,r)
mode('gslow'); n=len(replies()); b=len(bk()); cmd('Cy','what are you up to?'); check('slow Gemini: backup answers',wait(lambda:len(to('Cy',n))==1,12) and 'Backup says' in to('Cy',n)[0][2],replies()[n:]); time.sleep(9); check('and never a second reply',len(to('Cy',n))==1 and len(bk())==b+1,replies()[n:]); r=feedrow('Cy'); print('ROW',r); check('both shown with times',r and 'stopped' in r[0][1] and 'Testo ' in r[0][1],r)
a=bk()[-1]; check('backup gets the same prompt, format and its own key',a['auth']=='Bearer bkkeysecret' and 'SAFETY RULES' in a['body']['messages'][0]['content'] and 'what are you up to' in a['body']['messages'][1]['content'] and a['body']['response_format']['json_schema']['strict'],a)
n=len(replies()); q=len(prompts()); b=len(bk()); mode('gslow'); cmd('Cy','first half'); time.sleep(4.2); cmd('Cy','and the second half?'); time.sleep(16); print(replies()[n:],len(prompts())-q,len(bk())-b); check('text during the race: every text answered once',1<=len(to('Cy',n))<=2,replies()[n:])
reset(); mode('minute'); n=len(replies()); cmd('Di','is it raining there?'); check('limited Gemini: backup answers at once',wait(lambda:len(to('Di',n))==1,10) and 'Backup says' in to('Di',n)[0][2],replies()[n:]); r=feedrow('Di'); print('ROW',r); time.sleep(2); q=len(prompts()); cmd('Di','and is it cold there?'); check('limited Gemini is skipped',wait(lambda:len(to('Di',n))==2,10) and len(prompts())==q,prompts()[q:]); r=feedrow('Di'); print('ROW',r); check('skip shown','Gemini skipped' in r[0][1],r)
b=len(bk()); n=len(replies()); cmd('Bank2','Your OTP is 4821'); cmd('Bank2','password is hunter-two-x'); time.sleep(8); check('codes and passwords never reach the backup',not to('Bank2',n) and not any('4821' in str(x) or 'hunter' in str(x) for x in bk()),bk()[b:])
b=len(bk()); n=len(replies()); cmd('Mo','promise you will pay me'); time.sleep(7); check('unsafe backup reply blocked too',[r[2].startswith(FB) for r in to('Mo',n)]==[True],replies()[n:]); print('ROW',feedrow('Mo'))
bmode('limit'); reset(); n=len(replies()); b=len(bk()); cmd('Ed','can anyone hear me now?'); check('all fail: one fallback',wait(lambda:[r[2].startswith(FB) for r in to('Ed',n)]==[True],12),replies()[n:]); r=feedrow('Ed'); print('ROW',r); cmd('Ed','hello again are you there?'); time.sleep(5); check('no second fallback within the gap, owner told',len(to('Ed',n))==1 and told('Not answered: Ed'),replies()[n:]); check('limited backup asked only once',len(bk())==b+1,bk()[b:])
reset(); cmd('Ed','still there my friend?'); time.sleep(6); check('gap survives a restart',len(to('Ed',n))==1,replies()[n:])
n=len(replies()); cmd('Ula','bhai urgent hai please reply'); time.sleep(6); check('urgent: alert, no fallback',not to('Ula',n) and told('Ula needs you'),replies()[n:])
tap('Replies'); tap('All recent messages',True); time.sleep(1); shot('feed180'); print(visible()); back()
mode('hang'); bmode('hang'); reset(); n=len(replies()); t0=time.time(); cmd('Fay','why is everything so slow?'); ok=wait(lambda:len(to('Fay',n))==1,16); print('fallback after',round(time.time()-t0,1)); check('ten seconds at most',ok and to('Fay',n)[0][2].startswith(FB) and time.time()-t0<14.5,replies()[n:]); time.sleep(8); check('late answers are ignored',len(to('Fay',n))==1,replies()[n:]); print('ROW',feedrow('Fay'))
prefs(fallback_gap_mins=0); reset(); mode('minute'); bmode('limit'); n=len(replies()); cmd('Gus','are you coming online?'); time.sleep(6); cmd('Gus','please answer me now?'); time.sleep(6); check('gap off: a fallback every time',len(to('Gus',n))==2,replies()[n:]); mode(''); bmode('')
reset(); mode('garbage'); n=len(replies()); cmd('Hal','what did you eat today?'); check('unreadable Gemini answer: backup answers',wait(lambda:len(to('Hal',n))==1,10) and 'Backup says' in to('Hal',n)[0][2],replies()[n:]); mode(''); print('ROW',feedrow('Hal'))
tap('Replies'); tap('Settings'); tap('System'); tap('Backup providers',True); time.sleep(1); shot('providers'); v=visible(); print(v); check('providers listed in order',any('1. Testo' in t for t in v) and any('2. Offo' in t for t in v),v); tap('1. Testo'); shot('provider'); tap('Test',True); time.sleep(3); shot('providertest'); v=visible(); check('test button works',any('Works.' in t for t in v),v); bmode('limit'); tap('Test',True); time.sleep(3); check('test shows a problem',any('imit reached' in t for t in visible()),visible()); bmode(''); back(); tap('2. Offo'); tap('Move up',True); back(); v=visible(); check('order changed',any('1. Offo' in t for t in v),v); tap('Groq',True); time.sleep(1); shot('groq'); v=visible(); print(v); check('preset filled in',any('api.groq.com' in t for t in v),v); tap('Remove',True); tap('Remove'); back(); back(); back()
tap('AI replies',True); time.sleep(1); adb('input swipe 500 1700 500 500 400'); time.sleep(1); shot('aireplies'); v=visible(); print(v); check('gap button',all(t in v for t in('Off','10 min','30 min','60 min')),v); tap('30 min'); time.sleep(1); check('gap saved','name="fallback_gap_mins" value="30"' in adb(f'cat {XML}')); back()
b=db("select model,outcome,count(*),avg(tookMs) from events where type='backup_request' group by 1,2"); print(b); check('backup requests recorded apart, with times',b and all(x[0].startswith('Testo') for x in b) and any(x[3]>0 for x in b),b)
lg=sh('adb logcat -d'); check('no key in the log','bkkeysecret' not in lg and 'testkey' not in lg)
# the notification check of the debug build
adb('logcat -c'); adb(f'cmd notification allow_listener {P}/{P}.check.NotificationCheckListener'); adb(f'am start -n {P}/.check.NotificationCheckActivity'); time.sleep(6); cmd('Zara','purple elephants',pkg='com.discord'); time.sleep(5); v=visible(); shot('check'); print(v)
lg=sh('adb logcat -d -s SentryCheck'); check('notification check shows the message',any('Discord: text and reply button found' in x for x in v),v); check('its log hides names and text','xxxxxx xxxxxxxxx' in lg and 'elephants' not in lg and 'Zara' not in lg,lg[-1500:])
check('no crash','FATAL EXCEPTION' not in sh('adb logcat -d -b crash'),sh('adb logcat -d -b crash')[-3000:])
if fails: print(sh('adb logcat -d -s SentryAutoReply SentryActivity SentryGemini SentryReport SentryNotifListener AndroidRuntime')[-6000:])
print('FAILED',fails) if fails else print('ALL PASSED'); sys.exit(bool(fails))
