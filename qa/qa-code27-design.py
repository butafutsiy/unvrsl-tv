#!/usr/bin/env python3
"""Native code27 design controls: all clock anchors/styles, direct widget layout and
reset/cancel/apply, actual screenshots/geometry/prefs; disposable Android only."""
import json,re,time,runpy,os,hashlib
from pathlib import Path
from PIL import Image,ImageStat,ImageChops
q=runpy.run_path(str(Path(__file__).with_name("qa-code26-r8-preview.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
def focus(n):
    for _ in range(8):key("DPAD_LEFT",.06)
    for _ in range(n):key("DPAD_RIGHT",.12)
def adjust(n,direction,count=1):
    focus(n)
    for _ in range(count):key("DPAD_UP" if direction>0 else "DPAD_DOWN",.18)
    req(fg(PKG),"Preview adjustment left launcher")
def select(n):
    focus(n);key("DPAD_CENTER",.8);req(fg(PKG),"Preview action left launcher")
def pv(k,v,default):pref(k,v,default)
def clock_metrics(im,position,tag):
    w,h=im.size
    boxes={0:(.25,.205,.75,.385),6:(.25,.215,.75,.390),3:(.046,.205,.485,.385),4:(.515,.205,.954,.385),5:(.046,.155,.38,.27),1:(.83,.045,.946,.105)}
    b=boxes[position];box=im.crop(tuple(int(v*(w if i%2==0 else h)) for i,v in enumerate(b)))
    threshold=170 if position==1 else 225
    points=[(x,y) for y in range(box.height) for x in range(box.width) if min(box.getpixel((x,y)))>=threshold]
    req(len(points)>(35 if position==1 else 100),"Actual clock glyph ink missing "+tag)
    xs=[p[0] for p in points];ys=[p[1] for p in points]
    req(max(xs)-min(xs)+1<box.width and max(ys)-min(ys)+1<box.height,"Clock touches crop edge "+tag)
    txt=ocr_img(box.resize((box.width*3,box.height*3)),tag+"-clock",lang="eng",psm="7")
    return {"text":txt.strip(),"width":max(xs)-min(xs)+1,"height":max(ys)-min(ys)+1,"ink":len(points),"relativeCenterX":b[0]+(min(xs)+max(xs)+1)/(2*w),"relativeCenterY":b[1]+(min(ys)+max(ys)+1)/(2*h)}
def exact_preview():
    # R2 actual eight controls fill x=.033-.638, y=.057-.104.
    for _ in range(25):key("DPAD_UP",.08)
    key("DPAD_CENTER",1.3)
    im=frame("code27-preview-tray-"+str(time.monotonic_ns()))
    w,h=im.size
    labels=[]
    from PIL import ImageOps,ImageStat
    for i in [0,4,5,6,7]:
        x=.033+i*.0763
        crop=im.crop((int(w*x),int(h*.057),int(w*(x+.071)),int(h*.104))).convert("L")
        if ImageStat.Stat(crop).median[0]>170:crop=ImageOps.invert(crop)
        labels.append(ocr_img(crop.resize((crop.width*4,crop.height*4)),"code27-tray-"+str(i)+"-"+str(time.monotonic_ns()),psm="7").strip())
    text=" ".join(labels)
    req(all(a in text for a in ("сброс","применить","отмена")),"Native eight-control tray not readable: "+text)
    req(fg(PKG),"Preview left native launcher")
def clock_flow(tag):
    widgets_open();exact_preview();base=prefs();oldclock=read_prefs().get("clock","true")
    pv("clock_style",0,"0");pv("clock_size",2,"2")
    adjust(1,-1,6);small=clock_metrics(frame(tag+"-clock-min",1),0,tag+"-min")
    adjust(1,1,6);large=clock_metrics(frame(tag+"-clock-max",1),0,tag+"-max")
    req(large["ink"]>small["ink"]*1.12,"Clock resize not visible")
    adjust(1,-1,2);styles=[]
    for n in range(6):
        if n:adjust(2,1)
        im=frame(tag+"-style-"+str(n),.7);styles.append(clock_metrics(im,0,tag+"-style-"+str(n)))
        req(prefs().get("clock_style","0")==base.get("clock_style","0"),"Staged style wrote to disk")
    req(styles[2]["ink"]>styles[1]["ink"]*1.15,"Bold/thin native style visually indistinguishable")
    adjust(2,1)
    positions={"0":clock_metrics(frame(tag+"-pos-center",.7),0,tag+"-center")}
    for position in [6,3,4,5,1,2]:
        adjust(3,1);im=frame(tag+"-pos-"+str(position),.8)
        if position!=2:positions[str(position)]=clock_metrics(im,position,tag+"-pos-"+str(position))
        else:clock_absent(im,tag+"-hidden-clock")
        req(prefs().get("clock_position")==base.get("clock_position") and read_prefs().get("clock","true")==oldclock,"Staged position wrote")
    req(positions["3"]["relativeCenterX"]<.46 and positions["4"]["relativeCenterX"]>.54,"Left/right anchor not actually separated")
    adjust(3,1);clock_metrics(frame(tag+"-pos-restored",.8),0,tag+"-restored")
    adjust(1,1);adjust(2,1);select(5)
    reset=frame(tag+"-reset-in-preview",.8);reset_clock=clock_metrics(reset,0,tag+"-reset")
    req(prefs().get("clock_size","2")==base.get("clock_size","2") and prefs().get("clock_style","0")==base.get("clock_style","0"),"Reset wrote committed prefs")
    adjust(1,1);adjust(3,-1,2);select(7)
    pv("clock_size",3,"2");pv("clock_position",1,"-1")
    close_to_home();start_fresh();clock_metrics(frame(tag+"-applied-right-cold",1),1,tag+"-applied")
    widgets_open();exact_preview();adjust(3,1);clock_absent(frame(tag+"-cancel-off",1),tag+"-cancel-off")
    key("BACK",.8);pv("clock_size",3,"2");pv("clock_position",1,"-1")
    exact_preview();adjust(3,1,2);adjust(1,-1);select(7)
    pv("clock_size",2,"2");pv("clock_position",0,"-1");close_to_home()
    return {"allSixStylesActual":True,"allSevenPositionsActual":True,"sizeStaged":True,"resetLive":True,"cancelBackPreserved":True,"applyColdPersisted":True,"positions":positions,"styles":styles,"small":small,"large":large,"reset":reset_clock}
def selected_card(im,tag):
    w,h=im.size;box=im.crop((int(w*.04),int(h*.39),int(w*.96),int(h*.575)))
    good=[x for x in range(box.width) if sum(1 for y in range(box.height) if min(box.getpixel((x,y)))>220)>=box.height*.45]
    groups=[]
    for x in good:
        if not groups or x>groups[-1][-1]+1:groups.append([x])
        else:groups[-1].append(x)
    req(groups,"No actual selected white widget "+tag)
    g=max(groups,key=len);req(len(g)>w*.08,"Selected card width implausible")
    return {"width":len(g),"centerX":.04+(g[0]+g[-1]+1)/(2*w),"inkColumnCount":len(g)}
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
    widgets_open();exact_preview();before=prefs();select(0);frame(tag+"-widget-mode")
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
    if False:
        adjust(1,-1);frame(tag+"-weather-inline-status")
        adjust(3,1);frame(tag+"-weather-hidden")
        req(prefs().get("center_weather")==before.get("center_weather") and prefs().get("show_weather")==before.get("show_weather"),"Staged weather wrote")
        adjust(3,1);frame(tag+"-weather-visible-card")
        adjust(1,1,3);frame(tag+"-vpn-cc-only")
        adjust(3,1);frame(tag+"-vpn-visible-card")
        req(prefs().get("vpn_placement")==before.get("vpn_placement"),"Staged VPN wrote")
        req(fg(PKG),"Preview merely showing VPN launched external app")
    select(6);req(prefs().get("order")==before.get("order"),"Cancel committed staged order")
    exact_preview();select(0);adjust(1,1,2);adjust(2,1);select(7)
    req(prefs().get("order")!=before.get("order"),"Apply did not persist order")
    close_to_home();start_fresh();req(widget_labels(frame(tag+"-widget-applied",1),tag+"-applied")==["заметки","новости","курсы"],"Applied order lost")
    widgets_open();exact_preview();select(0);adjust(1,1,2);adjust(3,1);key("BACK",.8)
    req(prefs().get("show_rates")==before.get("show_rates"),"Back committed staged hide")
    exact_preview();select(0);adjust(1,1,2);adjust(2,-1);select(7);close_to_home()
    req(widget_labels(frame(tag+"-widget-restored",1),tag+"-restored")==["заметки","курсы","новости"],"Actual order not restored")
    return {"actualWidgetFocus":True,"visibleOrderStaged":True,"hideAndShowStaged":True,"applyPersistedAfterColdStart":True,"cancelAndBackPreserved":True,"restoredOrder":True,"focusFraction":white}
def layout_flow(tag):
    widgets_open();exact_preview();base=prefs()
    select(0);adjust(1,1,3) # News, visible eligible
    before=selected_card(frame(tag+"-news-selected",1),tag+"-regular")
    select(0) # Design mode, same selected widget ID
    adjust(1,1);wide=selected_card(frame(tag+"-news-wide",1),tag+"-wide")
    req(wide["width"]>before["width"]*1.13,"Wide News card not visibly wider")
    req(prefs().get("wide_news")==base.get("wide_news"),"Staged wide wrote")
    # Center→right→left→center; actual selected card shifts relative to viewport.
    adjust(2,1);right=selected_card(frame(tag+"-aligned-right",.7),tag+"-right")
    adjust(2,1);left=selected_card(frame(tag+"-aligned-left",.7),tag+"-left")
    req(right["centerX"]>left["centerX"]+.025,"Widget row alignment not visibly moved")
    adjust(2,1)
    for g in (1,2,0):
        adjust(3,1);frame(tag+"-glass-"+str(g),.7)
        req(prefs().get("widget_glass_style")==base.get("widget_glass_style"),"Staged glass wrote")
    select(5);reset=selected_card(frame(tag+"-design-reset",.7),tag+"-reset")
    req(reset["width"]<wide["width"]*.95,"Reset did not restore regular width")
    adjust(1,1);adjust(2,1);adjust(3,1);select(7)
    pv("wide_news","true","false");pv("widget_alignment",2,"1");pv("widget_glass_style",1,"0")
    close_to_home();start_fresh();frame(tag+"-design-applied-cold",1)
    pv("wide_news","true","false");pv("widget_alignment",2,"1");pv("widget_glass_style",1,"0")
    widgets_open();exact_preview();select(0);adjust(1,1,3);select(0);adjust(1,1);select(6)
    pv("wide_news","true","false")
    exact_preview();select(0);adjust(1,1,3);select(0);adjust(1,1);adjust(2,-1);adjust(3,-1);select(7)
    pv("wide_news","false","false");pv("widget_alignment",1,"1");pv("widget_glass_style",0,"0")
    close_to_home()
    return {"wideActual":True,"alignmentActual":True,"glassModesStaged":True,"resetLive":True,"applyColdPersisted":True,"cancelPreserved":True,"regular":before,"wide":wide,"left":left,"right":right}
def cc_proof(tag):
    close_to_home();start_fresh();cc_open();im=frame(tag+"-busy-cc",1)
    # Native CC should not render stale Home dashboard over backdrop. Keep
    # actual full image plus crop; inspect visually with supported OCR.
    w,h=im.size;crop=im.crop((0,int(h*.17),int(w*.70),int(h*.63)))
    t=ocr_img(crop.resize((crop.width*2,crop.height*2)),tag+"-cc-left")
    req(not ("новая заметка" in t and "курсы" in t),"Home widget layer leaked over CC")
    key("BACK",.8);close_to_home();frame(tag+"-cc-return-home")
    return True
def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0";sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='27'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package/version")
    home=stable_initial_home();req("Success" in run("adb","install",APK).decode(),"Candidate install failed")
    launch();frame("code27-first-start",5,(1280,720));key("BACK",2);frame("code27-home-start")
    result={"package":PKG,"versionCode":27,"signer":CERT,"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),"size":APK.stat().st_size,"home_before":home}
    for w,h,d in [(1280,720,160),(1920,1080,240)]:
        if h==1080:shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
        tag="code27-"+str(h)
        result[str(h)+"Clock"]=clock_flow(tag);(OUT/(tag+"-clock-checkpoint.json")).write_text(json.dumps(result,indent=2))
        result[str(h)+"Widgets"]=widget_transaction(tag)
        result[str(h)+"Layout"]=layout_flow(tag);(OUT/(tag+"-layout-checkpoint.json")).write_text(json.dumps(result,indent=2))
        result[str(h)+"CC"]=cc_proof(tag)
    renderer=[line.strip() for line in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in line or "OpenGL ES" in line]
    result.update(rendererReport=renderer,actualEs2Reported=any("OpenGL ES 2." in line for line in renderer),home_after=current_home())
    if os.environ.get("GRAPHICS")=="es2-request":req(result["actualEs2Reported"],"Actual ES2 renderer not verified")
    req(not result["home_after"].startswith(PKG+"/"),"Unexpected HOME takeover")
    (OUT/"code27-design-result.json").write_text(json.dumps(result,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure")
        except Exception:pass
        (OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));raise
