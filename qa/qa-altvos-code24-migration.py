#!/usr/bin/env python3
"""Actual published Universal TV code20 -> signed code21, manual native Files installer.
Disposable Android emulator ONLY. Does not publish or mutate live update manifests.
CLI: python3 qa/qa-code20-real-upgrade.py BASE20.apk CAND21.apk STOCK.apk EVIDENCE_DIR
"""
from pathlib import Path
import subprocess as sp, sys, os, re, time, json, hashlib, xml.etree.ElementTree as ET
# Exact bridge and final signed binaries must match independently verified CI digests.
# Paths: BASE BRIDGE ALT STOCK_ALT OUT HELP23 HELP24 BASE_CODE
BASE, BRIDGE, CAND, STOCKAPK, OUT, HELP23, HELP24 = map(Path, sys.argv[1:8])
OUT.mkdir(parents=True, exist_ok=True)
PKG="com.unvrsl.tv.universal"; STOCK="com.altvos"
MAIN=PKG+"/com.techgenius.tvoslauncher.MainActivity"
ALTMAIN=PKG+"/com.altvos.LauncherActivity"
CERT="6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff"
BASE_CODE=int(sys.argv[8])
BASESHA={20:"9229d8f6136c3f40b28b116226b7bf21dc4fa85b07dcdb90580e7ed925cde2ab",22:"51e6ba92b76edc715a17d304236d97386b050959fd141694d46da86dab32005b"}[BASE_CODE]
STOCKSHA="a8839dae2fc53a094d69f86d29bfedddc2985791e5aaafb1c3a2981c63f96dd3"
BT=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
PROFILE="UniversalTVProfileForLivingRoom"
NOTE="RealUpgradeFixtureMemo"
from PIL import Image, ImageChops, ImageStat
import io
def run(*a): return sp.check_output(list(map(str,a)),stderr=sp.STDOUT,timeout=300)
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
    tap("OK");ready(PROFILE);shot("01-prior-profile")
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
    ready(NOTE);shot("02-prior-note")
def seed_settings():
    ready("Exchange rates");tap("Exchange rates");ready("Choose widget symbols")
    tap("Choose widget symbols");ready("Save selection")
    tap("○  CNY");tap("✓  USDT");tap("Save selection");ready("Choose widget symbols")
    key("BACK");t=shot("03-prior-settings")
    rate=find(t,"Exchange rates")
    req(rate is not None and any("CNY " in s for s in labels(rate)) and not any("USDT " in s for s in labels(rate)),"Settings baseline not changed")
def installer_visible(t):
    return any("packageinstaller" in (n.get("package") or "").lower() for n in t.iter("node"))
def native_update(helper, version):
    # A test-only transfer application exposes a read-only URI; Android owns
    # source permission and installer confirmation. No adb install -r on target.
    files="qa.unvrsl.filetransfer"
    if installed(files):
        req("Success" in run("adb","uninstall",files).decode(),"Old transfer helper cleanup failed")
    req("Success" in run("adb","install",helper).decode(),"Transfer helper install failed")
    shell("am","start","-W","-n",files+"/.TransferActivity")
    ready("Allow installation source");tap("Allow installation source")
    time.sleep(1);t=tree()
    req(any("settings" in (n.get("package") or "").lower() for n in t.iter("node")),"No native source permission Settings")
    n=next((x for x in t.iter("node") if x.get("checkable")=="true" and x.get("checked")=="false"),None)
    req(n is not None,"Source authorization switch missing")
    shot(f"install-{version}-source-warning");click(n);shot(f"install-{version}-source-permission")
    key("BACK");ready("Open signed APK in Android");tap("Open signed APK in Android")
    for _ in range(60):
        t=tree()
        if installer_visible(t) and (find(t,"Update") is not None or find(t,"Install") is not None):break
        time.sleep(1)
    else: raise RuntimeError("System installer did not open: "+str(labels(tree())))
    req(app_version(PKG)<version,"Installed without explicit Android confirmation")
    shot(f"install-{version}-native-confirmation")
    tap("Update" if find(t,"Update") is not None else "Install")
    for _ in range(90):
        if app_version(PKG)==version:break
        time.sleep(1)
    req(app_version(PKG)==version,"Native install version mismatch")
    shot(f"install-{version}-completed")
    for x in ("Done","DONE"):
        if find(tree(),x) is not None:tap(x);break

def switch_fixture_adbd(want_root):
    # adbd may restart before the host client receives its return code.
    # Require the actual UID, not the unreliable transport response alone.
    mode="root" if want_root else "unroot"
    for attempt in range(3):
        try:
            out=sp.run(["adb",mode],stdout=sp.PIPE,stderr=sp.STDOUT,timeout=20)
            print("Fixture adb",mode,attempt,"status",out.returncode,out.stdout.decode(errors="replace").strip(),flush=True)
        except sp.TimeoutExpired:
            print("Fixture adb",mode,attempt,"transport timed out",flush=True)
        for _ in range(8):
            time.sleep(2)
            try:
                sp.run(["adb","wait-for-device"],check=True,timeout=15,stdout=sp.PIPE,stderr=sp.STDOUT)
                uid=sp.check_output(["adb","shell","id","-u"],stderr=sp.STDOUT,timeout=15).decode().strip()
                if (uid=="0")==want_root and uid.isdigit():
                    return
            except (sp.CalledProcessError,sp.TimeoutExpired):
                continue
    raise RuntimeError("Disposable fixture adbd failed to reach requested UID state: "+mode)

def prior_prefs():
    # Read-only snapshots of *synthetic* files in a disposable Google APIs
    # emulator. Never use adb root on a real customer's device. Revert root
    # before opening an installer, and compare content rather than mtimes.
    req(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    shell('am','force-stop',PKG)
    switch_fixture_adbd(True)
    req(shell("id","-u")=="0","Disposable fixture root unavailable")
    path="/data/user/0/"+PKG+"/shared_prefs"
    try:
        files=[f for f in shell("ls","-1",path).splitlines() if f.endswith(".xml") and "/" not in f]
        prefs={}
        for f in files:
            raw=run("adb","exec-out","cat",path+"/"+f)
            if raw: prefs[f]=raw
        req(prefs,"Empty prior prefs")
        return prefs
    finally:
        switch_fixture_adbd(False)
        req(shell("id","-u")!="0","ADB root not reverted before installation")
def match_preserved(before, after):
    # Compare parsed key/value entries in old XML. New files are expected.
    # App startup may legitimately update transient timestamps; the seeded
    # synthetic profile and note are explicitly checked and all differences
    # recorded for inspection instead of overstating full preference migration.
    important=[]
    changed=[]
    for f, raw in before.items():
        if f not in after:
            changed.append({"file":f,"missing":True});continue
        old=ET.fromstring(raw);new=ET.fromstring(after[f]);n={x.get("name"):ET.tostring(x) for x in new}
        for x in old:
            val=ET.tostring(x)
            is_fixture=NOTE.encode() in val or PROFILE.encode() in val
            if is_fixture: important.append((f,x.get("name")))
            if n.get(x.get("name"))!=val: changed.append({"file":f,"key":x.get("name"),"fixture":is_fixture})
    req(any(NOTE.encode() in v for v in before.values()) and any(PROFILE.encode() in v for v in before.values()),"Seeded prior profile/note not found in actual old prefs")
    req(any(NOTE.encode() in v for v in after.values()) and any(PROFILE.encode() in v for v in after.values()),"Old note/profile storage lost")
    req(not any(c.get("fixture") for c in changed),"Old synthetic note or profile changed")
    return {"old_files":sorted(before),"current_files":sorted(after),"seeded_keys":important,"changed_old_keys":changed}

def is_foreground(component):
    # The Rust/Slint canvas need not expose clickable nodes to UIAutomator.
    # Assert resumed native activity and use genuine screencaps for visual QA.
    report=shell("dumpsys","activity","activities")
    resumed=[l for l in report.splitlines() if "mResumedActivity:" in l or "topResumedActivity=" in l]
    if component==PKG+"/com.altvos.LauncherActivity":
        return any(component in l or MAIN in l for l in resumed)
    return any(component in l for l in resumed)
def wait_fg(component):
    for _ in range(35):
        if is_foreground(component):return
        time.sleep(.8)
    raise RuntimeError("Expected foreground "+component)
def frame(name, size=None, wait=2):
    time.sleep(wait)
    raw=run("adb","exec-out","screencap","-p")
    path=OUT/(name+".png");path.write_bytes(raw)
    im=Image.open(io.BytesIO(raw)).convert("RGB")
    if size: req(im.size==size,f"Screenshot expected {size}, got {im.size}")
    req(max(ImageStat.Stat(im).stddev)>10,"Canvas black/blank")
    return im
def delta(a,b):
    # Compare native images at reduced size, ignoring small dynamic clock pixels.
    a,b=a.resize((320,180)),b.resize((320,180))
    return sum(ImageStat.Stat(ImageChops.difference(a,b)).mean)/3
def ocr(name):
    p=OUT/(name+".png")
    txt=run("tesseract",p,"stdout","-l","rus+eng","--psm","11").decode("utf8","replace")
    (OUT/(name+".ocr.txt")).write_text(txt)
    return txt.casefold()
def key_alt(k,wait=1.0):
    shell("input","keyevent",k);time.sleep(wait)
def start_alt(alias=False):
    shell("am","start","-W","-n",MAIN if alias else ALTMAIN)
    # dumpsys short component may include class name without package prefix
    wait_fg(PKG+"/com.altvos.LauncherActivity")
def smoke_alt():
    shell("am","force-stop",PKG);start_alt(alias=True)
    setup=frame("alt24-720-intro",(1280,720),5)
    intro=ocr("alt24-720-intro")
    req("настрой" in intro or "продолж" in intro, "Fresh Slint setup not recognized in native frame")
    key_alt("DPAD_CENTER")
    frame("alt24-720-next-setup",(1280,720))
    # Primary request must result in Android-owned permission/Settings UI if
    # permission still absent. Respect optional permissions: decline or Back.
    key_alt("DPAD_CENTER",2)
    if not is_foreground(PKG+"/com.altvos.LauncherActivity"):
        t=shot("alt24-native-permission")
        req(any(any(s in (n.get("package") or "") for s in ("permissioncontroller","packageinstaller","settings")) for n in t.iter("node")),"Unexpected permission UI")
        for label in ("Don't allow","Deny","Not now","Cancel","DENY"):
            n=find(t,label)
            if n is not None:click(n);break
        else:key_alt("BACK")
        wait_fg(PKG+"/com.altvos.LauncherActivity")
        permission_requested=True
    else:
        permission_requested=False # existing permission or unavailable OEM activity
    key_alt("BACK",2)
    home720=frame("alt24-720-home",(1280,720),5)
    req(delta(setup,home720)>8,"Setup defer did not visibly return home")
    wait_fg(PKG+"/com.altvos.LauncherActivity")
    # Initial application row is sorted by label; the transfer fixture's
    # '000 QA File Transfer' is a real launchable Android app, sorted first.
    for _ in range(6):key_alt("DPAD_UP",.3)
    key_alt("DPAD_DOWN")
    home_focus=frame("alt24-720-first-dock",(1280,720))
    key_alt("DPAD_RIGHT")
    right=frame("alt24-720-right-focus",(1280,720))
    req(delta(home_focus,right)>0.25,"No visual D-pad focus transition")
    key_alt("DPAD_LEFT");key_alt("DPAD_CENTER",5)
    wait_fg("qa.unvrsl.filetransfer/.TransferActivity")
    shot("alt24-launched-real-app")
    key_alt("BACK",2);wait_fg(PKG+"/com.altvos.LauncherActivity")
    # From the dock's first row Up reaches the real profile. A second Up is
    # harmless; OK then opens the native Control Centre in the Slint canvas.
    for _ in range(4):key_alt("DPAD_UP",.3)
    key_alt("DPAD_CENTER",3)
    panel=frame("alt24-720-control-centre",(1280,720))
    req(delta(home_focus.crop((840,0,1280,500)),panel.crop((840,0,1280,500)))>2,"Control Centre did not visually open in right-hand panel")
    key_alt("DPAD_RIGHT");moved=frame("alt24-720-control-focus",(1280,720))
    req(delta(panel,moved)>0.1,"Control Centre focus did not move visibly")
    # Panel graph: after Right from initial 1 or 3, two Left then
    # two Up reaches Home index 0; Right selects Settings index 1.
    for k in ("DPAD_LEFT","DPAD_LEFT","DPAD_UP","DPAD_UP","DPAD_RIGHT"):key_alt(k,.4)
    key_alt("DPAD_CENTER",3)
    settings_image=frame("alt24-720-settings-root",(1280,720))
    st=ocr("alt24-720-settings-root")
    req("настрой" in st or "основные" in st or "оформление" in st,"Native Settings root not visible")
    for _ in range(12):key_alt("DPAD_DOWN",.18)
    key_alt("DPAD_CENTER",2)
    frame("alt24-720-system-settings",(1280,720))
    syst=ocr("alt24-720-system-settings")
    req("обновлен" in syst or "система" in syst,"Native System settings/updater entry not visible")
    key_alt("BACK");key_alt("BACK")
    # Real 1080p window: no screenshots scaled on the host. Android reports size.
    shell("wm","size","1920x1080");shell("wm","density","240")
    time.sleep(4);start_alt()
    home1080=frame("alt24-1080-home",(1920,1080),4)
    for _ in range(4):key_alt("DPAD_UP",.3)
    key_alt("DPAD_CENTER",3)
    panel1080=frame("alt24-1080-control-centre",(1920,1080))
    req(delta(home1080,panel1080)>1,"1080p Control Centre did not visibly open")
    key_alt("BACK")
    fg=shell("dumpsys","SurfaceFlinger")
    gl=[l.strip() for l in fg.splitlines() if "GLES:" in l or "OpenGL ES" in l]
    (OUT/"renderer-info.txt").write_text("\n".join(gl)+"\n")
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace")
    (OUT/"alt24-logcat.txt").write_text(logs)
    req("altvOS could not start:" not in logs,"Native renderer startup error")
    req(not re.search(r'(?s)FATAL EXCEPTION:.{0,600}Process: '+re.escape(PKG),logs),"Launcher native Java exception")
    req(not re.search(r'Fatal signal.*(?:'+re.escape(PKG)+r'|altvos)',logs),"Launcher native fatal signal")
    return {"legacy_alias_launch":True,"direct_activity_launch":True,"setup_native_frame":True,"optional_permission_prompt_observed":permission_requested,"setup_deferred":True,"dpad_focus_visual_change":True,"actual_app_launched":True,"control_centre_720_1080":True,"system_settings_update_entry_visible":True,"renderer_report":gl,"actual_es2_reported":any("OpenGL ES 2." in s for s in gl),"graphics_note":"SurfaceFlinger renderer reported; does not by itself prove app-private GLES context or OEM low-end performance."}

def main():
    req(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    req(not installed(PKG) and not installed(STOCK),"Fresh emulator required")
    req(digest(BASE)==BASESHA,"Wrong exact baseline")
    req(digest(STOCKAPK)==STOCKSHA,"Wrong official altvOS original")
    for p,v in [(BASE,BASE_CODE),(BRIDGE,23),(CAND,24)]:verify_candidate(p,v)
    prev=initial_home();shell("cmd","package","set-home-activity",prev)
    req('Success' in run("adb","install",STOCKAPK).decode(),"Stock altvOS install failed")
    if home()!=prev:shell("cmd","package","set-home-activity",prev)
    stock_id=identity(STOCK);req(installed_hash(STOCK,"stock-before")==STOCKSHA,"Stock hash differs")
    req('Success' in run("adb","install",BASE).decode(),"Real baseline install failed")
    if home()!=prev:shell("cmd","package","set-home-activity",prev)
    ident=identity(PKG);req(app_version(PKG)==BASE_CODE and installed_hash(PKG,"base-before")==BASESHA,"Baseline bytes differ")
    setup();seed_note();seed_settings()
    before=prior_prefs()
    req(home()==prev,"Old setup changed Home")
    native_update(HELP23,23)
    req(identity(PKG)==ident and home()==prev and installed_hash(PKG,"bridge-installed")==digest(BRIDGE),"Bridge identity or bytes or Home changed")
    show_home();t=shot("bridge23-old-home")
    req(NOTE in labels(t),"Bridge no longer shows old synthetic note")
    bridge_prefs=match_preserved(before,prior_prefs())
    selected_home=os.environ.get("TEST_SELECTED_HOME")=="1"
    if selected_home:
        # Additional branch on disposable emulator: establish prior selected
        # component before migration and verify alias survives normal install.
        shell("cmd","package","set-home-activity",MAIN)
        req(home()==MAIN,"Cannot establish old selected launcher fixture")
        prev=MAIN
    native_update(HELP24,24)
    req(identity(PKG)==ident and home()==prev and installed_hash(PKG,"alt24-installed")==digest(CAND),"Alt24 changed identity or installed wrong bytes or Home")
    # HOME enumeration must still advertise the historical component for
    # another TV where this launcher was selected before the upgrade.
    candidates=shell("cmd","package","query-activities","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.HOME")
    req(MAIN in candidates,"Historical HOME alias absent from Android resolver")
    # Snapshot before alt24 starts: prove installer itself did not discard old data.
    after_install=match_preserved(before,prior_prefs())
    ui=smoke_alt()
    after_launch=match_preserved(before,prior_prefs())
    req(identity(PKG)==ident and home()==prev,"Alt launch changed app UID/install time or system Home")
    req(identity(STOCK)==stock_id and installed_hash(STOCK,"stock-after")==STOCKSHA,"Official stock altvOS altered")
    result={"actual_baseline":BASESHA,"baselineCode":BASE_CODE,"bridge":digest(BRIDGE),"bridgeVersionCode":23,"candidate":digest(CAND),"size":CAND.stat().st_size,"package":PKG,"versionCode":24,"signer":CERT,"oldUid":ident,"currentUid":identity(PKG),"stock_preserved":True,"stock_sha":STOCKSHA,"home_preserved":True,"previous_universal_selected_for_alt_install_fixture":selected_home,"native_installer_confirmations":2,"bridge_preserved_old_data":bridge_prefs,"old_storage_after_install":after_install,"old_storage_after_new_launcher":after_launch,"ui":ui,"migration_limit":"Old XML remains on disk; the clean upstream UI does not carry over old tvOS widgets/profile presentation. Tested exact native manual installer, not unpublished live OTA network."}
    (OUT/"real-upgrade-result.json").write_text(json.dumps(result,indent=2));print(json.dumps(result),flush=True)
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("migration-failure");(OUT/"migration-failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"migration-failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise



