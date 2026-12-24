#!/usr/bin/env python3
"""Native Android confirmation for exact published code26→27, no user device."""
import runpy,re,json,time
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code26-optional.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
SHA26="b928e04f283a7a1e6b9c5ef35a450cc8cef77d83d29df06b4290f354eb8c0fbf"
def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    req(BASE and TRANSFER,"Provide exact published baseline and transfer fixture")
    req(BASE.stat().st_size==114498619 and hashlib.sha256(BASE.read_bytes()).hexdigest()==SHA26,"Wrong published code25 APK")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='27'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package/version")
    req("Success" in run("adb","install",BASE).decode(),"Code25 baseline install failed")
    req("versionCode=26" in shell("dumpsys","package",PKG),"Baseline wrong version")
    launch();frame("baseline26-first-start",5,(1280,720));key("BACK",2);frame("baseline26-home")
    # Set prior HOME in disposable fixture only before upgrade and read actual resolver.
    try:shell("cmd","role","add-role-holder","--user","0","android.app.role.HOME",PKG)
    except Exception:pass
    shell("cmd","package","set-home-activity",ALIAS)
    for _ in range(15):
        if current_home()==ALIAS:break
        time.sleep(.8)
    req(current_home()==ALIAS,"Test fixture could not select baseline HOME")
    selected=current_home();old_id=identity()
    # Existing real native settings: prior code25 first row Center, second Style.
    widgets_open();seek_row("стиль часов",limit=8);key("DPAD_CENTER",.8)
    pref("clock_style","1")
    close_to_home();widgets_open();seek_row("заметки");key("DPAD_CENTER",1)
    seek_row("текст заметки");key("DPAD_CENTER",1.3)
    req(find_node(native_tree(),"Сохранить") is not None,"Native baseline note input missing")
    shell("input","text","Migration26to27Note");key("BACK",.6);tap_native("Сохранить")
    pref("note","Migration26to27Note")
    close_to_home();shell("am","force-stop",PKG)
    old=read_prefs();dash=read_prefs("unvrsl_dashboard_v1")
    req(dash.get("note")=="Migration26to27Note" and dash.get("clock_style")=="1","Baseline durable values absent")
    req(current_home()==selected,"HOME not retained before transfer")
    req("Success" in run("adb","install",TRANSFER).decode(),"Transfer fixture install failed")
    shell("am","start","-W","-n","qa.unvrsl.filetransfer/.TransferActivity")
    tap_native("Allow installation source")
    for _ in range(12):
        t=native_tree();n=next((x for x in t.iter("node") if x.get("checkable")=="true" and x.get("checked")=="false"),None)
        if n is not None:break
        time.sleep(.5)
    else:raise RuntimeError("Native source permission switch missing")
    req(any("settings" in (x.get("package") or "").lower() for x in t.iter("node")),"Source permission not Android-owned")
    frame("code26-migration-source-permission");click_node(n);key("BACK",1)
    tap_native("Open signed APK in Android")
    for _ in range(60):
        t=native_tree();n=find_node(t,"Update")
        if n is None:n=find_node(t,"Install")
        if n is not None and any("packageinstaller" in (x.get("package") or "").lower() for x in t.iter("node")):break
        time.sleep(1)
    else:raise RuntimeError("Actual native installer absent")
    req("versionCode=26" in shell("dumpsys","package",PKG),"Upgrade before confirmation")
    frame("code26-migration-native-confirmation");click_node(n)
    for _ in range(90):
        if "versionCode=27" in shell("dumpsys","package",PKG):break
        time.sleep(1)
    req(identity()==old_id,"UID or firstInstallTime changed")
    newhash=hashlib.sha256(APK.read_bytes()).hexdigest()
    req(installed_hash()==newhash,"Installed bytes differ from exact signer artifact")
    req(current_home()==selected,"Selected HOME changed during native update")
    # Before app startup, exact durable user prefs are unchanged.
    new=read_prefs();d2=read_prefs("unvrsl_dashboard_v1")
    durable=("setupPage","setupLater","glass","shelf","zoom","clock","youtube","photo","vpnClient","favorites","order")
    req(all(new.get(k)==old[k] for k in durable if k in old),"Prior launcher durable preference changed")
    req(all(d2.get(k)==dash[k] for k in ("note","note_preview","clock_style","center_clock","center_weather","show_notes","show_news","show_rates","order") if k in dash),"Prior dashboard preference changed")
    shell("am","force-stop","qa.unvrsl.filetransfer");launch();frame("code26-migrated-home",4)
    pref("note","Migration26to27Note");pref("clock_style","1")
    req(current_home()==selected,"Selected HOME changed after launching code26")
    data={"package":PKG,"versionCode":27,"signer":CERT,"candidate":newhash,"size":APK.stat().st_size,"baseline26":SHA26,"nativeInstaller":True,"oldIdentity":old_id,"newIdentity":identity(),"homeBefore":selected,"homeAfter":current_home(),"durableLauncherPrefsPreserved":True,"durableDashboardPrefsPreserved":True,"noteAndClockStylePreserved":True}
    (OUT/"code27-migration-result.json").write_text(json.dumps(data,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure");(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","v","threadtime"))
        except Exception:pass
        raise
