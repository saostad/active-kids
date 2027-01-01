package com.activekids.game.motion

import androidx.core.graphics.ColorUtils
import com.activekids.settings.PianoSong
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack

/** Visual sky and tile theme for each Magic Piano song. */
internal data class PianoTheme(
    val skyTop: Int,
    val skyBottom: Int,
    val cloudColor: Int,
    val tileTop: Int,
    val tileBottom: Int,
    val tileOutline: Int,
    val laneGlow: Int,
    val sparkleColor: Int,
    val washTint: Int,
)

/** One musical event inside a song's repeating score. */
internal data class PianoScoreStep(
    val beatOffset: Float,
    val lane: Int,
    val midiNote: Int,
    val holdBeats: Float = 0f,
    val harmonyMidi: Int? = null,
    val chordLane: Int? = null,
)

/** A concrete scheduled falling tile for a round. */
internal data class ScheduledPianoTile(
    val id: Int,
    val lane: Int,
    val arriveMs: Long,
    val fallMs: Long,
    val holdMs: Long,
    val midiNote: Int,
    val harmonyMidi: Int?,
    val lap: Int,
    val isFirstTile: Boolean = false,
)

internal object MagicPianoLibrary {
    // MIDI note constants for readable, accurate musical charts.
    private const val C3 = 48
    private const val D3 = 50
    private const val E3 = 52
    private const val F3 = 53
    private const val G3 = 55
    private const val A3 = 57
    private const val B3 = 59
    private const val C4 = 60
    private const val D4 = 62
    private const val Ds4 = 63
    private const val E4 = 64
    private const val F4 = 65
    private const val Fs4 = 66
    private const val G4 = 67
    private const val Gs4 = 68
    private const val A4 = 69
    private const val As4 = 70
    private const val B4 = 71
    private const val C5 = 72
    private const val Cs5 = 73
    private const val D5 = 74
    private const val Ds5 = 75
    private const val E5 = 76
    private const val F5 = 77
    private const val Fs5 = 78
    private const val G5 = 79
    private const val A5 = 81

    /** Base spacing factor tuned so Easy is relaxed and Master is a fast full-body challenge. */
    private const val MOTION_TEMPO_SCALE = 0.78f
    private const val FIRST_TILE_LEAD_MS = 1_450L
    private const val LAP_BREAK_BEATS = 2.5f
    private const val LAP_SPEED_STEP = 0.12f

    fun themeFor(track: PianoTrack): PianoTheme {
        track.builtIn?.let { return themeFor(it) }
        val accent = track.accentColor
        val secondary = track.secondaryColor
        return PianoTheme(
            skyTop = ColorUtils.blendARGB(0xFF0E122B.toInt(), accent, 0.28f),
            skyBottom = ColorUtils.blendARGB(0xFF1D1038.toInt(), secondary, 0.34f),
            cloudColor = ColorUtils.setAlphaComponent(accent, 0x55),
            tileTop = ColorUtils.blendARGB(0xFFFFFFFF.toInt(), accent, 0.42f),
            tileBottom = accent,
            tileOutline = ColorUtils.blendARGB(0xFF090D1C.toInt(), accent, 0.25f),
            laneGlow = accent,
            sparkleColor = secondary,
            washTint = 0x120A22,
        )
    }

    fun themeFor(song: PianoSong): PianoTheme = when (song) {
        PianoSong.STARLIGHT, PianoSong.RAIN_FA, PianoSong.RAIN_EN -> PianoTheme(
            skyTop = 0xFF0C194C.toInt(),
            skyBottom = 0xFF145A75.toInt(),
            cloudColor = 0x7776D2FF.toInt(),
            tileTop = 0xFFDCF9FF.toInt(),
            tileBottom = 0xFF079AC5.toInt(),
            tileOutline = 0xFF073456.toInt(),
            laneGlow = song.accentColor,
            sparkleColor = song.secondaryColor,
            washTint = 0x061337,
        )
        // Electric blue & neon gold Seoul dance-floor stage for PSY — Gangnam Style!
        PianoSong.GANGNAM_STYLE -> PianoTheme(
            skyTop = 0xFF0B1E5B.toInt(),
            skyBottom = 0xFF0EA5E9.toInt(),
            cloudColor = 0x557DD3FC.toInt(),
            tileTop = 0xFF67E8F9.toInt(),
            tileBottom = 0xFF0284C7.toInt(),
            tileOutline = 0xFF082F49.toInt(),
            laneGlow = 0xFF00E5FF.toInt(),
            sparkleColor = 0xFFFDE047.toInt(),
            washTint = 0x071329,
        )
        // K-pop concert neon violet & electric ice-cyan stage for ICONIC!
        PianoSong.ICONIC -> PianoTheme(
            skyTop = 0xFF2E1065.toInt(),
            skyBottom = 0xFF86198F.toInt(),
            cloudColor = 0x55E879F9.toInt(),
            tileTop = 0xFFE9D5FF.toInt(),
            tileBottom = 0xFFA855F7.toInt(),
            tileOutline = 0xFF2E1065.toInt(),
            laneGlow = 0xFFC084FC.toInt(),
            sparkleColor = 0xFF38BDF8.toInt(),
            washTint = 0x160928,
        )
        // Neon crimson & electric cyan Phonk stage for No Batidão!
        PianoSong.NO_BATIDAO -> PianoTheme(
            skyTop = 0xFF2B0A2E.toInt(),
            skyBottom = 0xFF7A0D3E.toInt(),
            cloudColor = 0x55FF4D8D.toInt(),
            tileTop = 0xFFFF7EB3.toInt(),
            tileBottom = 0xFFE11D48.toInt(),
            tileOutline = 0xFF2A0516.toInt(),
            laneGlow = 0xFFFF2E63.toInt(),
            sparkleColor = 0xFF67E8F9.toInt(),
            washTint = 0x160516,
        )
        // Signature pastel pink sky & glossy rose tiles inspired by Magic Tiles / Magic Level 9
        PianoSong.TWINKLE_STAR -> PianoTheme(
            skyTop = 0xFFFFC1D6.toInt(),
            skyBottom = 0xFFFF9EC0.toInt(),
            cloudColor = 0x99FFF0F5.toInt(),
            tileTop = 0xFFFFB2C8.toInt(),
            tileBottom = 0xFFE63E7A.toInt(),
            tileOutline = 0xFF5A0F2E.toInt(),
            laneGlow = 0xFFFF7EB3.toInt(),
            sparkleColor = 0xFFFFF7FB.toInt(),
            washTint = 0x240C1A,
        )
        PianoSong.ODE_TO_JOY -> PianoTheme(
            skyTop = 0xFF7DD3FC.toInt(),
            skyBottom = 0xFF38BDF8.toInt(),
            cloudColor = 0x99F0F9FF.toInt(),
            tileTop = 0xFF93E2FF.toInt(),
            tileBottom = 0xFF1D6FE2.toInt(),
            tileOutline = 0xFF0E2954.toInt(),
            laneGlow = 0xFF38BDF8.toInt(),
            sparkleColor = 0xFFE0F2FE.toInt(),
            washTint = 0x091A2E,
        )
        PianoSong.FUR_ELISE -> PianoTheme(
            skyTop = 0xFFD8B4FE.toInt(),
            skyBottom = 0xFFA855F7.toInt(),
            cloudColor = 0x88FAF5FF.toInt(),
            tileTop = 0xFFE9A8FF.toInt(),
            tileBottom = 0xFF9333EA.toInt(),
            tileOutline = 0xFF3B0764.toInt(),
            laneGlow = 0xFFC084FC.toInt(),
            sparkleColor = 0xFFF5D0FE.toInt(),
            washTint = 0x1A0B2E,
        )
        PianoSong.JINGLE_BELLS -> PianoTheme(
            skyTop = 0xFF60A5FA.toInt(),
            skyBottom = 0xFF1D4ED8.toInt(),
            cloudColor = 0x88EFF6FF.toInt(),
            tileTop = 0xFFBAE6FD.toInt(),
            tileBottom = 0xFF2563EB.toInt(),
            tileOutline = 0xFF0F2454.toInt(),
            laneGlow = 0xFF93C5FD.toInt(),
            sparkleColor = 0xFFFEF08A.toInt(),
            washTint = 0x0B1836,
        )
        PianoSong.CANON_IN_D -> PianoTheme(
            skyTop = 0xFFFDA4AF.toInt(),
            skyBottom = 0xFFFB923C.toInt(),
            cloudColor = 0x88FFF1F2.toInt(),
            tileTop = 0xFFFECDD3.toInt(),
            tileBottom = 0xFFE11D48.toInt(),
            tileOutline = 0xFF4C0519.toInt(),
            laneGlow = 0xFFFB7185.toInt(),
            sparkleColor = 0xFFFFEDD5.toInt(),
            washTint = 0x29101A,
        )
        PianoSong.TURKISH_MARCH -> PianoTheme(
            skyTop = 0xFF581C87.toInt(),
            skyBottom = 0xFFBE185D.toInt(),
            cloudColor = 0x66F5D0FE.toInt(),
            tileTop = 0xFFF0ABFC.toInt(),
            tileBottom = 0xFFC026D3.toInt(),
            tileOutline = 0xFF3B0764.toInt(),
            laneGlow = 0xFFE879F9.toInt(),
            sparkleColor = 0xFF67E8F9.toInt(),
            washTint = 0x160726,
        )
        PianoSong.HUNGARIAN_DANCE -> PianoTheme(
            skyTop = 0xFFF59E0B.toInt(),
            skyBottom = 0xFFDC2626.toInt(),
            cloudColor = 0x77FEF3C7.toInt(),
            tileTop = 0xFFFDE68A.toInt(),
            tileBottom = 0xFFEA580C.toInt(),
            tileOutline = 0xFF431407.toInt(),
            laneGlow = 0xFFFBBF24.toInt(),
            sparkleColor = 0xFFFEF9C3.toInt(),
            washTint = 0x261009,
        )
        PianoSong.MOUNTAIN_KING -> PianoTheme(
            skyTop = 0xFF312E81.toInt(),
            skyBottom = 0xFF0F766E.toInt(),
            cloudColor = 0x66CCFBF1.toInt(),
            tileTop = 0xFFA5B4FC.toInt(),
            tileBottom = 0xFF4F46E5.toInt(),
            tileOutline = 0xFF1E1B4B.toInt(),
            laneGlow = 0xFF34D399.toInt(),
            sparkleColor = 0xFFA7F3D0.toInt(),
            washTint = 0x0B132B,
        )
    }

    /** Returns the full repeating score (melody notes + beat offsets) for [song]. */
    fun scoreFor(song: PianoSong): List<PianoScoreStep> = when (song) {
        PianoSong.STARLIGHT, PianoSong.RAIN_FA, PianoSong.RAIN_EN -> RAIN_SCORE
        PianoSong.GANGNAM_STYLE -> GANGNAM_STYLE_FALLBACK_SCORE
        PianoSong.ICONIC -> ICONIC_FALLBACK_SCORE
        PianoSong.NO_BATIDAO -> NO_BATIDAO_FALLBACK_SCORE
        PianoSong.TWINKLE_STAR -> TWINKLE_STAR_SCORE
        PianoSong.ODE_TO_JOY -> ODE_TO_JOY_SCORE
        PianoSong.FUR_ELISE -> FUR_ELISE_SCORE
        PianoSong.JINGLE_BELLS -> JINGLE_BELLS_SCORE
        PianoSong.CANON_IN_D -> CANON_IN_D_SCORE
        PianoSong.TURKISH_MARCH -> TURKISH_MARCH_SCORE
        PianoSong.HUNGARIAN_DANCE -> HUNGARIAN_DANCE_SCORE
        PianoSong.MOUNTAIN_KING -> MOUNTAIN_KING_SCORE
    }

    /** Total duration of one full song cycle in beats. */
    fun cycleBeats(song: PianoSong): Float {
        val steps = scoreFor(song)
        val last = steps.lastOrNull() ?: return 16f
        return last.beatOffset + maxOf(1f, last.holdBeats) + LAP_BREAK_BEATS
    }

    fun buildChart(
        track: PianoTrack,
        speedLevel: PianoSpeedLevel,
        roundDurationMs: Long,
    ): List<ScheduledPianoTile> {
        track.builtIn?.let { return buildChart(it, speedLevel, roundDurationMs) }
        val custom = track.custom ?: return emptyList()
        val spec = AudioTrackChartSpec(
            bpm = custom.bpm.coerceIn(65.0, 190.0),
            firstBeatTrackMs = custom.firstBeatTrackMs.coerceAtLeast(800.0),
            trackDurationMs = custom.durationMs.toDouble().coerceAtLeast(10_000.0),
            breaks = custom.breaks.map { it.first.toDouble()..it.last.toDouble() },
            dropSections = custom.dropSections.map { it.first.toDouble()..it.last.toDouble() },
            majorDropHitsMs = custom.majorDropHitsMs,
        )
        return buildAudioTrackChart(spec, speedLevel, roundDurationMs)
    }

    /**
     * Compiles [song] at [speedLevel] into concrete timed tiles spanning [roundDurationMs].
     * Whenever the melody completes a lap before the round ends, it smoothly enters an encore lap
     * with a gentle speed boost (just like Magic Tiles).
     */
    fun buildChart(
        song: PianoSong,
        speedLevel: PianoSpeedLevel,
        roundDurationMs: Long,
    ): List<ScheduledPianoTile> {
        audioChartSpecFor(song)?.let { spec ->
            return buildAudioTrackChart(spec, speedLevel, roundDurationMs)
        }
        val score = scoreFor(song)
        if (score.isEmpty() || roundDurationMs <= 0L) return emptyList()
        val cycleLen = cycleBeats(song)
        val baseBpm = song.baseBpm * MOTION_TEMPO_SCALE * speedLevel.speedMultiplier
        val tiles = ArrayList<ScheduledPianoTile>()
        var nextId = 1
        var lap = 1
        var lapStartMs = FIRST_TILE_LEAD_MS
        val cutoffMs = (roundDurationMs - 650L).coerceAtLeast(FIRST_TILE_LEAD_MS)

        while (lapStartMs <= cutoffMs && lap <= 8) {
            val lapSpeedFactor = 1f + (lap - 1) * LAP_SPEED_STEP
            val effectiveBpm = baseBpm * lapSpeedFactor
            val msPerBeat = 60_000.0 / effectiveBpm
            val fallMs = ((speedLevel.fallSeconds * 1000f) / lapSpeedFactor)
                .toLong()
                .coerceIn(780L, 3_200L)

            for (step in score) {
                val arriveMs = lapStartMs + (step.beatOffset * msPerBeat).toLong()
                if (arriveMs > cutoffMs) break
                val holdMs = if (speedLevel.allowHoldTiles && step.holdBeats > 0f) {
                    (step.holdBeats * msPerBeat * 0.72).toLong().coerceIn(240L, 1_450L)
                } else {
                    0L
                }
                val isFirst = nextId == 1
                tiles += ScheduledPianoTile(
                    id = nextId++,
                    lane = step.lane.coerceIn(0, 3),
                    arriveMs = arriveMs,
                    fallMs = fallMs,
                    holdMs = holdMs,
                    midiNote = step.midiNote,
                    harmonyMidi = step.harmonyMidi,
                    lap = lap,
                    isFirstTile = isFirst,
                )
                if (speedLevel.allowDoubleTiles && step.chordLane != null && step.chordLane != step.lane) {
                    tiles += ScheduledPianoTile(
                        id = nextId++,
                        lane = step.chordLane.coerceIn(0, 3),
                        arriveMs = arriveMs,
                        fallMs = fallMs,
                        holdMs = 0L,
                        midiNote = step.harmonyMidi ?: (step.midiNote - 12).coerceAtLeast(C3),
                        harmonyMidi = null,
                        lap = lap,
                    )
                }
            }
            lapStartMs += (cycleLen * msPerBeat).toLong()
            lap++
        }
        return tiles
    }

    /** Estimates total single-lap tile count at [speedLevel] for UI previews and goal pacing. */
    fun estimatedTilesIn(song: PianoSong, speedLevel: PianoSpeedLevel, durationMs: Long): Int =
        buildChart(song, speedLevel, durationMs).size

    // ---- Helper builder to author clean, ergonomic 4-lane melodies ----
    private fun melody(vararg entries: Pair<Int, Float>, startLane: Int = 0): List<PianoScoreStep> {
        val out = ArrayList<PianoScoreStep>(entries.size)
        var beat = 0f
        var prevLane = startLane
        var prevMidi = entries.firstOrNull()?.first ?: C4
        for ((index, pair) in entries.withIndex()) {
            val (midi, beats) = pair
            val lane = when {
                index == 0 -> startLane
                midi > prevMidi -> (prevLane + 1).coerceAtMost(3).let { if (it == prevLane) (prevLane - 1).coerceAtLeast(0) else it }
                midi < prevMidi -> (prevLane - 1).coerceAtLeast(0).let { if (it == prevLane) (prevLane + 1).coerceAtMost(3) else it }
                else -> when (prevLane) {
                    0 -> 1
                    1 -> 2
                    2 -> 1
                    else -> 2
                }
            }
            val hold = if (beats >= 1.75f) beats - 0.5f else 0f
            val harmony = if (index % 4 == 0) (midi - 12).coerceAtLeast(C3) else null
            val chordLane = if (index % 8 == 0 && index > 0) (if (lane <= 1) 3 else 0) else null
            out += PianoScoreStep(
                beatOffset = beat,
                lane = lane,
                midiNote = midi,
                holdBeats = hold,
                harmonyMidi = harmony,
                chordLane = chordLane,
            )
            beat += beats
            prevLane = lane
            prevMidi = midi
        }
        return out
    }

    private data class AudioTrackChartSpec(
        val bpm: Double,
        val firstBeatTrackMs: Double,
        val trackDurationMs: Double,
        val breaks: List<ClosedFloatingPointRange<Double>>,
        val dropSections: List<ClosedFloatingPointRange<Double>>,
        val majorDropHitsMs: List<Double>,
        val beatsMs: List<Int> = emptyList(),
    ) {
        fun timeAt(index: Int): Double {
            if (beatsMs.isEmpty()) return firstBeatTrackMs + index * (60_000.0 / bpm)
            return index / beatsMs.size * trackDurationMs + beatsMs[index % beatsMs.size]
        }
    }

    private fun audioChartSpecFor(song: PianoSong): AudioTrackChartSpec? = when (song) {
        PianoSong.STARLIGHT -> AudioTrackChartSpec(
            bpm = 120.0, firstBeatTrackMs = 2_015.0, trackDurationMs = 64_000.0,
            breaks = listOf(63_600.0..64_000.0),
            dropSections = listOf(16_020.0..31_520.0, 49_520.0..63_520.0),
            majorDropHitsMs = listOf(16_020.0, 49_520.0, 55_520.0, 61_520.0),
        )
        PianoSong.RAIN_FA -> AudioTrackChartSpec(
            bpm = 109.0, firstBeatTrackMs = 1_866.0, trackDurationMs = 39_633.0,
            breaks = listOf(37_000.0..39_633.0),
            dropSections = listOf(18_300.0..36_500.0),
            majorDropHitsMs = listOf(18_380.0, 27_190.0, 34_890.0),
        )
        PianoSong.RAIN_EN -> AudioTrackChartSpec(
            bpm = 106.0, firstBeatTrackMs = 1_540.0, trackDurationMs = 40_000.0,
            breaks = listOf(17_800.0..19_100.0, 35_500.0..40_000.0),
            dropSections = listOf(19_250.0..34_900.0),
            majorDropHitsMs = listOf(19_255.0, 23_880.0, 28_410.0, 32_990.0),
            // The singer stretches the lead-in. Follow the recorded piano and the returning bass.
            beatsMs = listOf(
                1540, 2120, 2655, 3205, 3765, 4370, 4920, 5465,
                6065, 6615, 7200, 7810, 8360, 8905, 9450, 10000,
                10570, 11145, 11710, 12260, 12865, 13390, 13950, 14515,
                15125, 15585, 16250, 16865, 17645, 18080, 18600, 18955,
                19255, 19910, 20400, 21050, 21540, 22175, 22750, 23310,
                23880, 24440, 25010, 25570, 26145, 26705, 27275, 27840,
                28410, 28970, 29540, 30110, 30675, 31200, 31805, 32370,
                32990, 33505, 34045, 34610, 35215, 35770, 36325, 36900,
                37455, 38020, 38590, 39160,
            ),
        )
        PianoSong.GANGNAM_STYLE -> AudioTrackChartSpec(
            bpm = 132.0,
            firstBeatTrackMs = 1_420.0,
            trackDurationMs = 249_528.0,
            breaks = listOf(
                65_950.0..67_200.0,
                147_750.0..149_000.0,
                216_500.0..220_400.0,
                246_500.0..249_528.0,
            ),
            dropSections = listOf(
                1_400.0..8_500.0,
                52_000.0..65_900.0,
                68_650.0..102_000.0,
                134_000.0..147_700.0,
                150_450.0..185_000.0,
                195_000.0..215_000.0,
                220_450.0..244_000.0,
            ),
            majorDropHitsMs = listOf(68_693.0, 150_511.0, 220_511.0),
        )
        PianoSong.NO_BATIDAO -> AudioTrackChartSpec(
            bpm = 130.0,
            firstBeatTrackMs = 1_423.0,
            trackDurationMs = 209_258.0,
            breaks = listOf(
                8_250.0..9_150.0,
                83_450.0..85_300.0,
                146_200.0..148_050.0,
            ),
            dropSections = listOf(
                9_200.0..40_000.0,
                50_000.0..83_400.0,
                85_350.0..146_150.0,
                148_100.0..209_258.0,
            ),
            majorDropHitsMs = listOf(9_269.0, 85_423.0, 148_192.0),
        )
        PianoSong.ICONIC -> AudioTrackChartSpec(
            bpm = 107.1,
            firstBeatTrackMs = 1_544.0,
            trackDurationMs = 180_407.0,
            breaks = listOf(
                2_150.0..2_750.0,
                176_500.0..180_407.0,
            ),
            dropSections = listOf(
                6_000.0..21_000.0,
                30_000.0..60_000.0,
                70_000.0..135_000.0,
                148_000.0..176_400.0,
            ),
            majorDropHitsMs = listOf(6_026.0, 50_000.0, 90_000.0, 150_000.0),
        )
        else -> null
    }

    /**
     * Beat-locked chart builder for full MP3 audio tracks.
     * Honors quiet breakdown pauses and slams drop tiles right onto measured beat peaks,
     * scaling note density, lane sweep width, chords, and fall speed across all 5 levels.
     */
    private fun buildAudioTrackChart(
        spec: AudioTrackChartSpec,
        speedLevel: PianoSpeedLevel,
        roundDurationMs: Long,
    ): List<ScheduledPianoTile> {
        if (roundDurationMs <= 0L) return emptyList()
        val beatMs = 60_000.0 / spec.bpm
        val audioSpeed = speedLevel.audioSpeed.toDouble()
        val fallMs = (speedLevel.fallSeconds * 1000f).toLong().coerceIn(850L, 3_400L)
        val cutoffGameMs = (roundDurationMs - 650L).coerceAtLeast(FIRST_TILE_LEAD_MS)

        fun isBreak(trackMs: Double): Boolean = spec.breaks.any { trackMs in it }
        fun isDropSection(trackMs: Double): Boolean = spec.dropSections.any { trackMs in it }
        fun isMajorDropHit(trackMs: Double): Boolean = spec.majorDropHitsMs.any { kotlin.math.abs(trackMs - it) < beatMs * 0.55 }

        // Rhythmic 4-lane choreography patterns: Easy stays gentle & adjacent; higher levels sweep wider.
        val easyPattern = intArrayOf(1, 2, 1, 0, 1, 2, 3, 2)
        val patterns = arrayOf(
            intArrayOf(0, 1, 2, 3, 2, 1, 0, 2),
            intArrayOf(3, 2, 1, 0, 1, 2, 3, 1),
            intArrayOf(0, 2, 1, 3, 2, 0, 3, 1),
            intArrayOf(1, 3, 2, 0, 2, 3, 1, 0),
        )
        val tiles = ArrayList<ScheduledPianoTile>(256)
        var nextId = 1
        var beatIndex = 0
        var lastLane = -1
        var easyStep = 0

        while (true) {
            val rawTrackMs = spec.timeAt(beatIndex)
            val lap = (rawTrackMs / spec.trackDurationMs).toInt() + 1
            val wrappedTrackMs = rawTrackMs % spec.trackDurationMs
            val arriveGameMs = (rawTrackMs / audioSpeed).toLong()
            if (arriveGameMs > cutoffGameMs) break

            if (!isBreak(wrappedTrackMs)) {
                val inDrop = isDropSection(wrappedTrackMs)
                val majorDrop = isMajorDropHit(wrappedTrackMs)
                val includeBeat = when (speedLevel) {
                    // Easy: relaxed downbeats every 4 beats + big drop hits
                    PianoSpeedLevel.EASY -> beatIndex % 4 == 0 || majorDrop
                    // Normal: groovy half-time groove every 2 beats
                    PianoSpeedLevel.NORMAL -> beatIndex % 2 == 0 || majorDrop
                    // Hard: every 2 beats in verses, punchy 3-of-4 beats during drops
                    PianoSpeedLevel.HARD -> if (inDrop) (beatIndex % 4 != 3 || majorDrop) else (beatIndex % 2 == 0)
                    // Expert: every single beat on drops, steady half-time in verses
                    PianoSpeedLevel.EXPERT -> if (inDrop) true else (beatIndex % 2 == 0)
                    // Master: full every-beat intensity across the whole track
                    PianoSpeedLevel.MASTER -> true
                }

                if (includeBeat) {
                    var lane = if (speedLevel == PianoSpeedLevel.EASY) {
                        easyPattern[easyStep++ % easyPattern.size]
                    } else {
                        val pattern = patterns[(beatIndex / 8) % patterns.size]
                        pattern[beatIndex % pattern.size]
                    }
                    if (lane == lastLane) {
                        lane = if (speedLevel == PianoSpeedLevel.EASY) {
                            if (lane <= 1) lane + 1 else lane - 1
                        } else {
                            (lane + 1) % 4
                        }
                    }
                    lastLane = lane

                    val holdMs = if (speedLevel.allowHoldTiles && !majorDrop && beatIndex % 8 == 6 && speedLevel != PianoSpeedLevel.MASTER) {
                        (beatMs * 1.15 / audioSpeed).toLong().coerceIn(280L, 760L)
                    } else {
                        0L
                    }
                    val isFirst = nextId == 1
                    tiles += ScheduledPianoTile(
                        id = nextId++,
                        lane = lane,
                        arriveMs = arriveGameMs,
                        fallMs = fallMs,
                        holdMs = holdMs,
                        midiNote = A4,
                        harmonyMidi = null,
                        lap = lap,
                        isFirstTile = isFirst,
                    )

                    // Double-hand chord drops on Hard, Expert & Master!
                    val chordBeat = when (speedLevel) {
                        PianoSpeedLevel.HARD -> majorDrop || (inDrop && beatIndex % 16 == 0 && beatIndex > 0)
                        PianoSpeedLevel.EXPERT -> majorDrop || (inDrop && beatIndex % 8 == 0 && beatIndex > 0)
                        PianoSpeedLevel.MASTER -> majorDrop || (inDrop && beatIndex % 4 == 0 && beatIndex > 0)
                        else -> false
                    }
                    if (speedLevel.allowDoubleTiles && chordBeat) {
                        val partnerLane = if (lane <= 1) 3 else 0
                        tiles += ScheduledPianoTile(
                            id = nextId++,
                            lane = partnerLane,
                            arriveMs = arriveGameMs,
                            fallMs = fallMs,
                            holdMs = 0L,
                            midiNote = A3,
                            harmonyMidi = null,
                            lap = lap,
                        )
                    }

                    // Extra syncopated off-beat hits on Master during high-energy drops.
                    if (speedLevel == PianoSpeedLevel.MASTER && inDrop && beatIndex % 4 == 2) {
                        val halfArriveMs = ((rawTrackMs + spec.timeAt(beatIndex + 1)) * 0.5 / audioSpeed).toLong()
                        if (halfArriveMs <= cutoffGameMs) {
                            val offLane = (lane + 2) % 4
                            lastLane = offLane
                            tiles += ScheduledPianoTile(
                                id = nextId++,
                                lane = offLane,
                                arriveMs = halfArriveMs,
                                fallMs = fallMs,
                                holdMs = 0L,
                                midiNote = E5,
                                harmonyMidi = null,
                                lap = lap,
                            )
                        }
                    }
                }
            }
            beatIndex++
        }
        return tiles
    }

    // Fallback melodic references for full-audio songs (actual gameplay uses the MP3 audio + buildAudioTrackChart).
    private val RAIN_SCORE = melody(
        D4 to 1f, Fs4 to .5f, A4 to .5f, B4 to 1f, A4 to 1f,
        G4 to .5f, E4 to .5f, A4 to 1f, D5 to 2f,
        startLane = 1,
    )

    private val GANGNAM_STYLE_FALLBACK_SCORE = melody(
        B4 to 1f, B4 to 1f, B4 to 1f, D5 to 1f,
        E5 to 1f, D5 to 1f, B4 to 1f, A4 to 1f,
        startLane = 0,
    )

    private val ICONIC_FALLBACK_SCORE = melody(
        E4 to 1f, G4 to 1f, B4 to 1f, A4 to 1f,
        E4 to 1f, G4 to 1f, D5 to 1f, B4 to 1f,
        startLane = 1,
    )

    private val NO_BATIDAO_FALLBACK_SCORE = melody(
        A4 to 1f, C5 to 1f, E5 to 1f, D5 to 1f,
        A4 to 1f, G4 to 1f, E4 to 1f, A4 to 1f,
        startLane = 0,
    )

    // 1. Twinkle Twinkle Little Star (C major)
    private val TWINKLE_STAR_SCORE = melody(
        C4 to 1f, C4 to 1f, G4 to 1f, G4 to 1f, A4 to 1f, A4 to 1f, G4 to 2f,
        F4 to 1f, F4 to 1f, E4 to 1f, E4 to 1f, D4 to 1f, D4 to 1f, C4 to 2f,
        G4 to 1f, G4 to 1f, F4 to 1f, F4 to 1f, E4 to 1f, E4 to 1f, D4 to 2f,
        G4 to 1f, G4 to 1f, F4 to 1f, F4 to 1f, E4 to 1f, E4 to 1f, D4 to 2f,
        C4 to 1f, C4 to 1f, G4 to 1f, G4 to 1f, A4 to 1f, A4 to 1f, G4 to 2f,
        F4 to 1f, F4 to 1f, E4 to 1f, E4 to 1f, D4 to 1f, D4 to 1f, C4 to 2f,
        startLane = 0,
    )

    // 2. Beethoven — Ode to Joy (C major)
    private val ODE_TO_JOY_SCORE = melody(
        E4 to 1f, E4 to 1f, F4 to 1f, G4 to 1f,
        G4 to 1f, F4 to 1f, E4 to 1f, D4 to 1f,
        C4 to 1f, C4 to 1f, D4 to 1f, E4 to 1f,
        E4 to 1.5f, D4 to 0.75f, D4 to 2f,
        E4 to 1f, E4 to 1f, F4 to 1f, G4 to 1f,
        G4 to 1f, F4 to 1f, E4 to 1f, D4 to 1f,
        C4 to 1f, C4 to 1f, D4 to 1f, E4 to 1f,
        D4 to 1.5f, C4 to 0.75f, C4 to 2f,
        D4 to 1f, D4 to 1f, E4 to 1f, C4 to 1f,
        D4 to 1f, E4 to 0.75f, F4 to 0.75f, E4 to 1f, C4 to 1f,
        D4 to 1f, E4 to 0.75f, F4 to 0.75f, E4 to 1f, D4 to 1f,
        C4 to 1f, D4 to 1f, G3 to 2f,
        startLane = 1,
    )

    // 3. Beethoven — Für Elise (A minor)
    private val FUR_ELISE_SCORE = melody(
        E5 to 0.8f, Ds5 to 0.8f, E5 to 0.8f, Ds5 to 0.8f, E5 to 0.8f, B4 to 0.8f, D5 to 0.8f, C5 to 0.8f, A4 to 1.8f,
        C4 to 0.8f, E4 to 0.8f, A4 to 0.8f, B4 to 1.8f,
        E4 to 0.8f, Gs4 to 0.8f, B4 to 0.8f, C5 to 1.8f,
        E4 to 0.8f, E5 to 0.8f, Ds5 to 0.8f, E5 to 0.8f, Ds5 to 0.8f, E5 to 0.8f, B4 to 0.8f, D5 to 0.8f, C5 to 0.8f, A4 to 1.8f,
        C4 to 0.8f, E4 to 0.8f, A4 to 0.8f, B4 to 1.8f,
        E4 to 0.8f, C5 to 0.8f, B4 to 0.8f, A4 to 2.2f,
        B4 to 0.8f, C5 to 0.8f, D5 to 0.8f, E5 to 1.6f,
        G4 to 0.8f, F5 to 0.8f, E5 to 0.8f, D5 to 1.6f,
        F4 to 0.8f, E5 to 0.8f, D5 to 0.8f, C5 to 1.6f,
        E4 to 0.8f, D5 to 0.8f, C5 to 0.8f, B4 to 2.0f,
        startLane = 2,
    )

    // 4. Jingle Bells (C major)
    private val JINGLE_BELLS_SCORE = melody(
        E4 to 1f, E4 to 1f, E4 to 2f,
        E4 to 1f, E4 to 1f, E4 to 2f,
        E4 to 1f, G4 to 1f, C4 to 1.25f, D4 to 0.75f, E4 to 2.25f,
        F4 to 1f, F4 to 1f, F4 to 1.25f, F4 to 0.75f,
        F4 to 1f, E4 to 1f, E4 to 1f, E4 to 1f,
        E4 to 1f, D4 to 1f, D4 to 1f, E4 to 1f, D4 to 1.75f, G4 to 1.75f,
        E4 to 1f, E4 to 1f, E4 to 2f,
        E4 to 1f, E4 to 1f, E4 to 2f,
        E4 to 1f, G4 to 1f, C4 to 1.25f, D4 to 0.75f, E4 to 2.25f,
        F4 to 1f, F4 to 1f, F4 to 1.25f, F4 to 0.75f,
        F4 to 1f, E4 to 1f, E4 to 1f, G4 to 1f, G4 to 1f, F4 to 1f, D4 to 1f, C4 to 2.25f,
        startLane = 1,
    )

    // 5. Pachelbel — Canon in D
    private val CANON_IN_D_SCORE = melody(
        Fs5 to 1.5f, E5 to 1.5f, D5 to 1.5f, Cs5 to 1.5f,
        B4 to 1.5f, A4 to 1.5f, B4 to 1.5f, Cs5 to 1.5f,
        D5 to 0.9f, Fs4 to 0.9f, A4 to 0.9f, G4 to 0.9f,
        Fs4 to 0.9f, D4 to 0.9f, Fs4 to 0.9f, E4 to 0.9f,
        D4 to 0.9f, B4 to 0.9f, D5 to 0.9f, A4 to 0.9f,
        G4 to 0.9f, B4 to 0.9f, A4 to 0.9f, G4 to 0.9f,
        Fs4 to 0.85f, D5 to 0.85f, E5 to 0.85f, Fs5 to 0.85f,
        G5 to 0.85f, Fs5 to 0.85f, E5 to 0.85f, D5 to 0.85f,
        Cs5 to 0.85f, D5 to 0.85f, B4 to 0.85f, A4 to 0.85f,
        B4 to 0.85f, Cs5 to 0.85f, D5 to 2.0f,
        startLane = 3,
    )

    // 6. Mozart — Turkish March (Rondo Alla Turca, A minor)
    private val TURKISH_MARCH_SCORE = melody(
        B4 to 0.75f, A4 to 0.75f, Gs4 to 0.75f, A4 to 0.75f, C5 to 1.5f,
        D5 to 0.75f, C5 to 0.75f, B4 to 0.75f, C5 to 0.75f, E5 to 1.5f,
        F5 to 0.75f, E5 to 0.75f, Ds5 to 0.75f, E5 to 0.75f,
        B4 to 0.75f, A4 to 0.75f, Gs4 to 0.75f, A4 to 0.75f,
        B4 to 0.75f, A4 to 0.75f, Gs4 to 0.75f, A4 to 0.75f, C5 to 1.5f,
        A4 to 0.85f, C5 to 0.85f, B4 to 0.85f, A4 to 0.85f, G4 to 0.85f, A4 to 0.85f, B4 to 0.85f, A4 to 0.85f,
        G4 to 0.85f, A4 to 0.85f, B4 to 0.85f, A4 to 0.85f, G4 to 0.85f, Fs4 to 0.85f, E4 to 1.8f,
        E5 to 0.9f, F5 to 0.9f, G5 to 0.9f, G5 to 0.9f, A5 to 0.8f, G5 to 0.8f, F5 to 0.8f, E5 to 0.8f, D5 to 1.6f,
        startLane = 2,
    )

    // 7. Brahms — Hungarian Dance No. 5 (G minor)
    private val HUNGARIAN_DANCE_SCORE = melody(
        D4 to 1.2f, G4 to 0.9f, As4 to 1.4f, G4 to 0.9f, Fs4 to 1.1f, G4 to 0.75f, A4 to 0.75f, G4 to 1.6f,
        D4 to 1.2f, G4 to 0.9f, As4 to 1.4f, G4 to 0.9f, Fs4 to 1.1f, G4 to 0.75f, A4 to 0.75f, D4 to 1.8f,
        D5 to 0.75f, C5 to 0.75f, As4 to 0.75f, A4 to 0.75f, G4 to 0.9f, As4 to 0.9f, D5 to 1.4f,
        C5 to 0.75f, As4 to 0.75f, A4 to 0.75f, G4 to 0.75f, Fs4 to 0.9f, A4 to 0.9f, D5 to 1.4f,
        G4 to 0.8f, A4 to 0.8f, As4 to 0.8f, C5 to 0.8f, D5 to 0.8f, C5 to 0.8f, As4 to 0.8f, A4 to 0.8f, G4 to 2.0f,
        startLane = 0,
    )

    // 8. Grieg — In the Hall of the Mountain King (B minor, iconic accelerating crescendo!)
    private val MOUNTAIN_KING_SCORE = melody(
        B3 to 0.8f, Cs5 - 12 to 0.8f, D4 to 0.8f, E4 to 0.8f, Fs4 to 0.8f, D4 to 0.8f, Fs4 to 1.4f,
        F4 to 0.8f, Cs5 - 12 to 0.8f, F4 to 1.4f, E4 to 0.8f, C4 to 0.8f, E4 to 1.4f,
        B3 to 0.8f, Cs5 - 12 to 0.8f, D4 to 0.8f, E4 to 0.8f, Fs4 to 0.8f, D4 to 0.8f, Fs4 to 0.8f, B4 to 0.8f,
        A4 to 0.8f, Fs4 to 0.8f, D4 to 0.8f, Fs4 to 0.8f, A4 to 1.8f,
        Fs4 to 0.75f, Gs4 to 0.75f, A4 to 0.75f, B4 to 0.75f, Cs5 to 0.75f, A4 to 0.75f, Cs5 to 1.2f,
        D5 to 0.75f, B4 to 0.75f, D5 to 1.2f, Cs5 to 0.75f, A4 to 0.75f, Cs5 to 1.2f,
        B4 to 0.7f, Cs5 to 0.7f, D5 to 0.7f, E5 to 0.7f, Fs5 to 0.7f, D5 to 0.7f, Fs5 to 0.7f, A5 to 0.7f,
        Fs5 to 0.7f, D5 to 0.7f, B4 to 0.7f, Fs4 to 0.7f, B4 to 1.8f,
        startLane = 0,
    )
}
