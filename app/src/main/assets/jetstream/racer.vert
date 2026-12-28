layout(location=0) in vec3 point;
layout(location=1) in vec3 normal;
layout(location=2) in vec4 paint;
uniform vec3 accent;
out vec3 hull;
void main() {
    vec3 p = pilot(point);
    vec3 n = normal;
    n.xy = turn(helm.x)*n.xy;
    vec3 sun = normalize(vec3(.62,.84,.39));
    float light = max(.0,dot(n,sun));
    float spec = pow(max(.0,dot(n,normalize(sun-normalize(p)))),24.);
    vec3 tint = zone == 0 ? vec3(1.,.86,.73) : zone==3 ? vec3(.99,.58,.38) : vec3(.73,.93,1.);
    vec3 base = (paint.r > .82 && paint.g < .30 && paint.b < .20 && paint.a < .1) ? accent : paint.rgb;
    hull = base*(vec3(.48,.52,.58)+tint*.80*light)+spec*tint*.88;
    hull += vec3(.0,.12,.27)*max(.0,-n.y)+vec3(.07,.14,.23)*max(.0,-n.z);
    hull = mix(hull,base*1.55,paint.a);
    gl_Position = project(p);
}
