// Shared wallpaper-only optical surface for GLES3.
uniform vec4 crop;
uniform vec4 panel;
uniform float widgetMode;
#define HOME_SAMPLE backgroundAt
#include "home-glass.glsl"
vec4 dockGlass() {
#ifdef FROST_WIDGET
    return homeGlass(uv,crop,panel.x,1.);
#else
    return homeGlass(uv,crop,panel.x,widgetMode);
#endif
}
