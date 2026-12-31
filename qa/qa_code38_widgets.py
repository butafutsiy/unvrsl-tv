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
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD required")
    shell("am","force-stop",pkg)
    with q["fixture_root"]() as (_,read):
        original=read(pref)

    def write(payload):
        shell("am","force-stop",pkg)
        dest=out/"code38-widget-fixture.xml"
        dest.write_bytes(payload)
        remote="/data/local/tmp/code38-widget-fixture.xml"
        run("adb","push",dest,remote)
        with q["fixture_root"]() as (privileged,read):
            owner=privileged("stat","-c","%u","/data/user/0/"+pkg)
            privileged("cp",remote,pref)
            privileged("chown",owner+":"+owner,pref)
            privileged("chmod","600",pref)
            privileged("restorecon",pref)
            req(read(pref)==payload,"Synthetic fixture was not installed exactly")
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

    def seed(cells,manual=False,private=False,missing=False):
        tree=ET.fromstring(original)
        values={"desktop_layout":2,"grid_preset":5,"grid_cells":",".join(f"{k}={v}" for k,v in cells.items()),
            "clock_position":8,"center_clock":False,"center_weather":False,"vpn_placement":0,
            "order":",".join(cells),"widget_alignment":1,"widget_ink_mode":1,
            "note":note,"note_preview":not private,"note_size":0,"note_align":0,
            "rates_selection":",".join(symbols),"data_weather":json.dumps(weather if not missing else {**weather,"hourly":[],"daily":[]},ensure_ascii=False),
            "data_rates":json.dumps(rates,ensure_ascii=False),"error_weather":False,"error_rates":False}
        values.update({"show_"+i:i in cells for i in all_ids})
        # Test actual unset defaults for adaptive format, not a fabricated UI flag.
        # Fixed code37 choices are written in the legacy case to prove migration preserves them.
        for item in list(tree):
            if item.get("name") in values or item.get("name") in ("weather_format","rates_format"):tree.remove(item)
        if manual:values.update({"weather_format":0,"rates_format":0})
        for k,v in values.items():
            if isinstance(v,bool):ET.SubElement(tree,"boolean",name=k,value=str(v).lower())
            elif isinstance(v,int):ET.SubElement(tree,"int",name=k,value=str(v))
            else:ET.SubElement(tree,"string",name=k).text=str(v)
        write(ET.tostring(tree,encoding="utf-8",xml_declaration=True))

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

    results={}; visual={}
    try:
        layouts={
            "S":{"weather":0,"rates":1,"notes":2},
            "M":{"weather":8,"rates":10,"notes":12},
            "L":{"weather":16,"rates":18},
            "L-note":{"notes":16},
            "L-private":{"notes":16},
            "L-missing":{"weather":16},
            "L-legacy":{"weather":16,"rates":18},
        }
        dates=[d[8:10]+"."+d[5:7] for d in days]
        for name,cells in layouts.items():
            seed(cells,manual=name=="L-legacy",private=name=="L-private",missing=name=="L-missing")
            for w,h in ((1280,720),(1920,1080)):
                shell("wm","size",f"{w}x{h}")
                shell("wm","density","160" if w==1280 else "240")
                time.sleep(3)
                tag=f"adaptive-{name}-{w}x{h}"
                im=frame(tag,1,(w,h))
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
                    elif name=="M":
                        body=weather_crop.crop((int(ww*.28),int(hh*.19),ww,int(hh*.86)))
                        warm=glyph_pixels(body,(255,209,107))
                        rain=glyph_pixels(body,(131,213,255))
                        req(warm>=5 and rain>=5,"Actual mixed hourly weather glyphs absent: "+tag+" "+str((warm,rain)))
                        visual[tag]={"sun_pixels":warm,"rain_pixels":rain}
                    elif name=="L":
                        # Restrict to the actual range-bar column and count
                        # distinct rows with the dedicated semantic range ink.
                        track=weather_crop.crop((int(ww*.44),int(hh*.17),int(ww*.83),int(hh*.93)))
                        bands=[track.crop((0,int(track.height*i/7),track.width,int(track.height*(i+1)/7))) for i in range(7)]
                        active=[glyph_pixels(b,(139,216,255),tolerance=14) for b in bands]
                        req(sum(n>=8 for n in active)>=3,"Weekly measured range bars absent: "+tag+" "+str(active))
                        visual[tag]={"range_pixels_by_row":active}
                    if name in ("S","L-legacy","L-missing"):
                        req("17" in weather_text and "почасов" not in weather_text and "недел" not in weather_text,
                            "Current weather not visible/incorrect forecast: "+tag+" "+weather_text)
                    elif name=="M":
                        normalized=re.sub(r"\s*[:.]\s*",":",weather_text)
                        req("17" in weather_text and "почасов" in weather_text and sum(i in normalized for i in ("04:00","08:00","12:00","16:00"))>=2,
                            "Hourly data missing: "+tag+" "+weather_text)
                    elif name=="L":
                        normalized=re.sub(r"\s*[.,/]\s*",".",weather_text)
                        req("17" in weather_text and "недел" in weather_text and sum(d in normalized for d in dates)>=3,
                            "Several real forecast days missing: "+tag+" "+weather_text)
                if "rates" in row:
                    rate_text=row["rates"]
                    quoted=[s for s in symbols if re.search(r"\b"+s.lower()+r"\b",rate_text)]
                    # USD may be confused with '$' in legacy compact style;
                    # the legacy small/large selection itself remains explicit.
                    if name=="S":req("USD" in quoted and len(quoted)==1 and re.search(r"81[., ]*90",rate_text),"Compact quote not isolated: "+tag+" "+rate_text)
                    elif name=="M":req("USD" in quoted and "EUR" in quoted and "BTC" not in quoted,"Medium rates list missing: "+tag+" "+rate_text)
                    elif name=="L":req(len(quoted)>=6,"Expanded rates missing: "+tag+" "+rate_text)
                    elif name=="L-legacy":
                        req(set(quoted)=={"USD","EUR","CNY"} and "ещё" in rate_text.replace("еще","ещё"),
                            "Legacy compact must show exactly three complete quotes and more hint: "+tag+" "+rate_text)
                if "notes" in row:
                    txt=row["notes"].replace(" ","")
                    if name=="L-private":req(not any(t in txt for t in ("firstmark","secondmark","thirdmark")),"Private note leaked")
                    elif name=="L-note":req(all(t in txt for t in ("firstmark","secondmark","thirdmark")),"Large note missing real lines: "+tag+" "+txt)
                    elif name=="M":req("firstmark" in txt and "secondmark" in txt and "thirdmark" not in txt,"Medium note not condensed: "+tag+" "+txt)
                    else:req("firstmark" in txt and "thirdmark" not in txt,"Compact note not condensed: "+tag+" "+txt)
                results[tag]=row
        p=q["read_prefs"](q["DASH"])
        req(p.get("weather_format")=="0" and p.get("rates_format")=="0","Legacy formats changed on restart")
        (out/"adaptive-widgets-result.json").write_text(json.dumps({"native_rendering_fixture":True,"legacy_override":True,"screens":results,"semantic_ink_pixels":visual},ensure_ascii=False,indent=2))
    finally:
        write(original)
