package com.activekids.game.motion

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

    private fun makeFakeSegaRom(title: String = "SONIC THE HEDGEHOG 2", size: Int = 64 * 1024): ByteArray {
        val rom = ByteArray(size)
        "SEGA MEGA DRIVE ".toByteArray(Charsets.US_ASCII).copyInto(rom, 0x100)
        val paddedTitle = title.padEnd(48, ' ').take(48).toByteArray(Charsets.US_ASCII)
        paddedTitle.copyInto(rom, 0x120)
        paddedTitle.copyInto(rom, 0x150)
        return rom
    }

    @Test
    fun `stepping left and right toggles dpad with hysteresis`() {
        val controls = RetroSonicControls()
        val neutral = controls.update(16L, makePose(hipX = 960f))
        assertEquals(0, neutral.buttonMask)
        assertTrue(neutral.calibrated)

        val stepRight = controls.update(16L, makePose(hipX = 960f + 140f))
        assertTrue(stepRight.movingRight)
        assertFalse(stepRight.movingLeft)
        assertTrue((stepRight.buttonMask and GenesisButtons.RIGHT) != 0)

        // Stay inside hysteresis band -> still moving right
        val edgeRight = controls.update(16L, makePose(hipX = 960f + 85f))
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
    fun `jumping upward presses Genesis B button`() {
        val controls = RetroSonicControls()
        controls.update(16L, makePose(shoulderY = 400f))

        // Jump up by 70px (> 0.24 * 220 = 52.8px)
        val jumped = controls.update(16L, makePose(shoulderY = 330f))
        assertTrue(jumped.jumping)
        assertTrue((jumped.buttonMask and GenesisButtons.B) != 0)
    }

    @Test
    fun `squatting while stationary holds DOWN and auto-pulses B for Spin Dash`() {
        val controls = RetroSonicControls()
        controls.update(16L, makePose(hipX = 960f, shoulderY = 360f))

        // Squat down by 80px (> 0.28 * 220 = 61.6px)
        var sawSpinDashPulse = false
        for (i in 0 until 20) {
            val state = controls.update(20L, makePose(hipX = 960f, shoulderY = 440f))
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
        val controls = RetroSonicControls()
        controls.update(16L, makePose(hipX = 960f, shoulderY = 360f))

        for (i in 0 until 20) {
            val state = controls.update(20L, makePose(hipX = 1120f, shoulderY = 440f))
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
        val controls = RetroSonicControls()
        controls.update(16L, makePose(hipX = 960f, shoulderY = 360f))

        for (i in 0 until 25) {
            val state = controls.update(20L, makePose(hipX = 960f, shoulderY = 440f), autoSpinDash = false)
            assertTrue(state.crouching)
            assertFalse(state.spinDashCharging)
            assertTrue((state.buttonMask and GenesisButtons.DOWN) != 0)
            assertEquals("Games without Spin Dash must not pulse B while squatting", 0, state.buttonMask and GenesisButtons.B)
        }
    }

    @Test
    fun `slow squat is not swallowed by baseline drift and stays steady with hysteresis`() {
        val controls = RetroSonicControls()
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

        // Lower slowly over ~1.4 seconds (70 frames * 20ms) by 42px (~0.19 torso)
        var enteredAtFrame = -1
        for (i in 1..70) {
            val frac = i / 70f
            val hipY = 580f + 42f * frac
            val shoulderY = 360f + 42f * frac
            val kneeY = 740f - 10f * frac
            val s = controls.update(20L, fullPose(hipY = hipY, shoulderY = shoulderY, kneeY = kneeY))
            if (s.crouching && enteredAtFrame < 0) enteredAtFrame = i
        }
        assertTrue("Slow squat must trigger crouching instead of being swallowed by baseline drift", enteredAtFrame in 1..70)

        // Slight upward bounce / landmark jitter near threshold (from +42px back to +24px = 0.11 torso,
        // between exit 0.09 and enter 0.14) must stay crouched without flickering!
        for (hipY in listOf(616f, 610f, 604f)) {
            val held = controls.update(33L, fullPose(hipY = hipY, shoulderY = hipY - 220f, kneeY = 735f))
            assertTrue("Hysteresis should keep crouch steady through slight landmark jitter (hipY=$hipY)", held.crouching)
        }
    }

    @Test
    fun `forward-leaning squat and two-knee squat register while lifting one knee does not`() {
        val controls = RetroSonicControls()
        fun fullPose(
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

        // 2. Forward-leaning squat (hips drop only 20px = 0.09 torso, shoulders drop 52px = 0.24 torso) -> SQUATS!
        val forwardSquat = controls.update(20L, fullPose(hipY = 600f, shoulderY = 412f))
        assertTrue("Forward-leaning squat should trigger crouching", forwardSquat.crouching)
        assertTrue((forwardSquat.buttonMask and GenesisButtons.DOWN) != 0)
        repeat(5) { controls.update(20L, fullPose()) }

        // 3. Perspective-foreshortened two-knee squat (hips drop 22px = 0.10 torso, both knees compress >30%) -> SQUATS!
        val kneeSquat = controls.update(20L, fullPose(hipY = 602f, shoulderY = 382f, leftKneeY = 710f, rightKneeY = 712f))
        assertTrue("Two-knee bent squat should trigger crouching even with modest hip pixel drop", kneeSquat.crouching)
        assertTrue((kneeSquat.buttonMask and GenesisButtons.DOWN) != 0)

        // 4. Slight sideways lean/drift while squatting in Sonic 2 still sends clean DOWN and charges Spin Dash!
        var sawSpinDash = false
        for (i in 0 until 20) {
            val s = controls.update(20L, fullPose(hipX = 960f + 60f, hipY = 602f, shoulderXOffset = 55f, shoulderY = 382f, leftKneeY = 710f, rightKneeY = 712f))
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
        val controls = RetroSonicControls()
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
        assertFalse(
            "Standing up from Spin Dash crouch must not trigger a false jump",
            controls.update(33L, poseWithFeet(hipY = 578f, shoulderY = 358f, ankleY = 860f)).jumping,
        )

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
    fun `small lean or step pulses dpad gently for precision walk and air nudges while full step holds 100 percent`() {
        val controls = RetroSonicControls()
        controls.update(16L, makePose(hipX = 960f, shoulderY = 400f))

        // Gentle step right (+75px -> step = 0.205, between nudgeEnter 0.158 and fullRun 0.33)
        var groundRightFrames = 0
        val sampleFrames = 30
        for (i in 0 until sampleFrames) {
            val s = controls.update(16L, makePose(hipX = 960f + 75f, shoulderY = 400f))
            assertTrue(s.movingRight)
            assertTrue("Precision zone should have moveIntensity < 1, got ${s.moveIntensity}", s.moveIntensity in 0.15f..0.95f)
            if ((s.buttonMask and GenesisButtons.RIGHT) != 0) groundRightFrames++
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
            if ((s.buttonMask and GenesisButtons.RIGHT) != 0) airRightFrames++
        }
        assertTrue(
            "Gentle air nudge should pulse lightly so Sonic doesn't overshoot close targets, got $airRightFrames/20",
            airRightFrames in 3..12,
        )

        // Full step right (+140px -> step = 0.382 >= fullRun 0.33) -> 100% solid RIGHT every frame
        var fullRunFrames = 0
        for (i in 0 until 20) {
            val s = controls.update(16L, makePose(hipX = 960f + 140f, shoulderY = 400f))
            assertEquals(1f, s.moveIntensity, 0.001f)
            if ((s.buttonMask and GenesisButtons.RIGHT) != 0) fullRunFrames++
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
}
