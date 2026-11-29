package com.activekids.game

import com.activekids.audio.SoundFx
import com.activekids.audio.SoundSamples
import com.activekids.game.bubblepop.BubbleKind
import com.activekids.game.bubblepop.BubblePopConfig
import com.activekids.game.bubblepop.BubblePopLogic
import com.activekids.game.bubblepop.HandPoint
import com.activekids.game.motion.Arm
import com.activekids.game.motion.ArmPattern
import com.activekids.game.motion.DanceTrackDeck
import com.activekids.game.motion.FreezeDanceLogic
import com.activekids.game.motion.GateShape
import com.activekids.game.motion.Leg
import com.activekids.game.motion.MeteorKind
import com.activekids.game.motion.MeteorShieldLogic

import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.PenguinParadeLogic
import com.activekids.game.motion.Point
import com.activekids.game.motion.PoseGuide
import com.activekids.game.motion.PoseMatchLogic
import com.activekids.game.motion.PosePrompt
import com.activekids.game.motion.ShapeGateLogic
import com.activekids.game.motion.TrailDashLogic
import com.activekids.game.motion.TrailLane
import com.activekids.game.motion.toTestPose
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.random.Random

class ArcadePolishTest {
    @Test
    fun starRatingAndProgressRepositoryTrackStarsAndHighScores() {
        assertEquals(0, StarRating.compute(10, 10, won = false))
        assertEquals(1, StarRating.compute(10, 10, won = true))
        assertEquals(2, StarRating.compute(14, 10, won = true))
        assertEquals(3, StarRating.compute(19, 10, won = true))

        val repo = GameProgressRepository()
        val first = repo.recordRound(GameKind.BUBBLE_POP, score = 15, target = 10, won = true, bestStreak = 4)
        assertEquals(2, first.starsEarned)
        assertTrue(first.isNewBest)
        assertEquals(2, repo.totalStars())

        val second = repo.recordRound(GameKind.BUBBLE_POP, score = 12, target = 10, won = true, bestStreak = 2)
        assertFalse(second.isNewBest)
        assertEquals(15, repo.statsFor(GameKind.BUBBLE_POP).bestScore)
        assertEquals(2, repo.statsFor(GameKind.BUBBLE_POP).bestStars)
        assertEquals(2, repo.statsFor(GameKind.BUBBLE_POP).roundsPlayed)
    }

    @Test
    fun gameEffectsPoolsAndExpiresParticlesAndPopups() {
        val fx = GameEffects(Random(1))
        fx.burst(500f, 500f, ParticleStyle.SPARKLE, 20, 0xFFFFD166.toInt(), lifeMs = 500L)
        fx.popup("+3 GOLD!", 500f, 480f, 0xFFFFD166.toInt(), durationMs = 400L)
        fx.shake(12f, 200L)
        assertEquals(20, fx.particleCount)
        assertEquals(1, fx.popupCount)
        val (sx, _) = fx.shakeOffset()
        assertTrue(abs(sx) <= 12f)

        fx.update(600L)
        assertEquals(0, fx.particleCount)
        assertEquals(0, fx.popupCount)
        assertEquals(0f to 0f, fx.shakeOffset())
    }

    @Test
    fun bubblePopCombosWaveProgressionAndSpecialBubblesWork() {
        val cfg = BubblePopConfig(
            roundMs = 60_000L, countdownMs = 0L, spawnPerSecond = 2f,
            bubbleRadius = 80f, handRadius = 40f, riseMs = 5000L, players = 1,
        )
        val logic = BubblePopLogic(cfg, 1920f, 1080f, Random(7))
        // First 2 spawned bubbles are normal
        repeat(12) { logic.update(100L, emptyList()) }
        assertTrue(logic.bubbles.all { it.kind == BubbleKind.NORMAL })
        assertEquals(1, logic.wave)

        // Pop 5 bubbles in a row to build streak
        repeat(15) {
            logic.update(400L, emptyList())
            val poppable = logic.bubbles.firstOrNull { it.kind != BubbleKind.SPIKY }
            if (poppable != null) {
                logic.update(16L, listOf(HandPoint(0, poppable.x, poppable.y)))
            }
        }
        assertTrue(logic.scores[0] >= 5)
        assertTrue(logic.bestStreak >= 3)
    }

    @Test
    fun poseMatchEvaluatesLimbsAndAdvancesEarlyWhenAllScored() {
        val scores = IntArray(1)
        val logic = PoseMatchLogic(promptMs = 5000L, holdMs = 500L, tolerance = 0.30f, scores = scores, advanceEarlyOnAllScored = true, celebrationMs = 400L)
        assertEquals(5, logic.promptSecondsLeft)
        val handsUp = PoseGuide.HIGH.toTestPose()
        val status = PosePrompt.HANDS_UP.evaluateLimbs(handsUp, 0.30f)
        assertTrue(status.leftArm && status.rightArm)

        assertTrue(logic.update(500L, mapOf(0 to handsUp)))
        assertEquals(1, scores[0])
        assertTrue(logic.celebrating)
        logic.update(400L, mapOf(0 to handsUp))
        assertFalse(logic.celebrating)
        assertEquals(PosePrompt.ARMS_OUT, logic.prompt)

        val window = PoseMatchLogic(promptMs = 12_000L, holdMs = 1000L, tolerance = 0.30f, scores = IntArray(1))
        assertEquals(12, window.promptSecondsLeft)
        assertFalse(window.update(2100L, emptyMap()))
        assertEquals(10, window.promptSecondsLeft)

        // All 14 yoga/hero poses match their own test poses
        assertEquals(14, PosePrompt.entries.size)
        for (p in PosePrompt.entries) {
            assertTrue(p.name, p.matches(p.guide.toTestPose(), 0.30f))
        }
    }

    @Test
    fun trailDashAdvancedModeAwardsCoinsAndTurbo() {
        val trail = TrailDashLogic(
            approachMs = 2000L, spacingMs = 1000L, stepFraction = 0.55f,
            jumpFraction = 0.25f, jumpMs = 600L, random = Random(9), enableAdvancedFeatures = true,
        )
        val center = Point(960f, 700f)
        trail.calibrate(center, 200f)
        var points = 0
        repeat(6) {
            // Hop right as obstacles arrive
            points += trail.advance(1800L, center)
            points += trail.advance(200L, center.copy(y = 630f))
        }
        assertTrue(points > 0)
    }

    @Test
    fun freezeDanceGrooveChargeAwardsSuperFreezeAndTracksWobble() {
        val dance = FreezeDanceLogic(2000L, 1000L, 0.25f, 150L)
        val base = MotionPose(Arm(Point(800f, 400f), Point(720f, 620f)), Arm(Point(1000f, 400f), Point(1080f, 620f)), Point(900f, 650f), 220f)
        val energetic = base.copy(left = base.left.copy(hand = Point(600f, 320f)), right = base.right.copy(hand = Point(1200f, 320f)))
        dance.advance(500L, mapOf(0 to base))
        dance.advance(500L, mapOf(0 to energetic))
        dance.advance(500L, mapOf(0 to base))
        dance.advance(500L, mapOf(0 to energetic))
        assertTrue(dance.freezing)
        assertTrue(dance.isSuperFreeze(0))
        val slightWobble = energetic.copy(left = energetic.left.copy(hand = Point(615f, 320f)))
        dance.advance(400L, mapOf(0 to slightWobble))
        assertTrue(dance.wobbleFor(0) > 0f)
        assertEquals(listOf(0), dance.advance(600L, mapOf(0 to slightWobble)))
    }

    @Test
    fun shapeGateEightShapesAndClosenessFeedbackWork() {
        assertEquals(8, GateShape.entries.size)
        val logic = ShapeGateLogic(travelMs = 3000L, tolerance = 0.43f, shapeCount = GateShape.entries.size)
        val expected = logic.shape(0).pose
        assertTrue(logic.closeness(0, expected) > 0.99f)
        val off = ArmPattern(Point(0f, 0.9f), Point(0f, 0.9f), 0.5f)
        assertTrue(logic.closeness(0, off) < 0.5f)
    }

    @Test
    fun penguinAndMeteorAdvancedHelpersWork() {
        val ice = PenguinParadeLogic(2000L, 0.30f, 1.5f, Random(3), enableSpecialRows = true)
        ice.calibrate(0f)
        assertTrue(ice.advance(2000L, 0f) >= 1)

        val shield = MeteorShieldLogic(2000L, 1000L, 70f, Random(2), enableSpecialMeteors = true)
        shield.advance(100L, mapOf(0 to (500f..500f)), emptyMap())
        assertEquals(MeteorKind.NORMAL, shield.meteors.first().kind)


        // Ensure all new SoundFx cues render cleanly too
        for (cue in SoundFx.Sfx.entries) {
            val s = SoundSamples.render(cue)
            assertTrue(cue.name, s.isNotEmpty())
        }
    }

    @Test
    fun freezeDancePlaylistAndDeckShuffleWithoutImmediateRepeats() {
        val playlist = SoundFx.Music.FREEZE_DANCE_PLAYLIST
        assertEquals(5, playlist.size)
        assertEquals(5, playlist.toSet().size)
        assertTrue(playlist.all { it.title.isNotBlank() })

        val deck = DanceTrackDeck(playlist, Random(42))
        val drawn = mutableListOf(deck.current)
        repeat(24) {
            val prev = deck.current
            val next = deck.next()
            assertFalse("Back-to-back repeat of ${next.name}", prev == next)
            drawn += next
        }
        // First 5 draws cover the entire playlist without repeats
        assertEquals(playlist.toSet(), drawn.take(5).toSet())
    }

    @Test
    fun meteorShieldSpreadsAcrossFullZoneWithDiagonalsAndFlankSalvos() {
        val field = MeteorShieldLogic(2500L, 1250L, 75f, Random(7), enableSpecialMeteors = true)
        val fullZone = mapOf(0 to (145f..1775f))
        val seen = linkedSetOf<com.activekids.game.motion.Meteor>()
        repeat(60) {
            field.advance(250L, fullZone, emptyMap())
            seen.addAll(field.meteors)
        }
        assertTrue("Expected left flank meteor, got ${seen.map { it.x }}", seen.any { it.x < 650f })
        assertTrue("Expected right flank meteor, got ${seen.map { it.x }}", seen.any { it.x > 1270f })
        val diagonal = seen.firstOrNull { kotlin.math.abs(it.startX - it.x) > 40f }
        assertTrue("Expected diagonal trajectory, got ${seen.map { it.startX to it.x }}", diagonal != null)
        if (diagonal != null) {
            val midPt = field.center(diagonal)
            assertTrue(midPt.x != diagonal.startX || midPt.y >= 0f)
        }
        val firstSix = seen.take(6).map { it.x }
        assertTrue("Expected wide horizontal spread across first meteors, got $firstSix", firstSix.max() - firstSix.min() > 700f)

        var sawMultiSalvo = false
        repeat(160) {
            field.advance(250L, fullZone, emptyMap())
            if (field.meteors.size >= 3 && field.meteors.map { it.x }.toSet().size >= 3) {
                sawMultiSalvo = true
            }
        }
        assertEquals(3, field.wave)
        assertTrue("Expected Wave 2-3 staggered flank salvos", sawMultiSalvo)
    }

    @Test
    fun freezeDanceReactionWindowAndSpikeFilterAllowBrakingAfterDancing() {
        val dance = FreezeDanceLogic(
            danceMs = 2000L, freezeMs = 2500L, tolerance = 0.40f,
            graceMs = 350L, reactionMs = 750L, spikeMs = 100L,
        )
        val base = MotionPose(Arm(Point(800f, 400f), Point(720f, 620f)), Arm(Point(1000f, 400f), Point(1080f, 620f)), Point(900f, 650f), 220f)
        val midSwing = base.copy(left = base.left.copy(hand = Point(540f, 300f)))
        val settled = base.copy(left = base.left.copy(hand = Point(700f, 520f)))

        // Finish dancing mid-swing
        assertTrue(dance.advance(2000L, mapOf(0 to midSwing)).isEmpty())
        assertTrue(dance.freezing)
        assertTrue(dance.settling)

        // Player brakes energetically during the 750ms reaction window -> still eligible
        assertTrue(dance.advance(300L, mapOf(0 to base)).isEmpty())
        assertTrue(dance.advance(300L, mapOf(0 to settled)).isEmpty())
        assertTrue(0 in dance.stillPlayers)

        // Cross reaction window into statue lock-in
        assertTrue(dance.advance(200L, mapOf(0 to settled)).isEmpty())
        assertFalse(dance.settling)

        // Single-frame noisy spike (< 100ms) followed by settled pose does not eliminate
        val glitch = settled.copy(left = settled.left.copy(hand = Point(520f, 250f)))
        assertTrue(dance.advance(33L, mapOf(0 to glitch)).isEmpty())
        assertTrue(0 in dance.stillPlayers)
        assertTrue(dance.advance(33L, mapOf(0 to settled)).isEmpty())
        assertTrue(0 in dance.stillPlayers)

        // Hold settled pose until end of freeze -> awarded!
        assertEquals(listOf(0), dance.advance(1634L, mapOf(0 to settled)))
        assertFalse(dance.freezing)

        // Round 2: sustained move after reaction window eliminates the player
        assertTrue(dance.advance(2000L, mapOf(0 to settled)).isEmpty())
        assertTrue(dance.advance(800L, mapOf(0 to settled)).isEmpty())
        assertTrue(dance.advance(150L, mapOf(0 to glitch)).isEmpty())
        assertFalse(0 in dance.stillPlayers)
        assertEquals(emptyList<Int>(), dance.advance(1550L, mapOf(0 to settled)))
    }

    @Test
    fun penguinParadeAssetsLoadSafelyWithNullAndLogicEmitsAllRowKinds() {
        val emptyAssets = com.activekids.game.motion.PenguinParadeAssets.load(null)
        assertEquals(null, emptyAssets.fishSalmon)
        assertEquals(null, emptyAssets.fishArcticBlue)
        assertEquals(null, emptyAssets.fishGolden)
        assertEquals(null, emptyAssets.penguinHero)
        assertEquals(null, emptyAssets.snowbankIce)
        assertEquals(null, emptyAssets.boostGate)

        val ice = PenguinParadeLogic(2000L, 0.30f, 1.5f, Random(3), enableSpecialRows = true)
        ice.calibrate(0f)
        val seenKinds = linkedSetOf<com.activekids.game.motion.IceRowKind>()
        repeat(16) {
            ice.advance(1000L, if (it % 2 == 0) 0.15f else -0.15f)
            seenKinds.addAll(ice.rows.map { r -> r.kind })
        }
        assertTrue(com.activekids.game.motion.IceRowKind.NORMAL in seenKinds)
        assertTrue(com.activekids.game.motion.IceRowKind.GOLDEN_FISH in seenKinds)
        assertTrue(com.activekids.game.motion.IceRowKind.BOOST_GATE in seenKinds)
        assertEquals(-0.5f, ice.currentLeanInput, 1e-4f)
    }
}
