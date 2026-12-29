in vec2 local;
in vec4 tint;
out vec4 color;
void main() {
    float a = max(0.,1.-dot(local,local))*tint.a;
    if (zone == 5 && tint.b == 1.) {
        float r = length(local);
        a = tint.a*(.71*smoothstep(.47,.77,r)*(1.-smoothstep(.77,.98,r))+.11*step(r,.8));
    }
    color = vec4(tint.rgb*a,a);
}
