#!/usr/bin/env python3
"""Real Android QA. Owner-signed Universal TV installed ONLY by Android system confirmation on disposable emulator."""
import runpy
from pathlib import Path
globals().update({k:v for k,v in runpy.run_path(str(Path(__file__).with_name('qa-alpha44-upgrade.py'))).items() if not k.startswith('__') and k!='main'})
TARGET='com.unvrsl.tv.universal'
TARGET_HASH='9229d8f6136c3f40b28b116226b7bf21dc4fa85b07dcdb90580e7ed925cde2ab'
TARGET_CERT='6d4516d78e0d642c4ea7527ea2d2742997afdaa72cf7b7bc6fb679ce5da2f3ff'
ALPHAS={65:'cca7ddfc225f702d56940913d19df1d503ceda290d531d734c2155e0c2ae2f66',66:'7aa8926365909ee514f1ff57a5b9823003a847e07df8a2519118086c7ad66ea8'}
ORIGINAL='com.techgenius.tvoslauncher'
ORIGINAL_HASH='43e01fba3bd6d518f092344dc8367f949e7ee099a3e98e4859a3fa678d953691'
ORIGINAL_CERT='34353c4376b1f0c0576d22335169d92082d170061a13e9bc8637c5ac8140a59f'
def wait_node(names,timeout=30):
    end=time.monotonic()+timeout
    while time.monotonic()<end:
        t=tree();n=lookup(t,names)
        if n is not None:return n
        time.sleep(.5)
    raise RuntimeError(f'No {names}; actual labels: {labels(t)[:40]}')
def readyhome():
    launchhome();t=tree();welcome=lookup(t,('Get started','Начать'))
    if welcome is not None:hit(welcome)
    wait_node(('Notes','Заметки'))
def change_note(seed):
    tap('Notes','Заметки');tap('Edit note','Редактировать')
    t=tree();field=next((x for x in t.iter('node') if x.get('class')=='android.widget.EditText'),None)
    require(field is not None,'No editable note');hit(field);shell('input','text',seed)
    t=tree()
    if lookup(t,('Save','Сохранить')) is None:key('BACK')
    tap('Save','Сохранить');verify_ui_note(seed)
def is_installed(name):return ('package:'+name) in shell('pm','list','packages',name).splitlines()
def focus_labels():return [s for n in tree().iter('node') if n.get('focused')=='true' for s in labels(n)]
def focus_exact(names):
    f=focus_labels();require(any(v==x or v.startswith(x+',') for v in f for x in names),f'Unexpected focus {f}, expected {names}')
def dpad_bridge():
    tap('Settings','Настройки')
    # Remaining route by actual DPAD.
    for _ in range(5):
        f=focus_labels()
        if any(x in f for x in ('Applications','Приложения')):break
        key('DPAD_UP' if any(x in f for x in ('System','Система')) else 'DPAD_DOWN')
    focus_exact(('Applications','Приложения'))
    key('DPAD_RIGHT');focus_exact(('Installed apps','Установленные приложения'))
    key('DPAD_DOWN');focus_exact(('Install Universal TV','Установить Universal TV'))
    shot('04-settings-bridge-focused');key('DPAD_CENTER')
    wait_node(('Download and install','Скачать и установить','Install permission','Разрешить установку'))
def inspect_target(f):
    b=run(BT/'aapt','dump','badging',f).decode()
    sign=run(BT/'apksigner','verify','--verbose','--print-certs',f).decode()
    require(hash_(f)==TARGET_HASH and f.stat().st_size==7423649,'Different immutable Universal APK')
    require("package: name='"+TARGET+"' versionCode='20' versionName='2.5.0-universal.1'" in b,'Unexpected target identity')
    require(re.findall(r'^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$',sign,re.M)==[TARGET_CERT],'Unexpected target signer')
    return dict(package=TARGET,sha256=hash_(f),signer=TARGET_CERT,code=20,name='2.5.0-universal.1')
def verify_target_installed():
    paths=shell('pm','path',TARGET).splitlines()
    require(len(paths)==1 and paths[0].startswith('package:'),'Stock package missing or split')
    f=OUT.parent/'target-from-device.apk';run('adb','pull',paths[0][len('package:'):],f)
    return inspect_target(f)
def inspect_original_installed():
    paths=shell('pm','path',ORIGINAL).splitlines()
    require(len(paths)==1 and paths[0].startswith('package:'),'Original package missing or split')
    f=OUT.parent/'original-from-device.apk';run('adb','pull',paths[0][len('package:'):],f)
    b=run(BT/'aapt','dump','badging',f).decode()
    sign=run(BT/'apksigner','verify','--verbose','--print-certs',f).decode()
    require(hash_(f)==ORIGINAL_HASH,'Original APK changed')
    require("package: name='"+ORIGINAL+"' versionCode='19' versionName='2.5.0'" in b,'Original package/version mismatch')
    require(re.findall(r'^Signer #[0-9]+ certificate SHA-256 digest: ([0-9a-f]{64})$',sign,re.M)==[ORIGINAL_CERT],'Original signed identity changed')
    return dict(package=ORIGINAL,sha256=hash_(f),signer=ORIGINAL_CERT,code=19,name='2.5.0')
def main():
    baseline_code=int(os.environ['QA_BASE_CODE']);original_present=os.environ.get('QA_ORIGINAL_PRESENT')=='1'
    report={'baseline':info(OLD),'candidate':info(NEW),'universalReference':inspect_target(Path(os.environ['RUNNER_TEMP'])/'upstream.apk')}
    require(report['baseline']['sha256']==ALPHAS[baseline_code] and report['baseline']['code']==baseline_code,'Wrong Alpha baseline')
    require(report['candidate']['sha256']==os.environ['QA_EXPECTED_SHA256'] and report['candidate']['code']==67,'Wrong signed bridge')
    require(report['candidate']['minSdk']<=report['baseline']['minSdk'] and report['candidate']['abis']==report['baseline']['abis'],'Android support changed')
    require(shell('getprop','ro.kernel.qemu')=='1' or shell('getprop','ro.boot.qemu')=='1','Refusing real hardware')
    require(not is_installed(PKG) and not is_installed(TARGET) and not is_installed(ORIGINAL),'Clean emulator required')
    require('Success' in run('adb','install',OLD).decode(),'Alpha46 baseline installation failed')
    if original_present:
        require('Success' in run('adb','install',Path(os.environ['RUNNER_TEMP'])/'original.apk').decode(),'Original tvOS fixture installation failed')
        report['originalBefore']=inspect_original_installed()
    shell('cmd','package','set-home-activity',HOME);readyhome()
    theme_uri='content://'+PKG+'.theme/config.json'; theme=b'{"columns":5,"animations":false}\n'
    run('adb','shell','content','write','--uri',theme_uri,data=theme)
    seed='Bridge'+uuid.uuid4().hex[:8];change_note(seed);shot('01-alpha46-saved-note')
    report['before']=identity(baseline_code);report['seed']=seed
    require('Success' in run('adb','install','-r',NEW).decode(),'In-place Alpha46 -> bridge failed')
    report['after']=identity(67)
    require(report['before']==report['after'] and report['after']['home']==HOME,'HOME/UID/install time changed in Alpha OTA')
    require(run('adb','exec-out','content','read','--uri',theme_uri)==theme,'Theme changed in Alpha OTA')
    readyhome();tap('Notes','Заметки');verify_ui_note(seed);shot('02-bridge-preserved-note')
    dpad_bridge();shot('05-bridge-before-download')
    permissions=('Install permission','Разрешить установку')
    if lookup(tree(),permissions) is not None:
        tap(*permissions);t=tree()
        toggle=next((n for n in t.iter('node') if n.get('checkable')=='true' and n.get('checked')=='false'),None)
        require(toggle is not None,'No system install-source permission switch');hit(toggle);shot('06-android-install-source');key('BACK')
    names=('Download and install','Скачать и установить')
    hit(wait_node(names));require(not is_installed(TARGET),'Stock app installed without confirmation')
    install=wait_node(('Install','INSTALL','Установить','УСТАНОВИТЬ'),120)
    require('packageinstaller' in (install.get('package') or '').lower(),'Install button is not the Android package installer')
    require(not is_installed(TARGET) and home()==HOME,'Premature install/HOME replacement')
    shot('07-system-installer-confirmation');hit(install)
    end=time.monotonic()+80
    while not is_installed(TARGET) and time.monotonic()<end:time.sleep(.6)
    require(is_installed(TARGET),'User-approved system installation did not complete')
    buttons=('Open Universal TV','Открыть Universal TV')
    end=time.monotonic()+35
    while time.monotonic()<end:
        t=tree()
        if lookup(t,buttons) is not None:break
        done=lookup(t,('Done','DONE','Готово','ГОТОВО'))
        if done is not None and 'packageinstaller' in done.get('package','').lower():hit(done)
        time.sleep(.5)
    wait_node(buttons,25);require(lookup(tree(),('Choose Home app','Выбрать главный экран')) is not None,'Missing manual Home choice after install')
    shot('08-both-installed');report['installedUniversal']=verify_target_installed();require(report['installedUniversal']==report['universalReference'],'Installed Universal differs from exact immutable public release')
    report['afterUniversal']=identity(67)
    print('Identity comparison before/after installation:',json.dumps({'before':report['before'],'afterUniversal':report['afterUniversal']}),flush=True)
    require(all(report['afterUniversal'][k]==report['before'][k] for k in ('uid','firstInstallTime')),'Old UID or installation time changed')
    require(not report['afterUniversal']['home'].startswith(TARGET+'/'),'New launcher became default HOME without user selection')
    report['systemHomeResolutionAfterUniversal']=report['afterUniversal']['home']
    require(run('adb','exec-out','content','read','--uri',theme_uri)==theme,'Theme not retained after side-by-side installation')
    tap(*buttons);time.sleep(2);t=tree();require(any(n.get('package')==TARGET for n in t.iter('node')),'Open did not show official launcher UI')
    shot('09-open-target')
    # Return to the still-installed old product via the system Back button, not ADB selection.
    key('BACK');time.sleep(1)
    if lookup(tree(),buttons) is None:
        # Some upstream activities consume Back on the first onboarding screen.
        # Explicitly open the old app (no HOME assignment and no change of either package).
        shell('am','start','-W','-n',HOME)
        tap('Settings','Настройки')
        t=tree()
        apps=lookup(t,('Applications','Приложения'))
        require(apps is not None,'Old app is not available');hit(apps)
        t=tree()
        opt=lookup(t,('Install Universal TV','Установить Universal TV'))
        require(opt is not None,'Missing bridge action after return');hit(opt)
    wait_node(buttons)
    tap('Choose Home app','Выбрать главный экран')
    time.sleep(1)
    t=tree();print('Android HOME selection:',labels(t),flush=True)
    shot('10-native-home-selection')
    require(any('Universal TV' in v for v in labels(t)) and any('UNVRSL' in v for v in labels(t)), 'Both Universal and legacy launchers not visible in native HOME settings')
    if original_present:require(any('tvOS Launcher' in v for v in labels(t)),'Original launcher missing from Android HOME choices')
    old=next((n for n in t.iter('node') if 'UNVRSL' in n.get('text','') or 'UNVRSL' in n.get('content-desc','')),None)
    require(old is not None,'Old launcher missing from Android HOME choices')
    hit(old);time.sleep(1)
    if home()!=HOME:
        t=tree();confirm=lookup(t,('Always','ALWAYS','Всегда','ВСЕГДА','OK','ОК'))
        if confirm is not None:hit(confirm)
    require(home()==HOME,'Could not explicitly choose old launcher using Android HOME settings')
    report['explicitOldHomeChoice']=home()
    shell('am','force-stop',PKG);readyhome();tap('Notes','Заметки');verify_ui_note(seed);shot('11-alpha-note-after-target')
    require(identity(67)==report['before'],'Old identity after deliberate HOME selection changed')
    if original_present:
        report['originalAfter']=inspect_original_installed();require(report['originalBefore']==report['originalAfter'],'Original tvOS was modified or removed')
    report['originalCoexistsUnchanged']=bool(original_present)
    report['route']='Settings > Applications > Install Universal TV';report['androidInstallerConfirmed']=True
    report['oldNoteAndThemePreserved']=True;report['manualHomeChoiceNotActivatedAutomatically']=True
    (OUT/'result.json').write_text(json.dumps(report,indent=2));print(json.dumps(report,indent=2),flush=True)
if __name__=='__main__':
    try:main()
    except Exception:
        try:shot('failure');(OUT/'activity.txt').write_text(shell('dumpsys','activity','activities'));(OUT/'packageinstaller-log.txt').write_text(shell('logcat','-d','-t','80'))
        except Exception:pass
        raise
