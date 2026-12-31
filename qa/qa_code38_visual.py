"""Code37 optical/banners verification on disposable AVD only.

Compare actual screenshot to the local naked Baikal wallpaper in each region,
rather than comparing RGB samples from unrelated parts of a photograph.
Both resolutions and both renderer workflow variants run the same checks.
"""
from pathlib import Path
import math
import os
import statistics
import time
import json
import tempfile
import xml.etree.ElementTree as ET
from PIL import Image, ImageDraw, ImageOps

STYLE_KEYS = ("glass_material", "widget_glass_style")
ALL_WIDGETS = ("notes","rates","weather","news","spotify","calendar","media","youtube","lampa","vkvideo","rutube")
CANDIDATE_MATERIALS = [
    ((19,36,57),.40,.37),((71,85,104),.57,.81),
    ((16,20,27),.67,.56),((39,57,74),.30,.24),
]

def _require(q, ok, reason): q["req"](ok, reason)

class Fixture:
    """Snapshot and atomically replace launcher XML only on an emulator."""
    def __init__(self,q):
        self.q=q; self.pkg=q["PKG"]; self.dash=q["DASH"]; self.launcher=q["LAUNCHER"]
        self.root=f"/data/user/0/{self.pkg}"
        _require(q,q["shell"]("getprop","ro.kernel.qemu")=="1","Visual QA requires disposable AVD")
        q["shell"]("am","force-stop",self.pkg)
        with q["fixture_root"]() as (privileged,read):
            self.original={name:read(f"{self.root}/shared_prefs/{name}.xml") for name in (self.dash,self.launcher)}
    def apply(self, *, dash=None, launcher=None, launch=True):
        payloads={}
        for name, updates in ((self.dash,dash),(self.launcher,launcher)):
            root=ET.fromstring(self.original[name])
            for k,v in (updates or {}).items():
                for previous in list(root):
                    if previous.get("name")==k:root.remove(previous)
                if v is None:continue
                kind="boolean" if isinstance(v,bool) else "int" if isinstance(v,int) else "string"
                item=ET.SubElement(root,kind,name=k)
                if kind=="string":item.text=v
                else:item.set("value",str(v).lower())
            payloads[name]=ET.tostring(root,encoding="utf-8",xml_declaration=True)
        self._write(payloads,launch)
    def restore(self):
        self._write(self.original,True)
    def _write(self,payloads,launch):
        q=self.q
        q["shell"]("am","force-stop",self.pkg)
        with q["fixture_root"]() as (privileged,read):
            owner=privileged("stat","-c","%u",self.root)
            for name,payload in payloads.items():
                target=f"{self.root}/shared_prefs/{name}.xml"
                local=Path(q["OUT"])/"code37-visual-fixture.xml"
                local.write_bytes(payload)
                remote="/data/local/tmp/code37-visual-fixture.xml"
                q["run"]("adb","push",local,remote)
                privileged("cp",remote,target); privileged("chown",f"{owner}:{owner}",target)
                privileged("chmod","600",target);privileged("restorecon",target);privileged("rm",remote)
                local.unlink()
        if launch:q["launch"]()

def _size(q,w,h):
    q["shell"]("wm","size",f"{w}x{h}")
    q["shell"]("wm","density","160" if w==1280 else "240")
    time.sleep(2)

def _profile(*,favorites=None,layout=0):
    # All other widgets are disabled, the two real ones have deterministic
    # compact sized geometry. Right aligned notes lie entirely beneath pane.
    dash={"desktop_layout":layout,"desktop_home":layout,"grid_preset":0,"grid_cells":"",
          "clock_position":6,"clock_style":1,"clock_size":3,"center_clock":True,"center_weather":False,
          "show_clock_date":True,"vpn_placement":0,"order":"rates,notes","widget_alignment":2,
          "widget_size_rates":0,"widget_size_notes":0,"widget_ink_mode":1,"note_preview":True,
          "note":"CODE37 REVEAL AAAA","desktop_dock_title":False}
    for wid in ALL_WIDGETS:dash["show_"+wid]=wid in ("rates","notes") and layout==0
    launch={"clock":True,"glass":True,"zoom":False,"shelf":False,"youtube":False,"dim":0,
            "dock_size":0,"dock_gap":0,"dock_offset":0,"dock_icons":0,"dock_labels":0,
            "dock_scale":0,"motion_mode":0,"glass_quality":1,"wall":True,"baikal":True,
            "local":False,"phoneWall":False}
    if favorites is not None:launch["favorites"]=favorites
    return dash,launch

def _glass_page(q,tag,res):
    # Desktop > Appearance, using the real remote.
    q["desktop_page"]()
    q["press"]("DPAD_DOWN",2,pause=.25)
    q["press"]("DPAD_CENTER",pause=.9)
    im=q["frame"](tag,1.3,res)
    w,h=res
    header=im.crop((round(w*10.1/16),round(h*.3/9),round(w*15.65/16),round(h*2.35/9)))
    text=q["ocr_img"](header.resize((header.width*2,header.height*2)),tag+"-labels",lang="rus",psm="11")
    _require(q,"стекл" in text and ("стиль" in text or "интенсивность" in text),
             f"Glass Preferences not visible: {text}")
    if tag.startswith("37-glass-0-0-") or tag.startswith("37-settings-flow-initial") or tag.startswith("37-settings-flow-restarted"):
        # On both SHA-checked native 720p PNGs, multi-line psm11
        # missegmented the first word despite the correct visible text.
        # Isolate real fixed line boxes and use psm7 (one line), retaining
        # every required word and additionally checking the second line.
        for line,top,bottom,lang,tokens in (
            ("first",5.46,5.73,"rus",("влево","вправо","изменить","значение")),
            ("second",5.74,6.02,"rus+eng",("dock","виджеты","настройки","меняются","сразу"))):
            crop=im.crop((round(w*10.25/16),round(h*top/9),round(w*15.52/16),round(h*bottom/9)))
            crop=ImageOps.expand(crop.resize((crop.width*4,crop.height*4),Image.Resampling.LANCZOS),
                                 border=(15,10,15,10),fill=(28,46,66))
            name=tag+"-help-footer-"+line
            words=q["ocr_img"](crop,name,lang=lang,psm="7")
            if not all(token in words for token in tokens):
                gray=ImageOps.grayscale(crop)
                for threshold in (150,165):
                    candidate=gray.point(lambda v:0 if v>=threshold else 255)
                    attempt=q["ocr_img"](candidate,name+f"-contrast-{threshold}",lang=lang,psm="7")
                    if all(token in attempt for token in tokens):
                        words=attempt;break
            _require(q,all(token in words for token in tokens),
                     f"Expected fully readable glass help {line} line: {words}")
    return im

def _pct(xs,p):
    return sorted(xs)[min(len(xs)-1,int((len(xs)-1)*p))]

def _bilinear(im,x,y):
    # Actual displayed local wallpaper; keep subpixel scatter offsets and
    # evaluate in native RGB, not by normalizing each surface independently.
    x=max(0,min(im.width-1,x));y=max(0,min(im.height-1,y))
    x0=int(x);y0=int(y);x1=min(x0+1,im.width-1);y1=min(y0+1,im.height-1)
    fx=x-x0;fy=y-y0
    corners=[im.getpixel(p) for p in ((x0,y0),(x1,y0),(x0,y1),(x1,y1))]
    return tuple((corners[0][i]*(1-fx)+corners[1][i]*fx)*(1-fy)+(corners[2][i]*(1-fx)+corners[3][i]*fx)*fy for i in range(3))

def _expected_core(bare,x,y,style,intensity):
    u=bare.height/9
    tonal,density,scatter=CANDIDATE_MATERIALS[style]
    soft=1.15 if intensity==1 else .85 if intensity==2 else 1.
    density+=.10 if intensity==1 else -.06 if intensity==2 else 0
    d=.105*soft*u
    c=_bilinear(bare,x,y)
    neighbors=[_bilinear(bare,x+a,y+b) for a,b in ((d,0),(-d,0),(0,d),(0,-d))]
    blurred=tuple(.32*c[i]+.17*sum(n[i] for n in neighbors) for i in range(3))
    return tuple(((1-scatter*soft)*c[i]+scatter*soft*blurred[i])*(1-density)+tonal[i]*density for i in range(3))

def _samples(im,bare,rect,style,intensity):
    x0,y0,x1,y1=rect;u=bare.height/9
    points=[];bg=[];residual=[];output=[]
    for y in range(round(y0*u),round(y1*u),max(2,round(u*.04))):
        for x in range(round(x0*u),round(x1*u),max(2,round(u*.04))):
            a=im.getpixel((x,y)); b=bare.getpixel((x,y))
            # Exclude the few high-white glyph pixels, not arbitrary residuals.
            # The geometry is otherwise fixed and chosen in advance.
            if min(a)>195:continue
            expected=_expected_core(bare,x,y,style,intensity)
            delta=tuple(a[i]-expected[i] for i in range(3))
            points.append(max(abs(v) for v in delta));bg.append(b);residual.append(delta);output.append(a)
    if len(points)<40:raise RuntimeError(f"Too few actual material points in {rect}: {len(points)}")
    med=[round(statistics.median(v[i] for v in residual),2) for i in range(3)]
    return {"n":len(points),"medianAbsMaxRGB":round(statistics.median(points),2),
            "p80AbsMaxRGB":round(_pct(points,.80),2),"signedMedianResidualRGB":med,
            "wallpaperStdRGB":[round(statistics.pstdev(p[i] for p in bg),2) for i in range(3)],
            "observedMeanRGB":[round(statistics.mean(p[i] for p in output),2) for i in range(3)]}

def _smoothstep(a,b,x):
    t=max(0.,min(1.,(x-a)/(b-a)))
    return t*t*(3-2*t)

def _edge_profile(im,bare,x0,x1,top,style,intensity):
    # Compare top straight edges (not radius-dependent corners) in physical
    # design units. Predicted normalized glare is the same at each depth on
    # all three surfaces; measured base colours come from local complex art.
    u=im.height/9
    facing=.80/math.sqrt(.20*.20+.80*.80)
    profile=[]
    for nominal in (.018,.04,.07,.10,.135):
        y=round((top+nominal)*u);depth=(y+.5)/u-top
        bend=max(0.,1-depth/.18)
        spec=.15+.12*facing
        rim=1-_smoothstep(.008,.025,depth)
        edge_add=255*bend*bend*(.028+.018*facing)
        rim_weight=rim*spec*(.78 if intensity==2 else 1.12 if intensity==1 else 1.)
        residual=[];response=[]
        for x in range(round(x0*u),round(x1*u),max(2,round(u*.045))):
            a=im.getpixel((x,y))
            c=_expected_core(bare,x,y+u*.10*bend*bend,style,intensity)
            pred=[(c[i]+edge_add)*(1-rim_weight)+255*(.92,.97,1.)[i]*rim_weight for i in range(3)]
            residual.append(max(abs(a[i]-pred[i]) for i in range(3)))
            response.append(statistics.mean(a[i]-c[i] for i in range(3)))
        profile.append({"depthU":round(depth,4),"n":len(response),
                        "medianResidualRGB":round(statistics.median(residual),2),
                        "normalizedHighlightRGB":round(statistics.median(response),2)})
    return profile

def _delta_rect(a,b,rect):
    u=a.height/9
    r=tuple(round(n*u) for n in rect)
    diffs=[max(abs(v-w) for v,w in zip(x,y)) for x,y in zip(a.crop(r).getdata(),b.crop(r).getdata())]
    return {"p99":_pct(diffs,.99),"meanAbsMaxRGB":round(statistics.mean(diffs),3),"countAbove8":sum(x>8 for x in diffs),"max":max(diffs),"pixels":len(diffs)}

def _row_readability(im):
    """Measure actual rendered label/value ink against the local row gutter.
    Keep optical sheet and edges tested independently on unlettered regions.
    Geometry is the real glass settings 3-row control list at size 16×9."""
    u=im.height/9
    def linear(v):
        v=v/255
        return v/12.92 if v<=.04045 else ((v+.055)/1.055)**2.4
    def lum(p):
        return .2126*linear(p[0])+.7152*linear(p[1])+.0722*linear(p[2])
    def sample(rect,quantile):
        vals=[lum(p) for p in im.crop(tuple(round(x*u) for x in rect)).convert("RGB").getdata()]
        return sorted(vals)[min(len(vals)-1,round((len(vals)-1)*quantile))]
    result=[]
    for i in range(3):
        y=1.34+i*.51
        bg=sample((13.45,y+.09,13.75,y+.39),.95)
        ink=sample((10.80,y+.09,13.28,y+.39),.98)
        value=sample((14.03,y+.09,15.35,y+.39),.99)
        result.append({"row":i,"backdropP95":round(bg,4),"labelContrast":round((ink+.05)/(bg+.05),2),
                       "valueContrast":round((value+.05)/(bg+.05),2)})
    return result

def _settled_glass_home(q,tag,res):
    from glass_news_checks import home_entrance_complete, home_material_delta
    previous=None
    for attempt in range(12):
        im=q["frame"](tag+"-settling",1.5,res)
        if home_entrance_complete(im):
            if previous is not None and home_material_delta(previous,im)<=3:
                (Path(q["OUT"])/(tag+"-settling.png")).replace(Path(q["OUT"])/(tag+".png"))
                return im
            previous=im
        else:previous=None
    raise RuntimeError("Glass home did not complete entrance and settle: "+tag)

def verify_glass(q):
    f=Fixture(q); results={}
    try:
        # Keep actual installed apps pinned, use the default 2 from signed OTA
        # fixture. No account data or provider-specific artwork is fetched.
        original=ET.fromstring(f.original[f.launcher])
        favorites=next((x.text for x in original if x.get("name")=="favorites"),"") or ""
        _require(q,len(favorites.splitlines())==2,"Visual gate expects exact two-item migration Dock")
        dash,launcher=_profile(favorites=favorites)
        for res in ((1280,720),(1920,1080)):
            w,h=res;_size(q,w,h);u=h/9
            bare_d={**dash,**{"show_"+wid:False for wid in ALL_WIDGETS}}
            f.apply(dash=bare_d,launcher={**launcher,"favorites":""})
            bare=q["frame"](f"37-baikal-bare-{w}x{h}",5,res)
            # Guard against a missing or blank bundled wallpaper. The top right
            # mountain and lower lake have real, different colour variance.
            terrain=bare.crop((round(w*.68),round(h*.30),round(w*.94),round(h*.62)))
            channels=list(zip(*terrain.resize((96,64)).getdata()))
            spread=max(statistics.pstdev(ch) for ch in channels)
            _require(q,spread>12,f"Bare Baikal fixture lacks photographic variation ({spread:.1f})")
            evidence={}
            for material in range(4):
                for intensity in range(3):
                    tag=f"37-glass-{material}-{intensity}-{w}x{h}"
                    d={**dash,"glass_material":material,"widget_glass_style":intensity}
                    f.apply(dash=d,launcher=launcher)
                    home=_settled_glass_home(q,tag+"-home",res)
                    pane=_glass_page(q,tag+"-settings",res)
                    # Screen units: compact cards [8.11,11.59] and
                    # [11.77,15.25], widget top 3.55, dock top 6.35.
                    # Predesignated unlettered strips >.18u from each edge.
                    # For a widget, use the right half of Rates card (uncovered
                    # home) and for the pane the empty field below its rows and above help footer.
                    patches={
                        "dock":_samples(pane,bare,(6.4,6.56,9.6,6.655),material,intensity),
                        "widget":_samples(home,bare,(10.15,3.98,11.31,4.87),material,intensity),
                        "settings":_samples(pane,bare,(10.55,4.96,15.16,5.24),material,intensity),
                    }
                    worst=max(p["medianAbsMaxRGB"] for p in patches.values())
                    med=tuple(p["signedMedianResidualRGB"] for p in patches.values())
                    spread_delta=max(max(row[c] for row in med)-min(row[c] for row in med) for c in range(3))
                    edge_profiles={
                        "dock":_edge_profile(pane,bare,6.45,9.55,9-318/120,material,intensity),
                        "widget":_edge_profile(home,bare,9.2,10.7,3.55,material,intensity),
                        "settings":_edge_profile(pane,bare,11.1,14.7,.30,material,intensity),
                    }
                    evidence[f"{material}/{intensity}"]={"regions":patches,"maxSignedResidualSpreadRGB":round(spread_delta,2),"topEdgeProfiles":edge_profiles,
                                                   "settingsRowReadability":_row_readability(pane)}
                    # Write all measured values before failing for diagnosis.
                    (Path(q["OUT"])/f"37-optical-metrics-{w}x{h}.json").write_text(json.dumps(evidence,indent=2))
                    _require(q,worst<=18,f"{tag}: native material not predicted by local wallpaper; {patches}")
                    _require(q,spread_delta<=18,f"{tag}: surface material residual mismatch {spread_delta:.1f}: {patches}")
                    for row in evidence[f"{material}/{intensity}"]["settingsRowReadability"]:
                        _require(q,row["labelContrast"]>=7.0 and row["valueContrast"]>=4.5,
                                 f"{tag}: distant-reading control contrast insufficient {row}")
                    for name,profile in edge_profiles.items():
                        _require(q,max(p["medianResidualRGB"] for p in profile[2:])<=24,
                                 f"{tag}: unexpected second/offset edge highlight in {name}: {profile}")
                    if (material,intensity) in ((2,2),(3,2)):
                        # Change visibly different text under the same opaque
                        # wallpaper pane and capture; then remove cards entirely
                        # (checks underlying outline/shape leakage, not just text).
                        changed={**d,"note":"WWWWWWW MMMMMMM"}
                        f.apply(dash=changed,launcher=launcher)
                        changed_home=_settled_glass_home(q,tag+"-changed-note-home",res)
                        changed_pane=_glass_page(q,tag+"-changed-note-settings",res)
                        no_card={**d,**{"show_"+wid:False for wid in ALL_WIDGETS}}
                        f.apply(dash=no_card,launcher=launcher)
                        removed_home=_settled_glass_home(q,tag+"-removed-underlays-home",res)
                        removed_pane=_glass_page(q,tag+"-removed-underlays-settings",res)
                        changed_visible=_delta_rect(home,changed_home,(11.85,3.70,15.15,5.07))
                        removed_visible=_delta_rect(home,removed_home,(11.85,3.70,15.15,5.07))
                        # Pane interior includes actual note/footer area, excludes
                        # its own settings rows and the mutable clock.
                        changed_hidden=_delta_rect(pane,changed_pane,(11.85,3.70,15.15,5.07))
                        removed_hidden=_delta_rect(pane,removed_pane,(10.35,3.58,15.35,5.15))
                        evidence[f"{material}/{intensity}"]["underlayIsolation"]={
                            "visibleTextChange":changed_visible,"visibleRemoval":removed_visible,
                            "hiddenTextChange":changed_hidden,"hiddenRemoval":removed_hidden}
                        (Path(q["OUT"])/f"37-optical-metrics-{w}x{h}.json").write_text(json.dumps(evidence,indent=2))
                        _require(q,changed_visible["countAbove8"]>40 and removed_visible["countAbove8"]>150,
                                 f"{tag}: note/card underlay fixture didn't change")
                        for isolated in (changed_hidden,removed_hidden):
                            _require(q,isolated["p99"]<=5 and isolated["countAbove8"]<max(15,.001*isolated["pixels"]),
                                     f"{tag}: visible UI leakage through pane {isolated}")
            # Texture variation is real rather than a flat, solid colour.
            _require(q, max(ch for item in evidence.values() for p in item["regions"].values() for ch in p["wallpaperStdRGB"])>10,
                     f"no complex local wallpaper variation at {res}")
            results[f"{w}x{h}"]=evidence
        (Path(q["OUT"])/"37-glass-all-style-intensities.json").write_text(json.dumps(results,indent=2))
    finally:
        _size(q,1280,720); f.restore()

def verify_settings_flow(q):
    """Real D-pad appearance changes and exact focus return on Preferences."""
    f=Fixture(q); results={}; out=Path(q["OUT"])
    res=(1280,720)
    try:
        _size(q,*res)
        original=ET.fromstring(f.original[f.launcher])
        favorites=next((x.text for x in original if x.get("name")=="favorites"),"") or ""
        _require(q,len(favorites.splitlines())==2,"Settings gate expects exact two-item migration Dock")
        dash,launcher=_profile(favorites=favorites)
        # Place a short note left of the pane (rates remain on the right).
        # The unlettered part of this real visible note remains simultaneously
        # measurable with Dock and settings even while Preferences is open.
        dash.update({"order":"notes,rates","note":"QA","glass_material":0,"widget_glass_style":0})
        f.apply(dash=dash,launcher=launcher)
        bare=Image.open(out/"37-baikal-bare-1280x720.png").convert("RGB")
        first=_glass_page(q,"37-settings-flow-initial",res)
        regions={"dock":(6.4,6.56,9.6,6.655),"widget":(9.38,4.05,9.91,4.86),
                 "settings":(10.55,4.96,15.16,5.24)}
        def state(style,intensity,enabled):
            d=q["read_prefs"](q["DASH"]); l=q["read_prefs"](q["LAUNCHER"])
            actual=(int(d.get("glass_material","0")),int(d.get("widget_glass_style","0")),l.get("glass","true"))
            expected=(style,intensity,str(enabled).lower())
            _require(q,actual==expected,f"Unexpected actual preference values: {actual} vs {expected}")
        def check(tag,style,intensity,prev=None,enabled=True,expect_change=True,compare=True):
            state(style,intensity,enabled)
            im=q["frame"]("37-settings-flow-"+tag,1.3,res)
            evidence={"style":style,"intensity":intensity,"enabled":enabled}
            if enabled:
                evidence["regions"]={k:_samples(im,bare,r,style,intensity) for k,r in regions.items()}
            if prev is not None and compare:
                evidence["changedPixels"]={k:_delta_rect(prev,im,r) for k,r in regions.items()}
            results[tag]=evidence
            (out/"37-settings-flow.json").write_text(json.dumps(results,indent=2))
            if enabled:
                _require(q,max(r["medianAbsMaxRGB"] for r in evidence["regions"].values())<=18,
                         f"{tag}: live material not updated across all 3 surfaces: {evidence}")
            if prev is not None and compare:
                for k,v in evidence["changedPixels"].items():
                    if expect_change:
                        _require(q,v["countAbove8"]>max(12,v["pixels"]*.035),f"{tag}: stale {k} after native setting change: {v}")
                    else:
                        # Intensity may shift dark artwork only a few RGB levels:
                        # compare actual same-region pixels, not a >8 cutoff.
                        _require(q,v["meanAbsMaxRGB"]>=1.0,f"{tag}: no visible {k} change after native setting action: {v}")
            return im
        state(0,0,True)
        q["press"]("DPAD_DOWN")
        q["press"]("DPAD_RIGHT")
        current=check("style-right",1,0,first)
        q["press"]("DPAD_LEFT")
        current=check("style-left",0,0,current)
        q["press"]("DPAD_CENTER")
        current=check("style-ok",1,0,current)
        q["press"]("DPAD_DOWN")
        q["press"]("DPAD_RIGHT")
        current=check("intensity-right",1,1,current,expect_change=False)
        q["press"]("DPAD_LEFT")
        current=check("intensity-left",1,0,current,expect_change=False)
        q["press"]("DPAD_CENTER")
        current=check("intensity-ok",1,1,current,expect_change=False)
        q["press"]("DPAD_UP",2)
        q["press"]("DPAD_CENTER")
        off=check("master-off",1,1,current,False,expect_change=False)
        words=q["snap_ocr"]("37-settings-flow-opaque-options",1,res)
        _require(q,"без стекла" in words and "интенсивность" not in words,
                 f"Opaque mode did not hide glass-only options: {words}")
        q["press"]("DPAD_CENTER")
        current=check("master-restored",1,1,off,True,expect_change=False)
        # Restore focus when leaving the actual Glass child: OK must re-open
        # Glass rather than mutating a layout tab or opening a different row.
        q["press"]("BACK")
        q["press"]("DPAD_CENTER")
        text=q["snap_ocr"]("37-settings-flow-glass-back-reenter",1,res)
        _require(q,"стекл" in text and ("стиль" in text or "интенсивность" in text),
                 f"Back lost selected Glass parent row: {text}")
        state(1,1,True)
        q["press"]("BACK")
        q["press"]("DPAD_UP",2,pause=.25)
        q["press"]("DPAD_CENTER")
        text=q["snap_ocr"]("37-settings-flow-editor-first",1,res)
        _require(q,"сохранить" in text or "редактирован" in text,f"Editor row inaccessible: {text}")
        q["press"]("BACK")
        q["press"]("DPAD_CENTER")
        text=q["snap_ocr"]("37-settings-flow-editor-back-reenter",1,res)
        _require(q,"сохранить" in text or "редактирован" in text,f"Back lost selected Editor parent row: {text}")
        state(1,1,True)
        _require(q,q["read_prefs"](q["DASH"]).get("desktop_layout")=="0","Back/OK unexpectedly switched desktop")
        q["shell"]("am","force-stop",q["PKG"]);q["launch"]()
        state(1,1,True)
        restarted=_glass_page(q,"37-settings-flow-restarted",res)
        check("restart-persisted",1,1,compare=False)
        prefs=q["read_prefs"](q["DASH"]); lp=q["read_prefs"](q["LAUNCHER"])
        _require(q,prefs.get("note")=="QA" and lp.get("favorites")==favorites and lp.get("baikal")=="true",
                 "Changing appearance modified unrelated note, favorites or wallpaper")
        results["navigationAndRestart"]={"glassRowFocusRestored":True,"editorRowFocusRestored":True,
                                           "styleIntensityPersisted":True,"masterPreserved":True,
                                           "unrelatedDataPreserved":True}
        (out/"37-settings-flow.json").write_text(json.dumps(results,indent=2))
    finally:
        _size(q,*res);f.restore()

def _mk_fixture(q,folder,package,w,h):
    # Fully synthetic TV banners with a deliberate bright colour in each
    # corner and contrasting near-edge bars. This catches both geometric
    # clipping and image-fit crop, independently of commercial artwork.
    folder.mkdir();res=folder/"res"/"drawable-nodpi";res.mkdir(parents=True)
    im=Image.new("RGB",(w,h),(36,48,68));draw=ImageDraw.Draw(im)
    for x in (0,w-25):
        for y in (0,h-25):draw.rectangle((x,y,x+24,y+24),fill=(255,0,255))
    draw.rectangle((0,h//2-24,12,h//2+24),fill=(0,255,0))
    draw.rectangle((w-13,h//2-24,w-1,h//2+24),fill=(255,255,0))
    draw.rectangle((w//2-16,h//2-16,w//2+16,h//2+16),fill=(0,225,255))
    im.save(res/"banner.png")
    (folder/"AndroidManifest.xml").write_text(f"""<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{package}" android:versionCode="1" android:versionName="1">
 <uses-sdk android:minSdkVersion="21" android:targetSdkVersion="28"/>
 <application android:hasCode="false" android:label="QA Banner {w}x{h}" android:icon="@drawable/banner" android:banner="@drawable/banner">
 <activity android:name="android.app.Activity" android:exported="true" android:banner="@drawable/banner">
 <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LEANBACK_LAUNCHER"/></intent-filter>
 <intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LAUNCHER"/></intent-filter>
 </activity></application></manifest>""")
    sdk=Path(os.environ["ANDROID_HOME"])
    builds=sorted(sdk.glob("build-tools/*/aapt"))
    platforms=sorted(sdk.glob("platforms/android-*/android.jar"))
    _require(q,bool(builds and platforms),"Android SDK missing banner test tools")
    tools=builds[-1].parent
    q["run"](tools/"aapt","package","-f","-M",folder/"AndroidManifest.xml","-S",folder/"res","-I",platforms[-1],"-F",folder/"unsigned.apk")
    q["run"](tools/"zipalign","-f","4",folder/"unsigned.apk",folder/"aligned.apk")
    key=folder/"fixture.jks"
    q["run"]("keytool","-genkeypair","-noprompt","-keystore",key,"-storepass","fixturepass","-keypass","fixturepass","-alias","fixture","-keyalg","RSA","-keysize","2048","-validity","365","-dname","CN=Disposable Banner QA")
    q["run"](tools/"apksigner","sign","--ks",key,"--ks-pass","pass:fixturepass","--key-pass","pass:fixturepass","--out",folder/"signed.apk",folder/"aligned.apk")
    _require(q,"Success" in q["run"]("adb","install","-r",folder/"signed.apk").decode(),"Banner fixture APK install failed")

def _banner_stats(im,rect):
    u=im.height/9;x,y,w,h=rect
    box=tuple(round(v*u) for v in (x,y,x+w,y+h)); crop=im.crop(box)
    W,H=crop.size
    magenta=lambda px:px[0]>175 and px[1]<85 and px[2]>175
    green=lambda px:px[0]<90 and px[1]>180 and px[2]<100
    yellow=lambda px:px[0]>175 and px[1]>175 and px[2]<105
    cyan=lambda px:px[0]<100 and px[1]>150 and px[2]>180
    # The outer 3% width and height lie far outside both the .19 rounded clip
    # and the .24 superellipse mask. Do not ignore these dangerous pixels.
    s=max(2,round(min(W,H)*.03))
    corners=[]
    for cx,cy in ((0,0),(W-s,0),(0,H-s),(W-s,H-s)):
        corners.append(sum(magenta(p) for p in crop.crop((cx,cy,cx+s,cy+s)).getdata()))
    bands=(crop.crop((0,round(H*.28),round(W*.12),round(H*.72))),
           crop.crop((round(W*.88),round(H*.28),W,round(H*.72))))
    return {"cornerMagentaCounts":corners,"leftMarkerPixels":sum(green(p) for p in bands[0].getdata()),
            "rightMarkerPixels":sum(yellow(p) for p in bands[1].getdata()),
            "centerMarkerPixels":sum(cyan(p) for p in crop.crop((round(W*.35),round(H*.32),round(W*.65),round(H*.68))).getdata()),
            "widthPx":W,"heightPx":H}

def verify_banners(q):
    f=Fixture(q); packages=("qa.unvrsl.banner.sixteen","qa.unvrsl.banner.wide"); report={}
    try:
        with tempfile.TemporaryDirectory(prefix="code37-banner-") as work:
            for i,(p,w) in enumerate(zip(packages,(320,420))):_mk_fixture(q,Path(work)/str(i),p,w,180)
            dash,launcher=_profile(favorites="\n".join(packages),layout=3)
            launcher["order"]="\n".join(packages)
            for res in ((1280,720),(1920,1080)):
                w,h=res;_size(q,w,h);f.apply(dash=dash,launcher=launcher)
                # Same screenshot offers actual 3D rounded banner surfaces in
                # App Desktop and Dock; deliberately no zoom to avoid geometry
                # error from selected tile transforms.
                im=q["frame"](f"37-banner-apps-dock-{w}x{h}",6,res)
                width=250/120; height=150/120; step=298/120
                dock_x=(16-step-width)/2;dock_y=9-203/120-height/2
                app_x=(16-10.36)/2
                patches={"dock":[(dock_x+i*step,dock_y,width,height) for i in range(2)],
                         "apps-desktop":[(app_x+i*2.10,2.40,1.96,1.176) for i in range(2)]}
                q["press"]("DPAD_DOWN",pause=1.2)
                lib=q["frame"](f"37-banner-library-{w}x{h}",3,res)
                # Some devices move to footer before the grid. Bounded second
                # key press uses actual D-pad behavior, not a bypassed view.
                header=lib.crop((round(w*.025),round(h*.01),round(w*.35),round(h*.075)))
                text=q["ocr_img"](header.resize((header.width*2,header.height*2)),f"37-banner-library-title-{w}x{h}",lang="rus",psm="7")
                if "приложения" not in text:
                    q["press"]("DPAD_DOWN",pause=1.0);lib=q["frame"](f"37-banner-library-{w}x{h}",2,res)
                lib_w=228/120;lib_h=136.8/120
                lib_x=(16-step*5-lib_w)/2
                patches["library"]=[(lib_x+i*step,205/120,lib_w,lib_h) for i in range(2)]
                result={}
                for view,rects in patches.items():
                    src=lib if view=="library" else im
                    result[view]=[_banner_stats(src,rect) for rect in rects]
                report[f"{w}x{h}"]=result
                (Path(q["OUT"])/"37-banner-pixel-clip.json").write_text(json.dumps(report,indent=2))
                for view,records in result.items():
                    for i,r in enumerate(records):
                        _require(q,sum(r["cornerMagentaCounts"])==0,f"{view}/{res}/{i}: banner extends into rounded corner: {r}")
                        _require(q,min(r["leftMarkerPixels"],r["rightMarkerPixels"],r["centerMarkerPixels"])>=12,
                                 f"{view}/{res}/{i}: native banner edge or center marker cropped/missing: {r}")
    finally:
        for p in packages:
            try:q["run"]("adb","uninstall",p)
            except Exception:pass
        _size(q,1280,720);f.restore()
