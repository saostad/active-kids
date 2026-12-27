package com.activekids.game.motion

import com.activekids.game.GameSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

class TrailWorldTest {
    private val loops = TrailLoops(300f, 700f, 96f)
    private val speed = 0.05f // metres per millisecond, a boost at full pace

    private fun runner(side: Float = 0f, airborne: Boolean = false, ducking: Boolean = false) = TrailWorld.RunnerView(
        TrailCharacter.DASH, side, 0f, if (airborne) 1.2f else 0f, airborne, ducking, landing = false, boosting = true, stride = 0.4f,
        bank = 1f, shield = 0xA855F7, blink = false, accent = 0x38BDF8, spin = 1f,
    )

    /** Runs through all eight levels, 40 seconds each, and hands every picture over. */
    private fun travel(see: (TrailFrame, Float, TrailZone, List<TrailWorld.RunnerView>) -> Unit) {
        val world = TrailWorld(TrailCourse(Random(4), loops), 4)
        world.start(TrailZone.EMERALD_COAST, 0f)
        val step = 80L
        for (tick in 0 until 4_000) {
            val time = tick * step
            val zone = TrailZone.entries[(time / 40_000L).toInt()]
            val distance = time * speed
            val runners = listOf(runner(if (tick / 40 % 3 == 0) -2.3f else 2.3f, airborne = tick % 11 == 0, ducking = tick % 7 == 0))
            world.advance(step, distance, speed, zone, 40_000L - time % 40_000L, runners, boosting = tick % 90 < 30)
            val items = listOf(TrailWorld.Item("ring", 0f, 1f, distance + 20f, halo = 0xFFB82E, haloSize = 1f))
            see(world.frame(distance, time, 0.5f, items, runners, TrailSparks(Random(1)), 0f to 0f), distance, zone, runners)
        }
    }

    @Test
    fun theRunnerStaysInThePictureEvenInLoops() {
        travel { frame, distance, zone, runners ->
            val where = "$zone at $distance m"
            val feet = checkNotNull(frame.project(runners[0].side, runners[0].hop, frame.view[16])) { where }
            val head = checkNotNull(frame.project(runners[0].side, runners[0].hop + 1.8f, frame.view[16])) { where }
            for (p in listOf(feet, head)) {
                assertTrue("$where: ${p[0]}", p[0] in 60f..GameSpace.WIDTH - 60f)
                assertTrue("$where: ${p[1]}", p[1] in 80f..GameSpace.HEIGHT - 10f)
            }
            assertTrue("$where: upside down", head[1] < feet[1] - 60f)
        }
    }

    @Test
    fun everyPictureIsCompleteAndUsesMeshesThatExist() {
        val meshes = meshNames()
        val used = HashSet<String>()
        travel { frame, distance, _, _ ->
            for (values in listOf(frame.view, frame.sky, frame.lands, frame.path, frame.things, frame.glows, frame.streaks)) {
                assertTrue("At $distance m", values.all { it.isFinite() })
            }
            assertEquals(frame.counts.sum() * TrailWorld.THING_FLOATS, frame.things.size)
            assertEquals(0, frame.glows.size % 8)
            assertEquals(0, frame.streaks.size % 12)
            used += frame.meshes
            used += frame.runners.map { it.mesh }
        }
        used += listOf("hurdle", "blocker", "gate", "pad", "box", "heart")
        used += TrailCharacter.entries.flatMap { listOf(it.name.lowercase(), "${it.name.lowercase()}_ball") }
        assertTrue("Missing: ${used - meshes}", meshes.containsAll(used))
        assertTrue("Never shown: ${meshes - used}", (meshes - used).isEmpty())
    }

    @Test
    fun theNextLevelBeginsBehindItsArchAndNotAroundTheRunner() {
        var arches = 0
        var before = TrailZone.EMERALD_COAST
        travel { frame, distance, zone, _ ->
            if (zone != before) {
                // The border was on the road well ahead of time and is now under the runner's feet.
                assertEquals("$zone", frame.view[16], frame.view[15], 6f)
                arches++
            }
            before = zone
            assertNotNull(distance)
        }
        assertEquals(7, arches)
    }

    /** Names in the file the renderer loads, read the way trail_world.py describes it. */
    private fun meshNames(): Set<String> {
        val data = ByteBuffer.wrap(File("src/main/assets/trail_dash/world.bin").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals("TRW1", ByteArray(4).also(data::get).decodeToString())
        return (0 until data.int).map {
            val name = ByteArray(data.get().toInt()).also(data::get).decodeToString()
            data.float
            val vertices = data.int
            val indices = data.int
            data.position(data.position() + vertices * 16 + indices * 2)
            name
        }.toSet()
    }
}
