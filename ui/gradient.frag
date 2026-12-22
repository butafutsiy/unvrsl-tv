#version 300 es
precision highp float;
in vec2 uv;
out vec4 color;
uniform vec4 first;
uniform vec3 last;

void main() {
    float t = smoothstep(0., 1., 0.60*uv.x + 0.68*(1.-uv.y));
    vec3 rgb = mix(first.rgb, last, t);
    color = vec4(mix(rgb, vec3(16.,14.,18.)/255., first.a * (187./255.)), 1.);
}
