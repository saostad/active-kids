layout(location=0) in vec3 point;
layout(location=1) in vec2 paint;
uniform float offsetZ;
uniform bool mirrorPass;
out vec3 world;
out float lighting;
out vec2 leafUV;
out vec3 projected;
flat out int material;
flat out int species;
void main() {
    vec3 p = point/vec3(32.,32.,16.);
    p.z += offsetZ;
    int kind = int(paint.x);
    int corner = int(paint.y)&3;
    species = int(paint.y)>>2;
    leafUV = vec2(corner == 1 || corner == 2, corner >= 2);
    if (kind == 29 || kind == 30) {
        vec2 hub = vec2(sign(p.x)*33.,20.);
        p.xy = turn(flight.y*1.45)*(p.xy-hub)+hub;
    } else if (kind == 27 || kind == 38 || kind == 39) {
        p.x += sin(flight.y*.84+p.z*.11)*2.4;
        p.y += cos(flight.y*2.2+p.z*.6)*.4;
    } else if (kind >= 40 && kind <= 42) {
        float wing = abs(p.x)/13.;
        p.y += 5.2*wing*wing*sin(flight.y*2.4-2.6*wing)+.67*sin(flight.y*1.2);
        p.x += 3.*sin(flight.y*.7);
    } else if (kind == 26) {
        p.x += .16*sin(flight.y*1.45+p.z)*max(0.,p.y+3.);
    } else if (kind == 5) {
        float loose = (zone==2 && species==2) ? leafUV.y : 1.-leafUV.y;
        if (zone==5) loose *= species==2 ? 3.1 : .19;
        p.x += (.24*sin(flight.y*1.46+p.z*.34)+.08*sin(flight.y*3.+p.x))*loose;
    }
    world = p;
    material = kind == 29 ? 17 : kind == 30 ? 16 : kind;
    lighting = paint.y/190.;
    if (mirrorPass) p.y = -p.y;
    gl_Position = (mirrorPass && kind == 0) ? vec4(2.,2.,0.,1.) : coursePoint(p);
    projected = gl_Position.xyw;
}
