#!/usr/bin/env python3
"""Independent actual-launcher media smoke on disposable AVD, exact signed APK.
Fixture uses an existing Android TvProvider if available; otherwise a separate
synthetic Android ContentProvider with the same public column contract. Never
mount these test apps or data on a physical/user TV. No real service accounts.
Usage: QA_BASE32=<path> python3 qa/qa-code33-media-desktop.py APK unused unused OUT
"""
from pathlib import Path
import runpy, os, re, json, time, tempfile, shutil, subprocess as sp
import xml.etree.ElementTree as ET
from PIL import Image, ImageDraw
qa=runpy.run_path(str(Path(__file__).with_name('qa-code35-release-desktop.py')))
globals().update({name: value for name,value in qa.items() if not name.startswith('__') and name!='main'})
FIXTURE='com.vk.tv'; YT='com.google.android.youtube.tv'; LAMPA='top.rootu.lampa'; RT='ru.rutube.app.tv'
PERMISSION='android.permission.READ_TV_LISTINGS'

def fixture_apk(work,standin,pkg=FIXTURE,declare_permission=False):
    sdk=Path(os.environ['ANDROID_HOME']);bt=sdk/'build-tools/35.0.0';jar=sdk/'platforms/android-35/android.jar'
    src=Path(__file__).parent/'media-fixture';work=Path(work);work.mkdir(exist_ok=True,parents=True)
    res=work/'res/drawable';res.mkdir(parents=True);(work/'gen').mkdir();(work/'classes').mkdir();(work/'dex').mkdir()
    for name,color in [('fixture_icon',(20,200,215)),('fixture_one',(220,15,170)),('fixture_two',(25,215,45))]:
        im=Image.new('RGB',(192,108),color);d=ImageDraw.Draw(im);d.rectangle((55,25,135,80),outline='white',width=4);im.save(res/(name+'.png'))
    activity='top.rootu.lampa.MainActivity' if pkg==LAMPA else 'com.vk.tv.FixtureActivity'
    template=(src/'AndroidManifest.xml.in').read_text().replace('package="com.vk.tv"',f'package="{pkg}"').replace('@ACTIVITY@',activity)
    manifest=work/'AndroidManifest.xml';manifest.write_text(template.replace('@PERMISSION@','<permission android:name="android.permission.READ_TV_LISTINGS" android:protectionLevel="dangerous" android:label="QA TV listings"/>' if declare_permission else '').replace('@PROVIDER@','<provider android:name="com.vk.tv.FixtureProvider" android:authorities="android.media.tv" android:exported="true" android:readPermission="android.permission.READ_TV_LISTINGS"/>' if standin else ''))
    run(bt/'aapt2','compile','--dir',work/'res','-o',work/'compiled.zip')
    apk=work/'resources.apk'
    run(bt/'aapt2','link','-I',jar,'--manifest',manifest,'--java',work/'gen','--min-sdk-version','26','--target-sdk-version','30','-o',apk,work/'compiled.zip')
    files=[*src.glob('*.java'),*(work/'gen').rglob('*.java')]
    run('javac','-source','8','-target','8','-cp',jar,'-d',work/'classes',*files)
    run(bt/'d8','--min-api','26','--lib',jar,'--output',work/'dex',*list((work/'classes').rglob('*.class')))
    run('jar','uf',apk,'-C',work/'dex','classes.dex')
    aligned=work/'aligned.apk';run(bt/'zipalign','-f','4',apk,aligned)
    # Disposable test key only, never sign the product or publish this fixture.
    key=work/'fixture.jks';run('keytool','-genkeypair','-keystore',key,'-storepass','fixture123','-keypass','fixture123','-alias','fixture','-dname','CN=UNVRSL QA Fixture','-keyalg','RSA','-validity','2')
    output=work/'fixture.apk';run(bt/'apksigner','sign','--ks',key,'--ks-pass','pass:fixture123','--key-pass','pass:fixture123','--out',output,aligned)
    return output

def grant_permission():
    shell('pm','grant',PKG,PERMISSION)
    req(re.search(re.escape(PERMISSION)+r': granted=true',shell('dumpsys','package',PKG)), 'READ_TV_LISTINGS unavailable on emulator')

def seed_media_consent(value):
    shell('am','force-stop',PKG)
    with fixture_root() as (privileged,read):
        path=f'/data/user/0/{PKG}/shared_prefs/{DASH}.xml'
        uid=privileged('stat','-c','%u',path);tree=ET.fromstring(read(path));
        for row in list(tree):
            if row.get('name')=='media_consent':tree.remove(row)
        ET.SubElement(tree,'boolean',name='media_consent',value='true' if value else 'false')
        tmp=OUT/'synthetic-media.xml';tmp.write_bytes(ET.tostring(tree,encoding='utf-8',xml_declaration=True));run('adb','push',tmp,'/data/local/tmp/synthetic-media.xml')
        privileged('cp','/data/local/tmp/synthetic-media.xml',path);privileged('chown',f'{uid}:{uid}',path);privileged('chmod','600',path);privileged('restorecon',path);privileged('rm','/data/local/tmp/synthetic-media.xml');tmp.unlink()

def seed_real_provider(pkg=FIXTURE):
    shell('am','start','-n',pkg+'/com.vk.tv.FixtureActivity','--ez','qaPublish','true');wait_fg(pkg);time.sleep(.7)
    shell('uiautomator','dump','/sdcard/qa-media-fixture.xml');uix=shell('cat','/sdcard/qa-media-fixture.xml');req('QA FIXTURE PUBLISHED' in uix,uix)
    # Android sets these user visibility flags through its trusted home UI;
    # for the disposable fixture, do it through emulator root on synthetic rows.
    with fixture_root() as (privileged,read):
        for table,field in [('channel','display_name'),('preview_program','title')]:
            rows=privileged('content','query','--uri',f'content://android.media.tv/{table}','--projection',f'_id:package_name:{field}')
            selected=[]
            for line in rows.splitlines():
                if 'package_name='+pkg in line and ('QA CHANNEL' in line or 'QA VIDEO' in line or 'QA YOUTUBE' in line or 'QA BLOCKED' in line):
                    m=re.search(r'_id=(\d+)',line)
                    if m:selected.append(m.group(1))
            req(len(selected)==(1 if table=='channel' else 4),'Unexpected test rows: '+rows)
            for i in selected:privileged('content','update','--uri',f'content://android.media.tv/{table}/{i}','--bind','browsable:i:1')

def colors(im):
    return sum(1 for r,g,b in im.getdata() if r>150 and g<70 and b>110),sum(1 for r,g,b in im.getdata() if r<70 and g>150 and b<100)

def cyan_icon_pixels(im):
    return sum(1 for r,g,b in im.getdata() if r<70 and g>120 and b>120)

def screen_crop(im,bounds):
    u=min(im.width/16,im.height/9)
    return im.crop(tuple(round(v*u) for v in bounds))

def inspect_media(w,h):
    shell('wm','size',f'{w}x{h}');shell('wm','density','160' if w==1280 else '240');time.sleep(3)
    shell('am','force-stop',PKG);launch()
    req(int(read_prefs(DASH).get('desktop_layout','0'))==4,'Media layout not retained')
    tag=f'media-fixture-{w}x{h}'
    for _ in range(10):
        shot=frame(tag,1,(w,h))
        youtube=screen_crop(shot,(5.65,1.85,10.43,3.45))
        vk=screen_crop(shot,(5.65,3.95,10.43,5.55))
        total=screen_crop(shot,(.76,1.30,15.24,5.55))
        def captions(row,suffix):
            parts=[]
            for col in (0,1):
                crop=row.crop((round(row.width*(col*.5+.02)),round(row.height*.70),round(row.width*(col*.5+.48)),round(row.height*.91)))
                title=crop.convert("L").resize((510,60)).point(lambda v: 0 if v>140 else 255)
                parts.append(ocr_img(title,tag+suffix+str(col),lang="eng",psm="7"))
            return " ".join(" ".join(parts).split()).lower()
        yt_text=re.sub(r"\byou\s+tube\b","youtube",captions(youtube,"-youtube"))
        vk_text=captions(vk,"-vk")
        art=[colors(youtube),colors(vk)]
        if all(word in found for found,word in ((yt_text,'qa youtube one'),(yt_text,'qa youtube two'),
                (vk_text,'qa video one'),(vk_text,'qa video two'))) and min(min(p) for p in art)>100:break
    else:
        raise AssertionError(f'Provider cards missing or clipped: {yt_text!r}, {vk_text!r}, {art!r}')
    all_text=' '.join(ocr_img(total,tag+'-all',lang='eng+rus',psm='11').split()).lower()
    for y in (112,282):
        crop=shot.crop(tuple(round(v*w/1280) for v in (889,y,1003,y+30)))
        all_text+=" "+ocr_img(ImageChops.invert(crop.convert('L').resize((342,90))),tag+'-label-'+str(y),lang='eng',psm='7')
    req('lampa' in all_text and 'rutube' in all_text,'Expected all four services on the same screen: '+all_text)
    req('qa blocked' not in all_text,'Hidden or unsafe target exposed')
    return {'size':f'{w}x{h}','all_services_on_one_screen':True,'art_pixels':art}

def open_media_path(pkg,keys,expected):
    shell('am','force-stop',PKG);launch();time.sleep(6)
    frame('loaded-'+pkg+'-'+str(len(keys)),.1)
    for key in keys:press('DPAD_'+key)
    frame('selected-'+pkg+'-'+str(len(keys)),.2)
    press('DPAD_CENTER',pause=.9);wait_fg(pkg)
    shell('uiautomator','dump','/sdcard/qa-media-public-link.xml')
    req(expected in shell('cat','/sdcard/qa-media-public-link.xml'),f'Wrong link for {pkg}')

def inspect_public_collection():
    # Links, collection browsing, and navigation work without TV listings access.
    cases=[
        (YT,('UP','UP','UP'),'QA DEEP LINK https://www.youtube.com/watch?v=zSWdZVtXT7E'),
        (LAMPA,('UP','UP','RIGHT','UP'),'QA LAMPA movie/693134'),
        (FIXTURE,('UP',),'QA DEEP LINK https://vkvideo.ru/video-20286388_456239940'),
        (FIXTURE,('UP','RIGHT','RIGHT'),'QA DEEP LINK https://vkvideo.ru/video-229152244_456240308'),
        (RT,('UP','UP','RIGHT','DOWN'),'QA DEEP LINK https://rutube.ru/video/f8543c3e858898d7200773b42269b00e/'),
    ]
    for pkg,keys,expected in cases:open_media_path(pkg,keys,expected)
    shell('am','force-stop',PKG);launch();time.sleep(6)
    press('DPAD_UP');press('DPAD_UP');press('DPAD_CENTER')
    collection=frame('media-vk-collection',1,(1280,720))
    words=' '.join(ocr_img(collection,'media-vk-collection-ocr',lang='eng+rus',psm='11').split()).lower()
    req('новогодняя сказка' in words,'Expected a collection larger than the two cover cards: '+words)
    press('BACK')

def seed_youtube_widget(cell,pinned=False):
    shell('am','force-stop',PKG)
    with fixture_root() as (privileged,read):
        path=f'/data/user/0/{PKG}/shared_prefs/{DASH}.xml';uid=privileged('stat','-c','%u',path);tree=ET.fromstring(read(path))
        values={"desktop_layout":("int","2"),"grid_preset":("int","5"),"grid_cells":("string","media="+str(cell)),"order":("string","media"),"media_widget_mode":("int","2"),"media_consent":("boolean","true"),"vpn_placement":("int","0")}
        for name in ("notes","weather","rates","news","spotify","calendar","media"):values['show_'+name]=('boolean','true' if name=='media' else 'false')
        if pinned:
            values.update({"order":("string","youtube,lampa,vkvideo,rutube"),
                "grid_cells":("string","youtube=8,lampa=10,vkvideo=12,rutube=14"),
                "show_media":("boolean","false")})
            for provider in ("youtube","lampa","vkvideo","rutube"):
                values["show_"+provider]=("boolean","true")
        for name,(tag,val) in values.items():
            for old in list(tree):
                if old.get('name')==name:tree.remove(old)
            item=ET.SubElement(tree,tag,name=name)
            if tag=='string':item.text=val
            else:item.set('value',val)
        tmp=OUT/'synthetic-youtube-widget.xml';tmp.write_bytes(ET.tostring(tree,encoding='utf-8',xml_declaration=True));run('adb','push',tmp,'/data/local/tmp/qa-youtube.xml');privileged('cp','/data/local/tmp/qa-youtube.xml',path);privileged('chown',f'{uid}:{uid}',path);privileged('chmod','600',path);privileged('restorecon',path);privileged('rm','/data/local/tmp/qa-youtube.xml');tmp.unlink()
    launch()

def inspect_youtube_widget():
    for cell,size in [(16,'large'),(8,'wide'),(0,'compact')]:
        seed_youtube_widget(cell)
        for _ in range(10):
            shot=frame('youtube-widget-'+size,1,(1920,1080));txt=' '.join(ocr_img(shot,'youtube-widget-'+size+'-ocr',lang='eng+rus',psm='11').split())
            if 'qa youtube' in txt and (size=='compact' or colors(shot)[0]>100):break
        req('qa youtube' in txt,'Standalone selected YouTube provider missing: '+txt)
        req('qa video' not in txt,'Unexpected other provider in YouTube widget')
        if size!='compact':req(colors(shot)[0]>100,'Selected YouTube poster missing from '+size+' widget')
    # Compact widget Enter opens the actual chosen recommendation, not a random app.
    press('DPAD_UP');press('DPAD_CENTER',pause=.9);wait_fg(YT)
    shell('uiautomator','dump','/sdcard/qa-media-youtube-link.xml');req('QA DEEP LINK https://www.youtube.com/watch?v=QATest00001' in shell('cat','/sdcard/qa-media-youtube-link.xml'),'Wrong standalone YouTube video')

def main():
    req(shell('getprop','ro.kernel.qemu')=='1','Disposable emulator required')
    packages=(FIXTURE,YT,LAMPA,RT)
    for pkg in packages: req(pkg not in shell('pm','list','packages',pkg),'Do not replace an installed app: '+pkg)
    req('Success' in run('adb','install','-r',APK).decode(),'Launcher candidate install failed')
    shell('cmd','package','set-home-activity',ALIAS);shell('wm','size','1280x720');shell('wm','density','160')
    # Setup and regular layout are seeded only if prior regression test has not.
    seed_baseline();launch()
    # Enter the fifth desktop through the actual Control Center / settings.
    # Start on HOME and first select balanced so any previous fixture state is reset.
    if int(read_prefs(DASH).get('desktop_layout','0'))==4:
        shell('am','force-stop',PKG)
        with fixture_root() as (privileged,read):
            path=f'/data/user/0/{PKG}/shared_prefs/{DASH}.xml';uid=privileged('stat','-c','%u',path)
            tree=ET.fromstring(read(path));row=next(x for x in tree if x.get('name')=='desktop_layout');row.set('value','0')
            tmp=OUT/'synthetic-layout.xml';tmp.write_bytes(ET.tostring(tree,encoding='utf-8',xml_declaration=True));run('adb','push',tmp,'/data/local/tmp/qa-layout.xml');privileged('cp','/data/local/tmp/qa-layout.xml',path);privileged('chown',f'{uid}:{uid}',path);privileged('chmod','600',path);privileged('restorecon',path);privileged('rm','/data/local/tmp/qa-layout.xml');tmp.unlink()
        launch()
    choose_layout(4);seed_baseline(True);seed_media_consent(False);launch()
    initial=frame('media-no-consent',2,(1280,720));assert_text(ocr_img(initial,'media-no-consent-ocr'),'медиатека')
    providers=shell('dumpsys','package','providers');standin=re.search(r'\[android\.media\.tv\]',providers) is None
    # AOSP TvProvider (not the Android framework) defines READ_TV_LISTINGS.
    # The disposable generic AVD stand-in must define the same dangerous
    # permission only if the genuine provider's definition is absent.
    declare_permission=standin and 'Permission [android.permission.READ_TV_LISTINGS]' not in shell('dumpsys','package','permissions')
    with tempfile.TemporaryDirectory(prefix='tv32-media-fixture-') as tmp:
        installed=[]
        try:
            for pkg in packages:
                apk=fixture_apk(Path(tmp)/pkg,standin and pkg==FIXTURE,pkg,declare_permission and pkg==FIXTURE)
                req('Success' in run('adb','install',apk).decode(),'Fixture install failed for '+pkg)
                installed.append(pkg)
            if declare_permission:req('Success' in run('adb','install','-r',APK).decode(),'Fixture permission registration failed')
            if not standin:seed_real_provider();seed_real_provider(YT)
            inspect_public_collection()
            grant_permission();seed_media_consent(True);launch()
            evidence=[inspect_media(w,h) for w,h in ((1280,720),(1920,1080))]
            open_media_path(FIXTURE,('UP',),'QA DEEP LINK https://vkvideo.ru/video-10_20')
            shell('pm','revoke',PKG,PERMISSION);shell('am','force-stop',PKG);launch()
            revoked=frame('media-permission-revoked',5,(1920,1080))
            band=screen_crop(revoked,(.76,1.30,15.24,5.55))
            txt=' '.join(ocr_img(band,'media-revoked-ocr',lang='eng+rus',psm='11').split()).lower()
            req('qa video' not in txt and 'qa youtube' not in txt,'Private metadata survived permission revocation: '+txt)
            req('интерстеллар' in txt,'Public collection missing after permission revocation: '+txt)
            seed_baseline();grant_permission();inspect_youtube_widget()
            seed_youtube_widget(0,True)
            pinned=frame('four-pinned-widgets',7,(1920,1080))
            # Inspect each title baseline independently from art and multilingual metadata.
            for x,y,brand in [(190,169,'youtube'),(990,169,'lampa'),(190,429,'vk'),(990,429,'rutube')]:
                title=pinned.crop((x,y,x+175,y+38)).convert('L').resize((525,114)).point(lambda v: 0 if v>153 else 255)
                words=ocr_img(title,'pinned-'+brand,lang='eng',psm='7')
                req(brand in words,'Missing pinned '+brand+': '+words)
            (OUT/'media-evidence.json').write_text(json.dumps({'apk':hashlib.sha256(APK.read_bytes()).hexdigest(),'synthetic_provider':'stand-in' if standin else 'Android TvProvider','screens':evidence,'deep_link':'verified','public_collections':list(packages),'permission_revocation':'verified','standalone_youtube_widget':['large','wide','compact'],'youtube_deep_link':'verified'},indent=2))
        finally:
            for pkg in reversed(installed):
                try:shell('pm','uninstall',pkg)
                except sp.SubprocessError as exc:print('AVD cleanup error',exc)

if __name__=='__main__':
    try:main()
    except Exception:
        save_failure_diagnostics();raise

