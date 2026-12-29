package com.activekids.game.motion

import com.activekids.settings.AppSettings
import org.junit.Assert.*
import org.junit.Test

class WorldTourTest {
    private val rules = AppSettings(runnerRaceSize = 3, runnerZoneMinutes = 3)
    private val duration = TrailStage.actSeconds(rules) * 1000L
    private val assets = TrailDashAssets.load(null)
    private fun round(act: Int) = TrailRound(rules, TrailStage(TrailZone.WORLD_TOUR, act), duration, 0L, 17, assets) {}

    @Test
    fun allThreeItinerariesVisitEveryWorldAndKeepTheSkyClearOfGroundBranches() {
        val routes = mutableSetOf<List<TrailZone>>()
        for (act in 1..TrailStage.ACTS) {
            val round = round(act)
            val plan = round.plan(false)
            val tour = checkNotNull(plan.tour)
            assertTrue(routes.add(tour.route))
            assertEquals(TrailZone.entries.filterNot { it == TrailZone.WORLD_TOUR }.toSet(), tour.route.toSet())
            assertEquals(round.course.length / 4, tour.landing - tour.takeoff, .001f)
            assertEquals(act == 3, tour.inAir(round.course.finish))
            assertEquals(tour.takeoff, checkNotNull(TrailMapRoute.ground(round).tour).takeoff, 0f)
            val sky = (tour.takeoff + tour.landing) / 2f
            assertTrue(plan.between(tour.takeoff, tour.landing).isEmpty())
            assertEquals(TrailZone.JETSTREAM, tour.zoneAt(sky))
            val ribbons = FloatArray(TrailPlan.RIBBON_FLOATS)
            plan.ribbons(sky, ribbons, 0)
            assertTrue(ribbons[5] > 0f)
            assertEquals(ribbons[6], ribbons[7], 0f)
            assertEquals(plan.height(TrailRoad.MAIN, sky), ribbons[5], 0f)
        }
    }

    @Test
    fun theLastFlagIsAttachedToTheSameRaisedPathAsTheJet() {
        val round = round(3)
        val plan = round.plan(false)
        val finish = round.course.finish
        val distance = finish - 18f
        assertTrue(plan.height(TrailRoad.MAIN, finish) > 0f)
        val world = TrailWorld(TrailCourse(kotlin.random.Random(1), plan), 1)
        world.start(TrailZone.JETSTREAM, TrailLook.Light.DAY, distance)
        val frame = world.frame(distance, duration, 1f, emptyList(), emptyList(),
            TrailSparks(kotlin.random.Random(1)), 0f to 0f, finishAt = finish)
        val index = frame.meshes.indexOf("goal")
        assertTrue(index >= 0)
        val offset = frame.counts.take(index).sum() * TrailWorld.THING_FLOATS
        assertEquals(Scene.on(TrailRoad.MAIN), frame.things[offset + 5], 0f)
    }

    @Test
    fun enteringTheSkyRefillsOnceAndLandingKeepsTheSameRacerAndFinishLine() {
        val round = round(1)
        val run = TrailRun(0, TrailCharacter.NOVA, round)
        val control = TrailComputer(0, rules, 7, duration)
        val pose = control.pose()
        run.trail.calibrate(0, pose)
        run.trail.rivals = true
        run.begin()
        val rider = run.runner
        val visited = linkedSetOf<TrailZone>()
        var atTakeoff = false
        var landed = false
        repeat(1400) {
            val before = run.distance
            val wasFlying = run.piloting
            if (!wasFlying && !atTakeoff && before > round.course.finish * .48f && rider.reserve > 0) rider.spendThrow()
            run.advance(50, pose)
            run.settle(50)
            assertTrue(run.distance >= before)
            visited += run.trail.currentZone
            if (wasFlying != run.piloting) {
                run.picture(50L, listOf(run), emptyList())
                val frame = checkNotNull(run.frame)
                assertSame(rider, run.runner)
                assertEquals(run.piloting, frame.runners.any { it.mesh == "jet_nova" })
                if (run.piloting) {
                    assertTrue(run.trail.checkpointPassed)
                    assertTrue(rider.reserve >= rules.runnerOpeningThrows - 1)
                    rider.spendThrow()
                    val left = rider.reserve
                    run.advance(16, control.pose(boost = true))
                    assertEquals(left, rider.reserve)
                    assertTrue(run.boosting)
                    atTakeoff = true
                } else {
                    assertTrue(atTakeoff)
                    landed = true
                }
            }
            if (run.distance >= round.course.finish) {
                assertTrue(landed)
                assertEquals(checkNotNull(round.plan(false).tour).route, visited.toList())
                return
            }
        }
        fail("The mixed route never reached the finish")
    }
}
