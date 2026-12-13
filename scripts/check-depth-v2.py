#!/usr/bin/env python3
"""Check the optional new curated pack without requiring Pillow on the runner."""
from pathlib import Path
import hashlib, json, math, sys

root=Path(__file__).resolve().parents[1]/"app/src/main/assets/depth_wallpapers_v2"
if not root.exists():
    if "--require" in sys.argv:
        raise SystemExit("Depth 2.0 artwork pack must be bundled before OTA publishing")
    print("Depth 2.0 artwork pack not bundled; legacy pack remains available")
    raise SystemExit(0)

def dimensions(data):
    assert data[:4]==b"RIFF" and data[8:12]==b"WEBP"
    offset=12
    while offset+8<=len(data):
        kind=data[offset:offset+4]
        n=int.from_bytes(data[offset+4:offset+8],"little")
        p=data[offset+8:offset+8+n]
        if kind==b"VP8X":
            return int.from_bytes(p[4:7],"little")+1,int.from_bytes(p[7:10],"little")+1
        if kind==b"VP8 ":
            assert p[3:6]==b"\x9d\x01\x2a"
            return int.from_bytes(p[6:8],"little")&0x3fff,int.from_bytes(p[8:10],"little")&0x3fff
        if kind==b"VP8L":
            assert p[0]==0x2f
            bits=int.from_bytes(p[1:5],"little")
            return (bits&0x3fff)+1,((bits>>14)&0x3fff)+1
        offset+=8+n+(n%2)
    raise ValueError("Missing WebP image")

catalog=json.loads((root/"catalog.json").read_text())
items=catalog["items"]
assert catalog["version"]==2 and len(items)==10
assert len(list(root.glob("*.webp")))==10
assert len({x["id"] for x in items})==10
for item in items:
    name=item["id"]
    assert item["image"]==name+".webp" and item["mask"]==name+".webp.line"
    data=(root/item["image"]).read_bytes()
    assert hashlib.sha256(data).hexdigest()==item["sha256"],name
    assert dimensions(data)==(3840,2160),name
    line=list(map(float,(root/item["mask"]).read_text().strip().split(",")))
    assert len(line)==193 and all(math.isfinite(x) and 0<=x<=1 for x in line),name
    print(name,"3840x2160, mask and SHA-256 verified")
