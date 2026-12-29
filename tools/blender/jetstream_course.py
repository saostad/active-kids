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
FLOOR, STONE, METAL, BLUE, AMBER, LEAVES = range(6)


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


# The sector meshes share the forward distance table, but each builds its own cross-section.
SNOW, BASALT, WATERFALL, MOSS, COPPER, PANEL, GLASS, BEACON, PIPE, CEILING = range(6, 16)


def floor(width, y=0):
    for z in range(0, 768, 4):
        quad((-width, y, z), (-width, y, z+4), (width, y, z+4), (width, y, z), FLOOR)


def needle(x, y, z, width, height, mat, dx=0):
    base = [(x+width*cos(i*math.pi/3), y, z+width*sin(i*math.pi/3)) for i in range(6)]
    row = [(x+dx*.68+width*.65*cos(i*math.pi/3), y+height*.68, z+width*.65*sin(i*math.pi/3)) for i in range(6)]
    join(base, row, mat)
    for i in range(6):
        tri(row[i-1], row[i], (x+dx,y+height,z), mat, .88+.16*(i%2))


def fjord():
    # A low, open sea with islands, navigational buoys and distant peaks.
    floor(160)
    for side in (-1, 1):
        for z in range(0, 768, 64):
            x = side*r(67, 105)
            h = r(23, 58)
            needle(x, -5, z, 34, h, STONE, side*7)
            needle(x+side*4.9, h*.70-5, z, 20, h*.31, SNOW, side*2)
            if z%192 == (0 if side==1 else 128):
                # Striped coastal beacons, visible above the floes.
                x = side*29
                rock(x, 0, z, 12, 6, 10, SNOW)
                for i in range(6):
                    w = 5-i*.4
                    box(x, 5+i*2.4, z, w, 2.42, w, SNOW if i%2 else COPPER)
                box(x, 19, z, 5, .8, 5, BASALT)
                box(x, 20.8, z, 3.1, 2.8, 3.1, BEACON)
                for dx in (-1.72,1.72):
                    for dz in (-1.72,1.72):
                        box(x+dx,20.8,z+dz,.26,3,.26,BASALT)
                box(x,22,z,5,.45,5,BASALT)
                box(x,18.5,z,6,.32,6,COPPER)
                for j in range(3):
                    box(x,6+j*4.6,z-2.5+j*.42,.81,1.55,.24,BASALT)
                needle(x, 22, z, 3.9, 3.4, COPPER)
        for z in range(0, 768, 24):
            x = side*r(26,46)
            if z%96:
                rock(x, -1, z, 12, r(6,19), 13, STONE, n=6, sharp=True)
            rock(side*r(18,23), -.28, z, 5, r(.7,1.9), 6, SNOW, n=6)
            box(side*13.4, .55, z, .46, 1.8, .46, COPPER)
            box(side*13.4, 1.62, z, .44, .35, .44, BEACON)


# Agricultural valley and submerged research preserve. The material ids for
# these two worlds are local to their own shader palettes, starting at 16.
def farms():
    floor(115)
    for side in (-1,1):
        for z in range(0,768,12):
            box(14*side,1,z,.44,2.2,.44,17)
            box(14*side,1.41,z+6,.32,.36,12,17)
            box(14*side,.78,z+6,.3,.25,12,18)
            x = side*r(18,34)
            box(x,2,z,1.05,5,1.2,18)
            rock(x,4,z,3.4,r(4,9),4,19 if z%36 else 20,7)
            for offset in (0,4,8):
                box(side*61,.55,z+offset,46,1.01,2.5,20)
        for z in range(36 if side<0 else 94,768,128):
            x = side*29
            # Pitched barn, crossed white door straps, loft window and grain silo.
            box(x,6,z,18,13,22,16)
            for sign in (-1,1):
                box(x+sign*5,14.4,z,12,.78,24,21,-sign*.55)
                box(x+sign*9,6,z-11.3,.8,12,.75,17)
                box(x+sign*6,6,z-11.3,2.25,2.8,.76,22)
            box(x,13.1,z,11,4,21.8,16)
            box(x,4,z-11.4,8,8,.46,18)
            for angle in (-.78,.78):
                box(x,4,z-11.7,.49,10.46,.31,17,angle)
            box(x,11.1,z-11.45,18.5,.58,.3,17)
            box(x,13,z-11.1,2.5,2.65,.49,22)
            box(x+side*14,10,z,6,20,6,17)
            rock(x+side*14,19,z,5,6,5,21,8,True)
            for j in range(4):
                rock(side*(52+j*14),0,z+j*17,24,r(14,39),39,19,10)
            for j in range(3):
                box(side*(18+j*2),1.26,z+32+j*2,3.5,2.5+j,4.5,20)
            # A four-bladed wind pump above the wheat.
            x = side*33
            box(x,10,z+49,3,22,3,17)
            for j in range(4):
                angle = math.pi*.5*j+.64
                box(x+6*cos(angle),20+6*sin(angle),z+47,12,1.9,.49,29,angle)
                box(x+10*cos(angle),20+10*sin(angle),z+46.7,2.5,2,.32,30,angle)


def reef():
    floor(115,-3)
    for side in (-1,1):
        for z in range(0,768,8):
            box(12.5*side,-1.2,z+4,.38,.38,8,BLUE)
            if z%32==0:
                box(12.5*side,-2,z,1,4,1,25)
                box(12.5*side,.37,z,1.2,.79,1.2,BLUE)
            x = side*r(19,29)
            rock(x,-3,z,6,r(7,18),8,25,7)
            for j in range(4):
                height=r(4,12)
                stalk=side*r(15,23)
                needle(stalk,-3,z+j*2,.91,height,26,r(-.8,.8))
            if z%16==0:
                for j in range(4):
                    y=j*2
                    rock(x+side*(j-4),y,z,3.7,1.35,3,23 if j%2 else 24,8)
            if z%64==0:
                for j in range(5):
                    xx=side*r(16,35)
                    yy=r(7,23)
                    zz=z+r(2,24)
                    # Schools of fish. Their fins and bodies share a swim phase.
                    # Elliptical cross sections, with a slender tail and dorsal fin.
                    prev = None
                    for step, radius in [(-2.2,.05),(-.38,1.07),(.93,.94),(1.72,.54),(2,.05)]:
                        pts = [(xx+step,yy+radius*cos(a*math.pi/4),zz+.59*radius*sin(a*math.pi/4)) for a in range(8)]
                        if prev:
                            join(prev,pts,27)
                        prev=pts
                    tri((xx-1.71,yy,zz),(xx-3.4,yy-1.3,zz),(xx-3.4,yy+1.3,zz),27)
                    tri((xx-.82,yy+.84,zz),(xx-1.35,yy+1.69,zz),(xx+.54,yy+.82,zz),27)
            if z%96==0:
                rock(side*43,-4,z,16,r(22,48),23,25)
                for j in range(3):
                    box(side*(26+j*11),11,z+13,3,31-j*4,3,28)
                box(side*37,24,z+13,26,3.6,4,28,side*-.18)


def ruins():
    # Walls of falling water alternate with stepped terraces, broken columns and vines.
    for z in range(0, 768, 96):
        side = 1 if z%192 else -1
        for i in range(4):
            box(side*(27+i*2), 4.5*i+1, z+13, 13, 5, 35-i*4, BASALT)
            box(side*(27+i*2), 4.5*i+3.5, z+13, 14, .7, 36-i*4, MOSS)
        for i in range(5):
            x = -side*(16.5+i*.18)
            box(x, 10, z+i*4, 1.8, 21, 4.3, WATERFALL)
            rock(x, .1, z+i*4, 3, 1.2, 3.5, SNOW, n=5)
        for s in (-1,1):
            x = s*16
            for i in range(5):
                box(x, i*3+1.3, z+54, 5.5, 2.97, 5.5, BASALT)
                box(x, i*3+2.8, z+54, 5.7, .28, 5.7, MOSS)
            box(x, 8, z+51, .5, 12, .5, BEACON)
        box(0, 15, z+54, 39, 3, 5, BASALT)
        box(0, 17, z+54, 41, 1.1, 7, MOSS)
        for i in range(19):
            h = r(.5,4)
            box(r(-14,14), 15-h/2, z+51, .22, h, .25, MOSS, r(-.13,.13))


def orbit():
    # No floor, cliffs or tunnel. Paired guide rails float between space stations.
    for side in (-1,1):
        for z in range(0,768,8):
            box(side*13,0,z+4,.38,.26,8,BLUE)
            box(side*13,-.74,z+4,1.6,1.3,8,METAL)
            if z%48 == 0:
                box(side*13,1.1,z,.45,2.5,.45,AMBER)
                box(side*21,-2,z,16,1.3,2,PANEL)
        for z in range(0 if side<0 else 64,768,128):
            x, y = side*r(38,51), r(-9,18)
            box(x,y,z,10,12,22,PANEL)
            for edge in (-1,1):
                box(x+edge*4.9,y,z,1.5,14,25,METAL)
                box(x+edge*5.1,y,z-12.6,.42,10,.4,AMBER)
            for k in range(4):
                box(x,y,z-9+k*6,12,13,.52,COPPER)
            box(x,y,z-11.3,8,6,1,COPPER)
            box(x,y,z-12,5,1.4,1,BLUE)
            for direction in (-1,1):
                box(x,y+direction*18,z,1,36,1,METAL)
                for i in range(4):
                    for j in range(2):
                        box(x+(j-.5)*12,y+direction*(10+i*7),z,11.6,6.4,.6,GLASS)
            for i in range(3):
                box(x+side*25,y+13*i,z+60,8,8,45,PANEL)
                box(x+side*25,y+13*i,z+37,5,4,2,BEACON)

# Independent seeds keep crop layout changes from reshaping the reef.
for name, build in [('farms', farms), ('reef', reef)]:
    rand.seed(name)
    mesh = bytearray()
    build()
    save_sections(name, mesh)

rand.seed(123)
for name, build in [('frost',fjord), ('salvage',orbit)]:
    mesh = bytearray()
    build()
    save_sections(name,mesh)

for zone, name in [(0, "mesa"), (2, "jungle")]:
    mesh = bytearray()
    floor(58)
    for side in (-1,1):
        cliffs(side,zone)
        for z in range(0,768,12):
            if zone == 2:
                trees(side,z)
            else:
                rock(side*r(18,22),0,z,r(3.5,6),r(3,22),r(6,15))
                if z%36 == 0:
                    rock(side*r(42,75),0,z,30,r(28,87),38)
                if z%24 == 0:
                    box(side*14,.6,z,.46,1.5,.75,METAL,-.24*side)
                    box(side*13.81,1.33,z,.52,.15,1.1,BLUE,-.24*side)
    if zone == 0:
        for z in (112,346,586):
            rock(0,14,z,36,7,10)
            for side in (-1,1):
                rock(side*21,0,z,7,24,10)
    else:
        ruins()
        opaque, leaves = bytearray(), bytearray()
        for i in range(0, len(mesh), 24):
            (leaves if mesh[i+6] == LEAVES else opaque).extend(mesh[i:i+24])
        save_sections("trees", leaves)
        mesh = opaque
    save_sections(name, mesh)
