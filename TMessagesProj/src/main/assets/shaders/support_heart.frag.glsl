// No textures or time-dependent material; fragment highp is optional on GLES2.
precision mediump float;
uniform vec3 gradientColor1;
uniform vec3 gradientColor2;
varying mediump vec3 vNormal;
varying mediump float vHeight;

void main() {
    vec3 n = normalize(vNormal);
    vec3 key = vec3(-0.365, 0.457, 0.812);
    vec3 fill = vec3(0.638, -0.319, 0.701);
    float diffuse = 0.70 + 0.24 * max(dot(n, key), 0.0) + 0.06 * max(dot(n, fill), 0.0);
    // Broad, soft reflection. A narrow bright lobe accentuates tiny curvature changes.
    float softHighlight = 0.13 * pow(max(dot(n, vec3(-0.197, 0.246, 0.949)), 0.0), 11.0);
    float rim = 1.0 - clamp(n.z, 0.0, 1.0);
    float bounce = 0.035 * rim * rim * max(dot(n, fill), 0.0);
    vec3 body = mix(gradientColor2, gradientColor1, smoothstep(0.0, 1.0, vHeight)) * diffuse;
    gl_FragColor = vec4(mix(body, vec3(1.0), softHighlight + bounce), 1.0);
}
