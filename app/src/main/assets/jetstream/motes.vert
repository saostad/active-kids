// A sparse volume of dust, ice crystals, pollen or sparks passing the camera.
out vec2 local;
out vec4 tint;
void main() {
    float id = float(gl_InstanceID);
    vec3 seed = fract(sin((id+1.)*vec3(17.12,7.11,3.75))*vec3(915.7,211.6,715.1));
    local = vec2(gl_VertexID&1,gl_VertexID>>1)*2.-1.;
    if (gl_InstanceID >= 82) {
        // Two fans spring from the wake when the pilot skims the water.
        float t = fract(flight.x/21.+seed.z);
        float side = (gl_InstanceID&1)==0 ? -1. : 1.;
        float h = 2.5+seed.y*3.8;
        vec3 p = vec3(craft.x+side*(1.2+t*(2.2+seed.x*3.6)),
                      -altitude-deck+h*t*(1.-t),chase-1.-t*7.);
        vec4 a = project(p);
        vec2 axis = normalize(vec2(side*3.,h*(1.-2.*t)));
        a.xy += (axis*local.y*.26+vec2(-axis.y,axis.x)*local.x*.08)*vec2(1.,aspect);
        tint = vec4(.71,.97,1.,(1.-t)*smoothstep(.35,1.5,-path.y));
        gl_Position = a;
        return;
    }
    if (gl_InstanceID >= 64) {
        if (path.x < .5) { gl_Position = vec4(2.,2.,0.,1.); tint = vec4(0.); return; }
        // Sparks leave the actual wing tip and fall away under the slipstream.
        float t = fract(flight.x/33.+seed.z);
        float side = sign(camera);
        vec3 tip = pilot(vec3(2.93*side,.94,-1.58));
        vec3 v = vec3(side*(.45+seed.x*2.2),seed.y*2.6-1.,-4.);
        vec3 p = tip+t*v;
        p.y -= t*t*1.4;
        vec4 a = project(p);
        vec2 axis = normalize(v.xy-vec2(0.,2.8*t)-v.z*p.xy/p.z);
        a.xy += (axis*local.y*.15+vec2(-axis.y,axis.x)*local.x*.027)*vec2(1.,aspect);
        tint = vec4(1.,.48+seed.x*.48,.12,1.-t*t);
        gl_Position = a;
        return;
    }
    float z = mod(seed.z*74.-flight.x,74.);
    float drift = sin(flight.y*1.3+id);
    vec3 p = vec3((seed.x-.5)*27.-camera*9.55+drift*.36,seed.y*15.-6.+drift*.5,z+2.);
    if (zone==1) p.y = mod(seed.y*15.-flight.y*(.9+seed.x),15.)-6.;
    if (zone==5) p.y = mod(seed.y*18.+flight.y*3.6,18.)-8.;
    vec4 a = project(p);
    if (zone==5) {
        a.xy += local*vec2(1.,aspect)*(.09+.16*seed.x);
        tint = vec4(.48,.96,1.,.76*smoothstep(0.,6.,z));
        gl_Position = a;
        return;
    }
    vec2 dir = normalize(p.xy+vec2(.01,.01));
    float speed = .12+.36*flight.w;
    vec2 offset = dir*local.y*(.035+speed*length(p.xy)/p.z)+vec2(-dir.y,dir.x)*local.x*.039;
    a.xy += offset*vec2(1.,aspect);
    vec3 hue = zone==0 ? vec3(1.,.80,.39) : zone==1 ? vec3(.87,.98,1.) :
               zone==2 ? vec3(.79,1.,.35) : vec3(1.,.55,.15);
    tint = vec4(hue,.72*smoothstep(0.,4.,z)*(1.-smoothstep(24.,65.,z)));
    gl_Position = a;
}
