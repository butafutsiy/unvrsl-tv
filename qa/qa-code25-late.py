#!/usr/bin/env python3
"""Independent exact R8 late-flow and migration-only proof on actual disposable Android.
No product modifications, no hardware user data, no synthetic success fields.
"""
import hashlib,json,os,re,runpy,sys,time
from pathlib import Path
from PIL import ImageStat
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-native.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
# runpy's module functions retain their own globals; all are genuine native ADB UI helpers.
def identity_proof():
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    bad=run(bt/"aapt","dump","badging",APK).decode()
    req("package: name='"+PKG+"' versionCode='25'" in bad,"Wrong exact package/version")
    (OUT/"candidate-badging.txt").write_text(bad+"\n"+sig)
    return {"package":PKG,"versionCode":25,"signer":CERT,"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),"size":APK.stat().st_size}
def alternate_clock_proof():
    set_inline_weather(False)
    widgets_open()
    # Actual widgets first row is center clock; change via ordinary D-pad confirm.
    key("DPAD_CENTER",.9)
    req(read_prefs("unvrsl_dashboard_v1").get("center_clock")=="false","Center clock off not persisted")
    close_to_home();to_profile()
    im=frame("late-alternate-top-right",3,(1280,720));w,h=im.size
    weather_metric(im,"late-clock-off",False)
    top=im.crop((int(w*.858),int(h*.05),int(w*.94),int(h*.108)))
    txt=ocr_img(top.resize((top.width*4,top.height*4)),"late-alternate-clock",lang="eng",psm="7")
    req(re.search(r"\d{1,2}:\d{2}",txt),"Alternate actual top-right clock unreadable: "+txt)
    white=sum(1 for r,g,b in top.getdata() if min(r,g,b)>200)/(top.width*top.height)
    req(white>.50,"Alternate profile focused pill not visible")
    def lum(x0,y0,x1,y1):
        c=im.crop((int(w*x0),int(h*y0),int(w*x1),int(h*y1)))
        r,g,b=ImageStat.Stat(c).mean;return .2126*r+.7152*g+.0722*b
    edge=abs(lum(.049,.34,.052,.44)-lum(.038,.34,.041,.44))
    bottom=abs(lum(.15,.468,.23,.474)-lum(.15,.479,.23,.485))
    req(max(edge,bottom)>5,"Actual fallback widget surface invisible")
    widgets_open();key("DPAD_CENTER",.8)
    req(read_prefs("unvrsl_dashboard_v1").get("center_clock")=="true","Center clock restore not persisted")
    close_to_home()
    return {"alternate_clock":True,"focusWhiteFraction":white,"cardEdgeDelta":edge,"cardBottomDelta":bottom,"centerClockRestored":True}
def vpn_proof():
    # The real screenshot is retained and independently inspected. Do not equate
    # a mixed Latin/Cyrillic OCR misclassification VPN/УРМ with a product failure.
    cc_open();seq("DPAD_UP","DPAD_RIGHT","DPAD_UP")
    im=frame("late-vpn-no-client")
    w,h=im.size
    status=im.crop((int(w*.89),int(h*.169),int(w*.966),int(h*.204)))
    t=ocr_img(status.resize((status.width*4,status.height*4)),"late-vpn-status",lang="rus",psm="7")
    assert_text(t,"не виден","не обнаружен")
    key("DPAD_CENTER",2)
    req(fg("com.android.settings") or fg("com.android.tv.settings"),"No-client VPN did not open true Android settings")
    (OUT/"late-vpn-android-settings.png").write_bytes(run("adb","exec-out","screencap","-p"))
    tree=native_tree()
    req(any((x.get("text") or "").casefold()=="vpn" for x in tree.iter("node")),"Real Android VPN page header absent")
    key("BACK",1.3)
    if not fg(PKG):launch()
    close_to_home()
    req("Success" in run("adb","install",VPN).decode(),"Declared VPN fixture install failed")
    shell("am","force-stop",PKG);launch();open_network()
    seek_row("клиен")
    key("DPAD_CENTER",1.2);frame("late-vpn-actual-client-list")
    # Android fallback is first row; only test VPN service fixture adds second.
    key("DPAD_DOWN",.5);key("DPAD_CENTER",1.1)
    req(read_prefs().get("vpnClient")==VPNPKG,"Actual declared VPN client did not persist")
    close_to_home();cc_open();seq("DPAD_UP","DPAD_RIGHT","DPAD_UP")
    key("DPAD_CENTER",2);wait_fg(VPNPKG)
    (OUT/"late-vpn-client-foreground.png").write_bytes(run("adb","exec-out","screencap","-p"))
    key("BACK",1.2)
    if not fg(PKG):launch()
    close_to_home()
    return {"vpn_no_client_android":True,"vpn_explicit_installed_client":True,"vpn_fixture_establishes_tunnel":False}
def late_main():
    req(shell('getprop','ro.kernel.qemu')=='1',"Only a disposable Android emulator")
    result=identity_proof()
    old_home=stable_initial_home()
    if BASE is not None:
        req("Success" in run("adb","install",FIX).decode(),"Fixture install failed")
        result["migration"]=native_migrate()
        req(current_home()==old_home,"External HOME changed during migration")
        result["home_preserved"]=True
        (OUT/"migration-only-result.json").write_text(json.dumps(result,indent=2));print(json.dumps(result));return
    req("Success" in run("adb","install",APK).decode(),"Exact candidate install failed")
    launch();t=snap_ocr("late-intro",5,(1280,720));assert_text(t,"настройка","продолж")
    key("BACK",2)
    im=frame("late-home-720",5,(1280,720));centered_weather(im,"late720")
    result.update(alternate_clock_proof())
    is_es2=os.environ.get("GRAPHICS")=="es2-request"
    if not is_es2:
        result["distinct_native_tv_settings"]=distinct_settings()
        result["navigation_sound_toggle"]=navigation_audio()
        result["physical_audio_verified"]=False
        result.update(vpn_proof())
    (OUT/("es2-visible-checkpoint.json" if is_es2 else "late-vpn-checkpoint.json")).write_text(json.dumps(result,indent=2))
    shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
    im=frame("late-1080-separate-weather",4,(1920,1080));result["weather_1080"]=weather_metric(im,"late1080")
    set_inline_weather(True)
    im=frame("late-1080-inline-weather",4,(1920,1080));result["inline_1080"]=centered_weather(im,"late1080-inline")
    cc_open();frame("late-cc-1080",2,(1920,1080))
    key("DPAD_CENTER");frame("late-settings-1080",2,(1920,1080))
    req(current_home()==old_home,"External HOME changed")
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace")
    (OUT/"logcat.txt").write_text(logs)
    req("altvOS could not start:" not in logs,"Native start failure")
    req(not re.search(r'(?s)FATAL EXCEPTION:.{0,600}Process: '+re.escape(PKG),logs),"Launcher native Java exception")
    renderer=[x.strip() for x in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in x or "OpenGL ES" in x]
    result.update(renderer_report=renderer,actual_es2_reported=any("OpenGL ES 2." in x for x in renderer),native_720_1080=True,home_preserved=True)
    (OUT/("es2-fallback-result.json" if is_es2 else "late-flow-result.json")).write_text(json.dumps(result,indent=2));print(json.dumps(result))
if __name__=="__main__":
    try:late_main()
    except Exception:
        try:frame("failure");(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
