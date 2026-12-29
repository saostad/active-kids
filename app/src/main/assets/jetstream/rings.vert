// One instanced draw for both ribbons. Each torus has a bevelled outer
// highlight and a dark inner edge, readable against both snow and shadow.
out vec3 gold;
uniform vec3 pickupHeights;
const int corners[6] = int[6](0,1,2,2,1,3);
void main() {
    int tri = gl_VertexID/6;
    int corner = corners[gl_VertexID%6];
    float u = float(tri/8+(corner&1))*6.2831853/32.;
    float v = float(tri%8+(corner>>1))*6.2831853/8.;
    float z = path.y+float(gl_InstanceID%3)*path.z;
    float x = gl_InstanceID>=3 ? -path.x : path.x;
    vec2 axis = vec2(cos(u),sin(u));
    float size = path.w * smoothstep(0.,3.,z);
    vec3 p = vec3(axis*(.785+.215*cos(v)),.215*sin(v))*size;
    vec3 n = vec3(axis*cos(v),sin(v));
    float yaw = .36*sin(flight.y*4.+float(gl_InstanceID));
    p.xz = turn(yaw)*p.xz;
    n.xz = turn(yaw)*n.xz;
    float light = max(0.,dot(n,normalize(vec3(.35,.75,-.85))));
    float glint = pow(max(0.,cos(u*2.-flight.y*5.)),16.);
    gold = mix(vec3(.68,.19,.012),vec3(1.35,.91,.04),.3+.7*light);
    gold += vec3(.96,.88,.56)*(glint*.93+.61*pow(light,5.));
    gl_Position = coursePoint(p+vec3(x,2.59+pickupHeights[gl_InstanceID%3],flight.x+z));
}
