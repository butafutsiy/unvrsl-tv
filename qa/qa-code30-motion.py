#!/usr/bin/env python3
"""Real D-pad UI checks for code30 motion/avatar/labels.
Usage: python qa-code30-motion.py SIGNED.apk [optional fixture.apk or unused.apk] unused.apk OUT
Runs only on disposable AVD. Existing installed code30 is accepted so this can
follow a native migration test. Never touches customer hardware or contacts.
"""
import runpy, re, time, json
from pathlib import Path
from PIL import ImageChops,ImageStat
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-native.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})

def setting(*tokens):
    for _ in range(24):key("DPAD_UP",.08)
    seek_row(*tokens,limit=24)

def choose(key_name,tokens,target,count,default=0):
    setting(*tokens)
    current=int(read_prefs().get(key_name,str(default)))
    current=current if 0<=current<count else default
    for _ in range((target-current)%count):
        key("DPAD_RIGHT",.7)
    req(int(read_prefs().get(key_name,str(default)))==target,"native preference not applied: "+key_name)
    return True

def choose_page(*tokens):
    settings_open();setting(*tokens);key("DPAD_CENTER",1.3)

def label_crop(tag,im):
    w,h=im.size
    crop=im.crop((int(w*.04),int(h*.675),int(w*.96),int(h*.735)))
    crop=crop.resize((crop.width*3,crop.height*3))
    text=ocr_img(crop,tag+"-labels",psm="11")
    if not any(x in text for x in ("calendar","camera","clock","chrome")):
        for i in range(4):
            x0=(.119+i*.155)*w;x1=x0+.14*w
            label=im.crop((int(x0),int(h*.691),int(x1),int(h*.726)))
            text+="\n"+ocr_img(label.resize((label.width*4,label.height*4)),tag+"-dock-"+str(i),lang="eng",psm="7")
    return text

def leftmost():
    # Returning from settings or the Android HOME intent already focuses
    # the dock. A blind Down here actually opened the full app library in
    # run 51888294504, so the subsequent crop was not the dock at all.
    im=frame("motion-dock-before-"+str(time.monotonic_ns()),.4)
    w,h=im.size
    heading=im.crop((0,0,int(w*.4),int(h*.15)))
    text=ocr_img(heading,"motion-header-"+str(time.monotonic_ns()),psm="11")
    if "приложения" in text:key("BACK",.8)
    for _ in range(6):key("DPAD_LEFT",.12)
    req(fg(PKG),"focus navigation launched a package")

def focus_dock_slot(slot,count):
    # At zero magnification the actual native focus outline is a bright
    # horizontal stroke on the tile's top edge. Confirm the selected slot
    # visually before pressing OK (the old blind left sequence hit Camera).
    for attempt in range(count+6):
        im=frame("motion-focus-slot-"+str(time.monotonic_ns()),.65)
        w,h=im.size
        u=min(w/16,h/9);step=298*u/120
        scores=[]
        for i in range(count):
            center=w/2+(i-(count-1)/2)*step
            xs=range(int(center-.56*u),int(center+.56*u)+1)
            scores.append(max(sum(min(im.getpixel((x,y)))>233 for x in xs)/len(xs)
                for y in range(int(h*.739),int(h*.750))))
        seen=max(range(count),key=lambda i:scores[i])
        if scores[seen]>.70 and sum(v>.70 for v in scores)==1:
            if seen==slot:return im
            key("DPAD_LEFT" if seen>slot else "DPAD_RIGHT",.7)
            continue
        heading=im.crop((0,0,int(w*.4),int(h*.15)))
        txt=ocr_img(heading,"motion-focus-header-"+str(time.monotonic_ns()),psm="11")
        key("BACK" if "приложения" in txt else "DPAD_DOWN",.7)
    raise RuntimeError("Could not verify dock slot "+str(slot)+" ring scores "+repr(scores))

def verify_version():
    observed=shell("dumpsys","package",PKG)
    req(re.search(r"versionCode=30(?:\D|$)",observed)!=None,"wrong installed version")
    req(installed_hash()==hashlib.sha256(APK.read_bytes()).hexdigest(),"installed APK mismatch")

def main():
    req(shell("getprop","ro.kernel.qemu")=="1","only disposable emulator")
    old_home=stable_initial_home()
    if not shell("pm","path",PKG).startswith("package:"):
        if FIX.is_file():req("Success" in run("adb","install",FIX).decode(),"fixture install")
        req("Success" in run("adb","install",APK).decode(),"candidate install")
        launch();frame("motion-intro",5);key("BACK",2)
    verify_version()
    launch();frame("motion-initial",3)
    # Pin only in this test emulator so HOME returns to the selected launcher.
    shell("cmd","package","set-home-activity",ALIAS)
    for _ in range(10):
        if current_home()==ALIAS:break
        time.sleep(1)
    req(current_home()==ALIAS,"could not choose disposable HOME")
    choose_page("главный","экран")
    choose("dock_labels",("подписи","плитками"),2,3,1)
    choose("dock_scale",("масштаб","выборе"),0,5,2)
    choose("motion_mode",("режим","анимации"),1,2,0)
    close_to_home();leftmost()
    im=frame("motion-labels-all",2)
    all_txt=label_crop("motion-all",im)
    # Actual default AVD package labels, not synthetic titles.
    recognizable=any(x in all_txt for x in ["calendar","camera","clock","chrome","календар","камера","часы","настрой"])
    req(recognizable,"app label OCR failed: "+all_txt)
    for _ in range(10):
        key("DPAD_RIGHT",.12);key("DPAD_LEFT",.12)
        req(fg(PKG),"D-pad navigation caused unintended launch")
    choose_page("оформление")
    choose("avatar_style",("аватар",),4,7)
    choose("avatar_shape",("форма","аватар"),1,2)
    close_to_home()
    before=frame("motion-cat-avatar",2)
    w,h=before.size;region=(int(w*.92),int(h*.03),w,int(h*.14))
    choose_page("оформление")
    choose("avatar_style",("аватар",),3,7)
    close_to_home()
    after=frame("motion-robot-avatar",2)
    diff=sum(ImageStat.Stat(ImageChops.difference(before.crop(region),after.crop(region))).mean)/3
    req(diff>1,"avatar visual did not change")
    # Select a real safe pinned app from package preferences. Prefer the
    # fixture or an actual built-in Clock/Calendar (no camera/audio/network).
    favorites=read_prefs().get("favorites","").splitlines()
    safe=("qa.unvrsl.catalogfixture","com.google.android.deskclock","com.android.deskclock","com.google.android.calendar")
    selected=next(((i,p) for target in safe for i,p in enumerate(favorites[:6]) if p==target),None)
    req(selected is not None,"no safe pinned fixture/clock/calendar: "+repr(favorites))
    slot,target=selected
    for n in range(4):
        focus_dock_slot(slot,min(6,len(favorites)))
        req(fg(PKG),"focus moved out of Home")
        frame("motion-before-real-launch-"+str(n),.5)
        key("DPAD_CENTER",1);wait_fg(target)
        frame("motion-real-app-"+str(n),.4)
        key("HOME",1.5);wait_fg(PKG)
        frame("motion-return-"+str(n),1)
        req(current_home()==ALIAS,"launch changed HOME")
    # Check persisted settings after cold restart.
    shell("am","force-stop",PKG);launch();frame("motion-restart",2)
    p=read_prefs()
    expected={"dock_labels":"2","dock_scale":"0","zoom":"false","motion_mode":"1","avatar_style":"3","avatar_shape":"1"}
    req(all(str(p.get(k))==v for k,v in expected.items()),"cold prefs mismatch")
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace")
    req("altvOS could not start:" not in logs,"native start failure")
    req(not re.search(r"(?s)FATAL EXCEPTION:.{0,600}Process: "+re.escape(PKG),logs),"Launcher crash")
    result={"versionCode":30,"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),
            "actual_label_ocr":all_txt,"avatar_visual_mean_delta":diff,"launch_target":target,
            "launch_return_cycles":4,"navigation_no_launch":True,"home_preserved":True,
            "prefs_persisted":expected,"physical_tv_verified":False}
    (OUT/"code30-motion-result.json").write_text(json.dumps(result,ensure_ascii=False,indent=2))
    print(json.dumps(result,ensure_ascii=False,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("motion-failure");(OUT/"motion-failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
