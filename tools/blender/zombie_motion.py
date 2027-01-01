"""Retarget a few Ajian 6.5 body tracks onto the original Zombie Street rig at art-build time.

The source walks include world travel. Only lateral weight transfer and articulation belong
in a sprite. StreetWalker owns the approach, knockback and contact time in the game.
"""
import hashlib
import json
import math
from pathlib import Path
from urllib.request import urlopen

from mathutils import Quaternion


SOURCE = "https://raw.githubusercontent.com/Ajian-Motion/ajian-motion/f2fcfedcf6abe4a17a82ee0635134a606dac328e/"
TRACKS = {
    "rig": "04c65909c83ddf579e0f2dcae7412e77e77e35f1032abc9f4865bfce660f42af",
    "move/firstwalk": "901ed5f2760dd76a97dff1dce94c225e50c85c5ed18fc9d97861f79f807523d3",
    "move/longStep": "3c07a563df3aed37551404e7ea150679e0c36ef1eb108aefa30e68e974d3ee34",
    "move/naturalRun": "ee470475a48ccc7f38bf2cbb039d8799c3a902d905366ba2ba8b456e8a886be3",
    "regain/CatchFromRush14": "c33df5c57e9f54a25f6e99c5da30a3425a3302ee57c97819bd06acb8d5aa542b",
}
# Matched left and right contacts in the 60 Hz tracks. End sample is not repeated.
LOOPS = (("move/firstwalk", 6, 69), ("move/longStep", 128, 74), ("move/naturalRun", 181, 41))
WALK, HIT, FALL = 24, 12, 12
Z_UP = Quaternion((1, 0, 0), math.pi / 2)
rad = math.radians


def read_track(directory, name):
    path = Path(directory) / (name.split("/")[-1] + ".json")
    if not path.exists():
        url = SOURCE + ("" if name == "rig" else "Motions/JSON/") + name + ".json"
        with urlopen(url) as response:
            data = response.read()
    else:
        data = path.read_bytes()
    if hashlib.sha256(data).hexdigest() != TRACKS[name]:
        raise ValueError(f"Ajian Motion checksum mismatch for {name}")
    if not path.exists():
        path.write_bytes(data)
    return json.loads(data)


def smooth(x):
    x = min(max(x, 0), 1)
    return x * x * (3 - 2 * x)


class Motion:
    def __init__(self, directory):
        rig = read_track(directory, "rig")
        self.offset = {name: 3 + 4 * i for i, name in enumerate(rig["names"])}
        self.tracks = {k: read_track(directory, k)["poses"] for k in TRACKS if k != "rig"}

    def sample(self, track, t):
        a, b = self.tracks[track][int(t):int(t) + 2]
        f = t % 1

        def angles(*chain):
            # XYZW local quaternions, Y up. Fold the source spine into the single chest.
            q = Quaternion()
            for part in chain:
                i = self.offset[part]
                start = Quaternion((a[i+3], *a[i:i+3])).normalized()
                end = Quaternion((b[i+3], *b[i:i+3])).normalized()
                q = q @ start.slerp(end, f)
            return (Z_UP @ q @ Z_UP.inverted()).to_euler()

        return a[0] + f * (b[0] - a[0]), a[1] + f * (b[1] - a[1]), angles

    def stride(self, j, costume, phase):
        runner = costume in (6, 9, 10)
        track, start, period = LOOPS[2 if runner else costume % 2]
        # One shortened step for the limping visitors. Preserve a continuous cycle.
        limp = (0, .10, -.13, .08, -.08, .12, 0, -.055)[costume % 8]
        t = phase * math.tau
        x, height, angles = self.sample(track, start + period * (phase + limp * math.sin(t)))
        pelvis = angles("hips")
        chest = angles("spine", "chest")
        # Keep the zombie reach instead of copying the human arm rest pose.
        droop = (9, -6, 13, -9, 5, -12, -3, 2)[costume % 8]
        j["hips"].location.x = x * (1.45 if not runner else 1)
        j["hips"].rotation_euler = pelvis
        j["chest"].rotation_euler = (chest.x + rad(10 if runner else 7), chest.y - x * 2, chest.z * 1.18)
        j["neck"].rotation_euler = angles("neck")
        j["head"].rotation_euler = (rad(-7 + 4 * math.sin(2*t - .6)), rad(droop) + x * 2, -chest.z * .65)
        for sign, side, name in ((-1, "L", "left"), (1, "R", "right")):
            leg = angles(name + "UpperLeg")
            knee = angles(name + "LowerLeg")
            foot = angles(name + "Foot")
            arm = angles(name + "Shoulder", name + "UpperArm")
            elbow = angles(name + "LowerArm")
            bend = rad(8 if costume in (7, 8, 23) else 4)
            j["thigh."+side].rotation_euler = (leg.x - bend, leg.y*.65, leg.z)
            j["knee."+side].rotation_euler = (knee.x + 2*bend, knee.y, knee.z)
            j["ankle."+side].rotation_euler = (foot.x - bend, foot.y, foot.z)
            swing = arm.x * (.95 if runner else .78)
            j["shoulder."+side].rotation_euler = (
                swing + rad(sign * droop - (4 if runner else 12)), arm.y*.28, arm.z*.46 - sign*.09)
            j["elbow."+side].rotation_euler = (elbow.x*.37 - .14, 0, sign * rad(5 + 5*math.sin(t-.45)))
        # Keep the short flight between running contacts, absent from walking cycles.
        return max(0, height - .885) * 1.6 if runner else 0

    def impact(self, j, costume, t, falling):
        # Contact → recoil → bracing step → stand or collapse. Time belongs to the hit,
        # not a reversed playback of raised arms. Sample the off-balance part of track 53.
        heavy = costume in (7, 8, 23)
        recoil = .82 if heavy else 1.
        clap = recoil * smooth(t * 6 + .4) * (1 - smooth((t - .15) * 3))
        brace = smooth((t - .08) * 4) * (1 - smooth((t - .58) / .42))
        x, height, angles = self.sample("regain/CatchFromRush14", 60 + 48 * t)
        sink = max(0, .88 - height) * brace * (1.3 if heavy else 1)
        twist = -1 if costume % 2 else 1
        fall = smooth((t - .14) / .76) if falling else 0
        settle = math.sin(math.pi * smooth((t - .80) / .20)) if falling else 0
        chest = angles("spine", "chest")
        j["hips"].location.x = (x + .05) * brace + .035 * clap
        j["hips"].rotation_euler = (rad(-8*clap), rad(8*clap + 86*fall - 5*settle), chest.z*.3*brace)
        j["chest"].rotation_euler = (rad(10 - 24*clap) + chest.x*brace, rad(-12*brace), rad(15*clap) + chest.z*brace)
        j["neck"].rotation_euler = (rad(-10*clap), rad(8*brace), 0)
        j["head"].rotation_euler = (rad(-9*clap + 12*brace), rad((7 - 16*clap)*twist + 10*fall), rad(-12*brace))
        for sign, side, name in ((-1, "L", "left"), (1, "R", "right")):
            bend = .21 + 2.1*sink + angles(name+"LowerLeg").x*.47*brace + rad(65*fall)
            step = sign * (.09 + .23*brace + .13*fall)
            j["thigh."+side].rotation_euler = (-bend*.54 + step, -sign*.08, 0)
            j["knee."+side].rotation_euler = (bend, 0, 0)
            j["ankle."+side].rotation_euler = (-bend*.46 - step, 0, sign*.1)
            j["shoulder."+side].rotation_euler = (
                rad(-10 - (35 + sign * 12)*clap + 22*brace + 45*fall),
                rad(12*sign*clap), sign * rad(8*clap + 9*brace - 22*fall))
            j["elbow."+side].rotation_euler = (rad(-8 - 29*clap - 25*fall), 0, -sign*.14)
