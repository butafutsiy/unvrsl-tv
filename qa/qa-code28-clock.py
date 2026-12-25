#!/usr/bin/env python3
"""Actual native clock-only fullscreen and 9 styles; separate from widget sizing.
Disposable AVD, exact signed APK. Native pixels, prefs, foreground and key routes."""
import runpy,re,json,time,os,hashlib
from pathlib import Path
from PIL import Image,ImageChops,ImageStat
q=runpy.run_path(str(Path(__file__).with_name("qa-code27-design.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
_r3_preview=exact_preview
ctl=1
def exact_preview():
    global ctl
    _r3_preview();ctl=1
def focus(n):
    global ctl
    for _ in range(abs(n-ctl)):key("DPAD_RIGHT" if n>ctl else "DPAD_LEFT",.12)
    ctl=n
def adjust(n,direction,count=1):
    focus(n)
    for _ in range(count):key("DPAD_UP" if direction>0 else "DPAD_DOWN",.18)
    req(fg(PKG),"Preview left native launcher")
def select(n):
    focus(n);key("DPAD_CENTER",.75);req(fg(PKG),"Preview left native launcher")
def fullscreen_metrics(im,tag,preview):
    w,h=im.size
    # Exclude upper preview/date band and edge wallpaper; central HH:mm should
    # have a substantially wider, complete ink component than ordinary clock.
    crop=im.crop((int(w*.04),int(h*.31),int(w*.96),int(h*.84)))
    p=[(x,y) for y in range(crop.height) for x in range(crop.width) if min(crop.getpixel((x,y)))>=224]
    req(len(p)>w*h*.006,"Fullscreen text absent "+tag)
    xs=[x for x,y in p];ys=[y for x,y in p]
    width=max(xs)-min(xs)+1;height=max(ys)-min(ys)+1
    req(width>w*.38 and height>h*.17,"Fullscreen clock not proportionally large "+tag)
    req(min(xs)>2 and max(xs)<crop.width-3 and min(ys)>1 and max(ys)<crop.height-2,"Fullscreen clock clip "+tag)
    # No app banners/dock in bottom zone; actual initial Home contains colorful icons.
    dock=im.crop((int(w*.05),int(h*.84),int(w*.95),int(h*.96))).resize((180,48))
    colorful=sum(1 for r,g,b in dock.getdata() if max(r,g,b)-min(r,g,b)>40 and max(r,g,b)>110)
    req(colorful<dock.width*dock.height*.035,"Fullscreen Dock leaked "+tag)
    txt=ocr_img(crop.resize((max(30,crop.width//2),max(30,crop.height//2))),tag+"-clock",lang="eng",psm="7")
    return {"width":width,"height":height,"ink":len(p),"relativeWidth":width/w,"relativeHeight":height/h,"ocrDiagnostic":txt.strip(),"dockColorFraction":colorful/(dock.width*dock.height)}
def home_pixels(im):
    w,h=im.size
    c=im.crop((int(w*.04),int(h*.72),int(w*.96),int(h*.92))).resize((180,48))
    return sum(1 for r,g,b in c.getdata() if max(r,g,b)-min(r,g,b)>40 and max(r,g,b)>110)/(c.width*c.height)
def assert_dismiss(tag,k):
    shell("am","force-stop",PKG);launch();time.sleep(5)
    fullscreen_metrics(frame(tag+"-cold-full-"+k),tag+"-cold-"+k,False)
    before=prefs();key(k,.8)
    im=frame(tag+"-dismiss-"+k,.8)
    req(fg(PKG) and home_pixels(im)>.10,"First "+k+" did not reveal actual Home without launching")
    req(prefs().get("clock_position")==before.get("clock_position")=="7","Temporary dismissal changed persisted flag")
    time.sleep(6);req(home_pixels(frame(tag+"-dismiss-stable-tick-"+k,.6))>.10,"Dashboard tick reentered dismissed fullscreen")
    key("DPAD_RIGHT",.4);frame(tag+"-next-focus-"+k)
    req(fg(PKG),"Following direction incorrectly launched activity")
def full_clock_flow(tag):
    widgets_open();exact_preview();base=prefs()
    req(base.get("clock_position","0") in ("-1","0"),"Baseline not ordinary centered clock")
    adjust(3,1,6)
    normal=fullscreen_metrics(frame(tag+"-full-default",1),tag+"-full-default",True)
    req(prefs().get("clock_position")==base.get("clock_position"),"Staged fullscreen wrote preference")
    adjust(1,-1,6);small=fullscreen_metrics(frame(tag+"-full-min",1),tag+"-full-min",True)
    adjust(1,1,6);large=fullscreen_metrics(frame(tag+"-full-max",1),tag+"-full-max",True)
    req(large["ink"]>small["ink"]*1.08,"Fullscreen size ineffective")
    adjust(1,-1,2)
    styles=[]
    for n in range(9):
        if n:adjust(2,1)
        styles.append(fullscreen_metrics(frame(tag+"-full-style-"+str(n),.7),tag+"-style-"+str(n),True))
        req(prefs().get("clock_style","0")==base.get("clock_style","0"),"Staged clock style wrote")
    req(len(set(x["ink"] for x in styles[6:]))>=2,"New styles visually identical")
    # Widget/Design edit remains a full normal preview even with staged fullscreen.
    select(0);im=frame(tag+"-full-widget-fallback",.8)
    req(home_pixels(im)>.10,"Clock-only prevents live widget editing")
    select(0);im=frame(tag+"-full-design-fallback",.8)
    req(home_pixels(im)>.10,"Clock-only prevents live design editing")
    select(0);fullscreen_metrics(frame(tag+"-full-clock-return"),tag+"-full-clock-return",True)
    select(6);req(prefs().get("clock_position")==base.get("clock_position"),"Cancel committed fullscreen")
    exact_preview();adjust(3,1,6);adjust(2,1,8);select(7)
    pv("clock_position",7,"-1");pv("clock_style",8,"0")
    close_to_home()
    for k in ("DPAD_CENTER","DPAD_UP","BACK"):assert_dismiss(tag,k)
    shell("am","force-stop",PKG);launch();time.sleep(5)
    fullscreen_metrics(frame(tag+"-held-ok-full"),tag+"-held-ok-full",False)
    held=shell("am","instrument","-w",FIXPKG+"/qa.unvrsl.fixture.HoldInstrumentation")
    req("held=true" in held,"Physical-style held OK injection failed")
    req(fg(PKG) and home_pixels(frame(tag+"-held-ok-dismiss",.8))>.10,"Held confirmation dispatched or did not dismiss")
    pv("clock_position",7,"-1")
    time.sleep(6);req(home_pixels(frame(tag+"-held-ok-stable-tick"))>.10,"Held dismissal reentered")
    # Actual native settings remains reachable after temporary dismissal.
    widgets_open();exact_preview();adjust(3,1,2);adjust(2,1);select(7)
    pv("clock_position",0,"-1");pv("clock_style",0,"0");close_to_home()
    return {"fullscreenActual":True,"allNineStylesActual":True,"fullscreenSizeStaged":True,"widgetDesignFallback":True,"cancelPreserved":True,"applyColdPersisted":True,"noAccidentalLaunch":True,"dismissalDoesNotWriteFlag":True,"heldOkNoDispatch":True,"dismissalStableAcrossTick":True,"styles":styles,"small":small,"large":large,"baseFullscreen":normal}
def date_ink(im):
    w,h=im.size;c=im.crop((int(w*.04),int(h*.12),int(w*.96),int(h*.19)))
    count=sum(1 for r,g,b in c.getdata() if min(r,g,b)>185)
    return count
def date_flow(tag):
    close_to_home();start_fresh();before_frame=frame(tag+"-date-before",1)
    widgets_open();before=prefs()
    seek_row("дата рядом с часами",limit=25);frame(tag+"-date-setting")
    key("DPAD_CENTER",.8);pv("show_clock_date","false","true")
    close_to_home();start_fresh();hidden=frame(tag+"-date-hidden")
    widgets_open();seek_row("дата рядом с часами",limit=25);key("DPAD_CENTER",.8)
    pv("show_clock_date","true","true");close_to_home();start_fresh();restored=frame(tag+"-date-restored")
    req(prefs().get("center_weather")==before.get("center_weather"),"Date setting changed weather")
    req(date_ink(hidden)<date_ink(before_frame)*.80 and date_ink(restored)>date_ink(hidden)*1.15,"Actual native date visibility not changed")
    return {"dateTogglePersisted":True,"dateActuallyChanged":True,"weatherIndependent":True,"beforeInk":date_ink(before_frame),"hiddenInk":date_ink(hidden),"restoredInk":date_ink(restored)}
def main28():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    req(hashlib.sha256(APK.read_bytes()).hexdigest()==os.environ["QA_APK_SHA"],"Wrong exact APK")
    req(APK.stat().st_size==int(os.environ["QA_APK_SIZE"]),"Wrong APK size")
    req("Signer #1 certificate SHA-256 digest: "+CERT in run(bt/"apksigner","verify","--print-certs",APK).decode(),"Wrong signer")
    req("package: name='"+PKG+"' versionCode='28'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong identity")
    home=stable_initial_home();req("Success" in run("adb","install",FIX).decode(),"Fixture install failed");req("Success" in run("adb","install",APK).decode(),"Candidate install failed")
    launch();frame("code28-first-start",5,(1280,720));key("BACK",2);frame("code28-home-start")
    result={"package":PKG,"versionCode":28,"signer":CERT,"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),"size":APK.stat().st_size,"home_before":home}
    for w,h,d in [(1280,720,160),(1920,1080,240)]:
        if h==1080:shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
        tag="code28-"+str(h)
        result[str(h)+"Fullscreen"]=full_clock_flow(tag)
        result[str(h)+"Date"]=date_flow(tag)
        (OUT/(tag+"-clock-checkpoint.json")).write_text(json.dumps(result,indent=2))
    renderer=[line.strip() for line in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in line or "OpenGL ES" in line]
    result.update(rendererReport=renderer,actualEs2Reported=any("OpenGL ES 2." in line for line in renderer),home_after=current_home())
    if os.environ.get("GRAPHICS")=="es2-request":req(result["actualEs2Reported"],"Actual ES2 renderer not verified")
    req(not result["home_after"].startswith(PKG+"/"),"Unexpected HOME takeover")
    (OUT/"code28-clock-result.json").write_text(json.dumps(result,indent=2))
if __name__=="__main__":
    try:main28()
    except Exception:
        try:frame("failure")
        except Exception:pass
        raise
