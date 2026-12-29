in vec3 world;
in float lighting;
flat in int material;
in vec3 projected;
uniform sampler2D noiseMap, surfaceMap, reflectionMap, sky;
out vec4 color;
void main() {
    float dist = max(.0, world.z-flight.x);
    float side = abs(world.x);
    float shadow = world.x+6.+sin(world.z*.063)*10.+world.y*.63;
    float sun = smoothstep(-3.,2.,shadow);
    if (zone==0) {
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
            vec2 swell = texture(noiseMap,world.xz*vec2(.012,.058)+vec2(0.,flight.y*.009)).gb;
            float shine = smoothstep(.52,.78,swell.y) * (.36+.58*grain.x);
            c = mix(vec3(.014,.12,.24),vec3(.05,.54,.72),grain.g);
            c += vec3(.58,.82,.97)*shine+vec3(.17,.34,.38)*smoothstep(.6,.85,swell.x);
        } else if (zone == 4) {
            vec3 field = mix(vec3(.25,.47,.10),vec3(.86,.76,.19),grain.x);
            float grit = texture(noiseMap,world.xz*.44).r;
            vec3 asphalt = vec3(.24,.24,.30)*(.65+.36*grain.z+.23*grit);
            float markings = (1.-smoothstep(.09,.21,abs(side-4.))) * step(.36,fract(world.z/11.));
            asphalt += vec3(.71,.70,.64)*markings;
            asphalt += vec3(.85,.49,.04)*(1.-smoothstep(.08,.24,abs(side-11.45)));
            c = mix(asphalt,field,smoothstep(11.9,12.25,side));
        } else if (zone == 5) {
            vec2 seabed = world.xz*.037;
            float pattern = texture(noiseMap,seabed+flight.y*vec2(.023,-.04)).g;
            float pool = 1.-smoothstep(.0,.064,abs(pattern-.53));
            c = mix(vec3(.018,.18,.33),vec3(.17,.71,.69),grain.g)+vec3(.11,.28,.24)*pool;
        } else if (zone == 2) {
            // Depth changes from the pale gravel in the shallows to the
            // emerald channel. Reflection coordinates belong to this viewport.
            vec2 st = projected.xy/projected.z*.5+.5;
            vec2 ripple = texture(noiseMap,world.xz*vec2(.042,.16)+flight.y*vec2(.036,.056)).gb-.5;
            ripple += .45*(texture(noiseMap,world.xz*vec2(.11,.48)+flight.y*vec2(-.026,.094)).br-.5);
            float coast = smoothstep(6.,16.,side+grain.y*3.);
            vec3 bed = mix(vec3(.014,.32,.37),vec3(.26,.76,.57),coast+.22*grain.r);
            float caustic = 1.-smoothstep(.018,.087,abs(grain.g-.49+.13*ripple.y));
            bed += vec3(.1,.19,.125)*caustic*(.12+coast);
            vec4 mirror = texture(reflectionMap,clamp(st+ripple*vec2(.011,.054),.001,.999));
            vec3 clouds = texture(sky,vec2(.48+helm.z*.16+st.x*.14,.70+st.y*.26)+.04*ripple).rgb;
            vec3 reflected = mix(clouds,mirror.rgb,mirror.a*(1.-smoothstep(58.,116.,dist)));
            float spec = smoothstep(.25,.62,ripple.y+.28*grain.b);
            float fresnel = .32+.51*smoothstep(0.,60.,dist);
            c = mix(bed,reflected,fresnel)+vec3(.04,.134,.13)+spec*spec*vec3(.52,.53,.36);
            float falls = mod(world.z,192.);
            float bank = mod(world.z,384.)<192. ? -world.x : world.x;
            float foam = smoothstep(7.,15.,bank+2.7*grain.y)*(1.-smoothstep(10.,21.,abs(falls-23.)));
            c = mix(c,vec3(.87,.98,.99),foam*(.32+.65*grain.g));
        } else {
            vec2 seams = abs(fract(cell*.5)-.5);
            float line = 1.-smoothstep(.0,.025+dist*.0008,min(seams.x,seams.y));
            c = vec3(.21,.22,.38)*(.9+.25*grain.x+.12*check-.6*line);
            float dash = abs(mod(world.z+side*.78,16.)-8.);
            c += vec3(.37,.20,.91)*(1.-smoothstep(.06,.28,dash))*smoothstep(5.,9.,side);
        }
        c *= shade*(1.-.37*smoothstep(11.,19.,side));
        if (zone == 4) {
            // Dappled shadows are rooted to each orchard row, not the screen.
            float crown = abs(mod(world.z-world.x*.33+12.,24.)-12.);
            c *= 1.-.35*(1.-smoothstep(2.4,6.1,crown+2.*grain.z))*smoothstep(2.,11.,world.x);
            float wheel = abs(mod(world.x+4.,8.)-4.);
            c *= .93+.08*smoothstep(.4,2.,abs(wheel-1.32));
        }
        // Cast shadow and exhaust reflection follow the same pose as the hull.
        vec2 delta = world.xz-vec2(flight.z*12.,flight.x);
        float lift = max(0.,craft.y+altitude+deck);
        vec2 penumbra = delta/(craft.w*vec2(2.7,2.15)+lift*.24);
        c *= 1.-.76*exp2(-dot(penumbra,penumbra))*clamp(1.-lift*.11,0.,1.);
        c += vec3(.02,.27,.92)*exp2(-.76*length(delta+vec2(.0,2.)))*(.53+flight.w);
        vec2 rock = world.xz-vec2(obstacle.y,flight.x+obstacle.x);
        float footprint = length(rock/vec2(obstacle.z,3.8));
        c *= 1.-.8*exp2(-1.3*footprint*footprint);
        if (zone==1 || zone==2 || zone==4 || zone==5) {
            vec2 reflected = rock + vec2((grain.y-.5)*1.5,4.5);
            float lit = exp2(-length(reflected/vec2(obstacle.z*.7,4.)));
            c += vec3(.89,.22,.055)*lit*(.38+grain.y);
        }
        // Thin continuous filaments with luminous runway markers.
        float dash = 1.-smoothstep(2.,3.,abs(mod(world.z,12.)-6.));
        vec3 rail = zone==4 ? vec3(1.,.65,.085) : vec3(.19,.78,1.);
        float strength = zone == 2 ? .09 : zone == 1 || zone == 5 ? .3 : 1.;
        c += rail*(.32+.68*dash)*(exp2(-stripe*6.)+.34*exp2(-stripe*1.9))*(1.+.5*flight.w)*strength;
    } else if (material >= 31) {
        vec3 extra[12] = vec3[12](
            vec3(.63,.81,.135),vec3(1.,.36,.04),vec3(1.,.81,.02),vec3(.28,.10,.015),
            vec3(.94,.11,.11),vec3(1.,.85,.55),vec3(.96,.08,.29),vec3(.025,.02,.07),
            vec3(.86,.97,1.),vec3(.03,.12,.25),vec3(.54,.86,.96),vec3(.075,.31,.46));
        c = extra[material-31]*(.51+.64*lighting);
        if (material==31 || material==32) {
            float leaves = texture(noiseMap,vec2(world.x+world.z,world.y)*.29).r;
            c *= .73+.47*leaves;
        }
        if (material>=37) {
            float beam = texture(noiseMap,world.xz*.028+vec2(.0,flight.y*.031)).x;
            c += vec3(.06,.18,.29)*beam;
        }
    } else if (material >= 16) {
        // Barn, timber, leaves, wheat, then the coral garden.
        vec3 colors[13] = vec3[13](
            vec3(.85,.13,.095),vec3(1.,.95,.82),vec3(.39,.18,.08),vec3(.33,.66,.11),
            vec3(1.,.71,.09),vec3(.11,.23,.32),vec3(.2,.63,.8),vec3(.98,.13,.39),
            vec3(.98,.45,.11),vec3(.045,.26,.43),vec3(.06,.73,.52),vec3(1.,.80,.14),vec3(.21,.61,.61));
        c = colors[material-16]*(.48+.66*lighting);
        vec2 paintUV = vec2(world.x+world.z,world.y);
        float grain = texture(surfaceMap,paintUV*.081).g;
        c *= .83+.29*grain;
        if (material==22) {
            float gloss = smoothstep(.62,.82,fract((paintUV.x+.64*paintUV.y)*.47));
            c = mix(vec3(.035,.15,.25),vec3(.55,.85,1.),.32+.4*gloss);
        }
        if (material==19) c *= .79+.39*texture(noiseMap,paintUV*.22).r;
        if (material==16 || material==18) {
            float planks = abs(fract(paintUV.x*.82)-.5);
            c *= 1.-.22*smoothstep(.43,.5,planks);
        }
        c *= .68+.32*smoothstep(-2.,6.,world.y);
        if (zone == 5) {
            float beam = texture(noiseMap,world.xz*.028+vec2(.0,flight.y*.031)).x;
            c += vec3(.07,.22,.25)*smoothstep(.57,.83,beam);
            if (material==25 || material==28) {
                vec3 relief = texture(surfaceMap,paintUV*.17).rgb;
                c *= .3+1.48*relief;
                float ripple = texture(noiseMap,paintUV*.044+flight.y*vec2(.009,-.028)).g;
                c += vec3(.03,.12,.16)*(1.-smoothstep(.01,.059,abs(.54-ripple)));
            }
        }
    } else if (material == 1 || material == 15) {
        vec2 q = vec2(world.x+world.z,world.y*2.);
        vec3 grain = texture(noiseMap,q*.016).rgb;
        float h = smoothstep(0.,30.,world.y);
        float strata = world.y*.134+grain.x*.27+.17*sin(q.x*.065);
        float band = fract(strata);
        float vein = smoothstep(.67,.79,band)*(1.-smoothstep(.83,.98,band));
        vec3 normal = normalize(cross(dFdx(world),dFdy(world)));
        float top = smoothstep(.35,.8,abs(normal.y));
        vec2 uv = mix(world.zy,world.xy,abs(normal.z));
        uv = mix(uv,world.xz,top);
        vec3 surface = texture(surfaceMap,uv*.075).rgb;
        if (zone == 0) {
            c = mix(vec3(.52,.155,.13),vec3(.99,.53,.24),.23+.49*h+.28*grain.g);
            c += vec3(.19,.115,.046)*(vein+.85*top);
            c = mix(c,vec3(1.,.68,.34),h*h*.56);
        } else if (zone == 1) {
            float frost = smoothstep(.52,.84,grain.z*.5+.50*h+.35*top);
            c = mix(vec3(.07,.25,.55),vec3(.39,.89,1.),.34*grain.y+.54*h+.16*vein);
            c = mix(c,vec3(.96,.99,1.),max(top*.9,frost));
        } else if (zone == 2) {
            float moss = smoothstep(.5,.84,grain.g*.66+top*.56+.22*grain.x);
            c = mix(vec3(.44,.46,.45),vec3(.26,.49,.105),moss);
            c *= .13+1.87*surface;
        } else {
            c = mix(vec3(.18,.15,.32),vec3(.69,.31,.47),h+.26*grain.x);
        }
        c *= (.56+.73*lighting)*(.69+.31*smoothstep(0.,7.,world.y))*shade;
        c += vec3(.16,.13,.20)*(1.-h)*(.9-lighting*.45);
        c *= .76+.57*surface;
    } else if (material == 6) {
        c = mix(vec3(.24,.58,.77),vec3(.93,.98,1.),smoothstep(-.8,1.35,world.y))*(.63+.48*lighting);
    } else if (material == 7 || material == 9) {
        float moss = texture(surfaceMap,(world.xy+world.z)*.11).g;
        c = (material==7 ? vec3(.26,.32,.28) : vec3(.27,.69,.18))*(.42+lighting)*(.58+moss);
    } else if (material == 8) {
        vec2 q = vec2(world.z*.15,world.y*.009+flight.y*.24);
        q.x += .061*texture(noiseMap,vec2(world.z*.14,world.y*.035+flight.y*.23)).g;
        vec2 flow = texture(noiseMap,q).rg;
        flow += .38*texture(noiseMap,q*vec2(2.8,3.4)+vec2(0.,flight.y*.21)).gb;
        float froth = 1.-smoothstep(.3,5.,world.y);
        c = mix(vec3(.16,.56,.63),vec3(.93,1.,1.),smoothstep(.17,1.08,flow.x+froth*.6));
        c += .19*smoothstep(.65,1.,flow.y);
        c += .16*(texture(noiseMap,q*vec2(2.1,9.)+flight.y*vec2(0.,.6)).r-.5);
    } else if (material == 10) {
        c = vec3(1.,.275,.058)*(.51+.66*lighting);
    } else if (material == 11) {
        vec2 grid = abs(fract(vec2(world.x+world.z,world.y+world.z)*.125)-.5);
        float seam = smoothstep(.459,.491,max(grid.x,grid.y));
        c = mix(vec3(.16,.21,.33),vec3(.56,.64,.75),lighting*.82)*(.84-.42*seam);
        c *= .52+.84*texture(surfaceMap,vec2(world.x+world.z,world.y)*.104).g;
        float h = abs(mod(world.y,3.)-1.5);
        float v = abs(mod(world.z,16.)-8.);
        c += vec3(.4,.13,.05)*exp2(-1.8*h);
        c *= .47+.53*smoothstep(.0,4.,v);
        c += vec3(.035,.11,.32)*smoothstep(10.,16.,world.y);
    } else if (material == 12) {
        vec2 q = abs(fract(world.xy*vec2(.45,1.1))-.5);
        c = vec3(.13,.14,.46)+vec3(.44,.56,.74)*smoothstep(.43,.5,max(q.x,q.y));
    } else if (material == 13) {
        c = vec3(1.4,.71,.12)*(.92+.3*sin(flight.y*3.));
    } else if (material == 14) {
        c = vec3(.48,.07,.08)+vec3(1.,.29,.04)*pow(.5+.5*cos(world.z*.21+flight.y*4.),6.);
    } else if (material == 2) {
        float panel = abs(fract(world.z*.25)-.5);
        c = vec3(.32,.36,.57)*(.34+.78*lighting)*(.72+.28*smoothstep(.0,.055,panel));
        c += vec3(.48,.16,.04)*exp2(-.46*abs(world.y-1.));
    } else {
        c = material == 3 ? vec3(.28,1.,1.65) : vec3(1.55,.64,.09);
    }
    color = vec4(mist(c,world.z),1.);
}
