#!/usr/bin/env bash
set -euo pipefail
# No upstream install or debloat scripts are executed. This is a source-only import.
[ ! -e app/build.gradle ] || { echo "Launcher already imported; refusing to overwrite"; exit 1; }
scratch=$(mktemp -d)
trap 'rm -rf "$scratch"' EXIT
git -C "$scratch" init -q
git -C "$scratch" remote add origin https://github.com/Gathin23/cleanyourtv.git
git -C "$scratch" fetch --depth=1 origin 1c3254d68d3f0e530de8d31e0076d179cd578ab9
test "$(git -C "$scratch" rev-parse FETCH_HEAD)" = "1c3254d68d3f0e530de8d31e0076d179cd578ab9"
git -C "$scratch" checkout --detach FETCH_HEAD -- launcher LICENSE
for item in app gradle gradlew gradlew.bat gradle.properties build.gradle settings.gradle FONT-LICENSE-OFL.txt ICONS-LICENSE-FLUENT-EMOJI.txt; do
  cp -a "$scratch/launcher/$item" .
done
cp "$scratch/LICENSE" LICENSE
chmod +x gradlew
python3 - <<'PY'
from pathlib import Path
import re
p=Path("app/build.gradle")
s=p.read_text()
s=s.replace("getOrElse('com.gathin.tvhome')", "getOrElse('com.unvrsl.tv.next')")
s=re.sub(r'versionCode\s+\d+', 'versionCode 20', s)
s=re.sub(r"versionName\s+'[^']+'", "versionName '2.0.0-alpha1'", s)
p.write_text(s)
for p in Path("app/src/main/res").glob("values*/strings.xml"):
    s=p.read_text()
    s=re.sub(r'(<string name="app_name"[^>]*>).*?(</string>)',r'\g<1>UNVRSL TV\2',s)
    s=s.replace("CleanYourTV", "UNVRSL TV")
    p.write_text(s)
p=Path("app/src/main/res/values/config.xml")
s=p.read_text()
# Keep the original engine and layout logic; select conservative built-in options.
for key,value in {"dock_glass":"true","dock_even_padding":"true","launcher_settings_button":"true","show_greeting":"false","show_home_settings_shortcut":"true","animations":"true"}.items():
    s,n=re.subn(r'(<bool name="'+key+r'">)(true|false)(</bool>)',lambda m:m[1]+value+m[3],s)
    assert n==1,key
p.write_text(s)
p=Path("app/src/main/AndroidManifest.xml")
s=p.read_text().replace('android:icon="@mipmap/ic_launcher"','android:icon="@drawable/unvrsl_icon"').replace('android:banner="@drawable/banner"','android:banner="@drawable/unvrsl_banner"')
p.write_text(s)
d=Path("app/src/main/res/drawable")
d.mkdir(exist_ok=True)
(d/"unvrsl_icon.xml").write_text('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="108dp" android:height="108dp" android:viewportWidth="108" android:viewportHeight="108"><path android:fillColor="#15171C" android:pathData="M0,0h108v108h-108z"/><path android:fillColor="#FFFFFF" android:pathData="M22,30h10v32q0,8 8,8q8,0 8,-8v-32h10v32q0,18 -18,18q-18,0 -18,-18z M62,30h25v10h-8v40h-10v-40h-7z"/></vector>')
(d/"unvrsl_banner.xml").write_text('<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="320dp" android:height="180dp" android:viewportWidth="320" android:viewportHeight="180"><path android:fillColor="#15171C" android:pathData="M0,0h320v180h-320z"/><path android:fillColor="#FFFFFF" android:pathData="M95,54h15v49q0,12 12,12q12,0 12,-12v-49h15v49q0,27 -27,27q-27,0 -27,-27z M155,54h49v15h-17v61h-15v-61h-17z"/></vector>')
PY
