#version 100
attribute vec2 position;
varying mediump vec2 uv;
void main() {
    uv = position;
    gl_Position = vec4(2.0 * position - 1.0, 0.0, 1.0);
}
