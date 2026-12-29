in vec2 uvRush;
in vec3 lightRush;
out vec4 color;
void main() {
    float a = max(0.,1.-dot(uvRush,uvRush));
    color = vec4(lightRush*a,0.);
}
