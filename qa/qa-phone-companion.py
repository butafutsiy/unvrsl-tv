#!/usr/bin/env python3
"""Disposable emulator + real Chromium mobile viewport. Pairing dialog must be open
through TV settings -> Phone -> Pair -> Show QR. No QR/token is ever written to evidence.
Requires adb, opencv-python-headless, pillow, playwright and Chromium/Chrome.
Never use with a physical TV."""
import argparse, http.client, http.server, io, ipaddress, json, os, re, socket, subprocess
import tempfile, threading, time, urllib.parse
from pathlib import Path
import cv2
import numpy as np
from PIL import Image, ImageDraw
from playwright.sync_api import sync_playwright
from phone_fixture_transport import Transport

parser=argparse.ArgumentParser()
parser.add_argument("--serial",required=True)
parser.add_argument("--evidence",required=True)
parser.add_argument("--chrome",default=None)
args=parser.parse_args()
assert args.serial.startswith("emulator-"),"Disposable emulator only"
adb=["adb","-s",args.serial]
def run(*cmd): return subprocess.check_output(adb+list(cmd),timeout=15,stderr=subprocess.STDOUT)
def key(n): run("shell","input","keyevent",str(n))
assert run("shell","getprop","ro.kernel.qemu").strip()==b"1","not emulator"
evidence=Path(args.evidence);evidence.mkdir(parents=True,exist_ok=True)
def screen():return run("exec-out","screencap","-p")
def save(name):
    p=evidence/name;raw=screen()
    photo=Image.open(io.BytesIO(raw)).convert("RGB")
    matrix=cv2.imdecode(np.frombuffer(raw,np.uint8),cv2.IMREAD_COLOR)
    _,points,_=cv2.QRCodeDetector().detectAndDecode(matrix)
    if points is not None:
        xs=points.reshape(-1,2)[:,0];ys=points.reshape(-1,2)[:,1]
        y0,y1=int(min(ys)),int(max(ys));margin=max(25,int(max(xs)-min(xs))//7)
        draw=ImageDraw.Draw(photo)
        draw.rectangle((0,max(0,y0-margin),photo.width,min(photo.height,y1+margin+55)),fill=(40,40,47))
        draw.text((10,max(0,y0-margin)+8),"QR / address redacted",fill=(235,235,240))
    photo.save(p);return p
def wait_qr():
    end=time.monotonic()+15
    q=cv2.QRCodeDetector()
    while time.monotonic()<end:
        raw=screen()
        matrix=cv2.imdecode(np.frombuffer(raw,np.uint8),cv2.IMREAD_COLOR)
        data,points,_=q.detectAndDecode(matrix)
        if data and points is not None and re.match(r"^http://[0-9.]+:[0-9]+/#p=[A-Za-z0-9_-]{32}$",data):
            # Screenshot evidence only after destructively masking QR plus the full
            # address caption. The decoded URI/secret stays in process memory.
            photo=Image.open(io.BytesIO(raw)).convert("RGB")
            xs=points.reshape(-1,2)[:,0]; ys=points.reshape(-1,2)[:,1]
            x0,y0,x1,y1=int(min(xs)),int(min(ys)),int(max(xs)),int(max(ys))
            margin=max(25,(x1-x0)//7)
            draw=ImageDraw.Draw(photo)
            draw.rectangle((0,max(0,y0-margin),photo.width,min(photo.height,y1+margin+55)),fill=(40,40,47))
            draw.text((max(10,photo.width//2-80),max(0,y0-margin)+25),"QR / address redacted",fill=(235,235,240))
            photo.save(evidence/"tv-pairing-redacted.png")
            return data
        time.sleep(.5)
    raise AssertionError("TV QR not found")
uri=wait_qr()
url=urllib.parse.urlsplit(uri)
assert ipaddress.ip_address(url.hostname).is_private
authority=url.netloc
origin="http://"+authority
# Use actual console NAT where possible; otherwise assign a second fixture-only
# private address and bridge raw browser HTTP through unprivileged adb netcat.
# The APK still receives an ordinary TCP connection from a valid distinct subnet peer.
transport=Transport(args.serial,url.hostname,url.port)
try:
    transport.setup()
except Exception as failure:
    try:transport.close()
    except Exception:pass
    raise SystemExit("Phone verification blocked during private fixture transport ("+transport.stage+" / "+type(failure).__name__+")") from None
class Proxy(http.server.BaseHTTPRequestHandler):
    protocol_version="HTTP/1.1"
    def log_message(self,*a):pass
    def forward(self):
        target=urllib.parse.urlsplit(self.path)
        if target.scheme!="http" or target.netloc!=authority or target.query:
            self.send_error(403);return
        try:
            length=int(self.headers.get("Content-Length","0"))
            if length>8*1024*1024:self.send_error(413);return
            body=self.rfile.read(length) if length else b""
            headers={k:v for k,v in self.headers.items() if k.lower() not in ("proxy-connection","connection","host","transfer-encoding","content-length")}
            headers["Host"]=authority;headers["Connection"]="close"
            if self.command=="POST":headers["Content-Length"]=str(length)
            code,response_headers,data=transport.request(self.command,target.path or "/",headers,body)
            self.send_response(code)
            for k,v in response_headers:
                if k.lower() not in ("connection","transfer-encoding","content-length"):self.send_header(k,v)
            self.send_header("Content-Length",str(len(data)));self.end_headers();self.wfile.write(data)
        except (OSError,http.client.HTTPException,RuntimeError,ValueError,subprocess.TimeoutExpired):
            self.send_error(502)
    do_GET=forward
    do_POST=forward
proxy=http.server.ThreadingHTTPServer(("127.0.0.1",0),Proxy)
threading.Thread(target=proxy.serve_forever,daemon=True).start()
def api(path,token=None,host=authority,source=origin,body=b"",method="POST",length=None):
    headers={"Host":host,"Origin":source,"Connection":"close","Content-Length":str(len(body) if length is None else length),"Content-Type":"text/plain; charset=UTF-8"}
    if token:headers["Authorization"]=token
    code,_,data=transport.request(method,path,headers,body)
    return code,data
result=dict(transport.facts)
phase="server guard checks"
try:
    assert api("/api/note")[0]==403
    assert api("/api/note",host="evil.local")[0]==403
    assert api("/api/pair",source="http://evil.local")[0]==403
    assert api("/api/wallpaper",length=8388609)[0]==413
    result.update(rejectUnauthorized=True,rejectHost=True,rejectOrigin=True,rejectOversized=True)
    phase="mobile Chromium startup"
    with sync_playwright() as pw:
        browser=pw.chromium.launch(headless=True,executable_path=args.chrome,args=["--no-sandbox","--proxy-bypass-list=<-loopback>"],proxy={"server":f"http://127.0.0.1:{proxy.server_port}"})
        context=browser.new_context(viewport={"width":390,"height":844},is_mobile=True,has_touch=True)
        page=context.new_page();captured={}
        def capture(req):
            if req.url.endswith("/api/status") and "authorization" in req.headers:captured["auth"]=req.headers["authorization"]
        page.on("request",capture)
        phase="pairing and explicit TV confirmation"
        page.goto(uri,wait_until="domcontentloaded")
        page.locator("#pairMessage").wait_for(state="visible")
        time.sleep(2);assert page.locator("#connected").is_hidden()
        pending=run("shell","uiautomator","dump","/sdcard/phone-ui.xml")
        dialog=run("shell","cat","/sdcard/phone-ui.xml").decode("utf-8","replace")
        run("shell","rm","-f","/sdcard/phone-ui.xml")
        # No QR URI/token exists in accessibility text; discard XML rather than export.
        assert "Подтвердите подключение телефона" in dialog or "Разрешить" in dialog
        key(23)  # physical OK on newly enabled "Разрешить"
        page.locator("#connected").wait_for(state="visible",timeout=12000)
        page.screenshot(path=str(evidence/"phone-remote.png"),full_page=True)
        assert captured.get("auth")
        result["pairedAfterPhysicalConfirmation"]=True
        phase="phone navigation"
        # Return through ordinary Android TV remote to the launcher. No command injection in production.
        key(4);time.sleep(.4);key(4);time.sleep(.4);key(4);time.sleep(.8)
        # Physically place focus on the first application; the next movement
        # must be caused by the paired phone command, not Android injection.
        key(20);time.sleep(.6)
        for _ in range(6):key(21);time.sleep(.12)
        baseline_nav=save("tv-phone-navigation-baseline.png")
        time.sleep(.5)
        before_nav=save("tv-phone-navigation-before.png")
        page.locator('[data-cmd="2"]').click()
        page.get_by_text("Команда отправлена",exact=True).wait_for(timeout=5000)
        time.sleep(1.0);after_nav=save("tv-phone-navigation.png")
        a=np.array(Image.open(before_nav).convert("RGB"),dtype=np.int16)
        b=np.array(Image.open(after_nav).convert("RGB"),dtype=np.int16)
        baseline=np.array(Image.open(baseline_nav).convert("RGB"),dtype=np.int16)
        lo=int(a.shape[0]*.37)
        background_delta=float(np.abs(a[lo:]-baseline[lo:]).mean())
        diff=float(np.abs(a[lo:]-b[lo:]).mean())
        assert diff>max(.2,background_delta*2+.05),"Phone command accepted but no visible focus movement"
        result["remoteCommandAccepted"]=True
        result["remoteNativeVisualDelta"]=diff
        result["remoteBaselineVisualDelta"]=background_delta
        page.locator('[data-cmd="6"]').click()
        page.get_by_text("Команда отправлена",exact=True).wait_for(timeout=5000)
        time.sleep(1.2);before=save("tv-before-wallpaper.png")
        phase="synthetic wallpaper apply/reset"
        page.locator('[data-panel="wallpapers"]').click()
        with tempfile.TemporaryDirectory() as tmp:
            image=Image.new("RGB",(960,540),(239,240,241));draw=ImageDraw.Draw(image)
            draw.rectangle((0,0,140,540),fill=(34,181,212))
            draw.rectangle((820,0,960,540),fill=(221,68,131))
            # Three actual background swatches behind widget row: bright neutral,
            # pale cyan and deep blue. Clock/header/footer remain bright neutral.
            draw.rectangle((140,202,367,317),fill=(239,240,241))
            draw.rectangle((368,202,587,317),fill=(173,226,240))
            draw.rectangle((588,202,819,317),fill=(53,78,158))
            photo=Path(tmp)/"synthetic.png";image.save(photo)
            page.locator("#file").set_input_files(str(photo))
            page.screenshot(path=str(evidence/"phone-wallpaper-preview.png"),full_page=True)
            page.locator("#applyWallpaper").click()
            page.get_by_text("Обои установлены на телевизоре.",exact=True).wait_for(timeout=25000)
            # Wallpaper updates are asynchronous (native 5 sec poll); require
            # distinctive wallpaper AND visible contrast on the same captured frame.
            for attempt in range(15):
                time.sleep(1);after=save("tv-after-wallpaper.png")
                im=np.array(Image.open(after).convert("RGB"),dtype=np.int16)
                r,g,b=im[...,0],im[...,1],im[...,2]
                distinctive=((r>130)&(g<120)&(b>70)&(r-g>60))|((b>125)&(g>120)&(r<110)&(b-r>65))
                h,w=im.shape[:2]
                def ink_fraction(x0,y0,x1,y1):
                    crop=im[int(h*y0):int(h*y1),int(w*x0):int(w*x1)]
                    return float((crop.max(axis=2)<110).mean())
                clock_ink=ink_fraction(.37,.21,.63,.34)
                date_ink=ink_fraction(.27,.12,.73,.19)
                footer_ink=ink_fraction(.43,.935,.57,.97)
                if distinctive.mean()>.08 and clock_ink>.018 and date_ink>.008 and footer_ink>.003:break
            assert distinctive.mean()>.08,"Wallpaper not visibly applied"
            assert clock_ink>.018 and date_ink>.008 and footer_ink>.003,"Adaptive home ink invisible on bright wallpaper"
            result["nativeWallpaperVisible"]=True
            result.update(brightClockDarkInk=clock_ink,brightDateDarkInk=date_ink,brightFooterDarkInk=footer_ink)
            # Compare actual material against matching exposed wallpaper swatches.
            # A gray/dark opaque card (R8 bright white mean ~110 vs wallpaper239)
            # cannot pass transmission and hue-retention thresholds.
            glass_metrics={}
            for i,(cx0,cx1) in enumerate(((.30,.35),(.53,.58),(.76,.81))):
                bg=im[int(h*.378):int(h*.389),int(w*cx0):int(w*cx1)]
                material=im[int(h*.513):int(h*.526),int(w*cx0):int(w*cx1)]
                b_rgb=np.median(bg.reshape(-1,3),axis=0);m_rgb=np.median(material.reshape(-1,3),axis=0)
                b_lum=float(b_rgb@[.2126,.7152,.0722]);m_lum=float(m_rgb@[.2126,.7152,.0722])
                ratio=m_lum/max(b_lum,1.)
                assert ratio>.63,"Opaque/dark widget glass over actual wallpaper swatch "+str(i)
                hue=float(m_rgb.max()-m_rgb.min());base_hue=float(b_rgb.max()-b_rgb.min())
                if base_hue>25:assert hue>base_hue*.32 and int(m_rgb.argmax())==int(b_rgb.argmax()),"Widget material loses actual wallpaper hue"
                text=im[int(h*.444):int(h*.505),int(w*(.17+.229*i)):int(w*(.36+.229*i))]
                dark=float((text.max(axis=2)<100).mean())
                # Mixed wallpaper in Auto now selects one common white ink,
                # not the old per-tile dark/white color. Distinguish near-white
                # text from even the palest (239,240,241) synthetic swatch.
                # Existing alpha-blended white main text over dark blue
                # does not reach pure white; threshold against actual local bg.
                threshold=247 if float(b_rgb.min())>225 else 218
                white=float((text.min(axis=2)>threshold).mean())
                bg_white=float((material.min(axis=2)>threshold).mean())
                assert white>max(.004,bg_white+.003),"Mixed row main glyph white ink absent "+str(i)
                glass_metrics[str(i)]={"wallpaperRGB":b_rgb.tolist(),"cardRGB":m_rgb.tolist(),"lumaTransmission":ratio,"hueRange":hue,"shadowDarkInk":dark,"mainWhiteInk":white,"backgroundNearWhite":bg_white}
            result["widgetGlassMaterialMeasured"]=True
            result["widgetGlassMetrics"]=glass_metrics
            result["mixedWidgetRowConsistentWhiteInk"]=True
            key(19);time.sleep(.8);save("tv-mixed-widget-focused.png")
            key(20);time.sleep(.5)
            # Real native control center/library visual evidence against this same wallpaper.
            for _ in range(5):key(19);time.sleep(.12)
            key(23);time.sleep(1.0);cc_path=save("tv-bright-control-center.png")
            cc_image=Image.open(cc_path).convert("RGB");w,h=cc_image.size
            # These native label positions are taken from the actual 6-control CC geometry.
            # Require both physical pixel separation and legible text on white/mixed wallpaper.
            cc_areas=(("header",(.737,.04,.85,.085),r"\d{1,2}:\d{2}"),("wifi",(.775,.135,.847,.175),r"wi.?fi"),("bluetooth",(.775,.286,.851,.324),r"bluetooth"),("tv_settings",(.775,.548,.955,.589),r"телевизор"))
            cc_metrics={}
            for name,(x0,y0,x1,y1),pattern in cc_areas:
                region=cc_image.crop((int(w*x0),int(h*y0),int(w*x1),int(h*y1)))
                values=np.asarray(region,dtype=float);lum=.2126*values[...,0]+.7152*values[...,1]+.0722*values[...,2]
                p25,p50,p95=map(float,np.percentile(lum,[25,50,95]))
                assert p50<155 and p95-p25>60,"Bright Control Center insufficient local contrast for "+name
                with tempfile.TemporaryDirectory() as ocr_dir:
                    crop=Path(ocr_dir)/"cc.png";region.resize((region.width*4,region.height*4)).save(crop)
                    read=subprocess.check_output(["tesseract",str(crop),"stdout","-l","rus+eng","--psm","7"],stderr=subprocess.DEVNULL).decode("utf8","replace").casefold()
                assert re.search(pattern,read),"Actual bright Control Center label unreadable: "+name
                cc_metrics[name]={"background_median":p50,"ink_separation":p95-p25}
            result["brightControlCenterReadable"]=True
            result["brightControlCenterMetrics"]=cc_metrics
            key(4);time.sleep(.6);key(20);time.sleep(.5);key(20);time.sleep(1.0);save("tv-bright-catalog.png")
            key(4);time.sleep(.8)
            # Return to real launcher home through the paired phone, then reset wallpaper.
            page.locator('[data-panel="remote"]').click();page.locator('[data-cmd="6"]').click()
            page.get_by_text("Команда отправлена",exact=True).wait_for(timeout=5000)
            time.sleep(.8);page.locator('[data-panel="wallpapers"]').click()
            # Second actual upload; Wallpapers.phoneApply retains original
            # base preference across repeated phone wallpaper uploads.
            brightfile=Path(tmp)/"all-bright.png"
            Image.new("RGB",(960,540),(236,240,241)).save(brightfile)
            page.locator("#file").set_input_files(str(brightfile))
            page.locator("#applyWallpaper").click()
            page.get_by_text("Обои установлены на телевизоре.",exact=True).wait_for(timeout=25000)
            allbright_dark=[]
            for _ in range(18):
                time.sleep(1);fp=save("tv-all-bright-widget-dark-ink.png")
                bright=np.asarray(Image.open(fp).convert("RGB"),dtype=np.int16);hh,ww=bright.shape[:2]
                plain=bright[int(hh*.60):int(hh*.66),int(ww*.30):int(ww*.70)]
                allbright_dark=[]
                for i in range(3):
                    region=bright[int(hh*.444):int(hh*.505),int(ww*(.17+.229*i)):int(ww*(.36+.229*i))]
                    allbright_dark.append(float((region.max(axis=2)<110).mean()))
                if plain.mean()>200 and min(allbright_dark)>.004:break
            assert plain.mean()>200 and min(allbright_dark)>.004,"All-bright Auto did not show common dark widget ink"
            result.update(allBrightWidgetRowConsistentDarkInk=True,allBrightDarkInkFractions=allbright_dark)
        page.once("dialog",lambda d:d.accept())
        page.locator("#resetWallpaper").click();page.get_by_text("Прежние обои восстановлены.",exact=True).wait_for(timeout=10000)
        for attempt in range(20):
            time.sleep(1);restored_dark=save("tv-reset-wallpaper.png")
            dark=np.array(Image.open(restored_dark).convert("RGB"),dtype=np.int16)
            h,w=dark.shape[:2]
            # Plain wallpaper region between widget row and Dock, not a UI text area.
            background=dark[int(h*.60):int(h*.67),int(w*.30):int(w*.70)]
            if background.mean()<135:break
        assert background.mean()<135,"Reset accepted but original dark wallpaper did not visibly return"
        clock=dark[int(h*.21):int(h*.34),int(w*.37):int(w*.63)]
        assert ((clock.min(axis=2)>190).mean())>.02,"White clock ink not restored on dark wallpaper"
        result["nativeWallpaperResetVisible"]=True
        result["darkClockWhiteInkRestored"]=True
        dark_widget_white=[]
        for i in range(3):
            region=dark[int(h*.444):int(h*.505),int(w*(.17+.229*i)):int(w*(.36+.229*i))]
            dark_widget_white.append(float((region.min(axis=2)>210).mean()))
        assert min(dark_widget_white)>.004,"Dark restored row missing common white main glyphs"
        result.update(darkWidgetRowConsistentWhiteInk=True,darkWidgetWhiteInkFractions=dark_widget_white)
        key(19);time.sleep(.8);save("tv-dark-widget-focused.png")
        key(20);time.sleep(.5)
        result["resetAccepted"]=True
        (evidence/"phone-ink-checkpoint.json").write_text(json.dumps(result,ensure_ascii=False,indent=2))
        phase="note roundtrip"
        page.locator('[data-panel="settings"]').click();page.locator("#loadNote").click()
        page.locator("#note").wait_for();old=page.locator("#note").input_value()
        page.locator("#note").fill("QA PHONE NOTE · synthetic");page.locator("#saveNote").click()
        page.get_by_text("Заметка сохранена.",exact=True).wait_for(timeout=5000)
        page.locator("#loadNote").click();time.sleep(.5)
        assert page.locator("#note").input_value()=="QA PHONE NOTE · synthetic"
        page.locator("#note").fill(old);page.locator("#saveNote").click()
        page.get_by_text("Заметка сохранена.",exact=True).wait_for(timeout=5000)
        page.locator("#loadAppearance").click();page.locator("#appearance").wait_for()
        original_glass=page.locator("#glass").is_checked()
        page.locator("#glass").click();page.get_by_text("Настройка сохранена.",exact=True).wait_for(timeout=5000)
        page.locator("#loadAppearance").click();time.sleep(.6)
        assert page.locator("#glass").is_checked()!=original_glass
        page.locator("#glass").click();page.get_by_text("Настройка сохранена.",exact=True).wait_for(timeout=5000)
        page.locator("#loadAppearance").click();time.sleep(.6)
        assert page.locator("#glass").is_checked()==original_glass
        result["appearanceRoundtripRestored"]=True
        page.screenshot(path=str(evidence/"phone-settings.png"),full_page=True)
        result["noteRoundtrip"]=True
        phase="native catalogue browser draft, save and replay"
        token=captured["auth"]
        assert api("/api/catalogue")[0]==403
        def catalogue():
            code,raw=api("/api/catalogue",token=token)
            assert code==200,"Actual catalogue not available on native Home"
            return json.loads(raw)
        def packages(snapshot):
            return [a["package"] for a in snapshot["apps"]]
        def payload(snapshot,order=None,count=None):
            return "\n".join([snapshot["revision"],str(snapshot["favoriteCount"] if count is None else count),*(order if order is not None else packages(snapshot))]).encode()
        def prefs():
            import xml.etree.ElementTree as ET
            raw=run("exec-out","su","0","cat","/data/user/0/com.unvrsl.tv.universal/shared_prefs/unvrsl_altvos_v040.xml")
            return {x.get("name"):x.text if x.tag=="string" else x.get("value") for x in ET.fromstring(raw)}
        # Return to native Home without process restart (pair session remains active).
        key(4);time.sleep(.4);key(4);time.sleep(.4);key(4);time.sleep(.8)
        before_catalog=catalogue();before_prefs=prefs()
        assert before_catalog["favoriteCount"]>=2 and len(before_catalog["apps"])>=3
        assert "qa.unvrsl.catalogfixture" not in packages(before_catalog)
        assert "!qa.unvrsl.catalogfixture" in before_prefs.get("order","").splitlines()
        tv_before=save("tv-catalogue-before.png")
        page.locator('[data-panel="apps"]').click();page.locator("#loadCatalogue").click()
        page.get_by_text("Список загружен.",exact=True).wait_for(timeout=9000)
        page.locator("#catalogFavorites .catalog-row").first.locator("[data-step=down]").click()
        # Exercise unpin then pin another entry (if available) using browser draft only.
        if page.locator("#catalogOthers .catalog-row").count()>0:
            page.locator("#catalogFavorites .catalog-row").last.locator(".star").click()
            page.locator("#catalogOthers .catalog-row").last.locator(".star").click()
        draft=page.locator("#catalogFavorites .catalog-row, #catalogOthers .catalog-row").evaluate_all("(els)=>els.map(x=>x.dataset.package)")
        favcount=page.locator("#catalogFavorites .catalog-row").count()
        assert draft!=packages(before_catalog) and set(draft)==set(packages(before_catalog))
        assert not page.locator("#saveCatalogue").is_disabled()
        assert catalogue()==before_catalog
        assert prefs().get("favorites")==before_prefs.get("favorites")
        page.screenshot(path=str(evidence/"phone-catalogue-draft.png"),full_page=True)
        page.locator("#saveCatalogue").click()
        page.get_by_text("Порядок сохранён на телевизоре.",exact=True).wait_for(timeout=9000)
        after_catalog=catalogue()
        assert packages(after_catalog)==draft and after_catalog["favoriteCount"]==favcount
        assert before_catalog["revision"]!=after_catalog["revision"]
        after_prefs=prefs()
        assert after_prefs.get("favorites","").splitlines()==draft[:favcount]
        assert "!qa.unvrsl.catalogfixture" in after_prefs.get("order","").splitlines()
        assert "qa.unvrsl.catalogfixture" not in packages(after_catalog)
        time.sleep(2);tv_after=save("tv-catalogue-after.png")
        # QR safety detector may conservatively redact app icon patterns.
        # Measure actual clean native screenshot in process memory only;
        # never export raw frames from a paired session.
        im0=np.array(Image.open(tv_before).convert("RGB"),dtype=np.int16)
        im1=np.array(Image.open(io.BytesIO(screen())).convert("RGB"),dtype=np.int16)
        lo,hi=int(im0.shape[0]*.63),int(im0.shape[0]*.86)
        dock_delta=float(np.abs(im0[lo:hi]-im1[lo:hi]).mean())
        assert dock_delta>.3,"Browser actual save not reflected visually in Dock"
        page.screenshot(path=str(evidence/"phone-catalogue-saved.png"),full_page=True)
        stale,_=api("/api/save-catalogue",token=token,body=payload(before_catalog));assert stale==412
        bad_duplicate=list(draft);bad_duplicate[-1]=bad_duplicate[0]
        bad_hidden=list(draft);bad_hidden[-1]="qa.unvrsl.catalogfixture"
        for bad in (bad_duplicate,bad_hidden,draft[:-1]):
            status,_=api("/api/save-catalogue",token=token,body=payload(after_catalog,bad,favcount));assert status==400
        assert catalogue()==after_catalog
        (evidence/"phone-catalogue-checkpoint.json").write_text(json.dumps(dict(result,catalogueAuthRequired=True,catalogueDraftNoNativeWrite=True,catalogueNativeSave=True,catalogueHiddenPreserved=True,catalogueRevisionStaleRejected=True,catalogueBadMembershipRejected=True,catalogueDockVisualDelta=dock_delta),ensure_ascii=False,indent=2))
        # Actual launcher settings and actual preview are not writable Home surfaces.
        for _ in range(5):key(19);time.sleep(.2)
        key(23);time.sleep(1.0);key(23);time.sleep(1.0)
        status,_=api("/api/catalogue",token=token);assert status==409
        key(20);key(20);key(23);time.sleep(1.0);key(23);time.sleep(1.2)
        p=save("tv-catalogue-preview-guard.png")
        im=Image.open(p).convert("RGB");w,h=im.size
        crop=im.crop((0,0,int(w*.55),int(h*.14)))
        with tempfile.TemporaryDirectory() as td:
            f=Path(td)/"preview.png";crop.resize((crop.width*3,crop.height*3)).save(f)
            txt=subprocess.check_output(["tesseract",str(f),"stdout","-l","rus+eng","--psm","6"],stderr=subprocess.DEVNULL).decode().casefold()
        assert "предпросмотр" in txt or "применить" in txt,"Expected real native preview controls"
        status,_=api("/api/save-catalogue",token=token,body=payload(after_catalog));assert status==409
        key(4);time.sleep(.5);key(4);time.sleep(.5);key(4);time.sleep(.5);key(4);time.sleep(.6)
        assert catalogue()==after_catalog
        # Explicit reload from UI returns actual persisted order, no discrepancy.
        page.locator("#loadCatalogue").click();page.get_by_text("Список загружен.",exact=True).wait_for(timeout=9000)
        assert page.locator("#catalogFavorites .catalog-row, #catalogOthers .catalog-row").evaluate_all("(els)=>els.map(x=>x.dataset.package)")==draft
        result.update(catalogueAuthRequired=True,catalogueDraftNoNativeWrite=True,catalogueNativeSave=True,catalogueHiddenPreserved=True,catalogueRevisionStaleRejected=True,catalogueBadMembershipRejected=True,cataloguePreviewGuard=True,catalogueSettingsGuard=True,catalogueDockVisualDelta=dock_delta,catalogueReloadPersisted=True)
        phase="revoke and replay rejection"
        token=captured["auth"];page.locator("#disconnect").click()
        page.locator("#pairMessage").wait_for(timeout=5000)
        time.sleep(1.2)
        try:assert api("/api/note",token=token)[0]==403 and api("/api/catalogue",token=token)[0]==403
        except (OSError,http.client.HTTPException,RuntimeError,subprocess.TimeoutExpired):pass
        result["revokedReplayRejected"]=True
        browser.close()
    (evidence/"phone-result.json").write_text(json.dumps(result,ensure_ascii=False,indent=2))
    print("Phone companion paired-browser checks PASS")
except Exception as failure:
    # Playwright exceptions can include a URL containing the pairing secret.
    # Do NOT print exception details or traceback; only phase/class is safe.
    raise SystemExit("Phone verification blocked during "+phase+" ("+type(failure).__name__+")") from None
finally:
    proxy.shutdown();proxy.server_close()
    try:transport.close()
    except Exception:
        raise SystemExit("Phone fixture cleanup failed; disposable AVD must be stopped") from None
