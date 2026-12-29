package com.activekids.game.motion

import com.activekids.game.GameRoster
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PlayerTracker
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.PoseSmoother
import com.activekids.pose.TorsoAppearance
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class RetroSonicTest {
    private val shallowSit = AppSettings(segaSitDepthPercent = 30f)

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun makePose(
        hipX: Float = 960f,
        shoulderY: Float = 360f,
        torsoHeight: Float = 220f,
        leftHandY: Float = 540f,
        rightHandY: Float = 540f,
    ): MotionPose {
        val leftShoulder = Point(hipX - 65f, shoulderY)
        val rightShoulder = Point(hipX + 65f, shoulderY)
        return MotionPose(
            left = Arm(leftShoulder, Point(hipX - 95f, leftHandY)),
            right = Arm(rightShoulder, Point(hipX + 95f, rightHandY)),
            hipCenter = Point(hipX, shoulderY + torsoHeight),
            torsoHeight = torsoHeight,
        )
    }

    private fun fullPose(
        hipX: Float = 960f,
        hipY: Float = 580f,
        shoulderXOffset: Float = 0f,
        shoulderY: Float = 360f,
        leftKneeY: Float = 750f,
        rightKneeY: Float = 750f,
        ankleY: Float = 880f,
    ): MotionPose {
        val sx = hipX + shoulderXOffset
        return MotionPose(
            left = Arm(Point(sx - 65f, shoulderY), Point(sx - 95f, shoulderY + 180f)),
            right = Arm(Point(sx + 65f, shoulderY), Point(sx + 95f, shoulderY + 180f)),
            hipCenter = Point(hipX, hipY),
            torsoHeight = (hipY - shoulderY).coerceAtLeast(60f),
            leftLeg = Leg(Point(hipX - 40f, hipY), Point(hipX - 45f, leftKneeY), Point(hipX - 50f, ankleY)),
            rightLeg = Leg(Point(hipX + 40f, hipY), Point(hipX + 45f, rightKneeY), Point(hipX + 50f, ankleY)),
        )
    }

    private fun makeFakeSegaRom(title: String = "SONIC THE HEDGEHOG 2", size: Int = 64 * 1024): ByteArray {
        val rom = ByteArray(size)
        "SEGA MEGA DRIVE ".toByteArray(Charsets.US_ASCII).copyInto(rom, 0x100)
        val paddedTitle = title.padEnd(48, ' ').take(48).toByteArray(Charsets.US_ASCII)
        paddedTitle.copyInto(rom, 0x120)
        paddedTitle.copyInto(rom, 0x150)
        return rom
    }

    @Test
    fun `Sega short step setting responds in either direction and releases at the starting position`() {
        val controls = RetroSonicControls(AppSettings(segaStepPercent = 30f, runnerStepPercent = 60f))
        fun step(dx: Float) = controls.buttonsForFrame(controls.update(16L, fullPose(hipX = 790f + dx)))
        assertEquals(0, step(0f))
        for (dir in listOf(-1, 1)) {
            val button = if (dir < 0) GenesisButtons.LEFT else GenesisButtons.RIGHT
            assertEquals(button, step(dir * 40f))
            repeat(10) { assertEquals(button, step(dir * 70f)) }
            repeat(8) { assertEquals(0, step(if (it % 2 == 0) 14f else -14f)) }
        }
        assertEquals(GenesisButtons.RIGHT, step(75f))
        assertEquals(GenesisButtons.LEFT, step(-75f))
    }

    @Test
    fun `returning near center releases both directions despite shoulder sway`() {
        val controls = RetroSonicControls()
        fun step(x: Float, lean: Float) = controls.update(16L, fullPose(hipX = 810f + x, shoulderXOffset = lean))
        step(0f, 0f)
        for (side in listOf(-1, 1)) {
            val button = if (side < 0) GenesisButtons.LEFT else GenesisButtons.RIGHT
            assertEquals(button, step(side * 105f, 0f).buttonMask)
            assertEquals(0, step(side * 36f, -side * 50f).buttonMask)
            repeat(12) {
                val sway = if (it % 2 == 0) 1 else -1
                val stance = step(sway * 42f, -sway * 48f)
                assertEquals(0, stance.buttonMask)
                assertFalse(stance.movingLeft || stance.movingRight)
            }
            assertEquals(button, step(side * 65f, 0f).buttonMask)
        }
    }

    @Test
    fun `jumping straight up from near center never adds a direction`() {
        val controls = RetroSonicControls()
        controls.update(16L, fullPose())
        for (frame in 0..10) {
            val sway = if (frame % 2 == 0) 1 else -1
            val jump = fullPose(960f + sway * 34f, 540f, -sway * 32f, 320f, ankleY = 840f)
            assertEquals(GenesisButtons.B, controls.update(16L, jump).buttonMask)
        }
    }

    @Test
    fun `a lean from a standstill nudges a jump in either direction without a run up`() {
        for (side in listOf(-1, 1)) {
            val controls = RetroSonicControls()
            val direction = if (side < 0) GenesisButtons.LEFT else GenesisButtons.RIGHT
            controls.update(16L, fullPose())
            val lean = side * 60f
            repeat(10) { assertEquals(0, controls.update(16L, fullPose(shoulderXOffset = lean)).buttonMask) }
            fun hop(tilt: Float) = fullPose(hipY = 540f, shoulderY = 320f, ankleY = 840f, shoulderXOffset = tilt)
            val takeoff = controls.update(16L, hop(lean))
            assertEquals(GenesisButtons.B or direction, controls.buttonsForFrame(takeoff))
            assertTrue(takeoff.moveIntensity in 0.01f..0.35f)
            assertEquals(GenesisButtons.B, controls.buttonsForFrame(controls.update(16L, hop(0f))))
        }
    }

    @Test
    fun `a short correction after takeoff reaches the console regardless of display timing`() {
        for (framesPerUpdate in 0..2) {
            val controls = RetroSonicControls()
            fun jump(lean: Float) = fullPose(hipY = 540f, shoulderY = 320f, ankleY = 840f, shoulderXOffset = lean)
            controls.update(16L, fullPose())
            val start = controls.update(16L, jump(0f))
            assertEquals(GenesisButtons.B, controls.buttonsForFrame(start))
            val frames = mutableListOf<Int>()
            repeat(10) {
                val ticks = if (it % 2 == 0) framesPerUpdate else 2 - framesPerUpdate
                val input = controls.update(8L, jump(55f))
                repeat(ticks) { frames += controls.buttonsForFrame(input) }
            }
            assertEquals(GenesisButtons.B or GenesisButtons.RIGHT, frames.first())
            assertTrue(frames.all { (it and GenesisButtons.B) != 0 })
            assertEquals(2, frames.count { (it and GenesisButtons.RIGHT) != 0 })
            assertEquals(GenesisButtons.B or GenesisButtons.LEFT, controls.buttonsForFrame(controls.update(16L, jump(-55f))))
            assertEquals(0, controls.buttonsForFrame(controls.update(16L, null)))
        }
    }

    @Test
    fun `center width and jump steering tune independently without changing full steps`() {
        val settings = AppSettings(segaCenterPercent = 75f, segaJumpLeanPercent = 35f, segaJumpNudgePercent = 25f)
        val controls = RetroSonicControls(settings)
        fun frame(pose: MotionPose) = controls.buttonsForFrame(controls.update(16L, pose))
        assertEquals(0, frame(fullPose()))
        assertEquals(0, frame(fullPose(hipX = 1025f)))
        repeat(10) { assertEquals(GenesisButtons.RIGHT, frame(fullPose(hipX = 1065f))) }
        assertEquals(0, frame(fullPose()))
        val up = fullPose(hipY = 540f, shoulderY = 320f, ankleY = 840f, shoulderXOffset = 60f)
        assertEquals(GenesisButtons.B, frame(up))
        val aim = fullPose(hipY = 540f, shoulderY = 320f, ankleY = 840f, shoulderXOffset = 85f)
        assertEquals(3, (1..12).count { frame(aim) == (GenesisButtons.B or GenesisButtons.RIGHT) })
        assertEquals(0, controls.buttonsForFrame(controls.update(16L, null)))
        assertEquals(0, frame(fullPose(shoulderXOffset = 85f)))
    }

    @Test
    fun `standing with a natural lean keeps the middle neutral after a step`() {
        val controls = RetroSonicControls()
        fun step(dx: Float) = controls.update(16L, fullPose(hipX = 960f + dx, shoulderXOffset = 36f))
        assertEquals(0, step(0f).buttonMask)
        assertEquals(GenesisButtons.LEFT, step(-75f).buttonMask)
        assertEquals(0, step(0f).buttonMask)
    }

    @Test
    fun `stepping left and right toggles dpad with hysteresis`() {
        val controls = RetroSonicControls(AppSettings(segaStepPercent = 55f))
        val neutral = controls.update(16L, makePose(hipX = 960f))
        assertEquals(0, neutral.buttonMask)
        assertTrue(neutral.calibrated)

        val stepRight = controls.update(16L, makePose(hipX = 960f + 140f))
        assertTrue(stepRight.movingRight)
        assertFalse(stepRight.movingLeft)
        assertTrue((stepRight.buttonMask and GenesisButtons.RIGHT) != 0)

        // Stay inside hysteresis band -> still moving right
        val edgeRight = controls.update(16L, makePose(hipX = 960f + 50f))
        assertTrue(edgeRight.movingRight)

        // Return to center -> stops
        val backCenter = controls.update(16L, makePose(hipX = 960f + 30f))
        assertFalse(backCenter.movingRight)
        assertEquals(0, backCenter.buttonMask)

        // Step left
        val stepLeft = controls.update(16L, makePose(hipX = 960f - 140f))
        assertTrue(stepLeft.movingLeft)
        assertTrue((stepLeft.buttonMask and GenesisButtons.LEFT) != 0)
    }

    @Test
    fun `first camera sample of a real takeoff presses B after standing still`() {
        for (interval in listOf(33L, 66L)) {
            val smoother = PoseSmoother()
            val controls = RetroSonicControls()
            val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, false)
            fun sample(time: Long, lift: Float): MotionPose {
                val marks = MutableList(33) { Landmark(0.5f, 0.5f, 0f) }
                for (side in 0..1) {
                    val x = if (side == 0) 0.47f else 0.53f
                    marks[PoseLandmarks.LEFT_SHOULDER + side] = Landmark(x, 0.4f - lift, 1f)
                    marks[PoseLandmarks.LEFT_HIP + side] = Landmark(x, 0.56f - lift, 1f)
                    marks[PoseLandmarks.LEFT_ANKLE + side] = Landmark(x, 0.82f - lift, 1f)
                }
                return smoother.smooth(listOf(TrackedPlayer(0, marks)), time).single().motionPose(transform, 0.5f)!!
            }
            repeat(10) { index ->
                val standing = sample(index * interval, 0f)
                // Redraw the same camera sample on the intervening display ticks.
                repeat((interval / 16).toInt()) { assertFalse(controls.update(16L, standing).jumping) }
            }
            val first = controls.update(16L, sample(10 * interval, 0.024f))
            assertTrue("Takeoff missed at camera interval $interval ms", first.buttonMask and GenesisButtons.B != 0)
            assertFalse(first.crouching)
        }
    }

    @Test
    fun `jumping upward presses Genesis B button`() {
        val controls = RetroSonicControls()
        controls.update(16L, makePose(shoulderY = 400f))

        // Jump up by 70px (> 0.24 * 220 = 52.8px)
        val jumped = controls.update(16L, makePose(shoulderY = 330f))
        assertTrue(jumped.jumping)
        assertTrue((jumped.buttonMask and GenesisButtons.B) != 0)
    }

    private fun hopPose(offset: Float, lift: Float = 0f, footLift: Float = lift): MotionPose = fullPose(
        hipY = 580f + offset - lift, shoulderY = 360f + offset - lift,
        leftKneeY = 750f + offset - lift, rightKneeY = 750f + offset - lift,
        ankleY = 880f + offset - footLift,
    ).copy(sampleIntervalMs = 33L)

    @Test
    fun `small hops after changing distance each send a distinct B press on takeoff`() {
        for (offset in listOf(85f, -85f, 0f)) {
            val controls = RetroSonicControls()
            repeat(30) {
                val step = controls.update(33L, hopPose(offset * it / 30f))
                assertFalse("Walking to position $offset caused a jump", step.jumping)
            }
            repeat(10) { assertFalse(controls.update(33L, hopPose(offset)).jumping) }
            repeat(5) { hop ->
                val takeoff = controls.update(33L, hopPose(offset, lift = 21f, footLift = 14f))
                assertTrue("Missed hop $hop at offset $offset", takeoff.jumping)
                assertEquals(GenesisButtons.B, takeoff.buttonMask and (GenesisButtons.B or GenesisButtons.DOWN))
                for (lift in listOf(37f, 45f, 37f, 20f, 0f)) controls.update(33L, hopPose(offset, lift))
                repeat(3) { assertFalse("No release after hop $hop", controls.update(33L, hopPose(offset)).jumping) }
            }
        }
    }

    @Test
    fun `feet briefly lost to motion blur do not veto a clear rising torso`() {
        for (offset in listOf(0f, 80f)) {
            val controls = RetroSonicControls()
            controls.update(33L, fullPose())
            repeat(6) { controls.update(33L, hopPose(offset)) }
            val launch = hopPose(offset, lift = 39f).copy(leftLeg = null, rightLeg = null)
            assertTrue("Missed jump at offset $offset", controls.update(33L, launch).jumping)
        }
    }

    @Test
    fun `a hop while the starting hand is still raised presses B without requiring Down calibration`() {
        val controls = RetroSonicControls()
        fun handUp(lift: Float): MotionPose {
            val pose = hopPose(0f, lift)
            return pose.copy(left = pose.left.copy(hand = Point(800f, 160f - lift)))
        }
        repeat(8) { assertFalse(controls.update(33L, handUp(0f)).jumping) }
        assertEquals(GenesisButtons.B, controls.update(33L, handUp(35f)).buttonMask)
    }

    @Test
    fun `small changes in landing height cannot lock out the next hop`() {
        val controls = RetroSonicControls()
        controls.update(33L, fullPose())
        assertTrue(controls.update(33L, hopPose(0f, 21f)).jumping)
        repeat(8) { controls.update(33L, hopPose(-8f)) }
        assertFalse(controls.update(33L, hopPose(-8f)).jumping)
        assertTrue(controls.update(33L, hopPose(-8f, 21f)).jumping)
    }

    @Test
    fun `a missing descent does not disable jumping for the rest of the game`() {
        val controls = RetroSonicControls()
        controls.update(33L, fullPose())
        assertTrue(controls.update(33L, hopPose(0f, 32f)).jumping)
        repeat(20) { controls.update(33L, hopPose(-32f)) }
        assertTrue(controls.update(33L, hopPose(-32f, 32f)).jumping)
    }

    @Test
    fun `jump sensitivity and takeoff window tune the hop confirmed by the feet`() {
        // Slow enough that only the feet, not the push-off speed, can confirm the hop.
        fun hop(lift: Float, footLift: Float) = hopPose(0f, lift, footLift).copy(sampleIntervalMs = 100L)
        val controls = RetroSonicControls(AppSettings(segaJumpRisePercent = 14f, segaJumpFootPercent = 8f))
        fun step(lift: Float, footLift: Float) = controls.update(100L, hop(lift, footLift)).jumping
        fun stand() {
            controls.reset()
            repeat(3) { assertFalse(step(0f, 0f)) }
        }
        stand()
        assertFalse("Body rose too little", step(24f, 20f))
        stand()
        assertFalse("Feet rose too little", step(36f, 12f))
        stand()
        assertTrue(step(36f, 20f))
        stand()
        repeat(5) { assertFalse(step(36f, 0f)) }
        assertFalse("The rise was too long ago", step(36f, 20f))
    }

    @Test
    fun `delayed ankle lift can confirm a hop but a planted foot or stale pose cannot`() {
        val controls = RetroSonicControls()
        // Slower than a push-off, so the feet decide.
        fun slow(lift: Float) = hopPose(65f, lift).copy(sampleIntervalMs = 100L)
        repeat(10) { controls.update(100L, slow(0f)) }
        assertFalse(controls.update(100L, slow(30f).copy(leftLeg = slow(0f).leftLeg)).jumping)
        assertTrue(controls.update(33L, slow(30f).copy(sampleIntervalMs = 33L)).jumping)
        assertEquals(0, controls.update(33L, null).buttonMask)
        repeat(12) { assertFalse(controls.update(33L, slow(30f)).jumping) }
    }

    @Test
    fun `staying elevated never repeats B but landing re-arms even above the starting position`() {
        val controls = RetroSonicControls()
        controls.update(33L, fullPose())
        val top = hopPose(0f, lift = 90f)
        assertTrue(controls.update(33L, top).jumping)
        repeat(15) { controls.update(33L, top) }
        repeat(10) { assertFalse(controls.update(33L, top).jumping) }
        repeat(10) { assertFalse(controls.update(33L, hopPose(-45f)).jumping) }
        assertTrue(controls.update(33L, top).jumping)
    }

    /** Moves between two poses at the speed of a person instead of teleporting. */
    private fun move(controls: RetroSonicControls, from: MotionPose, to: MotionPose, ms: Long, each: (RetroSonicInputState) -> Unit = {}) {
        fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
        fun mix(a: Point, b: Point, t: Float) = Point(mix(a.x, b.x, t), mix(a.y, b.y, t))
        fun mix(a: Leg, b: Leg, t: Float) = Leg(mix(a.hip, b.hip, t), mix(a.knee!!, b.knee!!, t), mix(a.ankle!!, b.ankle!!, t))
        val steps = (ms / 33L).toInt()
        for (i in 1..steps) {
            val t = i / steps.toFloat()
            each(controls.update(33L, to.copy(
                hipCenter = mix(from.hipCenter, to.hipCenter, t), torsoHeight = mix(from.torsoHeight, to.torsoHeight, t),
                left = Arm(mix(from.left.shoulder, to.left.shoulder, t), to.left.hand),
                right = Arm(mix(from.right.shoulder, to.right.shoulder, t), to.right.hand),
                leftLeg = mix(from.leftLeg!!, to.leftLeg!!, t), rightLeg = mix(from.rightLeg!!, to.rightLeg!!, t),
            )))
        }
    }

    private fun assertStanding(controls: RetroSonicControls, pose: MotionPose) {
        repeat(150) {
            val state = controls.update(20L, pose)
            assertFalse("Unexpected squat at frame $it", state.crouching)
            assertFalse(state.spinDashCharging)
            assertEquals(0, state.buttonMask and (GenesisButtons.DOWN or GenesisButtons.B))
        }
    }

    @Test
    fun `lowering the starting hand establishes a relaxed standing height before a real squat`() {
        val controls = RetroSonicControls(shallowSit)
        repeat(10) { controls.update(20L, makePose(shoulderY = 290f, leftHandY = 120f)) }
        // The wrist crosses the START threshold before the player has relaxed.
        controls.update(20L, makePose(shoulderY = 290f, leftHandY = 260f))
        assertStanding(controls, makePose())
        val squat = makePose(shoulderY = 510f)
        repeat(150) { assertTrue(controls.update(20L, squat).crouching) }
        assertStanding(controls, makePose())
    }

    @Test
    fun `standing hip or shoulder drift alone never presses Down even with noisy knees`() {
        val controls = RetroSonicControls()
        controls.update(20L, fullPose())
        assertStanding(controls, fullPose(hipY = 625f, shoulderY = 365f))
        assertStanding(controls, fullPose(hipY = 586f, shoulderY = 420f, leftKneeY = 700f, rightKneeY = 700f))
    }

    @Test
    fun `small hip dips with larger shoulder movements never hold Down or charge Spin Dash`() {
        // Rounded controller displacements at the smaller torso scale seen on the Pixel.
        // Exercise both a modest change in knee span and a large tracking error.
        val controls = RetroSonicControls(shallowSit)
        controls.update(20L, fullPose(hipY = 570f, shoulderY = 425f, leftKneeY = 679f, rightKneeY = 679f))
        val lean = fullPose(hipY = 585f, shoulderY = 460f, leftKneeY = 680f, rightKneeY = 680f)
        val dip = fullPose(hipY = 597f, shoulderY = 465f, leftKneeY = 665f, rightKneeY = 665f)
        assertStanding(controls, lean)
        assertStanding(controls, dip)
        val squat = fullPose(hipY = 700f, shoulderY = 555f, leftKneeY = 750f, rightKneeY = 750f)
        repeat(50) { assertTrue(controls.update(20L, squat).crouching) }
        assertStanding(controls, dip)
    }

    @Test
    fun `Down requires sitting and a half squat does not hold it`() {
        val controls = RetroSonicControls()
        repeat(5) { controls.update(33L, fullPose()) }
        val halfSquat = fullPose(hipY = 705f, shoulderY = 495f, leftKneeY = 750f, rightKneeY = 750f)
        for (ms in listOf(260L, 600L, 1200L)) {
            move(controls, fullPose(), halfSquat, ms)
            // Dropping this fast may tap Down for a moment, but it must not stay pressed.
            repeat(4) { controls.update(33L, halfSquat) }
            assertStanding(controls, halfSquat)
            move(controls, halfSquat, fullPose(), maxOf(ms, 400L)) { assertFalse(it.jumping) }
            assertStanding(controls, fullPose())
        }
        val seated = fullPose(hipY = 850f, shoulderY = 640f, leftKneeY = 795f, rightKneeY = 795f)
        move(controls, fullPose(), seated, 500L)
        repeat(20) {
            val state = controls.update(20L, seated)
            assertEquals(GenesisButtons.DOWN, state.buttonMask and GenesisButtons.DOWN)
            if (it > 10) assertTrue(state.spinDashCharging)
        }
        move(controls, seated, fullPose(), 700L) { assertFalse(it.jumping) }
        assertStanding(controls, fullPose())
    }

    @Test
    fun `Down stays held with crossed legs and hidden hips`() {
        val controls = RetroSonicControls()
        val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, true)
        fun frame(seated: Boolean, showHip: Boolean = true): Int {
            val marks = MutableList(33) { Landmark(0f, 0f, 0f) }
            for (side in 0..1) {
                val x = if (side == 0) 0.46f else 0.54f
                marks[PoseLandmarks.LEFT_SHOULDER + side] = Landmark(x, if (seated) 0.61f else 0.36f, 1f)
                if (!seated || (showHip && side == 0)) {
                    marks[PoseLandmarks.LEFT_HIP + side] = Landmark(x, if (seated) 0.77f else 0.52f, 1f)
                }
            }
            if (!seated) marks[PoseLandmarks.LEFT_ANKLE] = Landmark(0.46f, 0.8f, 1f)
            val pose = TrackedPlayer(0, marks).resilientMotionPose(transform, 0.5f, 0.16f * 1080f)
            val input = controls.update(33L, pose, autoSpinDash = false)
            return controls.buttonsForFrame(input)
        }
        assertEquals(0, frame(false))
        repeat(12) { assertEquals(GenesisButtons.DOWN, frame(true, showHip = it % 3 != 0)) }
        assertEquals(0, controls.buttonsForFrame(controls.update(33L, null)))
        assertEquals(0, frame(false))
    }

    @Test
    fun `small tracking jitter while cross-legged keeps Down held and Spin Dash charging`() {
        val controls = RetroSonicControls()
        controls.update(33L, fullPose())
        repeat(15) {
            val jitter = if (it % 2 == 0) 6f else -6f
            val pose = fullPose(hipY = 840f + jitter, shoulderY = 620f + jitter, leftKneeY = 805f, rightKneeY = 810f)
            val state = controls.update(33L, pose)
            assertEquals(GenesisButtons.DOWN, controls.buttonsForFrame(state) and GenesisButtons.DOWN)
            if (it > 5) assertTrue(state.spinDashCharging)
        }
        assertStanding(controls, fullPose())
    }

    @Test
    fun `crossed legs hiding both hips count as sitting once the shoulders are low`() {
        val controls = RetroSonicControls()
        controls.update(33L, fullPose())
        val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, false)
        fun frame(shoulder: Float, knee: Float?): Int {
            val marks = MutableList(33) { Landmark(0f, 0f, 0f) }
            for (side in 0..1) {
                val x = if (side == 0) 0.43f else 0.57f
                marks[PoseLandmarks.LEFT_SHOULDER + side] = Landmark(x, shoulder / 1080f, 1f)
                if (knee != null) marks[PoseLandmarks.LEFT_KNEE + side] = Landmark(x, knee / 1080f, 1f)
            }
            val pose = TrackedPlayer(0, marks).resilientMotionPose(transform, 0.5f, 220f)
            return controls.buttonsForFrame(controls.update(33L, pose, autoSpinDash = false))
        }
        repeat(20) { assertEquals(0, frame(360f + it * 5f, 750f)) }
        repeat(10) { assertEquals(0, frame(460f, null)) }
        repeat(10) { assertEquals(GenesisButtons.DOWN, frame(620f, 815f)) }
        repeat(10) { assertEquals(GenesisButtons.DOWN, frame(620f, null)) }
        assertEquals(0, frame(360f, 815f))
    }

    @Test
    fun `feet sliding toward the camera while sitting are not a camera shift`() {
        val controls = RetroSonicControls()
        controls.update(33L, fullPose())
        val seated = fullPose(hipY = 830f, shoulderY = 610f, leftKneeY = 800f, rightKneeY = 800f, ankleY = 990f)
        repeat(16) {
            val state = controls.update(33L, seated, autoSpinDash = false)
            assertTrue(state.crouching)
            assertEquals(GenesisButtons.DOWN, controls.buttonsForFrame(state))
        }
        move(controls, seated, fullPose(), 700L) { assertFalse(it.jumping) }
        assertStanding(controls, fullPose())
        assertTrue(controls.update(33L, hopPose(0f, 30f)).jumping)
    }

    @Test
    fun `standing closer after sitting with only one foot in view still allows the next jump`() {
        val controls = RetroSonicControls()
        controls.update(33L, fullPose())
        val seated = fullPose(hipY = 835f, shoulderY = 615f, leftKneeY = 800f, rightKneeY = 810f)
        repeat(8) { assertTrue(controls.update(33L, seated).crouching) }
        val standing = hopPose(55f).copy(rightLeg = null)
        repeat(10) { assertEquals(0, controls.update(33L, standing).buttonMask) }
        val hop = hopPose(55f, 30f).copy(rightLeg = null)
        assertEquals(GenesisButtons.B, controls.update(33L, hop).buttonMask)
    }

    @Test
    fun `both folded knees confirm sitting when standing ankles are cropped`() {
        val controls = RetroSonicControls()
        fun MotionPose.cropFeet() = copy(
            leftLeg = leftLeg?.copy(ankle = null, foot = null),
            rightLeg = rightLeg?.copy(ankle = null, foot = null),
        )
        controls.update(33L, fullPose().cropFeet())
        val seated = fullPose(hipY = 830f, shoulderY = 610f, leftKneeY = 790f, rightKneeY = 810f)
        repeat(10) {
            val state = controls.update(33L, seated.cropFeet(), autoSpinDash = false)
            assertEquals(GenesisButtons.DOWN, controls.buttonsForFrame(state))
        }
        assertStanding(controls, fullPose().cropFeet())
        val oneStraight = seated.copy(rightLeg = seated.rightLeg?.copy(knee = Point(990f, 1000f)))
        assertStanding(controls, oneStraight.cropFeet())
    }

    @Test
    fun `one seated player keeps the enrolled seat and standing releases Down without jumping`() {
        val tracker = PlayerTracker()
        val roster = GameRoster()
        val smoother = PoseSmoother()
        val controls = RetroSonicControls()
        val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, false)
        var time = 0L
        fun frame(descent: Float): RetroSonicInputState {
            time += 33L
            val marks = MutableList(33) { Landmark(0.5f, 0.5f, 0f) }
            for (side in 0..1) {
                val x = if (side == 0) 0.47f else 0.53f
                marks[PoseLandmarks.LEFT_SHOULDER + side] = Landmark(x, 0.36f + descent, 1f)
                marks[PoseLandmarks.LEFT_HIP + side] = Landmark(x, 0.52f + descent, 1f)
                marks[PoseLandmarks.LEFT_KNEE + side] = Landmark(x, 0.66f + descent / 4f, 1f)
                marks[PoseLandmarks.LEFT_ANKLE + side] = Landmark(x, 0.80f, 1f)
            }
            val people = tracker.assign(
                listOf(marks), maxSlots = 3, timestampMs = time, reservedTrackIds = roster.reservedTrackIds,
                appearances = listOf(TorsoAppearance.sample(marks, 0.5f) { _, _ -> 0x315288 }), trackSpectators = true,
            )
            val tracked = smoother.smooth(people, time)
            if (time == 33L) roster.startRound(1, tracked.single(), time)
            val player = roster.update(33L, time, tracked, transform, 0.5f, emptySet()).activePlayers.single()
            return controls.update(33L, player.motionPose(transform, 0.5f))
        }
        repeat(5) { assertFalse(frame(0f).crouching) }
        for (i in 1..11) assertFalse(frame(i / 100f).crouching)
        for (i in 12..25) frame(i / 100f)
        repeat(10) { assertTrue(frame(0.25f).crouching) }
        for (i in 24 downTo 0) assertFalse(frame(i / 100f).jumping)
        assertEquals(0, frame(0f).buttonMask)
    }

    @Test
    fun `a camera shift or noisy hip estimate cannot stand in for sitting`() {
        val controls = RetroSonicControls()
        controls.update(20L, fullPose())
        assertStanding(controls, fullPose(hipY = 635f, shoulderY = 468f, leftKneeY = 750f, rightKneeY = 750f))
        assertStanding(controls, fullPose(hipY = 830f, shoulderY = 610f, leftKneeY = 1000f, rightKneeY = 1000f, ankleY = 1130f))
    }

    @Test
    fun `upright shifts do not press Down or keep it held after a squat`() {
        val controls = RetroSonicControls(shallowSit)
        controls.update(20L, fullPose())
        val shifted = fullPose(hipY = 625f, shoulderY = 405f, leftKneeY = 795f, rightKneeY = 795f, ankleY = 925f)
        assertStanding(controls, shifted)
        assertTrue(controls.update(20L, fullPose(hipY = 670f, shoulderY = 450f)).crouching)
        assertStanding(controls, shifted)
    }

    @Test
    fun `a whole frame shift moves the feet too and is not a squat`() {
        val controls = RetroSonicControls(shallowSit)
        controls.update(20L, fullPose())
        val standing = fullPose(hipY = 660f, shoulderY = 440f, leftKneeY = 830f, rightKneeY = 830f, ankleY = 960f)
        assertStanding(controls, standing)
        // Squat at the new position, with both feet planted.
        val squat = fullPose(hipY = 740f, shoulderY = 520f, leftKneeY = 830f, rightKneeY = 830f, ankleY = 960f)
        assertTrue(controls.update(20L, squat).crouching)
    }

    @Test
    fun `how low to sit is one setting that follows the player's own legs`() {
        fun sits(drop: Float, depth: Float): Boolean {
            val controls = RetroSonicControls(AppSettings(segaSitDepthPercent = depth))
            controls.update(33L, fullPose())
            // Legs span 300 px while standing; the knees fold as the hips come down.
            val pose = fullPose(hipY = 580f + drop, shoulderY = 360f + drop, leftKneeY = 750f + drop * 0.2f, rightKneeY = 750f + drop * 0.2f)
            move(controls, fullPose(), pose, 1200L)
            repeat(10) { controls.update(33L, pose) }
            return controls.update(33L, pose).crouching
        }
        assertTrue(sits(drop = 165f, depth = 50f))
        assertFalse(sits(drop = 135f, depth = 50f))
        assertTrue(sits(drop = 135f, depth = 40f))
        assertFalse(sits(drop = 165f, depth = 60f))
    }

    @Test
    fun `modest drift with cropped legs leaves steering available`() {
        val controls = RetroSonicControls()
        controls.update(20L, makePose())
        val standing = makePose(shoulderY = 405f)
        assertStanding(controls, standing)
        val step = controls.update(20L, makePose(hipX = 1120f, shoulderY = 405f))
        assertEquals(GenesisButtons.RIGHT, step.buttonMask)
    }

    @Test
    fun `squatting while stationary holds DOWN and auto-pulses B for Spin Dash`() {
        val controls = RetroSonicControls(shallowSit)
        controls.update(16L, makePose(hipX = 960f, shoulderY = 360f))

        // Go down by 150px, half of the leg length.
        var sawSpinDashPulse = false
        for (i in 0 until 20) {
            val state = controls.update(20L, makePose(hipX = 960f, shoulderY = 510f))
            assertTrue(state.crouching)
            assertTrue((state.buttonMask and GenesisButtons.DOWN) != 0)
            if (state.spinDashCharging && (state.buttonMask and GenesisButtons.B) != 0) {
                sawSpinDashPulse = true
            }
        }
        assertTrue("Expected Spin Dash to pulse B while stationary crouching", sawSpinDashPulse)

        // Standing back up releases DOWN to launch!
        val launched = controls.update(20L, makePose(hipX = 960f, shoulderY = 360f))
        assertFalse(launched.crouching)
        assertEquals(0, launched.buttonMask and GenesisButtons.DOWN)
    }

    @Test
    fun `squatting while running rolls without Spin Dash B pulses`() {
        val controls = RetroSonicControls(shallowSit)
        controls.update(16L, makePose(hipX = 960f, shoulderY = 360f))

        for (i in 0 until 20) {
            val state = controls.update(20L, makePose(hipX = 1120f, shoulderY = 510f))
            assertTrue(state.movingRight)
            assertTrue(state.crouching)
            assertFalse(state.spinDashCharging)
            assertTrue("Squatting while running must press DOWN", (state.buttonMask and GenesisButtons.DOWN) != 0)
            assertEquals("LEFT/RIGHT must be suppressed while squatting so Sonic can roll", 0, state.buttonMask and (GenesisButtons.LEFT or GenesisButtons.RIGHT))
            assertEquals(0, state.buttonMask and GenesisButtons.B)
        }
    }

    @Test
    fun `squatting in Sonic 1 or non-Spin-Dash games holds DOWN without pulsing B`() {
        val controls = RetroSonicControls(shallowSit)
        controls.update(16L, makePose(hipX = 960f, shoulderY = 360f))

        for (i in 0 until 25) {
            val state = controls.update(20L, makePose(hipX = 960f, shoulderY = 510f), autoSpinDash = false)
            assertTrue(state.crouching)
            assertFalse(state.spinDashCharging)
            assertTrue((state.buttonMask and GenesisButtons.DOWN) != 0)
            assertEquals("Games without Spin Dash must not pulse B while squatting", 0, state.buttonMask and GenesisButtons.B)
        }
    }

    @Test
    fun `slow squat is not swallowed by baseline drift and stays steady with hysteresis`() {
        val controls = RetroSonicControls(shallowSit)
        fun fullPose(hipY: Float, shoulderY: Float, kneeY: Float, ankleY: Float = 860f): MotionPose {
            val hipX = 960f
            return MotionPose(
                left = Arm(Point(hipX - 65f, shoulderY), Point(hipX - 95f, shoulderY + 180f)),
                right = Arm(Point(hipX + 65f, shoulderY), Point(hipX + 95f, shoulderY + 180f)),
                hipCenter = Point(hipX, hipY),
                torsoHeight = (hipY - shoulderY).coerceAtLeast(60f),
                leftLeg = Leg(Point(hipX - 40f, hipY), Point(hipX - 45f, kneeY), Point(hipX - 50f, ankleY)),
                rightLeg = Leg(Point(hipX + 40f, hipY), Point(hipX + 45f, kneeY), Point(hipX + 50f, ankleY)),
            )
        }

        // Calibrate standing still with feet planted
        repeat(10) {
            assertFalse(controls.update(20L, fullPose(hipY = 580f, shoulderY = 360f, kneeY = 740f)).crouching)
        }

        // Lower slowly over ~1.4 seconds into a deliberate squat.
        var enteredAtFrame = -1
        for (i in 1..70) {
            val frac = i / 70f
            val hipY = 580f + 110f * frac
            val shoulderY = 360f + 110f * frac
            val kneeY = 740f + 20f * frac
            val s = controls.update(20L, fullPose(hipY = hipY, shoulderY = shoulderY, kneeY = kneeY))
            if (s.crouching && enteredAtFrame < 0) enteredAtFrame = i
        }
        assertTrue("Slow squat must trigger crouching instead of being swallowed by baseline drift", enteredAtFrame in 1..70)

        // Bounce back above the entry depth while knee tracking briefly looks straight.
        for (hipY in listOf(684f, 678f, 672f)) {
            val held = controls.update(33L, fullPose(hipY = hipY, shoulderY = hipY - 220f, kneeY = hipY + 160f))
            assertTrue("Hysteresis should keep crouch steady through slight landmark jitter (hipY=$hipY)", held.crouching)
        }
    }

    @Test
    fun `forward-leaning squat and two-knee squat register while lifting one knee does not`() {
        val controls = RetroSonicControls(shallowSit)
        // Calibrate standing
        repeat(5) {
            assertFalse(controls.update(20L, fullPose()).crouching)
        }

        // 1. Lifting ONE knee high (marching/stepping) must NOT falsely squat
        repeat(5) {
            assertFalse(
                "Lifting only one knee must not trigger squat",
                controls.update(20L, fullPose(hipY = 595f, shoulderY = 375f, leftKneeY = 630f, rightKneeY = 750f)).crouching,
            )
        }
        repeat(5) { controls.update(20L, fullPose()) }

        // 2. A lean alone is ambiguous. A deliberate forward squat also lowers the hips.
        assertFalse(controls.update(20L, fullPose(hipY = 600f, shoulderY = 412f)).crouching)
        val forwardSquat = controls.update(20L, fullPose(hipY = 690f, shoulderY = 500f))
        assertTrue("Forward-leaning squat should trigger crouching", forwardSquat.crouching)
        assertTrue((forwardSquat.buttonMask and GenesisButtons.DOWN) != 0)
        repeat(5) { controls.update(20L, fullPose()) }

        // 3. Both bent knees allow a squat before reaching the full depth.
        val kneeSquat = controls.update(20L, fullPose(hipY = 690f, shoulderY = 470f))
        assertTrue("Two-knee bent squat should trigger crouching even with modest hip pixel drop", kneeSquat.crouching)
        assertTrue((kneeSquat.buttonMask and GenesisButtons.DOWN) != 0)

        // 4. Slight sideways lean/drift while squatting in Sonic 2 still sends clean DOWN and charges Spin Dash!
        var sawSpinDash = false
        for (i in 0 until 20) {
            val s = controls.update(20L, fullPose(hipX = 960f + 60f, hipY = 690f, shoulderXOffset = 55f, shoulderY = 470f))
            assertTrue(s.crouching)
            assertEquals("LEFT/RIGHT must stay suppressed while squatting", 0, s.buttonMask and (GenesisButtons.LEFT or GenesisButtons.RIGHT))
            if (s.spinDashCharging && (s.buttonMask and GenesisButtons.B) != 0) sawSpinDash = true
        }
        assertTrue("Gentle off-center squat in Sonic 2 should still charge Spin Dash", sawSpinDash)
    }

    @Test
    fun `supportsSpinDash enables auto B-rev only for Sonic titles that have Spin Dash`() {
        fun rom(title: String, fileName: String) = GenesisRomInfo("id", title, fileName, "/tmp/$fileName", 1024L, false)

        assertTrue(RetroSonicControls.supportsSpinDash(rom("SONIC THE HEDGEHOG 2", "sonic2.md")))
        assertTrue(RetroSonicControls.supportsSpinDash(rom("SONIC THE HEDGEHOG 3", "sonic3.md")))
        assertTrue(RetroSonicControls.supportsSpinDash(rom("SONIC & KNUCKLES", "s_k.bin")))
        assertTrue(RetroSonicControls.supportsSpinDash(rom("Sonic Chaos", "sonic_chaos.gg")))
        assertTrue(RetroSonicControls.supportsSpinDash(rom("Sonic 1 Spin Dash Hack", "sonic1_spindash.md")))

        assertFalse(RetroSonicControls.supportsSpinDash(rom("SONIC THE HEDGEHOG", "sonic1.md")))
        assertFalse(RetroSonicControls.supportsSpinDash(rom("Sonic The Hedgehog (USA)", "sonic1.gg")))
        assertFalse(RetroSonicControls.supportsSpinDash(rom("Sonic The Hedgehog 2", "sonic2.gg")))
        assertFalse(RetroSonicControls.supportsSpinDash(rom("ALADDIN", "aladdin.md")))
        assertFalse(RetroSonicControls.supportsSpinDash(rom("FLICKY", "flicky.md")))
        assertFalse(RetroSonicControls.supportsSpinDash(null))
    }

    @Test
    fun `brief hand wave does not pause, holding one hand 1_5s pulses START, and null pose clears inputs`() {
        val controls = RetroSonicControls()
        controls.update(16L, makePose())

        // Brief 500ms raise (like waving/jumping) must NOT trigger START
        for (i in 0 until 20) {
            val state = controls.update(25L, makePose(leftHandY = 220f, rightHandY = 540f))
            assertFalse("Brief hand raise should not accidentally trigger START", state.startPulsing)
            assertTrue(state.startHoldProgress > 0f && state.startHoldProgress < 1f)
        }
        // Lower hand -> resets hold progress
        val lowered = controls.update(25L, makePose())
        assertEquals(0f, lowered.startHoldProgress, 0.001f)

        // Deliberate 1.5s hold triggers START
        var sawStart = false
        for (i in 0 until 70) {
            val state = controls.update(25L, makePose(leftHandY = 220f, rightHandY = 540f))
            if (state.startPulsing && (state.buttonMask and GenesisButtons.START) != 0) {
                sawStart = true
                break
            }
        }
        assertTrue("Expected holding one hand 1.5s to pulse START", sawStart)

        val lost = controls.update(16L, null)
        assertFalse(lost.movingLeft)
        assertFalse(lost.movingRight)
        assertFalse(lost.jumping)
        assertFalse(lost.crouching)
    }

    @Test
    fun `one long raised hand produces only one START until lowered`() {
        val controls = RetroSonicControls()
        controls.update(16L, makePose())
        val high = makePose(leftHandY = 220f, rightHandY = 540f)
        var starts = 0
        var last = false
        repeat(360) {
            val next = controls.update(25, high).startPulsing
            if (next && !last) starts++
            last = next
        }
        assertEquals(1, starts)
        controls.update(25L, makePose())
        assertTrue(List(70) { controls.update(25L, high).startPulsing }.any { it })
    }

    @Test
    fun `holding the enrolling hand up does not immediately pause the cartridge`() {
        val controls = RetroSonicControls()
        repeat(100) {
            assertFalse(controls.update(25, makePose(leftHandY = 220f, rightHandY = 540f)).startPulsing)
        }
    }

    @Test
    fun `selecting unrelated files leaves the current game and quick save alone`() {
        val lib = GenesisRomLibrary(tempFolder.newFolder("keep"))
        val entry = lib.importBytes("game.bin", makeFakeSegaRom("TEST GAME")).getOrThrow()
        lib.saveState(entry.id, byteArrayOf(42))
        assertTrue(lib.importBytes("notes.txt", ByteArray(20000)).isFailure)
        assertEquals(entry.id, lib.selectedRom()?.id)
        assertArrayEquals(byteArrayOf(42), lib.loadState(entry.id))
    }

    @Test
    fun `GenesisRomLibrary imports md and zip ROMs, parses title, and persists save states`() {
        val lib = GenesisRomLibrary(tempFolder.newFolder("roms"))
        val romBytes = makeFakeSegaRom("SONIC THE HEDGEHOG 2")

        val imported = lib.importBytes("sonic2.md", romBytes).getOrThrow()
        assertEquals("SONIC THE HEDGEHOG 2", imported.title)
        assertEquals(1, lib.listRoms().size)
        assertEquals(imported.id, lib.selectedRom()?.id)

        val fakeState = byteArrayOf(1, 2, 3, 4, 5)
        lib.saveState(imported.id, fakeState)
        assertArrayEquals(fakeState, lib.loadState(imported.id))
        assertTrue(lib.listRoms().first().hasSaveState)

        // Also test importing from a ZIP archive
        val zipOut = ByteArrayOutputStream()
        ZipOutputStream(zipOut).use { zos ->
            zos.putNextEntry(ZipEntry("Sonic1.bin"))
            zos.write(makeFakeSegaRom("SONIC THE HEDGEHOG"))
            zos.closeEntry()
        }
        val zipImported = lib.importBytes("sonic1.zip", zipOut.toByteArray()).getOrThrow()
        assertEquals("SONIC THE HEDGEHOG", zipImported.title)
        assertNotNull(lib.selectedRom())
        assertEquals(2, lib.listRoms().size)

        lib.deleteRom(imported.id)
        assertEquals(1, lib.listRoms().size)

        // Also verify Game Gear (.gg) and Master System (.sms) ROMs inside ZIPs
        val ggZip = ByteArrayOutputStream()
        ZipOutputStream(ggZip).use { zos ->
            zos.putNextEntry(ZipEntry("Sonic The Hedgehog (Japan, USA) (En).gg"))
            zos.write(ByteArray(262_144) { (it and 0xFF).toByte() })
            zos.closeEntry()
        }
        val ggImported = lib.importBytes("Sonic.zip", ggZip.toByteArray()).getOrThrow()
        assertEquals("Sonic The Hedgehog (Japan, USA) (En)", ggImported.title)
        assertTrue(ggImported.fileName.endsWith(".gg"))
    }

    @Test
    fun `standing still with jitter, arm raises, or Spin Dash standup does not false jump while real hop jumps`() {
        val controls = RetroSonicControls(shallowSit)
        fun poseWithFeet(
            hipY: Float = 580f,
            shoulderY: Float = 360f,
            ankleY: Float = 860f,
            leftHandY: Float = 540f,
        ): MotionPose {
            val hipX = 960f
            return MotionPose(
                left = Arm(Point(hipX - 65f, shoulderY), Point(hipX - 95f, leftHandY)),
                right = Arm(Point(hipX + 65f, shoulderY), Point(hipX + 95f, 540f)),
                hipCenter = Point(hipX, hipY),
                torsoHeight = (hipY - shoulderY).coerceAtLeast(60f),
                leftLeg = Leg(Point(hipX - 40f, hipY), Point(hipX - 45f, hipY + 140f), Point(hipX - 50f, ankleY)),
                rightLeg = Leg(Point(hipX + 40f, hipY), Point(hipX + 45f, hipY + 140f), Point(hipX + 50f, ankleY)),
            )
        }

        // Calibrate standing still
        repeat(5) {
            assertFalse(controls.update(16L, poseWithFeet()).jumping)
        }

        // 1. Single-frame hip flicker (hip teleports up 45px while shoulders & feet stay still) -> NO jump
        assertFalse(controls.update(16L, poseWithFeet(hipY = 535f, shoulderY = 360f, ankleY = 860f)).jumping)
        assertFalse(controls.update(16L, poseWithFeet()).jumping)

        // 2. Arm wave pulls torso landmarks up 30px while feet remain planted on floor -> NO jump
        repeat(4) {
            assertFalse(
                controls.update(16L, poseWithFeet(hipY = 550f, shoulderY = 330f, ankleY = 860f, leftHandY = 220f)).jumping
            )
        }
        repeat(4) {
            assertFalse(controls.update(16L, poseWithFeet()).jumping)
        }

        // 3. Crouch for Spin Dash, then stand briskly back up with feet planted -> NO false jump!
        repeat(10) {
            assertTrue(controls.update(20L, poseWithFeet(hipY = 660f, shoulderY = 440f, ankleY = 860f)).crouching)
        }
        for (step in 1..8) {
            assertFalse(
                "Standing up from Spin Dash crouch must not trigger a false jump",
                controls.update(33L, poseWithFeet(hipY = 660f - 10.25f * step, shoulderY = 440f - 10.25f * step, ankleY = 860f)).jumping,
            )
        }

        // 4. Real hop (hips, shoulders, AND ankles all lift off floor!) -> JUMPS immediately!
        val hopped = controls.update(33L, poseWithFeet(hipY = 525f, shoulderY = 305f, ankleY = 820f))
        assertTrue("Expected real hop with feet leaving floor to jump", hopped.jumping)
        assertTrue((hopped.buttonMask and GenesisButtons.B) != 0)
    }

    @Test
    fun `short hop releases B early while sustained jump holds B for full height`() {
        // 1. Quick short hop: rise for 2 frames then drop back to baseline
        val shortControls = RetroSonicControls()
        shortControls.update(16L, makePose(shoulderY = 400f))
        var shortHoldMs = 0L
        // Takeoff
        val takeoff = shortControls.update(16L, makePose(shoulderY = 335f))
        assertTrue(takeoff.jumping)
        assertTrue((takeoff.buttonMask and GenesisButtons.B) != 0)
        shortHoldMs += 16L
        // Immediately drop back to standing baseline
        for (i in 0 until 25) {
            val s = shortControls.update(16L, makePose(shoulderY = 400f))
            if (s.jumping) shortHoldMs += 16L
        }
        assertTrue("Short hop should hold B for at least MIN_JUMP_HOLD_MS, got $shortHoldMs", shortHoldMs >= RetroSonicControls.MIN_JUMP_HOLD_MS)
        assertTrue("Short hop should release B well before full JUMP_HOLD_MS, got $shortHoldMs", shortHoldMs < RetroSonicControls.JUMP_HOLD_MS / 2)

        // 2. Sustained high jump: stay elevated for 350ms -> holds B near full JUMP_HOLD_MS
        val highControls = RetroSonicControls()
        highControls.update(16L, makePose(shoulderY = 400f))
        var highHoldMs = 0L
        for (i in 0 until 30) {
            val s = highControls.update(16L, makePose(shoulderY = 325f))
            if (s.jumping) highHoldMs += 16L
        }
        assertTrue("Sustained high jump should hold B for full height, got $highHoldMs", highHoldMs >= RetroSonicControls.JUMP_HOLD_MS - 32L)
    }

    @Test
    fun `small step pulses dpad gently for precision walk and air nudges while full step holds 100 percent`() {
        val controls = RetroSonicControls(AppSettings(segaStepPercent = 55f))
        controls.update(16L, makePose(hipX = 960f, shoulderY = 400f))

        // A gentle step is between the edge of the centre zone and the full step.
        var groundRightFrames = 0
        val sampleFrames = 30
        for (i in 0 until sampleFrames) {
            val s = controls.update(16L, makePose(hipX = 960f + 75f, shoulderY = 400f))
            assertTrue(s.movingRight)
            assertTrue("Precision zone should have moveIntensity < 1, got ${s.moveIntensity}", s.moveIntensity in 0.15f..0.95f)
            if ((controls.buttonsForFrame(s) and GenesisButtons.RIGHT) != 0) groundRightFrames++
        }
        assertTrue(
            "Gentle ground walk should pulse >50% (overcoming friction) and <100%, got $groundRightFrames/$sampleFrames",
            groundRightFrames in 16..28,
        )

        // Now hop briefly while holding the same gentle step -> air duty should be noticeably lighter than ground
        controls.update(16L, makePose(hipX = 960f + 75f, shoulderY = 335f))
        var airRightFrames = 0
        for (i in 0 until 20) {
            val s = controls.update(16L, makePose(hipX = 960f + 75f, shoulderY = 400f))
            if ((controls.buttonsForFrame(s) and GenesisButtons.RIGHT) != 0) airRightFrames++
        }
        assertTrue(
            "Gentle air nudge should pulse lightly so Sonic doesn't overshoot close targets, got $airRightFrames/20",
            airRightFrames in 3..12,
        )

        // Full step right holds RIGHT on every frame.
        var fullRunFrames = 0
        for (i in 0 until 20) {
            val s = controls.update(16L, makePose(hipX = 960f + 140f, shoulderY = 400f))
            assertEquals(1f, s.moveIntensity, 0.001f)
            if ((controls.buttonsForFrame(s) and GenesisButtons.RIGHT) != 0) fullRunFrames++
        }
        assertEquals("Full step must hold RIGHT 100% of frames", 20, fullRunFrames)
    }

    @Test
    fun `SegaCoverArt maps Sonic, Flicky, and classic Sega ROMs to bundled cover keys`() {
        assertEquals("sonic_1_gg", SegaCoverArt.bundledAssetKey("Sonic The Hedgehog Gg", "sonic_the_hedgehog_gg_8923295c96b2.gg"))
        assertEquals("sonic_1", SegaCoverArt.bundledAssetKey("SONIC THE HEDGEHOG", "sonic_the_hedgehog_123456789abc.md"))
        assertEquals("sonic_2", SegaCoverArt.bundledAssetKey("SONIC THE HEDGEHOG 2", "sonic_the_hedgehog_2_fdc2caf8e450.md"))
        assertEquals("sonic_3", SegaCoverArt.bundledAssetKey("SONIC THE HEDGEHOG 3", "sonic_the_hedgehog_3_2ff45bb056ed.md"))
        assertEquals("flicky", SegaCoverArt.bundledAssetKey("FLICKY", "flicky_83d8bbf0a9b3.md"))
        assertEquals("aladdin", SegaCoverArt.bundledAssetKey("ALADDIN", "aladdin.md"))
        assertEquals("castle_of_illusion", SegaCoverArt.bundledAssetKey("CASTLE OF ILLUSION", "castle.bin"))
        assertEquals("sonic_knuckles", SegaCoverArt.bundledAssetKey("SONIC & KNUCKLES", "s_k.md"))
    }

    @Test
    fun `reclaimed seat starts at its new centre even with a hand still raised`() {
        val controls = RetroSonicControls()
        controls.update(16, makePose(hipX = 500f))
        assertTrue(controls.update(16, makePose(hipX = 720f)).movingRight)
        controls.reset()
        repeat(120) {
            assertEquals(0, controls.update(25, makePose(hipX = 1400f, rightHandY = 180f)).buttonMask)
        }
        assertEquals(0, controls.update(16, makePose(hipX = 1340f)).buttonMask)
        assertTrue(controls.update(16, makePose(hipX = 1120f)).movingLeft)
    }

    @Test
    fun `bundled cartridge works offline and its state is independent of the import with the same title`() {
        val directory = tempFolder.newFolder("practice")
        val lib = GenesisRomLibrary(directory, includePractice = true)
        val builtIn = requireNotNull(lib.selectedRom())
        assertTrue(builtIn.isPractice)
        val rom = java.io.File("src/main/assets", builtIn.fileName).readBytes()
        assertEquals(builtIn.sizeBytes, rom.size.toLong())
        val (staged, contents) = lib.stagePractice(rom.inputStream())
        assertArrayEquals(rom, contents)
        assertTrue(staged.isFile)
        assertEquals(builtIn.fileName, staged.name)
        assertArrayEquals(rom, staged.readBytes())
        assertEquals(listOf(builtIn), lib.listRoms())
        assertEquals("SKY RELAY", GenesisRomLibrary.parseHeaderTitle(rom))
        assertEquals("sky_relay", SegaCoverArt.bundledAssetKey(builtIn.title, builtIn.fileName))
        lib.saveState(builtIn.id, byteArrayOf(7, 4))
        val imported = lib.importBytes("copy.bin", rom).getOrThrow()
        assertFalse(imported.isPractice)
        assertEquals(imported.id, GenesisRomLibrary(directory, includePractice = true).selectedRom()?.id)
        assertEquals(listOf(imported.id, builtIn.id), lib.listRoms().map { it.id })
        lib.saveState(imported.id, byteArrayOf(6))
        lib.deleteRom(builtIn.id)
        assertArrayEquals(byteArrayOf(6), lib.loadState(imported.id))
        lib.deleteRom(imported.id)
        assertEquals(builtIn.id, lib.selectedRom()?.id)
        assertTrue(runCatching { lib.saveState(builtIn.id, byteArrayOf()) }.isFailure)
        assertArrayEquals(byteArrayOf(7, 4), lib.loadState(builtIn.id))
        assertFalse(directory.listFiles().orEmpty().any { it.extension == "tmp" })
    }

    @Test
    fun `display steps retain every console frame and pause adds no time`() {
        for (fps in listOf(50.0, 59.92, 60.0)) {
            for (dt in listOf(8L, 16L, 50L, 100L)) {
                val clock = GenesisFrameClock()
                var run = 0
                repeat((10_000 / dt).toInt()) {
                    run += clock.advance(dt, fps)
                    assertEquals(0, clock.advance(0, fps))
                }
                assertEquals((fps * 10).toInt(), run)
                clock.advance(15, fps)
                clock.reset()
                assertEquals(0, clock.advance(8, fps))
            }
        }
    }

    @Test
    fun `nonblocking writes preserve the unwritten tail in order until reset`() {
        val queue = GenesisAudioQueue()
        val heard = mutableListOf<Short>()
        var next = 0
        fun write(limit: Int) = queue.pump({ samples ->
            repeat(6) { samples[it] = (next++).toShort() }
            6
        }) { data, offset, size ->
            val written = minOf(size, limit)
            repeat(written) { heard.add(data[offset + it]) }
            written
        }
        assertEquals(2, write(2))
        assertEquals(0, write(0))
        assertEquals(4, write(20))
        assertEquals(2, write(2))
        assertEquals((0..7).map { it.toShort() }, heard)
        queue.reset()
        assertEquals(2, write(2))
        assertEquals(13.toShort(), heard.last())
    }

    @Test
    fun `cartridge stereo mix respects muted and disabled outputs`() {
        val settings = AppSettings(musicVolumePercent = 25f, effectsVolumePercent = 70f)
        assertEquals(.7f, settings.genesisGain)
        assertEquals(.25f, settings.copy(soundOn = false).genesisGain)
        assertEquals(0f, settings.copy(musicOn = false, soundOn = false).genesisGain)
        assertEquals(0f, settings.copy(musicOn = false, effectsVolumePercent = 0f).genesisGain)
    }
}
