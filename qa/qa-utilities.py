#!/usr/bin/env python3
"""Native Universal TV utility UI QA; disposable emulator, synthetic note, no signing or production updates."""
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
    return next((n for n in t.iter("node") if n.get("text")==s or n.get("content-desc")==s or (n.get("content-desc") or "").startswith(s+", ")),None)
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
def seek(label,max_moves=20):
    visited=set()
    for _ in range(max_moves):
        t=tree()
        f=next((n for n in t.iter("node") if n.get("focused")=="true"),None)
        target=find(t,label)
        req(target is not None,"Utility tile missing: "+label)
        if f is None:key("DPAD_DOWN");continue
        if any(s==label or s.startswith(label+", ") for s in labels(f)):return
        def center(n):
            l,top,r,b=map(int,re.findall(r"-?\d+",n.get("bounds","")))
            return (l+r)/2,(top+b)/2
        a,b=center(f),center(target); dx,dy=b[0]-a[0],b[1]-a[1]
        opts=["DPAD_DOWN" if dy>0 else "DPAD_UP","DPAD_RIGHT" if dx>0 else "DPAD_LEFT"]
        if abs(dx)>abs(dy):opts.reverse()
        k=next((z for z in opts if (a,z) not in visited),opts[0]);visited.add((a,k));key(k)
    raise RuntimeError("D-pad did not reach "+label+"; focus="+str(focus(tree())))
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
    # The viewport can initially show system apps before the synthetic apps sorted below.
    req(len([p for p in shell("pm","list","packages","qa.tvos.tile").splitlines() if p.startswith("package:qa.tvos.tile")])>=8,"Fixture apps not installed")
    print("Library visible nodes:",labels(t),flush=True)
    req(any(s=="Applications" or "QA " in s or s=="All Apps" for s in labels(t)),"Native app library did not open")
    key("BACK")
    panel("cc");t=shot("14-native-control-center")
    req(any(s in labels(t) for s in ["Wi-Fi","Sleep Timer","Audio","Power Off"]),"Control center not visible")
    req(all(find(t,x) is not None for x in ["Notes","Rates","VPN"]),"Three native utilities not visible")
    seek("Notes");shot("15-notes-focus");key("DPAD_CENTER");ready("QUICK NOTE / MEMO");shot("16-native-notes")
    memo=next((n for n in tree().iter("node") if n.get("class")=="android.widget.EditText" and "shared household" in (n.get("text") or "").lower()),None)
    if memo is None:
        es=[n for n in tree().iter("node") if n.get("class")=="android.widget.EditText"]
        req(len(es)>=2,"Native memo editor not found");memo=es[-1]
    l,top,r,b=map(int,re.findall(r"-?\d+",memo.get("bounds","")));shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(.5)
    shell("input","text","QAUtilityMemo");key("BACK")
    if find(tree(),"Save & Close") is None:
        panel("cc");seek("Notes");key("DPAD_CENTER")
    tap("Save & Close")
    panel("cc");seek("Notes");key("DPAD_CENTER");ready("QUICK NOTE / MEMO")
    req("QAUtilityMemo" in labels(shot("17-saved-note")),"Synthetic memo not persisted")
    key("BACK")
    panel("cc");seek("Rates");shot("18-rates-focus");key("DPAD_CENTER");ready("Exchange rates")
    for _ in range(25):
        t=tree()
        if any("Official daily rate" in s or "Unavailable" in s or "update unavailable" in s for s in labels(t)):break
        time.sleep(1)
    t=shot("19-rates-details");vals=labels(t)
    req(any(s.startswith("USD") for s in vals) and any(s.startswith("EUR") for s in vals) and any("Bank of Russia" in s for s in vals),"Rates details incomplete")
    req(any("Official daily rate" in s or "Unavailable" in s or "update unavailable" in s for s in vals),"Rates did not resolve loading")
    rates_state="live" if any("Official daily rate" in s for s in vals) else "honest-offline"
    key("BACK")
    panel("cc");seek("VPN");shot("20-vpn-focus");key("DPAD_CENTER");ready("Choose VPN client")
    t=shot("21-vpn-details");req("Android VPN settings" in labels(t),"No safe system fallback for VPN")
    tap("Choose VPN client")
    t=shot("22-vpn-no-client");req(any("No compatible VPN client" in s for s in labels(t)) and "Android VPN settings" in labels(t),"VPN empty state missing")
    key("BACK")
    panel("cc");t=shot("23-existing-control-center")
    # Control Center's stock Settings shortcut invokes the launcher SettingsActivity.
    # Click focusable gear itself, not the Bluetooth capsule subtitle "Settings".
    gear=next((n for n in tree().iter("node") if n.get("content-desc")=="Settings Shortcut" and n.get("focusable")=="true"),None)
    req(gear is not None,"Control Center Settings shortcut inaccessible")
    l,top,r,b=map(int,re.findall(r"-?\\d+",gear.get("bounds","")));shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(1.0)
    t=shot("24-native-settings")
    resumed=[s for s in shell("dumpsys","activity","activities").splitlines() if "mResumedActivity:" in s or "topResumedActivity=" in s]
    print("Native settings top:",resumed,"labels:",labels(t),flush=True)
    req(any("SettingsActivity" in s and PKG in s for s in resumed),"Native launcher settings not opened")
    req(changed,"D-pad did not move focus in the native dock/grid")
    req(home()==previous,"HOME changed during setup")
    crash=shell("logcat","-d","-s","AndroidRuntime:E")
    req(not ("FATAL EXCEPTION" in crash and PKG in crash),"Stock crash in logcat")
    (OUT/"result.json").write_text(json.dumps({"apk":str(P.name),"sha256":hashlib.sha256(P.read_bytes()).hexdigest(),"home_before":previous,"home_after":home(),"native_focus_before":f0,"native_focus_after":f1,"permissions":"manual setup, no HOME change","fixtures": "Synthetic QA-labelled Leanback apps only","utility_notes_persisted":True,"utility_rates_state":rates_state,"vpn_no_client":True,"utility_dpad":True},indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:shot("failure");(OUT/"activity.txt").write_text(shell("dumpsys","activity","activities"))
        except Exception:pass
        raise
