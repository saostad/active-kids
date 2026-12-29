// A curved launch guide that ends just short of a high gate.
out vec2 guide;
void main() {
    float s = float(gl_VertexID >> 1)/32.;
    float edge = float(gl_VertexID & 1)*2.-1.;
    float z = path.z-mix(min(60.,path.w*.32),8.,s);
    float height = path.y+.19+1.97*s*s;
    guide = vec2(edge,s);
    gl_Position = coursePoint(vec3(path.x+edge*3.12,height,flight.x+z));
}
