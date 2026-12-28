"""Animals, plants and other things of the Trail Dash road, one set for each of the eight levels.

trail_world.py puts them in its file. What to do with an obstacle shows in its shape, the same in every level:
low things ("jump1".."jump8") are jumped, tall ones ("block1".."block8") are dodged, flying ones ("duck1".."duck8") are
ducked. A moving part carries a number: thousands say how it moves (see thing.vert), the rest how far.
"""
import math
import random

TAU = 2 * math.pi
WING, LEG_A, LEG_B, SWAY, ARM = 1, 2, 3, 4, 5


def build(Mesh, rgb, mix, add, sub, mul, unit, GOLD, WHITE, INK):
    def move(how, far):
        """far is 0..1 for a point."""
        return lambda p: how * 1000 + round(999 * max(0.0, min(1.0, far(p))))

    def part(m, how, far):
        m.joint = move(how, far) if how else None

    def eyes(m, c, apart, r, look=-1, white=True):
        for s in (-1, 1):
            p = (c[0] + s * apart, c[1], c[2])
            if white:
                m.ball(p, r, WHITE, (10, 7), .8)
            m.ball((p[0], p[1], p[2] + look * r * (.72 if white else 0)), r * (.62 if white else 1), INK, (8, 6), 1.0)
            m.ball((p[0] + r * .22, p[1] + r * .28, p[2] + look * r * (1.25 if white else .85)), r * .2, WHITE, (5, 4), .5, 1.0)

    def shaded(low, high):
        return lambda t, _: mix(low, high, min(1, t * 1.25))

    def feather(m, root, tip, width, color, end):
        d = unit(sub(tip, root))
        side = unit((-d[2], 0, d[0])) if abs(d[1]) < .95 else (0, 0, 1)
        rows = []
        for i in range(5):
            t = i / 4
            w = width * math.sin(math.pi * min(1, .25 + t * .75)) ** .6 if i < 4 else .004
            p = add(root, mul(sub(tip, root), t))
            c = mix(color, end, t)
            rows.append([m.vert(add(p, mul(side, -w)), (0, .97, .2), c, .3), m.vert(add(p, (0, w * .22, 0)), (0, 1, 0), mix(c, WHITE, .12), .3),
                         m.vert(add(p, mul(side, w)), (0, .97, -.2), c, .3)])
        m.grid(rows)

    # ------------------------------------------------------------ low: jump

    def crab():
        m = Mesh()
        shell, belly = rgb("f0562b"), rgb("ffd9a8")
        m.ball((0, .36, 0), (.52, .27, .38), lambda t, a: belly if t < .25 else mix(shell, rgb("ff8a4a"), max(0, t - .3)), (20, 12), .7)
        for i in range(7):
            a = i * 2.4
            m.ball((.3 * math.cos(a) * (.4 + i * .09), .58 - i * .012, .2 * math.sin(a) * (.4 + i * .1)), (.06, .03, .06), rgb("ffc07a"), (7, 5), .5)
        for s in (-1, 1):
            m.tube([(s * .16, .55, -.24), (s * .2, .78, -.3)], [.035, .03], shell, 7, .5)
            m.ball((s * .2, .84, -.31), .095, WHITE, (10, 7), .9)
            m.ball((s * .2, .85, -.385), .055, INK, (8, 6), 1.0)
            for i in range(3):
                part(m, LEG_A if (i + (s > 0)) % 2 else LEG_B, lambda p: 1 - p[1] / .4)
                z = -.14 + i * .17
                m.tube([(s * .42, .33, z), (s * .72, .44, z + .05), (s * .92, .02, z + .1)], [.06, .05, .015], rgb("d9431f"), 7, .5)
            part(m, ARM, lambda p: (p[1] - .3) * 1.8)
            m.tube([(s * .42, .4, -.2), (s * .68, .5, -.36), (s * .64, .68, -.46)], [.07, .07, .08], shell, 8, .6)
            m.ball((s * .62, .82, -.48), (.15, .19, .11), mix(shell, rgb("ff8a4a"), .4), (12, 8), .7)
            for k in (-1, 1):
                m.tube([(s * .62 + k * .08, .92, -.48), (s * .62 + k * .11, 1.06, -.48), (s * .62 + k * .02, 1.17, -.48)], [.07, .06, .005], shell, 7, .7)
            part(m, 0, None)
        m.tube([(-.12, .3, -.36), (0, .26, -.385), (.12, .3, -.36)], [.018] * 3, INK, 5)
        return m

    def fallen_column():
        m = Mesh()
        stone = rgb("eee7d6")
        n = 20
        rows = []
        for x in (-.95, -.9, -.45, 0, .45, .9, .95):
            r = .36 if abs(x) > .92 else .4
            rows.append([m.vert((x, .4 + r * math.cos(TAU * k / n) * (1 if k % 2 else .9), r * math.sin(TAU * k / n) * (1 if k % 2 else .9)),
                                (0, math.cos(TAU * k / n), math.sin(TAU * k / n)), mul(stone, 1 if k % 2 else .74), .25) for k in range(n)])
        m.grid(rows, closed=True)
        for s in (-1, 1):
            m.tube([(s * .93, .4, 0), (s * .96, .4, 0)], [.36, .33], mul(stone, .9), n)
        rng = random.Random(4)
        for i in range(17):
            a = rng.uniform(-1.3, 1.0)
            x = rng.uniform(-.8, .8)
            m.leaf((x, .4 + .4 * math.cos(a), .4 * math.sin(a)), (rng.uniform(-1, 1), .5, rng.uniform(-1, .5)), .3, .09, 1.0, rgb("3c9a49"), rgb("a6df70"), 3)
        for i in range(5):
            a = rng.uniform(-1.0, .5)
            p = (rng.uniform(-.75, .75), .4 + .43 * math.cos(a), .43 * math.sin(a))
            for k in range(5):
                b = TAU * k / 5
                m.ball(add(p, (.05 * math.cos(b), .02, .05 * math.sin(b))), (.042, .02, .042), rgb("ff9ec4"), (6, 4), .3, .1)
            m.ball(add(p, (0, .035, 0)), .026, rgb("ffd84a"), (6, 4))
        m.rock((-.75, .1, -.38), (.2, .14, .18), stone, 3)
        m.rock((.62, .08, -.42), (.15, .1, .13), stone, 8)
        return m.shade(.72, .5)

    def mossy_log():
        m = Mesh()
        bark, moss = rgb("6b4c38"), rgb("3aa565")
        rng = random.Random(2)
        n = 14
        rows = []
        for i in range(9):
            x = -.98 + 1.96 * i / 8
            ring = []
            for k in range(n):
                a = TAU * k / n
                r = .34 + rng.uniform(-.022, .022) + .05 * math.sin(x * 2.4)
                green = max(0, math.cos(a)) ** 1.5
                ring.append(m.vert((x, .36 + r * math.cos(a), r * math.sin(a)), (0, math.cos(a), math.sin(a)),
                                   mix(mul(bark, .7 + .45 * (k % 2)), mix(moss, rgb("8fe08a"), rng.random() * .5), green), .12))
            rows.append(ring)
        m.grid(rows, closed=True)
        for s in (-1, 1):
            for q, (r, c) in enumerate(((.33, "d9a873"), (.24, "c58f58"), (.15, "dcae7c"), (.07, "a87545"))):
                m.tube([(s * (.98 + q * .004), .36, 0), (s * (.985 + q * .004), .36, 0)], [r, r], rgb(c), 14, .1)
        for x, z, h, c in ((-.55, -.12, .2, "b45bff"), (-.38, .05, .14, "7de8ff"), (.35, -.16, .23, "b45bff"), (.52, .02, .15, "7de8ff"), (.1, -.2, .12, "b45bff")):
            y = .68
            m.tube([(x, y - .04, z), (x, y + h * .6, z)], [.028, .022], rgb("f1e6da"), 6)
            m.ball((x, y + h * .6, z), (.1, .075, .1), rgb(c), (10, 6), .6, .75)
        part(m, LEG_A, lambda p: 0)
        m.tube([(.75, .6, -.1), (.86, .95, -.14)], [.06, .02], bark, 6)
        m.leaf((.86, .95, -.14), (.5, .5, -.3), .22, .07, .5, moss, rgb("c4f07a"), 3)
        return m.shade(.7, .4)

    def penguin_body(m, sliding):
        black, white, beak = rgb("243249"), rgb("fbfdff"), rgb("ffa322")
        # Upright; the sliding one is laid on its belly, head first.
        spot = (lambda p: (p[0], .3 - p[2] * .9, -(p[1] - .55))) if sliding else (lambda p: p)
        turn = (lambda n: (n[0], -n[2], -n[1])) if sliding else (lambda n: n)

        def blob(c, r, color, seg=(16, 11), gloss=.5):
            rows = []
            for i in range(seg[1] + 1):
                v = math.pi * i / seg[1]
                row = []
                for k in range(seg[0]):
                    u = TAU * k / seg[0]
                    d = (math.sin(v) * math.cos(u), math.cos(v), math.sin(v) * math.sin(u))
                    n = unit(tuple(x / y for x, y in zip(d, r)))
                    row.append(m.vert(spot(tuple(a + b * e for a, b, e in zip(c, d, r))), turn(n), color(d) if callable(color) else color, gloss))
                rows.append(row)
            m.grid(rows, closed=True)
        blob((0, .5, 0), (.34, .47, .31), lambda d: white if d[2] < -.42 and abs(d[0]) < .72 else black)
        blob((0, 1.02, -.02), (.25, .24, .24), lambda d: white if d[2] < -.45 and d[1] < .35 else black)
        blob((0, .99, -.27), (.07, .045, .12), beak, (8, 6))
        for s in (-1, 1):
            blob((s * .1, 1.07, -.2), (.045, .05, .04), INK, (8, 6), 1.0)
            blob((s * .15, .98, -.19), (.04, .025, .03), rgb("ffb7c4"), (7, 5))
            blob((s * .14, .05, -.1), (.12, .05, .19), beak, (9, 6))
            part(m, WING if sliding else ARM, lambda p: (abs(p[0]) - .3) * 2.2)
            blob((s * .42, .56, .02), (.14, .3, .09) if not sliding else (.26, .1, .13), black, (10, 7))
            part(m, 0, None)
        blob((0, .78, -.03), (.255, .06, .25), rgb("ff5a5f"), (14, 6), .2)

    def penguin():
        m = Mesh()
        penguin_body(m, False)
        return m

    def sliding_penguins():
        m = Mesh()
        for x, z in ((-.46, 0), (.46, .24)):
            one = Mesh()
            penguin_body(one, True)
            m.join(one, (x, 0, z))
        return m

    def tumbleweed():
        m = Mesh()
        rng = random.Random(5)
        for i in range(34):
            a, b = rng.uniform(0, TAU), rng.uniform(-1, 1)
            axis = unit((math.cos(a), b, math.sin(a)))
            u = unit((axis[2], 0, -axis[0]) if abs(axis[1]) < .95 else (1, 0, 0))
            v = (axis[1]*u[2]-axis[2]*u[1], axis[2]*u[0]-axis[0]*u[2], axis[0]*u[1]-axis[1]*u[0])
            r = rng.uniform(.34, .56)
            start, span = rng.uniform(0, TAU), rng.uniform(1.6, 3.6)
            path = []
            for k in range(8):
                q = start + span * k / 7
                w = r * (1 + .08 * math.sin(k * 2.3 + i))
                path.append(add(mul(u, w * math.cos(q)), mul(v, w * math.sin(q))))
            c = mix(rgb("8a5e2f"), rgb("e2b566"), rng.random())
            m.tube(path, [.026 - .0022 * k for k in range(8)], c, 4, .1, caps=False)
        m.ball((0, 0, 0), .3, rgb("7b5227"), (9, 6), 0, rough=.5, seed=3)
        return m

    def barrel(upright=False):
        m = Mesh()
        n = 16
        put = (lambda x, a, r: (r * math.cos(a), x + .74, r * math.sin(a))) if upright else (lambda x, a, r: (x, r * math.cos(a), r * math.sin(a)))
        way = (lambda a: (math.cos(a), 0, math.sin(a))) if upright else (lambda a: (0, math.cos(a), math.sin(a)))
        xs = [-.74, -.5, -.25, 0, .25, .5, .74]
        rows = [[m.vert(put(x, TAU * k / n, .5 - .16 * (x / .74) ** 2), way(TAU * k / n), mul(rgb("b87843"), .72 + .4 * ((k * 7) % 5) / 5), .3) for k in range(n)] for x in xs]
        m.grid(rows, closed=True)
        for x in (-.52, -.2, .2, .52):
            r = .515 - .16 * (x / .74) ** 2
            m.grid([[m.vert(put(x + d, TAU * k / n, r), way(TAU * k / n), rgb("56606f"), .9) for k in range(n)] for d in (-.045, .045)], closed=True)
        for s in (-1, 1):
            m.tube([put(s * .7, 0, 0), put(s * .705, 0, 0)], [.33, .33], rgb("8f5a30"), n, .2)
        return m

    def low_crystals():
        m = Mesh()
        rng = random.Random(6)
        colors = [rgb("c56bff"), rgb("5fe6ff"), rgb("ff7be0")]
        for i in range(13):
            x = -.9 + 1.8 * i / 12
            h = rng.uniform(.3, .62)
            m.crystal((x, -.05, rng.uniform(-.14, .14)), (x + rng.uniform(-.14, .14), h, rng.uniform(-.3, .12)), rng.uniform(.08, .14), colors[i % 3], 5, glow=.45)
        m.rock((0, .02, 0), (.95, .16, .3), rgb("4a3566"), 4)
        return m

    def meteor():
        m = Mesh()
        rng = random.Random(9)
        m.rock((0, 0, 0), .5, rgb("565c80"), 7, .4, (11, 8), .22)
        for i in range(11):
            a, b = rng.uniform(0, TAU), rng.uniform(-1.2, 1.2)
            d = (math.cos(a) * math.cos(b), math.sin(b), math.sin(a) * math.cos(b))
            m.ball(mul(d, .46), (.1, .1, .1), rgb("ff8a3c") if i % 3 else rgb("ffe27a"), (7, 5), .2, 1.0)
        return m

    # ------------------------------------------------------------ tall: dodge

    def beach_rock():
        m = Mesh()
        stone = rgb("b79c7c")
        m.rock((0, .55, 0), (.86, .7, .62), stone, 3, seg=(12, 8), rough=.3)
        m.rock((-.12, 1.15, .06), (.6, .5, .48), mul(stone, 1.08), 5, seg=(11, 7), rough=.3)
        m.rock((.52, .28, -.4), (.36, .3, .3), stone, 9)
        for x, y, z, r in ((-.3, 1.55, .02, .3), (.1, 1.62, .05, .26), (-.62, .98, -.12, .2), (.5, .98, -.02, .24)):
            m.ball((x, y, z), (r, r * .32, r), lambda t, _: mix(rgb("2f8f3f"), rgb("9fdc55"), t), (11, 6), .1, rough=.18, seed=int(r * 90))
        for x, y, turn in ((-.28, .75, .2), (.34, .5, .9)):
            for k in range(5):
                a = turn + TAU * k / 5
                m.tube([(x, y, -.62), (x + .17 * math.cos(a), y + .17 * math.sin(a), -.6)], [.055, .012], rgb("ff8f5a"), 6, .3)
        part(m, SWAY, lambda p: (p[1] - 1.6) * 1.1)
        m.tube([(-.05, 1.55, .05), (.02, 1.95, .05), (-.02, 2.25, .05)], [.06, .05, .04], rgb("a9753d"), 7)
        for i in range(7):
            a = TAU * i / 7
            m.leaf((-.02, 2.24, .05), (math.cos(a), .55, math.sin(a)), .72, .11, .95, rgb("2aa043"), rgb("b4e552"), 5)
        return m.shade(.68, .9)

    def flower_urn():
        m = Mesh()
        marble = rgb("f4efe3")
        m.box((0, .14, 0), (.95, .28, .95), marble, bevel=.05, gloss=.4)
        m.box((0, .36, 0), (.72, .18, .72), mul(marble, .95), bevel=.05, gloss=.4)
        m.tube([(0, y, 0) for y in (.44, .56, .72, .95, 1.12, 1.2, 1.26)], [.16, .13, .3, .46, .42, .38, .5], lambda t, a: mix(mul(marble, .82), marble, .5 + .5 * math.sin(a * TAU * 6)), 20, .5)
        for s in (-1, 1):
            m.tube([(s * .4, .8, 0), (s * .64, .92, 0), (s * .6, 1.14, 0), (s * .44, 1.16, 0)], [.04] * 4, GOLD, 7, .9)
        part(m, SWAY, lambda p: (p[1] - 1.2) * .9)
        rng = random.Random(3)
        for i in range(16):
            a = i * 2.4
            m.leaf((.2 * math.cos(a), 1.24, .2 * math.sin(a)), (math.cos(a), rng.uniform(.3, 1.2), math.sin(a)), rng.uniform(.5, .75), .1, .8, rgb("3d9d4d"), rgb("a4e27a"), 4)
        petals = [rgb("ff7fb0"), rgb("fff1a8"), rgb("b79bff"), rgb("ffffff")]
        for i in range(13):
            a, r = i * 2.4, .1 + .032 * i
            p = (r * math.cos(a), 1.95 - .09 * i * .4, r * math.sin(a))
            m.tube([(p[0] * .4, 1.24, p[2] * .4), p], [.014, .012], rgb("3d9d4d"), 4)
            for k in range(6):
                b = TAU * k / 6
                m.ball(add(p, (.075 * math.cos(b), .01, .075 * math.sin(b))), (.055, .028, .055), petals[i % 4], (6, 4), .3, .08)
            m.ball(add(p, (0, .03, 0)), .042, rgb("ffc52e"), (6, 5))
        return m

    def toadstool():
        m = Mesh()
        m.tube([(0, -.02, 0), (.04, .35, 0), (-.02, .8, 0), (0, 1.2, 0)], [.36, .25, .2, .24], lambda t, a: mix(rgb("d8c8b4"), rgb("fbf3e6"), t), 14, .2)
        part(m, SWAY, lambda p: p[1] / 2)
        red = rgb("e0304a")
        n, cap = 22, 10
        rows = []
        for i in range(cap + 1):
            v = math.pi / 2 * i / cap
            r, y = .92 * math.cos(v), 1.2 + .72 * math.sin(v)
            rows.append([m.vert((r * math.cos(TAU * k / n), y, r * math.sin(TAU * k / n)), unit((math.cos(v) * math.cos(TAU * k / n), 1.2 * math.sin(v), math.cos(v) * math.sin(TAU * k / n))),
                                mix(mul(red, .8), mix(red, rgb("ff7a62"), .5), i / cap), .75) for k in range(n)])
        m.grid(rows, closed=True)
        m.tube([(0, 1.1, 0), (0, 1.2, 0)], [.24, .92], lambda t, a: mix(rgb("f7e9d2"), rgb("d9b99a"), .5 + .5 * math.sin(a * TAU * 22)), 44, .1, .12, caps=False)
        for i in range(12):
            a, v = i * 2.4, .16 + i * .105
            d = (math.cos(v) * math.cos(a), math.sin(v), math.cos(v) * math.sin(a))
            m.ball((.92 * d[0], 1.2 + .72 * d[1], .92 * d[2]), (.1, .07, .1), rgb("fffaf0"), (9, 6), .3, .15)
        part(m, 0, None)
        for x, z, h in ((-.5, -.3, .3), (.45, -.38, .22), (.55, .2, .35)):
            m.tube([(x, 0, z), (x, h, z)], [.05, .04], rgb("f5eadb"), 7)
            m.ball((x, h, z), (.14, .1, .14), red, (10, 6), .7)
        for i in range(8):
            a = TAU * i / 8
            m.leaf((.3 * math.cos(a), 0, .3 * math.sin(a)), (math.cos(a), 1.2, math.sin(a)), .32, .05, .9, rgb("2a9a62"), rgb("9bf0b0"), 3)
        return m

    def snowman():
        m = Mesh()
        snow = lambda t, _: mix(rgb("b9d4ee"), rgb("ffffff"), min(1, .25 + t))
        m.ball((0, .48, 0), (.62, .55, .6), snow, (20, 13), .25, rough=.03)
        m.ball((0, 1.2, 0), (.45, .42, .44), snow, (18, 12), .25, rough=.03)
        part(m, SWAY, lambda p: (p[1] - 1.35) * .7)
        m.ball((0, 1.75, 0), (.33, .32, .33), snow, (18, 12), .25, rough=.02)
        for s in (-1, 1):
            m.ball((s * .12, 1.83, -.29), .042, INK, (8, 6), 1.0)
        for i in range(5):
            a = math.pi * (1.22 + .14 * i)
            m.ball((.17 * math.cos(a), 1.73 + .13 * math.sin(a) + .03, -.3), .02, INK, (6, 4))
        m.tube([(0, 1.75, -.3), (.03, 1.73, -.62)], [.06, .006], rgb("ff8b2b"), 8, .3)
        m.tube([(0, 1.96, 0), (0, 2.0, 0)], [.4, .39], rgb("2b3350"), 18, .3)
        m.tube([(0, 2.0, 0), (.02, 2.34, 0)], [.26, .28], rgb("2b3350"), 16, .3)
        m.tube([(0, 2.01, 0), (0, 2.08, 0)], [.27, .27], rgb("e0344b"), 16, .3)
        part(m, 0, None)
        ring = [(.36 * math.cos(TAU * i / 14), 1.52, .36 * math.sin(TAU * i / 14)) for i in range(15)]
        m.tube(ring, [.085] * 15, lambda t, a: rgb("e0344b") if int(t * 14) % 2 else rgb("fff2f0"), 8, .1, caps=False)
        m.tube([(.2, 1.5, -.34), (.27, 1.2, -.46), (.24, .98, -.5)], [.08, .09, .08], rgb("e0344b"), 7, .1)
        for y in (1.02, 1.2, 1.36):
            m.ball((0, y, -.45), .035, INK, (7, 5), .8)
        for s in (-1, 1):
            part(m, ARM, lambda p: (abs(p[0]) - .4) * 1.3)
            m.tube([(s * .4, 1.28, 0), (s * .72, 1.42, -.06), (s * .98, 1.7, -.08)], [.035, .028, .018], rgb("6a4a34"), 6)
            m.tube([(s * .84, 1.55, -.07), (s * 1.04, 1.55, -.12)], [.018, .008], rgb("6a4a34"), 5)
            m.tube([(s * .92, 1.63, -.08), (s * .9, 1.84, -.06)], [.018, .008], rgb("6a4a34"), 5)
            part(m, 0, None)
        return m

    def cactus():
        m = Mesh()
        part(m, SWAY, lambda p: p[1] / 2.4)
        n = 18

        def limb(path, r):
            rows = []
            for i, p in enumerate(path):
                along = unit(sub(path[min(i + 1, len(path) - 1)], path[max(0, i - 1)]))
                side = unit((along[1], -along[0], 0))
                q = r * (1 if i < len(path) - 1 else .8)
                rows.append([m.vert(add(p, add(mul(side, q * (1 if k % 2 else .84) * math.cos(TAU * k / n)), (0, 0, q * (1 if k % 2 else .84) * math.sin(TAU * k / n)))),
                                    unit(add(mul(side, math.cos(TAU * k / n)), (0, 0, math.sin(TAU * k / n)))), mix(rgb("23794a"), rgb("74cf6a"), k % 2 * .75 + .1), .25) for k in range(n)])
            m.grid(rows, closed=True)
            m.ball(path[-1], (r * .8, r * .55, r * .8), rgb("66c062"), (n, 7), .25)
        limb([(0, 0, 0), (0, .5, 0), (.02, 1.1, 0), (0, 1.85, 0)], .33)
        limb([(.25, .72, 0), (.52, .74, 0), (.72, .86, 0), (.76, 1.08, 0), (.76, 1.42, 0)], .17)
        limb([(-.25, .98, 0), (-.5, 1.0, 0), (-.66, 1.1, 0), (-.7, 1.3, 0), (-.7, 1.62, 0)], .15)
        rng = random.Random(1)
        for i in range(60):
            a, y = rng.uniform(-math.pi, 0), rng.uniform(.15, 1.8)
            p = (.33 * math.cos(a), y, .33 * math.sin(a))
            m.tube([p, add(p, (.09 * math.cos(a), .02, .09 * math.sin(a)))], [.009, .002], rgb("fff6d8"), 3, 0, caps=False)
        for p, r in (((0, 2.05, 0), 1.0), ((.76, 1.53, 0), .6), ((-.7, 1.72, 0), .55)):
            for k in range(8):
                a = TAU * k / 8
                m.leaf(p, (math.cos(a), .75, math.sin(a)), .26 * r, .08 * r, .35, rgb("ff4f8b"), rgb("ffc0d6"), 3)
            m.ball(add(p, (0, .05, 0)), .055 * r, rgb("ffd84a"), (7, 5))
        part(m, 0, None)
        m.rock((-.4, .06, -.25), (.24, .15, .2), rgb("c98a5a"), 2)
        m.rock((.36, .05, .2), (.2, .12, .18), rgb("b9744a"), 6)
        return m.shade(.75, .7)

    def cargo():
        m = Mesh()
        for x, z in ((-.44, 0), (.46, .1)):
            m.join(barrel(True), (x, -.01, z), .82)
        wood = rgb("b98550")
        c, h = (.02, 1.6, .02), .62
        m.box(c, (.8, h, .7), mul(wood, .85), turn=.25, bevel=.02)
        for s in (-1, 1):
            m.box((c[0], c[1] + s * h * .42, c[2]), (.86, .1, .76), wood, turn=.25, bevel=.02)
        part(m, SWAY, lambda p: .15)
        m.tube([(.05, 1.92, 0), (.05, 2.0, 0)], [.13, .13], GOLD, 10, .9)
        m.ball((.05, 2.16, 0), (.17, .19, .17), lambda t, a: mix(rgb("ff5a2e"), rgb("ffe08a"), 1 - abs(t - .5) * 2), (12, 8), .2, .95)
        m.tube([(.05, 2.32, 0), (.05, 2.4, 0)], [.1, .1], GOLD, 10, .9)
        part(m, 0, None)
        rope = [(.62 + .2 * math.cos(TAU * i / 12), .07 + .012 * i, -.5 + .2 * math.sin(TAU * i / 12)) for i in range(25)]
        m.tube(rope, [.035] * 25, rgb("dcbf8a"), 6, .1)
        return m

    def spire():
        m = Mesh()
        rng = random.Random(8)
        a, b = rgb("b264ff"), rgb("55e4ff")
        m.crystal((0, -.1, 0), (.08, 2.2, 0), .42, a, glow=.42)
        for i in range(9):
            q = TAU * i / 9
            r = .42 + rng.random() * .16
            h = rng.uniform(.55, 1.45)
            m.crystal((r * math.cos(q), -.1, r * .8 * math.sin(q)), ((r + .22) * math.cos(q), h, (r + .16) * .8 * math.sin(q)), rng.uniform(.13, .22), b if i % 3 == 0 else mix(a, rgb("ff8af0"), rng.random()), glow=.5)
        m.rock((0, .05, 0), (.85, .26, .62), rgb("4a3566"), 5)
        return m

    def planet():
        m = Mesh()
        bands = [rgb("ff8fc6"), rgb("ffc3a1"), rgb("d86bd0"), rgb("ffdcb8")]
        m.ball((0, 1.15, 0), .72, lambda t, a: mix(bands[int(t * 9 + .35 * math.sin(a * TAU * 2)) % 4], WHITE, .08), (28, 18), .6, .12)
        n = 48
        tilt = lambda r, k: (r * math.cos(TAU * k / n), 1.15 + .3 * r * math.cos(TAU * k / n) * .55, r * math.sin(TAU * k / n))
        for r0, r1, c in ((.88, .98, "8fe9ff"), (1.0, 1.13, "c9a8ff"), (1.15, 1.2, "ffffff")):
            m.grid([[m.vert(tilt(r, k), (0, 1, 0), rgb(c), .6, .55) for k in range(n)] for r in (r0, r1)], closed=True)
        for i in range(6):
            a = i * 1.9
            m.ball((.55 * math.cos(a), 1.15 + .42 * math.sin(i * 2.7), -.5 + .1 * math.sin(a)), (.09, .09, .05), rgb("b957ad"), (8, 5), .2)
        return m

    # ------------------------------------------------------------ in the air: duck

    def bird(body, wing, tip, belly, beak, bill=.3, neck=.0, tail=.32, size=1.0, tuft=False, big_eyes=False):
        m = Mesh()
        m.ball((0, 0, .02), (.23, .21, .44), lambda t, _: mix(belly, body, min(1, t * 2.2)), (16, 11), .3)
        h = (0, .13 + neck * .8, -.42 - neck)
        if neck:
            m.tube([(0, .06, -.3), (0, .12 + neck * .3, -.42 - neck * .5), h], [.13, .085, .1], body, 9, .3)
        m.ball(h, (.17, .165, .18) if not big_eyes else (.23, .21, .2), lambda t, _: mix(belly, body, min(1, t * 2)), (14, 10), .3)
        m.tube([add(h, (0, -.02, -.13)), add(h, (0, -.035, -.13 - bill * .7)), add(h, (0, -.07, -.13 - bill))], [.06, .042, .006], beak, 8, .6)
        if big_eyes:
            for s in (-1, 1):
                m.ball(add(h, (s * .095, .02, -.15)), (.09, .09, .05), belly, (10, 7), .2)
                m.ball(add(h, (s * .095, .025, -.185)), .055, rgb("ffcf3d"), (9, 6), .9, .3)
                m.ball(add(h, (s * .095, .025, -.225)), .03, INK, (7, 5), 1.0)
        else:
            eyes(m, add(h, (0, .045, -.1)), .115, .035, white=False)
        if tuft:
            for i in range(3):
                m.leaf(add(h, (0, .12, .02)), (0, .7 + i * .25, .8), .24, .03, .2, tip, beak, 3)
        for i in range(5):
            a = (i - 2) * .2
            feather(m, (0, .02, .34), (math.sin(a) * tail * 1.3, .02, .42 + tail * math.cos(a)), .055, body, tip)
        part(m, WING, lambda p: (abs(p[0]) - .16) / .84)
        for s in (-1, 1):
            m.tube([(s * .14, .1, -.06), (s * .48, .17, -.12), (s * .76, .15, -.05)], [.075, .055, .03], wing, 8, .3)
            for i in range(9):
                t = i / 8
                root = (s * (.18 + .58 * t), .13 + .03 * math.sin(t * 3), -.08 + .05 * t)
                feather(m, root, (s * (.22 + .8 * t), .1, .3 - .34 * t * t + .02), .075, wing, tip if i > 4 else mix(wing, tip, .4))
        part(m, 0, None)
        for s in (-1, 1):
            m.tube([(s * .08, -.16, .16), (s * .09, -.2, .42)], [.022, .014], beak, 5)
        return m.sized(size)

    def bat(fur, skin, eye):
        m = Mesh()
        m.ball((0, 0, 0), (.2, .24, .2), fur, (14, 10), .15, rough=.05)
        m.ball((0, .2, -.1), (.17, .16, .16), mix(fur, WHITE, .1), (13, 9), .15)
        for s in (-1, 1):
            m.tube([(s * .1, .3, -.08), (s * .15, .46, -.06), (s * .19, .55, -.05)], [.07, .05, .004], fur, 7)
            m.ball((s * .07, .23, -.24), .045, eye, (8, 6), .5, .9)
            m.ball((s * .07, .23, -.28), .02, INK, (6, 4), 1.0)
            m.tube([(s * .035, .13, -.24), (s * .035, .08, -.25)], [.014, .003], WHITE, 5)
        m.ball((0, .16, -.26), (.035, .025, .02), rgb("ff9ab0"), (6, 4))
        part(m, WING, lambda p: (abs(p[0]) - .12) / .88)
        for s in (-1, 1):
            top = [(s * .14, .14, 0), (s * .42, .3, -.04), (s * .72, .32, -.02), (s * 1.02, .16, .04)]
            low = [(s * .14, -.14, .04), (s * .36, -.05, .08), (s * .62, -.02, .1), (s * 1.02, .14, .05)]
            for i in range(3):
                mid = tuple((a + b) / 2 + d for a, b, d in zip(low[i], low[i + 1], (0, .08, 0)))
                f = [top[i], top[i + 1], low[i + 1], mid, low[i]]
                m.face(f, mix(skin, WHITE, .06 * i), .3, .08, away=(0, .1, -1))
                m.tube([top[i], top[i + 1]], [.028, .02], fur, 5)
                if i:
                    m.tube([top[i], low[i]], [.018, .008], fur, 5)
        return m

    def moth():
        m = Mesh()
        fur, glow, warm = rgb("e9dcff"), rgb("58f0d0"), rgb("9a6bff")
        for i in range(4):
            m.ball((0, -.02 - i * .02, -.12 + i * .13), (.13 - i * .018, .13 - i * .018, .1), mix(fur, warm, i * .2), (12, 8), .1, .1)
        m.ball((0, .06, -.28), (.13, .12, .11), fur, (12, 8), .1)
        eyes(m, (0, .08, -.34), .075, .05, white=False)
        for s in (-1, 1):
            m.tube([(s * .04, .16, -.3), (s * .14, .34, -.42), (s * .26, .4, -.46)], [.014, .012, .02], warm, 5, .1, .5)
        part(m, WING, lambda p: (abs(p[0]) - .05) / .95)
        for s in (-1, 1):
            for reach, fro, back, base in ((1.0, -.5, .16, .02), (.72, .02, .52, -.03)):
                c = (s * .08, base, -.05)
                rim = []
                for k in range(11):
                    t = k / 10
                    a = math.pi * (.02 + .96 * t)
                    r = reach * math.sin(a) ** .55
                    rim.append((s * (.08 + r), base + .06 * r, fro + (back - fro) * t))
                middle = tuple(sum(q) / len(rim) for q in zip(*rim))
                for p, q in zip(rim, rim[1:]):
                    ids = [m.vert(c, (0, 1, 0), warm, .3, .3), m.vert(p, (0, 1, 0), glow, .3, .85), m.vert(q, (0, 1, 0), glow, .3, .85)]
                    m.tri(*ids)
                spot = tuple(a * .7 + b * .3 for a, b in zip(middle, c))
                m.ball((spot[0], spot[1] + .02, spot[2]), (.13, .012, .12), rgb("ffe58a"), (12, 5), .2, 1.0)
                m.ball((spot[0], spot[1] + .035, spot[2]), (.06, .012, .055), rgb("7a3bd0"), (10, 5), .2, .4)
        part(m, 0, None)
        return m

    def carp(color, belly, fin, flying=True):
        """A carp streamer, or a real koi when it leaps out of the water."""
        m = Mesh()
        part(m, SWAY, lambda p: (p[2] + .3) * .9)
        n = 16
        zs = [-.62, -.5, -.25, 0, .25, .5, .72]
        rs = [.2, .27, .3, .28, .22, .15, .06]
        rows = []
        for i, (z, r) in enumerate(zip(zs, rs)):
            rows.append([m.vert((r * .85 * math.cos(TAU * k / n), r * math.sin(TAU * k / n), z), (math.cos(TAU * k / n), math.sin(TAU * k / n), 0),
                                mix(belly, color if (i + k // 2) % 2 or i < 2 else mix(color, WHITE, .55), max(0, min(1, .5 + math.sin(TAU * k / n) * 1.6))), .6, .12 if flying else 0) for k in range(n)])
        m.grid(rows, closed=True)
        m.ball((0, 0, -.6), (.16, .19, .06), rgb("5a2430") if flying else color, (12, 6), .3)
        for s in (-1, 1):
            m.ball((s * .21, .09, -.42), .07, WHITE, (9, 7), .8)
            m.ball((s * .255, .09, -.44), .04, INK, (7, 5), 1.0)
            for k in range(3):
                m.leaf((s * .2, -.08, -.2), (s, -.1 - k * .2, .5 + k * .5), .36, .07, .2, fin, WHITE, 3)
            m.leaf((0, 0, .66), (s * .35, .5 * s, 1), .46, .13, .1, fin, WHITE, 4)
        for k in range(5):
            m.leaf((0, .24, -.3 + k * .14), (0, 1.2, .7), .26, .05, .2, fin, WHITE, 3)
        return m

    def saucer():
        m = Mesh()
        steel, dark = rgb("cdd6ee"), rgb("3c4470")
        n = 28
        prof = [(.0, -.2), (.42, -.18), (.86, -.05), (.98, .03), (.86, .1), (.46, .18), (.4, .19)]
        rows = [[m.vert((r * math.cos(TAU * k / n), y, r * math.sin(TAU * k / n)), unit((r * .6 * math.cos(TAU * k / n), (1 if y > .03 else -1) * .8, r * .6 * math.sin(TAU * k / n))),
                        mix(dark, steel, min(1, r * .7 + (.45 if y > 0 else 0))), .9) for k in range(n)] for r, y in prof]
        m.grid(rows, closed=True)
        m.ball((0, .2, 0), (.38, .3, .38), rgb("8ff3ff"), (18, 10), 1.0, .35)
        m.ball((0, .27, -.05), (.15, .17, .14), rgb("9be86a"), (12, 8), .4)
        eyes(m, (0, .32, -.17), .06, .04, white=False)
        for k in range(10):
            a = TAU * k / 10
            m.ball((.93 * math.cos(a), .04, .93 * math.sin(a)), .06, rgb("ffe36a") if k % 2 else rgb("ff6ad0"), (8, 6), .2, 1.0)
        m.tube([(0, -.2, 0), (0, -.3, 0)], [.3, .2], rgb("8ff3ff"), 18, .3, 1.0)
        return m

    # ------------------------------------------------------------ friends and big animals

    def bunny():
        m = Mesh()
        fur, pink = rgb("e8d6c2"), rgb("ff9fb4")
        m.ball((0, .3, .06), (.24, .27, .28), shaded(rgb("fff8ef"), fur), (15, 10), .15)
        m.ball((0, .66, -.1), (.22, .2, .2), shaded(rgb("fff8ef"), fur), (15, 10), .15)
        eyes(m, (0, .69, -.26), .1, .05, white=False)
        m.ball((0, .62, -.3), (.03, .022, .02), pink, (6, 5))
        for s in (-1, 1):
            m.ball((s * .055, .58, -.27), (.055, .045, .05), WHITE, (8, 6), .1)
            m.ball((s * .13, .06, -.16), (.07, .06, .15), WHITE, (9, 6), .1)
            part(m, SWAY, lambda p: (p[1] - .8) * .8)
            m.tube([(s * .09, .8, -.06), (s * .13, 1.0, -.02), (s * .15, 1.2, .02)], [.05, .075, .025], fur, 9, .1)
            m.tube([(s * .092, .84, -.1), (s * .132, 1.0, -.078), (s * .148, 1.13, -.02)], [.02, .035, .01], pink, 6, .1)
            part(m, ARM, lambda p: (p[1] - .2) * 1.2)
            m.ball((s * .19, .36, -.17), (.055, .11, .06), fur, (8, 6), .1)
            part(m, 0, None)
        m.ball((0, .26, .34), .1, WHITE, (9, 7), .1, rough=.15)
        return m

    def chick():
        m = Mesh()
        down = shaded(rgb("ffb92e"), rgb("ffe873"))
        m.ball((0, .32, 0), (.29, .29, .3), down, (16, 11), .1, rough=.04)
        m.ball((0, .7, -.05), (.23, .22, .22), down, (15, 10), .1, rough=.03)
        eyes(m, (0, .74, -.23), .1, .048, white=False)
        m.tube([(0, .69, -.25), (0, .67, -.38)], [.055, .006], rgb("ff8a2b"), 7, .4)
        for i in range(3):
            m.leaf((0, .9, -.04), ((i - 1) * .7, 1.3, .3), .16, .03, .2, rgb("ffd84f"), rgb("ff9f2e"), 3)
        for s in (-1, 1):
            m.ball((s * .15, .66, -.2), (.04, .028, .02), rgb("ff9a86"), (6, 4))
            m.tube([(s * .1, .1, 0), (s * .1, .02, -.03)], [.022, .022], rgb("ff8a2b"), 6)
            m.ball((s * .1, .02, -.08), (.06, .02, .09), rgb("ff8a2b"), (8, 5))
            part(m, ARM, lambda p: (abs(p[0]) - .2) * 3)
            m.ball((s * .29, .36, .02), (.06, .15, .15), rgb("ffc93c"), (9, 7), .1)
            part(m, 0, None)
        return m

    def dolphin():
        m = Mesh()
        part(m, SWAY, lambda p: 0)
        back, belly = rgb("4f86bd"), rgb("e8f4fb")
        zs = [-1.35, -1.2, -1.02, -.8, -.4, .1, .6, 1.0, 1.3]
        rs = [.03, .08, .12, .3, .42, .44, .32, .17, .08]
        n = 16
        rows = [[m.vert((r * .86 * math.cos(TAU * k / n), r * math.sin(TAU * k / n) - .1 * (z / 1.3) ** 2, z), (math.cos(TAU * k / n), math.sin(TAU * k / n), 0),
                        mix(belly, back, max(0, min(1, .75 + math.sin(TAU * k / n) * 1.9))), .95) for k in range(n)] for z, r in zip(zs, rs)]
        m.grid(rows, closed=True)
        for s in (-1, 1):
            m.ball((s * .26, .02, -.78), .04, INK, (7, 5), 1.0)
            m.leaf((s * .3, -.18, -.3), (s, -.7, .8), .52, .13, .2, back, mul(back, .8), 4)
            m.leaf((0, -.1, 1.25), (s, .05, .9), .5, .14, .05, back, mul(back, .8), 4)
        m.leaf((0, .4, -.05), (0, 1.1, .9), .5, .1, .15, back, mul(back, .8), 4)
        m.tube([(0, .36, -.12), (0, .56, .18), (0, .66, .36)], [.08, .06, .01], back, 7, .9)
        return m

    def whale():
        m = Mesh()
        back, belly = rgb("2f5a8f"), rgb("d8e8f2")
        zs = [-3.9, -3.7, -3.0, -1.8, -.4, 1.2, 2.6, 3.8, 4.4]
        rs = [.25, .8, 1.35, 1.65, 1.68, 1.4, .85, .4, .2]
        n = 24
        rows = []
        for z, r in zip(zs, rs):
            ring = []
            for k in range(n):
                a = TAU * k / n
                up = math.sin(a)
                c = mix(belly, back, max(0, min(1, .72 + up * 2.4)))
                if up < -.2 and k % 2 and z < .5:
                    c = mul(c, .82)
                ring.append(m.vert((r * math.cos(a), r * .92 * up + .02 * z * z, z), (math.cos(a), up, 0), c, .85))
            rows.append(ring)
        m.grid(rows, closed=True)
        for s in (-1, 1):
            m.ball((s * 1.36, -.02, -2.5), .14, INK, (9, 7), 1.0)
            m.ball((s * 1.44, .03, -2.56), .04, WHITE, (6, 4), 1.0, 1.0)
            m.leaf((s * 1.2, -.6, -1.4), (s, -.45, .55), 2.4, .5, .15, back, belly, 6)
            m.leaf((0, .4, 4.2), (s, .12, .6), 2.0, .55, .05, back, mul(back, .8), 6)
        m.leaf((0, 1.45, 1.0), (0, .8, 1), .9, .3, .2, back, mul(back, .8), 4)
        return m

    def dragon_head():
        m = Mesh()
        scale, gold, cream = rgb("e2392f"), rgb("ffc53a"), rgb("ffe9c4")
        m.ball((0, .1, .1), (.62, .56, .7), shaded(cream, scale), (20, 13), .6)
        m.ball((0, -.08, -.62), (.44, .3, .52), shaded(cream, scale), (18, 11), .6)
        m.ball((0, -.32, -.55), (.36, .13, .42), rgb("8e1d2a"), (14, 7), .4)
        for i in range(7):
            a = math.pi * (1 + i / 6)
            m.tube([(.32 * math.cos(a), -.22, -.62 + .38 * math.sin(a)), (.32 * math.cos(a), -.36, -.62 + .38 * math.sin(a))], [.045, .005], WHITE, 6, .7)
        for s in (-1, 1):
            m.ball((s * .17, .16, -1.05), (.12, .1, .1), scale, (10, 7), .6)
            m.ball((s * .17, .16, -1.14), .04, rgb("5a1020"), (6, 5))
            m.ball((s * .34, .42, -.42), .2, WHITE, (13, 9), .9)
            m.ball((s * .36, .43, -.57), .115, rgb("2c9c5a"), (10, 7), .9, .2)
            m.ball((s * .365, .43, -.66), .055, INK, (8, 6), 1.0)
            m.tube([(s * .2, .66, -.5), (s * .4, .74, -.42), (s * .58, .66, -.3)], [.05, .08, .03], gold, 7, .4)
            m.tube([(s * .3, .56, .1), (s * .44, 1.0, .3), (s * .36, 1.34, .62), (s * .56, 1.6, .74)], [.11, .09, .06, .01], gold, 9, .8)
            m.tube([(s * .4, .9, .24), (s * .72, 1.1, .3)], [.06, .01], gold, 7, .8)
            part(m, SWAY, lambda p: abs(p[0]) * .4)
            m.tube([(s * .28, .06, -1.0), (s * .74, .16, -1.05), (s * 1.08, -.1, -.85), (s * 1.42, .06, -.6)], [.045, .035, .025, .006], gold, 6, .5)
            part(m, 0, None)
            for k in range(6):
                m.leaf((s * .5, .2 - k * .12, .2), (s, .35 - k * .16, .9), .85, .13, .25, gold, rgb("ff7a2e"), 4)
        for k in range(5):
            m.leaf((0, .6 - k * .06, .1 + k * .1), (0, 1, .9), .7, .12, .3, gold, rgb("ff7a2e"), 4)
            m.leaf(((k - 2) * .1, -.38, -.6), ((k - 2) * .2, -1.2, -.1), .5, .07, .1, gold, cream, 4)
        return m

    def dragon_body():
        m = Mesh()
        scale, gold, cream = rgb("e2392f"), rgb("ffc53a"), rgb("ffe9c4")
        m.ball((0, 0, 0), (.5, .5, .72), lambda t, a: cream if t < .3 else mix(scale, rgb("ff6a3c"), .5 * (int(a * 16) % 2)), (18, 12), .6)
        for k in (-1, 0, 1):
            m.leaf((0, .42, k * .3), (0, 1, .8), .52, .1, .25, gold, rgb("ff7a2e"), 4)
        return m

    # ------------------------------------------------------------ things to touch

    def pot():
        m = Mesh()
        clay, band = rgb("d9713f"), rgb("fff0cf")
        m.tube([(0, y, 0) for y in (0, .1, .3, .5, .66, .74, .8, .86)], [.18, .27, .38, .37, .25, .2, .24, .27],
               lambda t, a: band if .42 < t < .5 or (.5 <= t < .6 and int(a * 18) % 2) else mix(mul(clay, .8), clay, t), 18, .45)
        m.tube([(0, .8, 0), (0, .87, 0)], [.2, .2], rgb("5d2a1c"), 14)
        for i in range(5):
            a = i * 2.1
            m.ball((.09 * math.cos(a), .88, .09 * math.sin(a)), (.08, .03, .08), GOLD, (8, 5), 1.0, .25)
        return m

    def trampoline():
        m = Mesh()
        ring = [(.86 * math.cos(TAU * i / 24), .3, .86 * math.sin(TAU * i / 24)) for i in range(25)]
        m.tube(ring, [.095] * 25, lambda t, a: rgb("ff5d5d") if int(t * 12) % 2 else rgb("fff5e6"), 9, .7, caps=False)
        part(m, ARM, lambda p: 1 - math.hypot(p[0], p[2]) / .8)
        for r0, r1, c in ((.8, .55, "2b6fe0"), (.55, .3, "ffd23c"), (.3, .001, "2b6fe0")):
            n = 24
            m.grid([[m.vert((r * math.cos(TAU * k / n), .3 - .03 * (1 - r), r * math.sin(TAU * k / n)), (0, 1, 0), rgb(c), .6, .15) for k in range(n)] for r in (r0, r1)], closed=True)
        part(m, 0, None)
        for i in range(6):
            a = TAU * i / 6 + .2
            m.tube([(.84 * math.cos(a), .27, .84 * math.sin(a)), (.92 * math.cos(a), 0, .92 * math.sin(a))], [.045, .05], rgb("8a96b8"), 7, .8)
        return m

    def present():
        m = Mesh()
        m.box((0, .5, 0), (.82, .74, .82), rgb("3f7bff"), bevel=.05, gloss=.7)
        m.box((0, .92, 0), (.92, .16, .92), rgb("5d95ff"), bevel=.05, gloss=.7)
        for turn in (0, math.pi / 2):
            m.box((0, .56, 0), (.17, .89, .94), GOLD, turn=turn, bevel=.02, gloss=.9)
        for s in (-1, 1):
            loop = [(s * .24 * math.sin(math.pi * i / 8) * (1.3 + .2 * i / 8), 1.02 + .3 * math.sin(math.pi * i / 8) * (i / 8) ** .5, 0) for i in range(9)]
            m.tube(loop, [.055] * 9, GOLD, 8, .9)
            m.tube([(0, 1.03, 0), (s * .24, 1.0, -.16), (s * .36, .96, -.26)], [.05, .05, .01], GOLD, 6, .9)
        m.ball((0, 1.06, 0), .085, rgb("fff0a8"), (10, 7), .9, .3)
        return m

    def orb():
        m = Mesh()
        m.ball((0, 0, 0), .34, rgb("fff3a0"), (16, 11), .5, 1.0)
        for i in range(12):
            a, b = i * 2.4, math.asin(-1 + (i + .5) / 6)
            d = (math.cos(a) * math.cos(b), math.sin(b), math.sin(a) * math.cos(b))
            m.tube([mul(d, .3), mul(d, .56)], [.1, .004], rgb("ffb31f"), 6, .4, .9)
        return m

    # ------------------------------------------------------------ things to kick at a friend

    def beach_ball():
        m = Mesh()
        colors = [rgb("ff5a3c"), WHITE, rgb("2f8bff"), WHITE, rgb("ffc53a"), WHITE]
        m.ball((0, 0, 0), .5, lambda t, a: WHITE if t < .06 or t > .94 else colors[int(a * 6) % 6], (30, 16), .9)
        # Two caps and a bold face, so everybody sees it roll.
        for s in (-1, 1):
            m.ball((0, s * .47, 0), (.13, .06, .13), rgb("ff5a3c"), (12, 6), .9)
        for s in (-1, 1):
            m.ball((s * .17, .13, -.44), (.085, .12, .05), INK, (10, 7), 1.0)
            m.ball((s * .17 + .025, .18, -.482), .026, WHITE, (6, 4), .6, 1.0)
            m.tube([(s * .29, .33, -.36), (s * .08, .26, -.44)], [.03, .024], INK, 6)
        m.tube([(-.17, -.12, -.46), (-.07, -.2, -.45), (.07, -.2, -.45), (.17, -.12, -.46)], [.02, .028, .028, .02], INK, 6)
        return m

    def rocket():
        m = Mesh()
        body, red = rgb("f4f7ff"), rgb("34c759")
        # The nose looks at the player it flies to, along -z.
        m.tube([(0, 0, z) for z in (.55, .45, .2, -.1, -.35)], [.17, .24, .27, .26, .21], body, 18, .8)
        m.tube([(0, 0, z) for z in (-.35, -.5, -.62, -.72)], [.21, .16, .09, .008], red, 18, .8)
        m.tube([(0, 0, .02), (0, 0, .1)], [.279, .279], red, 18, .8, caps=False)
        for i in range(4):
            a = TAU * i / 4 + TAU / 8
            c, s = math.cos(a), math.sin(a)
            side = (-s, c, 0)
            m.hull([[add((c * r, s * r, z), mul(side, k * .025)) for r, z in ((.2, .18), (.55, .52), (.55, .72), (.2, .5))] for k in (-1, 1)], red, .6)
        for s in (-1, 1):
            m.ball((s * .12, .14, -.32), (.08, .09, .06), WHITE, (10, 7), .9)
            m.ball((s * .12, .14, -.375), (.045, .055, .03), INK, (8, 6), 1.0)
            m.tube([(s * .2, .28, -.27), (s * .06, .235, -.33)], [.024, .02], INK, 6)
        m.tube([(0, 0, .53), (0, 0, .6)], [.15, .19], rgb("5b6480"), 14, .7)
        m.tube([(0, 0, .6), (0, 0, .85), (0, 0, 1.2)], [.15, .11, .006], rgb("ffb52e"), 12, 0, 1.0)
        m.tube([(0, 0, .6), (0, 0, .8), (0, 0, 1.0)], [.09, .06, .006], rgb("fff3b0"), 10, 0, 1.0)
        return m

    def bomb():
        m = Mesh()
        m.ball((0, .5, 0), .5, lambda t, a: mix(rgb("1d2436"), rgb("46537a"), t), (24, 15), 1.0)
        m.tube([(0, .96, 0), (.02, 1.08, 0)], [.15, .15], rgb("8b95b3"), 14, .9)
        m.tube([(.02, 1.06, 0), (.05, 1.2, 0), (.16, 1.3, 0), (.27, 1.28, 0)], [.035, .032, .03, .028], rgb("e8d3a2"), 7)
        for i in range(8):
            a = TAU * i / 8
            m.tube([(.29, 1.28, 0), (.29 + .14 * math.cos(a), 1.28 + .14 * math.sin(a), .05 * (-1) ** i)], [.045, .003], rgb("ffd23c"), 5, 0, 1.0)
        for s in (-1, 1):
            m.ball((s * .17, .62, -.42), (.115, .14, .07), WHITE, (12, 8), .9)
            m.ball((s * .15, .61, -.475), (.055, .075, .04), INK, (8, 6), 1.0)
            m.tube([(s * .31, .83, -.36), (s * .08, .75, -.45)], [.035, .028], rgb("ff5f8f"), 6)
            m.ball((s * .2, .04, -.08), (.15, .07, .2), rgb("ff5f8f"), (10, 6), .6)
        m.tube([(-.16, .36, -.46), (-.06, .3, -.475), (.06, .3, -.475), (.16, .36, -.46)], [.02, .028, .028, .02], WHITE, 6)
        return m

    def arrow_board(face, edge):
        """A hanging board of wood. Its pictures are added on both sides."""
        m = Mesh()
        wood = rgb("a5713d")
        m.box((0, 0, 0), (2.3, 1.5, .16), wood, bevel=.05)
        for i in range(3):
            m.box((0, -.5 + i * .5, -.045), (2.16, .46, .1), mix(face, WHITE, .06 * i), bevel=.03, gloss=.3)
        for x in (-1.08, 1.08):
            m.box((x, 0, -.03), (.12, 1.56, .2), edge, bevel=.03, gloss=.5)
        for y in (-.74, .74):
            m.box((0, y, -.03), (2.26, .12, .2), edge, bevel=.03, gloss=.5)
        for x in (-.8, .8):
            m.tube([(x, .72, 0), (x, 1.9, 0)], [.035, .035], rgb("e0c48e"), 6)
        return m

    def sign(which):
        looks = {"coins": ("7a3f1d", "ffc21f"), "rush": ("12356e", "42d7ff"), "cave": ("2c2147", "b98aff"), "sky": ("2f7fd0", "ffffff")}
        m = arrow_board(*map(rgb, looks[which]))
        z = -.16
        if which == "coins":
            for x, y, r in ((-.52, -.12, .3), (.1, .14, .38), (.66, -.16, .28)):
                m.tube([(x, y, z + .04), (x, y, z - .06)], [r, r], GOLD, 20, 1.0, .25)
                m.tube([(x, y, z - .06), (x, y, z - .075)], [r * .72, r * .7], rgb("ffe58a"), 20, 1.0, .35)
        elif which == "rush":
            for i in range(3):
                x = -.62 + i * .5
                m.face([(x, .42, z), (x + .26, .42, z), (x + .62, 0, z), (x + .36, 0, z)], rgb("5df0ff"), .3, 1.0, away=(0, 0, -1))
                m.face([(x, -.42, z), (x + .26, -.42, z), (x + .62, 0, z), (x + .36, 0, z)], rgb("5df0ff"), .3, 1.0, away=(0, 0, -1))
        elif which == "cave":
            m.tube([(0, -.55, z), (0, -.55, z - .001)], [.001, .001], INK, 3)
            arc = [(.62 * math.cos(math.pi * i / 12), -.55 + .95 * math.sin(math.pi * i / 12), z) for i in range(13)]
            m.face(arc, rgb("0c0818"), 0, 0, away=(0, 0, -1))
            m.tube(arc, [.1] * 13, rgb("8d7f9e"), 7, .2)
            for x, h, c in ((-.3, .42, "5fe6ff"), (0, .62, "c56bff"), (.28, .36, "ff7be0")):
                m.crystal((x, -.56, z - .06), (x * 1.2, -.56 + h, z - .06), .1, rgb(c), 5, glow=.9)
        else:
            m.ball((-.1, -.18, z), (.62, .26, .08), WHITE, (16, 8), .1, .5)
            m.ball((.3, .02, z), (.36, .28, .08), WHITE, (14, 8), .1, .5)
            m.ball((-.22, .05, z), (.3, .24, .08), WHITE, (14, 8), .1, .5)
            m.face([(-.17, -.1, z - .12), (.17, -.1, z - .12), (.17, .22, z - .12), (-.17, .22, z - .12)], rgb("ff7a2e"), .2, .9, away=(0, 0, -1))
            m.face([(-.36, .2, z - .12), (.36, .2, z - .12), (0, .62, z - .12)], rgb("ff7a2e"), .2, .9, away=(0, 0, -1))
        return m

    def gantry():
        """Two trunks and a beam over the road, grown over with leaves. The boards hang from it."""
        m = Mesh()
        bark = rgb("7d5433")
        shade = lambda t, a: mul(bark, .75 + .4 * math.sin(a * TAU * 3) ** 2)
        for s in (-1, 1):
            m.tube([(s * 4.9, -1.2, 0), (s * 4.82, 2.6, 0), (s * 4.7, 6.5, 0)], [.3, .22, .17], shade, 10)
            for i in range(9):
                a = i * 2.4
                m.leaf((s * 4.72, 6.3, 0), (math.cos(a), .4 + .1 * (i % 3), math.sin(a)), .9, .16, .8, rgb("2f9a40"), rgb("aee35a"), 4)
        m.tube([(-5.2, 6.25, 0), (0, 6.4, 0), (5.2, 6.25, 0)], [.16, .18, .16], shade, 9)
        for i in range(14):
            x = -4.4 + i * .68
            m.leaf((x, 6.32, 0), ((-1) ** i * .4, .1, -.8), .5 + .1 * (i % 3), .1, 1.3, rgb("2f9a40"), rgb("aee35a"), 4)
        return m

    def pier():
        """A pillar that carries a road in the sky. Its top is at 0."""
        m = Mesh()
        stone = rgb("b5aa98")
        for i in range(8):
            y = -.7 - i * 1.5
            m.box((0, y, 0), (1.9 - .1 * (i % 2), 1.44, 1.5 - .08 * (i % 2)), mul(stone, .92 + .05 * (i % 3)), bevel=.1)
        m.box((0, -.05, 0), (5.6, .5, 1.9), stone, bevel=.12)
        m.hull([[(-2.4, -.3, -.7), (2.4, -.3, -.7), (.95, -1.7, -.7), (-.95, -1.7, -.7)], [(-2.4, -.3, .7), (2.4, -.3, .7), (.95, -1.7, .7), (-.95, -1.7, .7)],
                [(-2.4, -.3, -.7), (-2.4, -.3, .7), (-.95, -1.7, .7), (-.95, -1.7, -.7)], [(2.4, -.3, -.7), (2.4, -.3, .7), (.95, -1.7, .7), (.95, -1.7, -.7)]], mul(stone, .9))
        for i in range(7):
            m.leaf((-1.6 + i * .5, .1, -.9), (.2 * (-1) ** i, -.2, -.5), .9, .13, 1.5, rgb("3c9a49"), rgb("a6df70"), 5)
        return m

    def tunnel(rock, inner, light, second, seed):
        """Twelve metres of cave around the road, open at both ends."""
        rng = random.Random(seed)
        m = Mesh()
        n, long = 13, 5
        wobble = [[rng.uniform(-.28, .28) for _ in range(n)] for _ in range(long + 1)]
        wobble[-1] = wobble[0]

        def at(i, k, out):
            a = math.pi * k / (n - 1)
            r = 1 + (.24 if out else 0)
            w = wobble[i][k] * (2.4 if out else 1)
            return ((5.0 * r + w) * math.cos(a), -.9 + (6.7 * r + w) * math.sin(a) ** .8, -6 + 12 * i / long)
        for i in range(long):
            for k in range(n - 1):
                for out in (False, True):
                    q = [at(i, k, out), at(i, k + 1, out), at(i + 1, k + 1, out), at(i + 1, k, out)]
                    mid = mul(tuple(map(sum, zip(*q))), .25)
                    away = (mid[0], mid[1], 0) if out else (-mid[0], 2.0 - mid[1], 0)
                    c = mul(rock if out else inner, .8 + rng.random() * .35)
                    m.face(q[:3], c, .1, away=away)
                    m.face([q[0], q[2], q[3]], mul(c, .93), .1, away=away)
        for end in (0, long):
            for k in range(n - 1):
                m.face([at(end, k, False), at(end, k + 1, False), at(end, k + 1, True), at(end, k, True)], mul(rock, .9 + rng.random() * .35), .1, away=(0, 0, -1 if end == 0 else 1))
        for i in range(6):
            # Clusters that grow out of the ground at the foot of the walls and lean over the kerb.
            s = -1 if i % 2 else 1
            z = -5.0 + i * 1.95 + rng.uniform(-.4, .4)
            c = light if (i // 2) % 2 else second
            for k in range(5):
                a = k - 2
                root = (s * (4.95 - .12 * abs(a)), -1.1, z + a * .2)
                high = (1.0 - .2 * abs(a)) * rng.uniform(1.9, 2.7)
                tip = add(root, mul(unit((-s * (.12 + .1 * abs(a)), 1, a * .22)), high))
                m.crystal(root, tip, (.23 - .035 * abs(a)) * rng.uniform(.85, 1.15), c, 6, glow=.5)
        for i in range(4):
            x = rng.uniform(-1.8, 1.8)
            m.tube([(x, 5.95, -4.5 + i * 3), (x, 5.2, -4.5 + i * 3), (x, 4.7 - rng.random() * .5, -4.5 + i * 3)], [.34, .16, .01], inner, 6, .1, flat=True)
        return m

    def butterfly():
        m = Mesh()
        m.tube([(0, 0, -.1), (0, 0, .12)], [.02, .012], INK, 5)
        part(m, WING, lambda p: abs(p[0]) / .3)
        for s in (-1, 1):
            for tip, wide, c in (((s * .3, .02, -.16), .12, "ff9a3c"), ((s * .22, .02, .16), .1, "ffd84a")):
                m.leaf((s * .01, 0, 0), (tip[0], .05, tip[2]), math.hypot(tip[0], tip[2]), wide, 0, rgb(c), WHITE, 3, 0)
        return m

    caves = [("7a9a55", "6b5138", "35e0d0", "ff6fc4"), ("c9c2b4", "8f8aa8", "8fe3ff", "ffd36b"), ("3c5a52", "2c3f46", "58ffc8", "ff7ad0"), ("d9ecf8", "5f95c4", "9ff4ff", "b58cff"),
             ("c2603a", "7e3a2c", "ffbe55", "ff5f6e"), ("5a5570", "3f3b58", "ff9f4a", "5fe0d8"), ("6b4a96", "40296a", "62ecff", "ff7ae0"), ("3a4280", "1d2250", "ff72d2", "6be3ff")]
    out = {
        "jump1": crab(), "jump2": fallen_column(), "jump3": mossy_log(), "jump4": sliding_penguins(), "jump5": tumbleweed(), "jump6": barrel(), "jump7": low_crystals(), "jump8": meteor(),
        "block1": beach_rock(), "block2": flower_urn(), "block3": toadstool(), "block4": snowman(), "block5": cactus(), "block6": cargo(), "block7": spire(), "block8": planet(),
        "duck1": bird(rgb("f7f4ec"), rgb("f3efe4"), rgb("3c4252"), WHITE, rgb("ffa02e"), bill=.5, neck=.08),
        "duck2": bird(rgb("fdfdff"), WHITE, rgb("38456b"), WHITE, rgb("ffb33c"), bill=.42, neck=.3, tuft=True),
        "duck3": moth(),
        "duck4": bird(rgb("e9edf5"), WHITE, rgb("a9b6ca"), WHITE, rgb("5b6377"), bill=.1, big_eyes=True, size=1.05),
        "duck5": bird(rgb("7a4a2a"), rgb("6a3f24"), rgb("2f1c14"), rgb("b98352"), rgb("ffc53a"), bill=.24, size=1.08),
        "duck6": carp(rgb("ff4d3a"), rgb("fff0dc"), rgb("ffc53a")),
        "duck7": bat(rgb("5b3f86"), rgb("9a62d8"), rgb("ffe36a")),
        "duck8": saucer(),
        "bunny": bunny(), "chick": chick(), "penguin": penguin(), "dolphin": dolphin(), "koi": carp(rgb("ff7a2e"), WHITE, rgb("ffb08a"), False),
        "butterfly": butterfly(), "whale": whale(), "dragon": dragon_head(), "dragonbody": dragon_body(),
        "pot": pot(), "spring": trampoline(), "box": present(), "orb": orb(), "gantry": gantry(), "pier": pier(),
        "throw_ball": beach_ball(), "throw_rocket": rocket(), "throw_bomb": bomb(),
        **{f"sign_{k}": sign(k) for k in ("coins", "rush", "cave", "sky")},
        **{f"cave{i + 1}": tunnel(*map(rgb, c), i) for i, c in enumerate(caves)},
    }
    return out
