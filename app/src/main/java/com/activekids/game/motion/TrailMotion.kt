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

    /** Origins in trail_creatures and trail_supplies differ. The ball pivots
     * about its centre, the rocket clears its fins, the mine rests on its base. */
    fun roadHeight(kind: TrailThrow, scale: Float): Float = scale * when (kind) {
        TrailThrow.BALL -> .53f
        TrailThrow.ROCKET -> .54f
        TrailThrow.BOMB -> .01f
    }

    /** A kick leaves the near side of the boot. Keep its silhouette clear
     * of the runner, then converge on the actual collision line. */
    fun kickSide(start: Float, target: Float, t: Float, foot: Float): Float {
        val centre = start + (target - start) * TrailSection.smooth(t)
        // As the camera looks straight down the lane, aligning too soon
        // would hide a projectile behind the runner's back on approach.
        val sign = if (target < start) -1f else 1f
        val clearance = (.56f + .44f * TrailSection.smooth(t * 2f)) * TrailSection.smooth((1f - t) * 4f)
        return centre + sign * foot * clearance
    }
}
