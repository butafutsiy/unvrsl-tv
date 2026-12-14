#!/usr/bin/env python3
"""Build a minimal, isolated UNVRSL preview from unmodified tvOS Launcher v2.5.0 plus VPN."""
import pathlib, subprocess, sys
root = pathlib.Path(sys.argv[1]).resolve()
pin = "0a34db2beb0d2528d6aa6fb2f6b99c9fc66e70a5"
assert subprocess.check_output(["git","-C",str(root),"rev-parse","HEAD"], text=True).strip() == pin
java = root / "src/com/techgenius/tvoslauncher"
def change(path, old, new):
    s = path.read_text(encoding="utf-8")
    if s.count(old) != 1:
        raise SystemExit(f"Upstream patch anchor changed: {path.name}: {old[:90]}")
    path.write_text(s.replace(old,new,1),encoding="utf-8")
panel = java / "ControlPanelOverlay.java"
change(panel, '        if (isItemEnabled(c, ITEM_BLUETOOTH)) {',
'''        if (isItemEnabled(c, ITEM_VPN)) {
            capsules.add(new CapsuleSpec("vpn", "VPN", () -> VpnQuick.status(c), v -> {
                if (!VpnQuick.toggle(c)) {
                    dismissAll(c);
                    VpnQuick.openClient(c);
                }
            }, v -> {
                dismissAll(c);
                VpnQuick.openClient(c);
                return true;
            }, false));
        }
        if (isItemEnabled(c, ITEM_BLUETOOTH)) {''')
change(panel, '        for (int i = 0; i < capsules.size(); i++) {',
'''        // A ninth capsule must not push the media controls outside the TV safe area.
        if (capsules.size() > 8) cap = dp(unit, 46);
        for (int i = 0; i < capsules.size(); i++) {''')
change(panel, '    public static final String ITEM_WIFI = "wifi";',
'''    public static final String ITEM_VPN = "vpn";
    public static final String ITEM_WIFI = "wifi";''')
change(panel, '        new ControlPanelItem(ITEM_WIFI, R.string.text_wi_fi),',
'''        new ControlPanelItem(ITEM_WIFI, R.string.text_wi_fi),
        new ControlPanelItem(ITEM_VPN, R.string.unvrsl_vpn_title),''')
change(panel, '        final TextView subRef = sub;',
'''        final TextView subRef = sub;
        if ("vpn".equals(glyph) && subRef != null) VpnQuick.bind(c, t, subRef);''')
glyph = java / "Glyphs.java"
change(glyph, '            case "wifi":',
'''            case "vpn":
                path.moveTo(m, s * .12f);
                path.lineTo(s * .82f, s * .25f);
                path.lineTo(s * .79f, s * .56f);
                path.quadTo(s * .74f, s * .76f, m, s * .9f);
                path.quadTo(s * .26f, s * .76f, s * .21f, s * .56f);
                path.lineTo(s * .18f, s * .25f);
                path.close();
                c.drawPath(path, p);
                c.drawLine(s * .36f, s * .5f, s * .46f, s * .60f, p);
                c.drawLine(s * .46f, s * .60f, s * .66f, s * .40f, p);
                break;
            case "wifi":''')
(java / "VpnQuick.java").write_text((pathlib.Path(__file__).parent / "VpnQuick.java").read_text(encoding="utf-8"),encoding="utf-8")
for lang, values in {
    "values": ("Connected","Disconnected","Unavailable","Open VPN to choose a profile"),
    "values-ru": ("Подключён","Отключён","Недоступен","Откройте VPN для выбора профиля"),
}.items():
    path = root / "res" / lang / "strings.xml"
    a,b,c,d = values
    change(path, "</resources>", f'''    <string name="unvrsl_vpn_title">VPN</string>
    <string name="unvrsl_vpn_on">{a}</string>
    <string name="unvrsl_vpn_off">{b}</string>
    <string name="unvrsl_vpn_unknown">{c}</string>
    <string name="unvrsl_vpn_choose">{d}</string>
</resources>''')
# Separate package: never overwrite the existing launcher or the upstream app.
for path in [root / "AndroidManifest.xml", *root.glob("src/**/*.java"), *root.glob("res/**/*.xml")]:
    s = path.read_text(encoding="utf-8")
    new = s.replace("com.techgenius.tvoslauncher", "com.unvrsl.tv.tvos")
    if new != s: path.write_text(new,encoding="utf-8")
manifest = root / "AndroidManifest.xml"
change(manifest, 'android:label="tvOS Launcher"', 'android:label="UNVRSL TV Preview"')
# No stable OTA or original project's APK can be installed from this preview.
updater = java / "AppUpdater.java"
change(updater, '"https://api.github.com/repos/techgenius1/tvOS-Launcher/releases/latest"', '"https://api.github.com/repos/butafutsiy/unvrsl-tv/releases/tags/tvos-preview"')
# The original URL also occurs in the Javadoc, so update the actual constant separately.
change(updater, 'https://github.com/techgenius1/tvOS-Launcher/releases/latest/download/tvos-home.apk', 'https://github.com/butafutsiy/unvrsl-tv/releases/download/tvos-preview/tvos-home.apk')
change(updater, 'getBoolean(KEY_AUTO_UPDATE, true)', 'getBoolean(KEY_AUTO_UPDATE, false)')
print("Patched pinned tvOS source: VPN only; separate preview package.")
