#!/usr/bin/env python3
"""Verify the bundled indexed PNGs and their matching normalized skyline profiles."""
from pathlib import Path
import math
import struct
import zlib

root = Path(__file__).resolve().parents[1] / "app/src/main/assets/depth_wallpapers"
files = sorted(root.glob("*.png"))
assert len(files) == 10, "Expected ten curated wallpapers"
assert len(list(root.glob("*.png.line"))) == len(files), "Missing skyline profiles"
for path in files:
    data = path.read_bytes()
    assert data[:8] == b"\x89PNG\r\n\x1a\n", path
    offset = 8
    compressed = bytearray()
    palette_size = 0
    size = None
    while offset + 12 <= len(data):
        length, kind = struct.unpack_from(">I4s", data, offset)
        payload = data[offset + 8:offset + 8 + length]
        crc, = struct.unpack_from(">I", data, offset + 8 + length)
        assert zlib.crc32(kind + payload) == crc, (path, kind, "CRC")
        if kind == b"IHDR":
            size = struct.unpack(">IIBBBBB", payload)
        elif kind == b"PLTE":
            palette_size = len(payload) // 3
        elif kind == b"IDAT":
            compressed.extend(payload)
        offset += length + 12
    assert size == (1920, 1080, 8, 3, 0, 0, 0), (path, size)
    assert palette_size == 224, path
    raw = zlib.decompress(compressed)
    width, height = size[:2]
    stride = width + 1
    assert len(raw) == stride * height, path
    assert all(raw[y * stride] == 0 for y in range(height)), path
    assert max(raw) < palette_size, path
    skyline = [float(s) for s in Path(str(path) + ".line").read_text().strip().split(",")]
    assert len(skyline) == 193 and all(math.isfinite(x) and 0 <= x <= 1 for x in skyline), path
    worst = 0
    for i, mask in enumerate(skyline):
        x = round(i * (width - 1) / (len(skyline) - 1))
        ridge = next((y for y in range(height) if raw[y * stride + x + 1] >= 64), height)
        worst = max(worst, abs(ridge - height * mask))
    assert worst <= 1.1, (path, "skyline mismatch in pixels", worst)
    print(f"{path.name}: {width}x{height}, skyline max error {worst:.2f} px")
