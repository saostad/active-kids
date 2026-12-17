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
    if (obstacle.w > .5) {
        p.x = p.x*obstacle.z+obstacle.y;
        p.z += obstacle.x+flight.x;
    }
    world = p;
    material = int(paint.x);
    lighting = paint.y/190.;
    int corner = int(paint.y);
    leafUV = vec2(corner == 1 || corner == 2, corner >= 2);
    float z = p.z-flight.x;
    p.x += bend(p.z)-bend(flight.x)-helm.z*z - flight.z*9.55;
    p.y += (sin(p.z/61.)-sin(flight.x/61.)-z/61.*cos(flight.x/61.))*2.5-altitude;
    p.z = z+chase;
    gl_Position = project(p);
}
