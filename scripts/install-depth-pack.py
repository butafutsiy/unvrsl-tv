#!/usr/bin/env python3
"""Install the exact UNVRSL Depth 2.0 ZIP into the checkout before building."""
import hashlib
import pathlib
import re
import sys
import zipfile

root = pathlib.Path(__file__).resolve().parents[1]
prefix = "app/src/main/assets/depth_wallpapers_v2/"
source = root / "app/src/main/java/com/gathin/tvhome/DepthPackImport.java"
expected = dict(re.findall(r'm\.put\("([^"]+)","([a-f0-9]{64})"\)', source.read_text()))
if len(expected) != 21 or len(sys.argv) != 2:
    raise SystemExit("Usage: python3 scripts/install-depth-pack.py UNVRSL_Depth_2.0.zip")
files = {}
with zipfile.ZipFile(sys.argv[1]) as archive:
    entries = archive.infolist()
    if len(entries) > 32 or sum(e.file_size for e in entries) > 8 * 1024 * 1024:
        raise SystemExit("Invalid archive size")
    for entry in entries:
        name = entry.filename
        if name == "DEPTH2_IMPORT.md":
            continue
        if not name.startswith(prefix):
            raise SystemExit(f"Unknown path: {name}")
        relative = name[len(prefix):]
        if relative not in expected or relative in files:
            raise SystemExit(f"Unknown or duplicate entry: {name}")
        data = archive.read(entry)
        if hashlib.sha256(data).hexdigest() != expected[relative]:
            raise SystemExit(f"Invalid checksum: {name}")
        files[relative] = data
if files.keys() != expected.keys():
    raise SystemExit("Incomplete collection")
target = root / prefix
target.mkdir(parents=True, exist_ok=True)
for name, data in files.items():
    (target / name).write_bytes(data)
print(f"Verified and installed {len(files)} files in {target}")
