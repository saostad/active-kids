package com.activekids.settings

import android.content.Context
import com.activekids.game.GameKind
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

data class PlaySession(
    val gameName: String,
    val startedAtMs: Long,
    val durationMs: Long,
)

enum class StatsPeriod(private val enLabel: String, private val faLabel: String, val inclusiveDays: Int?) {
    TODAY("Today", "امروز", 1),
    ONE_WEEK("1 week", "۱ هفته", 7),
    TWO_WEEKS("2 weeks", "۲ هفته", 14),
    ONE_MONTH("1 month", "۱ ماه", 30),
    THREE_MONTHS("3 months", "۳ ماه", 90),
    ALL_TIME("All time", "کل زمان", null),
    CUSTOM("Custom", "دلخواه", null);

    val label: String get() = tr(enLabel, faLabel)
}

data class GamePlaySummary(
    val kind: GameKind,
    val playCount: Int,
    val totalDurationMs: Long,
) {
    val averageDurationMs: Long
        get() = if (playCount > 0) totalDurationMs / playCount else 0L
}

/**
 * Persists individual game play sessions (`play_sessions.tsv`) so parents can view
 * exact play counts, total time played, and average session length over any preset
 * period (1 week, 2 weeks, 1 month, etc.) or custom date range.
 */
class PlayStatsRepository(private val file: File? = null) {

    constructor(context: Context) : this(File(context.filesDir, FILE_NAME))

    private val lock = Any()
    private val _sessions = MutableStateFlow(loadFromDisk())
    val sessions: StateFlow<List<PlaySession>> = _sessions.asStateFlow()

    fun recordSession(kind: GameKind, startedAtMs: Long, durationMs: Long) {
        if (durationMs < MIN_SESSION_MS) return
        val session = PlaySession(kind.name, startedAtMs, durationMs)
        synchronized(lock) {
            val next = _sessions.value + session
            _sessions.value = next
            file?.let { f ->
                runCatching {
                    f.parentFile?.mkdirs()
                    f.appendText("${session.gameName}\t${session.startedAtMs}\t${session.durationMs}\n")
                }
            }
        }
    }

    fun clearAll() {
        synchronized(lock) {
            _sessions.value = emptyList()
            file?.let { f -> runCatching { if (f.exists()) f.delete() } }
        }
    }

    private fun loadFromDisk(): List<PlaySession> {
        val f = file ?: return emptyList()
        if (!f.exists()) return emptyList()
        return runCatching {
            f.readLines().mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size < 3) return@mapNotNull null
                val name = parts[0].trim()
                val start = parts[1].toLongOrNull() ?: return@mapNotNull null
                val dur = parts[2].toLongOrNull() ?: return@mapNotNull null
                if (name.isEmpty() || dur <= 0L) null else PlaySession(name, start, dur)
            }
        }.getOrDefault(emptyList())
    }

    companion object {
        private const val FILE_NAME = "play_sessions.tsv"
        const val MIN_SESSION_MS = 2_000L

        /**
         * Returns the inclusive `[startEpochMs, endEpochMs]` window for [period], or `null` bounds for [StatsPeriod.ALL_TIME].
         */
        fun dateRangeMs(
            period: StatsPeriod,
            nowMs: Long = System.currentTimeMillis(),
            customStart: LocalDate? = null,
            customEnd: LocalDate? = null,
            zone: ZoneId = ZoneId.systemDefault(),
        ): Pair<Long?, Long?> {
            val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
            return when (period) {
                StatsPeriod.ALL_TIME -> null to null
                StatsPeriod.CUSTOM -> {
                    val s = customStart ?: today.minusDays(6)
                    val e = customEnd ?: today
                    val first = if (s.isAfter(e)) e else s
                    val last = if (s.isAfter(e)) s else e
                    val startMs = first.atStartOfDay(zone).toInstant().toEpochMilli()
                    val endMs = last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
                    startMs to endMs
                }
                else -> {
                    val days = (period.inclusiveDays ?: 7).toLong().coerceAtLeast(1L)
                    val first = today.minusDays(days - 1L)
                    val startMs = first.atStartOfDay(zone).toInstant().toEpochMilli()
                    val endMs = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli() - 1L
                    startMs to endMs
                }
            }
        }

        /**
         * Aggregates [sessions] inside `[startMs, endMs]` across every game in [games],
         * sorted by most play time first, then play count, then title (so 0-play games sit at the bottom).
         */
        fun summarize(
            sessions: List<PlaySession>,
            startMs: Long?,
            endMs: Long?,
            games: List<GameKind> = GameKind.entries,
        ): List<GamePlaySummary> {
            val counts = HashMap<String, Int>()
            val totals = HashMap<String, Long>()
            for (s in sessions) {
                if (startMs != null && s.startedAtMs < startMs) continue
                if (endMs != null && s.startedAtMs > endMs) continue
                counts[s.gameName] = (counts[s.gameName] ?: 0) + 1
                totals[s.gameName] = (totals[s.gameName] ?: 0L) + s.durationMs
            }
            return games.map { kind ->
                GamePlaySummary(
                    kind = kind,
                    playCount = counts[kind.name] ?: 0,
                    totalDurationMs = totals[kind.name] ?: 0L,
                )
            }.sortedWith(
                compareByDescending<GamePlaySummary> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
                    .thenBy { it.kind.title },
            )
        }

        fun formatDuration(durationMs: Long): String {
            if (durationMs <= 0L) return tr("0m", "۰ دقیقه")
            val totalSeconds = durationMs / 1000L
            val hours = totalSeconds / 3600L
            val minutes = (totalSeconds % 3600L) / 60L
            val seconds = totalSeconds % 60L
            if (AppLocale.isPersian) {
                return when {
                    hours > 0L -> if (minutes > 0L) "${AppLocale.num(hours)} ساعت و ${AppLocale.num(minutes)} دقیقه" else "${AppLocale.num(hours)} ساعت"
                    minutes > 0L -> if (seconds > 0L && minutes < 10L) "${AppLocale.num(minutes)} دقیقه و ${AppLocale.num(seconds)} ثانیه" else "${AppLocale.num(minutes)} دقیقه"
                    else -> "${AppLocale.num(seconds)} ثانیه"
                }
            }
            return when {
                hours > 0L -> if (minutes > 0L) "${hours}h ${minutes}m" else "${hours}h"
                minutes > 0L -> if (seconds > 0L && minutes < 10L) "${minutes}m ${seconds}s" else "${minutes}m"
                else -> "${seconds}s"
            }
        }

        fun formatAverage(durationMs: Long): String {
            if (durationMs <= 0L) return "—"
            if (AppLocale.isPersian) {
                return if (durationMs < 60_000L) {
                    "${AppLocale.num(durationMs / 1000L)} ثانیه / بازی"
                } else {
                    "${AppLocale.digits(String.format(Locale.US, "%.1f", durationMs / 60_000.0))} دقیقه / بازی"
                }
            }
            return if (durationMs < 60_000L) {
                "${durationMs / 1000L}s / play"
            } else {
                String.format(Locale.US, "%.1f min / play", durationMs / 60_000.0)
            }
        }
    }
}
