"""Actual editor transactions and named copy on a disposable signed emulator."""
import json
import time
import xml.etree.ElementTree as ET

def verify_editor(q):
    req=q["req"]; shell=q["shell"]; press=q["press"]; frame=q["frame"]
    snap_ocr=q["snap_ocr"]; assert_text=q["assert_text"]; read=q["read_prefs"]
    dash=q["DASH"]; launcher=q["LAUNCHER"]; pkg=q["PKG"]; out=q["OUT"]
    req(shell("getprop","ro.kernel.qemu")=="1","Editor QA is disposable AVD only")
    def get_state():
        return {n:read(n) for n in (dash,launcher)}
    # Preserve the original test fixture so downstream code37 regressions
    # retain their own expected widget/clock/copy settings.
    shell("am","force-stop",pkg)
    with q["fixture_root"]() as (_,read_bytes):
        root=f"/data/user/0/{pkg}/shared_prefs"
        original={n:read_bytes(f"{root}/{n}.xml") for n in (dash,launcher)}
    def restore(values):
        shell("am","force-stop",pkg)
        with q["fixture_root"]() as (privileged,_):
            root=f"/data/user/0/{pkg}"
            owner=privileged("stat","-c","%u",root)
            for n,data in values.items():
                scratch=out/"editor38-fixture.xml"; scratch.write_bytes(data)
                remote="/data/local/tmp/editor38-fixture.xml"
                q["run"]("adb","push",scratch,remote)
                target=f"{root}/shared_prefs/{n}.xml"
                privileged("cp",remote,target)
                privileged("chown",f"{owner}:{owner}",target)
                privileged("chmod","600",target)
                privileged("restorecon",target)
                privileged("rm",remote)
                scratch.unlink()
        q["launch"]()
    try:
        payload=dict(original)
        xml=ET.fromstring(payload[dash])
        seed={"desktop_layout":0,"desktop_home":0,"grid_preset":0,"grid_cells":"",
              "widget_alignment":1,"order":"rates,notes","widget_size_rates":0,"widget_size_notes":0,
              "vpn_placement":0,"center_clock":True,"clock_position":6,"clock_size":3,
              "center_weather":False,"compact_row_repaired_v36":True,"grid_slot_3":None}
        for id in ("notes","rates","weather","news","spotify","calendar","media","youtube","lampa","vkvideo","rutube"):
            seed["show_"+id]=id in ("notes","rates")
        for name,value in seed.items():
            for child in list(xml):
                if child.get("name")==name:xml.remove(child)
            if value is None:continue
            kind="boolean" if isinstance(value,bool) else "int" if isinstance(value,int) else "string"
            field=ET.SubElement(xml,kind,name=name)
            if kind=="string":field.text=value
            else:field.set("value",str(value).lower())
        payload[dash]=ET.tostring(xml,encoding="utf-8",xml_declaration=True)
        restore(payload)
        # Real D-pad interactions start from a deterministic balanced M pair.
        q["desktop_page"]();press("DPAD_DOWN");press("DPAD_CENTER",pause=.8)
        assert_text(snap_ocr("balanced-editor-code38"),"редактирован")
        before=get_state()
        req(before[dash].get("grid_preset")=="0","Expected compact row")
        # Compact editor: select, grouped sizes, position, move, remove, grid.
        press("DPAD_DOWN",5);press("DPAD_CENTER",pause=.9)
        frame("code38-editor-grid-draft")
        req(get_state()[dash].get("grid_preset")=="0","Grid draft leaked before saving")
        # Grid editor adds row axis; focus is at Remove (index 7).
        press("DPAD_UP");press("DPAD_CENTER",pause=.8)
        assert_text(snap_ocr("desktop-editor-moving"),"готово","стрелки")
        press("DPAD_DOWN");frame("code38-editor-movement-draft")
        req(get_state()[dash].get("grid_preset")=="0","Movement committed early")
        press("BACK");frame("code38-editor-movement-cancelled")
        req(get_state()[dash].get("grid_preset")=="0","Move cancel committed the draft")
        # Save the grid after cancelling this move, proving that its earlier
        # draft coordinates (not merely disk prefs) were restored.
        press("DPAD_DOWN",20,pause=.2);press("DPAD_UP");press("DPAD_CENTER",pause=.9)
        cancelled={k:int(v) for k,v in (row.split("=") for row in read(dash)["grid_cells"].split(","))}
        req(all(not ((cancelled[id]>>2)&1) for id in ("notes","rates")),
            "Back failed to restore staged first-row positions")
        # Return is the desktop settings editor row. Reopen and move again,
        # accepting only within the editor, then commit the complete draft.
        press("DPAD_CENTER",pause=.8)
        press("DPAD_DOWN",4);press("DPAD_CENTER",pause=.8)
        assert_text(snap_ocr("desktop-editor-moving-commit"),"готово","стрелки")
        press("DPAD_DOWN");press("DPAD_CENTER",pause=.6)
        before_move={k:int(v) for k,v in (row.split("=") for row in read(dash)["grid_cells"].split(","))}
        req(before_move==cancelled,"OK committed outside editor")
        press("DPAD_DOWN",20,pause=.2);press("DPAD_UP");press("DPAD_CENTER",pause=.9)
        after=get_state()
        req(after[dash].get("grid_preset")=="5","Editor Save did not commit grid")
        cells={k:int(v) for k,v in (row.split("=") for row in after[dash]["grid_cells"].split(","))}
        req(any((cells[id]>>2)&1 for id in ("notes","rates")),"D-pad Down did not persist second-row position")
        req(after[dash].get("note")==before[dash].get("note"),"Editor altered note content")
        req(after[launcher].get("favorites")==before[launcher].get("favorites"),"Editor altered favorites")
        frame("code38-editor-committed")
        press("BACK",2,pause=.45)
        # Store a named layout in slot 3; actual system EditText/IME, not
        # fixture injection. Verify the name and immutable geometry.
        q["desktop_page"]();press("DPAD_DOWN",20,pause=.2);press("DPAD_CENTER",pause=.8)
        press("DPAD_DOWN",4);press("DPAD_CENTER",pause=.8)
        old_slot=read(dash).get("grid_slot_3","")
        if old_slot: press("DPAD_DOWN",2)
        else: press("DPAD_DOWN")
        press("DPAD_CENTER",pause=.7)
        saved=json.loads(read(dash)["grid_slot_3"])
        req(saved.get("preset")==5,"Slot did not save actual edited grid")
        # Save refreshed page. Rename is row index 3 (title, load, save, rename).
        if not old_slot:press("DPAD_DOWN",2)
        else:press("DPAD_DOWN")
        press("DPAD_CENTER",pause=1)
        shell("input","keyevent","KEYCODE_MOVE_END",*(["KEYCODE_DEL"]*24))
        shell("input","text","Evening2027")
        time.sleep(.3)
        # UIAutomator verifies native dialog. Tab to the actual focused OK
        # control rather than assuming a third-party IME's row geometry.
        def dialog_tree():
            remote="/sdcard/editor38-dialog.xml"
            shell("uiautomator","dump",remote)
            return ET.fromstring(shell("cat",remote))
        root=dialog_tree()
        ok=lambda r: next((n for n in r.iter("node") if n.get("resource-id")=="android:id/button1"),None)
        button=ok(root)
        req(button is not None,"Rename dialog's Save control absent")
        # The system keyboard may consume Arrow keys; activate the visible
        # Android button at its actual UIAutomator-reported bounds.
        import re
        x0,y0,x1,y1=map(int,re.findall(r"\d+",button.get("bounds")))
        shell("input","tap",str((x0+x1)//2),str((y0+y1)//2))
        time.sleep(.9)
        named=json.loads(read(dash)["grid_slot_3"])
        req(named.get("name")=="Evening2027","Name not saved through native IME")
        req({k:v for k,v in named.items() if k!="name"}=={k:v for k,v in saved.items() if k!="name"},
            "Rename changed snapshot fields")
        shell("am","force-stop",pkg);q["launch"]()
        req(json.loads(read(dash)["grid_slot_3"])==named,"Named copy lost after restart")
        req(read(dash).get("grid_cells")==after[dash].get("grid_cells"),"Grid lost after restart")
        frame("code38-editor-restarted")
        (out/"code38-editor.json").write_text(json.dumps({
            "compactToGrid":True,"dpadMoveBeforeCommit":True,"moveCancelStayedStaged":True,
            "fullSave":True,"afterRestart":True,"namedCopyThroughIME":True,
            "renameOnlyMetadata":True,"cells":cells},indent=2))
    finally:
        restore(original)
