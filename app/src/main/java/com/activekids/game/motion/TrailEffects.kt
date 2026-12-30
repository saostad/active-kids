package com.activekids.game.motion

import com.activekids.settings.AppSettings
import kotlin.math.abs

/**
 * One short-lived emitter per type. A row of pickups or a split-screen pack cannot
 * grow a particle queue. The shader expands each record into a fixed batch of quads.
 * Site and velocity are in course metres. Time advances only with the game.
 */
internal class TrailEffects(settings: AppSettings) {
    // Ordinals are the effect IDs in action.vert.
    enum class Kind { LIFT, LAND, TRICK, BOOST, SKID, CONTACT, BLAST, COLLECT, IGNITE, DRAFT, LAUNCHED }
    private class Source(
        val x: Float, val y: Float, val at: Float, val road: TrailRoad, val speed: Float,
        val size: Float, val strength: Float, val tilt: Float,
    ) {
        var age = 0L
    }

    private val duration = settings.mechanics.runnerEffectLifeMs.toLong()
    private val intensity = settings.mechanics.runnerEffectsPercent / 100f
    private val sources = arrayOfNulls<Source>(Kind.entries.size)
    private var time = 0L
    var draft = 0f

    fun update(dtMs: Long) {
        if (dtMs <= 0L) return
        time += dtMs
        for (i in sources.indices) {
            val source = sources[i] ?: continue
            source.age += dtMs
            if (source.age >= duration) sources[i] = null
        }
    }

    fun emit(kind: Kind, x: Float, y: Float, at: Float, road: TrailRoad, speed: Float,
             size: Float = 1f, strength: Float = 1f, tilt: Float = 0f) {
        if (intensity <= 0f) return
        sources[kind.ordinal] = Source(x, y, at, road, speed, size, strength, tilt)
    }

    fun jet(kind: Kind, x: Float = 0f, y: Float = 0f, strength: Float = 1f) =
        emit(kind, x, y, 0f, TrailRoad.MAIN, 0f, strength = strength)

    /** The side and height of the runner in the rendered view already include fork offsets. */
    fun ground(plan: TrailPlan, base: Float, x: Float, y: Float, z: Float,
               runner: TrailWorld.RunnerView, runners: List<TrailWorld.RunnerView>): FloatArray {
        if (intensity <= 0f) return EMPTY
        val batch = Floats(8 * Kind.entries.size)
        for (kind in Kind.entries) {
            val e = sources[kind.ordinal] ?: continue
            val s = e.at + e.speed * (e.age * .001f)
            if (s - base !in 1f..TrailWorld.LAST) continue
            val behind = z - (s - base)
            val clear = (1f - behind / TrailWorld.VIEW_BEHIND * 2f).coerceIn(0f, 1f)
            if (clear <= 0f) continue
            batch.add(e.x + plan.offset(e.road, s), e.y + plan.height(e.road, s), s - base, e.size,
                kind.ordinal.toFloat(), e.age.toFloat() / duration, e.strength * intensity * clear, e.tilt)
        }
        // The explosion stays at contact. Each visible victim also carries a
        // separate trail for its own flight, even in a multi-racer blast.
        for (victim in runners) {
            if (!victim.blasted || victim.tumble == null || victim.blink) continue
            val at = z - victim.behind
            if (at !in 1f..TrailWorld.LAST) continue
            batch.add(victim.side + plan.offset(victim.road, base + at),
                victim.hop + plan.height(victim.road, base + at) + .8f * victim.scale,
                at, victim.scale, Kind.LAUNCHED.ordinal.toFloat(), victim.tumble, intensity, victim.slot.toFloat())
        }
        val clock = time / 1000f
        val scale = runner.scale
        val turn = abs(runner.steeringBank)
        if (!runner.airborne && runner.tumble == null) {
            val lean = if (runner.ducking) 1f else turn.coerceIn(0f, 1f)
            if (lean > 0f) batch.add(x, y + .08f, z, scale, Kind.SKID.ordinal.toFloat(), clock,
                lean * intensity, runner.steeringBank)
            if (runner.boosting) batch.add(x, y + .2f * scale, z, scale, Kind.BOOST.ordinal.toFloat(),
                clock, intensity, runner.bank)
        }
        if (runner.jetScale > 0f && runner.boosting) batch.add(x, y + .86f, z - 1f, scale,
            Kind.BOOST.ordinal.toFloat(), clock, intensity, runner.steeringBank)
        if (draft > 0) batch.add(x, y + .55f, z, scale, Kind.DRAFT.ordinal.toFloat(),
            clock, draft * intensity, 0f)
        runner.flip?.let {
            batch.add(x, y + .88f * scale, z, scale, Kind.TRICK.ordinal.toFloat(), it,
                intensity, runner.bank)
        }
        return batch.toArray()
    }

    fun flight(roll: Float?, boosting: Boolean, skimming: Boolean, bank: Float,
               rivals: List<FlightRival> = emptyList()): FloatArray {
        if (intensity <= 0f) return EMPTY
        val batch = Floats(8 * Kind.entries.size)
        for (kind in Kind.entries) {
            val e = sources[kind.ordinal] ?: continue
            batch.add(e.x, e.y, 0f, 1f, kind.ordinal.toFloat(), e.age.toFloat() / duration, e.strength * intensity, e.tilt)
        }
        for (jet in rivals) if (jet.blastPhase < 1f) {
            batch.add(jet.x, jet.y, jet.z, jet.size, Kind.LAUNCHED.ordinal.toFloat(),
                jet.blastPhase, intensity, jet.slot.toFloat())
        }
        if (draft > 0) batch.add(0f, 0f, 0f, 1f, Kind.DRAFT.ordinal.toFloat(),
            time / 1000f, draft * intensity, 0f)
        if (roll != null) batch.add(0f, 0f, 0f, 1f, Kind.TRICK.ordinal.toFloat(), roll, intensity, bank)
        if (boosting) batch.add(0f, 0f, 0f, 1f, Kind.BOOST.ordinal.toFloat(), time / 1000f, intensity, bank)
        if (skimming && roll == null) batch.add(0f, 0f, 0f, 1f, Kind.SKID.ordinal.toFloat(), time / 1000f, intensity, bank)
        return batch.toArray()
    }

    companion object {
        const val FLOATS = 8
        const val PARTICLES = 24
        val EMPTY = FloatArray(0)
    }
}
