"""Zombie Street walker sprite renderer.

Builds a kid-friendly cartoon zombie from jointed primitives, poses it per frame and renders
transparent PNGs. Run through render_zombie_walker.sh, which packs the frames into the game's sheet.

    blender -b --factory-startup -P zombie_walker.py -- OUT_DIR [--still COSTUME | --only COSTUME]
"""
import math
import os
import sys

import bpy

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from kit import blob, box, capsule, joint, light, material, ortho_camera, render, reset_scene, use_outline  # noqa: E402

from zombie_crew import equip, outfits
from zombie_motion import FALL, HIT, WALK, Motion

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = os.path.abspath(ARGS[0] if ARGS else "zombie_frames")
STILL = int(ARGS[ARGS.index("--still") + 1]) if "--still" in ARGS else None
ONLY = int(ARGS[ARGS.index("--only") + 1]) if "--only" in ARGS else None
FRAME_W, FRAME_H = 180, 270
# Model units in one cell. StreetZombieArt projects this larger field of view at
# the original pixels per unit. Keep the floor at the same fraction of the cell.
CELL_HEIGHT = 2.58
ORIGINAL_HEIGHT = 2.42


# skin, shirt, pants, shoes, hair, hair style, accent
COSTUMES = [
    ((.47, .66, .34), (.62, .16, .13), (.20, .30, .52), (.18, .13, .10), (.55, .55, .52), "spikes", (.90, .78, .40)),
    ((.52, .70, .40), (.86, .44, .12), (.30, .26, .22), (.22, .22, .24), (.80, .74, .70), "bandage", (.95, .92, .85)),
    ((.43, .62, .40), (.42, .24, .60), (.33, .24, .16), (.12, .10, .10), (.08, .07, .07), "messy", (.80, .80, .30)),
    ((.55, .68, .45), (.25, .45, .72), (.42, .42, .46), (.30, .20, .25), (.93, .93, .90), "bun", (.85, .35, .45)),
    ((.48, .64, .36), (.12, .55, .52), (.24, .22, .40), (.35, .20, .10), (.48, .30, .16), "bowl", (.95, .95, .95)),
    ((.50, .67, .42), (.85, .40, .62), (.42, .20, .36), (.70, .25, .45), (.96, .85, .52), "bow", (.78, .38, .78)),
    # Hotel hall (level 2) staff: bellhop and chef.
    ((.50, .66, .40), (.55, .10, .14), (.10, .10, .12), (.10, .08, .08), (.55, .10, .14), "pillbox", (.95, .76, .25)),
    ((.52, .68, .44), (.93, .93, .90), (.30, .30, .34), (.15, .13, .12), (.97, .97, .95), "toque", (.20, .30, .55)),
]
COSTUMES.extend(outfits())


def build(costume):
    skin_c, shirt_c, pants_c, shoe_c, hair_c, hair_style, accent_c = COSTUMES[costume]
    use_outline()
    skin = material("Skin", skin_c, .55)
    skin_dark = material("SkinDark", tuple(c * .62 for c in skin_c), .7)
    shirt = material("Shirt", shirt_c, .8)
    shirt_dark = material("ShirtDark", tuple(c * .55 for c in shirt_c), .85)
    pants = material("Pants", pants_c, .85)
    shoe = material("Shoe", shoe_c, .5)
    hair = material("Hair", hair_c, .7)
    accent = material("Accent", accent_c, .6)
    eye_white = material("EyeWhite", (.93, .95, .85), .25)
    pupil = material("Pupil", (1, .78, .05), .4, emission=(1, .58, .025))
    mouth = material("Mouth", (.12, .03, .04), .6)
    tooth = material("Tooth", (.95, .93, .80), .4)

    hips = joint("hips", (0, 0, .86))
    chest = joint("chest", (0, 0, 1.02), hips)
    neck = joint("neck", (0, 0, 1.32), chest)
    joints = {"hips": hips, "chest": chest, "neck": neck}

    rubber = material("Rubber", (.042, .035, .048), .8)
    tape = material("ReflectiveTape", (.68, .81, .93), .25, emission=(.21, .26, .33))
    # Lengthen both leg segments by 6 cm in the bind pose. Keep each knee pad
    # at its pivot and each shoe rigid. ground() plants the longer chain per pose.
    knee_z = .41
    sole_z = -.12
    for side, name in ((-1, "L"), (1, "R")):
        thigh = joint(f"thigh.{name}", (side * .12, 0, .84), hips)
        knee = joint(f"knee.{name}", (side * .13, 0, knee_z), thigh)
        capsule(f"Thigh.{name}", (side * .12, 0, .84), (side * .13, 0, knee_z), .095, pants, thigh)
        capsule(f"Shin.{name}", (side * .13, 0, knee_z), (side * .135, .01, sole_z + .13), .08, pants, knee)
        capsule(f"Ankle.{name}", (side * .135, .01, sole_z + .2), (side * .135, .01, sole_z + .1), .055, skin, knee)
        ankle = joint(f"ankle.{name}", (side * .135, .01, sole_z + .13), knee)
        joints[f"ankle.{name}"] = ankle
        box(f"Shoe.{name}", (side * .14, -.06, sole_z + .078), (.175, .32, .125), shoe, ankle, bevel=.052)
        box(f"Sole.{name}", (side * .14, -.06, sole_z + .022), (.19, .33, .045), rubber, ankle, bevel=.022, outline=0)
        if 8 <= costume < 16:
            # A bright cuff above the ankle breaks up the silhouette on the midnight deck.
            capsule("Reflector", (side*.134, .009, sole_z + .207), (side*.134, .009, sole_z + .232),
                    .088, tape, knee, outline=0)
            box("Kneepad", (side*.13, -.081, knee_z + .002), (.14, .061, .121), rubber, knee, bevel=.028, outline=.007)
            box("KneeTab", (side*.13, -.115, knee_z + .003), (.095, .017, .034), accent, knee, bevel=.008, outline=0)
        if costume >= 8:
            box("Midsole", (side*.14, -.063, sole_z + .046), (.187, .33, .03), tape, ankle, bevel=.013, outline=0)
        for y in (-.11, -.065):
            capsule(f"Lace.{name}", (side*.14-.052, y, sole_z + .138), (side*.14+.052, y, sole_z + .138),
                    .009, accent, ankle, outline=0)
        joints[f"thigh.{name}"], joints[f"knee.{name}"] = thigh, knee
    box("Pelvis", (0, 0, .86), (.42, .27, .2), pants, hips, bevel=.08)

    # Torso and shirt details
    box("Torso", (0, 0, 1.12), (.50, .30, .42), shirt, chest, bevel=.12)
    box("Belly", (0, -.02, .9575), (.44, .27, .185), shirt, chest, bevel=.07, outline=0)
    blob("Tear1", (.11, -.155, 1.0), (.07, .012, .05), skin, chest, outline=0)
    blob("Tear2", (-.13, -.155, 1.16), (.05, .012, .07), shirt_dark, chest, outline=0)
    box("Patch", (-.12, -.157, 1.0), (.10, .01, .09), accent, chest, bevel=.01, outline=0)
    capsule("Collar", (-.12, -.11, 1.31), (.12, -.11, 1.31), .035, shirt_dark, chest, outline=0)

    box("Belt", (0, -.012, .87), (.442, .29, .057), shoe, hips, bevel=.024, outline=0)
    box("Buckle", (0, -.165, .87), (.11, .026, .078), accent, hips, bevel=.012, outline=0)
    for i in range(3):
        x = -.16 + i * .04
        capsule("PatchStitch", (x, -.17, .97), (x+.01, -.17, .99), .006, shirt_dark, chest, outline=0)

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
        blob(f"Pupil{side}", (side * .105, -.29, 1.66), (.04, .017, .039), pupil, head, outline=0)
        blob(f"Iris{side}", (side*.105, -.306, 1.66), (.014, .009, .022), mouth, head, outline=0)
        capsule(f"Brow{side}", (side * .05, -.275, 1.79 - side * .01), (side * .19, -.25, 1.78 + side * .02),
                .022, mouth, head, outline=0)
    blob("Nose", (0, -.29, 1.585), (.03, .02, .02), skin_dark, head, outline=0)
    joints["mouth"] = blob("Mouth", (0, -.246, 1.49), (.11, .038, .046), mouth, head, outline=0)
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
    elif hair_style == "pillbox":
        blob("HairCap", (0, .02, 1.74), (.3, .27, .17), material("Hair2", (.12, .1, .08), .6), head)
        capsule("Pillbox", (0, -.02, 1.82), (0, -.02, 1.92), .17, hair, head, squash=(1, .95))
        capsule("HatBand", (0, -.02, 1.83), (0, -.02, 1.86), .175, accent, head, outline=0)
        for i in range(3):
            blob(f"Button{i}", (0, -.157, 1.2 - i * .1), (.022, .01, .022), accent, chest, outline=0)
        capsule("Strap", (-.2, -.155, 1.28), (.2, -.155, 1.28), .015, accent, chest, outline=0)
    elif hair_style == "toque":
        capsule("ToqueBand", (0, -.02, 1.8), (0, -.02, 1.9), .2, hair, head)
        for i in range(5):
            a = (i - 2) * .55
            blob(f"Puff{i}", (math.sin(a) * .13, math.cos(a) * .06 - .02, 2.0 + .03 * math.cos(a)), (.11, .11, .1), hair, head)
        capsule("Neckerchief", (-.1, -.13, 1.3), (.1, -.13, 1.3), .04, accent, chest, outline=0)
    elif hair_style == "bow":
        blob("HairCap", (0, .02, 1.74), (.32, .29, .2), hair, head)
        for side in (-1, 1):
            capsule(f"Pigtail{side}", (side * .3, .02, 1.72), (side * .36, .05, 1.5), .06, hair, head)
            blob(f"BowWing{side}", (side * .1, -.06, 1.94), (.09, .04, .07), accent, head)
        blob("BowKnot", (0, -.08, 1.93), (.04, .04, .04), accent, head)
    if costume >= 8:
        equip(hair_style, head, chest, hips, hair, shirt, accent)
    # Move the fitted shirt, head and both arms together, leaving the belt at the hips.
    chest.location.z += .025
    return joints


def lights_and_camera(scene):
    # Warm street-lamp key, cool moonlight rims from behind to separate the silhouette from the night.
    light("Key", "AREA", (1.6, -3.2, 3.4), (55, 0, 25), 300, (1, .78, .55), 2.5)
    light("Fill", "AREA", (-2.4, -2.6, 1.6), (70, 0, -40), 55, (.55, .7, 1), 3)
    light("RimL", "AREA", (-2, 2.2, 2.6), (-60, 0, -40), 380, (.55, .75, 1), 1.5)
    light("RimR", "AREA", (2, 2.2, 2.6), (-60, 0, 40), 380, (.55, .75, 1), 1.5)
    ortho_camera(scene, CELL_HEIGHT, (0, 0, 1.035 * CELL_HEIGHT / ORIGINAL_HEIGHT), tilt=10)


def ground(joints, lift, falling):
    """Use the supporting sole, then the hip/shoulder on the ground during a fall."""
    hips = joints["hips"]
    hips.location.z = .86
    bpy.context.view_layer.update()
    meshes = [obj for obj in bpy.context.scene.objects if obj.type == "MESH"]
    supports = meshes if falling else [obj for obj in meshes if obj.name.startswith("Sole.")]
    floor = min((obj.matrix_world @ v.co).z for obj in supports for v in obj.data.vertices)
    hips.location.z += lift - floor
    if falling:
        # Follow the centre of the changing silhouette so the square covers the whole fall.
        edges = [(obj.matrix_world @ v.co).x for obj in meshes for v in obj.data.vertices]
        hips.location.x -= (min(edges) + max(edges)) / 2


def main():
    os.makedirs(OUT, exist_ok=True)
    motion = Motion(OUT)
    costumes = [STILL] if STILL is not None else [ONLY] if ONLY is not None else range(len(COSTUMES))
    for costume in costumes:
        scene = reset_scene(FRAME_W, FRAME_H, samples=48)
        joints = build(costume)
        lights_and_camera(scene)
        lips = joints["mouth"].scale.copy()
        for f in range(WALK + HIT + FALL):
            falling = f >= WALK + HIT
            scene.render.resolution_x = scene.render.resolution_y if falling else FRAME_W * 2
            if f < WALK:
                lift = motion.stride(joints, costume, f / WALK)
            else:
                lift = 0
                t = (f-WALK-HIT) / (FALL-1) if falling else (f-WALK) / (HIT-1)
                motion.impact(joints, costume, t, falling)
            # One short gasp on impact, then close the jaw as the character recovers.
            gasp = .16 * math.sin(f * math.tau / WALK) if f < WALK else .83 * math.sin(min(1, (t+.04)*1.7)*math.pi)
            joints["mouth"].scale.z = lips.z * (1 + gasp)
            ground(joints, lift, falling)
            render(scene, os.path.join(OUT, f"c{costume}_{f:02d}.png"))
            if STILL is not None:
                break


main()
