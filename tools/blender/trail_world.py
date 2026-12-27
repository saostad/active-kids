"""Build every mesh of the 3D Trail Dash world: track objects, scenery for eight zones and the four runners.

    blender -b --factory-startup --python-exit-code 1 -P tools/blender/trail_world.py -- app/src/main/assets/trail_dash/world.bin

The scenery is plain Python geometry. The runners are the hedgehogs of hedgehog_runner.py: their parts keep
their joints, and every running frame is stored as one matrix per joint.

Track space: x to the right, y up, z forward along the road, in metres. Little endian file:
    "TRW1", mesh count, then per mesh: name (u8 length + ascii), float scale, u32 vertices, u32 indices,
    vertices of 16 bytes (short x y z joint, byte normal xyz + gloss, ubyte rgb + glow), u16 indices.
    Then u8 joints, u8 frames, and per character and frame and joint a 3x4 float matrix (row major).
"""
import colorsys
import math
import os
import random
import struct
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

TAU = 2 * math.pi


def rgb(hexa):
    return tuple(int(hexa[i:i + 2], 16) / 255 for i in (0, 2, 4))


def mix(a, b, t):
    return tuple(x + (y - x) * t for x, y in zip(a, b))


def add(a, b): return tuple(x + y for x, y in zip(a, b))
def sub(a, b): return tuple(x - y for x, y in zip(a, b))
def mul(a, s): return tuple(x * s for x in a)
def dot(a, b): return sum(x * y for x, y in zip(a, b))
def cross(a, b): return (a[1]*b[2]-a[2]*b[1], a[2]*b[0]-a[0]*b[2], a[0]*b[1]-a[1]*b[0])


def unit(a):
    n = math.sqrt(dot(a, a))
    return mul(a, 1 / n) if n > 1e-9 else (0, 1, 0)


class Mesh:
    """Triangles with a colour, a gloss and a glow for each vertex."""

    def __init__(self):
        self.verts, self.index, self.seen = [], [], {}

    def vert(self, p, n, color, gloss=.2, glow=0.0, joint=0):
        key = (tuple(round(v, 4) for v in p), tuple(round(v, 2) for v in n), tuple(round(v, 3) for v in color), gloss, glow, joint)
        if key not in self.seen:
            self.seen[key] = len(self.verts)
            self.verts.append((p, n, color, gloss, glow, joint))
        return self.seen[key]

    def tri(self, a, b, c):
        if len({a, b, c}) == 3:
            self.index += (a, b, c)

    def grid(self, rows, closed=False):
        """Joins rows of vertex numbers into quads."""
        for r0, r1 in zip(rows, rows[1:]):
            n = len(r0)
            for i in range(n if closed else n - 1):
                j = (i + 1) % n
                self.tri(r0[i], r0[j], r1[j])
                self.tri(r0[i], r1[j], r1[i])

    def tube(self, path, radii, color, sides=10, gloss=.2, glow=0.0, caps=True, flat=False):
        """A round shape along a path. color may be a function of (share along the path, share around it)."""
        pick = color if callable(color) else (lambda t, a: color)
        rows, up = [], None
        spread = []
        for i, p in enumerate(path):
            along = unit(sub(path[min(i + 1, len(path) - 1)], path[max(i - 1, 0)]))
            if up is None:
                up = (0, 0, 1) if abs(along[2]) < .9 else (1, 0, 0)
            side = unit(cross(along, up))
            up = unit(cross(side, along))
            slope = (radii[min(i+1, len(path)-1)] - radii[max(i-1, 0)])
            run = math.dist(path[min(i+1, len(path)-1)], path[max(i-1, 0)]) or 1
            ring = []
            for k in range(sides):
                a = TAU * k / sides
                out = add(mul(side, math.cos(a)), mul(up, math.sin(a)))
                ring.append((add(p, mul(out, radii[i])), unit(sub(out, mul(along, slope / run)))))
            spread.append(ring)
        if flat:
            for i in range(len(path) - 1):
                for k in range(sides):
                    j = (k + 1) % sides
                    self.face([spread[i][k][0], spread[i][j][0], spread[i+1][j][0], spread[i+1][k][0]], pick((i + .5) / len(path), k / sides), gloss, glow)
        else:
            for i, ring in enumerate(spread):
                rows.append([self.vert(p, n, pick(i / (len(path) - 1), k / sides), gloss, glow) for k, (p, n) in enumerate(ring)])
            self.grid(rows, closed=True)
        if caps:
            for i in (0, -1):
                if radii[i] > .001:
                    self.face([p for p, _ in spread[i]], pick(0 if i == 0 else 1, 0), gloss, glow, away=sub(path[i], path[1 if i == 0 else -2]))

    def face(self, points, color, gloss=.2, glow=0.0, away=None):
        n = unit(cross(sub(points[1], points[0]), sub(points[2], points[0])))
        if away is not None and dot(n, away) < 0:
            n = mul(n, -1)
        ids = [self.vert(p, n, color, gloss, glow) for p in points]
        for i in range(1, len(ids) - 1):
            self.tri(ids[0], ids[i], ids[i + 1])

    def hull(self, faces, color, gloss=.2, glow=0.0, center=None):
        """Flat faces that look away from the center."""
        points = [p for f in faces for p in f]
        center = center or mul(tuple(map(sum, zip(*points))), 1 / len(points))
        for i, f in enumerate(faces):
            mid = mul(tuple(map(sum, zip(*f))), 1 / len(f))
            self.face(f, color(i) if callable(color) else color, gloss, glow, away=sub(mid, center))

    def ball(self, c, r, color, seg=(14, 9), gloss=.2, glow=0.0, rough=0.0, seed=1):
        pick = color if callable(color) else (lambda t, a: color)
        rng = random.Random(seed)
        r = r if isinstance(r, tuple) else (r, r, r)
        rows = []
        for i in range(seg[1] + 1):
            v = math.pi * i / seg[1]
            row = []
            for k in range(seg[0]):
                u = TAU * k / seg[0]
                d = (math.sin(v) * math.cos(u), math.cos(v), math.sin(v) * math.sin(u))
                wobble = 1 + (rng.random() - .5) * rough if 0 < i < seg[1] else 1
                p = tuple(ci + di * ri * wobble for ci, di, ri in zip(c, d, r))
                row.append(self.vert(p, unit(tuple(di / ri for di, ri in zip(d, r))), pick(1 - i / seg[1], k / seg[0]), gloss, glow))
            rows.append(row)
        self.grid(rows, closed=True)

    def box(self, c, size, color, turn=0.0, bevel=.04, gloss=.2, glow=0.0, taper=1.0):
        """A box with cut edges that catch the light. taper narrows its top."""
        hx, hy, hz = (s / 2 for s in size)
        b = min(bevel, hx * .9, hy * .9, hz * .9)
        cos, sin = math.cos(turn), math.sin(turn)

        def at(x, y, z):
            k = 1 + (taper - 1) * (y + hy) / (2 * hy)
            x, z = x * k, z * k
            return (c[0] + x*cos + z*sin, c[1] + y, c[2] - x*sin + z*cos)
        faces = []
        for axis in range(3):
            for s in (-1, 1):
                h = [hx, hy, hz]
                o = [i for i in range(3) if i != axis]
                quad = []
                for u, v in ((-1, -1), (1, -1), (1, 1), (-1, 1)):
                    p = [0, 0, 0]
                    p[axis] = s * h[axis]
                    p[o[0]] = u * (h[o[0]] - b)
                    p[o[1]] = v * (h[o[1]] - b)
                    quad.append(at(*p))
                faces.append(quad)
        for axis in range(3):
            o = [i for i in range(3) if i != axis]
            h = [hx, hy, hz]
            for u in (-1, 1):
                for v in (-1, 1):
                    quad = []
                    for e, which in ((-1, 0), (1, 0), (1, 1), (-1, 1)):
                        p = [0, 0, 0]
                        p[axis] = e * (h[axis] - b)
                        p[o[0]] = u * (h[o[0]] - (b if which else 0))
                        p[o[1]] = v * (h[o[1]] - (0 if which else b))
                        quad.append(at(*p))
                    faces.append(quad)
        for u in (-1, 1):
            for v in (-1, 1):
                for w in (-1, 1):
                    faces.append([at(u*hx, v*(hy-b), w*(hz-b)), at(u*(hx-b), v*hy, w*(hz-b)), at(u*(hx-b), v*(hy-b), w*hz)])
        light = mix(color, (1, 1, 1), .22)
        self.hull(faces, lambda i: color if i < 6 else light, gloss, glow, center=c)

    def leaf(self, root, direction, length, width, droop, color, tip=None, segments=6, fold=.35, gloss=.35):
        """A folded blade that bends down under its weight."""
        d = unit((direction[0], 0, direction[2]))
        side = (d[2], 0, -d[0])
        rise = direction[1]
        rows = []
        pts = []
        for i in range(segments + 1):
            t = i / segments
            p = add(root, add(mul(d, length * t * (1 - .18 * droop * t)), (0, length * (rise * t - droop * t * t), 0)))
            w = width * math.sin(math.pi * min(1, .12 + t * .88)) ** .7 if i < segments else 0
            pts.append((p, w))
        for i, (p, w) in enumerate(pts):
            a = pts[min(i + 1, segments)][0]
            b = pts[max(i - 1, 0)][0]
            n = unit(cross(side, sub(a, b)))
            if n[1] < 0:
                n = mul(n, -1)
            c = mix(color, tip or mix(color, (1, 1, .6), .35), i / segments)
            dip = (0, -w * fold, 0)
            rows.append([self.vert(add(add(p, mul(side, -w)), dip), unit(add(n, mul(side, -.5))), mul(c, .8), gloss),
                         self.vert(p, n, c, gloss),
                         self.vert(add(add(p, mul(side, w)), dip), unit(add(n, mul(side, .5))), c, gloss)])
        self.grid(rows)

    def crystal(self, base, tip, radius, color, sides=6, gloss=1.0, glow=.35, shoulder=.72):
        axis = sub(tip, base)
        self.tube([base, add(base, mul(axis, shoulder)), tip], [radius * .82, radius, .001],
                  lambda t, a: mix(mul(color, .55), mix(color, (1, 1, 1), .35), t * .8 + .2 * math.sin(a * TAU) ** 2), sides, gloss, glow, caps=False, flat=True)

    def rock(self, c, r, color, seed=1, gloss=.08, seg=(9, 6), rough=.45):
        """A faceted boulder."""
        rng = random.Random(seed)
        r = r if isinstance(r, tuple) else (r, r, r)
        rows = []
        for i in range(seg[1] + 1):
            v = math.pi * i / seg[1]
            row = []
            for k in range(seg[0]):
                u = TAU * (k + (.5 if i % 2 else 0)) / seg[0]
                w = 1 + (rng.random() - .5) * rough if 0 < i < seg[1] else 1
                row.append((c[0] + r[0]*w*math.sin(v)*math.cos(u), c[1] + r[1]*w*math.cos(v), c[2] + r[2]*w*math.sin(v)*math.sin(u)))
            rows.append(row)
        for r0, r1 in zip(rows, rows[1:]):
            for k in range(seg[0]):
                j = (k + 1) % seg[0]
                for f in ((r0[k], r0[j], r1[j]), (r0[k], r1[j], r1[k])):
                    if math.dist(f[0], f[1]) + math.dist(f[1], f[2]) + math.dist(f[0], f[2]) > .02:
                        mid = mul(tuple(map(sum, zip(*f))), 1 / 3)
                        high = (mid[1] - c[1]) / r[1] * .5 + .5
                        self.face(f, mul(color, .62 + .42 * high + rng.random() * .1), gloss, away=sub(mid, c))

    def shade(self, low=.55, height=2.0):
        """Darkens the foot, where less sky is seen."""
        out = []
        for p, n, c, gloss, glow, joint in self.verts:
            t = max(0, min(1, p[1] / height))
            out.append((p, n, c if glow > .5 else mul(c, low + (1 - low) * t * (2 - t)), gloss, glow, joint))
        self.verts = out
        return self


GOLD, WHITE = rgb("ffc21f"), rgb("f7fafc")
STONE, INK = rgb("b9b3a2"), rgb("1b2136")


# ---------------------------------------------------------------- things on the track

def ring():
    m = Mesh()
    rows = []
    for i in range(28):
        a = TAU * i / 28
        out = (math.cos(a), math.sin(a), 0)
        rows.append([m.vert(add(mul(out, .42 + .085 * math.cos(b)), (0, 0, .085 * math.sin(b))),
                            add(mul(out, math.cos(b)), (0, 0, math.sin(b))), GOLD, 1.0, .12) for b in (TAU * k / 10 for k in range(10))])
    m.grid(rows + rows[:1], closed=True)
    return m


def hurdle():
    """Low barrier: a red and white bar with steel spikes on top. Jump it."""
    m = Mesh()
    red, steel = rgb("f0252f"), rgb("c9d4e4")
    for x in (-.93, .93):
        m.box((x, .3, 0), (.2, .6, .5), rgb("2c3a5e"), bevel=.05, gloss=.5)
        m.box((x, .06, 0), (.34, .12, .9), rgb("1c2744"), bevel=.04)
        m.ball((x, .72, 0), .11, rgb("ffd23c"), gloss=.8, glow=.8, seg=(10, 6))
    for i in range(8):
        m.box((-.7 + i * .2, .4, 0), (.2, .34, .2), WHITE if i % 2 else red, bevel=.02, gloss=.7)
    for i in range(7):
        x = -.6 + i * .2
        m.tube([(x, .56, 0), (x, .64, 0), (x, .93, 0)], [.085, .08, .002], steel, 8, 1.0)
    return m


def blocker():
    """A guard robot as wide as the lane. Step around it."""
    m = Mesh()
    shell, dark, trim = rgb("e23b2e"), rgb("33394f"), rgb("ffc638")
    m.ball((0, 1.12, 0), (.86, .8, .7), lambda t, a: mix(mul(shell, .55), shell, min(1, t * 1.6)), (22, 14), .85)
    m.tube([(0, 1.02, 0), (0, 1.2, 0)], [.93, .93], trim, 26, .9, caps=True)
    # It faces the player, who comes from behind it on the road: -z.
    m.ball((0, 1.42, -.42), (.52, .3, .36), INK, (16, 9), 1.0)
    for s in (-1, 1):
        m.ball((s * .22, 1.45, -.72), (.12, .13, .07), rgb("fff36b"), (10, 7), .4, 1.0)
        m.box((s * .24, 1.66, -.66), (.34, .07, .12), dark, turn=0, bevel=.02)
        m.tube([(s * .78, 1.1, 0), (s * 1.02, 1.0, -.25), (s * 1.0, .82, -.55)], [.13, .12, .1], dark, 10, .6)
        m.ball((s * 1.0, .76, -.68), .24, trim, (12, 8), .9)
        for d in (-.12, .12):
            m.tube([(s * 1.0 + d, .74, -.84), (s * 1.0 + d * .5, .7, -1.08)], [.075, .005], WHITE, 7, .9)
        m.tube([(s * .4, .5, 0), (s * .5, .16, 0)], [.16, .13], dark, 10, .5)
        m.ball((s * .5, .14, -.1), (.27, .15, .4), mul(shell, .8), (12, 7), .6)
        m.tube([(s * .42, 1.78, 0), (s * .62, 2.2, .05)], [.13, .004], WHITE, 8, .9)
    m.tube([(0, 1.86, 0), (0, 2.12, 0)], [.05, .035], dark, 8, .5)
    m.ball((0, 2.2, 0), .11, rgb("ff5141"), (10, 7), .6, 1.0)
    m.box((0, .84, -.62), (.5, .06, .1), trim, bevel=.02, gloss=.8)
    return m.shade(.7, 1.2)


def gate():
    """Two posts and an electric beam at head height. Slide below it."""
    m = Mesh()
    steel, hot = rgb("39466c"), rgb("ff5ad0")
    for s in (-1, 1):
        m.box((s * 1.02, 1.25, 0), (.2, 2.5, .34), steel, bevel=.05, gloss=.7)
        m.box((s * 1.02, .1, 0), (.42, .2, .8), rgb("232c4a"), bevel=.05)
        for y in (.45, .75, 1.05):
            m.box((s * 1.02, y, -.18), (.12, .1, .03), rgb("57f0ff"), bevel=.01, glow=1.0)
        m.ball((s * .9, 1.65, 0), .16, hot, (10, 7), .4, 1.0)
    m.box((0, 2.3, 0), (2.2, .42, .42), steel, bevel=.08, gloss=.7)
    for i in range(5):
        x = -.72 + i * .36
        m.hull([[(x - .13, 2.2, -.22), (x + .13, 2.2, -.22), (x, 2.4, -.22)]], rgb("ffd23c"), .3, .9, center=(x, 2.3, 0))
    # Blades that hang down so low that only a slide fits.
    for i in range(6):
        x = -.75 + i * .3
        m.tube([(x, 2.12, 0), (x, 1.5, 0), (x, 1.3, 0)], [.1, .1, .004], WHITE, 6, .9, flat=True)
    m.tube([(-.92, 1.65, 0), (.92, 1.65, 0)], [.05, .05], mix(hot, WHITE, .5), 8, .2, 1.0)
    return m


def pad():
    """Boost plate: arrows that light up."""
    m = Mesh()
    m.box((0, .04, 0), (1.9, .08, 2.6), rgb("16264f"), bevel=.03, gloss=.8)
    for s in (-1, 1):
        m.box((s * .95, .08, 0), (.12, .16, 2.7), rgb("ffc21f"), bevel=.04, gloss=.9)
    for i in range(3):
        z = -.95 + i * .75
        for s in (-1, 1):
            m.face([(0, .095, z + .55), (0, .095, z + .2), (s * .7, .095, z - .2), (s * .7, .095, z + .15)],
                   rgb("4bf4ff"), .2, 1.0, away=(0, 1, 0))
    return m


def item_box():
    m = Mesh()
    m.box((0, .82, 0), (1.05, 1.0, .9), rgb("3254c8"), bevel=.1, gloss=.8)
    m.box((0, .82, -.44), (.82, .76, .1), rgb("0b1330"), bevel=.04, gloss=1.0)
    m.box((0, .18, 0), (.78, .3, .7), rgb("8b97b8"), bevel=.06, gloss=.6)
    m.box((0, 1.36, 0), (.7, .14, .6), rgb("ffc21f"), bevel=.05, gloss=.9)
    # A bolt on the screen.
    bolt = [(.12, 1.12), (-.2, .8), (-.02, .8), (-.12, .52), (.2, .88), (.02, .88)]
    pts = [(x, y, -.505) for x, y in bolt]
    m.face([pts[0], pts[1], pts[2], pts[5]], rgb("ffe95a"), .2, 1.0, away=(0, 0, -1))
    m.face([pts[5], pts[2], pts[3], pts[4]], rgb("ffe95a"), .2, 1.0, away=(0, 0, -1))
    return m


def heart():
    m = Mesh()
    red = rgb("ff2f62")
    rows = []
    for i in range(33):
        a = TAU * i / 32
        x, y = 16 * math.sin(a) ** 3 / 30, (13 * math.cos(a) - 5 * math.cos(2*a) - 2 * math.cos(3*a) - math.cos(4*a)) / 30
        row = []
        for k in range(9):
            b = math.pi * k / 8
            s = math.sin(b) ** .6
            row.append(m.vert((x * s, 1.0 + y * s, .22 * math.cos(b)), unit((x * s * 1.6, y * s * 1.6, math.cos(b) * .55)), red, .95, .25))
        rows.append(row)
    m.grid(rows)
    return m


def arch(color, light):
    """Checkpoint arch over the whole road."""
    m = Mesh()
    path = [(4.9 * math.cos(math.pi * i / 20), 5.6 * math.sin(math.pi * i / 20) ** .8, 0) for i in range(21)]
    m.tube(path, [.34] * 21, lambda t, a: color, 12, .7)
    m.tube([mul(p, .925) for p in path], [.09] * 21, light, 8, .3, 1.0)
    for i in range(1, 20, 2):
        p = mul(path[i], 1.0)
        m.ball((p[0], p[1], -.33), .13, light, (8, 6), .2, 1.0)
    for s in (-1, 1):
        m.box((s * 4.9, .3, 0), (1.1, .8, 1.1), mul(color, .7), bevel=.1, gloss=.5)
    return m


# ---------------------------------------------------------------- scenery

def palm(seed, height):
    rng = random.Random(seed)
    m = Mesh()
    bend = rng.uniform(-1.3, 1.3)
    n = 15
    path = [(bend * (i / n) ** 2, height * i / n, .4 * bend * (i / n) ** 2) for i in range(n + 1)]
    bark, pale = rgb("8a5a2c"), rgb("d29b58")
    m.tube(path, [.34 - .16 * i / n + (.045 if i % 2 else 0) for i in range(n + 1)], lambda t, a: pale if int(t * n) % 2 else bark, 9, .1)
    top = path[-1]
    for i in range(11):
        a = TAU * i / 11 + rng.uniform(-.15, .15)
        m.leaf(top, (math.cos(a), rng.uniform(.25, .55), math.sin(a)), rng.uniform(3.1, 3.9), .48, rng.uniform(.75, 1.05), rgb("1f9a3c"), rgb("a6e04a"), 7)
    for i in range(6):
        a = TAU * i / 6
        m.leaf(top, (math.cos(a), .95, math.sin(a)), 2.3, .36, .8, rgb("46bf3f"), rgb("d2f06a"), 5)
    for i in range(4):
        a = TAU * i / 4 + .4
        m.ball(add(top, (.28 * math.cos(a), -.22, .28 * math.sin(a))), .21, rgb("74421c"), (8, 6), .4)
    return m


def sunflower():
    m = Mesh()
    m.tube([(0, 0, 0), (.08, 1.1, 0), (0, 2.1, -.1)], [.09, .075, .06], rgb("2f9b38"), 7)
    for s in (-1, 1):
        m.leaf((.04, .75, 0), (s, .4, .15), .95, .26, .5, rgb("3bb03c"))
    c = (0, 2.2, -.2)
    for i in range(14):
        a = TAU * i / 14
        d = (math.cos(a), math.sin(a), 0)
        s = (-d[1], d[0], 0)
        tip, wide = add(c, mul(d, .86)), add(c, mul(d, .5))
        m.face([add(c, mul(d, .2)), add(wide, mul(s, .15)), tip, add(wide, mul(s, -.15))], rgb("ffd21c") if i % 2 else rgb("ffae12"), .3, .1, away=(0, 0, -1))
    m.ball(c, (.36, .36, .14), rgb("6b3512"), (14, 8), .2)
    return m


def totem():
    m = Mesh()
    cols = [rgb("c9622a"), rgb("e9b03a"), rgb("2f8f8a"), rgb("d8472f")]
    y = 0
    for i, c in enumerate(cols):
        m.box((0, y + .65, 0), (1.35 - i * .08, 1.25, 1.2 - i * .06), c, bevel=.12, gloss=.3)
        for s in (-1, 1):
            m.box((s * .3, y + .82, -.6 + i * .03), (.32, .26, .12), WHITE, bevel=.04)
            m.box((s * .28, y + .8, -.67 + i * .03), (.13, .17, .06), INK, bevel=.02)
        m.box((0, y + .35, -.6 + i * .03), (.7, .16, .12), INK, bevel=.03)
        y += 1.27
    for s in (-1, 1):
        m.leaf((s * .3, y - .4, 0), (s, .55, 0), 2.2, .55, .3, rgb("e9b03a"), rgb("d8472f"), 5)
    m.leaf((0, y, .2), (0, 1.6, .3), 1.2, .45, .1, rgb("2f8f8a"), rgb("e9b03a"), 4)
    return m.shade()


def cliff(top, side, dark, seed, size=(9, 11, 9), checker=True):
    """A block of land with a grassy top and square-patterned earth, like a classic platform level."""
    rng = random.Random(seed)
    m = Mesh()
    n = 18
    levels = 9
    shape = [1 + rng.uniform(-.12, .12) for _ in range(n)]

    def at(i, y, k=1.0):
        a = TAU * (i % n) / n
        sq = 1 / max(abs(math.cos(a)), abs(math.sin(a))) ** .55
        return (size[0]/2 * math.cos(a) * sq * shape[i % n] * k, y, size[2]/2 * math.sin(a) * sq * shape[i % n] * k)
    for lv in range(levels):
        y0, y1 = size[1] * lv / levels, size[1] * (lv + 1) / levels
        k0, k1 = 1.12 - .12 * lv / levels, 1.12 - .12 * (lv + 1) / levels
        for i in range(n):
            f = [at(i, y0, k0), at(i+1, y0, k0), at(i+1, y1, k1), at(i, y1, k1)]
            c = (side if (i + lv) % 2 else dark) if checker else mix(side, dark, rng.random())
            m.face(f, mul(c, .6 + .4 * (lv + 1) / levels), .12, away=(f[0][0], 0, f[0][2]))
    y = size[1]
    for i in range(n):
        a, b = at(i, y, 1.05), at(i+1, y, 1.05)
        m.face([(0, y + .75, 0), (a[0]*.8, y+.55, a[2]*.8), (b[0]*.8, y+.55, b[2]*.8)], mix(top, WHITE, .12), .15, away=(0, 1, 0))
        m.face([(a[0]*.8, y+.55, a[2]*.8), a, b, (b[0]*.8, y+.55, b[2]*.8)], top, .15, away=(a[0], 6, a[2]))
        drop = .9 if i % 2 else .45
        low = at(i, y - drop, 1.07), at(i+1, y - (.45 if i % 2 else .9), 1.07)
        m.face([a, b, low[1], low[0]], mul(top, .8), .15, away=(a[0], 0, a[2]))
    return m


def column(height=8.0, broken=False, color=rgb("efe9da")):
    m = Mesh()
    m.box((0, .25, 0), (2.0, .5, 2.0), color, bevel=.08)
    m.box((0, .62, 0), (1.65, .3, 1.65), color, bevel=.1)
    n = 24
    ring = lambda y, r: [m.vert((r*math.cos(TAU*k/n)*(1 if k % 2 else .92), y, r*math.sin(TAU*k/n)*(1 if k % 2 else .92)),
                                (math.cos(TAU*k/n), 0, math.sin(TAU*k/n)), mul(color, 1 if k % 2 else .72), .25) for k in range(n)]
    m.grid([ring(.75, .72), ring(height * .5, .68), ring(height, .6)], closed=True)
    if broken:
        m.rock((0, height, 0), (.72, .4, .72), color, 5)
        m.rock((1.6, .4, .8), (.7, .5, .8), color, 6)
    else:
        for i in range(3):
            m.box((0, height + .12 + i * .2, 0), (1.4 + i * .28, .2, 1.4 + i * .28), mix(color, GOLD, .75 if i == 1 else 0), bevel=.05, gloss=.8 if i == 1 else .2)
    for i in range(5):
        a = i * 2.2
        m.leaf((.7 * math.cos(a), height * (.95 - .08 * i), .7 * math.sin(a)), (math.cos(a), .2, math.sin(a)), 1.5, .25, 1.5, rgb("3da84c"), rgb("9fe070"), 5)
    return m.shade(.7, 3)


def temple():
    """Round pavilion on a floating rock."""
    m = Mesh()
    marble = rgb("f3eee2")
    m.rock((0, -3.6, 0), (6.2, 4.6, 6.2), rgb("8d7f78"), 4, seg=(12, 7))
    m.tube([(0, .1, 0), (0, .5, 0)], [6.6, 6.2], rgb("68c257"), 22, .1)
    for i, r in enumerate((4.6, 4.1)):
        m.tube([(0, .5 + i * .3, 0), (0, .8 + i * .3, 0)], [r, r], marble, 26, .3)
    for i in range(8):
        a = TAU * i / 8
        p = (3.4 * math.cos(a), 1.1, 3.4 * math.sin(a))
        m.tube([p, add(p, (0, 4.2, 0))], [.36, .3], marble, 10, .3)
    m.tube([(0, 5.3, 0), (0, 5.9, 0)], [4.2, 4.3], marble, 26, .3)
    m.tube([(0, 5.9 + 2.7 * math.sin(k * math.pi / 14), 0) for k in range(8)], [4.0 * math.cos(k * math.pi / 14.2) + .02 for k in range(8)], rgb("2fa3c9"), 26, .8)
    m.ball((0, 8.9, 0), .45, GOLD, (12, 8), 1.0, .3)
    return m


def jungle_tree(seed, height):
    rng = random.Random(seed)
    m = Mesh()
    bark = rgb("4a3a3c")
    m.tube([(0, -.2, 0), (.1, 1.2, 0), (.3, height * .55, .1), (0, height, 0)], [1.1, .62, .48, .3], lambda t, a: mul(bark, .8 + .4 * math.sin(a * TAU * 3) ** 2), 11)
    for i in range(5):
        a = TAU * i / 5 + .3
        m.tube([(0, .9, 0), (1.0 * math.cos(a), .35, 1.0 * math.sin(a)), (2.0 * math.cos(a), -.2, 2.0 * math.sin(a))], [.35, .24, .06], bark, 7)
    for i in range(9):
        a = TAU * i / 9 * 2.4
        r = rng.uniform(.8, 2.5)
        g = mix(rgb("0f6a58"), rgb("38c98a"), rng.random())
        m.ball((r * math.cos(a), height + rng.uniform(-1.4, 1.5), r * math.sin(a)), (rng.uniform(1.5, 2.3), rng.uniform(.9, 1.4), rng.uniform(1.5, 2.3)),
               lambda t, _, g=g: mul(g, .45 + .75 * t), (11, 7), .15, rough=.22, seed=i)
    for i in range(7):
        a = i * 1.7
        x, z = 1.9 * math.cos(a), 1.9 * math.sin(a)
        m.tube([(x, height - .6, z), (x * 1.05, height - 2.3 - i % 3, z)], [.05, .03], rgb("2f8b57"), 5)
        m.ball((x * 1.05, height - 2.4 - i % 3, z), .16, rgb("8dffd2"), (7, 5), .2, 1.0)
    return m


def mushroom(color, height):
    m = Mesh()
    m.tube([(0, 0, 0), (.12, height * .5, 0), (0, height, 0)], [.42, .27, .33], rgb("eadfd2"), 11, .2, .12)
    cap = [(1.62 * math.cos(k * math.pi / 16), height + 1.0 * math.sin(k * math.pi / 16)) for k in range(9)]
    m.tube([(0, y + .001 * i, 0) for i, (r, y) in enumerate(cap)], [r + .01 for r, y in cap], lambda t, a: mix(mul(color, .75), mix(color, WHITE, .3), t), 18, .7, .35, caps=False)
    m.tube([(0, height - .12, 0), (0, height, 0)], [.35, 1.63], mix(color, WHITE, .65), 18, .1, .8, caps=False)
    for i in range(7):
        a = i * 2.4
        r = .5 + .13 * i
        y = height + 1.0 * math.sqrt(max(0, 1 - (r / 1.62) ** 2))
        m.ball((r * math.cos(a), y, r * math.sin(a)), (.22, .1, .22), WHITE, (8, 5), .2, .9)
    return m


def idol():
    """Mossy stone head with lit eyes."""
    m = Mesh()
    s = rgb("6f7f86")
    m.box((0, .5, 0), (3.6, 1.0, 3.0), mul(s, .8), bevel=.2)
    m.box((0, 2.9, 0), (2.9, 3.9, 2.4), s, bevel=.35, taper=.86)
    m.box((0, 3.75, -1.2), (2.7, .5, .5), mul(s, .85), bevel=.12)
    m.box((0, 2.9, -1.35), (.62, 1.5, .55), mul(s, 1.08), bevel=.15, taper=.7)
    m.box((0, 1.75, -1.2), (1.6, .36, .35), mul(s, .6), bevel=.1)
    for k in (-1, 1):
        m.box((k * .74, 3.3, -1.15), (.6, .32, .2), rgb("69ffd6"), bevel=.06, glow=1.0)
        m.box((k * 1.62, 2.9, 0), (.4, 1.6, .8), mul(s, .9), bevel=.12)
    m.rock((0, 4.95, 0), (1.7, .55, 1.5), rgb("2f8f5c"), 3)
    m.rock((-1.0, 1.0, -.9), (.8, .5, .7), rgb("2a7f55"), 7)
    return m.shade(.6, 3)


def pine(height, snow=True):
    m = Mesh()
    m.tube([(0, 0, 0), (0, height * .35, 0)], [.32, .26], rgb("5a3d30"), 8)
    levels = 5
    for i in range(levels):
        t = i / levels
        y, r = height * (.2 + .68 * t), 2.2 * (1 - t) + .45
        n = 11
        tip = (0, y + height * .3, 0)
        edge = [(r * math.cos(TAU*k/n) * (1 if k % 2 else .8), y - (.25 if k % 2 else 0), r * math.sin(TAU*k/n) * (1 if k % 2 else .8)) for k in range(n)]
        for k in range(n):
            a, b = edge[k], edge[(k+1) % n]
            mid = lambda p, q=.52: tuple(x + (z - x) * q for x, z in zip(p, tip))
            m.face([a, b, mid(b), mid(a)], rgb("1f7a72") if k % 2 else rgb("2a8f82"), .15, away=(a[0], .5, a[2]))
            m.face([mid(a), mid(b), tip], WHITE if snow else rgb("3aa592"), .5, away=(a[0], .5, a[2]))
    return m


def ice(seed, color=rgb("8fdcff"), glow=.18, count=7, height=7.0):
    rng = random.Random(seed)
    m = Mesh()
    for i in range(count):
        a = TAU * i / count + rng.uniform(-.3, .3)
        r = 0 if i == 0 else rng.uniform(.8, 1.7)
        h = height * (1 if i == 0 else rng.uniform(.35, .7))
        base = (r * math.cos(a), -.3, r * math.sin(a))
        m.crystal(base, (base[0] * 1.9, h, base[2] * 1.9), .8 if i == 0 else rng.uniform(.35, .6), color, glow=glow)
    return m


def mesa(seed, bands, width=13.0, height=17.0):
    rng = random.Random(seed)
    m = Mesh()
    n = 16
    shape = [1 + rng.uniform(-.16, .16) for _ in range(n)]
    heights = [0, .16, .22, .45, .5, .78, .82, 1.0]
    radii = [1.25, 1.0, .92, .84, .88, .76, .82, .78]

    def at(i, lv):
        a = TAU * i / n
        r = width / 2 * radii[lv] * shape[i % n]
        return (r * math.cos(a), height * heights[lv], r * .8 * math.sin(a))
    for lv in range(len(heights) - 1):
        for i in range(n):
            f = [at(i, lv), at(i+1, lv), at(i+1, lv+1), at(i, lv+1)]
            m.face(f, mul(bands[lv % len(bands)], .85 + rng.random() * .2), .08, away=(f[0][0], .3, f[0][2]))
    m.face([at(i, len(heights) - 1) for i in range(n)], mix(bands[0], WHITE, .25), .1, away=(0, 1, 0))
    return m


def cactus():
    m = Mesh()
    g = lambda t, a: mix(rgb("1f7d46"), rgb("6cc45c"), .5 + .5 * math.sin(a * TAU * 8))
    def limb(path, r):
        m.tube(path, [r] * (len(path) - 1) + [r * .55], g, 16, .2)
        m.ball(path[-1], r * .62, rgb("5fba55"), (10, 6))
    limb([(0, 0, 0), (0, 2, 0), (0, 4.4, 0)], .48)
    limb([(.3, 1.5, 0), (1.15, 1.6, 0), (1.35, 2.0, 0), (1.35, 3.3, 0)], .3)
    limb([(-.3, 2.2, 0), (-1.05, 2.3, 0), (-1.25, 2.7, 0), (-1.25, 3.6, 0)], .27)
    m.ball((0, 4.8, 0), (.34, .22, .34), rgb("ff5f8d"), (9, 6), .3, .2)
    return m


def rock_arch(c1, c2):
    m = Mesh()
    rng = random.Random(8)
    for i in range(15):
        a = math.pi * i / 14
        r = 1.5 + .5 * abs(math.cos(a))
        m.rock((9.5 * math.cos(a), 9.8 * math.sin(a) - .5, rng.uniform(-.4, .4)), (r * 1.15, r, r * 1.3), mix(c1, c2, i % 3 / 2), i, seg=(8, 5))
    return m


def lantern_post():
    m = Mesh()
    wood, red = rgb("5b2f28"), rgb("ff4a2e")
    m.box((0, .2, 0), (.9, .4, .9), rgb("6d7384"), bevel=.08)
    m.tube([(0, .3, 0), (0, 5.2, 0)], [.16, .12], wood, 9)
    m.tube([(-.2, 4.9, 0), (.9, 5.15, 0), (1.75, 5.5, 0)], [.1, .1, .05], wood, 8)
    c = (1.45, 4.1, 0)
    m.tube([(1.45, 5.35, 0), (1.45, 4.9, 0)], [.02, .02], INK, 4)
    m.ball(c, (.66, .74, .66), lambda t, a: mix(red, rgb("ffd98a"), 1 - abs(t - .5) * 2), (16, 10), .2, .95)
    for y in (-.72, .72):
        m.tube([(c[0], c[1] + y - .07, 0), (c[0], c[1] + y + .07, 0)], [.34, .34], GOLD, 12, .9)
    m.tube([(1.45, 3.35, 0), (1.45, 2.8, 0)], [.05, .12], GOLD, 7, .5, .4)
    return m


def pagoda():
    m = Mesh()
    wall, beam, roof = rgb("f1d9b0"), rgb("9b2f28"), rgb("245069")
    y = 0
    m.box((0, .3, 0), (8.4, .6, 7.4), rgb("7b8092"), bevel=.1)
    y = .6
    for i, w in enumerate((6.6, 5.0, 3.5)):
        h = 2.6 - i * .25
        m.box((0, y + h/2, 0), (w, h, w * .88), wall, bevel=.05)
        for k in range(5):
            x = -w/2 + w * k / 4
            m.box((x, y + h/2, -w * .44), (.22, h, .16), beam, bevel=.03)
            if k < 4:
                m.box((x + w/8, y + h * .5, -w * .44 - .02), (w/4 - .5, h * .5, .08), rgb("ffcf74"), bevel=.02, glow=1.0)
        y += h
        r0, r1 = w * .5 + 1.35, w * .36
        for q in range(4):
            a = math.pi / 2 * q
            rot = lambda x, yy, z: (x * math.cos(a) - z * math.sin(a), yy, (x * math.sin(a) + z * math.cos(a)))
            f = [rot(-r0, y + .28, -r0), rot(0, y - .12, -r0 * .97), rot(r0, y + .28, -r0), rot(r1, y + 1.05, -r1), rot(-r1, y + 1.05, -r1)]
            m.face([f[0], f[1], f[4]], roof, .4, away=(0, 1, 0))
            m.face([f[1], f[3], f[4]], mul(roof, 1.15), .4, away=(0, 1, 0))
            m.face([f[1], f[2], f[3]], roof, .4, away=(0, 1, 0))
            m.face([f[0], f[1], rot(0, y - .3, -r0 * .97), rot(-r0, y + .1, -r0)], GOLD, .8, away=rot(0, 0, -1))
            m.face([f[1], f[2], rot(r0, y + .1, -r0), rot(0, y - .3, -r0 * .97)], GOLD, .8, away=rot(0, 0, -1))
        y += .85
    m.tube([(0, y, 0), (0, y + 1.5, 0)], [.2, .03], GOLD, 8, 1.0)
    return m


def boat():
    m = Mesh()
    rows = []
    for i in range(11):
        t = i / 10 * 2 - 1
        w = 1.35 * (1 - abs(t) ** 2.6)
        rise = .9 * abs(t) ** 3
        rows.append([(x * w, y + rise, t * 4) for x, y in ((-1, 1.1), (-.8, .35), (0, -.1), (.8, .35), (1, 1.1))])
    for r0, r1 in zip(rows, rows[1:]):
        for k in range(4):
            m.face([r0[k], r0[k+1], r1[k+1], r1[k]], rgb("a4452c") if k in (0, 3) else rgb("5e2a22"), .3, away=(r0[k][0] + r0[k+1][0], -.6, 0))
    m.face([(-1.2, .85, -2.5), (1.2, .85, -2.5), (1.2, .85, 2.5), (-1.2, .85, 2.5)], rgb("c98d52"), away=(0, 1, 0))
    m.tube([(0, .8, 0), (0, 6.2, 0)], [.13, .08], rgb("5b2f28"), 8)
    for i in range(5):
        y0, y1 = 1.9 + i * .82, 2.7 + i * .82
        w0, w1 = 2.0 - i * .22, 2.0 - (i + 1) * .22
        m.face([(-w0, y0, -.15), (w0, y0, -.15), (w1, y1, .1), (-w1, y1, .1)], rgb("ffe9c4") if i % 2 else rgb("ffb35c"), .1, .15, away=(0, 0, -1))
    m.ball((0, 1.5, -2.9), .38, rgb("ffb74a"), (10, 7), .2, 1.0)
    return m


def crystals(seed, color):
    m = ice(seed, color, .6, 8, 6.0)
    m.rock((0, .1, 0), (2.3, .9, 2.3), rgb("4a3566"), seed)
    return m


def stalagmite(seed, height, hang=False):
    rng = random.Random(seed)
    m = Mesh()
    n = 7
    stone = rgb("6a4c8f")
    s = -1 if hang else 1
    path = [(rng.uniform(-.25, .25), s * height * i / n, rng.uniform(-.25, .25)) for i in range(n + 1)]
    m.tube(path, [1.9 * (1 - i / n) ** 1.25 + .03 + rng.uniform(0, .12) for i in range(n + 1)], lambda t, a: mix(mul(stone, .6), rgb("c79bff"), t * .8), 9, .5, flat=True)
    for i in range(3):
        a = i * 2.1
        m.crystal((1.2 * math.cos(a), 0, 1.2 * math.sin(a)), (2.2 * math.cos(a), s * 1.9, 2.2 * math.sin(a)), .28, rgb("59f2ff"), glow=.8)
    return m


def tower(seed, height, lit, body=rgb("202850")):
    """Orbital skyscraper with window bands."""
    rng = random.Random(seed)
    m = Mesh()
    y, w = 0, 5.2
    while y < height:
        h = rng.uniform(3.5, 6.0)
        m.box((0, y + h/2, 0), (w, h, w), body, bevel=.25, gloss=.9)
        for face in range(4):
            a = math.pi / 2 * face
            for b in range(int(h / .95)):
                yy = y + .55 + b * .95
                for k in range(4):
                    if rng.random() < .3:
                        continue
                    x = -w * .36 + k * w * .24
                    z = -w / 2 - .015
                    q = [(x, yy, z), (x + w * .17, yy, z), (x + w * .17, yy + .42, z), (x, yy + .42, z)]
                    q = [(p[0]*math.cos(a) - p[2]*math.sin(a), p[1], p[0]*math.sin(a) + p[2]*math.cos(a)) for p in q]
                    m.face(q, lit if rng.random() < .75 else rgb("7be9ff"), .2, 1.0, away=(math.sin(a), 0, -math.cos(a)))
        y += h
        m.box((0, y, 0), (w + .5, .22, w + .5), lit, bevel=.05, glow=1.0)
        w *= .8
    m.tube([(0, y, 0), (0, y + 3.2, 0)], [.18, .03], WHITE, 7, .8)
    m.ball((0, y + 3.3, 0), .22, rgb("ff5fa8"), (8, 6), .2, 1.0)
    return m


def halo(color):
    """Floating light ring with fins."""
    m = Mesh()
    n = 36
    path = [(4.2 * math.cos(TAU * i / n), 5.2 + 4.2 * math.sin(TAU * i / n), 0) for i in range(n + 1)]
    m.tube(path, [.34] * (n + 1), rgb("2a3364"), 9, .9, caps=False)
    m.tube([(p[0] * .92, 5.2 + (p[1] - 5.2) * .92, 0) for p in path], [.1] * (n + 1), color, 7, .2, 1.0, caps=False)
    for i in range(6):
        a = TAU * i / 6
        c = (4.75 * math.cos(a), 5.2 + 4.75 * math.sin(a), 0)
        m.ball(c, .5, color, (9, 6), .4, .9)
    return m


def tuft(a, b):
    m = Mesh()
    for i in range(9):
        t = TAU * i / 9 * 2.7
        m.leaf((.12 * math.cos(t), 0, .12 * math.sin(t)), (math.cos(t), 1.5 + i % 3 * .3, math.sin(t)), .55 + i % 3 * .15, .1, .9, a, b, 3)
    return m


def cloud():
    m = Mesh()
    for i, (x, y, z, r) in enumerate(((0, 0, 0, 2.4), (2.4, -.3, .3, 1.8), (-2.5, -.35, -.2, 1.9), (1.2, .9, -.2, 1.7), (-1.1, .8, .3, 1.8), (4.0, -.7, 0, 1.1), (-4.1, -.75, 0, 1.2))):
        m.ball((x, y, z), (r, r * .72, r), lambda t, _: mix(rgb("c5d9f2"), WHITE, min(1, t * 1.5)), (14, 9), .05, .25)
    return m


def scenery():
    red, sand, plum = rgb("c4482a"), rgb("f0a45c"), rgb("7f2f3c")
    grass, earth, soil = rgb("4fc43c"), rgb("d9853b"), rgb("94501f")
    return {
        "ring": ring(), "hurdle": hurdle(), "blocker": blocker(), "gate": gate(), "pad": pad(), "box": item_box(), "heart": heart(),
        "arch": arch(rgb("e9eef8"), GOLD),
        "z1a": palm(3, 7.5), "z1b": palm(8, 5.6), "z1c": sunflower(), "z1d": totem(), "z1e": cliff(grass, earth, soil, 2), "z1f": tuft(rgb("2fae3a"), rgb("c5f05e")),
        "z2a": column(), "z2b": column(3.6, True), "z2c": temple(), "z2d": cloud(), "z2e": cliff(rgb("7ad069"), rgb("d8cdbb"), rgb("a39788"), 5, (8, 6, 8)), "z2f": tuft(rgb("58b85a"), rgb("ffd4ee")),
        "z3a": jungle_tree(2, 8.5), "z3b": mushroom(rgb("a94bff"), 2.6), "z3c": idol(), "z3d": jungle_tree(6, 6.4), "z3e": mushroom(rgb("22c8d8"), 1.5), "z3f": tuft(rgb("1b8a6b"), rgb("7dffc9")),
        "z4a": pine(7.5), "z4b": ice(3), "z4c": cliff(rgb("f4faff"), rgb("7cb7e0"), rgb("5b94c6"), 7, (9, 12, 9), False), "z4d": pine(5.2), "z4e": ice(9, count=5, height=3.6), "z4f": tuft(rgb("a7dcf5"), WHITE),
        "z5a": mesa(2, [red, sand, plum]), "z5b": cactus(), "z5c": rock_arch(red, sand), "z5d": mesa(6, [sand, red], 7, 11), "z5e": cactus(), "z5f": tuft(rgb("a8823a"), rgb("ffd77a")),
        "z6a": lantern_post(), "z6b": pagoda(), "z6c": boat(), "z6d": lantern_post(), "z6e": pine(5.8, False), "z6f": tuft(rgb("2b6b5e"), rgb("ff9fb0")),
        "z7a": crystals(3, rgb("c05bff")), "z7b": stalagmite(4, 8), "z7c": crystals(9, rgb("38d9ff")), "z7d": stalagmite(6, 10, True), "z7e": mushroom(rgb("ff5fd0"), 1.9), "z7f": ice(12, rgb("ff8af0"), .7, 4, .9),
        "z8a": tower(2, 17, rgb("ff62bd")), "z8b": halo(rgb("59e6ff")), "z8c": tower(5, 11, rgb("ffd35c")), "z8d": halo(rgb("ff62bd")), "z8e": tower(11, 24, rgb("8f7dff"), rgb("191d42")), "z8f": ice(14, rgb("7f8dff"), .6, 3, .9),
    }


# ---------------------------------------------------------------- runners

JOINTS = ["hips", "chest", "head", "spines"] + [f"{p}.{s}" for s in "LR" for p in ("thigh", "knee", "ankle", "shoulder", "elbow")]
RUN, BOOST = 24, 16


def runners():
    import bpy
    from mathutils import Matrix, Vector
    import kit
    import hedgehog_runner as hog
    # Blender's (x, y, z) to the track's (right, up, forward). The model looks along -y.
    turn = Matrix(((-1, 0, 0, 0), (0, 0, 1, 0), (0, -1, 0, 0), (0, 0, 0, 1)))
    back = turn.inverted()
    plain = kit.blob

    def lean_blob(name, center, size, mat, parent, outline=.02, segments=(24, 16)):
        big = max(size)
        return plain(name, center, size, mat, parent, outline, (22, 14) if big > .25 else (14, 9) if big > .1 else (10, 6))
    hog.blob = lean_blob

    def srgb(c):
        return tuple(12.92 * v if v <= .0031308 else 1.055 * v ** (1 / 2.4) - .055 for v in c)

    meshes, poses = {}, []
    for name in ("dash", "volt", "nova", "blaze"):
        kit.reset_scene(8, 8, 1)
        joints = hog.model(name)
        bpy.context.view_layer.update()
        graph = bpy.context.evaluated_depsgraph_get()
        rest = {k: j.matrix_world.copy() for k, j in joints.items()}
        numbers = {joints[k]: i for i, k in enumerate(JOINTS)}
        m = Mesh()
        for obj in list(bpy.context.scene.objects):
            if obj.type != "MESH":
                continue
            ev = obj.evaluated_get(graph)
            mesh = ev.to_mesh()
            mesh.calc_loop_triangles()
            world = obj.matrix_world
            normal = world.to_3x3().inverted().transposed()
            bsdf = obj.data.materials[0].node_tree.nodes["Principled BSDF"].inputs
            color = srgb(tuple(bsdf["Base Color"].default_value)[:3])
            gloss = max(0.0, 1.15 - bsdf["Roughness"].default_value * 1.5)
            joint = numbers[obj.parent]
            for t in mesh.loop_triangles:
                ids = []
                for vi, li in zip(t.vertices, t.loops):
                    p = turn @ (world @ mesh.vertices[vi].co)
                    n = turn.to_3x3() @ (normal @ Vector(mesh.corner_normals[li].vector))
                    ids.append(m.vert(tuple(p), unit(tuple(n)), color, round(gloss, 2), 0.0, joint))
                m.tri(*ids)
            ev.to_mesh_clear()
        meshes[name] = m

        def bake():
            bpy.context.view_layer.update()
            return [turn @ joints[k].matrix_world @ rest[k].inverted() @ back for k in JOINTS]
        for i in range(RUN):
            hog.stride(joints, i / RUN, False)
            poses.append(bake())
        for i in range(BOOST):
            hog.stride(joints, i / BOOST, True)
            poses.append(bake())
        for slide in (True, False):
            hog.crouch(joints, slide)
            poses.append(bake())

        fur, _, shoe, _ = hog.LOOKS[name]
        fur, shoe = srgb(fur), srgb(shoe)
        ball = Mesh()
        ball.ball((0, 0, 0), .62, lambda t, a: mix(fur, WHITE, .5) if int(a * 6 + t * 2.4) % 3 == 0 else fur, (26, 16), .7)
        for i in range(9):
            a = TAU * i / 9
            for x in (-.26, 0, .26):
                r = math.sqrt(.62 ** 2 - x * x)
                c, s = math.cos(a + x), math.sin(a + x)
                ball.tube([(x, r * .82 * c, r * .82 * s), (x, (r + .1) * math.cos(a + x + .2), (r + .1) * math.sin(a + x + .2)),
                           (x, (r + .17) * math.cos(a + x + .5), (r + .17) * math.sin(a + x + .5))], [.16, .1, .003], fur, 7, .5)
        ball.tube([(-.63, 0, 0), (.63, 0, 0)], [.2, .2], shoe, 14, .7)
        meshes[name + "_ball"] = ball
    return meshes, poses


def write(path, meshes, poses):
    with open(path, "wb") as f:
        f.write(b"TRW1" + struct.pack("<I", len(meshes)))
        total = 0
        for name, m in meshes.items():
            scale = max(max(abs(v) for v in p[0]) for p in m.verts)
            assert len(m.verts) < 65536, name
            f.write(struct.pack("<B", len(name)) + name.encode() + struct.pack("<fII", scale, len(m.verts), len(m.index)))
            byte = lambda v: max(-127, min(127, round(v * 127)))
            for p, n, c, gloss, glow, joint in m.verts:
                f.write(struct.pack("<4h4b4B", *(round(v / scale * 32767) for v in p), joint, *(byte(v) for v in n), byte(gloss),
                                    *(max(0, min(255, round(v * 255))) for v in c), round(min(1, glow) * 255)))
            f.write(struct.pack(f"<{len(m.index)}H", *m.index))
            total += len(m.index) // 3
            print(f"{name:12} {len(m.verts):6} vertices {len(m.index) // 3:6} triangles, {scale:.1f} m")
        f.write(struct.pack("<BB", len(JOINTS), len(poses) // 4))
        for pose in poses:
            for matrix in pose:
                f.write(struct.pack("<12f", *(matrix[r][c] for r in range(3) for c in range(4))))
    print(f"{path}: {os.path.getsize(path) / 1e6:.2f} MB, {total} triangles")


if __name__ == "__main__":
    out = os.path.abspath(sys.argv[sys.argv.index("--") + 1])
    bodies, poses = runners()
    write(out, {**scenery(), **bodies}, poses)
