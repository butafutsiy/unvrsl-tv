#!/usr/bin/env python3
"""Native relative performance baseline, disposable AVD only. No product edits.
Host-observed latency includes ADB/screenshots; presentation samples use real
SurfaceFlinger timestamps only when available, not invented app FPS."""
import os,sys,time,subprocess as sp,statistics as st,hashlib,json,re,io,runpy
from pathlib import Path
from PIL import Image,ImageStat,ImageChops
q=runpy.run_path(str(Path(__file__).with_name("qa-code25-native.py")))
globals().update({k:v for k,v in q.items() if not k.startswith("__")})
EXPECTED_SHA=os.environ["QA_APK_SHA"]; EXPECTED_SIZE=int(os.environ["QA_APK_SIZE"]); VERSION=os.environ["QA_VERSION"]
def ms():return time.monotonic_ns()/1e6
def stats(v):
    a=sorted(v)
    return {"n":len(a),"median":round(st.median(a),2),"p95":round(a[min(len(a)-1,int(.95*len(a)))],2),"min":round(a[0],2),"max":round(a[-1],2)} if a else {"n":0}
def screen():
    t=ms(); raw=run("adb","exec-out","screencap","-p")
    im=Image.open(io.BytesIO(raw)).convert("RGB")
    return im,ms()-t,raw
def home_visible(im):
    w,h=im.size
    crop=im.crop((int(w*.05),int(h*.70),int(w*.95),int(h*.91))).resize((180,48))
    colorful=sum(1 for r,g,b in crop.getdata() if max(r,g,b)-min(r,g,b)>40 and max(r,g,b)>110)
    return colorful>crop.width*crop.height*.13 and max(ImageStat.Stat(im).stddev)>10
def dock_delta(a,b):
    w,h=a.size;box=(int(w*.025),int(h*.69),int(w*.975),int(h*.93))
    x=a.crop(box).resize((300,70));y=b.crop(box).resize((300,70))
    return sum(ImageStat.Stat(ImageChops.difference(x,y)).mean)/3
def mem(tag):
    out=shell("dumpsys","meminfo",PKG);(OUT/(tag+"-meminfo.txt")).write_text(out)
    result={}
    for line in out.splitlines():
        # Modern summary and Android 11 table formats.
        m=re.search(r"TOTAL PSS:\s*(\d+)",line)
        if m:result["pssKiB"]=int(m.group(1))
        m=re.search(r"TOTAL RSS:\s*(\d+)",line)
        if m:result["rssKiB"]=int(m.group(1))
        m=re.search(r"TOTAL SWAP PSS:\s*(\d+)",line)
        if m:result["swapPssKiB"]=int(m.group(1))
        m=re.match(r"\s*TOTAL\s+(\d+)\s+(\d+)\s+(\d+)",line)
        if m and "pssKiB" not in result:result["pssKiB"]=int(m.group(1))
    return result
def layers():
    return [x for x in shell("dumpsys","SurfaceFlinger","--list").splitlines() if PKG in x]
def sf_latency():
    out={}
    for name in layers():
        # Shell remote quoting via one shell string protects layer spaces.
        import shlex
        try:txt=shell("dumpsys SurfaceFlinger --latency "+shlex.quote(name))
        except sp.CalledProcessError:continue
        lines=txt.splitlines();period=None;times=[]
        if lines:
            try:period=int(lines[0])
            except ValueError:pass
        for line in lines[1:]:
            a=line.split()
            if len(a)==3:
                try:d,p,r=map(int,a)
                except ValueError:continue
                if 0<p<9223372036854775807 and 0<d<9223372036854775807:times.append(p)
        out[name]=(period,sorted(set(times)))
    return out
def sf_clear():
    try:shell("dumpsys","SurfaceFlinger","--latency-clear")
    except sp.CalledProcessError:pass
def summarize_sf(tag,data,burst=False):
    (OUT/(tag+"-sf-latency.json")).write_text(json.dumps(data,indent=2))
    candidates=[(n,p,t) for n,(p,t) in data.items() if p and p>0 and t]
    if not candidates:return {"supported":False,"reason":"no valid matching-layer presentation timestamps"}
    n,p,t=max(candidates,key=lambda x:len(x[2]))
    v=[(b-a)/1e6 for a,b in zip(t,t[1:]) if b>a]
    r={"supported":True,"layer":n,"vsyncMs":p/1e6,"uniquePresentationCount":len(t),"presentationWindowMs":(t[-1]-t[0])/1e6 if len(t)>1 else 0}
    if burst:
        # Long idle gaps are not classified as app jank. These are native
        # presentation intervals observed during the deterministic key burst.
        usable=[x for x in v if .5<x<=250]
        r["burstPresentationIntervalsMs"]=stats(usable)
        r["intervalsOver1_5Vsync"]=sum(x>1.5*p/1e6 for x in usable)
        r["excludedIdleGapsOver250ms"]=sum(x>250 for x in v)
    return r
def launch_sample(tag,rep):
    shell("am","force-stop",PKG)
    shell("am","start","-W","-a","android.settings.SETTINGS");time.sleep(.35)
    t=ms();out=shell("am","start","-W","-n",ALIAS);am_ms=ms()-t
    am_total=re.search(r"TotalTime:\s*(\d+)",out)
    first=None;costs=[]
    for _ in range(25):
        im,cost,raw=screen();costs.append(cost)
        if fg(PKG) and home_visible(im):
            first=ms()-t;(OUT/(tag+"-cold-"+str(rep)+".png")).write_bytes(raw);break
        time.sleep(.04)
    req(first is not None,"No actual rendered Home after cold launch")
    return {"amStartWallMs":round(am_ms,2),"amTotalTimeMs":int(am_total.group(1)) if am_total else None,"firstObservedHomeMs":round(first,2),"screenProbeMs":stats(costs)}
def input_samples(tag):
    shell("am","force-stop",PKG);launch();time.sleep(2)
    for _ in range(8):key("DPAD_LEFT",.12)
    start,cost,_=screen();probes=[];events=[]
    for i in range(20):
        base,pre,_=screen();probes.append(pre)
        k="DPAD_RIGHT" if i%2==0 else "DPAD_LEFT"
        t=ms();shell("input","keyevent",k);cmd=ms()-t
        seen=None;diff=0
        for j in range(10):
            im,cost,raw=screen();probes.append(cost);diff=dock_delta(base,im)
            if diff>1.1:
                seen=ms()-t
                if i in (0,1,18,19):(OUT/(tag+"-focus-"+str(i)+".png")).write_bytes(raw)
                break
        events.append({"key":k,"hostObservedChangeMs":round(seen,2) if seen is not None else None,"adbKeyCommandMs":round(cmd,2),"dockPixelDelta":round(diff,3)})
        time.sleep(.45)
    req(sum(x["hostObservedChangeMs"] is not None for x in events)>=16,"D-pad actual focus change not visible in ≥80% probes")
    return {"events":events,"hostObservedFocusChangeMs":stats([x["hostObservedChangeMs"] for x in events if x["hostObservedChangeMs"] is not None]),"adbKeyCommandMs":stats([x["adbKeyCommandMs"] for x in events]),"screenshotProbeMs":stats(probes)}
def perf_resolution(w,h,density):
    tag=str(h)
    shell("wm","size",f"{w}x{h}");shell("wm","density",str(density));time.sleep(3)
    launch();time.sleep(2)
    cold=[launch_sample(tag,i) for i in range(5)]
    # Settle real Home after final cold. Idle sample contains no screenshot polling.
    time.sleep(3);idle0=mem(tag+"-idle-before")
    sf_clear();time.sleep(12);idle=summarize_sf(tag+"-idle",sf_latency())
    idle1=mem(tag+"-idle-after")
    dpad=input_samples(tag)
    # Separately collect native presentation timestamps during deterministic
    # burst, without screencap polling contaminating the animation sample.
    shell("am","force-stop",PKG);launch();time.sleep(2)
    sf_clear();t=ms()
    for i in range(24):
        shell("input","keyevent","DPAD_RIGHT" if i%2==0 else "DPAD_LEFT");time.sleep(.12)
    burst_duration=ms()-t;burst=summarize_sf(tag+"-burst",sf_latency(),True)
    pss_burst=mem(tag+"-after-dpad")
    # Actual preview/close from launcher navigation, not a synthetic JNI call.
    widgets_open();key("DPAD_CENTER",1.3);frame(tag+"-preview",1)
    key("DPAD_UP",.6);frame(tag+"-preview-adjusted",.7);key("BACK",.8)
    close_to_home();time.sleep(2);pss_preview=mem(tag+"-after-preview")
    # Generic real installed synthetic activity; no external media/provider launches.
    shell("am","start","-W","-n",FIXPKG+"/qa.unvrsl.fixture.Fixture");wait_fg(FIXPKG)
    key("BACK",.9);launch();time.sleep(2);pss_return=mem(tag+"-after-fixture-return")
    gfx=shell("dumpsys","gfxinfo",PKG,"framestats");(OUT/(tag+"-gfxinfo.txt")).write_text(gfx)
    gl_lines=[x for x in shell("dumpsys","SurfaceFlinger").splitlines() if "GLES:" in x or "OpenGL ES" in x]
    pid=shell("pidof",PKG).split();logs=run("adb","logcat","-d","-v","threadtime").decode("utf8","replace")
    patterns=r"GL_INVALID|GL_OUT_OF_MEMORY|EGL_BAD_ALLOC|EGL_BAD_MATCH|framebuffer.*(incomplete|failed)"
    gl_errors=[line for line in logs.splitlines() if re.search(patterns,line,re.I) and any(re.search(r"\s"+re.escape(z)+r"\s",line) for z in pid)]
    return {"resolution":[w,h],"density":density,"coldSamples":cold,
        "coldFirstObservedHomeMs":stats([x["firstObservedHomeMs"] for x in cold]),
        "coldAmTotalTimeMs":stats([x["amTotalTimeMs"] for x in cold if x["amTotalTimeMs"] is not None]),
        "idleBefore":idle0,"idleAfter12sec":idle1,"idleNativePresentations":idle,
        "dpad":dpad,"nativeBurst":burst,"burstHostDurationMs":round(burst_duration,2),
        "afterDpad":pss_burst,"afterPreview":pss_preview,"afterFixtureReturn":pss_return,
        "rendererReport":gl_lines,"actualEs2Reported":any("OpenGL ES 2." in x for x in gl_lines),
        "currentProcessGlErrors":gl_errors[:40],"gfxinfoRawSaved":True,
        "gfxinfoUsedForNativeFps":False}
def main():
    req(shell("getprop","ro.kernel.qemu")=="1","Disposable AVD only")
    bt=Path(os.environ["ANDROID_HOME"])/"build-tools/35.0.0"
    req(APK.stat().st_size==EXPECTED_SIZE and hashlib.sha256(APK.read_bytes()).hexdigest()==EXPECTED_SHA,"Wrong exact APK")
    sig=run(bt/"apksigner","verify","--print-certs",APK).decode()
    req("Signer #1 certificate SHA-256 digest: "+CERT in sig,"Wrong signer")
    req("package: name='"+PKG+"' versionCode='"+VERSION+"'" in run(bt/"aapt","dump","badging",APK).decode(),"Wrong package/version")
    # Offline fixture: disable network before first launcher start.
    for cmd in [("svc","wifi","disable"),("svc","data","disable"),("cmd","connectivity","airplane-mode","enable")]:
        try:shell(*cmd)
        except sp.CalledProcessError:pass
    time.sleep(2);net=shell("dumpsys","connectivity")
    offline=bool(re.search(r"Active default network:\s*(?:null|none)",net,re.I))
    (OUT/"offline-status.txt").write_text("\n".join(x for x in net.splitlines() if "Active default network" in x))
    req(offline,"Could not verify offline disposable network; refuse non-deterministic provider requests")
    req("Success" in run("adb","install",FIX).decode(),"Fixture install failed")
    req("Success" in run("adb","install",APK).decode(),"Exact APK install failed")
    launch();frame("baseline-first-start",5,(1280,720));key("BACK",2);frame("baseline-home")
    result={"package":PKG,"versionCode":int(VERSION),"candidate":EXPECTED_SHA,"size":EXPECTED_SIZE,"signer":CERT,"offlineVerified":offline,
        "emulatorOnly":True,"cpuRamConfig":"2 vCPU/3072MB","adbHostObservedLatencyNotPhysical":True,"gfxinfoNativeFpsNotClaimed":True,
        "androidRelease":shell("getprop","ro.build.version.release"),"api":shell("getprop","ro.build.version.sdk"),"resolutions":{}}
    for w,h,d in [(1280,720,160),(1920,1080,240)]:
        result["resolutions"][str(h)]=perf_resolution(w,h,d)
        (OUT/"code27-perf-result.json").write_text(json.dumps(result,indent=2))
    if os.environ.get("GRAPHICS")=="es2-request":
        req(all(x["actualEs2Reported"] for x in result["resolutions"].values()),"Requested ES2 not actually reported")
    print(json.dumps(result,indent=2))
if __name__=="__main__":
    try:main()
    except Exception:
        try:frame("failure")
        except Exception:pass
        (OUT/"failure-activities.txt").write_text(shell("dumpsys","activity","activities"))
        raise
