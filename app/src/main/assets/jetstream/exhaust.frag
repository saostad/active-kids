in vec2 tex;
out vec4 color;
void main() {
    float halo = exp2(-12.*length(tex));
    float t = max(.0,tex.y);
    float hot = (.125+.006*sin(t*45.-flight.y*66.))*(1.+.19*flight.w);
    float d = abs(tex.x)/hot;
    float tail = (1.-smoothstep(.16,2.25+flight.w,t))*smoothstep(-.06,.07,tex.y);
    vec3 plasma = mix(vec3(.22,.23,1.),vec3(.13,.49,1.),flight.w);
    vec3 c = plasma*(halo*1.6+tail*exp2(-d*d*.27)*.69)+vec3(.93,.98,1.)*tail*exp2(-d*d*1.6)*1.5;
    color = vec4(c,0.);
}
