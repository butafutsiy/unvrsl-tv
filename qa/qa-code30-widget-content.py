#!/usr/bin/env python3
"""Native D-pad content-format acceptance on a fresh disposable emulator.
Run with the same argv shape as qa-code25-native.py: CANDIDATE.apk UNUSED UNUSED OUT.
Grid layout and public provider caches are synthetic rendering fixtures; choices
and note contents are created via the actual native settings UI. No fixture is
installed on the user's TV; do not run on a non-emulator device.
"""
import runpy, os, re, json, hashlib, time, datetime
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-native.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
DASH="unvrsl_dashboard_v1"
PREF="/data/user/0/"+PKG+"/shared_prefs/"+DASH+".xml"
NOTE="WidgetFirst\nWidgetSecond\nWidgetThird"

def prefs():return read_prefs(DASH)
def open_widgets():
    settings_open();seek_row("виджеты");key("DPAD_CENTER",1.1)
    assert_text(snap_ocr("content-widgets-"+str(time.monotonic_ns())),"виджеты","часы")
def open_widget(*label):
    open_widgets()
    if label==("погода",):
        # Root includes a separate inline-weather toggle ahead of the card.
        # Reach it first, then seek the actual weather-card settings page.
        seek_row("погода","рядом");key("DPAD_DOWN",.5)
    seek_row(*label);key("DPAD_CENTER",1.1)
    if label!=("заметки",): assert_text(snap_ocr("content-page-"+str(time.monotonic_ns())),"формат","карточки")
def note_preview_toggle():
    # The first row is 'Живой предпросмотр'; the actual private-note
    # opt-in row follows the native 'Текст заметки' editor row.
    seek_row("текст","заметки");key("DPAD_DOWN",.55)
    req("предпросмотр" in selected_label(),"Actual note preview row missing")
    key("DPAD_CENTER",.8)
def choose(*label,direction="DPAD_RIGHT",pref,expected,count=5):
    seek_row(*label)
    for _ in range(count):
        if prefs().get(pref)==str(expected):return
        key(direction,.7)
    req(prefs().get(pref)==str(expected),f"UI setting {pref} failed to become {expected}: {prefs().get(pref)}")
def set_fixture_layout(id):
    """Only synthetic cache + layout fixture; do not modify note/format/rate selection."""
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable emulator only")
    shell("am","force-stop",PKG)
    # adbd can briefly return a nonzero restart result despite successfully
    # changing UID. Retry transport only on the already-verified disposable AVD.
    for attempt in range(3):
        try:adb_short("root",timeout=20)
        except (sp.TimeoutExpired,sp.CalledProcessError):pass
        time.sleep(2)
        try:adb_uid("0");break
        except RuntimeError:
            if attempt==2:raise
            try:adb_short("reconnect",timeout=5)
            except (sp.TimeoutExpired,sp.CalledProcessError):pass
    try:
        prefix="/data/user/0/"+PKG
        user=shell("stat","-c","%u",prefix)
        tree=ET.fromstring(run("adb","exec-out","cat",PREF))
        original={n.get("name"):n.text if n.tag=="string" else n.get("value") for n in tree}
        now=int(shell("date","+%s"))*1000
        day=datetime.datetime.fromtimestamp(now/1000,datetime.timezone.utc).date()
        dates=[(day+datetime.timedelta(days=i)).isoformat() for i in range(7)]
        previous_dates=[(day-datetime.timedelta(days=6-i)).isoformat() for i in range(7)]
        city=original.get("city","Иркутск")
        weather={"received":now,"query":city,"place":city,"temperature":-18,"feels":-24,"condition":"Снег","observed":dates[0]+"T00:00","wind":14.2,"precip":0,
            "hourly":[{"time":dates[0]+f"T{i:02}:00","hour":f"{i:02}:00","temperature":-24+i/2,"code":71,"probability":40,"precip":0,"wind":13.2} for i in range(24)],
            "daily":[{"day":d,"min":-32+i,"max":-19+i,"code":71,"precip":1.2,"wind":14.2} for i,d in enumerate(dates)]}
        rates={"received":now,"fiat_date":dates[0],"fiat_source":"Тестовая котировка","crypto_received":now,"crypto_source":"Тестовая котировка","USD":81.9,"EUR":92.24,"CNY":11.31,"THB":2.58,"TRY":2.45,"BTC":99000.5,"ETH":3480,"SOL":199.22,"USDT":1.001,
            "fiat_seen":{x:now for x in ("USD","EUR","CNY","THB","TRY")},"crypto_seen":{x:now for x in ("BTC","ETH","SOL","USDT")},"history":{"TRY":{d:2.1+i/10 for i,d in enumerate(previous_dates)},"USD":{d:80+i/4 for i,d in enumerate(previous_dates)}}}
        news={"received":now,"source":"Хабр · тест","items":[{"title":f"Widget headline {i+1}","link":"https://habr.com/ru/news/12345/","pubDate":dates[0]} for i in range(5)]}
        values={"grid_preset":5,"grid_cells":id+"=16","clock_position":8,"center_clock":False,"center_weather":False,"vpn_placement":0,
            "data_weather":json.dumps(weather,ensure_ascii=False),"data_rates":json.dumps(rates,ensure_ascii=False),"data_news":json.dumps(news,ensure_ascii=False),"error_weather":False,"error_rates":False,"error_news":False}
        for item in ("weather","rates","notes","news","spotify","media"):values["show_"+item]=item==id
        for k,v in values.items():
            for n in list(tree):
                if n.get("name")==k:tree.remove(n)
            if isinstance(v,bool):ET.SubElement(tree,"boolean",name=k,value=str(v).lower())
            elif isinstance(v,int):ET.SubElement(tree,"int",name=k,value=str(v))
            else:n=ET.SubElement(tree,"string",name=k);n.text=v
        dst=OUT.parent/"widget-content-fixture.xml";dst.write_bytes(ET.tostring(tree,encoding="utf-8",xml_declaration=True))
        run("adb","push",dst,"/data/local/tmp/widget-content-fixture.xml")
        shell("cp","/data/local/tmp/widget-content-fixture.xml",PREF);shell("chown",user+":"+user,PREF);shell("chmod","600",PREF);shell("restorecon",PREF)
        committed={n.get("name"):n.text if n.tag=="string" else n.get("value") for n in ET.fromstring(run("adb","exec-out","cat",PREF))}
        for k in ("note","note_preview","weather_format","rates_format","rates_selection","note_size","note_align"):
            req(original.get(k)==committed.get(k),"Fixture unexpectedly edited UI preference "+k)
    finally:
        try:adb_short("unroot",timeout=20)
        except (sp.TimeoutExpired,sp.CalledProcessError):pass
        time.sleep(2);adb_uid("2000")
    launch();frame("fixture-"+id,2)
    return dates

def note_editor():
    open_widget("заметки");seek_row("текст","заметки");key("DPAD_CENTER",1.2)
    req(find_node(native_tree(),"Сохранить") is not None,"Native note editor missing")
    for i,part in enumerate(NOTE.split("\n")):
        if i:key("ENTER",.15)
        shell("input","text",part)
    key("BACK",.7);tap_native("Сохранить")
    req(prefs().get("note")==NOTE,"Actual multi-line native note not saved")
    close_to_home();req("widgetfirst" not in snap_ocr("privacy-before"),"Private note exposed without consent")

def check_weather():
    dates=set_fixture_layout("weather")
    open_widget("погода")
    choose("формат","карточки",pref="weather_format",expected=3)
    im=frame("weather-format-selected")
    # Read the right-hand value separately from the settings label. On the
    # actual 720p capture the full-page OCR loses the numeral in “7 дней”.
    w,h=im.size
    crop=im.crop((int(w*.832),int(h*.725),int(w*.963),int(h*.774)))
    text=ocr_img(crop.resize((crop.width*4,crop.height*4)),"weather-format-value",psm="7")
    req(re.search(r"7\s*дн",text) is not None,"Seven-day format not visibly selected: "+text)
    close_to_home();im=frame("large-weather-seven-day",2)
    txt=ocr_img(im,"large-weather-seven-day")
    # The seven-day fixture is a 2x2 card at column 0, row 0.
    # Its title is visibly present even when full-frame OCR drops "По".
    w,h=im.size
    crop=im.crop((int(w*.053),int(h*.309),int(w*.24),int(h*.351)))
    title=ocr_img(crop.resize((crop.width*4,crop.height*4)),"weather-card-title",lang="rus",psm="7")
    req("погода" in title,"No weather card on native home: "+title)
    # Full row OCR can miss punctuation. Require several distinct date labels,
    # not mere presence of the title or preference alone.
    normalized=re.sub(r"\s*([.,/])\s*",r"\1",txt).replace(",",".").replace("/",".")
    labels=[d[8:10]+"."+d[5:7] for d in dates]
    seen=[d for d in labels if d in normalized]
    req(len(seen)>=3,"Native seven-day card doesn't expose several date rows: "+txt)
    open_widget("погода");choose("формат","карточки",pref="weather_format",expected=1)
    close_to_home();txt=snap_ocr("large-weather-hourly",2)
    req(any(label in txt for label in ("04:00","08:00","12:00","16:00","20:00")),"No visible hourly row: "+txt)
    return seen

def check_rates():
    set_fixture_layout("rates")
    open_widget("курсы");choose("формат","карточки",pref="rates_format",expected=1)
    seek_row("try");key("DPAD_CENTER",.8)
    req(prefs().get("rates_selection")=="USD,EUR,CNY,TRY","Native TRY selection failed")
    key("DPAD_LEFT",.8);req(prefs().get("rates_selection")=="USD,EUR,TRY,CNY","Native TRY order move failed")
    close_to_home();txt=snap_ocr("large-rates-table",2)
    for token in ("usd","eur","try"):
        req(token in txt,"Native currency table missing "+token+": "+txt)
    open_widget("курсы");choose("формат","карточки",pref="rates_format",expected=2)
    close_to_home();txt=snap_ocr("large-rates-week-graph",2)
    req("try" in txt and "usd" in txt,"Native graph missing selected measured series")
    shell("am","force-stop",PKG);launch();req(prefs().get("rates_selection")=="USD,EUR,TRY,CNY","Rates order lost on real restart")
    return prefs().get("rates_selection")

def check_note():
    set_fixture_layout("notes")
    open_widget("заметки");note_preview_toggle()
    req(prefs().get("note_preview")=="true","Native opt-in not saved")
    choose("размер","текста",pref="note_size",expected=2)
    choose("выравнивание","текста",pref="note_align",expected=1)
    close_to_home();txt=snap_ocr("large-note-three-lines",2)
    for token in ("widgetfirst","widgetsecond","widgetthird"):
        req(token in txt.replace(" ",""),"Native note missing line "+token+": "+txt)
    shell("am","force-stop",PKG);launch()
    p=prefs();req(p.get("note")==NOTE and p.get("note_size")=="2" and p.get("note_align")=="1","Note or formatting lost on restart")
    open_widget("заметки");note_preview_toggle()
    close_to_home();req(prefs().get("note_preview")=="false","Native opt-out not saved")
    req("widgetfirst" not in snap_ocr("privacy-after"),"Private note exposed after native opt-out")

def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable emulator only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    version=os.environ.get("QA_VERSION_CODE","30")
    req("Signer #1 certificate SHA-256 digest: "+CERT in run(bt/"apksigner","verify","--print-certs",APK).decode(),"Wrong candidate signer")
    req("package: name='"+PKG+"' versionCode='"+version+"'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong candidate package/version")
    req(PKG not in shell("pm","list","packages",PKG),"Fresh AVD required; native test must not overwrite an existing profile")
    prior=os.environ.get("QA_BASE29")
    if prior:
        old=Path(prior);req(hashlib.sha256(old.read_bytes()).hexdigest()=="2527922dd373a3f763c0aadaa19b0cec7263ec940361ede0911d7541654678f7","Wrong baseline APK")
        req("Success" in run("adb","install",old).decode(),"Baseline install failed")
    else:req("Success" in run("adb","install",APK).decode(),"Candidate install failed")
    launch();frame("content-first-launch",5);key("BACK",2);frame("content-home")
    note_editor()
    if prior:
        old_identity=identity();old=prefs()
        req("Success" in run("adb","install","-r",APK).decode(),"Signed upgrade failed")
        req(identity()==old_identity and prefs()==old,"Upgrade erased baseline prefs")
        launch();frame("content-upgraded-home",2)
    req(installed_hash()==hashlib.sha256(APK.read_bytes()).hexdigest(),"Wrong installed candidate bytes")
    run("adb","logcat","-c")
    date_rows=check_weather();rate_order=check_rates();check_note()
    logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace")
    (OUT/"widget-content-logcat.txt").write_text(logs)
    req(not re.search(r"(?s)FATAL EXCEPTION:.{0,600}Process: "+re.escape(PKG),logs),"Launcher Java crash")
    req(not re.search(r"Fatal signal.*"+re.escape(PKG),logs),"Launcher native crash")
    (OUT/"widget-content-result.json").write_text(json.dumps({"candidate_sha":hashlib.sha256(APK.read_bytes()).hexdigest(),"rendering_fixture":True,"native_weather_format":True,"visible_week_dates":date_rows,"native_rates_order":rate_order,"native_multiline_note_and_privacy":True,"actual_baseline_upgrade":bool(prior)},indent=2))

if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("widget-content-failure");(OUT/"widget-content-failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
