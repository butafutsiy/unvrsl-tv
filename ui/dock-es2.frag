#version 100
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying mediump vec2 uv;
uniform sampler2D wall;
uniform sampler2D artwork;
uniform vec4 tint;
uniform vec3 lower;
uniform vec4 crop;
uniform vec4 layer; // expansion, wall brightness (-1 for gradient), dimming, aspect
uniform vec4 panel; // aspect ratio, glint, dimming, vertical position
uniform float widgetMode;

// Sample the scene at the refracted point, without an intermediate blur pass.
vec3 scene(vec2 p) {
    vec2 coord = (p - 0.5) / layer.x + 0.5;
    vec3 rgb;
    if (layer.y >= 0.0) {
        rgb = texture2D(wall, coord).rgb * layer.y;
    } else {
        rgb = mix(tint.rgb, lower, smoothstep(0., 1., 0.60*p.x + 0.68*p.y));
    }
    if (tint.a > 0.0) rgb = mix(rgb, texture2D(artwork, coord).rgb, tint.a);
    return mix(rgb, vec3(16.,14.,18.)/255., layer.z*(187./255.));
}

#define HOME_SAMPLE scene
#include "home-glass.glsl"
void main() {
#ifdef FROST_WIDGET
    gl_FragColor=homeGlass(uv,crop,panel.x,1.);
#else
    gl_FragColor=homeGlass(uv,crop,panel.x,widgetMode);
#endif
}
