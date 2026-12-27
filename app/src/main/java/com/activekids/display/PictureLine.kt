package com.activekids.display

/**
 * The same problem as in [PictureQueue], for a surface that tells when the display took a picture: a picture that waits
 * longer than one signal has another one in front of it. Leaving one out brings all later ones forward.
 */
internal class PictureLine {
    private var long = 0
    private var tries = 0
    private var leaveOut = false

    /** The display took a picture [waitMs] after the game asked for it. */
    fun taken(waitMs: Float, periodMs: Float) {
        // Between fast pictures the wait is short, and two are always on their way at once.
        if (periodMs < FAST_MS) return
        if (waitMs < periodMs * LONG) {
            long = 0
            tries = 0
        } else if (++long >= SURE && tries < TRIES) {
            long = 0
            tries++
            leaveOut = true
        }
    }

    fun takeLeaveOut() = leaveOut.also { leaveOut = false }

    private companion object {
        const val FAST_MS = 13f
        const val LONG = 1.45f
        /** One long wait can be a single slow picture. */
        const val SURE = 2
        /** When leaving pictures out doesn't help, the display itself is slow. */
        const val TRIES = 3
    }
}
