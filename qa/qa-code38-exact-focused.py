#!/usr/bin/env python3
"""Exact signed APK continuation. Each native scenario starts fresh and
runs the real code37->38 signed upgrade before its own feature gate."""
import runpy,os,hashlib,json,re,time
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code38-release-desktop.py")))
try:
    q["req"](q["shell"]("getprop","ro.kernel.qemu")=="1","Disposable emulator only")
    q["req"](hashlib.sha256(q["APK"].read_bytes()).hexdigest()==os.environ["QA_EXACT_SHA"],"Different signed APK")
    q["migration"]()
    mode=os.environ["SCENARIO"]
    if mode=="appearance":
        from qa_code38_appearance import verify_appearance
        verify_appearance(q)
    elif mode=="widgets":
        from qa_code38_widgets import verify_widgets
        verify_widgets(q)
    elif mode.startswith("editor-"):
        from qa_code38_editor import verify_editor
        w,h=(1280,720) if mode=="editor-720" else (1920,1080)
        q["shell"]("wm","size",f"{w}x{h}")
        q["shell"]("wm","density","160" if h==720 else "240")
        time.sleep(3)
        verify_editor(q)
    elif mode=="apps":
        from qa_code38_apps import verify_apps
        verify_apps(q)
        from qa_code38_banner_edges import verify_edge_banners
        verify_edge_banners(q)
    else:raise RuntimeError(mode)
    for w,h in ((1280,720),(1920,1080)):
        q["shell"]("wm","size",f"{w}x{h}")
        q["shell"]("wm","density","160" if w==1280 else "240")
        time.sleep(3)
        q["frame"](f"38-{mode}-clean-home-{w}x{h}",1,(w,h))
        record=q["shell"]("dumpsys","meminfo",q["PKG"])
        (q["OUT"]/f"38-{mode}-pss-{w}x{h}.txt").write_text(record)
        q["req"](re.search(r"TOTAL PSS:\s*(\d+)",record) is not None,"Missing PSS measurement")
    crashes=q["run"]("adb","logcat","-d","-b","crash").decode(errors="replace").splitlines()
    q["req"](not any(q["PKG"] in line for line in crashes),"Launcher crash")
    log=q["run"]("adb","logcat","-d").decode(errors="replace")
    q["req"](f"ANR in {q['PKG']}" not in log,"Launcher ANR")
    (q["OUT"]/"code38-exact-evidence.json").write_text(json.dumps({"scenario":mode,"apk":hashlib.sha256(q["APK"].read_bytes()).hexdigest(),"migration":True,"noCrashANR":True,"home":q["current_home"]()},indent=2))
except Exception:
    q["save_failure_diagnostics"]()
    raise
