in vec2 vView;
uniform sampler2D uScene;
uniform vec2 uStep, uExtent, uMargin;
uniform bool uExtract;
out vec4 color;
vec3 tap(vec2 uv) {
    vec3 rgb = texture(uScene, clamp(uv,uMargin,uExtent-uMargin)).rgb;
    if (!uExtract) return rgb;
    float value = max(max(rgb.r,rgb.g),rgb.b);
    return rgb * smoothstep(.72,1.,value) * max(.0,value-.57);
}
void main() {
    vec2 uv = (.5 + .5*vView) * uExtent;
    vec3 light = .227027 * tap(uv);
    light += .316216 * (tap(uv + 1.384615*uStep) + tap(uv - 1.384615*uStep));
    light += .070270 * (tap(uv + 3.230769*uStep) + tap(uv - 3.230769*uStep));
    color = vec4(light,1.);
}
