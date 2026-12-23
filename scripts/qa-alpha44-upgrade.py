#!/usr/bin/env python3
"""Real Alpha44 -> candidate upgrade. Disposable clean Android emulator only, no root."""
import hashlib, json, os, re, subprocess as sp, sys, time, uuid
import xml.etree.ElementTree as ET
from pathlib import Path
BASE = 'a49007fff4f5e04ba01c0ce60413615ce65e8b984b1d897fb768329beccb8f40'
CERT = '6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff'
PKG = 'com.unvrsl.tv.next'
HOME = PKG + '/com.gathin.tvhome.MainActivity'
RECOVERY = PKG + '/com.gathin.tvhome.RecoveryActivity'
ACTION = 'android.intent.action.MAIN'
CAT = 'android.intent.category.HOME'
OLD, NEW, OUT = Path(sys.argv[1]), None if sys.argv[2]=='baseline' else Path(sys.argv[2]), Path(sys.argv[3])
OUT.mkdir(parents=True,exist_ok=True)
BT = Path(os.environ['ANDROID_HOME'])/'build-tools'/'34.0.0'
def run(*args, data=None): return sp.run(list(map(str,args)),input=data,stdout=sp.PIPE,stderr=sp.PIPE,check=True,timeout=120).stdout
def shell(*args): return run('adb','shell',*args).decode().strip()
def require(value,message):
    if not value: raise ValueError(message)
def hash_(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def info(p):
    bad=run(BT/'aapt','dump','badging',p).decode()
    m=re.search(r"^package: name='([^']+)' versionCode='([0-9]+)' versionName='([^']+)'",bad,re.M)
    sign=run(BT/'apksigner','verify','--verbose','--print-certs',p).decode()
    certs=re.findall(r'^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$',sign,re.M)
    require(m and m[1]==PKG and certs==[CERT],f'Wrong package or signer on {p.name}')
    size=p.stat().st_size
    require(0<size<=20*1024*1024,'APK outside original Alpha44 OTA size limit')
    sdk=re.search(r"^sdkVersion:'(\d+)'",bad,re.M)
    native=re.search(r"^native-code:\s*(.*)$",bad,re.M)
    require(sdk,'Missing minSdkVersion')
    return dict(package=m[1],code=int(m[2]),name=m[3],signer=certs[0],sha256=hash_(p),size=size,minSdk=int(sdk[1]),abis=sorted(re.findall(r"'([^']+)'",native[1])) if native else [])
def key(k):shell('input','keyevent',k);time.sleep(.35)
def tree():
    for _ in range(4):
        try:
            shell('uiautomator','dump','/sdcard/qa-tree.xml')
            return ET.fromstring(run('adb','exec-out','cat','/sdcard/qa-tree.xml'))
        except (ET.ParseError,sp.SubprocessError):time.sleep(.6)
    raise RuntimeError('No Android UI tree')
def labels(t):
    return [s for node in t.iter('node') for s in (node.get('text',''),node.get('content-desc','')) if s]
def lookup(t,labels_):
    names=set(labels_)
    return next((n for n in t.iter('node') if names.intersection((n.get('text'),n.get('content-desc'))) and n.get('bounds')),None)
def tap(*names):
    t=tree();n=lookup(t,names)
    require(n is not None, f'No control {names}; visible: {labels(t)[:40]}')
    hit(n)
def hit(n):
    l,t,r,b=map(int,re.findall(r'-?\d+',n.get('bounds','')))
    require(r>l and b>t,'control has no hit target')
    shell('input','tap',str((l+r)//2),str((t+b)//2));time.sleep(.5)
def shot(name):
    (OUT/(name+'.png')).write_bytes(run('adb','exec-out','screencap','-p'))
    (OUT/(name+'.xml')).write_bytes(ET.tostring(tree(),encoding='utf-8'))
def home():
    return shell('cmd','package','resolve-activity','--brief','-a',ACTION,'-c',CAT).splitlines()[-1].strip()
def launchhome():
    key('HOME');time.sleep(1.0)
    require(home()==HOME,'Default HOME changed')
def identity(code):
    d=shell('dumpsys','package',PKG)
    m=re.search(r'^\s*userId=(\d+)',d,re.M)
    f=re.search(r'^\s*firstInstallTime=(.+)',d,re.M)
    require(m and f and re.search(r'\bversionCode='+str(code)+r'\b',d),'UID/time/version not found in package state')
    return {'uid':m[1],'firstInstallTime':f[1].strip(),'home':home()}
def verify_ui_note(value):
    t=tree();require(any(value in s for s in labels(t)),f'Visible saved note missing: {labels(t)[:50]}')
def old_notes():
    for tries in range(9):
        t=tree()
        notes=lookup(t,('Заметки','Notes','Добавить заметку или список'))
        if notes is not None:hit(notes);break
        if tries==0:
            # Touching the booted home restores focus from system startup surfaces.
            key('DPAD_RIGHT')
        key('DPAD_DOWN')
    tap('Обычная заметка')
def main():
    report={'baseline':info(OLD),'candidate':info(NEW) if NEW else None}
    require(report['baseline']['code']==63 and report['baseline']['sha256']==BASE,'Not exact stock Alpha44')
    if NEW:
        old,new=report['baseline'],report['candidate']
        require(new['code']>old['code'],'Non-increasing versionCode')
        require(new['minSdk']<=old['minSdk'],'Drops Android versions accepted by original APK')
        require(not new['abis'] or (old['abis'] and set(old['abis']).issubset(new['abis'])),'Drops CPU architectures')
    require(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1','Refusing to run on a real TV')
    require(('package:'+PKG) not in shell('pm','list','packages',PKG).splitlines(),'Refusing to overwrite existing app or data; fresh emulator required')
    require('Success' in run('adb','install',OLD).decode(),'Original install failed')
    shell('cmd','package','set-home-activity',HOME)
    launchhome();shot('01-baseline-home')
    theme_uri='content://'+PKG+'.theme/config.json'
    theme=b'{"columns":5,"animations":false}\n'
    run('adb','shell','content','write','--uri',theme_uri,data=theme)
    require(run('adb','exec-out','content','read','--uri',theme_uri)==theme,'Could not save theme with existing public tool')
    seed='Alpha44Note'+uuid.uuid4().hex[:8]
    old_notes()
    t=tree();edit=next((x for x in t.iter('node') if x.get('class')=='android.widget.EditText'),None)
    require(edit is not None,'Missing original note editor');hit(edit)
    shell('input','text',seed);time.sleep(.4)
    t=tree()
    if lookup(t,('Сохранить','СОХРАНИТЬ','Save','SAVE')) is None:key('BACK')
    tap('Сохранить','СОХРАНИТЬ','Save','SAVE')
    verify_ui_note(seed);shot('02-baseline-saved-note')
    report['before']=identity(63);report['seed']=seed
    if NEW:
        middle=os.environ.get('QA_MIDDLE')
        if middle:
            mid=info(Path(middle));require(mid['code']==64 and mid['sha256']=='3a9aa29e215200f767c6e0097b3f3792f97bccb434bf0724218f8008ecd8c628','Not trusted Alpha45')
            require('Success' in run('adb','install','-r',middle).decode(),'Alpha45 intermediate install failed')
            require(identity(64)==report['before'],'Alpha45 identity changed');report['intermediate']=mid
        require(report['candidate']['code']==65 and report['candidate']['sha256']=='c072b6b9f6bd16b4b4269c2dd668a358b9fc59c4826f54d39bc6382654b5b745','Not exact Alpha46')
        require('Success' in run('adb','install','-r',NEW).decode(),'In-place install failed')
        report['after']=identity(report['candidate']['code'])
        require(report['after']==report['before'],'Original UID, installation time or HOME did not survive update')
        require(run('adb','exec-out','content','read','--uri',theme_uri)==theme,'Existing theme file not preserved')
        launchhome();shot('03-after-home')
        t=tree();welcome=lookup(t,('Get started','Начать'))
        if welcome is not None:hit(welcome)
        # Navigate only with an actual DPAD. Reset onto a known app row via the Home tab.
        tap('Home','Главная')
        key('DPAD_UP')
        key('DPAD_RIGHT');key('DPAD_RIGHT');key('DPAD_RIGHT')
        def focus_has(*wanted):
            t=tree(); fs=[n for n in t.iter('node') if n.get('focused')=='true']
            vals=[x for n in fs for x in labels(n)]
            require(any(s.lower() in v.lower() for s in wanted for v in vals),f'Focus not {wanted}: {vals}')
        focus_has('VPN')
        shot('07-vpn-focused')
        key('DPAD_CENTER')
        require(any('VPN-клиент' in l for l in labels(tree())),'Short OK did not show real VPN client choice')
        shot('08-vpn-short')
        key('BACK');focus_has('VPN')
        shell('input','keyevent','--longpress','KEYCODE_DPAD_CENTER');time.sleep(.8)
        require(any('VPN и сеть' in l for l in labels(tree())),'Holding OK did not open network options')
        shot('09-vpn-long')
        key('BACK');focus_has('VPN');key('DPAD_DOWN');focus_has('Network','Сеть')
        key('DPAD_LEFT');focus_has('Rates','Курсы');key('DPAD_LEFT');focus_has('Weather','Погода');key('DPAD_LEFT');focus_has('Notes','Заметки')
        key('DPAD_UP');t=tree();f=[n for n in t.iter('node') if n.get('focused')=='true'];require(bool(f),'No shelf focus');require(any('Applications'==l or 'Приложения'==l for l in labels(t)),'App shelf missing')
        time.sleep(1.3);shot('03b-atelier-home');report['remote']={'headerVPN':True,'shortOK':'client chooser','longOK':'VPN options','tools':'Network, Rates, Weather, Notes','shelf':True}
        tap('Notes','Заметки');verify_ui_note(seed);shot('04-upgraded-profile-note')
        shell('am','force-stop',PKG);launchhome()
        tap('Notes','Заметки');verify_ui_note(seed);shot('05-cold-restart-note')
        tap('Settings','Настройки');shot('05b-atelier-settings')
        tap('System','Система')
        t=tree()
        actual=lookup(t,('System','Система'));prev=lookup(t,('Appearance','Оформление'))
        require(actual is not None and actual.get('selected')=='true','Active System category has no semantic selection')
        require(prev is not None and prev.get('selected')=='false','Inactive category still selected')
        shot('05c-atelier-system')
        r=shell('am','start','-W','-n',RECOVERY)
        require('Status: ok' in r and 'Error' not in r,'Recovery launch failed')
        require(any('Восстановление' in s for s in labels(tree())),'No recovery title')
        time.sleep(1.6);shot('06-recovery')
        key('DPAD_DOWN');time.sleep(.6);shot('06b-recovery-focus')
    (OUT/'result.json').write_text(json.dumps(report,indent=2))
    print('PASS: '+('signed in-place Android update preserved HOME+UID+install time, existing theme and note through cold restart, Recovery launches' if NEW else 'verified official Alpha44 and created synthetic note in original UI'),flush=True)
if __name__=='__main__':
    try: main()
    except Exception:
        try:shot('failure');(OUT/'activity.txt').write_text(shell('dumpsys','activity','activities'))
        except Exception:pass
        raise
