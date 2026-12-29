// TrailSection centre, elevation, pavement and distance for each road sample.
uniform vec4 profile[49];
out vec4 road;
flat out int rail;
flat out int lane;
void main() {
    int route = gl_InstanceID / 3;
    lane = route == 2 ? 0 : (route == 1 ? 1 : -1);
    rail = gl_InstanceID % 3;
    vec4 s = profile[gl_VertexID >> 1];
    float k = float(gl_VertexID & 1);
    float side = rail == 0 ? k*2.-1. : (rail == 1 ? -1. : 1.);
    float h = rail == 0 ? .0 : k*1.35-.86;
    float inner = min(path.y,s.x*(path.z > 0. ? .5 : 1.));
    float halfWidth = lane == 0 || side*float(lane) < 0. ? inner : path.y;
    float x = float(lane)*s.x + side*halfWidth;
    if (rail != 0 && halfWidth < path.y) h = 0.;
    float y = (lane == 0 ? s.y : 0.)+h+.12;
    road = vec4(side,s.w,lane == 0 ? s.z : 1.,h);
    gl_Position = coursePoint(vec3(x,y,flight.x+s.w-path.x));
}
