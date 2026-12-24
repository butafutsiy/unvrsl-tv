#!/usr/bin/env python3
"""Same runner, same isolated offline emulator, alternating clean package installs.
Read-only diagnostics on synthetic app data, no production changes."""
import os,sys,time,json,runpy,re,hashlib
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code27-perf.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
BASE=Path(sys.argv[5])
EXPECTED26="b928e04f283a7a1e6b9c5ef35a450cc8cef77d83d29df06b4290f354eb8c0fbf"
def state():
    p=read_prefs();d=read_prefs("unvrsl_dashboard_v1")
    return {"favorites":p.get("favorites","").splitlines(),"order":p.get("order","").splitlines(),"clockStyle":d.get("clock_style","0")}
def inventory(tag):
    vals={}
    for category in ("android.intent.category.LAUNCHER","android.intent.category.LEANBACK_LAUNCHER"):
        txt=shell("cmd","package","query-activities","--brief","-a","android.intent.action.MAIN","-c",category)
        vals[category]=txt.splitlines()
    vals["androidAutoPackage"]=shell("pm path com.google.android.projection.gearhead || true")
    (OUT/(tag+"-inventory.json")).write_text(json.dumps(vals,indent=2))
    return vals
def inspect_cold(tag,rep):
    s0=state();inventory_before=inventory(tag+"-"+str(rep)+"-pre")
    shell("am","force-stop",PKG);shell("am","start","-W","-a","android.settings.SETTINGS");time.sleep(.35)
    shell("logcat","-c")
    t=ms();out=shell("am","start","-W","-n",ALIAS);am_ms=ms()-t
    am_total=re.search(r"TotalTime:\s*(\d+)",out)
    first=None;costs=[];observations=[]
    for i in range(35):
        im,cost,raw=screen();costs.append(cost)
        if fg(PKG) and home_visible(im):
            first=ms()-t;(OUT/(tag+"-cold-"+str(rep)+"-first.png")).write_bytes(raw);break
        time.sleep(.04)
    req(first is not None,"No actual rendered Home after cold launch")
    s1=state()
    time.sleep(8)
    im,cost,raw=screen();(OUT/(tag+"-cold-"+str(rep)+"-settled.png")).write_bytes(raw)
    s2=state();inv=inventory(tag+"-"+str(rep)+"-post")
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace")
    pid=shell("pidof",PKG).split()
    relevant=[x for x in logs.splitlines() if PKG in x or ("Displayed " in x and "ActivityTaskManager" in x) or any(re.search(r"\s"+re.escape(z)+r"\s",x) for z in pid)]
    (OUT/(tag+"-cold-"+str(rep)+"-launch-log.txt")).write_text("\n".join(relevant[-650:]))
    sf=summarize_sf(tag+"-cold-"+str(rep),sf_latency())
    return {"amStartWallMs":round(am_ms,2),"amTotalTimeMs":int(am_total.group(1)) if am_total else None,"firstObservedHomeMs":round(first,2),"screenProbeMs":stats(costs),"before":s0,"firstFrame":s1,"settled":s2,"favoritesUnchanged":s0["favorites"]==s2["favorites"],"orderUnchanged":s0["order"]==s2["order"],"inventoryUnchanged":inventory_before==inv,"firstToSettledDockDelta":round(dock_delta(Image.open(OUT/(tag+"-cold-"+str(rep)+"-first.png")).convert("RGB"),im),3),"sf":sf}
def main_ab():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    for apk,v,sha,size in [(BASE,26,EXPECTED26,114498619),(APK,27,EXPECTED_SHA,EXPECTED_SIZE)]:
        req(apk.stat().st_size==size and hashlib.sha256(apk.read_bytes()).hexdigest()==sha,"Wrong immutable APK")
        req("Signer #1 certificate SHA-256 digest: "+CERT in run(bt/"apksigner","verify","--print-certs",apk).decode(),"Wrong signer")
        req("package: name='"+PKG+"' versionCode='"+str(v)+"'" in run(bt/"aapt","dump","badging",apk).decode(),"Wrong package/version")
    for cmd in [("svc","wifi","disable"),("svc","data","disable"),("cmd","connectivity","airplane-mode","enable")]:
        try:shell(*cmd)
        except sp.CalledProcessError:pass
    time.sleep(2);req(bool(re.search(r"Active default network:\s*(?:null|none)",shell("dumpsys","connectivity"),re.I)),"Not verified offline")
    req("Success" in run("adb","install",FIX).decode(),"Fixture failed")
    result={"apk26":EXPECTED26,"apk27":EXPECTED_SHA,"sameRunner":True,"offlineVerified":True,"freshInstallEachPhase":True,"phases":[]}
    # Alternate order twice at each resolution with independent clean installs
    # (same AVD OS/fixture, no downgrade over product data).
    for w,h,d in [(1280,720,160),(1920,1080,240)]:
        shell("wm","size",f"{w}x{h}");shell("wm","density",str(d));time.sleep(2)
        for phase,v in enumerate([26,27,27,26]):
            tag=f"{h}-phase{phase}-code{v}";apk=BASE if v==26 else APK
            if shell("pm path "+PKG+" || true"):
                req("Success" in shell("pm","uninstall",PKG),"Clean disposable uninstall failed")
            req("Success" in run("adb","install",apk).decode(),"Fresh install failed")
            launch();frame(tag+"-first-start",5,(w,h));key("BACK",2);frame(tag+"-initial-home",2)
            time.sleep(5);initial=state()
            entries=[inspect_cold(tag,r) for r in range(2)]
            result["phases"].append({"resolution":h,"versionCode":v,"phase":phase,"initial":initial,"entries":entries})
            (OUT/"code27-controlled-ab-result.json").write_text(json.dumps(result,indent=2))
    result["summary"]={}
    for h in (720,1080):
        for v in (26,27):
            e=[x for b in result["phases"] if b["resolution"]==h and b["versionCode"]==v for x in b["entries"]]
            result["summary"][f"{h}-code{v}"]={"cold":stats([x["firstObservedHomeMs"] for x in e]),"am":stats([x["amTotalTimeMs"] for x in e]),"favoritesChanges":sum(not x["favoritesUnchanged"] for x in e),"orderChanges":sum(not x["orderUnchanged"] for x in e),"inventoryChanges":sum(not x["inventoryUnchanged"] for x in e)}
    (OUT/"code27-controlled-ab-result.json").write_text(json.dumps(result,indent=2))
    print(json.dumps(result["summary"],indent=2))
if __name__=="__main__":
    try:main_ab()
    except Exception:
        try:frame("failure")
        except Exception:pass
        raise
