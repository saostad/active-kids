// Ribbons of light between two places on the road.
layout(location = 0) in vec4 iFrom;  // side, height, distance, half width
layout(location = 1) in vec4 iTo;
layout(location = 2) in vec4 iColor; // colour, strength at the start; it fades to the end
out vec2 vSpot;
out vec4 vColor;
void main() {
    float side = float(gl_VertexID & 1) * 2.0 - 1.0;
    float end = float(gl_VertexID >> 1);
    vec3 right, up, a, b;
    roadFrame(iFrom.z, a, right, up);
    a += right * iFrom.x + up * iFrom.y;
    roadFrame(iTo.z, b, right, up);
    b += right * iTo.x + up * iTo.y;
    vec3 p = mix(a, b, end);
    vec3 across = normalize(cross(b - a, p - uEye.xyz) + vec3(1e-6));
    p += across * side * mix(iFrom.w, iTo.w, end);
    vSpot = vec2(side, end);
    vColor = iColor;
    gl_Position = project(p);
}
