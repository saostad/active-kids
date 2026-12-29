in vec2 band;
flat in int grid;
uniform float lift;
uniform vec2 barrier;
out vec4 color;
void main() {
    float d = abs(band.x);
    float fade = smoothstep(0.,3.,obstacle.x)*(1.-smoothstep(175.,310.,obstacle.x));
    if (grid == 3) {
        // Kick target. An expanding impact ring burns through the shield.
        vec2 p = band-vec2(0.,2.59);
        float r = length(p);
        float blast = max(0.,barrier.y-1.)*14.;
        float arc = 1.-smoothstep(.07,.14+fwidth(r),abs(r-1.63));
        float reticle = max(arc,1.-smoothstep(.30,.42,r));
        float tile = max(abs(fract(p.x*.45)-.5),abs(fract(p.y*.45)-.5));
        float seam = smoothstep(.40,.5,tile);
        float shock = 1.-smoothstep(0.,.78,abs(r-blast));
        float a = fade*smoothstep(blast-.35,blast,r)*(.74+.16*seam+.1*reticle);
        vec3 c = mix(vec3(.09,.048,.17),vec3(.85,.22,.04),seam*.55+.21*cos(p.x*2.));
        c += vec3(1.,.76,.12)*(reticle*1.5+shock*2.+.24*sin(5.*r+flight.y*4.)+.26);
        color = vec4(c*a,a);
        return;
    }
    if (grid == 2) {
        // Mark the edge that must be cleared with illuminated, moving chevrons.
        float h = lift > 0. ? 3.6-band.y : band.y-2.04;
        float x = abs(fract(band.x*.25+.5)-.5)*4.;
        float aa = max(.04,fwidth(h)+fwidth(x));
        float tip = h-.65-.12*sin(flight.y*6.);
        float arrow = (1.-smoothstep(.17,.17+aa,abs(tip-.9*x)))*(1.-smoothstep(.96,1.1,x));
        float stem = (1.-smoothstep(.14,.14+aa,x))*smoothstep(0.,.28,tip)*(1.-smoothstep(1.78,1.93,tip));
        float mark = max(arrow,stem);
        vec3 glow = lift > 0. ? vec3(.03,.92,1.) : vec3(1.,.09,.6);
        float a = fade*(.55*exp(-x*x-(tip-.92)*(tip-.92))+.92*mark);
        color = vec4(mix(vec3(.018,.01,.06),glow+vec3(.35),mark)*a,min(1.,a));
        return;
    }
    if (grid == 1) {
        float beam = abs(fract(band.y*1.3-flight.y*.31)-.5);
        float stripe = 1.-smoothstep(.02,.06+fwidth(beam),beam);
        float wave = .58+.42*cos(band.x*12.+flight.y*5.);
        float a = fade*(.12+stripe*(.27+.29*wave));
        color = vec4(vec3(1.,.15,.07)*a,a);
        return;
    }
    vec3 rim = lift > 0. ? vec3(.05,.92,1.) : lift < 0. ? vec3(1.,.15,.75) : vec3(1.,.60,.045);
    if (zone == 1 || zone == 4) {
        if (lift == 0.) rim = vec3(1.,.32,.06);
        if (abs(sin(band.y*6.2831853))>.82) fade *= .25;
    }
    if (zone == 3 || zone == 5) {
        float pulse = pow(.5+.5*cos(band.y*50.265-flight.y*7.),4.);
        rim += vec3(.12,.38,.81)*pulse;
    }
    float phase = band.y*6.2831853;
    float spark = pow(max(0.,cos(phase*3.-flight.y*3.)),12.);
    float tabs = smoothstep(.52,.82,cos(phase*12.));
    float core = 1.-smoothstep(.1,.36,d);
    float edge = (1.-smoothstep(.06,.18,abs(d-.63)))*tabs;
    float a = fade*(.6*(1.-d)*(1.-d)+.70*core+.76*edge);
    color = vec4(mix(rim,vec3(1.),core*(.54+.46*spark)+.24*edge)*a,min(1.,a));
}
