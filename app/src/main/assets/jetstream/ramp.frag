in vec2 guide;
out vec4 color;
void main() {
    float x = abs(guide.x);
    float stripe = fract(guide.y*6.+x*.48-flight.y*.92);
    float d = abs(stripe-.5);
    float a = max(.026,fwidth(guide.y*6.+x*.48)*.5);
    float arrow = 1.-smoothstep(.16,.16+a,d);
    vec3 c = mix(vec3(.04,.12,.23),vec3(.1,.91,1.),arrow);
    c += vec3(.52,.88,1.)*(1.-smoothstep(.09,.17,d));
    c = mix(c,vec3(1.,.62,.065),smoothstep(.83,.87,x));
    c *= .52+.52*smoothstep(.0,.25,guide.y);
    color = vec4(mist(c,flight.x+path.z*.5),1.);
}
