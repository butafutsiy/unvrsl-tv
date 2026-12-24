#!/usr/bin/env python3
"""Native optional widgets QA, no product modifications. Disposable AVD only.
Arguments match prior native helper: signed APK, app fixture, VPN fixture, output.
Optional fixture paths via QA_SPOTIFY, QA_MEDIA. No real media streaming.
"""
import json,os,runpy,re,time,hashlib
from pathlib import Path
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-native.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
SPOT="com.spotify.tv.android"; MEDIA="top.rootu.lampa"
def widget(name):
    close_to_home();widgets_open()
    # Actual fresh widget order from immutable source; inspect page screenshot
    # and verify all settings writes through readback. Avoid known Latin VPN
    # OCR confusion (Cyrillic УРМ) in native fonts.
    row={"заметки":5,"погода":6,"курсы":7,"новости":8,"vpn":9,"spotify":10,"медиа":11}.get(name)
    if row is None:seek_row(name,limit=28)
    else:
        for _ in range(22):key("DPAD_UP",.08)
        for _ in range(row):key("DPAD_DOWN",.18)
    key("DPAD_CENTER",1.3)
    frame("widget-"+name+"-"+str(time.monotonic_ns()))
def pref(k,expect,default=None):
    got=read_prefs("unvrsl_dashboard_v1").get(k,default)
    req(got==str(expect),f"{k} expected {expect}, got {got}")
def start_fresh():
    shell("am","force-stop",PKG);launch();frame("cold-"+str(time.monotonic_ns()),2)
def package_absent(pkg):
    req("package:"+pkg not in shell("pm","list","packages",pkg).splitlines(),"Fixture must never replace a real app "+pkg)
def install_fixture(pkg,apk):
    package_absent(pkg)
    req("Success" in run("adb","install",apk).decode(),"Fixture install failed "+pkg)
def vpn_native():
    key("DPAD_CENTER",2)
    req(fg("com.android.settings") or fg("com.android.tv.settings"),"Expected actual Android VPN Settings")
    req(any((x.get("text") or "").casefold()=="vpn" for x in native_tree().iter("node")),"VPN system page absent")
    # Actual Settings is predominantly white and valid; do not apply launcher
    # nonblank dark-graphics variance heuristic to external native pages.
    (OUT/("vpn-native-"+str(time.monotonic_ns())+".png")).write_bytes(run("adb","exec-out","screencap","-p"))
    key("BACK",1);launch();close_to_home()
def vpn_card_position():
    widget("vpn");pref("vpn_placement",0,"0");seek_row("размещение");key("DPAD_RIGHT",.7);pref("vpn_placement",1)
    close_to_home();start_fresh()
    key("DPAD_UP",.6);key("DPAD_UP",.6);key("DPAD_LEFT",.6)
    im=frame("vpn-top-focused")
    w,h=im.size
    crop=im.crop((int(w*.64),int(h*.03),int(w*.95),int(h*.13)))
    req(sum(1 for r,g,b in crop.getdata() if min(r,g,b)>220)>1000,"VPN top focus not visible")
    vpn_native()
    start_fresh();seq("DPAD_UP","DPAD_UP","DPAD_LEFT","DPAD_RIGHT","DPAD_LEFT","DPAD_DOWN")
    frame("vpn-return-dock")
    widget("vpn");seek_row("размещение");key("DPAD_RIGHT",.7);pref("vpn_placement",2)
    close_to_home();start_fresh();frame("vpn-card-home")
    # Default inline weather makes notes/rates/news/VPN the visible four.
    seq("DPAD_UP","DPAD_RIGHT","DPAD_RIGHT","DPAD_RIGHT")
    frame("vpn-card-focused");vpn_native()
    install_fixture(VPNPKG,VPN);start_fresh();open_network();seek_row("клиен")
    key("DPAD_CENTER",.8);seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",.8)
    req(read_prefs().get("vpnClient")==VPNPKG,"Explicit VPN fixture not selected")
    # Readback of selected native row, visual check mark must be captured.
    frame("vpn-client-selected-check")
    close_to_home();start_fresh();seq("DPAD_UP","DPAD_RIGHT","DPAD_RIGHT","DPAD_RIGHT")
    key("DPAD_CENTER",1.5);wait_fg(VPNPKG);(OUT/"vpn-card-selected-client.png").write_bytes(run("adb","exec-out","screencap","-p"))
    key("BACK");launch();widget("vpn");seek_row("размещение");key("DPAD_RIGHT",.8);pref("vpn_placement",0)
    close_to_home();start_fresh();frame("vpn-cc-only-home")
    cc_open();seq("DPAD_UP","DPAD_RIGHT","DPAD_UP");key("DPAD_CENTER",1.5)
    wait_fg(VPNPKG);(OUT/"vpn-cc-only-selected-client.png").write_bytes(run("adb","exec-out","screencap","-p"))
    key("BACK");launch();close_to_home()
    return {"vpnTopNativeSettings":True,"vpnCardNativeSettings":True,"vpnCardExplicitClient":True,"vpnCcOnlyExplicitClient":True,"vpnFixtureTunnel":False}
def happ_state():
    try:raw=run("adb","exec-out","run-as","su.happ.proxyutility","cat","shared_prefs/qa.xml")
    except sp.CalledProcessError:return {}
    return {x.get("name"):x.text if x.tag=="string" else x.get("value") for x in ET.fromstring(raw)}
def happ_count():
    return int(happ_state().get("dispatch_count","0"))
def happ_dispatch(tag,expected,double=False):
    key("DPAD_CENTER",.05)
    if double:key("DPAD_CENTER",.10)
    for _ in range(25):
        if happ_count()>=expected:break
        time.sleep(.2)
    req(happ_count()==expected,"Happ exact dispatch count mismatch "+tag)
    state=happ_state()
    req(state.get("last_action")=="android.intent.action.VIEW" and state.get("last_scheme")=="happ" and state.get("last_host")=="toggle_without_ui" and state.get("last_package")=="su.happ.proxyutility","Happ exact package-constrained intent mismatch")
    req(not fg("com.android.settings") and not fg("com.android.tv.settings"),"Happ present but Android VPN settings opened")
    time.sleep(3)
    req(happ_count()==expected,"Repeated Happ dispatch")
    frame("happ-"+tag+"-after")
def happ():
    apk=os.environ.get("QA_HAPP");req(apk,"Happ fixture missing")
    install_fixture("su.happ.proxyutility",apk)
    start_fresh();cc_open();seq("DPAD_UP","DPAD_RIGHT","DPAD_UP");frame("happ-cc-before")
    happ_dispatch("cc",1,True)
    close_to_home();open_network();seek_row("клиен");key("DPAD_CENTER",.8)
    seq("DPAD_DOWN","DPAD_DOWN");key("DPAD_CENTER",.8)
    req(read_prefs().get("vpnClient")=="su.happ.proxyutility","Explicit installed Happ selection not saved")
    frame("happ-selected-native-checkmark")
    close_to_home();widget("vpn");seek_row("размещение");key("DPAD_RIGHT",.7);pref("vpn_placement",1)
    close_to_home();start_fresh();seq("DPAD_UP","DPAD_UP","DPAD_LEFT");frame("happ-top-before")
    happ_dispatch("top",2)
    close_to_home();widget("vpn");seek_row("размещение");key("DPAD_RIGHT",.7);pref("vpn_placement",2)
    close_to_home();start_fresh();seq("DPAD_UP","DPAD_RIGHT","DPAD_RIGHT","DPAD_RIGHT");frame("happ-card-before")
    happ_dispatch("card",3)
    req(happ_state().get("main_count","0")=="0","Happ main opened despite supported exact handler")
    return {"happExactPackageView":True,"happSingleCCDispatchDespiteDoubleOK":True,"happExplicitClientSelected":True,"happTopDispatch":True,"happCardDispatch":True,"happAndroidVpnSettingsNotOpened":True,"fixtureEstablishesTunnel":False}
def icons():
    settings_open()
    # Actual six root settings entries; retain focus screenshots. The icons
    # are native outline glyphs on right-side rows, sample icon area only.
    imgs=[]
    for i in range(6):
        im=frame("settings-root-icon-focus-"+str(i),.6)
        imgs.append(im)
        if i<5:key("DPAD_DOWN",.5)
    masks=[]
    for i,im in enumerate(imgs):
        w,h=im.size
        crop=im.crop((int(w*.21),int(h*.34),int(w*.37),int(h*.63))).resize((180,180))
        crop.save(OUT/("settings-icon-"+str(i)+".png"))
        mask={j for j,(r,g,b) in enumerate(crop.getdata()) if max(r,g,b)<105}
        req(len(mask)>250,"Blank native settings icon "+str(i))
        masks.append(mask)
    differences=[]
    for i in range(len(masks)):
        for j in range(i+1,len(masks)):
            d=len(masks[i]^masks[j])/len(masks[i]|masks[j])
            differences.append(d)
            req(d>.09,"Duplicate settings glyphs "+str((i,j)))
    close_to_home()
    for expected in [1,2,0]:
        widgets_open();seek_row("цвет текста",limit=30)
        pref("widget_ink_mode",(expected+2)%3,"0")
        key("DPAD_CENTER",.8);pref("widget_ink_mode",expected)
        frame("widget-ink-mode-"+str(expected)+"-setting")
        close_to_home();start_fresh();frame("widget-ink-mode-"+str(expected)+"-home",2)
        pref("widget_ink_mode",expected,"0")
    return {"settingsSixNativeFocusFrames":True,"settingsSixDistinctNonblankIcons":True,"minimumPairwiseMaskDifference":min(differences),"widgetInkManualThreeModesPersistAndRestore":True}
def listener_granted():
    return PKG+"/com.altvos.SpotifyAccessService" in shell("settings","get","secure","enabled_notification_listeners")
def allow_listener():
    # Android-owned Settings explicitly launched by launcher. Never adb-grant.
    for _ in range(20):
        t=native_tree()
        if any("settings" in (n.get("package") or "").lower() for n in t.iter("node")):break
        time.sleep(.5)
    else:raise RuntimeError("No Android notification access screen")
    frame("spotify-android-permission")
    if not any(n.get("checkable")=="true" for n in t.iter("node")):
        n=find_node(t,"Spotify media controls")
        req(n is not None,"Android listener entry missing")
        click_node(n);t=native_tree()
    n=next((x for x in t.iter("node") if x.get("checkable")=="true" and x.get("checked")=="false"),None)
    req(n is not None,"Android listener switch unavailable")
    click_node(n)
    t=native_tree();n=find_node(t,"Allow")
    if n is not None:click_node(n)
    for _ in range(12):
        if listener_granted():break
        time.sleep(.6)
    req(listener_granted(),"Native explicit notification access did not persist")
    key("BACK");launch();close_to_home()
def fixture_state():
    raw=run("adb","exec-out","run-as",SPOT,"cat","shared_prefs/qa.xml")
    return {x.get("name"):x.text if x.tag=="string" else x.get("value") for x in ET.fromstring(raw)}
def wait_state(command,playing=None,track=None):
    for _ in range(25):
        d=fixture_state()
        if d.get("last")==command and (playing is None or d.get("playing")==str(playing).lower()) and (track is None or d.get("track")==str(track)):return
        time.sleep(.4)
    raise RuntimeError("Actual MediaSession callback not received: "+command)
def spotify_action(label,cmd,playing=None,track=None):
    widget("spotify");seek_row(label,limit=15);frame("spotify-action-"+cmd);key("DPAD_CENTER",1)
    wait_state(cmd,playing,track)
def spotify():
    apk=os.environ.get("QA_SPOTIFY")
    req(apk,"Spotify fixture path required")
    req(not listener_granted(),"Unexpected automatic media access")
    install_fixture(SPOT,apk)
    shell("am","start","-W","-n",SPOT+"/.FixtureActivity")
    wait_fg(SPOT);wait_state("initial",True,0)
    launch();widget("spotify");pref("show_spotify","false","false")
    seek_row("на главном");key("DPAD_CENTER",.8);pref("show_spotify","true")
    req(not listener_granted(),"Automatic listener grant")
    before=snap_ocr("spotify-before-consent")
    req("synthetic track" not in before,"Session leaked before explicit consent")
    seek_row("медиасессии",limit=10);key("DPAD_CENTER",1)
    allow_listener()
    widget("spotify")
    im=frame("spotify-details-with-opt-in",3)
    t=ocr_img(im,"spotify-details-with-opt-in")
    req("synthetic track" in t and "qa fixture" in t,"Actual synthetic title/artist missing")
    spotify_action("пауза","pause",False,0)
    spotify_action("следующий","next",False,1)
    spotify_action("предыдущий","previous",False,0)
    spotify_action("воспроизвести","play",True,0)
    # Free one of the first four visible slots, not by altering app storage.
    widget("новости");seek_row("на главном");key("DPAD_CENTER",.8);pref("show_news","false")
    close_to_home();start_fresh();im=frame("spotify-home-art",3)
    w,h=im.size;card=im.crop((int(w*.04),int(h*.39),int(w*.96),int(h*.60)))
    count=sum(1 for r,g,b in card.getdata() if r>190 and b>190 and g<70)
    req(count>40,"Actual fixture magenta session artwork absent")
    shell("am","force-stop",SPOT);widget("spotify")
    no=snap_ocr("spotify-no-session",3);req("synthetic track" not in no,"Stale session metadata after fixture stopped")
    seek_row("медиасессии",limit=10);key("DPAD_CENTER",1)
    t=native_tree()
    n=next((x for x in t.iter("node") if x.get("checkable")=="true" and x.get("checked")=="true"),None)
    if n is None:
        n=find_node(t,"Spotify media controls");req(n is not None,"Listener revoke entry missing");click_node(n);t=native_tree()
        n=next((x for x in t.iter("node") if x.get("checkable")=="true" and x.get("checked")=="true"),None)
    req(n is not None,"Listener revoke switch missing");click_node(n)
    t=native_tree()
    n=find_node(t,"Turn off")
    if n is not None:click_node(n)
    req(not listener_granted(),"Listener not revoked")
    launch();widget("spotify");seek_row("на главном");key("DPAD_CENTER",.8);pref("show_spotify","false")
    close_to_home()
    return {"spotifyExplicitPermission":True,"spotifyNoLeakBeforeConsent":True,"spotifyActualSessionTitleArtistArt":True,"spotifyRealCallbacks":True,"spotifyStopAndRevoke":True,"actualSpotifyService":False}
def media():
    fixture=os.environ.get("QA_MEDIA")
    provider="not_tested"
    if fixture:
        install_fixture(MEDIA,fixture)
        shell("am","start","-W","-n",MEDIA+"/.MainActivity","--ez","publish","true")
        wait_fg(MEDIA);time.sleep(2)
        raw=run("adb","exec-out","run-as",MEDIA,"cat","shared_prefs/qa.xml")
        provider=next((x.text for x in ET.fromstring(raw) if x.get("name")=="provider"),"missing")
        launch();close_to_home()
    widget("медиа");pref("show_media","false","false");seek_row("на главном");key("DPAD_CENTER",.8);pref("show_media","true")
    seek_row("рекомендациям");frame("media-opt-in-before")
    req("true" != read_prefs("unvrsl_dashboard_v1").get("media_consent"),"Unexpected default consent")
    key("DPAD_CENTER",1)
    # Actual native RuntimePermissions dialog, not a shell permission grant.
    t=native_tree();n=find_node(t,"Allow")
    if n is None:n=find_node(t,"While using the app")
    if n is not None:
        req("permissioncontroller" in (n.get("package") or "") or "packageinstaller" in (n.get("package") or ""),"Permission request not Android-owned")
        frame("media-native-permission");click_node(n)
    pref("media_consent","true");launch()
    # Actual provider may be missing on phone-like API30 emulator. Keep truthful
    # fallback as evidence, not claim provider rows or real recommendations.
    widget("медиа");txt=snap_ocr("media-provider-status",5)
    req("lampa" in txt or "youtube" in txt,"Actual media fallback missing")
    req("qa native rejected" not in txt,"Invalid provider metadata displayed")
    positive=False
    if fixture:
        # Positive provider row may not be browsable on this OEM/system image.
        # If visible validate sanitized click; otherwise verify app shortcut.
        if "qa native allowed" in txt:
            seek_row("qa native allowed",limit=18)
            key("DPAD_CENTER",1.3);wait_fg(MEDIA)
            raw=run("adb","exec-out","run-as",MEDIA,"cat","shared_prefs/qa.xml")
            p={x.get("name"):x.text if x.tag=="string" else x.get("value") for x in ET.fromstring(raw)}
            req(p.get("last_id")=="12345" and p.get("last_media")=="movie" and p.get("last_source")=="tmdb" and p.get("unsafe_extra")=="false","Metadata launch not sanitized")
            positive=True;frame("media-native-sanitized-foreground")
        else:
            seek_row("lampa",limit=18);key("DPAD_CENTER",1.3);wait_fg(MEDIA)
            frame("media-native-safe-app-foreground")
        key("BACK");launch();widget("медиа")
    seek_row("рекомендациям");key("DPAD_CENTER");pref("media_consent","false")
    close_to_home();widget("медиа");seek_row("на главном");key("DPAD_CENTER",.8);pref("show_media","false");close_to_home()
    return {"mediaOptInAndOff":True,"mediaProviderFallbackVisible":True,"mediaProviderRowsVerified":positive,"fixtureProviderInsertStatus":provider,"mediaFixtureAppLaunch":bool(fixture)}
def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable emulator only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='26'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package/version")
    home=stable_initial_home()
    req("Success" in run("adb","install",APK).decode(),"Exact candidate install failed")
    launch();frame("code26-intro",5,(1280,720));key("BACK",2);frame("code26-home-initial")
    d={"package":PKG,"versionCode":26,"signer":CERT,"candidate":hashlib.sha256(APK.read_bytes()).hexdigest(),"size":APK.stat().st_size,"home_before":home}
    scenario=os.environ.get("QA_OPTIONAL","vpn")
    if scenario=="vpn":d.update(vpn_card_position())
    elif scenario=="happ":d.update(happ())
    elif scenario=="icons":d.update(icons())
    elif scenario=="spotify":d.update(spotify())
    elif scenario=="media":d.update(media())
    else:raise RuntimeError("Invalid scenario")
    d["home_after"]=current_home();req(not d["home_after"].startswith(PKG+"/"),"Unexpected HOME takeover")
    d["noAutoHomeTakeover"]=True
    (OUT/("code26-"+scenario+"-result.json")).write_text(json.dumps(d,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure");(OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"));(OUT/"failure-logcat.txt").write_bytes(run("adb","logcat","-d","-v","threadtime"))
        except Exception:pass
        raise
