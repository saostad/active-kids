in vec3 albedo;
in vec3 localPoint;
in float lamp;
in float visibility;
uniform sampler2D surfaceMap;
out vec4 color;
void main() {
    float z = obstacle.x+localPoint.z;
    vec3 normal = normalize(cross(dFdx(localPoint),dFdy(localPoint)));
    vec2 uv = mix(localPoint.xy,localPoint.zy,abs(normal.x));
    uv = mix(uv,localPoint.xz,abs(normal.y));
    vec3 detail = texture(surfaceMap,uv*.14).rgb;
    vec3 key = normalize(vec3(.62,.76,.45));
    float sun = max(0.,dot(normal,key));
    float rim = pow(1.-min(1.,abs(normal.z)),3.);
    bool mechanical = zone == 3 || zone == 5;
    vec3 ambient = zone==0 ? vec3(.94,.66,.64) : vec3(.59,.77,1.);
    vec3 c = albedo*(.64*ambient+.39+sun*.54)*(.67+.69*detail)*visibility;
    c += vec3(.24,.46,.73)*rim*.67*visibility;
    vec3 halfWay = normalize(key + vec3(.0,.0,1.));
    c += vec3(.96,.92,.84)*pow(max(0.,dot(normal,halfWay)),22.)*(mechanical ? .54 : .18);
    if (mechanical) {
        vec2 seam = abs(fract(uv*.62)-.5);
        c *= 1.-.26*smoothstep(.456,.495,max(seam.x,seam.y));
        c += vec3(.42,.22,.065)*exp2(-6.*abs(localPoint.y-1.));
    }
    c = mix(c,albedo*(1.26+.21*sin(flight.y*5.+localPoint.y)),lamp);
    // Retain a shared danger signal low on the obstacle, clear of its silhouette.
    float stripe = abs(localPoint.y-1.05);
    c += vec3(1.,.15,.025)*(1.-smoothstep(.06,.14,stripe)+.46*exp2(-3.8*stripe));
    color = vec4(mist(c, flight.x+max(0.,z)*.48),1.);
}
