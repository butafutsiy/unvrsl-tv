#!/usr/bin/env python3
"""Test signed code38->39 on a disposable Android TV emulator."""
import hashlib
import json
import os
from pathlib import Path
import runpy

from PIL import ImageStat

from qa_code38_apps import verify_apps

q = runpy.run_path(str(Path(__file__).with_name("qa-code38-release-desktop.py")))


def opaque_settings():
    """Open the real personalization page and switch modes with the remote."""
    press, frame, require = q["press"], q["frame"], q["req"]
    shell, ocr = q["shell"], q["ocr_img"]
    launch, prefs = q["launch"], q["read_prefs"]
    expected = (24, 33, 46)
    for w, h in ((1280, 720), (1920, 1080)):
        size = f"{w}x{h}"
        shell("wm", "size", size)
        shell("wm", "density", "160" if h == 720 else "240")
        shell("am", "force-stop", q["PKG"])
        launch()
        q["desktop_page"]()
        press("DPAD_DOWN", 2)
        press("DPAD_CENTER", pause=.85)
        before = prefs(q["DASH"])
        press("DPAD_CENTER", pause=.85)
        require(prefs(q["LAUNCHER"]).get("glass") == "false",
                "The first Appearance action did not enable opaque mode")
        im = frame(f"39-opaque-settings-{size}", 1.1, (w, h))
        u = h / 9
        box = tuple(round(n * u) for n in (11.2, 1.32, 15.37, 2.04))
        label = im.crop(box)
        words = ocr(label.resize((label.width * 4, label.height * 4)),
                    f"39-opaque-row-{size}", lang="rus", psm="7")
        require("без" in words and "стекла" in words,
                f"Opaque mode label is missing: {words}")
        blank = im.crop(tuple(round(n * u) for n in (11.3, 3.8, 14.7, 4.9)))
        median = ImageStat.Stat(blank).median
        require(max(abs(a - b) for a, b in zip(median, expected)) <= 8,
                f"Settings panel is not opaque in {size}: {median}")
        press("BACK", 3)
        frame(f"39-opaque-home-{size}", 1.1, (w, h))
        shell("am", "force-stop", q["PKG"])
        launch()
        require(prefs(q["LAUNCHER"]).get("glass") == "false",
                "Opaque mode did not survive process restart")
        q["desktop_page"]()
        press("DPAD_DOWN", 2)
        press("DPAD_CENTER", pause=.85)
        press("DPAD_CENTER", pause=.85)
        require(prefs(q["LAUNCHER"]).get("glass") == "true",
                "Glass could not be restored")
        after = prefs(q["DASH"])
        for key in ("glass_material", "widget_glass_style", "note", "desktop_layout"):
            require(before.get(key) == after.get(key), f"Surface change modified {key}")
        frame(f"39-glass-restored-{size}", 1.1, (w, h))
        press("BACK", 3)


def main():
    require, shell, run = q["req"], q["shell"], q["run"]
    require(shell("getprop", "ro.kernel.qemu") == "1", "Disposable emulator required")
    digest = hashlib.sha256(q["APK"].read_bytes()).hexdigest()
    require(digest == os.environ["QA_EXACT_SHA"], "Wrong signed APK")
    q["migration"]()
    opaque_settings()
    verify_apps(q)
    memory = {}
    for w, h in ((1280, 720), (1920, 1080)):
        size = f"{w}x{h}"
        shell("wm", "size", size)
        shell("wm", "density", "160" if h == 720 else "240")
        q["frame"](f"39-final-home-{size}", 1.1, (w, h))
        stats = shell("dumpsys", "meminfo", q["PKG"])
        line = next(line for line in stats.splitlines() if "TOTAL PSS:" in line)
        memory[size] = int(line.split("TOTAL PSS:", 1)[1].split()[0])
    require(q["PKG"] not in run("adb", "logcat", "-d", "-b", "crash").decode(errors="replace"),
            "Launcher crash")
    require(f"ANR in {q['PKG']}" not in run("adb", "logcat", "-d").decode(errors="replace"),
            "Launcher ANR")
    (q["OUT"] / "evidence.json").write_text(json.dumps({
        "apk": digest, "pss_kib": memory, "home": q["current_home"](),
        "opaque_settings": True, "flat_app_catalogue": True,
    }, indent=2))


if __name__ == "__main__":
    try:
        main()
    except Exception:
        q["save_failure_diagnostics"]()
        raise
