precision highp int;
// Shared chase projection. +Z is forward. Roll the camera about the point on the horizon.
uniform vec4 flight; // course distance, time, pilot offset, thrust
uniform float camera; // smoothed lateral position, independent of steering
uniform vec4 path;
uniform float deck;
uniform vec2 lens; // focal length and horizon in clip space
uniform float pitch;
uniform vec4 craft; // camera-space aircraft centre and scale
uniform vec4 helm;   // bank, camera roll, heading, normalized airspeed
uniform vec4 viewCfg; // viewport aspect, shakeX, shakeY, takeoff flash
uniform int zone;
uniform vec4 pathBend;
uniform vec4 pathRise; // local wave height and length, gate span / pi, maximum grade
uniform vec4 obstacle; // forward distance, lateral offset, half width, drawing hazard
#define aspect viewCfg.x
const float chase = 13.;
const float altitude = 6.5;
mat2 turn(float angle) {
    float c = cos(angle), s = sin(angle);
    return mat2(c, s, -s, c);
}
float bend(float t) {
    return pathBend.x*sin(t/pathBend.y) + pathBend.z*sin(t/pathBend.w);
}
vec4 project(vec3 p) {
    vec2 xy = turn(helm.y)*p.xy*lens.x;
    return vec4(xy.x + viewCfg.y*p.z, xy.y*aspect + lens.y*p.z + viewCfg.z*p.z, 1.003*p.z - 1.002, p.z);
}
// The same world transform places the track, hazards and passing gates.
vec4 coursePoint(vec3 p) {
    float z = p.z-flight.x;
    p.x += bend(p.z)-bend(flight.x)-helm.z*z - camera*9.55;
    float wave = pathRise.y;
    p.y += (sin(p.z/wave)-sin(flight.x/wave)-z/wave*cos(flight.x/wave))*pathRise.x-altitude-deck;
    float period = pathRise.z;
    if (period > 0.) {
        p.y += pathRise.w * (period*(cos(p.z/period)-cos(flight.x/period))+z*sin(flight.x/period));
    }
    p.z = z+chase;
    return project(p);
}
vec3 finishLight(vec3 c) {
    return mix(c, vec3(.86,.97,1.), viewCfg.w);
}
vec3 mist(vec3 c, float z) {
    vec3 fog = zone == 0 ? vec3(1.,.70,.54) : zone == 1 ? vec3(.71,.88,1.) :
               zone == 2 ? vec3(.44,.69,.60) : zone == 3 ? vec3(.14,.13,.32) :
               zone == 4 ? vec3(.99,.86,.61) : vec3(.025,.32,.48);
    return finishLight(mix(c, fog, 1.-exp2(-max(0.,z-flight.x)*(zone==2 ? .010 : zone==3 ? .0036 : .006))));
}
vec3 attitude(vec3 p, float bank, float nose) {
    p.xy = turn(bank)*p.xy;
    p.yz = turn(-nose)*p.yz;
    p.xz = turn(.12*sin(bank))*p.xz;
    return p;
}
vec3 pilot(vec3 p) {
    return craft.xyz + craft.w*attitude(p, helm.x, pitch);
}
