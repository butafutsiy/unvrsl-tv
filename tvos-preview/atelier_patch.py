"""Produce an isolated side-by-side UNVRSL design build from the existing pinned tvOS preview."""
from pathlib import Path
import subprocess
import sys
import xml.etree.ElementTree as ET
here = Path(__file__).resolve().parent
root = Path(sys.argv[1]).resolve()
subprocess.run([sys.executable, str(here / "patch.py"), str(root)], check=True)
src = root / "src/com/techgenius/tvoslauncher"
for path in sorted((here / "atelier").glob("*.java")):
    (src / path.name).write_bytes(path.read_bytes())
for path in [root/"AndroidManifest.xml",*root.glob("src/**/*.java"),*root.glob("res/**/*.xml")]:
    text=path.read_text()
    if "com.unvrsl.tv.tvos" in text: path.write_text(text.replace("com.unvrsl.tv.tvos","com.unvrsl.tv.atelier"))
manifest=root/"AndroidManifest.xml"
ns="http://schemas.android.com/apk/res/android"
ET.register_namespace("android",ns)
def a(k):return "{"+ns+"}"+k
doc=ET.parse(manifest)
application=doc.find("application")
application.set(a("label"),"UNVRSL TV Atelier")
old=next(v for v in application.findall("activity") if v.get(a("name"))==".MainActivity")
for f in old.findall("intent-filter"): old.remove(f)
old.set(a("exported"),"false")
new=ET.Element("activity",{a("name"):".AtelierActivity",a("exported"):"true",a("screenOrientation"):"landscape"})
application.insert(0,new)
f=ET.SubElement(new,"intent-filter")
ET.SubElement(f,"action",{a("name"):"android.intent.action.MAIN"})
for k in ["LEANBACK_LAUNCHER","LAUNCHER"]: ET.SubElement(f,"category",{a("name"):"android.intent.category."+k})
doc.write(manifest,encoding="utf-8",xml_declaration=True)
print("Atelier entry: installed TV app; independent data; no HOME / LEANBACK_HOME registration.")
