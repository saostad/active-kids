"""Bake the repeating course geometry. Run with python3 tools/blender/jetstream_course.py.
Positions use 1/32 metre fixed point (1/16 along the track). Each triangle stores its material and baked light.
The renderer bends the course in world space and applies atmospheric and moving light.
"""
import math
from pathlib import Path
from random import Random
import struct

out = Path(__file__).resolve().parents[2]/"app/src/main/assets/jetstream"
rand = Random(123)
r = rand.uniform
cos, sin = math.cos, math.sin
FLOOR, STONE, METAL, BLUE, AMBER, LEAVES, HAZARD = range(7)


def tri(a, b, c, mat, ao=1, uv=(0, 1, 2)):
    u, v, w = (q-p for p, q in zip(a, b))
    i, j, k = (q-p for p, q in zip(a, c))
    x, y, z = v*k-w*j, w*i-u*k, u*j-v*i
    light = (.7 + .49*(.63*x+.7*y+.34*z)/max(.001, math.hypot(x, y, z))) * ao
    for corner, p in zip(uv, (a, b, c)):
        value = corner if mat == LEAVES else min(255, round(light*190))
        mesh.extend(struct.pack("<hhhBB", round(p[0]*32), round(p[1]*32), round(p[2]*16), mat, value))


def quad(a, b, c, d, mat, ao=1):
    tri(a, b, c, mat, ao)
    tri(c, d, a, mat, ao, (2, 3, 0))


def join(a, b, mat, ao=1):
    for i in range(len(a)):
        quad(a[i-1], b[i-1], b[i], a[i], mat, ao)


def box(x, y, z, w, h, d, mat, tilt=0):
    def ring(j):
        return [(x+u*w*cos(tilt)-j*h*sin(tilt), y+j*h*cos(tilt)+u*w*sin(tilt), z+v*d)
                for u, v in [(-.5, -.5), (.5, -.5), (.5, .5), (-.5, .5)]]
    a, b = ring(-.5), ring(.5)
    join(a, b, mat)
    quad(*reversed(b), mat)
    quad(*a, mat)


def rock(x, y, z, w, h, d, mat=STONE, n=8, sharp=False):
    offset = r(0, 2)
    angles = [offset+i*math.tau/n for i in range(n)]
    radii = [r(.68, 1) for _ in angles]
    rings = [(-.22, 1), (.54, .66), (1, .12)] if sharp else [(-.18, 1), (.63, .94), (.93, .64)]
    last = None
    for v, scale in rings:
        row = [(x+w*(cos(a)*scale*t+.19*v), y+h*(v+r(-.08, .08)), z+d*sin(a)*scale*t)
               for a, t in zip(angles, radii)]
        if last:
            join(last, row, mat)
        last = row
    for i in range(n):
        tri(row[i], row[i-1], (x+.19*w, y+h, z), mat)


def arch(z, radius, length, mat):
    def point(i, size, depth):
        a = math.pi*i/18
        return cos(a)*size, sin(a)*size-1, z+depth
    for i in range(18):
        for (s, t), (u, v) in [((radius, 0), (radius, length)), ((radius+1.5, 0), (radius, 0)),
                               ((radius, length), (radius+1.5, length))]:
            quad(point(i, s, t), point(i+1, s, t), point(i+1, u, v), point(i, u, v), mat)
        if mat == METAL and i%3 != 1:
            quad(point(i, radius-.08, .3), point(i+.86, radius-.08, .3),
                 point(i+.86, radius-.08, .61), point(i, radius-.08, .61), AMBER if i%2 else BLUE)


def trees(side, z):
    # Crossed cutouts for fine branches over a solid, shadowed riverbank.
    for i in range(5):
        x = side*r(16, 24)
        h = r(21, 39) if i < 2 else r(3, 13)
        y = -1 if i < 2 else -2
        depth = z+r(-6, 6)
        for angle in [r(-.42, .42), r(1.2, 2.05)]:
            dx, dz = cos(angle)*h*.48, sin(angle)*h*.48
            quad((x-dx, y+h, depth-dz), (x+dx, y+h, depth+dz),
                 (x+dx, y, depth+dz), (x-dx, y, depth-dz), LEAVES)
    rock(side*22, 0, z, 8, r(3, 12), 13)


def yard(side, z):
    x = side*r(23, 32)
    tilt = r(-.6, .6)
    if z%72 == 0:
        # Wrecked cylindrical hulls with torn-open ends and luminous couplings.
        def hoop(d, radius):
            return [(x+radius*cos(i*math.pi/9)+tilt*d, 5+radius*sin(i*math.pi/9)+d*.18, z+d) for i in range(18)]
        join(hoop(-9, 9), hoop(12, 9), METAL)
        join(hoop(-9, 7.6), hoop(-9, 9), METAL)
        join(hoop(-8.8, 7.5), hoop(-8.4, 7.5), AMBER)
        for d in (-8, 1, 9):
            join(hoop(d, 9.4), hoop(d+1, 9.4), METAL)
        return
    box(x, 5, z, 12, 16, 17, METAL, tilt)
    for i in range(4):
        box(x-side*6.1*cos(tilt), 5-side*6.1*sin(tilt), z+4*i-6, .34, 12, .5, METAL, tilt)
    if r(0, 1) < .28:
        box(x, 17, z, 2.4, 35, 2.4, METAL, tilt)
        box(x, 28, z, 26, 1.6, 1.8, METAL, tilt)
    box(side*15.6, .5, z, 2.6, 1.6, 7, METAL)
    box(side*14.22, .84, z, .18, .27, 5, AMBER)


def cliffs(side, zone):
    # Continuous cross-sections, with strata that step in and out of the cliff.
    prev = None
    for z in range(0, 769, 4):
        t = z%768
        a = t*math.tau/768
        depth = 20+3*sin(9*a+side)+2*cos(17*a+side)
        height = (27+13*sin(6*a+side)+9*sin(14*a+side)) * [1, .85, .42, .39][zone]
        row = []
        for i, (dx, dy) in enumerate([(0, -2), (0, .05), (1, .16), (4, .18), (3, .21), (3, .36),
                                      (5, .41), (5, .63), (8, .65), (7, .7), (8, .96), (16, 1), (42, .9)]):
            noise = sin((t+3)*(.44+i*.04)+side)
            row.append((side*(depth+dx+noise), dy*height+noise*.54, z))
        if prev:
            for i in range(1, len(row)):
                q = [prev[i-1], prev[i], row[i], row[i-1]]
                quad(*(q if side < 0 else q[::-1]), STONE, .77 if i in (1, 4, 9) else 1)
        prev = row


def save_sections(name, mesh):
    # A small index lets the GPU skip sections beyond the camera's draw distance.
    sections = [bytearray() for _ in range(16)]
    for i in range(0, len(mesh), 24):
        z = sum(struct.unpack_from("<h", mesh, i+j)[0] for j in (4, 12, 20))/(3*16)
        sections[max(0, min(15, int(z/48)))].extend(mesh[i:i+24])
    # Append the first ten sections so every view spans a contiguous ten-section range,
    # including views straddling the end of the loop.
    for section in sections[:10]:
        copy = section.copy()
        for i in range(4, len(copy), 8):
            struct.pack_into("<h", copy, i, struct.unpack_from("<h", copy, i)[0] + 768*16)
        sections.append(copy)
    index = struct.pack("<26I", *(len(section)//8 for section in sections))
    (out/(name+".mesh")).write_bytes(index + b"".join(sections))


for zone, name in enumerate(["mesa", "frost", "jungle", "salvage"]):
    mesh = bytearray()
    for z in range(0, 768, 4):
        quad((-58, 0, z), (-58, 0, z+4), (58, 0, z+4), (58, 0, z), FLOOR)
    for side in (-1, 1):
        cliffs(side, zone)
        for z in range(0, 768, 12):
            if zone == 2:
                trees(side, z)
            elif zone == 3 and z%24 == 0:
                yard(side, z)
            else:
                rock(side*r(18, 22), 0, z, r(3.5, 6), r(3, 22), r(6, 15), sharp=zone == 1)
                if zone == 1:
                    for i in range(3):
                        rock(side*r(17.6, 20), 0, z+r(-4, 4), r(2, 5), r(5, 28), 4, n=5, sharp=True)
            for i in range(4):
                rock(side*r(13.6, 17), 0, z+r(0, 12), r(.4, 1.6), r(.3, 1.9), r(.8, 2.7), n=5)
            if z%36 == 0:
                rock(side*r(42, 75), 0, z, 30, r(28, 87), 38, sharp=zone != 0)
            if z%24 == 0:
                box(side*14, .6, z, .46, 1.5, .75, METAL, -.24*side)
                box(side*13.91, 1, z-.41, .46, .22, .12, BLUE, -.24*side)
                box(side*13.81, 1.33, z, .52, .15, 1.1, BLUE, -.24*side)
    if zone in (0, 1):
        for z in (112, 346, 586):
            rock(0, 14, z, 36, 7, 10)
            for side in (-1, 1):
                rock(side*21, 0, z, 7, 24, 10)
    if zone == 3:
        for z in range(0, 768, 16):
            if z%384 < 240:
                arch(z, 15.8, 1.5, METAL)
                if z%384 < 144:
                    arch(z, 17, 16, METAL)
    # Only the transparent cutouts need a shader with discard. Keep the river
    # and banks on the same early depth-test path as the other courses.
    if zone == 2:
        opaque, leaves = bytearray(), bytearray()
        for i in range(0, len(mesh), 24):
            (leaves if mesh[i+6] == LEAVES else opaque).extend(mesh[i:i+24])
        save_sections("trees", leaves)
        mesh = opaque
    save_sections(name, mesh)

mesh = bytearray()
rock(0, 0, 0, 1.06, 8, 3.6, HAZARD, 11)
for side in (-1, 1):
    rock(.68*side, 0, 0, .4, 4, 2.7, HAZARD, 7)
    box(.76*side, .16, -2.2, .53, .24, .34, AMBER)
(out/"pinnacle.mesh").write_bytes(mesh)
