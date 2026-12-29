"""Original relay crates for both Trail Dash renderers. Rebuild from the project root with
python3 -B tools/blender/trail_supplies.py. Preserve the existing rig and every other mesh."""
import math


def build(Mesh, rgb):
    models = {}
    for i, (enamel, light) in enumerate((("3279e1", "6ffff0"), ("9038c7", "ffa949"), ("cc3c67", "ffe668"))):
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
