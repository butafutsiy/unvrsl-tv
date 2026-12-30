#version 100
#ifdef GL_FRAGMENT_PRECISION_HIGH
precision highp float;
#else
precision mediump float;
#endif
varying mediump vec2 uv;
uniform sampler2D field;
uniform vec4 rect;
uniform vec4 light; // focus centre, slide offset, shape (-1 clear, 0 veil, 1 capsule, 2 power, 3 list capsule)
const vec2 extent = vec2(5.6,6.4);
vec3 controlWallpaper(vec2 p) {return texture2D(field,(p*vec2(16.,9.)+vec2(light.z,0.))/extent,0.).rgb;}
#define HOME_SAMPLE controlWallpaper
#define material homeMaterial
#include "home-glass.glsl"
#undef material
#undef HOME_SAMPLE

vec4 veil(vec2 pos, vec2 point) {
    float fade = smoothstep(0.,1.62,pos.x)*(1.-smoothstep(4.86,6.38,pos.y));
    vec3 ambient = texture2D(field,point/extent,4.6).rgb;
    float bright=smoothstep(.42,.86,dot(ambient,vec3(.2126,.7152,.0722)));
    return vec4(ambient*mix(.48,.34,bright)+vec3(.012,.017,.024),fade*0.88);
}

void main() {
    vec2 pos = rect.xy+uv*rect.zw;
    vec2 point = pos+vec2(light.z,0.);
    if (light.w<-.5) {
        gl_FragColor = vec4(0.);
        return;
    }
    if (light.w<0.5) {
        gl_FragColor = veil(pos,point);
        return;
    }
    if (light.w==1. || light.w==3.) {
        gl_FragColor=homeGlass(uv,rect/vec4(16.,9.,16.,9.),rect.z/rect.w,6.);
        return;
    }
    vec2 halfSize = rect.zw*0.5;
    float radius = halfSize.y*(light.w==2.0 ? 0.60 : 1.0);
    vec2 local = (uv-0.5)*rect.zw;
    vec2 q = abs(local)-halfSize+radius;
    vec2 v = max(q,0.);
    float dist = length(v);
    vec2 normal = dist>0.0001 ? v/dist : step(q.yx,q.xy);
    if (light.w==2.0 && dist>0.001) {
        vec2 g = pow(v/radius,vec2(1.45));
        dist = radius*pow(dot(g,v/radius),1./2.45);
        normal = g/max(length(g),0.0001);
    }
    normal *= sign(local);
    float d = radius-dist-min(max(q.x,q.y),0.);
    // A unit is 100 texels. Blend a 1.5 texel edge into the underlying veil.
    const float aa = .0075;
    if (d < -aa) discard;
    float bevel = 1.-smoothstep(0.,min(.125,rect.w*.17),d);
    vec2 bent = point-local*.044-normal*bevel*.102;
    vec3 transmitted = texture2D(field,bent/extent,2.4-2.2*bevel).rgb;
    // Keep detail near the edge and reserve contrast for white labels.
    float luma = dot(transmitted,vec3(.213,.715,.072));
    vec3 c = mix(vec3(luma),transmitted,.92)*(.80-.40*smoothstep(.15,.83,luma));
    c += vec3(.105,.116,.13)+.026*(.5-uv.y);
    c *= mix(1.,.80,smoothstep(.42,.86,luma));
    vec2 incident = normalize(vec2(-.54,-.84)+.105*(light.xy-pos));
    float facing = dot(normal,incident);
    float shine = facing*facing;
    shine *= shine;
    float rim = 1.-smoothstep(.002,.021,d);
    c += bevel*(.033+.056*facing)+rim*(.10+.32*shine)*(.80+.2*facing);
    // Main controls use neutral optical transmission instead of a
    // saturated cached background. The actual live wallpaper still shows
    // through the translucent centre, while the rim retains its refraction.
    bool mainCapsule = light.w>0.5 && light.w<1.5;
    float alpha = mainCapsule ? mix(.92,.66,smoothstep(0.,.125,d)) : 1.;
    if (mainCapsule) c=vec3(dot(c,vec3(.2126,.7152,.0722)));
    vec4 glass = vec4(clamp(c,0.,1.),alpha);
    if (d<aa) {
        float coverage=smoothstep(-aa,aa,d);
        if (light.w==3.0) glass=mix(veil(pos,point),glass,coverage);
        else glass.a*=coverage;
    }
    gl_FragColor = glass;
}
