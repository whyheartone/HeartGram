uniform mat4 uMVPMatrix;
uniform mat4 world;
attribute vec3 vPosition;
attribute vec3 a_Normal;
varying mediump vec3 vNormal;
varying mediump float vHeight;

void main() {
    gl_Position = uMVPMatrix * vec4(vPosition, 1.0);
    vNormal = (world * vec4(a_Normal, 0.0)).xyz;
    vHeight = clamp(vPosition.y / 54.0 + 0.5, 0.0, 1.0);
}
