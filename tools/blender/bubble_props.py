"""Bubble Pop sprites: six tinted soap bubbles, a golden star bubble, a rainbow 2x bubble and a spiky sea-urchin bubble,
in the same glowing soap-film style as the Bubble Pop menu card.

    blender -b --factory-startup -P bubble_props.py -- OUT_DIR [--only NAME]
"""
import math
import os
import sys

import bmesh
import bpy

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from kit import blob, finish, light, link, material, ortho_camera, render, reset_scene, use_outline  # noqa: E402

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = os.path.abspath(ARGS[0] if ARGS else "bubble_props")
ONLY = ARGS[ARGS.index("--only") + 1] if "--only" in ARGS else None

# Palette.bubble() colours in the app (sRGB 0-255), so sprites match the HUD and pop rings.
TINTS = [(96, 165, 250), (167, 139, 250), (244, 114, 182), (52, 211, 153), (251, 191, 36), (248, 113, 113)]


def linear(rgb):
    return tuple((c / 255) ** 2.2 for c in rgb)


def lights():
    # Round lamps, so the glossy film reflects soft round highlights rather than square windows.
    for obj in (light("Key", "AREA", (2.5, -3, 4), (45, 0, 35), 420, (1, .97, .92), 3),
                light("Fill", "AREA", (-3, -2.5, 1.5), (75, 0, -55), 140, (.75, .9, 1), 3),
                light("Rim", "AREA", (-1, 3, 3), (-50, 0, 180), 260, (.85, .95, 1), 3)):
        obj.data.shape = "DISK"


def film_material(name, tint, rainbow=False, body=.22, glow=2.6):
    """Thin soap film: see-through in the middle ([body] alpha), a bright glowing rim at grazing angles."""
    film = material(name, tint, .05)
    film.use_backface_culling = True  # only the front shell, so the far side's seam doesn't show through
    nodes, links = film.node_tree.nodes, film.node_tree.links
    bsdf = nodes["Principled BSDF"]
    bsdf.inputs["Coat Weight"].default_value = 1
    facing = nodes.new("ShaderNodeLayerWeight")
    facing.inputs["Blend"].default_value = .5
    rim = nodes.new("ShaderNodeMath")
    rim.operation = "POWER"
    rim.inputs[1].default_value = 2.0
    links.new(facing.outputs["Facing"], rim.inputs[0])
    alpha = nodes.new("ShaderNodeMapRange")
    alpha.inputs["To Min"].default_value = body
    alpha.inputs["To Max"].default_value = .97
    links.new(rim.outputs[0], alpha.inputs["Value"])
    links.new(alpha.outputs["Result"], bsdf.inputs["Alpha"])
    shine = nodes.new("ShaderNodeMath")
    shine.operation = "MULTIPLY_ADD"  # rim * glow + a faint glow across the whole film, so the middle isn't muddy
    shine.inputs[1].default_value = glow
    shine.inputs[2].default_value = .35
    links.new(rim.outputs[0], shine.inputs[0])
    links.new(shine.outputs[0], bsdf.inputs["Emission Strength"])
    if rainbow:
        # Hue sweeps around the rim like oil on water.
        ramp = nodes.new("ShaderNodeValToRGB")
        stops = [(0, (1, .2, .5)), (.25, (1, .8, .1)), (.5, (.2, 1, .45)), (.75, (.25, .55, 1)), (1, (.8, .3, 1))]
        ramp.color_ramp.elements[0].position, ramp.color_ramp.elements[0].color = 0, (*stops[0][1], 1)
        ramp.color_ramp.elements[1].position, ramp.color_ramp.elements[1].color = 1, (*stops[-1][1], 1)
        for pos, col in stops[1:-1]:
            el = ramp.color_ramp.elements.new(pos)
            el.color = (*col, 1)
        coord = nodes.new("ShaderNodeTexCoord")
        sep = nodes.new("ShaderNodeSeparateXYZ")
        links.new(coord.outputs["Normal"], sep.inputs[0])
        angle = nodes.new("ShaderNodeMath")
        angle.operation = "ARCTAN2"
        links.new(sep.outputs["Z"], angle.inputs[0])
        links.new(sep.outputs["X"], angle.inputs[1])
        norm = nodes.new("ShaderNodeMapRange")
        norm.inputs["From Min"].default_value = -math.pi
        norm.inputs["From Max"].default_value = math.pi
        links.new(angle.outputs[0], norm.inputs["Value"])
        links.new(norm.outputs["Result"], ramp.inputs["Fac"])
        links.new(ramp.outputs["Color"], bsdf.inputs["Emission Color"])
        links.new(ramp.outputs["Color"], bsdf.inputs["Base Color"])
    else:
        bsdf.inputs["Emission Color"].default_value = (*(c * .8 + .2 for c in tint), 1)
    film.surface_render_method = "BLENDED"
    return film


def glints(radius=1.0):
    shine = material("Shine", (1, 1, 1), .1, (1, 1, 1))
    blob("Glint", (-radius * .42, -radius, radius * .44), (radius * .2, radius * .05, radius * .13), shine, None, outline=0)
    blob("Glint2", (-radius * .16, -radius * .98, radius * .66), (radius * .07, radius * .03, radius * .05), shine, None, outline=0)
    blob("Glint3", (radius * .5, -radius * .9, -radius * .5), (radius * .09, radius * .03, radius * .05), shine, None, outline=0)


def star_points(outer, inner, n=5):
    pts = []
    for i in range(n * 2):
        a = math.pi / 2 + i * math.pi / n
        rad = outer if i % 2 == 0 else inner
        pts.append((rad * math.cos(a), rad * math.sin(a)))
    return pts


def extruded(name, outline_pts, depth, mat, bevel, y=0.0, outline=.02):
    mesh = bpy.data.meshes.new(name)
    bm = bmesh.new()
    verts = [bm.verts.new((x, depth / 2, z)) for x, z in reversed(outline_pts)]
    face = bm.faces.new(verts)
    ext = bmesh.ops.extrude_face_region(bm, geom=[face])
    bmesh.ops.translate(bm, verts=[v for v in ext["geom"] if isinstance(v, bmesh.types.BMVert)], vec=(0, -depth, 0))
    bmesh.ops.recalc_face_normals(bm, faces=bm.faces)
    bm.to_mesh(mesh)
    bm.free()
    obj = link(bpy.data.objects.new(name, mesh))
    obj.location.y = y
    mod = obj.modifiers.new("bevel", "BEVEL")
    mod.width = bevel
    mod.segments = 6
    mod.limit_method = "NONE"
    bpy.context.view_layer.update()
    return finish(obj, mat, None, outline)


def scene_for(name):
    scene = reset_scene(256, 256, samples=64)
    scene.view_settings.exposure = -.15
    return scene


def shoot(scene, name, scale=2.5):
    lights()
    ortho_camera(scene, scale, (0, 0, 0), yaw=0, tilt=0)
    render(scene, os.path.join(OUT, f"{name}.png"))


def render_tinted(index):
    name = f"bubble_{index}"
    scene = scene_for(name)
    tint = linear(TINTS[index])
    blob("Bubble", (0, 0, 0), (1, 1, 1), film_material("Film", tint), None, outline=0, segments=(64, 40))
    glints()
    shoot(scene, name)


def render_rainbow():
    scene = scene_for("bubble_rainbow")
    blob("Bubble", (0, 0, 0), (1, 1, 1), film_material("Film", (.6, .5, 1), rainbow=True, body=.42, glow=4.2), None, outline=0,
         segments=(64, 40))
    glints()
    shoot(scene, "bubble_rainbow")


def render_gold():
    scene = scene_for("bubble_gold")
    use_outline()
    # A gold-tinted film, denser than the plain bubbles so it reads as treasure, with a glowing star inside.
    blob("Bubble", (0, 0, 0), (1, 1, 1), film_material("Film", linear((250, 204, 21)), body=.5, glow=3.4), None, outline=0,
         segments=(64, 40))
    star = material("Star", (1, .97, .82), .3, (1, .9, .5))
    star.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"].default_value = .8
    extruded("Star", star_points(.56, .25), .14, star, .03, y=-.2, outline=.02)
    glints()
    shoot(scene, "bubble_gold")


def render_spiky():
    scene = scene_for("bubble_spiky")
    use_outline()
    body = material("Urchin", (.55, .04, .1), .45)
    tip = material("Tip", (1, .45, .6), .4, (1, .3, .5))
    tip.node_tree.nodes["Principled BSDF"].inputs["Emission Strength"].default_value = 1.2
    blob("Core", (0, 0, 0), (.72, .72, .72), body, None, outline=.03, segments=(48, 32))
    # Spikes spread evenly over the sphere (golden-angle spiral), each a cone pointing outward.
    count = 46
    for i in range(count):
        z = 1 - 2 * (i + .5) / count
        ring = math.sqrt(1 - z * z)
        a = i * math.pi * (3 - math.sqrt(5))
        d = (ring * math.cos(a), ring * math.sin(a), z)
        mesh = bpy.data.meshes.new(f"Spike{i}")
        bm = bmesh.new()
        bmesh.ops.create_cone(bm, cap_ends=True, segments=10, radius1=.13, radius2=0, depth=.42)
        bm.to_mesh(mesh)
        bm.free()
        spike = link(bpy.data.objects.new(f"Spike{i}", mesh))
        spike.location = tuple(c * .82 for c in d)
        spike.rotation_mode = "QUATERNION"
        from mathutils import Vector
        spike.rotation_quaternion = Vector((0, 0, 1)).rotation_difference(Vector(d))
        bpy.context.view_layer.update()
        finish(spike, tip if i % 3 == 0 else body, None, .015)
    # Two angry eyes so kids read it as "don't touch".
    white = material("EyeWhite", (1, 1, 1), .3)
    ink = material("Ink", (.03, .02, .02), .3)
    for x in (-.24, .24):
        blob("Eye", (x, -.66, .1), (.15, .06, .17), white, None, outline=.01)
        blob("Pupil", (x * .9, -.72, .06), (.07, .03, .08), ink, None, outline=0)
        brow = blob("Brow", (x, -.68, .32), (.17, .04, .04), ink, None, outline=0)
        brow.rotation_euler = (0, math.radians(-24 if x < 0 else 24), 0)
    shoot(scene, "bubble_spiky", scale=2.9)


def main():
    os.makedirs(OUT, exist_ok=True)
    for i in range(len(TINTS)):
        if ONLY in (None, f"bubble_{i}"):
            render_tinted(i)
    if ONLY in (None, "bubble_rainbow"):
        render_rainbow()
    if ONLY in (None, "bubble_gold"):
        render_gold()
    if ONLY in (None, "bubble_spiky"):
        render_spiky()


if __name__ == "__main__":
    main()
