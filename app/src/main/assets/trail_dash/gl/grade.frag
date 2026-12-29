in vec2 vView;
uniform sampler2D uScene, uBloom;
uniform vec2 uExtent, uGlowExtent, uMargin;
out vec4 color;
void main() {
    vec2 uv = (.5 + .5*vView);
    vec2 halfTexel = .5 / vec2(textureSize(uScene,0));
    vec3 base = texture(uScene,clamp(uv * uExtent,halfTexel,uExtent-halfTexel)).rgb;
    vec3 glow = texture(uBloom,clamp(uv * uGlowExtent,uMargin,uGlowExtent-uMargin)).rgb;
    vec3 c = base + uStorm.y * glow * (.93 - .70*base);
    if (weather(9.)) {
        float luma = dot(c,vec3(.2126,.7152,.0722));
        vec3 graded = mix(c, c*c*(3.-2.*c), .31);
        graded += (1.-luma)*vec3(-.016,.013,.031) + luma*luma*vec3(.044,.017,-.021);
        graded *= 1.-.135*smoothstep(.44,1.95,dot(vView,vView));
        c = mix(c, graded, uStorm.y);
    }
    color = vec4(c,1.);
}
