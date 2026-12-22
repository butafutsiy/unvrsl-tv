#version 300 es
precision highp float;
uniform sampler2D backdrop;
uniform vec4 crop; // panel origin and size in the captured strip, top down
uniform vec4 panel; // aspect ratio, focus, grid dimming, screen Y
in vec2 uv;
out vec4 color;

void main() {
    // Same G2 superellipse as corners::dock. Distances are in panel heights.
    const float r = (184. * 0.24 + 23.) / 230.;
    const float n = 2.32;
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
    float lens = 1. - smoothstep(0., 0.106, d);
    float rim = 1. - smoothstep(0.002, 0.012, d);
    float focus = exp2(-95. * (uv.x-panel.y)*(uv.x-panel.y)) * (1. - panel.z);
    vec2 axis = crop.zw / vec2(panel.x, 1.);
    vec2 p = crop.xy + uv * crop.zw;

    // Bend inward along the surface normal. The sharp lip samples farther
    // into the scene than the softly scattering centre.
    vec2 bent = p + normal * axis * lens * (0.092 + 0.028*focus);
    vec2 offset = axis * mix(0.099, 0.034, lens);
    float lod = 2.62 - 1.38*lens;
    vec3 transmitted = textureLod(backdrop, bent, lod).rgb * 0.32;
    transmitted += 0.17 * (
        textureLod(backdrop, bent + offset, lod).rgb +
        textureLod(backdrop, bent - offset, lod).rgb +
        textureLod(backdrop, bent + vec2(offset.x,-offset.y), lod).rgb +
        textureLod(backdrop, bent + vec2(-offset.x,offset.y), lod).rgb);
    float luma = dot(transmitted, vec3(0.2126,0.7152,0.0722));
    float bright = smoothstep(0.08,0.8,luma);
    vec3 glass = mix(vec3(luma), transmitted, 1.13);
    // Retain the hue of bright artwork and lift dark areas to charcoal.
    glass *= mix(1., 1.055, bright);
    glass += mix(0.101, 0.037, bright) + 0.012 * (1. - uv.y);

    // Reflections follow both the selected tile and the moving panel.
    if (lens > 0.) {
        vec2 light = normalize(vec2(panel.y - uv.x + 0.28, 0.53 + 0.45*panel.w));
        float facing = dot(normal, light);
        float glint = pow(abs(facing), 6.);
        float sideLight = 0.5 + 0.5*facing;
        float specular = (0.065 + 0.17*glint + 0.095*focus) * (0.45 + 0.55*sideLight);
        glass += lens * (0.042*sideLight + 0.032*focus - 0.021);
        if (rim > 0.) {
            vec3 edge = textureLod(backdrop, bent + normal * axis * 0.045, 0.8).rgb;
            glass += rim * (specular + 0.19*edge);
        }
        glass -= 0.023 * lens * (1.-rim) * (1.-sideLight);
    }
    float alpha = mix(0.975, 0.944, bright) + 0.022*lens;
    color = vec4(clamp(glass,0.,1.), coverage*alpha);
}
