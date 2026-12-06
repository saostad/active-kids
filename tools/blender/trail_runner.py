"""Trail Dash runner sprite renderer.

Builds four original cartoon kid runners from jointed primitives and renders, per runner, square
transparent frames: a front portrait, an 8-frame sprint seen from behind, a slide and a tucked jump.
Run through render_trail_runners.sh, which packs one sheet per runner.

    blender -b --factory-startup -P trail_runner.py -- OUT_DIR [--still RUNNER | --only RUNNER]
"""
import math
import os
import sys

import bpy

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from kit import blob, box, capsule, joint, light, material, ortho_camera, render, reset_scene, use_outline  # noqa: E402

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = os.path.abspath(ARGS[0] if ARGS else "runner_frames")
STILL = ARGS[ARGS.index("--still") + 1] if "--still" in ARGS else None
ONLY = ARGS[ARGS.index("--only") + 1] if "--only" in ARGS else None
FRAME = 288
RUN_FRAMES = 8
SCALE = 1.95
TARGET = (0, 0, .95)

RUNNERS = {
    "dash": dict(skin=(.86, .62, .46), top=(.12, .42, .95), trim=(.95, .97, 1), bottom=(.10, .14, .32),
                 shoe=(.96, .96, .98), sole=(1, .55, .12), hair=(.52, .32, .16), style="cap", emblem="chevron"),
    "volt": dict(skin=(.96, .76, .62), top=(1, .80, .08), trim=(.10, .10, .12), bottom=(.13, .13, .16),
                 shoe=(1, .82, .10), sole=(.10, .10, .12), hair=(.14, .13, .22), style="ponytail", emblem="bolt"),
    "nova": dict(skin=(.52, .34, .24), top=(.55, .33, .92), trim=(1, .86, .35), bottom=(.25, .18, .42),
                 shoe=(.97, .95, 1), sole=(1, .45, .72), hair=(.30, .17, .10), style="buns", emblem="star"),
    "blaze": dict(skin=(.92, .70, .54), top=(1, .48, .10), trim=(1, .88, .30), bottom=(.30, .12, .10),
                  shoe=(.85, .12, .10), sole=(.98, .96, .92), hair=(.78, .22, .08), style="curls", emblem="flame"),
}


def build(look):
    use_outline()
    skin = material("Skin", look["skin"], .5)
    blush = material("Blush", (1, .45, .45), .6)
    top = material("Top", look["top"], .55)
    trim = material("Trim", look["trim"], .5)
    bottom = material("Bottom", look["bottom"], .7)
    shoe = material("Shoe", look["shoe"], .4)
    sole = material("Sole", look["sole"], .45)
    hair = material("Hair", look["hair"], .32)
    eye_white = material("EyeWhite", (.98, .98, .98), .2)
    iris = material("Iris", (.18, .12, .08), .2)
    shine = material("Shine", (1, 1, 1), .1, emission=(1, 1, 1))
    mouth = material("Mouth", (.35, .08, .10), .5)

    hips = joint("hips", (0, 0, .74))
    chest = joint("chest", (0, 0, .86), hips)
    neck = joint("neck", (0, 0, 1.1), chest)
    head = joint("head", (0, 0, 1.16), neck)
    j = {"hips": hips, "chest": chest, "neck": neck, "head": head}

    for side, name in ((-1, "L"), (1, "R")):
        thigh = joint(f"thigh.{name}", (side * .1, 0, .72), hips)
        knee = joint(f"knee.{name}", (side * .1, 0, .41), thigh)
        capsule(f"Thigh.{name}", (side * .1, 0, .72), (side * .1, 0, .41), .075, bottom, thigh)
        capsule(f"Shin.{name}", (side * .1, 0, .41), (side * .1, 0, .14), .062, skin, knee)
        capsule(f"Sock.{name}", (side * .1, 0, .18), (side * .1, 0, .1), .066, trim, knee, outline=0)
        box(f"Shoe.{name}", (side * .1, -.05, .07), (.15, .29, .12), shoe, knee, bevel=.05)
        box(f"Sole.{name}", (side * .1, -.05, .018), (.155, .3, .04), sole, knee, bevel=.015, outline=0)
        capsule(f"Lace.{name}", (side * .1 - .04, -.13, .135), (side * .1 + .04, -.13, .135), .012, sole, knee, outline=0)
        j[f"thigh.{name}"], j[f"knee.{name}"] = thigh, knee
    box("Shorts", (0, 0, .74), (.36, .24, .2), bottom, hips, bevel=.07)

    box("Torso", (0, 0, .93), (.40, .25, .36), top, chest, bevel=.1)
    capsule("Hem", (-.19, 0, .77), (.19, 0, .77), .05, trim, chest, squash=(1, 2.3), outline=0)
    capsule("Collar", (-.1, -.02, 1.1), (.1, -.02, 1.1), .04, trim, chest, squash=(1, 2.4), outline=0)
    for side in (-1, 1):
        capsule(f"Stripe{side}", (side * .2, -.03, 1.06), (side * .2, -.03, .8), .022, trim, chest, outline=0)
    emblem(look["emblem"], trim, chest)

    for side, name in ((-1, "L"), (1, "R")):
        shoulder = joint(f"shoulder.{name}", (side * .24, 0, 1.04), chest)
        elbow = joint(f"elbow.{name}", (side * .27, 0, .84), shoulder)
        capsule(f"Sleeve.{name}", (side * .23, 0, 1.05), (side * .27, 0, .85), .07, top, shoulder)
        capsule(f"Forearm.{name}", (side * .27, 0, .84), (side * .28, 0, .66), .052, skin, elbow)
        capsule(f"Band.{name}", (side * .275, 0, .72), (side * .278, 0, .68), .058, trim, elbow, outline=0)
        blob(f"Fist.{name}", (side * .28, -.01, .6), (.065, .065, .07), skin, elbow)
        j[f"shoulder.{name}"], j[f"elbow.{name}"] = shoulder, elbow

    capsule("Neck", (0, 0, 1.08), (0, 0, 1.18), .055, skin, neck)
    blob("Head", (0, 0, 1.4), (.27, .25, .26), skin, head)
    blob("Chin", (0, -.07, 1.27), (.17, .14, .1), skin, head, outline=0)
    for side in (-1, 1):
        blob(f"Ear{side}", (side * .265, 0, 1.39), (.045, .03, .065), skin, head)
        blob(f"Eye{side}", (side * .1, -.225, 1.42), (.062, .03, .078), eye_white, head, outline=.006)
        blob(f"Iris{side}", (side * .095, -.248, 1.41), (.038, .015, .05), iris, head, outline=0)
        blob(f"Shine{side}", (side * .085 - .012, -.262, 1.435), (.013, .006, .016), shine, head, outline=0)
        capsule(f"Brow{side}", (side * .05, -.24, 1.53), (side * .15, -.22, 1.545 - side * 0), .016, hair, head, outline=0)
        blob(f"Blush{side}", (side * .17, -.2, 1.33), (.045, .015, .025), blush, head, outline=0)
    blob("Nose", (0, -.255, 1.36), (.025, .02, .02), skin, head, outline=0)
    capsule("Smile", (-.06, -.235, 1.3), (.06, -.235, 1.3), .022, mouth, head, outline=0)
    for side in (-1, 1):
        capsule(f"SmileCurl{side}", (side * .06, -.235, 1.3), (side * .085, -.225, 1.32), .016, mouth, head, outline=0)
    hairdo(look["style"], hair, trim, head)
    return j


def emblem(kind, mat, parent):
    """Back-of-shirt emblem: the runner is mostly seen from behind."""
    y = .128
    if kind == "chevron":
        for i in range(2):
            z = .9 + i * .09
            capsule(f"Chevron{i}a", (-.12, y, z), (0, y, z + .06), .022, mat, parent, outline=0)
            capsule(f"Chevron{i}b", (0, y, z + .06), (.12, y, z), .022, mat, parent, outline=0)
    elif kind == "bolt":
        pts = [(.05, 1.05), (-.05, .94), (.04, .94), (-.06, .8)]
        for i in range(3):
            capsule(f"Bolt{i}", (pts[i][0], y, pts[i][1]), (pts[i + 1][0], y, pts[i + 1][1]), .03, mat, parent, outline=0)
    elif kind == "star":
        for i in range(5):
            a = math.radians(90 + i * 72)
            capsule(f"Star{i}", (0, y, .94), (math.cos(a) * .1, y, .94 + math.sin(a) * .1), .028, mat, parent, outline=0)
    elif kind == "flame":
        for i, (x, z, w, h) in enumerate(((-.075, .9, .04, .08), (0, .93, .055, .12), (.075, .9, .04, .07))):
            blob(f"Flame{i}", (x, y, z), (w, .012, h), mat, parent, outline=0)


def hairdo(style, hair, accent, head):
    blob("HairCap", (0, .03, 1.47), (.28, .265, .22), hair, head)
    if style == "cap":
        # Backwards cap: the brim points behind the runner, toward the camera in the run frames.
        cap = material("Cap", (.95, .25, .2), .5)
        blob("Crown", (0, .02, 1.53), (.285, .27, .18), cap, head)
        box("Brim", (0, .3, 1.5), (.3, .2, .03), cap, head, bevel=.012)
        blob("Button", (0, .02, 1.71), (.03, .03, .02), cap, head, outline=0)
        capsule("Fringe", (-.16, -.2, 1.55), (.16, -.2, 1.55), .035, hair, head, squash=(1, 1.3))
    elif style == "ponytail":
        capsule("Fringe", (-.2, -.17, 1.56), (.2, -.17, 1.56), .05, hair, head, squash=(1, 1.3))
        blob("Tie", (0, .22, 1.62), (.05, .05, .05), accent, head)
        capsule("Tail1", (0, .26, 1.62), (0, .38, 1.48), .07, hair, head)
        capsule("Tail2", (0, .38, 1.48), (.02, .36, 1.3), .055, hair, head)
    elif style == "buns":
        capsule("Fringe", (-.18, -.17, 1.56), (.18, -.17, 1.56), .045, hair, head, squash=(1, 1.3))
        for side in (-1, 1):
            blob(f"Bun{side}", (side * .19, .04, 1.69), (.1, .1, .1), hair, head)
            capsule(f"BunTie{side}", (side * .14, .04, 1.62), (side * .16, .04, 1.64), .03, accent, head, outline=0)
    elif style == "curls":
        band = material("Headband", (.85, .12, .1), .5)
        capsule("Headband", (-.27, -.04, 1.52), (.27, -.04, 1.52), .04, band, head, squash=(1, 4.4))
        for i in range(9):
            a = math.radians(i * 40)
            blob(f"Curl{i}", (math.cos(a) * .22, math.sin(a) * .2 + .03, 1.6 + .04 * math.sin(a * 2)),
                 (.08, .08, .08), hair, head)
        blob("CurlTop", (0, .02, 1.7), (.14, .13, .09), hair, head)


def look_lights():
    light("Key", "AREA", (2.2, -2.5, 3.4), (50, 0, 40), 300, (1, .96, .9), 3)
    # The run frames look from behind, so the back gets a key of its own.
    light("BackKey", "AREA", (1.6, 3.2, 3.2), (-50, 0, 155), 360, (1, .96, .9), 3)
    light("Back", "AREA", (-1.8, 3, 3), (-55, 0, -150), 160, (.9, .95, 1), 3)
    light("Fill", "AREA", (-3, -1, 1.5), (80, 0, -70), 90, (.75, .85, 1), 3)
    light("Under", "AREA", (0, 0, -1.5), (180, 0, 0), 30, (1, .95, .85), 3)


def run_pose(j, phase):
    r = math.radians
    s = math.sin(phase * 2 * math.pi)
    c = math.cos(phase * 2 * math.pi)
    bounce = abs(c)
    j["hips"].location.z = .74 + .05 * bounce
    j["hips"].rotation_euler = (0, 0, r(10 * s))
    j["chest"].rotation_euler = (r(14), 0, r(-16 * s))
    j["neck"].rotation_euler = (r(-8), 0, r(6 * s))
    j["head"].rotation_euler = (0, 0, 0)
    for side, name in ((-1, "L"), (1, "R")):
        swing = s * -side
        behind = max(0.0, -swing)
        j[f"thigh.{name}"].rotation_euler = (r(-48 * swing), 0, 0)
        j[f"knee.{name}"].rotation_euler = (r(15 + 85 * behind + 20 * max(0.0, swing)), 0, 0)
        j[f"shoulder.{name}"].rotation_euler = (r(48 * swing), 0, r(side * -8))
        j[f"elbow.{name}"].rotation_euler = (r(-85), 0, 0)


def slide_pose(j):
    r = math.radians
    j["hips"].location.z = .33
    j["hips"].rotation_euler = (r(-25), 0, r(8))
    j["chest"].rotation_euler = (r(-20), 0, 0)
    j["neck"].rotation_euler = (r(25), 0, 0)
    j["head"].rotation_euler = (r(10), 0, 0)
    j["thigh.L"].rotation_euler = (r(-62), 0, r(-6))
    j["knee.L"].rotation_euler = (r(8), 0, 0)
    j["thigh.R"].rotation_euler = (r(-20), 0, r(10))
    j["knee.R"].rotation_euler = (r(115), 0, 0)
    j["shoulder.L"].rotation_euler = (r(-60), 0, r(35))
    j["elbow.L"].rotation_euler = (r(-30), 0, 0)
    j["shoulder.R"].rotation_euler = (r(50), 0, r(-50))
    j["elbow.R"].rotation_euler = (r(-20), 0, 0)


def tuck_pose(j):
    r = math.radians
    j["hips"].location.z = .7
    j["hips"].rotation_euler = (r(25), 0, 0)
    j["chest"].rotation_euler = (r(30), 0, 0)
    j["neck"].rotation_euler = (r(20), 0, 0)
    j["head"].rotation_euler = (r(10), 0, 0)
    for side, name in ((-1, "L"), (1, "R")):
        j[f"thigh.{name}"].rotation_euler = (r(-120), 0, r(side * 8))
        j[f"knee.{name}"].rotation_euler = (r(135), 0, 0)
        j[f"shoulder.{name}"].rotation_euler = (r(-75), 0, r(side * -12))
        j[f"elbow.{name}"].rotation_euler = (r(-60), 0, r(side * 20))


def portrait_pose(j):
    r = math.radians
    run_pose(j, 0)
    j["hips"].location.z = .74
    j["hips"].rotation_euler = (0, 0, r(-12))
    j["chest"].rotation_euler = (0, r(-4), r(8))
    j["neck"].rotation_euler = (0, r(6), 0)
    j["head"].rotation_euler = (r(-4), 0, r(10))
    j["thigh.L"].rotation_euler = (r(-6), 0, r(-6))
    j["knee.L"].rotation_euler = (r(10), 0, 0)
    j["thigh.R"].rotation_euler = (r(4), 0, r(6))
    j["knee.R"].rotation_euler = (r(4), 0, 0)
    # Fist pump on one side, hand on hip on the other.
    j["shoulder.R"].rotation_euler = (r(-8), r(-162), 0)
    j["elbow.R"].rotation_euler = (0, r(18), 0)
    j["shoulder.L"].rotation_euler = (0, r(40), 0)
    j["elbow.L"].rotation_euler = (0, r(-105), 0)


def main():
    os.makedirs(OUT, exist_ok=True)
    names = [STILL] if STILL else [ONLY] if ONLY else list(RUNNERS)
    for name in names:
        scene = reset_scene(FRAME, FRAME)
        scene.view_settings.exposure = .45  # Trail Dash roads are bright daytime scenes.
        joints = build(RUNNERS[name])
        look_lights()
        front = ortho_camera(scene, 1.88, (0, 0, .92), yaw=-18, tilt=6)
        portrait_pose(joints)
        render(scene, os.path.join(OUT, f"{name}_0portrait.png"))
        if STILL:
            continue
        bpy.data.objects.remove(front)
        ortho_camera(scene, SCALE, TARGET, yaw=196, tilt=14)
        for f in range(RUN_FRAMES):
            run_pose(joints, f / RUN_FRAMES)
            render(scene, os.path.join(OUT, f"{name}_1run{f:02d}.png"))
        slide_pose(joints)
        render(scene, os.path.join(OUT, f"{name}_2slide.png"))
        tuck_pose(joints)
        render(scene, os.path.join(OUT, f"{name}_3tuck.png"))


if __name__ == "__main__":
    main()
