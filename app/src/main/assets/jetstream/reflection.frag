in vec3 world;
in float lighting;
flat in int material;
#include "grove.glsl"
out vec4 color;
void main() {
    if (world.y<0.) discard;
    vec3 c = material==5 ? foliageColor() : material==8 || material==6 ? vec3(.76,.91,.95) :
        mix(vec3(.105,.16,.13),vec3(.36,.47,.29),lighting);
    color = vec4(mist(c,world.z),1.);
}
