#!/usr/bin/env python3
"""Actual native R9 glass/clock-style smoke and exact previous-version migration.
Unchanged catalog, VPN and note/phone logic has independent exact R8 evidence.
No product edits, no user hardware, no synthetic success fields.
"""
import json,re,runpy
from pathlib import Path
from PIL import ImageStat
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-late.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
def style_ink(im):
    w,h=im.size
    crop=im.crop((int(w*.30),int(h*.21),int(w*.70),int(h*.34)))
    bright=sum(1 for r,g,b in crop.getdata() if min(r,g,b)>200)
    req(bright>max(100,int(crop.width*crop.height*.009)),"Actual centered clock digits absent")
    return bright/(crop.width*crop.height)
def clock_styles():
    baseline=frame("clock-classic-initial",2,(1280,720))
    classic0=style_ink(baseline)
    styles={}
    for expected,name in [(1,"thin"),(2,"bold"),(0,"classic-restored")]:
        widgets_open()
        key("DPAD_DOWN",.5) # actual new Style clock row
        frame("clock-style-settings-"+name)
        key("DPAD_CENTER",1)
        p=read_prefs("unvrsl_dashboard_v1")
        req(p.get("clock_style")==str(expected),"Actual clock style preference not persisted: "+name)
        close_to_home()
        im=frame("clock-style-"+name,2,(1280,720))
        styles[name]=style_ink(im)
    req(styles["bold"]>styles["thin"]*1.12,"Actual thin and bold clock styles visually indistinguishable")
    req(styles["classic-restored"]>styles["thin"]*1.02 and styles["bold"]>styles["classic-restored"]*1.02,
        "Actual classic/thin/bold clock shape hierarchy not visible")
    return {"clockStylesPersistedAndRestored":True,"clockStyleInk":styles,"initialClassicInk":classic0}
def r9_main():
    req(shell('getprop','ro.kernel.qemu')=='1',"Only disposable Android")
    result=identity_proof()
    old_home=stable_initial_home()
    if BASE is not None:
        # Explicit preferred HOME is synthetic disposable-emulator baseline only.
        # This is not a user takeover and does not bypass Android APK confirmation.
        shell("cmd","package","set-home-activity",old_home)
        req(current_home()==old_home,"Could not establish existing preferred external HOME")
        req("Success" in run("adb","install",FIX).decode(),"Fixture install failed")
        result["migration"]=native_migrate()
        result["home_before"]=old_home;result["home_after"]=current_home()
        result["home_preserved"]=result["home_after"]==old_home
        (OUT/"r9-migration-result.json").write_text(json.dumps(result,indent=2));print(json.dumps(result))
        req(result["home_preserved"],"Explicit external HOME changed during native in-place upgrade");return
    req("Success" in run("adb","install",APK).decode(),"Exact candidate install failed")
    launch();t=snap_ocr("r9-intro",5,(1280,720));assert_text(t,"настройка","продолж")
    key("BACK",2)
    im=frame("r9-home-720",5,(1280,720));centered_weather(im,"r9-720")
    result.update(clock_styles())
    # Cold launch selects actual first dock tile; Up enters the native widget row.
    shell("am","force-stop",PKG);launch();frame("r9-dark-widget-unfocused")
    key("DPAD_UP",.8)
    widget=frame("r9-dark-widget-focused",1)
    w,h=widget.size;region=widget.crop((int(w*.16),int(h*.395),int(w*.38),int(h*.574)))
    # Actual focused card must have substantial bright fill; no hidden selection.
    fraction=sum(1 for r,g,b in region.getdata() if min(r,g,b)>200)/(region.width*region.height)
    req(fraction>.30,"Actual widget focus not visibly highlighted")
    result["nativeWidgetFocusWhiteFraction"]=fraction
    key("DPAD_DOWN",.6)
    result.update(alternate_clock_proof())
    shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
    im=frame("r9-1080-separate-weather",4,(1920,1080));result["weather_1080"]=weather_metric(im,"r9-1080")
    set_inline_weather(True)
    im=frame("r9-1080-inline-weather",4,(1920,1080));result["inline_1080"]=centered_weather(im,"r9-1080-inline")
    cc_open();frame("r9-cc-1080",2,(1920,1080))
    key("DPAD_CENTER");frame("r9-settings-1080",2,(1920,1080))
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace")
    (OUT/"logcat.txt").write_text(logs)
    req("altvOS could not start:" not in logs,"Native start failure")
    req(not re.search(r'(?s)FATAL EXCEPTION:.{0,600}Process: '+re.escape(PKG),logs),"Launcher native Java exception")
    renderer=[x.strip() for x in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in x or "OpenGL ES" in x]
    result.update(renderer_report=renderer,actual_es2_reported=any("OpenGL ES 2." in x for x in renderer),native_720_1080=True)
    result["home_before"]=old_home;result["home_after"]=current_home()
    result["home_not_auto_selected"]=not result["home_after"].startswith(PKG+"/")
    (OUT/"r9-smoke-result.json").write_text(json.dumps(result,indent=2));print(json.dumps(result))
    req(result["home_not_auto_selected"],"Fresh launcher unexpectedly resolved as HOME without selection")
if __name__=="__main__":
    try:r9_main()
    except Exception:
        try:frame("failure");(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
