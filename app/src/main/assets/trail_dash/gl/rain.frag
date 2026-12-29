in vec2 local;
in vec4 wet;
out vec4 color;
void main() {
    float a = wet.a;
    if (local.x > 2.) {
        vec2 uv = local - vec2(4.,0.);
        a *= 1.-smoothstep(.025,.27,abs(length(uv)-.71));
    } else {
        a *= (1.-abs(local.x))*(.55-.39*local.y);
    }
    color = vec4(wet.rgb*a,a);
}
