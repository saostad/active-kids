in vec2 ribbon;
uniform vec3 accent;
out vec4 color;
void main() {
    float line = 1.-abs(ribbon.x);
    float k = .26 + .5*flight.w + .36*abs(sin(helm.x));
    color = vec4(mix(accent,vec3(.6,.91,1.),line*.77)*line*ribbon.y*k,0.);
}
