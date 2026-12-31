"""Adaptive content acceptance: real signed native screenshots, synthetic provider caches, disposable AVD only."""
from datetime import datetime, timedelta, timezone
import json
import re
import time
import xml.etree.ElementTree as ET

def verify_widgets(q):
    req=q["req"]
    shell=q["shell"]
    run=q["run"]
    frame=q["frame"]
    ocr=q["ocr_img"]
    out=q["OUT"]
    pkg=q["PKG"]
    pref="/data/user/0/"+pkg+"/shared_prefs/"+q["DASH"]+".xml"
    launcher_pref="/data/user/0/"+pkg+"/shared_prefs/"+q["LAUNCHER"]+".xml"
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD required")
    shell("am","force-stop",pkg)
    with q["fixture_root"]() as (_,read):
        original=read(pref)
        original_launcher=read(launcher_pref)

    def write(payload,launcher_payload=None):
        shell("am","force-stop",pkg)
        files=[(pref,payload)]
        if launcher_payload is not None:files.append((launcher_pref,launcher_payload))
        for j,(target,blob) in enumerate(files):
            dest=out/f"code38-widget-fixture-{j}.xml"
            dest.write_bytes(blob)
            remote=f"/data/local/tmp/code38-widget-fixture-{j}.xml"
            run("adb","push",dest,remote)
            with q["fixture_root"]() as (privileged,read):
                owner=privileged("stat","-c","%u","/data/user/0/"+pkg)
                privileged("cp",remote,target)
                privileged("chown",owner+":"+owner,target)
                privileged("chmod","600",target)
                privileged("restorecon",target)
                req(read(target)==blob,"Synthetic fixture was not installed exactly")
                privileged("rm",remote)
            dest.unlink()
        q["launch"]()
        time.sleep(2)

    now=int(shell("date","+%s"))*1000
    day=datetime.fromtimestamp(now/1000,timezone.utc).date()
    days=[(day+timedelta(days=i)).isoformat() for i in range(7)]
    original_map={n.get("name"):n.text if n.tag=="string" else n.get("value") for n in ET.fromstring(original)}
    city=original_map.get("city","Иркутск")
    weather={"received":now,"query":city,"place":city,"temperature":17,"feels":15,"condition":"Ясно","observed":days[0]+"T04:00","wind":14.2,"precip":0,
        "hourly":[{"time":days[0]+f"T{i:02}:00","hour":f"{i:02}:00","temperature":18+i/2,"code":(0,61,71,3,45)[((i-4)//4)%5]}
                  for i in range(4,24)],
        "daily":[{"day":d,"min":10+i,"max":20+i,"code":(0,61,71,3,45,0,61)[i]} for i,d in enumerate(days)]}
    symbols=("USD","EUR","CNY","THB","TRY","BTC","ETH","SOL","USDT")
    rates={"received":now,"fiat_date":days[0],"crypto_received":now,"fiat_seen":{s:now for s in symbols[:5]},
        "crypto_seen":{s:now for s in symbols[5:]},**dict(zip(symbols,(81.9,92.24,11.31,2.58,2.45,99000.5,3480,199.22,1.001)))}
    note="FIRSTMARK\nSECONDMARK\nTHIRDMARK"
    all_ids=("weather","rates","notes","news","spotify","media","calendar","youtube","lampa","vkvideo","rutube")

    def seed(cells,manual=False,private=False,missing=False,glass=True,baikal=False,desktop_mode=2,vpn_route="",vpn_tile=False):
        tree=ET.fromstring(original)
        values={"desktop_layout":desktop_mode,"grid_preset":5,"grid_cells":",".join(f"{k}={v}" for k,v in cells.items()),
            "clock_position":8,"center_clock":False,"center_weather":False,"vpn_placement":2 if "vpn" in cells else 0,
            "order":",".join(cells),"widget_alignment":1,"widget_ink_mode":1,
            "note":note,"note_preview":not private,"note_size":0,"note_align":0,
            "rates_selection":",".join(symbols),"data_weather":json.dumps(weather if not missing else {**weather,"hourly":[],"daily":[]},ensure_ascii=False),
            "data_rates":json.dumps(rates,ensure_ascii=False),"error_weather":False,"error_rates":False,
            "data_news":json.dumps({"received":now,"items":[{"title":"PRIMARYHEADLINE","link":"https://habr.com/ru/news/12345/","pubDate":days[0]},{"title":"SECONDHEADLINE","link":"https://habr.com/ru/news/12346/","pubDate":days[0]},{"title":"THIRDHEADLINE","link":"https://habr.com/ru/news/12347/","pubDate":days[0]}]}),"error_news":False,"news_source":0}
        values.update({"show_"+i:i in cells for i in all_ids})
        if vpn_tile:values["desktop_dock_title"]=True
        # Test actual unset defaults for adaptive format, not a fabricated UI flag.
        # Fixed code37 choices are written in the legacy case to prove migration preserves them.
        for item in list(tree):
            if item.get("name") in values or item.get("name") in ("weather_format","rates_format","news_format"):tree.remove(item)
        if manual:values.update({"weather_format":0,"rates_format":0})
        for k,v in values.items():
            if isinstance(v,bool):ET.SubElement(tree,"boolean",name=k,value=str(v).lower())
            elif isinstance(v,int):ET.SubElement(tree,"int",name=k,value=str(v))
            else:ET.SubElement(tree,"string",name=k).text=str(v)
        launch_tree=ET.fromstring(original_launcher)
        for item in list(launch_tree):
            if item.get("name") in ("glass","clock","vpnClient") or (vpn_tile and item.get("name") in ("vpnTileEnabled","order","favorites","dock_size","dock_offset","dock_scale","zoom")) or (baikal and item.get("name") in ("wall","baikal","local","phoneWall")):launch_tree.remove(item)
        ET.SubElement(launch_tree,"boolean",name="glass",value=str(glass).lower())
        ET.SubElement(launch_tree,"boolean",name="clock",value="true")
        ET.SubElement(launch_tree,"string",name="vpnClient").text=vpn_route
        if vpn_tile:
            # Same real sentinel that the ordinary user opt-in creates; no
            # fabricated VPN network or replacement application.
            key="com.unvrsl.tv.universal.vpn_tile"
            ET.SubElement(launch_tree,"boolean",name="vpnTileEnabled",value="true")
            ET.SubElement(launch_tree,"string",name="order").text=key
            ET.SubElement(launch_tree,"string",name="favorites").text=key
            for k in ("dock_size","dock_offset","dock_scale"):ET.SubElement(launch_tree,"int",name=k,value="0")
            ET.SubElement(launch_tree,"boolean",name="zoom",value="false")
        if baikal:
            for flag,value in (("wall","true"),("baikal","true"),("local","false"),("phoneWall","false")):ET.SubElement(launch_tree,"boolean",name=flag,value=value)
        write(ET.tostring(tree,encoding="utf-8",xml_declaration=True),ET.tostring(launch_tree,encoding="utf-8",xml_declaration=True))

    def card_crop(im,code):
        w,h=im.size
        u=min(w/16,h/9)
        x,y,shape=code&3,(code>>2)&1,code>>3
        sw,sh=((1,1),(2,1),(2,2),(3,2),(4,1))[shape]
        gap=.18*u
        cw=(w-2*1.42*u-3*gap)/4
        ch=(5.42*u-2.42*u-gap)/2
        left=1.42*u+x*(cw+gap)
        top=2.42*u+y*(ch+gap)
        width=sw*cw+(sw-1)*gap
        height=sh*ch+(sh-1)*gap
        return im.crop(tuple(round(v) for v in (left+.08*u,top+.04*u,left+width-.08*u,top+height-.03*u)))

    def words(crop,name):
        enlarged=crop.resize((crop.width*3,crop.height*3))
        gray=enlarged.convert("L")
        # Full crop and a high-contrast text pass independently. Native
        # transparent wallpaper remains in the actual evidence screenshot.
        return (ocr(enlarged,name,lang="rus+eng",psm="11")+" "+
                ocr(gray.point(lambda v:0 if v>170 else 255),name+"-contrast",lang="rus+eng",psm="6")).lower()

    def glyph_pixels(crop,rgb,tolerance=18):
        # Target actual semantic ink, not an arbitrary wallpaper hue.
        return sum(1 for p in crop.convert("RGB").getdata()
                   if sum(abs(a-b) for a,b in zip(p,rgb))<=tolerance)

    def observed_glyph_height(crop,tag,accept):
        # Tesseract bounding boxes are measured from 3x pixels, not estimated
        # from a font declaration. Retain the original screenshot in evidence.
        source=out/(tag+"-pixel-glyphs.png")
        crop.resize((crop.width*3,crop.height*3)).save(source)
        tsv=run("tesseract",source,"stdout","-l","eng","--psm","11","tsv").decode("utf8","replace")
        heights=[]
        for line in tsv.splitlines()[1:]:
            cells=line.split("\t",11)
            if len(cells)==12 and cells[0]=="5" and accept(cells[11]):
                try:heights.append(int(cells[9])/3)
                except ValueError:pass
        return max(heights,default=0)

    def line_ocr(crop,tag,lang):
        # Mixed-language block OCR reads VPN as Cyrillic УРМ. Read actual
        # Latin heading separately, and actual Cyrillic body separately.
        image=crop.resize((crop.width*4,crop.height*4))
        return re.sub(r"\s+"," ",ocr(image,tag,lang=lang,psm="7")).strip()

    def expected_vpn(route):
        # The disposable emulator's network observation is never mocked.
        # With no observed default or visible network, the truthful fallback
        # is unknown. A real active VPN, if present, wins over route choice.
        dump=shell("dumpsys","connectivity")
        current=dump.split("Current Networks:",1)[-1].split("Network Requests:",1)[0]
        lines=[l for l in current.splitlines() if "NetworkAgentInfo" in l or ("Transports:" in l and "Capabilities:" in l)]
        if any(re.search(r"Transports:[^\]\n]*\bVPN\b",l,re.I) for l in lines):return "Активен"
        default=re.search(r"Active default network:\s*(\d+)",dump,re.I)
        visible=any(re.search(r"Transports:\s*(?:WIFI|ETHERNET|CELLULAR|BLUETOOTH|USB)\b",l,re.I) for l in lines)
        if not default and not visible:return "Неизвестно"
        return "Не активен" if route else "Не настроен"

    def vpn_status_key(value):
        # Exact letters and punctuation stay required. A small native tile
        # can cause OCR to merge the visibly distinct words "Не настроен".
        return re.sub(r"\s+","",value).casefold()

    def read_vpn_widget(crop,tag,u,expected):
        # Card padding, shield and label follow shared TV units. Only the
        # Latin label pixels are in this first crop, not the adjacent shield.
        header=crop.crop((round(u*.48),0,round(u*1.35),round(u*.36)))
        body=crop.crop((round(u*.08),round(u*.40),min(crop.width,round(u*3.25)),round(u*.99)))
        label=line_ocr(header,tag+"-vpn-latin","eng")
        status=line_ocr(body,tag+"-vpn-status","rus")
        req(label.upper()=="VPN","VPN header not actually visible: "+tag+" "+label)
        req(vpn_status_key(status)==vpn_status_key(expected),"Wrong actual VPN state: "+tag+" "+status+" expected="+expected)
        return status

    def read_vpn_tile(crop,tag,expected):
        # VPN tile has two separate lines below the shield, same proportions
        # in Dock and Apps. Never infer text from icon fill or fixture prefs.
        title=crop.crop((round(crop.width*.06),round(crop.height*.50),round(crop.width*.94),round(crop.height*.76)))
        status=crop.crop((round(crop.width*.04),round(crop.height*.755),round(crop.width*.96),round(crop.height*.99)))
        label=line_ocr(title,tag+"-tile-latin","eng")
        value=line_ocr(status,tag+"-tile-status","rus")
        req(label.upper()=="VPN","VPN tile title not actually visible: "+tag+" "+label)
        req(vpn_status_key(value)==vpn_status_key(expected),"VPN tile state diverges: "+tag+" "+value+" expected="+expected)
        return value

    from pathlib import Path
    from glass_news_checks import home_entrance_complete,home_material_delta
    def settled_frame(tag,res,single_vpn=False):
        previous=None
        for attempt in range(12):
            im=frame(tag+"-settling",1.5,res)
            ready=home_entrance_complete(im)
            if single_vpn and not ready:
                # A single smaller VPN tile has fewer white pixels than the
                # standard two-app Dock. Verify actual logo and center tile
                # have completed entrance, then retain the real OCR gates.
                width,height=im.size;u=min(width/16,height/9)
                logo=im.crop(tuple(round(v*u) for v in (.25,.15,2.4,.65)))
                dock=im.crop(tuple(round(v*u) for v in (6.9,6.74,9.1,8.22)))
                ready=(sum(1 for p in logo.getdata() if min(p)>170)>=.025*u*u
                       and sum(1 for p in dock.getdata() if min(p)>170)>=.025*u*u)
            if ready:
                if previous is not None and home_material_delta(previous,im)<=3:
                    (Path(out)/(tag+"-settling.png")).replace(Path(out)/(tag+".png"))
                    return im
                previous=im
            else:previous=None
        raise RuntimeError("Widget screenshot did not complete entrance and settle: "+tag)

    results={}; visual={}; vpn_evidence={}
    try:
        layouts={
            "S":{"weather":0,"rates":1,"notes":2},
            "M":{"weather":8,"rates":10,"notes":12},
            "L":{"weather":16,"rates":18},
            "M-no-glass":{"weather":8,"rates":10,"notes":12},
            "S-extra":{"calendar":0,"vpn":1,"spotify":2,"youtube":3},
            "M-extra":{"calendar":8,"news":10,"vpn":12,"spotify":14},
            "M-provider-marks":{"youtube":8,"lampa":10,"vkvideo":12,"rutube":14},
            "S-provider-marks-baikal":{"youtube":0,"lampa":1,"vkvideo":2,"rutube":3},
            "L-provider-marks-a-baikal":{"youtube":16,"lampa":18},
            "L-provider-marks-b-baikal-no-glass":{"vkvideo":16,"rutube":18},
            "M-calendar-baikal":{"calendar":8,"news":10,"vpn":12,"spotify":14},
            "M-calendar-baikal-no-glass":{"calendar":8,"news":10,"vpn":12,"spotify":14},
            "L-calendar-baikal":{"calendar":16,"news":18},
            "L-calendar-baikal-no-glass":{"calendar":16,"news":18},
            "L-extra":{"calendar":16,"news":18},
            "L-note":{"notes":16},
            "L-private":{"notes":16},
            "L-missing":{"weather":16},
            "M-baikal":{"weather":8,"rates":10,"notes":12},
            "M-baikal-no-glass":{"weather":8,"rates":10,"notes":12},
            "L-baikal":{"weather":16,"rates":18},
            "L-legacy":{"weather":16,"rates":18},
        }
        dates=[d[8:10]+"."+d[5:7] for d in days]
        for name,cells in layouts.items():
            seed(cells,manual=name=="L-legacy",private=name=="L-private",missing=name=="L-missing",glass="no-glass" not in name,baikal="baikal" in name)
            tier="M" if name.startswith("M-") and name!="M-extra" else "L" if name=="L-baikal" else name
            for w,h in ((1280,720),(1920,1080)):
                shell("wm","size",f"{w}x{h}")
                shell("wm","density","160" if w==1280 else "240")
                time.sleep(3)
                tag=f"adaptive-{name}-{w}x{h}"
                im=settled_frame(tag,(w,h))
                row={k:words(card_crop(im,c),tag+"-"+k) for k,c in cells.items()}
                if "weather" in row:
                    weather_text=row["weather"]
                    weather_crop=card_crop(im,cells["weather"])
                    pixel_unit=min(w/16,h/9)
                    ww,hh=weather_crop.size
                    # In the current-only tile the warm source glyph is at
                    # the far right of the hero. Forecasts use mixed fixture
                    # codes to prove conditions, not repeated decorative sun.
                    if name=="S":
                        icon=weather_crop.crop((int(ww*.70),int(hh*.20),ww,int(hh*.78)))
                        warm=glyph_pixels(icon,(255,209,107))
                        req(warm>=max(8,round(pixel_unit*.10)),"Current sunny glyph absent: "+tag+" "+str(warm))
                        visual[tag]={"sun_pixels":warm}
                    elif tier=="M":
                        body=weather_crop.crop((int(ww*.28),int(hh*.19),ww,int(hh*.86)))
                        warm=glyph_pixels(body,(255,209,107))
                        rain=glyph_pixels(body,(131,213,255))
                        req(warm>=5 and rain>=5,"Actual mixed hourly weather glyphs absent: "+tag+" "+str((warm,rain)))
                        visual[tag]={"sun_pixels":warm,"rain_pixels":rain}
                    elif tier=="L":
                        # Restrict to the actual range-bar column and count
                        # distinct rows with the dedicated semantic range ink.
                        track=weather_crop.crop((int(ww*.44),int(hh*.17),int(ww*.83),int(hh*.93)))
                        bands=[track.crop((0,int(track.height*i/7),track.width,int(track.height*(i+1)/7))) for i in range(7)]
                        active=[glyph_pixels(b,(139,216,255),tolerance=14) for b in bands]
                        req(sum(n>=8 for n in active)>=3,"Weekly measured range bars absent: "+tag+" "+str(active))
                        visual[tag]={"range_pixels_by_row":active}
                    if tier in ("S","M","L"):
                        hero=observed_glyph_height(weather_crop,tag,lambda t:re.sub(r"[^0-9]","",t)=="17")
                        req(hero>=pixel_unit*.23,"Current temperature glyph too small or absent: "+tag+" "+str(hero))
                        visual[tag]["current_temperature_actual_px"]=hero
                        if tier=="M":
                            hour=observed_glyph_height(body,tag+"-hour",lambda t:re.sub(r"[^0-9:]","",t) in ("04:00","08:00","12:00","16:00"))
                            req(hour>=pixel_unit*.105,"Actual hourly numerals too small: "+tag+" "+str(hour))
                            visual[tag]["hourly_label_actual_px"]=hour
                    # Source condition must be visible; separate line OCR
                    # avoids headline/time/pictogram segmentation.
                    footer=weather_crop.crop((0,int(hh*.77),int(ww*(.31 if tier=="M" else 1)),hh))
                    weather_footer=ocr(footer.resize((footer.width*4,footer.height*4)),tag+"-weather-condition",lang="rus",psm="7").lower()
                    req("ясно" in weather_footer or "ясно" in weather_text,"Actual current weather condition absent: "+tag+" "+weather_footer+" "+weather_text)
                    if name in ("S","L-legacy","L-missing"):
                        req("17" in weather_text and "почасов" not in weather_text and "недел" not in weather_text,
                            "Current weather not visible/incorrect forecast: "+tag+" "+weather_text)
                    elif tier=="M":
                        normalized=re.sub(r"\s*[:.]\s*",":",weather_text)
                        req("17" in weather_text and "почасов" in weather_text and sum(i in normalized for i in ("04:00","08:00","12:00","16:00"))>=2,
                            "Hourly data missing: "+tag+" "+weather_text)
                    elif tier=="L":
                        normalized=re.sub(r"\s*[.,/]\s*",".",weather_text)
                        req("17" in weather_text and "недел" in weather_text and sum(d in normalized for d in dates)>=3,
                            "Several real forecast days missing: "+tag+" "+weather_text)
                if "rates" in row:
                    rate_text=row["rates"]
                    quoted=[s for s in symbols if re.search(r"\b"+s.lower()+r"\b",rate_text)]
                    # USD may be confused with '$' in legacy compact style;
                    # the legacy small/large selection itself remains explicit.
                    if name=="S":req("USD" in quoted and len(quoted)==1 and re.search(r"81[., ]*90",rate_text),"Compact quote not isolated: "+tag+" "+rate_text)
                    elif tier=="M":req("USD" in quoted and "EUR" in quoted and "BTC" not in quoted,"Medium rates list missing: "+tag+" "+rate_text)
                    elif tier=="L":req(len(quoted)>=6,"Expanded rates missing: "+tag+" "+rate_text)
                    elif name=="L-legacy":
                        req(set(quoted)=={"USD","EUR","CNY"} and "ещё" in rate_text.replace("еще","ещё"),
                            "Legacy compact must show exactly three complete quotes and more hint: "+tag+" "+rate_text)
                if "notes" in row:
                    txt=row["notes"].replace(" ","")
                    if name=="L-private":req(not any(t in txt for t in ("firstmark","secondmark","thirdmark")),"Private note leaked")
                    elif name=="L-note":req(all(t in txt for t in ("firstmark","secondmark","thirdmark")),"Large note missing real lines: "+tag+" "+txt)
                    elif tier=="M":req("firstmark" in txt and "secondmark" in txt and "thirdmark" not in txt,"Medium note not condensed: "+tag+" "+txt)
                    else:req("firstmark" in txt and "secondmark" not in txt and "thirdmark" not in txt,"Compact note not condensed: "+tag+" "+txt)
                if "calendar" in row:
                    kind=("S-extra" if name.startswith("S") else "M-extra" if name.startswith("M") else "L-extra")
                    crop=card_crop(im,cells["calendar"])
                    text=row["calendar"]
                    current_day=str(int(shell("date","+%d")))
                    months=("январь","февраль","март","апрель","май","июнь","июль","август","сентябрь","октябрь","ноябрь","декабрь")
                    month=months[int(shell("date","+%m"))-1]
                    # Independent date hero and month summary OCR, in the actual
                    # left-side or full S tile, not a fixture preference alone.
                    cw,ch=crop.size
                    lead=crop.crop((0,0,int(cw*(.42 if kind=="M-extra" else .38 if kind!="S-extra" else 1)),ch))
                    lead_text=words(lead,tag+"-date-summary")
                    # A single numeral on a distinct line was missegmented
                    # as an English word by mixed-language block OCR on the
                    # real M tile. Read the actual hero pixels independently.
                    hero_crop=lead.crop((0,int(lead.height*(.17 if kind=="L-extra" else .23)),min(lead.width,round(min(w/16,h/9)*(1.60 if kind=="L-extra" else .98))),int(lead.height*(.61 if kind=="L-extra" else .70))))
                    hero_file=out/(tag+"-calendar-day.png")
                    hero_crop.resize((hero_crop.width*3,hero_crop.height*3)).convert("L").point(lambda v:0 if v>175 else 255).save(hero_file)
                    hero=run("tesseract",hero_file,"stdout","-l","eng","--psm","7","-c","tessedit_char_whitelist=0123456789").decode("utf8","replace").strip()
                    if kind=="M-extra":
                        month_crop=lead.crop((int(lead.width*.47),0,lead.width,int(lead.height*.30)))
                    elif kind=="L-extra":
                        month_crop=lead.crop((0,int(lead.height*.60),lead.width,int(lead.height*.77)))
                    else:
                        month_crop=lead.crop((0,int(lead.height*.68),lead.width,lead.height))
                    month_text=ocr(month_crop.resize((month_crop.width*4,month_crop.height*4)),tag+"-month-isolated",lang="rus",psm="7").lower()
                    day_px=observed_glyph_height(hero_crop,tag+"-day",lambda t:re.sub(r"[^0-9]","",t)==current_day)
                    # A measured matching TSV word is an independent exact
                    # digit recognition on the same isolated hero pixels.
                    req((hero==current_day or day_px>0) and (month in month_text or month in lead_text),
                        "Current local date or month not visible: "+tag+" digit="+hero+" month="+month_text+" summary="+lead_text)
                    req(day_px>=min(w/16,h/9)*.23,"Current calendar date glyph too small: "+tag+" "+str(day_px))
                    visual[tag]={"calendar_day":current_day,"calendar_day_whitelist_ocr":hero,"calendar_day_actual_px":day_px}
                    if kind!="S-extra":
                        grid=crop.crop((int(cw*.40),0,cw,ch))
                        grid_text=words(grid,tag+"-month-grid")
                        seen=set(re.findall(r"\b(?:[1-9]|[12][0-9]|3[01])\b",grid_text))
                        today_circle=glyph_pixels(grid,(201,78,88),tolerance=18)
                        req(len(seen)>=8 and today_circle>=15,"Month grid or red today marker missing: "+tag+" "+grid_text+" "+str(today_circle))
                        visual[tag].update({"visible_month_dates":sorted(seen),"today_marker_pixels":today_circle})
                        if kind=="L-extra":
                            # No fake event data and no hidden ellipsis: both
                            # real lines must be readable in the tall summary.
                            # Exclude curved lower edge and outside scenery. Raw exact
                            # 720 standard showed full two-line text, but bottom
                            # corner in old crop was identified as OCR punctuation.
                            left=round(min(w/16,h/9)*.07)
                            event1=crop.crop((left,int(ch*.75),int(cw*.34),int(ch*.865)))
                            event2=crop.crop((left,int(ch*.865),int(cw*.34),int(ch*.95)))
                            status1=line_ocr(event1,tag+"-calendar-events-title","rus").lower()
                            status2=line_ocr(event2,tag+"-calendar-events-state","rus").lower()
                            req(status1=="события" and re.sub(r"\s+","",status2)=="неподключены",
                                "Calendar real disconnected state truncated: "+tag+" "+status1+" / "+status2)
                            visual[tag].update({"calendar_events_status":status1+" "+status2})
                if "vpn" in row:
                    expected=expected_vpn("")
                    status=read_vpn_widget(card_crop(im,cells["vpn"]),tag,min(w/16,h/9),expected)
                    vpn_evidence[tag]={"widget":status,"expected":expected}
                for app in ("spotify","youtube"):
                    if app in row:
                        crop=card_crop(im,cells[app])
                        # Tall provider titles occupy a fixed TV-unit header, not 29% of
                        # the large card. The latter includes the colored badge/body.
                        u=min(w/16,h/9)
                        tall=(cells[app]>>3) in (2,3)
                        header=(crop.crop((0,0,min(crop.width,round(u*2.2)),round(u*.40)))
                                if app=="youtube" and tall else crop.crop((0,0,crop.width,round(crop.height*.29))))
                        label=line_ocr(header,tag+"-"+app+"-latin","eng")
                        if app not in label.lower():
                            gray=header.convert("L").point(lambda v:0 if v>=165 else 255)
                            label=line_ocr(gray,tag+"-"+app+"-latin-contrast","eng")
                        req(app in label.lower(),"Real service identity missing: "+tag+" "+app+" "+label)
                if "provider-marks" in name:
                    provider_marks={"youtube":(186,48,70),"lampa":(79,113,131),"vkvideo":(40,104,196),"rutube":(112,72,170)}
                    for app,rgb in provider_marks.items():
                        if app not in cells:continue
                        crop=card_crop(im,cells[app])
                        u=min(w/16,h/9)
                        # Only the small fallback badge should contain this
                        # identity color. The common material is untouched.
                        icon=crop.crop((0,round(u*.27),round(u*.82),round(u*.98)))
                        count=glyph_pixels(icon,rgb,tolerance=13)
                        req(count>=round(u*u*.025),"Missing distinct fallback badge: "+tag+" "+app+" "+str(count))
                        visual.setdefault(tag,{})[app+"_badge_pixels"]=count
                if "news" in row:
                    txt=row["news"].replace(" ","")
                    req("primaryheadline" in txt,"Actual headline not visible: "+tag+" "+txt)
                    if name=="L-extra" or name.startswith("L-calendar"):req("secondheadline" in txt or "thirdheadline" in txt,"Actual expanded news not visible: "+tag+" "+txt)
                if "no-glass" in name:
                    req(q["read_prefs"](q["LAUNCHER"]).get("glass")=="false","Glass-off fixture did not reach real launcher")
                if "baikal" in name:
                    flags=q["read_prefs"](q["LAUNCHER"])
                    req(flags.get("baikal")=="true" and flags.get("wall")=="true","Authorized bundled wallpaper was not selected")
                results[tag]=row
        p=q["read_prefs"](q["DASH"])
        req(p.get("weather_format")=="0" and p.get("rates_format")=="0","Legacy formats changed on restart")
        # Real signed APK, native widgets and tiles, both renderer jobs.
        # Explicit launcher routes change only configuration, never start VPN.
        for route in ("","@android"):
            for w,h in ((1280,720),(1920,1080)):
                u=min(w/16,h/9);d=u/120
                tag=f"vpn-shared-{route or 'auto'}-{w}x{h}"
                for mode in (2,3):
                    seed({"vpn":8},desktop_mode=mode,vpn_route=route,vpn_tile=True)
                    shell("wm","size",f"{w}x{h}")
                    shell("wm","density","160" if w==1280 else "240")
                    time.sleep(6)
                    expected=expected_vpn(route)
                    im=settled_frame(tag+("-dock" if mode==2 else "-apps"),(w,h),single_vpn=True)
                    if mode==2:
                        widget=read_vpn_widget(card_crop(im,8),tag+"-shared-widget",u,expected)
                        center_y=h-203*d
                        tile=im.crop(tuple(round(v) for v in (w/2-125*d,center_y-75*d,w/2+125*d,center_y+75*d)))
                        dock=read_vpn_tile(tile,tag+"-dock",expected)
                        req(vpn_status_key(widget)==vpn_status_key(dock),"Widget/Dock VPN mismatch: "+tag)
                        vpn_evidence[tag]={"expected":expected,"widget":widget,"dock":dock}
                    else:
                        left=(w-10.36*u)/2;top=2.40*u;tw=1.96*u;th=tw*.60
                        tile=im.crop(tuple(round(v) for v in (left,top,left+tw,top+th)))
                        apps=read_vpn_tile(tile,tag+"-apps",expected)
                        req(vpn_status_key(apps)==vpn_status_key(vpn_evidence[tag]["dock"]),"Apps/Dock VPN mismatch: "+tag)
                        vpn_evidence[tag]["apps"]=apps
                        if route=="":
                            # The old actual screenshot showed the small page
                            # counter touching the large pref-enabled Dock title.
                            # Verify both real focus states, not merely a UI flag.
                            req(q["read_prefs"](q["DASH"]).get("desktop_dock_title")=="true","Dock title fixture unexpectedly disabled")
                            indicator_idle=im.crop((round(w/2-.43*u),round(5.43*u),round(w/2+.43*u),round(5.60*u)))
                            idle_ink=sum(1 for pixel in indicator_idle.convert("RGB").getdata() if min(pixel)>165)
                            title=im.crop((round(w/2-1.55*u),round(5.60*u),round(w/2+1.55*u),round(6.17*u)))
                            dock_title=line_ocr(title,tag+"-apps-dock-focus-title","eng")
                            req(dock_title.upper()=="VPN" and idle_ink<=max(5,round(u*.06)),
                                "Apps page indicator occupies optional Dock title band: "+tag+" "+dock_title+" pixels="+str(idle_ink))
                            q["key"]("DPAD_UP",.7)
                            focused=frame(tag+"-apps-grid-focus",1,(w,h))
                            indicator=focused.crop((round(w/2-.50*u),round(5.41*u),round(w/2+.50*u),round(5.67*u)))
                            page_text=line_ocr(indicator,tag+"-apps-page-indicator","eng")
                            focus_ink=sum(1 for pixel in indicator.convert("RGB").getdata() if min(pixel)>165)
                            parsed_page=re.fullmatch(r"1\s*/\s*(\d+)",page_text)
                            req(parsed_page is not None and int(parsed_page.group(1))>=2 and focus_ink>idle_ink+10,
                                "Apps page indicator absent on real D-pad grid focus: "+tag+" "+page_text)
                            vpn_evidence[tag].update({"dock_title":dock_title,"idle_page_ink":idle_ink,"focused_page":page_text,"focused_page_ink":focus_ink})
                req((q["read_prefs"](q["LAUNCHER"]).get("vpnClient") or "")==route,"Unexpected actual route change")
        (out/"adaptive-widgets-result.json").write_text(json.dumps({"native_rendering_fixture":True,"legacy_override":True,"screens":results,"semantic_ink_pixels":visual,"vpn_consistency":vpn_evidence},ensure_ascii=False,indent=2))
    finally:
        write(original,original_launcher)
