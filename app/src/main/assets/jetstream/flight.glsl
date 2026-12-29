precision highp int;
// Shared chase projection. +Z is forward. Roll the camera about the point on the horizon.
uniform vec4 flight; // course distance, time, pilot offset, thrust
uniform float camera; // smoothed lateral position, independent of steering
uniform vec4 craft; // camera-space aircraft centre and scale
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
// The same world transform places the track, hazards and passing gates.
vec4 coursePoint(vec3 p) {
    float z = p.z-flight.x;
    p.x += bend(p.z)-bend(flight.x)-helm.z*z - camera*9.55;
    p.y += (sin(p.z/61.)-sin(flight.x/61.)-z/61.*cos(flight.x/61.))*2.5-altitude;
    p.z = z+chase;
    return project(p);
}
vec3 finishLight(vec3 c) {
    return mix(c, vec3(.86,.97,1.), viewCfg.w);
}
vec3 mist(vec3 c, float z) {
    vec3 fog = zone == 0 ? vec3(1.,.75,.61) : zone == 1 ? vec3(.73,.89,1.) :
               zone == 2 ? vec3(.54,.72,.69) : vec3(.77,.49,.54);
    return finishLight(mix(c, fog, 1.-exp2(-max(0.,z-flight.x)*(zone==2 ? .010 : .006))));
}
vec3 pilot(vec3 p) {
    p.xy = turn(helm.x)*p.xy;
    p.xz = turn(.12*helm.x)*p.xz;
    return craft.xyz + craft.w*p;
}
