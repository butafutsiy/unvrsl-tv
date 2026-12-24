#!/usr/bin/env python3
"""Cold refresh may filter unavailable fixture from visible model, never destroy
durable favorite order. Disposable AVD only, no user data or product changes."""
import runpy,time,os,json,hashlib
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code27-vpn-tile.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
def snapshot(tag):
    p,o,f=state();frame(tag)
    return {"favorites":f,"order":o,"pkgAvailable":bool(shell("cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER | grep "+FIXPKG+" || true"))}
def main_persist():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    req(hashlib.sha256(APK.read_bytes()).hexdigest()==os.environ["QA_APK_SHA"],"Wrong exact APK")
    req("Signer #1 certificate SHA-256 digest: "+CERT in run(bt/"apksigner","verify","--print-certs",APK).decode(),"Wrong signer")
    req("package: name='"+PKG+"' versionCode='27'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package/version")
    req("Success" in run("adb","install",FIX).decode(),"Fixture install failed")
    req("Success" in run("adb","install",APK).decode(),"Candidate install failed")
    launch();frame("persistence-first-start",5,(1280,720));key("BACK",2);frame("persistence-home")
    time.sleep(8)
    base=snapshot("persistence-before")
    req(FIXPKG in base["favorites"] and FIXPKG in base["order"] and base["pkgAvailable"],"Synthetic fixture not initially visible favorite")
    shell("pm","disable-user","--user","0",FIXPKG);time.sleep(3)
    shell("am","force-stop",PKG);launch();time.sleep(8)
    absent=snapshot("persistence-disabled-cold")
    req(not absent["pkgAvailable"],"Fixture not actually unavailable")
    req(base["favorites"]==absent["favorites"] and base["order"]==absent["order"],"Unavailable fixture destroyed durable catalog/favorite order")
    shell("pm","enable",FIXPKG);time.sleep(3)
    shell("am","force-stop",PKG);launch();time.sleep(8)
    restored=snapshot("persistence-restored-cold")
    req(restored["pkgAvailable"] and restored["favorites"]==base["favorites"] and restored["order"]==base["order"],"Restored fixture did not recover exact order")
    for _ in range(8):key("DPAD_LEFT",.12)
    for _ in range(restored["favorites"].index(FIXPKG)):key("DPAD_RIGHT",.22)
    frame("persistence-restored-focus")
    key("DPAD_CENTER",1.3);wait_fg(FIXPKG);frame("persistence-restored-app-launched")
    key("BACK",1);launch();time.sleep(5)
    final=snapshot("persistence-final-home")
    req(final["favorites"]==base["favorites"] and final["order"]==base["order"],"Return changed durable catalog")
    (OUT/"code27-catalog-persistence-result.json").write_text(json.dumps({"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),"size":APK.stat().st_size,"signer":CERT,"package":PKG,"versionCode":27,"temporaryUnavailableRestored":True,"favoriteOrderPreserved":True,"realRestoredAppLaunch":True,"before":base,"disabled":absent,"restored":restored,"final":final},indent=2))
if __name__=="__main__":
    try:main_persist()
    except Exception:
        try:frame("failure")
        except Exception:pass
        raise
