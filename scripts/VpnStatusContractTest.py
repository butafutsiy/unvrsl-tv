"""Source contract complements native OCR: all surfaces must bind the real state."""
from pathlib import Path
root=Path(__file__).resolve().parents[1]
launcher=(root/"ui/launcher.slint").read_text()
widgets=(root/"ui/widgets.slint").read_text()
runtime=(root/"src/android.rs").read_text()
snapshot=(root/"src/android/widgets.rs").read_text()
quick=(root/"app/src/main/java/com/altvos/QuickControls.java").read_text()
assert launcher.count("vpn-status:root.vpn-status;")==4, "Unbound Dock/Apps/Widget/Controls VPN status"
assert "app:root.applications[parent.first+j];\n            vpn-status:root.vpn-status;" in launcher
assert 'Text { text:"VPN · "+root.vpn-status;' in launcher
assert "copy:root.vpn-status;" in widgets and 'card.value=="Активен"' not in widgets
assert 'rows.iter().find(|r|r.id=="vpn")' in snapshot and 'ui.set_vpn_status(vpn.value.clone())' in snapshot
assert "ui.get_vpn_placement()!=0" in runtime and "s.library||ui.get_desktop_layout()==3" in runtime
assert 'actualVpnObservation()' in quick and 'VpnTilePolicy.status(observed,configuredVpnRoute())' in quick
for legacy in ('"Не виден"','"Не обнаружен"'):
    assert legacy not in quick and legacy not in launcher and legacy not in widgets, "Legacy fallback leaked onto a surface"
print("VPN single-source visual status, catalogue polling and canonical wording contract passed")
