package com.activekids.game.motion

import com.activekids.audio.SoundFx
import com.activekids.settings.AppSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class TrailAnimationTest {
    @Test fun timingAndShoulderVaryByRaceAndRunnerWithoutChangingTheRequestedFrequency() {
        fun jumps(seed: Int, slot: Int, every: Int = 3): List<TrailLeap> {
            val looks = TrailJumpLooks(seed, slot, every)
            return List(180) { looks.next(0) }
        }
        val sequence = jumps(13, 0)
        assertEquals(sequence, jumps(13, 0))
        assertNotEquals(sequence, jumps(14, 0))
        assertNotEquals(sequence, jumps(13, 1))
        assertEquals(TrailLeap.entries.toSet() - TrailLeap.FLIP, sequence.toSet())
        val backs = setOf(TrailLeap.BACK_RIGHT, TrailLeap.BACK_LEFT)
        val times = sequence.indices.filter { sequence[it] in backs }
        assertEquals(setOf(2, 3, 4), times.zipWithNext { a, b -> b - a }.toSet())
        assertTrue(sequence.zipWithNext().none { (a, b) -> a == b })
        assertTrue(jumps(13, 0, 0).all { it == TrailLeap.FORWARD })
        assertTrue(jumps(13, 0, 1).all { it in backs })
        assertTrue((0..24).map { jumps(it, 0).first() }.toSet().size > 2)
    }

    @Test fun sideLooksPreferNearbyRivalsAndCameraTurnsStayInsideTheCourse() {
        for (right in listOf(false, true)) {
            val looks = TrailJumpLooks(9, 2, 3)
            val moves = List(36) { looks.next(if (right) 2 else -2, rivalOnRight = right) }
            assertEquals(setOf(TrailLeap.FORWARD,
                if (right) TrailLeap.BACK_LEFT else TrailLeap.BACK_RIGHT,
                if (right) TrailLeap.SIDE_RIGHT else TrailLeap.SIDE_LEFT), moves.toSet())
        }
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
            val looks = TrailJumpLooks(13, 0, 3)
            val expected = List(3) { looks.next(0) }
            val observed = mutableSetOf<Int>()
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
                    val index = (ms / 1200).toInt()
                    assertEquals(expected[index].pose(progress), active.pose, .001f)
                    assertEquals(TrailLeap.FORWARD.pose(progress), quiet.pose, .001f)
                    observed += index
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
