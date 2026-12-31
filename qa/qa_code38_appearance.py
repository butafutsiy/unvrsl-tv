"""Code38 actual appearance selector and D-pad responsiveness evidence."""
from pathlib import Path
import json, time

def verify_appearance(q):
    from qa_code38_visual import Fixture,_profile,_size,_require
    f=Fixture(q); out=Path(q["OUT"]); report={}
    try:
        for res in ((1280,720),(1920,1080)):
            w,h=res; _size(q,*res); dash,launcher=_profile()
            dash.update({"clock_style":0,"glass_material":0,"widget_glass_style":0})
            f.apply(dash=dash,launcher=launcher)
            q["panel"]()
            # Root: 工作 desktop, widgets, clocks. D-pad action uses production path.
            q["press"]("DPAD_DOWN",2,pause=.25)
            q["press"]("DPAD_CENTER",pause=.8)
            text=q["snap_ocr"](f"38-clock-picker-{w}x{h}",1,res)
            _require(q,"стиль часов" in text and "размер часов" in text,f"Clock page not visible: {text}")
            q["press"]("DPAD_DOWN")
            for style in (1,2,3):
                q["press"]("DPAD_RIGHT",pause=.35)
                _require(q,int(q["read_prefs"](q["DASH"]).get("clock_style","0"))==style,"Clock selection failed")
                q["frame"](f"38-clock-style-{style}-{w}x{h}",.5,res)
            q["press"]("DPAD_LEFT",pause=.35)
            _require(q,int(q["read_prefs"](q["DASH"]).get("clock_style","0"))==2,"Clock predecessor failed")
            q["press"]("BACK")
            q["press"]("DPAD_CENTER",pause=.8)
            _require(q,"стиль часов" in q["snap_ocr"](f"38-clock-retained-focus-{w}x{h}",.5,res),"Back did not retain Clock shortcut")
            q["shell"]("am","force-stop",q["PKG"]);q["launch"]()
            _require(q,int(q["read_prefs"](q["DASH"]).get("clock_style","0"))==2,"Clock selection lost on restart")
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
            report[f"{w}x{h}"]={"clockStyleCycle":True,"backFocus":True,"restartPersistence":True,"remoteSequenceSec":elapsed,"avdOnly":True}
        (out/"38-appearance-responsiveness.json").write_text(json.dumps(report,indent=2))
    finally:
        _size(q,1280,720);f.restore()
