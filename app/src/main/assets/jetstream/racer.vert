layout(location=0) in vec3 point;
layout(location=1) in vec3 normal;
layout(location=2) in vec4 paint;
uniform vec3 accent;
uniform float contour;
out vec3 hull;
void main() {
    vec3 p = pilot(point);
    vec3 n = attitude(normal, helm.x, pitch);
    vec3 eye = normalize(-p);
    vec3 sun = normalize(vec3(.55-helm.z,.72,.39));
    vec3 key = zone == 0 ? vec3(1.,.77,.48) : zone == 3 ? vec3(1.,.49,.34) : vec3(.71,.94,1.);
    vec3 skyLight = zone == 3 ? vec3(.35,.33,.79) : vec3(.44,.71,.99);
    vec3 base = paint.rgb;
    if (paint.r > .82 && paint.g < .30 && paint.b < .20 && paint.a < .1) base = accent;
    float fresnel = pow(1.-clamp(dot(eye,n),0.,1.),3.);
    vec3 reflected = reflect(-eye,n);
    float shine = max(0.,dot(n,normalize(sun+eye)));
    vec3 fill = mix(key*.34,skyLight*.77,n.y*.5+.5);
    hull = base*(fill+key*max(.0,dot(n,sun))*.91+vec3(.16));
    hull += key*(pow(shine,34.)*.76+pow(shine,8.)*.14);
    hull += skyLight*(.12+.4*fresnel)*smoothstep(-.4,.8,reflected.y);
    // Glazed canopy picks up a moving horizon line as the jet banks.
    if (paint.b > .43 && paint.r < .14 && paint.a < .1) {
        hull = mix(vec3(.025,.054,.16),skyLight,smoothstep(-.2,.8,reflected.y)*.8);
        hull += key*.69*exp2(-12.*abs(reflected.y-.11))+vec3(.06,.42,.64)*fresnel;
    }
    hull += accent*(.09+.28*flight.w)*max(.0,-n.z);
    hull = mix(hull,base*1.55,paint.a);
    gl_Position = project(p);
    if (contour != 0.) {
        vec2 d = turn(helm.y)*n.xy;
        d /= max(.001,length(d));
        gl_Position.xy += vec2(d.x/aspect,d.y)*abs(contour)*p.z;
        float farZ = p.z + (contour > 0. ? 8. : 7.);
        gl_Position.z = (1.003 - 1.002/farZ)*p.z;
        hull = contour > 0. ? vec3(.025,.06,.14) : vec3(.96,1.,1.);
    }
}
