// Gold flight hoops echo the runway rings. Each opening lies wholly inside
// a safe interval. A centre obstacle offers two equally valid routes.
out vec2 band;
flat out int grid;
uniform float lift;
uniform vec2 barrier; // type, rocket flight (0..1) then shock wave (1..2)
void main() {
    float arc = float(gl_VertexID >> 1) / obstacle.w;
    float edge = float(gl_VertexID & 1)*2.-1.;
    grid = 0;
    if (barrier.x != 0. && gl_InstanceID == 1) {
        grid = int(barrier.x);
        float lo = obstacle.y > 0. ? -12. : obstacle.y + obstacle.z;
        float hi = obstacle.y > 0. ? obstacle.y - obstacle.z : 12.;
        if (path.z > 0.) { lo = -path.z; hi = path.z; }
        float x = mix(lo,hi,arc);
        float y = grid == 3 ? mix(0.,7.,edge*.5+.5) :
                  lift > 0. ? mix(0.,3.6,edge*.5+.5) : mix(2.04,8.,edge*.5+.5);
        band = vec2(x,y);
        gl_Position = coursePoint(vec3(x+path.x,y+path.y,flight.x+obstacle.x-(grid==2 ? 1.24 : 0.)));
        return;
    }
    float angle = arc*6.2831853;
    float width = (12.-obstacle.z)*.5;
    float lane = obstacle.y == 0. ? (12.-width)*(gl_InstanceID == 0 ? -1. : 1.) : 0.;
    // Slalom gates indicate the wide side. A bank hazard leaves a centred gap.
    if (obstacle.y != 0.) {
        float gap = abs(obstacle.y)-obstacle.z;
        if (gap < 0.) {
            width = (12.+gap)*.5;
            lane = -sign(obstacle.y)*(12.-width);
        } else width = min(width, gap);
    }
    if (path.z > 0.) { lane = path.x; width = path.z; }
    vec2 shape = vec2(cos(angle),sin(angle));
    // A cut-corner airlock for space, and tall slalom flags over the ice.
    if (zone == 3 || zone == 5) shape /= max(max(abs(shape.x),abs(shape.y)),dot(abs(shape),vec2(.78)));
    if (zone == 1 || zone == 4) shape = sign(shape)*pow(abs(shape),vec2(.52));
    vec2 ring = shape*(vec2(width-.44,lift<0. ? .86 : 2.42)+edge*.43);
    band = vec2(edge,arc);
    gl_Position = coursePoint(vec3(lane+ring.x,2.65+lift+ring.y+path.y,flight.x+obstacle.x));
}
