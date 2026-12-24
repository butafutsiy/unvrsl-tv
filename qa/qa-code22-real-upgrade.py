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
BASE_CODE=int(sys.argv[6])
BASESHA={20:"9229d8f6136c3f40b28b116226b7bf21dc4fa85b07dcdb90580e7ed925cde2ab",21:"a5e07f2629054ddd7f851078a4970a82d112113d7e8d9b39cd71bde8d2ca7a50"}[BASE_CODE]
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
def notes_after_weather(t):
    note=find(t,"Shared Notes");weather=find(t,"Weather")
    if note is None or weather is None:return False
    return int(re.findall(r"\d+",note.get("bounds",""))[0])>int(re.findall(r"\d+",weather.get("bounds",""))[0])
def focused(t):
    return next((n for n in t.iter("node") if n.get("focused")=="true"),None)
def seek_widget(label):
    visited=set()
    for _ in range(24):
        t=tree();f=focused(t);n=find(t,label)
        req(n is not None,"Widget missing: "+label)
        if f is None:key("DPAD_UP");continue
        if any(s.casefold()==label.casefold() or s.casefold().startswith(label.casefold()+", ") for s in labels(f)):return
        def center(v):
            l,top,r,b=map(int,re.findall(r"-?\d+",v.get("bounds","")));return (l+r)/2,(top+b)/2
        fc,nc=center(f),center(n);dx=nc[0]-fc[0];dy=nc[1]-fc[1]
        options=["DPAD_DOWN" if dy>0 else "DPAD_UP","DPAD_RIGHT" if dx>0 else "DPAD_LEFT"]
        if abs(dx)>abs(dy):options.reverse()
        k=next((k for k in options if (fc,k) not in visited),options[0]);visited.add((fc,k));key(k)
    raise RuntimeError("Cannot focus widget: "+label)
def seed_order():
    # The two immutable legacy apps have a real keyboard-focus bug after their
    # native Move action. Seed ONLY this synthetic order fixture on the ephemeral
    # Google APIs emulator, then restore unprivileged shell before any install.
    # Notes, name, and selected symbols were already set through the real UI.
    req(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    shell("am","force-stop",PKG)
    run("adb","root");time.sleep(2);run("adb","wait-for-device")
    req(shell("id","-u")=="0","Disposable fixture root unavailable")
    path="/data/user/0/"+PKG+"/shared_prefs/home_dashboard_prefs.xml"
    local=OUT.parent/"synthetic-order-fixture.xml"
    try:
        raw=run("adb","exec-out","cat",path)
        root=ET.fromstring(raw);n=next((x for x in root if x.get("name")=="widget_order"),None)
        if n is None:n=ET.SubElement(root,"string",{"name":"widget_order"})
        n.text="weather,notes,universal_rates,universal_vpn,prayer,football,releases,cricket,news,top_media,now_in_cinemas,calendar,cleanup,bible"
        local.write_bytes(ET.tostring(root,encoding="utf-8",xml_declaration=True))
        run("adb","push",local,"/data/local/tmp/qa-widget-order-fixture.xml")
        # Overwrite existing inode so the app UID, mode and SELinux label stay intact.
        shell("sh","-c","'cat /data/local/tmp/qa-widget-order-fixture.xml > "+path+"'")
        shell("rm","-f","/data/local/tmp/qa-widget-order-fixture.xml")
    finally:
        if local.exists():local.unlink()
        run("adb","unroot");time.sleep(2);run("adb","wait-for-device")
    req(shell("id","-u")!="0","ADB root not reverted before installation")
    show_home();t=shot("03b-synthetic-widget-order")
    req(notes_after_weather(t),"Synthetic prior custom order not visible before install")
def installer_visible(t):
    return any("packageinstaller" in (n.get("package") or "").lower() for n in t.iter("node"))
def helper_install():
    # Test-only ordinary app transports the exact signed APK through a read-only
    # content URI. Native Settings and user-confirmed Android PackageInstaller
    # are the only paths that grant source permission and replace the old app.
    helper=Path(sys.argv[5])
    req("Success" in run("adb","install",helper).decode(),"Transport helper install failed")
    shell("am","start","-W","-n","qa.unvrsl.filetransfer/.TransferActivity")
    ready("Allow installation source");tap("Allow installation source")
    time.sleep(1);t=tree()
    req(any("settings" in (n.get("package") or "").lower() for n in t.iter("node")),"No native source permission Settings")
    n=next((x for x in t.iter("node") if x.get("checkable")=="true" and x.get("checked")=="false"),None)
    req(n is not None,"Source authorization switch missing")
    shot("04-install-source-warning");click(n);shot("05-install-source-permission")
    key("BACK");ready("Open signed APK in Android");tap("Open signed APK in Android")
    for _ in range(25):
        t=tree()
        if installer_visible(t) and (find(t,"Update") is not None or find(t,"Install") is not None):return t
        time.sleep(1)
    raise RuntimeError("System installer did not open: "+str(labels(tree())))
def main():
    req(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    req(not installed(PKG) and not installed(STOCK),"Fresh emulator required")
    req(digest(BASE)==BASESHA and BASE.stat().st_size==7423649,"Wrong immutable published baseline")
    req(digest(STOCKAPK)==STOCKSHA,"Wrong original stock")
    verify_candidate(BASE,BASE_CODE);verify_candidate(CAND,22)
    prev=initial_home();shell("cmd","package","set-home-activity",prev)
    req('Success' in run("adb","install",STOCKAPK).decode(),"Stock install failed")
    if home()!=prev:shell("cmd","package","set-home-activity",prev)
    stock_id=identity(STOCK);req(installed_hash(STOCK,"stock-before")==STOCKSHA,"Stock hash differs")
    req('Success' in run("adb","install",BASE).decode(),"Published code20 install failed")
    if home()!=prev:shell("cmd","package","set-home-activity",prev)
    before=identity(PKG);req(app_version(PKG)==BASE_CODE and installed_hash(PKG,"base-before")==BASESHA,"Installed baseline differs")
    setup();seed_note();seed_settings();seed_order()
    req(home()==prev,"Setup changed system HOME")
    files_pkg="qa.unvrsl.filetransfer"
    t=helper_install()
    permission=True
    req(installer_visible(t) and app_version(PKG)==BASE_CODE,"Not genuine installer or installed without confirmation")
    shot("06-native-update-confirmation")
    tap("Update" if find(t,"Update") is not None else "Install")
    for _ in range(40):
        if app_version(PKG)==22:break
        time.sleep(1)
    req(app_version(PKG)==22 and identity(PKG)==before,"Version/UID/install time not preserved")
    req(installed_hash(PKG,"candidate-after")==digest(CAND),"Installed APK differs from exact signed candidate")
    req(identity(STOCK)==stock_id and installed_hash(STOCK,"stock-after")==STOCKSHA,"Original tvOS altered")
    req(home()==prev,"Upgrade changed system HOME")
    shot("07-native-update-completed")
    for x in ("Done","DONE"):
        if find(tree(),x) is not None:tap(x);break
    shell("am","force-stop",PKG);show_home();t=shot("08-code21-restored-home")
    req(NOTE in labels(t),"Note preview lost after actual migration");req(notes_after_weather(t),"Customized widget order lost")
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
    result={"actual_baseline":BASESHA,"candidate":digest(CAND),"size":CAND.stat().st_size,"package":PKG,"versionCode":22,"baselineCode":BASE_CODE,"signer":CERT,"oldUid":before,"currentUid":identity(PKG),"stock_preserved":True,"home_preserved":True,"profile_preserved":PROFILE,"note_preserved":NOTE,"symbol_setting_preserved":"CNY chosen and USDT removed","widget_order_preserved":True,"widget_order_fixture":"synthetic seeded only; native before/after observed; old Move focus bug","native_installer":True,"install_source_settings_prompt":permission,"source_app":files_pkg}
    (OUT/"real-upgrade-result.json").write_text(json.dumps(result,indent=2));print(json.dumps(result),flush=True)
if __name__=="__main__":
    try:main()
    except Exception:
        try:shot("real-upgrade-failure");(OUT/"real-upgrade-activity.txt").write_text(shell("dumpsys","activity","activities"))
        except Exception:pass
        raise
