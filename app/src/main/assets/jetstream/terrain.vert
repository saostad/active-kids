layout(location=0) in vec3 point;
layout(location=1) in vec2 paint;
uniform float offsetZ;
out vec3 world;
out float lighting;
out vec2 leafUV;
flat out int material;
void main() {
    vec3 p = point/vec3(32.,32.,16.);
    p.z += offsetZ;
    world = p;
    material = int(paint.x);
    lighting = paint.y/190.;
    int corner = int(paint.y);
    leafUV = vec2(corner == 1 || corner == 2, corner >= 2);
    gl_Position = coursePoint(p);
}
