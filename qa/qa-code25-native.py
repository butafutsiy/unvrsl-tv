#!/usr/bin/env python3
"""Native UI QA of immutable signed code25. Disposable Android emulator only.
No product modification, no user data, no actual VPN tunnel and no publication.
"""
import hashlib,io,json,os,re,subprocess as sp,sys,time,xml.etree.ElementTree as ET
from pathlib import Path
from PIL import Image,ImageChops,ImageStat
APK,FIX,VPN,OUT=map(Path,sys.argv[1:5]);
BASE,TRANSFER=(map(Path,sys.argv[5:7]) if len(sys.argv)==7 else (None,None));OUT.mkdir(exist_ok=True,parents=True)
PKG="com.unvrsl.tv.universal"
ALIAS=PKG+"/com.techgenius.tvoslauncher.MainActivity"
ACT=PKG+"/com.altvos.LauncherActivity"
FIXPKG="qa.unvrsl.catalogfixture"; VPNPKG="qa.unvrsl.vpnfixture"
CERT="6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff"
def run(*a):return sp.check_output(list(map(str,a)),stderr=sp.STDOUT,timeout=240)
def shell(*a):return run("adb","shell",*a).decode().strip()
def req(ok,msg):
    if not ok:raise RuntimeError(msg)
def key(k,wait=.6):shell("input","keyevent",k);time.sleep(wait)
def seq(*ks):
    for k in ks:key(k,.30)
def fg(pkg):
    return any(pkg+"/" in s for s in shell("dumpsys","activity","activities").splitlines() if "mResumedActivity:" in s or "topResumedActivity=" in s)
def wait_fg(pkg):
    for _ in range(35):
        if fg(pkg):return
        time.sleep(.8)
    raise RuntimeError("Not foreground "+pkg)
def launch():
    shell("am","start","-W","-n",ALIAS);wait_fg(PKG)
def current_home():return shell("cmd","package","resolve-activity","--brief","-a","android.intent.action.MAIN","-c","android.intent.category.HOME").splitlines()[-1]
def stable_initial_home():
    for _ in range(45):
        h=current_home()
        if 'sdksetup' not in h.lower() and 'resolveractivity' not in h.lower() and '/' in h:return h
        key("HOME",1.3)
    raise RuntimeError("No stable original HOME")
def frame(name,wait=1.5,size=None):
    time.sleep(wait)
    # Android NativeActivity may draw a black initialization frame while Skia
    # creates its GL surface. Wait boundedly for genuine first content.
    for attempt in range(12):
        try:raw=run("adb","exec-out","screencap","-p")
        except sp.CalledProcessError:
            if attempt>=2:raise
            time.sleep(1)
            continue
        im=Image.open(io.BytesIO(raw)).convert("RGB")
        (OUT/(name+".png")).write_bytes(raw)
        if max(ImageStat.Stat(im).stddev)>10:break
        time.sleep(1.0)
    if size:req(im.size==size,"Wrong actual window size "+str(im.size))
    req(max(ImageStat.Stat(im).stddev)>10,"Canvas black/blank after bounded wait")
    return im
def delta(a,b):
    return sum(ImageStat.Stat(ImageChops.difference(a.resize((320,180)),b.resize((320,180)))).mean)/3
def ocr_img(im,name,lang="rus+eng",psm="11"):
    path=OUT/(name+".ocr.png");im.save(path)
    txt=run("tesseract",path,"stdout","-l",lang,"--psm",psm).decode("utf8","replace")
    (OUT/(name+".ocr.txt")).write_text(txt)
    return txt.casefold().replace("–","-").replace("—","-")
def snap_ocr(name,wait=1.5,size=None):
    im=frame(name,wait,size)
    return ocr_img(im,name)
def seek_text(txt,*tokens):return any(t.casefold() in txt for t in tokens)
def assert_text(txt,*tokens):req(seek_text(txt,*tokens),"Expected one of "+str(tokens)+", OCR: "+txt)
def adb_short(*args,timeout=10):
    return sp.check_output(["adb",*map(str,args)],stderr=sp.STDOUT,timeout=timeout)
def adb_uid(want):
    # AVD adbd restart may return stale 'device' before shell is ready. Poll real UID,
    # and reconnect only the disposable local transport if necessary.
    for attempt in range(16):
        try:
            actual=adb_short("shell","id","-u",timeout=5).decode().strip()
            if actual==want:return
        except (sp.TimeoutExpired,sp.CalledProcessError):pass
        if attempt in (3,7):
            try:adb_short("reconnect",timeout=5)
            except (sp.TimeoutExpired,sp.CalledProcessError):pass
        time.sleep(1.0)
    raise RuntimeError("Disposable AVD adbd did not resume expected UID "+want)
def read_prefs(name="unvrsl_altvos_v040"):
    # Synthetic test profile only; no editing/grants and no user hardware.
    # The disposable userdebug image may supply `su 0` for a single read-only
    # command, avoiding disruptive adbd restarts while the UI runtime is active.
    try:
        if adb_short("shell","su","0","id","-u",timeout=8).strip()==b"0":
            raw=adb_short("exec-out","su","0","cat","/data/user/0/"+PKG+"/shared_prefs/"+name+".xml",timeout=15)
            adb_uid("2000")
            return {x.get("name"):x.text if x.tag=="string" else x.get("value") for x in ET.fromstring(raw)}
    except (sp.TimeoutExpired,sp.CalledProcessError):pass
    try:
        adb_short("root",timeout=20);time.sleep(2);adb_uid("0")
        raw=adb_short("exec-out","cat","/data/user/0/"+PKG+"/shared_prefs/"+name+".xml",timeout=15)
        return {x.get("name"):x.text if x.tag=="string" else x.get("value") for x in ET.fromstring(raw)}
    finally:
        # Restart may already have succeeded despite non-zero adb reply. Poll
        # standard UID first, then reconnect/retry unroot boundedly only if needed.
        try:adb_short("unroot",timeout=20)
        except (sp.TimeoutExpired,sp.CalledProcessError):pass
        try:adb_uid("2000")
        except RuntimeError:
            try:adb_short("reconnect",timeout=10)
            except (sp.TimeoutExpired,sp.CalledProcessError):pass
            try:adb_short("unroot",timeout=20)
            except (sp.TimeoutExpired,sp.CalledProcessError):pass
            adb_uid("2000")
def long_ok(tag):
    # Test instrumentation belongs to the disposable fixture APK, not product.
    # It injects an ordinary real DPAD_CENTER down/up separated by 950ms,
    # matching a held remote key without changing the product's timer.
    out=shell("am","instrument","-w",FIXPKG+"/qa.unvrsl.fixture.HoldInstrumentation")
    req("INSTRUMENTATION_CODE: -1" in out and "held=true" in out,"Disposable held D-pad injection failed")
    wait_fg(PKG)
    im=frame(tag+"-held")
    w,h=im.size
    menu=im.crop((int(w*.34),int(h*.325),int(w*.66),int(h*.675)))
    txt=ocr_img(menu.resize((menu.width*3,menu.height*3)),tag+"-menu",psm="6")
    assert_text(txt,"dock","перемест","скрыть")
    return txt
def to_profile():
    for _ in range(5):key("DPAD_UP",.3)
def cc_open():
    to_profile();key("DPAD_CENTER",1.5)
    tag="cc-"+str(time.monotonic_ns())
    im=frame(tag)
    txt=ocr_img(im,tag)
    # Full-frame OCR on a bright wallpaper can discard all four visible
    # English labels. Verify the actual text in each capsule independently.
    if not seek_text(txt,"wi-fi","vpn","hdmi","bluetooth"):
        w,h=im.size
        for i,(x0,y0,x1,y1) in enumerate(((990,96,1080,121),(1140,96,1224,121),(990,205,1081,233),(1140,205,1224,233))):
            crop=im.crop((int(x0*w/1280),int(y0*h/720),int(x1*w/1280),int(y1*h/720)))
            label=ocr_img(crop.resize((crop.width*4,crop.height*4)),tag+"-capsule-"+str(i),lang="eng",psm="7")
            txt+="\n"+label
    assert_text(txt,"wi-fi","vpn","hdmi","bluetooth")
    return txt
def close_to_home():
    # Known native layouts: settings stack depth <=2 and panel. Back only
    # to the immediately preceding screen, avoiding generic Android logout.
    for _ in range(3):key("BACK",.50)
    if not fg(PKG):launch()
def settings_open():
    cc_open();key("DPAD_CENTER",1.5)
    txt=snap_ocr("settings-root-"+str(time.monotonic_ns()))
    assert_text(txt,"оформление","виджеты","телефон")
def selected_label():
    # Real native focus pill is bright white, confined to the right column.
    # Read its label directly from screenshot, not synthetic model or XML.
    im=Image.open(io.BytesIO(run("adb","exec-out","screencap","-p"))).convert("RGB")
    w,h=im.size
    x0,x1=int(w*.571),int(w*.577)
    good=[]
    for y in range(int(h*.17),int(h*.97)):
        n=sum(1 for x in range(x0,x1,3) if min(im.getpixel((x,y)))>=225)
        if n>max(0,(x1-x0)/3*.25):good.append(y)
    groups=[]
    for y in good:
        if not groups or y>groups[-1][-1]+1:groups.append([y])
        else:groups[-1].append(y)
    req(groups,"No native white focus pill")
    run_y=max(groups,key=len)
    req(len(run_y)>max(8,int(h*.02)),"Native focus pill not detected at empty left padding")
    crop=im.crop((int(w*.58),max(0,run_y[0]-5),int(w*.90),min(h,run_y[-1]+6)))
    # Native selected pill text is dark on white. Exclude rounded edges and
    # separate right-side value to make one-line OCR reliable.
    return ocr_img(crop.resize((crop.width*3,crop.height*3)), "focus-"+str(time.monotonic_ns()),psm="7")
def seek_row(*tokens,limit=20):
    # A slow AVD may render the previous focus row at 500 ms. Scan both
    # directions with a bounded longer settle; still require the real label.
    for direction in ("DPAD_DOWN","DPAD_UP"):
        repeated=0;last=None
        for _ in range(limit):
            lbl=selected_label()
            if all(t.casefold() in lbl for t in tokens):return lbl
            repeated=repeated+1 if lbl==last else 0
            if repeated>=2:break
            last=lbl
            key(direction,.85)
    raise RuntimeError("Settings native focus could not reach "+str(tokens))
def open_network():
    settings_open()
    seq("DPAD_DOWN","DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.2)
    assert_text(snap_ocr("network-"+str(time.monotonic_ns())),"сеть","vpn")
def navigation_audio():
    settings_open();key("DPAD_DOWN",.5);key("DPAD_CENTER",1.3)
    # Exact current root has Appearance first and Home/apps second; verify
    # actual child heading and then select the native sound preference.
    page=snap_ocr("home-apps-settings");assert_text(page,"приложения","навигации")
    seq("DPAD_DOWN","DPAD_DOWN","DPAD_DOWN");frame("navigation-sound-setting")
    key("DPAD_CENTER",.8);req(read_prefs().get("navigationSounds")=="false","Navigation sound off not saved")
    key("DPAD_CENTER",.8);req(read_prefs().get("navigationSounds")=="true","Navigation sound on not saved")
    close_to_home();return True
def distinct_settings():
    cc_open()
    im=frame("cc-distinct-launcher-tv")
    w,h=im.size
    launch_row=im.crop((int(w*.773),int(h*.447),int(w*.956),int(h*.489)))
    tv_row=im.crop((int(w*.776),int(h*.548),int(w*.955),int(h*.589)))
    a=ocr_img(launch_row.resize((launch_row.width*3,launch_row.height*3)),"cc-launcher-row",psm="7")
    b=ocr_img(tv_row.resize((tv_row.width*3,tv_row.height*3)),"cc-tv-row",psm="7")
    assert_text(a,"лаунчера");assert_text(b,"телевизора")
    # Native Control Center starts focused on launcher settings; Down opens TV row.
    key("DPAD_DOWN",.6);key("DPAD_CENTER",2)
    req(fg("com.android.settings") or fg("com.android.tv.settings"),"TV settings is not actual Android system UI")
    frame("android-native-tv-settings");key("BACK",1.3)
    if not fg(PKG):launch()
    close_to_home();settings_open();frame("own-launcher-settings")
    close_to_home()
    return True
def native_vpn_fallback():
    cc_open();seq("DPAD_UP","DPAD_RIGHT","DPAD_UP")
    im=frame("cc-vpn-no-client")
    w,h=im.size
    area=im.crop((int(w*.84),int(h*.10),int(w*.97),int(h*.25)))
    txt=ocr_img(area.resize((area.width*3,area.height*3)),"cc-vpn-caption",psm="6")
    assert_text(txt,"vpn")
    assert_text(txt,"не виден","не обнаружен")
    key("DPAD_CENTER",2)
    req(fg("com.android.settings") or fg("com.android.tv.settings"),"No-client VPN did not open Android settings")
    frame("vpn-native-android-settings")
    key("BACK",1.5)
    if not fg(PKG):launch()
    close_to_home()
def weather_metric(im,tag,center_on=True):
    w,h=im.size
    dy=0 if center_on else .1
    whole=im.crop((int(w*.278),int(h*(.395-dy)),int(w*.494),int(h*(.574-dy))))
    metric=im.crop((int(w*.285),int(h*(.452-dy)),int(w*.486),int(h*(.524-dy))))
    txt=ocr_img(whole.resize((whole.width*3,whole.height*3)),tag+"-weather-card",psm="6")
    mt=ocr_img(metric.resize((metric.width*3,metric.height*3)),tag+"-weather-metric",psm="7")
    assert_text(txt,"погода")
    # Text must physically occupy the central metric line; title/subtitle alone cannot pass.
    bright=sum(1 for r,g,b in metric.getdata() if min(r,g,b)>185)
    req(bright>max(8,int(metric.width*metric.height*.001)), "Weather central value blank at "+tag)
    if re.search(r"[-−]?\d{1,3}",mt):return "visible temperature"
    if seek_text(txt,"нет данных","загрузка","из кэша"):return "visible truthful data status"
    raise RuntimeError("Weather metric unreadable at "+tag+": "+mt)
def catalog_flow():
    home=frame("home-before",(2),(1280,720))
    txt=ocr_img(home,"home-before")
    assert_text(txt,"все приложения","приложения")
    # Returning from actual settings leaves profile focused (verified R5).
    # Down returns to the pinned dock, Left selects first actual app.
    key("DPAD_DOWN",.55)
    for _ in range(6):key("DPAD_LEFT",.25)
    key("DPAD_CENTER",3);wait_fg(FIXPKG)
    frame("catalog-real-app-launched")
    key("BACK",1.5)
    if not fg(PKG):launch()
    for _ in range(6):key("DPAD_LEFT",.25)
    txt=long_ok("catalog-first")
    assert_text(txt,"dock","убрать","перемест","скрыть")
    assert_text(txt,"перемест")
    key("DPAD_CENTER",1.5)
    prefs=read_prefs()
    req(FIXPKG not in prefs.get("favorites","").splitlines(),"Dock unpin not saved")
    after_unpin=frame("home-unpinned")
    w,h=after_unpin.size
    header=after_unpin.crop((0,0,int(w*.47),int(h*.16)))
    title=ocr_img(header.resize((header.width*2,header.height*2)),"after-unpin-header",psm="6")
    # Actual native undocking can auto-open catalog with fixture already selected.
    # Only open via Down if the screenshot header says we are still on Home.
    if "приложения" not in title:key("DPAD_DOWN",1.4)
    txt=snap_ocr("catalog-open")
    assert_text(txt,"приложения","главная")
    txt=long_ok("catalog-pin")
    assert_text(txt,"dock","переместить")
    assert_text(txt,"qa native app","native app","000")
    key("DPAD_CENTER",1.2)
    prefs=read_prefs();req(FIXPKG in prefs.get("favorites","").splitlines(),"Pin not persisted")
    frame("catalog-pin-saved")
    before_order=prefs.get("favorites","").splitlines()
    txt=long_ok("catalog-reorder-menu");assert_text(txt,"перемест")
    key("DPAD_DOWN");key("DPAD_CENTER",.8)
    key("DPAD_LEFT",.6);key("DPAD_CENTER",1.3)
    reordered=read_prefs().get("favorites","").splitlines()
    req(FIXPKG in reordered and reordered!=before_order,"Pinned reorder not saved")
    frame("catalog-reordered")
    txt=long_ok("catalog-hide-menu")
    assert_text(txt,"скрыть")
    seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.3)
    hidden=read_prefs()
    req(("!"+FIXPKG) in hidden.get("order","").splitlines(),"Hidden package not persisted")
    req(FIXPKG not in hidden.get("favorites","").splitlines(),"Hidden package stayed pinned")
    key("BACK",1.2);settings_open();key("DPAD_DOWN",.5);key("DPAD_CENTER",1)
    for _ in range(5):key("DPAD_DOWN",.35)
    key("DPAD_CENTER",1.5);txt=snap_ocr("catalog-hidden")
    assert_text(txt,"скрытые","вернуть","qa")
    key("DPAD_CENTER",1.3)
    restored=read_prefs()
    req(("!"+FIXPKG) not in restored.get("order","").splitlines() and FIXPKG in restored.get("order","").splitlines(),"Hidden app was not restored")
    frame("catalog-restored")
    # Stop/reopen actual app and confirm persisted catalog, not just session state.
    shell("am","force-stop",PKG);launch()
    req(FIXPKG in read_prefs().get("order","").splitlines(),"Restored package disappeared after cold launch")
    frame("home-after-restart")
    return {"real_app_launched":True,"unpin":True,"repin":True,"reorder":True,"hide":True,"restore":True,"cold_restart":True}
def select_vpn_fixture():
    req("Success" in run("adb","install",VPN).decode(),"Disposable VPN fixture install failed")
    shell("am","force-stop",PKG);launch();open_network()
    seek_row("vpn","клиент")
    key("DPAD_CENTER",1.5);txt=snap_ocr("vpn-client-list")
    assert_text(txt,"qa vpn client","vpn client")
    key("DPAD_DOWN");key("DPAD_CENTER",1.2)
    req(read_prefs().get("vpnClient")==VPNPKG,"Chosen VPN client not stored")
    close_to_home();cc_open();seq("DPAD_UP","DPAD_RIGHT","DPAD_UP")
    key("DPAD_CENTER",2);wait_fg(VPNPKG)
    frame("vpn-selected-client-opened")
    # Fixture does not establish a tunnel; no local status toggle.
    key("BACK",1.2)
    if not fg(PKG):launch()
    close_to_home()
    return True
def native_tree():
    shell("uiautomator","dump","/sdcard/code25-ui.xml")
    return ET.fromstring(run("adb","exec-out","cat","/sdcard/code25-ui.xml"))
def find_node(t,label):
    return next((n for n in t.iter("node") if (n.get("text") or "").casefold()==label.casefold() or (n.get("content-desc") or "").casefold()==label.casefold()),None)
def click_node(n):
    l,top,r,b=map(int,re.findall(r"-?\d+",n.get("bounds","")))
    req(r>l and b>top,"Empty UI bounds")
    shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(.8)
def tap_native(label):
    for _ in range(12):
        n=find_node(native_tree(),label)
        if n is not None:click_node(n);return
        time.sleep(.5)
    raise RuntimeError("Missing native button "+label)
def widgets_open():
    settings_open();seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.3)
    assert_text(snap_ocr("widgets-"+str(time.monotonic_ns())),"виджеты","часы")
def centered_weather(im,tag):
    w,h=im.size
    line=im.crop((int(w*.14),int(h*.12),int(w*.86),int(h*.21)))
    txt=ocr_img(line.resize((line.width*2,line.height*2)),tag+"-center-date-weather",psm="7")
    # Date/time line is real rendered text; weather summary must accompany it.
    req(re.search(r"[-−]?\d{1,3}\s*[°º]",txt) or seek_text(txt,"нет данных","загрузка","не доступ","недоступ"),"No visible inline numeric temperature or truthful unavailable status: "+txt)
    clock=im.crop((int(w*.25),int(h*.21),int(w*.75),int(h*.34)))
    tm=ocr_img(clock.resize((clock.width*2,clock.height*2)),tag+"-center-clock",psm="7")
    req(re.search(r"\b\d{2}:\d{2}\b",tm) and "am" not in tm and "pm" not in tm,"Central 24h HH:mm not legible: "+tm)
    widgets=im.crop((int(w*.04),int(h*.392),int(w*.96),int(h*.575)))
    cards=ocr_img(widgets.resize((widgets.width*2,widgets.height*2)),tag+"-cards",psm="6")
    req("погода" not in cards,"Duplicate weather card while inline mode enabled")
    return True
def set_inline_weather(enable):
    widgets_open();seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.0)
    p=read_prefs("unvrsl_dashboard_v1");req(p.get("center_weather")==("true" if enable else "false"),"Inline weather toggle did not persist")
    close_to_home()
def widget_prefs():
    # Open the native widgets page, then actual user note editor.
    widgets_open();seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1)
    assert_text(snap_ocr("widgets-note-settings"),"заметки","заметки","предпросмотр")
    key("DPAD_DOWN");key("DPAD_CENTER",1.2)
    t=native_tree();req(find_node(t,"Сохранить") is not None,"Native note editor missing")
    shell("input","text","Code25NativeNote")
    key("BACK",.6) # dismiss keyboard
    if find_node(native_tree(),"Сохранить") is None:
        raise RuntimeError("Native note dialog closed unexpectedly")
    tap_native("Сохранить")
    req(read_prefs("unvrsl_dashboard_v1").get("note")=="Code25NativeNote","Note not saved")
    close_to_home()
    private=ocr_img(frame("note-private-home"),"note-private-home")
    req("code25nativenote" not in private,"Private note exposed on Home by default")
    shell("am","force-stop",PKG);launch()
    req(read_prefs("unvrsl_dashboard_v1").get("note")=="Code25NativeNote","New widget note lost after restart")
    frame("home-widget-note-private-restart")
    # Explicit preview opt-in and reversal through native widget settings.
    widgets_open();seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.1)
    seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.1)
    req(read_prefs("unvrsl_dashboard_v1").get("note_preview")=="true","Preview opt-in not persisted")
    close_to_home()
    public=ocr_img(frame("note-visible-opt-in",3),"note-visible-opt-in")
    assert_text(public,"code25nativenote","code25native")
    # Return to private default and independently verify center clock toggle.
    widgets_open();seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1)
    seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1)
    req(read_prefs("unvrsl_dashboard_v1").get("note_preview")=="false","Preview opt-out not persisted")
    key("BACK",.8) # widgets root
    for _ in range(8):key("DPAD_UP",.15)
    key("DPAD_CENTER",.8)
    req(read_prefs("unvrsl_dashboard_v1").get("center_clock")=="false","Clock toggle off not persisted")
    close_to_home();clock_off=frame("center-clock-off",2);weather_metric(clock_off,"clock-off",False)
    w,h=clock_off.size
    top=clock_off.crop((int(w*.77),int(h*.035),int(w*.98),int(h*.12)))
    txt=ocr_img(top.resize((top.width*3,top.height*3)),"alternate-top-clock",psm="7")
    req(re.search(r"\d{1,2}:\d{2}",txt),"Alternate top-right native time missing: "+txt)
    pill=clock_off.crop((int(w*.858),int(h*.055),int(w*.94),int(h*.105)))
    white=sum(1 for r,g,b in pill.getdata() if min(r,g,b)>200)/(pill.width*pill.height)
    req(white>.50,"Focused alternate clock has no visible white focus pill")
    def lum(x0,y0,x1,y1):
        c=clock_off.crop((int(w*x0),int(h*y0),int(w*x1),int(h*y1)))
        r,g,b=ImageStat.Stat(c).mean;return .2126*r+.7152*g+.0722*b
    # R6 ES2 log showed framebuffer GL_INVALID_ENUM and invisible card surfaces.
    # Compare actual first-card edge versus immediately adjacent wallpaper.
    edge_delta=abs(lum(.049,.34,.052,.44)-lum(.038,.34,.041,.44))
    bottom_delta=abs(lum(.15,.468,.23,.474)-lum(.15,.479,.23,.485))
    req(max(edge_delta,bottom_delta)>5,"Widget card glass/fallback surface invisible")
    (OUT/"alternate-clock-visual.json").write_text(json.dumps({"focusWhiteFraction":white,"cardEdgeDelta":edge_delta,"cardBottomDelta":bottom_delta}))
    widgets_open();key("DPAD_CENTER",1)
    req(read_prefs("unvrsl_dashboard_v1").get("center_clock")=="true","Clock toggle on not persisted")
    # Reorder widgets from actual native settings; restore original order.
    for _ in range(6):key("DPAD_DOWN",.3)
    key("DPAD_CENTER",.9);assert_text(snap_ocr("widget-order"),"порядок","заметки")
    key("DPAD_RIGHT",.7)
    moved=read_prefs("unvrsl_dashboard_v1").get("order","")
    req(moved.startswith("weather,notes"),"Widget order move right not persisted")
    key("DPAD_DOWN",.5);key("DPAD_LEFT",.7)
    req(read_prefs("unvrsl_dashboard_v1").get("order","").startswith("notes,weather"),"Widget order restoration failed")
    close_to_home();frame("home-widgets-clock-restored",2)
    return True
def identity():
    d=shell("dumpsys","package",PKG)
    return [re.search(r'^\s*userId=(\d+)',d,re.M)[1],re.search(r'^\s*firstInstallTime=(.+)',d,re.M)[1]]
def installed_hash():
    p=shell("pm","path",PKG).splitlines()[0][len("package:"):]
    loc=OUT.parent/"installed-check.apk";run("adb","pull",p,loc)
    try:return hashlib.sha256(loc.read_bytes()).hexdigest()
    finally:loc.unlink()
def native_migrate():
    req(hashlib.sha256(BASE.read_bytes()).hexdigest()=="5704dbebac35c257e4e9afb196e50c60b738635c986ebb5c703eb94c991c2521" and BASE.stat().st_size==111868698,"Wrong exact code24 baseline")
    req("Success" in run("adb","install",BASE).decode(),"Baseline install failed")
    id_before=identity();launch()
    assert_text(snap_ocr("prior24-intro",5,(1280,720)),"настройка","продолж")
    key("BACK",2);frame("prior24-home",4)
    # Real old native Settings -> Appearance -> Glass, actual user preference.
    shell("input","tap","1228","53");time.sleep(1.2)
    key("DPAD_CENTER",1.4)
    t=snap_ocr("prior24-settings")
    assert_text(t,"настройки","оформление")
    seq("DPAD_DOWN","DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.1)
    t=snap_ocr("prior24-appearance")
    assert_text(t,"оформление","стеклян")
    seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.2)
    old=read_prefs()
    req(old.get("glass")=="false","Old native Glass setting not changed")
    key("BACK");key("BACK")
    req(old.get("setupLater")=="true","Prior native setup defer missing")
    # Freeze old application after explicit UI interaction, then read disk again before installation.
    # This avoids its catalogue reacting to the synthetic installer package itself.
    shell("am","force-stop",PKG);old=read_prefs()
    req(old.get("glass")=="false" and old.get("setupLater")=="true","Baseline preferences not durable")
    req("Success" in run("adb","install",TRANSFER).decode(),"Transfer helper install failed")
    shell("am","start","-W","-n","qa.unvrsl.filetransfer/.TransferActivity")
    tap_native("Allow installation source")
    for _ in range(12):
        t=native_tree()
        n=next((x for x in t.iter("node") if x.get("checkable")=="true" and x.get("checked")=="false"),None)
        if n is not None:break
        time.sleep(.5)
    else:raise RuntimeError("Native source permission switch missing")
    req(any("settings" in (x.get("package") or "").lower() for x in t.iter("node")),"Source permission not Android-owned")
    frame("migration-source-permission");click_node(n);key("BACK",1)
    tap_native("Open signed APK in Android")
    for _ in range(60):
        t=native_tree()
        packageinstaller=any("packageinstaller" in (x.get("package") or "").lower() for x in t.iter("node"))
        # ElementTree leaves have false bool; explicit None check required.
        n=find_node(t,"Update")
        if n is None:n=find_node(t,"Install")
        if packageinstaller and n is not None:break
        time.sleep(1)
    else:raise RuntimeError("Native Android PackageInstaller did not open")
    req("versionCode=24" in shell("dumpsys","package",PKG),"Target replaced without installer confirmation")
    frame("migration-native-confirmation");click_node(n)
    for _ in range(90):
        if "versionCode=25" in shell("dumpsys","package",PKG):break
        time.sleep(1)
    req(identity()==id_before,"UID/first install time lost");req(installed_hash()==hashlib.sha256(APK.read_bytes()).hexdigest(),"Installed incorrect candidate")
    frame("migration-installed-25")
    shell("am","force-stop","qa.unvrsl.filetransfer")
    # File-level persistence immediately after native installation, before any new catalogue initialization.
    raw_preserved=read_prefs()
    durable_keys=("setupPage","setupLater","glass","shelf","zoom","clock","youtube","photo","vpnClient")
    changed_raw=[k for k in durable_keys+("order","favorites") if k in old and raw_preserved.get(k)!=old[k]]
    req(not changed_raw,"Prior code24 persisted preference keys changed in native replacement: "+str(changed_raw))
    launch();frame("migration-first-home",5)
    preserved=read_prefs()
    req(preserved.get("setupLater")==old.get("setupLater") and preserved.get("setupPage")==old.get("setupPage"),"Old setup prefs lost")
    changed=[k for k in durable_keys if k in old and preserved.get(k)!=old[k]]
    req(not changed,"Prior code24 durable user preference keys altered: "+str(changed))
    # Code25 first launch explicitly creates favorite membership from the prior order; Android may add/remove fixture or dynamic system activities.
    # Preserve the order and hidden marker for every preexisting package that remains in the catalogue.
    old_order=(old.get("order") or "").splitlines()
    new_order=(preserved.get("order") or "").splitlines()
    old_common=[x for x in old_order if x.lstrip("!") in {y.lstrip("!") for y in new_order}]
    new_common=[x for x in new_order if x.lstrip("!") in {y.lstrip("!") for y in old_order}]
    req(old_common==new_common,"Prior relative catalogue order or hidden markers changed on code25 startup")
    new_favorites=(preserved.get("favorites") or "").splitlines()
    req(new_favorites==[x for x in new_order if not x.startswith("!")][:6],"First-launch pinned membership does not reflect retained order")
    req(preserved.get("glass")=="false","Prior glass setting lost")
    # Restore native glass via new Settings for screenshot visual continuity;
    # recorded previous preference remained intact through app replacement.
    close_to_home();settings_open();key("DPAD_CENTER",1)
    key("DPAD_DOWN");key("DPAD_CENTER",1)
    req(read_prefs().get("glass")=="true","New native Glass setting did not restore")
    close_to_home()
    frame("migration-home-after",3)
    return {"old_uid":id_before,"current_uid":identity(),"old_setup_preferences_preserved":True,"old_glass_setting_preserved":True,"native_installer":True}
def main():
    req(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    digest=hashlib.sha256(APK.read_bytes()).hexdigest()
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong permanent signer")
    bad=run(bt/"aapt","dump","badging",APK).decode();req("package: name='"+PKG+"' versionCode='25'" in bad,"Wrong candidate package/code")
    (OUT/"candidate-badging.txt").write_text(bad+"\n"+sig)
    req("Success" in run("adb","install",FIX).decode(),"Fixture install failed")
    old_home=stable_initial_home()
    migration=None
    if BASE is not None:
        migration=native_migrate()
    else:
        req("Success" in run("adb","install",APK).decode(),"Exact candidate install failed")
        launch()
        t=snap_ocr("intro",5,(1280,720));assert_text(t,"настройка","продолж")
        key("BACK",2)
    home=frame("home-initial",5,(1280,720));wait_fg(PKG)
    assert_text(ocr_img(home,"home-initial"),"все приложения","приложения")
    inline_720=centered_weather(home,"720-inline")
    set_inline_weather(False)
    separate=frame("home-720-separate-weather",4,(1280,720));weather_720=weather_metric(separate,"720-separate")
    catalog=catalog_flow()
    note_saved=widget_prefs()
    system_settings=distinct_settings()
    sound_setting=navigation_audio()
    native_vpn_fallback()
    req(select_vpn_fixture(),"VPN fixture failed")
    shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
    home1080=frame("home-1080-separate-weather",4,(1920,1080));weather_1080=weather_metric(home1080,"1080-separate")
    set_inline_weather(True)
    home_inline=frame("home-1080-inline-weather",4,(1920,1080));inline_1080=centered_weather(home_inline,"1080-inline")
    cc_open();frame("cc-1080",2,(1920,1080))
    key("DPAD_CENTER");frame("settings-1080",2,(1920,1080))
    req(current_home()==old_home,"App changed HOME during QA")
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace");(OUT/"logcat.txt").write_text(logs)
    req("altvOS could not start:" not in logs,"Native start failure")
    req(not re.search(r'(?s)FATAL EXCEPTION:.{0,600}Process: '+re.escape(PKG),logs),"Launcher native Java exception")
    renderer=[x.strip() for x in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in x or "OpenGL ES" in x]
    result={"renderer_report":renderer,"actual_es2_reported":any("OpenGL ES 2." in x for x in renderer),"versionCode":25,"package":PKG,"signer":CERT,"candidate":digest,"size":APK.stat().st_size,"native_720_1080":True,"weather_720":weather_720,"weather_1080":weather_1080,"inline_720":inline_720,"inline_1080":inline_1080,"catalog":catalog,"migration":migration,"new_widget_note_persisted":note_saved,"widget_preview_and_clock_order":True,"distinct_native_tv_settings":system_settings,"navigation_sound_toggle":sound_setting,"physical_audio_verified":False,"vpn_no_client_android":True,"vpn_explicit_installed_client":True,"vpn_fixture_establishes_tunnel":False,"home_preserved":True}
    (OUT/"native-code25-result.json").write_text(json.dumps(result,indent=2));print(json.dumps(result))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure",size=None);(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
