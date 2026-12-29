out vec2 tex;
void main() {
    vec2 uv = vec2(gl_VertexID&1, gl_VertexID>>1);
    float side = float(gl_InstanceID-1);
    vec3 nozzle = vec3(2.09*side,0.,-2.055+.67*abs(side));
    vec4 a = project(pilot(nozzle));
    vec4 b = project(pilot(nozzle-vec3(0.,0.,1.)));
    vec2 delta = (b.xy/b.w-a.xy/a.w)*vec2(aspect,1.);
    vec2 axis = normalize(delta-vec2(0.,.008));
    float radius = (.57-.18*abs(side))*craft.w*lens.x/a.w;
    tex = vec2(uv.x*4.-2., uv.y*1.22-.22);
    float plume = (5.4+7.2*flight.w)*tex.y;
    vec2 offset = axis*plume+vec2(-axis.y,axis.x)*tex.x;
    gl_Position = vec4(a.xy/a.w+offset*radius/vec2(1.,aspect),0.,1.);
}
