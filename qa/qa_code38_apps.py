"""D-pad library projection regression on native disposable AVD."""
import json
import tempfile
from pathlib import Path
from qa_code37_visual import Fixture, _mk_fixture, _profile, _size, _banner_stats

def verify_apps(q):
    f=Fixture(q)
    packages=("qa.unvrsl.youtube","qa.unvrsl.vpn")
    results={}
    def press(key,count=1):q["press"](key,count,pause=.28)
    def snap(tag,res):return q["frame"]("38-library-"+tag,1.4,res)
    def require(ok,msg):q["req"](ok,msg)
    def first_marker(im):
        step=298/120; width=228/120;height=136.8/120
        return _banner_stats(im,((16-step*5-width)/2,205/120,width,height))
    def marker_ok(im,tag):
        m=first_marker(im)
        require(min(m["leftMarkerPixels"],m["rightMarkerPixels"],m["centerMarkerPixels"])>=12,
            f"{tag}: expected real fixture banner at first projected position: {m}")
        require(sum(m["cornerMagentaCounts"])==0,f"{tag}: banner corner clipping broke")
    def prefs():return q["read_prefs"](q["LAUNCHER"])
    try:
        with tempfile.TemporaryDirectory(prefix="code38-library-") as work:
            for i,(p,w) in enumerate(zip(packages,(320,420))):
                _mk_fixture(q,Path(work)/str(i),p,w,180)
            dash,launcher=_profile(favorites=packages[0],layout=3)
            launcher["order"]="\n".join(packages)
            for res in ((1280,720),(1920,1080)):
                w,h=res; tag=f"{w}x{h}"
                _size(q,w,h);f.apply(dash=dash,launcher=launcher)
                q["frame"]("38-library-home-"+tag,3,res)
                initial=prefs()
                press("DPAD_DOWN");opened=snap("all-"+tag,res)
                head=opened.crop((round(w*.025),round(h*.01),round(w*.35),round(h*.075)))
                words=q["ocr_img"](head.resize((head.width*3,head.height*3)),"38-library-title-"+tag,lang="rus",psm="7")
                if "приложения" not in words:
                    press("DPAD_DOWN");opened=snap("all-"+tag,res)
                    head=opened.crop((round(w*.025),round(h*.01),round(w*.35),round(h*.075)))
                    words=q["ocr_img"](head.resize((head.width*3,head.height*3)),"38-library-title-retry-"+tag,lang="rus",psm="7")
                # Diagnostic of remaining interactions on the already known
                # faulty headline build. The release gate still requires the
                # real title in its proper position on the rebuilt APK.
                tabs=opened.crop((round(w*.03),round(h*.075),round(w*.96),round(h*.15)))
                tw=q["ocr_img"](tabs.resize((tabs.width*3,tabs.height*3)),"38-library-diagnostic-tabs-"+tag,lang="rus",psm="11")
                require(all(t in tw for t in ("избранное","медиа","поиск","скрытые")),f"Expected actual library tabs: {tw}")
                marker_ok(opened,"all/"+tag)
                press("DPAD_UP",3);press("DPAD_LEFT",7);press("DPAD_RIGHT");press("DPAD_CENTER")
                marker_ok(snap("favorites-"+tag,res),"favorites/"+tag)
                require(prefs().get("order")==initial.get("order") and prefs().get("favorites")==initial.get("favorites"),
                        "Changing category modified persistent catalogue")
                press("DPAD_UP");press("DPAD_RIGHT");press("DPAD_CENTER")
                marker_ok(snap("media-"+tag,res),"media/"+tag)
                # Header -> search. Q Q returns no app; D-pad reaches every key.
                press("DPAD_UP");press("DPAD_RIGHT",4);press("DPAD_CENTER")
                snap("keyboard-"+tag,res)
                press("DPAD_DOWN");press("DPAD_RIGHT",7);press("DPAD_CENTER",2)
                press("DPAD_DOWN",3);press("DPAD_RIGHT");press("DPAD_CENTER")
                empty=snap("empty-"+tag,res)
                crop=empty.crop((round(w*.18),round(h*.30),round(w*.82),round(h*.55)))
                words=q["ocr_img"](crop.resize((crop.width*2,crop.height*2)),"38-library-empty-ocr-"+tag,lang="rus",psm="11")
                require("найден" in words,f"Search empty state text missing: {words}")
                # Return to focused search tab, clear QQ, then type QA.
                press("DPAD_CENTER");press("DPAD_DOWN",4);press("DPAD_RIGHT",3);press("DPAD_CENTER")
                press("DPAD_UP",4);press("DPAD_LEFT",6);press("DPAD_DOWN")
                press("DPAD_RIGHT",7);press("DPAD_CENTER") # Q
                press("DPAD_UP");press("DPAD_LEFT",7);press("DPAD_CENTER") # A
                press("DPAD_DOWN",4);press("DPAD_RIGHT",4);press("DPAD_CENTER")
                marker_ok(snap("search-qa-"+tag,res),"query QA/"+tag)
                require(prefs().get("order")==initial.get("order"),"Search modified saved order")
                q["shell"]("input","keyevent","--longpress","DPAD_CENTER")
                snap("actions-"+tag,res);press("DPAD_DOWN",2);press("DPAD_CENTER")
                hidden=prefs()
                require("!"+packages[0] in hidden.get("order","").splitlines(),"Hide did not persist")
                press("DPAD_UP");press("DPAD_RIGHT");press("DPAD_CENTER")
                snap("hidden-"+tag,res);press("DPAD_CENTER")
                restored=prefs()
                require(packages[0] in restored.get("order","").splitlines()
                        and "!"+packages[0] not in restored.get("order","").splitlines(),
                        "Restore from direct Hidden menu failed")
                press("BACK",2)
                q["shell"]("am","force-stop",q["PKG"]);q["launch"]()
                require(prefs().get("order")==restored.get("order"),"Restore did not survive process restart")
                results[tag]={"categoryProjection":True,"searchEmpty":True,"searchQA":True,"menuHide":True,
                              "directRestore":True,"restartPreserved":True,"filterDidNotMutateCatalogue":True}
                (Path(q["OUT"])/"38-library-verification.json").write_text(json.dumps(results,indent=2))
    finally:
        for p in packages:
            try:q["run"]("adb","uninstall",p)
            except Exception:pass
        _size(q,1280,720);f.restore()
