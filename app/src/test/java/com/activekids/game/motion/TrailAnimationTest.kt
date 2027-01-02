package com.activekids.game.motion

import com.activekids.audio.SoundFx
import com.activekids.settings.AppSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class TrailAnimationTest {
    @Test fun cameraLooksAlternateAndSideLooksFollowTheRival() {
        assertEquals(listOf(TrailLeap.BACK_RIGHT, TrailLeap.SIDE_LEFT, TrailLeap.FORWARD,
            TrailLeap.BACK_LEFT, TrailLeap.SIDE_RIGHT, TrailLeap.FORWARD),
            (0..5).map { TrailLeap.choose(it, 3, 0) })
        for (i in 0..12) assertEquals(TrailLeap.FORWARD, TrailLeap.choose(i, 0, 0))
        assertEquals(TrailLeap.BACK_RIGHT, TrailLeap.choose(0, 3, -2))
        assertEquals(TrailLeap.BACK_LEFT, TrailLeap.choose(0, 3, 2))
        assertEquals(TrailLeap.SIDE_LEFT, TrailLeap.choose(1, 3, -1, rivalOnRight = false))
        assertEquals(TrailLeap.SIDE_RIGHT, TrailLeap.choose(1, 3, 1, rivalOnRight = true))
    }

    @Test fun realHopsKeepCameraPositionTakeoffAndLandingAtDifferentFrameRates() {
        for (step in listOf(8L, 16L, 33L)) {
            val settings = AppSettings(runnerRaceSize = 1)
            val duration = TrailStage.actSeconds(settings) * 1000L
            val cues = Array(2) { mutableListOf<SoundFx.Sfx>() }
            val races = listOf(3, 0).mapIndexed { i, every ->
                val options = settings.copy(mechanics = settings.mechanics.copy(runnerLookEvery = every))
                val round = TrailRound(options, TrailStage.FIRST, duration, 0, 13, TrailDashAssets.load(null)) { cues[i] += it }
                TrailRun(0, TrailCharacter.ORBIT, round)
            }
            val drive = TrailComputer(0, settings, 13, duration)
            races.forEach { it.trail.calibrate(0, drive.pose()); it.begin() }
            val observed = mutableSetOf<TrailLeap>()
            for (ms in 0L..3650L step step) {
                val pose = drive.pose(up = ms % 1200 in 400..599)
                val pictures = races.map { run ->
                    run.advance(step, pose)
                    run.settle(step)
                    run.picture(step, listOf(run), emptyList())
                    checkNotNull(run.frame)
                }
                val (a, b) = pictures
                assertArrayEquals(a.view, b.view, 0f)
                val active = a.runners.single()
                val quiet = b.runners.single()
                assertArrayEquals(active.place, quiet.place, 0f)
                val progress = races.first().trail.jumpProgress
                if (progress in 0f..1f && progress < 1f) {
                    val expected = TrailLeap.choose((ms / 1200).toInt(), 3, 0)
                    assertEquals(expected.pose(progress), active.pose, .001f)
                    assertEquals(TrailLeap.FORWARD.pose(progress), quiet.pose, .001f)
                    observed += expected
                }
            }
            assertEquals(3, observed.size)
            assertEquals(3, cues.first().count { it == SoundFx.Sfx.JUMP })
            assertEquals(cues[0], cues[1])
        }
    }

    @Test fun everyBakedHeadFacesTheViewerAtTheApexAndRejoinsTheLanding() {
        val data = ByteBuffer.wrap(File("src/main/assets/trail_dash/world.bin").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        data.position(4)
        repeat(data.int) {
            val nameLength = data.get().toInt()
            data.position(data.position() + nameLength + 4)
            val bytes = 16 * data.int + 2 * data.int
            data.position(data.position() + bytes)
        }
        val joints = data.get().toInt()
        val count = data.get().toInt() and 255
        assertEquals(14, joints)
        assertEquals(TrailLeap.poseCount, count)
        val poses = data.asFloatBuffer()
        val size = joints * 12
        assertEquals(TrailCharacter.entries.size * count * size, poses.remaining())
        for (character in TrailCharacter.entries) {
            fun at(pose: Float) = (count * character.ordinal + pose.toInt()) * size
            // The head is joint 2. Column 2 of its rotation matrix is the forward axis.
            fun forward(clip: TrailLeap, axis: Int) = poses[at(clip.pose(.5f)) + 2 * 12 + axis * 4 + 2]
            assertTrue(forward(TrailLeap.BACK_LEFT, 2) < -.95f)
            assertTrue(forward(TrailLeap.BACK_RIGHT, 2) < -.95f)
            assertTrue(forward(TrailLeap.SIDE_LEFT, 0) < -.85f)
            assertTrue(forward(TrailLeap.SIDE_RIGHT, 0) > .85f)
            assertTrue(forward(TrailLeap.FORWARD, 2) > .95f)
            for (clip in TrailLeap.entries) for (i in 0 until size) {
                assertEquals(poses[at(TrailLeap.landing(0f)) + i], poses[at(clip.pose(1f)) + i], .00001f)
            }
        }
    }
}
