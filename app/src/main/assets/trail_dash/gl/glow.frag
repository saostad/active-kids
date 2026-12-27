in vec2 vSpot;
in vec4 vColor;
out vec4 color;
void main() {
    float r = dot(vSpot, vSpot);
    if (r >= 1.0) discard;
    if (vColor.a >= 4.0) {
        // A shield: a thin shell with a glint, clear in the middle.
        float shell = 0.05 + 0.85 * smoothstep(0.45, 0.94, r) * (1.0 - smoothstep(0.94, 1.0, r));
        float glint = smoothstep(0.11, 0.0, dot(vSpot - vec2(-0.45, 0.52), vSpot - vec2(-0.45, 0.52)));
        color = vec4((vColor.rgb * shell + vec3(glint * 0.45)) * (vColor.a - 4.0), 0.0);
        return;
    }
    float f = (1.0 - r) * (1.0 - r);
    // Blended as colour + behind * (1 - alpha): lights add, shadows cover.
    color = vColor.a < 0.0 ? vec4(0.0, 0.0, 0.0, f * -vColor.a) : vec4(vColor.rgb * vColor.a * (f + smoothstep(0.55, 1.0, 1.0 - r) * 0.8), 0.0);
}
