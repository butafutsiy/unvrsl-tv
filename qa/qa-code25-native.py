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
        raw=run("adb","exec-out","screencap","-p")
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
def read_prefs(name="unvrsl_altvos_v040"):
    # Synthetic test profile only on disposable Google APIs emulator.
    # No editing / granting permissions, no user hardware.
    run("adb","root");time.sleep(1);run("adb","wait-for-device")
    try:
        req(shell("id","-u")=="0","Disposable fixture root unavailable")
        raw=run("adb","exec-out","cat","/data/user/0/"+PKG+"/shared_prefs/"+name+".xml")
        return {x.get("name"):x.text if x.tag=="string" else x.get("value") for x in ET.fromstring(raw)}
    finally:
        run("adb","unroot");time.sleep(1);run("adb","wait-for-device")
        req(shell("id","-u")!="0","ADB root not restored to standard test shell")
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
    txt=snap_ocr("cc-"+str(time.monotonic_ns()))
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
    x0,x1=int(w*.60),int(w*.94)
    good=[]
    for y in range(int(h*.17),int(h*.97)):
        n=sum(1 for x in range(x0,x1,3) if min(im.getpixel((x,y)))>=225)
        if n>(x1-x0)/3*.58:good.append(y)
    groups=[]
    for y in good:
        if not groups or y>groups[-1][-1]+1:groups.append([y])
        else:groups[-1].append(y)
    req(groups,"No native white focus pill")
    run_y=max(groups,key=len)
    crop=im.crop((int(w*.56),max(0,run_y[0]-5),int(w*.99),min(h,run_y[-1]+8)))
    return ocr_img(crop.resize((crop.width*2,crop.height*2)), "focus-"+str(time.monotonic_ns()),psm="6")
def seek_row(*tokens,limit=20):
    for _ in range(limit):
        lbl=selected_label()
        if all(t.casefold() in lbl for t in tokens):return lbl
        key("DPAD_DOWN",.5)
    raise RuntimeError("Settings native focus could not reach "+str(tokens))
def open_network():
    settings_open()
    seq("DPAD_DOWN","DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.2)
    assert_text(snap_ocr("network-"+str(time.monotonic_ns())),"сеть","vpn")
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
def weather_metric(im,tag):
    w,h=im.size
    whole=im.crop((int(w*.278),int(h*.395),int(w*.494),int(h*.574)))
    metric=im.crop((int(w*.285),int(h*.452),int(w*.486),int(h*.524)))
    txt=ocr_img(whole.resize((whole.width*3,whole.height*3)),tag+"-weather-card",psm="6")
    mt=ocr_img(metric.resize((metric.width*3,metric.height*3)),tag+"-weather-metric",psm="7")
    assert_text(txt,"погода")
    # Text must physically occupy the central metric line; title/subtitle alone cannot pass.
    bright=sum(1 for r,g,b in metric.getdata() if min(r,g,b)>185)
    req(bright>max(8,int(metric.width*metric.height*.001)), "Weather central value blank at "+tag)
    if re.search(r"[-−]?\\d{1,3}",mt):return "visible temperature"
    if seek_text(txt,"нет данных","загрузка","из кэша"):return "visible truthful data status"
    raise RuntimeError("Weather metric unreadable at "+tag+": "+mt)
def catalog_flow():
    home=frame("home-before",(2),(1280,720))
    txt=ocr_img(home,"home-before")
    assert_text(txt,"все приложения","приложения")
    # First visible test app sorted first, then pinned by default.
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
    frame("home-unpinned")
    key("DPAD_DOWN",1.4)
    txt=snap_ocr("catalog-open")
    assert_text(txt,"приложения","главная")
    # open_library focuses first unpinned package, which is exactly our fixture.
    txt=long_ok("catalog-pin")
    assert_text(txt,"dock","переместить")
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
    seek_row("скрытые","приложения")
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
def widget_prefs():
    # Open the native widgets page, then actual user note editor.
    settings_open();seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.2)
    assert_text(snap_ocr("widgets-settings"),"виджеты","заметки","часы")
    key("DPAD_DOWN");key("DPAD_CENTER",1)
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
    settings_open();seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.3)
    key("DPAD_DOWN");key("DPAD_CENTER",1.1)
    seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1.1)
    req(read_prefs("unvrsl_dashboard_v1").get("note_preview")=="true","Preview opt-in not persisted")
    close_to_home()
    public=ocr_img(frame("note-visible-opt-in",3),"note-visible-opt-in")
    assert_text(public,"code25nativenote","code25native")
    # Return to private default and independently verify center clock toggle.
    settings_open();seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1)
    key("DPAD_DOWN");key("DPAD_CENTER",1)
    seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1)
    req(read_prefs("unvrsl_dashboard_v1").get("note_preview")=="false","Preview opt-out not persisted")
    key("BACK",.8) # widgets root
    for _ in range(8):key("DPAD_UP",.15)
    key("DPAD_CENTER",.8)
    req(read_prefs("unvrsl_dashboard_v1").get("center_clock")=="false","Clock toggle off not persisted")
    close_to_home();frame("center-clock-off",2)
    settings_open();seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",1)
    key("DPAD_CENTER",1)
    req(read_prefs("unvrsl_dashboard_v1").get("center_clock")=="true","Clock toggle on not persisted")
    # Reorder widgets from actual native settings; restore original order.
    for _ in range(5):key("DPAD_DOWN",.2)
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
    weather_720=weather_metric(home,"720")
    catalog=catalog_flow()
    note_saved=widget_prefs()
    native_vpn_fallback()
    req(select_vpn_fixture(),"VPN fixture failed")
    shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
    home1080=frame("home-1080",4,(1920,1080));weather_1080=weather_metric(home1080,"1080");cc_open();frame("cc-1080",2,(1920,1080))
    key("DPAD_CENTER");frame("settings-1080",2,(1920,1080))
    req(current_home()==old_home,"App changed HOME during QA")
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace");(OUT/"logcat.txt").write_text(logs)
    req("altvOS could not start:" not in logs,"Native start failure")
    req(not re.search(r'(?s)FATAL EXCEPTION:.{0,600}Process: '+re.escape(PKG),logs),"Launcher native Java exception")
    renderer=[x.strip() for x in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in x or "OpenGL ES" in x]
    result={"renderer_report":renderer,"actual_es2_reported":any("OpenGL ES 2." in x for x in renderer),"versionCode":25,"package":PKG,"signer":CERT,"candidate":digest,"size":APK.stat().st_size,"native_720_1080":True,"weather_720":weather_720,"weather_1080":weather_1080,"catalog":catalog,"migration":migration,"new_widget_note_persisted":note_saved,"widget_preview_and_clock_order":True,"vpn_no_client_android":True,"vpn_explicit_installed_client":True,"vpn_fixture_establishes_tunnel":False,"home_preserved":True}
    (OUT/"native-code25-result.json").write_text(json.dumps(result,indent=2));print(json.dumps(result))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure",size=None);(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
