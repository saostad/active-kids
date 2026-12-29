in vec3 world;
in float lighting;
flat in int material;
uniform sampler2D noiseMap;
out vec4 color;
void main() {
    float dist = max(.0, world.z-flight.x);
    float side = abs(world.x);
    float shadow = world.x+6.+sin(world.z*.063)*10.+world.y*.63;
    float sun = smoothstep(-3.,2.,shadow);
    if (zone<2) {
        float z = mod(world.z,768.);
        float under = min(abs(z-112.),min(abs(z-346.),abs(z-586.)));
        sun *= smoothstep(5.,13.,under);
    }
    vec3 shade = mix(zone==0 ? vec3(.57,.49,.67) : vec3(.51,.67,.89),vec3(1.),sun);
    vec3 c;
    if (material == 0) {
        vec2 cell = world.xz/3.2;
        vec2 e = clamp((abs(fract(cell*.5)-.5)*2.-.5)/max(fwidth(cell),vec2(.025)),-1.,1.);
        float check = e.x*e.y*(1.-smoothstep(36.,128.,dist));
        vec3 grain = texture(noiseMap, world.xz*.022).rgb;
        float stripe = abs(side-12.);
        if (zone == 0) {
            c = mix(vec3(.79,.37,.21),vec3(1.,.78,.43),.63+.31*grain.x-.22*smoothstep(7.,14.,side));
            c *= .95+.08*check+.08*grain.y;
        } else if (zone == 1) {
            float frost = smoothstep(.48,.72,grain.y+.02*check);
            c = mix(vec3(.22,.59,.89),vec3(.89,.98,1.),.4+.59*frost);
            c += vec3(.26,.32,.37)*pow(1.-abs(grain.x*2.-1.),12.)*smoothstep(6.,13.,side);
        } else if (zone == 2) {
            vec2 ripple = texture(noiseMap,world.xz*vec2(.026,.067)+flight.y*vec2(.018,.025)).gb;
            float surf = smoothstep(.24,.84,grain.x*.6+ripple.y*.4);
            c = mix(vec3(.018,.26,.32),vec3(.12,.76,.74),.42*surf+.47*grain.z);
            c += vec3(.13,.24,.28)*smoothstep(.53,.92,ripple.x+.06*surf);
            c += vec3(.36,.49,.47)*smoothstep(.62,.88,grain.z)*smoothstep(7.,13.,side);
        } else {
            vec2 seams = abs(fract(cell*.5)-.5);
            float line = 1.-smoothstep(.0,.025+dist*.0008,min(seams.x,seams.y));
            c = vec3(.21,.22,.38)*(.9+.25*grain.x+.12*check-.6*line);
            float dash = abs(mod(world.z+side*.78,16.)-8.);
            c += vec3(.37,.20,.91)*(1.-smoothstep(.06,.28,dash))*smoothstep(5.,9.,side);
        }
        c *= shade*(1.-.50*smoothstep(10.,18.,side));
        // Cast shadow and exhaust reflection follow the same pose as the hull.
        vec2 delta = world.xz-vec2(flight.z*12.,flight.x);
        float lift = max(0.,craft.y+altitude);
        vec2 penumbra = delta/(craft.w*vec2(2.7,2.15)+lift*.24);
        c *= 1.-.76*exp2(-dot(penumbra,penumbra))*clamp(1.-lift*.11,0.,1.);
        c += vec3(.02,.27,.92)*exp2(-.76*length(delta+vec2(.0,2.)))*(.53+flight.w);
        vec2 rock = world.xz-vec2(obstacle.y,flight.x+obstacle.x);
        c *= 1.-.69*exp2(-.31*length(rock*vec2(.7,1.)));
        // Thin continuous filaments with luminous runway markers.
        float dash = 1.-smoothstep(2.,3.,abs(mod(world.z,12.)-6.));
        vec3 rail = zone==3 ? vec3(1.,.32,.085) : vec3(.19,.78,1.);
        c += rail*(.32+.68*dash)*(exp2(-stripe*6.)+.34*exp2(-stripe*1.9))*(1.+.5*flight.w);
    } else if (material == 1 || material == 6) {
        vec2 q = vec2(world.x+world.z,world.y*2.);
        vec3 grain = texture(noiseMap,q*.016).rgb;
        float h = smoothstep(0.,30.,world.y);
        float strata = world.y*.134+grain.x*.27+.17*sin(q.x*.065);
        float band = fract(strata);
        float vein = smoothstep(.67,.79,band)*(1.-smoothstep(.83,.98,band));
        vec3 normal = normalize(cross(dFdx(world),dFdy(world)));
        float top = smoothstep(.35,.8,abs(normal.y));
        if (zone == 0) {
            c = mix(vec3(.52,.155,.13),vec3(.99,.53,.24),.23+.49*h+.28*grain.g);
            c += vec3(.19,.115,.046)*(vein+.85*top);
            c = mix(c,vec3(1.,.68,.34),h*h*.56);
        } else if (zone == 1) {
            float frost = smoothstep(.52,.84,grain.z*.5+.50*h+.35*top);
            c = mix(vec3(.07,.25,.55),vec3(.39,.89,1.),.34*grain.y+.54*h+.16*vein);
            c = mix(c,vec3(.96,.99,1.),max(top*.9,frost));
        } else if (zone == 2) {
            c = mix(vec3(.035,.19,.22),vec3(.47,.78,.22),.39*grain.x+.44*top+.17*h);
        } else {
            c = mix(vec3(.18,.15,.32),vec3(.69,.31,.47),h+.26*grain.x);
        }
        c *= (.56+.73*lighting)*(.69+.31*smoothstep(0.,7.,world.y))*shade;
        c += vec3(.16,.13,.20)*(1.-h)*(.9-lighting*.45);
        if (material == 6) {
            // Obsidian base, bright collision band and a warm pulse up the facets.
            float heat = .5+.5*cos(world.y*2.7-flight.y*5.);
            c = mix(vec3(.25,.025,.073),vec3(1.,.21,.055),smoothstep(.0,.85,lighting));
            c *= .76+.23*grain.x+.13*heat;
            float d = abs(world.y-2.4);
            c += vec3(1.,.47,.08)*(exp2(-3.5*d)+1.-smoothstep(.08,.20,d));
            c += vec3(.96,.13,.035)*exp2(-7.*abs(d-.50));
        }
    } else if (material == 2) {
        float panel = abs(fract(world.z*.25)-.5);
        c = vec3(.32,.36,.57)*(.34+.78*lighting)*(.72+.28*smoothstep(.0,.055,panel));
        c += vec3(.48,.16,.04)*exp2(-.46*abs(world.y-1.));
    } else {
        c = material == 3 ? vec3(.28,1.,1.65) : vec3(1.55,.64,.09);
    }
    color = vec4(mist(c,world.z),1.);
}
