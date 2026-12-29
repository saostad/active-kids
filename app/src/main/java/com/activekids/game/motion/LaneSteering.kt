package com.activekids.game.motion

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.sign

/**
 * Turns the player's sideways movement into a lane and a position on the track.
 *
 * The runner answers from the first centimetres of a step instead of waiting for its end: [offset] follows
 * the body all the time, and the lane changes where the body is heading, [update]'s `leadMs` ahead, which
 * makes up for the time the camera and tracking need. Near the middle of a lane the runner is held, so
 * running on the spot doesn't make it wander.
 *
 * Distances are in torso heights, so they mean the same for every player and camera position.
 */
internal class LaneSteering(private val lanes: List<TrailLane> = TrailLane.classic) {
    private val radius = lanes.size / 2
    private class Sample(val timeMs: Long, val hip: Float, val lean: Float)

    private val recent = ArrayDeque<Sample>()
    private var lastHipX = Float.NaN
    private var lastShoulderX = Float.NaN
    private var sampleAgeMs = 0L
    private var hipSpeed = 0f
    private var leanSpeed = 0f
    private var leftSide = 0
    private var sinceChangeMs = 0L
    /** Lanes per millisecond. */
    private var slide = 0f

    var lane = TrailLane.CENTER
        private set

    /** Continuous lane units from the centre. The outer lane takes one full body step. */
    var offset = 0f
        private set

    /** How far the runner tips into its turn, -1..1. */
    var bank = 0f
        private set

    /**
     * @param hipX hips in the picture. @param centerX the starting spot. @param torso torso height, all in game pixels.
     * @param lean shoulders from the hips and @param step a full step to the side, both in torso heights.
     */
    fun update(dtMs: Long, hipX: Float, centerX: Float, lean: Float, torso: Float, sampleIntervalMs: Long?, step: Float, leadMs: Long) {
        val hip = (hipX - centerX) / torso
        val shoulderX = hipX + lean * torso
        // Displays refresh faster than the camera. Only a new camera sample carries new motion. The learned
        // torso height changes in between, so compare the picture positions.
        sampleAgeMs += dtMs
        if (!lastHipX.isFinite() || abs(hipX - lastHipX) >= 0.01f || abs(shoulderX - lastShoulderX) >= SAME_SPOT * torso) {
            lastHipX = hipX
            lastShoulderX = shoulderX
            measureSpeed(hip, lean, sampleIntervalMs)
        } else if (sampleAgeMs > STALE_MS) {
            hipSpeed = 0f
            leanSpeed = 0f
        }
        // The glide below trails its target by FOLLOW_MS, so the target is that much further ahead.
        val ahead = if (leadMs == 0L) 0f else (leadMs + FOLLOW_MS + sampleAgeMs.coerceAtMost(MAX_EXTRAPOLATION_MS)) / 1000f
        // The shoulders trail behind the hips in a quick step. That is not a lean to the other side.
        val leaning = (1f - abs(hipSpeed) / STEPPING_SPEED).coerceIn(0f, 1f) * LEAN_REACH
        // A step and a lean are alternative inputs. Adding them magnifies small corrections.
        fun stronger(a: Float, b: Float) = if (abs(a) >= abs(b)) a else b
        val now = stronger(hip, lean * leaning) / step
        // Only a real step is quick. The sway of running on the spot is not heading anywhere.
        fun reach(speed: Float) = speed * ahead * ((abs(speed) - SWAY_SPEED) / (STEPPING_SPEED - SWAY_SPEED)).coerceIn(SWAY_SHARE, 1f)
        val heading = stronger(hip + reach(hipSpeed), (lean + reach(leanSpeed)) * leaning) / step

        sinceChangeMs += dtMs
        // A rough prediction may wobble for a moment, but nobody turns around that quickly.
        val enter = if (sinceChangeMs < SETTLE_MS && sign(heading).toInt() == leftSide) 1f else ENTER
        // Work in steps for prediction, then resolve each lane boundary independently.
        // Crossing back through the centre must not carry the runner to the other side.
        val direction = sign(heading).toInt()
        val projected = abs(heading) * radius
        val measured = now * direction * radius
        var side = 0
        for (boundary in 0 until radius) {
            val held = laneSide * direction > boundary
            if (held && projected >= boundary + RELEASE ||
                projected >= boundary + enter && measured >= boundary + COMMITTED) {
                side = direction * (boundary + 1)
            }
        }
        if (side != laneSide) {
            leftSide = laneSide
            sinceChangeMs = 0L
            lane = lanes[side + radius]
        }

        val target = settle(heading * radius)
        // A damped spring starts and stops softly, so even a sudden jump of the tracking becomes a glide.
        val stiff = 2f / FOLLOW_MS
        val behind = (offset - target).coerceIn(-MAX_SLIDE * radius * FOLLOW_MS, MAX_SLIDE * radius * FOLLOW_MS)
        val goal = offset - behind
        val pull = (slide + stiff * behind) * dtMs
        val fade = exp(-stiff * dtMs)
        slide = (slide - stiff * pull) * fade
        offset = goal + (behind + pull) * fade
        if (abs(target - offset) < 0.002f && abs(slide) < 0.0002f) {
            offset = target
            slide = 0f
        }
        val sweep = slide * 1000f * BANK_PER_SPEED / radius
        bank += ((sweep + lean * BANK_PER_LEAN).coerceIn(-1f, 1f) - bank) * (1f - exp(-dtMs / BANK_MS))
    }

    private val laneSide get() = lane.offset

    /** Keep the spring target on the same side of the divider as the collision lane. */
    private fun settle(heading: Float): Float {
        val side = if (laneSide == 0) sign(heading) else sign(laneSide.toFloat())
        val centre = abs(laneSide)
        val outward = centre < radius && heading * side >= centre
        val from = if (outward) centre else centre - 1
        val out = (heading * side - from).coerceIn(0f, 1f)
        val edge = if (outward) ENTER else RELEASE
        val across = if (out < edge) 0.5f * (out / edge).pow(HOLD) else 1f - 0.5f * ((1f - out) / (1f - edge)).pow(HOLD)
        return side * (from + if (outward) across.coerceAtMost(.5f) else across.coerceAtLeast(.5f))
    }

    private fun measureSpeed(hip: Float, lean: Float, sampleIntervalMs: Long?) {
        val last = recent.lastOrNull()
        val gap = (sampleIntervalMs ?: sampleAgeMs).coerceIn(1L, MAX_GAP_MS)
        // The body stood still in the unchanged samples, so the movement started only now.
        if (last != null && sampleAgeMs - gap >= gap) recent.addLast(Sample(last.timeMs + sampleAgeMs - gap, last.hip, last.lean))
        val time = (recent.lastOrNull()?.timeMs ?: 0L) + gap
        recent.addLast(Sample(time, hip, lean))
        while (recent.size > 2 && time - recent[1].timeMs >= SPEED_SPAN_MS) recent.removeFirst()
        val first = recent.first()
        val seconds = (time - first.timeMs) / 1000f
        fun speed(change: Float) = if (seconds <= 0f) 0f else (change / seconds).takeIf { abs(it) <= MAX_HUMAN_SPEED } ?: 0f
        hipSpeed = speed(hip - first.hip)
        leanSpeed = speed(lean - first.lean)
        sampleAgeMs = 0L
    }

    private companion object {
        /** Share of a full step at which the lane changes, and at which it changes back. */
        const val ENTER = 0.62f
        const val RELEASE = 0.45f
        const val COMMITTED = 0.25f
        const val HOLD = 1.6f

        /** How much a lean counts compared with a step of the same size. */
        const val LEAN_REACH = 0.85f
        const val STEPPING_SPEED = 1.4f
        const val SWAY_SPEED = 0.5f
        const val SWAY_SHARE = 0.3f
        const val SETTLE_MS = 150L

        const val SAME_SPOT = 0.02f
        const val SPEED_SPAN_MS = 45L
        const val MAX_GAP_MS = 250L
        const val STALE_MS = 140L
        const val MAX_EXTRAPOLATION_MS = 50L
        /** Faster than any step: the tracker moved, not the player. */
        const val MAX_HUMAN_SPEED = 8f

        const val FOLLOW_MS = 24f
        /** One lane takes at least 70 ms, four pictures on a TV. The quickest real steps are slower. */
        const val MAX_SLIDE = 0.014f
        const val BANK_MS = 45f
        const val BANK_PER_SPEED = 0.16f
        const val BANK_PER_LEAN = 0.45f
    }
}
