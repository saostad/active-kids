package com.activekids.pose

import android.hardware.camera2.CameraCharacteristics
import android.util.Range
import java.util.concurrent.atomic.AtomicReference

/**
 * Keeps one camera frame open until its result arrives. CameraX saves the newest frame that comes in
 * meanwhile and delivers it the moment this one is released, so tracking never sits waiting for the camera.
 */
internal class FrameHold {
    private class Held(val timestampMs: Long, val release: () -> Unit)

    private val current = AtomicReference<Held?>(null)

    fun hold(timestampMs: Long, release: () -> Unit) {
        current.getAndSet(Held(timestampMs, release))?.release?.invoke()
    }

    /** Releases the frame of [timestampMs]. A late result of an older frame changes nothing. */
    fun finish(timestampMs: Long): Boolean {
        val held = current.get()
        if (held == null || held.timestampMs != timestampMs || !current.compareAndSet(held, null)) return false
        held.release()
        return true
    }

    fun releaseAll() {
        current.getAndSet(null)?.release?.invoke()
    }
}

internal object CaptureClock {
    private const val MAX_AGE_NS = 1_000_000_000L

    /**
     * When the picture was taken, on the uptime clock. Cameras stamp frames with one of two clocks, which
     * differ by the time the phone has slept. Null when the stamp fits neither.
     */
    fun toUptimeMs(sensorNs: Long, uptimeNowNs: Long, realtimeNowNs: Long): Long? {
        val age = longArrayOf(uptimeNowNs - sensorNs, realtimeNowNs - sensorNs).filter { it in 0L..MAX_AGE_NS }.minOrNull()
        return age?.let { (uptimeNowNs - it) / 1_000_000L }
    }
}

internal object CameraSpeed {
    /**
     * The range that holds [wantedFps] best. Left a choice, cameras slow down indoors for a cleaner picture:
     * the Pixel used 30 fps and 33 ms exposures in a room with light to spare, which delayed every movement by 30 ms.
     */
    fun steady(ranges: List<Pair<Int, Int>>, wantedFps: Int): Pair<Int, Int>? =
        ranges.filter { it.second <= wantedFps }.maxWithOrNull(compareBy({ it.second }, { it.first }))

    /** The fastest range up to [wantedFps]. Its low end lets a dark room keep longer, brighter exposures. */
    fun darkRoom(ranges: List<Pair<Int, Int>>, wantedFps: Int): Pair<Int, Int>? =
        ranges.filter { it.second <= wantedFps }.maxWithOrNull(compareBy({ it.second }, { -it.first }))

    /** Decides when a room is too dark for short exposures. Slow to change so a passing shadow does nothing. */
    class LightWatch(private val fastFrameNs: Long) {
        var dark = false
            private set
        private var sinceMs = 0L

        /** Returns true when [dark] just changed. [isoLimit] is the highest gain that still tracks well. */
        fun update(iso: Int, exposureNs: Long, isoLimit: Int, nowMs: Long): Boolean {
            // The gain a short exposure needs for the same brightness.
            val needed = iso.toDouble() * exposureNs / fastFrameNs
            val change = if (dark) needed <= isoLimit * 0.7 else needed >= isoLimit * 0.95
            if (!change) {
                sinceMs = 0L
                return false
            }
            if (sinceMs == 0L) sinceMs = nowMs
            if (nowMs - sinceMs < SETTLE_MS) return false
            sinceMs = 0L
            dark = !dark
            return true
        }
    }

    private const val SETTLE_MS = 2_000L

    fun rangesOf(characteristics: CameraCharacteristics): List<Pair<Int, Int>> =
        characteristics.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
            .orEmpty().map { range: Range<Int> -> range.lower to range.upper }
}
