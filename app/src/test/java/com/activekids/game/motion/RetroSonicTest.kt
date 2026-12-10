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
            assertEquals(0, state.buttonMask and GenesisButtons.B)
        }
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
