package com.activekids.game.motion

import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

/** One continuous presentation of the pilot and the camera between tracking samples.
 * Physics still uses JetstreamRace.position on the current tick. */
internal class FlightChase(settings: AppSettings) {
    private val smoothing = settings.jetCameraSmoothingMs
    private val travel = settings.jetSteerSpeed / 1000f
    private val response = settings.jetAttitudeMs
    private var velocity = 0f
    private var previousLift = 0f
    var position = 0f
        private set
    var bank = 0f
        private set
    var pitch = 0f
        private set
    var thrust = 0f
        private set

    fun join(at: Float) {
        position = at
        velocity = 0f
    }

    fun advance(dtMs: Long, target: Float, lift: Float, boosting: Boolean) {
        if (dtMs <= 0L) return
        val previous = position
        if (smoothing == 0f) {
            position = target
        } else {
            // An exact critically damped step. Filter small corrections strongly, but
            // shorten the response continuously as a deliberate turn gathers speed.
            val delta = position - target
            val reach = abs(delta) / (travel * smoothing)
            val tau = smoothing / (1f + 3f * reach * reach / (1f + reach * reach))
            val t = dtMs / tau
            val decay = exp(-t)
            val change = (velocity * tau + delta) * t
            position = (target + (delta + change) * decay).coerceIn(minOf(previous, target), maxOf(previous, target))
            velocity = if (position == target) 0f else (velocity - change / tau) * decay
        }
        val sweep = (position - previous) / (dtMs * travel)
        val rise = (lift - previousLift) * 1000f / dtMs
        previousLift = lift
        val blend = 1f - exp(-dtMs / response)
        // Bank into turns and level out during a sustained lean. Lift pitches the nose
        // before the apex, so a climb and a dive have different silhouettes.
        bank += ((-.48f * position - .58f * sweep).coerceIn(-1f, 1f) - bank) * blend
        pitch += ((rise * .018f).coerceIn(-.30f, .30f) - pitch) * blend
        thrust += ((if (boosting) 1f else 0f) - thrust) * (1f - exp(-dtMs / (response * 1.5f)))
    }
}

// One projection for the jet, aiming markers, and impact effects. Narrow split
// views need a lower horizon to leave room for the instruments above the course.
internal fun flightHorizon(aspect: Float) = .4175f + .105f * (2f - aspect * 1.125f).coerceIn(0f, 1f)
internal fun flightLens(thrust: Float) = 1.015f - .09f * thrust
internal fun flightRoll(position: Float) = -.055f * position
internal fun flightHeight(lift: Float, time: Float) = -3.91f + lift + .045f * sin(time * 4f)

/** Actual wing path in course coordinates. Frames get their own immutable copy.
 * Each point carries its course distance so the shader can fade it by distance. */
internal class FlightWake {
    private val points = FloatArray(POINTS * 4)
    private var count = 0
    private var previous = 0f

    fun push(x: Float, y: Float, distance: Float, bank: Float) {
        if (count > 0 && distance == previous) return
        previous = distance
        points.copyInto(points, 4, 0, points.size - 4)
        points[0] = x
        points[1] = y
        points[2] = distance
        points[3] = bank
        count = (count + 1).coerceAtMost(POINTS)
    }

    fun snapshot(): FloatArray = points.copyOf(count * 4)

    companion object {
        // Enough vertices for the wake behind the wing at 120 Hz and minimum cruise.
        const val POINTS = 16
    }
}
