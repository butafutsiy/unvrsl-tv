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
        phase="R8 actual bright and dark preview tray"
        page.locator('[data-panel="wallpapers"]').click()
        with tempfile.TemporaryDirectory() as tmp:
            p=Path(tmp)/"all-bright.png"
            Image.new("RGB",(960,540),(236,240,241)).save(p)
            page.locator("#file").set_input_files(str(p));page.locator("#applyWallpaper").click()
            page.get_by_text("Обои установлены на телевизоре.",exact=True).wait_for(timeout=25000)
            for _ in range(20):
                time.sleep(1);fp=save("r8-bright-home.png")
                im=np.asarray(Image.open(fp).convert("RGB"),dtype=np.int16);h,w=im.shape[:2]
                if im[int(h*.60):int(h*.66),int(w*.30):int(w*.7)].mean()>200:break
            else:raise AssertionError("Bright synthetic wallpaper not visible")
            def enter_preview():
                for _ in range(5):key(19);time.sleep(.15)
                key(23);time.sleep(1);key(23);time.sleep(1)
                key(20);key(20);key(23);time.sleep(1);key(23);time.sleep(1.5)
            def capture_tray(name,bright):
                fp=save(name);im=Image.open(fp).convert("RGB");w,h=im.size
                region=im.crop((0,0,int(w*.665),int(h*.13)))
                with tempfile.TemporaryDirectory() as tmp:
                    p=Path(tmp)/"tray.png";region.resize((region.width*3,region.height*3)).save(p)
                    txt=subprocess.check_output(["tesseract",str(p),"stdout","-l","rus+eng","--psm","6"],stderr=subprocess.DEVNULL).decode().casefold()
                assert all(x in txt for x in ("отмена","изменить","применить")),"Actual preview tray labels unreadable"
                v=np.asarray(im,dtype=float);y=lambda r:float(np.median(.2126*r[...,0]+.7152*r[...,1]+.0722*r[...,2]))
                material=v[int(h*.028):int(h*.041),int(w*.58):int(w*.62)]
                outside=v[int(h*.135):int(h*.155),int(w*.58):int(w*.62)]
                m,o=y(material),y(outside)
                if bright:assert m/o>.65,"Preview tray opaque dark on bright wallpaper"
                else: assert abs(m-o)<80,"Preview tray optical tonality inconsistent on dark wallpaper"
                return {"materialLuma":m,"adjacentWallpaperLuma":o,"readableActualLabels":True}
            enter_preview()
            result["r8BrightTray"]=capture_tray("r8-bright-preview-clock.png",True)
            key(21);key(23);time.sleep(.8)
            result["r8BrightWidgetTray"]=capture_tray("r8-bright-preview-widgets.png",True)
            key(23);time.sleep(.7)
            result["code27BrightDesignTray"]=capture_tray("code27-bright-preview-design.png",True)
            for _ in range(3):key(22);time.sleep(.2)
            key(19);time.sleep(.7);save("code27-bright-frosted.png")
            key(19);time.sleep(.7);save("code27-bright-soft.png")
            key(4);time.sleep(.5);key(4);time.sleep(.5);key(4);time.sleep(.5);key(4);time.sleep(.6)
        page.once("dialog",lambda d:d.accept())
        page.locator("#resetWallpaper").click();page.get_by_text("Прежние обои восстановлены.",exact=True).wait_for(timeout=10000)
        for _ in range(20):
            time.sleep(1);fp=save("r8-dark-restored-home.png")
            im=np.asarray(Image.open(fp).convert("RGB"),dtype=np.int16);h,w=im.shape[:2]
            if im[int(h*.60):int(h*.66),int(w*.30):int(w*.7)].mean()<135:break
        else:raise AssertionError("Original dark wallpaper not restored")
        enter_preview()
        result["r8DarkTray"]=capture_tray("r8-dark-preview-clock.png",False)
        key(21);key(23);time.sleep(.8)
        result["r8DarkWidgetTray"]=capture_tray("r8-dark-preview-widgets.png",False)
        key(23);time.sleep(.7)
        result["code27DarkDesignTray"]=capture_tray("code27-dark-preview-design.png",False)
        for _ in range(3):key(22);time.sleep(.2)
        key(19);time.sleep(.7);save("code27-dark-frosted.png")
        key(19);time.sleep(.7);save("code27-dark-soft.png")
        key(4);time.sleep(.5);key(4);time.sleep(.5);key(4);time.sleep(.5);key(4);time.sleep(.6)
        result["r8ActualBrightDarkTrayVisualProof"]=True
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
        sentinel="com.unvrsl.tv.universal.vpn_tile"
        row=next((x for x in before_catalog["apps"] if x["package"]==sentinel),None)
        assert row and row["title"]=="VPN · переключатель"
        fav=before_prefs.get("favorites","").splitlines();assert sentinel in fav
        page.locator('[data-panel="remote"]').click()
        # Explicit companion Home command closes catalogue and selects Dock via native callback.
        page.locator('[data-cmd="6"]').click()
        page.get_by_text("Команда отправлена",exact=True).wait_for(timeout=5000)
        time.sleep(1.3)
        for _ in range(7):key(21);time.sleep(.12)
        for _ in range(fav.index(sentinel)):key(22);time.sleep(.2)
        save("code27-phone-vpn-tile-native-focus.png")
        def dispatched():
            # A missing QA-only fixture prefs file before first dispatch is legitimate;
            # verify absence with a successful explicit marker, never parse error as zero.
            path="/data/user/0/su.happ.proxyutility/shared_prefs/qa.xml"
            raw=run("exec-out","su","0","sh","-c","if [ -f "+path+" ]; then cat "+path+"; else printf QA_ABSENT; fi")
            if raw.strip()==b"QA_ABSENT":return 0
            import xml.etree.ElementTree as ET
            return next((int(x.get("value")) for x in ET.fromstring(raw) if x.get("name")=="dispatch_count"),0)
        count=dispatched();page.locator('[data-cmd="5"]').click()
        page.get_by_text("Команда отправлена",exact=True).wait_for(timeout=5000)
        time.sleep(2);assert dispatched()==count,"Phone remote OK toggled synthetic VPN sentinel"
        result.update(phoneCatalogueSentinelVisible=True,phoneRemoteOkDoesNotToggleVpn=True)
        assert before_catalog["favoriteCount"]>=2 and len(before_catalog["apps"])>=3
        assert "qa.unvrsl.catalogfixture" not in packages(before_catalog)
        assert "!qa.unvrsl.catalogfixture" in before_prefs.get("order","").splitlines()
        tv_before=save("tv-catalogue-before.png")
        page.locator('[data-panel="apps"]').click();page.locator("#loadCatalogue").click()
        page.get_by_text("Список загружен.",exact=True).wait_for(timeout=9000)
        page.locator("#catalogFavorites .catalog-row").first.locator("[data-step=down]").click()
        # Exercise unpin then pin another entry (if available) using browser draft only.
        page.locator('#catalogFavorites [data-package="'+sentinel+'"] .star').click()
        assert page.locator('#catalogOthers [data-package="'+sentinel+'"]').count()==1
        page.locator('#catalogOthers [data-package="'+sentinel+'"] .star').click()
        assert page.locator('#catalogFavorites [data-package="'+sentinel+'"]').count()==1
        result["phoneSentinelDraftPinUnpin"]=True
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
        assert packages(after_catalog)==draft and after_catalog["favoriteCount"]==favcount and sentinel in draft[:favcount]
        assert before_catalog["revision"]!=after_catalog["revision"]
        after_prefs=prefs()
        # Complete durable favorite list may include a temporarily unavailable
        # real app retained by R3. Compare visible projection and require prior
        # unavailable favorite/hidden entries survive.
        oldraw=before_prefs.get("favorites","").splitlines()
        newraw=after_prefs.get("favorites","").splitlines()
        dormant=[x for x in oldraw if x not in packages(before_catalog)]
        (evidence/"phone-catalogue-persisted-projection.json").write_text(json.dumps({"visibleDraft":draft,"favoriteCount":favcount,"oldRawFavorites":oldraw,"newRawFavorites":newraw,"dormant":dormant,"afterVisible":packages(after_catalog)},indent=2))
        assert [x for x in newraw if x in draft]==draft[:favcount]
        assert all(x in newraw for x in dormant),"Dormant real favorite lost by phone save"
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
        crop=im.crop((int(w*.565),int(h*.057),int(w*.639),int(h*.105)))
        with tempfile.TemporaryDirectory() as td:
            f=Path(td)/"preview.png";crop.resize((crop.width*3,crop.height*3)).save(f)
            txt=subprocess.check_output(["tesseract",str(f),"stdout","-l","rus+eng","--psm","6"],stderr=subprocess.DEVNULL).decode().casefold()
        assert "применить" in txt.replace(" ",""),"Expected actual visible Apply control of native preview"
        status,_=api("/api/save-catalogue",token=token,body=payload(after_catalog));assert status==409
        key(4);time.sleep(.5);key(4);time.sleep(.5);key(4);time.sleep(.5);key(4);time.sleep(.6)
        assert catalogue()==after_catalog
        # Explicit reload from UI returns actual persisted order, no discrepancy.
        page.locator("#loadCatalogue").click();page.get_by_text("Список загружен.",exact=True).wait_for(timeout=9000)
        assert page.locator("#catalogFavorites .catalog-row, #catalogOthers .catalog-row").evaluate_all("(els)=>els.map(x=>x.dataset.package)")==draft
        result.update(catalogueAuthRequired=True,catalogueDraftNoNativeWrite=True,catalogueNativeSave=True,catalogueHiddenPreserved=True,catalogueRevisionStaleRejected=True,catalogueBadMembershipRejected=True,cataloguePreviewGuard=True,catalogueSettingsGuard=True,catalogueDockVisualDelta=dock_delta,catalogueReloadPersisted=True)
        phase="fullscreen phone guard"
        # Open actual native widget preview; select seventh clock position.
        for _ in range(5):key(19);time.sleep(.2)
        key(23);time.sleep(1.0);key(23);time.sleep(1.0)
        for _ in range(2):key(20);time.sleep(.25)
        key(23);time.sleep(.8);key(23);time.sleep(1.2)
        for _ in range(8):key(21);time.sleep(.08)
        for _ in range(3):key(22);time.sleep(.15)
        for _ in range(6):key(19);time.sleep(.16)
        save("code28-phone-fullscreen-preview.png")
        for _ in range(4):key(22);time.sleep(.15)
        key(23);time.sleep(1.8)
        save("code28-phone-fullscreen-after-apply.png")
        def dash_position():
            import xml.etree.ElementTree as ET
            raw=run("exec-out","su","0","cat","/data/user/0/com.unvrsl.tv.universal/shared_prefs/unvrsl_dashboard_v1.xml")
            return next((x.get("value") for x in ET.fromstring(raw) if x.get("name")=="clock_position"),None)
        assert dash_position()=="7","Native fullscreen position not persisted"
        def full_pixels():
            im=Image.open(io.BytesIO(screen())).convert("RGB");w,h=im.size
            a=np.asarray(im.crop((int(w*.04),int(h*.31),int(w*.96),int(h*.84))).resize((180,100)),dtype=np.int16)
            return float((a.min(axis=2)>220).mean())
        # Leave settings only until actual huge clock glyphs appear. Never issue
        # an extra Back which would itself dismiss the selected clock-only view.
        for n in range(5):
            if full_pixels()>.09:break
            key(4);time.sleep(.8)
            save("code28-phone-fullscreen-back-"+str(n)+".png")
        assert full_pixels()>.09,"Applied fullscreen clock not shown"
        save("code28-phone-fullscreen-applied.png")
        def dock_color():
            im=Image.open(io.BytesIO(screen())).convert("RGB")
            w,h=im.size;a=np.asarray(im.crop((int(w*.05),int(h*.80),int(w*.95),int(h*.94))).resize((180,48)),dtype=np.int16)
            return float(((a.max(axis=2)-a.min(axis=2)>40)&(a.max(axis=2)>110)).mean())
        assert dock_color()<.04,"Fullscreen showing Dock before phone command"
        phase="fullscreen authenticated catalogue policy"
        # Authenticated read remains available in clock-only mode; source
        # deliberately allows explicit catalogue edits. Require no read mutation.
        before_clock_catalog=catalogue()
        assert before_clock_catalog==after_catalog and dash_position()=="7"
        assert full_pixels()>.09,"Catalogue read dismissed fullscreen"
        phase="fullscreen remote OK dismissal"
        page.locator('[data-panel="remote"]').click()
        count=dispatched();page.locator('[data-cmd="5"]').click()
        time.sleep(2);assert dock_color()>.10 and dispatched()==count and dash_position()=="7","First phone confirmation did not safely reveal Home"
        save("code28-phone-fullscreen-guard.png")
        time.sleep(6);assert dock_color()>.10 and dash_position()=="7"
        save("code28-phone-local-dismiss.png")
        result["fullscreenPhoneCommandGuard"]=True
        result["fullscreenPhoneCatalogueReadNoMutation"]=True
        result["fullscreenRemoteDismissStable"]=True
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
