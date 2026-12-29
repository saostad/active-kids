// Particles stay in road coordinates. The road origin wraps every 96 m,
// exactly two buckets of flakes, so a camera change cannot reset them.
uniform float uStart;
uniform bool uSnow;
out vec2 local;
out float opacity;
void main() {
    float id = float(gl_InstanceID);
    vec3 h = fract(vec3(.754877666, .56984029, .438579)*id);
    float t = uEye.w;
    float s = mod(h.z*48.-uStart-uRunner.x+6.,48.)-6.;
    float x = (h.x-.5)*22.+.6*sin(t+id);
    float y = mod(h.y*13.+t*(uSnow ? -1.64 : 1.28),13.)-.8;
    vec3 p, right, up;
    roadFrame(s+uRunner.x, p, right, up);
    p += (x+uRunner.y*.72)*right + y*up;
    local = vec2(gl_VertexID & 1, gl_VertexID >> 1)*2.-1.;
    float radius = (.027+.046*fract(id*.31831))*(uSnow ? 1. : .71);
    gl_Position = project(p+radius*(uRight.xyz*local.x+uUp.xyz*local.y));
    opacity = smoothstep(-4.,1.,s)*(1.-smoothstep(22.,42.,s))*smoothstep(0.,.9,y);
    opacity *= uSnow ? .91 : .52+.38*sin(t*3.+id);
}
