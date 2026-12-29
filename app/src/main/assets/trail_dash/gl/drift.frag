uniform bool uSnow;
in vec2 local;
in float opacity;
out vec4 color;
void main() {
    float r = dot(local,local);
    float a = opacity*(1.-smoothstep(.1,1.,r));
    color = uSnow ? vec4(vec3(.93,.98,1.)*a,a) : vec4(vec3(1.,.47,.058)*a,0.);
}
