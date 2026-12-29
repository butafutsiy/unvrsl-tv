// Included by backdrop.frag. Use the same scene coordinates for the
// clear core and the refracted edge, even during video and wallpaper zoom.
#include "liquid-glass.glsl"
uniform vec4 crop;
uniform vec4 panel;
uniform float widgetMode; // 0 Dock/Tray; 1 clear widget; 2 frosted; 3 subtle

vec4 dockGlass() {
    // Same G2 superellipse as corners::dock. Distances are in panel heights.
#ifdef FROST_WIDGET
    const float cardMode=1.;
    const bool subtle=false;
    const bool sidePanel=false;
#else
    float cardMode = step(.5,widgetMode);
    bool subtle = widgetMode > 2.5 && widgetMode < 3.5;
    bool sidePanel = widgetMode > 3.5;
#endif
    float r = mix((184. * 0.24 + 23.) / 230., .24, cardMode);
    if (sidePanel) r = .039;
    float n = mix(2.32, 2.54, cardMode);
    vec2 side = min(uv, 1. - uv) * vec2(panel.x, 1.);
    vec2 q = max(1. - side / r, 0.);
    float d = min(side.x, side.y);
    vec2 normal = side.x < side.y ? vec2(1.,0.) : vec2(0.,1.);
    if (min(q.x,q.y) > 0.) {
        vec2 grad = pow(q, vec2(n - 1.));
        normal = normalize(grad);
        float norm = pow(dot(grad,q), 1./n);
        d = r * (1. - norm) * pow(norm, n - 1.) / max(length(grad), 1e-8);
    }
    normal *= sign(0.5 - uv);
    float aa = max(fwidth(d), 0.0001);
    float coverage = smoothstep(-0.5*aa, 0.5*aa, d);
    float materialDepth = sidePanel ? d*4. : d;
    float slope = glassSlope(materialDepth);
    vec2 scale = crop.zw / vec2(panel.x, 1.);
    if (sidePanel) scale *= .25;
    vec2 p = crop.xy + uv * crop.zw + normal * scale * glassOffset(slope) * (subtle ? .55 : 1.);
    vec3 sampleColor=backgroundAt(p);
#ifdef FROST_WIDGET
    {
        // Bounded four-neighbour real backdrop taps: no intermediate FBO,
        // new texture, or CPU image/readback. Radius follows card height.
        vec2 delta=scale*.055;
        sampleColor=sampleColor*.36+(backgroundAt(p+vec2(delta.x,0.))+
            backgroundAt(p-vec2(delta.x,0.))+backgroundAt(p+vec2(0.,delta.y))+
            backgroundAt(p-vec2(0.,delta.y)))*.16;
    }
#endif
    if (sidePanel) {
        vec2 delta=scale*.055;
        sampleColor=sampleColor*.36+(backgroundAt(p+vec2(delta.x,0.))+
            backgroundAt(p-vec2(delta.x,0.))+backgroundAt(p+vec2(0.,delta.y))+
            backgroundAt(p-vec2(0.,delta.y)))*.16;
    }
    // Widgets use the identical native Dock transmission, refraction and rim.
    // Label ink is adaptive outside the shader; never darken the actual art.
    vec4 result=liquidGlass(sampleColor, normal, materialDepth, slope, coverage,
                       panel.y - uv.x, panel.w, 1.-panel.z);
#ifdef FROST_WIDGET
    result.a=coverage*(.86+.14*slope);
#endif
    if(subtle) {
        result.rgb=mix(sampleColor,result.rgb,.64);
        result.a*=.72;
    }
    return result;
}
