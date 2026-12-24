#!/usr/bin/env python3
"""Native Universal TV utility UI QA; disposable emulator, synthetic note, no signing or production updates."""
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
    return next((n for n in t.iter("node") if (n.get("text") or "").lower()==s.lower() or (n.get("content-desc") or "").lower()==s.lower() or (n.get("content-desc") or "").lower().startswith(s.lower()+", ")),None)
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
        req(target is not None,"Widget/utility missing: "+label)
        if f is None:key("DPAD_DOWN");continue
        if any(s.lower()==label.lower() or s.lower().startswith(label.lower()+", ") for s in labels(f)):return
        def center(n):
            l,top,r,b=map(int,re.findall(r"-?\d+",n.get("bounds","")))
            return (l+r)/2,(top+b)/2
        a,b=center(f),center(target); dx,dy=b[0]-a[0],b[1]-a[1]
        opts=["DPAD_DOWN" if dy>0 else "DPAD_UP","DPAD_RIGHT" if dx>0 else "DPAD_LEFT"]
        if abs(dx)>abs(dy):opts.reverse()
        k=next((z for z in opts if (a,z) not in visited),opts[0]);visited.add((a,k));key(k)
    raise RuntimeError("D-pad did not reach "+label+"; focus="+str(focus(tree())))
def initial_home():
    # The Google emulator may briefly resolve SDK Setup during first provisioning.
    for _ in range(45):
        h=home()
        if 'sdksetup' not in h.lower() and 'resolveractivity' not in h.lower() and '/' in h:
            return h
        key('HOME');time.sleep(2)
    raise RuntimeError('No stable original HOME after emulator setup')
def main():
    req(shell("getprop","ro.kernel.qemu")=="1" or shell("getprop","ro.boot.qemu")=="1","Emulator only")
    req("package:"+PKG not in shell("pm","list","packages",PKG).splitlines(),"Original stock must not be installed")
    previous=initial_home()
    req("ResolverActivity" not in previous and "/" in previous,"Need resolved previous HOME")
    shell("cmd","package","set-home-activity",previous)
    bad=run(BT/"aapt","dump","badging",P).decode()
    req("name='"+PKG+"'" in bad and "versionCode='22' versionName='2.5.0-universal.3'" in bad,"Wrong stock package/version")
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
    ready("Weather");shot("05-weather");tap("Use My Location")
    ready("Presentation");shot("06-presentation");tap("Continue")
    ready("Finish Setting Up");tap("Mode: Manual Setup (Without ADB)")
    time.sleep(2)
    for x in ["Don't allow","Deny","DENY"]:
        if find(tree(),x) is not None:tap(x);break
    shot("07-manual-setup");tap("Continue")
    ready("Make Universal TV Default Home");shot("08-default-home-not-selected");tap("Continue")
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
    # Fresh dashboard: shared notes, weather, rates and smaller VPN are visible together.
    key("DPAD_UP")
    t=shot("13-home-720p")
    def widget_bounds(t):
        rate=find(t,"Exchange rates");vpn=find(t,"VPN")
        req(rate is not None and vpn is not None and find(t,"SHARED NOTES") is not None and find(t,"WEATHER") is not None,"Primary Home widgets missing: "+str(labels(t)))
        def box(n):return list(map(int,re.findall(r"-?\d+",n.get("bounds",""))))
        a,b=box(rate),box(vpn);req(a[2]>a[0] and b[2]>b[0] and b[2]-b[0]<a[2]-a[0],"VPN is not visibly compact")
        return {"rates":a,"vpn":b}
    geometry720=widget_bounds(t)
    req(find(t,"UNVRSL TV") is not None,"Wordmark missing on dark 720p Home")
    # Real four-card page and actual extras, no fabricated demo apps or data.
    seek("VPN");key("DPAD_RIGHT");t=shot("13b-next-widget-page")
    req(any("football" in str(f).lower() for f in focus(t)),"Next real widget page did not receive Football focus")
    key("DPAD_LEFT");t=shot("13c-first-widget-page-restored")
    # Footer is an actual all-apps action, not an inert label.
    seek("Open All Apps");key("DPAD_CENTER");ready("Applications");shot("13d-all-apps");key("BACK")
    panel("cc");t=shot("13e-cc-en-720")
    req(find(t,"Control Center") is not None and find(t,"Do Not Disturb") is not None and find(t,"Screen off") is not None,"CC EN labels missing: "+str(labels(t)))
    f0=focus(t);key("DPAD_RIGHT");f1=focus(shot("13f-cc-en-focus"))
    req(f0 and f1 and f0!=f1,"CC focus stuck");key("BACK")
    seek("SHARED NOTES");shot("14-home-notes-focus");key("DPAD_CENTER");ready("QUICK NOTE / MEMO");shot("15-native-notes")
    memo=next((n for n in tree().iter("node") if n.get("class")=="android.widget.EditText" and "shared household" in (n.get("text") or "").lower()),None)
    if memo is None:
        es=[n for n in tree().iter("node") if n.get("class")=="android.widget.EditText"];req(len(es)>=2,"Native memo editor not found");memo=es[-1]
    l,top,r,b=map(int,re.findall(r"-?\d+",memo.get("bounds","")));shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(.4)
    shell("input","text","QAHomeWidgetNote");key("BACK")
    if find(tree(),"Save & Close") is not None:tap("Save & Close")
    t=shot("16-home-note-preview");req("QAHomeWidgetNote" in labels(t),"Note preview did not update")
    seek("Exchange rates");key("DPAD_CENTER");ready("Choose widget symbols")
    for _ in range(24):
        t=tree();ss=labels(t)
        if any(s.startswith("USD") and "—" not in s and "₽" in s for s in ss) and any("Kraken" in s and ("received" in s or "unavailable" in s) for s in ss):break
        time.sleep(1)
    t=shot("17-rates-details");vals=labels(t)
    req(all(any(s.startswith(code+" ") for s in vals) for code in ["USD","EUR","CNY","GBP","BTC","USDT","SOL","ETH"]),"Currency details incomplete: "+str(vals))
    req(any("CBR" in s for s in vals) and any("Kraken" in s for s in vals),"Provider and price status missing")
    fiat_live=any(s.startswith("USD") and "₽" in s for s in vals)
    crypto_live=all(any(s.startswith(code+" ") and "≈" in s and "₽" in s for s in vals) for code in ["BTC","USDT","SOL","ETH"])
    print("Public quote result:",fiat_live,crypto_live,vals,flush=True)
    tap("Choose widget symbols");t=shot("18-symbol-selection")
    tap("○  CNY");tap("✓  USDT");tap("Save selection")
    ready("Choose widget symbols");key("BACK")
    t=shot("19-home-selected-symbols");rate=find(t,"Exchange rates")
    req(rate is not None and any("CNY " in s for s in labels(rate)) and not any("USDT " in s for s in labels(rate)),"Currency selection not reflected in widget")
    seek("VPN");shot("20-vpn-home-focus");key("DPAD_CENTER");ready("Choose VPN client")
    t=shot("21-vpn-details");req("Android VPN settings" in labels(t),"No safe system fallback for VPN")
    tap("Choose VPN client");t=shot("22-vpn-no-client");req(any("No compatible VPN client" in s for s in labels(t)) and "Android VPN settings" in labels(t),"VPN empty state missing")
    key("BACK")
    # Change connectivity only in this explicitly checked disposable emulator.
    shell("cmd","connectivity","airplane-mode","enable");shell("svc","wifi","disable");shell("svc","data","disable")
    time.sleep(2)
    # Give the native 30-second refresh loop time to reflect offline status on collapsed card.
    for _ in range(15):
        r=find(tree(),"Exchange rates")
        if r is not None and any(x=="Offline" for x in labels(r)):break
        time.sleep(2)
    t=shot("23a-offline-home")
    if fiat_live:
        r=find(t,"Exchange rates");req(r is not None and any(x=="Offline" for x in labels(r)),"Collapsed rate card lacks truthful offline state")
    seek("Exchange rates");key("DPAD_CENTER");ready("Choose widget symbols")
    t=shot("23-offline-rates")
    if fiat_live:req(any("Offline · saved" in s for s in labels(t)) and any(s.startswith("USD") and "₽" in s for s in labels(t)),"Offline cache lost or falsely live")
    key("BACK")
    shell("cmd","connectivity","airplane-mode","disable");shell("svc","wifi","enable");shell("svc","data","enable")
    shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(5)
    shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",MAIN);time.sleep(2)
    key("DPAD_UP");t=shot("24-home-1080p");geometry1080=widget_bounds(t)
    req(find(t,"UNVRSL TV") is not None,"Wordmark missing on dark 1080p Home")
    for symbol in ("rates","vpn"):
        width720=geometry720[symbol][2]-geometry720[symbol][0]
        width1080=geometry1080[symbol][2]-geometry1080[symbol][0]
        ratio=width1080/width720
        req(1.38<=ratio<=1.62,"Dashboard did not scale proportionally to 1080p: "+symbol+" "+str(ratio))
    req("QAHomeWidgetNote" in labels(t),"Note not preserved on resolution change")
    seek("Exchange rates");key("DPAD_CENTER");ready("Choose widget symbols");shot("25-rates-1080p");key("BACK")
    # Re-run the actual setup menu to change the wallpaper and examine bright native glass.
    shell("am","start","-W","-n",PKG+"/com.techgenius.tvoslauncher.SettingsActivity","--es","page","quick")
    tap("Run first-time setup again…",limit=18)
    ready("Get Started");tap("Get Started");ready("Create Your Profile");tap("Continue")
    ready("Appearance");tap("Classic");ready("Choose a Background");tap("Aresquiers Beach",limit=18)
    ready("Weather");tap("Use My Location");ready("Presentation");tap("Continue")
    ready("Finish Setting Up");tap("Mode: Manual Setup (Without ADB)")
    time.sleep(2)
    for x in ["Don't allow","Deny","DENY"]:
        if find(tree(),x) is not None:tap(x);break
    tap("Continue")
    ready("Make Universal TV Default Home");tap("Continue")
    ready("Button Mapper");tap("Continue");ready("You're All Set");tap("Go to Home Screen")
    if find(tree(),"Not Now") is not None:tap("Not Now")
    time.sleep(2);key("DPAD_UP")
    t=shot("26-bright-home-1080p");widget_bounds(t)
    req(find(t,"UNVRSL TV") is not None,"Wordmark missing on bright Home")
    seek("SHARED NOTES");shot("27-bright-notes-focus");key("DPAD_CENTER");ready("QUICK NOTE / MEMO")
    es=[n for n in tree().iter("node") if n.get("class")=="android.widget.EditText"]
    req(len(es)>=2,"Native memo editor missing");memo=es[-1];l,top,r,b=map(int,re.findall(r"-?\d+",memo.get("bounds","")))
    shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(.4);shell("input","keyevent","KEYCODE_MOVE_END")
    tail="LongPreviewMustRemainAccessibleWithoutOverlappingOtherWidgets";shell("input","text",tail);key("BACK")
    if find(tree(),"Save & Close") is not None:tap("Save & Close")
    t=shot("28-long-note-bright");req("QAHomeWidgetNote"+tail in labels(t),"Long note preview not retained")
    seek("SHARED NOTES");key("DPAD_CENTER");ready("QUICK NOTE / MEMO")
    t=shot("29-long-note-detail");req("QAHomeWidgetNote"+tail in labels(t),"Long note full content unavailable in details")
    key("BACK")
    if find(tree(),"Save & Close") is not None:tap("Save & Close")
    # Final-resolution clock evidence under both wallpapers; exercise actual small-clock
    # preference and 24-hour format instead of mutating the application's storage.
    shell("wm","size","1280x720");shell("wm","density","160");time.sleep(5)
    shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",MAIN);time.sleep(2)
    key("DPAD_UP");t=shot("30-bright-home-720p");widget_bounds(t)
    req(find(t,"UNVRSL TV") is not None,"Wordmark missing on bright 720p Home")
    def clock_setting(label, suffix):
        # The public Settings entry supports a scroll offset. Use it first, and
        # navigate focus with the actual remote if the sought row is not visible.
        shell("am","start","-W","-n",PKG+"/com.techgenius.tvoslauncher.SettingsActivity","--es","page","look","--ei","scroll_y","300")
        time.sleep(2);t=shot("30-settings-"+suffix)
        for attempt in range(10):
            n=find(t,label)
            if n is not None:
                l,top,r,b=map(int,re.findall(r"-?\d+",n.get("bounds","")))
                if r>l and b>top:
                    shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(.8);return
            # Scroll the actual settings content, not the sidebar. No prefs mutation.
            start_y,end_y=(310,600) if attempt<3 else (600,310)
            shell("input","swipe",1000,start_y,1000,end_y,350);time.sleep(.7);t=tree()
        raise RuntimeError("Could not reach "+label+": "+str(labels(t)))
    # Each retained clock preset renders natively, at the same more compact Home scale.
    for idx in range(3):
        clock_setting("Clock font","font-"+str(idx))
        shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",MAIN);time.sleep(2)
        key("DPAD_UP");shot("30-clock-preset-"+str(idx))
    clock_setting("Big Clock (Night Scene style)","big")
    clock_setting("Clock","format")
    t=shot("31-small-clock-settings")
    req("24 hour" in labels(t),"24-hour clock setting failed")
    shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",MAIN);time.sleep(2)
    t=shot("32-small-clock-720p")
    def status_clock(t):
        return next((n for n in t.iter("node") if re.fullmatch(r"[0-2]?\d:[0-5]\d",n.get("text") or "") and int(re.findall(r"\d+",n.get("bounds",""))[1])<110),None)
    req(status_clock(t) is not None,"Native compact 24-hour clock missing")
    shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(5)
    shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LAUNCHER","-n",MAIN);time.sleep(2)
    t=shot("33-small-clock-1080p");req(status_clock(t) is not None,"Native compact clock missing at 1080p")
    # Localized native CC on 1080p: verify readable full Russian labels and focus traversal.
    shell("am","start","-W","-n",MAIN,"--es","lang","ru");time.sleep(3);panel("cc")
    t=shot("34-cc-ru-1080p")
    req(all(find(t,x) is not None for x in ["Пункт управления","Не беспокоить","Режим заставки","Выключить экран"]),"RU CC labels missing: "+str(labels(t)))
    key("BACK")
    req(home()==previous,"HOME changed during fixture workflow")
    crash=shell("logcat","-d","-s","AndroidRuntime:E")
    req(not ("FATAL EXCEPTION" in crash and PKG in crash),"Launcher crash in logcat")
    (OUT/"result.json").write_text(json.dumps({"apk":str(P.name),"sha256":hashlib.sha256(P.read_bytes()).hexdigest(),"home_before":previous,"home_after":home(),"note_preview":True,"symbols_selected":True,"fiat_live":fiat_live,"crypto_live":crypto_live,"offline_cache":True if fiat_live else "no-data path only","vpn_compact":True,"geometry720":geometry720,"geometry1080":geometry1080,"brand_wordmark":True,"bright_backdrop":True,"long_note_full_detail":True,"bright_720p":True,"native_small_clock_24h_720_1080":True,"new_home_pages":True,"all_apps_footer":True,"clock_presets":3,"control_center_ru_en":True},indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:shot("failure");(OUT/"activity.txt").write_text(shell("dumpsys","activity","activities"))
        except Exception:pass
        raise
