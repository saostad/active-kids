in vec4 vColor;
in vec3 vPosition;
uniform sampler2D uCoast;
out vec4 color;
void main() {
    vec4 leaf = texture(uCoast, vColor.rg);
    // Follow the diagonal gap between windswept foliage and the next clump.
    int tile = int(vColor.a*3.+.5);
    float split = .548-.14*smoothstep(.16,.31,vColor.g);
    if (tile==0 && vColor.r>split || tile==1 && vColor.r<split) discard;
    if (leaf.a < .45) discard;
    vec3 base = leaf.rgb/leaf.a;
    vec3 light = .7*zone.sun.rgb + .54*zone.ambient.rgb;
    vec3 lit = base*base*light*(.61+.57*vColor.b);
    color = vec4(sqrt(fogged(lit, vPosition)),1.);
}
