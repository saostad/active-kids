package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.i18n.tr
import com.activekids.settings.PianoSong
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack
import kotlin.math.abs

internal enum class PianoTileState { FALLING, HOLDING, HIT, MISSED }

internal enum class PianoHitGrade(
    private val enLabel: String,
    private val faLabel: String,
    val points: Int,
    val color: Int,
) {
    PERFECT("PERFECT!", "عالی!", 3, 0xFFFFE066.toInt()),
    GREAT("GREAT!", "آفرین!", 2, 0xFF7DD3FC.toInt()),
    GOOD("GOOD", "خوب", 1, 0xFFF9A8D4.toInt());

    val label: String get() = tr(enLabel, faLabel)
}

internal enum class MagicPianoEventType {
    TILE_HIT,
    HOLD_COMPLETE,
    TILE_MISSED,
    FEVER_STARTED,
    LAP_UP,
}

internal data class MagicPianoEvent(
    val type: MagicPianoEventType,
    val lane: Int = 0,
    val slot: Int = 0,
    val x: Float = 0f,
    val y: Float = 0f,
    val midiNote: Int = 60,
    val harmonyMidi: Int? = null,
    val durationMs: Int = 520,
    val grade: PianoHitGrade? = null,
    val points: Int = 0,
    val lap: Int = 1,
)

internal class PianoTile(
    val id: Int,
    val lane: Int,
    val arriveMs: Long,
    val fallMs: Long,
    val holdMs: Long,
    val midiNote: Int,
    val harmonyMidi: Int?,
    val lap: Int,
    val isFirstTile: Boolean,
) {
    var state: PianoTileState = PianoTileState.FALLING
    var holdFilledMs: Long = 0L
    var stateChangedMs: Long = 0L
    var hitGrade: PianoHitGrade? = null
    var hitBySlot: Int = 0

    val isHoldTile: Boolean get() = holdMs > 0L
    val holdProgress: Float get() = if (holdMs <= 0L) 0f else (holdFilledMs.toFloat() / holdMs).coerceIn(0f, 1f)
}

/**
 * Pure-Kotlin simulation for Magic Piano (4-lane falling piano tiles with hold notes,
 * timing grades, combo fever, lap speed-ups, and 1–2 player cooperative tapping).
 */
internal class MagicPianoLogic(
    val track: PianoTrack,
    val speedLevel: PianoSpeedLevel,
    val playerCount: Int,
    roundDurationMs: Long,
) {
    constructor(
        song: PianoSong,
        speedLevel: PianoSpeedLevel,
        playerCount: Int,
        roundDurationMs: Long,
    ) : this(PianoTrack.fromBuiltIn(song), speedLevel, playerCount, roundDurationMs)

    val chart: List<ScheduledPianoTile> = MagicPianoLibrary.buildChart(track, speedLevel, roundDurationMs)
    private var nextChartIdx = 0
    val tiles = ArrayList<PianoTile>(24)
    val events = ArrayList<MagicPianoEvent>(8)

    var timeMs: Long = 0L
        private set
    var streak: Int = 0
        private set
    var bestStreak: Int = 0
        private set
    var mistakes: Int = 0
        private set
    var currentLap: Int = 1
        private set
    var perfectCount: Int = 0
        private set
    var greatCount: Int = 0
        private set
    var goodCount: Int = 0
        private set
    var missedCount: Int = 0
        private set

    val laneHovered = BooleanArray(LANE_COUNT)
    val laneHoverSlot = IntArray(LANE_COUNT) { -1 }
    val laneFlashMs = LongArray(LANE_COUNT)
    val laneFlashMiss = BooleanArray(LANE_COUNT)

    val isFeverActive: Boolean get() = streak >= FEVER_STREAK
    val totalJudged: Int get() = perfectCount + greatCount + goodCount + missedCount
    val accuracyPercent: Int
        get() = if (totalJudged == 0) 100 else ((perfectCount * 100 + greatCount * 85 + goodCount * 65) / totalJudged).coerceIn(0, 100)

    val currentSpeedMultiplier: Float
        get() = speedLevel.speedMultiplier * (1f + (currentLap - 1) * 0.12f)

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        events.clear()
        val gained = IntArray(playerCount.coerceAtLeast(1))
        if (dtMs <= 0L) return gained

        timeMs += dtMs

        for (lane in 0 until LANE_COUNT) {
            if (laneFlashMs[lane] > 0L) {
                laneFlashMs[lane] = (laneFlashMs[lane] - dtMs).coerceAtLeast(0L)
            }
            laneHovered[lane] = false
            laneHoverSlot[lane] = -1
        }

        // Spawn tiles early enough for top-of-lane telegraphs before they enter the board.
        while (nextChartIdx < chart.size) {
            val spec = chart[nextChartIdx]
            val spawnAt = spec.arriveMs - spec.fallMs - TELEGRAPH_LEAD_MS
            if (timeMs < spawnAt) break
            tiles += PianoTile(
                id = spec.id,
                lane = spec.lane,
                arriveMs = spec.arriveMs,
                fallMs = spec.fallMs,
                holdMs = spec.holdMs,
                midiNote = spec.midiNote,
                harmonyMidi = spec.harmonyMidi,
                lap = spec.lap,
                isFirstTile = spec.isFirstTile,
            )
            if (spec.lap > currentLap) {
                currentLap = spec.lap
                events += MagicPianoEvent(
                    type = MagicPianoEventType.LAP_UP,
                    x = GameSpace.WIDTH / 2f,
                    y = 340f,
                    lap = currentLap,
                )
            }
            nextChartIdx++
        }

        // Collect all active tapping points from enrolled players (hands + lifted feet).
        val tapPoints = ArrayList<Pair<Int, Point>>(poses.size * 3)
        for ((slot, pose) in poses) {
            if (slot !in gained.indices) continue
            for (hand in pose.handPoints()) {
                tapPoints += slot to hand
            }
            // Allow playful kicks above floor level without resting feet triggering bottom keys.
            for (foot in pose.footPoints()) {
                if (foot.y < HIT_LINE_Y + 85f) {
                    tapPoints += slot to foot
                }
            }
        }

        // Track live lane hover highlights for instant piano-key visual feedback.
        for ((slot, pt) in tapPoints) {
            val lane = laneForX(pt.x)
            if (lane != null && pt.y in (HIT_LINE_Y - 310f)..(KEY_BOTTOM_Y + 60f)) {
                laneHovered[lane] = true
                laneHoverSlot[lane] = slot
            }
        }

        val winScale = speedLevel.hitWindowScale
        val tapZoneTop = HIT_LINE_Y - 245f * winScale
        val tapZoneBottom = HIT_LINE_Y + 165f * winScale
        val padX = HIT_PAD_X * winScale
        val padY = HIT_PAD_Y * winScale

        // Process active falling tiles per lane (lowest / earliest-arriving tile first).
        for (lane in 0 until LANE_COUNT) {
            val laneLeft = laneLeftX(lane)
            val laneRight = laneLeft + LANE_WIDTH
            val candidate = tiles
                .filter { it.lane == lane && it.state == PianoTileState.FALLING }
                .minByOrNull { it.arriveMs }

            if (candidate != null) {
                val top = tileTopY(candidate)
                val bottom = tileBottomY(candidate)
                val inTapZone = bottom >= tapZoneTop && top <= tapZoneBottom
                if (inTapZone) {
                    val hitter = tapPoints.firstOrNull { (_, pt) ->
                        pt.x in (laneLeft - padX)..(laneRight + padX) &&
                            pt.y in (top - padY)..(bottom + padY)
                    }
                    if (hitter != null) {
                        val slot = hitter.first
                        val headY = tileHeadY(candidate)
                        val dist = abs(headY - HIT_LINE_Y)
                        val grade = when {
                            dist <= PERFECT_WINDOW_PX * winScale -> PianoHitGrade.PERFECT
                            dist <= GREAT_WINDOW_PX * winScale -> PianoHitGrade.GREAT
                            else -> PianoHitGrade.GOOD
                        }
                        val wasFever = isFeverActive
                        streak++
                        if (streak > bestStreak) bestStreak = streak
                        when (grade) {
                            PianoHitGrade.PERFECT -> perfectCount++
                            PianoHitGrade.GREAT -> greatCount++
                            PianoHitGrade.GOOD -> goodCount++
                        }
                        val pts = grade.points * if (isFeverActive) 2 else 1
                        gained[slot] += pts
                        candidate.hitGrade = grade
                        candidate.hitBySlot = slot
                        candidate.stateChangedMs = timeMs
                        candidate.state = if (candidate.isHoldTile) PianoTileState.HOLDING else PianoTileState.HIT
                        laneFlashMs[lane] = LANE_FLASH_MS
                        laneFlashMiss[lane] = false

                        val cx = laneCenterX(lane)
                        val noteDur = if (candidate.isHoldTile) {
                            (candidate.holdMs + 340L).toInt().coerceIn(550, 1_300)
                        } else {
                            520
                        }
                        events += MagicPianoEvent(
                            type = MagicPianoEventType.TILE_HIT,
                            lane = lane,
                            slot = slot,
                            x = cx,
                            y = headY.coerceIn(260f, HIT_LINE_Y + 40f),
                            midiNote = candidate.midiNote,
                            harmonyMidi = candidate.harmonyMidi,
                            durationMs = noteDur,
                            grade = grade,
                            points = pts,
                        )
                        if (!wasFever && isFeverActive) {
                            events += MagicPianoEvent(
                                type = MagicPianoEventType.FEVER_STARTED,
                                x = GameSpace.WIDTH / 2f,
                                y = 310f,
                            )
                        }
                    }
                }
            }
        }

        // Advance active hold tiles and detect missed falling tiles.
        val missCutoffY = HIT_LINE_Y + 160f * winScale
        for (tile in tiles) {
            when (tile.state) {
                PianoTileState.HOLDING -> {
                    val laneLeft = laneLeftX(tile.lane)
                    val laneRight = laneLeft + LANE_WIDTH
                    val top = tileTopY(tile)
                    val bottom = tileBottomY(tile)
                    val holding = tapPoints.any { (_, pt) ->
                        pt.x in (laneLeft - HOLD_PAD_X)..(laneRight + HOLD_PAD_X) &&
                            pt.y in (top - 80f)..(bottom + 90f)
                    }
                    if (holding) {
                        tile.holdFilledMs = (tile.holdFilledMs + dtMs).coerceAtMost(tile.holdMs)
                        laneFlashMs[tile.lane] = LANE_FLASH_MS / 2
                        laneFlashMiss[tile.lane] = false
                        if (tile.holdProgress >= 0.85f) {
                            val bonus = if (isFeverActive) 4 else 2
                            gained[tile.hitBySlot.coerceIn(gained.indices)] += bonus
                            tile.state = PianoTileState.HIT
                            tile.stateChangedMs = timeMs
                            events += MagicPianoEvent(
                                type = MagicPianoEventType.HOLD_COMPLETE,
                                lane = tile.lane,
                                slot = tile.hitBySlot,
                                x = laneCenterX(tile.lane),
                                y = HIT_LINE_Y - 40f,
                                points = bonus,
                            )
                        }
                    } else if (top > HIT_LINE_Y + 90f) {
                        tile.state = PianoTileState.HIT
                        tile.stateChangedMs = timeMs
                    }
                }
                PianoTileState.FALLING -> {
                    if (tileTopY(tile) > missCutoffY) {
                        tile.state = PianoTileState.MISSED
                        tile.stateChangedMs = timeMs
                        streak = 0
                        mistakes++
                        missedCount++
                        laneFlashMs[tile.lane] = MISS_FLASH_MS
                        laneFlashMiss[tile.lane] = true
                        events += MagicPianoEvent(
                            type = MagicPianoEventType.TILE_MISSED,
                            lane = tile.lane,
                            x = laneCenterX(tile.lane),
                            y = HIT_LINE_Y,
                        )
                    }
                }
                PianoTileState.HIT, PianoTileState.MISSED -> Unit
            }
        }

        // Prune finished tiles after their brief visual flash completes.
        tiles.removeAll { tile ->
            when (tile.state) {
                PianoTileState.HIT -> timeMs - tile.stateChangedMs > HIT_FADE_MS
                PianoTileState.MISSED -> timeMs - tile.stateChangedMs > MISS_FADE_MS
                PianoTileState.FALLING, PianoTileState.HOLDING -> false
            }
        }

        return gained
    }

    /** Vertical center of the tile's main head (crosses [HIT_LINE_Y] at `tile.arriveMs`). */
    fun tileHeadY(tile: PianoTile): Float {
        val pxPerMs = TRAVEL_DISTANCE / tile.fallMs.coerceAtLeast(1L).toFloat()
        return HIT_LINE_Y - (tile.arriveMs - timeMs) * pxPerMs
    }

    /** Total visual height of [tile], extending upward for hold notes. */
    fun tileHeight(tile: PianoTile): Float {
        if (!tile.isHoldTile) return BASE_TILE_HEIGHT
        val pxPerMs = TRAVEL_DISTANCE / tile.fallMs.coerceAtLeast(1L).toFloat()
        return (BASE_TILE_HEIGHT + tile.holdMs * pxPerMs).coerceAtMost(MAX_HOLD_HEIGHT)
    }

    fun tileBottomY(tile: PianoTile): Float = tileHeadY(tile) + BASE_TILE_HEIGHT * 0.45f

    fun tileTopY(tile: PianoTile): Float = tileBottomY(tile) - tileHeight(tile)

    /** True while [tile] hasn't entered the top of the screen yet and should show a lane telegraph. */
    fun isTelegraphing(tile: PianoTile): Boolean =
        tile.state == PianoTileState.FALLING && tileBottomY(tile) < 12f && tileBottomY(tile) > -420f

    /** Normalized fade-out progress (0 = fresh, 1 = gone) for HIT / MISSED tiles. */
    fun fadeProgress(tile: PianoTile): Float {
        val dur = if (tile.state == PianoTileState.MISSED) MISS_FADE_MS else HIT_FADE_MS
        return ((timeMs - tile.stateChangedMs).toFloat() / dur).coerceIn(0f, 1f)
    }

    companion object {
        const val LANE_COUNT = 4
        const val BOARD_LEFT = 460f
        const val BOARD_RIGHT = 1460f
        const val BOARD_WIDTH = BOARD_RIGHT - BOARD_LEFT
        const val LANE_WIDTH = BOARD_WIDTH / LANE_COUNT
        const val TILE_MARGIN_X = 14f

        const val SPAWN_Y = -20f
        const val HIT_LINE_Y = 770f
        const val KEY_BOTTOM_Y = 935f
        const val TRAVEL_DISTANCE = HIT_LINE_Y - SPAWN_Y

        const val BASE_TILE_HEIGHT = 230f
        const val MAX_HOLD_HEIGHT = 540f

        const val FEVER_STREAK = 10
        const val PERFECT_WINDOW_PX = 105f
        const val GREAT_WINDOW_PX = 185f

        private const val HIT_PAD_X = 42f
        private const val HIT_PAD_Y = 62f
        private const val HOLD_PAD_X = 56f
        private const val TELEGRAPH_LEAD_MS = 480L
        private const val LANE_FLASH_MS = 230L
        private const val MISS_FLASH_MS = 320L
        private const val HIT_FADE_MS = 240L
        private const val MISS_FADE_MS = 320L

        fun laneLeftX(lane: Int): Float = BOARD_LEFT + lane * LANE_WIDTH
        fun laneCenterX(lane: Int): Float = BOARD_LEFT + (lane + 0.5f) * LANE_WIDTH

        fun laneForX(x: Float): Int? {
            if (x < BOARD_LEFT - HIT_PAD_X || x > BOARD_RIGHT + HIT_PAD_X) return null
            return ((x - BOARD_LEFT) / LANE_WIDTH).toInt().coerceIn(0, LANE_COUNT - 1)
        }
    }
}
