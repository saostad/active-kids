package com.activekids.game.motion

import com.activekids.audio.RacerLine
import com.activekids.audio.RacerVoice
import com.activekids.i18n.AppLanguage
import com.activekids.game.GameKind
import com.activekids.game.GameSummary
import com.activekids.game.ObjectiveLogic
import com.activekids.game.RoundResult
import com.activekids.game.roundGoal
import com.activekids.settings.AppSettings
import com.activekids.settings.RacerLanguage
import com.activekids.settings.SettingSpecs
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TrailBanterTest {
    private val rules = AppSettings()

    @Test fun jumpCheersRespectTheVoiceChannelAndDoNotQueueOrRepeat() {
        val chance = SettingSpecs.trailDash.single { it.key == "runnerJumpCheerPercent" }
        assertNotNull(chance.validate(-1f))
        assertNotNull(chance.validate(101f))
        val always = chance.write(rules, 100f)
        val gap = always.mechanics.runnerChatSeconds * 1000L
        val duration = TrailStage.actSeconds(always) * 1000L
        val round = TrailRound(always, TrailStage.FIRST, duration, 0, 16, TrailDashAssets.load(null)) {}
        val driver = TrailComputer(1, always, 16, duration)
        val human = TrailRun(0, TrailCharacter.ORBIT, round)
        val bot = TrailRun(1, TrailCharacter.KITE, round, computer = driver)
        for (run in listOf(human, bot)) {
            run.trail.calibrate(run.slot, driver.pose())
            run.begin()
            run.runner.launchSpring(run.trail.elapsedMs, 0.0, 0)
        }
        val places = listOf(human, bot)
        val chat = TrailBanter(always, false, 16)
        val lines = mutableListOf<RacerLine>()
        chat.speak = { line, voice ->
            assertEquals(human.character.racerVoice, voice)
            lines.add(line)
        }
        for (s in listOf(chance.write(rules, 0f), SettingSpecs.runnerChat.write(always, 0f))) {
            TrailBanter(s, false, 16).apply {
                speak = { _, _ -> error("Disabled cheer") }
                afterStep(places, 0, false)
            }
        }
        human.missingMs = 1L
        chat.afterStep(places, 0, false)
        human.missingMs = 0L
        chat.afterStep(places, 0, true)
        assertTrue(lines.isEmpty())
        chat.hit(human, bot)
        chat.afterStep(places, 0, false)
        assertTrue(lines.single().name.startsWith("HIT_"))
        chat.afterStep(places, gap - 1, false)
        human.runner.jumpStartedAtMs--
        chat.afterStep(places, gap, false)
        assertEquals(1, lines.size)
        human.runner.jumpStartedAtMs++
        repeat(6) { chat.afterStep(places, (it + 2) * gap, false) }
        val cheers = lines.drop(1)
        val expected = setOf(RacerLine.JUMP_WOO, RacerLine.JUMP_YEAH, RacerLine.JUMP_HOORAY)
        assertEquals(6, cheers.size)
        assertTrue(cheers.chunked(3).all { it.toSet() == expected })
        assertTrue(cheers.zipWithNext().none { (a, b) -> a == b })
    }

    @Test fun onlyChargedHitsMakeASoundWithTheRightRacerIncludingTheLastHeart() {
        val goal = GameKind.TRAIL_DASH.roundGoal(rules).copy(mistakeLimit = 2, practiceMs = 1000, heartRecoveryMs = 3000)
        val objective = ObjectiveLogic(goal)
        val lines = mutableListOf<Pair<RacerLine, RacerVoice>>()
        val reactions = TrailReactions(rules.mechanics.runnerReactionEvery) { line, voice -> lines.add(line to voice) }
        fun play(ms: Long, a: Int, b: Int) {
            val summary = GameSummary("Playing", 90, listOf(0, 0), playerMistakes = mapOf(0 to a, 1 to b))
            val lost = objective.advance(summary, ms)
            assertEquals(lost, objective.firstHeartLossSlot != null)
            objective.firstHeartLossSlot?.let { reactions.hurt(TrailCharacter.VOLT.forRunner(it)) }
        }
        play(500, 1, 0) // Warm-up.
        play(500, 1, 0)
        assertTrue(lines.isEmpty())
        play(20, 1, 1)
        play(16, 1, 3) // More contact during recovery.
        play(0, 1, 3)
        assertEquals(listOf(RacerLine.HURT_OW to RacerVoice.SAKURA), lines)
        play(100, 2, 3)
        assertEquals(RacerLine.HURT_OW to RacerVoice.EVERLY, lines.last())
        play(3000, 1, 3) // Heal.
        assertEquals(2, lines.size)
        play(16, 1, 4)
        assertEquals(RacerLine.HURT_WRECKED to RacerVoice.SAKURA, lines.last())
        play(16, 2, 4)
        play(3000, 3, 4)
        assertEquals(RoundResult.TOO_MANY_MISTAKES, objective.result)
        assertEquals(RacerLine.HURT_OUCH to RacerVoice.EVERLY, lines.last())
        play(5000, 4, 5)
        assertEquals(5, lines.size)
    }

    @Test fun sharedSpeakerHandlesSimultaneousLossesAndMutedClipsWithoutDelayingThem() {
        val objective = ObjectiveLogic(GameKind.TRAIL_DASH.roundGoal(rules).copy(practiceMs = 0, mistakeLimit = 3))
        val frame = GameSummary("Playing", 90, listOf(0, 0), playerMistakes = mapOf(0 to 1, 1 to 1))
        assertTrue(objective.advance(frame, 16))
        assertEquals(0, objective.firstHeartLossSlot)
        assertEquals(mapOf(0 to 2, 1 to 2), objective.playerRemainingMistakes)
        assertFalse(objective.advance(frame, 16))
        assertNull(objective.firstHeartLossSlot)
        val heard = mutableListOf<RacerLine>()
        var muted = true
        val reactions = TrailReactions(0) { line, _ -> !muted && heard.add(line) }
        reactions.hurt(TrailCharacter.PIP)
        muted = false
        reactions.hurt(TrailCharacter.PIP)
        assertEquals(listOf(RacerLine.HURT_OW), heard)
        assertTrue(SettingSpecs.runnerReaction in SettingSpecs.all)
        assertEquals(0, SettingSpecs.runnerReaction.write(rules, 0f).mechanics.runnerReactionPercent)
        assertNotNull(SettingSpecs.runnerReaction.validate(101f))
    }

    @Test fun shortAndSpokenReactionsRotateIndependentlyOnEveryChargedHit() {
        fun cycle(every: Int) = mutableListOf<RacerLine>().also { heard ->
            val reactions = TrailReactions(every) { line, _ -> heard.add(line) }
            repeat(6) { reactions.hurt(TrailCharacter.PIP) }
        }
        val short = listOf(RacerLine.HURT_OW, RacerLine.HURT_OUCH, RacerLine.HURT_OH)
        val phrases = listOf(RacerLine.HURT_WRECKED, RacerLine.HURT_CAREFUL, RacerLine.HURT_STARS)
        assertEquals(short + short, cycle(0))
        assertEquals(phrases + phrases, cycle(1))
        assertEquals(short.zip(phrases).flatMap { listOf(it.first, it.second) }, cycle(rules.mechanics.runnerReactionEvery))
        assertTrue(SettingSpecs.runnerReactionEvery in SettingSpecs.all)
    }
    private inner class Rider(override val slot: Int, override var distance: Float) : TrailRacer {
        override val character = TrailCharacter.entries[slot]
        override val computer: TrailComputer? = null
        override val points = 0
        override val momentum = TrailMomentum(rules)
        override var out = false
        override var away = false
        override var finishTimeMs: Double? = null
        var road = 0
        override fun samePath(other: TrailRacer) = road == (other as Rider).road
    }

    @Test fun middlePlacesTradeARealLeadOnBothCoursesWithoutCallingTiesOrJoins() {
        for (flying in listOf(false, true)) {
            val field = TrailRace<Rider>(rules, 31, 90000, RaceCourse(1000f, flying = flying))
            val front = Rider(0, 500f)
            val me = Rider(1, 25f)
            val friend = Rider(2, 0f)
            field.humans.putAll(listOf(front, me, friend).associateBy { it.slot })
            val calls = mutableListOf<Pair<RacerLine, RacerVoice>>()
            field.banter.speak = { line, voice -> calls.add(line to voice) }
            fun tick() { field.advance(16); field.crossLine(16) }
            tick()
            friend.distance = 25.1f
            tick()
            assertTrue(calls.isEmpty())
            friend.distance = 55f
            tick()
            assertTrue(calls.single().first.name.startsWith("PASS_"))
            assertEquals(friend.character.racerVoice, calls.single().second)
            me.distance = 80f
            tick()
            repeat(400) { tick() }
            assertEquals(1, calls.size)
            me.away = true
            tick()
            me.distance = 0f
            me.away = false
            tick()
            field.humans[1] = Rider(1, 90f)
            tick()
            friend.road = 1
            friend.distance = 120f
            tick()
            friend.road = 0
            tick()
            assertEquals(1, calls.size)
        }
    }

    @Test fun contactWinsSimultaneousPassesNoStaleReplayAndShufflesWithoutRepeats() {
        val chat = TrailBanter(rules, false, 16)
        val a = Rider(0, 0f)
        val b = Rider(1, 20f)
        val places = listOf(a, b)
        val lines = mutableListOf<RacerLine>()
        chat.speak = { line, voice -> assertEquals(RacerVoice.JETT, voice); lines.add(line) }
        chat.afterStep(places, 0, false)
        val gap = rules.mechanics.runnerChatSeconds * 1000L
        a.distance = 60f
        repeat(12) { index ->
            repeat(4) { chat.hit(a,b) }
            chat.afterStep(places, index * gap, false)
            chat.hit(a,b)
            chat.afterStep(places, (index + 1) * gap - 1, false)
            assertEquals(index + 1, lines.size)
        }
        assertTrue(lines.all { it.name.startsWith("HIT_") })
        assertEquals(6, lines.take(6).distinct().size)
        assertEquals(6, lines.drop(6).distinct().size)
        assertTrue(lines.zipWithNext().all { it.first != it.second })
        chat.hit(a,b)
        chat.afterStep(places, 20 * gap, true)
        chat.afterStep(places, 21 * gap, false)
        assertEquals(12, lines.size)
        chat.speak = { _, _ -> false }
        chat.hit(a,b)
        chat.afterStep(places, 22 * gap, false)
        chat.speak = { line, _ -> lines.add(line) }
        chat.afterStep(places, 22 * gap + 8, false)
        assertEquals(12, lines.size)
        chat.hit(a,b)
        chat.afterStep(places, 22 * gap + 16, false)
        assertEquals(13, lines.size)
    }

    @Test fun mutedRacersAndEveryLanguageAndVoiceAsset() {
        assertTrue(SettingSpecs.runnerChat in SettingSpecs.all)
        assertTrue(SettingSpecs.runnerPassMargin in SettingSpecs.trailDash)
        val muted = TrailBanter(SettingSpecs.runnerChat.write(rules, 0f), false, 3)
        muted.speak = { _, _ -> error("Muted racer spoke") }
        val a = Rider(0, 20f)
        val b = Rider(1, 15f)
        muted.hit(a, b)
        muted.afterStep(listOf(a,b), 2000, false)
        assertEquals(RacerVoice.entries.toSet(), TrailCharacter.entries.map { it.racerVoice }.toSet())
        for (language in AppLanguage.entries) for (line in RacerLine.entries) {
            val paths = TrailCharacter.entries.map { line.assetPath(language, it.racerVoice) }.distinct()
            assertEquals(if (language == AppLanguage.ENGLISH) 12 else 2, paths.size)
            for (path in paths) {
                assertEquals("OggS", File("src/main/assets", path).inputStream().use { String(it.readNBytes(4)) })
            }
        }
    }

    @Test fun realPassesCycleThroughTheWholeSetBeforeAnyPhraseRepeats() {
        val chat = TrailBanter(rules, false, 22)
        val a = Rider(0, 10f)
        val b = Rider(1, 0f)
        val lines = mutableListOf<RacerLine>()
        chat.speak = { line, _ -> lines.add(line) }
        val expected = RacerLine.entries.filter { it.name.startsWith("PASS_") }.toSet()
        val racers = listOf(a, b)
        chat.afterStep(racers, 0, false)
        repeat(expected.size * 2) { i ->
            racers[(i + 1) % racers.size].distance += 20f
            chat.afterStep(racers, (i + 1) * rules.mechanics.runnerChatSeconds * 1000L, false)
        }
        assertEquals(13, expected.size)
        assertEquals(expected, lines.take(expected.size).toSet())
        assertEquals(expected, lines.drop(expected.size).toSet())
        assertTrue(lines.zipWithNext().all { it.first != it.second })
    }

    @Test fun languageSelectionOnlyAffectsRacersAndFollowsTheChosenPattern() {
        val fa = AppLanguage.PERSIAN
        val en = AppLanguage.ENGLISH
        for (language in AppLanguage.entries) {
            assertEquals(language, RacerLanguage.APP.language(language, 3))
            assertEquals(en, RacerLanguage.ENGLISH.language(language, 3))
            assertEquals(fa, RacerLanguage.PERSIAN.language(language, 3))
            assertEquals(listOf(en, en, fa, en, en, fa), List(6) { RacerLanguage.MIXED.language(language, it) })
        }
    }
}
