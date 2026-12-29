// A full tree map and a 2x2 RGBA atlas. Android uploads premultiplied sRGB.
in vec2 leafUV;
flat in int species;
uniform sampler2D leafMap, plants;
vec3 foliageColor() {
    int tile = max(0,species-1);
    vec2 origin = vec2(tile&1,tile>>1)*.5;
    vec4 tree = species == 0 ? texture(leafMap,leafUV) : texture(plants,origin+.006+.488*leafUV);
    vec2 edge = min(leafUV,1.-leafUV);
    float margin = min(edge.x,edge.y);
    if (tree.a*smoothstep(0.,.027,margin) < .41) discard;
    vec3 leaf = tree.rgb/tree.a;
    if (species==0) leaf *= vec3(1.41,1.94,.99);
    float top = smoothstep(.02,1.,1.-leafUV.y);
    if (zone==5) {
        float shimmer = .5+.5*sin(world.z*.58+world.y*.98+flight.y*1.8);
        return leaf*mix(vec3(.24,.42,.68),vec3(.95,1.04,1.21),top)
            +vec3(.016,.114,.15)+vec3(.07,.1,.16)*shimmer*top;
    }
    float light = .55+.4*top+.23*smoothstep(.0,8.,world.y);
    if (zone==4) light += .18;
    float shafts = .5+.5*cos(.18*world.z+.38*world.x-.49*world.y);
    vec3 shade = mix(vec3(.58,.75,.90),vec3(1.11,1.07,.83),shafts);
    return leaf*light*shade;
}
