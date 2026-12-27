// Polished enamel. Keep the accent and its shadow supplied by the active theme.
// Softbox reflections move with the normal, without textures or a second pass.
precision mediump float;
uniform vec3 gradientColor1;
uniform vec3 gradientColor2;
varying mediump vec3 vNormal;
varying mediump vec3 vEye;
varying mediump float vHeight;

void main() {
    vec3 n = normalize(vNormal);
    vec3 eye = normalize(vEye);
    vec3 r = reflect(-eye, n);
    float facing = clamp(dot(eye, n), 0.0, 1.0);
    float rim = 1.0 - facing;
    float key = max(dot(n, vec3(-0.49, 0.53, 0.69)), 0.0);
    float height = smoothstep(0.0, 1.0, vHeight + 0.10 * n.y);
    vec3 body = mix(gradientColor2, gradientColor1, height);
    body *= 0.63 + 0.35 * key + 0.13 * facing;
    vec2 softbox = (r.xy - vec2(-0.47, 0.62)) * vec2(1.7, 3.8);
    softbox.y += softbox.x * 0.29;
    float shape = dot(softbox, softbox);
    float sheen = (1.0 - smoothstep(0.0, 1.0, shape)) * 0.28
                + (1.0 - smoothstep(0.05, 0.31, shape)) * 0.35;
    sheen *= smoothstep(-0.08, 0.5, r.z);
    float fill = smoothstep(0.86, 1.0, dot(r, vec3(0.86, 0.42, 0.29)));
    float bounce = smoothstep(0.65, 1.0, dot(r, vec3(0.56, -0.75, -0.35)));
    body += gradientColor1 * (0.25 * bounce + 0.14 * rim);
    float edge = rim * rim * (0.32 + 0.21 * n.y);
    gl_FragColor = vec4(mix(body, vec3(1.0), sheen + 0.18 * fill + edge), 1.0);
}
