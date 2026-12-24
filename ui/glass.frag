// Included by backdrop.frag. Use the same scene coordinates for the
// clear core and the refracted edge, even during video and wallpaper zoom.
#include "liquid-glass.glsl"
uniform vec4 crop;
uniform vec4 panel;
uniform float widgetMode; // 0 original dock; 1 legible real backdrop widget material

vec4 dockGlass() {
    // Same G2 superellipse as corners::dock. Distances are in panel heights.
    float r = mix((184. * 0.24 + 23.) / 230., .24, widgetMode);
    float n = mix(2.32, 2.54, widgetMode);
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
    float slope = glassSlope(d);
    vec2 scale = crop.zw / vec2(panel.x, 1.);
    vec2 p = crop.xy + uv * crop.zw + normal * scale * glassOffset(slope);
    vec3 sampleColor=backgroundAt(p);
    if (widgetMode > .5) {
        float lum=dot(sampleColor,vec3(.2126,.7152,.0722));
        // Preserve the actual sampled color/refraction; attenuate only enough
        // to keep a white TV label readable against snow or bright custom art.
        sampleColor *= mix(.86,.43,smoothstep(.12,.82,lum));
    }
    vec4 result=liquidGlass(sampleColor, normal, d, slope, coverage,
                       panel.y - uv.x, panel.w, 1.-panel.z);
    if (widgetMode > .5) result.a=coverage*(.94+.06*slope);
    return result;
}
