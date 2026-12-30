// One emitter per resolved event. All positions follow the road or the aircraft.
layout(location=0) in vec4 site;    // xyz and radius
layout(location=1) in vec4 eventFx; // kind, phase, intensity, lean
uniform vec4 uJet;                  // camera-space pilot xy, scale (zero on foot), camera roll
uniform vec4 uOptics;               // lens, aspect, image offsets
uniform vec2 uAttitude;             // roll, pitch
out vec2 uv;
out vec4 tint;
flat out int shape;
const float TAU = 6.28318530718;
const vec3 ice = vec3(.03,.74,1.);
const vec3 orange = vec3(1.,.29,.02);
const vec3 gold = vec3(1.,.79,.13);
mat2 rotateFx(float a) {
    float s = sin(a), c = cos(a);
    return mat2(c,s,-s,c);
}
vec3 spectrum(float h) {
    return .18 + .82*clamp(abs(fract(h+vec3(0.,.667,.333))*6.-3.)-1.,0.,1.);
}
void main() {
    vec2 q = vec2(gl_VertexID & 1,gl_VertexID >> 1)*2.-1.;
    uv = q;
    int i = gl_InstanceID % 24;
    float fi = float(i);
    float signX = float(i%2)*2.-1.;
    vec3 h = fract(vec3(.618034,.38742,.73205)*(fi+1.37));
    float a = TAU*h.x;
    vec2 dir = vec2(cos(a),sin(a));
    int kind = int(eventFx.x);
    float t = eventFx.y;
    float strength = eventFx.z;
    bool jet = uJet.z > 0.;
    vec3 pos = vec3(0.);
    float turn = a;
    vec2 radius = vec2(.1);
    vec3 hue = gold;
    float alpha = 1.;
    shape = 0;
    if (kind <= 1) {
        // A pair of compression clouds spreads away from the contact point.
        float p = clamp((t-.09*h.z)*1.4,0.,1.);
        float spread = 1.-(1.-p)*(1.-p);
        float extent = kind==0 ? .74 : 1.;
        alpha = (1.-p*p)*smoothstep(0.,.12,p);
        pos = vec3(signX*(.28+spread*(.6+h.y*1.52)),.05+.53*p*(1.+h.z),-h.x*spread*1.7)*extent;
        if (i<10) {
            shape = 2;
            radius = vec2(1.,.78)*(.2+.26*h.z)*(.5+spread)*extent;
            hue = mix(vec3(.61,.73,.87),vec3(1.,.96,.82),h.x);
            alpha *= .75;
        } else {
            pos.y += (1.5*h.y+.32)*p*(1.-p);
            shape = 1;
            turn = signX*(.15+.65*h.y);
            radius = vec2(.44,.042)*(1.-p)*extent;
            hue = kind==0 ? ice : gold;
        }
    } else if (kind==2) {
        // A ribbon travels around the tilted spin axis. Its near and far halves
        // depth-test against the turning body, with a growing head and a fine tail.
        float k = float(i<18 ? i : (i-18)*3);
        float f = (k + (i<18 ? .5+.5*q.y : 0.))/18.;
        float flare = sin(clamp(t,0.,1.)*3.141593);
        float angle = TAU*(1.37*t + f*(.23+.57*flare));
        vec2 radial = vec2(cos(angle),sin(angle));
        float width = (.022+.17*f)*flare;
        float r = .88+.46*flare+.1*cos(3.*angle+t*5.);
        if (i<18) {
            shape = 3;
            r += width*q.x;
            radius = vec2(0.);
        } else {
            r += .25*h.z;
            shape = 0;
            radius = vec2(.19+.16*h.x)*flare;
            turn = -3.*t+a;
        }
        pos = vec3(radial*r, .82*sin(angle+.9));
        pos.yz = rotateFx(.78*cos(t*TAU))*pos.yz;
        pos.xy = rotateFx(.52 + .24*eventFx.w)*pos.xy;
        hue = spectrum(.46+f*.8+t*.6);
        alpha = flare*min(1.,f*5.)*(i<18 ? 1. : 1.25);
    } else if (kind==3 || kind==4) {
        bool fuel = kind==3;
        // Two flame fronts at the heels. A compressed blue jet gives way to
        // amber tongues with a hot white core, advected back along the road.
        float p = fract(t*(fuel ? 4.2 : 3.3)+h.y);
        float nozzle = jet ? .83 : .32;
        if (fuel && i<6) {
            shape = 4;
            float u = q.y*.5+.5;
            float tip = .8+.2*sin(t*36.+fi);
            float power = i<2 ? 1. : .61;
            float w = (.23+.1*sin(t*19.+fi))*(1.-.78*u)*power;
            float sweep = sin(t*27.+fi+u*7.)*.13*u;
            float wing = i<2 ? 0. : (i<4 ? .32 : -.15);
            pos = vec3(signX*(nozzle+u*(.36+wing)+sweep)+q.x*w,
                       .13*wing+.32*u+u*wing, -.08-u*(2.7+tip)*power);
            // The aircraft has its own exhaust, anchored to the exact nozzle transforms.
            if (jet) { gl_Position = vec4(2.,2.,2.,1.); return; }
            hue = i<2 ? orange : gold;
            radius = vec2(0.);
            alpha = .91;
        } else {
            shape = i%5==0 ? 0 : 1;
            float v = p*(.52+h.z);
            pos = vec3(signX*(nozzle+.1+v*(fuel?.82:1.34)),v*(.54+h.x)-.45*p*p,-p*(fuel?3.75:2.9));
            if (jet) { pos.z *= .57; pos.x += signX*.24; }
            turn = signX*(.32+.88*h.x);
            radius = (shape==0 ? vec2(.18) : vec2(.16+.28*h.x,.027+.025*h.z))*(1.-.7*p);
            hue = fuel ? mix(orange,gold,h.x) : mix(ice,vec3(.42,.43,1.),h.y);
            alpha = (1.-p*p)*smoothstep(0.,.12,p);
        }
    } else if (kind==5 || kind==6 || kind==8) {
        bool boom = kind==6;
        float p = clamp(t*(boom?1.:1.42),0.,1.);
        float ease = 1.-(1.-p)*(1.-p);
        float spread = (.5+1.86*ease)*(.55+.64*h.z);
        alpha = 1.-smoothstep(.32,1.,p);
        pos = vec3(dir*spread, .8*(h.y-.5));
        if (kind==8) {
            pos.y = abs(pos.y)*.55;
            pos.z -= p*1.5;
        }
        if (i<7 && boom) {
            // Layered fire and smoke. Each lobe has a separate centre and age.
            shape = 5;
            // Push smoke sideways, leaving the somersault clear above it.
            pos.x *= .91;
            pos.y = .53 * pos.y + p*p*.64;
            radius = vec2(.59+.52*h.y)*(.61+ease);
            hue = mix(vec3(1.,.46,.05),vec3(.16,.105,.135),smoothstep(.23,.82,p+h.y*.12));
            alpha *= .87;
        } else if (i<5 && kind==5) {
            shape = 6;
            pos.y += p*(2.4-2.1*p);
            radius = vec2((.17+.21*h.z)*(1.-.65*p));
            turn += p*7.;
            hue = gold;
        } else {
            shape = i%4==0 ? 0 : 1;
            radius = (shape==0 ? vec2(.34) : vec2(.58+.23*h.y,.045+.045*h.z))*(1.-.87*p);
            hue = mix(orange,gold,h.z);
            if (i==23 && kind!=8) {
                shape = 7;
                pos = vec3(0.);
                radius = vec2(.58+1.15*ease);
                alpha *= 1.-smoothstep(.025,.38,p);
            }
        }
    } else if (kind==10) {
        // A pressure front expands off the body. Embers lag the vertical
        // velocity on the way up, then peel outwards as the victim falls.
        float burst = 1.-(1.-t)*(1.-t);
        float lag = fract(h.z + t*2.7);
        float angle = a + eventFx.w + signX*t*2.;
        vec2 radial = vec2(cos(angle),sin(angle));
        float speed = 1.-2.*t;
        float spread = .56 + lag*(.45+.82*h.y);
        pos = vec3(radial*spread, .58 + h.y - lag*.8);
        pos.y -= speed*lag*lag*3.15;
        shape = i%3==0 ? 0 : 1;
        radius = shape==0 ? vec2(.32) : vec2(.21+.42*abs(speed),.066);
        turn = angle;
        if (shape==1) turn = atan(radial.y-speed*lag*3.,radial.x);
        hue = mix(vec3(1.,.055,.006),gold,1.-lag);
        alpha = (1.-lag*lag)*(1.-smoothstep(.47,.95,t));
        if (i==0) {
            pos = vec3(0.,0.,.68);
            shape = 8;
            radius = vec2(1.+burst*3.8);
            turn = 0.;
            hue = orange;
            alpha = 1.-smoothstep(.06,.32,t);
        }
    } else if (kind==9) {
        // Mirrored streamers run from the slipstream ahead towards the outer edges.
        float p = fract(t*1.55+h.y);
        pos = vec3(signX*(.64+h.z*.54+p*.85), .8*h.x-.16, 6.5-8.*p);
        if (jet) pos.x *= 1.5;
        shape = 1;
        turn = -signX*(.32+.24*h.z);
        radius = vec2(.27+.2*p,.018+.023*p);
        hue = mix(ice,vec3(.81,1.,1.),p);
        alpha = sin(p*3.141593);
    } else {
        // A handful of asymmetric, rotating glints, never a flash of the whole picture.
        if (i>=8) { gl_Position = vec4(2.,2.,2.,1.); return; }
        float p = clamp((t-h.y*.19)*1.6,0.,1.);
        pos = vec3(dir*(.48+h.z*.68+p*.38),.1);
        pos.y += .86*p;
        radius = vec2(.14+.24*h.x)*sin(3.141593*p);
        hue = mix(gold,vec3(1.),h.x);
        alpha = 1.-p;
        turn = p*1.75+h.z;
    }
    tint = vec4(hue,clamp(strength*alpha,0.,1.));
    if (tint.a<.012) { gl_Position = vec4(2.,2.,2.,1.); return; }
    vec2 offset = rotateFx(turn)*(q*radius);
    if (jet) {
        float scale = kind==10 ? 2.*site.w : uJet.z * (kind==2 ? 2.9 : 2.0);
        vec3 local = pos*scale;
        if (kind==3 || kind==4 || kind==2) {
            if (kind==3) local.z -= 1.3*uJet.z;
            local.xy = rotateFx(uAttitude.x)*local.xy;
            local.yz = rotateFx(-uAttitude.y)*local.yz;
        }
        // Launched rivals already use the camera coordinates of their jet.
        vec3 p = (kind==10 ? site.xyz : vec3(uJet.xy,13.)+site.xyz)+local;
        vec2 xy = rotateFx(uJet.w)*(p.xy+offset*scale)*uOptics.x;
        gl_Position = vec4(xy*vec2(1.,uOptics.y)+uOptics.zw*p.z,0.,p.z);
    } else {
        vec3 at, right, up;
        vec3 c = site.xyz+pos*site.w;
        roadFrame(c.z,at,right,up);
        vec3 p = at+c.x*right+c.y*up+site.w*(offset.x*uRight.xyz+offset.y*uUp.xyz);
        gl_Position = project(p);
    }
}
