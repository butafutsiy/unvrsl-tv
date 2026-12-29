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
        vec2 axis = vec2(0.6820 * layer.w, 0.73135);
        rgb = mix(tint.rgb, lower, clamp(dot(axis,p)/(axis.x+axis.y),0.0,1.0));
    }
    if (tint.a > 0.0) rgb = mix(rgb, texture2D(artwork, coord).rgb, tint.a);
    return mix(rgb, vec3(16.,14.,18.)/255., layer.z*(187./255.));
}

void main() {
    vec2 axis = vec2(panel.x, 1.0);
    vec2 side = min(uv, 1.0-uv) * axis;
#ifdef FROST_WIDGET
    const float cardMode=1.0;
    const bool subtle=false;
    const bool sidePanel=false;
#else
    float cardMode=step(0.5,widgetMode);
    bool subtle=widgetMode>2.5 && widgetMode<3.5;
    bool sidePanel=widgetMode>3.5;
#endif
    float r = mix((184.0 * 0.24 + 23.0) / 230.0,0.24,cardMode);
    if (sidePanel) r=.039;
    float n = mix(2.32,2.54,cardMode);
    vec2 q = max(1.0-side/r, 0.0);
    float d = min(side.x, side.y);
    vec2 normal = side.x < side.y ? vec2(1.,0.) : vec2(0.,1.);
    if (min(q.x,q.y) > 0.0) {
        vec2 grad = pow(q, vec2(n - 1.0));
        float norm = pow(dot(grad,q), 1.0/n);
        normal = grad / max(length(grad), 0.0001);
        d = r*(1.0-norm)*pow(norm,n-1.0)/max(length(grad),0.0001);
    }
    normal *= sign(0.5-uv);
    float coverage = smoothstep(0.0,1.0/194.0,d);
    // Flat clear core, then a curved lip that folds the background back
    // towards the centre. The light moves independently of the refraction.
    if (sidePanel) d*=4.0;
    float slope = max(0.0, 1.0-max(d,0.0)/0.145);
    float bend = slope*slope;
    vec2 pixel = crop.zw / axis;
    if (sidePanel) pixel*=.25;
    vec2 p = crop.xy + uv*crop.zw + normal*pixel*(0.183*bend)*(subtle?0.55:1.0);
    vec3 sampleColor=scene(p);
#ifdef FROST_WIDGET
    {
        vec2 delta=pixel*0.055;
        sampleColor=sampleColor*0.36+(scene(p+vec2(delta.x,0.0))+
            scene(p-vec2(delta.x,0.0))+scene(p+vec2(0.0,delta.y))+
            scene(p-vec2(0.0,delta.y)))*0.16;
    }
#endif
    if (sidePanel) {
        vec2 delta=pixel*.055;
        sampleColor=sampleColor*.36+(scene(p+vec2(delta.x,0.))+
            scene(p-vec2(delta.x,0.))+scene(p+vec2(0.,delta.y))+
            scene(p-vec2(0.,delta.y)))*.16;
    }
    vec3 color=sampleColor;
    // The widget surface transmits the same real wallpaper as the Dock.
    color = color*0.945 + vec3(0.029,0.034,0.041);
    if (d < 0.145) {
        float dx = panel.y-uv.x;
        float focus = exp2(-86.0*dx*dx)*(1.0-panel.z);
        vec2 light = normalize(vec2(dx+0.20,0.48+0.22*panel.w));
        float facing = dot(normal,light);
        float spec = facing*facing;
        spec *= spec;
        float rim = 1.0-smoothstep(0.002,0.012,d);
        // A single highlight fades inward from the silhouette. An offset
        // highlight or shadow forms a second outline on uniform wallpaper.
        color += bend*(0.042+0.039*facing+0.065*focus);
        color += rim*(0.13+0.28*spec+0.19*focus)*(0.8+0.2*facing);
    }
    float alpha=coverage*(0.68+0.32*slope);
#ifdef FROST_WIDGET
    alpha=coverage*(0.86+0.14*slope);
#endif
    if(subtle) {color=mix(sampleColor,color,0.64);alpha*=0.72;}
    gl_FragColor = vec4(clamp(color,0.0,1.0),alpha);
}
