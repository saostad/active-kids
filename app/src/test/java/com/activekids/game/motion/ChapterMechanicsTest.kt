package com.activekids.game.motion

import com.activekids.game.Chapter
import com.activekids.game.GameKind
import com.activekids.game.instrumentals
import com.activekids.settings.AppSettings
import com.activekids.settings.PianoSong
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack
import kotlin.random.Random
import org.junit.Assert.*
import org.junit.Test

class ChapterMechanicsTest {
    private fun pose(shift: Float, raised: Boolean = false): MotionPose {
        val y = if (raised) 300f else 570f
        return MotionPose(Arm(Point(900f + shift, 450f), Point(800f + shift, y)),
            Arm(Point(1020f + shift, 450f), Point(1120f + shift, y)), Point(960f, 650f), 200f)
    }

    @Test fun flagsLeaveTheFencesClearAndOneHandCannotCollectTwice() {
        for (cue in listOf(1000L, 2600L, 4000L)) {
            val flags = BridleFlags(HorseJumpCourse.FENCES, cue)
            assertTrue(flags.crossings.isNotEmpty())
            for (time in flags.crossings) {
                assertTrue(HorseJumpCourse.FENCES.all {
                    kotlin.math.abs(time - (it.takeoffMs / HorseJumpCourse.PLAYBACK_SPEED).toLong()) > cue
                })
                assertFalse(flags.collect(time, null))
                assertFalse(flags.collect(time, pose(0f)))
                assertTrue(flags.collect(time, pose(0f, true)))
                assertFalse(flags.collect(time, pose(0f, true)))
            }
        }
    }

    @Test fun reflectedCoasterBendsKeepFilmTimeAndNeedTheSecondGesture() {
        for (n in 1..33) {
            val normal = CoasterCourse.cue(n)
            val reversed = CoasterCourse.cue(n, true)
            assertEquals(normal.targetMs, reversed.targetMs)
            if (normal.action == CoasterAction.LEAN_LEFT) assertEquals(CoasterAction.LEAN_RIGHT, reversed.action)
            if (normal.action == CoasterAction.LEAN_RIGHT) assertEquals(CoasterAction.LEAN_LEFT, reversed.action)
        }
        val ride = CoasterRushLogic(switchback = true)
        ride.advance(3600L, mapOf(0 to pose(0f, true)))
        assertEquals(0, ride.advance(4800L, mapOf(0 to pose(55f))).single())
        assertTrue(ride.advance(16L, mapOf(0 to pose(55f, true))).single() > 0)
    }

    @Test fun fruitCutMatchesEitherDirectionButNotThePerpendicularOrAnIdleHand() {
        val f = FruitEntity(1, FruitKind.APPLE, 300f, 400f, 0f, 0f, verticalCut = true)
        assertTrue(f.followsGrain(1f, -30f))
        assertTrue(f.followsGrain(1f, 30f))
        assertFalse(f.followsGrain(0f, 0f))
        assertFalse(f.followsGrain(30f, 2f))
        assertTrue(f.copy(verticalCut = false).followsGrain(30f, 2f))
        assertFalse(f.copy(verticalCut = null).followsGrain(1f, -30f))
    }

    @Test fun skippingCrossTouchesTheGrassThenReboundsToTheGlove() {
        val shot = SoccerShot(0, 370f, 710f, 1440f, 840f, 120f, 0f, 2250f, false, skips = true)
        val bounce = shot.copy(progress = shot.bounceAt)
        assertEquals(bounce.shadowPoint().y, bounce.currentPoint().y + bounce.radiusAt(bounce.progress), .01f)
        for (p in listOf(.2f, .5f, .9f)) {
            val frame = shot.copy(progress = p)
            assertTrue(frame.currentPoint().y + frame.radiusAt(p) < frame.shadowPoint().y)
        }
        assertEquals(shot.targetY, shot.pointAtProgress(1f).y, .01f)
    }

    @Test fun everyRequestedGameHasOneNewChapterAndTheRightScore() {
        val excluded = setOf(GameKind.TRAIL_DASH, GameKind.RETRO_SONIC, GameKind.TAEKWONDO_DOJO)
        assertEquals(GameKind.entries.toSet() - excluded, Chapter.entries.map { it.game }.toSet())
        val illustrated = Chapter.entries - setOf(Chapter.FLAGS, Chapter.SWITCHBACK, Chapter.HALL)
        assertEquals(illustrated.size, illustrated.map { checkNotNull(it.scene) }.distinct().size)
        for (kind in GameKind.entries - excluded) {
            val route = Chapter.afterFirst(kind)
            if (kind == GameKind.ZOMBIE_STREET) assertEquals(listOf(Chapter.HALL, Chapter.ROOF, Chapter.MARKET), route)
            else if (kind == GameKind.PEARL_QUEST) assertEquals(listOf(Chapter.CORAL, Chapter.AIRSHIP, Chapter.OBSERVATORY), route)
            else assertEquals(1, route.size)
            for (chapter in route) {
                if (chapter == Chapter.ENCORE) assertNotNull(PianoSong.STARLIGHT.audioAssetPath)
                else assertTrue(checkNotNull(chapter.instrumentals).isNotEmpty())
            }
        }
    }

    @Test fun collectingIceKeepsTheMiddleStoneSafeForOneEruption() {
        val field = FloorIsLavaLogic(bridge = true)
        field.advance(16, mapOf(0 to pose(0f)))
        assertEquals(2, field.cooledStone)
        field.advance(field.phaseRemainingMs, emptyMap())
        assertEquals(LavaPhase.WARNING, field.phase)
        assertFalse(2 in field.dangerIndices)
        repeat(2) { field.advance(field.phaseRemainingMs, emptyMap()) }
        assertNull(field.cooledStone)
    }

    @Test fun onlyHighLobsCatchTheWind() {
        assertEquals(0f, BalloonVolleyLogic().windAt(300f), 0f)
        val game = BalloonVolleyLogic(tradeWinds = true)
        assertEquals(0f, game.windAt(BalloonVolleyLogic.NET_TOP_Y), 0f)
        assertTrue(game.windAt(200f) > game.windAt(450f))
    }

    @Test fun safariPartnersStayTogetherAndRollOverBetweenAlbums() {
        val game = AnimalSafariLogic(random = Random(8), pairs = true)
        repeat(SafariAnimal.entries.size) {
            val first = game.currentAnimal
            val partner = checkNotNull(game.partner)
            assertNotEquals(first, partner)
            assertFalse(game.answering)
            game.advance(9500L, emptyMap())
            assertEquals(partner, game.currentAnimal)
            assertEquals(first, game.partner)
            assertTrue(game.answering)
            game.advance(9500L, emptyMap())
        }
    }

    @Test fun spotlightAnnouncesNewShapesAndRegularDanceStillOpensFree() {
        val logic = FreezeDanceLogic(4000, 2000, .4f, 200, spotlight = true)
        assertEquals(DanceFinish.WINGS, logic.finish)
        assertEquals(DanceFinish.FREE, FreezeDanceLogic(4000, 2000, .4f, 200).finish)
    }

    @Test fun twoTracksOfIceGiveDifferentHeightsOnlyToGold() {
        val logic = PenguinParadeLogic(3000, .3f, 3f, Random(12), enableSpecialRows = true, channel = true)
        val rows = mutableSetOf<IceRow>()
        repeat(40) {
            logic.advance(500, 0f)
            rows.addAll(logic.rows)
        }
        assertTrue(rows.any { it.snowJump })
        assertTrue(rows.all { it.snowJump == (it.kind == IceRowKind.GOLDEN_FISH) })
    }

    @Test fun orbitSplitsAtOnePointAndMissingTheCrystalDoesNotCostAHeart() {
        val field = MeteorShieldLogic(1000, 3000, 80f, Random(11), orbit = true)
        val zone = mapOf(0 to 200f..1700f)
        field.advance(16, zone, emptyMap())
        val (meteor, crystal) = field.meteors
        assertEquals(MeteorKind.CRYSTAL, crystal.kind)
        assertEquals(meteor.startX, crystal.startX, 0f)
        assertNotEquals(meteor.x, crystal.x)
        field.advance(2600, zone, emptyMap())
        assertEquals(1, field.baseHits)
    }

    @Test fun flockRespectsShotCapacityAndFliesInBothDirections() {
        val flight = DuckFlight(3200, 250, assisted = false, capacity = 2, maxBirds = 3, islands = true)
        assertEquals(2, flight.birdCount)
        assertEquals(flight.facing(0), -flight.facing(1))
        val solo = DuckFlight(3200, 250, assisted = false, capacity = 1, maxBirds = 3, islands = true)
        assertEquals(1, solo.birdCount)
    }

    @Test fun clearingTheRoofHeavyStopsAllOtherApproachesForOneStun() {
        val roof = ZombieStreetLogic(9000, 1700, 300, 3000, 30000, 1f, Random(17), rooftop = true, staggerMs = 600)
        roof.advance(3450)
        val heavy = roof.walkers.first()
        val others = roof.walkers.drop(1)
        assertEquals(StreetRole.HEAVY, heavy.role)
        assertEquals(2, others.size)
        val previous = others.map { it.arrives }
        repeat(2) {
            roof.fire(StreetAim.from(StreetAim.CENTER, heavy.side.toFloat(), .38f))
            roof.advance(300)
        }
        assertFalse(heavy in roof.walkers)
        assertEquals(previous.map { it + 600 }, others.map { it.arrives })
        assertTrue(roof.shockProgress < 1f)
    }

    @Test fun mirrorNotesPreserveTimingAndDuetOwnership() {
        val song = PianoTrack.fromBuiltIn(PianoSong.STARLIGHT)
        for (players in 1..2) {
            val original = MagicPianoLogic(song, PianoSpeedLevel.NORMAL, players, 60000L)
            val mirrored = MagicPianoLogic(song, PianoSpeedLevel.NORMAL, players, 60000L, mirrorKeys = true)
            assertTrue(mirrored.chart.isNotEmpty())
            assertEquals(original.chart.map { it.copy(lane = it.lane xor if (players == 1) 3 else 1) }, mirrored.chart)
        }
    }

    @Test fun companionLocksStayInSeparateLanesAndAvoidThorns() {
        val flight = DawnFlight(AppSettings().mechanics.dawn, 60000L, 1, twins = true)
        repeat(600) {
            flight.advance(100L, emptyMap())
            for (group in flight.targets.groupBy { it.id }.values) {
                assertEquals(2, group.count { !it.thorn })
                assertEquals(group.size, group.map { it.lane }.distinct().size)
            }
        }
    }
}
