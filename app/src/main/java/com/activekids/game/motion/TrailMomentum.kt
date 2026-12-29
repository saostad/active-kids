package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Paint
import com.activekids.settings.AppSettings
import kotlin.math.abs

/** Three chevrons. Save a chain for a burst, or spend it early with a successful launch.
 * Only resolved maneuvers count. Holding a pose or touching every coin never fills the meter. */
internal class TrailMomentum(settings: AppSettings) {
    enum class Move { JUMP, SLIDE, TURN, DODGE, BREAK, ROLL }
    private val window = (settings.runnerComboSeconds * 1000).toLong()
    private val duration = (settings.runnerBurstSeconds * 1000).toLong()
    private var previous: Move? = null
    private var leftMs = 0L
    var charge = 0
        private set
    var burstMs = 0L
        private set
    var trailing = false
    private val followMs = (settings.mechanics.runnerDraftSeconds * 1000).toLong()
    private var leader: TrailRacer? = null
    private var followedMs = 0L
    private var passFrom = 0f
    val draft get() = if (followMs > 0) followedMs.toFloat() / followMs else 0f

    /** Charge behind one opponent. Only the follower moving out of the wake releases it. */
    fun follow(dtMs: Long, nearest: TrailRacer?, ownSide: Float, stillAhead: Boolean) {
        if (followMs <= 0L || duration <= 0L || dtMs <= 0L) return
        val linedUp = nearest != null && nearest.racing
        if (leader != null && followedMs == followMs && stillAhead && leader?.racing == true &&
            abs(ownSide - passFrom) >= 1f) {
            burstMs = maxOf(burstMs, duration)
            clearDraft()
            return
        }
        if (!linedUp || active || !stillAhead && leader != null) {
            clearDraft()
            return
        }
        if (leader !== nearest) {
            leader = nearest
            followedMs = 0
        }
        if (followedMs < followMs) {
            passFrom = ownSide
            followedMs = (followedMs + dtMs).coerceAtMost(followMs)
        }
    }

    val following get() = leader

    fun clearDraft() {
        leader = null
        followedMs = 0L
    }

    val active get() = burstMs > 0

    fun advance(dtMs: Long) {
        burstMs = (burstMs - dtMs).coerceAtLeast(0)
        leftMs = (leftMs - dtMs).coerceAtLeast(0)
        if (leftMs == 0L) reset()
    }

    private fun reset() {
        previous = null
        leftMs = 0
        charge = 0
    }

    /** A high-road gap or flight bridge only pays off on the far side. */
    fun shortcut() {
        reset()
        burstMs = duration
    }

    fun crash() {
        reset()
        clearDraft()
        burstMs = 0
    }

    fun earn(move: Move, precise: Boolean = false): Boolean {
        if (duration == 0L || previous == move || active) return false
        previous = move
        leftMs = window
        charge += if (precise || trailing) 2 else 1
        if (charge < CELLS) return false
        return spend()
    }

    /** Spending early buys less than saving. There is no permanent currency. */
    fun spend(): Boolean {
        if (charge == 0) return false
        val units = charge.coerceAtMost(CELLS)
        burstMs = duration * units * units / (CELLS * CELLS)
        reset()
        return active
    }

    fun draw(canvas: Canvas, paint: Paint, x: Float, y: Float, direction: Float) {
        if (!active && charge == 0 && followedMs == 0L) return
        val oldStyle = paint.style
        val oldWidth = paint.strokeWidth
        val oldColor = paint.color
        val fraction = if (active) burstMs.toFloat() / duration else maxOf(draft, leftMs.toFloat() / window)
        paint.style = Paint.Style.STROKE
        for (i in 0 until CELLS) {
            val a = x + i * 33f * direction
            val b = a + 15f * direction
            for (outline in 1 downTo 0) {
                paint.strokeWidth = if (outline == 1) 15f else 8f
                paint.color = when {
                    outline == 1 -> 0xDD08132C.toInt()
                    active -> 0xFFFFD550.toInt()
                    draft == 1f -> 0xFFFFFFFF.toInt()
                    i < draft * CELLS -> 0xFF48CCFF.toInt()
                    i < charge -> 0xFF58FFF4.toInt()
                    else -> 0xFF536080.toInt()
                }
                canvas.drawLine(a, y - 13f, b, y, paint)
                canvas.drawLine(b, y, a, y + 13f, paint)
            }
        }
        paint.strokeWidth = 5f
        paint.color = 0xDD071429.toInt()
        canvas.drawLine(x, y + 24f, x + 84f * direction, y + 24f, paint)
        paint.color = 0xFFFFFFFF.toInt()
        canvas.drawLine(x, y + 24f, x + 84f * direction * fraction, y + 24f, paint)
        paint.color = oldColor
        paint.strokeWidth = oldWidth
        paint.style = oldStyle
    }

    private companion object {
        const val CELLS = 3
    }
}
