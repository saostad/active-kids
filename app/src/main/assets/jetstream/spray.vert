// Soft world-space spray along each cascade. Use only the simulation clock.
out vec2 uv;
out float density;
void main() {
    int group = gl_InstanceID/24;
    float id = float(gl_InstanceID%24);
    float falls = floor((flight.x-44.)/192.)+float(group);
    float side = mod(falls,2.)<1. ? -1. : 1.;
    vec3 seed = fract((id+1.)*vec3(.75487766,.56984,.32176));
    float t = fract(flight.y*(.51+seed.z*.24)+seed.x);
    uv = vec2(gl_VertexID&1,gl_VertexID>>1)*2.-1.;
    vec3 p = vec3(side*(14.66-5.*t+seed.z*1.5),.42+t*(2.+seed.y*3.),falls*192.+12.+seed.y*23.);
    p.xy += uv*(2.75+2.65*t);
    density = (1.-t)*smoothstep(0.,.21,t)*smoothstep(-8.,3.,p.z-flight.x);
    gl_Position = coursePoint(p);
}
