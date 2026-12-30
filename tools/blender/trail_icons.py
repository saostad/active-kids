"""Pictures of the things to kick, for the instruments of Trail Dash. They are the meshes of the road itself.

    blender -b --factory-startup --python-exit-code 1 -P tools/blender/trail_icons.py -- <folder>
"""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import bpy  # noqa: E402
from mathutils import Vector  # noqa: E402

import kit  # noqa: E402
import trail_world  # noqa: E402

LOOKS = {"throw_ball": ("icon_ball", 0, 25), "throw_rocket": ("icon_rocket", 0, 40), "throw_bomb": ("icon_bomb", 0, 20)}


def shown(name, m):
    """The track's (right, up, forward) seen by a camera that looks at what comes towards the player."""
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata([(-p[0], -p[2], p[1]) for p, *_ in m.verts], [], [m.index[i:i + 3] for i in range(0, len(m.index), 3)])
    color = mesh.color_attributes.new("Look", "FLOAT_COLOR", "POINT")
    for i, (_, _, c, _, glow, _) in enumerate(m.verts):
        color.data[i].color = (*(v ** 2.2 for v in c), .3 + glow)
    mesh.normals_split_custom_set_from_vertices([(-n[0], -n[2], n[1]) for _, n, *_ in m.verts])
    mat = bpy.data.materials.new(name)
    mat.use_nodes = True
    nodes, links = mat.node_tree.nodes, mat.node_tree.links
    look = nodes.new("ShaderNodeVertexColor")
    look.layer_name = "Look"
    bsdf = nodes["Principled BSDF"]
    bsdf.inputs["Roughness"].default_value = .4
    links.new(look.outputs["Color"], bsdf.inputs["Base Color"])
    links.new(look.outputs["Color"], bsdf.inputs["Emission Color"])
    links.new(look.outputs["Alpha"], bsdf.inputs["Emission Strength"])
    mesh.materials.append(mat)
    return kit.link(bpy.data.objects.new(name, mesh))


def render(folder):
    meshes = trail_world.scenery(for_icons=True)
    for name, (icon, tilt, turn) in LOOKS.items():
        scene = kit.reset_scene(192, 192, 48)
        scene.render.image_settings.file_format = "PNG"
        obj = shown(name, meshes[name])
        obj.rotation_euler = (math.radians(tilt), 0, math.radians(180 + turn))
        bpy.context.view_layer.update()
        corners = [obj.matrix_world @ Vector(c) for c in obj.bound_box]
        middle = sum(corners, Vector()) / 8
        for at, power, size in (((-1.8, -4, 2.6), 420, 4), ((3, -3, .5), 200, 4), ((1, 3, 3), 200, 2)):
            lamp = bpy.data.objects.new("Lamp", bpy.data.lights.new("Lamp", "AREA"))
            lamp.data.energy, lamp.data.size = power, size
            lamp.location = middle + Vector(at)
            lamp.rotation_euler = (-Vector(at)).to_track_quat("-Z", "Y").to_euler()
            kit.link(lamp)
        eye = Vector((0, -5, 1.4))
        camera = bpy.data.objects.new("Camera", bpy.data.cameras.new("Camera"))
        camera.data.type = "ORTHO"
        camera.location = middle + eye
        camera.rotation_euler = (-eye).to_track_quat("-Z", "Y").to_euler()
        camera.data.ortho_scale = 1.12 * max((c - d).length for c in corners for d in corners) * .78
        kit.link(camera)
        scene.camera = camera
        scene.render.filepath = os.path.join(folder, icon + ".png")
        bpy.ops.render.render(write_still=True)


render(os.path.abspath(sys.argv[sys.argv.index("--") + 1]))
