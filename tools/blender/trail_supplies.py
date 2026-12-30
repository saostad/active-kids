"""Original relay crates and live ordnance for both Trail Dash renderers. Rebuild from the project root with
python3 -B tools/blender/trail_supplies.py. Preserve the existing rig and every other mesh."""
import math


def armed_bomb(Mesh, rgb):
    """The lit, hazardous version only. The pocket icon keeps the unarmed toy."""
    m = Mesh()
    ink, coal, ember, gold = map(rgb, ("100d22", "25263b", "ff3014", "ffb719"))
    m.ball((0, .54, 0), .55, coal, (24, 16), .8)
    m.tube([(0, .44, 0), (0, .59, 0)], [.552, .557], ember, 24, .36, .56)
    m.tube([(0, 1.04, 0), (0, 1.17, 0)], [.22, .18], ink, 12, .8)
    m.tube([(0, 1.10, 0), (0, 1.15, 0)], [.211, .20], gold, 12, .55, .7)
    m.tube([(0, 1.15, 0), (.02, 1.30, 0), (.16, 1.44, 0), (.35, 1.44, 0)],
           [.065, .05, .047, .044], gold, 8, .26, .4)
    for i in range(10):
        a = math.tau * i / 10
        length = .29 if i % 2 else .21
        m.tube([(.35, 1.44, 0), (.35 + length * math.cos(a), 1.44 + length * math.sin(a), .04)],
               [.081, .003], ember if i % 2 else gold, 5, .1, 1.)
    m.ball((.35, 1.44, 0), .116, rgb("fffca6"), (10, 6), .1, 1.)
    # Forward and rear faces remain readable in both flight directions.
    for d in (-1, 1):
        for r, z, color, glow in ((.655, .555, ink, 0.), (.595, .565, ember, .75), (.443, .575, rgb("fff2ac"), .9)):
            m.face([(0, .427 + 1.1*r, d*z), (d*r, .427 - .55*r, d*z),
                    (-d*r, .427 - .55*r, d*z)], color, gloss=.08, glow=glow, away=(0, 0, d))
        m.box((0, .578, .595*d), (.132, .345, .035), ink, bevel=.012, gloss=0.)
        m.ball((0, .293, .595*d), (.081, .081, .028), ink, (8, 6), .0)
    return m


def build(Mesh, rgb):
    models = {"throw_bomb": armed_bomb(Mesh, rgb)}
    for i, (enamel, light) in enumerate((("175fd6", "5fffe1"), ("2644b7", "78efff"), ("008481", "69ffaa"))):
        m = Mesh()
        models[f"relay_{i}"] = m
        ink, rim, pearl = map(rgb, ("0b2447", light, "fffceb"))
        case = rgb(enamel)
        m.box((0, 0, 0), (1.24, 1.23, .93), ink, bevel=.17, gloss=.85)
        m.box((0, 0, 0), (1.32, 1.14, .83), case, bevel=.13, gloss=.74, glow=.14)
        for d in (-1, 1):
            m.box((0, .545*d, 0), (1.26, .115, .89), rim, bevel=.044, gloss=.9, glow=.58)
            m.box((.607*d, 0, 0), (.126, .98, .93), rim, bevel=.052, gloss=.96, glow=.48)
            for v in (-1, 1):
                m.box((.55*d, .524*v, 0), (.25, .22, .99), ink, bevel=.078, gloss=.88)
                m.box((.55*d, .524*v, -.503), (.151, .1, .044), rim, bevel=.016, glow=.92)
        # A raised, continuous curved question mark, with a dark seat behind the lettering.
        m.box((0, 0, -.45), (1.08, .993, .082), case, bevel=.035, gloss=.33, glow=.12)
        for z, radius, color, power in ((-.492, .123, ink, 0.), (-.575, .078, pearl, .85)):
            points = []
            for j in range(13):
                a = math.pi - j * math.pi * 1.23 / 12
                points.append((.202*math.cos(a), .162 + .168*math.sin(a), z))
            points.extend([(.032, -.048, z), (0, -.101, z), (0, -.138, z)])
            m.tube(points, [radius] * len(points), color, 8, .35, power)
            m.ball((0, -.336, z), (radius*1.18, radius*1.18, radius), color, (10, 6), .36, power)
        # A raised mint tab is also used on the inventory. Keep the mystery
        # mark unobstructed and put the plus across the corner silhouette.
        m.box((.53, .49, -.52), (.595, .595, .11), ink, bevel=.052, gloss=.34)
        m.box((.53, .49, -.579), (.51, .51, .10), rgb("05a75c"), bevel=.047, glow=.5)
        for w, h in ((.386, .118), (.118, .386)):
            m.box((.53, .49, -.636), (w, h, .044), pearl, bevel=.018, glow=1.)
    return models


if __name__ == "__main__":
    import struct
    import tempfile
    from pathlib import Path
    from trail_world import Mesh, rgb, write
    from trail_rail import read_world

    target = Path(__file__).resolve().parents[2]/"app/src/main/assets/trail_dash/world.bin"
    rows, poses = read_world(target.read_bytes())
    with tempfile.TemporaryDirectory() as tmp:
        batch = Path(tmp) / "supplies.bin"
        write(batch, build(Mesh, rgb), [])
        added, _ = read_world(batch.read_bytes())
        rows.update(added)
    target.write_bytes(b"TRW1" + struct.pack("<I", len(rows)) + b"".join(rows.values()) + poses)
