out vec2 tex;
void main() {
    vec2 uv = vec2(gl_VertexID&1, gl_VertexID>>1);
    float side = float(gl_InstanceID-1);
    vec3 engine = pilot(vec3(2.09*side,0.,-2.1+.67*abs(side)));
    vec4 a = project(engine);
    vec4 b = project(engine+vec3(helm.x*.85,.3,-8.));
    vec2 axis = normalize((b.xy/b.w-a.xy/a.w)*vec2(aspect,1.));
    float width = .31-.072*abs(side);
    tex = vec2(uv.x*2.-1.,uv.y*3.9-.44);
    vec2 offset = axis*tex.y + vec2(-axis.y,axis.x)*tex.x;
    gl_Position = vec4(a.xy/a.w+offset*width/vec2(aspect,1.),0.,1.);
}
