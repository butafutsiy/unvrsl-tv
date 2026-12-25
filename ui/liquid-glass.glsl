// Distances and refraction are relative to the shape's height.
// Both callers supply an inward normal and an unpremultiplied scene sample.
float glassSlope(float d) {
    return clamp(1. - d / .145, 0., 1.);
}

float glassOffset(float slope) {
    return .183 * (slope * slope);
}

vec4 liquidGlass(vec3 sampleColor, vec2 normal, float d, float slope,
                 float coverage, float dx, float top, float strength) {
    vec3 glass = sampleColor*.945 + vec3(.029,.034,.041);
    if (slope > 0.) {
        float focus = exp2(-86.*dx*dx)*strength;
        vec2 light = normalize(vec2(dx+.20,.48+.22*top));
        float facing = dot(normal,light);
        float spec = facing*facing;
        float rim = 1.-smoothstep(.002,.012,d);
        glass += slope*slope*(.042+.039*facing+.065*focus);
        glass += rim*(.13+.28*spec*spec+.19*focus)*(.8+.2*facing);
    }
    return vec4(clamp(glass,0.,1.), coverage*(.68+.32*slope));
}
