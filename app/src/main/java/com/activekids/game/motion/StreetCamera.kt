package com.activekids.game.motion

import kotlin.math.sin

/** One metre scale and walking cycle for all four routes. Only gameplay moves the eye. */
internal class StreetCamera(private val speed: Float, val horizon: Float) {
    var distance = 0.0
        private set
    var sway = 0f
        private set
    var lift = 0f
        private set

    fun moveTo(walkingMs: Long) {
        distance = walkingMs / 1000.0 * speed
        val stride = (distance % (Math.PI * 2) * 4).toFloat()
        sway = .035f * sin(stride)
        lift = .023f * sin(stride * 2f)
    }

    fun scale(z: Float) = 950f / z.coerceAtLeast(1f)
    fun x(world: Float, z: Float) = StreetAim.CENTER + (world - sway) * scale(z)
    fun y(height: Float, z: Float) = horizon + (1.7f + lift - height) * scale(z)
}
