package com.activekids.game.motion

import com.activekids.audio.SoundFx
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.effectiveFor
import com.activekids.settings.AppSettings
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

/** Rounds of Trail Dash with several players, each on a road and a part of the screen of their own. */
class TrailPartyTest {
    private val settings = AppSettings(runnerRaceSize = 1).effectiveFor(GameKind.TRAIL_DASH)
    private val torso = 220f

    /** Players stand side by side; [lane] is -1, 0 or 1. */
    private fun pose(slot: Int, lane: Float, up: Float = 0f, foot: Float = 0f): MotionPose {
        val x = 400f + 400f * slot + lane * torso * 0.8f
        val y = 700f - up * torso
        return MotionPose(
            left = Arm(Point(x - 60f, y - torso), Point(x - 80f, y - 40f)), right = Arm(Point(x + 60f, y - torso), Point(x + 80f, y - 40f)),
            hipCenter = Point(x, y), torsoHeight = torso,
            leftLeg = Leg(Point(x - 40f, y), Point(x - 45f, y + torso * 0.75f), Point(x - 50f, y + torso * 1.4f)),
            rightLeg = Leg(Point(x + 40f, y), Point(x + 45f, y + torso * (0.75f - foot / 2f)), Point(x + 50f, y + torso * (1.4f - foot))),
        )
    }

    private inner class Match(stage: TrailStage? = TrailStage.FIRST, seed: Int = 5, checkpoint: Boolean = false, goal: Int = 100, tuned: AppSettings = settings) {
        val actMs = TrailStage.actSeconds(settings) * 1000L
        /** Sounds that started since a test last cleared them. */
        val heard = mutableListOf<SoundFx.Sfx>()
        val party = TrailParty(
            TrailRound(tuned, stage, actMs, if (checkpoint) actMs / 2 else 0L, seed, TrailDashAssets.load(null), goal, Random(seed)) { heard += it }, TrailCharacter.DASH,
        )

        fun step(poses: Map<Int, MotionPose>, dtMs: Long = 16L): Boolean = party.gather(poses, dtMs) && party.advance(dtMs, poses)
        fun play(ms: Long, vararg lanes: Pair<Int, Float>) = repeat((ms / 16L).toInt()) { step(lanes.associate { (slot, lane) -> slot to pose(slot, lane) }) }
        fun run(slot: Int) = party.runs.getValue(slot)
        val tiles get() = checkNotNull(party.picture).tiles
    }

    @Test
    fun aSoloRaceShowsTwoOpponentsButOnlyOneHumanView() {
        val match = Match(tuned = settings.copy(maxPlayers = 1, runnerRaceSize = 3))
        match.play(64L, 0 to 0f)
        assertEquals(setOf(0), match.party.runs.keys)
        assertEquals(3, match.tiles.single().frame!!.runners.map { it.character }.distinct().size)
    }

    @Test
    fun everybodyTakesTheirOwnRoadAtTheSameFork() {
        val match = Match()
        match.play(100L, 0 to 0f, 1 to 0f)
        var apart = false
        for (i in 0 until 6_000) {
            match.step(mapOf(0 to pose(0, -1f), 1 to pose(1, 1f)))
            if (match.run(0).trail.road == TrailRoad.LEFT && match.run(1).trail.road == TrailRoad.RIGHT) apart = true
            if (apart) break
        }
        assertTrue("Both followed one leader", apart)
        // Each camera is on its own player's road.
        val (a, b) = match.tiles.map { checkNotNull(it.frame) }
        assertEquals(TrailRoad.LEFT, a.road)
        assertEquals(TrailRoad.RIGHT, b.road)
    }

    @Test
    fun theScreenSplitsWhenAFriendJoinsAndTheyStartSideBySide() {
        val match = Match()
        match.play(9_000L, 0 to 0f)
        assertEquals(1, match.tiles.size)
        val before = match.run(0).distance
        match.play(200L, 0 to 0f, 1 to 0f)
        assertEquals(match.run(0).distance, match.run(1).distance, 3f)
        assertTrue(match.run(1).distance > before)
        // On the way: both are shown, neither at its final place yet.
        assertTrue(match.tiles[0].place[2] in 0.51f..0.99f)
        match.play(TrailScreens.SLIDE_MS, 0 to 0f, 1 to 0f)
        assertArrayEquals(floatArrayOf(0f, 0f, 0.5f, 1f), match.tiles[0].place, 1e-4f)
        assertArrayEquals(floatArrayOf(0.5f, 0f, 0.5f, 1f), match.tiles[1].place, 1e-4f)
        // The friend is seen in the other one's view.
        assertEquals(2, checkNotNull(match.tiles[0].frame).runners.map { it.character }.toSet().size)
    }

    @Test
    fun whoeverStandsOnTheLeftHasTheLeftView() {
        val match = Match()
        val left = pose(0, 0f)
        val right = pose(2, 0f)
        repeat(100) { match.step(mapOf(0 to right)) }
        repeat(100) { match.step(mapOf(0 to right, 1 to left)) }
        assertEquals(0f, match.party.screens.place(1)[0], 1e-4f)
        assertEquals(0.5f, match.party.screens.place(0)[0], 1e-4f)
    }

    @Test
    fun aMissingPlayerStandsStillWhileTheOthersRunAndComesBackToTheSameRun() {
        val match = Match()
        match.play(8_000L, 0 to 0f, 1 to 0f)
        match.play(1_100L, 0 to 0f)
        assertTrue(match.run(1).away)
        val stopped = match.run(1).distance
        val coins = match.run(1).runner.coinsCollected
        val other = match.run(0).distance
        val done = match.party.missionDone
        match.play(3_000L, 0 to 0f)
        assertEquals(stopped, match.run(1).distance, 0f)
        assertTrue(match.run(0).distance > other + 20f)
        assertEquals("Still has a view", 2, match.tiles.size)
        match.play(settings.runnerViewSeconds * 1000L, 0 to 0f)
        assertEquals("The others get the whole screen", 1, match.tiles.size)
        assertTrue("What was collected still counts", match.party.missionDone >= done)

        match.play(1_000L, 0 to 0f, 1 to 0f)
        assertFalse(match.run(1).away)
        assertEquals(2, match.tiles.size)
        assertTrue(match.run(1).distance > stopped)
        assertTrue(match.run(1).runner.coinsCollected >= coins)
        // The act ends for everybody at the same time.
        assertEquals(match.run(0).trail.elapsedMs, match.run(1).trail.elapsedMs)
    }

    @Test
    fun aRunWithoutHeartsClosesAndTheOthersGoOn() {
        val match = Match()
        match.play(4_000L, 0 to 0f, 1 to 0f, 2 to 0f)
        assertEquals(3, match.tiles.size)
        match.party.eliminate(setOf(1))
        match.play(4_000L, 0 to 0f, 2 to 0f)
        assertEquals(2, match.tiles.size)
        assertTrue(match.party.anyoneSeen)
        assertEquals(0, match.run(1).gained)
    }

    @Test
    fun aClearLeadIsNeededToBeInFront() {
        val match = Match()
        match.play(2_000L, 0 to 0f, 1 to 0f)
        assertNull(match.party.leader)
        match.run(1).runner.heldPowerUp = TrailPowerUp.TURBO_BOOST
        match.run(1).trail.triggerPowerUp(1)
        match.play(2_500L, 0 to 0f, 1 to 0f)
        assertEquals(1, match.party.leader)
        assertEquals(1, match.party.rank(match.run(1)))
        assertEquals(2, match.party.rank(match.run(0)))
    }

    @Test
    fun aHitWeakensTheBossForEverybody() {
        val match = Match(TrailStage(TrailZone.EMERALD_COAST, 3), checkpoint = true, goal = settings.runnerBossHits)
        for (i in 0 until 8_000) {
            match.play(16L, 0 to 0f, 1 to 0f)
            if (match.party.runs.values.all { it.trail.boss != null }) break
        }
        val (a, b) = listOf(0, 1).map { checkNotNull(match.run(it).trail.boss) }
        val before = b.left
        assertNotNull(a)
        match.run(1).trail.hitElsewhere(0)
        assertEquals(before - 1, b.left)
        repeat(b.left) { match.run(1).trail.hitElsewhere(0) }
        assertEquals(0, b.left)
        // One more hit on a fallen boss does nothing.
        match.run(1).trail.hitElsewhere(0)
        assertEquals(0, b.left)
        match.play(3_000L, 0 to 0f, 1 to 0f)
        assertEquals("It has fallen for the whole team", settings.runnerBossHits, match.party.shareDone)
    }

    /** What the leader kicks back at a friend must not look as if it came at the leader. */
    @Test
    fun whatFliesToAFriendBehindIsNeverSeenAsADangerInFront() {
        val match = Match()
        match.play(2_000L, 0 to 0f, 1 to 0f)
        match.run(1).runner.heldPowerUp = TrailPowerUp.TURBO_BOOST
        match.run(1).trail.triggerPowerUp(1)
        match.play(2_500L, 0 to 0f, 1 to 0f)
        val (behind, ahead) = match.run(0) to match.run(1)
        assertTrue(ahead.distance > behind.distance)
        behind.trail.receive(TrailThrow.ROCKET, by = 1, fromCourseMs = ahead.trail.course, fromSide = 0f)
        match.play(32L, 0 to 0f, 1 to 0f)
        assertEquals("Leaves the foot of whoever kicked it", 1, behind.thrown(ahead).size)
        var seen = 0
        while (behind.trail.incoming.isNotEmpty()) {
            match.play(16L, 0 to 0f, 1 to 0f)
            assertTrue(behind.thrown(ahead).all { it.at < ahead.distance + 2f })
            seen += behind.thrown(behind).size
        }
        assertTrue("Whoever it flies to sees it", seen > 20)
    }

    private fun Match.shaken(slot: Int) = run(slot).fx.shakeOffset() != 0f to 0f

    /** Plays until [slot] has met what flies at them, and leaves only the sounds of that moment. */
    private fun Match.takeHit(kind: TrailThrow, slot: Int = 0) {
        play(2_000L, 0 to 0f, 1 to 0f)
        val trail = run(slot).trail
        trail.receive(kind, by = 1 - slot, fromCourseMs = trail.course, fromSide = 0f)
        while (trail.incoming.isNotEmpty()) {
            heard.clear()
            // Standing still they also run into things, and nothing can hit them right after that.
            run(slot).runner.invulnerableMs = 0L
            play(16L, 0 to 0f, 1 to 0f)
        }
    }

    @Test
    fun whateverHitsSomeoneIsHeardAndFeltAtThatMoment() {
        val sounds = mapOf(TrailThrow.BALL to SoundFx.Sfx.BALL_HIT, TrailThrow.ROCKET to SoundFx.Sfx.ROCKET_HIT, TrailThrow.BOMB to SoundFx.Sfx.TRAIL_BOMB)
        for ((kind, sound) in sounds) {
            val match = Match()
            match.takeHit(kind)
            val events = match.run(0).trail.events.map { it.type }
            assertTrue("$kind: $events", TrailEventType.KNOCKED in events)
            assertEquals("$kind", 1, match.heard.count { it == sound })
            assertTrue("$kind", match.shaken(0))
            match.play(700L, 0 to 0f, 1 to 0f)
            assertFalse("$kind still shakes", match.shaken(0))
        }
    }

    @Test
    fun theShakeCanBeTurnedOff() {
        val match = Match(tuned = settings.copy(runnerShakePercent = 0))
        match.takeHit(TrailThrow.BOMB)
        assertTrue(SoundFx.Sfx.TRAIL_BOMB in match.heard)
        assertFalse(match.shaken(0))
    }

    @Test
    fun runningIntoSomethingSoundsLikeACrash() {
        val match = Match()
        for (i in 0 until 4_000) {
            match.heard.clear()
            match.play(16L, 0 to 0f)
            if (match.run(0).trail.events.any { it.type == TrailEventType.HIT }) break
        }
        assertTrue(SoundFx.Sfx.CRASH in match.heard)
        assertTrue(match.shaken(0))
    }

    /** The rocket needs a moment to get to the boss, so the bang must not come with the kick. */
    @Test
    fun aShotAtTheBossGoesOffWhenItGetsThere() {
        val match = Match(TrailStage(TrailZone.EMERALD_COAST, 3), checkpoint = true, goal = settings.runnerBossHits)
        for (i in 0 until 8_000) {
            match.play(16L, 0 to 0f)
            if (match.run(0).trail.boss != null) break
        }
        match.play(1_500L, 0 to 0f)
        match.run(0).runner.heldThrow = TrailThrow.ROCKET
        var kicked = false
        for (i in 0 until 60) {
            match.heard.clear()
            match.step(mapOf(0 to pose(0, 0f, foot = 0.7f)))
            kicked = match.run(0).trail.events.any { it.type == TrailEventType.BOSS_HURT }
            if (kicked) break
        }
        assertTrue(kicked)
        assertTrue(SoundFx.Sfx.KICK in match.heard && SoundFx.Sfx.ROCKET_FLY in match.heard)
        match.play(300L, 0 to 0f)
        assertFalse(SoundFx.Sfx.ROCKET_HIT in match.heard)
        match.play(200L, 0 to 0f)
        assertTrue(SoundFx.Sfx.ROCKET_HIT in match.heard)
    }

    /** One player goes for what the boss drops, the other one doesn't. */
    @Test
    fun theHitOfOnePlayerCountsInEveryView() {
        val match = Match(TrailStage(TrailZone.EMERALD_COAST, 3), checkpoint = true, goal = settings.runnerBossHits)
        match.play(100L, 0 to 0f, 1 to 0f)
        var hits = 0
        for (i in 0 until 6_000) {
            val trail = match.run(0).trail
            val aim = trail.trackItems.filter { it.kind == TrailTrackItemKind.ORB && it.arrivesAtMs > trail.courseMs }.minByOrNull { it.arrivesAtMs }
            match.step(mapOf(0 to pose(0, (aim?.lane?.ordinal ?: 1) - 1f), 1 to pose(1, 0f)))
            hits += match.run(0).trail.events.count { it.type == TrailEventType.BOSS_HURT }
            val bosses = listOf(0, 1).mapNotNull { match.run(it).trail.boss }
            if (bosses.size == 2) assertEquals(bosses[0].left, bosses[1].left)
            if (hits >= 3) break
        }
        assertEquals("The first player never hit it", 3, hits)
        assertTrue(match.party.missionDone >= 3)
    }

    @Test
    fun theBossIsStrongerForTwoAndHasTheSameStrengthForSomebodyWhoComesLate() {
        val match = Match(TrailStage(TrailZone.EMERALD_COAST, 3), checkpoint = true, goal = 6)
        for (i in 0 until 8_000) {
            match.step(mapOf(0 to pose(0, 0f), 1 to pose(1, 0f)))
            if (match.party.runs.values.all { it.trail.boss != null }) break
        }
        match.play(100L, 0 to 0f, 1 to 0f)
        assertEquals(9, checkNotNull(match.run(0).trail.boss).left)
        repeat(3) { for (slot in 0..1) match.run(slot).trail.hitElsewhere(2) }
        for (i in 0 until 2_000) {
            match.step((0..2).associateWith { pose(it, 0f) })
            if (match.run(2).trail.boss != null) break
        }
        match.play(100L, 0 to 0f, 1 to 0f, 2 to 0f)
        assertEquals(12, match.party.missionGoal)
        for (slot in 0..2) assertEquals(9, checkNotNull(match.run(slot).trail.boss).left)
        assertEquals("Only the boss that has fallen fulfils the mission", true, match.party.shareDone < 6)
    }

    @Test
    fun moreFriendsHaveMoreToCollectAndNobodyHasToDoTheShareOfSomeoneWhoLeft() {
        val match = Match(goal = 1_000)
        match.play(1_000L, 0 to 0f)
        assertEquals(1_000, match.party.missionGoal)
        match.play(500L, 0 to 0f, 1 to 0f)
        val both = match.party.missionGoal
        assertTrue("$both", both in 1_480..1_500)
        match.play(3_000L, 0 to 0f, 1 to 0f)
        assertEquals("It stays while the same players run", both.toFloat(), match.party.missionGoal.toFloat(), 1f)
        match.play(2_000L, 0 to 0f)
        assertEquals("A short absence changes nothing", both.toFloat(), match.party.missionGoal.toFloat(), 1f)
        match.play(settings.runnerViewSeconds * 1000L, 0 to 0f)
        assertTrue("${match.party.missionGoal}", match.party.missionGoal in 1_001..1_050)
        assertEquals(match.party.missionDone.toFloat(), match.party.shareDone.toFloat(), 2f)
    }

    /** Messages come at any moment, also in a view that has just begun to open. */
    @Test
    fun aMessageFitsIntoAViewThatIsOpening() {
        val run = TrailRun(0, TrailCharacter.DASH, TrailRound(settings, TrailStage.FIRST, 100_000L, 0L, 5, TrailDashAssets.load(null), 10, Random(5)) {})
        run.trail.calibrate(0, pose(0, 0f))
        run.begin()
        for (share in listOf(TrailParty.SMALLEST, 0.1f, 0.3f)) {
            run.resize(share * GameSpace.WIDTH, GameSpace.HEIGHT / 2f)
            run.takeLead()
            run.resize(GameSpace.WIDTH / 2f, share * GameSpace.HEIGHT)
            run.takeLead()
        }
    }

    /** Four players who jump about, come and go: no round may hang or fail, and nobody is lost from the picture. */
    @Test
    fun wholeActsRunThroughWithFourWildPlayers() {
        val everSeen = HashSet<TrailEventType>()
        for ((round, stage) in listOf(TrailStage.FIRST, TrailStage(TrailZone.GLACIER_PASS, 2), TrailStage(TrailZone.STARLIGHT_CIRCUIT, 3)).withIndex()) {
            val match = Match(stage, seed = 11 + round)
            val random = Random(round)
            val lanes = FloatArray(4)
            val gone = LongArray(4)
            var now = 0L
            var most = 0
            val seen = HashSet<TrailEventType>()
            while (now < match.actMs) {
                val poses = (0..3).filter { now >= it * 6_000L && gone[it] <= now }.associateWith { slot ->
                    if (random.nextFloat() < 0.03f) lanes[slot] = random.nextInt(3) - 1f
                    // The last player stays, or the whole round would wait.
                    if (slot > 0 && random.nextFloat() < 0.001f) gone[slot] = now + random.nextLong(20_000L)
                    pose(slot, lanes[slot], up = if (random.nextFloat() < 0.05f) 0.4f else 0f, foot = if ((now / 400L + slot) % 5L == 0L) 0.7f else 0f)
                }
                match.step(poses, 33L)
                now += 33L
                match.party.runs.values.forEach { run -> run.trail.events.forEach { seen += it.type } }
                most = maxOf(most, match.tiles.size)
                for (tile in match.tiles) {
                    val f = checkNotNull(tile.frame)
                    assertTrue(f.view.all { it.isFinite() } && f.things.all { it.isFinite() })
                }
            }
            assertEquals(4, most)
            for (type in listOf(TrailEventType.THROW_PICKUP, TrailEventType.THROWN)) assertTrue("$stage: no $type", type in seen)
            everSeen += seen
            val far = match.party.runs.values.map { it.distance }
            assertTrue("$far", far.all { it > 100f })
        }
        // In a single act everybody may happen to dodge.
        for (type in listOf(TrailEventType.KNOCKED, TrailEventType.FRIEND_HIT)) assertTrue("No $type", type in everSeen)
    }

    @Test
    fun theViewsAlwaysCoverTheWholeScreen() {
        val screens = TrailScreens()
        for (slots in listOf(listOf(0), listOf(0, 1), listOf(0, 1, 2, 3), listOf(0, 1), listOf(1), listOf(1, 0))) {
            screens.divide(slots)
            repeat(40) {
                val places = screens.shown.map(screens::place)
                for (x in 1..19) for (y in 1..19) {
                    val at = x / 20f to y / 20f
                    assertTrue("$slots: nothing at $at", places.any { at.first in it[0] - 1e-4f..it[0] + it[2] + 1e-4f && at.second in it[1] - 1e-4f..it[1] + it[3] + 1e-4f })
                }
                screens.advance(16L)
            }
            assertEquals(slots.toSet(), screens.shown.toSet())
        }
        assertTrue(TrailScreens.places(3).map { it[2] * it[3] }.all { abs(it - 0.25f) < 1e-6f })
        assertTrue(TrailRun.scaleFor(GameSpace.WIDTH, GameSpace.HEIGHT) == 1f)
    }
}
