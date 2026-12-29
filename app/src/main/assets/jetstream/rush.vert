// Streaks live outside the flight line. A second set bursts from the jet
// when it collects a ring. All phases come from the frozen gameplay frame.
out vec2 uvRush;
out vec3 lightRush;
void main() {
    float id = float(gl_InstanceID);
    vec3 seed = fract(sin((id+1.)*vec3(11.3,4.31,9.21))*vec3(158.4,241.6,871.7));
    uvRush = vec2(gl_VertexID&1,gl_VertexID>>1)*2.-1.;
    float a = id*2.4;
    vec2 dir = vec2(cos(a),sin(a));
    vec2 side = vec2(-dir.y,dir.x);
    vec2 xy;
    if (gl_InstanceID < 36) {
        float t = fract(flight.x/58.+seed.z);
        float intensity = flight.w*flight.w;
        vec2 ray = dir/max(abs(dir.x),abs(dir.y));
        float radius = .66+.61*t;
        float streak = (.04+.24*seed.x)*intensity;
        xy = ray*(radius+uvRush.y*streak)+side*uvRush.x*(.0015+.003*seed.y);
        xy.y += lens.y*(1.-radius);
        lightRush = mix(vec3(.42,.81,1.),vec3(1.,.76,.24),path.y)
                    *intensity*(.26+.35*seed.z)*sin(t*3.14159);
    } else {
        vec4 origin = project(vec3(path.zw,13.));
        float t = 1.-path.x;
        vec2 delta = dir*(.075+(.19+.18*seed.x)*t+uvRush.y*.041*path.x)
                   + side*uvRush.x*.009*path.x;
        delta.y -= t*t*.13;
        xy = origin.xy/origin.w + delta*vec2(1.,aspect);
        lightRush = vec3(1.5,.90,.18)*path.x*path.x;
    }
    gl_Position = vec4(xy,0.,1.);
}
