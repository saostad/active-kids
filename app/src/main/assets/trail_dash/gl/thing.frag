in vec3 vPosition;
in vec3 vNormal;
in vec4 vColor;
in float vGloss;
in float vBoost;
in vec3 vModel;
uniform sampler2D uStone;
uniform highp float uOutline;
uniform vec4 uTint; // colour that a runner glows in, strength
out vec4 color;

void main() {
    if (uOutline != 0.0) {
        color = uOutline > 0.0 ? vec4(.026,.06,.14,1.) : vec4(.96,1.,1.,1.);
        return;
    }
    vec3 view = normalize(uEye.xyz - vPosition);
    vec3 n = normalize(vNormal);
    if (dot(n, view) < 0.0) n = -n;
    // Negative gloss identifies materials on the rail meshes without a new
    // texture binding or a draw call per window, coach or timber.
    float gloss = abs(vGloss);
    vec3 base = vColor.rgb * vColor.rgb;
    if (vGloss < -.35 && vGloss > -.5) {
        vec2 rockUV = vec2(vModel.x+vModel.z,vModel.y)*.13;
        base *= .31+1.81*texture(uStone,rockUV).rgb;
        gloss = .08;
    } else if (vGloss < 0. && vGloss > -.5) {
        vec2 grain = texture(uNoise,vec2((vModel.x+vModel.z)*.078,vModel.y*.64)).rg;
        base *= .63+.47*grain.x+.22*grain.y;
    }
    float rough = 1.-gloss;
    if (weather(2.)) {
        float surface = vGloss < -.5 ? 4. : vGloss < -.35 ? 0. : vGloss < 0. ? 1.
            : gloss >= .56 ? 2. : gloss > .3 ? 7. : 3.;
        vec2 uv = vec2(vModel.x+vModel.z,vModel.y+vModel.z*.44);
        vec4 m = material(uv * (surface==0. ? .21 : .57), surface);
        float amount = uStorm.y;
        rough = mix(rough,m.b,amount);
        n = relief(n,(m.rg-.5)*amount*(surface==0. ? 1.18 : .64));
        base *= 1. + (m.a-.5) * amount * (surface==0. ? 1.3 : .47);
        gloss = mix(gloss,1.-rough,amount);
    }
    float sun = clamp(dot(n, zone.sunWay.xyz) * 0.62 + 0.38, 0.0, 1.0);
    vec3 sky = mix(land[0].top.rgb * 0.35 + zone.skyLow.rgb * 0.2, zone.ambient.rgb, n.y * 0.5 + 0.5);
    float occlusion = mix(.64,1.,smoothstep(-.3,2.1,vModel.y));
    vec3 lit = base * (zone.sun.rgb * sun * sun * 1.5 + sky * .95) * occlusion;
    // Shiny things reflect the sky and the sun.
    vec3 mirror = reflect(-view, n);
    float edge = pow(1.0 - max(dot(n, view), 0.0), 3.0);
    vec3 above = mix(zone.skyLow.rgb, zone.skyHigh.rgb, clamp(mirror.y, 0.0, 1.0));
    lit += above * gloss * (0.10 + 0.55 * edge) * mix(vec3(1.0), base * 2.2, 0.6);
    lit += zone.sun.rgb * gloss * pow(max(dot(mirror, zone.sunWay.xyz), 0.0), 42.0) * 1.3;
    if (vGloss < -.5) {
        // The sky reflection and diagonal highlights move with the viewing angle.
        float pane = fract(.46*(vModel.x+vModel.z)+.23*vModel.y+mirror.x*.24);
        float glint = smoothstep(.3,.34,pane)*(1.-smoothstep(.42,.46,pane));
        float horizon = smoothstep(-.21,.32,mirror.y);
        lit = base*.48 + above*(.13+.21*horizon+.28*edge) + vec3(.09,.21,.28)*glint;
    }
    lit += mix(zone.sun.rgb, zone.skyLow.rgb, 0.5) * edge * 0.16;
    lit = mix(lit, base * 1.45 + vColor.rgb * 0.25, vColor.a);
    if (weather(2.)) {
        float shine = pow(max(dot(mirror,zone.sunWay.xyz),0.), mix(100.,5.,rough));
        lit += zone.sun.rgb * gloss * shine * .32;
        lit += spill(vPosition,n,view,base,rough);
    }
    lit += uTint.rgb * uTint.a * (0.12 + edge * 1.1) + vColor.rgb * vBoost;
    color = vec4(sqrt(fogged(lit, vPosition)), 1.0);
}
