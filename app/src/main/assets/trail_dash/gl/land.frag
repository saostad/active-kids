in vec3 vPosition;
in float vHeight;
in float vNear;
in float vCrest;
flat in int vLand;
uniform sampler2D uStone;
out vec4 color;

void main() {
    Land l = land[vLand];
    vec3 view = normalize(uEye.xyz - vPosition);
    float far = length(uEye.xyz - vPosition);
    vec3 lit;
    if (vHeight <= 0.0) {
        float t = uEye.w;
        float kind = l.accent.a;
        vec2 q = vPosition.xz;
        vec2 wave = texture(uNoise, q * 0.021 + vec2(t * 0.013, t * 0.008)).rg + texture(uNoise, q * 0.047 - vec2(t * 0.011, -t * 0.016)).gb - 1.0;
        vec3 n = normalize(vec3(wave.x * 0.5, 1.0, wave.y * 0.5));
        float edge = pow(1.0 - max(dot(n, view), 0.0), 3.0);
        vec3 mirror = reflect(-view, n);
        vec3 deep = l.low.rgb * l.low.rgb;
        float shore = smoothstep(-2.4, 0.0, vHeight);
        if (weather(4.) && kind < .5) {
            vec4 longWave = material(q*.052 - t*vec2(.013,.024),5.);
            vec4 chop = material(q.yx*.139 + t*vec2(.053,.026),5.);
            vec4 ripples = material(q*.31 - t*vec2(.061,.027),5.);
            vec2 slope = (longWave.rg-.5)*.79 + (chop.gr-.5)*.58 + (ripples.rg-.5)*.31;
            slope += .18*vec2(cos(dot(q,vec2(.34,.22))-1.93*t),cos(dot(q,vec2(-.58,.37))-2.53*t));
            n = normalize(vec3(slope.x,1.,slope.y));
            float fresnel = .047+.92*pow(1.-clamp(dot(n,view),0.,1.),4.);
            float depth = max(0.,-vHeight);
            vec3 body = mix(vec3(.028,.36,.34),vec3(.003,.043,.097),1.-exp2(-depth*.47));
            vec3 sunlit = body * (.53+.66*max(dot(n,zone.sunWay.xyz),0.));
            vec3 ray = reflect(-view,n);
            vec3 water = mix(sunlit,cloudLight(ray),fresnel);
            float crest = vCrest + .64*(longWave.a-.5)+.54*(chop.a-.5)+.38*(ripples.a-.5);
            float breaker = smoothstep(.57,.92,crest) + (1.-smoothstep(0.,1.8,depth)) * smoothstep(.35,.64,chop.a);
            float foam = clamp(breaker * (.41+.59*smoothstep(.28,.68,ripples.a)),0.,1.);
            water = mix(water,vec3(.67,.89,.92),foam);
            water += spill(vPosition,n,view,body,longWave.b) * 2.2;
            lit = mix(deep,water,uStorm.y);
        } else if (kind < 0.5) {
            lit = deep * (zone.ambient.rgb + zone.sun.rgb * 0.5) * (1.0 + shore * 1.4) + mix(zone.skyLow.rgb, zone.skyHigh.rgb, 0.35) * edge * 0.75;
            lit += zone.sun.rgb * pow(max(dot(mirror, zone.sunWay.xyz), 0.0), 90.0) * 1.6;
            float foam = smoothstep(0.60, 0.70, shore * 0.62 + texture(uNoise, q * 0.09 + t * 0.02).r * 0.45);
            lit = mix(lit, vec3(0.92) * (zone.ambient.rgb + zone.sun.rgb * 0.6), foam * step(-2.4, vHeight));
            if (l.roadB.a > 4.5) {
                vec2 swell = texture(uNoise, q*.023+vec2(t*.015,-t*.01)).gb;
                float sea = 1.-smoothstep(.011,.052,abs(swell.x+.22*swell.y-.64));
                lit += sea*vec3(.056,.19,.21)*(.26+.8*edge);
                if (l.roadB.a > 6.5) lit += vec3(.09,.3,.48)*pow(max(0.,wave.x+wave.y),3.);
            }
        } else if (kind < 1.5) {
            float puff = texture(uNoise, q * 0.0024 + t * 0.0012).r * 0.6 + texture(uNoise, q * 0.0083 - t * 0.002).g * 0.4;
            lit = mix(deep, vec3(1.0), smoothstep(0.32, 0.72, puff)) * (zone.ambient.rgb * 0.75 + zone.sun.rgb * 0.45);
        } else if (kind < 2.5) {
            lit = deep * (zone.ambient.rgb + zone.sun.rgb * 0.75) * (0.8 + 0.4 * texture(uNoise, q * 0.05).r);
            lit += zone.skyLow.rgb * edge * 0.5 + zone.sun.rgb * pow(max(dot(mirror, zone.sunWay.xyz), 0.0), 70.0);
        } else {
            vec2 g = abs(fract(q / 7.0) - 0.5) * 7.0;
            float w = clamp(far * 0.0035, 0.03, 0.6);
            float wire = 1.0 - smoothstep(w, w * 2.2, 3.5 - max(g.x, g.y));
            lit = deep + l.accent.rgb * wire * 0.8 / (1.0 + far * 0.012);
        }
    } else {
        // Flat faces keep the look of cut paper and stone.
        vec3 n = normalize(cross(dFdx(vPosition), dFdy(vPosition)));
        if (n.y < 0.0) n = -n;
        float steep = 1.0 - smoothstep(0.62, 0.86, n.y);
        vec2 q = vPosition.xz;
        float grain = texture(uNoise, q * 0.09).r;
        // Soft squares in the grass, the way classic levels are painted.
        vec2 cell = q / 3.2;
        vec2 e = clamp((abs(fract(cell * 0.5) - 0.5) * 2.0 - 0.5) / max(fwidth(cell), vec2(0.02)), -1.0, 1.0);
        float check = mix(0.5 + 0.5 * e.x * e.y, 0.5, smoothstep(25.0, 110.0, far));
        vec3 top = l.top.rgb * (0.80 + 0.16 * check + 0.22 * grain);
        if (l.roadB.a > 2.5) {
            float drift = texture(uNoise,q*.016).r;
            top = l.top.rgb*(.78+.17*grain+.18*drift);
        }
        vec3 rock = l.side.rgb * (0.72 + 0.4 * texture(uNoise, vec2(q.x + q.y, vPosition.y * 2.4) * 0.06).g);
        vec3 grainColor = texture(uStone,vec2(q.x+q.y,vPosition.y)*.097).rgb;
        rock *= .53+1.14*grainColor;
        float beach = (1.0 - smoothstep(0.3, 1.6, vHeight)) * step(l.accent.a, 0.5);
        vec3 base = mix(mix(top, rock, steep), vec3(0.96, 0.85, 0.62), beach);
        base *= base;
        float sun = clamp(dot(n, zone.sunWay.xyz) * 0.7 + 0.3, 0.0, 1.0);
        if (weather(2.)) {
            vec4 m = material(q*.21,0.);
            n = relief(n,m.rg-.5);
            sun = clamp(dot(n,zone.sunWay.xyz)*.7+.3,0.,1.);
            vec3 basalt = mix(vec3(.053,.082,.095),vec3(.22,.24,.21),m.a)*(.47+.83*grainColor);
            base = mix(base,basalt,uStorm.y);
            lit = spill(vPosition,n,view,base,m.b);
        } else lit = vec3(0.);
        lit += base * (zone.sun.rgb * sun * 1.35 + zone.ambient.rgb * 0.85);
        // The road's own shadow on the ground next to it.
        lit *= 1.0 - 0.28 * smoothstep(0.93, 1.0, vNear);
    }
    color = vec4(sqrt(fogged(lit, vPosition)), 1.0);
}
