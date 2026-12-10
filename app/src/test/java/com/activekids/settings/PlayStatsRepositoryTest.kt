package com.activekids.settings

import com.activekids.game.GameKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.time.LocalDate
import java.time.ZoneOffset

class PlayStatsRepositoryTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val utc = ZoneOffset.UTC

    private fun epochAt(date: LocalDate, hour: Int = 12): Long =
        date.atTime(hour, 0).toInstant(utc).toEpochMilli()

    @Test
    fun `persists sessions across restarts and ignores sub-threshold accidental launches`() {
        val file = File(tempFolder.newFolder("stats"), "play_sessions.tsv")
        val day = LocalDate.of(2026, 12, 10)
        val repo = PlayStatsRepository(file)

        repo.recordSession(GameKind.BUBBLE_POP, epochAt(day, 10), 1_500L) // ignored (< 2s)
        repo.recordSession(GameKind.FRUIT_NINJA, epochAt(day, 11), 180_000L)
        repo.recordSession(GameKind.TRAIL_DASH, epochAt(day, 12), 240_000L)

        val reloaded = PlayStatsRepository(file)
        assertEquals(2, reloaded.sessions.value.size)
        assertEquals(GameKind.FRUIT_NINJA.name, reloaded.sessions.value[0].gameName)
        assertEquals(180_000L, reloaded.sessions.value[0].durationMs)

        reloaded.clearAll()
        assertTrue(reloaded.sessions.value.isEmpty())
        assertTrue(PlayStatsRepository(file).sessions.value.isEmpty())
    }

    @Test
    fun `filters by period and custom range and computes totals and averages for all games`() {
        val today = LocalDate.of(2026, 12, 10)
        val nowMs = epochAt(today, 15)
        val sessions = buildList {
            // 10 plays of Trail Dash over the last 5 days, 3 minutes each = 30 minutes total
            for (i in 0 until 10) {
                add(PlaySession(GameKind.TRAIL_DASH.name, epochAt(today.minusDays((i % 5).toLong()), 9 + i), 180_000L))
            }
            // 2 plays of Fruit Punch 10 days ago (inside 2 weeks, outside 1 week)
            add(PlaySession(GameKind.FRUIT_NINJA.name, epochAt(today.minusDays(10), 10), 300_000L))
            add(PlaySession(GameKind.FRUIT_NINJA.name, epochAt(today.minusDays(10), 11), 120_000L))
            // 1 play of Magic Piano 25 days ago (inside 1 month, outside 2 weeks)
            add(PlaySession(GameKind.MAGIC_PIANO.name, epochAt(today.minusDays(25), 14), 600_000L))
        }

        // 1 week: only Trail Dash played (10 plays, 30m, 3.0 min / play)
        val (wStart, wEnd) = PlayStatsRepository.dateRangeMs(StatsPeriod.ONE_WEEK, nowMs, zone = utc)
        val weekSummary = PlayStatsRepository.summarize(sessions, wStart, wEnd)
        assertEquals(GameKind.entries.size, weekSummary.size) // includes all games (including 0-play games)
        assertEquals(GameKind.TRAIL_DASH, weekSummary[0].kind)
        assertEquals(10, weekSummary[0].playCount)
        assertEquals(1_800_000L, weekSummary[0].totalDurationMs)
        assertEquals(180_000L, weekSummary[0].averageDurationMs)
        assertEquals("30m", PlayStatsRepository.formatDuration(weekSummary[0].totalDurationMs))
        assertEquals("3.0 min / play", PlayStatsRepository.formatAverage(weekSummary[0].averageDurationMs))
        assertEquals(0, weekSummary.first { it.kind == GameKind.FRUIT_NINJA }.playCount)

        // 2 weeks: Trail Dash + Fruit Punch included, Magic Piano excluded
        val (twStart, twEnd) = PlayStatsRepository.dateRangeMs(StatsPeriod.TWO_WEEKS, nowMs, zone = utc)
        val twoWeekSummary = PlayStatsRepository.summarize(sessions, twStart, twEnd)
        val fruit = twoWeekSummary.first { it.kind == GameKind.FRUIT_NINJA }
        assertEquals(2, fruit.playCount)
        assertEquals(420_000L, fruit.totalDurationMs)
        assertEquals(210_000L, fruit.averageDurationMs)
        assertEquals(0, twoWeekSummary.first { it.kind == GameKind.MAGIC_PIANO }.playCount)

        // 1 month: includes Magic Piano too
        val (mStart, mEnd) = PlayStatsRepository.dateRangeMs(StatsPeriod.ONE_MONTH, nowMs, zone = utc)
        val monthSummary = PlayStatsRepository.summarize(sessions, mStart, mEnd)
        assertEquals(1, monthSummary.first { it.kind == GameKind.MAGIC_PIANO }.playCount)

        // Custom range covering only 10 days ago (reversed args still normalized!)
        val (cStart, cEnd) = PlayStatsRepository.dateRangeMs(
            StatsPeriod.CUSTOM,
            nowMs,
            customStart = today.minusDays(9),
            customEnd = today.minusDays(11),
            zone = utc,
        )
        val customSummary = PlayStatsRepository.summarize(sessions, cStart, cEnd)
        assertEquals(GameKind.FRUIT_NINJA, customSummary[0].kind)
        assertEquals(2, customSummary[0].playCount)
        assertEquals(0, customSummary.first { it.kind == GameKind.TRAIL_DASH }.playCount)
    }

    @Test
    fun `formats durations cleanly across seconds, minutes, and hours`() {
        assertEquals("0m", PlayStatsRepository.formatDuration(0L))
        assertEquals("45s", PlayStatsRepository.formatDuration(45_000L))
        assertEquals("3m 15s", PlayStatsRepository.formatDuration(195_000L))
        assertEquals("30m", PlayStatsRepository.formatDuration(1_800_000L))
        assertEquals("1h 25m", PlayStatsRepository.formatDuration(5_100_000L))
        assertEquals("—", PlayStatsRepository.formatAverage(0L))
        assertEquals("45s / play", PlayStatsRepository.formatAverage(45_000L))
        assertEquals("3.0 min / play", PlayStatsRepository.formatAverage(180_000L))
    }
}
