package com.activekids.game.motion

import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Distances are metres. Evaluate paths from simulation age so missed frames cannot change a landing. */
internal object TrailMotion {
    fun arc(phase: Float): Float {
        val t = phase.coerceIn(0f, 1f)
        return 4f * t * (1f - t)
    }

    /** Ease out the camera lead before the apex. The downward half, clearance
     * and touchdown are unchanged and the rise stays monotonic. */
    fun hop(phase: Float, leadMs: Long, jumpMs: Long): Float {
        val remaining = (1f - 2f * phase).coerceIn(0f, 1f)
        val lead = minOf(leadMs.toFloat() / jumpMs, .25f) * remaining * remaining
        return arc(phase + lead)
    }

    /** Secondary impulse falls away with 3D distance. The direct hit always receives full force. */
    fun blastForce(radius: Float, dx: Float, dy: Float, dz: Float): Float {
        if (radius <= 0f) return 0f
        val d2 = dx * dx + dy * dy + dz * dz
        return (1f - d2 / (radius * radius)).coerceAtLeast(0f)
    }

    /** Ballistic launch returning to the same elevation. Keep the apex inside the chase camera. */
    fun blastLift(phase: Float, durationMs: Long, gravity: Float): Float {
        val seconds = durationMs * .001f
        return minOf(TrailSection.SKY_HEIGHT / 2f, gravity * seconds * seconds / 8f) * arc(phase)
    }

    /** A launch from height h with initial vertical velocity v. Resolve impacts at the
     * actual time of floor contact. Each rebound keeps only the material's share of speed. */
    fun bounce(age: Float, h: Float, v: Float, gravity: Float, restitution: Float): Float {
        val impact = sqrt(v * v + 2f * gravity * h)
        val first = (v + impact) / gravity
        if (age <= first) return (h + age * (v - .5f * gravity * age)).coerceAtLeast(0f)
        var after = age - first
        var speed = impact * restitution
        // Flight times form a geometric series, including infinitely small bounces.
        if (after >= 2f * speed / (gravity * (1f - restitution))) return 0f
        while (speed > 0f) {
            val span = 2f * speed / gravity
            if (after <= span) return (after * (speed - .5f * gravity * after)).coerceAtLeast(0f)
            after -= span
            speed *= restitution
        }
        return 0f
    }

    /** Starts at rest above the road, makes contact in view, and settles before collision. */
    fun fallingHeight(ahead: Float, approach: Float, height: Float): Float {
        val t = (1f - ahead / approach).coerceIn(0f, 1f)
        return bounce(t, height, 0f, 8f * height, .32f)
    }

    // The tuck accelerates the middle of a turn. Feet point down at both contacts.
    fun flip(phase: Float) = 2f * PI.toFloat() * TrailSection.smooth(phase)

    fun recoil(phase: Float): Float {
        val p = phase.coerceIn(0f, 1f)
        return sin(PI.toFloat() * 2f * p) * (1f - p) * (1f - p)
    }

    fun flightLift(kind: TrailThrow, progress: Float): Float = when (kind) {
        TrailThrow.BALL -> 3.5f * arc(progress)
        TrailThrow.ROCKET -> .48f * arc(progress)
        TrailThrow.BOMB -> 6.5f * (1f - progress * progress)
    }

    fun launch(kind: TrailThrow, phase: Float, ageSeconds: Float, gravity: Float): Float {
        val t = phase.coerceIn(0f, 1f)
        val after = (ageSeconds - TrailIncoming.FLIGHT_MS / 1000f).coerceAtLeast(0f)
        return when (kind) {
            TrailThrow.BALL -> .5f + .12f * t + 3.4f * arc(t) + bounce(after, 0f, 5f, gravity, .55f)
            TrailThrow.BOMB -> .5f - .24f * t + 5f * arc(t) + bounce(after, 0f, 1.9f, gravity, .22f)
            TrailThrow.ROCKET -> .5f + 1.1f * (1f - (1f - t) * (1f - t)) + .20f * arc(t)
        }
    }
}
