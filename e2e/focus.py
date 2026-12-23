L=f'{P}/{P}.data.automation.SentryNotificationListener'
adb(f'pm grant {P} android.permission.RECORD_AUDIO')
def state(t):
    d=adb('dumpsys notification'); i=d.find('Notification listeners'); k=d[i:i+4000]
    print('STATE',t,'pid',pid(),'up',adb('cut -d. -f1 /proc/uptime').strip()); print('\n'.join(l for l in k.splitlines() if 'entry' in l.lower())[:1500])
def works(name,secs):
    t=time.time(); n=len(replies()); cmd('Kia','are you connected again?'); ok=wait(lambda:len(to('Kia',n))>=1,secs); print(name,'after',round(time.time()-t)); check(name,ok); state(name); return ok
state('begin'); adb('logcat -c')
works('baseline',12)
adb('cmd activity set-bg-restriction-level %s unrestricted'%P)
for _ in range(4): adb(f'for p in $(pidof {P}); do kill -9 $p; done'); time.sleep(4)
state('killed often'); works('back after repeated kills',150)
print(sh('adb logcat -d -s SentryGuard SentryNotifListener NotificationListeners ManagedServices ActivityManager')[-7000:]); adb('logcat -c')
adb(f'pm disable {L}'); time.sleep(12); state('disabled'); adb(f'pm enable {L}'); time.sleep(5); state('enabled'); works('back after disable and enable',150)
print(sh('adb logcat -d -s SentryGuard SentryNotifListener NotificationListeners ManagedServices ActivityManager')[-9000:])
start(); works('after opening the app',90)
open('mode','w').write('dailyall'); n=len(replies()); cmd('Kia','is the quota finished?'); check('quota alert',wait(lambda:note(48),15)); check('fallback at quota',wait(lambda:len(to('Kia',n))==1,8)); adb('cmd statusbar expand-notifications'); time.sleep(2); shot('quota'); adb('cmd statusbar collapse')
print('FAILED',fails) if fails else print('ALL PASSED'); sys.exit(bool(fails))
