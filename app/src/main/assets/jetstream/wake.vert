// Pairs along the two moving wingtips, in course coordinates, newest first.
uniform vec4 history[16];
out vec2 ribbon;
void main() {
    vec4 path = history[gl_VertexID >> 1];
    float edge = float(gl_VertexID&1)*2.-1.;
    float side = float(gl_InstanceID)*2.-1.;
    float behind = max(0.,flight.x-path.z);
    float life = 1.-smoothstep(0.,4.5+2.5*flight.w,behind);
    vec3 tip = attitude(vec3(2.93*side,.94,-1.58),path.w,pitch)*craft.w;
    vec3 p = vec3(path.x-camera*9.55,path.y,chase-min(behind,7.))+tip;
    vec4 a = project(p);
    vec2 across = normalize(vec2(-p.y,p.x)+vec2(.001,0.));
    a.xy += across*vec2(1.,aspect)*edge*craft.w*(.045+.16*(1.-life));
    ribbon = vec2(edge,life);
    gl_Position = a;
}
