#!/usr/bin/env python3
"""Actual native staged preview transaction and clock geometry. AVD only."""
import runpy,re,json,time
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code26-optional.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
def prefs():
    return read_prefs("unvrsl_dashboard_v1")
def size_value(expected):
    pref("clock_size",expected,"2")
def center_value(expected):
    pref("center_clock",str(expected).lower(),"true")
def preview():
    # Parent page already open; actual current setting focus moves up to first row.
    for _ in range(25):key("DPAD_UP",.08)
    key("DPAD_CENTER",1.3)
    im=frame("preview-entry-"+str(time.monotonic_ns()))
    w,h=im.size
    crop=im.crop((0,0,int(w*.53),int(h*.13)))
    t=ocr_img(crop.resize((crop.width*2,crop.height*2)), "preview-controls-"+str(time.monotonic_ns()),psm="6")
    assert_text(t,"предпросмотр","применить")
    req(fg(PKG),"Preview left native launcher")
def get_clock(im,center,name):
    w,h=im.size
    coords=(.26,.205,.74,.395) if center else (.83,.045,.946,.105)
    box=im.crop(tuple(int(v*(w if i%2==0 else h)) for i,v in enumerate(coords)))
    # Real centered clock and top right should both remain legible as actual clock.
    txt=ocr_img(box.resize((box.width*5,box.height*5)),name+"-clock",lang="eng",psm="7")
    req(re.search(r"\d{1,2}:\d{2}",txt),"Unreadable actual native clock: "+txt)
    # Measure bounding box of brighter connected text pixels, not wallpaper geometry.
    pixels=box.load();xs=[];ys=[]
    threshold=232 if center else 170
    for y in range(box.height):
        for x in range(box.width):
            if min(pixels[x,y])>=threshold:
                xs.append(x);ys.append(y)
    req(xs and ys,"No visible clock ink")
    width=max(xs)-min(xs)+1;height=max(ys)-min(ys)+1
    req(width<box.width and height<box.height,"Clock touches crop edge (check native screenshot)")
    return {"text":txt.strip(),"width":width,"height":height,"ink":len(xs)}
def control(n):
    for _ in range(4):key("DPAD_LEFT",.12)
    for _ in range(n):key("DPAD_RIGHT",.18)
    key("DPAD_CENTER",1)
    req(fg(PKG),"Preview control unexpectedly opened another package")
def extremes(tag,center,committed,cancel=True):
    preview()
    for _ in range(6):key("DPAD_DOWN",.18)
    mn=frame(tag+"-min",1.5)
    low=get_clock(mn,center,tag+"-min");size_value(committed)
    for _ in range(6):key("DPAD_UP",.18)
    mx=frame(tag+"-max",1.5);high=get_clock(mx,center,tag+"-max");size_value(committed)
    req(high["ink"]>low["ink"]*1.12,"Clock scale not visibly larger")
    req(high["width"]>low["width"]*1.06 or high["height"]>low["height"]*1.06,"Native visible clock dimensions unchanged")
    if cancel:
        control(2);size_value(committed)
    return {"min":low,"max":high}
def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='26'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package/version")
    home=stable_initial_home()
    req("Success" in run("adb","install",APK).decode(),"Candidate install failed")
    launch();frame("preview-first-start",5,(1280,720));key("BACK",2);frame("preview-home-start")
    widgets_open();center_value(True);size_value(2)
    result={"package":PKG,"versionCode":26,"signer":CERT,"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),"size":APK.stat().st_size,"home_before":home}
    result["center720"]=extremes("center720",True,2)
    # Enter actual home preview, stage max size and return to same settings page.
    preview();seq("DPAD_UP","DPAD_UP","DPAD_RIGHT");key("DPAD_CENTER",1.2)
    size_value(2);center_value(True);frame("preview-edit-same-page")
    seek_row("часы по центру");key("DPAD_CENTER",.8);center_value(True)
    # Reopen staged preview; top-right clock while committed central clock is still enabled.
    result["top720"]=extremes("top720",False,2,False)
    control(3);size_value(4);center_value(False)
    close_to_home();start_fresh();frame("preview-applied-cold-top720",2)
    size_value(4);center_value(False)
    # Explicit Back from preview cancels and restores specific old committed value.
    widgets_open();preview();seq("DPAD_DOWN","DPAD_DOWN");key("BACK",1)
    size_value(4);center_value(False)
    close_to_home();shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
    widgets_open();result["top1080"]=extremes("top1080",False,4)
    # Stage central via Edit, inspect 1080p min/max, apply central and restore classic size.
    preview();control(1);seek_row("часы по центру");key("DPAD_CENTER",.8);center_value(False)
    result["center1080"]=extremes("center1080",True,4,False)
    seq("DPAD_DOWN","DPAD_DOWN");size_value(4);center_value(False)
    control(3);size_value(2);center_value(True)
    close_to_home();start_fresh();frame("preview-central-restored-1080",2,(1920,1080))
    renderer=[line.strip() for line in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in line or "OpenGL ES" in line]
    result.update(stagedOnlyUntilApply=True,cancelPreserved=True,backPreserved=True,applyPersistedAfterColdStart=True,noAppLaunchInPreview=True,home_after=current_home(),rendererReport=renderer,actualEs2Reported=any("OpenGL ES 2." in line for line in renderer))
    if os.environ.get("GRAPHICS")=="es2-request":req(result["actualEs2Reported"],"Actual ES2 renderer not verified")
    req(not result["home_after"].startswith(PKG+"/"),"Unexpected HOME takeover")
    (OUT/"code26-preview-result.json").write_text(json.dumps(result,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure");(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
