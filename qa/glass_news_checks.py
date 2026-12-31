"""Code32 native QA helper. Only call inside the disposable signed-candidate AVD.
Synthetic preferences are explicitly marked test fixtures, never user data.
No synthetic videos/headlines/images are presented as actual provider content.
"""
import json
import statistics
import struct
import time
import xml.etree.ElementTree as ET


# Fixed regions outside the widget slot: the QA fixture always uses Baikal,
# title at upper left and the same two real apps in the Dock. They also reveal
# a partially entered launcher (dim global overlay, Dock below the canvas).
_HOME_REGIONS=((.31,.73,.69,.91),(.73,.40,.96,.58),(.015,.01,.16,.09))


def home_material_delta(a,b):
    if a.size!=b.size:return float("inf")
    w,h=a.size
    diffs=[]
    for x1,y1,x2,y2 in _HOME_REGIONS:
        points=[max(abs(v-k) for v,k in zip(a.getpixel((x,y)),b.getpixel((x,y))))
                for x in range(int(x1*w),int(x2*w),max(1,w//400))
                for y in range(int(y1*h),int(y2*h),max(1,h//240))]
        diffs.append(statistics.median(points))
    return max(diffs)


def home_entrance_complete(im):
    w,h=im.size;u=min(w/16,h/9)
    logo=im.crop(tuple(map(round,(.25*u,.15*u,2.4*u,.65*u))))
    dock=im.crop(tuple(map(round,(w*.31,h*.73,w*.69,h*.91))))
    # In real code32 evidence the fully entered 720p frame contains 920
    # bright logo pixels and 6784 bright Dock pixels; the failed intermediate
    # normal-mode frame has zero in both. Require visible logo and Dock with
    # ample margin, then require a second stable frame.
    return (sum(1 for px in logo.getdata() if min(px)>170)>=.025*u*u
        and sum(1 for px in dock.getdata() if min(px)>170)>=.15*u*u)


def calendar_month_crop(im,rect):
    x,y,cw,ch=rect;w,h=im.size;u=min(w/16,h/9)
    # Actual M calendar now places the month in the top-right of its
    # 38%-wide left summary. The original raw 720 image has the complete
    # month at x251..315, y207..219; the old bottom crop read event status.
    # Preserve the exact Cyrillic month requirement and exclude the grid.
    crop=im.crop(tuple(map(round,(x+cw*.24,y+ch*.035,x+cw*.42,y+ch*.27))))
    from PIL import Image
    return crop.resize((crop.width*3,crop.height*3),Image.Resampling.LANCZOS)


def check_glass_and_news(q):
    shell,run,req=q["shell"],q["run"],q["req"]
    frame,press,launch=q["frame"],q["press"],q["launch"]
    read_prefs,fixture_root=q["read_prefs"],q["fixture_root"]
    snap_ocr,assert_text=q["snap_ocr"],q["assert_text"]
    pkg,out,dash,launcher=q["PKG"],q["OUT"],q["DASH"],q["LAUNCHER"]
    req(shell("getprop","ro.kernel.qemu")=="1","News/glass QA requires a disposable emulator")

    def seed_widget(widget,slot=8,synthetic_preview=False):
        shell("am","force-stop",pkg)
        with fixture_root() as (privileged,read):
            prefix=f"/data/user/0/{pkg}"
            owner=privileged("stat","-c","%u",prefix)
            def update(name,values):
                path=f"{prefix}/shared_prefs/{name}.xml"
                tree=ET.fromstring(read(path))
                for field,(kind,value) in values.items():
                    for old in list(tree):
                        if old.get("name")==field:tree.remove(old)
                    entry=ET.SubElement(tree,kind,name=field)
                    if kind=="string":entry.text=value
                    else:entry.set("value",value)
                scratch=out/"synthetic-code32-glass-news.xml"
                scratch.write_bytes(ET.tostring(tree,encoding="utf-8",xml_declaration=True))
                remote="/data/local/tmp/code32-glass-news.xml"
                run("adb","push",scratch,remote)
                privileged("cp",remote,path)
                privileged("chown",f"{owner}:{owner}",path)
                privileged("chmod","600",path)
                privileged("restorecon",path)
                privileged("rm",remote)
                scratch.unlink()
            update(launcher,{"wall":("boolean","true"),"baikal":("boolean","true"),"phoneWall":("boolean","false"),
                             "local":("boolean","false"),"clock":("boolean","true")})
            values={
                "desktop_layout":("int","2"),"grid_preset":("int","5"),
                "clock_position":("int","8"),"center_clock":("boolean","false"),
                "center_weather":("boolean","false"),"widget_ink_mode":("int","0"),
                "widget_glass_style":("int","0"),"vpn_placement":("int","0"),
                "order":("string",widget),"grid_cells":("string",f"{widget}={slot}"),
                "note":("string","QA Glass"),"note_preview":("boolean","true"),
                "media_consent":("boolean","false")
            }
            for wid in ("notes","weather","rates","news","spotify","calendar","media"):
                values["show_"+wid]=("boolean","true" if wid==widget else "false")
            if widget=="news":
                # Empty, synthetic cache: exercise real source selection even
                # when the CI emulator cannot reach Russia-based providers.
                values.update({"news_source":("int","0"),"data_news":("string","{}"),
                               **{f"data_news_{i}":("string","{}") for i in range(4)}})
            if not synthetic_preview:
                privileged("rm","-f",prefix+"/files/news-preview-v1.bin",prefix+"/files/news-preview-v1.bin.new",prefix+"/files/news-preview-v1.bin.bak")
            if synthetic_preview:
                req(widget=="news","Preview fixture must be the news widget")
                # A deterministic, visibly synthetic thumbnail exercises the
                # same private persistent cache used by the real RSS pipeline.
                # It must never be shown in production or labeled as a video.
                link="https://vc.ru/hr/123456-qa-synthetic-preview"
                image="https://leonardo.osnova.io/7bca1950-ffda-567f-b8db-638a50408943/-/resize/400/"
                received=int(shell("date","+%s"))*1000
                packet={"received":received,"source":"vc.ru · RSS","items":[
                    {"title":"QA synthetic preview","link":link,"pubDate":"","image":image}]}
                values.update({"news_source":("int","3"),"data_news":("string",json.dumps(packet,ensure_ascii=False))})
                key=("3|"+link+"|"+image).encode("ascii")
                pixels=[0xffe628a4 if x<96 else 0xff20d8d1 for y in range(108) for x in range(192)]
                blob=struct.pack(">IH",0x55564e31,len(key))+key+struct.pack(">20736I",*pixels)
                scratch=out/"synthetic-code32-preview.bin"
                scratch.write_bytes(blob)
                folder=prefix+"/files"; target=folder+"/news-preview-v1.bin"
                privileged("mkdir","-p",folder)
                privileged("chown",f"{owner}:{owner}",folder)
                remote="/data/local/tmp/code32-preview.bin"
                run("adb","push",scratch,remote)
                privileged("cp",remote,target)
                privileged("chown",f"{owner}:{owner}",target)
                privileged("chmod","600",target)
                privileged("restorecon",target)
                privileged("rm",remote)
                scratch.unlink()
            update(dash,values)
        launch()
        req(read_prefs(dash).get("order")==widget,"Fixture widget order mismatch")

    def rect(w,h,code=8):
        u=min(w/16,h/9)
        x,y,shape=code&3,(code>>2)&1,code>>3
        sw,sh=((1,1),(2,1),(2,2),(3,2),(4,1))[shape]
        cw=(w-2*1.42*u-3*.18*u)/4
        ch=(5.42*u-2.42*u-.18*u)/2
        return 1.42*u+x*(cw+.18*u),2.42*u+y*(ch+.18*u),sw*cw+(sw-1)*.18*u,sh*ch+(sh-1)*.18*u

    def settled_home(name,size=None):
        last=None
        for attempt in range(12):
            if not q["fg"](pkg):
                last=None;time.sleep(.8);continue
            probe_name=name+"-settle-probe"
            current=frame(probe_name,.85,size)
            if home_entrance_complete(current) and q["fg"](pkg):
                if last is not None and home_material_delta(last,current)<=3:
                    # Preserve the actual last screencap bytes as evidence.
                    (out/(probe_name+".png")).replace(out/(name+".png"))
                    return current
                last=current
            else:
                last=None
        raise RuntimeError("Launcher did not settle with visible Dock and logo: "+name)

    evidence={}
    # Compare identical geometry over the same wallpaper after layout settles.
    # A robust median over sparse interior points excludes text differences;
    # neither border nor any pixel equality is used as the test criterion.
    for w,h in ((1280,720),(1920,1080)):
        shell("wm","size",f"{w}x{h}")
        shell("wm","density","160" if w==1280 else "240")
        time.sleep(3)
        seed_widget("notes")
        notes=settled_home(f"glass-note-{w}x{h}",(w,h))
        seed_widget("calendar")
        calendar=settled_home(f"glass-calendar-{w}x{h}",(w,h))
        outside=home_material_delta(notes,calendar)
        req(outside<=3,f"Glass fixture states differ outside the widget at {w}x{h}: {outside}")
        x,y,cw,ch=rect(w,h)
        diffs=[]
        for i in range(1,36):
            for j in range(1,18):
                p=(round(x+cw*(.06+i*.88/36)),round(y+ch*(.06+j*.88/18)))
                a,b=notes.getpixel(p),calendar.getpixel(p)
                # Ignore nearly-white glyphs and strongly red date accent.
                if (min(a)>175 or min(b)>175 or
                    a[0]>a[1]+35 and a[0]>a[2]+35 or b[0]>b[1]+35 and b[0]>b[2]+35):
                    continue
                diffs.append(max(abs(v-k) for v,k in zip(a,b)))
        req(len(diffs)>=100,"Insufficient material samples")
        med=statistics.median(diffs)
        req(med<=18,f"Calendar material differs from notes at {w}x{h}: median RGB max delta {med}")
        evidence[f"shared-material-{w}x{h}"]={"samples":len(diffs),"medianRgbMaxDelta":med,"outsideWidgetDelta":outside}
        # Preserve legibility of the calendar over exactly this wallpaper.
        month=calendar_month_crop(calendar,(x,y,cw,ch))
        month_text=q["ocr_img"](month,f"glass-calendar-legibility-{w}x{h}",lang="rus",psm="7")
        months=("январь","февраль","март","апрель","май","июнь","июль","август","сентябрь","октябрь","ноябрь","декабрь")
        expected_month=months[int(shell("date","+%m"))-1]
        if expected_month not in month_text:
            gray=month.convert("L")
            for threshold in (162,192):
                month_text+=" "+q["ocr_img"](gray.point(lambda v:0 if v>threshold else 255),
                    f"glass-calendar-legibility-{w}x{h}-isolated-{threshold}",lang="rus",psm="7")
        assert_text(month_text,expected_month)

    # Inspect rendered rows on real native settings pages. Icon crops avoid
    # cell outlines and labels; count a small number of light stroke pixels.
    def check_icon(im,list_top,position,name):
        w,h=im.size;u=min(w/16,h/9)
        x=(16-5.90+.17+.14)*u
        y=(.30+list_top+position*.51+(.47-.25)/2)*u
        region=im.crop(tuple(map(round,(x,y,x+.25*u,y+.25*u))))
        region.save(out/(name+".png"))
        visible=sum(1 for pixel in region.getdata() if min(pixel)>150)
        req(visible>=max(5,int(u*u*.001)),f"Missing rendered menu icon: {name}")
        evidence[name]={"lightPixels":visible}

    # Fresh process starts on Dock. Existing q helpers navigate without
    # guessing screen coordinates and verify actual settings page labels.
    seed_widget("notes")
    settled_home("before-settings-desktop")
    q["desktop_page"]()
    im=frame("settings-desktop-icons",1)
    # Title row is now after Editor, Add widget, Clock, Glass and Favorites.
    # Inspect the actual icon of the sixth settings destination.
    check_icon(im,1.88,5,"settings-dock-title-icon")
    press("BACK",2,pause=.4)
    seed_widget("notes")
    settled_home("before-settings-wallpaper")
    q["panel"]()
    press("DPAD_DOWN",3)
    press("DPAD_CENTER",pause=.9)
    assert_text(snap_ocr("settings-wallpaper-icons"),"обои","выбрать с диска")
    im=frame("settings-wallpaper-icons-rendered",1)
    # Eight visible rows for the fixture's selected Baikal source.
    for pos,label in enumerate(("wall-enabled","top-shelf","wall-source","baikal","wall-pick","wall-category","wall-interval","wall-dim")):
        check_icon(im,1.04,pos,"settings-icon-"+label)

    # Verify a real rendered thumbnail path without assuming internet works.
    seed_widget("news",16,synthetic_preview=True)
    settled_home("before-news-preview")
    visible=False
    for attempt in range(8):
        im=frame("news-vc-synthetic-thumbnail",1)
        w,h=im.size;u=min(w/16,h/9)
        x,y,cw,ch=rect(w,h,16)
        art=im.crop(tuple(map(round,(x+.23*u,y+.56*u,x+1.71*u,y+1.40*u))))
        colors=list(art.getdata())
        magenta=sum(r>180 and r>g+80 and b>g+50 for r,g,b in colors)
        aqua=sum(g>130 and b>130 and min(g,b)>r+60 for r,g,b in colors)
        if min(magenta,aqua)>max(20,int(u*u*.02)):
            visible=True
            art.save(out/"news-vc-synthetic-thumbnail-crop.png")
            evidence["synthetic-vc-preview"]={"magentaPixels":magenta,"aquaPixels":aqua}
            break
    req(visible,"Cached vc.ru QA preview did not render on the news widget")

    # Real remote-navigation path to news source, no canned recommendations.
    seed_widget("news",16)
    settled_home("before-news-source-selection")
    press("DPAD_UP",pause=.6)
    press("DPAD_CENTER",pause=1.1)
    assert_text(snap_ocr("news-source-settings-start"),"новости","формат карточки")
    # Row 0 show; rows 1–3 grid size/x/y; row 4 format; row 5 source.
    press("DPAD_DOWN",5)
    sources=("Хабр","Лента.ру","DTF","vc.ru")
    for idx in (1,2,3,2,3,0):
        current=int(read_prefs(dash).get("news_source","0"))
        direction="DPAD_LEFT" if idx==(current-1)%4 else "DPAD_RIGHT"
        press(direction,pause=.7)
        req(int(read_prefs(dash).get("news_source","-1"))==idx,"D-pad did not select RSS source "+sources[idx])
        # Screenshots evidence source choices, independently of feed availability.
        frame(f"news-source-{idx}-{time.monotonic_ns()}",.6)
    evidence["rss-selection"]={"checked":list(sources),"forwardBackwardWrap":True,
                              "feedAndPreviewParsing":"separate deterministic and live-source JVM tests"}
    (out/"glass-news-native.json").write_text(json.dumps(evidence,ensure_ascii=False,indent=2))
    print("Native glass/news checks passed",json.dumps(evidence,ensure_ascii=False))
