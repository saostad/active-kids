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
    if (int(paint.x) == 29 || int(paint.x) == 30) {
        vec2 hub = vec2(sign(p.x)*33.,20.);
        p.xy = turn(flight.y*1.45)*(p.xy-hub)+hub;
    }
    if (int(paint.x) == 27) {
        p.x += sin(flight.y*.84+p.z*.11)*2.4;
        p.y += cos(flight.y*2.2+p.z*.6)*.4;
    }
    if (int(paint.x) == 26) p.x += .24*sin(flight.y*1.45+p.z)*max(0.,p.y+3.);
    world = p;
    material = int(paint.x) == 29 ? 17 : int(paint.x) == 30 ? 16 : int(paint.x);
    lighting = paint.y/190.;
    int corner = int(paint.y);
    leafUV = vec2(corner == 1 || corner == 2, corner >= 2);
    gl_Position = coursePoint(p);
}
