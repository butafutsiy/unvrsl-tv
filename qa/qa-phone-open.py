#!/usr/bin/env python3
"""Open exact candidate's real television Phone settings/consent using D-pad.
Never retain QR, URI, pairing XML or logcat. QR is read only in companion test.
"""
import hashlib,os,re,subprocess as sp,sys,time,xml.etree.ElementTree as ET
from pathlib import Path
APK,OUT=map(Path,sys.argv[1:]);OUT.mkdir(exist_ok=True,parents=True)
PKG="com.unvrsl.tv.universal"; ALIAS=PKG+"/com.techgenius.tvoslauncher.MainActivity"
CERT="6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff"
def run(*a):return sp.check_output(list(map(str,a)),stderr=sp.STDOUT,timeout=240)
def shell(*a):return run("adb","shell",*a).decode().strip()
def req(ok,msg):
    if not ok:raise RuntimeError(msg)
def key(k,wait=.6):shell("input","keyevent",k);time.sleep(wait)
def fg():
    return any(PKG+"/" in l for l in shell("dumpsys","activity","activities").splitlines() if "mResumedActivity:" in l or "topResumedActivity=" in l)
def safe_frame(name):
    # Only called before any QR has been generated.
    (OUT/(name+".png")).write_bytes(run("adb","exec-out","screencap","-p"))
def tree():
    shell("uiautomator","dump","/sdcard/phone-open.xml")
    try:return ET.fromstring(run("adb","exec-out","cat","/sdcard/phone-open.xml"))
    finally:shell("rm","-f","/sdcard/phone-open.xml")
def focused_show_qr():
    t=tree()
    return any((n.get("text") or "").casefold()=="показать qr" and n.get("focused")=="true" for n in t.iter("node"))
def main():
    req(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1',"Only disposable Android")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong candidate signer")
    bad=run(bt/"aapt","dump","badging",APK).decode()
    req("package: name='"+PKG+"' versionCode='25'" in bad,"Wrong candidate identity")
    (OUT/"phone-candidate.txt").write_text(hashlib.sha256(APK.read_bytes()).hexdigest()+"\n"+bad+"\n"+sig)
    req("Success" in run("adb","install",APK).decode(),"Candidate install failed")
    shell("am","start","-W","-n",ALIAS)
    for _ in range(35):
        if fg():break
        time.sleep(.8)
    req(fg(),"Launcher not foreground")
    time.sleep(5);key("BACK",2);safe_frame("phone-before-home")
    # App row then widget row then profile, Settings initial control focus.
    for _ in range(5):key("DPAD_UP",.4)
    key("DPAD_CENTER",1.5);safe_frame("phone-cc")
    key("DPAD_CENTER",1.5);safe_frame("phone-settings-root")
    for _ in range(4):key("DPAD_DOWN",.3)
    key("DPAD_CENTER",1.3);safe_frame("phone-settings-page")
    key("DPAD_CENTER",1)
    t=tree()
    req(any((n.get("text") or "").casefold()=="показать qr" for n in t.iter("node")),"Real pairing consent dialog absent")
    safe_frame("phone-trusted-network-consent")
    for _ in range(4):
        if focused_show_qr():break
        key("DPAD_RIGHT",.4)
    req(focused_show_qr(),"Unable to reach positive consent via D-pad")
    key("DPAD_CENTER",1.5)
    # From here, QR/URL may exist. Never dump raw frames/logs.
    print("Pairing requested with explicit controller consent; QR not written.")
if __name__=="__main__":
    try:main()
    except Exception as error:
        # Never stringify device errors, including potentially sensitive UI state.
        raise SystemExit("Phone opening blocked ("+type(error).__name__+")") from None
