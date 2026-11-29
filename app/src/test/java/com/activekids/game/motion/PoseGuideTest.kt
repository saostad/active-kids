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
        for (prompt in PosePrompt.entries.filter { it.advanced }) {
            assertTrue(prompt.name, prompt.matches(prompt.guide.toTestPose(120f), 0.3f))
            assertTrue(prompt.name, prompt.matches(prompt.guide.toTestPose(280f), 0.3f))
        }
    }

    @Test
    fun warriorRequiresTheRequestedKneeAndVisibleFeet() {
        val prompt = PosePrompt.WARRIOR_LEFT
        val matching = prompt.guide.toTestPose()
        assertFalse(prompt.matches(PoseGuide.WARRIOR.mirrored().toTestPose(), 0.3f))
        assertFalse(prompt.matches(matching.copy(leftLeg = matching.leftLeg?.copy(ankle = null)), 0.3f))
        assertFalse(prompt.matches(PoseGuide.WINGS.toTestPose(), 0.3f))
    }

    @Test
    fun goddessRequiresBentElbowsAndAWideStance() {
        val prompt = PosePrompt.GODDESS
        val matching = prompt.guide.toTestPose()
        assertFalse(prompt.matches(matching.copy(right = PoseGuide.WINGS.toTestPose().right), 0.3f))
        assertFalse(prompt.matches(matching.copy(rightLeg = PoseGuide.REST.toTestPose().rightLeg), 0.3f))
    }
}
