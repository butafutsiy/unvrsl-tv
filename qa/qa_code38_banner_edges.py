"""Native test for mismatched aspect banners with real edge colors and an unrelated logo accent."""
from pathlib import Path
import json, tempfile, statistics
from PIL import Image, ImageDraw
from qa_code37_visual import Fixture, _profile, _size, _mk_fixture

COLORS=[
    ((248,248,246),(229,230,230),(255,5,18)),  # white/red YouTube-like palette
    ((34,37,44),(19,21,29),(247,9,124)),      # dark/pink
    ((38,91,130),(24,71,110),(20,218,246)),   # blue/cyan
]
def artwork(w,h,top,bottom,accent):
    im=Image.new("RGB",(w,h),top)
    d=ImageDraw.Draw(im)
    d.rectangle((0,h//2,w-1,h-1),fill=bottom)
    d.rectangle((round(w*.16),round(h*.36),round(w*.84),round(h*.64)),fill=accent)
    return im

def stats(image,rect,colors):
    u=image.height/9
    x,y,w,h=rect
    crop=image.crop(tuple(round(v*u) for v in (x,y,x+w,y+h))).convert("RGB")
    W,H=crop.size
    def pixels(xl,yt,xr,yb):
        return list(crop.crop((round(W*xl),round(H*yt),round(W*xr),round(H*yb))).getdata())
    def median(p):return [statistics.median([v[i] for v in p]) for i in range(3)]
    def distance(a,b):return max(abs(x-y) for x,y in zip(a,b))
    top,bottom,accent=colors
    # Both outer bands are outside the original content at 420:180 fitted
    # into a 5:3 tile; the inner regions are the same background inside it.
    bands={
        "topOuter":pixels(.30,.065,.70,.105),
        "topInner":pixels(.30,.19,.70,.25),
        "bottomInner":pixels(.30,.75,.70,.81),
        "bottomOuter":pixels(.30,.895,.70,.935),
    }
    values={k:median(v) for k,v in bands.items()}
    error=max(distance(values[k],top if k.startswith("top") else bottom) for k in values)
    seam=max(distance(values["topOuter"],values["topInner"]),
             distance(values["bottomOuter"],values["bottomInner"]))
    accent_in_bands=sum(distance(p,accent)<38 for band in bands.values() for p in band)
    center=pixels(.30,.44,.70,.56)
    logo=sum(distance(p,accent)<38 for p in center)
    return {"bands":values,"expectedTop":top,"expectedBottom":bottom,"expectedLogo":accent,
            "maxExpectedRGBError":error,"maxAdjacentRGBSeam":seam,"accentInBands":accent_in_bands,
            "logoMarkerPixels":logo}

def verify_edge_banners(q):
    f=Fixture(q)
    packages=("qa.unvrsl.edge.white","qa.unvrsl.edge.dark","qa.unvrsl.edge.blue")
    report={}
    try:
        with tempfile.TemporaryDirectory(prefix="code38-banner-edge-") as work:
            for i,pkg in enumerate(packages):
                _mk_fixture(q,Path(work)/str(i),pkg,420,180,artwork(420,180,*COLORS[i]))
            dash,launcher=_profile(favorites="\n".join(packages),layout=3)
            launcher["order"]="\n".join(packages)
            for w,h in ((1280,720),(1920,1080)):
                res=(w,h);tag=f"{w}x{h}";_size(q,w,h);f.apply(dash=dash,launcher=launcher)
                im=q["frame"](f"38-banner-edges-dock-apps-{tag}",6,res)
                width=250/120;height=150/120;step=298/120
                dock_x=(16-step*(len(packages)-1)-width)/2;dock_y=9-203/120-height/2
                app_x=(16-10.36)/2
                boxes={
                    "dock":[(dock_x+i*step,dock_y,width,height) for i in range(len(packages))],
                    "apps-desktop":[(app_x+i*2.10,2.40,1.96,1.176) for i in range(len(packages))],
                }
                report[tag]={}
                for view,rects in boxes.items():
                    records=[stats(im,rect,COLORS[i]) for i,rect in enumerate(rects)]
                    report[tag][view]=records
                    (Path(q["OUT"])/"38-banner-edge-colors.json").write_text(json.dumps(report,indent=2))
                    for i,r in enumerate(records):
                        q["req"](r["maxExpectedRGBError"]<=24,f"{view}/{tag}/{i}: wrong banner edge color {r}")
                        q["req"](r["maxAdjacentRGBSeam"]<=12,f"{view}/{tag}/{i}: visible top/bottom seam {r}")
                        q["req"](r["accentInBands"]==0,f"{view}/{tag}/{i}: logo color leaked into edge {r}")
                        q["req"](r["logoMarkerPixels"]>=30,f"{view}/{tag}/{i}: complete contained logo missing {r}")
    finally:
        for p in packages:
            try:q["run"]("adb","uninstall",p)
            except Exception:pass
        _size(q,1280,720);f.restore()
