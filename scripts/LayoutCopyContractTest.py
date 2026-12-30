#!/usr/bin/env python3
"""Source-level backup contract, complementary to signed native D-pad QA."""
from pathlib import Path
import re

root = Path(__file__).resolve().parents[1]
src = root / "app/src/main/java/com/altvos"
widgets = (src / "DashboardWidgets.java").read_text()
device = (src / "DeviceSettings.java").read_text()
desktop = (src / "DesktopLayouts.java").read_text()
preview = (src / "PreviewValues.java").read_text()

def strings(fragment):
    return set(re.findall(r'"([^"]+)"', fragment))

flags = strings(re.search(r'FLAGS = \{([^}]+)\}', device).group(1))
copy_flags = strings(re.search(r'COPY_FLAGS=\{([^}]+)\}', widgets).group(1))
assert copy_flags == flags - {"clock"}, (copy_flags, flags)
motion_keys = set(re.findall(r'MotionPolicy\.([A-Z]+)',re.search(r'COPY_MOTION_KEYS=\{([^}]+)\}',widgets,re.S).group(1)))
assert motion_keys == {"SIZE","GAP","OFFSET","ICONS","LABELS","ZOOM","MODE","QUALITY","AVATAR","SHAPE"},motion_keys
capture = widgets.split("String layoutSnapshot(){",1)[1].split("private boolean restoreLayoutSnapshot",1)[0]
restore = widgets.split("private boolean restoreLayoutSnapshot",1)[1].split("// Called with the appearance transaction",1)[0]
for key in ("COPY_FLAGS","COPY_MOTION_KEYS"):
    assert f"for(String key:{key})" in capture
    assert f"for(String key:{key})" in restore
assert 'out.put("clock",stage.bool(false,"clock",true))' in capture
assert 'stage.put(false,"clock",o.optBoolean("clock",true))' in restore
assert 'if(o.has(key))stage.put(false,key,o.optBoolean(key,true))' in restore, "Old copies must not change absent new flags"
for field in ("note","wall","baikal","local","phoneWall","favorites","media_consent"):
    assert not re.search(r'out\.put\("'+field+r'"',capture), f"Non-layout field captured: {field}"
    assert not re.search(r'stage\.put\((?:true|false),"'+field+r'"',restore), f"Non-layout field restored: {field}"
assert all('"'+flag+'"' in preview for flag in copy_flags)
strip = desktop.split("static JSONObject desktopOnly",1)[1].split("DeviceSettings.Row[] rows",1)[0]
assert copy_flags <= strings(strip), "Switching desktop cannot change global visual flags"
assert motion_keys <= set(re.findall(r'MotionPolicy\.([A-Z]+)',strip))
assert 'DesktopLayouts.desktopOnly(new JSONObject(raw))' in widgets, "Switching template must also keep global visual settings"
load = widgets.split('String saved=stage.string(true,key,"");',1)[1].split("boolean restoreScene",1)[0]
assert 'stage.put(true,key,' not in load, "Applying a slot must not rewrite its contents"
print("LayoutCopyContractTest: all visual switches and motion keys round-trip; no note/wallpaper/apps data; slots immutable and presets keep global appearance.")
