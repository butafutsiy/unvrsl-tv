#!/usr/bin/env python3
"""Actual published Universal TV code20 -> signed code21, manual native Files installer.
Disposable Android emulator ONLY. Does not publish or mutate live update manifests.
CLI: python3 qa/qa-code20-real-upgrade.py BASE20.apk CAND21.apk STOCK.apk EVIDENCE_DIR
"""
from pathlib import Path
import subprocess as sp, sys, os, re, time, json, hashlib, xml.etree.ElementTree as ET
BASE, CAND, STOCKAPK, OUT = map(Path, sys.argv[1:5])
OUT.mkdir(parents=True, exist_ok=True)
PKG="com.unvrsl.tv.universal"; STOCK="com.techgenius.tvoslauncher"
MAIN=PKG+"/com.techgenius.tvoslauncher.MainActivity"
SETTINGS=PKG+"/com.techgenius.tvoslauncher.SettingsActivity"
CERT="6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff"
BASESHA="9229d8f6136c3f40b28b116226b7bf21dc4fa85b07dcdb90580e7ed925cde2ab"
STOCKSHA="43e01fba3bd6d518f092344dc8367f949e7ee099a3e98e4859a3fa678d953691"
BT=Path(os.environ["ANDROID_HOME"])/"build-tools/34.0.0"
PROFILE="UniversalTVProfileForLivingRoom"
NOTE="RealUpgradeFixtureMemo"
APKNAME="Universal-TV-code21.apk"
DEST="/sdcard/Download/"+APKNAME

def run(*a): return sp.check_output(list(map(str,a)),stderr=sp.STDOUT,timeout=140)
def shell(*a): return run("adb","shell",*a).decode().strip()
def req(ok,msg):
    if not ok: raise RuntimeError(msg)
def key(k):shell("input","keyevent",k);time.sleep(.45)
def tree():
    for _ in range(3):
        try:
            shell("uiautomator","dump","/sdcard/real-upgrade-tree.xml")
            return ET.fromstring(run("adb","exec-out","cat","/sdcard/real-upgrade-tree.xml"))
        except (ET.ParseError,sp.SubprocessError):time.sleep(1)
    raise RuntimeError("UIAutomator dump unavailable")
def labels(t):
    return [s for n in t.iter("node") for s in (n.get("text"),n.get("content-desc")) if s]
def shot(name):
    time.sleep(1.1);(OUT/(name+".png")).write_bytes(run("adb","exec-out","screencap","-p"))
    t=tree();(OUT/(name+".xml")).write_bytes(ET.tostring(t,encoding="utf-8"));return t
def find(t,s):
    return next((n for n in t.iter("node") if (n.get("text") or "").casefold()==s.casefold() or (n.get("content-desc") or "").casefold()==s.casefold() or (n.get("content-desc") or "").casefold().startswith(s.casefold()+", ")),None)
def click(n):
    l,top,r,b=map(int,re.findall(r"-?\d+",n.get("bounds","")))
    req(r>l and b>top,"Empty UI bounds")
    shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(.7)
def tap(s,limit=9):
    for _ in range(limit):
        n=find(tree(),s)
        if n is not None:
            try: click(n);return
            except RuntimeError: pass
        key("DPAD_DOWN")
    raise RuntimeError("Missing "+s+": "+str(labels(tree())))
def ready(label):
    for _ in range(12):
        if find(tree(),label) is not None:return
        time.sleep(1)
    raise RuntimeError("Expected "+label+": "+str(labels(tree())))
def home():return shell("cmd","package","resolve-activity","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.HOME").splitlines()[-1]
def initial_home():
    for _ in range(45):
        h=home()
        if 'sdksetup' not in h.lower() and 'resolveractivity' not in h.lower() and '/' in h:return h
        key('HOME');time.sleep(2)
    raise RuntimeError("No stable original HOME")
def app_version(pkg):
    return int(re.search(r'\bversionCode=(\d+)',shell('dumpsys','package',pkg))[1])
def identity(pkg):
    d=shell('dumpsys','package',pkg)
    return [re.search(r'^\s*userId=(\d+)',d,re.M)[1],re.search(r'^\s*firstInstallTime=(.+)',d,re.M)[1]]
def installed(pkg):return 'package:'+pkg in shell('pm','list','packages',pkg).splitlines()
def installed_hash(pkg,tag):
    p=shell('pm','path',pkg).splitlines()[0][len('package:'):]
    dest=OUT.parent/(tag+".apk");run('adb','pull',p,dest)
    try:return hashlib.sha256(dest.read_bytes()).hexdigest()
    finally:dest.unlink()
def digest(p):return hashlib.sha256(p.read_bytes()).hexdigest()
def verify_candidate(path,ver):
    sig=run(BT/"apksigner","verify","--print-certs",path).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signing cert")
    bad=run(BT/"aapt","dump","badging",path).decode()
    req("package: name='"+PKG+"' versionCode='"+str(ver)+"'" in bad,"Wrong package/version")
    (OUT/("signed-"+str(ver)+".txt")).write_text(sig+"\n"+bad)
def focus_row(label):
    t=tree()
    req(any(label in labels(n) for n in t.iter("node") if n.get("focused")=="true"),"Wrong focus: "+label)
def setup():
    shell('am','start','-W','-n',MAIN);ready('Get Started');tap('Get Started')
    ready("Create Your Profile");tap("Name");ready("Your name")
    edit=next((n for n in tree().iter("node") if n.get("class")=="android.widget.EditText"),None)
    req(edit is not None,"Name editor missing")
    shell("input","keyevent","KEYCODE_MOVE_END")
    for _ in edit.get("text",""):shell("input","keyevent","KEYCODE_DEL")
    shell("input","text",PROFILE)
    if find(tree(),"OK") is None:key("BACK")
    tap("OK");ready(PROFILE);shot("01-code20-profile")
    tap("Continue");ready("Appearance");tap("Classic")
    ready("Choose a Background");tap("Midnight",limit=18)
    ready("Weather");tap("Use My Location")
    ready("Presentation");tap("Continue")
    ready("Finish Setting Up");tap("Mode: Manual Setup (Without ADB)")
    time.sleep(2)
    for x in ["Don't allow","Deny","DENY"]:
        if find(tree(),x) is not None:tap(x);break
    tap("Continue");ready("Make Universal TV Default Home");tap("Continue")
    ready("Button Mapper");tap("Continue");ready("You're All Set");tap("Go to Home Screen")
    if find(tree(),"Not Now") is not None:tap("Not Now")
    time.sleep(2);key("DPAD_UP")
def show_home():
    shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",MAIN);time.sleep(2)
    key("DPAD_UP");ready("Shared Notes")
def seed_note():
    ready("Shared Notes");tap("Shared Notes");ready("QUICK NOTE / MEMO")
    es=[n for n in tree().iter("node") if n.get("class")=="android.widget.EditText"]
    req(len(es)>=2,"Native memo editor missing")
    click(es[-1]);shell("input","keyevent","KEYCODE_MOVE_END");shell("input","text",NOTE);key("BACK")
    if find(tree(),"Save & Close") is not None:tap("Save & Close")
    ready(NOTE);shot("02-code20-note")
def seed_settings():
    ready("Exchange rates");tap("Exchange rates");ready("Choose widget symbols")
    tap("Choose widget symbols");ready("Save selection")
    tap("○  CNY");tap("✓  USDT");tap("Save selection");ready("Choose widget symbols")
    key("BACK");t=shot("03-code20-settings")
    rate=find(t,"Exchange rates")
    req(rate is not None and any("CNY " in s for s in labels(rate)) and not any("USDT " in s for s in labels(rate)),"Settings baseline not changed")
def top_package():
    out=shell("dumpsys","activity","activities")
    m=re.search(r"(?:mResumedActivity|topResumedActivity):.*?\bu\d+\s+([^ /]+)",out)
    return m.group(1) if m else ""
def open_files():
    # AOSP/Google DocumentsUI is the genuine Files UI; use an ordinary directory action.
    # This file path is a public Downloads file, not package-manager storage. adb only
    # copies bytes; PackageInstaller remains responsible for authorization and replacement.
    shell("mkdir","-p","/sdcard/Download");run("adb","push",CAND,DEST)
    remote=shell("sha256sum",DEST).split()[0];req(remote==digest(CAND),"Transferred APK mismatch")
    # Scanning lets Downloads/Recent list the APK; directory view avoids filtering.
    shell("am","broadcast","-a","android.intent.action.MEDIA_SCANNER_SCAN_FILE","-d","file://"+DEST)
    uri="content://com.android.externalstorage.documents/document/primary%3ADownload"
    for package in ("com.google.android.documentsui","com.android.documentsui"):
        if not installed(package):continue
        for args in (
          ("-a","android.intent.action.VIEW","-d",uri,"-t","vnd.android.document/directory","-p",package),
          ("-a","android.intent.action.MAIN","-c","android.intent.category.APP_FILES","-p",package),
          ("-n",package+"/com.android.documentsui.files.FilesActivity")
        ):
            try:
                result=shell("am","start","-W",*args);time.sleep(1.2)
                if "Error" not in result and top_package()==package:return package
            except sp.CalledProcessError:continue
    raise RuntimeError("Genuine DocumentsUI was not available")
def choose_apk():
    for _ in range(6):
        t=tree()
        n=find(t,APKNAME) or next((n for n in t.iter("node") if APKNAME in (n.get("text") or "") or APKNAME in (n.get("content-desc") or "")),None)
        if n is not None:click(n);return
        for target in ("Downloads","Download","Internal storage","Pixel 2","Show roots","Open navigation drawer"):
            n=find(t,target)
            if n is not None:
                click(n);break
        else:
            # Standard Files navigation drawer icon, UIAutomator descriptions vary.
            n=next((n for n in t.iter("node") if "navigation drawer" in (n.get("content-desc") or "").lower() or "show roots" in (n.get("content-desc") or "").lower()),None)
            if n is not None:click(n)
            else:break
        time.sleep(.8)
    raise RuntimeError("APK not visible in genuine Files: "+str(labels(tree())))
def installer_visible(t):
    return any("packageinstaller" in (n.get("package") or "").lower() for n in t.iter("node"))
def authorize_install(files_package):
    # The standard installer may require per-source Android authorization.
    # Permission is toggled only through visible Android Settings, never appops.
    permission=False
    for _ in range(15):
        t=tree();ls=labels(t)
        if installer_visible(t) and (find(t,"Update") is not None or find(t,"Install") is not None):return t,permission
        if find(t,"Settings") is not None and ("unknown" in " ".join(ls).lower() or installer_visible(t)):
            shot("04-install-source-warning");tap("Settings");time.sleep(1)
            t=tree()
            req(any("settings" in (n.get("package") or "").lower() for n in t.iter("node")),"Not native Android Settings")
            n=next((n for n in t.iter("node") if n.get("checkable")=="true" and n.get("checked")=="false"),None)
            req(n is not None,"Missing source authorization switch: "+str(labels(t)))
            click(n);permission=True;shot("05-install-source-permission");key("BACK");time.sleep(1)
            if top_package()==files_package: choose_apk()
        elif find(t,"Package installer") is not None:
            tap("Package installer")
            for x in ("Just once","JUST ONCE"):
                if find(tree(),x) is not None:tap(x);break
        else:time.sleep(1)
    raise RuntimeError("Native installer prompt missing: "+str(labels(tree())))
def main():
    req(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    req(not installed(PKG) and not installed(STOCK),"Fresh emulator required")
    req(digest(BASE)==BASESHA and BASE.stat().st_size==7423649,"Wrong immutable published baseline")
    req(digest(STOCKAPK)==STOCKSHA,"Wrong original stock")
    verify_candidate(BASE,20);verify_candidate(CAND,21)
    prev=initial_home();shell("cmd","package","set-home-activity",prev)
    req('Success' in run("adb","install",STOCKAPK).decode(),"Stock install failed")
    if home()!=prev:shell("cmd","package","set-home-activity",prev)
    stock_id=identity(STOCK);req(installed_hash(STOCK,"stock-before")==STOCKSHA,"Stock hash differs")
    req('Success' in run("adb","install",BASE).decode(),"Published code20 install failed")
    if home()!=prev:shell("cmd","package","set-home-activity",prev)
    before=identity(PKG);req(app_version(PKG)==20 and installed_hash(PKG,"base-before")==BASESHA,"Installed baseline differs")
    setup();seed_note();seed_settings()
    req(home()==prev,"Setup changed system HOME")
    files_pkg=open_files();choose_apk()
    t,permission=authorize_install(files_pkg)
    req(installer_visible(t) and app_version(PKG)==20,"Not genuine installer or installed without confirmation")
    shot("06-native-update-confirmation")
    tap("Update" if find(t,"Update") is not None else "Install")
    for _ in range(40):
        if app_version(PKG)==21:break
        time.sleep(1)
    req(app_version(PKG)==21 and identity(PKG)==before,"Version/UID/install time not preserved")
    req(installed_hash(PKG,"candidate-after")==digest(CAND),"Installed APK differs from exact signed candidate")
    req(identity(STOCK)==stock_id and installed_hash(STOCK,"stock-after")==STOCKSHA,"Original tvOS altered")
    req(home()==prev,"Upgrade changed system HOME")
    shot("07-native-update-completed")
    for x in ("Done","DONE"):
        if find(tree(),x) is not None:tap(x);break
    shell("am","force-stop",PKG);show_home();t=shot("08-code21-restored-home")
    req(NOTE in labels(t),"Note preview lost after actual migration")
    rate=find(t,"Exchange rates")
    req(rate is not None and any("CNY " in s for s in labels(rate)) and not any("USDT " in s for s in labels(rate)),"Symbol setting lost")
    tap("Shared Notes");ready("QUICK NOTE / MEMO");t=shot("09-code21-restored-note")
    req(NOTE in labels(t),"Full note lost");key("BACK")
    if find(tree(),"Save & Close") is not None:tap("Save & Close")
    shell("am","force-stop",PKG)
    shell("am","start","-W","-n",SETTINGS,"--es","page","quick")
    tap("Run first-time setup again…",limit=18);ready("Get Started");tap("Get Started");ready("Create Your Profile");ready(PROFILE)
    shot("10-code21-restored-profile")
    req(home()==prev and identity(PKG)==before,"Home or identity changed")
    result={"actual_baseline":BASESHA,"candidate":digest(CAND),"size":CAND.stat().st_size,"package":PKG,"versionCode":21,"signer":CERT,"oldUid":before,"currentUid":identity(PKG),"stock_preserved":True,"home_preserved":True,"profile_preserved":PROFILE,"note_preserved":NOTE,"symbol_setting_preserved":"CNY chosen and USDT removed","native_installer":True,"install_source_settings_prompt":permission,"source_app":files_pkg}
    (OUT/"real-upgrade-result.json").write_text(json.dumps(result,indent=2));print(json.dumps(result),flush=True)
if __name__=="__main__":
    try:main()
    except Exception:
        try:shot("real-upgrade-failure");(OUT/"real-upgrade-activity.txt").write_text(shell("dumpsys","activity","activities"))
        except Exception:pass
        raise
