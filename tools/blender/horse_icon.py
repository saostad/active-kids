"""Horse Jump menu icon: a chunky cartoon pony clearing a red-and-white show fence.

    blender -b --factory-startup -P horse_icon.py -- OUT.png
"""
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
from kit import blob, box, capsule, light, material, ortho_camera, render, reset_scene, use_outline  # noqa: E402

ARGS = sys.argv[sys.argv.index("--") + 1:] if "--" in sys.argv else []
OUT = os.path.abspath(ARGS[0] if ARGS else "horse_icon.png")
SIZE = 256


def lerp(a, b, t):
    return tuple(x + (y - x) * t for x, y in zip(a, b))


def fence(white, red, wood):
    for y in (-.85, .85):
        box("Post", (0, y, .55), (.16, .16, 1.1), wood, None, bevel=.03)
        blob("PostCap", (0, y, 1.12), (.11, .11, .06), red, None)
    for z, stripe in ((.42, red), (.78, white)):
        box("Rail", (0, 0, z), (.1, 1.7, .11), stripe, None, bevel=.03)
        for k in range(-3, 4, 2):
            band = white if stripe is red else red
            box("Band", (0, k * .2, z), (.115, .18, .125), band, None, bevel=.03, outline=0)
    blob("Turf", (0, 0, -.06), (1.6, 1.15, .16), material("Grass", (.18, .62, .22), .8), None)
    for x, y in ((-.5, -.95), (.45, -.9)):
        blob("Bush", (x, y, .12), (.24, .2, .2), material("Bush", (.12, .5, .18), .8), None)


def pony(coat, dark, light_coat, hoof, saddle):
    # Torso tilted nose-up for take-off, high over the fence.
    capsule("Body", (-.5, 0, 1.55), (.42, 0, 1.75), .34, coat, None, squash=(1, .92))
    capsule("Neck", (.38, 0, 1.78), (.66, 0, 2.22), .19, coat, None)
    capsule("Head", (.66, 0, 2.32), (.98, 0, 2.08), .18, coat, None)
    blob("Muzzle", (1.02, 0, 2.03), (.15, .15, .13), light_coat, None)
    for y in (-.07, .07):
        blob("Nostril", (1.14, y - .02, 2.02), (.02, .02, .02), dark, None, outline=0)
        capsule("Ear", (.66, y, 2.44), (.62, y * 1.4, 2.62), .045, coat, None)
    blob("EyeWhite", (.82, -.15, 2.3), (.07, .03, .08), material("White", (1, 1, 1), .3), None, outline=.01)
    blob("Eye", (.84, -.175, 2.3), (.045, .02, .055), material("Pupil", (.04, .03, .03), .2), None, outline=0)
    blob("Glint", (.855, -.19, 2.33), (.016, .01, .016), material("Glint", (1, 1, 1), .1, (1, 1, 1)), None, outline=0)
    blob("Blush", (.93, -.15, 2.17), (.05, .02, .03), material("Blush", (1, .55, .55), .6), None, outline=0)
    # Mane runs down the back of the neck; forelock flips forward between the ears.
    for i in range(6):
        p = lerp((.6, 0, 2.42), (.3, 0, 1.9), i / 5)
        blob("Mane", (p[0] - .08, 0, p[2]), (.11, .1, .12), dark, None)
    blob("Forelock", (.76, -.02, 2.46), (.09, .08, .07), dark, None)
    for i, (a, b, rad) in enumerate((((-.78, 0, 1.68), (-1.02, 0, 1.6), .11),
                                     ((-1.0, 0, 1.6), (-1.22, 0, 1.42), .1),
                                     ((-1.2, 0, 1.44), (-1.3, 0, 1.22), .08))):
        capsule(f"Tail{i}", a, b, rad, dark, None)
    # Saddle pad and saddle.
    box("Pad", (-.05, 0, 1.92), (.42, .62, .1), saddle, None, bevel=.04)
    blob("Saddle", (-.05, 0, 2.0), (.18, .2, .07), material("Leather", (.42, .22, .1), .45), None)
    # Front legs tucked tight, hind legs stretched back off the ground.
    for y in (-.16, .16):
        capsule("Forearm", (.36, y, 1.42), (.6, y, 1.2), .085, coat, None)
        capsule("Cannon", (.6, y, 1.2), (.42, y, 1.02), .07, coat, None)
        blob("Hoof", (.38, y, .99), (.08, .08, .06), hoof, None)
        capsule("Thigh", (-.45, y, 1.42), (-.78, y, 1.15), .1, coat, None)
        capsule("Shin", (-.78, y, 1.15), (-1.08, y, .98), .07, coat, None)
        blob("HindHoof", (-1.12, y, .96), (.08, .07, .07), hoof, None)


def main():
    scene = reset_scene(SIZE, SIZE, samples=96)
    scene.view_settings.exposure = -.15
    use_outline()
    fence(material("Rail", (.96, .96, .94), .5), material("RailRed", (.86, .12, .12), .45),
          material("Wood", (.95, .95, .92), .6))
    pony(material("Coat", (.9, .4, .1), .5), material("Mane", (.2, .08, .03), .55),
         material("CoatLight", (.98, .86, .7), .55), material("Hoof", (.18, .14, .12), .5),
         material("SaddlePad", (.2, .45, .95), .5))
    light("Key", "AREA", (2.5, -3, 4), (45, 0, 35), 520, (1, .96, .9), 3)
    light("Fill", "AREA", (-3, -2.5, 2), (70, 0, -55), 160, (.8, .88, 1), 3)
    light("Rim", "AREA", (-1, 3, 3), (-50, 0, 180), 200, (1, 1, 1), 3)
    ortho_camera(scene, 3.3, (-.1, 0, 1.25), yaw=-22, tilt=8)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    render(scene, OUT)


if __name__ == "__main__":
    main()
