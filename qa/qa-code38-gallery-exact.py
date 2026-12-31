#!/usr/bin/env python3
"""Read-only visual diagnostic for the exact signed candidate. Not a release gate."""
import runpy,os,hashlib
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code38-release-desktop.py")))
q["req"](q["shell"]("getprop","ro.kernel.qemu")=="1","Disposable emulator only")
q["req"](hashlib.sha256(q["APK"].read_bytes()).hexdigest()==os.environ["QA_EXACT_SHA"],"Different signed APK")
q["migration"]()
from qa_code38_widget_gallery import capture_gallery
capture_gallery(q)
print("DIAGNOSTIC ONLY: gallery captured, not an approval or release gate")
