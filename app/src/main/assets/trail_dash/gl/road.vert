layout(location = 0) in vec4 aCross; // side, height, normal side, part: 0 road, 1 kerb, 2 wall, 3 underside
layout(location = 1) in float aRow;
flat out int vRibbon;
out vec3 vPosition;
out vec3 vNormal;
out vec3 vRoad; // side, distance, part
out float vRoof;
out float vGlass;
uniform bool uMetro;

bool paved(vec4 r) { return r.z < r.w; }

void main() {
    // The main road first, then the ones beside it.
    int road = gl_InstanceID == 0 ? 1 : gl_InstanceID == 1 ? 0 : 2;
    int row = int(aRow + 0.5);
    vec4 r = ribbon(road, row);
    float x = aCross.x, y = aCross.y;
    float part = aCross.w;
    vGlass = texelFetch(uPath, ivec2(0, row), 0).w;
    vRoof = uMetro ? smoothstep(1.5,3.,r.y) : 0.;
    if (part == 0.) y *= 1.-vRoof;
    if (!paved(r)) {
        part = 2.0;
        // A road ends in a wall: the last ring is repeated, then pulled together into one point.
        int next = 0;
        bool point = false;
        if (paved(ribbon(road, row - 1))) next = -1;
        else if (paved(ribbon(road, row + 1))) next = 1;
        else {
            point = true;
            if (paved(ribbon(road, row - 2))) next = -2;
            else if (paved(ribbon(road, row + 2))) next = 2;
        }
        row = clamp(row + next, 0, NODES - 1);
        r = ribbon(road, row);
        if (point) {
            x = (r.z + r.w) * 0.5;
            y = -0.6;
        }
    }
    // Two roads that touch share a flat edge. The kerb rises once they are apart.
    if (x < r.z || x > r.w) y = min(y, 0.0);
    x = clamp(x, r.z, r.w);
    vec3 at, right, up;
    float s = float(row) * NODE_STEP;
    roadFrame(s, at, right, up);
    vPosition = at + right * (r.x + x) + up * (r.y + y);
    float tilt = part == 0. ? aCross.z*(1.-vRoof) : aCross.z;
    vNormal = right * tilt + up * sqrt(max(0.0, 1.0 - tilt*tilt));
    vRoad = vec3(x, s, part);
    vRibbon = road;
    gl_Position = project(vPosition);
}
