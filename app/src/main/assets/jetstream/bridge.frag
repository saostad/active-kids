in vec4 road;
flat in int rail;
flat in int lane;
out vec4 color;
void main() {
    if (road.z < .5) discard;
    float x = abs(road.x);
    float z = road.y;
    vec3 light = lane == 0 ? vec3(.07,.97,1.) :
        lane < 0 ? vec3(1.,.15,.71) : vec3(1.,.67,.06);
    float bars = abs(fract(z*.25)-.5);
    float planks = smoothstep(.035,.09,bars);
    vec3 base = zone == 0 || zone == 2 || zone == 4 ? vec3(.51,.27,.115) :
                zone == 1 || zone == 5 ? vec3(.22,.54,.79) : vec3(.18,.18,.31);
    vec3 c = base*(.66+.33*planks+.15*sin(z*4.));
    float dash = smoothstep(.15,.25,abs(fract((z-3.*x)/12.)-.5));
    c += light*(.85*step(.83,x)+.36*dash*(1.-smoothstep(.36,.45,x)));
    if (rail != 0) {
        c = base*(.42+.36*planks)+light*(smoothstep(.28,.44,road.w)+1.-smoothstep(.0,.15,bars));
    }
    color = vec4(mist(c,flight.x+max(0.,z-path.x)),1.);
}
