layout(location=0) in vec3 point;
layout(location=1) in vec2 detail;
layout(location=2) in vec4 paint;
out vec3 albedo;
out vec3 localPoint;
out float lamp;
out float visibility;
void main() {
    vec3 p = point / 128.;
    int flags = int(detail.x);
    if ((flags&2)!=0) p.xy = turn(flight.y*2.8)*(p.xy-vec2(0.,5.))+vec2(0.,5.);
    if ((flags&4)!=0) p.y += .15*sin(flight.y*2.5+p.x*.9+p.z*.72);
    localPoint = p;
    lamp = float(flags&1);
    albedo = paint.rgb*mix(detail.y/217.,1.,lamp);
    visibility = paint.a;
    p.x = obstacle.y + obstacle.w*obstacle.z*p.x/5.;
    p.yz *= path.y;
    p.y += path.x;
    p.xy = turn(-path.w*path.z)*vec2(p.x-obstacle.y,p.y)+vec2(obstacle.y,0.);
    p.z += obstacle.x+flight.x+path.z;
    gl_Position = coursePoint(p);
}
