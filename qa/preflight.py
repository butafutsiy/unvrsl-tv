#!/usr/bin/env python3
from pathlib import Path
import subprocess as sp,time,re,json,sys,hashlib,io
from PIL import Image,ImageChops,ImageStat
import xml.etree.ElementTree as ET
OUT=Path(sys.argv[1]);OUT.mkdir(exist_ok=True,parents=True)
APK=Path(sys.argv[2]);FIX=Path(sys.argv[3])
PKG="com.altvos";COMP="com.altvos/.LauncherActivity";FIXPKG="qa.unvrsl.stockfixture";FIXCOMP=FIXPKG+"/.Fixture"
def run(*a):return sp.check_output(list(map(str,a)),stderr=sp.STDOUT,timeout=240)
def shell(*a):return run("adb","shell",*a).decode().strip()
def req(x,m):
    if not x:raise RuntimeError(m)
def key(k,wait=.6):shell("input","keyevent",k);time.sleep(wait)
def fg(comp):
    return any(comp in l or comp.replace('/.','/'+comp.split('/')[0]+'.') in l for l in shell("dumpsys","activity","activities").splitlines() if "mResumedActivity:" in l or "topResumedActivity=" in l)
def wait_fg(comp):
    for _ in range(40):
        if fg(comp):return
        time.sleep(.75)
    raise RuntimeError("Not foreground "+comp)
def frame(name,wait=1.5,size=(1280,720)):
    time.sleep(wait)
    raw=run("adb","exec-out","screencap","-p");(OUT/(name+".png")).write_bytes(raw)
    im=Image.open(io.BytesIO(raw)).convert("RGB")
    if size:req(im.size==size,"Wrong native screen size "+str(im.size))
    req(max(ImageStat.Stat(im).stddev)>10,"Canvas black/blank")
    return im
def delta(a,b):
    a,b=a.resize((320,180)),b.resize((320,180))
    return sum(ImageStat.Stat(ImageChops.difference(a,b)).mean)/3
def ocr(name):
    txt=run("tesseract",OUT/(name+".png"),"stdout","-l","rus+eng","--psm","11").decode("utf8","replace")
    (OUT/(name+".ocr.txt")).write_text(txt);print(name,txt,flush=True)
    return txt.casefold()
def tree():
    shell("uiautomator","dump","/sdcard/preflight.xml")
    return ET.fromstring(run("adb","exec-out","cat","/sdcard/preflight.xml"))
def deny():
    t=tree()
    (OUT/"permission.xml").write_bytes(ET.tostring(t))
    for label in ("Don't allow","Deny","Not now","Cancel","DENY"):
      for n in t.iter("node"):
        if (n.get("text") or "").casefold()==label.casefold():
          l,top,r,b=map(int,re.findall(r"-?\d+",n.get("bounds","")))
          shell("input","tap",(l+r)//2,(top+b)//2);time.sleep(2);return True
    key("BACK");return False
def main():
    req(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    req(hashlib.sha256(APK.read_bytes()).hexdigest()=="a8839dae2fc53a094d69f86d29bfedddc2985791e5aaafb1c3a2981c63f96dd3","Wrong official APK")
    req("Success" in run("adb","install",APK).decode(),"Stock install failed")
    req("Success" in run("adb","install",FIX).decode(),"Fixture install failed")
    shell("am","start","-W","-n",COMP);wait_fg(COMP)
    setup=frame("01-intro",5);intro=ocr("01-intro")
    req("настрой" in intro or "продолж" in intro,"Setup intro OCR unrecognized")
    key("DPAD_CENTER",1.5)
    frame("02-next-setup");ocr("02-next-setup")
    key("DPAD_CENTER",2)
    if not fg(COMP):
      frame("03-native-permission")
      deny();wait_fg(COMP)
    key("BACK",2)
    home=frame("04-home",5)
    req(delta(setup,home)>8,"Setup defer didn't return home")
    wait_fg(COMP)
    for _ in range(6):key("DPAD_UP",.3)
    key("DPAD_DOWN");before=frame("05-first-dock")
    key("DPAD_RIGHT");right=frame("06-right-focus")
    d=delta(before,right);req(d>.25,"No visual D-pad transition")
    key("DPAD_LEFT");key("DPAD_CENTER",5);wait_fg(FIXCOMP)
    frame("07-real-application");key("BACK",2);wait_fg(COMP)
    for _ in range(4):key("DPAD_UP",.3)
    key("DPAD_CENTER",3);panel=frame("08-control-centre")
    p=delta(before.crop((840,0,1280,500)),panel.crop((840,0,1280,500)));req(p>2,"Control Center didn't open")
    ocr("08-control-centre");key("DPAD_RIGHT");moved=frame("09-control-focus")
    m=delta(panel,moved);req(m>.1,"Control center focus didn't visibly change")
    for k in ("DPAD_LEFT","DPAD_LEFT","DPAD_UP","DPAD_UP","DPAD_RIGHT"):key(k,.4)
    key("DPAD_CENTER",3);frame("10-settings-root")
    st=ocr("10-settings-root");req("настрой" in st or "основные" in st or "оформление" in st,"Settings root OCR")
    for _ in range(12):key("DPAD_DOWN",.18)
    key("DPAD_CENTER",2);frame("11-system-settings")
    syst=ocr("11-system-settings");req("обновлен" in syst or "система" in syst,"System settings/updater entry OCR")
    key("BACK");key("BACK")
    shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4)
    shell("am","start","-W","-n",COMP);wait_fg(COMP);h=frame("12-1080-home",4,(1920,1080))
    for _ in range(4):key("DPAD_UP",.3)
    key("DPAD_CENTER",3);q=frame("13-1080-control-centre",2,(1920,1080));req(delta(h,q)>1,"Control Center 1080 unchanged")
    key("BACK")
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace");(OUT/"logcat.txt").write_text(logs)
    req("altvOS could not start:" not in logs,"Native renderer startup error")
    (OUT/"preflight-result.json").write_text(json.dumps({"official_hash":hashlib.sha256(APK.read_bytes()).hexdigest(),"dpad_delta":d,"control_delta":p,"control_focus_delta":m,"stock_preflight":True,"native_720_1080":True},indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
      try:frame("failure",size=None);(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
      except Exception:pass
      raise
