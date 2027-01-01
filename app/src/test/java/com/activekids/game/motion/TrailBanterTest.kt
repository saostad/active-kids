package com.activekids.game.motion

import com.activekids.audio.RacerLine
import com.activekids.audio.RacerVoice
import com.activekids.i18n.AppLanguage
import com.activekids.settings.AppSettings
import com.activekids.settings.RacerLanguage
import com.activekids.settings.SettingSpecs
import org.junit.Assert.*
import org.junit.Test
import java.io.File

class TrailBanterTest {
    private val rules = AppSettings()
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
