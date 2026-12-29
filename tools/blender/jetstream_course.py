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


def plant(x, y, z, width, height, angle, tile):
    # Leaves reuse the light byte for four UV corners and the atlas tile.
    dx, dz = cos(angle)*width*.5, sin(angle)*width*.5
    a,b,c,d = ((x-dx,y+height,z-dz),(x+dx,y+height,z+dz),(x+dx,y,z+dz),(x-dx,y,z-dz))
    k = tile*4
    tri(a,b,c,LEAVES,uv=(k,k+1,k+2))
    tri(c,d,a,LEAVES,uv=(k+2,k+3,k))


def trees(side, z):
    # Alternating coves, forest and cliffs. The nearest leaves remain clear of
    # a banking plane even at the outside edge of the flight corridor.
    cove = .5+.5*sin(z*math.tau/384+side)
    x = side*(24+17*cove)
    h = r(17,32)
    plant(x,-.7,z,h*1.1,h,r(-.42,.42),0)
    if z%24==0:
        plant(side*(20+7*cove),-.75,z+5,16,17,r(-.54,.54),1)
    ledge = side*(16.5+2.8*cove)
    rock(ledge,-1.2,z,4.3,r(2.35,4.1),9,STONE,n=9)
    for j in range(3):
        xx = side*r(14.6,17.2)
        zz = z+4*j
        plant(xx,-.36,zz,r(4,7),r(3.4,6.2),-side*r(.42,1.15),3)
        plant(xx,-.26,zz,r(4.5,6.7),r(2.1,3.1),-side*r(.05,.38),4)
    # Ferns over the tops of the banks and thickets further up the slopes.
    plant(ledge,1.22,z,11,6,-side*.85,3)
    plant(x+side*11,5,z,32,27,r(-.41,.41),1)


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
# Additional materials use a separate range above the packed terrain palette.
SPRING, BALLOON, CANVAS = 31, 35, 36
STRIPE, RAY, BELLY, FIN = range(39, 43)


def lathe(x, z, profile, mat, sides=12, striped=False):
    prev = None
    for y, radius in profile:
        row = [(x+radius*cos(i*math.tau/sides),y,z+radius*sin(i*math.tau/sides)) for i in range(sides)]
        if prev:
            for i in range(sides):
                quad(prev[i-1],row[i-1],row[i],prev[i],CANVAS if striped and i%2 else mat)
        prev = row


def crown(x, y, z, radius, mat):
    # A scalloped silhouette, with the underside shaded into the branches.
    last = None
    for j,(dy,scale) in enumerate([(-.74,.18),(-.32,.91),(.28,1),(.79,.61),(1,.025)]):
        row = []
        for i in range(8):
            a = math.tau*(i+.24*(j%2))/8
            k = radius*scale*(1+.12*sin(i*11+x))
            row.append((x+k*cos(a),y+dy*radius,z+k*sin(a)))
        if last:
            join(last,row,mat,.61+j*.115)
        last = row


def farms():
    floor(125)
    for side in (-1,1):
        for z in range(0,768,12):
            box(14*side,1,z,.42,2.24,.45,18)
            box(14*side,2.1,z,.5,.24,.51,17)
            box(14*side,1.54,z+6,.32,.34,12,18)
            box(14*side,.78,z+6,.3,.25,12,18)
            for i in range(3):
                sunflower = (i+z//12)%3 == 0
                plant(side*r(14.3,16.21),-.34,z+i*4,6.2,r(2.9,4.2) if sunflower else 2.1,
                      -side*r(.51,1.24),3 if sunflower else 4)
            if z%24 == 0:
                x = side*r(20.5,28)
                h = r(10.7,16.5)
                tile = 2 if z%72==0 else 1
                plant(x,-.52,z,h*.98,h,-side*.63,tile)
                plant(x,-.52,z,h*.93,h,side*.75,tile)
            else:
                crown(side*19.5,.62,z,1.92,SPRING)
            for offset in (0,4,8):
                box(side*61,.55,z+offset,46,1.01,2.5,20)
        for z in range(36 if side<0 else 94,768,128):
            x = side*30
            # Timber siding, loft, lintels and a folded gable over double doors.
            box(x,6,z,18,12,22,16)
            for end in (-1,1):
                zz = z+11.02*end
                tri((x,17.94,zz),(x-9,12,zz),(x+9,12,zz),16)
                box(x,13.6,zz+end*.13,2.78,2.69,.26,17)
                box(x,13.6,zz+end*.3,2.34,2.27,.16,22)
            for sign in (-1,1):
                box(x+sign*4.81,14.91,z,12.53,.63,24,21,-sign*.59)
                box(x+sign*4.81,14.91,z-12.04,12.53,.56,.28,17,-sign*.59)
                box(x+sign*9,6,z-11.35,.76,12,.76,17)
                box(x+sign*6.46,6,z-11.3,3.36,3.65,.51,17)
                box(x+sign*6.46,6,z-11.65,2.93,3.12,.15,22)
                box(x+sign*6.46,6,z-11.76,.17,3.22,.13,17)
                box(x+sign*6.46,6,z-11.76,3,.19,.13,17)
                box(x+sign*4.17,4,z-11.4,.5,8.48,.62,17)
                box(x,4,z-11.7,.45,10.45,.31,17,sign*.78)
            box(x,4,z-11.32,8,8,.46,18)
            box(x,8.5,z-11.62,9,.55,.62,17)
            box(x,11.83,z-11.4,18.5,.6,.58,17)
            box(x,17.9,z,.86,.75,24.3,21)
            lathe(x+side*14,z,[(0,4.6),(18,4.6),(19,4.32)],17)
            lathe(x+side*14,z,[(19,4.72),(20,4.15),(22,2.87),(23,.2)],21)
            for j in range(4):
                crown(side*(58+j*14),-4,z+j*17,r(17,31),19)
            for j in range(3):
                box(side*(18+j*2),1.26,z+32+j*2,3.5,2.5+j,4.5,20)
            # A stone mill, with red-tipped sails rotating around a single hub.
            x = side*33
            lathe(x,z+54,[(0,7.3),(21,4.5)],17)
            lathe(x,z+54,[(21,5.79),(22,5.81),(28,.25)],16)
            lathe(x,z+54,[(7,6.57),(7.7,6.56)],18)
            for j in range(4):
                a = math.pi*.5*j+.64
                box(x+6*cos(a),20+6*sin(a),z+47,12,.63,.49,29,a)
                box(x+8.2*cos(a),20+8.2*sin(a),z+47,7.3,1.9,.44,29,a)
                box(x+11*cos(a),20+11*sin(a),z+46.7,1.83,2,.32,30,a)
            crown(x,20,z+46,1.36,18)
        # Hot air balloons are far above the flight corridor.
        for z in (148,532):
            x = side*r(39,67)
            y = r(36,47)
            zz = z+side*50
            lathe(x,zz,[(y,2.1),(y+7,8),(y+13,9.1),(y+18,7.33),(y+21,3.3),(y+21.42,.1)],BALLOON,16,True)
            box(x,y-4,zz,3,2.5,2.5,18)
            for sign in (-1,1):
                box(x+sign*1.54,y-1.74,zz,.16,3.45,.16,21)


def ray(z):
    # The two fins form a continuous wing with a pale underbelly. Material
    # ids 40..42 share a bending wave in terrain.vert, anchored at the spine.
    y = 17
    for side in (-1,1):
        last = None
        for j in range(13):
            u = j/12
            x = side*u*13
            a = z-4.4+7*u*u
            b = z+5.4-2.7*u
            t = 1.05*(1-u)
            row = [(x,y,a),(x,y+t,(2*a+b)/3),(x,y+t*.56,(a+2*b)/3),(x,y,b),
                   (x,y-t*.45,(a+2*b)/3),(x,y-t*.75,(2*a+b)/3)]
            if last:
                for k in range(6):
                    quad(last[k-1],row[k-1],row[k],last[k],RAY if 1<=k<=3 or j>10 else BELLY)
            last = row
        quad((side*.9,y,z-3.9),(side*2.3,y,z-3.9),(side*2.6,y-.53,z-6),(side*1.85,y,z-6.3),FIN)
    tri((-.46,y,z+4),(.46,y,z+4),(0,y+.35,z+16),RAY)


def reef():
    floor(115,-3)
    for z in (86,354,644):
        ray(z)
    for side in (-1,1):
        for z in range(0,768,8):
            box(12.5*side,-1.2,z+4,.38,.38,8,BLUE)
            if z%32==0:
                box(12.5*side,-2,z,1,4,1,25)
                box(12.5*side,.37,z,1.2,.79,1.2,BLUE)
            x = side*r(20,31)
            rock(x,-3,z,6,r(7,18),8,25,7)
            for j in range(2):
                height = r(5,12)
                stalk = side*r(15.6,23)
                prev = None
                for k in range(6):
                    u = k/5
                    w = .61*(1-u*u)
                    mid = stalk+.61*sin(u*6+j)
                    row = [(mid+w*s,u*height-3,z+j*1.5+.43*cos(u*5+j)+s*.32) for s in (-1,1)]
                    if prev:
                        quad(prev[0],prev[1],row[1],row[0],26,.68+.32*u)
                    prev = row
            # Broken bands of kelp give way to coral gardens and fans.
            tile = 1+(z//8+int(side))%4
            width = r(7.2,10.8)
            base = side*r(16.6,19.5)
            plant(base,-3,z,width,r(7.6,13.9),-side*r(.48,1.15),tile)
            plant(base,-3,z+1,width*.85,r(6.7,9.6),side*.35,2 if tile==2 else 4)
            plant(side*14.9,-3,z+3.7,5.1,r(3.66,6.51),-side*.57,4 if tile==1 else 1)
            if z%64==0:
                for j in range(4):
                    xx, yy, zz = side*r(16,35), r(7,23), z+r(2,24)
                    prev = None
                    for k,(step,radius) in enumerate([(-2.2,.07),(-1.25,.75),(-.92,.92),(-.21,1.07),(.23,1.02),(1.11,.84),(1.6,.52),(2,.05)]):
                        pts = [(xx+step,yy+radius*cos(a*math.pi/4),zz+.59*radius*sin(a*math.pi/4)) for a in range(8)]
                        if prev:
                            join(prev,pts,STRIPE if k in (2,4,6) else 27)
                        prev = pts
                    # Dark eyes on both flanks of each striped fish.
                    for facing in (-1,1):
                        eye = zz+facing*.44
                        quad((xx+1.17,yy+.05,eye),(xx+1.4,yy+.05,eye),(xx+1.4,yy+.29,eye),(xx+1.17,yy+.29,eye),38)
                    tri((xx-1.71,yy,zz),(xx-3.4,yy-1.3,zz),(xx-3.4,yy+1.3,zz),27)
                    tri((xx-.82,yy+.84,zz),(xx-1.35,yy+1.69,zz),(xx+.54,yy+.82,zz),27)
            if z%96==0:
                rock(side*43,-4,z,16,r(22,48),23,25)
                for j in range(3):
                    xx=side*(26+j*11)
                    lathe(xx,z+13,[(-4,2.65),(23,1.91),(24,2.56)],28,9)
                    for y in (0,5,10,15,20):
                        lathe(xx,z+13,[(y,2.65),(y+.45,2.65)],25,9)
                box(side*37,24,z+13,26,3.6,4,28,side*-.18)


def ruins():
    # Four cascades are separated by open river. Each crosses the waterline
    # where spray.vert emits mist and terrain.frag lights the foaming apron.
    for index,z in enumerate(range(0,768,192)):
        side = 1 if index%2 else -1
        for j in range(12):
            height = r(22,40)
            zz = z+5*j
            rock(side*26,-3,zz,10.2,height,7.9,STONE)
            rock(side*34,5,zz,12,height+4,12,STONE)
            plant(side*17,height*.51,zz,13,13,-side*.88,2)
        for j in range(9):
            x = side*r(14.35,15.75)
            zz = z+12+j*2.85
            height = 21+3.4*cos(j*.75)
            # A bowed curtain of water with a lip, a fall and a wide toe.
            last = None
            for y, offset in [(height+.2,5),(height,2),(height-1,.8),(height-4,.4),(3,0),(-.3,-1.55)]:
                row = [(x+side*offset,y,zz+shard) for shard in (-1.7,1.7)]
                if last:
                    quad(last[0],last[1],row[1],row[0],WATERFALL)
                last = row
            rock(x,.0,zz,2.4,r(.36,1.44),3.2,SNOW,n=7)
        # Broken stone viaducts with hanging shoots on alternating bends.
        if index%2==0:
            for s in (-1,1):
                for j in range(5):
                    rock(s*19,3.3*j-2,z+77,6.2,6.6,6.1,STONE,9)
            for j in range(11):
                x = (j-5)*3.6
                y = 16.8-.021*x*x
                rock(x,y,z+77,4.2,r(3.4,5),5,STONE,8)
                plant(x,y-3.2,z+72,6.4,r(4.4,6.7),r(-.45,.45),2)
        # Distant alpine ridges break the horizon above the trees.
        for s in (-1,1):
            for j in range(4):
                x = s*r(86,117)
                h = r(42,71)
                needle(x,-8,z+j*48,48,h,STONE,4)
                needle(x+3,h*.655-8,z+j*48,19,h*.365,SNOW,s*4)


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

def save_banks(name, plants, data):
    # Keep alpha-tested triangles in a separate draw behind opaque geometry.
    solids, leaves = bytearray(), bytearray()
    for i in range(0,len(data),24):
        (leaves if data[i+6] == LEAVES else solids).extend(data[i:i+24])
    save_sections(plants,leaves)
    save_sections(name,solids)


# Independent seeds keep crop layout changes from reshaping the reef.
for name, plants, build in [('farms', 'orchard', farms), ('reef', 'corals', reef)]:
    rand.seed(name)
    mesh = bytearray()
    build()
    save_banks(name,plants,mesh)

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
        save_sections(name, mesh)
    else:
        ruins()
        save_banks(name,"riverbank",mesh)
