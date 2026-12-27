const int NODES = 128;
const float NODE_STEP = 1.5;
// One row per node. A texture, because some drivers count uniform blocks towards their small uniform limit.
uniform highp sampler2D uPath;

vec3 path(int column, int row, float t) {
    return mix(texelFetch(uPath, ivec2(column, row), 0).xyz, texelFetch(uPath, ivec2(column, row + 1), 0).xyz, t);
}

vec4 project(vec3 p) {
    vec3 d = p - uEye.xyz;
    float z = dot(d, uAhead.xyz);
    const float NEAR = 0.25, FAR = 700.0;
    return vec4(dot(d, uRight.xyz) / uRight.w, dot(d, uUp.xyz) / uUp.w,
        z * (FAR + NEAR) / (FAR - NEAR) - 2.0 * FAR * NEAR / (FAR - NEAR), z);
}

// Offset, height, left and right edge of one of the three roads: 0 left, 1 main, 2 right.
vec4 ribbon(int road, int row) {
    return texelFetch(uPath, ivec2(5 + road, clamp(row, 0, NODES - 1)), 0);
}

// Distances are measured from the first node of the table.
void node(float s, out int i, out float t) {
    float n = clamp(s / NODE_STEP, 0.0, float(NODES) - 1.001);
    i = int(n);
    t = n - float(i);
}

void roadFrame(float s, out vec3 p, out vec3 right, out vec3 up) {
    int i; float t;
    node(s, i, t);
    p = path(0, i, t);
    right = normalize(path(1, i, t));
    up = normalize(path(2, i, t));
}

// The same for a road beside the main one. Where a road is missing this is the runner's way through the air.
void ribbonFrame(int road, float s, out vec3 p, out vec3 right, out vec3 up) {
    roadFrame(s, p, right, up);
    int i; float t;
    node(s, i, t);
    vec4 r = mix(ribbon(road, i), ribbon(road, i + 1), t);
    p += right * r.x + up * r.y;
}

void landFrame(float s, out vec3 p, out vec3 right) {
    int i; float t;
    node(s, i, t);
    p = path(3, i, t);
    right = normalize(path(4, i, t));
}
