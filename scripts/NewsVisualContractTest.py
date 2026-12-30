#!/usr/bin/env python3
"""Source contracts complement visual AVD checks; not a screenshot test."""
from pathlib import Path
import re
root=Path(__file__).resolve().parents[1]
widgets=(root/"ui/widgets.slint").read_text()
material=widgets.split("// A single native optical outline.",1)[1].split('if card.id=="calendar":',1)[0]
assert "card.id" not in material, "All widgets must use one glass material"
for layer in ("root.glass[i]", "parent.local-dark", "GlassPalette.rim", "parent.optical||parent.current?0px"):
    assert layer in material, "Missing shared material layer "+layer
assert "root.masks[4]" not in material and "root.masks[5]" not in material, "Duplicate widget outline"
assert not re.search(r'if card.id=="calendar"\s*\|\|\s*card.id=="media": Rectangle', widgets)
assert "root.news-artwork.width>0" in widgets
assert "source:parent.article?root.news-artwork:root.spotify-artwork" in widgets
settings=(root/"ui/settings.slint").read_text()
symbols=settings.split("property <int> symbol:",1)[1].split("if !self.size-card: Path",1)[0]
assert ':-1' not in symbols, "Settings rows must not lose the icon column"
assert 'row.action=="desktop:title" ? 17' in symbols
wall=(root/"app/src/main/java/com/altvos/DeviceSettings.java").read_text().split('case "wall":',1)[1].split('case "look":',1)[0]
for action in re.findall(r'"(wall:[a-z]+)"',wall):
    assert f'row.action=="{action}"' in symbols, "Missing wallpaper icon "+action
assert 'row.action=="toggle:shelf"' in symbols
assert 'row.action=="" ? 23' in symbols # Info rows, too.
assert 'x:root.u*0.55;' in settings
dashboard=(root/"app/src/main/java/com/altvos/DashboardWidgets.java").read_text()
news=dashboard.split('}else if(id.equals("news")){',1)[1].split('boolean apply(',1)[0]
assert news.index('"widget:source"')<news.index('"widget:news:"+i')
assert "changeSource(direction)" in dashboard
assert "newsGeneration" in dashboard and 'data_news_"+old' in dashboard
bridge=(root/"src/android/widgets.rs").read_text()
assert '(Ljava/lang/String;)[I' in bridge and '192*108' in bridge
print("News UI contracts passed: one shared glass material, complete icon column, stable source row and bounded thumbnail bridge.")
