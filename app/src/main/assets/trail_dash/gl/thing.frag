in vec3 vPosition;
in vec3 vNormal;
in vec4 vColor;
in float vGloss;
in float vBoost;
uniform vec4 uTint; // colour that a runner glows in, strength
out vec4 color;

void main() {
    vec3 view = normalize(uEye.xyz - vPosition);
    vec3 n = normalize(vNormal);
    if (dot(n, view) < 0.0) n = -n;
    vec3 base = vColor.rgb * vColor.rgb;
    float sun = clamp(dot(n, zone.sunWay.xyz) * 0.62 + 0.38, 0.0, 1.0);
    vec3 sky = mix(land[0].top.rgb * 0.35 + zone.skyLow.rgb * 0.2, zone.ambient.rgb, n.y * 0.5 + 0.5);
    vec3 lit = base * (zone.sun.rgb * sun * sun * 1.5 + sky * 0.95);
    // Shiny things reflect the sky and the sun.
    vec3 mirror = reflect(-view, n);
    float edge = pow(1.0 - max(dot(n, view), 0.0), 3.0);
    vec3 above = mix(zone.skyLow.rgb, zone.skyHigh.rgb, clamp(mirror.y, 0.0, 1.0));
    lit += above * vGloss * (0.10 + 0.55 * edge) * mix(vec3(1.0), base * 2.2, 0.6);
    lit += zone.sun.rgb * vGloss * pow(max(dot(mirror, zone.sunWay.xyz), 0.0), 42.0) * 1.3;
    lit += mix(zone.sun.rgb, zone.skyLow.rgb, 0.5) * edge * 0.16;
    lit = mix(lit, base * 1.45 + vColor.rgb * 0.25, vColor.a);
    lit += uTint.rgb * uTint.a * (0.12 + edge * 1.1) + vColor.rgb * vBoost;
    color = vec4(sqrt(fogged(lit, vPosition)), 1.0);
}
