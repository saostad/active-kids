package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.game.StarRating
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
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
    CALL_NOTE,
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
    var limb: Int = -1
    var pressedAt: Long? = null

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
    windowMs: Int = AppSettings().pianoWindowMs,
    echoNotes: Int = 0,
    mirrorKeys: Boolean = false,
) {
    constructor(
        song: PianoSong,
        speedLevel: PianoSpeedLevel,
        playerCount: Int,
        roundDurationMs: Long,
    ) : this(PianoTrack.fromBuiltIn(song), speedLevel, playerCount, roundDurationMs)

    // Mirror the score before constructing the call-and-response prompts. Preserve the note,
    // chord, duration and backing track clock. Duet lanes stay on each player's own side.
    private val echo = PianoEcho(MagicPianoLibrary.buildChart(track, speedLevel, roundDurationMs).let { notes ->
        if (!mirrorKeys) notes else notes.map { it.copy(lane = it.lane xor if (playerCount == 1) 3 else 1) }
    }, echoNotes)
    val chart: List<ScheduledPianoTile> = echo.responses
    val echoEnabled get() = echo.calls.isNotEmpty()
    val listening get() = echo.listening(timeMs)
    val demoLane get() = echo.activeLane(timeMs)
    private var nextCall = 0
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
    val notesPlayed get() = perfectCount + greatCount + goodCount
    val totalJudged: Int get() = notesPlayed + missedCount
    val accuracyPercent: Int
        get() = if (totalJudged == 0) 100 else ((perfectCount * 100 + greatCount * 85 + goodCount * 65) / totalJudged).coerceIn(0, 100)

    val currentSpeedMultiplier: Float
        get() = speedLevel.speedMultiplier * (1f + (currentLap - 1) * 0.12f)

    private val window = (windowMs * speedLevel.hitWindowScale).toLong()
    private val fingers = IntArray(playerCount * LIMBS) { UNKNOWN }
    private val keyDown = IntArray(LANE_COUNT)
    private var leftPlayer: Int? = null
    fun owner(lane: Int): Int? = leftPlayer?.let { if (lane < 2) it else 1 - it }

    /** One press per real entry. Do not create a press when a player or hidden limb reappears. */
    private fun readKeys(poses: Map<Int, MotionPose>) {
        leftPlayer = if (0 in poses && 1 in poses && playerCount == 2) {
            leftPlayer ?: if (poses.getValue(0).hipCenter.x <= poses.getValue(1).hipCenter.x) 0 else 1
        } else null
        keyDown.fill(-1)
        for (id in fingers.indices) {
            val slot = id / LIMBS
            val pose = poses[slot]
            val pt = when (id % LIMBS) {
                0 -> pose?.left?.hand
                1 -> pose?.right?.hand
                2 -> pose?.leftLeg?.let { it.foot ?: it.ankle }
                else -> pose?.rightLeg?.let { it.foot ?: it.ankle }
            }
            val previous = fingers[id]
            if (pt == null) {
                fingers[id] = UNKNOWN
                continue
            }
            val foot = id % LIMBS >= 2
            val lane = laneForX(pt.x)
            val inPlay = lane != null && (owner(lane) == null || owner(lane) == slot)
            val down = inPlay && pt.y >= HIT_LINE_Y - BASE_TILE_HEIGHT * .38f &&
                pt.y <= if (foot) HIT_LINE_Y + 85f else KEY_BOTTOM_Y
            fingers[id] = if (down) checkNotNull(lane) else -1
            if (lane == null || !inPlay) continue
            if (down) {
                laneHovered[lane] = true
                laneHoverSlot[lane] = slot
                if (previous != UNKNOWN && previous != lane && keyDown[lane] == -1) keyDown[lane] = id
            }
        }
    }

    private fun miss(tile: PianoTile) {
        tile.state = PianoTileState.MISSED
        tile.stateChangedMs = timeMs
        streak = 0
        mistakes++
        missedCount++
        laneFlashMs[tile.lane] = MISS_FLASH_MS
        laneFlashMiss[tile.lane] = true
        events += MagicPianoEvent(MagicPianoEventType.TILE_MISSED, lane = tile.lane,
            x = laneCenterX(tile.lane), y = HIT_LINE_Y)
    }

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

        while (nextCall < echo.calls.size && echo.calls[nextCall].arriveMs <= timeMs) {
            val note = echo.calls[nextCall++]
            laneFlashMs[note.lane] = LANE_FLASH_MS
            laneFlashMiss[note.lane] = false
            events += MagicPianoEvent(MagicPianoEventType.CALL_NOTE, lane = note.lane, midiNote = note.midiNote,
                harmonyMidi = note.harmonyMidi, durationMs = if (note.holdMs > 0) note.holdMs.toInt() else LANE_FLASH_MS.toInt())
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

        readKeys(poses)
        // A long tail is visual duration, never extra time to tap the head.
        for (tile in tiles) {
            if (tile.state != PianoTileState.FALLING) continue
            if (tile.pressedAt != null && tile.hitBySlot !in poses) tile.pressedAt = null
            if (tile.pressedAt == null && timeMs > tile.arriveMs + window) miss(tile)
        }
        for (lane in 0 until LANE_COUNT) {
            val candidate = tiles.firstOrNull { it.lane == lane && it.state == PianoTileState.FALLING } ?: continue
            val finger = keyDown[lane]
            if (candidate.pressedAt == null && finger >= 0 && abs(timeMs - candidate.arriveMs) <= window) {
                candidate.pressedAt = timeMs
                candidate.limb = finger
                candidate.hitBySlot = finger / LIMBS
            }
            // Show the key depression immediately. Quantise a slightly early note to the music.
            val pressed = candidate.pressedAt ?: continue
            if (timeMs < candidate.arriveMs) continue
            val slot = candidate.hitBySlot
            val headY = tileHeadY(candidate)
            val dist = abs(pressed - candidate.arriveMs)
            val grade = when {
                dist <= window / 3 -> PianoHitGrade.PERFECT
                dist <= window * 2 / 3 -> PianoHitGrade.GREAT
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

        for (tile in tiles) {
            if (tile.state != PianoTileState.HOLDING) continue
            val end = tile.arriveMs + tile.holdMs
            val start = maxOf(timeMs - dtMs, tile.stateChangedMs)
            val held = fingers.getOrNull(tile.limb) == tile.lane
            if (held) {
                tile.holdFilledMs += (minOf(timeMs, end) - start).coerceAtLeast(0L)
                laneFlashMs[tile.lane] = LANE_FLASH_MS / 2
                laneFlashMiss[tile.lane] = false
            }
            if (tile.holdProgress >= .85f || timeMs >= end || tile.hitBySlot !in poses) {
                if (tile.holdProgress >= .85f) {
                    val bonus = if (isFeverActive) 4 else 2
                    gained[tile.hitBySlot] += bonus
                    events += MagicPianoEvent(MagicPianoEventType.HOLD_COMPLETE, lane = tile.lane,
                        slot = tile.hitBySlot, x = laneCenterX(tile.lane), y = HIT_LINE_Y - 40f, points = bonus)
                }
                tile.state = PianoTileState.HIT
                tile.stateChangedMs = timeMs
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

    /** Even a short, sparse song should have enough playable notes to earn its last star. */
    fun noteTarget(requested: Int): Int {
        val available = chart.size
        return (minOf(requested, available) downTo 1).firstOrNull {
            StarRating.compute(available, it, true) == 3
        } ?: 1
    }

    fun accompanimentPosition(leadMs: Int): Long =
        track.audioStartOffsetMs + ((timeMs - leadMs).coerceAtLeast(0L) * speedLevel.audioSpeed).toLong()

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
        private const val LIMBS = 4
        private const val UNKNOWN = -2

        private const val HIT_PAD_X = 42f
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
