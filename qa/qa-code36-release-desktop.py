#!/usr/bin/env python3
"""Signed OTA migration and desktop smoke test on a fresh disposable AVD."""
import hashlib
from contextlib import contextmanager
import json
import os
import runpy
import time
import xml.etree.ElementTree as ET
from pathlib import Path

q = runpy.run_path(str(Path(__file__).with_name("qa-code25-native.py")))
globals().update({name: value for name, value in q.items() if not name.startswith("__")})
DASH = "unvrsl_dashboard_v1"
LAUNCHER = "unvrsl_altvos_v040"
def snap_ocr(name,wait=1.5,size=None):
    im=frame(name,wait,size)
    words=ocr_img(im,name)
    panel_tags=("launcher-settings-","desktop-settings-","wallpaper-settings","media-settings-from-remote")
    if name.startswith(panel_tags):
        w,h=im.size
        pane=im.crop((round(w*.668),round(h*.135),round(w*.958),round(h*.69)))
        words+=" "+ocr_img(pane.resize((pane.width*3,pane.height*3)),name+"-labels",lang="rus+eng",psm="11")
    if name.startswith("launcher-settings-"):
        w,h=im.size
        for y in (108,214,293):
            row=im.crop(tuple(round(v*w/1280) for v in (848,y,1098,y+28)))
            words+=" "+ocr_img(row.resize((900,100)),name+"-line-"+str(y),lang="rus",psm="7")
    return words

BASE32 = Path(os.environ["QA_BASE32"])
SHA32 = "01992a1189f11a9893224209f6cc9aad79a0f3db1bd97d30aaaa768cc2f39650"
NOTE = "ReleaseUpgradeNote33"

def launch():
    # Request the activity without blocking on Activity Manager's launch waiter.
    # Require the launcher to actually resume before taking any screenshots.
    output = adb_short("shell", "am", "start", "-n", ALIAS, timeout=30).decode()
    req("Error" not in output and "Exception" not in output, output)
    for _ in range(35):
        activities = adb_short("shell", "dumpsys", "activity", "activities", timeout=10).decode()
        if any(PKG + "/" in line for line in activities.splitlines()
               if "mResumedActivity:" in line or "topResumedActivity=" in line):
            return
        time.sleep(.8)
    raise RuntimeError("Launcher did not resume after am start: " + output)

def save_failure_diagnostics():
    commands = {
        "failure-activities.txt": ("shell", "dumpsys", "activity", "activities"),
        "failure-logcat.txt": ("logcat", "-d", "-t", "1500"),
    }
    for filename, command in commands.items():
        try:
            (OUT / filename).write_bytes(adb_short(*command, timeout=8))
        except (sp.SubprocessError, OSError) as exc:
            print(f"Could not capture {filename}: {exc}")

def press(symbol, count=1, pause=.32):
    for _ in range(count):
        key(symbol, pause)

def fixture_adbd_uid(want):
    # AVD's adbd explicitly restarts its transport; a nonzero root/unroot
    # reply is not proof the switch failed. Wait for the actual shell UID.
    action = "root" if want == "0" else "unroot"
    for attempt in range(3):
        try:
            adb_short(action, timeout=20)
        except (sp.TimeoutExpired, sp.CalledProcessError) as exc:
            print(f"Fixture {action} transport reply: {exc}")
        try:
            adb_uid(want)
            return
        except RuntimeError:
            if attempt == 2:
                raise
            try:
                adb_short("reconnect", timeout=10)
            except (sp.TimeoutExpired, sp.CalledProcessError):
                pass

@contextmanager
def fixture_root():
    # An individual su command avoids restarting the ADB connection at all.
    # Only use this for synthetic preferences on the disposable emulator.
    req(shell("getprop", "ro.kernel.qemu") == "1", "Disposable emulator required")
    adb_uid("2000")
    try:
        use_su = adb_short("shell", "su", "0", "id", "-u", timeout=8).strip() == b"0"
    except (sp.TimeoutExpired, sp.CalledProcessError):
        use_su = False
    if use_su:
        def privileged(*args):
            return adb_short("shell", "su", "0", *args, timeout=30).decode().strip()
        def read(path):
            return adb_short("exec-out", "su", "0", "cat", path, timeout=30)
        try:
            yield privileged, read
        finally:
            adb_uid("2000")
    else:
        try:
            fixture_adbd_uid("0")
            yield shell, lambda path: adb_short("exec-out", "cat", path, timeout=30)
        finally:
            fixture_adbd_uid("2000")

def seed_baseline(baikal=False):
    """Only on this disposable AVD. Seed known prefs before the signed upgrade."""
    shell("am", "force-stop", PKG)
    with fixture_root() as (privileged, read):
        prefix = f"/data/user/0/{PKG}"
        owner = privileged("stat", "-c", "%u", prefix)
        folder = f"{prefix}/shared_prefs"
        privileged("mkdir", "-p", folder)
        privileged("chown", f"{owner}:{owner}", folder)
        packages = privileged("pm", "list", "packages")
        component = next((p for p in ("com.google.android.deskclock", "com.android.deskclock",
                                     "com.android.traceur", "com.android.chrome")
                          if f"package:{p}\n" in packages + "\n"), None)
        req(component is not None, "No test app for the real dock")
        favorites = f"{component}\n{PKG}.settings"

        def update(name, settings):
            path = f"{folder}/{name}.xml"
            if name + ".xml" in privileged("ls", "-1", folder).splitlines():
                tree = ET.fromstring(read(path))
            else:
                tree = ET.Element("map")
            for field, (kind, value) in settings.items():
                for old in list(tree):
                    if old.get("name") == field:
                        tree.remove(old)
                entry = ET.SubElement(tree, kind, name=field)
                if kind == "string":
                    entry.text = value
                else:
                    entry.set("value", value)
            scratch = OUT / "synthetic-prefs.xml"
            scratch.write_bytes(ET.tostring(tree, encoding="utf-8", xml_declaration=True))
            run("adb", "push", scratch, "/data/local/tmp/code33-release.xml")
            privileged("cp", "/data/local/tmp/code33-release.xml", path)
            privileged("chown", f"{owner}:{owner}", path)
            privileged("chmod", "600", path)
            privileged("restorecon", path)
            privileged("rm", "/data/local/tmp/code33-release.xml")
            scratch.unlink()

        update(LAUNCHER, {"setupLater": ("boolean", "true"),
                          "favorites": ("string", favorites), "wall": ("boolean", str(baikal).lower()),"baikal": ("boolean",str(baikal).lower())})
        balanced={"preset":0,"clock":True,"center_clock":True,"clock_position":6,"clock_size":3,
                  "center_weather":True,"show_clock_date":True,"order":"rates,notes",
                  "show_notes":True,"show_rates":True,"show_weather":False,"show_news":False,
                  "show_spotify":False,"show_calendar":False,"show_media":False,
                  "show_youtube":False,"show_lampa":False,"show_vkvideo":False,"show_rutube":False,
                  "vpn_placement":0,"widget_alignment":1,"widget_size_rates":0,"widget_size_notes":0}
        update(DASH, {"note": ("string", NOTE), "note_preview": ("boolean", "true"),
                      "desktop_layout":("int","4"),"desktop_home":("int","0"),
                      "desktop_snapshot_0":("string",json.dumps(balanced))})
    return favorites

def panel():
    # The profile is above the dock, widgets and clock, not beyond its right
    # edge. Open the real Control Center, then the focused Launcher settings.
    press("DPAD_UP", 5, pause=.45)
    press("DPAD_CENTER", pause=1.1)
    tag = "control-center-" + str(time.monotonic_ns())
    im = frame(tag)
    panel_text = ocr_img(im,tag)
    # A busy wallpaper can break whole-screen text segmentation. Read the
    # two actual destination labels separately, using the same assertions.
    if not seek_text(panel_text,"wi-fi","vpn","bluetooth","hdmi"):
        for y in (315,388):
            region=im.crop(tuple(round(x*im.width/1280) for x in (992,y,1215,y+35)))
            label=ImageChops.invert(region.convert("L").resize((669,105)))
            panel_text+=" "+ocr_img(label,tag+str(y),lang="rus",psm="7")
    # ES2 glass can confuse OCR on the four little capsules. The two
    # actual Control Center destination labels unambiguously identify it.
    req(seek_text(panel_text,"wi-fi","vpn","bluetooth","hdmi")
        or ("настройки лаунчера" in panel_text and "настройки телевизор" in panel_text),
        "Control Center not visible: " + panel_text)
    press("DPAD_CENTER", pause=1.1)
    assert_text(snap_ocr("launcher-settings-" + str(time.monotonic_ns())), "рабочий стол", "виджеты", "обои")

def desktop_page():
    panel()
    press("DPAD_CENTER", pause=.85)
    assert_text(snap_ocr("desktop-settings-" + str(time.monotonic_ns())), "сбалансированный", "размер часов", "избранное")

def dock():
    # Closing settings restores the profile selection. Down returns to the
    # same dock, Left selects its first real installed application.
    press("DPAD_DOWN", pause=.6)
    press("DPAD_LEFT", 6)

def choose_layout(index):
    desktop_page()
    press("DPAD_RIGHT", index)
    press("DPAD_CENTER", pause=1.1)
    req(int(read_prefs(DASH).get("desktop_layout", "0")) == index,
        f"Layout {index} did not apply")
    press("BACK", 2, pause=.45)

def migration():
    req(hashlib.sha256(BASE32.read_bytes()).hexdigest() == SHA32, "Wrong base APK")
    req("Success" in run("adb", "install", BASE32).decode(), "Base install failed")
    favorites = seed_baseline()
    shell("cmd", "package", "set-home-activity", ALIAS)
    for _ in range(12):
        if current_home() == ALIAS:
            break
        time.sleep(1)
    req(current_home() == ALIAS, "Could not choose HOME on the AVD")
    launch()
    frame("35-before-upgrade")
    baseline_id = identity()
    req("Success" in run("adb", "install", "-r", APK).decode(), "Signed replacement failed")
    req("versionCode=36" in shell("dumpsys", "package", PKG), "Wrong installed candidate version")
    req(identity() == baseline_id, "Package UID or first install time changed")
    for _ in range(15):
        if current_home() == ALIAS:
            break
        time.sleep(1)
    req(current_home() == ALIAS, "Preferred HOME was lost after migration")
    # Use the same entry point as the TV remote after the package replacement.
    # Do not set or repair the default HOME after installing the candidate.
    adb_short("shell","input","keyevent","KEYCODE_HOME",timeout=10)
    wait_fg(PKG)
    frame("36-after-upgrade", 3)
    req(current_home() == ALIAS, "Preferred HOME changed when returning home")
    req(read_prefs(DASH).get("note") == NOTE, "Note lost")
    req(read_prefs(DASH).get("desktop_layout")=="0","Retired Media desktop was not migrated")
    req(read_prefs(DASH).get("grid_preset")=="0","Balanced compact row not restored")
    req(read_prefs(DASH).get("show_notes")=="true" and read_prefs(DASH).get("show_rates")=="true","Prior balanced widgets lost")
    req(read_prefs(LAUNCHER).get("favorites") == favorites, "Favorites lost")
    req(read_prefs(LAUNCHER).get("wall") == "false", "Explicit wallpaper choice lost")

def choose_wallpaper():
    panel()
    press("DPAD_DOWN", 3)
    press("DPAD_CENTER", pause=1.1)
    wallpaper_settings = snap_ocr("wallpaper-settings")
    assert_text(wallpaper_settings, "байкал")
    req(not seek_text(wallpaper_settings,"живой предпросмотр"), "Old preview entry in wallpaper settings")
    # Baikal is the fourth row in the side panel.
    press("DPAD_DOWN", 3)
    frame("wallpaper-selected-row")
    press("DPAD_CENTER", pause=1.6)
    flags = read_prefs(LAUNCHER)
    req(flags.get("baikal") == "true" and flags.get("wall") == "true", "Bundled wallpaper not selected")
    frame("wallpaper-selected-check")
    press("BACK", 2, pause=.5)
    frame("baikal-wallpaper", 3)

def label_test():
    desktop_page()
    press("DPAD_DOWN", 6)
    press("DPAD_CENTER")
    req(read_prefs(DASH).get("desktop_dock_title") == "false", "Could not disable the large title")
    press("BACK", 2)
    dock()
    hidden = frame("dock-title-off")
    desktop_page()
    press("DPAD_DOWN", 6)
    press("DPAD_CENTER")
    req(read_prefs(DASH).get("desktop_dock_title") == "true", "Could not enable the large title")
    press("BACK", 2)
    dock()
    visible = frame("dock-title-on")
    w, h = visible.size
    band = (int(w*.04), int(h*.60), int(w*.52), int(h*.70))
    before = hidden.crop(band)
    after = visible.crop(band)
    changed = sum(1 for px in ImageChops.difference(before, after).getdata() if max(px) > 48)
    req(changed > w*.08, "No visible separate dock title")
    # The dock region, sampled on the same selected app with a stationary wall,
    # cannot move or resize when the separate label changes.
    dock_bounds = (0, int(h*.735), w, int(h*.915))
    req(delta(hidden.crop(dock_bounds), visible.crop(dock_bounds)) < 3.5, "Toggling title moved the dock")

def balanced_editor_and_copy():
    choose_layout(0)
    baseline=read_prefs(DASH)
    desktop_page()
    press("DPAD_DOWN",2)
    press("DPAD_CENTER",pause=.8)
    assert_text(snap_ocr("add-widget-editor"),"добавить","сохранить")
    press("DPAD_DOWN")
    press("DPAD_CENTER")
    frame("add-widget-draft")
    req(read_prefs(DASH).get("show_weather")==baseline.get("show_weather"),"Add leaked before Save")
    press("BACK")
    req(read_prefs(DASH).get("show_weather")==baseline.get("show_weather"),"Cancel failed to restore widget visibility")
    press("BACK",2,pause=.45)
    # Enter the same real editor by long-pressing a focused balanced widget.
    dock()
    press("DPAD_UP")
    shell("input","keyevent","--longpress","DPAD_CENTER")
    time.sleep(.8)
    assert_text(snap_ocr("balanced-editor"),"редактирован","сохранить")
    press("DPAD_DOWN")
    press("DPAD_CENTER")
    frame("balanced-S-draft")
    saved=read_prefs(DASH)
    req(saved.get("grid_preset")=="0","Resizing committed full-width grid")
    req(saved.get("widget_size_rates","0")=="0" and saved.get("widget_size_notes","0")=="0","Draft committed early")
    press("BACK")
    # Selected widget stays focused on return.
    shell("input","keyevent","--longpress","DPAD_CENTER")
    time.sleep(.8)
    press("DPAD_DOWN")
    press("DPAD_CENTER")
    press("DPAD_DOWN",15,pause=.25)
    press("DPAD_UP")
    press("DPAD_CENTER",pause=.9)
    saved=read_prefs(DASH)
    req(saved.get("grid_preset")=="0","Balanced size change activated custom grid")
    req("2" in (saved.get("widget_size_rates"),saved.get("widget_size_notes")),"S size not committed")
    frame("balanced-small-committed")
    # Reset the row deliberately from the editor, then make sure state
    # really returns to medium rather than moving to the 4-column grid.
    shell("input","keyevent","--longpress","DPAD_CENTER")
    time.sleep(.8)
    press("DPAD_DOWN")
    press("DPAD_RIGHT")
    press("DPAD_CENTER")
    press("DPAD_DOWN",15,pause=.25)
    press("DPAD_UP")
    press("DPAD_CENTER",pause=.9)
    restored=read_prefs(DASH)
    req(restored.get("grid_preset")=="0" and restored.get("widget_size_rates","0")=="0" and restored.get("widget_size_notes","0")=="0","Could not restore the centered M pair")
    frame("balanced-medium-restored")

def backup_roundtrip():
    desktop_page()
    # Compact mode: 4 previews, then eight rows; copies is last.
    press("DPAD_DOWN",15,pause=.25)
    press("DPAD_CENTER",pause=.8)
    assert_text(snap_ocr("layout-copies"),"копии","макет")
    press("DPAD_DOWN",2)
    press("DPAD_CENTER",pause=.8)
    assert_text(snap_ocr("backup-slot-one"),"копия","сохранить")
    press("DPAD_DOWN")
    press("DPAD_CENTER",pause=.9)
    original=json.loads(read_prefs(DASH).get("grid_slot_1","{}"))
    req(original.get("desktop_layout")==0 and original.get("preset")==0,"Backup missing mode/compact geometry")
    req(original.get("widget_size_rates")==0 and original.get("glass_material") is not None,"Backup missing size/material")
    press("BACK",4,pause=.4)
    choose_layout(2)
    desktop_page()
    press("DPAD_DOWN",15,pause=.25)
    press("DPAD_CENTER",pause=.8)
    # Widget desktop includes one extra grid template row.
    press("DPAD_DOWN",3)
    press("DPAD_CENTER",pause=.8)
    press("DPAD_DOWN")
    press("DPAD_CENTER",pause=.9)
    restored=read_prefs(DASH)
    req(restored.get("desktop_layout")=="0" and restored.get("grid_preset")=="0","Backup failed to restore exact desktop mode")
    req(restored.get("widget_size_rates")=="0" and restored.get("widget_size_notes")=="0","Backup failed to restore medium widgets")
    frame("backup-restored")
    press("BACK",4,pause=.4)

def resize_test():
    choose_layout(2)
    original = read_prefs(DASH).get("grid_cells")
    req(original is not None and "spotify=16" in original, "Missing initial tall card")
    dock()
    press("DPAD_UP")
    shell("input", "keyevent", "--longpress", "DPAD_CENTER")
    time.sleep(.8)
    panel_ocr = snap_ocr("desktop-editor")
    assert_text(panel_ocr, "редактирован", "сохранить")
    assert_text(panel_ocr, "spotify")
    press("DPAD_DOWN")
    press("DPAD_RIGHT")
    press("DPAD_CENTER")
    frame("middle-size-draft")
    req(read_prefs(DASH).get("grid_cells") == original, "Preview committed early")
    press("BACK")
    req(read_prefs(DASH).get("grid_cells") == original, "Back did not cancel preview")
    shell("input", "keyevent", "--longpress", "DPAD_CENTER")
    time.sleep(.8)
    press("DPAD_DOWN")
    press("DPAD_RIGHT")
    press("DPAD_CENTER")
    press("DPAD_DOWN", 13, pause=.25)
    press("DPAD_UP")
    frame("desktop-editor-save-focused")
    press("DPAD_CENTER", pause=.9)
    saved = read_prefs(DASH).get("grid_cells", "")
    req("spotify=8" in saved, f"Size M not committed: {saved}")
    press("BACK")
    choose_layout(1)
    choose_layout(2)
    req(read_prefs(DASH).get("grid_cells") == saved, "Switch lost desktop changes")
    shell("am", "force-stop", PKG)
    launch()
    frame("restored-layout-after-process-restart", 2)
    req(read_prefs(DASH).get("grid_cells") == saved, "Restart lost desktop changes")
    req(read_prefs(DASH).get("desktop_dock_title") == "true", "Restart lost dock title")

def seed_calendar_media(cells):
    # Seed only the disposable emulator after the normal D-pad migration run.
    # No provider history, account data or fictitious recommendations are used.
    shell("am", "force-stop", PKG)
    with fixture_root() as (privileged, read):
        prefix=f"/data/user/0/{PKG}"
        owner=privileged("stat","-c","%u",prefix)
        path=f"{prefix}/shared_prefs/{DASH}.xml"
        tree=ET.fromstring(read(path))
        values={"desktop_layout":("int","2"),"grid_preset":("int","5"),
                "clock_position":("int","8"),"center_clock":("boolean","false"),
                "show_calendar":("boolean","true"),"show_media":("boolean","true"),
                "show_notes":("boolean","false"),"show_rates":("boolean","false"),
                "show_news":("boolean","false"),"show_weather":("boolean","false"),
                "show_spotify":("boolean","false"),"vpn_placement":("int","0"),
                "order":("string","calendar,media"),"grid_cells":("string",cells),
                "media_widget_mode":("int","0"),
                "media_consent":("boolean","false")}
        for field,(kind,value) in values.items():
            for old in list(tree):
                if old.get("name")==field:tree.remove(old)
            entry=ET.SubElement(tree,kind,name=field)
            if kind=="string":entry.text=value
            else:entry.set("value",value)
        scratch=OUT/"synthetic-calendar-prefs.xml"
        scratch.write_bytes(ET.tostring(tree,encoding="utf-8",xml_declaration=True))
        run("adb","push",scratch,"/data/local/tmp/code33-calendar.xml")
        privileged("cp","/data/local/tmp/code33-calendar.xml",path)
        privileged("chown",f"{owner}:{owner}",path)
        privileged("chmod","600",path)
        privileged("restorecon",path)
        privileged("rm", "/data/local/tmp/code33-calendar.xml")
        scratch.unlink()
    launch()
    seeded = read_prefs(DASH)
    req(seeded.get("show_calendar")=="true","Calendar preference not retained")
    req(seeded.get("show_media")=="true","Media preference not retained")
    req(seeded.get("media_consent")=="false","Consent changed unexpectedly")

def contrast_text(im,tag,lang):
    scaled=im.convert("L").resize((im.width*3,im.height*3))
    return " ".join(ocr_img(scaled.point(lambda v: 0 if v>threshold else 255),tag+"-"+str(threshold),lang=lang,psm="7") for threshold in (162,192))

def calendar_and_media_smoke():
    months=("январь","февраль","март","апрель","май","июнь","июль","август","сентябрь","октябрь","ноябрь","декабрь")
    # Geometry is the same normalized 16:9 grid as widget_geometry.rs.
    # Crop only the actual card text, rather than OCR'ing busy wallpaper.
    def bounds(code,w,h,lead=False):
        u=min(w/16,h/9)
        x,y,shape=code&3,(code>>2)&1,code>>3
        sw,sh=((1,1),(2,1),(2,2),(3,2),(4,1))[shape]
        gap=.18*u
        cw=(w-2*1.42*u-3*gap)/4
        ch=(5.42*u-2.42*u-gap)/2
        left=1.42*u+x*(cw+gap)
        top=2.42*u+y*(ch+gap)
        width=sw*cw+(sw-1)*gap
        height=sh*ch+(sh-1)*gap
        # The calendar lead occupies 34% of its inner content when wide.
        right=left+(width*.36 if lead and sw>1 else width)
        return tuple(round(v) for v in (left+.10*u,top+.08*u,right-.06*u,top+height-.08*u))
    # Exercise all actual size variants, leaving the original large calendar
    # and medium media arrangement for the remote-navigation assertion.
    for variant,calendar,media in (("small",0,1),("wide",8,18),("default",16,10)):
        seed_calendar_media(f"calendar={calendar},media={media}")
        for w,h in ((1280,720),(1920,1080)):
            shell("wm","size",f"{w}x{h}")
            shell("wm","density","160" if w==1280 else "240")
            time.sleep(4)
            name=f"calendar-media-{variant}-{w}x{h}"
            im=frame(name,2,(w,h))
            month=months[int(shell("date","+%m"))-1]
            day=str(int(shell("date","+%d")))
            calendar_crop = im.crop(bounds(calendar,w,h,True))
            calendar_text = ocr_img(calendar_crop,name+"-calendar",psm="6")
            assert_text(calendar_text,month)
            cw,ch = calendar_crop.size
            day_crop = calendar_crop.crop((0,round(ch*.23),cw,round(ch*.71)))
            day_path = OUT / (name+"-calendar-day.ocr.png")
            day_crop.save(day_path)
            observed_day = run("tesseract",day_path,"stdout","-l","eng","--psm","7",
                               "-c","tessedit_char_whitelist=0123456789").decode().strip()
            req(observed_day == day,f"Current calendar date missing: expected {day}, OCR {observed_day!r}")
            media_crop = im.crop(bounds(media,w,h))
            # Uniform translucent glass leaves real wallpaper detail visible,
            # including inside the wide/tall media card. OCR the actual value
            # and footer line boxes (not background between those lines).
            # This still requires both Latin service names and the access label
            # on every actual captured size, independent of graphics mode.
            mw,mh=media_crop.size
            media_tall=(media>>3) in (2,3)
            unit=min(w/16,h/9)
            brand_crop=media_crop.crop((0,round(mh*(.16 if media_tall else .34)),
                min(mw,round(3.2*unit)),round(mh*(.42 if media_tall else .71))))
            brands = ocr_img(brand_crop, name+"-media-brands", lang="eng", psm="7")
            if "youtube" not in brands or "lampa" not in brands:
                brands+=" "+contrast_text(brand_crop,name+"-brand-isolated","eng")
            assert_text(brands,"youtube")
            assert_text(brands,"lampa")
            access_crop=media_crop.crop((0,round(mh*(.72 if media_tall else .70)),
                min(mw,round(3.6*unit)),mh))
            access = ocr_img(access_crop, name+"-media-access", psm="7")
            if "доступ" not in access:
                access+=" "+contrast_text(access_crop,name+"-access-isolated","rus")
            assert_text(access,"доступ")
    # Start on the dock after process launch. Verify the actual media
    # destination is reachable with the remote, not just drawn in a screenshot.
    press("DPAD_UP")
    frame("calendar-focused")
    press("DPAD_RIGHT")
    frame("media-focused")
    press("DPAD_CENTER",pause=1.1)
    assert_text(snap_ocr("media-settings-from-remote"),"доступ к рекомендациям","что показывать","персональная лента")

def apps_hold_ok(w,h):
    # The Apps desktop has a distinct grid focus path from Dock and Library.
    before = read_prefs(LAUNCHER).get("favorites")
    dock()
    press("DPAD_UP", pause=.6)
    shell("input", "keyevent", "--longpress", "DPAD_CENTER")
    tag = f"apps-hold-ok-{w}x{h}"
    menu = snap_ocr(tag, .85, (w,h))
    assert_text(menu, "переместить")
    assert_text(menu, "скрыть")
    press("BACK")
    req(fg(PKG), "Closing the Apps action menu left the launcher")
    req(read_prefs(LAUNCHER).get("favorites") == before, "Opening the Apps action menu modified favorites")

def main():
    req(shell("getprop", "ro.kernel.qemu") == "1", "Disposable emulator required")
    req(APK.is_file(), "Missing signed candidate")
    migration()
    choose_wallpaper()
    for resolution in ((1280,720),(1920,1080)):
        w,h=resolution
        shell("wm","size",f"{w}x{h}")
        shell("wm","density","160" if w==1280 else "240")
        time.sleep(3)
        for material,intensity in [(0,0),(1,0),(2,0),(3,0),(3,2),(0,0)]:
            shell("am","force-stop",PKG)
            with fixture_root() as (privileged,read):
                path=f"/data/user/0/{PKG}/shared_prefs/{DASH}.xml"
                uid=privileged("stat","-c","%u",path)
                tree=ET.fromstring(read(path))
                for node in list(tree):
                    if node.get("name") in ("glass_material","widget_glass_style"):tree.remove(node)
                ET.SubElement(tree,"int",name="glass_material",value=str(material))
                ET.SubElement(tree,"int",name="widget_glass_style",value=str(intensity))
                local=OUT/"material.xml"
                local.write_bytes(ET.tostring(tree,encoding="utf-8",xml_declaration=True))
                temp="/data/local/tmp/material.xml"
                run("adb","push",local,temp)
                privileged("cp",temp,path)
                privileged("chown",f"{uid}:{uid}",path)
                privileged("chmod","600",path)
                privileged("restorecon",path)
                privileged("rm",temp)
                local.unlink()
            launch()
            frame(f"material-{material}-intensity-{intensity}-home-{w}x{h}",6,(w,h))
            press("DPAD_UP",5,pause=.45)
            press("DPAD_CENTER",pause=1.5)
            frame(f"material-{material}-intensity-{intensity}-panel-{w}x{h}",1,(w,h))
            press("DPAD_CENTER",pause=1.0)
            frame(f"material-{material}-intensity-{intensity}-settings-{w}x{h}",1,(w,h))
            press("BACK",2,pause=.7)
    shell("wm","size","1280x720")
    shell("wm","density","160")
    time.sleep(3)
    for label,region in {
        "Dock":(0.42,0.83,0.58,0.895),
        "Widgets":(0.28,0.41,0.72,0.61),
    }.items():
        images=[Image.open(OUT/f"material-{i}-intensity-0-home-1280x720.png").convert("RGB") for i in range(4)]
        w,h=images[0].size
        box=tuple(round(v*(w if k%2==0 else h)) for k,v in enumerate(region))
        matt,graphite=[images[i].crop(box) for i in (1,2)]
        req(delta(matt,graphite)>0.75,f"{label} unchanged across glass variants")
    shell("am","force-stop",PKG)
    launch()
    time.sleep(3)
    label_test()
    balanced_editor_and_copy()
    backup_roundtrip()
    resize_test()
    geometry = {}
    for w,h in ((1280,720),(1920,1080)):
        shell("wm", "size", f"{w}x{h}")
        shell("wm", "density", "160" if w==1280 else "240")
        time.sleep(4)
        for index in range(4):
            choose_layout(index)
            frame(f"layout-{index}-{w}x{h}", 1, (w,h))
            if index==0:
                desktop_page()
                view=frame(f"balanced-settings-{w}x{h}",1,(w,h))
                words=ocr_img(view,f"balanced-settings-{w}x{h}")
                req(not seek_text(words,"настройки рекомендаций","листать страницы"),"Removed Media desktop options are visible")
                press("BACK",2,pause=.45)
                dock()
                press("DPAD_UP")
                frame(f"balanced-focused-{w}x{h}",1,(w,h))
        apps_hold_ok(w,h)
        record = shell("dumpsys", "meminfo", PKG)
        match = re.search(r"TOTAL PSS:\s*(\d+)", record)
        if match:
            geometry[f"{w}x{h}"] = int(match.group(1))
    calendar_and_media_smoke()
    from glass_news_checks import check_glass_and_news
    check_glass_and_news(globals())
    crashes = run("adb", "logcat", "-d", "-b", "crash").decode(errors="replace").splitlines()
    req(set(geometry) == {"1280x720", "1920x1080"}, "Missing measured PSS for both resolutions")
    req(not any(PKG in line for line in crashes), "Launcher crash in Android crash buffer")
    log = run("adb", "logcat", "-d").decode(errors="replace")
    req(f"ANR in {PKG}" not in log, "Launcher ANR")
    (OUT/"evidence.json").write_text(json.dumps({"apk": hashlib.sha256(APK.read_bytes()).hexdigest(),
        "pss_kib":geometry,"home":current_home()}, indent=2))

if __name__ == "__main__":
    try:
        main()
    except Exception:
        save_failure_diagnostics()
        raise
