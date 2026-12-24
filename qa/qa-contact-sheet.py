"""Compose genuine native Android QA screenshots; originals remain untouched."""
from pathlib import Path
from PIL import Image,ImageDraw,ImageFont
import sys
p=Path(sys.argv[1])
files=[
("home-initial.png","Native Home / 720p"),
("catalog-open.png","Native catalog / 720p"),
("note-visible-opt-in.png","Opt-in note preview / 720p"),
("home-1080.png","Native Home / 1080p"),
("cc-1080.png","Native Control Center / 1080p"),
("settings-1080.png","Native Settings / 1080p")]
chosen=[(p/n,l) for n,l in files if (p/n).exists()]
if not chosen:raise SystemExit(0)
W,H=960,540;cap=38;pad=24;cols=2;rows=(len(chosen)+1)//2
out=Image.new("RGB",(cols*(W+pad)+pad,rows*(H+cap+pad)+pad),(21,24,28));d=ImageDraw.Draw(out)
try:font=ImageFont.truetype("DejaVuSans.ttf",24)
except OSError:font=ImageFont.load_default()
for i,(path,label) in enumerate(chosen):
    im=Image.open(path).convert("RGB");im.thumbnail((W,H),Image.Resampling.LANCZOS)
    x=pad+(i%cols)*(W+pad);y=pad+(i//cols)*(H+cap+pad)
    d.text((x,y),label,font=font,fill=(245,245,248))
    out.paste(im,(x+(W-im.width)//2,y+cap+(H-im.height)//2))
out.save(p/"native-contact-sheet.jpg",quality=92,optimize=True)
