package com.activekids.game.motion

import com.activekids.game.effectiveFor
import com.activekids.game.roundGoal
import com.activekids.game.GameKind
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class DuckPondTest {
    @Test fun eitherArmCanAimInEveryZoneAtDifferentBodySizes() {
        for (size in listOf(80f, 210f)) {
            val shoulder = Point(500f, 300f)
            val down = Arm(shoulder, Point(500f, 300f + size))
            val hip = Point(500f, 300f + size)
            for (zone in 0..8) {
                val raised = Arm(shoulder, Point(500f + (zone % 3 - 1) * size, 300f + (zone / 3 - 1) * size * 0.65f))
                for ((left, right) in listOf(down to raised, raised to down)) {
                    val controls = DuckControls(0.38f, 0.28f, 0.2f, 0.22f)
                    assertNull(controls.update(MotionPose(left, right, hip, size)))
                    assertEquals(zone, controls.aim)
                }
            }
        }
    }

    @Test fun leftHandTakesOverInAllRowsWhileRightHandRestsAboveWaist() {
        for (size in listOf(90f, 210f)) {
            val controls = DuckControls(.38f, .28f, .2f, .22f)
            val hip = Point(500f, 500f)
            val left = Point(500f - size / 3, 500f - size)
            val right = Point(500f + size / 3, left.y)
            val idleY = hip.y - size * .1f
            fun frame(l: Point, r: Point) = controls.update(MotionPose(Arm(left, l), Arm(right, r), hip, size))
            frame(Point(left.x, idleY), Point(right.x + size, right.y))
            assertEquals(5, controls.aim)
            for (row in 0..2) {
                frame(Point(left.x - size, left.y + (row - 1) * size * .65f), Point(right.x, idleY))
                assertEquals(row * 3, controls.aim)
            }
        }
    }

    @Test fun eitherFootOrHipDirectionFiresOnceAfterCentering() {
        val controls = DuckControls(0.38f, 0.28f, 0.2f, 0.22f)
        fun frame(leftLift: Int = 0, rightLift: Int = 0, bump: Int = 0, armUp: Boolean = false): DuckShotMove? {
            val hip = Point(500f + bump, 500f)
            val shoulder = Point(hip.x, 300f)
            val aim = Arm(shoulder, Point(hip.x + 100f, 390f))
            val other = Arm(shoulder, if (armUp) Point(hip.x, 180f) else hip)
            fun leg(x: Float, lift: Int) = Leg(hip, null, Point(x, 700f - lift))
            return controls.update(MotionPose(aim, other, hip, 200f, leg(445f, leftLift), leg(555f, rightLift)))
        }
        assertNull(frame(leftLift = 60))
        assertNull(frame())
        repeat(3) { assertNull(frame(armUp = true)); assertNull(frame()) }
        assertEquals(DuckShotMove.KICK, frame(leftLift = 60))
        assertNull(frame(leftLift = 60))
        assertNull(frame())
        assertEquals(DuckShotMove.KICK, frame(rightLift = 60))
        for (side in listOf(-60, 60)) {
            assertNull(frame())
            assertEquals(DuckShotMove.HIP_BUMP, frame(bump = side))
            assertEquals(8, controls.aim)
            assertNull(frame(bump = side))
        }
        assertNull(frame())
        assertNull(controls.update(null))
        assertNull(frame(bump = 60))
    }

    @Test fun bubbleLeavesTheMuzzleAndOnlyScoresOnContact() {
        val flight = DuckFlight(5000, 500, Random(19))
        flight.advance(2500)
        val cell = flight.lane
        val muzzleY = flight.muzzleY(cell)
        assertTrue(flight.shoot(cell))
        val bubble = flight.bubbles.single()
        assertEquals(muzzleY, bubble.y, 0.01f)
        assertFalse(flight.tagged)
        flight.advance(50)
        assertTrue(bubble.y < muzzleY)
        assertFalse(flight.tagged)
        var hits = 0
        flight.advance(450) { shot, hit ->
            assertTrue(hit)
            assertTrue(kotlin.math.abs(shot.x - flight.x) <= 67f + shot.radius + 4f)
            assertTrue(kotlin.math.abs(shot.y - flight.y) <= 37f + shot.radius + 4f)
            hits++
        }
        assertEquals(1, hits)
        assertTrue(flight.bubbles.isEmpty())
    }

    @Test fun movingTargetsAreReachableInAllNineCells() {
        val flight = DuckFlight(4500, 450, Random(19))
        val hits = mutableSetOf<Int>()
        repeat(150) {
            flight.advance(2250)
            val cell = flight.lane
            assertTrue(flight.shoot(cell))
            flight.advance(450) { _, hit -> if (hit) hits += cell }
            flight.advance(450)
        }
        assertEquals((0..8).toSet(), hits)
    }

    @Test fun missesFlyPastTheSightAndLeaveTheScreen() {
        val flight = DuckFlight(6000, 400, Random(7))
        flight.advance(3000)
        val cell = if (flight.x < 960f) 8 else 6
        assertTrue(flight.shoot(cell))
        flight.advance(415)
        val bubble = flight.bubbles.single()
        assertTrue(bubble.y < flight.sightY(cell))
        var misses = 0
        flight.advance(5000) { _, hit -> assertFalse(hit); misses++ }
        assertEquals(1, misses)
    }

    @Test fun missConsumesOneBubbleAndPlayerCanRetryTheSameCell() {
        val flight = DuckFlight(4000, 100, Random(4), assisted = false, capacity = 2)
        val wrongRow = if (flight.direction > 0) 8 else 6
        flight.advance(100)
        assertTrue(flight.shoot(wrongRow))
        assertEquals(1, flight.shots)
        assertEquals(1, flight.ammo)
        flight.advance(200)
        assertEquals(1, flight.ammo)
        assertTrue(flight.shoot(wrongRow))
        assertEquals(0, flight.ammo)
        assertFalse(flight.shoot(flight.lane))
        assertEquals(2, flight.shots)
        flight.advance(3700)
        assertEquals(2, flight.ammo)
        assertEquals(0, flight.impacts)
    }

    @Test fun lastBubbleCanStillHitTheDisplayedTarget() {
        val flight = DuckFlight(4000, 100, Random(7), assisted = false, capacity = 1)
        flight.advance(2000)
        val cell = flight.lane
        assertTrue(flight.onTarget(cell))
        assertTrue(flight.shoot(cell))
        assertEquals(0, flight.ammo)
        assertFalse(flight.onTarget(cell))
        assertFalse(flight.tagged)
        flight.advance(100)
        assertTrue(flight.tagged)
    }

    @Test fun mixedFlockTakesOffAndBothBirdsCanBeTagged() {
        val flight = DuckFlight(5000, 300, Random(42), roundMs = 14000L)
        flight.advance(5000)
        assertEquals(2, flight.birdCount)
        assertNotEquals(flight.birdFrame(0) / 3, flight.birdFrame(1) / 3)
        assertTrue(flight.birdY(0, 4900) < flight.birdY(0, 2500))
        val ground = flight.birdY(0)
        flight.advance(2000)
        assertTrue(flight.birdY(0) < ground - 250f)
        assertNotEquals(flight.birdX(0).toInt() / 640, flight.birdX(1).toInt() / 640)
        repeat(2) { index ->
            assertTrue(flight.shoot(flight.lane))
            flight.advance(300)
            assertTrue(flight.birdCaught(index))
        }
        assertTrue(flight.tagged)
        flight.advance(300)
        assertEquals(2, flight.birdCount)
    }

    @Test fun birdPassesAccelerateAndGrowToTheConfiguredCap() {
        for (cap in 1..3) {
            val flight = DuckFlight(4000, 250, Random(13), maxBirds = cap, roundMs = 24_000L, finalSpeed = 1.6f)
            var previousTime = flight.duration
            var previousSize = 1
            val sizes = mutableSetOf(1)
            repeat(12) {
                flight.advance(flight.duration)
                val size = maxOf(1, flight.birdCount)
                assertTrue(size in previousSize..cap)
                assertTrue(flight.duration <= previousTime)
                previousTime = flight.duration
                previousSize = size
                sizes += size
            }
            assertEquals((1..cap).toSet(), sizes)
            assertEquals(2500L, flight.duration)
        }
    }

    @Test fun lastInstantShowsNoLockAndOldBubblesCannotTagANewPass() {
        val flight = DuckFlight(4000, 450, Random(3), finalSpeed = 1f)
        flight.advance(3980)
        assertFalse(flight.onTarget(flight.lane))
        assertTrue(flight.shoot(flight.lane))
        var misses = 0
        flight.advance(20) { _, hit -> if (!hit) misses++ }
        assertEquals(2, flight.pass)
        assertTrue(flight.bubbles.isEmpty())
        assertEquals(1, misses)
    }

    @Test fun hardFlocksNeverNeedMoreBubblesThanThePassProvides() {
        for (capacity in 1..2) {
            val flight = DuckFlight(3000, 300, Random(17), assisted = false, capacity = capacity,
                maxBirds = 3, roundMs = 12000)
            repeat(9) {
                assertTrue("pass ${flight.pass}: ${flight.birdCount} birds, ${flight.ammo} bubbles",
                    flight.birdCount <= flight.ammo)
                flight.advance(flight.duration)
            }
        }
    }

    @Test fun aLockedShotCanReachEveryKindOfIncomingTargetWhileItMoves() {
        val failed = mutableListOf<String>()
        for (pass in listOf(2, 4, 6)) for (age in listOf(500L, 1800L, 2800L)) {
            val flight = DuckFlight(4000, 950, Random(18), assisted = false, capacity = 2,
                incomingInterval = 2, trafficInterval = 8, finalSpeed = 1f)
            flight.advance(4000L * (pass - 1) + age)
            assertTrue(flight.incoming)
            assertTrue(flight.onTarget(flight.lane))
            assertTrue(flight.shoot(flight.lane))
            flight.advance(950)
            if (!flight.tagged) failed += "${flight.hazard} at $age"
        }
        assertTrue(failed.toString(), failed.isEmpty())
    }

    @Test fun flightPathWarnsBeforeBubbleAndAircraftMeetAndWarmupCannotUseProtection() {
        fun flight() = DuckFlight(4000, 450, Random(3), assisted = false,
            capacity = 3, trafficInterval = 2, incomingInterval = 5, finalSpeed = 1f)
        val warned = flight()
        warned.advance(5678)
        assertTrue(warned.trafficVisible)
        assertTrue(warned.crossingRisk(1))
        assertFalse(warned.crossingRisk(2))
        warned.atRisk = false
        assertTrue(warned.shoot(1))
        var alerts = 0
        warned.advance(450, onTrafficHit = { alerts++ })
        assertEquals(1, alerts)
        assertEquals(0, warned.impacts)
        warned.atRisk = true
        warned.bubbles += PondBubble(warned.trafficX, warned.trafficY, 0f, -1f, DuckShotMove.KICK)
        warned.advance(1)
        assertEquals(1, warned.impacts)
    }

    @Test fun cleanTagsEarnTheSelectedBonusAndAMissRestartsTheSequence() {
        val points = PondChain(3)
        assertEquals(listOf(1, 1, 2, 1, 1, 2), List(6) { points.hit() })
        points.hit()
        points.reset()
        assertEquals(0, points.count)
        assertEquals(listOf(1, 1, 2), List(3) { points.hit() })
        val off = PondChain(0)
        assertEquals(12, List(12) { off.hit() }.sum())
    }

    @Test fun deliberateAimingAndLateShotsBeatTheGoalWhileNeverFiringDoesNot() {
        val game = GameKind.DUCK_POND
        for (difficulty in GameDifficulty.entries) {
            val settings = AppSettings(roundSeconds = 30).withAllDifficulties(difficulty)
            val tuned = settings.effectiveFor(game)
            val target = game.roundGoal(settings).target
            for (seed in 0..9) {
                val flight = DuckFlight((tuned.duckFlightSeconds * 1000).toLong(), (tuned.duckHoldSeconds * 1000).toLong(),
                    Random(seed), assisted = difficulty == GameDifficulty.EASY,
                    capacity = tuned.duckShotsPerPass - if (difficulty == GameDifficulty.HARD) 1 else 0,
                    roundMs = 30000)
                var hits = 0
                repeat(600) { frame ->
                    if (frame % 30 == 15 && frame % 120 != 15 && flight.onTarget(flight.lane) && !flight.crossingRisk(flight.lane))
                        flight.shoot(flight.lane)
                    flight.advance(50) { _, hit -> if (hit) hits++ }
                }
                assertTrue("$difficulty seed=$seed hits=$hits target=$target", hits >= target)
                val idle = DuckFlight(4500, 450, Random(seed))
                idle.advance(30000) { _, _ -> fail("No shots were fired") }
                assertEquals(0, idle.shots)
            }
        }
    }

    @Test fun protectedAircraftOnlyCostAHeartOnContactAndShareDamageProtection() {
        for (easy in listOf(true, false)) {
            val flight = DuckFlight(4000, 200, Random(9), assisted = easy, capacity = 3, trafficInterval = 2)
            for (aircraft in 0..1) {
                if (aircraft == 0) flight.advance(4450) else flight.advance(7984)
                assertTrue(flight.trafficVisible)
                assertEquals(aircraft == 0, flight.plane)
                assertEquals(aircraft, flight.impacts)
                repeat(2) {
                    flight.bubbles += PondBubble(flight.trafficX, flight.trafficY + 100, 0f, -10f, DuckShotMove.KICK)
                }
                var warnings = 0
                flight.advance(16, onTrafficHit = { warnings++ }) { _, _ -> fail("Aircraft contact must not score") }
                assertEquals(2, warnings)
                assertEquals(aircraft + 1, flight.impacts)
            }
        }
    }

    @Test fun everyIncomingSpeciesApproachesFromEveryColumnAndCanBeDeflected() {
        val flight = DuckFlight(4000, 200, Random(7), assisted = false, capacity = 3, incomingInterval = 2, finalSpeed = 1f)
        val lanes = mutableSetOf<Pair<PondHazard, Int>>()
        repeat(9) {
            while (!flight.incoming) flight.advance(flight.duration - flight.age)
            val column = flight.lane % 3
            lanes += flight.hazard to column
            flight.advance(2100)
            assertEquals(column, flight.lane % 3)
            assertTrue(flight.shoot(flight.lane))
            flight.advance(200)
            assertTrue(flight.tagged)
            flight.advance(200)
        }
        assertEquals(9, lanes.size)
        assertEquals(0, flight.impacts)
    }

    @Test fun hazardsReachTheForegroundBeforeDamageAndKeepTheirImpactPoseAcrossPassChanges() {
        val flight = DuckFlight(4000, 200, Random(9), assisted = false, incomingInterval = 2, finalSpeed = 1f)
        val contacts = mutableListOf<PondScreenContact>()
        for ((index, hazard) in PondHazard.entries.withIndex()) {
            flight.advance(flight.duration - flight.age)
            assertEquals(hazard, flight.hazard)
            flight.advance(3999, onScreenContact = { fail("Early screen contact") })
            assertEquals(index, flight.impacts)
            assertTrue(flight.y + flight.floatRadius > 1078f)
            flight.advance(65, onScreenContact = { contacts.add(it) })
            val contact = contacts.last()
            assertEquals(index + 1, contacts.size)
            assertEquals(index + 1, flight.impacts)
            assertEquals(hazard, contact.hazard)
            assertEquals(1080f, contact.y + contact.radius, 0.01f)
            assertEquals(4000L, contact.age)
        }
    }

    @Test fun shorterApproachScaleAndHalfTurnUseTheSelectedSettings() {
        val flight = DuckFlight(4000, 200, Random(9), assisted = false, incomingInterval = 2,
            impactScale = 2f, rollTurns = 0.5f, finalSpeed = 1f)
        flight.advance(4000)
        val initialRadius = flight.floatRadius
        flight.advance(3999)
        assertEquals(initialRadius * 2f, flight.floatRadius, 0.1f)
        assertEquals(180f, kotlin.math.abs(flight.floatRoll), 0.1f)
        assertEquals(0, flight.impacts)
        flight.advance(1)
        assertEquals(1, flight.impacts)
    }

    @Test fun ducksFlyOffscreenAndOnlyAnIncomingFloatCostsAHeart() {
        val flight = DuckFlight(4000, 200, Random(9), assisted = false, capacity = 3, incomingInterval = 2, finalSpeed = 1f)
        val start = flight.x
        flight.advance(2000)
        val middle = flight.x
        flight.advance(1999)
        assertTrue(flight.x < 0f || flight.x > 1920f)
        assertEquals(kotlin.math.abs(middle - start), kotlin.math.abs(flight.x - middle), 2f)
        flight.advance(1)
        assertTrue(flight.incoming)
        assertEquals(0, flight.impacts)
        val distantRadius = flight.floatRadius
        val horizon = flight.y
        flight.advance(3000)
        assertEquals(distantRadius * 2f, flight.floatRadius, 0.01f)
        assertEquals(270f, kotlin.math.abs(flight.floatRoll), 0.01f)
        assertTrue(flight.y > horizon)
        flight.advance(999)
        assertEquals(distantRadius * 3f, flight.floatRadius, 0.1f)
        assertTrue(flight.floatRadius <= distantRadius * 3f)
        assertEquals(0, flight.impacts)
        flight.advance(1)
        assertEquals(1, flight.impacts)
        flight.advance(4000)
        assertTrue(flight.incoming)
        assertTrue(flight.shoot(flight.lane))
        flight.advance(200)
        assertTrue(flight.tagged)
        assertEquals(1, flight.impacts)
    }
}
