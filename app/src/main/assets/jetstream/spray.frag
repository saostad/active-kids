in vec2 uv;
in float density;
uniform sampler2D noiseMap;
out vec4 color;
void main() {
    float cloud = texture(noiseMap,uv*.11+flight.y*.017).g;
    float a = density*(1.-smoothstep(.02,.95,dot(uv,uv)))*(.17+.44*cloud);
    color = vec4(vec3(.83,.97,1.)*a,a);
}
