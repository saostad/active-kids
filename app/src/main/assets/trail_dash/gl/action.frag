in vec2 uv;
in vec4 tint;
flat in int shape;
out vec4 color;
void main() {
    vec2 p = abs(uv);
    float r = length(p);
    float outer;
    float core;
    float opacity = .75;
    vec3 hue = tint.rgb;
    if (shape == 0) {
        float d = (p.x+p.y)+p.x*p.y*12.;
        outer = 1.-smoothstep(.42,1.,d);
        core = 1.-smoothstep(.06,.74,d);
    } else if (shape == 1) {
        float d = p.x+p.y;
        outer = 1.-smoothstep(.64,1.,d);
        core = 1.-smoothstep(.0,.64,d);
    } else if (shape == 2 || shape == 5) {
        float swell = dot(uv,uv)+.08*sin(uv.x*8.+uv.y*4.)+.065*cos(uv.y*8.);
        outer = 1.-smoothstep(.49,.92,swell);
        float h = .56+.34*uv.y-.32*uv.x;
        core = shape==2 ? .35*smoothstep(.19,.86,h) : (1.-smoothstep(.02,.62,swell))*hue.r;
        hue *= .63+.56*h;
        opacity = shape==2 ? .89 : .95;
    } else if (shape == 3) {
        outer = 1.-smoothstep(.58,1.,p.x);
        core = .89*(1.-smoothstep(.0,.50,p.x));
    } else if (shape == 4) {
        float s = uv.y*.5+.5;
        float d = p.x+.37*s;
        outer = (1.-smoothstep(.59,1.,d))*(1.-smoothstep(.14,1.,s));
        core = (1.-smoothstep(.17,.84,d))*(1.-smoothstep(.05,.70,s));
        hue = mix(vec3(.02,.68,1.),hue,smoothstep(.04,.31,s));
        opacity = .91;
    } else if (shape == 6 || shape == 7) {
        float angle = atan(uv.y,uv.x);
        float d = r*(shape==6 ? 1.43-.46*sin(angle*5.) : 1.56+.52*sin(angle*11.));
        outer = 1.-smoothstep(.86,.99,d);
        core = 1.-smoothstep(.12,.77,d);
        if (shape==6) hue *= mix(.74,1.1,step(0.,uv.y-.42*uv.x));
        opacity = .96;
    } else if (shape == 8) {
        float angle = atan(uv.y,uv.x);
        float ray = .5+.5*cos(13.*angle + 1.2*sin(7.*angle));
        float band = abs(r - .68 - .21*ray*ray);
        outer = (1.-smoothstep(.05,.14,band)) * smoothstep(.16,.81,ray);
        core = 1.-smoothstep(.016,.05,band);
        opacity = .95;
    } else { discard; }
    float coverage = tint.a*outer;
    color = vec4(coverage*mix(hue,vec3(1.,.99,.93),core),coverage*opacity);
}
