// Round lights, dust and shadows. A shadow lies on the road; the rest face the camera.
layout(location = 0) in vec4 iPlace; // side, height, distance, size
layout(location = 1) in vec4 iColor; // colour, strength; a shadow has a negative strength, a shield 4 more
out vec2 vSpot;
out vec4 vColor;
void main() {
    vec2 c = vec2(gl_VertexID & 1, gl_VertexID >> 1) * 2.0 - 1.0;
    vec3 at, right, up;
    vec3 p;
    if (iColor.a < 0.0) {
        roadFrame(iPlace.z + c.y * iPlace.w * 0.62, at, right, up);
        p = at + right * (iPlace.x + c.x * iPlace.w) + up * iPlace.y;
    } else {
        roadFrame(iPlace.z, at, right, up);
        p = at + right * iPlace.x + up * iPlace.y + (uRight.xyz * c.x + uUp.xyz * c.y) * iPlace.w;
    }
    vSpot = c;
    vColor = iColor;
    gl_Position = project(p);
}
