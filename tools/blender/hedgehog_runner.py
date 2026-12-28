"""Render articulated Trail Dash hedgehogs, viewed from the course camera. trail_world.py turns them into the meshes and poses of the game."""
import math
import os
import sys

import bpy
from mathutils import Vector

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from kit import blob, box, capsule, joint, light, material, ortho_camera, reset_scene

# Fur, gloves, shoes, quill lift. The shapes and palettes follow the archived character portraits.
LOOKS = {
    "dash": ((.017, .091, .72), (.94, .96, 1), (.80, .017, .014), 0),
    "volt": ((.98, .62, .018), (.035, .20, .71), (.035, .18, .66), .26),
    "nova": ((.28, .025, .51), (.97, .90, 1), (.83, .035, .38), .13),
    "blaze": ((.49, .024, .009), (.12, .075, .05), (.41, .045, .012), .32),
}
rad = math.radians


def quill(name, root, bend, tip, radius, mat, parent):
    """Swept, tapered mesh along a quadratic curve, with a rounded shoulder and a sharp tip."""
    a, b, c = map(Vector, (root, bend, tip))
    verts, faces = [], []
    sides = 16
    for i in range(13):
        t = i / 12
        center = (1 - t)**2 * a + 2 * t * (1 - t) * b + t*t*c
        tangent = ((1 - t) * (b - a) + t * (c - b)).normalized()
        side = tangent.cross(Vector((0, 0, 1)))
        if side.length < .001:
            side = tangent.cross(Vector((0, 1, 0)))
        side.normalize()
        up = tangent.cross(side)
        width = radius * (1 - t)**.82 * (.83 + .39 * math.sin(t * math.pi))
        for j in range(sides):
            ang = 2 * math.pi * j / sides
            verts.append(center + width * (side * math.cos(ang) + up * math.sin(ang)))
            if i:
                k = (i - 1) * sides + j
                nxt = (i - 1) * sides + (j + 1) % sides
                faces.append((k, nxt, nxt + sides, k + sides))
    mesh = bpy.data.meshes.new(name)
    mesh.from_pydata(verts, [], faces)
    mesh.update()
    obj = bpy.data.objects.new(name, mesh)
    bpy.context.scene.collection.objects.link(obj)
    obj.data.materials.append(mat)
    for poly in mesh.polygons:
        poly.use_smooth = True
    obj.parent = parent
    obj.matrix_parent_inverse = parent.matrix_world.inverted()


def model(name):
    fur_color, glove_color, shoe_color, lift = LOOKS[name]
    fur = material("Quills", fur_color, .53)
    fur.node_tree.nodes["Principled BSDF"].inputs["Specular IOR Level"].default_value = .28
    skin = material("Muzzle and arms", (.89, .57, .25), .58)
    glove = material("Gloves", glove_color, .49)
    white = material("Socks and straps", (.91, .94, 1), .5)
    shoe = material("Shoes", shoe_color, .38)
    rubber = material("Sole", (.29, .055, .036), .72)
    gold = material("Buckle", (.97, .56, .035), .27)
    black = material("Nose", (.012, .009, .023), .28)
    iris = material("Iris", (.016, .30, .10), .25)

    hips = joint("hips", (0, 0, .82))
    chest = joint("chest", (0, 0, .9), hips)
    head = joint("head", (0, -.025, 1.38), chest)
    spines = joint("quill fan", (0, .05, 1.54), head)
    j = dict(hips=hips, chest=chest, head=head, spines=spines)
    blob("Body", (0, 0, 1.02), (.235, .205, .31), fur, chest)
    blob("Belly", (0, -.164, 1.015), (.147, .052, .194), skin, chest)
    blob("Head", (0, -.052, 1.55), (.382, .348, .374), fur, head)
    quill("Tail", (0, .09, .84), (0, .23, .86), (0, .32, .93), .067, fur, hips)
    quill("Crown spine", (0, .025, 1.79), (0, .39, 1.96), (0, .73, 1.55 + lift), .199, fur, spines)
    for sign, suffix in ((-1, 'L'), (1, 'R')):
        def pos(x, y, z):
            return (sign*x, y, z)
        quill("Temple spine", pos(.22, .02, 1.63), pos(.44, .23, 1.68), pos(.53, .50, 1.39 + lift), .173, fur, spines)
        quill("Lower spine", pos(.155, .095, 1.48), pos(.26, .36, 1.43), pos(.36, .54, 1.12 + lift), .164, fur, spines)
        quill("Shoulder spine", pos(.10, .085, 1.16), pos(.16, .25, 1.16), pos(.21, .32, 1.02), .09, fur, chest)
        quill("Ear", pos(.20, -.075, 1.76), pos(.265, -.072, 1.87), pos(.31, -.075, 2.025), .096, fur, head)
        quill("Inner ear", pos(.214, -.15, 1.79), pos(.25, -.125, 1.86), pos(.287, -.104, 1.962), .054, skin, head)
        blob("Eye", pos(.114, -.339, 1.57), (.132, .065, .165), white, head)
        blob("Iris", pos(.091, -.398, 1.535), (.047, .018, .083), iris, head)
        blob("Pupil", pos(.087, -.414, 1.535), (.022, .009, .055), black, head)
        blob("Muzzle", pos(.08, -.315, 1.411), (.145, .125, .099), skin, head)
        hip = joint("thigh." + suffix, pos(.108, 0, .84), hips)
        knee = joint("knee." + suffix, pos(.115, .005, .48), hip)
        ankle = joint("ankle." + suffix, pos(.12, 0, .168), knee)
        capsule("Thigh", pos(.108, 0, .84), pos(.115, .005, .48), .061, fur, hip)
        capsule("Shin", pos(.115, .005, .48), pos(.12, 0, .17), .054, fur, knee)
        blob("Sock cuff", pos(.12, .005, .17), (.106, .105, .089), white, ankle)
        blob("Sneaker", pos(.12, -.078, .102), (.153, .261, .120), shoe, ankle)
        blob("White midsole", pos(.12, -.08, .057), (.153, .260, .043), white, ankle)
        blob("Outsole", pos(.12, -.08, .034), (.149, .254, .032), rubber, ankle)
        for y in (-.23, -.17, -.11, -.05, .01, .07):
            box("Tread", pos(.12, y, .005), (.174, .023, .016), rubber, ankle, bevel=.006)
        blob("Shoe strap", pos(.12, -.105, .117), (.149, .053, .113), white, ankle)
        box("Gold buckle", pos(.265, -.107, .133), (.024, .077, .059), gold, ankle, bevel=.009)
        shoulder = joint("shoulder." + suffix, pos(.177, -.013, 1.175), chest)
        elbow = joint("elbow." + suffix, pos(.243, -.004, .956), shoulder)
        capsule("Upper arm", pos(.177, -.013, 1.175), pos(.243, -.004, .956), .043, skin, shoulder)
        capsule("Forearm", pos(.243, -.004, .956), pos(.29, -.028, .777), .042, skin, elbow)
        blob("Glove cuff", pos(.29, -.029, .777), (.085, .088, .065), glove, elbow)
        blob("Glove palm", pos(.306, -.046, .689), (.089, .084, .095), glove, elbow)
        for finger in range(3):
            blob("Knuckle", pos(.253 + finger * .052, -.079, .646), (.034, .051, .045), glove, elbow)
        blob("Thumb", pos(.24, -.087, .701), (.043, .047, .060), glove, elbow)
        for part, node in (("thigh", hip), ("knee", knee), ("ankle", ankle), ("shoulder", shoulder), ("elbow", elbow)):
            j[f"{part}.{suffix}"] = node
    blob("Nose", (0, -.442, 1.456), (.061, .077, .054), black, head)
    return j


def ankle_path(step, boost):
    lift = max(0, -math.sin(step - .48))
    return -(.52 if boost else .45) * math.cos(step), .15 + .47 * lift**1.6


def sneaker_streaks(frame, phase, mat):
    """Taper a short ribbon along each sneaker's *previous* positions during a boost."""
    for sign in (-1, 1):
        verts, faces = [], []
        for n in range(13):
            t = n / 12
            step = 2*math.pi*(phase - .36*t) + (math.pi if sign < 0 else 0)
            y, z = ankle_path(step, True)
            x = sign*(.19 + .045*math.sin(math.pi*t))
            w = .052*(1-t)
            verts.extend(((x-w, y+.09, z-.085), (x+w, y+.09, z-.085)))
            if n:
                i = 2*n
                faces.append((i-2, i-1, i+1, i))
        mesh = bpy.data.meshes.new("Sneaker sweep")
        mesh.from_pydata(verts, [], faces)
        mesh.update()
        obj = bpy.data.objects.new("Shoe wake", mesh)
        bpy.context.scene.collection.objects.link(obj)
        mesh.materials.append(mat)
        for f, hidden in ((1, True), (frame, False), (frame+1, True)):
            obj.hide_render = hidden
            obj.keyframe_insert(data_path="hide_render", frame=f)


def stride(j, phase, boost):
    a = phase * 2 * math.pi
    twist = math.cos(a)
    j['hips'].location.z = .765 + .036 * math.cos(2*a - .5) - (.08 if boost else 0)
    j['hips'].rotation_euler = (0, rad(4*twist), rad(-10*twist))
    j['chest'].rotation_euler = (rad(43 if boost else 20), rad(-5*twist), rad(19*twist))
    j['head'].rotation_euler = (rad(-17 if boost else -7), 0, rad(-8*twist))
    j['spines'].rotation_euler = (rad(7*math.sin(2*a - .7) + (16 if boost else 0)), 0, rad(4*math.sin(a)))
    for sign, side in ((-1, 'L'), (1, 'R')):
        step = a + (math.pi if sign < 0 else 0)
        reach = math.cos(step)
        lift = max(0, -math.sin(step - .48))
        # Plant, push back, then bring the heel up and over. Solve the two leg joints for
        # the target ankle so a planted sneaker stays low while its opposite shows its tread.
        fore, ankle_z = ankle_path(step, boost)
        below = j['hips'].location.z - ankle_z
        upper, lower = .36, .312
        cosine = (fore*fore + below*below - upper*upper - lower*lower) / (2*upper*lower)
        bend = math.acos(max(-1, min(1, cosine)))
        thigh = math.atan2(fore, below) - math.atan2(lower*math.sin(bend), upper + lower*math.cos(bend))
        j['thigh.'+side].rotation_euler = (thigh, rad(-sign*(6 + 6*lift)), 0)
        j['knee.'+side].rotation_euler = (bend, 0, 0)
        j['ankle.'+side].rotation_euler = (rad(9 - 13*reach + 79*lift) - thigh - bend, 0, 0)
        j['shoulder.'+side].rotation_euler = (rad(58+10*reach if boost else 48*reach), rad(-sign*(32 if boost else 22)), 0)
        j['elbow.'+side].rotation_euler = (rad(-15 if boost else -60-18*reach), 0, 0)


def crouch(j, slide):
    stride(j, 0, False)
    j['hips'].location.z = .44 if slide else .64
    j['chest'].rotation_euler.x = rad(-14 if slide else 27)
    for sign, side in ((-1, 'L'), (1, 'R')):
        j['thigh.'+side].rotation_euler = (rad(-78 if slide and sign > 0 else -46), rad(sign*12), 0)
        j['knee.'+side].rotation_euler.x = rad(18 if slide and sign > 0 else 90)
        j['ankle.'+side].rotation_euler.x = rad(-15)
        j['shoulder.'+side].rotation_euler = (rad(-15), rad(-sign*68), 0)
        j['elbow.'+side].rotation_euler.x = rad(-25)


def kick(j):
    """One leg high in front, the body leaning back and the arms out for balance."""
    stride(j, 0, False)
    j['hips'].location.z = .78
    j['hips'].rotation_euler = (0, 0, rad(-14))
    j['chest'].rotation_euler = (rad(-20), 0, rad(16))
    for sign, side in ((-1, 'L'), (1, 'R')):
        up = sign > 0
        j['thigh.'+side].rotation_euler = (rad(-98 if up else 12), rad(sign*(16 if up else 4)), 0)
        j['knee.'+side].rotation_euler.x = rad(8 if up else 10)
        j['ankle.'+side].rotation_euler.x = rad(-10 if up else -20)
        j['shoulder.'+side].rotation_euler = (rad(-10), rad(-sign*82), 0)
        j['elbow.'+side].rotation_euler.x = rad(-15)


def render_runner(out, name):
    scene = reset_scene(256, 256, samples=12)
    j = model(name)
    for label, loc, power, tint, size in (
        ("Key", (-2.4, 3.0, 3.8), 240, (.95, .98, 1), 3),
        ("Rim", (1.9, -2.4, 3.1), 195, (.69, .85, 1), 2),
        ("Warm fill", (2.5, 2.6, 1.7), 83, (1, .9, .81), 3),
    ):
        lamp = light(label, "AREA", loc, (0, 0, 0), power, tint, size)
        lamp.rotation_euler = (Vector((0, 0, 1)) - lamp.location).to_track_quat('-Z', 'Y').to_euler()
    ortho_camera(scene, 2.25, (0, .09, .94), yaw=157, tilt=12)
    scene.render.filepath = os.path.join(out, name + "_")
    scene.render.use_persistent_data = True
    streak = material("Speed streak", LOOKS[name][2], .46, emission=tuple(v*.35 for v in LOOKS[name][2]))
    for frame in range(1, 27):
        if frame <= 16:
            stride(j, (frame-1)/16, False)
        elif frame <= 24:
            phase = (frame - 17) / 8
            stride(j, phase, True)
            sneaker_streaks(frame, phase, streak)
        else:
            crouch(j, slide=frame == 25)
        for obj in j.values():
            obj.keyframe_insert(data_path='rotation_euler', frame=frame)
        j['hips'].keyframe_insert(data_path='location', frame=frame)
    scene.frame_end = 26
    bpy.ops.render.render(animation=True)


if __name__ == '__main__':
    args = sys.argv[sys.argv.index('--')+1:]
    for name in args[1:] or LOOKS:
        render_runner(os.path.abspath(args[0]), name)
