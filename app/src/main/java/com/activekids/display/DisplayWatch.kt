package com.activekids.display

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Display
import android.view.FrameMetrics
import android.view.Window

/**
 * Notices when finished pictures queue up in front of a display, and says when to leave one out.
 *
 * After a single slow picture the queue fills and never empties again on its own: every new one then waits for a
 * free place, so the screen keeps running at full speed but shows what happened three or four pictures ago.
 */
internal class PictureQueue(var periodMs: Float) {
    private var waits = 0
    private var restUntilMs = 0L
    private var quick = 0
    private var tries = 0
    private var owed = 0
    private var leftOut = false
    private var calm = 0
    private var lastStartMs = 0L

    private val delays = ArrayDeque<Pair<Long, Float>>()

    /** Pictures drawn in the last second, and how long half of them took at most from the display's signal to finished. */
    val perSecond get() = delays.size
    val delayMs get() = if (delays.isEmpty()) 0f else delays.map { it.second }.sorted()[delays.size / 2]

    /**
     * One finished picture: when work on it should have begun, how long it took in all, and how much of that was
     * spent handing it over. True when the next picture should be left out.
     */
    fun finished(startMs: Long, totalMs: Float, handOverMs: Float): Boolean {
        delays.addLast(startMs to totalMs)
        while (startMs - delays.first().first >= 1_000L) delays.removeFirst()
        val steady = startMs - lastStartMs < periodMs * if (leftOut) 2.6f else 1.6f
        lastStartMs = startMs
        leftOut = false
        // A picture that comes late makes every later one wait behind it, one signal for each it missed.
        val missed = (totalMs / periodMs).toInt()
        val waiting = handOverMs > periodMs * WAITING && totalMs > periodMs
        // Pictures come out at full speed. A phone that is merely slow has no queue to empty.
        quick = if (steady && (waiting || missed == 0)) quick + 1 else 0
        waits = if (steady && waiting) waits + 1 else 0
        if (!waiting && missed == 0 && ++calm >= CALM) tries = 0
        if (missed > 0 && !waiting || missed > 1 && waits <= 1) owed = minOf(QUEUE, maxOf(owed, missed))
        if (startMs < restUntilMs || quick < SURE) return false
        if (owed == 0) {
            if (waits < SURE) return false
            // Handing over only waits while the queue is full to the brim.
            owed = QUEUE
            calm = 0
            if (++tries > TRIES) {
                tries = 0
                owed = 0
                restUntilMs = startMs + GIVE_UP_MS
                return false
            }
        }
        owed--
        leftOut = true
        restUntilMs = startMs + SETTLE_MS
        return true
    }

    private companion object {
        /** A share of the time between two signals that handing over a picture never takes by itself. */
        const val WAITING = 0.45f
        const val SURE = 8
        const val CALM = 60
        /** Finished pictures that wait in a full queue. Each one left out takes one off. */
        const val QUEUE = 2
        const val TRIES = 3
        const val SETTLE_MS = 100L
        const val GIVE_UP_MS = 10_000L
    }
}

/** Follows the pictures of one window and sets how often its display shows a new one. All on the main thread. */
internal class DisplayWatch(private val window: Window, private var refreshRate: Float) : Window.OnFrameMetricsAvailableListener {
    private val queue = PictureQueue(1_000f / refreshRate)
    private val rate = PictureRate()
    private var leaveOut = false

    val perSecond get() = queue.perSecond
    val delayMs get() = queue.delayMs
    val limit get() = rate.limit

    /** Call about once a second. [most] pictures a second at most. Returns the rate the display was asked for. */
    fun tune(display: Display, most: Int, heat: Int): Float {
        val mode = display.mode
        val modes = display.supportedModes.filter { it.physicalWidth == mode.physicalWidth && it.physicalHeight == mode.physicalHeight }
            .ifEmpty { listOf(mode) }
        refreshRate = display.refreshRate
        queue.periodMs = 1_000f / refreshRate
        val wanted = rate.choose(SystemClock.uptimeMillis(), modes.map { it.refreshRate }, most, refreshRate, perSecond, heat)
        val id = modes.first { it.refreshRate == wanted }.modeId
        if (window.attributes.preferredDisplayModeId != id) {
            window.attributes = window.attributes.apply { preferredDisplayModeId = id }
        }
        return wanted
    }

    fun start() = window.addOnFrameMetricsAvailableListener(this, Handler(Looper.getMainLooper()))
    fun stop() = window.removeOnFrameMetricsAvailableListener(this)

    override fun onFrameMetricsAvailable(window: Window, metrics: FrameMetrics, dropped: Int) {
        if (metrics.getMetric(FrameMetrics.FIRST_DRAW_FRAME) == 1L) return
        val handOver = metrics.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION) + metrics.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION)
        val late = queue.finished(
            metrics.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP) / 1_000_000L,
            metrics.getMetric(FrameMetrics.TOTAL_DURATION) / 1e6f,
            handOver / 1e6f,
        )
        // Between fast pictures the wait is short, and two are always on their way at once.
        if (late && refreshRate < FAST_HZ) leaveOut = true
    }

    /** True once whenever a picture should be left out. */
    fun takeLeaveOut() = leaveOut.also { leaveOut = false }

    private companion object {
        const val FAST_HZ = 75f
    }
}
