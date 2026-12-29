in vec2 band;
out vec4 color;
void main() {
    float d = abs(band.x);
    float fade = smoothstep(0.,7.,obstacle.x)*(1.-smoothstep(175.,310.,obstacle.x));
    float core = 1.-smoothstep(.24,.56,d);
    float a = fade*(.36*(1.-d)+.64*core);
    float shine = pow(max(0.,cos(12.56637*band.y-flight.y*3.)),8.);
    color = vec4(mix(vec3(1.,.53,.025),vec3(1.,1.,.82),core*(.48+.52*shine))*a,a);
}
