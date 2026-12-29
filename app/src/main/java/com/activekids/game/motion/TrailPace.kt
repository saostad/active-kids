package com.activekids.game.motion

import com.activekids.game.GameProgressRepository
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import kotlin.math.roundToInt

/** Local split times at each whole percent of the course. No images, poses or player identities.
 * A restart has its own record. Its first split is halfway around the map. */
internal class TrailPace(
    private val progress: GameProgressRepository,
    private val key: String,
    checkpoint: Boolean,
    val opacity: Int,
) {
    private val first = if (checkpoint) 50 else 0
    private val times = IntArray(101)
    private val best = progress.trailPace(key)
    private var last = first
    private var previous = first.toFloat()
    private var time = 0
    private var replay = first
    var ghost: Float? = null
        private set
    val bestShare get() = best?.lastIndex?.div(100f)
    val share get() = previous / 100f

    fun update(elapsedMs: Long, fraction: Float) {
        val now = elapsedMs.toInt()
        if (now <= time) return
        val position = (fraction * 100f).coerceIn(previous, 100f)
        while (last < 100 && last + 1 <= position) {
            last++
            times[last] = time + ((now - time) * ((last - previous) / (position - previous))).roundToInt()
        }
        time = now
        previous = position
        val record = best ?: return
        while (replay < record.lastIndex && record[replay + 1] <= now) replay++
        ghost = if (replay == record.lastIndex) replay / 100f else {
            val part = (now - record[replay]).toFloat() / (record[replay + 1] - record[replay]).coerceAtLeast(1)
            (replay + part) / 100f
        }
    }

    fun save() {
        if (last <= first) return
        if (best == null || last > best.lastIndex || last == best.lastIndex && times[last] < best.last()) {
            progress.saveTrailPace(key, times.copyOf(last + 1))
        }
    }

    val difference: String?
        get() {
            if (last != 100 || best?.lastIndex != 100) return null
            val delta = times.last() - best.last()
            val seconds = seconds(kotlin.math.abs(delta).toDouble())
            return when {
                delta < 0 -> tr("Best by $seconds", "رکورد تازه با $seconds اختلاف")
                delta > 0 -> tr("$seconds behind best", "$seconds تا رکورد")
                else -> tr("Matched best", "برابر با رکورد")
            }
        }

    companion object {
        fun seconds(ms: Double): String {
            val hundredths = (ms / 10.0).roundToInt()
            val value = "${hundredths / 100}.${(hundredths % 100).toString().padStart(2, '0')}"
            return AppLocale.digits(value) + tr(" s", " ثانیه")
        }
    }
}
