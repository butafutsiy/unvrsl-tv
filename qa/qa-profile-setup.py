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
    ready("Make tvOS Launcher Default Home");tap("Continue")
    ready("Button Mapper");tap("Continue")
    ready("You're All Set");shot("06-all-set");tap("Go to Home Screen")
    if find(tree(),"Not Now") is not None:tap("Not Now")
    time.sleep(1.3);shot("07-home")
def main():
    req(shell("getprop","ro.kernel.qemu")=="1" or shell("getprop","ro.boot.qemu")=="1","Emulator only")
    req("package:"+PKG not in shell("pm","list","packages",PKG).splitlines(),"Fresh emulator required")
    prev=home();req("ResolverActivity" not in prev and "/" in prev,"Need original HOME")
    shell("cmd","package","set-home-activity",prev)
    bad=run(BT/"aapt","dump","badging",P).decode()
    req("name='"+PKG+"'" in bad,"Package name changed")
    sign=run(BT/"apksigner","verify","--print-certs",P).decode()
    (OUT/"apk-badging.txt").write_text(bad);(OUT/"apk-signature.txt").write_text(sign)
    req("Success" in run("adb","install",P).decode(),"Candidate install failed")
    if home()!=prev:shell("cmd","package","set-home-activity",prev)
    req(home()==prev,"Cannot retain old HOME")
    shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",MAIN)
    ready("Get Started");tap("Get Started")
    check_profile();
    if not focus(tree()):key("DPAD_UP")
    shot("01-neutral-profile")
    # Test Back -> welcome -> first-run, not a separate emoji wizard.
    key("BACK");ready("Get Started");tap("Get Started");check_profile()
    if not focus(tree()):key("DPAD_UP")
    focus_row("Name");key("DPAD_DOWN");focus_row("Profile PIN Lock");key("DPAD_DOWN");focus_row("Continue")
    key("DPAD_UP");focus_row("Profile PIN Lock");key("DPAD_UP");focus_row("Name")
    type_long_name();shot("02-long-profile")
    # Android Cancel/Back from name editing must restore the form and not change saved value.
    focus_row("Name");key("DPAD_CENTER");ready("Your name")
    key("BACK");time.sleep(.4)
    if find(tree(),"Your name") is not None:key("BACK")
    check_profile(LONG)
    if not focus(tree()):key("DPAD_UP")
    # Complete using direct remote navigation and optional PIN untouched.
    focus_row("Name");key("DPAD_DOWN");focus_row("Profile PIN Lock");key("DPAD_DOWN");focus_row("Continue");key("DPAD_CENTER")
    ready("Appearance");key("BACK");check_profile(LONG)
    key("DPAD_DOWN");focus_row("Profile PIN Lock");key("DPAD_DOWN");focus_row("Continue");key("DPAD_CENTER")
    finish_setup()
    req(home()==prev,"Setup changed system HOME")
    shell("am","force-stop",PKG);shell("am","start","-W","-n",MAIN);time.sleep(2)
    req("Get Started" not in labels(tree()),"Completed setup reopened unexpectedly")
    # Actual Settings action, not setup's test-only step shortcut.
    shell("am","start","-W","-n",PKG+"/.SettingsActivity","--es","page","quick")
    tap("Run first-time setup again…",limit=18)
    ready("Get Started");tap("Get Started");check_profile(LONG);shot("08-repeat-profile")
    req(home()==prev,"Repeat setup changed system HOME")
    crash=shell("logcat","-d","-s","AndroidRuntime:E")
    req(not ("FATAL EXCEPTION" in crash and PKG in crash),"App crash")
    print("PASS: setup form, no emoji controls, D-pad, long profile name, Back, full completion, restart and repeat",flush=True)
    (OUT/"result.json").write_text(json.dumps({"apk":P.name,"sha256":hashlib.sha256(P.read_bytes()).hexdigest(),"home_before":prev,"home_after":home(),"emoji_choice_removed":True,"profile_name":LONG,"dpad_round_trip":True,"back_and_next":True,"completed_and_reopened":True},indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:shot("failure");(OUT/"activity.txt").write_text(shell("dumpsys","activity","activities"))
        except Exception:pass
        raise
