// Reuse the runner's ball, rocket and bomb meshes from world.bin.
layout(location=0) in vec4 point;
layout(location=1) in vec4 normal;
layout(location=2) in vec4 paint;
uniform float meshScale;
uniform float lift;
out vec3 hull;
void main() {
    vec3 p = point.xyz * meshScale;
    vec3 n = normal.xyz;
    p.yz = turn(lift) * p.yz;
    n.yz = turn(lift) * n.yz;
    p.xz *= craft.w;
    p.y *= abs(craft.w);
    n.xz *= sign(craft.w);
    float light = max(0.,dot(n,normalize(vec3(.62,.84,-.39))));
    hull = paint.rgb*(.66+.85*light+paint.a) + vec3(1.,.32,.04)*pow(1.-abs(n.z),3.);
    gl_Position = project(craft.xyz + 2.5*p);
}
