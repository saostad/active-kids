in vec2 uv;
uniform sampler2D sky;
out vec4 color;
void main() {
    vec2 d = turn(-helm.y)*vec2(uv.x*2.-1.-viewCfg.y, (uv.y*2.-1.165-viewCfg.z)/aspect);
    vec3 ray = normalize(vec3(d, 1.015-.09*flight.w));
    vec2 st = vec2(.526+(atan(ray.x, ray.z)+helm.z)*.159, clamp(.999-asin(ray.y)*.637, .48, .997));
    vec3 clouds = texture(sky, st).rgb;
    float high = smoothstep(.0, .34, ray.y);
    vec3 c = mix(vec3(.95,.78,.69), vec3(.055,.36,.81), high);
    c = mix(c, clouds, .43);
    if (zone == 1) c = mix(c, vec3(.22,.85,1.), .25);
    if (zone == 2) c = clouds*1.18;
    if (zone == 3) {
        c = mix(vec3(1.,.63,.48), vec3(.105,.087,.28), high)+clouds*.13;
        vec2 q = vec2(d.x+helm.z-.26,d.y-.31);
        float radius = length(q);
        float h = sqrt(max(0.,.017-radius*radius));
        vec3 moon = vec3(.95,.86,.83)*(.23+.8*max(0.,dot(vec3(q,h), vec3(-.86,.45,.24))/.13));
        vec2 ring = turn(-.29)*q;
        c = mix(c, moon+c*.4, 1.-smoothstep(.128,.131,radius));
        float orbit = length(ring*vec2(1.,6.));
        if (ring.y < 0. || radius > .13) c += vec3(.22,.16,.11)*smoothstep(.162,.18,orbit)*(1.-smoothstep(.205,.218,orbit));
    }
    float sun = length(d-vec2(.39-helm.z,.285));
    c += vec3(1.,.7,.32)*.027/max(.022,sun);
    color = vec4(finishLight(c), 1.);
}
