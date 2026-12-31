#!/usr/bin/env python3
"""Source contracts complement independent real-wallpaper screenshot checks."""
from pathlib import Path
root=Path(__file__).resolve().parents[1]
shader=(root/"ui/home-glass.glsl").read_text()
for f in ("glass.frag","dock-es2.frag"):
    code=(root/"ui"/f).read_text()
    assert '#include "home-glass.glsl"' in code and "homeGlass(uv,crop,panel.x," in code
for f in ("lenses.frag","panel-es2.frag"):
    code=(root/"ui"/f).read_text()
    assert '#include "home-glass.glsl"' in code and "homeGlass(uv," in code
assert "coverage);" in shader and "HOME_SAMPLE(pos)" in shader
assert "float depth=d*h;" in shader and "crop.w*9.0" in shader
assert "material.y" in shader and "material.x" in shader
renderer=(root/"src/android/glass.rs").read_text()
assert "material:[ui.get_glass_material() as f32,ui.get_dashboard_glass_style() as f32]" in renderer
assert 'gl.uniform_2_f32_slice(Some(&self.material),&scene.material)' in renderer
es2=(root/"src/android/glass/es2.rs").read_text()
assert es2.count('"material").as_ref(),&s.material')==2
launcher=(root/"ui/launcher.slint").read_text()
assert "if dock.visible && !(root.enable-glass && (root.glass-ready || root.es2-dock.width>0))" in launcher
assert 'width:root.unit*1.96;height:self.width*0.60' in launcher
assert "border-radius:parent.height*0.19;clip:true" in launcher
assert 'source:root.app.icon;image-fit:contain;' in launcher
assert 'root.app.banner ? cover : contain' not in launcher
java=(root/"app/src/main/java/com/altvos/LauncherActivity.java").read_text()
assert "Math.min((float)width/intrinsicW,(float)height/intrinsicH)" in java
assert "width - size * 2" not in java
dashboard=(root/"app/src/main/java/com/altvos/DashboardWidgets.java").read_text()
assert dashboard.count('row("Стиль стекла",MATERIALS[glassMaterial()]')==1
assert dashboard.count('row("Интенсивность",GLASS_STYLES[widgetGlassStyle()]')==1
mode=dashboard.index('row("Поверхности",glass?"Стекло":"Без стекла","toggle:glass")')
assert mode < dashboard.index('if(glass){',mode) < dashboard.index('row("Стиль стекла"',mode)
assert 'root.enable-glass?veil.with-alpha(density):GlassPalette.opaque' in launcher
assert 'root.glass-enabled?GlassPalette.tone(material):GlassPalette.opaque' in (root/"ui/settings.slint").read_text()
assert 'if let Some(page)=self.settings.stack.last_mut(){page.selected=index;}' in (root/"src/android/settings.rs").read_text()
assert 'glass-enabled:root.enable-glass' in launcher
settings=(root/"ui/settings.slint").read_text()
assert "Влево и вправо: изменить значение" in settings and "← →" not in settings
print("Shared optical shader, stable physical rim, opacity masking, cached material updates and contained app artwork source contracts passed.")
