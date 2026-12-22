#version 300 es
#ifdef VIDEO
#extension GL_OES_EGL_image_external_essl3 : require
uniform highp samplerExternalOES movie;
uniform highp mat4 transform;
uniform bool playing;
#endif
precision highp float;
uniform sampler2D artwork;
uniform sampler2D poster;
uniform vec4 region; // cropped origin and size in launcher units, zero for full scene
uniform vec4 card;
uniform sampler2D softArtwork;
uniform vec3 lower;
uniform float entrance;
uniform float wallDim;
uniform vec4 scene; // animated tint and artwork opacity
uniform vec4 layer; // top, signed height, blur mix, grid dimming
in vec2 uv;
out vec4 color;

void main() {
    vec2 p = vec2(uv.x, layer.x + uv.y * layer.y);
    // Mirror the outer strips as the artwork expands, including in the dock capture.
    vec2 point = region.xy + uv*region.zw;
    if (region.z>0.) p = point/vec2(16.,9.);
    if (entrance < 1.) {
        p = (p - 0.5) / mix(0.76, 1., entrance) + 0.5;
        p = 1. - abs(1. - abs(p));
    }
    vec3 rgb = mix(scene.rgb, lower, smoothstep(0., 1., 0.60*p.x + 0.68*p.y));
    if (scene.a > 0.) {
        vec3 art = texture(artwork, p).rgb;
        // A positive layer height denotes the offscreen Dock strip. Keep the
        // former diffusion inside the glass, never in the window or clock.
        if (layer.y > 0.) {
            float frost = clamp((p.y * 1080. - 717.5) / 82., 0., 1.);
            art = mix(art, texture(softArtwork, p).rgb, frost);
        }
        rgb = mix(rgb, art, scene.a);
        if (layer.z > 0.) rgb = mix(rgb, texture(softArtwork, p).rgb, layer.z);
        rgb *= 1. - wallDim;
    }
#ifdef VIDEO
    if (playing) rgb = texture(movie, (transform*vec4(p.x,1.-p.y,0.,1.)).xy).rgb;
#endif
    if (region.z>0. && card.z>0.) {
        vec2 local = point-card.xy;
        vec2 q = abs(local-card.zw*.5)-card.zw*.5+.20;
        float dist = length(max(q,0.))-.20;
        vec2 t = local/card.zw;
        vec3 art = texture(poster,t).rgb;
        rgb = mix(rgb,art,1.-smoothstep(-.012,.012,dist));
    }
    color = vec4(mix(rgb, vec3(16.,14.,18.)/255., layer.w * (187./255.)), 1.);
}
