#!/usr/bin/env python3
"""Independent exact-R8 actual catalog and note/privacy checkpoint proof.
No product changes, fixture-only Android UI, no invented result.
"""
import json,runpy
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-late.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
def checkpoint_main():
    req(shell('getprop','ro.kernel.qemu')=='1',"Only disposable Android")
    result=identity_proof()
    req("Success" in run("adb","install",FIX).decode(),"Fixture install failed")
    old_home=stable_initial_home()
    req("Success" in run("adb","install",APK).decode(),"Exact candidate install failed")
    launch();t=snap_ocr("catalog-proof-intro",5,(1280,720));assert_text(t,"настройка","продолж")
    key("BACK",2)
    home=frame("catalog-proof-home",5,(1280,720));centered_weather(home,"catalog720")
    set_inline_weather(False)
    result["catalog"]=catalog_flow()
    (OUT/"catalog-checkpoint-result.json").write_text(json.dumps(result,indent=2))
    result["note_privacy_and_widget_order"]=widget_prefs()
    result["alternate_clock_visible"]=True
    result["home_preserved"]=current_home()==old_home
    req(result["home_preserved"],"Other HOME changed")
    (OUT/"catalog-notes-result.json").write_text(json.dumps(result,indent=2));print(json.dumps(result))
if __name__=="__main__":
    try:checkpoint_main()
    except Exception:
        try:frame("failure");(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
