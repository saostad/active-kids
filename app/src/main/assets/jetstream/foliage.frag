in vec3 world;
in vec2 leafUV;
uniform sampler2D leafMap;
out vec4 color;
void main() {
    vec4 tree = texture(leafMap,leafUV);
    if (tree.a < .35) discard;
    vec3 leaf = tree.rgb/tree.a*vec3(1.4,2.1,.92);
    color = vec4(mist(leaf*(.54+.62*smoothstep(0.,18.,world.y)),world.z),1.);
}
