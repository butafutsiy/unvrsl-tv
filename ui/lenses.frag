#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform sampler2D field;
uniform sampler2D veilMap;
// All geometry is in launcher units (one ninth of the screen height).
uniform vec4 box;
uniform float shift;
uniform vec4 material; // mode: veil, button, power, clock, tab; focus, light x/y
const vec2 extent = vec2(5.6,6.4);

vec3 sampleGlass(vec2 p, float lod, float spread) {
    vec2 t = (p + vec2(shift, 0.)) / extent;
    vec2 r = spread / extent;
    vec3 c = textureLod(field,t,lod).rgb * 0.32;
    c += 0.17 * (textureLod(field,t+r,lod).rgb + textureLod(field,t-r,lod).rgb
        + textureLod(field,t+vec2(r.x,-r.y),lod).rgb + textureLod(field,t+vec2(-r.x,r.y),lod).rgb);
    return c;
}

// Use the very same blurred colour behind partially covered edge pixels.
// Mixing with the sharp wallpaper here leaves a dark, jagged outline.
vec4 veilAt(vec2 pos) {
    float veil = smoothstep(0.,1.62,pos.x)*(1.-smoothstep(4.79,6.38,pos.y));
    vec3 ambient = sampleGlass(pos,3.55,0.19);
    vec3 shade = ambient * (0.72 - 0.19*smoothstep(0.1,0.85,dot(ambient,vec3(.25,.65,.1))));
    return vec4(shade,veil*0.98);
}

void main() {
    vec2 pos = box.xy + uv*box.zw;
    if (material.x < -0.5) {
        vec3 shade = texture(veilMap,uv + vec2(shift/extent.x,0.)).rgb;
        float veil = smoothstep(0.,1.62,pos.x)*(1.-smoothstep(4.79,6.38,pos.y));
        color = vec4(shade,veil*0.98);
        return;
    }
    if (material.x < 0.5) {
        color = veilAt(pos);
        return;
    }
    bool clockFace = material.x == 3.;
    bool power = material.x == 2.;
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
    float depth = min(0.164,box.w*0.214);
    float bevel = 1.-smoothstep(0.,depth,d);
    float lip = 1.-smoothstep(0.,aa*1.65,d);
    float focus = material.y;
    // Differential refraction at the lip, gentler magnification in the core.
    vec2 bent = pos - local*0.048 - normal*bevel*(0.78+0.22*focus)*depth;
    float blur = clockFace ? 1.65 : 3.17;
    vec3 c = sampleGlass(bent,blur-1.42*bevel,(clockFace ? .052 : .125)*(1.-0.68*bevel));

    float lum = dot(c,vec3(.213,.715,.072));
    float bright = smoothstep(0.065,0.84,lum);
    float lift = clockFace ? mix(.105,.015,bright) : mix(.13,.072,bright);
    c = mix(vec3(lum),c,clockFace ? 1.18 : 0.86);
    c = c * (1.-(clockFace ? .22 : .43)*bright) + lift;
    c += 0.029*(0.62-uv.y);
    // Only the bevel and lip receive directional light. The flat centre
    // still uses the same five refraction samples, tint and magnification.
    if (bevel > 0. || lip > 0.) {
        vec2 incident = normalize(vec2(-0.56,-0.87)+0.085*(material.zw-pos));
        float light = dot(normal,incident);
        c += bevel*(light*.047 - .012 + .02*focus);
        float glint = pow(abs(light),5.);
        if (lip > 0.) {
            vec3 reflection = textureLod(field,(pos + vec2(shift, 0.) + normal*depth*0.65)/extent,0.7).rgb;
            c += lip*((.055+.25*glint)*(.78+.36*light) + reflection*.18);
        }
        c += (1.-lip)*bevel*glint*.054;
    }
    if (material.x==4.) c = mix(c,vec3(1.),.36);
    if (clockFace) c = mix(c,vec3(0.985),focus*.89);
    color = vec4(clamp(c,0.,1.),1.);
    if (clockFace) color.a=coverage;
    else if (coverage<1.) color=mix(veilAt(pos),color,coverage);
}
