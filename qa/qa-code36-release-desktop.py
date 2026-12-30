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
    panel_tags=("launcher-settings-","desktop-settings-","wallpaper-settings","media-settings-from-remote",
                "settings-wallpaper-icons","news-source-settings-start","add-widget-editor",
                "balanced-editor","layout-copies","backup-slot-one","backup-slot-load","desktop-editor")
    if name.startswith(panel_tags):
        w,h=im.size
        pane=im.crop((round(w*.668),round(h*.135),round(w*.958),round(h*.69)))
        words+=" "+ocr_img(pane.resize((pane.width*3,pane.height*3)),name+"-labels",lang="rus+eng",psm="11")
    if name == "desktop-editor":
        # The full image includes textured Baikal scenery and two different
        # Spotify labels. Full-frame OCR missegments the initial S even when
        # the editor and its selected value are visibly correct. Inspect the
        # exact first row value, still requiring the complete provider name.
        w,h=im.size
        selected=im.crop((round(w*1080/1280),round(h*110/720),
                          round(w*1235/1280),round(h*141/720)))
        words+=" "+ocr_img(selected.resize((selected.width*4,selected.height*4)),
                           name+"-selected-value",lang="eng",psm="7")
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
    """Real D-pad save/load, exact persisted visuals, and content/source isolation.
    Only fixture data is changed directly; user operations are actual settings
    actions via D-pad. Never run this on a physical or connected user device.
    """
    import statistics
    from glass_news_checks import home_entrance_complete, home_material_delta
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable emulator required")
    old_note="QA OLD NOTE"
    new_note="QA NEW NOTE"

    def snapshot_xml():
        shell("am","force-stop",PKG)
        with fixture_root() as (privileged,read):
            root=f"/data/user/0/{PKG}/shared_prefs"
            return {name:read(f"{root}/{name}.xml") for name in (DASH,LAUNCHER)}

    def seed_xml(payloads):
        shell("am","force-stop",PKG)
        with fixture_root() as (privileged,read):
            prefix=f"/data/user/0/{PKG}"
            owner=privileged("stat","-c","%u",prefix)
            for name,payload in payloads.items():
                target=f"{prefix}/shared_prefs/{name}.xml"
                scratch=OUT/"synthetic-copy-fixture.xml"
                scratch.write_bytes(payload)
                remote="/data/local/tmp/code36-backup-fixture.xml"
                run("adb","push",scratch,remote)
                privileged("cp",remote,target)
                privileged("chown",f"{owner}:{owner}",target)
                privileged("chmod","600",target)
                privileged("restorecon",target)
                privileged("rm",remote)
                scratch.unlink()
        launch()

    def alter(values):
        raw=snapshot_xml()
        for name,items in values.items():
            root=ET.fromstring(raw[name])
            for field,value in items.items():
                for previous in list(root):
                    if previous.get("name")==field:root.remove(previous)
                if value is None:continue
                kind="boolean" if isinstance(value,bool) else "int" if isinstance(value,int) else "string"
                node=ET.SubElement(root,kind,name=field)
                if kind=="string":node.text=value
                else:node.set("value",str(value).lower())
            raw[name]=ET.tostring(root,encoding="utf-8",xml_declaration=True)
        seed_xml(raw)

    def verify_pref(actual,key,want):
        expected=str(want).lower() if isinstance(want,bool) else str(want)
        observed=actual.get(key)
        if expected=="":observed=observed or ""
        req(observed==expected,f"Copy field {key}: expected {expected!r}, got {observed!r}")

    def settled_home(tag,size):
        w,h=size
        shell("wm","size",f"{w}x{h}")
        shell("wm","density","160" if w==1280 else "240")
        time.sleep(3)
        shell("am","force-stop",PKG)
        launch()
        previous=None
        for attempt in range(10):
            im=frame(tag+"-probe",1.2,size)
            if home_entrance_complete(im):
                if previous is not None and home_material_delta(previous,im)<=3:
                    (OUT/(tag+"-probe.png")).replace(OUT/(tag+".png"))
                    return im
                previous=im
            else:previous=None
        raise RuntimeError("Copy screenshot did not settle with same Dock focus: "+tag)

    # Real centered balanced (M,M), Crystal/Soft glass and a deliberately
    # non-default focus-scale, tile dimensions, gap, offset and quality.
    dash0={"desktop_layout":0,"grid_preset":0,"grid_cells":"","widget_alignment":1,
           "order":"rates,notes","widget_size_rates":0,"widget_size_notes":0,
           "clock_position":6,"clock_style":1,"clock_size":3,"center_clock":True,
           "center_weather":False,"show_clock_date":True,"vpn_placement":0,
           "glass_material":3,"widget_glass_style":2,"widget_ink_mode":1,
           "desktop_dock_title":True,"note_preview":True,"note":old_note,
           "grid_slot_1":None}
    for wid in ("notes","rates","weather","news","spotify","calendar","media","youtube","lampa","vkvideo","rutube"):
        dash0["show_"+wid]=wid in ("notes","rates")
    launcher0={"clock":True,"glass":True,"zoom":True,"shelf":True,"youtube":False,
               "dim":1,"dock_size":1,"dock_gap":2,"dock_offset":1,"dock_icons":0,
               "dock_labels":2,"dock_scale":3,"motion_mode":0,"glass_quality":1,
               "avatar_style":0,"avatar_shape":1,
               "wall":True,"baikal":True,"local":False,"phoneWall":False}
    resolution=((1280,720),(1920,1080))
    original=snapshot_xml()
    try:
        seed_xml(original)
        before_favorites=read_prefs(LAUNCHER).get("favorites")
        alter({DASH:dash0,LAUNCHER:launcher0})
        before={size:settled_home(f"copy-before-{size[0]}x{size[1]}",size) for size in resolution}
        settled_home("copy-before-save-720",(1280,720))

        # Save via real D-pad page, not by inserting a fabricated slot.
        desktop_page()
        press("DPAD_DOWN",15,pause=.25)
        press("DPAD_CENTER",pause=.8)
        assert_text(snap_ocr("layout-copies"),"копии","макет")
        press("DPAD_DOWN",2)
        press("DPAD_CENTER",pause=.8)
        assert_text(snap_ocr("backup-slot-one"),"копия","сохранить")
        press("DPAD_DOWN")
        press("DPAD_CENTER",pause=.9)
        saved_raw=read_prefs(DASH).get("grid_slot_1","")
        req(saved_raw,"The actual Save action did not create slot 1")
        saved=json.loads(saved_raw)
        req(saved.get("saved_at",0)>0,"Missing explicit save timestamp")
        expected_dash={k:v for k,v in dash0.items() if k not in ("note","grid_slot_1","order")}
        expected_launcher={k:v for k,v in launcher0.items() if k not in ("wall","baikal","local","phoneWall")}
        for key,want in expected_dash.items():
            saved_key="preset" if key=="grid_preset" else key
            req(saved.get(saved_key)==want,f"Copy omitted or changed {saved_key}: {saved.get(saved_key)!r}")
        for key,want in expected_launcher.items():
            req(saved.get(key)==want,f"Copy omitted or changed {key}: {saved.get(key)!r}")
        for key in ("note","wall","baikal","local","phoneWall","favorites"):
            req(key not in saved,f"Copy must not contain protected/non-layout field {key}")
        press("BACK",4,pause=.4)

        # Change layout, glass, every tested Dock setting, zoom switch,
        # note body and wallpaper source while preserving the original slot.
        altered_dash={"desktop_layout":2,"grid_preset":5,"grid_cells":"rates=8,notes=10",
                      "widget_alignment":0,"widget_size_rates":1,"widget_size_notes":2,
                      "clock_position":8,"clock_style":2,"clock_size":1,"center_clock":False,
                      "center_weather":True,"show_clock_date":False,
                      "glass_material":1,"widget_glass_style":1,"widget_ink_mode":0,
                      "desktop_dock_title":False,"note_preview":False,"note":new_note}
        altered_launcher={"glass":False,"zoom":False,"shelf":False,"youtube":True,
                          "dim":4,"dock_size":2,"dock_gap":0,"dock_offset":2,"dock_icons":1,
                          "dock_labels":0,"dock_scale":1,"motion_mode":1,"glass_quality":2,
                          "avatar_style":1,"avatar_shape":0,
                          "wall":False,"baikal":False,"local":False,"phoneWall":False}
        alter({DASH:altered_dash,LAUNCHER:altered_launcher})
        req(read_prefs(DASH).get("grid_slot_1")==saved_raw,"Fixture mutation modified saved slot")
        frame("copy-altered-before-restore",3)

        desktop_page()
        press("DPAD_DOWN",15,pause=.25)
        press("DPAD_CENTER",pause=.8)
        # Widget mode has the additional grid-template row.
        press("DPAD_DOWN",3)
        press("DPAD_CENTER",pause=.8)
        assert_text(snap_ocr("backup-slot-load"),"копия","применить")
        press("DPAD_DOWN")
        press("DPAD_CENTER",pause=.9)

        def verify_restored():
            dash=read_prefs(DASH)
            launcher=read_prefs(LAUNCHER)
            for key,want in expected_dash.items():verify_pref(dash,key,want)
            verify_pref(dash,"order",saved["order"])
            for key,want in expected_launcher.items():verify_pref(launcher,key,want)
            verify_pref(dash,"note",new_note)
            for key in ("wall","baikal","local","phoneWall"):verify_pref(launcher,key,False)
            req(launcher.get("favorites")==before_favorites,"Applying layout altered pinned apps")
            req(dash.get("grid_slot_1")==saved_raw,"Applying layout modified the saved slot")
            return dash,launcher

        verify_restored()
        press("BACK",4,pause=.4)
        shell("am","force-stop",PKG)
        launch()
        verify_restored()
        frame("copy-restored-new-wallpaper-and-note",4)
        # Having proved the newer wallpaper survived, deliberately set the
        # exact original Baikal source again on the disposable fixture only.
        # This allows a meaningful apples-to-apples screenshot comparison,
        # while note text remains the newer string in both restored captures.
        alter({LAUNCHER:{"wall":True,"baikal":True,"local":False,"phoneWall":False}})
        comparisons={}
        for size in resolution:
            w,h=size;u=min(w/16,h/9)
            restored=settled_home(f"copy-after-same-bg-{w}x{h}",size)
            baseline=before[size]
            outside=home_material_delta(baseline,restored)
            # Actual 3.48u cards with 0.18u gap, centered in a 16u canvas.
            # Sample only both border/interior bands, not the updated note,
            # clock, weather or asynchronously refreshed provider text.
            left=(w-(2*3.48+.18)*u)/2
            top=3.55*u;bottom=top+1.62*u
            samples=[]
            for x0 in (left,left+3.66*u):
                for i in range(5,25):
                    x=round(x0+3.48*u*i/30)
                    for edge in (top,bottom):
                        for off in (-.035,-.015,.010,.030):
                            y=round(edge+off*u)
                            a=baseline.getpixel((x,y));b=restored.getpixel((x,y))
                            samples.append(max(abs(m-n) for m,n in zip(a,b)))
            border=statistics.median(samples)
            req(outside<=4,f"Same-wallpaper Dock/background changed after copy: {w} {outside}")
            req(border<=8,f"Balanced widget optical border changed after copy: {w} {border}")
            comparisons[f"{w}x{h}"]={"outsideMedianMaxRgbDelta":outside,"widgetEdgeMedianMaxRgbDelta":border,
                                    "edgeSamples":len(samples),"cardWidthU":3.48,"cardHeightU":1.62}
        (OUT/"exact-copy-roundtrip.json").write_text(json.dumps({
            "modeAndVisualFieldsRestored":True,"zoomEnableRestored":True,"slotUnchanged":True,
            "noteBodyPreserved":True,"wallpaperSourcePreserved":True,"favoritesPreserved":True,
            "afterProcessRestart":True,"sameBackdropComparisons":comparisons},indent=2))
    finally:
        # Keep later QA independent; all changes were synthetic fixtures on
        # this disposable emulator. The evidence files above remain intact.
        shell("wm","size","1280x720")
        shell("wm","density","160")
        seed_xml(original)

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
            cw,ch = calendar_crop.size
            # The exact month sits in its own bottom line. Independently read
            # that region against the translucent backdrop if segmentation
            # of the full lead column fails; the expected month stays exact.
            if month not in calendar_text:
                month_crop=calendar_crop.crop((0,round(ch*.70),cw,ch))
                calendar_text+=" "+ocr_img(month_crop.resize((month_crop.width*3,month_crop.height*3)),
                    name+"-month-line",lang="rus",psm="7")
                if month not in calendar_text:
                    calendar_text+=" "+contrast_text(month_crop,name+"-month-isolated","rus")
            assert_text(calendar_text,month)
            day_crop = calendar_crop.crop((0,round(ch*.23),cw,round(ch*.71)))
            day_path = OUT / (name+"-calendar-day.ocr.png")
            day_crop.save(day_path)
            observed_day = run("tesseract",day_path,"stdout","-l","eng","--psm","7",
                               "-c","tessedit_char_whitelist=0123456789").decode().strip()
            if observed_day != day:
                scaled=day_crop.convert("L").resize((day_crop.width*3,day_crop.height*3))
                for threshold in (162,192):
                    candidate=OUT/(name+f"-day-isolated-{threshold}.ocr.png")
                    scaled.point(lambda v:0 if v>threshold else 255).save(candidate)
                    value=run("tesseract",candidate,"stdout","-l","eng","--psm","7",
                              "-c","tessedit_char_whitelist=0123456789").decode().strip()
                    if value==day:
                        observed_day=value
                        break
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
    # This AVD has a deterministic two-item Dock (Clock / Settings). From
    # slot 0, UP selects Apps desktop slot 5: Contacts, immediately after
    # Chrome (slot 4). Both are real installed apps and neither is pinned.
    before=read_prefs(LAUNCHER)
    dock()
    press("DPAD_UP",pause=.6)
    shell("input","keyevent","--longpress","DPAD_CENTER")
    tag=f"apps-hold-ok-{w}x{h}"
    im=frame(tag,.85,(w,h))
    def row(label,y,lang="rus"):
        crop=im.crop((round(w*447/1280),round(h*(y-18)/720),
                      round(w*685/1280),round(h*(y+18)/720)))
        value=ocr_img(crop.resize((crop.width*3,crop.height*3)),
                      tag+"-"+label,lang=lang,psm="7")
        return value
    # Full-screen OCR of the Apps backdrop dropped the move label in both
    # graphics modes. These exact row boxes have been verified on the
    # actual failing image, without allowing partial or alternative words.
    assert_text(row("heading",242,"eng"),"contacts")
    assert_text(row("move",352),"переместить")
    assert_text(row("hide",406),"скрыть")
    press("BACK")
    req(fg(PKG),"Closing the Apps action menu left the launcher")
    req(read_prefs(LAUNCHER).get("favorites")==before.get("favorites"),"Opening Apps menu modified favorites")
    req(read_prefs(LAUNCHER).get("order")==before.get("order"),"Opening Apps menu modified order")
    # Open the same menu and actually move Contacts into the preceding
    # library cell. Before OK this is a reversible in-memory draft.
    shell("input","keyevent","--longpress","DPAD_CENTER")
    time.sleep(.7)
    press("DPAD_DOWN")
    press("DPAD_CENTER",pause=.9)
    press("DPAD_LEFT",pause=.7)
    frame(tag+"-move-preview")
    req(read_prefs(LAUNCHER).get("order")==before.get("order"),"App move persisted before confirmation")
    press("DPAD_CENTER",pause=1.1)
    moved=read_prefs(LAUNCHER)
    order=moved.get("order","").splitlines()
    visible=[x for x in order if not x.startswith("!")]
    req(len(visible)>5 and visible[4].endswith(".contacts") and visible[5]=="com.android.chrome",
        f"Apps move did not persist Contacts before Chrome: {visible}")
    req(moved.get("favorites")==before.get("favorites"),"Unpinned app move modified favorites")
    frame(tag+"-move-committed")
    # The selected library tile remains Contacts following commit. Move it
    # back right, requiring the exact original relative ordering and no
    # changes to pinned membership or unrelated saved package entries.
    shell("input","keyevent","--longpress","DPAD_CENTER")
    time.sleep(.7)
    press("DPAD_DOWN")
    press("DPAD_CENTER",pause=.9)
    press("DPAD_RIGHT",pause=.7)
    press("DPAD_CENTER",pause=1.1)
    restored=read_prefs(LAUNCHER)
    expected=order[:]
    a,b=expected.index(visible[4]),expected.index(visible[5])
    expected[a],expected[b]=expected[b],expected[a]
    req(restored.get("order","").splitlines()==expected,"Reverse Apps move failed to restore exact catalogue")
    req(restored.get("favorites")==before.get("favorites"),"Reverse Apps move changed favorites")
    press("BACK",pause=.7)
    shell("am","force-stop",PKG)
    launch()
    req(read_prefs(LAUNCHER).get("order","").splitlines()==expected,"Restored Apps order lost on process restart")
    req(read_prefs(LAUNCHER).get("favorites")==before.get("favorites"),"Restart modified favorites")
    frame(tag+"-restored-after-restart",2,(w,h))
    (OUT/(tag+"-move.json")).write_text(json.dumps({"menuLabelsVerified":True,
        "previewNotPersisted":True,"movePersisted":True,"reverseExact":True,
        "restartPreserved":True,"favoritesUnchanged":True},indent=2))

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
                words=snap_ocr(f"desktop-settings-balanced-{w}x{h}",1,(w,h))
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
