#version 300 es
precision highp float;
precision highp int;

// Shared by every Trail Dash shader. The road is a table of frames; things on it are given by
// their offset to the side, their height and their distance, and bend with it.
uniform float uExtraWidth;
uniform vec4 uEye;    // position, time in seconds
uniform vec4 uRight;  // camera right, tan(half width)
uniform vec4 uUp;     // camera up, tan(half height)
uniform vec4 uAhead;  // camera direction, distance along the road where the next level begins
uniform vec4 uRunner; // distance, sideways place, speed 0..1, how far into a boost 0..1

struct Zone {
    vec4 skyHigh;   // colour, stars
    vec4 skyLow;    // colour, clouds
    vec4 sun;       // colour, size
    vec4 sunWay;    // direction, height of the ridge on the horizon
    vec4 ambient;   // colour, northern lights
    vec4 ridge;     // colour, jaggedness
};
layout(std140) uniform Sky { Zone zone; };

struct Land {
    vec4 roadA;     // colour, how the road glows
    vec4 roadB;     // colour, pattern
    vec4 kerbA;     // colour, gloss
    vec4 kerbB;     // colour, glow
    vec4 top;       // land near the road, land height
    vec4 side;      // slopes, width of the bank beside the road
    vec4 low;       // sea, clouds or ice below, its height
    vec4 accent;    // colour, kind of surface below: 0 water, 1 clouds, 2 solid, 3 grid of light
};
layout(std140) uniform Lands { Land land[2]; };

uniform sampler2D uNoise;

uniform highp sampler2DArray uMaterialMaps;
uniform vec2 uStorm;  // cumulative detail and transition weight
uniform vec4 uLamp;   // world position and lamp intensity
bool weather(float level) { return uStorm.x >= level && uStorm.y > 0.; }

float seaHeight(vec2 xz, float t) {
    vec3 phase = vec3(dot(xz,vec2(.34,.22)),dot(xz,vec2(-.58,.37)),dot(xz,vec2(.17,-.83)));
    return dot(sin(phase - t * vec3(1.93,2.53,2.88)), vec3(.57,.32,.21));
}

// XY tangent normals, perceptual roughness, then microsurface height.
vec4 material(vec2 uv, float layer) {
    return texture(uMaterialMaps, vec3(uv,layer));
}
vec3 relief(vec3 n, vec2 uvNormal) {
    vec3 axis = abs(n.y) < .85 ? vec3(0.,1.,0.) : vec3(0.,0.,1.);
    vec3 t = normalize(cross(axis,n));
    return normalize(n + t*uvNormal.x + cross(n,t)*uvNormal.y);
}

// Cloud shadows and the horizon are also sampled by the wet road and water.
vec3 cloudLight(vec3 dir) {
    vec2 uv = dir.xz / (max(.0,dir.y)+.24) * .17;
    float t = uEye.w;
    vec4 top = material(uv + t*vec2(.009,.003),6.);
    vec4 low = material(uv*2.4 + top.rg*.026 + t*vec2(.023,.011),6.);
    float density = smoothstep(.24,.76,.67*top.a + .33*low.a);
    float edge = clamp(.6 - .65*top.r - .23*low.g,0.,1.);
    vec3 bright = mix(vec3(.30,.47,.59),vec3(.68,.74,.80),edge);
    vec3 cloud = mix(bright,vec3(.018,.042,.088),density);
    float glint = max(0.,dot(dir,zone.sunWay.xyz));
    cloud += zone.sun.rgb * pow(glint,9.) * (1.-.9*density);
    return mix(zone.skyLow.rgb,cloud,smoothstep(-.02,.22,dir.y));
}

// The single lens lights back faces only through the ambient term. The specular
// lobe widens with roughness and the beam falls away with squared distance.
vec3 spill(vec3 p, vec3 n, vec3 eye, vec3 albedo, float rough) {
    if (uLamp.w <= 0.) return vec3(0.);
    vec3 d = uLamp.xyz - p;
    float d2 = max(.05,dot(d,d));
    vec3 l = d * inversesqrt(d2);
    float diffuse = max(dot(l,n),0.);
    float spec = pow(max(dot(normalize(l+eye),n),0.),mix(110.,5.,rough));
    float falloff = uLamp.w * 108. / (15.+d2);
    return vec3(1.,.405,.094) * falloff *
        (albedo*(.13+diffuse) + spec*(1.2-.96*rough) + .028);
}

vec3 fogged(vec3 color, vec3 p) {
    vec3 d = p - uEye.xyz;
    float far = length(d);
    float t = clamp((far - 30.0) / 142.0, 0.0, 1.0);
    vec3 way = d / far;
    vec3 haze = mix(zone.skyLow.rgb, zone.sun.rgb, 0.35 * pow(max(dot(way, zone.sunWay.xyz), 0.0), 6.0));
    if (weather(7.)) {
        float low = exp2(-max(p.y,0.)*.15);
        float density = (.0062 + .016*low) * max(far - 6.,0.);
        float bank = texture(uNoise,p.xz*.016+uEye.w*vec2(.008,.0)).b;
        vec3 mist = mix(vec3(.21,.34,.45),vec3(.62,.76,.82),low*bank);
        color = mix(color, mist, (1.-exp2(-density*(.6+.92*bank))) * uStorm.y);
    }
    return mix(color, haze, t * t * (3.0 - 2.0 * t));
}
