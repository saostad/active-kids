// Only the markings on solid obstacles and the two energy barriers need a face.
out vec2 band;
uniform float lift;
uniform vec2 barrier;
void main() {
    float lo = obstacle.y > 0. ? -12. : obstacle.y + obstacle.z;
    float hi = obstacle.y > 0. ? obstacle.y - obstacle.z : 12.;
    if (path.z > 0.) { lo = -path.z; hi = path.z; }
    float x = (gl_VertexID & 1) == 0 ? lo : hi;
    float edge = float(gl_VertexID >> 1);
    float y = barrier.x == 3. ? mix(0.,7.,edge) :
              lift > 0. ? mix(0.,3.6,edge) : mix(2.04,8.,edge);
    band = vec2(x,y);
    float z = flight.x + obstacle.x - (barrier.x == 2. ? 1.24 : 0.);
    gl_Position = coursePoint(vec3(x+path.x,y+path.y,z));
}
