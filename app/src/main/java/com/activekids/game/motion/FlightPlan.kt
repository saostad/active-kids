package com.activekids.game.motion

import com.activekids.settings.AppSettings
import kotlin.math.ceil

/** One approach, a committed crossing, then half a row for the bridges to merge.
 * Distances here are rendered metres. Both the split and its gap are TrailSection
 * geometry, sampled once for the GPU rather than recalculated on every picture. */
internal class FlightFork(val span: Float, val triple: Boolean) {
    val section = TrailSection(
        if (triple) TrailSpecial.TRIPLE else TrailSpecial.FORK, -TrailSection.APART, span * 1.5f + TrailSection.APART,
        if (triple) mapOf(TrailRoad.LEFT to TrailRoadKind.CAVE, TrailRoad.MAIN to TrailRoadKind.SKY,
            TrailRoad.RIGHT to TrailRoadKind.RUSH)
        else mapOf(TrailRoad.LEFT to TrailRoadKind.CAVE, TrailRoad.RIGHT to TrailRoadKind.COINS),
        gapHalf = span / 16f, gapFractions = listOf((span + TrailSection.APART) / (span * 1.5f + TrailSection.APART)),
    )
    fun choose(position: Float): TrailRoad {
        val lane = when {
            position < -TrailSection.LANE_LINE / TrailSection.HALF -> TrailLane.LEFT
            position > TrailSection.LANE_LINE / TrailSection.HALF -> TrailLane.RIGHT
            else -> TrailLane.CENTER
        }
        return section.choose(lane, position, false)
    }

    fun action(road: TrailRoad) = when (section.roads.getValue(road)) {
        TrailRoadKind.CAVE -> FlightTrick.DIVE
        TrailRoadKind.RUSH -> FlightTrick.BREAK
        TrailRoadKind.COINS, TrailRoadKind.SKY -> FlightTrick.CLIMB
    }

    fun x(road: TrailRoad, at: Float) = section.offset(road, at) * SIDE / TrailSection.SIDE
    fun y(road: TrailRoad, at: Float) = section.height(road, at) * HEIGHT / TrailSection.SKY_HEIGHT
    fun local(position: Float, at: Float) = position * (1f - section.spread(at) / TrailSection.SIDE * (1f - PLAY / 12f))

    val profile = FloatArray((SEGMENTS + 1) * 4).apply {
        for (i in 0..SEGMENTS) {
            val s = section.start + section.length * i / SEGMENTS
            this[i * 4] = x(TrailRoad.RIGHT, s)
            this[i * 4 + 1] = y(TrailRoad.MAIN, s)
            this[i * 4 + 2] = if (section.paved(TrailRoad.MAIN, s)) 1f else 0f
            this[i * 4 + 3] = s
        }
    }

    companion object {
        const val SEGMENTS = 48
        const val SIDE = 7.85f
        const val HALF = 3.8f
        const val HEIGHT = 3.3f
        const val PLAY = HALF - 2.96f
    }
}

internal class FlightPlan(settings: AppSettings, private val finish: Float = Float.POSITIVE_INFINITY) {
    private val span = settings.jetSpacingMeters * SCALE
    private val fork = FlightFork(span, false)
    private val triple = FlightFork(span, true)
    // A split always starts on a steering row. Keep a steering/action pair
    // before the first fork and between successive choices.
    private val pairs = ceil(settings.runnerSpecialSeconds * settings.jetSpeedKmh /
        (7.2f * settings.jetSpacingMeters)).toInt() + 1

    fun entry(number: Int): FlightFork? {
        if ((number + 1.5f) * span >= finish * SCALE) return null
        if (number <= 1 || (number - 1) % (2 * pairs) != 0) return null
        return if ((number - 1) / (2 * pairs) % 2 == 1) fork else triple
    }

    companion object {
        const val SCALE = .46f
    }
}

internal data class FlightBridge(val fork: FlightFork, val at: Float, val road: TrailRoad?) {
    val height = road?.let { fork.y(it, at) } ?: 0f
    val crossing = road != null && at < fork.span
    val tripleEntry = road == null && fork.triple
    fun lane(position: Float): Float {
        if (road == null) return position
        val lane = fork.local(position, at) + fork.x(road, at) / 12f
        return position + (lane - position) * TrailSection.smooth(at / TrailSection.PART)
    }
}
