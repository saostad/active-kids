"""Zombie Street walker sprite renderer.

Builds a kid-friendly cartoon zombie from jointed primitives, poses it per frame and renders
transparent PNGs. Run through render_zombie_walker.sh, which packs the frames into the game's sheet.

    blender -b --factory-startup -P zombie_walker.py -- OUT_DIR [--still COSTUME | --only COSTUME]
"""
import math
import os
import sys

import bmesh
import bpy
from mathutils import Vector

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = os.path.abspath(ARGS[0] if ARGS else "zombie_frames")
STILL = int(ARGS[ARGS.index("--still") + 1]) if "--still" in ARGS else None
ONLY = int(ARGS[ARGS.index("--only") + 1]) if "--only" in ARGS else None
FRAME_W, FRAME_H = 180, 270
WALK_FRAMES = 12
STAGGER_FRAMES = 4
DEFEAT_FRAMES = 6

# skin, shirt, pants, shoes, hair, hair style, accent
COSTUMES = [
    ((.47, .66, .34), (.62, .16, .13), (.20, .30, .52), (.18, .13, .10), (.55, .55, .52), "spikes", (.90, .78, .40)),
    ((.52, .70, .40), (.86, .44, .12), (.30, .26, .22), (.22, .22, .24), (.80, .74, .70), "bandage", (.95, .92, .85)),
    ((.43, .62, .40), (.42, .24, .60), (.33, .24, .16), (.12, .10, .10), (.08, .07, .07), "messy", (.80, .80, .30)),
    ((.55, .68, .45), (.25, .45, .72), (.42, .42, .46), (.30, .20, .25), (.93, .93, .90), "bun", (.85, .35, .45)),
    ((.48, .64, .36), (.12, .55, .52), (.24, .22, .40), (.35, .20, .10), (.48, .30, .16), "bowl", (.95, .95, .95)),
    ((.50, .67, .42), (.85, .40, .62), (.42, .20, .36), (.70, .25, .45), (.96, .85, .52), "bow", (.78, .38, .78)),
]


def reset_scene():
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.render.engine = "BLENDER_EEVEE"
    scene.render.film_transparent = True
    scene.render.resolution_x, scene.render.resolution_y = FRAME_W * 2, FRAME_H * 2
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.view_settings.view_transform = "Standard"
    scene.eevee.taa_render_samples = 32
    world = bpy.data.worlds.new("World")
    world.use_nodes = True
    world.node_tree.nodes["Background"].inputs[0].default_value = (.05, .07, .12, 1)
    world.node_tree.nodes["Background"].inputs[1].default_value = .6
    scene.world = world
    return scene


def material(name, color, rough=.65, emission=None, outline=False):
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    bsdf = mat.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Base Color"].default_value = (*color, 1)
    bsdf.inputs["Roughness"].default_value = rough
    if emission:
        bsdf.inputs["Emission Color"].default_value = (*emission, 1)
        bsdf.inputs["Emission Strength"].default_value = 3.0
    if outline:
        mat.use_backface_culling = True
        bsdf.inputs["Base Color"].default_value = (.03, .03, .04, 1)
        bsdf.inputs["Roughness"].default_value = 1
        bsdf.inputs["Specular IOR Level"].default_value = 0
    return mat


OUTLINE = None


def finish(obj, mat, parent, outline=.02, smooth=True):
    obj.data.materials.append(mat)
    if OUTLINE and outline:
        obj.data.materials.append(OUTLINE)
        shell = obj.modifiers.new("outline", "SOLIDIFY")
        shell.thickness = outline
        shell.offset = 1
        shell.use_flip_normals = True
        shell.material_offset = 1
    if smooth:
        for poly in obj.data.polygons:
            poly.use_smooth = True
    if parent:
        world = obj.matrix_world.copy()
        obj.parent = parent
        obj.matrix_world = world
    return obj


def link(obj):
    bpy.context.scene.collection.objects.link(obj)
    return obj


def capsule(name, a, b, radius, mat, parent, squash=(1, 1), outline=.02):
    """A capsule from point a to b, with optional cross-section squash (x, y)."""
    a, b = Vector(a), Vector(b)
    length = (b - a).length
    mesh = bpy.data.meshes.new(name)
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=24, v_segments=16, radius=radius)
    for v in bm.verts:
        v.co.x *= squash[0]
        v.co.y *= squash[1]
        v.co.z += length / 2 if v.co.z > 0 else -length / 2 if v.co.z < 0 else 0
    bm.to_mesh(mesh)
    bm.free()
    obj = link(bpy.data.objects.new(name, mesh))
    obj.location = (a + b) / 2
    obj.rotation_mode = "QUATERNION"
    obj.rotation_quaternion = Vector((0, 0, 1)).rotation_difference((b - a).normalized())
    bpy.context.view_layer.update()
    return finish(obj, mat, parent, outline)


def blob(name, center, size, mat, parent, outline=.02, segments=(24, 16)):
    mesh = bpy.data.meshes.new(name)
    bm = bmesh.new()
    bmesh.ops.create_uvsphere(bm, u_segments=segments[0], v_segments=segments[1], radius=1)
    bm.to_mesh(mesh)
    bm.free()
    obj = link(bpy.data.objects.new(name, mesh))
    obj.location = center
    obj.scale = size
    bpy.context.view_layer.update()
    return finish(obj, mat, parent, outline / max(size) if outline else 0)


def box(name, center, size, mat, parent, bevel=.08, outline=.02):
    mesh = bpy.data.meshes.new(name)
    bm = bmesh.new()
    bmesh.ops.create_cube(bm, size=1)
    for v in bm.verts:
        v.co.x *= size[0]
        v.co.y *= size[1]
        v.co.z *= size[2]
    bm.to_mesh(mesh)
    bm.free()
    obj = link(bpy.data.objects.new(name, mesh))
    obj.location = center
    mod = obj.modifiers.new("bevel", "BEVEL")
    mod.width = bevel
    mod.segments = 5
    mod.limit_method = "NONE"
    bpy.context.view_layer.update()
    obj = finish(obj, mat, parent, outline)
    # Bevel before the outline shell so the shell follows the rounded edges.
    if obj.modifiers.get("outline"):
        bpy.ops.object.select_all(action="DESELECT")
    obj.modifiers.move(obj.modifiers.find("bevel"), 0)
    return obj


def joint(name, location, parent=None):
    empty = link(bpy.data.objects.new(name, None))
    empty.location = location
    empty.rotation_mode = "XYZ"
    if parent:
        empty.parent = parent
        empty.location = Vector(location) - parent.matrix_world.translation
    bpy.context.view_layer.update()
    return empty


def build(costume):
    global OUTLINE
    skin_c, shirt_c, pants_c, shoe_c, hair_c, hair_style, accent_c = COSTUMES[costume]
    OUTLINE = material("Outline", (0, 0, 0), outline=True)
    skin = material("Skin", skin_c, .55)
    skin_dark = material("SkinDark", tuple(c * .62 for c in skin_c), .7)
    shirt = material("Shirt", shirt_c, .8)
    shirt_dark = material("ShirtDark", tuple(c * .55 for c in shirt_c), .85)
    pants = material("Pants", pants_c, .85)
    shoe = material("Shoe", shoe_c, .5)
    hair = material("Hair", hair_c, .7)
    accent = material("Accent", accent_c, .6)
    eye_white = material("EyeWhite", (.93, .95, .85), .25)
    pupil = material("Pupil", (.9, .85, .2), .3, emission=(1, .82, .15))
    mouth = material("Mouth", (.12, .03, .04), .6)
    tooth = material("Tooth", (.95, .93, .80), .4)

    hips = joint("hips", (0, 0, .86))
    chest = joint("chest", (0, 0, 1.02), hips)
    neck = joint("neck", (0, 0, 1.32), chest)
    joints = {"hips": hips, "chest": chest, "neck": neck}

    # Legs
    for side, name in ((-1, "L"), (1, "R")):
        thigh = joint(f"thigh.{name}", (side * .12, 0, .84), hips)
        knee = joint(f"knee.{name}", (side * .13, 0, .47), thigh)
        capsule(f"Thigh.{name}", (side * .12, 0, .84), (side * .13, 0, .47), .095, pants, thigh)
        capsule(f"Shin.{name}", (side * .13, 0, .47), (side * .135, .01, .13), .08, pants, knee)
        capsule(f"Ankle.{name}", (side * .135, .01, .2), (side * .135, .01, .1), .055, skin, knee)
        box(f"Shoe.{name}", (side * .14, -.06, .055), (.16, .30, .11), shoe, knee, bevel=.05)
        joints[f"thigh.{name}"], joints[f"knee.{name}"] = thigh, knee
    box("Pelvis", (0, 0, .86), (.42, .27, .2), pants, hips, bevel=.08)

    # Torso and shirt details
    box("Torso", (0, 0, 1.12), (.50, .30, .42), shirt, chest, bevel=.12)
    box("Belly", (0, -.02, .97), (.44, .27, .16), shirt, chest, bevel=.07, outline=0)
    blob("Tear1", (.11, -.155, 1.0), (.07, .012, .05), skin, chest, outline=0)
    blob("Tear2", (-.13, -.155, 1.16), (.05, .012, .07), shirt_dark, chest, outline=0)
    box("Patch", (-.12, -.157, 1.0), (.10, .01, .09), accent, chest, bevel=.01, outline=0)
    capsule("Collar", (-.12, -.11, 1.31), (.12, -.11, 1.31), .035, shirt_dark, chest, outline=0)

    # Arms reach forward towards the player
    for side, name in ((-1, "L"), (1, "R")):
        shoulder = joint(f"shoulder.{name}", (side * .29, 0, 1.25), chest)
        elbow = joint(f"elbow.{name}", (side * .36, -.24, 1.2), shoulder)
        capsule(f"Sleeve.{name}", (side * .27, 0, 1.26), (side * .35, -.21, 1.21), .085, shirt, shoulder)
        capsule(f"SleeveCuff.{name}", (side * .35, -.2, 1.21), (side * .36, -.25, 1.2), .07, shirt_dark, shoulder, outline=0)
        capsule(f"Forearm.{name}", (side * .36, -.24, 1.2), (side * .42, -.5, 1.2), .062, skin, elbow)
        blob(f"Hand.{name}", (side * .43, -.56, 1.2), (.09, .075, .055), skin, elbow)
        for f in range(4):
            x = side * (.37 + f * .04)
            capsule(f"Finger{f}.{name}", (x, -.6, 1.2), (x + side * f * .006, -.67, 1.15),
                    .019, skin, elbow, outline=.008)
        capsule(f"Thumb.{name}", (side * .35, -.55, 1.23), (side * .32, -.61, 1.25), .021, skin, elbow, outline=.008)
        joints[f"shoulder.{name}"], joints[f"elbow.{name}"] = shoulder, elbow

    # Head
    capsule("Neck", (0, 0, 1.3), (0, -.02, 1.42), .07, skin, neck)
    head = joint("head", (0, -.03, 1.4), neck)
    joints["head"] = head
    blob("Head", (0, -.04, 1.64), (.30, .27, .28), skin, head)
    blob("Jaw", (0, -.11, 1.48), (.20, .14, .10), skin, head)
    for side in (-1, 1):
        blob(f"Ear{side}", (side * .29, -.02, 1.62), (.05, .03, .075), skin, head)
        socket = .105 if side < 0 else .085
        blob(f"Socket{side}", (side * .115, -.245, 1.67), (socket * 1.05, .03, socket), skin_dark, head, outline=0)
        blob(f"Eye{side}", (side * .115, -.262, 1.67), (socket * .85, .03, socket * .82), eye_white, head, outline=0)
        blob(f"Pupil{side}", (side * .105, -.29, 1.66), (.03, .012, .03), pupil, head, outline=0)
        capsule(f"Brow{side}", (side * .05, -.275, 1.79 - side * .01), (side * .19, -.25, 1.78 + side * .02),
                .022, mouth, head, outline=0)
    blob("Nose", (0, -.29, 1.585), (.03, .02, .02), skin_dark, head, outline=0)
    blob("Mouth", (0, -.235, 1.49), (.11, .03, .045), mouth, head, outline=0)
    for i, x in enumerate((-.05, .035)):
        box(f"Tooth{i}", (x, -.262, 1.505), (.035, .012, .03), tooth, head, bevel=.006, outline=0)
    capsule("Stitch", (.15, -.24, 1.82), (.22, -.2, 1.74), .009, mouth, head, outline=0)

    # Hair or headwear per costume
    if hair_style == "spikes":
        for i in range(7):
            a = (i - 3) * .32
            capsule(f"Spike{i}", (math.sin(a) * .2, -.02, 1.82), (math.sin(a) * .3, .02, 1.98 - abs(i - 3) * .03),
                    .045, hair, head, outline=.008)
    elif hair_style == "bandage":
        capsule("Wrap", (-.3, -.02, 1.8), (.3, -.02, 1.84), .06, accent, head, squash=(1, 4.6))
        blob("BandageKnot", (.25, .1, 1.86), (.06, .05, .05), accent, head)
    elif hair_style == "messy":
        blob("HairCap", (0, .0, 1.74), (.31, .28, .2), hair, head)
        for i in range(6):
            a = (i - 2.5) * .35
            capsule(f"Lock{i}", (math.sin(a) * .2, -.17, 1.9), (math.sin(a) * .26, -.25, 1.81), .035, hair, head,
                    outline=.008)
    elif hair_style == "bun":
        blob("HairCap", (0, .02, 1.74), (.31, .28, .19), hair, head)
        blob("Bun", (0, .1, 1.93), (.12, .11, .1), hair, head)
        capsule("Glasses", (-.2, -.28, 1.68), (.2, -.28, 1.68), .01, accent, head, outline=0)
    elif hair_style == "bowl":
        blob("Bowl", (0, -.01, 1.76), (.33, .30, .2), hair, head)
        box("Fringe", (0, -.24, 1.8), (.48, .06, .07), hair, head, bevel=.03)
    elif hair_style == "bow":
        blob("HairCap", (0, .02, 1.74), (.32, .29, .2), hair, head)
        for side in (-1, 1):
            capsule(f"Pigtail{side}", (side * .3, .02, 1.72), (side * .36, .05, 1.5), .06, hair, head)
            blob(f"BowWing{side}", (side * .1, -.06, 1.94), (.09, .04, .07), accent, head)
        blob("BowKnot", (0, -.08, 1.93), (.04, .04, .04), accent, head)
    return joints


def lights_and_camera(scene):
    def light(name, kind, location, rotation, energy, color, size=1):
        data = bpy.data.lights.new(name, kind)
        data.energy = energy
        data.color = color
        if kind == "AREA":
            data.size = size
        obj = link(bpy.data.objects.new(name, data))
        obj.location = location
        obj.rotation_euler = [math.radians(r) for r in rotation]
    # Warm street-lamp key, cool moonlight rims from behind to separate the silhouette from the night.
    light("Key", "AREA", (1.6, -3.2, 3.4), (55, 0, 25), 300, (1, .78, .55), 2.5)
    light("Fill", "AREA", (-2.4, -2.6, 1.6), (70, 0, -40), 55, (.55, .7, 1), 3)
    light("RimL", "AREA", (-2, 2.2, 2.6), (-60, 0, -40), 380, (.55, .75, 1), 1.5)
    light("RimR", "AREA", (2, 2.2, 2.6), (-60, 0, 40), 380, (.55, .75, 1), 1.5)
    cam_data = bpy.data.cameras.new("Camera")
    cam_data.type = "ORTHO"
    cam_data.ortho_scale = 2.3
    cam = link(bpy.data.objects.new("Camera", cam_data))
    tilt = math.radians(12)
    cam.rotation_euler = (math.pi / 2 - tilt, 0, 0)
    target = Vector((0, 0, 1.06))
    cam.location = target + Vector((0, -10 * math.cos(tilt), 10 * math.sin(tilt)))
    scene.camera = cam


def pose(j, phase, stagger=0.0):
    """phase in [0, 1) is one full shamble cycle (two steps); stagger in [0, 1] blends in a hit recoil."""
    s = math.sin(phase * 2 * math.pi)
    c = math.cos(phase * 2 * math.pi)
    step = abs(math.sin(phase * 2 * math.pi))
    r = math.radians
    j["hips"].location.z = .86 + .025 * (1 - step) - .02 * stagger
    j["hips"].location.x = .035 * s
    j["hips"].rotation_euler = (0, r(-5 * s), r(6 * s))
    j["chest"].rotation_euler = (r(10 - 30 * stagger), r(7 * s - 6 * stagger), r(-8 * s))
    j["neck"].rotation_euler = (r(-8 + 4 * c - 22 * stagger), r(-12 * s + 14 * stagger), r(5 * c))
    j["head"].rotation_euler = (r(6 * step), r(10 + 5 * c - 16 * stagger), 0)
    for side, name in ((-1, "L"), (1, "R")):
        swing = s * side
        # Front view: legs swing in depth, the stepping foot lifts and the knee bends.
        lift = max(0.0, -swing)
        j[f"thigh.{name}"].rotation_euler = (r(-28 * swing - 10 * lift), 0, r(side * (3 + 6 * stagger)))
        j[f"knee.{name}"].rotation_euler = (r(42 * lift + 6), 0, 0)
        reach = side * c
        j[f"shoulder.{name}"].rotation_euler = (r(-8 + 10 * reach - 55 * stagger), r(side * 10 * stagger),
                                                 r(side * (-4 - 3 * s + 25 * stagger)))
        j[f"elbow.{name}"].rotation_euler = (r(-6 - 8 * reach - 35 * stagger), 0, r(side * 6 * c))


def pose_defeat(j, t):
    """t in (0, 1]: knees buckle from the recoil pose, then the body topples sideways onto the street."""
    pose(j, .25, max(0.0, 1 - t * 2))
    fall = t ** 1.6
    r = math.radians
    j["hips"].location.z = .86 - .58 * fall
    j["hips"].location.x = -.4 * fall
    j["hips"].rotation_euler = (r(-10 * fall), r(78 * fall), 0)
    j["chest"].rotation_euler = (r(18 * fall), r(10 * fall), r(-10 * fall))
    j["neck"].rotation_euler = (r(10 * fall), r(15 * fall), 0)
    j["head"].rotation_euler = (r(-10 * fall), r(20 * fall), r(-15 * fall))
    for side, name in ((-1, "L"), (1, "R")):
        j[f"thigh.{name}"].rotation_euler = (r(-55 * fall - side * 10 * fall), 0, r(side * 8 * fall))
        j[f"knee.{name}"].rotation_euler = (r(95 * fall), 0, 0)
        j[f"shoulder.{name}"].rotation_euler = (r(-20 + 75 * fall), 0, r(side * (20 - 45 * fall)))
        j[f"elbow.{name}"].rotation_euler = (r(-25 * fall), 0, 0)


def render(scene, path):
    scene.render.filepath = path
    bpy.ops.render.render(write_still=True)


def main():
    os.makedirs(OUT, exist_ok=True)
    costumes = [STILL] if STILL is not None else [ONLY] if ONLY is not None else range(len(COSTUMES))
    for costume in costumes:
        scene = reset_scene()
        joints = build(costume)
        lights_and_camera(scene)
        if STILL is not None:
            pose(joints, .15)
            render(scene, os.path.join(OUT, f"still_{costume}.png"))
            continue
        for f in range(WALK_FRAMES):
            pose(joints, f / WALK_FRAMES)
            render(scene, os.path.join(OUT, f"c{costume}_walk{f:02d}.png"))
        for f in range(STAGGER_FRAMES):
            pose(joints, .25, (f + 1) / STAGGER_FRAMES)
            render(scene, os.path.join(OUT, f"c{costume}_stagger{f:02d}.png"))
        # Square frames at the same scale so the toppled body is not cropped.
        scene.render.resolution_x = scene.render.resolution_y
        for f in range(DEFEAT_FRAMES):
            pose_defeat(joints, (f + 1) / DEFEAT_FRAMES)
            render(scene, os.path.join(OUT, f"c{costume}_defeat{f:02d}.png"))


main()
