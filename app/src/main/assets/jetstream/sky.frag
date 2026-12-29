in vec2 uv;
uniform sampler2D sky, noiseMap;
out vec4 color;
void main() {
    vec2 d = turn(-helm.y)*vec2(uv.x*2.-1.-viewCfg.y, (uv.y*2.-1.-lens.y-viewCfg.z)/aspect);
    if (pathRise.z > 0.) d.y -= pathRise.w*sin(flight.x/pathRise.z)*.55;
    vec3 ray = normalize(vec3(d, lens.x));
    if (zone == 3) {
        // A planet below the rails, stars at infinity and a sunlit atmospheric rim.
        vec2 q = d + vec2(helm.z*.75,0.);
        float limb = q.y+.29*q.x*q.x+.16;
        vec2 uvPlanet = q*vec2(.41,.89)+vec2(.13,flight.x*.000027);
        vec3 cloud = texture(noiseMap,uvPlanet).rgb*.52
                   + texture(noiseMap,uvPlanet*3.5).gbr*.30
                   + texture(noiseMap,uvPlanet*10.).brg*.18;
        vec3 sea = mix(vec3(.026,.10,.34),vec3(.08,.56,.87),exp2(-6.*abs(limb)));
        vec3 planet = mix(sea,vec3(.67,.87,1.),smoothstep(.41,.7,cloud.g)*.85);
        planet *= .37+.63*smoothstep(-.4,.45,q.x-limb*.7);
        vec2 star = q*95.;
        float noise = fract(sin(dot(floor(star),vec2(34.,73.)))*472.53);
        float spark = (1.-smoothstep(.03,.2,length(fract(star)-.5)))*step(.946,noise);
        vec3 space = vec3(.019,.015,.092)+vec3(.37,.12,.52)*cloud.r*cloud.r+spark;
        float horizonGlow = length(vec2(q.x-.4,limb*2.1));
        space += vec3(1.,.49,.22)*.024/max(.009,horizonGlow);
        vec2 moon = q-vec2(-.32,.225);
        float radius = length(moon);
        float glow = sqrt(max(0.,.0169-radius*radius));
        vec3 stone = vec3(.96,.56,.36)*(.23+max(0.,dot(vec3(moon,glow),vec3(.66,.71,.21))/.13));
        space = mix(space,stone*(.64+.63*cloud.x),1.-smoothstep(.128,.131,radius));
        vec3 orbit = mix(planet,space,smoothstep(-.008,.008,limb));
        orbit += vec3(.29,.71,1.)*exp2(-62.*abs(limb)) + vec3(.17,.24,.48)*exp2(-9.*abs(limb));
        color = vec4(finishLight(orbit),1.);
        return;
    }
    if (zone == 5) {
        float depth = smoothstep(-.4,.85,ray.y);
        float x = ray.x+.28*ray.y+helm.z*.33;
        float rays = texture(noiseMap,vec2(x*.34+flight.y*.013,.58)).g;
        float beam = pow(max(0.,sin(32.*x+1.8*rays+flight.y*.52)),6.);
        vec3 water = mix(vec3(.012,.042,.19),vec3(.11,.86,.93),depth);
        water += vec3(.26,.85,1.)*beam*depth*rays*.65;
        water += vec3(.29,.80,.89)*exp(-4.*length(d-vec2(-.16,.5)));
        color = vec4(finishLight(water),1.);
        return;
    }
    vec2 st = vec2(.526+(atan(ray.x, ray.z)+helm.z)*.159, clamp(.999-asin(ray.y)*.637, .48, .997));
    vec3 clouds = texture(sky, st).rgb;
    float high = smoothstep(.0, .34, ray.y);
    vec3 c = mix(vec3(.95,.78,.69), vec3(.055,.36,.81), high);
    c = mix(c, clouds, .43);
    // A low amber sun over the mesa, a polar glow over the ice.
    if (zone == 0) {
        c = mix(vec3(1.,.63,.39), vec3(.24,.23,.55), smoothstep(-.02,.57,ray.y));
        c += (clouds-.48)*vec3(.84,.57,.46);
    }
    if (zone == 1) {
        vec2 q = vec2(ray.x+helm.z,ray.y);
        float band = .26+.09*sin(q.x*4.+flight.y*.23)+texture(noiseMap,vec2(q.x*.36,flight.y*.015)).x*.1;
        float curtain = exp2(-15.*abs(q.y-band));
        c = mix(vec3(.76,.72,.94),vec3(.023,.079,.25),smoothstep(-.08,.38,ray.y));
        c += mix(vec3(.03,.93,.74),vec3(.43,.22,.87),clouds.g)*curtain;
    }
    if (zone == 2) c = clouds*1.18;
    if (zone == 4) c = mix(vec3(1.,.87,.63),vec3(.15,.62,.97),high)+.24*(clouds-.5);
    {
        float sun = length(d-vec2(.17-helm.z,zone == 0 ? .225 : .32));
        vec3 light = zone == 0 ? vec3(1.,.58,.23) : vec3(.69,.88,1.);
        c += light * (.38*exp2(-7.*sun) + .32*exp2(-24.*sun));
        c = mix(c, vec3(1.,.965,.79), 1.-smoothstep(.049,.052,sun));
    }
    color = vec4(finishLight(c), 1.);
}
