#!/usr/bin/env python3
"""Native optional VPN tile membership and exact synthetic Happ dispatch.
No actual VPN tunnel and no real Happ app; disposable AVD only."""
import json,re,time,os,runpy,hashlib
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code26-optional.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
TILE="com.unvrsl.tv.universal.vpn_tile"
def state():
    p=read_prefs();order=p.get("order","").splitlines();fav=p.get("favorites","").splitlines()
    return p,order,fav
def toggle_tile():
    close_to_home();settings_open();key("DPAD_DOWN",.5);key("DPAD_CENTER",1)
    seek_row("плитка",limit=12);frame("vpn-tile-setting-"+str(time.monotonic_ns()))
    key("DPAD_CENTER",.8);frame("vpn-tile-setting-changed-"+str(time.monotonic_ns()));close_to_home();start_fresh()
def is_vpn_menu(txt):
    title=txt.split("dock")[0].casefold()
    return bool(re.search(r"vpn|ур[мпn]|vрn|vpm|переключ",title))
def check_vpn_focus(tag):
    txt=long_ok(tag+"-verify-focus")
    ok=is_vpn_menu(txt)
    key("BACK",.55)
    return ok
def dock_tile():
    p,o,f=state();req(TILE in f,"VPN tile not pinned")
    close_to_home();start_fresh();time.sleep(8)
    for _ in range(8):key("DPAD_LEFT",.12)
    for n in range(6):
        if check_vpn_focus("vpn-dock-"+str(n)+"-"+str(time.monotonic_ns())):
            frame("vpn-tile-dock-focused-"+str(time.monotonic_ns()));return
        key("DPAD_RIGHT",.22)
    raise RuntimeError("VPN sentinel not reached by native Dock focus")
def catalog_tile():
    p,o,f=state();req(TILE in o and TILE not in f,"VPN tile not available in unpinned catalogue")
    close_to_home();start_fresh();time.sleep(8);key("DPAD_DOWN",1.3)
    # Native library starts on first nonfavorite; a newly enabled sentinel is
    # appended at the end. Use actual grid boundary rather than dormant-key index.
    if o[-1]==TILE:
        for _ in range(8):key("DPAD_DOWN",.18)
        for _ in range(8):key("DPAD_RIGHT",.18)
    for i in range(6):
        if check_vpn_focus("vpn-catalog-"+str(i)+"-"+str(time.monotonic_ns())):
            frame("vpn-tile-catalog-focused-"+str(time.monotonic_ns()));return
        key("DPAD_RIGHT",.22)
    raise RuntimeError("Actual VPN catalogue menu not reached")
def fill_dock():
    p,o,f=state()
    for i in range(6-len(f)):
        close_to_home();start_fresh();key("DPAD_DOWN",1)
        long_ok("vpn-fill-dock-"+str(i));key("DPAD_CENTER",.9);close_to_home()
    p,o,f=state();req(len(f)==6,"Could not fill six real Dock favorites")
    return f
def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0";sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='27'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package/version")
    home=stable_initial_home();install_fixture("su.happ.proxyutility",os.environ["QA_HAPP"])
    req("Success" in run("adb","install",FIX).decode(),"Catalogue fixture install failed")
    req("Success" in run("adb","install",APK).decode(),"Candidate install failed")
    launch();frame("vpn-code27-first-start",5,(1280,720));key("BACK",2);frame("vpn-code27-home")
    p,o,f=state();req(p.get("vpnTileEnabled","false")=="false" and TILE not in o and TILE not in f,"Default disabled tile appeared")
    full=fill_dock();before=state();frame("vpn-full-before-toggle");toggle_tile();p,o,f=state()
    (OUT/"vpn-full-before-after.json").write_text(json.dumps({"before":{"enabled":before[0].get("vpnTileEnabled","false"),"order":before[1],"favorites":before[2]},"after":{"enabled":p.get("vpnTileEnabled","false"),"order":o,"favorites":f}},indent=2))
    req(p.get("vpnTileEnabled")=="true" and TILE in o and f==full,"Enabling full Dock displaced real favorite")
    catalog_tile();long_ok("vpn-tile-pin-full");key("DPAD_CENTER",1.1);close_to_home();start_fresh()
    p,o,f=state();req(TILE in f and len(f)==6,"Explicit pin did not replace only one slot")
    dock_tile();happ_dispatch("synthetic-vpn-tile",1,True)
    req(happ_state().get("main_count","0")=="0","Supported Happ handler launched main")
    dock_tile();long_ok("vpn-tile-move");key("DPAD_DOWN",.5);key("DPAD_CENTER",.8);key("DPAD_LEFT",.5);key("DPAD_CENTER",1)
    p,o,moved=state();req(TILE in moved and moved!=f,"Native tile reorder not saved")
    dock_tile();long_ok("vpn-tile-unpin");key("DPAD_CENTER",1)
    close_to_home();start_fresh();p,o,f=state();req(p.get("vpnTileEnabled")=="true" and TILE in o and TILE not in f,"Unpin not durable after restart")
    catalog_tile();long_ok("vpn-tile-hide");seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1)
    close_to_home();p,o,f=state();req("!"+TILE in o and TILE not in f,"Native hide not saved")
    settings_open();key("DPAD_DOWN");key("DPAD_CENTER",1);seek_row("скрытые",limit=15);key("DPAD_CENTER",1)
    frame("vpn-tile-hidden-list");key("DPAD_CENTER",1);close_to_home();p,o,f=state()
    req(TILE in o and "!"+TILE not in o,"Native restore failed")
    old=[x for x in o if x!=TILE and x!="!"+TILE];oldf=[x for x in f if x!=TILE]
    toggle_tile();p,o,f=state();req(p.get("vpnTileEnabled")=="false" and TILE not in o and TILE not in f and o==old and f==oldf,"Disable removed other app or preference")
    req(len(f)<6,"Free slot fixture unexpectedly full")
    toggle_tile();p,o,f=state();req(p.get("vpnTileEnabled")=="true" and TILE in f and len(f)==len(oldf)+1,"Free slot enable did not auto-pin once")
    dock_tile();long_ok("vpn-tile-unpin-again");key("DPAD_CENTER",1);close_to_home();start_fresh()
    req(TILE not in state()[2],"Unpinned tile auto-repinned on restart")
    toggle_tile();p,o,f=state();req(TILE not in o and TILE not in f,"Final disable did not remove sentinel")
    result={"package":PKG,"versionCode":27,"signer":CERT,"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),"size":APK.stat().st_size,"home_before":home,"defaultDisabled":True,"fullDockNoDisplacementOnEnable":True,"explicitPin":True,"exactHappOnceDespiteDoubleOK":True,"nativeReorder":True,"unpinDurable":True,"hideRestore":True,"disableOnlyTile":True,"freeSlotAutoPinOnce":True,"fixtureTunnel":False,"home_after":current_home()}
    req(not result["home_after"].startswith(PKG+"/"),"Unexpected HOME takeover")
    (OUT/"code27-vpn-tile-result.json").write_text(json.dumps(result,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure")
        except Exception:pass
        (OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));raise
