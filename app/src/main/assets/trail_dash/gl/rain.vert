// The fall and the splash are adjacent phases of one surface-anchored drop.
// Wrapping along the course keeps the drops still in the world as the camera races past.
uniform float uStart;
out vec2 local;
out vec4 wet;
void main() {
    float id = float(gl_InstanceID) + 1.;
    vec3 h = fract(vec3(.754877666,.56984029,.438579)*id);
    float at = mod(h.z*48.-uStart-uRunner.x+4.,48.)-4.+uRunner.x;
    int row; float t;
    node(at,row,t);
    int road = int(mod(id,3.));
    vec4 rail = mix(ribbon(road,row),ribbon(road,row+1),t);
    if (rail.z>=rail.w) {
        road=1;
        rail=mix(ribbon(road,row),ribbon(road,row+1),t);
    }
    vec3 p,right,up;
    roadFrame(at,p,right,up);
    float x = (h.x-.5) * 21.;
    p += (x+rail.x)*right;
    float cycle = fract(h.y+uEye.w*(1.1+.28*h.z));
    bool deck = x>rail.z && x<rail.w;
    if (deck) p += (rail.y+.025+step(3.56 + uExtraWidth,abs(x))*.16)*up;
    else p.y = land[0].low.a + uStorm.y*seaHeight(p.xz,uEye.w)+.06;
    local = vec2(gl_VertexID & 1, gl_VertexID >> 1)*2.-1.;
    float fade = (1.-smoothstep(24.,43.,at-uRunner.x))*smoothstep(-3.,1.,at-uRunner.x);
    float alpha;
    float mode = 0.;
    if (cycle < .78) {
        float f = (.78-cycle)/.78;
        float length = .25+.48*h.x;
        float y = f*(17.-3.*f)+length*(local.y+1.)*.5;
        p += y*vec3(-.22,1.,.056) + uRight.xyz*local.x*(.010+.012*h.y);
        alpha = (.19+.27*h.y)*smoothstep(.0,.05,cycle);
    } else {
        mode = 1.;
        float age = (cycle-.78)/.22;
        float r = .030 + .215*age;
        p += r*(right*local.x+vec3(-right.z,0.,right.x)*local.y);
        p.y += .014+.106*4.*age*(1.-age)*(1.-abs(local.x));
        alpha = (1.-age)*.82;
    }
    float glow = uLamp.w * max(0.,1.-length(p-uLamp.xyz)/18.);
    wet = vec4(mix(vec3(.65,.89,1.),vec3(1.,.66,.33),glow),alpha*fade*uStorm.y);
    local.x += mode*4.;
    gl_Position = project(p);
}
