"""Instrument a disposable Android emulator via adb (no third-party test code). Never clears data."""
import os, re, subprocess, sys, time, xml.etree.ElementTree as ET
from pathlib import Path
out=Path(sys.argv[1]);out.mkdir(parents=True,exist_ok=True)
adb=[os.environ.get("ADB","adb")]+(["-s",os.environ["ANDROID_SERIAL"]] if os.getenv("ANDROID_SERIAL") else [])
pkg="com.unvrsl.tv.atelier"
def run(*a,timeout=60):return subprocess.check_output(adb+list(a),timeout=timeout)
def shell(*a):return run("shell",*a)
def key(k):shell("input","keyevent",str(k));time.sleep(.4)
def tree():
    for _ in range(5):
        shell("uiautomator","dump","/data/local/tmp/atelier-qa-window.xml")
        data=run("exec-out","cat","/data/local/tmp/atelier-qa-window.xml")
        i,j=data.find(b"<?xml"),data.rfind(b"</hierarchy>")
        if 0<=i<j:return ET.fromstring(data[i:j+12])
        time.sleep(1)
    raise RuntimeError("no Android UI tree")
def find(names,focused=False):
    for n in tree().iter("node"):
        if (n.get("text") in names or n.get("content-desc") in names) and (not focused or n.get("focused")=="true"):return n
    raise AssertionError(f"Missing control {names}; requested focus={focused}")
def tap(*names):
    n=find(names);l,t,r,b=map(int,re.findall(r'\d+',n.get("bounds")));shell("input","tap",str((l+r)//2),str((t+b)//2));time.sleep(.4)
def shot(name):
    data=run("exec-out","screencap","-p");assert data.startswith(b"\x89PNG");(out/(name+".png")).write_bytes(data)
    (out/(name+".xml")).write_bytes(ET.tostring(tree(),encoding="utf-8"))
def launch():
    # TV Home asks PackageManager for a Leanback launch activity, then starts that component.
    # An unqualified "am start" adds MATCH_DEFAULT_ONLY and is not equivalent to TV Home.
    query=shell("cmd","package","query-activities","--brief","--query-flags","0","-a","android.intent.action.MAIN","-c","android.intent.category.LEANBACK_LAUNCHER","-p",pkg).decode()
    component=next((x.strip() for x in query.splitlines() if x.strip().startswith(pkg+"/") and x.strip().endswith("AtelierActivity")),None)
    if not component:raise AssertionError("No Leanback component: "+query)
    result=shell("am","start","-W","-a","android.intent.action.MAIN","-c","android.intent.category.LEANBACK_LAUNCHER","-n",component).decode()
    if "Error" in result or "Exception" in result:raise AssertionError(result)
    time.sleep(1.0)
def on_failure(typ, value, tb):
    try:
        (out/"failure.png").write_bytes(run("exec-out","screencap","-p"))
        (out/"failure.xml").write_bytes(ET.tostring(tree(),encoding="utf-8"))
    except Exception: pass
    # Keep useful device evidence even if one directional assertion fails, without masking it.
    try:
        tap("Home","Главная");shot("fallback-home")
        tap("Settings","Настройки");shot("fallback-settings")
    except Exception: pass
    sys.__excepthook__(typ,value,tb)
sys.excepthook=on_failure
key("DPAD_RIGHT")
launch()
shot("00-first-frame")
find(("Get started","Начать"),True);shot("01-welcome");key("DPAD_CENTER")
find(("Browse apps","К приложениям"),True);shot("02-home")
# Remote travel from the primary action to the dock, utility strip and settings.
key("DPAD_DOWN");key("DPAD_DOWN");shot("02b-home-remote-focus")
key("DPAD_UP");key("DPAD_UP");key("DPAD_UP")
# Travel along the navigation bar, clamping after its final item.
key("DPAD_RIGHT");key("DPAD_RIGHT");key("DPAD_RIGHT")
find(("Settings","Настройки"),True);key("DPAD_CENTER");find(("Appearance","Оформление"),True)
key("DPAD_RIGHT");find(("Palette, Slate","Палитра, Сланец"),True);shot("03-settings-focus")
key("DPAD_CENTER");find(("Palette, Amber","Палитра, Янтарь"),True)
key("BACK");find(("Appearance","Оформление"),True)
key("DPAD_DOWN");find(("Applications","Приложения"),True)
key("DPAD_RIGHT");find(("Installed apps, Open","Установленные приложения, Открыть"),True)
key("DPAD_DOWN");key("DPAD_CENTER");find(("Quick access","Быстрый доступ"));key("BACK");find(("Pin apps to Home, Choose","Закрепить на главной, Выбрать"),True)
key("BACK");key("BACK");find(("Browse apps","К приложениям"));shot("04-home-amber")
tap("Notes","Заметки");find(("Edit note","Редактировать"));tap("Edit note","Редактировать")
shell("input","text","AtelierQA");tap("Save","Сохранить");find(("AtelierQA",));shot("05-notes");key("BACK")
tap("Weather","Погода");find(("Choose city","Выбрать город"));shot("06-weather");key("BACK")
tap("Rates","Курсы");find(("Refresh rates","Обновить курсы"));shot("07-rates");key("BACK")
tap("VPN");find(("Open VPN","Открыть VPN"));shot("08-vpn");key("BACK")
shell("am","force-stop",pkg);launch();find(("Browse apps","К приложениям"));print("PASS: real TV launch intent, onboarding, Home, categories, DPAD transitions, palette, pin navigation, Back, repeat launch",flush=True)
