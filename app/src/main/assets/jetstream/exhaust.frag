in vec2 tex;
uniform vec3 accent;
out vec4 color;
void main() {
    float t = max(0.,tex.y);
    float halo = exp2(-2.7*length(tex*vec2(1.,5.)));
    float width = (.66-.42*t)*(1.+.10*sin(t*27.-flight.y*17.));
    float d = tex.x/width;
    float flame = smoothstep(-.12,.015,tex.y)*(1.-smoothstep(.05,1.,t));
    vec3 ion = mix(vec3(.12,.37,1.),accent,.36);
    vec3 c = ion*(halo*1.2+flame*exp2(-d*d*.62)*.94);
    c += vec3(.85,.97,1.)*flame*exp2(-d*d*3.)*(1.-t);
    // The narrow blue ignition core fans out to hot, irregular amber filaments.
    float power = smoothstep(.14,.86,flight.w);
    float shear = .16*t*sin(t*24.-flight.y*32.)+.08*t*sin(t*51.-flight.y*54.);
    float edge = abs(d+shear);
    float burning = (1.-smoothstep(.28,1.15,edge+.20*sin(t*32.-flight.y*21.)))*flame;
    vec3 warm = mix(vec3(1.,.72,.12),vec3(1.,.15,.028),smoothstep(.1,.65,t));
    vec3 hot = warm*(burning*1.3+halo*.48)+vec3(.86,.96,1.)*exp2(-edge*edge*5.)*flame;
    color = vec4(mix(c,hot,power),0.);
}
