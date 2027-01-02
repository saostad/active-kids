package com.activekids.game.motion

import com.activekids.game.GameSpace
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

class TrailWorldTest {
    private val plan = TrailPlan(4, 0.05f, 150f, 214f, 275f)
    private fun runner(road: TrailRoad, side: Float, airborne: Boolean = false, ducking: Boolean = false) = TrailWorld.RunnerView(
        TrailCharacter.DASH, road, side, 0f, if (airborne) 1.2f else 0f, airborne, ducking, landing = false, boosting = true, stride = 0.4f,
        bank = 1f, shield = 0xA855F7, blink = false, accent = 0x38BDF8, spin = 1f,
    )

    @Test
    fun ordinaryHopsKeepTheArticulatedRunnerAndLeaveTheCameraAlone() {
        val world = TrailWorld(TrailCourse(Random(1), plan), 1)
        world.start(TrailZone.EMERALD_COAST, TrailLook.Light.DAY, 0f)
        fun frame(jumping: Boolean) = world.frame(0f, 16, 0f, emptyList(),
            listOf(runner(TrailRoad.MAIN, 0f, airborne = jumping)), TrailSparks(Random(1)), 0f to 0f)
        val air = frame(true)
        val ground = frame(false)
        assertTrue(air.view.contentEquals(ground.view))
        val body = air.runners.single()
        assertEquals("dash", body.mesh)
        assertEquals(TrailLeap.FORWARD.pose(0f), body.pose, 0f)
        assertEquals(1f, body.strideWeight, 0f)
        assertEquals(1.2f, body.place[1], .0001f)
        assertEquals(0f, body.place[7], 0f)
        assertEquals(body.mesh, ground.runners.single().mesh)
    }

    private val speed = 0.05f // metres per millisecond, a boost at full pace

    private class Shot(val frame: TrailFrame, val distance: Float, val zone: TrailZone, val road: TrailRoad, val runner: TrailWorld.RunnerView, val checkpointAt: Float)

    /** Runs through each ground level for 40 seconds with a checkpoint in the middle. */
    private fun travel(wide: Float = GameSpace.WIDTH, high: Float = GameSpace.HEIGHT, plan: TrailPlan = this.plan, see: (Shot) -> Unit) {
        val world = TrailWorld(TrailCourse(Random(4), plan), 4)
        val step = 40L
        var forks = 0
        var last: TrailSection? = null
        var road = TrailRoad.MAIN
        for (tick in 0 until TrailZone.running.size * 1_000) {
            val time = tick * step
            val zone = TrailZone.running[(time / 40_000L).toInt()]
            val distance = time * speed
            val checkpoint = ((time / 40_000L) * 40_000L + 20_000L) * speed
            val passed = distance > checkpoint
            if (time % 40_000L == 0L) world.start(zone, TrailLook.Light.DAY, distance)
            val section = plan.at(distance)
            if (section !== last) {
                last = section
                road = section?.roads?.keys?.toList()?.takeIf { it.isNotEmpty() }?.let { it[forks++ % it.size] } ?: TrailRoad.MAIN
            }
            val flying = plan.flying(road, distance)
            val edge = TrailWorld.LANE + plan.extraWidth
            val runner = runner(road, if (tick / 80 % 3 == 0) -edge else edge, airborne = flying || tick % 11 == 0, ducking = tick % 7 == 0)
            world.advance(
                step, distance, zone, if (passed) TrailLook.Light.NIGHT else TrailLook.Light.DAY, checkpoint.takeIf { !passed && it - distance < 300f }, TrailLook.Light.NIGHT,
                road, listOf(runner), boosting = tick % 90 < 30,
            )
            val items = listOf(TrailWorld.Item("ring", 0f, 1f, distance + 20f, halo = 0xFFB82E, haloSize = 1f, road = road))
            val aim = plan.after(distance) { it.splits }?.let { it to it.roads.keys.first() }
            see(Shot(world.frame(distance, time, 0.5f, items, listOf(runner), TrailSparks(Random(1)), 0f to 0f, road, aim = aim, wide = wide, high = high), distance, zone, road, runner, checkpoint))
        }
    }

    @Test
    fun theRunnerStaysInThePictureOnEveryRoad() = staysInThePicture(GameSpace.WIDTH, GameSpace.HEIGHT)

    @Test
    fun theRunnerStaysInHalfAPicture() = staysInThePicture(1_440f, 1_620f)

    @Test
    fun aSpringKeepsTheWholeFlipBelowTheHudInSoloAndSplitScreen() {
        for (lanes in listOf(TrailLane.classic, TrailLane.wide)) for (lane in lanes) {
            val course = TrailPlan(7, .03f, 800f, 0f, 250f, lanes = lanes)
            val world = TrailWorld(TrailCourse(Random(7), course), 7)
            val zone = TrailZone.EMERALD_COAST
            val day = TrailLook.Light.DAY
            world.start(zone, day, 0f)
            for (i in -35..72) {
                val distance = (i + 35) * .48f
                val phase = (i / 72f).coerceAtLeast(0f)
                val hop = TrailDashLogic.SPRING_METRES * 4 * phase * (1 - phase)
                val runner = TrailWorld.RunnerView(
                    TrailCharacter.ORBIT, TrailRoad.MAIN, lane.offset * TrailWorld.LANE, 0f,
                    hop, hop > 0, false, false, false, 0f, 0f, null, false, 0, 0f,
                    flip = phase.takeIf { hop > 0f }, spring = hop > 0f,
                )
                world.advance(16, distance, zone, day, null, day, runner.road, listOf(runner), false)
                if (i < 0) continue
                for (wide in listOf(1920f, 960f)) {
                    val frame = world.frame(distance, i * 16L, 0f, emptyList(), listOf(runner), TrailSparks(Random(1)),
                        0f to 0f, wide = wide, high = 1080f)
                    for (height in listOf(hop, hop + 2.2f)) {
                        val point = checkNotNull(frame.project(runner.side, height, frame.view[16]))
                        assertTrue("$lane frame=$i width=$wide ${point.toList()}", point[1] in 105f..1060f)
                    }
                }
            }
        }
    }

    @Test
    fun outsideLanesStayVisibleOnFiveLaneRoadsAndInSplitScreen() {
        val course = TrailPlan(4, .05f, 150f, 214f, 275f, lanes = TrailLane.wide)
        assertEquals(6.45f, course.halfWidth, .001f)
        staysInThePicture(GameSpace.WIDTH, GameSpace.HEIGHT, course)
        staysInThePicture(1440f, 1620f, course)
    }

    private fun staysInThePicture(wide: Float, high: Float, plan: TrailPlan = this.plan) {
        val seen = HashSet<Pair<TrailSpecial?, TrailRoad>>()
        travel(wide, high, plan) { shot ->
            val special = plan.at(shot.distance)
            seen += special?.kind to shot.road
            val where = "${shot.zone} at ${shot.distance} m, ${special?.kind} ${shot.road} ${special?.let { shot.distance - it.start }}"
            val feet = checkNotNull(shot.frame.project(shot.runner.side, shot.runner.hop, shot.frame.view[16])) { where }
            val head = checkNotNull(shot.frame.project(shot.runner.side, shot.runner.hop + 1.8f, shot.frame.view[16])) { where }
            for (p in listOf(feet, head)) {
                assertTrue("$where: ${p[0]}", p[0] in 60f..wide - 60f)
                assertTrue("$where: ${p[1]}", p[1] in 80f..high - 10f)
            }
            assertTrue("$where: upside down", head[1] < feet[1] - 60f)
        }
        assertTrue("$seen", TrailSpecial.entries.all { kind -> seen.any { it.first == kind } } && seen.map { it.second }.toSet().size == 3)
    }

    @Test
    fun railDistrictsHaveSwitchesAndStuntsAndRenderTheirOwnVehicles() {
        for ((zone, meshes) in listOf(
            TrailZone.SNOW_METRO to listOf("z5c", "z5e"),
            TrailZone.COPPER_MINE to listOf("z7c", "z7d"),
        )) {
            val rails = TrailPlan(4, speed, 150f, 214f, 275f, zone)
            val sections = rails.between(0f, 1800f)
            assertTrue(zone.name, sections.any { it.splits })
            assertTrue(zone.name, sections.any { it.kind == TrailSpecial.BIG_JUMP })
            assertEquals(if (zone == TrailZone.SNOW_METRO) TrailSpecial.HIGH_ROAD else TrailSpecial.FORK, sections.first().kind)
            val world = TrailWorld(TrailCourse(Random(4), rails), 4)
            val runners = listOf(runner(TrailRoad.MAIN, 0f))
            world.start(zone, TrailLook.Light.DAY, 0f)
            world.advance(16, 0f, zone, TrailLook.Light.DAY, null, TrailLook.Light.DAY, TrailRoad.MAIN, runners, boosting = false)
            val frame = world.frame(0f, 0L, 0f, emptyList(), runners, TrailSparks(Random(1)), 0f to 0f, TrailRoad.MAIN)
            assertTrue(zone.name, meshes.all { it in frame.meshes })
        }
    }

    @Test
    fun oreBucketsFollowTheRoundClockAndKeepClearOfTheFork() {
        val zone = TrailZone.COPPER_MINE
        val rails = TrailPlan(4, speed, 150f, 214f, 275f, zone)
        val world = TrailWorld(TrailCourse(Random(4), rails), 4)
        val runners = listOf(runner(TrailRoad.MAIN, 0f))
        world.start(zone, TrailLook.Light.DAY, 0f)
        world.advance(16, 0f, zone, TrailLook.Light.DAY, null, TrailLook.Light.DAY, TrailRoad.MAIN, runners, boosting = false)
        fun bucketPositions(time: Long): List<Float> {
            val frame = world.frame(0f, time, 0f, emptyList(), runners, TrailSparks(Random(1)), 0f to 0f)
            val group = frame.meshes.indexOf("ore_bucket")
            assertTrue("No moving ore on a wired stretch", group >= 0 && "lift_span" in frame.meshes)
            val first = frame.counts.take(group).sum()
            return List(frame.counts[group]) {
                val offset = (first + it) * TrailWorld.THING_FLOATS
                val at = frame.things[offset + 2] - frame.view[16]
                assertTrue("Bucket over a switch at $at", rails.near(at, 8f, 8f) == null)
                assertTrue("Bucket below the gantry", frame.things[offset + 1] > 4f)
                at
            }
        }
        val paused = bucketPositions(100)
        assertEquals(paused, bucketPositions(100))
        assertTrue(paused != bucketPositions(600))
    }

    @Test
    fun passingTrainsAndMissedGoldCannotCoverTheChaseCamera() {
        val world = TrailWorld(TrailCourse(Random(4), plan), 4)
        val zone = TrailZone.SNOW_METRO
        val runners = listOf(runner(TrailRoad.MAIN, 0f))
        world.start(zone, TrailLook.Light.DAY, 0f)
        world.advance(16, 0f, zone, TrailLook.Light.DAY, null, TrailLook.Light.DAY, TrailRoad.MAIN, runners, boosting = false)
        fun visible(mesh: String, side: Float, ahead: Float): Boolean {
            val items = listOf(TrailWorld.Item(mesh, side, 0f, ahead))
            return mesh in world.frame(0f, 0L, 0f, items, runners, TrailSparks(Random(1)), 0f to 0f).meshes
        }
        for (mesh in listOf("block5", "block7")) {
            assertTrue(visible(mesh, 0f, 1f))
            assertTrue(visible(mesh, TrailWorld.LANE, -2f))
            assertTrue(!visible(mesh, 0f, -2f))
        }
        assertTrue(visible("ring", 0f, 1f))
        assertTrue(!visible("ring", 0f, -5f))
        assertTrue(visible(TrailThrow.BOMB.mesh, 0f, 1f))
        assertTrue(!visible(TrailThrow.BOMB.mesh, 0f, -5f))
    }

    @Test
    fun everyPictureIsCompleteAndUsesMeshesThatExist() {
        val meshes = meshNames()
        val used = HashSet<String>()
        travel { shot ->
            val frame = shot.frame
            for (values in listOf(frame.view, frame.sky, frame.lands, frame.path, frame.things, frame.glows, frame.streaks)) {
                assertTrue("At ${shot.distance} m", values.all { it.isFinite() })
            }
            assertEquals(frame.counts.sum() * TrailWorld.THING_FLOATS, frame.things.size)
            assertEquals(0, frame.glows.size % 8)
            assertEquals(0, frame.streaks.size % 12)
            used += frame.meshes
            used += frame.runners.map { it.mesh }
        }
        // What the game itself puts on the road.
        val zones = TrailZone.running.map { it.sceneryNumber }
        used += zones.flatMap { listOf("jump$it", "block$it", "duck$it") }
        used += listOf("tide_boom", "tide_sail", "tide_crab")
        used += listOf("pad", "box", "heart", "spring", "pot", "orb", "goal", "bunny", "chick", "penguin", "dragon", "dragonbody")
        used += TrailThrow.entries.map { it.mesh }
        used += TrailLane.entries.map { "relay_${it.boxColor}" }
        for (layer in listOf(1, 9)) {
            val route = TrailPlan(17, .03f, 270f, 210f, 270f, TrailZone.WORLD_TOUR, 1,
                finish = 3600f, glass = .75f, bridgeDetail = layer)
            val bridge = TrailWorld(TrailCourse(Random(17), route), 17)
            bridge.start(TrailZone.EMERALD_COAST, TrailLook.Light.DAY, 0f)
            val frame = bridge.frame(40f, 1000L, 0f, emptyList(), listOf(runner(TrailRoad.MAIN, 0f)),
                TrailSparks(Random(1)), 0f to 0f)
            used += frame.meshes
            assertEquals(layer, checkNotNull(frame.storm).level)
            assertTrue(frame.storm.lamp.all { it.isFinite() })
        }
        used += zones.map { "cave$it" }
        val coast = TrailZone.TIDAL_ISLES
        for (act in 1..TrailStage.ACTS) {
            val route = TrailPlan(4, speed, 150f, 214f, 275f, coast, act)
            val island = TrailWorld(TrailCourse(Random(4), route), 4)
            val racers = listOf(runner(TrailRoad.MAIN, 0f))
            island.start(coast, TrailLook.Light.DAY, 0f)
            val frame = island.frame(0f, 0L, 0f, emptyList(), racers, TrailSparks(Random(1)), 0f to 0f)
            val landmark = listOf("shore_tree", "tide_skiff", "tide_beacon")[act-1]
            assertTrue("Missing $landmark", landmark in frame.meshes)
            assertEquals(listOf(TrailLook.HEADLAND, TrailLook.PIER, TrailLook.BREAKWATER)[act-1], frame.lands[7])
            used += frame.meshes
        }
        used += TrailCharacter.entries.flatMap { listOf(it.name.lowercase(), "${it.name.lowercase()}_ball", "jet_${it.name.lowercase()}") }
        assertTrue("Missing: ${used - meshes}", meshes.containsAll(used))
        assertTrue("Never shown: ${meshes - used}", (meshes - used).isEmpty())
    }

    @Test
    fun theLightChangesUnderTheCheckpointArch() {
        var arches = 0
        var before: Shot? = null
        travel { shot ->
            val last = before
            if (last != null && last.distance <= shot.checkpointAt && shot.distance > shot.checkpointAt) {
                // The arch was on the road well ahead of time and is now under the runner's feet.
                assertEquals("${shot.zone}", shot.frame.view[16], shot.frame.view[15], 6f)
                assertTrue("arch" in shot.frame.meshes)
                val later = TrailLook.of(shot.zone).sky(TrailLook.Light.NIGHT)
                val day = TrailLook.of(shot.zone).sky(TrailLook.Light.DAY)
                assertTrue(later.zip(day).any { (a, b) -> kotlin.math.abs(a - b) > 0.02f })
                arches++
            }
            before = shot
        }
        assertEquals(TrailZone.running.size, arches)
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
