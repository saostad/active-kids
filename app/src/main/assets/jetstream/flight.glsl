precision highp int;
// Shared chase projection. +Z is forward. Roll the camera about the point on the horizon.
uniform vec4 flight; // course distance, time, pilot offset, thrust
uniform vec4 helm;   // bank, camera roll, heading, normalized airspeed
uniform vec4 viewCfg; // viewport aspect, shakeX, shakeY, takeoff flash
uniform int zone;
uniform vec4 obstacle; // forward distance, lateral offset, half width, drawing hazard
#define aspect viewCfg.x
const float chase = 13.;
const float altitude = 6.5;
mat2 turn(float angle) {
    float c = cos(angle), s = sin(angle);
    return mat2(c, s, -s, c);
}
float bend(float t) {
    return 20.*sin(t/97.) + 5.6*sin(t/46.);
}
vec4 project(vec3 p) {
    float lens = 1.015 - .09*flight.w;
    vec2 xy = turn(helm.y)*p.xy*lens;
    return vec4(xy.x + viewCfg.y*p.z, xy.y*aspect + .165*p.z + viewCfg.z*p.z, 1.003*p.z - 1.002, p.z);
}
vec3 pilot(vec3 p) {
    p.xy = turn(helm.x)*p.xy;
    p.xz = turn(.12*helm.x)*p.xz;
    return p + vec3(2.45*flight.z, -3.91+.085*sin(flight.y*7.), chase);
}
