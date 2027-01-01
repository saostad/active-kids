package com.activekids.game.motion

import com.activekids.audio.RacerLine
import com.activekids.audio.RacerVoice
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.random.Random

/** Reactions have their own rotation. They never use up a passing line or its cooldown. */
internal class TrailReactions(private val every: Int, private val play: (RacerLine, RacerVoice) -> Boolean) {
    private val clips = listOf(RacerLine.HURT_OW, RacerLine.HURT_OUCH, RacerLine.HURT_OH)
    private val phrases = listOf(RacerLine.HURT_WRECKED, RacerLine.HURT_CAREFUL, RacerLine.HURT_STARS)
    private val next = IntArray(TrailCharacter.entries.size)

    fun hurt(character: TrailCharacter) {
        val count = next[character.ordinal]
        val spoken = if (every > 0) count / every else 0
        val line = if (every > 0 && (count + 1) % every == 0) phrases[spoken % phrases.size]
            else clips[(count - spoken) % clips.size]
        if (play(line, character.racerVoice)) next[character.ordinal]++
    }
}

internal val TrailCharacter.racerVoice get() = when (this) {
    TrailCharacter.DASH -> RacerVoice.JETT
    TrailCharacter.VOLT -> RacerVoice.EVERLY
    TrailCharacter.NOVA -> RacerVoice.SAKURA
    TrailCharacter.BLAZE -> RacerVoice.MICAH
    TrailCharacter.ORBIT -> RacerVoice.ZOEY
    TrailCharacter.PIP -> RacerVoice.FENNICK
    TrailCharacter.EMBER -> RacerVoice.MORGANA
    TrailCharacter.NORI -> RacerVoice.TOBY
    TrailCharacter.LUMI -> RacerVoice.FAIRY
    TrailCharacter.ECHO -> RacerVoice.ALFIE
    TrailCharacter.PEBBLE -> RacerVoice.ELODIE
    TrailCharacter.KITE -> RacerVoice.LOTTIE
}

/** One shared voice on the TV. Follow actual pairs, since a change of rank can also be a dropout. */
internal class TrailBanter(settings: AppSettings, flying: Boolean, seed: Int) {
    private val quietMs = settings.mechanics.runnerChatSeconds * 1000L
    private val passMargin = settings.mechanics.runnerPassMarginMs *
        (if (flying) settings.jetSpeedKmh else settings.runnerSpeedKmh.toFloat()) / 3600f
    private val size = TrailCharacter.entries.size
    private val occupants = arrayOfNulls<TrailRacer>(size)
    private val leads = arrayOfNulls<TrailRacer>(size * size)
    private val random = Random(seed)
    private val passes = Lines(RacerLine.entries.filter { it.name.startsWith("PASS_") })
    private val hits = Lines(RacerLine.entries.filter { it.name.startsWith("HIT_") })
    private var nextMs = 0L
    private var attacker: TrailRacer? = null
    var speak: ((RacerLine, RacerVoice) -> Boolean)? = null

    private inner class Lines(private val set: List<RacerLine>) {
        private val bag = ArrayList<RacerLine>()
        private var last: RacerLine? = null

        fun play(voice: RacerVoice): Boolean {
            if (bag.isEmpty()) {
                bag.addAll(set)
                bag.shuffle(random)
                if (bag.last() == last) bag.add(0, bag.removeAt(bag.lastIndex))
            }
            if (speak?.invoke(bag.last(), voice) != true) return false
            last = bag.removeAt(bag.lastIndex)
            return true
        }
    }

    private val TrailRacer.present get() = when (this) {
        is TrailRun -> computer != null || missingMs == 0L
        is TrailFlightRun -> computer != null || missingMs == 0L
        else -> true
    }

    /** Only called on contact. One explosion can hit several people in the same frame. */
    fun hit(source: TrailRacer, target: TrailRacer) {
        if (source === target || !source.present || !target.present || !source.racing) return
        if (source.computer != null && target.computer != null) return
        if (attacker == null || source.computer == null) attacker = source
    }

    fun afterStep(places: List<TrailRacer>, racingMs: Long, finished: Boolean) {
        val hit = attacker
        attacker = null
        if (finished || quietMs == 0L || speak == null) return
        var passer: TrailRacer? = null
        for (racer in places) {
            val slot = racer.slot
            if (occupants[slot] !== racer) {
                occupants[slot] = racer
                for (other in occupants.indices) {
                    leads[slot * size + other] = null
                    leads[other * size + slot] = null
                }
            }
        }
        for (human in places) {
            if (human.computer != null) continue
            for (other in places) {
                if (other.computer == null && other.slot <= human.slot) continue
                val key = human.slot * size + other.slot
                if (!human.racing || !other.racing || !human.present || !other.present || !human.samePath(other)) {
                    leads[key] = null
                    continue
                }
                val delta = human.distance - other.distance
                if (abs(delta) < passMargin) continue
                val ahead = if (delta > 0f) human else other
                val previous = leads[key]
                leads[key] = ahead
                if (previous != null && previous !== ahead && (passer == null || ahead.computer == null)) passer = ahead
            }
        }
        // Consume crossings during the cooldown, without queuing a joke for an old event.
        if (racingMs < nextMs) return
        val speaker = hit?.takeIf { it.racing } ?: passer ?: return
        val lines = if (speaker === hit) hits else passes
        if (lines.play(speaker.character.racerVoice)) nextMs = racingMs + quietMs
    }
}
