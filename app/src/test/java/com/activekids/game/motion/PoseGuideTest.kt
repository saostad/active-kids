package com.activekids.game.motion

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

internal fun PoseGuide.toTestPose(scale: Float = 200f): MotionPose {
    fun Point.place() = Point(900f + x * scale, 550f + y * scale)
    fun GuideLimb.arm() = Arm(start.place(), end.place(), joint.place())
    fun GuideLimb.leg() = Leg(start.place(), joint.place(), end.place())
    return MotionPose(leftArm.arm(), rightArm.arm(), Point(900f, 550f), scale, leftLeg.leg(), rightLeg.leg())
}

class PoseGuideTest {
    @Test
    fun advancedPosesMatchAtDifferentBodyScales() {
        val guides = listOf(PoseGuide.WARRIOR, PoseGuide.TREE, PoseGuide.GODDESS, PoseGuide.TRIANGLE,
            PoseGuide.CHAIR, PoseGuide.CRESCENT, PoseGuide.VICTORY_STAR)
        for (guide in guides) {
            for (version in listOf(guide, guide.mirrored())) {
                assertTrue(version.matches(version.toTestPose(120f), 0.3f))
                assertTrue(version.matches(version.toTestPose(280f), 0.3f))
            }
        }
    }

    @Test
    fun warriorRequiresTheRequestedKneeAndVisibleFeet() {
        val guide = PoseGuide.WARRIOR
        val matching = guide.toTestPose()
        assertFalse(guide.matches(PoseGuide.WARRIOR.mirrored().toTestPose(), 0.3f))
        assertFalse(guide.matches(matching.copy(leftLeg = matching.leftLeg?.copy(ankle = null)), 0.3f))
        assertFalse(guide.matches(PoseGuide.WINGS.toTestPose(), 0.3f))
    }

    @Test
    fun goddessRequiresBentElbowsAndAWideStance() {
        val guide = PoseGuide.GODDESS
        val matching = guide.toTestPose()
        assertFalse(guide.matches(matching.copy(right = PoseGuide.WINGS.toTestPose().right), 0.3f))
        assertFalse(guide.matches(matching.copy(rightLeg = PoseGuide.REST.toTestPose().rightLeg), 0.3f))
    }
}
