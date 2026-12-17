layout(location=0) in vec3 point;
layout(location=1) in vec3 normal;
layout(location=2) in vec4 paint;
out vec3 hull;
void main() {
    vec3 p = pilot(point);
    vec3 n = normal;
    n.xy = turn(helm.x)*n.xy;
    vec3 sun = normalize(vec3(.62,.84,.39));
    float light = max(.0,dot(n,sun));
    float spec = pow(max(.0,dot(n,normalize(sun-normalize(p)))),24.);
    vec3 tint = zone == 0 ? vec3(1.,.86,.73) : zone==3 ? vec3(.99,.58,.38) : vec3(.73,.93,1.);
    hull = paint.rgb*(vec3(.44,.48,.54)+tint*.77*light)+spec*tint*.84;
    hull += vec3(.0,.12,.27)*max(.0,-n.y)+vec3(.07,.14,.23)*max(.0,-n.z);
    hull = mix(hull,paint.rgb*1.55,paint.a);
    gl_Position = project(p);
}
