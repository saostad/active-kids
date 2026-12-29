in vec2 band;
uniform float lift;
out vec4 color;
void main() {
    float d = abs(band.x);
    float fade = smoothstep(0.,7.,obstacle.x)*(1.-smoothstep(175.,310.,obstacle.x));
    float core = 1.-smoothstep(.24,.56,d);
    float a = fade*(.36*(1.-d)+.64*core);
    float shine = pow(max(0.,cos(12.56637*band.y-flight.y*3.)),8.);
    vec3 rim = lift > 0. ? vec3(.05,.88,1.) : lift < 0. ? vec3(1.,.15,.75) : vec3(1.,.53,.025);
    color = vec4(mix(rim,vec3(1.,1.,.82),core*(.48+.52*shine))*a,a);
}
