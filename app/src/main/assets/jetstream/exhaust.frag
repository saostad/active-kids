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
    color = vec4(c,0.);
}
