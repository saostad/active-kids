"""Game-menu icons starring the Active Kids runners, posed for each activity.

    blender -b --factory-startup -P menu_icons.py -- OUT_DIR [--only NAME]
"""
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import bpy  # noqa: E402
from kit import blob, material, ortho_camera, render, reset_scene  # noqa: E402
from trail_runner import RUNNERS, build, look_lights, run_pose  # noqa: E402

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = os.path.abspath(ARGS[0] if ARGS else "menu_icons")
ONLY = ARGS[ARGS.index("--only") + 1] if "--only" in ARGS else None
SIZE = 256
r = math.radians


def neutral(j):
    run_pose(j, 0)
    for name in ("hips", "chest", "neck", "head"):
        j[name].rotation_euler = (0, 0, 0)
    j["hips"].location.z = .74
    for side in ("L", "R"):
        for part in ("thigh", "knee", "shoulder", "elbow"):
            j[f"{part}.{side}"].rotation_euler = (0, 0, 0)


def freeze_dance(j):
    """Mid-dance freeze: one arm pointing up, hip popped, knee lifted."""
    neutral(j)
    j["hips"].rotation_euler = (0, r(-8), r(-10))
    j["chest"].rotation_euler = (0, r(10), r(8))
    j["head"].rotation_euler = (0, r(-12), r(10))
    j["shoulder.R"].rotation_euler = (0, r(-150), 0)
    j["elbow.R"].rotation_euler = (0, r(-10), 0)
    j["shoulder.L"].rotation_euler = (r(-30), r(50), 0)
    j["elbow.L"].rotation_euler = (0, r(-100), 0)
    j["thigh.R"].rotation_euler = (r(-60), r(-25), 0)
    j["knee.R"].rotation_euler = (r(80), 0, 0)
    j["thigh.L"].rotation_euler = (0, r(8), 0)


def tree_pose(j):
    """Yoga tree: stand on the left leg, right sole on the inner left knee, palms together overhead."""
    neutral(j)
    j["thigh.R"].rotation_euler = (r(-20), r(-80), 0)
    j["knee.R"].rotation_euler = (0, r(130), 0)
    j["thigh.L"].rotation_euler = (0, r(3), 0)
    j["shoulder.R"].rotation_euler = (0, r(-160), 0)
    j["elbow.R"].rotation_euler = (0, r(10), 0)
    j["shoulder.L"].rotation_euler = (0, r(160), 0)
    j["elbow.L"].rotation_euler = (0, r(-10), 0)


def warrior_pose(j):
    """Yoga warrior II: wide stance, front knee bent, arms stretched out to both sides."""
    neutral(j)
    j["hips"].location.z = .66
    j["thigh.R"].rotation_euler = (0, r(-38), 0)
    j["knee.R"].rotation_euler = (0, r(28), 0)
    j["thigh.L"].rotation_euler = (0, r(32), 0)
    j["shoulder.R"].rotation_euler = (0, r(-90), 0)
    j["shoulder.L"].rotation_euler = (0, r(90), 0)
    j["head"].rotation_euler = (0, 0, r(25))


def jumping_jack(j):
    """Morning workout: star jump with arms up and legs apart."""
    neutral(j)
    j["hips"].location.z = .8
    j["thigh.R"].rotation_euler = (0, r(-22), 0)
    j["thigh.L"].rotation_euler = (0, r(22), 0)
    j["shoulder.R"].rotation_euler = (0, r(-140), 0)
    j["shoulder.L"].rotation_euler = (0, r(140), 0)
    j["head"].rotation_euler = (r(-8), 0, 0)


def bubble(name, center, radius, tint):
    """A soap bubble: a clear tinted film with a bright window highlight."""
    film = material(f"{name}Film", tint, .05)
    bsdf = film.node_tree.nodes["Principled BSDF"]
    bsdf.inputs["Coat Weight"].default_value = 1
    # Thin-film look: clear in the middle, bright glowing rim at grazing angles.
    nodes, links = film.node_tree.nodes, film.node_tree.links
    facing = nodes.new("ShaderNodeLayerWeight")
    facing.inputs["Blend"].default_value = .5
    rim = nodes.new("ShaderNodeMath")
    rim.operation = "POWER"
    rim.inputs[1].default_value = 2.2
    links.new(facing.outputs["Facing"], rim.inputs[0])
    alpha = nodes.new("ShaderNodeMapRange")
    alpha.inputs["To Min"].default_value = .12
    alpha.inputs["To Max"].default_value = .95
    links.new(rim.outputs[0], alpha.inputs["Value"])
    links.new(alpha.outputs["Result"], bsdf.inputs["Alpha"])
    glow = nodes.new("ShaderNodeMath")
    glow.operation = "MULTIPLY"
    glow.inputs[1].default_value = 2.5
    links.new(rim.outputs[0], glow.inputs[0])
    bsdf.inputs["Emission Color"].default_value = (*(c * .85 + .15 for c in tint), 1)
    links.new(glow.outputs[0], bsdf.inputs["Emission Strength"])
    film.surface_render_method = "BLENDED"
    blob(name, center, (radius,) * 3, film, None, outline=0, segments=(48, 32))
    shine = material(f"{name}Shine", (1, 1, 1), .1, (1, 1, 1))
    blob(f"{name}Glint", (center[0] - radius * .4, center[1] - radius, center[2] + radius * .42),
         (radius * .16, radius * .05, radius * .12), shine, None, outline=0)


def bubble_reach(j):
    """Bubble Pop: one hand stretched up to pop a bubble, more bubbles drifting by."""
    neutral(j)
    j["hips"].rotation_euler = (0, r(6), 0)
    j["chest"].rotation_euler = (0, r(-8), 0)
    j["head"].rotation_euler = (r(-14), r(-6), 0)
    j["shoulder.R"].rotation_euler = (0, r(-158), 0)
    j["elbow.R"].rotation_euler = (0, r(-8), 0)
    j["shoulder.L"].rotation_euler = (r(-25), r(40), 0)
    j["elbow.L"].rotation_euler = (0, r(-70), 0)
    j["thigh.L"].rotation_euler = (r(-50), r(6), 0)
    j["knee.L"].rotation_euler = (r(75), 0, 0)
    bubble("BubbleBig", (.5, -.3, 1.86), .26, (.35, .75, 1))
    bubble("BubblePink", (-.66, -.3, 1.72), .2, (1, .45, .75))
    bubble("BubbleGold", (-.68, -.3, .98), .15, (1, .82, .3))


ICONS = {
    "bubble_pop": ("dash", bubble_reach),
    "freeze_dance": ("dash", freeze_dance),
    "yoga_trainer": ("nova", tree_pose),
    "yoga_flow": ("volt", warrior_pose),
    "morning_workout": ("blaze", jumping_jack),
}


def main():
    os.makedirs(OUT, exist_ok=True)
    for name, (runner, pose) in ICONS.items():
        if ONLY and name != ONLY:
            continue
        scene = reset_scene(SIZE, SIZE)
        scene.view_settings.exposure = .45
        joints = build(RUNNERS[runner])
        look_lights()
        ortho_camera(scene, 2.45 if name != "bubble_pop" else 2.75, (0, 0, 1.08 if name != "bubble_pop" else 1.2), yaw=-10, tilt=4)
        pose(joints)
        render(scene, os.path.join(OUT, f"{name}.png"))


if __name__ == "__main__":
    main()
