in vec2 local;
in vec4 tint;
out vec4 color;
void main() {
    float a = max(0.,1.-dot(local,local))*tint.a;
    color = vec4(tint.rgb*a,a);
}
