package com.activekids.game.motion

import com.activekids.audio.SoundFx
import com.activekids.game.GameProgressRepository
import com.activekids.game.HintBudget
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrailFlightTest {
    private val settings = AppSettings(jetBoardingSeconds = 3.6f, runnerZoneMinutes = 3, maxPlayers = 4)

    private fun pose(cx: Float = 960f, leanX: Float = 0f, armsOut: Boolean = false): MotionPose {
        val torso = 250f
        val hipY = 620f
        val shoulderY = hipY - torso
        val reach = if (armsOut) torso * 1.1f else torso * 0.35f
        val handY = if (armsOut) shoulderY else hipY
        return MotionPose(
            left = Arm(Point(cx - 80f + leanX, shoulderY), Point(cx - 80f + leanX - reach, handY)),
            right = Arm(Point(cx + 80f + leanX, shoulderY), Point(cx + 80f + leanX + reach, handY)),
            hipCenter = Point(cx, hipY),
            torsoHeight = torso,
            measuredTorso = true,
        )
    }

    private fun party(
        stage: TrailStage = TrailStage.FIRST_FLIGHT,
        checkpoint: Boolean = false,
        custom: AppSettings = settings,
        cued: MutableList<SoundFx.Sfx> = mutableListOf(),
    ): TrailFlightParty {
        val actMs = TrailStage.actSeconds(custom) * 1000L
        return TrailFlightParty(
            settings = custom,
            difficulty = GameDifficulty.MEDIUM,
            stage = stage,
            actMs = actMs,
            startMs = if (checkpoint) actMs / 2 else 0L,
            doneBefore = 0,
            baseMissionGoal = stage.goal(custom, GameDifficulty.MEDIUM, TrailStage.actSeconds(custom)),
            leadCharacter = TrailCharacter.DASH,
            assets = TrailDashAssets.load(null),
            hints = HintBudget(3),
            cue = { cued += it },
            seed = 7,
        )
    }

    @Test
    fun cameraRejectsTrackingJitterWithoutDelayingTheJetOrDriftingOnPause() {
        for (tick in listOf(8L, 16L)) {
            val p = party(custom = settings.copy(jetBoardingSeconds = 0f))
            p.gather(mapOf(0 to pose()), tick)
            fun move(ms: Long, input: Float): RallyFrame {
                p.advance(ms, mapOf(0 to pose(leanX = input)))
                return checkNotNull(p.picture?.tiles?.single()?.flight)
            }
            // A stationary child with alternating tracking error on 31 Hz samples.
            val samples = List(128) { move(tick, if ((it * tick / 32) % 2 == 0L) 2f else -2f) }.takeLast(64)
            val cameraRange = samples.maxOf { it.cameraPosition } - samples.minOf { it.cameraPosition }
            val jetRange = samples.maxOf { it.position } - samples.minOf { it.position }
            assertTrue("camera range $cameraRange for jet range $jetRange at $tick ms", cameraRange < jetRange / 10)
            val step = move(tick, 80f)
            assertTrue(step.position > samples.last().position)
            assertEquals(step, move(0, -80f))
            val settled = move(500, 80f)
            assertEquals(.8f, settled.position, .001f)
            assertEquals(settled.position, settled.cameraPosition, .005f)
        }
    }

    @Test
    fun smoothingDoesNotChangeSteeringOrOutcomesAndKeepsTheJetInView() {
        val direct = settings.copy(jetBoardingSeconds = 0f, jetSteerSpeed = 6f, jetCameraSmoothingMs = 0f)
        val a = party(custom = direct)
        val b = party(custom = direct.copy(jetCameraSmoothingMs = 80f))
        for (p in listOf(a, b)) p.gather(mapOf(0 to pose()), 16L)
        repeat(400) { i ->
            val poses = mapOf(0 to pose(leanX = if (i % 80 < 40) 90f else -90f, armsOut = i % 100 < 50))
            a.advance(16L, poses)
            b.advance(16L, poses)
            val raw = checkNotNull(a.picture?.tiles?.single()?.flight)
            val smooth = checkNotNull(b.picture?.tiles?.single()?.flight)
            assertEquals(raw.position, raw.cameraPosition, 0f)
            assertEquals(raw.position, smooth.position, 0f)
            assertEquals(raw.remaining, smooth.remaining, 0f)
            assertTrue(abs(smooth.cameraPosition - smooth.position) <= .451f)
            assertEquals(a.missionDone, b.missionDone)
            assertEquals(a.runs.getValue(0).race.hits, b.runs.getValue(0).race.hits)
        }
    }

    @Test
    fun onlyTheCanopyUsesTransparentTrianglesIncludingAtTheLoopSeam() {
        for (name in RallySector.entries.map { it.asset } + "trees") {
            val mesh = ByteBuffer.wrap(File("src/main/assets/jetstream/$name.mesh").readBytes()).order(ByteOrder.LITTLE_ENDIAN)
            val sections = List(26) { mesh.int }
            assertEquals(sections.take(10), sections.drop(16))
            assertEquals(sections.sum() * 8, mesh.remaining())
            val first = mesh.position()
            for (i in first until mesh.limit() step 8) {
                if ((mesh.get(i + 6).toInt() == 5) != (name == "trees")) {
                    throw AssertionError("Wrong material in $name at byte $i")
                }
            }
        }
    }

    @Test
    fun boardingRunsCharacterLeapsIntoJetAndHandsOffToCanyonFlight() {
        val cued = mutableListOf<SoundFx.Sfx>()
        val p = party(cued = cued)
        val p0 = pose()
        assertTrue(p.gather(mapOf(0 to p0), 16L))
        assertTrue(p.isBoarding)

        // Phase 1: sprinting down the runway toward the parked jet.
        repeat(40) { p.advance(16L, mapOf(0 to p0)) }
        assertTrue(p.isBoarding)
        val sprintTile = checkNotNull(p.picture?.tiles?.single())
        val sprintFrame = checkNotNull(sprintTile.frame)
        assertNull(sprintTile.flight)
        assertTrue("Jet mesh should be on runway", "jet_dash" in sprintFrame.meshes)
        assertEquals(listOf("dash"), sprintFrame.runners.map { it.mesh })

        // Pause freezes boarding cleanly.
        val frozenAt = p.boardingElapsedMs
        p.advance(0L, mapOf(0 to p0))
        assertEquals(frozenAt, p.boardingElapsedMs)

        // Phase 2: leaping in spin-ball arc into the cockpit.
        while (p.boardingProgress < 0.60f) p.advance(20L, mapOf(0 to p0))
        val leapFrame = checkNotNull(p.picture?.tiles?.single()?.frame)
        assertEquals(listOf("dash_ball"), leapFrame.runners.map { it.mesh })

        // Phase 3: seated inside jet, afterburners ignite and rocket upward.
        while (p.boardingProgress < 0.85f) p.advance(20L, mapOf(0 to p0))
        val liftoffFrame = checkNotNull(p.picture?.tiles?.single()?.frame)
        assertTrue("Runner should be inside cockpit during liftoff", liftoffFrame.runners.isEmpty())
        assertTrue(SoundFx.Sfx.JET_START in cued)
        assertTrue(SoundFx.Sfx.JET_LAUNCH in cued)

        // Handoff to live 3D canyon flight.
        while (p.isBoarding) p.advance(20L, mapOf(0 to p0))
        p.advance(20L, mapOf(0 to p0))
        val flightTile = checkNotNull(p.picture?.tiles?.single())
        assertNull(flightTile.frame)
        val flight = checkNotNull(flightTile.flight)
        assertEquals(RallySector.MESA, flight.sector)
        assertTrue("Takeoff flash fades after launch", flight.flash > 0f)
    }

    @Test
    fun multiplayerSplitScreenAndLateJoinShareGoalAndSwitchSectorAtCheckpoint() {
        val p = party(custom = settings.copy(jetBoardingSeconds = 0f, runnerZoneMinutes = 1))
        val p0 = pose(cx = 640f)
        val p1 = pose(cx = 1280f)
        assertTrue(p.gather(mapOf(0 to p0, 1 to p1), 16L))
        assertFalse(p.isBoarding)

        repeat(20) { p.advance(20L, mapOf(0 to p0, 1 to p1)) }
        assertEquals(2, p.picture?.tiles?.size)
        val firstAccent = p.runs.getValue(0).accent
        val secondAccent = p.runs.getValue(1).accent
        assertTrue("Players fly distinct character colours", firstAccent != secondAccent)

        // Step sideways steers the plane even without leaning.
        p.advance(200L, mapOf(0 to pose(cx = 790f), 1 to p1))
        assertTrue("Side step should steer right", p.runs.getValue(0).race.position > 0.1f)

        // Advance past midpoint checkpoint (10 s for runnerZoneMinutes = 1 -> 20 s act).
        var elapsed = 0L
        while (!p.checkpointPassed && elapsed < 15_000L) {
            p.advance(100L, mapOf(0 to p0, 1 to p1))
            elapsed += 100L
        }
        assertTrue("Midpoint checkpoint should trigger", p.checkpointPassed)
        assertNotNull(p.doneAtCheckpoint)
        assertEquals(RallySector.JUNGLE, p.picture?.tiles?.first()?.flight?.sector)

        // Late-joining 3rd player slides in mid-flight and grows team goal.
        val goalBefore = p.missionGoal
        val p2 = pose(cx = 960f)
        assertTrue(p.gather(mapOf(0 to p0, 1 to p1, 2 to p2), 16L))
        p.advance(50L, mapOf(0 to p0, 1 to p1, 2 to p2))
        assertEquals(3, p.runs.size)
        assertTrue(p.missionGoal >= goalBefore)
    }

    @Test
    fun checkpointStartSkipsBoardingAndEntersSecondSectorDirectly() {
        val p = party(stage = TrailStage(TrailZone.JETSTREAM, 2), checkpoint = true)
        assertFalse(p.isBoarding)
        assertTrue(p.checkpointPassed)
        val p0 = pose()
        assertTrue(p.gather(mapOf(0 to p0), 16L))
        p.advance(16L, mapOf(0 to p0))
        val flight = checkNotNull(p.picture?.tiles?.single()?.flight)
        assertEquals(RallySector.MESA, flight.sector)
    }

    @Test
    fun flightChapterUnlocksImmediatelyWithoutUnlockingMiddleGroundActs() {
        val progress = GameProgressRepository()
        assertTrue("9-1 is unlocked from the start", progress.isTrailUnlocked(TrailStage.FIRST_FLIGHT))
        assertFalse("9-2 stays locked until 9-1 is beaten", progress.isTrailUnlocked(TrailStage(TrailZone.JETSTREAM, 2)))
        assertFalse("2-1 stays locked until 1-3 is beaten", progress.isTrailUnlocked(TrailStage(TrailZone.SKY_SANCTUARY, 1)))

        progress.saveTrailStart(TrailStart(TrailStage.FIRST_FLIGHT))
        assertEquals(TrailStage.FIRST_FLIGHT, progress.trailStart.stage)

        progress.finishTrailStage(TrailStage.FIRST_FLIGHT, 3)
        assertTrue("9-2 unlocks after beating 9-1", progress.isTrailUnlocked(TrailStage(TrailZone.JETSTREAM, 2)))
        assertEquals("Ground progress stays at 1-1", TrailStage.FIRST, progress.trailReached)
    }
}
