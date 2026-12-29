// Gold flight hoops echo the runway rings. Each opening lies wholly inside
// a safe interval. A centre obstacle offers two equally valid routes.
out vec2 band;
uniform float lift;
void main() {
    float arc = float(gl_VertexID >> 1) / obstacle.w;
    float edge = float(gl_VertexID & 1)*2.-1.;
    float angle = arc*6.2831853;
    float width = (12.-obstacle.z)*.5;
    float lane = obstacle.y == 0. ? (12.-width)*(gl_InstanceID == 0 ? -1. : 1.) : 0.;
    // The widest side outcrops can extend past the edge of a centred hoop.
    if (obstacle.y != 0.) width = min(width, abs(obstacle.y)-obstacle.z);
    vec2 ring = vec2(cos(angle),sin(angle))*(vec2(width-.32,lift<0. ? .86 : 2.42)+edge*.53);
    band = vec2(edge,arc);
    gl_Position = coursePoint(vec3(lane+ring.x,2.65+lift+ring.y,flight.x+obstacle.x));
}
