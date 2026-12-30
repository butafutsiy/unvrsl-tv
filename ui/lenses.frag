#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D field;
// All geometry is in launcher units (one ninth of the screen height).
uniform vec4 box;
uniform float shift;
uniform vec4 material; // mode: controls backdrop (-1), list backdrop, button, power, clock, tab, list; focus, light x/y (list uses w for bottom)
#include "liquid-glass.glsl"
const vec2 extent = vec2(5.6,6.4);
vec3 controlWallpaper(vec2 p) {return textureLod(field,(p*vec2(16.,9.)+vec2(shift,0.))/extent,0.).rgb;}
#define HOME_SAMPLE controlWallpaper
#define material homeMaterial
#include "home-glass.glsl"
#undef material
#undef HOME_SAMPLE

// One soft footprint for the header and the controls. Both the gaps and
// the refracted button samples use the same falloff in sheet coordinates.
const float backingTransmission = .66;

// The same sampled wallpaper determines local glass transmission. Dark art
// retains the original material; bright pixels receive enough attenuation
// for the white TV labels, without a new opaque panel or a hard boundary.
float brightAmount(vec3 rgb) {
    return smoothstep(.42,.86,dot(rgb,vec3(.2126,.7152,.0722)));
}
vec3 readableTransmission(vec3 rgb) {
    return rgb*mix(1.,.44,brightAmount(rgb));
}
float backingWeight(vec2 pos,float bright) {
    bool list = material.x == 0. || material.x == 5.;
    vec2 inset = min(pos - vec2(list ? .32 : 1.,.04), vec2(5.56,list ? material.w : 5.78) - pos);
    vec2 fade = smoothstep(vec2(0.),mix(vec2(.72,.68),vec2(.50,.28),bright),inset);
    return mix(.26,.78,bright)*fade.x*fade.y;
}

void main() {
    vec2 pos = box.xy + uv*box.zw;
    if (material.x < 0.) {
        // Main controls: explicitly clear the entire target, including gaps.
        // Each lens renders its own contrast and refraction.
        color=vec4(0.);
        return;
    }
    if (material.x == 0.) {
        vec3 base=textureLod(field,(pos+vec2(shift,0.))/extent,1.5).rgb;
        float weight=backingWeight(pos,brightAmount(base));
        color=vec4(readableTransmission(base)*backingTransmission,weight);
        return;
    }
    float mode = material.x;
    if (mode == 1. || mode == 5.) {
        color=homeGlass(uv,box/vec4(16.,9.,16.,9.),box.z/box.w,6.);
        return;
    }
    bool clockFace = mode == 3.;
    bool power = mode == 2.;
    vec2 halfSize = box.zw*0.5;
    float radius = halfSize.y * (power ? 0.60 : 1.);
    vec2 local = (uv - 0.5)*box.zw;
    vec2 q = abs(local) - (halfSize - radius);
    vec2 v = max(q,0.);
    float dist = length(v);
    vec2 normal = v/max(dist,0.00001);
    if (power && dist>0.) {
        vec2 g = pow(v/radius,vec2(1.45));
        dist = radius*pow(dot(g,v/radius),1./2.45);
        normal = normalize(g);
    }
    normal *= sign(local);
    float d = radius - dist - min(max(q.x,q.y),0.);
    float aa = max(fwidth(d),0.006);
    float coverage = smoothstep(-aa*.63,aa*.63,d);
    if (coverage<=0. && !clockFace) discard;
    if (!clockFace) {
        float distanceRatio = d / box.w;
        float slope = glassSlope(distanceRatio);
        // Lens normals point outwards. Refract the softened scene in
        // the centre, retaining full-resolution highlights on the rim.
        vec2 p = pos + vec2(shift, 0.) - normal * box.w * glassOffset(slope);
        bool button = mode == 1. || mode == 5. || power;
        // Diffuse fine background detail inside the button only. Both
        // samples follow the existing mip chain. The rim stays sharp.
        float core = button ? 1. - slope : 0.;
        vec2 coord=(pos+vec2(shift,0.))/extent;
        vec3 base=textureLod(field,coord,mix(1.5,2.55,core)).rgb;
        float weight=mode==1. ? 0. : backingWeight(pos,brightAmount(base));
        float lod = button ? 2.55 * core : weight*2.5*(1.-slope);
        vec3 transmitted=readableTransmission(textureLod(field,p/extent,lod).rgb);
        transmitted *= mix(1., backingTransmission, weight);
        float dx = (material.z - pos.x) / extent.x;
        color = liquidGlass(transmitted, -normal, distanceRatio, slope,
                            coverage, dx, box.y / 9., material.y);
        if (weight > 0. || core > 0.) {
            // Filter the clear share of the background too, otherwise
            // the unfiltered wallpaper leaks through the centre. Fold
            // both contributions into one sample with the same energy.
            float diffuse = .78 * core * core;
            float filtered = (1.-weight) * diffuse;
            float alpha = (weight + filtered)*coverage;
            float energy = (weight * backingTransmission + filtered)*coverage;
            vec4 veil=vec4(readableTransmission(base)*(energy/max(alpha,.00001)),alpha);
            float behind = veil.a * (1. - color.a);
            float combined = color.a + behind;
            color = vec4((color.rgb * color.a + veil.rgb * behind) / max(combined, .00001), combined);
        }
        // Neutral, translucent main controls avoid a saturated stale
        // texture tint while preserving the live wallpaper underneath.
        // Quick lists and clock use their separate existing materials.
        if (mode == 1.) {
            color.rgb=vec3(dot(color.rgb,vec3(.2126,.7152,.0722)));
            color.a*=mix(.94,.68,core);
        }
        return;
    }
    // The standalone home clock retains its existing appearance.
    float depth = min(.125,box.w*.17);
    float bevel = 1.-smoothstep(0.,depth,d);
    float lip = 1.-smoothstep(.002,max(.021,aa*1.65),d);
    float focus = material.y;
    vec2 point = pos+vec2(shift,0.);
    vec2 bent = point-local*.044-normal*bevel*min(.102,depth)*(.9+.1*focus);
    // Mip level is explicit here. The field has 50 texels per launcher unit
    // and the sheet has 120. ES2 used an implicit derivative plus a bias.
    float lod = 1.-bevel;
    vec3 transmitted = textureLod(field,bent/extent,lod).rgb;
    float luma = dot(transmitted,vec3(.213,.715,.072));
    vec3 c = mix(vec3(luma),transmitted,.92)*(.80-.40*smoothstep(.15,.83,luma));
    c += vec3(.105,.116,.13)+.026*(.5-uv.y);
    if (bevel > 0. || lip > 0.) {
        vec2 incident = normalize(vec2(-0.56,-0.87)+0.085*(material.zw-pos));
        float light = dot(normal,incident);
        c += bevel*(light*.056 + .033 + .02*focus);
        float square = light*light;
        float glint = square*square*abs(light);
        if (lip > 0.) {
            vec3 reflection = textureLod(field,(pos + vec2(shift, 0.) + normal*depth*0.65)/extent,0.7).rgb;
            c += lip*((.10+.32*glint)*(.78+.36*light) + reflection*.18);
        }
        c += (1.-lip)*bevel*glint*.054;
    }
    c = mix(c,vec3(.62,.78,.92),focus*.16);
    color = vec4(clamp(c,0.,1.),coverage);
}
