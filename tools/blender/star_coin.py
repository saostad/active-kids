"""Trail Dash collectible: a chunky gold coin with a raised star, rendered face-on.

    blender -b --factory-startup -P star_coin.py -- OUT.png
"""
import math
import os
import sys

import bmesh
import bpy

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from kit import light, link, material, ortho_camera, render, reset_scene  # noqa: E402

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = os.path.abspath(ARGS[0] if ARGS else "star_coin.png")
SIZE = 256


def bevelled(obj, width, segments=4):
    mod = obj.modifiers.new("bevel", "BEVEL")
    mod.width = width
    mod.segments = segments
    mod.limit_method = "ANGLE"
    for poly in obj.data.polygons:
        poly.use_smooth = True
    return obj


def coin(gold, rim):
    mesh = bpy.data.meshes.new("Coin")
    bm = bmesh.new()
    bmesh.ops.create_cone(bm, cap_ends=True, segments=64, radius1=1, radius2=1, depth=.22)
    bm.to_mesh(mesh)
    bm.free()
    body = bevelled(link(bpy.data.objects.new("Coin", mesh)), .06)
    body.rotation_euler = (math.pi / 2, 0, 0)
    body.data.materials.append(gold)
    # Raised rim and inset face.
    torus = bpy.data.meshes.new("Rim")
    bm = bmesh.new()
    segments, ring = 64, 12
    verts = []
    for i in range(segments):
        a = i / segments * 2 * math.pi
        row = []
        for k in range(ring):
            b = k / ring * 2 * math.pi
            r = .9 + .07 * math.cos(b)
            row.append(bm.verts.new((r * math.cos(a), .12 + .05 * math.sin(b), r * math.sin(a))))
        verts.append(row)
    for i in range(segments):
        for k in range(ring):
            bm.faces.new((verts[i][k], verts[(i + 1) % segments][k], verts[(i + 1) % segments][(k + 1) % ring],
                          verts[i][(k + 1) % ring]))
    bm.normal_update()
    bm.to_mesh(torus)
    bm.free()
    rim_obj = link(bpy.data.objects.new("Rim", torus))
    for poly in rim_obj.data.polygons:
        poly.use_smooth = True
    rim_obj.data.materials.append(rim)
    rim_obj.location.y = -.24
    # Five-point star, extruded toward the camera (-Y).
    star = bpy.data.meshes.new("Star")
    bm = bmesh.new()
    outline = []
    for i in range(10):
        a = math.pi / 2 + i * math.pi / 5
        r = .62 if i % 2 == 0 else .27
        outline.append(bm.verts.new((r * math.cos(a), 0, r * math.sin(a))))
    face = bm.faces.new(outline)
    ext = bmesh.ops.extrude_face_region(bm, geom=[face])
    bmesh.ops.translate(bm, verts=[v for v in ext["geom"] if isinstance(v, bmesh.types.BMVert)], vec=(0, .12, 0))
    bm.normal_update()
    bm.to_mesh(star)
    bm.free()
    star_obj = bevelled(link(bpy.data.objects.new("Star", star)), .035, 3)
    star_obj.location.y = -.23
    star_obj.data.materials.append(rim)


def main():
    scene = reset_scene(SIZE, SIZE, samples=64)
    world = scene.world.node_tree.nodes["Background"]
    world.inputs[0].default_value = (.32, .22, .12, 1)
    world.inputs[1].default_value = .7
    scene.view_settings.exposure = -.2
    gold = material("Gold", (1, .55, .08), .32)
    gold.node_tree.nodes["Principled BSDF"].inputs["Metallic"].default_value = 1
    shine = material("GoldBright", (1, .78, .25), .15)
    shine.node_tree.nodes["Principled BSDF"].inputs["Metallic"].default_value = 1
    coin(gold, shine)
    light("Key", "AREA", (2.5, -3, 3.5), (45, 0, 35), 420, (1, .95, .85), 1.5)
    light("Fill", "AREA", (-3, -3, -1), (100, 0, -45), 90, (1, .8, .55), 2)
    light("Top", "AREA", (0, -1, 4), (15, 0, 0), 200, (1, 1, 1), 2)
    ortho_camera(scene, 2.25, (0, 0, 0), yaw=-12, tilt=8)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    render(scene, OUT)


main()
