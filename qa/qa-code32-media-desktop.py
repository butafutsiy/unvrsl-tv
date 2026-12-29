#!/usr/bin/env python3
"""Independent actual-launcher media smoke on disposable AVD, exact signed APK.
Fixture uses an existing Android TvProvider if available; otherwise a separate
synthetic Android ContentProvider with the same public column contract. Never
mount these test apps or data on a physical/user TV. No real service accounts.
Usage: QA_BASE31=<path> python3 qa/qa-code32-media-desktop.py APK unused unused OUT
"""
from pathlib import Path
import runpy, os, re, json, time, tempfile, shutil, subprocess as sp
import xml.etree.ElementTree as ET
from PIL import Image, ImageDraw
qa=runpy.run_path(str(Path(__file__).with_name('qa-code32-release-desktop.py')))
globals().update({name: value for name,value in qa.items() if not name.startswith('__') and name!='main'})
FIXTURE='com.vk.tv'; YT='com.google.android.youtube.tv'; PERMISSION='android.permission.READ_TV_LISTINGS'; COMPONENT=FIXTURE+'/.FixtureActivity'

def fixture_apk(work,standin,pkg=FIXTURE,declare_permission=False):
    sdk=Path(os.environ['ANDROID_HOME']);bt=sdk/'build-tools/35.0.0';jar=sdk/'platforms/android-35/android.jar'
    src=Path(__file__).parent/'media-fixture';work=Path(work);work.mkdir(exist_ok=True,parents=True)
    res=work/'res/drawable';res.mkdir(parents=True);(work/'gen').mkdir();(work/'classes').mkdir();(work/'dex').mkdir()
    for name,color in [('fixture_icon',(20,200,215)),('fixture_one',(220,15,170)),('fixture_two',(25,215,45))]:
        im=Image.new('RGB',(192,108),color);d=ImageDraw.Draw(im);d.rectangle((55,25,135,80),outline='white',width=4);im.save(res/(name+'.png'))
    template=(src/'AndroidManifest.xml.in').read_text().replace('package="com.vk.tv"',f'package="{pkg}"')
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

def inspect_media_page(w,h,page,expected):
    tag=f'media-fixture-{w}x{h}-page-{page+1}'
    for i in range(10):
        shot=frame(tag,1,(w,h))
        # Fixed native card text zones, independent of artwork and background;
        # use separate English OCR for each multi-line synthetic title.
        texts=[' '.join(ocr_img(screen_crop(shot,rect),tag+suffix,lang='eng',psm='6').split())
               for rect,suffix in (((7.32,1.55,9.58,2.68),'-title1'),((12.98,1.55,15.24,2.68),'-title2'))]
        c=colors(screen_crop(shot,(4.04,1.38,15.25,3.38)))
        icon=cyan_icon_pixels(screen_crop(shot,(.82,1.68,1.82,3.06)))
        if expected+' one' in texts[0] and expected+' two' in texts[1] and min(c)>100 and icon>100:break
        time.sleep(1)
    req(expected+' one' in texts[0] and expected+' two' in texts[1],str(texts))
    req(min(c)>100,'Actual synthetic provider artwork did not render: '+str(c))
    req(icon>100,'Service icon missing from left-hand column (possible card overlap): '+str(icon))
    # Negative evidence covers every visible row, not just the two titles.
    band=screen_crop(shot,(.72,1.35,15.28,5.48))
    txt=ocr_img(band,tag+'-rows',lang='eng+rus',psm='11')
    req('qa blocked' not in ' '.join(txt.split()),'Hidden or unsafe target exposed')
    return {'size':f'{w}x{h}','page':page+1,'art_pixels':c,'left_service_icon_pixels':icon}

def inspect_media(w,h):
    shell('wm','size',f'{w}x{h}');shell('wm','density','160' if w==1280 else '240');time.sleep(3)
    # Resolution changes can recreate NativeActivity. Start at its known
    # Dock/page-zero state for each resolution, then reach VK with the remote.
    shell('am','force-stop',PKG);launch();time.sleep(2)
    req(int(read_prefs(DASH).get('desktop_layout','0'))==4,'Media layout not retained')
    # Both fixture publishers are tested at both resolutions, including the
    # authentic service logo's left column. Up enters LAMPA on page one.
    press('DPAD_UP');press('DPAD_UP')
    first=inspect_media_page(w,h,0,'qa youtube')
    press('DPAD_DOWN');press('DPAD_DOWN')
    second=inspect_media_page(w,h,1,'qa video')
    return [first,second]

def inspect_public_collection():
    # The installed YouTube fixture handles links without an account or TV listings.
    launch()
    for _ in range(10):
        shot=frame('media-public-collection',1,(1280,720))
        title=ocr_img(screen_crop(shot,(7.26,1.44,9.62,2.50)),
                      'media-public-collection-title',lang='rus',psm='6')
        if 'интерстеллар' in ' '.join(title.split()).lower():break
    else:
        raise AssertionError('Expected public collection on first load: '+title)
    press('DPAD_UP');press('DPAD_UP');press('DPAD_RIGHT');press('DPAD_CENTER',pause=.9);wait_fg(YT)
    shell('uiautomator','dump','/sdcard/qa-media-public-link.xml')
    req('QA DEEP LINK https://www.youtube.com/watch?v=zSWdZVtXT7E' in shell('cat','/sdcard/qa-media-public-link.xml'),
        'Wrong public collection deep link')
    launch()

def seed_youtube_widget(cell):
    shell('am','force-stop',PKG)
    with fixture_root() as (privileged,read):
        path=f'/data/user/0/{PKG}/shared_prefs/{DASH}.xml';uid=privileged('stat','-c','%u',path);tree=ET.fromstring(read(path))
        values={"desktop_layout":("int","2"),"grid_preset":("int","5"),"grid_cells":("string","media="+str(cell)),"order":("string","media"),"media_widget_mode":("int","2"),"media_consent":("boolean","true"),"vpn_placement":("int","0")}
        for name in ("notes","weather","rates","news","spotify","calendar","media"):values['show_'+name]=('boolean','true' if name=='media' else 'false')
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
    req(FIXTURE not in shell('pm','list','packages','com.vk.tv'),'Do not replace an installed real VK app')
    req(YT not in shell('pm','list','packages',YT),'Do not replace installed real YouTube TV')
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
    choose_layout(4);seed_media_consent(False);launch()
    initial=frame('media-no-consent',2,(1280,720));assert_text(ocr_img(initial,'media-no-consent-ocr'),'медиатека')
    providers=shell('dumpsys','package','providers');standin=re.search(r'\[android\.media\.tv\]',providers) is None
    # AOSP TvProvider (not the Android framework) defines READ_TV_LISTINGS.
    # The disposable generic AVD stand-in must define the same dangerous
    # permission only if the genuine provider's definition is absent.
    declare_permission=standin and 'Permission [android.permission.READ_TV_LISTINGS]' not in shell('dumpsys','package','permissions')
    with tempfile.TemporaryDirectory(prefix='tv32-media-fixture-') as tmp:
        fixture=fixture_apk(Path(tmp)/'vk',standin,declare_permission=declare_permission);youtube=fixture_apk(Path(tmp)/'youtube',False,YT)
        req('Success' in run('adb','install',fixture).decode(),'Fixture install failed')
        req('Success' in run('adb','install',youtube).decode(),'YouTube fixture install failed')
        if declare_permission:req('Success' in run('adb','install','-r',APK).decode(),'Fixture permission registration failed')
        try:
            if not standin:seed_real_provider();seed_real_provider(YT)
            inspect_public_collection()
            grant_permission();seed_media_consent(True);launch();time.sleep(3)
            evidence=[item for w,h in ((1280,720),(1920,1080)) for item in inspect_media(w,h)]
            # inspect_media ends on the VK source tile; Right selects its first card.
            press('DPAD_RIGHT');frame('media-vk-card-focused',.4,(1920,1080));press('DPAD_CENTER',pause=.9);wait_fg(FIXTURE)
            shell('uiautomator','dump','/sdcard/qa-media-link.xml');req('QA DEEP LINK https://vkvideo.ru/video-10_20' in shell('cat','/sdcard/qa-media-link.xml'),'Incorrect media deep link')
            shell('pm','revoke',PKG,PERMISSION);shell('am','force-stop',PKG);launch()
            for page in (0,1):
                if page==1:press('DPAD_UP');press('DPAD_DOWN')
                revoked=frame(f'media-permission-revoked-{page}',2,(1920,1080))
                band=revoked.crop((int(revoked.width*.04),int(revoked.height*.11),int(revoked.width*.96),int(revoked.height*.63)))
                txt=ocr_img(band,f'media-revoked-{page}-ocr',lang='eng+rus',psm='11')
                req('qa video' not in txt and 'qa youtube' not in txt and (page==0 or max(colors(band))<100),'Private metadata survived permission revocation: '+txt)
            grant_permission();inspect_youtube_widget()
            (OUT/'media-evidence.json').write_text(json.dumps({'apk':hashlib.sha256(APK.read_bytes()).hexdigest(),'synthetic_provider':'stand-in' if standin else 'Android TvProvider','screens':evidence,'deep_link':'verified','permission_revocation':'verified','standalone_youtube_widget':['large','wide','compact'],'youtube_deep_link':'verified'},indent=2))
        finally:shell('pm','uninstall',FIXTURE);shell('pm','uninstall',YT)

if __name__=='__main__':
    try:main()
    except Exception:
        save_failure_diagnostics();raise

