"""Code38 actual appearance selector and D-pad responsiveness evidence."""
from pathlib import Path
import json, time
from PIL import ImageOps

def verify_appearance(q):
    from qa_code38_visual import Fixture,_profile,_size,_require,_row_readability
    f=Fixture(q); out=Path(q["OUT"]); report={}
    try:
        for res in ((1280,720),(1920,1080)):
            w,h=res; _size(q,*res); dash,launcher=_profile()
            dash.update({"clock_style":0,"glass_material":0,"widget_glass_style":0})
            f.apply(dash=dash,launcher=launcher)
            q["panel"]()
            # Root: desktop, widgets, clocks. D-pad action uses production path.
            q["press"]("DPAD_DOWN",2,pause=.25)
            q["press"]("DPAD_CENTER",pause=.8)
            im=q["frame"](f"38-clock-picker-{w}x{h}",1,res)
            # Hyphenated rounded outline and wallpaper cause page OCR to split
            # the first row. Each actual label has a dedicated line box.
            def label(img, idx, label, tag):
                x0,y0,x1,y1=(10.81,1.34+idx*.51,13.55,1.81+idx*.51)
                crop=img.crop((round(w*x0/16),round(h*y0/9),round(w*x1/16),round(h*y1/9)))
                crop=ImageOps.expand(crop.resize((crop.width*4,crop.height*4)),border=12,fill=(25,43,65))
                result=q["ocr_img"](crop,tag,lang="rus",psm="7")
                if not all(t in result for t in label.split()):
                    for threshold in (145,165,185):
                        gray=ImageOps.grayscale(crop).point(lambda v:0 if v>=threshold else 255)
                        result=q["ocr_img"](gray,tag+str(threshold),lang="rus",psm="7")
                        if all(t in result for t in label.split()):break
                _require(q,all(t in result for t in label.split()),f"Missing actual clock label {label}: {result}")
            label(im,0,"размер часов",f"38-clock-size-{w}x{h}")
            label(im,1,"стиль часов",f"38-clock-style-label-{w}x{h}")
            q["press"]("DPAD_DOWN")
            for style in (1,2,3):
                q["press"]("DPAD_RIGHT",pause=.35)
                _require(q,int(q["read_prefs"](q["DASH"]).get("clock_style","0"))==style,"Clock selection failed")
                q["frame"](f"38-clock-style-{style}-{w}x{h}",.5,res)
            q["press"]("DPAD_LEFT",pause=.35)
            _require(q,int(q["read_prefs"](q["DASH"]).get("clock_style","0"))==2,"Clock predecessor failed")
            q["press"]("BACK")
            q["press"]("DPAD_CENTER",pause=.8)
            again=q["frame"](f"38-clock-retained-focus-{w}x{h}",.5,res)
            label(again,1,"стиль часов",f"38-clock-retained-style-{w}x{h}")
            q["shell"]("am","force-stop",q["PKG"]);q["launch"]()
            _require(q,int(q["read_prefs"](q["DASH"]).get("clock_style","0"))==2,"Clock selection lost on restart")
            # Verify frequent direct shortcut without navigating nested pages.
            q["panel"]()
            q["press"]("DPAD_DOWN",4,pause=.2)
            q["press"]("DPAD_CENTER",pause=.7)
            im=q["frame"](f"38-direct-glass-{w}x{h}",.5,res)
            for row in _row_readability(im):
                _require(q,row["labelContrast"]>=7.0 and row["valueContrast"]>=4.5,
                         f"Direct glass: distant-reading contrast insufficient {row}")
            crop=im.crop((round(w*10.30/16),round(h*.4/9),round(w*15.32/16),round(h*1.03/9)))
            words=q["ocr_img"](crop.resize((crop.width*3,crop.height*3)),f"38-direct-glass-title-{w}x{h}",lang="rus",psm="7")
            _require(q,all(t in words for t in ("стекло","интерфейсе")),f"Direct Glass shortcut did not open: {words}")
            # The material swatch heading is explicitly positioned above the
            # samples, not against a gap between them.
            label_crop=im.crop((round(w*10.32/16),round(h*3.04/9),round(w*15.05/16),round(h*3.30/9)))
            sw=q["ocr_img"](label_crop.resize((label_crop.width*4,label_crop.height*4)),f"38-glass-swatch-heading-{w}x{h}",lang="rus",psm="7")
            _require(q,all(t in sw for t in ("образцы","материалов")),f"Material preview heading clipped: {sw}")
            q["press"]("BACK",2,pause=.45)
            q["shell"]("am","force-stop",q["PKG"]);q["launch"]()
            # Observe PSS and raw frame stats without pretending emulator GPU
            # timing is a physical TCL benchmark.
            q["shell"]("dumpsys","gfxinfo",q["PKG"],"reset")
            a=time.monotonic()
            q["panel"]()
            for _ in range(3):
                q["press"]("DPAD_DOWN",pause=.10)
                q["press"]("DPAD_UP",pause=.10)
            q["press"]("BACK",pause=.3)
            elapsed=time.monotonic()-a
            (out/f"38-gfxinfo-{w}x{h}.txt").write_text(q["shell"]("dumpsys","gfxinfo",q["PKG"],"framestats"))
            (out/f"38-surfaceflinger-{w}x{h}.txt").write_text(q["shell"]("dumpsys","SurfaceFlinger","--latency"))
            # Match the reported physical TCL: Apps desktop, Crystal/Soft,
            # detailed Baikal background and the real Desktop settings list.
            d3,l3=_profile(layout=3)
            d3.update({"glass_material":3,"widget_glass_style":2})
            f.apply(dash=d3,launcher=l3)
            q["panel"]()
            q["press"]("DPAD_CENTER",pause=.85)
            desktop=q["frame"](f"38-crystal-soft-apps-settings-{w}x{h}",.7,res)
            title=desktop.crop((round(w*10.30/16),round(h*.4/9),round(w*15.32/16),round(h*1.03/9)))
            dt=q["ocr_img"](title.resize((title.width*3,title.height*3)),f"38-crystal-soft-desktop-title-{w}x{h}",lang="rus",psm="7")
            _require(q,"рабочий стол" in dt,f"Reported Desktop panel not visible: {dt}")
            q["press"]("BACK",2,pause=.4)
            report[f"{w}x{h}"]={"clockStyleCycle":True,"backFocus":True,"restartPersistence":True,"remoteSequenceSec":elapsed,"avdOnly":True,"crystalSoftDesktopScreenshot":True}
        (out/"38-appearance-responsiveness.json").write_text(json.dumps(report,indent=2))
    finally:
        _size(q,1280,720);f.restore()
