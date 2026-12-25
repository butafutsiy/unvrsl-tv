#!/usr/bin/env python3
"""Actual published 3.4.0 (28) -> 3.4.1 (29) from native app update centre.
No transfer APK, package install -r, spoofed feed, or device network override.
Only fresh disposable x86 Android emulator; adb used for initial APK and evidence.
"""
from pathlib import Path
import importlib.util, sys, os, time, json, runpy, xml.etree.ElementTree as ET
BASE, CAND, OUT, META = map(Path,sys.argv[1:5])
CAND_SHA=sys.argv[5]
BASE_SHA="297a1dbd907bcae4644ef61f203671d1f9efec5ca1aef9de9865d66b7938b653"
spec=importlib.util.spec_from_file_location('fixture',Path(__file__).with_name('qa-altvos-code24-migration.py'))
f=importlib.util.module_from_spec(spec)
saved=sys.argv
sys.argv=[saved[0],str(BASE),str(BASE),str(CAND),'/unused',str(OUT),'/unused','/unused','20']
spec.loader.exec_module(f)
sys.argv=[saved[0],str(CAND),"/unused","/unused",str(OUT)]
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-native.py")))
sys.argv=saved
PREF="unvrsl_altvos_v040.xml"
UPREF="unvrsl_altvos_v040_updates.xml"
DASH="unvrsl_dashboard_v1.xml"

def frame_ready(tag, size=(1280,720), wait=2):
    # Slint first buffer may arrive several seconds *after* resumed state
    # on software-GPU emulator. Prior retry confirmed black at t=2 and
    # visible setup in the subsequent failure screenshot. Preserve both.
    for attempt in range(5):
        try:return f.frame(tag,size,wait if attempt==0 else 3)
        except RuntimeError as err:
            if str(err)!="Canvas black/blank":raise
            path=OUT/(tag+".png")
            if path.exists():path.rename(OUT/(tag+f"-blank-{attempt}.png"))
    raise RuntimeError("Renderer stayed blank through bounded wait: "+tag)

def capture_ocr(tag):
    frame_ready(tag,(1280,720),2)
    return f.ocr(tag)

def cancel_auto_offer():
    # Normal check-only job may show a prompt immediately after setup.
    try:
        t=f.tree()
        if f.find(t,"Позже") is not None and f.find(t,"Обновить") is not None:
            f.tap("Позже")
    except Exception:
        pass

def open_root(version):
    cancel_auto_offer()
    for _ in range(4): f.key_alt("DPAD_UP",.3)
    f.key_alt("DPAD_CENTER",3)
    frame_ready(f"code{version}-control-center",(1280,720))
    # Both code28 and code29 share WiFi/VPN, BT/HDMI, launcher and TV settings.
    # Clamp to TV tile, then move one Up to Launcher.
    for _ in range(4): f.key_alt("DPAD_DOWN",.3)
    f.key_alt("DPAD_UP",.4)
    f.key_alt("DPAD_CENTER",3)
    text=capture_ocr(f"code{version}-settings-root")
    f.req(any(x in text for x in ("настрой","основные","оформление","виджет")),"Native settings root not visible: "+text)
def open_system(version):
    open_root(version)
    for _ in range(14): f.key_alt("DPAD_DOWN",.16)
    f.key_alt("DPAD_CENTER",2)
    text=capture_ocr(f"code{version}-settings-system")
    f.req("обновлен" in text or "система" in text,"Native System page not visible: "+text)

def widgets_page(version):
    open_root(version)
    for _ in range(10): f.key_alt("DPAD_UP",.12)
    f.key_alt("DPAD_DOWN",.3);f.key_alt("DPAD_DOWN",.3)
    f.key_alt("DPAD_CENTER",2)
    text=capture_ocr(f"code{version}-widgets-settings")
    f.req("час" in text,"Widget settings not visible: "+text)

def weather_page(version):
    for _ in range(12): f.key_alt("DPAD_UP",.12)
    # Live preview; clock position/style/size; clock weather; notes; weather.
    for _ in range(6): f.key_alt("DPAD_DOWN",.22)
    f.key_alt("DPAD_CENTER",2)
    text=capture_ocr(f"code{version}-weather-settings")
    f.req("погод" in text and "размер" in text,"Weather card size row not visible: "+text)

def seed_note():
    q["widgets_open"]()
    q["seek_row"]("заметки");q["key"]("DPAD_CENTER",1)
    q["seek_row"]("текст заметки");q["key"]("DPAD_CENTER",1.3)
    f.req(q["find_node"](q["native_tree"](),"Сохранить") is not None,"Note editor missing")
    q["shell"]("input","text","Public29Note");q["key"]("BACK",.6)
    q["tap_native"]("Сохранить")
    q["close_to_home"]()
    f.req(q["read_prefs"]("unvrsl_dashboard_v1").get("note")=="Public29Note","Baseline note not persisted")
    f.start_alt(alias=True)
    frame_ready("code28-note-fixture", (1280,720),3)

def focus_update(version):
    for _ in range(12): f.key_alt("DPAD_UP",.13)
    for _ in range(2): f.key_alt("DPAD_DOWN",.35)
    frame_ready(f"code{version}-check-update-focus",(1280,720))
    f.key_alt("DPAD_CENTER",1)

def wait_button(name, timeout=90):
    deadline=time.monotonic()+timeout
    while time.monotonic()<deadline:
        t=f.tree()
        if f.find(t,name) is not None:return t
        time.sleep(1)
    raise RuntimeError("Button not found: "+name+" "+str(f.labels(f.tree())))

def review():
    t=wait_button("Обновить")
    f.req(any("3.4.1" in x for x in f.labels(t)),"Unexpected update version prompt")
    f.req(f.app_version(f.PKG)==28 and not f.installer_visible(t),"Unapproved installation started")
    f.shot("code29-in-app-update-review-"+str(time.monotonic_ns()))
    f.tap("Обновить")

def native_permission():
    t=wait_button("Настройки",45)
    f.req(any("Разрешите установку" in x for x in f.labels(t)),"No explicit source authorization notice")
    f.shot("code28-source-explanation")
    f.tap("Настройки")
    deadline=time.monotonic()+30
    while time.monotonic()<deadline:
        t=f.tree()
        if any("settings" in (n.get("package") or "").lower() for n in t.iter("node")):
            n=next((x for x in t.iter("node") if x.get("checkable")=="true" and x.get("checked")=="false"),None)
            if n is not None:break
        time.sleep(1)
    else: raise RuntimeError("Android source authorization screen missing")
    f.shot("code28-native-source-before")
    f.click(n);f.shot("code28-native-source-after")
    f.key("BACK")
    # UpdateCenter refreshes the network feed after the permission activity.
    # It must show a new review, not automatically download/install.
    f.req(f.app_version(f.PKG)==28,"Changed version before native confirmation")
    # Android 11 kills REQUEST_INSTALL_PACKAGES callers when its AppOp
    # changes. This genuinely occurred in the first QA: native home resumed.
    # User-facing text already requests a renewed manual check in this case.
    for _ in range(5):
        if f.find(f.tree(),"Обновить") is not None:
            review()
            return
        time.sleep(1)
    f.wait_fg(f.ALTMAIN)
    frame_ready("code28-home-after-android-permission",(1280,720),2)
    open_system(28)
    focus_update(28)
    review()

def native_installer():
    deadline=time.monotonic()+720
    attempt=0
    while time.monotonic()<deadline:
        t=f.tree()
        if f.installer_visible(t) and (f.find(t,"Update") is not None or f.find(t,"Install") is not None):break
        f.req(f.app_version(f.PKG)==28,"Installed without Android confirmation")
        if attempt%10==0:
            print("Network OTA step",attempt,f.labels(t)[:12],flush=True)
            f.shot("code29-download-progress-"+str(attempt))
        if f.find(t,"Повторить") is not None:
            raise RuntimeError("App OTA failed: "+str(f.labels(t)))
        attempt+=1;time.sleep(2)
    else: raise RuntimeError("System package installer did not open: "+str(f.labels(f.tree())))
    f.req(f.app_version(f.PKG)==28,"Installed before Android confirmation")
    f.shot("code29-system-install-confirmation")
    f.tap("Update" if f.find(t,"Update") is not None else "Install")
    for _ in range(180):
        if f.app_version(f.PKG)==29:break
        time.sleep(2)
    f.req(f.app_version(f.PKG)==29,"System installer failed completing version29")
    f.shot("code29-system-install-completed")
    for label in ("Done","DONE"):
        node=f.find(f.tree(),label)
        if node is not None:f.click(node);break

def prior_fixture():
    before=f.prior_prefs()
    keys={}
    for file,target in ((PREF,("setupPage","setupLater")),(UPREF,("automatic",)),(DASH,("note",))):
        f.req(file in before,"Missing native code28 fixture preferences: "+file)
        kv={n.get("name"):ET.tostring(n) for n in ET.fromstring(before[file])}
        for key in target:
            f.req(key in kv,"Missing native code28 fixture key "+key)
            keys[(file,key)]=kv[key]
    f.req(b'true' in keys[PREF,"setupLater"],"Native setup defer was not persisted")
    f.req(b'false' in keys[UPREF,"automatic"],"Native auto-check setting did not persist")
    f.req(b"Public29Note" in keys[DASH,"note"],"Native note fixture missing")
    return keys

def assert_preserved(keys):
    after=f.prior_prefs()
    for (file,key),old in keys.items():
        f.req(file in after,"Missing preferences after upgrade: "+file)
        kv={n.get("name"):ET.tostring(n) for n in ET.fromstring(after[file])}
        f.req(kv.get(key)==old,"Changed native code28 fixture key "+key)
    return [file+"/"+key for file,key in keys]

def same_version():
    open_system(29);focus_update(29)
    deadline=time.monotonic()+90
    while time.monotonic()<deadline:
        t=f.tree()
        if any("Установлена актуальная версия UNVRSL TV 3.4.1" in x for x in f.labels(t)):
            f.shot("code29-current-version-confirmed")
            f.req(not f.installer_visible(t),"Current version opened installer")
            return True
        time.sleep(2)
    raise RuntimeError("Code28 current-version check not observed: "+str(f.labels(f.tree())))

def main():
    f.req(f.shell("getprop","ro.kernel.qemu")=="1" or f.shell("getprop","ro.boot.qemu")=="1","Disposable emulator only")
    f.req(not f.installed(f.PKG),"Fresh emulator required")
    f.req(f.digest(BASE)==BASE_SHA and f.digest(CAND)==CAND_SHA,"Wrong exact input APKs")
    f.verify_candidate(BASE,28);f.verify_candidate(CAND,29)
    meta=json.loads(META.read_text())
    for k,v in {"schema":1,"package":f.PKG,"signer":f.CERT,"versionCode":29,"versionName":"3.4.1","size":CAND.stat().st_size,"sha256":CAND_SHA,
                "apkUrl":"https://github.com/butafutsiy/unvrsl-tv/releases/download/universal-tv-code-29/Universal-TV.apk"}.items():
        f.req(meta.get(k)==v,"Unexpected public manifest field "+k)
    prev=f.initial_home()
    f.shell("cmd","package","set-home-activity",prev)
    f.req("Success" in f.run("adb","install",BASE).decode(),"Fresh exact code28 install failed")
    if f.home()!=prev:f.shell("cmd","package","set-home-activity",prev)
    ident=f.identity(f.PKG)
    f.req(f.app_version(f.PKG)==28 and f.installed_hash(f.PKG,"code28-before")==BASE_SHA,"Installed baseline wrong bytes")
    f.start_alt(alias=True)
    t=capture_ocr("code28-native-first-run")
    f.req("настрой" in t or "продолж" in t,"Native baseline setup not visible")
    f.key_alt("BACK",2);frame_ready("code28-native-home",(1280,720),4)
    cancel_auto_offer()
    seed_note()
    open_system(28)
    # Seed user-selected data only via native settings. Auto-check row is 3
    # (About / onboarding / manual update / automatic update). No pref writes.
    for _ in range(12):f.key_alt("DPAD_UP",.13)
    for _ in range(3):f.key_alt("DPAD_DOWN",.3)
    frame_ready("code28-auto-check-focus",(1280,720))
    f.key_alt("DPAD_CENTER",2);frame_ready("code28-auto-check-disabled",(1280,720))
    keys=prior_fixture()
    f.req(f.home()==prev,"Setup changed system HOME")
    # Establish the expected selected Universal launcher on the disposable
    # emulator only. The APK upgrade below remains entirely native.
    original_home=prev
    f.shell("cmd","package","set-home-activity",f.MAIN)
    for _ in range(10):
        prev=f.home()
        if prev==f.MAIN:break
        time.sleep(1)
    f.req(prev==f.MAIN,"Could not select Universal TV HOME fixture")
    f.start_alt(alias=True);open_system(28);focus_update(28)
    review();native_permission();native_installer()
    f.req(f.identity(f.PKG)==ident and f.home()==prev,"Native upgrade changed identity or current HOME")
    f.req(f.installed_hash(f.PKG,"code29-after")==CAND_SHA,"Installed APK differs from public exact signed candidate")
    after_install=assert_preserved(keys)
    f.start_alt(alias=True)
    frame_ready("code29-native-home-after-update",(1280,720),5)
    result={"actual_native_v2_network_ota":True,"baseline":BASE_SHA,"baselineCode":28,"candidate":CAND_SHA,
        "size":CAND.stat().st_size,"versionCode":29,"package":f.PKG,"signer":f.CERT,
        "native_unknown_source_permission_observed":True,"native_installer_confirmed":True,
        "identity_before":ident,"identity_after":f.identity(f.PKG),"home_preserved":True,"selected_home_before":prev,"selected_home_after":f.home(),"initial_system_home":original_home,
        "exact_installed_hash":True,"preserved_after_install":after_install,"public_manifest":meta,
        "current_version_self_check":False,"self_check_pending":True}
    (OUT/"code29-public-network-result.json").write_text(json.dumps(result,ensure_ascii=False,indent=2))
    result["current_version_self_check"]=same_version()
    result["self_check_pending"]=False
    result["preserved_after_launch"]=assert_preserved(keys)
    f.req(f.identity(f.PKG)==ident and f.home()==prev,"New launcher changed UID/Home")
    (OUT/"code29-public-network-result.json").write_text(json.dumps(result,ensure_ascii=False,indent=2))
    print(json.dumps(result,ensure_ascii=False,indent=2),flush=True)

if __name__=="__main__":
    try:main()
    except Exception:
        try:
            f.shot("code29-public-network-failure")
            (OUT/"code29-activity.txt").write_text(f.shell("dumpsys","activity","activities"))
            (OUT/"code29-logcat.txt").write_bytes(f.run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise



