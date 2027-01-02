"""Retarget a few Ajian 6.5 body tracks onto the original Zombie Street rig at art-build time.

The source walks include world travel. Only lateral weight transfer and articulation belong
in a sprite. StreetWalker owns the approach, knockback and contact time in the game.
"""
import math

from ajian_motion import MotionTracks, smooth

# Matched left and right contacts in the 60 Hz tracks. End sample is not repeated.
LOOPS = (("move/firstwalk", 6, 69), ("move/longStep", 128, 74), ("move/naturalRun", 181, 41))
WALK, HIT, FALL = 24, 12, 12
rad = math.radians


class Motion(MotionTracks):
    def __init__(self, directory):
        super().__init__(directory, [name for name, _, _ in LOOPS] + ["regain/CatchFromRush14"])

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
