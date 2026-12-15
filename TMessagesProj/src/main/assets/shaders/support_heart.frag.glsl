// Opaque glazed body with a broad directional reflection and a soft edge fill.
// No textures, fragment highp, or general-purpose exponentiation needed on GLES2.
precision mediump float;
uniform vec3 gradientColor1;
uniform vec3 gradientColor2;
varying mediump vec3 vNormal;
varying mediump float vHeight;

void main() {
    vec3 n = normalize(vNormal);
    vec3 key = vec3(-0.49, 0.53, 0.69);
    vec3 fill = vec3(0.64, -0.32, 0.70);
    float keyLight = max(dot(n, key), 0.0);
    float fillLight = max(dot(n, fill), 0.0);
    float lambert = 0.58 + 0.34 * keyLight + 0.10 * fillLight;
    float lobe = max(dot(n, vec3(-0.40, 0.40, 0.825)), 0.0);
    float lobe2 = lobe * lobe;
    float lobe4 = lobe2 * lobe2;
    float spot = 0.20 * lobe4 * lobe4 + 0.09 * lobe4 * lobe4 * lobe4 * lobe4;
    float rim = 1.0 - clamp(n.z, 0.0, 1.0);
    float bounce = 0.07 * rim * rim * fillLight;
    vec3 body = mix(gradientColor2, gradientColor1, smoothstep(0.0, 1.0, vHeight)) * lambert;
    gl_FragColor = vec4(mix(body, vec3(1.0), spot + bounce), 1.0);
}
