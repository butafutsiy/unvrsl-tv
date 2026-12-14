#!/usr/bin/env python3
"""Check embedded mobile markup and JavaScript without adding runtime dependencies."""
from html.parser import HTMLParser
from pathlib import Path
import collections
import subprocess
import tempfile

class Remote(HTMLParser):
    def __init__(self):
        super().__init__()
        self.ids = []
        self.scripts = []
        self.in_script = False
        self.external_scripts = []
    def handle_starttag(self, tag, attrs):
        attrs = dict(attrs)
        if "id" in attrs:
            self.ids.append(attrs["id"])
        if tag == "script":
            self.in_script = True
            if attrs.get("src"):
                self.external_scripts.append(attrs["src"])
    def handle_endtag(self, tag):
        if tag == "script":
            self.in_script = False
    def handle_data(self, data):
        if self.in_script:
            self.scripts.append(data)

root = Path(__file__).resolve().parents[1]
p = Remote()
p.feed((root / "app/src/main/assets/unvrsl_remote.html").read_text())
duplicates = [k for k, count in collections.Counter(p.ids).items() if count > 1]
assert not duplicates, duplicates
assert not p.external_scripts, p.external_scripts
assert p.scripts, "Missing remote script"
with tempfile.TemporaryDirectory() as tmp:
    script = Path(tmp) / "remote.js"
    script.write_text("\n".join(p.scripts))
    subprocess.run(["node", "--check", str(script)], check=True)
print("Mobile remote: unique static IDs, offline scripts and JavaScript syntax validated")
