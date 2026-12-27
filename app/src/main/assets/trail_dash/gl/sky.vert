out vec2 vView;
void main() {
    vec2 p = vec2(gl_VertexID == 1 ? 3.0 : -1.0, gl_VertexID == 2 ? 3.0 : -1.0);
    vView = p;
    gl_Position = vec4(p, 1.0, 1.0);
}
