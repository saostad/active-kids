package com.activekids.display

/** Decides when the phone's own screen goes black while a TV shows the game. */
internal class PhoneRest {
    private var wokenMs = 0L

    /** Somebody touched the phone, or there is something to read on it. */
    fun wake(nowMs: Long) {
        wokenMs = nowMs
    }

    /** [onTv]: another screen shows the game and the phone may rest. [needed]: the phone is in use although nobody touches it. */
    fun resting(nowMs: Long, onTv: Boolean, afterSeconds: Int, needed: Boolean): Boolean {
        if (!onTv || needed) wokenMs = nowMs
        return nowMs - wokenMs >= afterSeconds * 1_000L
    }
}
