#!/usr/bin/env python3
"""Stock upstream Android UI QA. Disposable emulator only. No HOME/ADB permissions changes."""
from pathlib import Path
import subprocess as sp, sys, os, re, time, json, hashlib, xml.etree.ElementTree as ET
P=Path(sys.argv[1]); OUT=Path(sys.argv[2]); OUT.mkdir(parents=True,exist_ok=True)
PKG="com.unvrsl.tv.universal"; MAIN=PKG+"/com.techgenius.tvoslauncher.MainActivity"
BT=Path(os.environ["ANDROID_HOME"])/"build-tools/34.0.0"
def run(*a):return sp.check_output(list(map(str,a)),stderr=sp.STDOUT,timeout=140)
def shell(*a):return run("adb","shell",*a).decode().strip()
def req(ok,msg):
    if not ok: raise RuntimeError(msg)
def key(k):shell("input","keyevent",k);time.sleep(.45)
def tree():
    for _ in range(3):
        try:
            shell("uiautomator","dump","/sdcard/qa-tree.xml")
            return ET.fromstring(run("adb","exec-out","cat","/sdcard/qa-tree.xml"))
        except (ET.ParseError,sp.SubprocessError):time.sleep(1)
    raise RuntimeError("UIAutomator dump unavailable")
def labels(t):
    return [s for n in t.iter("node") for s in (n.get("text"),n.get("content-desc")) if s]
def shot(name):
    time.sleep(1.3);(OUT/(name+".png")).write_bytes(run("adb","exec-out","screencap","-p"))
    t=tree();(OUT/(name+".xml")).write_bytes(ET.tostring(t,encoding="utf-8"));return t
def find(t,s):
    return next((n for n in t.iter("node") if n.get("text")==s or n.get("content-desc")==s),None)
def tap(s,limit=9):
    for _ in range(limit):
        t=tree();n=find(t,s)
        if n is not None:
            l,top,r,b=map(int,re.findall(r"-?\d+",n.get("bounds","")))
            if r>l and b>top:
                shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(.7);return
        key("DPAD_DOWN")
    raise RuntimeError("Missing "+s+": "+str(labels(tree())))
def ready(label):
    for _ in range(8):
        if find(tree(),label) is not None:return
        time.sleep(1)
    raise RuntimeError("Expected "+label+": "+str(labels(tree())))
def home():return shell("cmd","package","resolve-activity","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.HOME").splitlines()[-1]
def focus(t):return [(n.get("class"),n.get("bounds"),labels(n)) for n in t.iter("node") if n.get("focused")=="true"]
def panel(name):
    # Stock public MainActivity intent entry; not hidden settings or patched test hook.
    shell("am","start","-W","-n",MAIN,"--es","panel",name);time.sleep(1.3)

LONG="UniversalTVProfileForLivingRoom"
def check_profile(name=None):
    ready("Create Your Profile")
    t=tree()
    text=labels(t)
    req(all(x in text for x in ["Name","Profile PIN Lock","Continue"]),"Profile omitted name, PIN or Continue")
    # Three rows, no other clickable/focusable choices; old emoji cells would be additional.
    click=[n for n in t.iter('node') if n.get('package')==PKG and n.get('clickable')=='true' and n.get('focusable')=='true']
    print("Profile controls",[(n.get('bounds'),labels(n)) for n in click],flush=True)
    req(len(click)==3,"Unexpected profile controls, expected exactly Name/PIN/Continue")
    if name: req(name in text,"Saved name missing: "+str(text))
    return t
def focus_row(label):
    f=focus(tree())
    req(any(label in row[2] for row in f),f'Incorrect focus {f}, expected {label}')
def type_long_name():
    # Open via D-pad, type using emulator's software keyboard event input.
    focus_row("Name");key("DPAD_CENTER");ready("Your name")
    t=tree()
    edit=next((n for n in t.iter('node') if n.get('class')=='android.widget.EditText'),None)
    req(edit is not None,"Name editor missing")
    old=edit.get('text','')
    shell("input","keyevent","KEYCODE_MOVE_END")
    for _ in old:shell("input","keyevent","KEYCODE_DEL")
    shell("input","text",LONG)
    # UI editor uses standard OK and Cancel; allow IME Back.
    if find(tree(),"OK") is None:key("BACK")
    tap("OK");check_profile(LONG)
    if not focus(tree()):key("DPAD_UP")
def finish_setup():
    ready("Appearance");shot("03-look");tap("Classic")
    ready("Choose a Background");tap("Midnight",limit=18)
    ready("Weather");tap("Don't Show Weather")
    ready("Presentation");tap("Continue")
    ready("Finish Setting Up");tap("Mode: Manual Setup (Without ADB)")
    time.sleep(2)
    for x in ["Don't allow","Deny","DENY"]:
        if find(tree(),x) is not None:tap(x);break
    tap("Continue")
    ready("Make Universal TV Default Home");tap("Continue")
    ready("Button Mapper");tap("Continue")
    ready("You're All Set");shot("06-all-set");tap("Go to Home Screen")
    if find(tree(),"Not Now") is not None:tap("Not Now")
    time.sleep(1.3);shot("07-home")

import shutil,uuid
STOCK="com.techgenius.tvoslauncher"
CERT="6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff"
BASE=Path(sys.argv[1]); CAND=Path(sys.argv[3]); OFFICIAL=Path(sys.argv[4]); BAD=Path(sys.argv[5]); SERVE=Path(sys.argv[6])
ROOT="http://10.0.2.2:8765/"
def app_version(pkg):
    out=shell('dumpsys','package',pkg)
    return int(re.search(r'\bversionCode=(\d+)',out)[1])
def identity(pkg):
    d=shell('dumpsys','package',pkg)
    return [re.search(r'^\s*userId=(\d+)',d,re.M)[1],re.search(r'^\s*firstInstallTime=(.+)',d,re.M)[1]]
def installed(pkg):return 'package:'+pkg in shell('pm','list','packages',pkg).splitlines()
def installed_hash(pkg):
    path=shell('pm','path',pkg).splitlines()[0][len('package:'):]
    dest=OUT.parent/(pkg+'.apk');run('adb','pull',path,dest);return hashlib.sha256(dest.read_bytes()).hexdigest()
def write_manifest(path=CAND,code=20,version="2.5.0-universal.1",**over):
    loc=SERVE/f"universal-tv-code-{code}"
    loc.mkdir(exist_ok=True,parents=True);shutil.copyfile(path,loc/"Universal-TV.apk")
    d={"schema":1,"package":PKG,"signer":CERT,"versionCode":code,"versionName":version,"size":path.stat().st_size,"sha256":hashlib.sha256(path.read_bytes()).hexdigest(),"apkUrl":ROOT+f"universal-tv-code-{code}/Universal-TV.apk","changelog":"Test update"}
    d.update(over);m=SERVE/"universal-tv-ota";m.mkdir(exist_ok=True,parents=True);(m/"update.json").write_text(json.dumps(d))
def launch(pkg,name,args=()):
    shell("am","start","-W","-n",pkg+"/"+name,*args);time.sleep(1.2)
def updates():
    launch(PKG,'com.techgenius.tvoslauncher.SettingsActivity',('--es','page','updates'))
    ready("Check for updates")
def prompt():
    tap("Check for updates");ready("Install");shot("ota-update-prompt")
def wait_for_no_update():
    time.sleep(4)
    t=tree();req(find(t,"Install") is None,"Invalid manifest presented an install prompt")
def grant_installs():
    prompt();tap("Install")
    ready("Open settings");tap("Open settings")
    t=tree();n=next((x for x in t.iter('node') if x.get('checkable')=='true' and x.get('checked')=='false'),None)
    req(n is not None,"No Android allow-install-source switch")
    l,top,r,b=map(int,re.findall(r"-?\d+",n.get('bounds','')))
    shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(1);shot("ota-permission");key("BACK");ready("Check for updates")
def no_installer(tag):
    time.sleep(6)
    t=shot("reject-"+tag);req(not any("packageinstaller" in n.get('package','').lower() for n in t.iter("node")),"Unsafe update reached installer")
    req(app_version(PKG)==19,"Unexpected update installed")
def initial_home():
    # The Google emulator may briefly resolve SDK Setup during first provisioning.
    for _ in range(45):
        h=home()
        if 'sdksetup' not in h.lower() and 'resolveractivity' not in h.lower() and '/' in h:
            return h
        key('HOME');time.sleep(2)
    raise RuntimeError('No stable original HOME after emulator setup')
def main():
    req(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    req(not installed(PKG) and not installed(STOCK),"Fresh emulator required")
    prev=initial_home();shell('cmd','package','set-home-activity',prev)
    req('Success' in run('adb','install',OFFICIAL).decode(),"Stock install failed")
    if home()!=prev:shell('cmd','package','set-home-activity',prev)
    stock_before=identity(STOCK);stock_digest=installed_hash(STOCK)
    req(stock_digest=='43e01fba3bd6d518f092344dc8367f949e7ee099a3e98e4859a3fa678d953691',"Wrong stock")
    req('Success' in run('adb','install',BASE).decode(),"Test baseline install failed")
    if home()!=prev:shell('cmd','package','set-home-activity',prev)
    before=identity(PKG)
    shell('am','start','-W','-n',MAIN);ready('Get Started');tap('Get Started');check_profile()
    if not focus(tree()):key('DPAD_UP')
    type_long_name();shot('01-baseline-neutral-profile')
    key('DPAD_DOWN');focus_row('Profile PIN Lock');key('DPAD_DOWN');focus_row('Continue');key('DPAD_CENTER')
    finish_setup();req(home()==prev,"Setup auto replaced HOME")
    updates()
    write_manifest(package="wrong.package");tap("Check for updates");wait_for_no_update();shot("reject-manifest-package")
    write_manifest(signer="0"*64);tap("Check for updates");wait_for_no_update();shot("reject-manifest-signer")
    write_manifest(size=40000000);tap("Check for updates");wait_for_no_update();shot("reject-manifest-size")
    write_manifest(code=19);tap("Check for updates");wait_for_no_update();shot("reject-version-downgrade")
    write_manifest();grant_installs()
    write_manifest(sha256="0"*64);prompt();tap("Install");no_installer("hash")
    write_manifest(size=CAND.stat().st_size-1);prompt();tap("Install");no_installer("size")
    write_manifest(path=OFFICIAL);prompt();tap("Install");no_installer("package")
    write_manifest(path=BAD);prompt();tap("Install");no_installer("signature")
    write_manifest(code=21,version="2.5.0-universal.2");prompt();tap("Install");no_installer("archive-version")
    write_manifest();prompt();tap("Install")
    # Only the normal Android package installer can advance here.
    t=None
    for _ in range(25):
        t=tree();n=find(t,'Update') or find(t,'Install')
        if any('packageinstaller' in x.get('package','').lower() for x in t.iter('node')):break
        time.sleep(1)
    req(any('packageinstaller' in x.get('package','').lower() for x in t.iter('node')),"No genuine system installer")
    req(app_version(PKG)==19,"Upgrade installed before confirmation")
    shot("02-native-installer")
    labels_=labels(t)
    tap("Update" if "Update" in labels_ else "Install")
    for _ in range(30):
        if app_version(PKG)==20:break
        time.sleep(1)
    req(app_version(PKG)==20 and identity(PKG)==before,"Version/UID/install time not preserved")
    req(identity(STOCK)==stock_before and installed_hash(STOCK)==stock_digest,"Original tvOS altered")
    req(installed_hash(PKG)==hashlib.sha256(CAND.read_bytes()).hexdigest(),"Installed APK differs from exact signed release")
    for s in ("Done","DONE"):
        if find(tree(),s) is not None:tap(s);break
    req(home()==prev,"Upgrade changed system HOME")
    shell('am','force-stop',PKG);launch(PKG,'com.techgenius.tvoslauncher.SettingsActivity',('--es','page','quick'))
    tap("Run first-time setup again…",limit=18);ready("Get Started");tap("Get Started");check_profile(LONG)
    shot("03-candidate-restored-profile")
    req(home()==prev and identity(PKG)==before,"Candidate altered HOME or data identity")
    result={"candidate":hashlib.sha256(CAND.read_bytes()).hexdigest(),"size":CAND.stat().st_size,"package":PKG,"versionCode":20,"cert":CERT,"oldUid":before,"currentUid":identity(PKG),"stock_preserved":True,"home_preserved":True,"positive_native_installer":True,"rejected":["manifest package","manifest signer","manifest size","downgrade","hash","archive size","archive package","archive signer","archive version"],"profile_preserved":LONG}
    print(json.dumps(result,indent=2),flush=True);(OUT/'result.json').write_text(json.dumps(result,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:shot('failure');(OUT/'activity.txt').write_text(shell('dumpsys','activity','activities'))
        except Exception:pass
        raise
