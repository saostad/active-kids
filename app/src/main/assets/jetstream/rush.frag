in vec2 uv;
uniform sampler2D scene;
uniform float opacity;
uniform vec4 uvRect; // offsetX, offsetY, scaleX, scaleY inside the shared FBO
out vec4 color;
void main() {
    vec2 radial = uv-vec2(.5,.5825);
    float speed = helm.w*(.043+.024*flight.w);
    vec2 streak = radial*speed*smoothstep(.065,.55,length(radial));
    vec2 pad = vec2(0.002);
    vec2 baseUv = uvRect.xy + clamp(uv, pad, vec2(1.0) - pad) * uvRect.zw;
    vec4 pixel = texture(scene, baseUv);
    vec3 c = pixel.rgb;
    for (int i=1; i<=5; ++i) {
        vec2 sUv = uvRect.xy + clamp(uv - streak*(float(i)/5.), pad, vec2(1.0) - pad) * uvRect.zw;
        c += texture(scene, sUv).rgb;
    }
    c = mix(c/6., pixel.rgb, pixel.a);
    c = max(vec3(0.),(c-.34)*1.09+.325);
    float alpha = mix(opacity,1.,pixel.a);
    // Preserve highlight contrast when compositing against the dark camera feed.
    c = min(vec3(1.), c*(1.+.41*(1.-alpha)));
    c = mix(c, vec3(.86, .97, 1.), viewCfg.w);
    color = vec4(c*alpha,alpha);
}
