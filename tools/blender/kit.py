"""Shared helpers for the Active Kids Blender sprite scripts: jointed cartoon parts, lights, camera, render."""
import math

import bmesh
import bpy
from mathutils import Vector


def reset_scene(width, height, samples=32):
    """Empty EEVEE scene rendering transparent RGBA PNGs at 2x the final frame size."""
    bpy.ops.wm.read_factory_settings(use_empty=True)
    scene = bpy.context.scene
    scene.render.engine = "BLENDER_EEVEE"
    scene.render.film_transparent = True
    scene.render.resolution_x, scene.render.resolution_y = width * 2, height * 2
    scene.render.resolution_percentage = 100
    scene.render.image_settings.file_format = "PNG"
    scene.render.image_settings.color_mode = "RGBA"
    scene.view_settings.view_transform = "Standard"
    scene.eevee.taa_render_samples = samples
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


def use_outline():
    """Give every following part an inverted-hull ink outline."""
    global OUTLINE
    OUTLINE = material("Outline", (0, 0, 0), outline=True)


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
    # The bevel is added first, so the outline shell follows the rounded edges.
    return finish(obj, mat, parent, outline)


def joint(name, location, parent=None):
    empty = link(bpy.data.objects.new(name, None))
    empty.location = location
    empty.rotation_mode = "XYZ"
    if parent:
        empty.parent = parent
        empty.location = Vector(location) - parent.matrix_world.translation
    bpy.context.view_layer.update()
    return empty


def render(scene, path):
    scene.render.filepath = path
    bpy.ops.render.render(write_still=True)

def light(name, kind, location, rotation, energy, color, size=1.0):
    data = bpy.data.lights.new(name, kind)
    data.energy = energy
    data.color = color
    if kind == "AREA":
        data.size = size
    obj = link(bpy.data.objects.new(name, data))
    obj.location = location
    obj.rotation_euler = [math.radians(r) for r in rotation]
    return obj


def ortho_camera(scene, scale, target, yaw=0.0, tilt=0.0, distance=10.0):
    """Orthographic camera aimed at target; yaw 0 looks along +Y from the front (-Y), 180 from behind."""
    data = bpy.data.cameras.new("Camera")
    data.type = "ORTHO"
    data.ortho_scale = scale
    cam = link(bpy.data.objects.new("Camera", data))
    yaw_r, tilt_r = math.radians(yaw), math.radians(tilt)
    cam.rotation_euler = (math.pi / 2 - tilt_r, 0, yaw_r)
    direction = Vector((math.sin(yaw_r) * math.cos(tilt_r), -math.cos(yaw_r) * math.cos(tilt_r), math.sin(tilt_r)))
    cam.location = Vector(target) + direction * distance
    scene.camera = cam
    return cam
