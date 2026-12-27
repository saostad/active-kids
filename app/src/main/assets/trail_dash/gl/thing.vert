layout(location = 0) in vec4 aPosition; // joint in w
layout(location = 1) in vec4 aNormal;   // gloss in w
layout(location = 2) in vec4 aColor;    // glow in a
layout(location = 3) in vec4 iPlace;    // side, height, distance, size
layout(location = 4) in vec4 iTurn;     // yaw, set (0 road, 1 land, 2 land from sea level), glow, spin forward
uniform float uScale;
uniform int uJoints;
uniform vec4 uBones[42];
out vec3 vPosition;
out vec3 vNormal;
out vec4 vColor;
out float vGloss;
out float vBoost;

void main() {
    vec3 p = aPosition.xyz * uScale;
    vec3 n = aNormal.xyz;
    if (uJoints > 0) {
        int j = int(aPosition.w * 32767.0 + 0.5) * 3;
        vec4 q = vec4(p, 1.0);
        p = vec3(dot(uBones[j], q), dot(uBones[j + 1], q), dot(uBones[j + 2], q));
        n = vec3(dot(uBones[j].xyz, n), dot(uBones[j + 1].xyz, n), dot(uBones[j + 2].xyz, n));
    }
    p *= iPlace.w;
    float cs = cos(iTurn.w), sn = sin(iTurn.w);
    p.yz = vec2(p.y * cs - p.z * sn, p.y * sn + p.z * cs);
    n.yz = vec2(n.y * cs - n.z * sn, n.y * sn + n.z * cs);
    float c = cos(iTurn.x), s = sin(iTurn.x);
    p.xz = vec2(p.x * c + p.z * s, p.z * c - p.x * s);
    n.xz = vec2(n.x * c + n.z * s, n.z * c - n.x * s);
    vec3 at, right, up;
    if (iTurn.y < 0.5) {
        roadFrame(iPlace.z + p.z, at, right, up);
        vec3 ahead = cross(right, up);
        vPosition = at + right * (iPlace.x + p.x) + up * (iPlace.y + p.y);
        vNormal = right * n.x + up * n.y + ahead * n.z;
    } else {
        landFrame(iPlace.z, at, right);
        vec3 ahead = vec3(-right.z, 0.0, right.x);
        if (iTurn.y > 1.5) at.y = 0.0;
        vPosition = at + right * (iPlace.x + p.x) + ahead * p.z + vec3(0.0, iPlace.y + p.y, 0.0);
        vNormal = right * n.x + ahead * n.z + vec3(0.0, n.y, 0.0);
    }
    vColor = aColor;
    vGloss = aNormal.w;
    vBoost = iTurn.z;
    gl_Position = project(vPosition);
}
