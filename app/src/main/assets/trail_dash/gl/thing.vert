layout(location = 0) in vec4 aPosition; // joint in w
layout(location = 1) in vec4 aNormal;   // gloss in w
layout(location = 2) in vec4 aColor;    // glow in a
layout(location = 3) in vec4 iPlace;    // side, height, distance, size
layout(location = 4) in vec4 iTurn;     // yaw, set (0 road, 1 land, 2 land from sea level, 3 to 5 one of the three roads), glow, spin forward
layout(location = 5) in vec4 iMove;     // wings, stride, sway, stretch
uniform float uScale, uAcross;
uniform highp float uOutline;
uniform int uJoints;
uniform vec4 uBones[42];
out vec3 vPosition;
out vec3 vNormal;
out vec4 vColor;
out float vGloss;
out float vBoost;
out vec3 vModel;

void main() {
    vec3 p = aPosition.xyz * uScale;
    vModel = p;
    vec3 n = aNormal.xyz;
    p.x *= uAcross;
    n.x /= uAcross;
    if (uJoints > 0) {
        int j = int(aPosition.w * 32767.0 + 0.5) * 3;
        vec4 q = vec4(p, 1.0);
        p = vec3(dot(uBones[j], q), dot(uBones[j + 1], q), dot(uBones[j + 2], q));
        n = vec3(dot(uBones[j].xyz, n), dot(uBones[j + 1].xyz, n), dot(uBones[j + 2].xyz, n));
    }
    else if (aPosition.w > 0.03) {
        // Moving parts of animals and plants: thousands say how, the rest how far.
        int code = int(aPosition.w * 32767.0 + 0.5);
        float w = float(code % 1000) / 999.0;
        code /= 1000;
        if (code == 1) {
            p.y += iMove.x * w;
            p.x *= 1.0 - 0.22 * abs(iMove.x) * w;
        } else if (code == 2 || code == 3) {
            float step = code == 2 ? iMove.y : -iMove.y;
            p.z += step * w;
            p.y += max(step, 0.0) * w * 0.5;
        } else if (code == 4) p.x += iMove.z * w;
        else p.y += abs(iMove.z) * w;
    }
    // Static interceptor meshes use the otherwise unused wing channel for banking.
    if (uJoints == 0 && aPosition.w == 0.0 && iMove.x != 0.0 && iMove.y < -1.0) {
        float c = cos(iMove.x), s = sin(iMove.x);
        p.y -= 0.65;
        p.xy = mat2(c, s, -s, c) * p.xy;
        p.y += 0.65;
        n.xy = mat2(c, s, -s, c) * n.xy;
    }
    p.y *= 1.0 + iMove.w;
    p.xz *= 1.0 - 0.5 * iMove.w;
    // Rigged bodies use the wing channel for the somersault pivot in model space.
    float pivot = uJoints > 0 ? iMove.x : 0.0;
    p.y -= pivot;
    p *= iPlace.w;
    float cs = cos(iTurn.w), sn = sin(iTurn.w);
    p.yz = vec2(p.y * cs - p.z * sn, p.y * sn + p.z * cs);
    n.yz = vec2(n.y * cs - n.z * sn, n.y * sn + n.z * cs);
    p.y += pivot * iPlace.w;
    float c = cos(iTurn.x), s = sin(iTurn.x);
    p.xz = vec2(p.x * c + p.z * s, p.z * c - p.x * s);
    n.xz = vec2(n.x * c + n.z * s, n.z * c - n.x * s);
    vec3 at, right, up;
    if (iTurn.y < 0.5 || iTurn.y > 2.5) {
        if (iTurn.y < 0.5) roadFrame(iPlace.z + p.z, at, right, up);
        else ribbonFrame(int(iTurn.y - 2.5), iPlace.z + p.z, at, right, up);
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
    if (uOutline != 0.0) {
        vec4 projected = project(vPosition + vNormal);
        vec2 delta = projected.xy / projected.w - gl_Position.xy / gl_Position.w;
        delta.x *= uRight.w / uUp.w;
        delta /= max(length(delta), .001);
        delta.x *= uUp.w / uRight.w;
        gl_Position.xy += delta * (abs(uOutline) * gl_Position.w);
        vec4 back = project(vPosition + uAhead.xyz * (uOutline > 0.0 ? 2.6 : 2.2));
        gl_Position.z = back.z / back.w * gl_Position.w;
    }
}
