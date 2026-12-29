package com.activekids.game.motion

import kotlin.math.sqrt

/** First contact in a moving object's frame, from relative start (x, y) to relative end. */
internal fun firstDiscContact(x: Float, y: Float, endX: Float, endY: Float, radius: Float): Float? {
    val dx = endX - x
    val dy = endY - y
    val c = x * x + y * y - radius * radius
    if (c <= 0f) return 0f
    val length2 = dx * dx + dy * dy
    val dot = x * dx + y * dy
    if (dot >= 0f) return null
    val discriminant = dot * dot - length2 * c
    if (discriminant < 0f) return null
    val at = (-dot - sqrt(discriminant)) / length2
    return at.takeIf { it in 0f..1f }
}
