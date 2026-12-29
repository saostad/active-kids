in vec2 band;
uniform float lift;
out vec4 color;
void main() {
    float d = abs(band.x);
    float fade = smoothstep(0.,3.,obstacle.x)*(1.-smoothstep(175.,310.,obstacle.x));
    vec3 rim = lift > 0. ? vec3(.05,.92,1.) : lift < 0. ? vec3(1.,.15,.75) : vec3(1.,.60,.045);
    float phase = band.y*6.2831853;
    float spark = pow(max(0.,cos(phase*3.-flight.y*3.)),12.);
    float tabs = smoothstep(.52,.82,cos(phase*12.));
    float core = 1.-smoothstep(.1,.36,d);
    float edge = (1.-smoothstep(.06,.18,abs(d-.63)))*tabs;
    float a = fade*(.6*(1.-d)*(1.-d)+.70*core+.76*edge);
    color = vec4(mix(rim,vec3(1.),core*(.54+.46*spark)+.24*edge)*a,min(1.,a));
}
