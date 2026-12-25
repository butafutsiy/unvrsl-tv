#!/usr/bin/env python3
"""Native Android confirmation for exact published code27→28, no user device."""
import runpy,re,json,time
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code27-design.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
SHA27="3791fd3e60788284dc368e0f3bba767fe7944d0ba27b09adadb4b48ce324c190"
def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    req(BASE and TRANSFER,"Provide exact published baseline and transfer fixture")
    req(BASE.stat().st_size==112757819 and hashlib.sha256(BASE.read_bytes()).hexdigest()==SHA27,"Wrong published code27 APK")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='28'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package/version")
    req("Success" in run("adb","install",BASE).decode(),"Code27 baseline install failed")
    req("versionCode=27" in shell("dumpsys","package",PKG),"Baseline wrong version")
    launch();frame("baseline27-first-start",5,(1280,720));key("BACK",2);frame("baseline27-home")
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
    shell("input","text","Migration27to28Note");key("BACK",.6);tap_native("Сохранить")
    pref("note","Migration27to28Note")
    # Real previous code27 Design staged width, apply legacy bool.
    close_to_home();widgets_open();exact_preview();select(0);adjust(1,1,3)
    select(0);adjust(1,1);legacy=selected_card(frame("baseline27-news-wide",1),"legacy-wide")
    select(7);pv("wide_news","true","false")
    req("widget_size_news" not in prefs(),"Baseline unexpectedly has typed size")
    close_to_home();shell("am","force-stop",PKG)
    old=read_prefs();dash=read_prefs("unvrsl_dashboard_v1")
    req(dash.get("note")=="Migration27to28Note" and dash.get("clock_style")=="1","Baseline durable values absent")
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
    frame("code27-migration-source-permission");click_node(n);key("BACK",1)
    tap_native("Open signed APK in Android")
    for _ in range(60):
        t=native_tree();n=find_node(t,"Update")
        if n is None:n=find_node(t,"Install")
        if n is not None and any("packageinstaller" in (x.get("package") or "").lower() for x in t.iter("node")):break
        time.sleep(1)
    else:raise RuntimeError("Actual native installer absent")
    req("versionCode=27" in shell("dumpsys","package",PKG),"Upgrade before confirmation")
    frame("code27-migration-native-confirmation");click_node(n)
    for _ in range(90):
        if "versionCode=28" in shell("dumpsys","package",PKG):break
        time.sleep(1)
    req(identity()==old_id,"UID or firstInstallTime changed")
    newhash=hashlib.sha256(APK.read_bytes()).hexdigest()
    req(installed_hash()==newhash,"Installed bytes differ from exact signer artifact")
    req(current_home()==selected,"Selected HOME changed during native update")
    # Before app startup, exact durable user prefs are unchanged.
    new=read_prefs();d2=read_prefs("unvrsl_dashboard_v1")
    durable=("setupPage","setupLater","glass","shelf","zoom","clock","youtube","photo","vpnClient","favorites","order")
    req(all(new.get(k)==old[k] for k in durable if k in old),"Prior launcher durable preference changed")
    req(all(d2.get(k)==dash[k] for k in ("note","note_preview","clock_style","center_clock","center_weather","show_notes","show_news","show_rates","order","wide_news","widget_alignment","widget_glass_style","clock_position","clock_size") if k in dash),"Prior dashboard preference changed")
    shell("am","force-stop","qa.unvrsl.filetransfer");launch();frame("code26-migrated-home",4)
    pref("note","Migration27to28Note");pref("clock_style","1")
    req(current_home()==selected,"Selected HOME changed after launching code28")
    pv("wide_news","true","false");req("widget_size_news" not in prefs(),"Legacy fallback unexpectedly wrote on startup")
    widgets_open();exact_preview();select(0);adjust(1,1,3)
    select(0);wide=selected_card(frame("code28-legacy-news-wide",1),"legacy-wide")
    adjust(1,1);compact=selected_card(frame("code28-legacy-news-compact",1),"legacy-compact")
    req(wide["width"]>compact["width"]*1.14,"Legacy bool fallback not visibly wide")
    select(6);pv("wide_news","true","false");req("widget_size_news" not in prefs(),"Cancel wrote typed size")
    close_to_home()
    data={"package":PKG,"versionCode":28,"signer":CERT,"candidate":newhash,"size":APK.stat().st_size,"baseline27":SHA27,"nativeInstaller":True,"oldIdentity":old_id,"newIdentity":identity(),"homeBefore":selected,"homeAfter":current_home(),"durableLauncherPrefsPreserved":True,"durableDashboardPrefsPreserved":True,"noteAndClockStylePreserved":True,"legacyWidePreserved":True,"legacyFallbackVisibleWide":True,"legacyStartupNoWrite":True,"typedCancelNoWrite":True}
    (OUT/"code28-migration-result.json").write_text(json.dumps(data,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure");(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","v","threadtime"))
        except Exception:pass
        raise
