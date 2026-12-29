in vec2 uv;
flat in int part;
out vec4 color;
void main() {
    vec3 gold = vec3(1.,.69,.06);
    vec3 ink = vec3(.025,.042,.11);
    float edge = min(uv.y, 1.-uv.y);
    float tile = mod(floor(uv.x * 24.) + floor(uv.y * 3.), 2.);
    vec3 c = mix(ink, vec3(1.), tile);
    if (edge < .06) c = gold;
    if (part == 1 || part == 2) {
        c = mix(ink, vec3(.12,1.,.93), step(abs(uv.x-.5),.17));
        if (uv.y > .74 || uv.y < .12) c = gold;
        if (length(vec2(uv.x-.5, fract(uv.y*10.)-.5)) < .26 && uv.y > .8) c = vec3(1.);
    }
    color = vec4(finishLight(c),1.);
}
