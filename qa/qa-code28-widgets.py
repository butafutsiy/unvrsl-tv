#!/usr/bin/env python3
"""All seven native dashboard card size controls, proportional actual geometry.
Disposable signed emulator, real D-pad; no real media content or tunnel."""
import runpy,re,json,time,os,hashlib
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code27-design.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
IDS=["notes","weather","rates","news","vpn","spotify","media"]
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
def label_at(im,i,tag):
    from PIL import ImageOps,ImageStat
    w,h=im.size;x=.033+i*.0763
    c=im.crop((int(w*x),int(h*.057),int(w*(x+.071)),int(h*.104))).convert("L")
    if ImageStat.Stat(c).median[0]>170:c=ImageOps.invert(c)
    return ocr_img(c.resize((c.width*4,c.height*4)),tag,psm="7").strip()
def selected_measure(tag):
    im=frame(tag,.65)
    v=selected_card(im,tag)
    w,h=im.size
    req(v["centerX"]-v["width"]/(2*w)>.025 and v["centerX"]+v["width"]/(2*w)<.975,"Actual card clips safe viewport")
    v["size"]=[w,h]
    return v
def size_flow(tag):
    widgets_open();exact_preview();base=prefs();select(0)
    data={}
    for i,id in enumerate(IDS):
        if i:adjust(1,1)
        # Weather is inline initially. Toggle hide then separate card.
        if id=="weather":
            adjust(3,1,2)
        elif id in ("vpn","spotify","media"):
            adjust(3,1)
        # With default notes/rates/news, weather card adds fourth. Hide it
        # after its test so every optional card occupies visible fourth slot.
        regular=selected_measure(tag+"-"+id+"-normal")
        select(0)
        adjust(1,1);wide=selected_measure(tag+"-"+id+"-wide")
        adjust(1,1);compact=selected_measure(tag+"-"+id+"-compact")
        req(wide["width"]>regular["width"]*1.10 and compact["width"]<regular["width"]*.93,"Native "+id+" wide/compact geometry not distinct")
        req(prefs().get("widget_size_"+id)==base.get("widget_size_"+id),"Staged size wrote durable storage")
        # Save intermediate actual evidence before resetting this type.
        data[id]={"normal":regular,"wide":wide,"compact":compact,"distinctNativeWidths":True,"stagedNoWrite":True}
        (OUT/(tag+"-widget-width-checkpoint.json")).write_text(json.dumps(data,indent=2))
        # Confirm normal→wide→compact→normal wraps, then stage wide again for
        # the final Apply, while hiding optional cards to keep max four.
        adjust(1,1);normal2=selected_measure(tag+"-"+id+"-normal-again")
        req(abs(normal2["width"]-regular["width"])<regular["width"]*.12,"Native size cycle did not wrap")
        adjust(1,1)
        select(0);select(0) # design→clock→widgets
        if id in ("weather","vpn","spotify","media"):adjust(3,1)
    select(7)
    for id in IDS:pv("widget_size_"+id,1,"0")
    close_to_home();start_fresh();frame(tag+"-all-wide-applied-cold",1)
    for id in IDS:pv("widget_size_"+id,1,"0")
    # Repeat actual staged compact on Notes then cancel.
    widgets_open();exact_preview();select(0);select(0);adjust(1,1);select(6)
    pv("widget_size_notes",1,"0")
    # Restore native size choices using one staged sequence; selective per-type
    # without changing unrelated preferences. Weather separate placement stays
    # off for this synthetic profile only.
    exact_preview();select(0)
    for i,id in enumerate(IDS):
        if i:adjust(1,1)
        if id in ("weather","vpn","spotify","media"):adjust(3,1)
        select(0);adjust(1,1,2);select(0);select(0)
        if id in ("weather","vpn","spotify","media"):adjust(3,1)
    select(7)
    for id in IDS:pv("widget_size_"+id,0,"0")
    close_to_home();start_fresh();frame(tag+"-sizes-restored",1)
    return {"allSevenSizesActual":True,"stagedNoWrites":True,"allSevenTypedPersistedCold":True,"cancelPreserved":True,"restoredAllNormal":True,"sizes":data}
def main28widgets():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    req(hashlib.sha256(APK.read_bytes()).hexdigest()==os.environ["QA_APK_SHA"],"Wrong exact APK")
    req(APK.stat().st_size==int(os.environ["QA_APK_SIZE"]),"Wrong APK size")
    req("Signer #1 certificate SHA-256 digest: "+CERT in run(bt/"apksigner","verify","--print-certs",APK).decode(),"Wrong signer")
    req("package: name='"+PKG+"' versionCode='28'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong identity")
    home=stable_initial_home();req("Success" in run("adb","install",APK).decode(),"Candidate install failed")
    launch();frame("code28-widget-first-start",5,(1280,720));key("BACK",2);frame("code28-widget-home-start")
    result={"package":PKG,"versionCode":28,"signer":CERT,"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),"size":APK.stat().st_size,"home_before":home}
    # Independent emulator job/resolution avoids carrying modified weather state
    # or exhausting CI budget, while testing every type on both renderer variants.
    h=int(os.environ.get("QA_HEIGHT","720"))
    if h==1080:shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
    result[str(h)+"Widgets"]=size_flow("code28-"+str(h))
    renderer=[line.strip() for line in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in line or "OpenGL ES" in line]
    result.update(rendererReport=renderer,actualEs2Reported=any("OpenGL ES 2." in line for line in renderer),home_after=current_home())
    if os.environ.get("GRAPHICS")=="es2-request":req(result["actualEs2Reported"],"Actual ES2 renderer not verified")
    req(not result["home_after"].startswith(PKG+"/"),"Unexpected HOME takeover")
    (OUT/"code28-widgets-result.json").write_text(json.dumps(result,indent=2))
if __name__=="__main__":
    try:main28widgets()
    except Exception:
        try:frame("failure")
        except Exception:pass
        raise
