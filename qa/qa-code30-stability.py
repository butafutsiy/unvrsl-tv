#!/usr/bin/env python3
"""Signed candidate regression, disposable emulator only. Real input and screenshots."""
import runpy, os, re, json, hashlib, time
from pathlib import Path
from PIL import Image,ImageStat,ImageChops
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-native.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
SHA29="2527922dd373a3f763c0aadaa19b0cec7263ec940361ede0911d7541654678f7"
BASE=Path(os.environ["QA_BASE29"])
def pid():
    return shell("pidof",PKG).split()[0]
def pss():
    dump=shell("dumpsys","meminfo",PKG)
    m=re.search(r"TOTAL PSS:\s*(\d+)",dump) or re.search(r"^\s*TOTAL\s+(\d+)",dump,re.M)
    return int(m.group(1)) if m else None
def sample(im,x,y,dx=.008,dy=.004):
    w,h=im.size
    return ImageStat.Stat(im.crop((int(w*(x-dx)),int(h*(y-dy)),int(w*(x+dx)),int(h*(y+dy))))).mean
def seed_mixed_wallpaper():
    # Create a synthetic private data fixture only in this disposable emulator.
    # No production profile is accessed. Set the same phone upload output path.
    im=Image.new("RGB",(1920,1080),(224,225,222))
    from PIL import ImageDraw
    d=ImageDraw.Draw(im);d.rectangle((750,370,1920,720),fill=(28,39,51))
    local=OUT.parent/"synthetic-wall.jpg";im.save(local,quality=95)
    shell("am","force-stop",PKG)
    run("adb","push",local,"/data/local/tmp/code30-wall.jpg")
    run("adb","root");time.sleep(2);adb_uid("0")
    prefix="/data/user/0/"+PKG
    user=shell("stat","-c","%u",prefix)
    shell("mkdir","-p",prefix+"/files")
    shell("cp","/data/local/tmp/code30-wall.jpg",prefix+"/files/phone-custom-wall.jpg")
    pref=prefix+"/shared_prefs/unvrsl_altvos_v040.xml"
    raw=run("adb","exec-out","cat",pref)
    import xml.etree.ElementTree as ET
    tree=ET.fromstring(raw)
    for k in ("phoneWall","wall","phoneEpoch"):
        for n in list(tree):
            if n.get("name")==k:tree.remove(n)
    ET.SubElement(tree,"boolean",name="phoneWall",value="true")
    ET.SubElement(tree,"boolean",name="wall",value="true")
    ET.SubElement(tree,"long",name="phoneEpoch",value="123456789")
    dst=OUT.parent/"synthetic-prefs.xml";dst.write_bytes(ET.tostring(tree,encoding="utf-8",xml_declaration=True))
    run("adb","push",dst,"/data/local/tmp/code30-prefs.xml")
    shell("cp","/data/local/tmp/code30-prefs.xml",pref)
    shell("chown",user+":"+user,pref,prefix+"/files/phone-custom-wall.jpg")
    shell("chmod","600",pref,prefix+"/files/phone-custom-wall.jpg")
    shell("restorecon",pref,prefix+"/files/phone-custom-wall.jpg")
    # Explicitly opt the synthetic note into home-screen display. Preserve the
    # native editor result rather than injecting note text.
    note_pref=prefix+"/shared_prefs/unvrsl_dashboard_v1.xml"
    tree=ET.fromstring(run("adb","exec-out","cat",note_pref))
    for n in list(tree):
        if n.get("name")=="note_preview":tree.remove(n)
    ET.SubElement(tree,"boolean",name="note_preview",value="true")
    dst.write_bytes(ET.tostring(tree,encoding="utf-8",xml_declaration=True))
    run("adb","push",dst,"/data/local/tmp/code30-prefs.xml")
    shell("cp","/data/local/tmp/code30-prefs.xml",note_pref)
    shell("chown",user+":"+user,note_pref)
    shell("chmod","600",note_pref)
    shell("restorecon",note_pref)
    run("adb","unroot");time.sleep(2);adb_uid("2000")
    launch()
    for i in range(12):
        im=frame("fixture-wall-"+str(i),1)
        if sum(sample(im,.10,.10))/3>150 and sum(sample(im,.80,.52))/3<120:break
    else:raise RuntimeError("Synthetic mixed wallpaper not loaded")
def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    req(hashlib.sha256(BASE.read_bytes()).hexdigest()==SHA29,"Wrong previous release")
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='30'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package and version")
    initial_home=stable_initial_home()
    # Make the original system launcher an explicit selection. Without this,
    # adding another HOME handler to an unpinned fresh AVD may legitimately
    # produce ResolverActivity, indistinguishable from an app reassignment.
    shell("cmd","package","set-home-activity",initial_home)
    req(current_home()==initial_home,"Could not pin original test HOME")
    homes={"original":initial_home}
    req("Success" in run("adb","install",BASE).decode(),"Prior release install failed")
    homes["after_base_install"]=current_home()
    # Android invalidates its preferred handler when the installed HOME
    # handler set changes. Baseline 28 independently reproduces this.
    # Re-select system HOME after the baseline install, before launching 28.
    # Only permit the unchanged original or Android's resolver, never
    # an unexpected third-party launcher. No re-pin after upgrading to 29.
    req(homes["after_base_install"] in (initial_home,"android/com.android.internal.app.ResolverActivity"),"Unexpected HOME on baseline install: "+str(homes))
    if homes["after_base_install"] != initial_home:
        shell("cmd","package","set-home-activity",initial_home)
    for _ in range(10):
        homes["baseline_pinned"]=current_home()
        if homes["baseline_pinned"]==initial_home:break
        time.sleep(1)
    req(homes["baseline_pinned"]==initial_home,"Could not restore baseline HOME: "+str(homes))
    launch();frame("baseline-first",5);key("BACK",2);frame("baseline-home")
    homes["after_baseline_launch"]=current_home()
    req(homes["after_baseline_launch"]==initial_home,"Baseline launch changed HOME: "+str(homes))
    # Set a native note using actual UI before the upgrade.
    widgets_open()
    seek_row("заметки");key("DPAD_CENTER",1)
    seek_row("текст заметки");key("DPAD_CENTER",1.3)
    req(find_node(native_tree(),"Сохранить") is not None,"Note editor missing")
    shell("input","text","Glass30Note");key("BACK",.6);tap_native("Сохранить")
    close_to_home()
    req(read_prefs("unvrsl_dashboard_v1").get("note")=="Glass30Note","Baseline note not persisted")
    seed_mixed_wallpaper()
    baseline=frame("29-mixed-home",2);cc_open();base_panel=frame("29-control-center",1);key("BACK",1)
    # Geometric gap: y=173/720, between 167px and 179px edges. Sample
    # only its central 6 pixels at 720p (9 at 1080p), not rounded rims.
    points=[(.805,173/720),(.945,173/720),(.10,.18)]
    old_gaps=[max(abs(a-b) for a,b in zip(sample(baseline,x,y),sample(base_panel,x,y))) for x,y in points]
    req(max(old_gaps)<6,"Published 3.4.1 baseline glass unexpected: "+str(old_gaps))
    homes["before_selection"]=current_home()
    req(homes["before_selection"]==initial_home,"Original HOME changed before selection: "+str(homes))
    # Emulate the user's actual chosen default before upgrade (disposable AVD only).
    shell("cmd","package","set-home-activity",ALIAS)
    for _ in range(10):
        selected=current_home()
        if selected==ALIAS:break
        time.sleep(1)
    homes["selected_before_upgrade"]=selected
    req(selected==ALIAS,"Could not select test HOME: "+str(homes))
    uid=identity();old=read_prefs("unvrsl_dashboard_v1")
    req("Success" in run("adb","install","-r",APK).decode(),"Signed in-place upgrade failed")
    req(identity()==uid,"UID or firstInstallTime changed")
    homes["after_upgrade"]=current_home()
    # Record the immediate resolver, then allow for asynchronous package
    # manager role reconciliation, without resetting or changing selection.
    for _ in range(10):
        homes["after_upgrade_settled"]=current_home()
        if homes["after_upgrade_settled"]==selected:break
        time.sleep(1)
    req(homes["after_upgrade_settled"]==selected,"HOME changed after upgrade: "+str(homes))
    req(read_prefs("unvrsl_dashboard_v1")==old,"Dashboard prefs changed before startup")
    req(installed_hash()==hashlib.sha256(APK.read_bytes()).hexdigest(),"Installed APK mismatch")
    launch();frame("30-initial",4);run("adb","logcat","-c")
    summary=[]
    for w,h,d in [(1280,720,160),(1920,1080,240)]:
        if h==1080:
            shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
        home=frame(f"30-{h}-home",2,(w,h));wait_fg(PKG)
        # Notes text and cards must remain visible after upgrade on mixed wallpaper.
        word=ocr_img(home.crop((int(w*.04),int(h*.38),int(w*.96),int(h*.60))),f"30-{h}-widgets")
        for token in ("заметки","glass30note","курсы","новости"):
            req(token in word,"Missing actual visible "+token+": "+word)
        cc_open(); opened=frame(f"30-{h}-control-center",1,(w,h))
        # Main area between the top two button rows, and far-left clear background.
        gaps=[max(abs(a-b) for a,b in zip(sample(home,x,y),sample(opened,x,y))) for x,y in points]
        req(max(gaps)<6,"Control sheet still casts a visible veil across empty gaps: "+str(gaps))
        # Both top-row capsules sit fully on the near-gray synthetic wallpaper.
        # Probe their unlabelled top/centre area, away from the focused rim,
        # to catch a blue/teal optical fill like the user's physical TV photo.
        neutral_points=[(.794,1.14/9),(.910,1.14/9)]
        spread=[max(sample(opened,x,y,.004,.003))-min(sample(opened,x,y,.004,.003)) for x,y in neutral_points]
        req(max(spread)<24,"Unexpected saturated control glass on neutral wallpaper: "+str(spread))
        key("BACK",.65)
        # Warm the renderer, then stress the same navigation path repeatedly.
        for _ in range(3):cc_open();key("BACK",.4)
        start_pid=pid();m0=pss()
        for n in range(20):
            to_profile();key("DPAD_CENTER",.5);req(fg(PKG),"Foreground lost opening controls")
            key("DPAD_RIGHT",.12);key("DPAD_LEFT",.12);key("BACK",.42)
            req(fg(PKG) and pid()==start_pid,"Process restarted or left foreground")
            if n in (4,9,19):
                frame(f"30-{h}-stress-{n+1}",.1,(w,h))
                cc_open()
                again=frame(f"30-{h}-panel-reopen-{n+1}",.1,(w,h))
                repeated=[max(sample(again,x,y,.004,.003))-min(sample(again,x,y,.004,.003)) for x,y in neutral_points]
                req(max(repeated)<24,"Saturated control glass after reopening: "+str(repeated))
                spread=[max(a,b) for a,b in zip(spread,repeated)]
                key("BACK",.42)
                req(fg(PKG) and pid()==start_pid,"Process restarted during verified panel cycle")
        time.sleep(2);m1=pss()
        req(m0 is not None and m1 is not None,"No process memory measurement")
        # Warm-up/allocator caching allowed; report actual measurements.
        req(m1-m0<98304,"PSS grew more than 96 MiB across 20 control cycles")
        summary.append({"resolution":[w,h],"gap_delta_max_rgb":gaps,"neutral_control_channel_spread":spread,"stable_cycles":20,"pss_before_kib":m0,"pss_after_kib":m1})
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace")
    (OUT/"logcat.txt").write_text(logs)
    req(not re.search(r"(?s)FATAL EXCEPTION:.{0,600}Process: "+re.escape(PKG),logs),"Launcher Java crash")
    req(not re.search(r"Fatal signal.*"+re.escape(PKG),logs),"Launcher native crash")
    req("altvOS could not start:" not in logs,"Native start failure")
    req(read_prefs("unvrsl_dashboard_v1").get("note")=="Glass30Note","Note lost")
    homes["after_stress"]=current_home()
    (OUT/"home-evidence.json").write_text(json.dumps(homes,indent=2))
    (OUT/"memory-evidence.json").write_text(json.dumps(summary,indent=2))
    req(homes["after_stress"]==selected,"Unexpected HOME reassignment: "+str(homes))
    renderer=[x.strip() for x in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in x or "OpenGL ES" in x]
    if os.environ.get("GRAPHICS")=="es2-request":req(any("OpenGL ES 2." in x for x in renderer),"ES2 not verified")
    (OUT/"code30-result.json").write_text(json.dumps({"candidate_sha":hashlib.sha256(APK.read_bytes()).hexdigest(),"upgrade_same_identity":True,"note_preserved":True,"homes":homes,"baseline_gap_delta_max_rgb":old_gaps,"renderer":renderer,"results":summary},indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure");(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
