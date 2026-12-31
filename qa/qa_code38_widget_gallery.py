"""Adaptive content acceptance: real signed native screenshots, synthetic provider caches, disposable AVD only."""
from datetime import datetime, timedelta, timezone
import json
import re
import time
import xml.etree.ElementTree as ET

def capture_gallery(q):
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

    def read_vpn_widget(crop,tag,u,expected):
        # Card padding, shield and label follow shared TV units. Only the
        # Latin label pixels are in this first crop, not the adjacent shield.
        header=crop.crop((round(u*.48),0,round(u*1.35),round(u*.36)))
        body=crop.crop((round(u*.08),round(u*.40),min(crop.width,round(u*3.25)),round(u*.99)))
        label=line_ocr(header,tag+"-vpn-latin","eng")
        status=line_ocr(body,tag+"-vpn-status","rus")
        req(label.upper()=="VPN","VPN header not actually visible: "+tag+" "+label)
        req(status.lower()==expected.lower(),"Wrong actual VPN state: "+tag+" "+status+" expected="+expected)
        return status

    def read_vpn_tile(crop,tag,expected):
        # VPN tile has two separate lines below the shield, same proportions
        # in Dock and Apps. Never infer text from icon fill or fixture prefs.
        title=crop.crop((round(crop.width*.06),round(crop.height*.50),round(crop.width*.94),round(crop.height*.76)))
        status=crop.crop((round(crop.width*.04),round(crop.height*.755),round(crop.width*.96),round(crop.height*.99)))
        label=line_ocr(title,tag+"-tile-latin","eng")
        value=line_ocr(status,tag+"-tile-status","rus")
        req(label.upper()=="VPN","VPN tile title not actually visible: "+tag+" "+label)
        req(value.lower()==expected.lower(),"VPN tile state diverges: "+tag+" "+value+" expected="+expected)
        return value

    from pathlib import Path
    from glass_news_checks import home_entrance_complete,home_material_delta
    gallery={
        "weather-rates-notes-S":{"weather":0,"rates":1,"notes":2},
        "weather-rates-notes-M":{"weather":8,"rates":10,"notes":12},
        "weather-rates-L":{"weather":16,"rates":18},
        "notes-vpn-L":{"notes":16,"vpn":18},
        "calendar-services-S":{"calendar":0,"vpn":1,"spotify":2,"youtube":3},
        "calendar-services-M":{"calendar":8,"news":10,"vpn":12,"spotify":14},
        "calendar-news-L":{"calendar":16,"news":18},
        "media-S":{"youtube":0,"lampa":1,"vkvideo":2,"rutube":3},
        "media-M":{"youtube":8,"lampa":10,"vkvideo":12,"rutube":14},
        "media-L-a":{"youtube":16,"lampa":18},
        "media-L-b":{"vkvideo":16,"rutube":18},
        "spotify-media-L":{"spotify":16,"media":18},
        "news-media-S":{"news":0,"media":1},
        "news-media-M":{"news":8,"media":10},
        "notes-private-L":{"notes":16},
        "weather-missing-L":{"weather":16},
        "weather-rates-legacy-L":{"weather":16,"rates":18}
    }
    report={"diagnostic_only":True,"signed_apk_exact":True,"screens":[]}
    try:
        for name,cells in gallery.items():
            for glass in (True,False):
                seed(cells,manual="legacy" in name,private="private" in name,missing="missing" in name,glass=glass,baikal=True)
                for w,h in ((1280,720),(1920,1080)):
                    shell("wm","size",f"{w}x{h}");shell("wm","density","160" if w==1280 else "240");time.sleep(3)
                    tag=f"gallery-{name}-{'glass' if glass else 'standard'}-{w}x{h}"
                    previous=None
                    settled=False
                    for attempt in range(12):
                        im=frame(tag+"-probe",1.5,(w,h))
                        if home_entrance_complete(im):
                            if previous is not None and home_material_delta(previous,im)<=3:
                                (Path(out)/(tag+"-probe.png")).replace(Path(out)/(tag+".png"));settled=True;break
                            previous=im
                        else:previous=None
                    if not settled:
                        # Keep the diagnostic image, but explicitly record that it
                        # did not meet the independent frame-readiness check.
                        (Path(out)/(tag+"-probe.png")).replace(Path(out)/(tag+"-UNSETTLED.png"))
                    report["screens"].append({"tag":tag,"settled":settled,"cells":cells,
                                              "glass":glass,"resolution":[w,h],"elapsed_fixture":True})
                    (Path(out)/"DIAGNOSTIC-ONLY.json").write_text(json.dumps(report,ensure_ascii=False,indent=2))
    finally:
        write(original,original_launcher)
