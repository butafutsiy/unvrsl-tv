"""Generate eight installed, unmistakably synthetic QA Leanback packages. Not shipped."""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
import os,subprocess as sp,sys
D=Path(sys.argv[1]);D.mkdir(parents=True,exist_ok=True)
SDK=Path(os.environ["ANDROID_HOME"]);BT=SDK/"build-tools/34.0.0";JAR=SDK/"platforms/android-34/android.jar"
def run(*a):sp.run(list(map(str,a)),check=True)
def shell(*a):return sp.check_output(["adb","shell",*a],text=True).strip()
assert shell("getprop","ro.kernel.qemu")=="1" or shell("getprop","ro.boot.qemu")=="1","Emulator only"
ks=D/"qa.jks"
run("keytool","-genkeypair","-keystore",ks,"-storepass","android","-keypass","android","-alias","qa","-keyalg","RSA","-keysize","2048","-validity","20","-dname","CN=QA Fixture Only")
colors=["#365B72","#863F57","#3B6358","#88632B","#65547B","#35416A","#6B5543","#526B85"]
for i,bg in enumerate(colors,1):
    pkg="qa.tvos.tile"+str(i)
    assert "package:"+pkg not in shell("pm","list","packages",pkg).splitlines()
    p=D/pkg;pngs=p/"res/drawable-nodpi";pngs.mkdir(parents=True)
    label=f"QA Tile {i:02d}"
    for name,size in [("banner",(320,192)),("icon",(192,192))]:
        im=Image.new("RGB",size,bg);draw=ImageDraw.Draw(im);w,h=size
        big=ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf",42)
        small=ImageFont.truetype("/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",16)
        draw.rounded_rectangle((w*.06,h*.09,w*.94,h*.91),radius=20,outline="#E2E9EF",width=3)
        draw.text((w/2,h*.45),f"QA {i:02d}",font=big,anchor="mm",fill="white")
        draw.text((w/2,h*.72),"TEST FIXTURE",font=small,anchor="mm",fill="white")
        im.save(pngs/(name+".png"))
    (p/"AndroidManifest.xml").write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android" package="{pkg}"><uses-sdk android:minSdkVersion="23" android:targetSdkVersion="30"/><uses-feature android:name="android.software.leanback" android:required="false"/><application android:hasCode="false" android:label="{label}" android:icon="@drawable/icon" android:banner="@drawable/banner"><activity android:name="android.app.Activity" android:exported="true" android:banner="@drawable/banner" android:label="{label}"><intent-filter><action android:name="android.intent.action.MAIN"/><category android:name="android.intent.category.LEANBACK_LAUNCHER"/></intent-filter></activity></application></manifest>''')
    run(BT/"aapt2","compile","--dir",p/"res","-o",p/"res.zip")
    run(BT/"aapt2","link","--manifest",p/"AndroidManifest.xml","-I",JAR,"-o",p/"raw.apk",p/"res.zip")
    run(BT/"zipalign","-f","4",p/"raw.apk",p/"aligned.apk")
    run(BT/"apksigner","sign","--ks",ks,"--ks-pass","pass:android","--key-pass","pass:android","--out",p/"qa.apk",p/"aligned.apk")
    run("adb","install",p/"qa.apk")
