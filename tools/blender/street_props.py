"""Zombie Street props: a cartoon shotgun shell for the ammo HUD, a supply crate topped with shells,
and the heart and shield bonus pickups.

    blender -b --factory-startup -P street_props.py -- OUT_DIR [--only shell|crate|heart|shield]
"""
import math
import os
import sys

import bmesh
import bpy

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from kit import box, finish, light, link, material, ortho_camera, render, reset_scene, use_outline  # noqa: E402

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = os.path.abspath(ARGS[0] if ARGS else "street_props")
ONLY = ARGS[ARGS.index("--only") + 1] if "--only" in ARGS else None


def cylinder(name, center, radius, depth, mat, rotation=(0, 0, 0), bevel=.03, outline=.02, segments=40):
    mesh = bpy.data.meshes.new(name)
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=segments, radius1=radius, radius2=radius, depth=depth)
    bm.to_mesh(mesh)
    bm.free()
    obj = link(bpy.data.objects.new(name, mesh))
    obj.location = center
    obj.rotation_euler = rotation
    mod = obj.modifiers.new("bevel", "BEVEL")
    mod.width = bevel
    mod.segments = 4
    mod.limit_method = "ANGLE"
    bpy.context.view_layer.update()
    return finish(obj, mat, None, outline)


def materials():
    brass = material("Brass", (1, .68, .2), .28)
    brass.node_tree.nodes["Principled BSDF"].inputs["Metallic"].default_value = 1
    return {
        "hull": material("Hull", (.92, .12, .1), .38),
        "crimp": material("Crimp", (.62, .06, .06), .5),
        "brass": brass,
        "primer": material("Primer", (.8, .82, .85), .3),
    }


def shell(m, center=(0, 0, 0), rotation=(0, 0, 0), scale=1.0):
    """An upright shell: brass head at the bottom, red hull, folded crimp on top. Height is 1.6 * scale."""
    parent = bpy.data.objects.new("Shell", None)
    link(parent)
    parts = [
        cylinder("Head", (0, 0, .22), .34, .44, m["brass"], bevel=.04),
        cylinder("Rim", (0, 0, .03), .37, .06, m["brass"], bevel=.02),
        cylinder("Hull", (0, 0, .95), .31, 1.1, m["hull"], bevel=.05),
        cylinder("Crimp", (0, 0, 1.53), .27, .08, m["crimp"], bevel=.035),
        cylinder("Primer", (0, 0, -.005), .1, .02, m["primer"], bevel=.005, outline=0),
    ]
    for k in range(3):
        parts.append(cylinder(f"Rib{k}", (0, 0, .62 + k * .07), .315, .018, m["crimp"], bevel=.004, outline=0))
    for part in parts:
        part.parent = parent
    parent.scale = (scale,) * 3
    parent.rotation_euler = rotation
    parent.location = center
    return parent


def lights():
    light("Key", "AREA", (2.5, -3, 4), (45, 0, 35), 480, (1, .96, .9), 3)
    light("Fill", "AREA", (-3, -2.5, 1.5), (75, 0, -55), 150, (.75, .9, 1), 3)
    light("Rim", "AREA", (-1, 3, 3), (-50, 0, 180), 220, (.7, 1, .95), 3)


def render_shell():
    scene = reset_scene(144, 256, samples=64)
    scene.view_settings.exposure = -.1
    use_outline()
    shell(materials(), rotation=(0, math.radians(-8), 0))
    lights()
    ortho_camera(scene, 2.05, (0, 0, .8), yaw=-15, tilt=6)
    render(scene, os.path.join(OUT, "shell.png"))


def render_crate():
    scene = reset_scene(256, 256, samples=64)
    scene.view_settings.exposure = -.1
    use_outline()
    m = materials()
    wood = material("Wood", (.36, .45, .2), .7)
    plank = material("Plank", (.24, .31, .13), .75)
    metal = material("Metal", (.55, .58, .6), .35)
    metal.node_tree.nodes["Principled BSDF"].inputs["Metallic"].default_value = 1
    label = material("Label", (1, .82, .18), .5)
    ink = material("Ink", (.08, .09, .08), .6)
    box("Crate", (0, 0, .5), (1.6, 1.0, 1.0), wood, None, bevel=.05)
    for z in (.18, .5, .82):
        box("Seam", (0, -.505, z + .16), (1.5, .02, .025), plank, None, bevel=.005, outline=0)
    for x in (-.8, .8):
        for y in (-.5, .5):
            box("Corner", (x, y, .5), (.12, .12, 1.04), metal, None, bevel=.03, outline=.015)
    box("Label", (0, -.515, .5), (.78, .03, .44), label, None, bevel=.02, outline=.012)
    # Stencilled AMMO lettering on the label.
    text = bpy.data.curves.new("Stencil", "FONT")
    text.body = "AMMO"
    text.align_x = "CENTER"
    text.align_y = "CENTER"
    text.size = .25
    text.extrude = .012
    stencil = link(bpy.data.objects.new("Stencil", text))
    stencil.location = (0, -.535, .5)
    stencil.rotation_euler = (math.pi / 2, 0, 0)
    stencil.data.materials.append(ink)
    # Three shells lying on the lid, pointing at the camera side.
    for i, x in enumerate((-.42, 0, .42)):
        shell(m, (x, .42, 1.18), rotation=(math.radians(90), 0, math.radians(8 - i * 8)), scale=.5)
    lights()
    ortho_camera(scene, 2.3, (0, 0, .72), yaw=-18, tilt=18)
    render(scene, os.path.join(OUT, "crate.png"))


def extruded(name, outline_pts, depth, mat, bevel, outline=.03):
    """A puffy badge: a flat outline extruded toward the camera (-Y) and rounded off with a bevel."""
    mesh = bpy.data.meshes.new(name)
    bm = bmesh.new()
    verts = [bm.verts.new((x, depth / 2, z)) for x, z in outline_pts]
    face = bm.faces.new(verts)
    ext = bmesh.ops.extrude_face_region(bm, geom=[face])
    bmesh.ops.translate(bm, verts=[v for v in ext["geom"] if isinstance(v, bmesh.types.BMVert)], vec=(0, -depth, 0))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(mesh)
    bm.free()
    obj = link(bpy.data.objects.new(name, mesh))
    mod = obj.modifiers.new("bevel", "BEVEL")
    mod.width = bevel
    mod.segments = 8
    mod.limit_method = "NONE"
    bpy.context.view_layer.update()
    return finish(obj, mat, None, outline)


def render_heart():
    scene = reset_scene(256, 256, samples=64)
    scene.view_settings.exposure = -.1
    use_outline()
    red = material("HeartRed", (1, .02, .1), .22)
    shine = material("HeartShine", (1, 1, 1), .1, (1, 1, 1))
    # Metaballs melt the two lobes and the tapering point into one puffy, cartoon heart.
    meta = bpy.data.metaballs.new("Heart")
    meta.resolution = .03
    meta.render_resolution = .03
    for x, z, radius in ((-.46, .32, .6), (.46, .32, .6), (0, -.1, .5), (-.4, -.06, .46), (.4, -.06, .46),
                         (-.3, -.34, .4), (.3, -.34, .4), (-.15, -.58, .34), (.15, -.58, .34), (0, -.72, .3)):
        ball = meta.elements.new()
        ball.co = (x, 0, z)
        ball.radius = radius
    holder = link(bpy.data.objects.new("HeartMeta", meta))
    holder.scale = (1, .55, 1)
    bpy.context.view_layer.update()
    deps = bpy.context.evaluated_depsgraph_get()
    mesh = bpy.data.meshes.new_from_object(holder.evaluated_get(deps))
    bpy.data.objects.remove(holder)
    heart = link(bpy.data.objects.new("Heart", mesh))
    heart.scale = (1, .55, 1)
    finish(heart, red, None, .03)
    from kit import blob
    blob("Glint", (-.5, -.36, .5), (.13, .04, .08), shine, None, outline=0)
    blob("Glint2", (-.32, -.37, .64), (.05, .02, .04), shine, None, outline=0)
    lights()
    ortho_camera(scene, 2.6, (0, 0, -.12), yaw=-14, tilt=6)
    render(scene, os.path.join(OUT, "heart.png"))


def render_shield():
    scene = reset_scene(256, 256, samples=64)
    scene.view_settings.exposure = -.1
    use_outline()
    blue = material("ShieldBlue", (.12, .5, 1), .3)
    gold = material("ShieldGold", (1, .78, .18), .35)
    star_mat = material("ShieldStar", (1, .86, .22), .3)

    def crest(scale):
        # Classic heater-shield outline: flat top with rounded shoulders, sides curving to a point.
        pts = []
        for i in range(17):
            a = math.pi * i / 16
            pts.append((-.82 + .82 * (1 - math.cos(a)), .62 + .18 * math.sin(a)))
        pts = [(x, z) for x, z in pts]
        # Sides bulge outward before tapering to the point.
        for i in range(1, 25):
            t = i / 24
            pts.append((.82 * math.cos(t * math.pi / 2) ** .8, .62 - 1.62 * t))
        for i in range(23, 0, -1):
            t = i / 24
            pts.append((-.82 * math.cos(t * math.pi / 2) ** .8, .62 - 1.62 * t))
        return [(x * scale, z * scale + .1) for x, z in reversed(pts)]

    extruded("Rim", crest(1.0), .26, gold, .07)
    face = extruded("Face", crest(.84), .22, blue, .05, outline=0)
    face.location.y = -.06
    star = []
    for i in range(10):
        a = math.pi / 2 + i * math.pi / 5
        rad = .44 if i % 2 == 0 else .19
        star.append((rad * math.cos(a), .02 + rad * math.sin(a)))
    emblem = extruded("Star", list(reversed(star)), .1, star_mat, .03, outline=.015)
    emblem.location.y = -.2
    lights()
    ortho_camera(scene, 2.25, (0, 0, -.05), yaw=-14, tilt=6)
    render(scene, os.path.join(OUT, "shield.png"))


def main():
    os.makedirs(OUT, exist_ok=True)
    if ONLY in (None, "shell"):
        render_shell()
    if ONLY in (None, "crate"):
        render_crate()
    if ONLY in (None, "heart"):
        render_heart()
    if ONLY in (None, "shield"):
        render_shield()


if __name__ == "__main__":
    main()
