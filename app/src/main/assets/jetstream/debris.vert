uniform vec3 accent;
out vec4 shard;
void main() {
    float i = float(gl_InstanceID);
    float t = path.z;
    vec3 r = fract(sin(vec3(i*7.+1.,i*11.+9.,i*23.+4.))*4311.);
    vec3 v = vec3((r.x-.5)*31.,r.y*19.-4.,-6.-r.z*24.)*(.52+path.w);
    vec3 p = vec3(path.xy,14.) + v*t;
    p.y -= 4.905*t*t;
    vec2 q = gl_VertexID == 0 ? vec2(-1.,-.6) : gl_VertexID == 1 ? vec2(1.,-.3) : vec2(.0,1.);
    float life = max(0.,1.-t/.36);
    p.xy += turn(i*4.+t*23.)*q*(.055+.22*r.x)*life;
    shard = vec4(mix(accent,vec3(1.),r.z*life)*life,life);
    gl_Position = project(p);
}
