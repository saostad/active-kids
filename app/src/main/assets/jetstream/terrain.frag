in vec3 world;
in float lighting;
flat in int material;
uniform sampler2D noiseMap;
out vec4 color;
void main() {
    float dist = max(.0, world.z-flight.x);
    float side = abs(world.x);
    // Use the runway's noise and chequered paint instead of photographic detail
    // that crawls across the screen at flight speed.
    float shade = .63+.37*smoothstep(-2.,2.,world.x+6.+sin(world.z*.063)*10.+world.y*.63);
    if (zone<2) {
        float z = mod(world.z,768.);
        float under = min(abs(z-112.),min(abs(z-346.),abs(z-586.)));
        shade *= .59+.41*smoothstep(5.,12.,under);
    }
    vec3 c;
    if (material == 0) {
        vec2 cell = world.xz/3.2;
        vec2 e = clamp((abs(fract(cell*.5)-.5)*2.-.5)/max(fwidth(cell),vec2(.025)),-1.,1.);
        float check = e.x*e.y*(1.-smoothstep(36.,128.,dist));
        vec2 grain = texture(noiseMap, world.xz*.024).rg;
        c = zone == 0 ? vec3(.97,.65,.35) : zone == 1 ? vec3(.68,.89,1.) : vec3(.34,.30,.51);
        c *= (.88+.20*grain.x+.10*check);
        if (zone == 2) {
            float wake = abs(world.x-flight.z*12.+(grain.x-.5)*3.);
            c = mix(vec3(.025,.46,.48),vec3(.46,.94,.96),grain.y*.52+.36*(1.-smoothstep(1.,11.,wake)));
            c += .19*smoothstep(.65,.84,grain.x);
        }
        c *= shade*(1.-.46*smoothstep(10.,18.,side));
        vec2 delta = world.xz-vec2(flight.z*12.,flight.x);
        c *= 1.-.74*exp2(-dot(delta*vec2(.37,.31),delta*vec2(.37,.31)));
        c += vec3(.025,.37,.92)*exp2(-.48*length(delta+vec2(.0,3.)));
        vec2 rock = world.xz-vec2(obstacle.y,flight.x+obstacle.x);
        c *= 1.-.68*exp2(-.28*length(rock));
        // Continuous edge lights and moving dashes make speed visible in the periphery.
        float rail = abs(side-12.);
        float dash = 1.-smoothstep(2.,3.,abs(mod(world.z,12.)-6.));
        c += vec3(.16,.75,1.)*(.24+.76*dash)*exp2(-rail*3.)*(1.+flight.w);
    } else if (material == 1 || material == 6) {
        vec2 q = vec2(world.x+world.z,world.y*2.);
        float grain = texture(noiseMap,q*.035).g;
        float layer = smoothstep(.45,.56,fract(world.y*.18+grain*.32));
        c = zone == 0 ? mix(vec3(.76,.28,.14),vec3(1.,.58,.25),layer) :
            zone == 1 ? mix(vec3(.16,.52,.89),vec3(.77,.98,1.),layer) :
            zone == 2 ? mix(vec3(.14,.42,.22),vec3(.47,.74,.24),grain) : vec3(.52,.32,.55);
        c *= (.46+.76*lighting)*(.64+.36*smoothstep(0.,7.,world.y))*shade;
        if (material == 6) {
            c = vec3(.83,.16,.11)*(.42+.66*lighting);
            c += vec3(1.,.72,.16)*(1.-smoothstep(.12,.24,abs(world.y-2.4)));
        }
    } else if (material == 2) {
        c = vec3(.36,.39,.57)*(.28+.82*lighting);
        c += vec3(.38,.13,.03)*exp2(-.4*abs(world.y-1.));
    } else {
        c = material == 3 ? vec3(.28,1.,1.65) : vec3(1.55,.64,.09);
    }
    color = vec4(mist(c,world.z),1.);
}
