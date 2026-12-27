#version 300 es
precision highp float;
precision highp int;

// Shared by every Trail Dash shader. The road is a table of frames; things on it are given by
// their offset to the side, their height and their distance, and bend with it.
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

vec3 fogged(vec3 color, vec3 p) {
    vec3 d = p - uEye.xyz;
    float far = length(d);
    float t = clamp((far - 30.0) / 142.0, 0.0, 1.0);
    vec3 way = d / far;
    vec3 haze = mix(zone.skyLow.rgb, zone.sun.rgb, 0.35 * pow(max(dot(way, zone.sunWay.xyz), 0.0), 6.0));
    return mix(color, haze, t * t * (3.0 - 2.0 * t));
}
