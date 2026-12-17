in vec3 world;
in float lighting;
in vec2 leafUV;
flat in int material;
uniform sampler2D groundMap, cliffMap, metalMap, leafMap, sky;
out vec4 color;
void main() {
    float dist = max(.0, world.z-flight.x);
    float side = abs(world.x);
    vec3 normal = normalize(cross(dFdx(world),dFdy(world)));
    vec2 st = mix(world.zy, world.xy, smoothstep(.36,.84,abs(normal.z)));
    st = mix(st, world.xz, smoothstep(.55,.86,abs(normal.y)));
    if (material != 2) st.y += sin(world.z*.45+world.x*.2)*.37+cos(world.z*.177)*.83;
    float ambient = smoothstep(0.,6.,world.y);
    float shadowLine = world.x+6.+sin(world.z*.063)*10.+sin(world.z*.166)*2.8;
    float shade = mix(.45,1.,smoothstep(-2.,1.,shadowLine+world.y*.63));
    float under = min(abs(world.z-112.),min(abs(world.z-346.),abs(world.z-586.)));
    if (zone<2) shade *= .49+.51*smoothstep(5.,12.,under);
    float band = mod(world.z,24.);
    float lamps = exp2(-.55*length(vec2(side-14., min(band,24.-band))));
    vec3 c;
    if (material == 0) {
        vec2 floorUV = world.xz/27.;
        vec3 ground = texture(groundMap, floorUV).rgb;
        float grit = texture(groundMap, floorUV*3.78).g;
        c = ground*(.44+.82*grit);
        float patches = texture(metalMap, floorUV*.42).r;
        c *= .8+.32*patches;
        if (zone == 0) c *= vec3(1.22,1.16,1.17)*shade;
        if (zone == 1) c = mix(c*vec3(.57,.86,1.08), vec3(.85,.96,1.),.15)*shade;
        if (zone == 2) {
            vec2 waves = (texture(groundMap, world.xz*vec2(.032,.14)).gr-.4)*.39;
            waves.x += .052*sin(world.z*7.2+sin(world.x*2.3)+waves.y*22.);
            float stripe = abs(world.x-flight.z*9.55+waves.x*18.);
            vec3 river = mix(vec3(.094,.164,.083), vec3(.58,.88,.92), (1.-smoothstep(1.,12.,stripe))*.72);
            vec3 reflection = texture(sky, vec2(.57+world.x*.012, .87)+waves).rgb;
            c = mix(river*(reflection+.28)+waves.x*1.8, c, smoothstep(10.,14.,side))*shade;
        }
        if (zone == 3) c *= vec3(.75,.69,.8)*(.65+.4*smoothstep(.0,1.,mod(world.z,16.)));
        c *= 1.-.52*smoothstep(9.,18.,side);
        vec2 delta = world.xz-vec2(flight.z*12.,flight.x);
        c *= 1.-.79*exp2(-dot(delta*vec2(.37,.31),delta*vec2(.37,.31)));
        c += vec3(.025,.37,.92)*exp2(-.48*length(delta+vec2(.0,3.)));
        vec2 rock = world.xz-vec2(obstacle.y,flight.x+obstacle.x);
        c *= 1.-.68*exp2(-.28*length(rock));
    } else if (material == 1 || material == 6) {
        vec3 base = texture(cliffMap, st*vec2(.045,.061)).rgb;
        float grain = texture(cliffMap, st*.22).g;
        c = base*(.76+grain)*(.52+.68*lighting)*(.52+.48*ambient);
        if (zone == 0) c *= vec3(1.47,1.09,1.02)*shade;
        if (zone == 1) {
            c = mix(vec3(.018,.18,.4), vec3(.62,1.,1.18), c.g);
            c = mix(c,vec3(.94,1.,1.),smoothstep(.22,.98,abs(normal.y))*.79)*(.46+.58*lighting)*(.7+.3*shade);
        }
        if (zone == 2) c *= vec3(.58,.88,.46)*shade;
        if (zone == 3) c *= vec3(.72,.59,.75);
        if (material == 6) {
            c *= vec3(.92,.66,.59);
            c += (1.-smoothstep(.01,.08,abs(world.y-.66)))*vec3(1.1,.24,.035);
        }
    } else if (material == 2) {
        c = texture(metalMap, st*.121).rgb*(.33+.67*lighting)+vec3(.048,.077,.128);
        c *= .47+.53*smoothstep(.0,.5,fract(st.y*.68));
        vec2 grid = abs(fract(st*vec2(.2,.39))-.5);
        if (max(grid.x,grid.y)>.478) c *= .42;
        c += vec3(.38,.13,.03)*exp2(-.4*abs(world.y-1.));
    } else if (material == 5) {
        vec4 tree = texture(leafMap,leafUV);
        if (tree.a < .35) discard;
        c = tree.rgb/tree.a*vec3(1.65,2.5,1.07)*(.42+shade*.86)*(.56+.63*smoothstep(.0,18.,world.y));
    } else {
        c = material == 3 ? vec3(.28,1.,1.65) : vec3(1.55,.64,.09);
    }
    c += vec3(.03,.44,1.)*lamps*(1.-ambient);
    vec3 fog = zone == 0 ? vec3(1.,.75,.61) : zone == 1 ? vec3(.73,.89,1.) :
               zone == 2 ? vec3(.54,.72,.69) : vec3(.77,.49,.54);
    float haze = 1.-exp2(-dist*(zone==2 ? .010 : .006));
    color = vec4(mix(c,fog,haze), obstacle.w);
}
