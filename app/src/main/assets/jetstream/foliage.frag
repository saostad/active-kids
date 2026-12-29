in vec3 world;
#include "grove.glsl"
out vec4 color;
void main() {
    color = vec4(mist(foliageColor(),world.z),1.);
}
