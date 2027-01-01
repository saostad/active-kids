"""Original Pearl Quest models. Run with bpy 5.3.1 and cwebp in PATH.
    python tools/blender/pearl_quest.py
"""
import math
from pathlib import Path
import subprocess
import tempfile

import bpy
from mathutils import Vector


ROOT = Path(__file__).resolve().parents[2] / 'app/src/main'
ART = ROOT / 'res/drawable-nodpi'
pi = math.pi
sin, cos = math.sin, math.cos
bpy.ops.wm.read_factory_settings(use_empty=True)
scene = bpy.context.scene
scene.render.engine = 'CYCLES'
scene.cycles.samples = 32
scene.cycles.use_denoising = True
scene.render.resolution_percentage = 100
scene.render.film_transparent = True
scene.render.image_settings.file_format = 'PNG'
scene.render.image_settings.color_mode = 'RGBA'
scene.view_settings.view_transform = 'AgX'
scene.view_settings.look = 'AgX - Medium High Contrast'
scene.world = bpy.data.worlds.new("Dusk")
scene.world.color = (.32, .38, .53)


def finish(name, color, metal=.05, rough=.24, glow=0):
    material = bpy.data.materials.new(name)
    material.use_nodes = True
    inputs = material.node_tree.nodes.get('Principled BSDF').inputs
    inputs['Base Color'].default_value = (*color, 1)
    inputs['Roughness'].default_value = rough
    inputs['Metallic'].default_value = metal
    inputs['Coat Weight'].default_value = .42
    inputs['Emission Color'].default_value = (*color, 1)
    inputs['Emission Strength'].default_value = glow
    return material


gold = finish("Hammered gold", (.98, .46, .068), .78, .23)
aqua = finish("Lagoon", (.006, .54, .55), .34, .2, .16)
blue = finish("Enamel", (.011, .074, .52), .39, .19)
ink = finish("Midnight", (.002, .006, .026), .12, .25)
cream = finish("Porcelain", (1, .93, .71), .19, .2, .18)
coral = finish("Rose", (1, .10, .045), .04)
iris = finish("Opal", (.63, .89, 1.0), .30, .21, .22)
shine = finish("Glint", (1, 1, 1), 0, .21, .9)


def group(name):
    obj = bpy.data.objects.new(name, None)
    scene.collection.objects.link(obj)
    return obj


def surface(obj, mat, parent):
    obj.parent = parent
    obj.data.materials.append(mat)
    for face in obj.data.polygons:
        face.use_smooth = True
    return obj


def jewel(parent, mat, center, scale):
    bpy.ops.mesh.primitive_uv_sphere_add(segments=40, ring_count=24, location=center)
    obj = surface(bpy.context.object, mat, parent)
    obj.scale = scale
    return obj


def turn(parent, mat, curve):
    n = 112
    points = [(r * cos(k * 2 * pi / n), r * sin(k * 2 * pi / n), z) for r, z in curve for k in range(n)]
    quads = [(i * n + k, i * n + (k + 1) % n, (i + 1) * n + (k + 1) % n, (i + 1) * n + k)
             for i in range(len(curve) - 1) for k in range(n)]
    data = bpy.data.meshes.new("Lathe")
    data.from_pydata(points, [], quads)
    obj = bpy.data.objects.new("Lathe", data)
    scene.collection.objects.link(obj)
    surface(obj, mat, parent)


def ring(parent, mat, h, r, width):
    turn(parent, mat, [(r + width * cos(j * pi / 14), h + width * sin(j * pi / 14)) for j in range(29)])


cup = group("Tide cup")
turn(cup, blue, [(.91, -.87), (.96, -.85), (.97, -.78), (.946, -.69), (.926, -.61),
                 (.735, .42), (.711, .543), (.691, .6), (.666, .63), (.62, .64), (.01, .64)])
turn(cup, ink, [(.61, .55), (.918, -.87)])
for h, r, thickness in [(-.83, .97, .075), (-.723, .975, .033), (-.648, .943, .024),
                         (-.54, .924, .014), (.43, .738, .02), (.54, .70, .048),
                         (.625, .705, .058), (.66, .57, .019)]:
    ring(cup, gold, h, r, thickness)
ring(cup, aqua, -.599, .937, .041)
ring(cup, aqua, .487, .72, .036)
jewel(cup, aqua, (0, 0, .637), (.53, .53, .044))
for n in range(24):
    t = n * pi / 12
    jewel(cup, gold, (.90 * sin(t), -.90 * cos(t), -.432), (.026, .026, .026))
    jewel(cup, gold, (.756 * sin(t), -.756 * cos(t), .32), (.023, .023, .023))
for n in range(8):
    t = n * pi / 4
    x, y = sin(t), -cos(t)
    ornament = group('Compass')
    ornament.parent = cup
    ornament.location = (.824 * x, .824 * y, -.077)
    ornament.rotation_euler = (-.18, 0, t)
    for i in range(4):
        rad = .306 if i % 2 == 0 else .196
        leaf = jewel(ornament, gold, (0, -.014, 0), (.064, .041, rad))
        leaf.rotation_euler.y = i * pi / 4
    jewel(ornament, gold, (0, -.054, 0), (.15, .05, .15))
    jewel(ornament, aqua, (0, -.086, 0), (.107, .073, .107))
    jewel(ornament, shine, (-.03, -.15, .043), (.019, .013, .019))

pearl = group("Glow")
jewel(pearl, iris, (0, 0, 0), (.60, .60, .60))
for sign in [-1, 1]:
    jewel(pearl, ink, (sign * .205, -.546, .052), (.073, .045, .105))
    jewel(pearl, shine, (sign * .205 - .025, -.587, .09), (.026, .018, .026))
    jewel(pearl, coral, (sign * .327, -.488, -.062), (.078, .023, .041))
for i in range(-9, 10):
    jewel(pearl, ink, (i / 90, -.582, -.107 + (i / 9) ** 2 * .055), (.015, .016, .016))
for i in [-1, 0, 1]:
    gem = jewel(pearl, gold, (.105 * i, -.238, .552), (.062, .054, .127 if i == 0 else .098))
    gem.rotation_euler.y = i * .7
jewel(pearl, coral, (0, -.28, .534), (.056, .058, .057))
pearl.rotation_euler.x = -.24


def look(obj, target=(0, 0, 0)):
    obj.rotation_euler = (Vector(target) - obj.location).to_track_quat('-Z', 'Y').to_euler()


for position, power, size, color in [
    ((-3, -4, 5), 500, 3, (1, .88, .65)), ((4, -2, 2), 345, 2.6, (.36, .67, 1)),
    ((-3, 3, 4), 900, 2.7, (.38, .87, 1)), ((3, 3, 1), 580, 2.2, (1, .54, .12)),
    ((0, -4, -2), 115, 3.4, (1, .43, .24)),
]:
    bpy.ops.object.light_add(type='AREA', location=position)
    lamp = bpy.context.object
    lamp.data.energy, lamp.data.shape, lamp.data.size, lamp.data.color = power, 'DISK', size, color
    look(lamp)
bpy.ops.object.camera_add(location=(0, -10, 3.2))
cam = bpy.context.object
scene.camera = cam
cam.data.type = 'ORTHO'


def render(path, pixels, width, z):
    cam.data.ortho_scale = width
    look(cam, (0, 0, z))
    scene.render.resolution_x = scene.render.resolution_y = pixels
    with tempfile.TemporaryDirectory() as work:
        scene.render.filepath = str(Path(work) / 'prop.png')
        bpy.ops.render.render(write_still=True)
        subprocess.run(['cwebp', '-quiet', '-q', '95', '-alpha_q', '100', scene.render.filepath, '-o', str(path)], check=True)


pearl.location.x = 8
render(ART / 'pearl_cup.webp', 512, 2.22, -.156)
cup.location.x = 8
pearl.location.x = 0
render(ART / 'pearl_glow.webp', 256, 1.38, .034)
cup.location = (-.24, .3, .33)
cup.rotation_euler.y = -.35
pearl.location = (.47, -.76, -.35)
pearl.scale = (1.24,) * 3
render(ROOT / 'assets/menu/pearl_quest.webp', 512, 3.08, .007)

# Keep all cups within a turn identical. Change both silhouette and construction
# when the player travels to the next setting.
cup.hide_render = True
for part in cup.children_recursive:
    part.hide_render = True
pearl.location.x = 8


def hide(group_obj):
    for part in group_obj.children_recursive:
        part.hide_render = True


reef = group("Reef bells")
sea = finish("Jade nacre", (.004, .43, .33), .31, .21)
turn(reef, sea, [(1, -.835), (.947, -.68), (.81, -.32), (.70, .36), (.55, .55), (.001, .6)])
for n in range(20):
    t = 2 * pi * n / 20
    leaf = group("Flute")
    leaf.parent = reef
    leaf.rotation_euler.z = t
    blade = jewel(leaf, sea if n % 2 else aqua, (0, -.735, -.115), (.136, .159, .736))
    blade.rotation_euler.x = -.219
    jewel(leaf, cream, (0, -.946, -.51), (.064, .066, .066))
ring(reef, gold, -.82, .97, .08)
ring(reef, gold, -.68, .956, .037)
ring(reef, gold, .51, .68, .047)
ring(reef, gold, .575, .625, .037)
jewel(reef, cream, (0, 0, .6), (.58, .58, .086))
for n in range(3):
    ornament = group("Starfish")
    ornament.parent = reef
    ornament.rotation_euler.z = n * 2 * pi / 3
    for k in range(5):
        t = k * 2 * pi / 5
        ray = jewel(ornament, coral, (.144 * sin(t), -.917, -.035 + .144 * cos(t)), (.088, .067, .203))
        ray.rotation_euler.y = t
    jewel(ornament, gold, (0, -.979, -.035), (.12, .063, .12))
render(ART / 'pearl_reef_cup.webp', 512, 2.22, -.156)
hide(reef)

air = group("Aviator")
ruby = finish("Crimson lacquer", (.76, .022, .036), .3, .21)
turn(air, ruby, [(.96, -.79), (.947, -.71), (.84, -.6), (.82, .3), (.805, .436), (.68, .518), (.61, .534), (.001, .54)])
for z, r, w in [(-.825, .963, .082), (-.636, .879, .049), (-.51, .836, .019), (.34, .82, .031),
                (.45, .797, .066), (.523, .653, .031), (.61, .455, .033)]:
    ring(air, gold, z, r, w)
jewel(air, ink, (0, 0, .526), (.589, .589, .082))
jewel(air, aqua, (0, 0, .584), (.448, .448, .086))
for i in range(20):
    t = i * pi / 10
    for z in [-.428, .235]:
        jewel(air, gold, (.824 * sin(t), -.824 * cos(t), z), (.037, .037, .037))
for i in range(4):
    port = group('Porthole')
    port.parent = air
    port.rotation_euler.z = i * pi / 2
    jewel(port, gold, (0, -.81, -.082), (.31, .124, .31))
    jewel(port, ink, (0, -.858, -.082), (.245, .098, .245))
    jewel(port, aqua, (0, -.889, -.082), (.197, .108, .197))
    for side in [-1, 1]:
        for j in range(3):
            wing = jewel(port, gold, (side * (.366 - j * .02), -.734, -.165 + j * .098), (.10 + .051 * j, .066, .033))
            wing.rotation_euler.z = side * .39
render(ART / 'pearl_air_cup.webp', 512, 2.22, -.156)
hide(air)

night = group("Star domes")
violet = finish("Violet glass", (.148, .014, .43), .31, .165)
turn(night, violet, [(.98, -.84), (.974, -.78), (.849, -.645), (.763, -.475), (.749, -.3),
                     (.83, .068), (.811, .213), (.747, .326), (.53, .503), (.29, .57), (.01, .633)])
for z, r, w in [(-.825, .979, .074), (-.7, .90, .033), (-.56, .802, .018),
                (-.381, .754, .023), (.119, .835, .037), (.205, .811, .026), (.536, .43, .047)]:
    ring(night, gold, z, r, w)
jewel(night, aqua, (0, 0, .615), (.252, .252, .138))
for i in range(12):
    axis = group("Crown")
    axis.parent = night
    axis.rotation_euler.z = 2 * pi * i / 12
    ray = jewel(axis, gold, (0, -.55, .448), (.028, .34, .025))
    ray.rotation_euler.x = .47
    jewel(axis, gold, (0, -.792, -.096), (.052, .042, .192))
    jewel(axis, gold, (0, -.799, -.096), (.145, .042, .052))
    jewel(axis, shine, (0, -.83, -.096), (.047, .049, .049))
    jewel(axis, aqua, (0, -.875, -.636), (.061, .055, .059))
render(ART / 'pearl_star_cup.webp', 512, 2.22, -.156)

# The palace distraction has a different silhouette as well as a different hue.
hide(night)
star = group("Falling star")


def star_medal(radius, depth, y, surface_mat):
    points = []
    for dy in [depth, -depth]:
        for i in range(10):
            t = i * pi / 5
            r = radius if i % 2 == 0 else .53 * radius
            points.append((r * sin(t), y + dy, r * cos(t)))
    data = bpy.data.meshes.new('Medallion')
    faces = [(i, i+10, (i+1) % 10+10, (i+1) % 10) for i in range(10)]
    faces += [tuple(range(10)), tuple(reversed(range(10, 20)))]
    data.from_pydata(points, [], faces)
    obj = bpy.data.objects.new('Aster', data)
    scene.collection.objects.link(obj)
    obj.parent = star
    obj.data.materials.append(surface_mat)
    bevel = obj.modifiers.new('Round edges', 'BEVEL')
    bevel.width = .047
    bevel.segments = 6


star_medal(.676, .102, 0, gold)
star_medal(.548, .062, -.089, coral)
jewel(star, gold, (0, -.162, 0), (.184, .025, .184))
jewel(star, shine, (0, -.185, 0), (.117, .046, .117))
star.rotation_euler.x = -.30
render(ART / 'pearl_decoy.webp', 256, 1.53, .06)
