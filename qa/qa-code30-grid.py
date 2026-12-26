#!/usr/bin/env python3
"""Real disposable Android D-pad grid editor QA, exact signed APK.
Arguments: APK unusedFIX unusedVPN OUT. QA_BASE29 must point to public 3.4.1.
This starts on a fresh emulator (not after another native installation).
Read-only preference snapshots inspect *synthetic* local settings only.
"""
import runpy, os, re, json, hashlib, time
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-native.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
SHA29="2527922dd373a3f763c0aadaa19b0cec7263ec940361ede0911d7541654678f7"
BASE29=Path(os.environ["QA_BASE29"])
DASH="unvrsl_dashboard_v1"

def press(k,n,wait=.24):
    for _ in range(n):key(k,wait)

def layout_prefs():
    return read_prefs(DASH)

def classic_semantics():
    p=layout_prefs(); native=read_prefs()
    keys={"center_clock":"true","clock_position":"-1","clock_style":"0","clock_size":"2",
        "center_weather":"true","show_clock_date":"true","order":"notes,weather,rates,news",
        "vpn_placement":"0","show_notes":"true","show_weather":"true","show_rates":"true",
        "show_news":"true","show_spotify":"false","show_media":"false"}
    values={k:p.get(k,v) for k,v in keys.items()}
    # A restored order canonicalizes the formerly implicit remaining IDs.
    values["order"]=",".join(dict.fromkeys(values["order"].split(",")+["notes","weather","rates","news","vpn","spotify","media"]))
    values["clock"]=native.get("clock","true")
    return values

def grid_editor():
    settings_open()
    # User's discoverable entry point, rather than a hidden debug action.
    key("DPAD_DOWN",.5);key("DPAD_CENTER",1.3)
    seek_row("расположение","размер")
    key("DPAD_CENTER",1.0);seek_row("компоновка","сет")
    key("DPAD_CENTER",1.4)
    t=snap_ocr("grid-editor-"+str(time.monotonic_ns()),1)
    req("компоновка" in t or "макет" in t,"Native grid preview not opened: "+t)

def info():
    # Mode4 opens with preset chip (1) selected; classic -> minimal -> info.
    key("DPAD_UP",.8)
    frame("preview-minimal-"+str(time.monotonic_ns()),1)
    key("DPAD_UP",.8)
    im=frame("preview-info-"+str(time.monotonic_ns()),1)
    # 4x2 physical screenshot: tall weather left, rates right top, news right bottom.
    title_at(im,0,0,"погода","info-weather")
    title_at(im,2,0,"курсы","info-rates")
    title_at(im,2,1,"новости","info-news")
    return im

def title_at(im,x,y,token,tag):
    w,h=im.size;u=min(w/16,h/9);cw=(w-1.50*u-3*.18*u)/4;ch=(6.1*u-2.65*u-.18*u)/2
    left=.75*u+x*(cw+.18*u);top=2.65*u+y*(ch+.18*u)
    # Each title must occur within its own rendered cell, not merely a
    # settings/list row elsewhere. Exclude neighboring cells and crop only
    # the title band to reject accidental overlap.
    # Interior title only: the preview cell borders confuse single-line
    # segmentation (e.g. visible Курсы was OCR-empty in run 51888294504).
    crop=im.crop((max(0,int(left+.06*u)),max(0,int(top+.07*u)),
        min(w,int(left+2.55*u)),min(h,int(top+.53*u))))
    zoom=crop.resize((crop.width*4,crop.height*4))
    stamp=tag+"-"+str(time.monotonic_ns())
    lang="eng" if token.isascii() else "rus"
    words=ocr_img(zoom,stamp,lang=lang,psm="7")
    if token not in words:words+="\n"+ocr_img(zoom,stamp+"-sparse",lang=lang,psm="11")
    if token not in words:
        # ES2 optical rim runs into the left of the title crop. Eliminate
        # low-contrast glass strokes, not characters: the title must still
        # OCR exactly within its own cell on high-contrast pixels.
        from PIL import ImageOps
        gray=ImageOps.grayscale(zoom)
        bg=gray.getpixel((gray.width-2,gray.height//2))
        binary=gray.point(lambda v: 0 if (v>185 if bg<128 else v<110) else 255)
        words+="\n"+ocr_img(binary,stamp+"-contrast",lang=lang,psm="7")
        if token not in words:words+="\n"+ocr_img(binary,stamp+"-contrast-word",lang=lang,psm="8")
    req(token in words,"No physical card title at cell "+str((x,y))+": "+words)

def resize_and_move():
    # Select weather (ID 1) and expand 2x2 -> full-width 4x1. 3x2
    # cannot fit with two two-cell neighbors and is skipped.
    key("DPAD_RIGHT",.25);key("DPAD_UP",.45)
    key("DPAD_RIGHT",.25);key("DPAD_UP",.8)
    im=frame("preview-weather-full-width-"+str(time.monotonic_ns()),1)
    title_at(im,0,0,"погода","wide-weather")
    title_at(im,0,1,"курсы","wide-rates-reflow")
    title_at(im,2,1,"новости","wide-news-reflow")
    # Full-width -> 1x1; then select the spatial editing mode, move one column.
    key("DPAD_UP",.7)
    im=frame("preview-weather-small-"+str(time.monotonic_ns()),1)
    title_at(im,0,0,"погода","small-weather")
    press("DPAD_LEFT",3)
    key("DPAD_DOWN",.5)  # mode4 -> mode3 (Сетка)
    press("DPAD_RIGHT",2)  # column adjustment chip
    key("DPAD_UP",.7)
    im=frame("preview-weather-moved-column-"+str(time.monotonic_ns()),1)
    title_at(im,1,0,"погода","moved-weather")
    # Move down into the full bottom row. DashboardGrid's deterministic
    # reflow moves the 2x1 rates card to the free left part of row 0;
    # moving weather back then moves rates right to avoid a new collision.
    key("DPAD_RIGHT",.25);key("DPAD_UP",.6)
    im=frame("preview-vertical-request-"+str(time.monotonic_ns()),1)
    title_at(im,1,1,"погода","vertical-moved")
    title_at(im,0,0,"курсы","vertical-rates-reflow")
    title_at(im,2,1,"новости","vertical-news")
    key("DPAD_DOWN",.6)
    restored=frame("preview-vertical-restored",1)
    title_at(restored,1,0,"погода","vertical-restored")
    title_at(restored,2,0,"курсы","vertical-rates-restored")
    title_at(restored,2,1,"новости","vertical-news-restored")
    # Current focus chip 3. Explicit apply: four Right gestures to chip 7.
    return 3

def apply_from(chip):
    press("DPAD_RIGHT",7-chip)
    key("DPAD_CENTER",1)
    frame("grid-applied-"+str(time.monotonic_ns()),1)

def verify_home(expected_size):
    close_to_home();launch()
    im=frame("custom-grid-"+str(expected_size[0])+"-"+str(time.monotonic_ns()),2,expected_size)
    title_at(im,1,0,"погода","persistent-weather")
    title_at(im,2,0,"курсы","persistent-rates")
    title_at(im,2,1,"новости","persistent-news")

def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    req("package:"+PKG not in shell("pm","list","packages",PKG).splitlines(),"Fresh AVD required for migration and native grid regression")
    req(hashlib.sha256(BASE29.read_bytes()).hexdigest()==SHA29,"Wrong baseline bytes")
    candidate_hash=hashlib.sha256(APK.read_bytes()).hexdigest()
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='30'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package and version")
    initial_home=stable_initial_home()
    req("Success" in run("adb","install",BASE29).decode(),"Baseline install failed")
    shell("cmd","package","set-home-activity",initial_home)
    launch();frame("baseline-first",5);key("BACK",2);frame("baseline-home")
    widgets_open();seek_row("заметки");key("DPAD_CENTER",1)
    seek_row("текст заметки");key("DPAD_CENTER",1.2)
    req(find_node(native_tree(),"Сохранить") is not None,"Note editor missing")
    shell("input","text","Grid30Note");key("BACK",.6);tap_native("Сохранить")
    close_to_home()
    req(layout_prefs().get("note")=="Grid30Note","Baseline note not persisted")
    legacy=classic_semantics()
    shell("cmd","package","set-home-activity",ALIAS)
    for _ in range(10):
        if current_home()==ALIAS:break
        time.sleep(1)
    req(current_home()==ALIAS,"Could not select baseline HOME")
    old_identity=identity()
    req("Success" in run("adb","install","-r",APK).decode(),"In-place signed upgrade failed")
    for _ in range(10):
        if current_home()==ALIAS:break
        time.sleep(1)
    req(identity()==old_identity and current_home()==ALIAS,"UID/HOME changed during migration")
    req(installed_hash()==candidate_hash,"Installed candidate bytes differ")
    launch();frame("classic-migrated-720",3,(1280,720))
    req(layout_prefs().get("grid_preset","0")=="0" and classic_semantics()==legacy,"Classic layout changed during migration")
    before={k:v for k,v in layout_prefs().items() if k.startswith("grid_")}
    grid_editor();info();chip=resize_and_move()
    req({k:v for k,v in layout_prefs().items() if k.startswith("grid_")}==before,"Preview wrote grid preferences before apply")
    req(classic_semantics()==legacy,"Preview wrote classic flags before apply")
    key("BACK",1);frame("preview-grid-cancelled",1)
    req({k:v for k,v in layout_prefs().items() if k.startswith("grid_")}==before and classic_semantics()==legacy,"Cancel changed persisted values")
    close_to_home()
    grid_editor();info()
    # Verify actual media and full-screen clock templates before selecting Info again.
    key("DPAD_UP",.85)
    media=frame("preset-media-720",1)
    title_at(media,0,0,"медиа","media-large")
    title_at(media,2,0,"spotify","spotify-top")
    key("DPAD_UP",.8)
    full=frame("preset-big-clock-720",1)
    crop=full.crop((int(full.width*.15),int(full.height*.20),int(full.width*.85),int(full.height*.80)))
    words=ocr_img(crop,"preset-clock-digits")
    req(re.search(r"\d{2}\s*:\s*\d{2}",words),"Full clock not rendered: "+words)
    key("DPAD_UP",.6) # custom
    frame("preset-custom-720",1)
    key("DPAD_UP",.6) # classic restores original, then choose Info again.
    frame("preset-classic-720",1)
    info();chip=resize_and_move();apply_from(chip)
    p=layout_prefs()
    req(p.get("grid_preset")=="5","Edited grid was not applied as custom")
    expected=p.get("grid_cells","")
    req(expected=="weather=1,rates=10,news=14","Unexpected saved cells: "+expected)
    req(p.get("note")=="Grid30Note","Note lost on preset apply")
    verify_home((1280,720))
    shell("am","force-stop",PKG);launch();frame("cold-custom-grid",2)
    req(layout_prefs().get("grid_cells")==expected,"Grid lost on cold launch")
    verify_home((1280,720))
    shell("wm","size","1920x1080");shell("wm","density","240");time.sleep(4);launch()
    verify_home((1920,1080))
    # Switching back to Classic restores the actual pre-grid user layout.
    grid_editor();key("DPAD_UP",.65);apply_from(1);close_to_home()
    req(layout_prefs().get("grid_preset")=="0" and classic_semantics()==legacy,"Classic snapshot was not restored")
    req(layout_prefs().get("note")=="Grid30Note","Note lost switching Classic")
    grid_editor();key("DPAD_DOWN",.65);apply_from(1)
    req(layout_prefs().get("grid_preset")=="5" and layout_prefs().get("grid_cells")==expected,"Custom desk was not restored")
    verify_home((1920,1080))
    req(identity()==old_identity and current_home()==ALIAS,"HOME/identity changed after editing")
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace")
    (OUT/"grid-logcat.txt").write_text(logs)
    req(not re.search(r"(?s)FATAL EXCEPTION:.{0,600}Process: "+re.escape(PKG),logs),"Launcher crash")
    req("altvOS could not start:" not in logs,"Native start failure")
    result={"native_grid_migration":True,"baseline":SHA29,"candidate":candidate_hash,"versionCode":30,
        "real_720_1080":True,"presets_actual":True,"resize_reflow_actual":True,"column_move_actual":True,
        "cancel_no_write":True,"apply_cold_persisted":True,"classic_restored":True,"custom_restored":True,
        "note_preserved":True,"same_home_and_identity":True,"cells":expected}
    (OUT/"code30-grid-result.json").write_text(json.dumps(result,ensure_ascii=False,indent=2));print(json.dumps(result,ensure_ascii=False))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("grid-failure");(OUT/"grid-failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
