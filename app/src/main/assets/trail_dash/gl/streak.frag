in vec2 vSpot;
in vec4 vColor;
out vec4 color;
void main() {
    float f = 1.0 - vSpot.x * vSpot.x;
    color = vec4(vColor.rgb * vColor.a * f, 0.0);
}
