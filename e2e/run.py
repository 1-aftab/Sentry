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

n=len(replies()); q=len(prompts())
cmd('Amit','Hello from amit'); cmd('Neha','neha asks about class'); time.sleep(8)
check('two chats, one reply each',len(to('Amit',n))==1 and len(to('Neha',n))==1,replies()[n:])
pr=prompts()[q:]; check('chats never mix',len(pr)==2 and all(not('Hello from amit' in p['prompt'] and 'neha asks' in p['prompt']) for p in pr),pr)

n=len(replies()); q=len(prompts()); t0=time.time()
for x in('first bit','second bit','third bit'): cmd('Amit',x); time.sleep(.3)
time.sleep(9); pr=prompts()[q:]
check('quick texts get one reply',len(to('Amit',n))==1,replies()[n:])
check('one request with all texts',any(all(x in p['prompt'].split('new_messages')[-1] for x in('first bit','second bit','third bit')) for p in pr),pr)
check('memory used','Hello from amit' in pr[-1]['prompt'] and 'AI says' in pr[-1]['prompt'])
n=len(replies()); cmd('Amit','aaa~~You coming?~~ok'); time.sleep(7); check('several texts in one notification',len(to('Amit',n))==1 and 'You coming?' in prompts()[-1]['prompt'].split('new_messages')[-1])
n=len(replies()); cmd('Amit',op='repost'); time.sleep(6); check('repost gets no reply',len(replies())==n)

n=len(replies()); q=len(prompts()); cmd('Rahul','excluded hi'); cmd('Rahul Sharma','not excluded hi'); time.sleep(7)
check('exact exclude',not to('Rahul',n) and len(to('Rahul Sharma',n))==1,replies()[n:]); check('excluded text not sent to AI',all('excluded hi' not in p['prompt'].replace('not excluded hi','') for p in prompts()[q:]))
n=len(replies()); q=len(prompts()); cmd('Dev','Tumhare papa kya karte hain?'); cmd('Sam','Kya kar raha hai bhai?'); cmd('Bank','Your OTP is 4821'); time.sleep(7)
check('personal question shielded','Aftab' in (to('Dev',n) or [['','','']])[0][2],replies()[n:]); check('bhai gets AI','AI says' in (to('Sam',n) or [['','','']])[0][2]); check('otp no reply',not to('Bank',n)); check('hidden or blocked message recorded',db("select count(*) from events where (type='skipped' and reason like 'Android hid%') or type='safety_blocked'")[0][0]==1); check('otp never sent to AI',len(prompts())==q+2 and all('4821' not in str(p) for p in prompts()[q:]),prompts()[q:])
n=len(replies()); q=len(prompts()); cmd('Movie','Did you see the police scene in that movie?'); cmd('Sis','Papa ka accident ho gaya, call me'); cmd('Odd','garbage please'); cmd('Money','promise you will pay me'); time.sleep(9)
check('harmless police message answered',len(to('Movie',n))==1,replies()[n:]); check('emergency: no reply, owner alerted',not to('Sis',n) and told('Sis needs you')); FB='Abhi busy hoon'; check('unreadable answer: fallback sent',[r[2].startswith(FB) for r in to('Odd',n)]==[True],replies()[n:]); check('promise never sent, fallback instead',[r[2].startswith(FB) for r in to('Money',n)]==[True],replies()[n:])
n=len(replies()); cmd('Odd','more garbage'); time.sleep(6); check('second fallback held back, owner told',not to('Odd',n) and told('Not answered: Odd'),replies()[n:])
n=len(replies()); cmd('Leo','hey there'); time.sleep(.6); cmd('Leo',op='open'); time.sleep(7); check('opening the chat does not stop the reply',len(to('Leo',n))==1,replies()[n:])
cmd('Leo','another'); time.sleep(6); check('no pause after opening',len(to('Leo',n))==2,replies()[n:])
n=len(replies()); cmd('Mia','hi mia here'); time.sleep(6); cmd('Mia','I will answer myself',op='me'); time.sleep(1); cmd('Mia','ok cool'); time.sleep(6); check('own reply does not pause',len(to('Mia',n))==2,replies()[n:])
n=len(replies()); q=len(prompts()); cmd('Insta Friend','insta hello',pkg='com.instagram.android'); time.sleep(7)
check('instagram answered in instagram',[r[0] for r in to('Insta Friend',n)]==['com.instagram.android'],replies()[n:]); check('whatsapp never opened','OPENED' not in sh('adb logcat -d -s FAKECHAT:I'))
IG='com.instagram.android'
n=len(replies()); q=len(prompts()); cmd('Insta Friend','insta again',pkg=IG); time.sleep(7); check('instagram answered again',len(to('Insta Friend',n))==1,replies()[n:]); check('instagram memory','insta hello' in prompts()[-1]['prompt'] and 'Insta Friend' in prompts()[-1]['prompt'],prompts()[-1])
for r in range(3):
    n=len(replies()); q=len(prompts()); ps=[subprocess.Popen(['adb','shell',f"am broadcast -n {p}/fake.Cmd --es chat Tara --es text 'hello {w} {r}'"],stdout=subprocess.DEVNULL) for p,w in(('com.whatsapp','whats'),(IG,'insta'))]; [x.wait() for x in ps]; time.sleep(8)
    check(f'both apps at once {r}',sorted(x[0] for x in to('Tara',n))==[IG,'com.whatsapp'],replies()[n:]); check(f'apps never mix {r}',all(not('whats' in p['prompt'] and 'insta ' in p['prompt']) for p in prompts()[q:]),prompts()[q:])
n=len(replies()); cmd('Omar','insta open',pkg=IG); time.sleep(.6); cmd('Omar',op='open',pkg=IG); time.sleep(7); check('instagram removing its notification does not stop the reply',len(to('Omar',n))==1,replies()[n:])
n=len(replies()); cmd('Omar','insta after open',pkg=IG); time.sleep(7); check('instagram keeps answering',len(to('Omar',n))==1,replies()[n:])
n=len(replies()); cmd('Pia','plain title',pkg=IG,plain=True); time.sleep(7); check('instagram plain title',len(to('Pia',n))==1,replies()[n:]); cmd('Pia','plain title two',pkg=IG,plain=True); time.sleep(7); check('instagram plain title again',len(to('Pia',n))==2,replies()[n:]); check('no chat with myself',db("select count(*) from events where sender like '%aftab.01%'")[0][0]==0)
n=len(replies()); cmd('Squad','just talking',pkg=IG,sender='Amit',group=True); time.sleep(5); check('instagram group ignored',not to('Squad',n))
n=len(replies()); time.sleep(8); check('no reply loops',len(replies())==n,replies()[n:])
n=len(replies()); cmd('Class 12','just chatting',sender='Amit',group=True); time.sleep(5); check('undirected group ignored',not to('Class 12',n))
q=len(prompts()); cmd('Class 12','@Aftab are you there',sender='Amit',group=True); time.sleep(7); check('mention answered',len(to('Class 12',n))==1,replies()[n:])
check('private chat not used in group',len(prompts())==q+1 and 'first bit' not in prompts()[-1]['prompt'] and 'Hello from amit' not in prompts()[-1]['prompt'])
n=len(replies()); cmd('Class 12','rahul in group',sender='Rahul',group=True); time.sleep(6); check('excluded person ignored in group',not to('Class 12',n)); time.sleep(1); cmd('Hostel','@Neha where are you',sender='Amit',group=True); time.sleep(5); check('mention of someone else ignored',not to('Hostel',n))

# catch up after the process is killed, without duplicates
n=len(replies()); adb(f'kill -9 {pid()}'); cmd('Late','sent while dead'); time.sleep(20)
check('restart: no duplicate replies',{r[1] for r in replies()[n:]}<={'Late'},replies()[n:]); check('restart: missed message answered',len(to('Late',n))==1,(pid(),replies()[n:]))
n=len(replies()); cmd('Pia','after restart',pkg=IG,plain=True); time.sleep(7); check('instagram still works after restart',len(to('Pia',n))==1,replies()[n:]); check('private chat not listed as group',db("select count(*) from events where sender in ('Pia','aftab.01') and type='skipped'")[0][0]==0)

open('mode','w').write('daily'); n=len(replies()); q=len(prompts()); cmd('Amit','quota one'); time.sleep(8); cmd('Amit','quota two'); time.sleep(8)
m=[p['model'] for p in prompts()[q:]]; check('stops using a model after its daily limit',m.count('gemini-3.5-flash-lite')==1 and len(to('Amit',n))==2,m)
check('limit learned',db("select dailyLimit,fromGoogle from quota_limits where model='gemini-3.5-flash-lite'")==[(20,1)],db('select * from quota_limits'))
open('mode','w').write('down'); n=len(replies()); q=len(prompts()); cmd('Zed','kal ka plan batao'); time.sleep(12); check('one fallback when Gemini is down',[r[2].startswith(FB) for r in to('Zed',n)]==[True],replies()[n:]); open('mode','w').write('')
for r in db('select ts/1000%100000,type,sender,reason,outcome,model from events order by id'): print('  ',r)
if fails: print(sh('adb logcat -d -s SentryAutoReply SentryActivity SentryGemini SentryReport SentryNotifListener AndroidRuntime:E')[-6000:])
check('ignored group messages listed',db("select count(*) from events where reason like 'Group message that%'")[0][0]==3)
sent=len(replies()); ev=dict(db('select type,count(*) from events group by type')); print(ev)
check('events match reality',ev['ai_reply']+ev.get('fallback_reply',0)+ev['safety_reply']==sent,(ev,sent)); check('every request recorded',ev['api_request']==len(prompts()),(ev,len(prompts())))
t=dict(db('select name,value from totals')); check('all-time total grew',t['wa_auto_sent']==42+len([r for r in replies() if r[0]=='com.whatsapp'])-ev['safety_reply'],t)
raw=open('db/sentry_activity.db','rb').read()+(open('db/sentry_activity.db-wal','rb').read() if os.path.exists('db/sentry_activity.db-wal') else b''); check('text is encrypted',all(x not in raw for x in(b'Tumhare papa',b'OTP is',b'Hello from amit',b'AI says')))

# killed at different moments: one reply at most, and never silence
def left(c): return told('Not answered: '+c) or told('Check your chat: '+c)
for i,d in enumerate((.3,.9,1.5,2.1,2.4,2.7,3.2)):
    start(); wait(lambda:'SentryNotificationListener}' in adb('dumpsys activity services '+P),20); time.sleep(3)
    c='Kill'+'ABCDEFG'[i]; n=len(replies()); cmd(c,'are you there my friend?'); time.sleep(d); adb(f'kill -9 {pid()}'); t0=time.time(); ok=wait(lambda:len(to(c,n))>=1 or left(c),90); took=round(time.time()-t0); time.sleep(8)
    print('killed after',d,'replies',len(to(c,n)),'told',left(c),'after',took,'s',db(f"select type,reason from events where sender='{c}'"))
    check(f'killed after {d}: answered once or told',ok and len(to(c,n))<=1,replies()[n:])
check('nothing left waiting',db('select count(*) from pending_messages')[0][0]==0,db('select sender,sending from pending_messages'))
prefs(hourly_limit=2,app_settings='{&quot;com.whatsapp&quot;:{&quot;on&quot;:true},&quot;com.instagram.android&quot;:{&quot;on&quot;:true},&quot;com.discord&quot;:{&quot;on&quot;:true}}'); start(); time.sleep(3)
n=len(replies())
for i in 'abc': cmd('Botty','hello again '+i); time.sleep(6)
check('hourly limit',len(to('Botty',n))==2 and db("select count(*) from events where reason like 'Hourly%'")[0][0]==1,replies()[n:]); prefs(hourly_limit=0); start(); time.sleep(3)
n=len(replies()); cmd('Disco','hey from discord',pkg='com.discord'); cmd('#general (Srv)','anyone here',pkg='com.discord',sender='Bob',group=True); time.sleep(8); check('discord private chat answered, channel ignored',len(to('Disco',n))==1 and len(replies())==n+1,replies()[n:])

# daily report
prefs(report_time=0,report_since=1,report_enabled=True); start(); adb('cmd alarm set-timezone Asia/Kolkata'); time.sleep(3)
def notes(): return len(re.findall(r'NotificationRecord\([^)]*pkg=%s[^\n]*id=45'%P,adb('dumpsys notification --noredact')))
check('one report',db('select count(*) from daily_reports')[0][0]>=1 and notes()==1,(db('select * from daily_reports'),notes()))
c=db('select count(*) from daily_reports')[0][0]
for _ in range(3): adb(f'am broadcast -n {P}/.data.boot.SentryBootReceiver'); time.sleep(1)
check('no duplicate report',db('select count(*) from daily_reports')[0][0]==c)
a=adb('dumpsys alarm'); check('alarm set',P+'/.data.boot.SentryBootReceiver' in a or 'SentryBootReceiver' in a)
adb('cmd statusbar expand-notifications'); time.sleep(2); shot('shade'); tap('Daily report'); time.sleep(2); v=visible(); check('notification opens report','TODAY SO FAR' in v,v); shot('report')
adb('input keyevent 4'); time.sleep(1); adb('cmd statusbar collapse'); start(); tap('Stats'); shot('stats1'); print(visible()); adb('input swipe 500 1700 500 500 400'); time.sleep(1); shot('stats2'); print(visible())
adb('input swipe 500 1700 500 300 400'); time.sleep(1); shot('stats3'); tap('Today',True); shot('day1'); adb('input swipe 500 1700 500 500 400'); time.sleep(1); shot('day2')
if tap('Mark reviewed',True): check('reviewed saved',db('select count(*) from events where reviewedAt is not null')[0][0]==1); shot('reviewed')
adb('input keyevent 4'); time.sleep(1); tap('Report, quota and records',True); shot('settings'); tap('Time'); shot('time'); tap('Cancel')
adb('input keyevent 4'); time.sleep(1); tap('Replies'); shot('replies'); tap('People'); shot('who'); adb('input keyevent 4'); tap('Quiet hours and limit'); shot('cooldown')

# ---- 1.7.0
adb('logcat -c'); adb(f'pm grant {P} android.permission.RECORD_AUDIO')
adb(f'am force-stop {P}'); sh("sqlite3 -version"); mode('')
adb(f"sqlite3 /data/data/{P}/databases/sentry_activity.db \"delete from quota_limits\""); start()
n=len(replies()); cmd('Kia','Are you coming to college tomorrow?'); check('finished message answered',wait(lambda:len(to('Kia',n))==1,8)); time.sleep(1)
tap('Replies'); adb('input swipe 500 1700 500 500 400'); time.sleep(1); shot('replies2'); v=visible(); print(v); check('live feed on Replies',"LIVE" in v and 'Kia' in v and 'Sent' in v,v)
took=[float(m) for x in v for m in re.findall(r'in ([0-9.]+) s',x)]; check('finished message is fast',bool(took) and took[0]<3.2,took)
cmd('Squad','feed test',sender='Amit',group=True); time.sleep(2); tap('All recent messages',True); shot('feed'); v=visible(); print(v); check('feed shows skipped with reason',any('Group message' in x for x in v) and 'Skipped' in v,v); back()
# chat
tap('Chat'); shot('chat0'); tap('Summarise today’s replies'); q=len(prompts()); tap('Send'); shot('chat1'); check('chat answers',wait(lambda:has('finished'),12),visible()); shot('chat2')
p=(prompts()[q:] or [{'system':''}])[0]; check('summary uses real records','RECORDS' in p['system'] and 'Kia' in p['system'] and p.get('stream'),p)
mode('slow'); tap('New chat'); typ('hello there'); shot('keyboard'); q=len(prompts()); tap('Send'); time.sleep(1); tap('Stats'); time.sleep(6); tap('Chat'); mode(''); check('answer survives changing tabs',wait(lambda:has('finished'),12) and len(prompts())==q+1,visible()); check('no records in ordinary chat','RECORDS' not in prompts()[-1]['system'])
mode('down'); typ('will fail'); tap('Send'); check('chat shows the error',wait(lambda:has('Try again'),15),visible()); shot('chaterror'); check('message kept after error',has('will fail')); mode(''); tap('Try again'); check('try again works',wait(lambda:len([x for x in visible() if 'finished' in x])==2,12),visible())
mode('cut'); typ('cut me'); tap('Send'); check('cut answer kept with error',wait(lambda:has('Try again') and has('part two'),15),visible()); mode(''); tap('Dismiss')
tap('will fail'); shot('msgmenu'); check('message menu',has('Edit and send again') and has('Copy'),visible()); tap('Close')
typ('draft text'); tap('Chat history'); time.sleep(1); shot('history'); v=visible(); print(v); check('history lists chats',has('Hello there') and has('Clear all') and has('Search chats'),v)
back(); check('back returns to chat and keeps the draft',has('draft text'),visible()); tap('Chat history')
tap('Delete'); shot('deldialog'); tap('Cancel'); check('cancel keeps chats',has('Hello there')); tap('Delete'); tap('Delete'); time.sleep(1); check('one chat deleted',not has('Hello there') and has('Summarise'),visible())
adb(f'am force-stop {P}'); start(); tap('Chat history'); check('chats survive a restart',has('Summarise') and not has('Hello there'),visible())
tap('Clear all'); tap('Delete'); check('clear all',has('No saved chats'),visible()); back(); typ('will be saved'); tap('Send'); wait(lambda:has('finished'),12); adb(f'am force-stop {P}'); start(); tap('Chat history'); check('deleted chats stay deleted',has('Will be saved') and not has('Summarise'),visible())
adb('uiautomator dump /sdcard/u.xml'); m=re.search(r'checkable="true"[^>]*bounds="\[(\d+),(\d+)\]\[(\d+),(\d+)\]"',adb('cat /sdcard/u.xml')); a=list(map(int,m.groups())) if m else [0]*4; adb(f'input tap {(a[0]+a[2])//2} {(a[1]+a[3])//2}'); time.sleep(1); back(); tap('New chat'); typ('do not save'); tap('Send'); wait(lambda:has('finished'),12); check('unsaved chat says so',has('Not saved'),visible()); adb(f'am force-stop {P}'); start(); tap('Chat history'); check('unsaved chat is forgotten',not has('Do not save') and has('Will be saved'),visible()); back()
# settings and models
tap('Replies'); tap('Settings'); shot('hub'); tap('Me'); shot('me'); tap('Writing style',True); shot('style'); back(); tap('Apps'); shot('apps'); tap('Discord'); shot('app'); back(); back(); tap('Rules'); shot('rules'); tap('Flagged sentences'); shot('flags'); tap('Add sentence'); shot('flagdialog'); tap('Cancel'); back(); back(); tap('System'); shot('ai'); tap('Models'); tap('Test models',True); time.sleep(3); shot('models'); v=visible(); print(v); check('models tested',sum('Available' in x for x in v)>=3,v); back(); tap('Permissions',True); shot('general'); back(); tap('Backup',True); shot('backup'); back(); tap('About',True); back(); back(); v=visible(); check('back returns to Settings','Rules' in v,v); back()
prefs(model_main='gemini-old'); start(); tap('Replies'); tap('Settings'); tap('System'); tap('Models'); tap('Test models',True); time.sleep(4); adb('input swipe 500 900 500 1500 300'); time.sleep(1); check('retired model reported with choices',has('have this model') and has('gemini-9-flash'),visible()); shot('retired'); tap('gemini-9-flash'); time.sleep(1); check('tapping a model selects it','gemini-9-flash' in adb(f'cat {XML}')); back(); back(); back()
q=len(prompts()); cmd('Kia','which model are you using now?'); time.sleep(7); check('chosen model used',prompts()[q:] and prompts()[-1]['model']=='gemini-9-flash',prompts()[q:])
# alerts
mode('badkey'); cmd('Kia','what is wrong with the key?'); check('key alert',wait(lambda:note(47),15)); mode(''); cmd('Kia','is the key fine again?'); check('key alert clears',wait(lambda:not note(47),15))
mode('gone'); cmd('Kia','are all the models gone?'); check('models alert',wait(lambda:note(47),15)); adb('cmd statusbar expand-notifications'); time.sleep(2); shot('alerts'); tap('Gemini models are not available'); time.sleep(2); check('alert opens the right screen',has('GEMINI'),visible()); adb('cmd statusbar collapse'); back(); mode(''); adb(f'am force-stop {P}'); start(); cmd('Kia','and are the models back?'); check('models alert clears',wait(lambda:not note(47),15))
L=f'{P}/{P}.data.automation.SentryNotificationListener'
adb(f'cmd notification disallow_listener {L}'); check('access alert',wait(lambda:note(46),40)); adb(f'cmd notification allow_listener {L}'); check('access alert clears',wait(lambda:not note(46),40)); n=len(replies()); cmd('Kia','does it work again now?'); check('replies after access is back',wait(lambda:len(to('Kia',n))==1,12))
def bound(): return 'NotificationListener} (user 0): android.service' in '\n'.join(l for l in adb('dumpsys notification').splitlines() if 'SentryNotificationListener}' in l)
check('connected before the cut',bound()); adb(f'am broadcast -n {P}/.data.boot.SentryBootReceiver --ez unbind true'); time.sleep(3); check('really disconnected',not bound()); t0=time.time(); n=len(replies()); cmd('Kia','are you connected again?'); check('reconnects and answers what came in meanwhile',wait(lambda:len(to('Kia',n))==1,60),replies()[n:]); print('reconnected after',round(time.time()-t0)); print(sh('adb logcat -d -s SentryGuard SentryNotifListener')[-800:])
# voice: the real Google server refuses the fake key
start(); tap('Voice'); shot('voice'); tap('Start call'); time.sleep(12); v=visible(); shot('voiceerror'); print(v); check('voice shows a rejected key',any('API Key' in x or 'API key' in x for x in v) and 'Start call' in v,v)
# reboot
old=pid(); adb('reboot'); time.sleep(15); sh('adb wait-for-device'); 
for _ in range(60):
    if adb('getprop sys.boot_completed').strip()=='1': break
    time.sleep(3)
time.sleep(40); sh('adb root'); time.sleep(4); n=len(replies()); cmd('Amit','after reboot'); time.sleep(15)
check('works after reboot without opening the app',len(to('Amit',n))==1,(pid(),replies())); check('alarm back after reboot','SentryBootReceiver' in adb('dumpsys alarm'))
mode('dailyall'); n=len(replies()); cmd('Kia','is the quota finished?'); check('quota alert',wait(lambda:note(48),15)); check('quota: fallback, or none when one was just sent',wait(lambda:told('Not answered: Kia') or [r[2].startswith(FB) for r in to('Kia',n)]==[True],8),replies()[n:]); adb('cmd statusbar expand-notifications'); time.sleep(2); shot('quota'); adb('cmd statusbar collapse'); mode('')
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
