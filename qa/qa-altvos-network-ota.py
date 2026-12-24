#!/usr/bin/env python3
"""Exercise the actual published v2 feed in the signed code23 UI and the native installer.
No update helper, no package install -r, no manifest rewriting or device networking overrides.
Fresh disposable x86 Android emulator only.
"""
import importlib.util, sys, os, time, json
from pathlib import Path
BRIDGE, CAND, STOCK, OUT, META = map(Path, sys.argv[1:6])
BRIDGE_SHA, CAND_SHA = sys.argv[6:8]
# Reuse tested legacy setup/notes/storage and Android native image helpers.
# Its main() is NOT called; no transfer helper involved in this network test.
spec = importlib.util.spec_from_file_location('fixture', Path(__file__).with_name('qa-altvos-code24-migration.py'))
f = importlib.util.module_from_spec(spec)
saved_argv = sys.argv
sys.argv = [saved_argv[0], str(BRIDGE), str(BRIDGE), str(CAND), str(STOCK), str(OUT), '/unused', '/unused', '20']
spec.loader.exec_module(f)
sys.argv = saved_argv

def updates():
    f.shell("am","start","-W","-n",f.PKG+"/com.techgenius.tvoslauncher.SettingsActivity","--es","page","updates")
    f.ready("Check for updates")

def prompt():
    # A legitimate app auto-check may already show the exact same prompt.
    # It must never begin download/installation before user authorization.
    t=f.tree()
    if f.find(t,"Install") is None:
        f.tap("Check for updates")
        f.ready("Install")
    t=f.shot("network-update-prompt-"+str(time.monotonic_ns()))
    f.req(any("3.0.0" in s for s in f.labels(t)), "Unexpected update version prompt")
    f.req(f.app_version(f.PKG)==23 and not f.installer_visible(t),"Unapproved installation started")

def wait_installer():
    deadline=time.monotonic()+600
    for attempt in range(250):
        if time.monotonic()>deadline: break
        t=f.tree()
        if f.installer_visible(t) and (f.find(t,"Update") is not None or f.find(t,"Install") is not None):
            return t
        if attempt%10==0:
            print("Waiting on genuine network OTA",attempt,f.labels(t)[:12],flush=True)
            f.shot("network-progress-"+str(attempt))
        f.req(f.app_version(f.PKG)==23,"Installed without Android confirmation")
        time.sleep(2)
    raise RuntimeError("System package installer did not open after real network OTA: "+str(f.labels(f.tree())))

def self_check():
    # This is the actual Slint-rendered launcher. First show setup then defer
    # optional setup via Back; no system privileges granted or state rewritten.
    f.start_alt(alias=True)
    f.frame("alt24-network-first-start",(1280,720),5)
    intro=f.ocr("alt24-network-first-start")
    f.req("настрой" in intro or "продолж" in intro,"Missing alt24 first-run setup")
    f.key_alt("BACK",2)
    f.frame("alt24-network-home",(1280,720),4)
    for _ in range(4):f.key_alt("DPAD_UP",.3)
    f.key_alt("DPAD_CENTER",3)
    f.frame("alt24-network-control-center",(1280,720))
    # Same stable directional graph as native migration harness.
    for k in ("DPAD_LEFT","DPAD_LEFT","DPAD_UP","DPAD_UP","DPAD_RIGHT"):
        f.key_alt(k,.4)
    f.key_alt("DPAD_CENTER",3)
    f.frame("alt24-network-settings",(1280,720))
    st=f.ocr("alt24-network-settings")
    f.req("настрой" in st or "основные" in st or "оформление" in st,"Settings root not visible")
    for _ in range(12):f.key_alt("DPAD_DOWN",.18)
    f.key_alt("DPAD_CENTER",2)
    f.frame("alt24-network-system",(1280,720))
    st=f.ocr("alt24-network-system")
    f.req("обновлен" in st or "система" in st,"System Update page not visible")
    for _ in range(10):f.key_alt("DPAD_UP",.15)
    f.key_alt("DPAD_DOWN");f.key_alt("DPAD_DOWN")
    f.frame("alt24-network-check-focus",(1280,720))
    f.key_alt("DPAD_CENTER",1)
    deadline=time.monotonic()+90
    while time.monotonic()<deadline:
        t=f.tree()
        texts=f.labels(t)
        if any("Установлена актуальная версия UNVRSL TV 3.0.0" in x for x in texts):
            f.shot("alt24-network-current-version")
            f.req(not f.installer_visible(t),"Already-current version called system installer")
            return True
        time.sleep(2)
    # Mandatory network migration is independently verified; don't pretend
    # the self-check worked if inaccessible OEM/Slint focus differs.
    f.shot("alt24-network-self-check-failure")
    raise RuntimeError("Code24 same-version check not observed: "+str(f.labels(f.tree())))

def main():
    f.req(f.shell('getprop','ro.kernel.qemu')=='1' or f.shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    f.req(not f.installed(f.PKG) and not f.installed(f.STOCK),"Fresh emulator required")
    f.req(f.digest(BRIDGE)==BRIDGE_SHA and f.digest(CAND)==CAND_SHA,"Wrong exact artifacts")
    f.req(f.digest(STOCK)==f.STOCKSHA,"Wrong official altvOS")
    f.verify_candidate(BRIDGE,23);f.verify_candidate(CAND,24)
    manifest=json.loads(META.read_text())
    for k,v in {"schema":1,"package":f.PKG,"signer":f.CERT,"versionCode":24,"versionName":"3.0.0",
                "size":CAND.stat().st_size,"sha256":CAND_SHA,
                "apkUrl":"https://github.com/butafutsiy/unvrsl-tv/releases/download/universal-tv-code-24/Universal-TV.apk"}.items():
        f.req(manifest.get(k)==v,"Unexpected public staged manifest "+k)
    prev=f.initial_home();f.shell("cmd","package","set-home-activity",prev)
    f.req('Success' in f.run("adb","install",STOCK).decode(),"Stock install failed")
    if f.home()!=prev:f.shell("cmd","package","set-home-activity",prev)
    stock_id=f.identity(f.STOCK);f.req(f.installed_hash(f.STOCK,"stock-before-network")==f.STOCKSHA,"Stock bytes mismatch")
    f.req('Success' in f.run("adb","install",BRIDGE).decode(),"Initial exact code23 install failed")
    if f.home()!=prev:f.shell("cmd","package","set-home-activity",prev)
    ident=f.identity(f.PKG);f.req(f.app_version(f.PKG)==23 and f.installed_hash(f.PKG,"bridge-before-network")==BRIDGE_SHA,"Bridge bytes mismatch")
    f.setup()
    # On a newly staged feed the normal check-only startup may offer an
    # update already. Decline this first offer without granting any access,
    # then seed ordinary profile/notes via visible UI.
    for _ in range(5):
        t=f.tree()
        if f.find(t,"Install") is not None and f.find(t,"Cancel") is not None:
            f.tap("Cancel")
        if f.find(t,"Shared Notes") is not None:break
        f.key("DPAD_UP")
    f.seed_note()
    # Old rates chooser refreshes while focused; not relevant to exact OTA. Preserve all old prefs.
    before=f.prior_prefs()
    f.req(f.home()==prev,"Setup changed Android HOME")
    updates();prompt()
    f.tap("Install")
    f.ready("Open settings");f.tap("Open settings")
    t=f.tree()
    f.req(any("settings" in (n.get("package") or "").lower() for n in t.iter("node")),"Missing native unknown-source permission screen")
    n=next((x for x in t.iter("node") if x.get("checkable")=="true" and x.get("checked")=="false"),None)
    f.req(n is not None,"Fresh install source permission already enabled or switch absent")
    f.shot("network-native-source-before");f.click(n);f.shot("network-native-source-after")
    f.key("BACK");f.ready("Check for updates")
    f.req(f.app_version(f.PKG)==23,"Installed after permission without review")
    prompt();f.tap("Install")
    t=wait_installer()
    f.req(f.app_version(f.PKG)==23,"Update installed before Android confirmation")
    f.shot("network-native-package-confirmation")
    f.tap("Update" if f.find(t,"Update") is not None else "Install")
    for _ in range(180):
        if f.app_version(f.PKG)==24:break
        time.sleep(2)
    f.req(f.app_version(f.PKG)==24,"Android installer did not complete")
    f.shot("network-native-package-completed")
    for label in ("Done","DONE"):
        if f.find(f.tree(),label) is not None:f.tap(label);break
    f.req(f.identity(f.PKG)==ident and f.home()==prev,"Update changed UID, first install time or Home")
    f.req(f.installed_hash(f.PKG,"alt24-network-installed")==CAND_SHA,"Installed APK differs from staged exact APK")
    old_after_install=f.match_preserved(before,f.prior_prefs())
    current_version_check=self_check()
    old_after_launch=f.match_preserved(before,f.prior_prefs())
    f.req(f.identity(f.PKG)==ident and f.home()==prev,"New launcher altered installed identity or HOME")
    f.req(f.identity(f.STOCK)==stock_id and f.installed_hash(f.STOCK,"stock-after-network")==f.STOCKSHA,"Original altvOS altered")
    result={"actual_network_v2":True,"bridge":BRIDGE_SHA,"bridgeVersionCode":23,
      "candidate":CAND_SHA,"size":CAND.stat().st_size,"versionCode":24,"package":f.PKG,
      "signer":f.CERT,"oldUid":ident,"currentUid":f.identity(f.PKG),"native_permission_and_confirmation":True,
      "exact_installed_hash":True,"current_version_self_check":current_version_check,"home_preserved":True,
      "stock_preserved":True,"stock_sha":f.STOCKSHA,"old_storage_after_install":old_after_install,
      "old_storage_after_launch":old_after_launch,"public_manifest":manifest}
    (OUT/"network-ota-result.json").write_text(json.dumps(result,ensure_ascii=False,indent=2))
    print(json.dumps(result,ensure_ascii=False,indent=2),flush=True)

if __name__=="__main__":
    try:main()
    except Exception:
        try:
            f.shot("network-ota-failure")
            (OUT/"network-ota-activity.txt").write_text(f.shell("dumpsys","activity","activities"))
            (OUT/"network-ota-logcat.txt").write_bytes(f.run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
