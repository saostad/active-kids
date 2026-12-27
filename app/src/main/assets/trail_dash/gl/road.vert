layout(location = 0) in vec4 aCross; // side, height, normal side, part: 0 road, 1 kerb, 2 wall
layout(location = 1) in float aRow;
out vec3 vPosition;
out vec3 vNormal;
out vec3 vRoad; // side, distance, part
void main() {
    vec3 at, right, up;
    float s = aRow * NODE_STEP;
    roadFrame(s, at, right, up);
    vPosition = at + right * aCross.x + up * aCross.y;
    vNormal = right * aCross.z + up * sqrt(max(0.0, 1.0 - aCross.z * aCross.z));
    vRoad = vec3(aCross.x, s, aCross.w);
    gl_Position = project(vPosition);
}
