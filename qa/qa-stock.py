#!/usr/bin/env python3
"""Stock upstream Android UI QA. Disposable emulator only. No HOME/ADB permissions changes."""
from pathlib import Path
import subprocess as sp, sys, os, re, time, json, hashlib, xml.etree.ElementTree as ET
P=Path(sys.argv[1]); OUT=Path(sys.argv[2]); OUT.mkdir(parents=True,exist_ok=True)
PKG="com.techgenius.tvoslauncher"; MAIN=PKG+"/.MainActivity"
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
def main():
    req(shell("getprop","ro.kernel.qemu")=="1" or shell("getprop","ro.boot.qemu")=="1","Emulator only")
    req("package:"+PKG not in shell("pm","list","packages",PKG).splitlines(),"Original stock must not be installed")
    previous=home()
    req("ResolverActivity" not in previous and "/" in previous,"Need resolved previous HOME")
    shell("cmd","package","set-home-activity",previous)
    bad=run(BT/"aapt","dump","badging",P).decode()
    req("name='"+PKG+"'" in bad and "versionName='2.5.0'" in bad,"Wrong stock package/version")
    sign=run(BT/"apksigner","verify","--print-certs",P).decode()
    (OUT/"apk-badging.txt").write_text(bad);(OUT/"apk-signature.txt").write_text(sign)
    shell("pm","list","packages","qa.tvos")
    req("Success" in run("adb","install",P).decode(),"Stock install failed")
    after_install=home()
    snapshot={"before":previous,"immediately_after_install":after_install}
    print("System HOME at install:",snapshot,flush=True)
    (OUT/"home-resolution.json").write_text(json.dumps(snapshot,indent=2))
    if after_install!=previous:
        shell("cmd","package","set-home-activity",previous)
    restored=home();print("After retaining previous system HOME:",restored,flush=True)
    snapshot["retained_previous"]=restored;(OUT/"home-resolution.json").write_text(json.dumps(snapshot,indent=2))
    req(restored==previous,"Cannot retain previous HOME on test image")
    # Only public entry. Walk actual English setup and refuse all prompts to replace HOME.
    shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",MAIN)
    ready("Get Started");shot("01-welcome");tap("Get Started")
    ready("Create Your Profile");shot("02-profile");tap("Continue")
    ready("Appearance");shot("03-look");tap("Classic")
    ready("Choose a Background");shot("04-wallpaper")
    tap("Midnight",limit=18)
    ready("Weather");shot("05-weather");tap("Don't Show Weather")
    ready("Presentation");shot("06-presentation");tap("Continue")
    ready("Finish Setting Up");tap("Mode: Manual Setup (Without ADB)")
    time.sleep(2)
    for x in ["Don't allow","Deny","DENY"]:
        if find(tree(),x) is not None:tap(x);break
    shot("07-manual-setup");tap("Continue")
    ready("Make tvOS Launcher Default Home");shot("08-default-home-not-selected");tap("Continue")
    ready("Button Mapper");shot("09-mapper");tap("Continue")
    ready("You're All Set");shot("10-finished");tap("Go to Home Screen")
    if find(tree(),"Not Now") is not None:
        shot("10b-default-home-declined");tap("Not Now")
    time.sleep(1.3);key("DPAD_RIGHT")  # leave touch mode after dismissing the default chooser
    t=shot("11-native-home");f0=focus(t)
    key("DPAD_RIGHT");t=shot("12-native-focus");f1=focus(t)
    changed=bool(f0 and f1 and f0!=f1)
    if not changed:
        key("DPAD_DOWN");prev=focus(tree());key("DPAD_RIGHT");now=focus(shot("12b-native-grid-focus"));changed=bool(prev and now and prev!=now)
    print("Native focus changed:",changed,flush=True)
    panel("all_apps");t=shot("13-native-library")
    req(sum("QA " in s for s in labels(t))>=5,"Fixture app library entries not visible")
    key("BACK")
    panel("cc");t=shot("14-native-control-center")
    req(any(s in labels(t) for s in ["Wi-Fi","Sleep Timer","Audio","Power Off"]),"Control center not visible")
    # Control Center's stock Settings shortcut invokes the launcher SettingsActivity.
    tap("Settings");t=shot("15-native-settings")
    req("SettingsActivity" in shell("dumpsys","activity","activities") and ("Settings" in labels(t) or "Appearance" in labels(t)),"Native settings not visible")
    req(changed,"D-pad did not move focus in the native dock/grid")
    req(home()==previous,"HOME changed during setup")
    crash=shell("logcat","-d","-s","AndroidRuntime:E")
    req(not ("FATAL EXCEPTION" in crash and PKG in crash),"Stock crash in logcat")
    (OUT/"result.json").write_text(json.dumps({"apk":str(P.name),"sha256":hashlib.sha256(P.read_bytes()).hexdigest(),"home_before":previous,"home_after":home(),"native_focus_before":f0,"native_focus_after":f1,"permissions":"manual setup, no HOME change","fixtures": "Synthetic QA-labelled Leanback apps only"},indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:shot("failure");(OUT/"activity.txt").write_text(shell("dumpsys","activity","activities"))
        except Exception:pass
        raise
