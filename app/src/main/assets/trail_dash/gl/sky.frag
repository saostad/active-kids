in vec2 vView;
uniform sampler2D uPanorama;
out vec4 color;

float ridge(float a, float seed, float jag) {
    float h = texture(uNoise, vec2(a * 0.3183 + seed, seed)).r * 0.6 + texture(uNoise, vec2(a * 1.2732 + seed, seed * 1.7)).g * 0.3;
    return h + jag * texture(uNoise, vec2(a * 6.0479, seed * 2.3)).b * 0.16;
}

void main() {
    vec3 way = normalize(uAhead.xyz + uRight.xyz * vView.x * uRight.w + uUp.xyz * vView.y * uUp.w);
    float h = way.y;
    float t = uEye.w;
    vec3 c = mix(zone.skyLow.rgb, zone.skyHigh.rgb, pow(clamp(h * 1.55, 0.0, 1.0), 0.62));
    float facing = max(dot(way, zone.sunWay.xyz), 0.0);
    c += zone.sun.rgb * (pow(facing, 7.0) * 0.20 + pow(facing, 60.0) * 0.30);
    float disc = zone.sun.a;
    if (disc > 0.) c = mix(c, zone.sun.rgb * 1.5, smoothstep(1.0 - disc, 1.0 - disc * 0.86, facing));
    if (h > 0.0 && (!weather(3.) || uStorm.y < 1.)) {
        if (zone.skyHigh.a > 0.01) {
            vec2 q = vec2(atan(way.x, way.z) * 26.0, h * 42.0);
            vec2 id = floor(q);
            vec4 r = texture(uNoise, (id * vec2(37.0, 17.0) + 0.5) / 256.0);
            float star = smoothstep(0.16, 0.0, length(fract(q) - 0.25 - r.xy * 0.5)) * step(0.62, r.z);
            c += star * zone.skyHigh.a * (0.6 + 0.4 * sin(t * 2.0 + r.w * 40.0)) * smoothstep(0.02, 0.25, h);
        }
        if (zone.ambient.a > 0.01) {
            float a = atan(way.x, way.z);
            float curtain = texture(uNoise, vec2(a * 0.47746 + t * 0.006, 0.31)).r * 0.55 + 0.05;
            float band = smoothstep(curtain - 0.05, curtain, h) * (1.0 - smoothstep(curtain, curtain + 0.42, h));
            float ray = 0.55 + 0.45 * texture(uNoise, vec2(a * 3.6606 + t * 0.02, 0.77)).g;
            c += mix(vec3(0.10, 1.0, 0.62), vec3(0.62, 0.25, 1.0), smoothstep(0.0, 0.3, h - curtain)) * band * ray * zone.ambient.a;
        }
        if (zone.skyLow.a > 0.01) {
            vec2 q = way.xz / (h + 0.13) * 0.16 + vec2(t * 0.0022, 0.0);
            float d = texture(uNoise, q).r * 0.56 + texture(uNoise, q * 2.3 + 0.3).g * 0.29 + texture(uNoise, q * 5.6).b * 0.15;
            float cover = smoothstep(1.0 - zone.skyLow.a, 1.08 - zone.skyLow.a * 0.72, d) * smoothstep(0.0, 0.14, h);
            float shade = smoothstep(0.35, 0.85, texture(uNoise, q + zone.sunWay.xz * 0.025).r);
            c = mix(c, mix(vec3(1.0), zone.skyLow.rgb * 0.82, shade * 0.75) * (zone.sun.rgb * 0.45 + 0.55), cover * 0.9);
            vec2 uv = vec2(.52+atan(way.x,way.z)*.159155+t*.00032,clamp(1.-asin(min(1.,h))*.637,.48,.996));
            vec3 cloud = texture(uPanorama,uv).rgb;
            float amount = smoothstep(.55,.95,cloud.r)*smoothstep(.01,.13,h);
            c = mix(c,cloud*cloud*(.64*zone.sun.rgb+.36*zone.skyLow.rgb),amount*.79);
        }
    }
    if (weather(3.)) c = mix(c, cloudLight(way),uStorm.y);
    float tall = zone.sunWay.w;
    if (tall > 0.0 && h < tall * 1.2 && h > -0.2) {
        float a = atan(way.x, way.z);
        float back = ridge(a, 0.21, zone.ridge.a) * tall;
        float front = ridge(a * 2.0 + 2.0, 0.63, zone.ridge.a) * tall * 0.62;
        float w = fwidth(h) * 1.5;
        c = mix(c, mix(zone.skyLow.rgb, zone.ridge.rgb, 0.38), smoothstep(back, back - w, h) * smoothstep(-0.02, 0.02, h + 0.02));
        c = mix(c, mix(zone.skyLow.rgb, zone.ridge.rgb, 0.66), smoothstep(front, front - w, h) * smoothstep(-0.02, 0.02, h + 0.02));
    }
    c = mix(c, zone.skyLow.rgb, smoothstep(0.02, -0.03, h));
    color = vec4(sqrt(c), 1.0);
}
