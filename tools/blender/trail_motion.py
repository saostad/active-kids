"""Bake the Trail Dash bone table after trail_cast.py, preserving scenery and meshes.

    uv run --no-project --python 3.13 --with bpy==5.3.1 python tools/blender/trail_motion.py

TRW1 stores 3x4 skinning transforms in track space (+Y up, +Z ahead). Only the
simulation moves a racer through the world. The source root never moves the camera.
"""
import math
from pathlib import Path
import struct
import sys
import tempfile

import bpy  # Load Blender's mathutils in standalone Python.
from mathutils import Matrix, Vector
import numpy as np

from ajian_motion import MotionTracks, smooth
from trail_cast import ASSETS, CAST
from trail_rail import read_world
from trail_world import JOINTS, RUN, BOOST

# Keep the order and intervals in sync with TrailAnimation.kt.
AIR_STEPS, LAND_STEPS = 20, 8
CLIPS = ("forward", "backR", "backL", "sideR", "sideL", "flip")
# Shoulder spread, forward lean and head cant in degrees. The alternating
# footfalls belong to the source motion. Pip and Lumi push off with both feet.
STYLE = {
    "dash": (14, 12, 3), "volt": (21, 10, 6), "nova": (25, 9, -6), "blaze": (18, 16, -4),
    "orbit": (14, 6, 2), "pip": (41, 13, 8), "ember": (44, 16, -5), "nori": (61, 14, 7),
    "lumi": (24, 8, -7), "echo": (63, 11, 5), "pebble": (16, 7, -3), "kite": (33, 18, 8),
}
# Rest centres in the shared track-space skeleton, in the same order as JOINTS.
PIVOTS = [(0, .82, 0), (0, .9, 0), (0, 1.38, .025), (0, 1.54, -.05)] + [
    (x*s, y, z) for s in (1, -1) for x, y, z in (
        (.108, .84, 0), (.115, .48, -.005), (.12, .168, 0), (.177, 1.175, .013), (.243, .956, .004))]
rad = math.radians


def turn(pitch=0, yaw=0, roll=0):
    return Matrix.Rotation(yaw, 3, 'Y') @ Matrix.Rotation(roll, 3, 'Z') @ Matrix.Rotation(pitch, 3, 'X')


def aim(vector, target):
    return Vector(vector).rotation_difference(Vector(target)).to_matrix()


class Rig:
    def __init__(self, mesh):
        # Ground the actual soles, including each costume's different tread.
        scale, count, _ = struct.unpack_from('<fII', mesh, 1 + mesh[0])
        v = np.frombuffer(mesh, '<i2', count * 8, 13 + mesh[0]).reshape(-1, 8)
        self.shoes = {i: v[v[:, 3] == i, :3].astype(float) * (scale / 32767) for i in (6, 11)}

    def joint(self, index, parent, rotation):
        pivot = Vector(PIVOTS[index])
        m = rotation.to_4x4()
        m.translation = pivot - rotation @ pivot
        self.parts[index] = self.parts[parent] @ m if parent is not None else m

    def face(self, pitch, yaw, roll, spring):
        # Head orientation is absolute. Its pivot follows the spine, and the ears
        # and quills follow the skull instead of getting left behind on a turn.
        self.joint(2, 1, self.parts[1].to_3x3().transposed() @ turn(pitch, yaw, roll))
        self.joint(3, 2, turn(spring))

    def finish(self, lift, free=0):
        floor = min((points @ np.array(self.parts[i][1][:3])).min() + self.parts[i][1][3]
                    for i, points in self.shoes.items())
        # Ground contact fades away after push-off. Never pin a tucked shoe to the road.
        dy = lift - (1 - free) * floor
        data = bytearray()
        for m in self.parts:
            m[1][3] += dy
            data.extend(struct.pack('<12f', *(a for row in list(m)[:3] for a in row)))
        return data

    def run(self, tracks, name, phase, boost):
        self.parts = [None] * len(JOINTS)
        spread, lean, cant = STYLE[name]
        paired = name in ("pip", "lumi")
        # One complete stride between matching contacts in naturalRun.
        x, height, angles = tracks.sample("move/naturalRun", 181 + phase * 41)
        hips = angles("hips")
        spine = angles("spine", "chest")
        beat = math.tau * phase
        drive = rad(lean + (14 if boost else 0))
        self.joint(0, None, turn(hips.x, -hips.z, 0 if paired else hips.y*.65))
        self.parts[0][0][3] += x
        self.joint(1, 0, turn(spine.x + drive, -spine.z, spine.y*.72))
        self.face(.4*drive + .045*math.sin(beat*2 - .6), -.4*spine.z,
                  rad(cant)*math.sin(beat), .14*math.sin(2*beat-.7))
        for sign, i, side in ((1, 4, 'left'), (-1, 9, 'right')):
            leg = 'left' if paired else side
            thigh, knee, foot = (angles(leg+k) for k in ('UpperLeg','LowerLeg','Foot'))
            self.joint(i, 0, turn(thigh.x*1.12, -thigh.z*.4*sign if paired else -thigh.z*.4,
                                  sign*.085 + (0 if paired else thigh.y*.36)))
            self.joint(i+1, i, turn(knee.x*1.05))
            self.joint(i+2, i+1, turn(foot.x, -foot.z*.4))
            arm = angles(side+'Shoulder', side+'UpperArm')
            elbow = angles(side+'LowerArm')
            swing = arm.x - drive*.45
            if paired:
                swing = .5 * math.cos(beat - .3)
            elif name in ('echo', 'nori'):
                swing *= .58
            self.joint(i+3, 1, turn(swing + (.45 if boost else 0), 0,
                                    sign * rad(spread + 6*math.sin(beat))))
            self.joint(i+4, i+3, turn(elbow.x * (.47 if boost or spread > 40 else .89)))
        return self.finish(max(0, height-.877))

    def leap(self, tracks, name, clip, t, landing=False):
        self.parts = [None] * len(JOINTS)
        spread, _, cant = STYLE[name]
        # The launch, hang and foot strike come from one running jump. Keep its
        # contact and compression frames adjacent across the two playback clips.
        frame = 118 + 16*t if landing else 98 + 20*t
        _, _, angles = tracks.sample("jump/ShortLeft", frame)
        side = -1 if clip.endswith("L") else 1
        back = clip.startswith("back")
        glance = back or clip.startswith("side")
        tuck = clip == "flip"
        air = 0 if landing else smooth(t*4)*smooth((1-t)*4)
        # Look first, follow with the shoulders, then unwind before the shoes land.
        gaze = smooth(t/.34)*smooth((1-t)/.39) if glance else 0
        twist = smooth(t/.42)*smooth((1-t)/.44) if glance else 0
        yaw = side*rad(46 if back else 16)*twist
        hips = angles('hips')
        chest = angles('spine', 'chest')
        self.joint(0, None, turn(hips.x - .10*air, yaw, .05*side*twist))
        self.joint(1, 0, turn(chest.x + .09 - .15*twist + (.49*air if tuck else 0),
                              side*rad(42 if back else 31)*gaze, -.11*side*twist))
        sweep = 2*t - 1
        tilt = rad(cant) + .09*math.sin(t * math.tau)
        self.face(.12 + (.68 if tuck else -.06 + .15*sweep)*air, side*rad(173 if back else 113)*gaze,
                  tilt*air - .12*side*gaze, (.10 - .24*sweep)*air)
        for sign, i, limb in ((1, 4, 'left'), (-1, 9, 'right')):
            thigh, knee, foot = (angles(limb+k) for k in ('UpperLeg','LowerLeg','Foot'))
            # Show the near knee, opening the legs as the trailing foot comes through.
            front = sign == (side if back else -1)
            if tuck:
                bend, reach = 1.95, -1.49
            elif name in ("pip", "lumi") and not back:
                bend, reach = 1.84 - .42*sweep, -.86 + sign*.21 + .39*sweep
            elif front:
                bend, reach = 1.20 + .30*sweep, -1.17 + .45*sweep
            else:
                bend, reach = 1.46 - .33*sweep, .13 - .5*sweep
            self.joint(i, 0, turn(thigh.x*(1-air) + reach*air, 0, sign * (.12+.17*air)))
            self.joint(i+1, i, turn(knee.x*(1-air) + bend*air))
            self.joint(i+2, i+1, turn(foot.x*(1-air) - .34*air))
            arm = angles(limb+'UpperArm')
            elbow = angles(limb+'LowerArm')
            upper = turn(arm.x*.68, 0, sign*rad(spread))
            lower = turn(elbow.x*.62)
            # Give the near hand a small salute. Aim in track space, then express
            # each rotation in the parent frame so the elbow and wrist stay joined.
            wave = back and sign == side
            if tuck:
                u, v = (sign*.16,-.8,.53), (sign*.1,-.3,1)
            elif wave:
                # Wave beside the cheek without covering the eyes from the chase camera.
                u = (sign, .02, -.11)
                v = (sign, .64 + .55*math.sin(4*math.pi*t + rad(cant)), -.1)
            else:
                lift = .38*math.cos(math.pi*t) + rad(spread - 30)
                u = (sign, -.64 + lift, -.19 + .31*sign)
                v = (sign, -.04 + lift + cant*.025, .33)
            absolute = aim((sign*.066,-.219,-.009), u)
            forearm = aim((sign*.064,-.265,.042), v)
            lifted = self.parts[1].to_3x3().transposed() @ absolute
            self.joint(i+3, 1, upper.lerp(lifted, air))
            self.joint(i+4, i+3, lower.lerp(absolute.transposed() @ forearm, air))
        return self.finish(0, air)


def bake(target, cache):
    source = target.read_bytes()
    meshes, rig = read_world(source)
    joints, frames = rig[:2]
    names = ['dash', 'volt', 'nova', 'blaze', *CAST]
    size = joints * 48
    assert joints == len(PIVOTS) == len(JOINTS) and len(rig) == 2+len(names)*frames*size
    tracks = MotionTracks(cache, ['move/naturalRun','jump/ShortLeft'])
    count = RUN + BOOST + 3 + len(CLIPS)*(AIR_STEPS+1) + LAND_STEPS+1
    out = bytearray((joints, count))
    for index, name in enumerate(names):
        actor = Rig(meshes[name])
        for boost, steps in ((False, RUN), (True, BOOST)):
            for f in range(steps):
                out.extend(actor.run(tracks, name, f/steps, boost))
        # Slide, cart seat and kick are authored in the original character rig.
        start = 2 + (index*frames + RUN + BOOST)*size
        out.extend(rig[start:start+3*size])
        for clip in CLIPS:
            for f in range(AIR_STEPS+1):
                out.extend(actor.leap(tracks, name, clip, f/AIR_STEPS))
        for f in range(LAND_STEPS+1):
            out.extend(actor.leap(tracks, name, 'forward', f/LAND_STEPS, landing=True))
    assert len(out) == 2 + len(names)*count*size
    target.write_bytes(source[:-len(rig)] + out)
    print(f"{len(names)} racers, {count} poses each, {joints} joints")


if __name__ == '__main__':
    with tempfile.TemporaryDirectory() as tmp:
        bake(ASSETS/'world.bin', Path(sys.argv[1]) if len(sys.argv) > 1 else Path(tmp))
