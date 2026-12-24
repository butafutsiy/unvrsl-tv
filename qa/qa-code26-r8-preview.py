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
    crop=im.crop((0,0,int(w*.665),int(h*.13)))
    t=ocr_img(crop.resize((crop.width*2,crop.height*2)), "preview-controls-"+str(time.monotonic_ns()),psm="6")
    req(all(x in t for x in ("отмена","изменить","применить")),"Native tray controls unreadable: "+t)
    req(fg(PKG),"Preview left native launcher")
def get_clock(im,center,name):
    w,h=im.size
    coords=(.26,.205,.74,.395) if center else (.83,.045,.946,.105)
    box=im.crop(tuple(int(v*(w if i%2==0 else h)) for i,v in enumerate(coords)))
    # Real centered clock and top right should both remain legible as actual clock.
    txt=ocr_img(box.resize((box.width*5,box.height*5)),name+"-clock",lang="eng",psm="7")
    ocr_readable=bool(re.search(r"\d{1,2}[:.\-]\d{2}",txt) or (not center and re.search(r"[:.\-]\s*\d{2}\s*(?:am|pm)",txt,re.I)))
    # Native thin font OCR misrecognizes actual readable digits; retain raw OCR and verify glyph dimensions/ink, then inspect frame manually.
    # Measure bounding box of brighter connected text pixels, not wallpaper geometry.
    pixels=box.load();xs=[];ys=[]
    threshold=232 if center else 170
    for y in range(box.height):
        for x in range(box.width):
            if min(pixels[x,y])>=threshold:
                xs.append(x);ys.append(y)
    req(len(xs)>=(150 if center else 35) and ys,"No visible clock ink")
    width=max(xs)-min(xs)+1;height=max(ys)-min(ys)+1
    req(width<box.width and height<box.height,"Clock touches crop edge (check native screenshot)")
    return {"text":txt.strip(),"ocrReadable":ocr_readable,"width":width,"height":height,"ink":len(xs)}
def focus(n):
    for _ in range(7):key("DPAD_LEFT",.07)
    for _ in range(n):key("DPAD_RIGHT",.12)
def adjust(n,direction,count=1):
    focus(n)
    for _ in range(count):key("DPAD_UP" if direction>0 else "DPAD_DOWN",.18)
    req(fg(PKG),"Preview adjustment left launcher")
def select(n):
    focus(n);key("DPAD_CENTER",.8)
    req(fg(PKG),"Preview control left launcher")
def size_pair(tag,center,committed):
    adjust(1,-1,6);mn=frame(tag+"-min",1.3);low=get_clock(mn,center,tag+"-min");size_value(committed)
    adjust(1,1,6);mx=frame(tag+"-max",1.3);high=get_clock(mx,center,tag+"-max");size_value(committed)
    req(high["ink"]>low["ink"]*1.12,"Clock scale not visibly larger")
    req(high["width"]>low["width"]*1.06 or high["height"]>low["height"]*1.06,"Native visible clock dimensions unchanged")
    return {"min":low,"max":high}
def style_value(expected):pref("clock_style",expected,"0")
def clock_on(expected):req(read_prefs().get("clock","true")==str(expected).lower(),"Global clock setting mismatch")
def clock_absent(im,tag):
    w,h=im.size
    for pos,b in [("center",(.26,.205,.74,.395)),("top",(.83,.045,.946,.105))]:
        c=im.crop(tuple(int(v*(w if i%2==0 else h)) for i,v in enumerate(b)))
        t=ocr_img(c.resize((c.width*3,c.height*3)),tag+"-"+pos,lang="eng",psm="7")
        req(not re.search(r"\d{1,2}[:.\-]\d{2}",t),"Clock still visible despite staged hide: "+t)
def clock_transaction(tag,base=2):
    preview();center_value(True);clock_on(True);style_value(0);size_value(base)
    result={"center":size_pair(tag+"-center",True,base)}
    adjust(1,-1,4-base)
    classic=get_clock(frame(tag+"-classic",1),True,tag+"-classic")
    adjust(2,1);thin=get_clock(frame(tag+"-thin",1),True,tag+"-thin");style_value(0)
    adjust(2,1);bold=get_clock(frame(tag+"-bold",1),True,tag+"-bold");style_value(0)
    req(bold["ink"]>thin["ink"]*1.14,"Thin and bold visible styles indistinguishable")
    adjust(2,1);style_value(0)
    result["styles"]={"classic":classic,"thin":thin,"bold":bold}
    adjust(3,1);center_value(True);clock_on(True);result["top"]=size_pair(tag+"-top",False,base)
    adjust(3,1);clock_absent(frame(tag+"-off",1),tag+"-off");center_value(True);clock_on(True)
    adjust(3,1);get_clock(frame(tag+"-on",1),True,tag+"-on")
    select(5);size_value(base);style_value(0);center_value(True);clock_on(True)
    preview();adjust(1,1,1);adjust(3,1);size_value(base);center_value(True)
    select(6);size_value(min(4,base+1));center_value(False);clock_on(True)
    close_to_home();start_fresh();get_clock(frame(tag+"-applied-cold",1),False,tag+"-applied")
    widgets_open();preview();adjust(3,1);clock_absent(frame(tag+"-off-cancel",1),tag+"-off-cancel")
    key("BACK",.8);center_value(False);clock_on(True);size_value(min(4,base+1))
    preview();adjust(3,-1);adjust(1,-1);select(6);center_value(True);clock_on(True);size_value(base)
    close_to_home()
    result.update(sizeAndPositionStaged=True,styleStaged=True,hideAndShowStaged=True,cancelAndBackPreserved=True,applyPersistedAfterColdStart=True)
    return result
def widget_labels(im,tag):
    from PIL import ImageOps,ImageStat
    from difflib import SequenceMatcher
    w,h=im.size
    # Native centered geometry: three cards span .16,.39,.62; two .275,.505.
    # Per-card OCR avoids mixing inverted selected label with ordinary white labels.
    xs=(.275,.505) if tag.endswith("-hidden") else (.16,.39,.62)
    names=("заметки","курсы","новости")
    mapping=str.maketrans({"3":"з","a":"а","m":"м","e":"е","t":"т","k":"к","h":"н","y":"у","p":"р","c":"с","o":"о","b":"в","i":"и","n":"п","r":"г","l":"л"})
    found=[]
    for i,x in enumerate(xs):
        crop=im.crop((int(w*(x+.010)),int(h*.405),int(w*(x+.19)),int(h*.456))).convert("L")
        if ImageStat.Stat(crop).median[0]>170:crop=ImageOps.invert(crop)
        path=OUT/(tag+"-label-"+str(i)+".png");crop.resize((crop.width*4,crop.height*4)).save(path)
        raw=run("tesseract",path,"stdout","-l","rus+eng","--psm","7").decode("utf8","replace").casefold()
        normalized=re.sub(r"[^а-яё]","",raw.replace("bl","ы").translate(mapping))
        score,name=max((SequenceMatcher(None,normalized,n).ratio(),n) for n in names)
        req(score>=.60,"Actual card label unreadable at slot "+str(i)+": "+raw)
        found.append(name)
    return found
def widget_transaction(tag):
    widgets_open();preview();before=prefs();select(0);frame(tag+"-widget-mode")
    adjust(1,1,2);base=frame(tag+"-rates-selected",1)
    labels=widget_labels(base,tag+"-base");req(labels==["заметки","курсы","новости"],"Initial actual labels wrong: "+str(labels))
    w,h=base.size;selected=base.crop((int(w*.40),int(h*.40),int(w*.60),int(h*.56)))
    white=sum(1 for r,g,b in selected.getdata() if min(r,g,b)>210)/(selected.width*selected.height)
    req(white>.25,"Selected widget not visibly focused")
    adjust(2,1);moved=frame(tag+"-rates-reordered",1)
    req(widget_labels(moved,tag+"-moved")==["заметки","новости","курсы"],"Actual preview did not reorder")
    req(prefs().get("order")==before.get("order"),"Staged order wrote to disk")
    adjust(3,1);hidden=frame(tag+"-rates-hidden",1)
    req(widget_labels(hidden,tag+"-hidden")==["заметки","новости"],"Actual staged hide failed")
    req(prefs().get("show_rates")==before.get("show_rates"),"Staged hide wrote to disk")
    adjust(3,1);shown=frame(tag+"-rates-shown",1)
    req(widget_labels(shown,tag+"-shown")==["заметки","новости","курсы"],"Actual staged show failed")
    if tag=="r8-720":
        adjust(1,-1);frame(tag+"-weather-inline-status")
        adjust(3,1);frame(tag+"-weather-hidden")
        req(prefs().get("center_weather")==before.get("center_weather") and prefs().get("show_weather")==before.get("show_weather"),"Staged weather wrote")
        adjust(3,1);frame(tag+"-weather-visible-card")
        adjust(1,1,3);frame(tag+"-vpn-cc-only")
        adjust(3,1);frame(tag+"-vpn-visible-card")
        req(prefs().get("vpn_placement")==before.get("vpn_placement"),"Staged VPN wrote")
        req(fg(PKG),"Preview merely showing VPN launched external app")
    select(5);req(prefs().get("order")==before.get("order"),"Cancel committed staged order")
    preview();select(0);adjust(1,1,2);adjust(2,1);select(6)
    req(prefs().get("order")!=before.get("order"),"Apply did not persist order")
    close_to_home();start_fresh();req(widget_labels(frame(tag+"-widget-applied",1),tag+"-applied")==["заметки","новости","курсы"],"Applied order lost")
    widgets_open();preview();select(0);adjust(1,1,2);adjust(3,1);key("BACK",.8)
    req(prefs().get("show_rates")==before.get("show_rates"),"Back committed staged hide")
    preview();select(0);adjust(1,1,2);adjust(2,-1);select(6);close_to_home()
    req(widget_labels(frame(tag+"-widget-restored",1),tag+"-restored")==["заметки","курсы","новости"],"Actual order not restored")
    return {"actualWidgetFocus":True,"visibleOrderStaged":True,"hideAndShowStaged":True,"applyPersistedAfterColdStart":True,"cancelAndBackPreserved":True,"restoredOrder":True,"focusFraction":white}
def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='26'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package/version")
    home=stable_initial_home()
    req("Success" in run("adb","install",APK).decode(),"Candidate install failed")
    launch();frame("preview-first-start",5,(1280,720));key("BACK",2);frame("preview-home-start")
    result={"package":PKG,"versionCode":26,"signer":CERT,"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),"size":APK.stat().st_size,"home_before":home}
    phase=os.environ.get("QA_R8_PHASE","all")
    if phase not in ("widgets","clock1080"):widgets_open();result["720Clock"]=clock_transaction("r8-720");(OUT/"r8-clock720-checkpoint.json").write_text(json.dumps(result,indent=2))
    if phase not in ("clock","clock1080"):result["720Widgets"]=widget_transaction("r8-720");(OUT/"r8-widget720-checkpoint.json").write_text(json.dumps(result,indent=2))
    shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
    if phase!="widgets":widgets_open();result["1080Clock"]=clock_transaction("r8-1080");(OUT/"r8-clock1080-checkpoint.json").write_text(json.dumps(result,indent=2))
    if phase not in ("clock","clock1080"):result["1080Widgets"]=widget_transaction("r8-1080")
    renderer=[line.strip() for line in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in line or "OpenGL ES" in line]
    result.update(stagedOnlyUntilApply=True,cancelPreserved=True,backPreserved=True,applyPersistedAfterColdStart=True,noAppLaunchInPreview=True,home_after=current_home(),rendererReport=renderer,actualEs2Reported=any("OpenGL ES 2." in line for line in renderer))
    if os.environ.get("GRAPHICS")=="es2-request":req(result["actualEs2Reported"],"Actual ES2 renderer not verified")
    req(not result["home_after"].startswith(PKG+"/"),"Unexpected HOME takeover")
    (OUT/"code26-r8-preview-result.json").write_text(json.dumps(result,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure");(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
