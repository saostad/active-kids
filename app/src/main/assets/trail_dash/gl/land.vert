layout(location = 0) in vec2 aSpot; // share of the way to the side, node
uniform vec3 uShape[2]; // hills, width of the bank beside the road, height of the sea
out vec3 vPosition;
out float vHeight; // above the sea before the sea covers it
out float vNear;
out float vCrest;
flat out int vLand;

void main() {
    vec3 at, right;
    float s = aSpot.y * NODE_STEP;
    landFrame(s, at, right);
    vLand = s < uAhead.w ? 0 : 1;
    vec3 shape = s < uAhead.w ? uShape[0] : uShape[1];
    float side = sign(aSpot.x) * (4.4 + uExtraWidth + pow(abs(aSpot.x), 2.1) * 170.0);
    int i; float t;
    node(s, i, t);
    float spread = mix(texelFetch(uPath, ivec2(3, i), 0).w, texelFetch(uPath, ivec2(3, i + 1), 0).w, t);
    float gorge = mix(texelFetch(uPath, ivec2(4, i), 0).w, texelFetch(uPath, ivec2(4, i + 1), 0).w, t);
    // Leaves no slit in the middle where the land lies open.
    if (abs(aSpot.x) < 0.05) side *= 1.0 - 0.99 * min(1.0, spread + gorge);
    vec3 p = at + right * side;
    vec2 q = p.xz * 0.0011;
    float hills = textureLod(uNoise, q, 0.0).r * 0.62 + textureLod(uNoise, q * 2.9, 0.0).g * 0.27 + textureLod(uNoise, q * 9.0, 0.0).b * 0.11;
    // One side climbs, the other opens to the view, and they trade places now and then.
    float tilt = textureLod(uNoise, vec2(0.37, dot(p.xz, vec2(0.00017, 0.00023))), 0.0).a - 0.5;
    float height = (hills - 0.42 + tilt * sign(aSpot.x) * 0.7) * shape.x * (0.55 + 0.9 * smoothstep(20.0, 130.0, abs(side)));
    float bank = shape.y;
    vNear = bank == 0. ? 0. : 1.0 - smoothstep(bank * 0.45 + spread, bank + spread, abs(side));
    if (shape.x == 0.) height = shape.z-4.;
    p.y = mix(height - gorge * 0.6, at.y - 0.75 - gorge, vNear);
    vHeight = p.y - shape.z;
    p.y = max(p.y, shape.z);
    vCrest = 0.;
    if (weather(4.) && vHeight < 1.) {
        vec3 wave = vec3(dot(p.xz,vec2(.34,.22)),dot(p.xz,vec2(-.58,.37)),dot(p.xz,vec2(.17,-.83)));
        vec3 phase = wave - uEye.w * vec3(1.93,2.53,2.88);
        vCrest = seaHeight(p.xz, uEye.w);
        float water = uStorm.y * (1.-smoothstep(0.,1.,vHeight));
        p.y += water * vCrest;
        p.xz += water * .27 * vec2(cos(phase.x)-.33*cos(phase.y),cos(phase.z));
    }
    vPosition = p;
    gl_Position = project(p);
}
