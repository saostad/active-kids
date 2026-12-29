in vec3 vPosition;
in vec3 vNormal;
in vec3 vRoad;
in float vRoof;
in float vGlass;
flat in int vRibbon;
uniform vec2 uPlace; // the road the runner is on, or will take, and the place on it
uniform float uStart; // distance of the first node, repeating every 96 m
out vec4 color;

float line(float x, float at, float width) {
    float w = max(.0001, fwidth(x) * 1.2);
    return 1.0 - smoothstep(width, width + w, abs(x - at));
}

void main() {
    Land l = land[vRoad.y < uAhead.w ? 0 : 1];
    vec3 view = normalize(uEye.xyz - vPosition);
    vec3 n = normalize(vNormal);
    float s = uStart + vRoad.y;
    float x = vRoad.x;
    vec3 base;
    float glow = 0.0, gloss = 0.35;
    float blur = clamp(fwidth(s) * 0.55, 0.0, 1.0);
    if (vGlass > 0.) {
        // No solid slab underneath a transparent pane. Keep the outside fascia.
        if (vRoad.z > 2.5) {
            color = vec4(0.);
            return;
        }
        if (vRoad.z < .5) {
            // One laminated pane per lane, alternating polished and brushed joints.
            vec2 d = abs(fract(vec2(x / 2.3, s / 6.)) - .5) * vec2(2.3, 6.);
            float fw = clamp(fwidth(s), .008, .4);
            float joint = 1. - smoothstep(.026, .055 + fw, d.y);
            float seam = 1. - smoothstep(.021, .046 + fwidth(x), d.x);
            float frame = max(seam, joint * (1.-.82*blur));
            float rim = smoothstep(3.29, 3.48, abs(x)-uExtraWidth);
            float pin = 1. - smoothstep(.052, .091 + fw, length(d - vec2(.115,.14)));
            frame = max(frame, max(pin * (1.-blur), rim));
            // The sky reflection changes with the viewing angle. Keep the centre clear.
            vec3 ray = reflect(-view, n);
            float grazing = pow(1. - clamp(dot(view,n),0.,1.), 4.);
            vec3 sky = sqrt(mix(zone.skyLow.rgb, zone.skyHigh.rgb, clamp(ray.y,0.,1.)));
            float sun = pow(max(dot(ray,zone.sunWay.xyz),0.), 78.);
            vec3 tint = mix(vec3(.07,.45,.63), sky, .44 + .45 * grazing);
            float glint = 1. - smoothstep(.19,.32+fw,abs(mod(s + x * .82,12.)-8.));
            tint += (.14 * glint + .62 * sun) * (1.-blur);
            vec3 metal = mix(vec3(.07,.24,.35), vec3(.58,.99,1.), max(seam,rim));
            metal += vec3(.75,.86,.93) * pin;
            float alpha = 1. - vGlass * (1. - .62 * grazing) * (1. - frame);
            if (weather(2.)) {
                vec4 m = material(vec2(x*.37,s*.35),4.);
                vec3 wet = relief(n,(m.rg-.5)*.49);
                vec3 reflectDir = reflect(-view,wet);
                vec3 cloud = weather(3.) ? sqrt(cloudLight(reflectDir)) : sky;
                tint = mix(tint,cloud, (.33+.5*grazing)*uStorm.y);
                tint += (m.a-.5)*.56;
                vec3 warm = spill(vPosition,wet,view,vec3(.14,.18,.23),m.b);
                tint += warm;
                metal += warm * .72;
                alpha += (1.-alpha)*clamp(.23*max(0.,m.a-.5)+warm.r,.0,.91);
            }
            vec3 pane = mix(tint, metal, frame);
            color = vec4(sqrt(fogged(pane * pane, vPosition)) * alpha, alpha);
            return;
        }
    }
    if (vRoad.z < 0.5) {
        float pattern = l.roadB.a;
        vec2 cell = vec2((x + 3.45) / 1.15, s / 1.5);
        float check, side = 0., ties = 0.;
        if (pattern < 0.5) {
            // Checkerboard
            vec2 q = abs(fract(cell * 0.5) - 0.5) * 2.0 - 0.5;
            vec2 w = max(fwidth(cell), vec2(0.02));
            q = clamp(q / w, -1.0, 1.0);
            check = 0.5 + 0.5 * q.x * q.y;
        } else if (pattern < 1.5) {
            // Long slabs with worn edges
            float row = floor(s / 3.0);
            vec2 q = fract(vec2(cell.x * 0.5 + mod(row, 2.0) * 0.5, s / 3.0));
            float gap = min(min(q.x, 1.0 - q.x) * 2.3, min(q.y, 1.0 - q.y) * 3.0);
            check = smoothstep(0.02, 0.11, gap) * (0.62 + 0.38 * texture(uNoise, vec2(floor(cell.x * 0.5 + mod(row, 2.0) * 0.5) * 0.17, row * 0.23)).r);
        } else if (pattern > 4.5) {
            vec3 grain = texture(uNoise,vec2(x*.21,s*.09)).rgb;
            if (pattern < 5.5) {
                check = .34+.46*grain.r+.19*sin(s*1.570796);
            } else if (pattern < 6.5) {
                float plank = fract(s*1.5);
                float seam = smoothstep(.01,.062,min(plank,1.-plank));
                check = (.18+.68*grain.g+.13*sin(x*14.+grain.b*5.))*seam;
                gloss = .26;
            } else {
                vec2 brick = fract(vec2(x*.8+.5*floor(s),s));
                vec2 cut = min(brick,1.-brick);
                check = smoothstep(.01,.068,min(cut.x,cut.y))*(.5+.56*grain.b);
                gloss = .86;
            }
        } else if (pattern > 2.5) {
            // Gauge and sleeper spacing are shared with the running lanes.
            side = abs(x - 2.3*floor(x/2.3+.5));
            float ballast = texture(uNoise,vec2(s*.31,x*.37)).g;
            float crossTie = abs(fract(s*.75)-.5);
            ties = (1.-smoothstep(.11,.13+blur,crossTie))*(1.-smoothstep(.89,.96,side));
            ties = mix(ties,.21,blur);
            check = .28+.58*ballast;
            gloss = .09;
        } else {
            // Panels with a line of light along their joints
            vec2 q = fract(vec2((x + 3.45) / 2.3, s / 6.0));
            float seam = min(min(q.x, 1.0 - q.x) * 2.3, min(q.y, 1.0 - q.y) * 6.0);
            check = smoothstep(0.03, 0.08, seam);
            glow = (1.0 - smoothstep(0.03, 0.10, seam)) * l.roadA.a;
        }
        check = mix(check, 0.5, blur);
        base = mix(l.roadB.rgb, l.roadA.rgb, check);
        base *= 0.86 + 0.28 * texture(uNoise, vec2(x, s) * 0.071).g;
        if (pattern > 4.5) {
            float edge = smoothstep(2.9,3.52,abs(x)-uExtraWidth);
            if (pattern < 5.5) {
                float worn = 1.-smoothstep(.53,.96,abs(x-2.3*floor(x/2.3+.5)));
                float turf = texture(uNoise,vec2(x*.74,s*.41)).b;
                base = base*(.76+.37*turf)+worn*vec3(.096,.053,.014);
                base *= 1.-.25*edge;
            } else if (pattern < 6.5) {
                float end = abs(fract(s*1.5)-.5);
                base *= 1.-.42*smoothstep(.395,.49,end)*(1.-blur);
                base = mix(base,vec3(.18,.097,.035),line(abs(x),3.07,.046));
                base += .26*line(abs(x),3.22,.032);
            } else {
                float pulse = cos(.24*s-uEye.w*1.5);
                glow += edge*(.46+.28*pulse);
            }
        } else if (pattern > 2.5) {
            bool snow = pattern < 3.5;
            // Raised polished rail heads, web and flange above the sleeper plates.
            float d = abs(side-.61);
            float cap = line(side,.61,.066);
            float flange = line(side,.61,.118);
            float plate = line(side,.61,.193);
            float grain = texture(uNoise, vec2(x*.048,s*.8)).b;
            vec3 timber = mix(vec3(.25,.11,.087),vec3(.67,.42,.27), grain);
            if (snow) {
                timber = mix(timber,vec3(.53,.76,.89),.63);
                base += .14*smoothstep(.72,1.14,side);
            }
            base = mix(base,timber,ties);
            base *= 1.-.28*(1.-smoothstep(.04,.33,d));
            base = mix(base,vec3(.21,.24,.31),plate*ties);
            base = mix(base,vec3(.14,.20,.32),flange);
            base = mix(base,snow ? vec3(.58,.78,.93) : vec3(.64,.51,.43),cap);
            base += .19*line(d,.058,.013)*(1.-blur);
            gloss = mix(.08,.83,cap);
            if (vRoof > 0.) {
                float seam = 1.-smoothstep(.028,.084+blur,abs(mod(s,3.)-1.5));
                float vent = smoothstep(.72,.78,side)*(1.-smoothstep(.9,.94,side));
                vec3 panel = mix(vec3(.70,.85,.95),vec3(.11,.32,.44),vent*.79+seam*.27);
                panel = mix(panel,vec3(.08,.61,.69),smoothstep(.97,1.,side));
                panel += .07*grain;
                base = mix(base,panel,vRoof);
                gloss = mix(gloss,.32,vRoof);
            }
        }
        // Lane lines and arrows that run ahead.
        float divider = line(abs(x), 1.15, 0.045);
        if (uExtraWidth > 0.) divider += line(abs(x), 3.45, 0.045);
        float lanes = divider * step(0.35, fract(s / 4.0) + blur);
        base = mix(base, vec3(1.0), lanes * 0.8 * (1.-step(2.5,pattern)));
        float arrow = fract((s - abs(fract((x + 3.45) / 2.3) - 0.5) * 1.7) / 12.0 - uEye.w * 0.9);
        float mine = (1.0 - smoothstep(0.95, 1.2, abs(x - uPlace.y))) * step(abs(float(vRibbon) - uPlace.x), 0.5);
        float sweep = smoothstep(0.90, 0.97, arrow) * step(arrow, 0.985);
        glow += sweep * mine * (0.10 + 0.55 * uRunner.w);
        glow += line(abs(x), 3.42 + uExtraWidth, 0.06) * 0.85;
    } else if (vRoad.z < 1.5) {
        float band = clamp((abs(fract(s / 3.0) - 0.5) * 2.0 - 0.5) / max(fwidth(s / 3.0) * 2.0, 0.02), -1.0, 1.0) * 0.5 + 0.5;
        base = mix(l.kerbA.rgb, l.kerbB.rgb, mix(band, 0.5, blur));
        gloss = l.kerbA.a;
        glow = band * l.kerbB.a;
    } else {
        float band = clamp((abs(fract(s / 3.0) - 0.5) * 2.0 - 0.5) / max(fwidth(s / 3.0) * 2.0, 0.02), -1.0, 1.0) * 0.5 + 0.5;
        base = mix(l.kerbA.rgb, l.kerbB.rgb, mix(band, 0.5, blur)) * 0.45;
    }
    float rough = 1.-gloss;
    if (weather(2.)) {
        vec4 m = material(vec2(x*.37,s*.24),vRoad.z > .5 ? 2. : 3.);
        n = relief(n,(m.rg-.5)*uStorm.y);
        rough = m.b;
        gloss = mix(gloss,1.-rough,uStorm.y);
        base *= 1.+(m.a-.5)*.45*uStorm.y;
    }
    base *= base;
    float sun = clamp(dot(n, zone.sunWay.xyz) * 0.6 + 0.4, 0.0, 1.0);
    vec3 lit = base * (zone.sun.rgb * sun * 1.35 + zone.ambient.rgb * 0.8);
    vec3 mirror = reflect(-view, n);
    float edge = pow(1.0 - max(dot(n, view), 0.0), 4.0);
    lit += mix(zone.skyLow.rgb, zone.skyHigh.rgb, clamp(mirror.y, 0.0, 1.0)) * gloss * edge * 0.75;
    lit += zone.sun.rgb * gloss * pow(max(dot(mirror, zone.sunWay.xyz), 0.0), 60.0) * 0.5;
    if (l.roadB.a == 5.) {
        float speckle = texture(uNoise, vPosition.xz*.037).r;
        lit *= mix(vec3(.42,.59,.75),vec3(.96,1.,.98),smoothstep(.21,.53,speckle));
    } else if (l.roadB.a > 2.5 && l.roadB.a < 4.5) {
        // Pools of light on the track are locked to the 12 m support spacing.
        float span = abs(mod(s+6.,12.)-6.);
        float edgeShade = smoothstep(1.85,4.18,abs(x)-uExtraWidth);
        if (l.roadB.a > 3.5) {
            float pool = exp2(-.23*span*span);
            lit *= vec3(.63,.68,.91) + pool*vec3(.68,.32,.065);
            lit += vec3(.52,.19,.021)*edgeShade*pool;
        } else {
            float shade = smoothstep(1.,2.3,abs(mod(s+x*.55+12.,24.)-12.));
            lit *= mix(vec3(.54,.72,.95),vec3(.92,.98,1.),shade);
            lit *= 1.-.29*edgeShade;
        }
    }
    lit += l.accent.rgb * glow;
    if (vGlass > 0.) {
        vec3 edgeLight = mix(vec3(.01,.055,.10), vec3(.035,.74,.91), smoothstep(3.75,3.93,abs(x)));
        lit = mix(lit, edgeLight, smoothstep(0.,.15,vGlass));
    }
    lit += spill(vPosition,n,view,base,rough);
    color = vec4(sqrt(fogged(lit, vPosition)), 1.0);
}
