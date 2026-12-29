// Banner, two pylons and the timing stripe. All four turn with the flight path.
uniform float offsetZ;
out vec2 uv;
flat out int part;
void main() {
    uv = vec2(float(gl_VertexID & 1), float(gl_VertexID >> 1));
    part = gl_InstanceID;
    vec3 p = vec3(mix(-12.6, 12.6, uv.x), mix(8.8, 12.0, uv.y), flight.x + offsetZ);
    if (part == 3) {
        p.y = .23;
        p.z += (uv.y - .5) * 3.;
    } else if (part != 0) {
        p.x = (part == 1 ? -12. : 12.) + (uv.x - .5) * 1.2;
        p.y = mix(-1., 12.6, uv.y);
    }
    gl_Position = coursePoint(p);
}
