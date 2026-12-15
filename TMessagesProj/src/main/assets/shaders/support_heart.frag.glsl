// Fragment highp is optional on GLES2. The support heart needs no textures.
precision mediump float;
uniform vec3 gradientColor1;
uniform vec3 gradientColor2;
varying mediump vec3 vNormal;
varying mediump float vHeight;

void main() {
    vec3 n = normalize(vNormal);
    vec3 light = normalize(vec3(-0.45, 0.55, 1.0));
    vec3 halfway = normalize(light + vec3(0.0, 0.0, 1.0));
    float diffuse = max(dot(n, light), 0.0);
    float shine = pow(max(dot(n, halfway), 0.0), 22.0) * 0.24;
    vec3 color = mix(gradientColor2, gradientColor1, vHeight) * (0.72 + 0.28 * diffuse);
    gl_FragColor = vec4(mix(color, vec3(1.0), shine), 1.0);
}
