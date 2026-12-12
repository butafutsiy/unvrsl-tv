#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
javac -d "$out" tests/ParseJava.java tests/NoteServerTest.java tests/RuntimePolicyTest.java tests/VpnPolicyTest.java tests/SmartControlTest.java app/src/main/java/com/unvrsl/tv/VpnPolicy.java app/src/main/java/com/unvrsl/tv/RuntimePolicy.java app/src/main/java/com/unvrsl/tv/NoteServer.java app/src/main/java/com/unvrsl/tv/Dashboard.java app/src/main/java/com/unvrsl/tv/SmartPolicy.java
java -cp "$out" ParseJava $(find app/src/main/java -name '*.java')
java -cp "$out" com.unvrsl.tv.NoteServerTest
java -cp "$out" com.unvrsl.tv.RuntimePolicyTest
java -cp "$out" com.unvrsl.tv.VpnPolicyTest
java -cp "$out" com.unvrsl.tv.SmartControlTest
python3 - <<'PY'
from pathlib import Path
import xml.etree.ElementTree as ET
for p in Path('app/src/main').rglob('*.xml'):
    ET.parse(p)
    print('PASS: XML', p)
PY
