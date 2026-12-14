package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.audio.VoiceCue
import com.activekids.game.ArcadeArt
import com.activekids.game.DisplayFont
import com.activekids.game.Game
import com.activekids.game.HintBudget
import com.activekids.game.GameEffects
import com.activekids.game.GameKind
import com.activekids.game.GameProgressRepository
import com.activekids.game.GameSpace
import com.activekids.game.GameSummary
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.RoundOutcomeRecord
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal enum class TaekwondoStage { DEMO, PRACTICE, MOVE_MASTERED, BOARD_BREAK, COMPLETE }

internal sealed interface TaekwondoEvent {
    data object ENTER_PRACTICE : TaekwondoEvent
    data class REP_SCORED(
        val slot: Int,
        val side: Int,
        val moveReps: Int,
        val totalReps: Int,
        val power: TaekwondoStrikePower = TaekwondoStrikePower.CLEAN,
    ) : TaekwondoEvent

    data class MOVE_MASTERED(val move: TaekwondoMove) : TaekwondoEvent
    data class MOVE_SKIPPED(val move: TaekwondoMove) : TaekwondoEvent
    data class ENTER_BOARD_BREAK(val move: TaekwondoMove) : TaekwondoEvent
    data class BOARD_BROKEN(val slot: Int, val side: Int, val power: TaekwondoStrikePower) : TaekwondoEvent
    data object SESSION_COMPLETE : TaekwondoEvent
}

internal class TaekwondoDojoLogic(
    private val curriculum: List<TaekwondoMove>,
    val repsPerMove: Int,
    private val stanceHoldMs: Long,
    private val demoMs: Long,
    private val maxPracticeMs: Long,
    private val tolerance: Float,
    playerCount: Int,
    private val enableBoardBreak: Boolean = true,
) {
    var moveIndex = 0
        private set
    var stage = TaekwondoStage.DEMO
        private set
    var stageElapsedMs = 0L
        private set
    var sessionElapsedMs = 0L
        private set

    val moveReps = IntArray(playerCount.coerceAtLeast(1))
    val totalStrikes = IntArray(playerCount.coerceAtLeast(1))
    val powerScore = IntArray(playerCount.coerceAtLeast(1))
    val streak = IntArray(playerCount.coerceAtLeast(1))
    val stanceHoldProgressMs = FloatArray(playerCount.coerceAtLeast(1))
    private val masteredMask = BooleanArray(curriculum.size.coerceAtLeast(1))
    var masteredMoves = 0
        private set

    var boardBroken = false
        private set
    var boardShatterElapsedMs = 0L
        private set
    var boardTargetSide = 1
        private set
    var boardBrokenSide = 1
        private set
    var boardBreakerSlot = 0
        private set
    private var boardBreakCompleted = false

    var lastPower = TaekwondoStrikePower.CLEAN
        private set
    var lastPowerElapsedMs = 9999L
        private set

    val boardBreakMove: TaekwondoMove = curriculum.lastOrNull { it.category == TaekwondoCategory.KICK }
        ?: curriculum.lastOrNull { it.category == TaekwondoCategory.STRIKE }
        ?: TaekwondoMove.MIDDLE_PUNCH

    private val detectors = Array(playerCount.coerceAtLeast(1)) { TaekwondoMoveDetector(curriculum.first()) }
    val lastUpdates = arrayOfNulls<TaekwondoTrackUpdate>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<TaekwondoEvent>()

    val currentMove: TaekwondoMove
        get() = if (stage == TaekwondoStage.BOARD_BREAK) {
            boardBreakMove
        } else {
            curriculum[moveIndex.coerceIn(0, curriculum.lastIndex)]
        }

    val nextMove: TaekwondoMove?
        get() = if (stage == TaekwondoStage.BOARD_BREAK) null else curriculum.getOrNull(moveIndex + 1)

    val totalMoves: Int get() = curriculum.size
    val isComplete: Boolean get() = stage == TaekwondoStage.COMPLETE

    /** Returns true when all curriculum techniques for [tier] were completed/mastered without skips. */
    fun isBeltMastered(tier: TaekwondoBeltTier): Boolean {
        val indices = curriculum.indices.filter { curriculum[it].belt == tier }
        return indices.isNotEmpty() && indices.all { masteredMask.getOrElse(it) { false } }
    }

    /** Smoothly cycling 0..1 incoming baton wave progress for reactive BLOCK practice. */
    val blockAttackPhase: Float
        get() = (stageElapsedMs % BLOCK_WAVE_PERIOD_MS).toFloat() / BLOCK_WAVE_PERIOD_MS

    /** Syncs 3-step textual highlight monotonically (0 = Ready, 1 = Chamber, 2 = Strike) with animated coach loop. */
    val demoStepIndex: Int
        get() {
            val phase = (sessionElapsedMs % ANIM_PERIOD_MS).toFloat() / ANIM_PERIOD_MS
            return when {
                phase < 0.22f -> 0
                phase < 0.46f -> 1
                phase < 0.80f -> 2
                else -> 0
            }
        }

    val stageSecondsLeft: Int
        get() = when (stage) {
            TaekwondoStage.DEMO -> ceil(((demoMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
            TaekwondoStage.PRACTICE -> ceil(((maxPracticeMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
            TaekwondoStage.BOARD_BREAK -> ceil(((BOARD_BREAK_TIMEOUT_MS - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
            else -> 0
        }

    val approxRemainingSeconds: Int
        get() = when (stage) {
            TaekwondoStage.COMPLETE -> 0
            TaekwondoStage.BOARD_BREAK -> stageSecondsLeft
            else -> {
                val futureMoves = (curriculum.size - moveIndex - 1).coerceAtLeast(0)
                stageSecondsLeft + futureMoves * ((demoMs + maxPracticeMs / 2) / 1000L).toInt() +
                    if (enableBoardBreak) 12 else 0
            }
        }

    val demoRemainingFraction: Float
        get() = if (demoMs <= 0L) 0f else (1f - stageElapsedMs.toFloat() / demoMs).coerceIn(0f, 1f)

    fun bestMoveReps(): Int = moveReps.maxOrNull() ?: 0

    fun stanceRatio(slot: Int): Float =
        if (slot in stanceHoldProgressMs.indices && stanceHoldMs > 0L) {
            (stanceHoldProgressMs[slot] / stanceHoldMs).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun bestStanceRatio(): Float = stanceHoldProgressMs.indices.maxOfOrNull { stanceRatio(it) } ?: 0f

    fun earnedBeltTier(): TaekwondoBeltTier {
        if (curriculum.isEmpty()) return TaekwondoBeltTier.WHITE
        val ratio = masteredMoves.toFloat() / curriculum.size
        return when {
            ratio >= 0.85f -> TaekwondoBeltTier.BLACK
            ratio >= 0.72f -> TaekwondoBeltTier.RED
            ratio >= 0.56f -> TaekwondoBeltTier.BLUE
            ratio >= 0.40f -> TaekwondoBeltTier.GREEN
            ratio >= 0.24f -> TaekwondoBeltTier.YELLOW
            else -> TaekwondoBeltTier.WHITE
        }
    }

    /** Clears per-slot scoring and detector history when a player retires so recycled slots start clean. */
    fun resetSlot(slot: Int) {
        if (slot !in moveReps.indices) return
        moveReps[slot] = 0
        totalStrikes[slot] = 0
        powerScore[slot] = 0
        streak[slot] = 0
        stanceHoldProgressMs[slot] = 0f
        lastUpdates[slot] = null
        detectors[slot].reset(currentMove)
    }

    fun consumeEvents(): List<TaekwondoEvent> = events.toList().also { events.clear() }

    internal fun jumpTo(
        targetMoveIndex: Int,
        targetStage: TaekwondoStage,
        forceShattered: Boolean = false,
    ) {
        moveIndex = targetMoveIndex.coerceIn(0, curriculum.lastIndex)
        stage = targetStage
        stageElapsedMs = 0L
        if (targetStage == TaekwondoStage.BOARD_BREAK && !forceShattered) {
            sessionElapsedMs = 0L
        }
        moveReps.fill(0)
        stanceHoldProgressMs.fill(0f)
        masteredMask.fill(false)
        boardTargetSide = 1
        boardBroken = forceShattered && targetStage == TaekwondoStage.BOARD_BREAK
        boardShatterElapsedMs = if (boardBroken) 140L else 0L
        boardBrokenSide = 1
        boardBreakerSlot = 0
        boardBreakCompleted = targetStage == TaekwondoStage.COMPLETE
        detectors.forEach { it.reset(currentMove) }
        lastUpdates.fill(null)
        events.clear()

        when (targetStage) {
            TaekwondoStage.DEMO, TaekwondoStage.PRACTICE -> {
                for (i in 0 until moveIndex) masteredMask[i] = true
                masteredMoves = moveIndex
            }

            TaekwondoStage.MOVE_MASTERED -> {
                for (i in 0..moveIndex) masteredMask[i] = true
                masteredMoves = (moveIndex + 1).coerceAtMost(curriculum.size)
                moveReps[0] = repsPerMove
                if (totalStrikes[0] == 0) totalStrikes[0] = masteredMoves * repsPerMove
                if (powerScore[0] == 0) powerScore[0] = totalStrikes[0] * 140
                lastUpdates[0] = TaekwondoTrackUpdate(false, true, 1, tr("TAEKWON! Technique mastered!", "تکوان! تکنیک عالی انجام شد!"))
            }

            TaekwondoStage.BOARD_BREAK -> {
                masteredMask.fill(true)
                masteredMoves = curriculum.size
                if (forceShattered) {
                    totalStrikes[0] = (totalStrikes[0]).coerceAtLeast(1)
                    powerScore[0] = (powerScore[0]).coerceAtLeast(300)
                    lastPower = TaekwondoStrikePower.KIHAP
                    lastPowerElapsedMs = 0L
                }
            }

            TaekwondoStage.COMPLETE -> {
                masteredMask.fill(true)
                masteredMoves = curriculum.size
                totalStrikes.fill(0)
                powerScore.fill(0)
                totalStrikes[0] = curriculum.size * repsPerMove
                powerScore[0] = totalStrikes[0] * 140
            }
        }
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == TaekwondoStage.COMPLETE || dtMs <= 0L) return

        var remaining = dtMs
        while (remaining > 0L && stage != TaekwondoStage.COMPLETE) {
            val stepCap = when (stage) {
                TaekwondoStage.DEMO -> (demoMs - stageElapsedMs).coerceAtLeast(1L)
                TaekwondoStage.PRACTICE -> remaining
                TaekwondoStage.MOVE_MASTERED -> (CELEBRATE_MS - stageElapsedMs).coerceAtLeast(1L)
                TaekwondoStage.BOARD_BREAK -> if (boardBroken) {
                    (BOARD_SHATTER_MS - boardShatterElapsedMs).coerceAtLeast(1L)
                } else {
                    remaining
                }
                TaekwondoStage.COMPLETE -> 0L
            }
            val chunk = remaining.coerceAtMost(stepCap)
            remaining -= chunk
            sessionElapsedMs += chunk
            stageElapsedMs += chunk
            lastPowerElapsedMs = (lastPowerElapsedMs + chunk).coerceAtMost(10_000L)

            when (stage) {
                TaekwondoStage.DEMO -> {
                    for (slot in moveReps.indices) {
                        lastUpdates[slot] = detectors[slot].update(chunk, poses[slot], tolerance)
                    }
                    if (stageElapsedMs >= demoMs) {
                        stage = TaekwondoStage.PRACTICE
                        stageElapsedMs = 0L
                        moveReps.fill(0)
                        stanceHoldProgressMs.fill(0f)
                        detectors.forEach { it.reset(currentMove) }
                        events += TaekwondoEvent.ENTER_PRACTICE
                    }
                }

                TaekwondoStage.PRACTICE -> {
                    var completedNow = false
                    val isStance = currentMove.trackingKind == TaekwondoTrackingKind.HOLD_STANCE
                    for (slot in moveReps.indices) {
                        val update = detectors[slot].update(chunk, poses[slot], tolerance)
                        lastUpdates[slot] = update
                        if (isStance) {
                            val rate = when {
                                update.stanceAligned -> 1.0f
                                (update.formStatus?.matchedCount ?: 0) >= 3 -> 0.35f
                                else -> -0.15f
                            }
                            stanceHoldProgressMs[slot] = (stanceHoldProgressMs[slot] + chunk * rate)
                                .coerceIn(0f, stanceHoldMs.toFloat())
                            val pctReps = ((stanceHoldProgressMs[slot] / stanceHoldMs) * repsPerMove).toInt()
                            while (moveReps[slot] < pctReps && moveReps[slot] < repsPerMove) {
                                moveReps[slot]++
                                totalStrikes[slot]++
                                streak[slot]++
                                val pwr = if (update.stanceAligned) TaekwondoStrikePower.SOLID else TaekwondoStrikePower.CLEAN
                                powerScore[slot] += pwr.points
                                lastPower = pwr
                                lastPowerElapsedMs = 0L
                                events += TaekwondoEvent.REP_SCORED(slot, 0, moveReps[slot], totalStrikes[slot], pwr)
                            }
                            if (stanceHoldProgressMs[slot] >= stanceHoldMs) {
                                completedNow = true
                            }
                        } else if (update.repScored) {
                            moveReps[slot]++
                            totalStrikes[slot]++
                            streak[slot]++
                            val bonus = ((streak[slot] - 1).coerceAtMost(5)) * 20
                            powerScore[slot] += update.power.points + bonus
                            lastPower = update.power
                            lastPowerElapsedMs = 0L
                            events += TaekwondoEvent.REP_SCORED(
                                slot = slot,
                                side = update.struckSide,
                                moveReps = moveReps[slot],
                                totalReps = totalStrikes[slot],
                                power = update.power,
                            )
                            if (moveReps[slot] >= repsPerMove) {
                                completedNow = true
                            }
                        }
                    }

                    if (completedNow) {
                        if (moveIndex in masteredMask.indices) masteredMask[moveIndex] = true
                        masteredMoves++
                        stage = TaekwondoStage.MOVE_MASTERED
                        stageElapsedMs = 0L
                        events += TaekwondoEvent.MOVE_MASTERED(currentMove)
                    } else if (stageElapsedMs >= maxPracticeMs) {
                        events += TaekwondoEvent.MOVE_SKIPPED(currentMove)
                        advanceToNextMove()
                    }
                }

                TaekwondoStage.MOVE_MASTERED -> {
                    if (stageElapsedMs >= CELEBRATE_MS) {
                        advanceToNextMove()
                    }
                }

                TaekwondoStage.BOARD_BREAK -> {
                    if (!boardBroken) {
                        for (slot in moveReps.indices) {
                            val update = detectors[slot].update(chunk, poses[slot], tolerance)
                            lastUpdates[slot] = update
                            if (update.repScored) {
                                boardBroken = true
                                boardShatterElapsedMs = 0L
                                boardBreakerSlot = slot
                                // Keep shattered board anchored cleanly where the board holder held it
                                boardBrokenSide = boardTargetSide
                                totalStrikes[slot]++
                                streak[slot]++
                                powerScore[slot] += update.power.points * 2
                                lastPower = update.power
                                lastPowerElapsedMs = 0L
                                events += TaekwondoEvent.BOARD_BROKEN(slot, boardBrokenSide, update.power)
                                break
                            }
                        }
                        if (!boardBroken && stageElapsedMs >= BOARD_BREAK_TIMEOUT_MS) {
                            boardBreakCompleted = true
                            stage = TaekwondoStage.COMPLETE
                            events += TaekwondoEvent.SESSION_COMPLETE
                        }
                    } else {
                        boardShatterElapsedMs += chunk
                        if (boardShatterElapsedMs >= BOARD_SHATTER_MS) {
                            boardBreakCompleted = true
                            stage = TaekwondoStage.COMPLETE
                            events += TaekwondoEvent.SESSION_COMPLETE
                        }
                    }
                }

                TaekwondoStage.COMPLETE -> Unit
            }
        }
    }

    private fun advanceToNextMove() {
        moveReps.fill(0)
        stanceHoldProgressMs.fill(0f)
        stageElapsedMs = 0L
        if (moveIndex + 1 >= curriculum.size) {
            if (enableBoardBreak && !boardBreakCompleted) {
                stage = TaekwondoStage.BOARD_BREAK
                boardBroken = false
                boardShatterElapsedMs = 0L
                boardTargetSide = 1
                boardBrokenSide = 1
                boardBreakerSlot = 0
                detectors.forEach { it.reset(boardBreakMove) }
                lastUpdates.fill(null)
                events += TaekwondoEvent.ENTER_BOARD_BREAK(boardBreakMove)
            } else {
                stage = TaekwondoStage.COMPLETE
                events += TaekwondoEvent.SESSION_COMPLETE
            }
        } else {
            moveIndex++
            stage = TaekwondoStage.DEMO
            detectors.forEach { it.reset(currentMove) }
            lastUpdates.fill(null)
        }
    }

    companion object {
        const val ANIM_PERIOD_MS = 2400L
        const val CELEBRATE_MS = 1800L
        const val BOARD_SHATTER_MS = 2200L
        const val BOARD_BREAK_TIMEOUT_MS = 18_000L
        const val BLOCK_WAVE_PERIOD_MS = 1500L
    }
}

internal class TaekwondoDojoGame(
    settings: AppSettings,
    private val sound: SoundFx? = null,
    private val progressRepo: GameProgressRepository? = null,
    context: Context? = null,
) : Game {
    override val kind = GameKind.TAEKWONDO_DOJO

    private data class WoodSplinter(
        var x: Float,
        var y: Float,
        var vx: Float,
        var vy: Float,
        var rotDeg: Float,
        var rotVel: Float,
        val w: Float,
        val h: Float,
        val color: Int,
        var lifeMs: Long,
        val maxLifeMs: Long,
    )

    private val assets = TaekwondoDojoAssets.load(context)
    private val hints = HintBudget(settings.helperHintRepeats)
    private val curriculum = TaekwondoCurriculumPlanner.buildCurriculum(settings.taekwondoBelt)
    private val maxSlots = settings.maxPlayers.coerceAtLeast(1)
    private val logic = TaekwondoDojoLogic(
        curriculum = curriculum,
        repsPerMove = settings.taekwondoRepsPerMove.coerceIn(2, 8),
        stanceHoldMs = 3500L,
        demoMs = settings.taekwondoDemoSeconds.coerceIn(2, 10) * 1000L,
        maxPracticeMs = 30_000L,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = maxSlots,
    )

    private val countdownTotalMs = settings.countdownSeconds * 1000L
    private var countdownRemainingMs = countdownTotalMs
    private var hasStarted = false
    private var lastCountdownTick = -1
    private var lastStageTick = -1
    private var sparkleTimerMs = 0L
    private var completeElapsedMs = 0L
    private var hitStopMs = 0L
    private var outcomeRecord: RoundOutcomeRecord? = null

    private val lastPoses = mutableMapOf<Int, MotionPose>()
    private val cachedTorsoHeights = mutableMapOf<Int, Float>()
    private val missingPoseMs = mutableMapOf<Int, Long>()
    private val activeEnrolledSlots = linkedSetOf<Int>()

    private val paddleRecoil = FloatArray(maxSlots)
    private val paddleRecoilSide = IntArray(maxSlots) { 1 }
    private val paddleFlashMs = LongArray(maxSlots)
    private val blockParryMs = LongArray(maxSlots)
    private val blockParrySide = IntArray(maxSlots) { 1 }
    private val splinters = mutableListOf<WoodSplinter>()
    private var pendingShatterSplinters = false

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()

    /** 3-keyframe animated technique guide (Ready -> Chamber -> Strike -> Ready) alternating left/right. */
    internal val activeGuide: PoseGuide
        get() {
            val move = logic.currentMove
            if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) {
                return move.guideStrike
            }
            val period = TaekwondoDojoLogic.ANIM_PERIOD_MS
            val cycleIdx = (logic.sessionElapsedMs / period).toInt()
            val t = (logic.sessionElapsedMs % period).toFloat() / period
            val mirrorSide = move.alternatesSides && (cycleIdx % 2 == 1)
            val ready = move.guideReady
            val chamber = if (mirrorSide) move.guideChamber.mirrored() else move.guideChamber
            val strike = if (mirrorSide) move.guideStrike.mirrored() else move.guideStrike

            fun smooth(u: Float) = ((1f - cos(u.coerceIn(0f, 1f) * PI.toFloat())) / 2f)

            return when {
                t < 0.28f -> ready.lerp(chamber, smooth(t / 0.28f))
                t < 0.56f -> chamber.lerp(strike, smooth((t - 0.28f) / 0.28f))
                t < 0.76f -> strike
                else -> strike.lerp(ready, smooth((t - 0.76f) / 0.24f))
            }
        }

    internal fun debugJumpTo(moveName: String?, stageName: String?) {
        hasStarted = true
        countdownRemainingMs = 0L
        hitStopMs = 0L
        splinters.clear()
        val idx = moveName?.let { name ->
            curriculum.indexOfFirst { it.name.equals(name, ignoreCase = true) }.takeIf { it >= 0 }
        } ?: 0
        val shattered = stageName.equals("BOARD_SHATTERED", ignoreCase = true)
        val stage = when {
            shattered -> TaekwondoStage.BOARD_BREAK
            else -> stageName?.let { s ->
                TaekwondoStage.entries.firstOrNull { it.name.equals(s, ignoreCase = true) }
            } ?: TaekwondoStage.DEMO
        }
        logic.jumpTo(idx, stage, forceShattered = shattered)
        pendingShatterSplinters = shattered
    }

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished

    /**
     * Extracts [MotionPose] with torso resilience during sideways turns plus a dedicated ankle/foot
     * visibility floor so rapid kicks never lose foot tracking mid-chamber or snap.
     */
    private fun extractTaekwondoPose(
        player: TrackedPlayer,
        transform: FrameTransform,
        visibility: Float,
        footVisibility: Float,
    ): MotionPose? {
        val base = player.resilientMotionPose(transform, visibility, cachedTorsoHeights[player.slot]) ?: return null
        val ankleFloor = minOf(visibility, footVisibility.coerceAtLeast(0.18f))

        fun point(index: Int, minVis: Float): Point? = player.landmarks.getOrNull(index)
            ?.takeIf { it.visibility >= minVis && it.x.isFinite() && it.y.isFinite() }
            ?.let { Point(transform.mapX(it.x), transform.mapY(it.y)) }

        val rawLA = point(PoseLandmarks.LEFT_ANKLE, ankleFloor)
        val rawRA = point(PoseLandmarks.RIGHT_ANKLE, ankleFloor)
        val rawLF = point(PoseLandmarks.LEFT_FOOT_INDEX, ankleFloor) ?: rawLA
        val rawRF = point(PoseLandmarks.RIGHT_FOOT_INDEX, ankleFloor) ?: rawRA

        val leftHip = base.leftLeg?.hip ?: base.hipCenter
        val rightHip = base.rightLeg?.hip ?: base.hipCenter
        val (lAnkle, rAnkle) = pairByScreenX(rawLA, rawRA, leftHip.x, rightHip.x)
        val (lFoot, rFoot) = pairByScreenX(rawLF, rawRF, leftHip.x, rightHip.x)

        return base.copy(
            leftLeg = (base.leftLeg ?: Leg(leftHip, null, null)).copy(
                ankle = lAnkle ?: base.leftLeg?.ankle,
                foot = lFoot ?: lAnkle ?: base.leftLeg?.foot,
            ),
            rightLeg = (base.rightLeg ?: Leg(rightHip, null, null)).copy(
                ankle = rAnkle ?: base.rightLeg?.ankle,
                foot = rFoot ?: rAnkle ?: base.rightLeg?.foot,
            ),
        )
    }

    private fun pairByScreenX(a: Point?, b: Point?, leftHipX: Float, rightHipX: Float): Pair<Point?, Point?> = when {
        a != null && b != null -> if (a.x <= b.x) a to b else b to a
        else -> {
            val only = a ?: b
            when {
                only == null -> null to null
                abs(only.x - leftHipX) <= abs(only.x - rightHipX) -> only to null
                else -> null to only
            }
        }
    }

    override fun animateResults(dtMs: Long) {
        completeElapsedMs += dtMs
        fx.update(dtMs)
    }

    /** Game time for ambient particles: it only advances in [update], so it freezes on pause. */
    private var ambientClockMs = 0L

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        ambientClockMs += dtMs
        updateSplinters(dtMs)
        if (logic.isComplete) return

        for (slot in 0 until maxSlots) {
            if (paddleRecoil[slot] > 0f) {
                paddleRecoil[slot] = (paddleRecoil[slot] - dtMs / 260f).coerceAtLeast(0f)
            }
            if (paddleFlashMs[slot] > 0L) {
                paddleFlashMs[slot] = (paddleFlashMs[slot] - dtMs).coerceAtLeast(0L)
            }
            if (blockParryMs[slot] > 0L) {
                blockParryMs[slot] = (blockParryMs[slot] - dtMs).coerceAtLeast(0L)
            }
        }

        val poses = mutableMapOf<Int, MotionPose>()
        if (transform != null) {
            val currentSlots = players.mapNotNull { it.slot.takeIf { s -> s in 0 until maxSlots } }.toSet()

            // Retire departed slots cleanly and clear score so future recruits start fresh
            val departed = activeEnrolledSlots - currentSlots
            for (slot in departed) {
                activeEnrolledSlots.remove(slot)
                lastPoses.remove(slot)
                cachedTorsoHeights.remove(slot)
                missingPoseMs.remove(slot)
                logic.resetSlot(slot)
            }

            for (p in players) {
                val slot = p.slot
                if (slot !in 0 until maxSlots) continue
                activeEnrolledSlots += slot
                val extracted = extractTaekwondoPose(p, transform, settings.landmarkVisibility, settings.horseFootVisibility)
                if (extracted != null) {
                    cachedTorsoHeights[slot] = extracted.torsoHeight
                    missingPoseMs[slot] = 0L
                    lastPoses[slot] = extracted
                    poses[slot] = extracted
                } else {
                    val miss = (missingPoseMs[slot] ?: 0L) + dtMs
                    missingPoseMs[slot] = miss
                    if (miss <= POSE_GRACE_MS) {
                        lastPoses[slot]?.let { poses[slot] = it }
                    } else {
                        lastPoses.remove(slot)
                    }
                }
            }
        }

        if (pendingShatterSplinters) {
            val slot = logic.boardBreakerSlot
            val (bx, by) = targetCoords(lastPoses[slot] ?: lastPoses.values.firstOrNull(), slot, logic.boardBrokenSide, logic.boardBreakMove)
            spawnSplinters(bx, by, logic.boardBrokenSide)
            pendingShatterSplinters = false
        }

        if (!hasStarted) {
            if (poses.isEmpty()) return
            if (countdownRemainingMs > 0L) {
                countdownRemainingMs = (countdownRemainingMs - dtMs).coerceAtLeast(0L)
                val sec = ceil(countdownRemainingMs / 1000.0).toInt()
                if (sec > 0 && sec != lastCountdownTick) {
                    if (settings.soundOn) sound?.play(SoundFx.Sfx.TICK)
                    VoiceCue.forCountdown(sec)?.let { sound?.speak(it, interrupt = true) }
                    lastCountdownTick = sec
                }
                if (countdownRemainingMs > 0L) return
            }
            hasStarted = true
            if (settings.soundOn) sound?.play(SoundFx.Sfx.TAEKWONDO_DRUM)
            sound?.speak(VoiceCue.TKD_WATCH, interrupt = true)
        }

        if (hitStopMs > 0L) {
            hitStopMs = (hitStopMs - dtMs).coerceAtLeast(0L)
            return
        }

        sparkleTimerMs += dtMs
        if (sparkleTimerMs >= 640L) {
            sparkleTimerMs = 0L
            val sx = 160f + ((ambientClockMs * 17) % 1600L)
            fx.ambientDrop(
                sx, 155f, ParticleStyle.SPARKLE,
                ColorUtils.setAlphaComponent(logic.currentMove.belt.color, 115),
                vx = 0f, vy = 42f, size = 9f, lifeMs = 1900L,
            )
        }

        logic.advance(dtMs, poses)

        if (logic.stage == TaekwondoStage.DEMO) {
            val secLeft = logic.stageSecondsLeft
            if (secLeft in 1..3 && secLeft != lastStageTick) {
                lastStageTick = secLeft
                if (settings.soundOn) sound?.play(SoundFx.Sfx.TICK)
            }
        } else {
            lastStageTick = -1
        }

        for (ev in logic.consumeEvents()) {
            when (ev) {
                TaekwondoEvent.ENTER_PRACTICE -> {
                    if (settings.soundOn) sound?.play(SoundFx.Sfx.GO)
                    sound?.speak(VoiceCue.TKD_YOUR_TURN, interrupt = true)
                    fx.popup(tr("SIJAK! YOUR TURN!", "شیجاک! نوبت توست!"), GameSpace.WIDTH / 2f, 182f, 0xFFFACC15.toInt(), 40f, 900L)
                }

                is TaekwondoEvent.REP_SCORED -> {
                    val move = logic.currentMove
                    if (settings.soundOn) {
                        val sfx = when {
                            ev.moveReps >= logic.repsPerMove -> SoundFx.Sfx.PERFECT
                            move.category == TaekwondoCategory.BLOCK -> SoundFx.Sfx.TAEKWONDO_BLOCK
                            else -> SoundFx.Sfx.TAEKWONDO_PADDLE
                        }
                        sound?.play(sfx)
                    }
                    if (ev.slot in 0 until maxSlots) {
                        val hitSide = if (ev.side != 0) ev.side else 1
                        if (move.category == TaekwondoCategory.BLOCK) {
                            blockParryMs[ev.slot] = 480L
                            blockParrySide[ev.slot] = hitSide
                        } else {
                            paddleRecoil[ev.slot] = 1f
                            paddleRecoilSide[ev.slot] = hitSide
                            paddleFlashMs[ev.slot] = 280L
                        }
                    }
                    if (ev.power == TaekwondoStrikePower.KIHAP) {
                        hitStopMs = 60L
                    }
                    val (burstX, burstY) = targetCoords(poses[ev.slot], ev.slot, ev.side, move)
                    val label = when {
                        ev.moveReps >= logic.repsPerMove -> tr("MASTERED!", "تسلط کامل!")
                        ev.power == TaekwondoStrikePower.KIHAP -> tr("KIHAP! +${ev.power.points}", "کی‌هاپ! +${ev.power.points}")
                        ev.power == TaekwondoStrikePower.SOLID -> tr("SOLID! +${ev.power.points}", "محکم! +${ev.power.points}")
                        ev.power == TaekwondoStrikePower.CRISP -> tr("CRISP! +${ev.power.points}", "سریع! +${ev.power.points}")
                        else -> tr("TAEKWON! +${ev.power.points}", "تکوان! +${ev.power.points}")
                    }
                    fx.popup(label, burstX, (burstY - 72f).coerceAtLeast(165f), ev.power.color, 34f, 760L)
                    fx.burst(burstX, burstY, ParticleStyle.SPARKLE, if (ev.power == TaekwondoStrikePower.KIHAP) 20 else 12, ev.power.color, 290f, 13f, 680L)
                }

                is TaekwondoEvent.MOVE_MASTERED -> {
                    if (settings.soundOn) sound?.play(SoundFx.Sfx.UNLOCK)
                    sound?.speak(VoiceCue.TKD_AWESOME, interrupt = true)
                    fx.burst(GameSpace.WIDTH / 2f, 260f, ParticleStyle.SPARKLE, 24, 0xFF4ADE80.toInt(), 360f, 15f, 950L)
                }

                is TaekwondoEvent.MOVE_SKIPPED -> {
                    if (settings.soundOn) sound?.play(SoundFx.Sfx.MOVE)
                }

                is TaekwondoEvent.ENTER_BOARD_BREAK -> {
                    if (settings.soundOn) sound?.play(SoundFx.Sfx.TAEKWONDO_DRUM)
                    sound?.speak(VoiceCue.TKD_BOARD, interrupt = true)
                    fx.popup(tr("GYEOKPA! BREAK THE BOARD!", "کیوکپا! تخته را بشکن!"), GameSpace.WIDTH / 2f, 182f, 0xFFFDE047.toInt(), 40f, 1200L)
                }

                is TaekwondoEvent.BOARD_BROKEN -> {
                    if (settings.soundOn) sound?.play(SoundFx.Sfx.TAEKWONDO_BOARD_CRACK)
                    sound?.speak(VoiceCue.TKD_AWESOME, interrupt = true)
                    hitStopMs = 75L
                    val (bx, by) = targetCoords(poses[ev.slot], ev.slot, ev.side, logic.boardBreakMove)
                    spawnSplinters(bx, by, ev.side)
                    fx.popup(tr("BOARD SHATTERED! KIHAP!", "تخته خرد شد! کی‌هاپ!"), bx, (by - 95f).coerceAtLeast(180f), 0xFFFACC15.toInt(), 42f, 1200L)
                    fx.burst(bx, by, ParticleStyle.SPARKLE, 28, 0xFFFDE047.toInt(), 420f, 16f, 1100L)
                }

                TaekwondoEvent.SESSION_COMPLETE -> {
                    val active = visiblePlayerSlots()
                    val bestStrikes = active.maxOfOrNull { logic.totalStrikes[it] } ?: 0
                    val score = logic.masteredMoves * 2 + bestStrikes + if (logic.boardBroken) 4 else 0
                    val target = (curriculum.size * 2).coerceAtLeast(2)
                    outcomeRecord = progressRepo?.recordRound(
                        kind = kind,
                        score = score,
                        target = target,
                        won = logic.masteredMoves >= (curriculum.size / 2).coerceAtLeast(1),
                        bestStreak = logic.masteredMoves,
                    )
                    fx.confettiShower(GameSpace.WIDTH, 64)
                    if (settings.soundOn) sound?.play(SoundFx.Sfx.STAR_AWARD)
                    sound?.speak(VoiceCue.TKD_COMPLETE, interrupt = true)
                }
            }
        }
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            !hasStarted && countdownRemainingMs == countdownTotalMs -> "Waiting for player"
            !hasStarted -> tr("Bow & Get Ready", "ادای احترام و آمادگی")
            logic.isComplete -> tr("${logic.earnedBeltTier().title} Complete", "${logic.earnedBeltTier().title} کامل شد")
            logic.stage == TaekwondoStage.BOARD_BREAK -> tr("Finale: Pine Board Break", "فینال: شکستن تخته چوبی")
            logic.stage == TaekwondoStage.DEMO -> tr("Watch Demo: ${logic.currentMove.title}", "نمایش مربی: ${logic.currentMove.title}")
            else -> tr("Taekwondo Practice", "تمرین تکواندو")
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = logic.approxRemainingSeconds,
            scores = logic.totalStrikes.toList(),
            statusBadge = "${logic.currentMove.belt.shortTitle} · ${logic.currentMove.koreanName}",
        )
    }

    override fun draw(canvas: Canvas) {
        if (logic.isComplete) {
            drawCompletion(canvas)
            fx.draw(canvas)
            return
        }
        if (!hasStarted) {
            if (countdownRemainingMs == countdownTotalMs) drawWaiting(canvas) else drawCountdown(canvas)
            return
        }

        val move = logic.currentMove
        val timelineBelt = if (logic.stage == TaekwondoStage.BOARD_BREAK) TaekwondoBeltTier.BLACK else move.belt
        drawDojangFrame(canvas, timelineBelt)
        drawTopHud(canvas, move)
        drawBeltTimeline(canvas, timelineBelt)

        when (logic.stage) {
            TaekwondoStage.DEMO -> {
                drawDemoCoachColumn(canvas, move)
            }

            TaekwondoStage.PRACTICE -> {
                drawLiveTargets(canvas, move)
                drawCornerCoachCard(canvas, move)
                drawRightStatusRail(canvas, move)
            }

            TaekwondoStage.MOVE_MASTERED -> {
                drawMasteredBanner(canvas, move)
                drawCornerCoachCard(canvas, move)
                drawRightStatusRail(canvas, move)
            }

            TaekwondoStage.BOARD_BREAK -> {
                drawBoardBreakArena(canvas, move)
                drawCornerCoachCard(canvas, move)
                drawRightStatusRail(canvas, move)
            }

            TaekwondoStage.COMPLETE -> Unit
        }

        drawSplinters(canvas)
        fx.draw(canvas)
    }

    /** Translucent Korean dojang perspective mat floor apron keeping feet 100% visible on camera. */
    private fun drawDojangFrame(canvas: Canvas, activeBelt: TaekwondoBeltTier) {
        ArcadeArt.drawAmbientVignette(canvas, 0x38120F1F, 0x5A0A1222, activeBelt.color)

        paint.style = Paint.Style.FILL
        paint.color = 0x4C3D2614
        canvas.drawRect(0f, 960f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)

        paint.color = 0x301E3A5F
        canvas.drawRect(310f, 966f, 960f, GameSpace.HEIGHT, paint)
        paint.color = 0x307F1D1D
        canvas.drawRect(960f, 966f, 1610f, GameSpace.HEIGHT, paint)

        strokePaint.color = 0x6CD9A05B.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawLine(0f, 960f, GameSpace.WIDTH, 960f, strokePaint)
        strokePaint.color = 0x44FDE68A
        strokePaint.strokeWidth = 2f
        canvas.drawLine(960f, 962f, 960f, GameSpace.HEIGHT, strokePaint)
    }

    private fun drawTaegeukEmblem(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        paint.style = Paint.Style.FILL
        rect.set(cx - r, cy - r, cx + r, cy + r)
        paint.color = 0xFFCD2E3A.toInt()
        canvas.drawArc(rect, 180f, 180f, true, paint)
        paint.color = 0xFF0047A0.toInt()
        canvas.drawArc(rect, 0f, 180f, true, paint)
        paint.color = 0xFFCD2E3A.toInt()
        canvas.drawCircle(cx - r * 0.5f, cy, r * 0.5f, paint)
        paint.color = 0xFF0047A0.toInt()
        canvas.drawCircle(cx + r * 0.5f, cy, r * 0.5f, paint)
        strokePaint.color = 0xCCE2E8F0.toInt()
        strokePaint.strokeWidth = 2f
        canvas.drawCircle(cx, cy, r, strokePaint)
    }

    /** Framed above GameView's center raise-hand overlay so nothing ever double-boxes. */
    private fun drawWaiting(canvas: Canvas) {
        assets.dojangBackdrop?.let { bg ->
            bitmapPaint.alpha = 140
            rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
            canvas.drawBitmap(bg, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        ArcadeArt.drawGlassPill(canvas, 320f, 64f, 1600f, 294f, 34f, 0xE4121626.toInt(), kind.accentColor, 4f)
        drawTaegeukEmblem(canvas, 412f, 146f, 34f)
        ArcadeArt.drawOutlinedText(canvas, tr("TAEKWONDO DOJO", "دوجوی تکواندو"), GameSpace.WIDTH / 2f + 12f, 166f, 66f, Color.WHITE, outlineWidth = 7f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "Stances  •  Reactive Blocks  •  Kicking Paddles  •  Pine Board Breaking",
                "ایستادن‌ها  •  دفاع‌های واکنشی  •  میت ضربه  •  شکستن تخته چوبی",
            ),
            GameSpace.WIDTH / 2f, 224f, 26f, 0xFFFDE68A.toInt(), outlineWidth = 4f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "CHARYEOT · GYEONGNYE!  Step into full view with hands & feet ready!",
                "چاریوت · کیونگ‌نه!  کامل وارد کادر شو تا دست‌ها و پاها آماده باشند!",
            ),
            GameSpace.WIDTH / 2f, 268f, 26f, 0xFFBAE6FD.toInt(), outlineWidth = 4f,
        )
    }

    private fun drawCountdown(canvas: Canvas) {
        val num = ceil(countdownRemainingMs / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((countdownRemainingMs % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        val cx = GameSpace.WIDTH / 2f
        val cy = 485f
        ArcadeArt.drawGlassPill(canvas, 540f, 52f, 1380f, 146f, 32f, 0xDE13182A.toInt(), kind.accentColor, 3.5f)
        ArcadeArt.drawOutlinedText(canvas, tr("CHARYEOT · GYEONGNYE!  BOW TO BEGIN", "چاریوت · کیونگ‌نه!  ادای احترام برای شروع"), cx, 114f, 36f, Color.WHITE, outlineWidth = 5f)

        paint.style = Paint.Style.FILL
        paint.color = 0xAA0F172A.toInt()
        canvas.drawCircle(cx, cy, 146f, paint)
        ArcadeArt.drawArcRing(canvas, cx, cy, 148f, 18f, frac, 0x4436527A, kind.accentColor)
        ArcadeArt.drawOutlinedText(canvas, num.toString(), cx, cy + 56f, 175f, 0xFFFDE68A.toInt(), outlineWidth = 10f)
        ArcadeArt.drawOutlinedText(canvas, tr("JOONBI... SIJAK!", "جونبی... شیجاک!"), cx, 710f, 40f, 0xFFBAE6FD.toInt(), outlineWidth = 5f)
    }

    private fun drawTopHud(canvas: Canvas, move: TaekwondoMove) {
        val beltColor = move.belt.color
        val cx = GameSpace.WIDTH / 2f

        val prog = when (logic.stage) {
            TaekwondoStage.BOARD_BREAK -> 1f
            TaekwondoStage.MOVE_MASTERED -> (logic.moveIndex + 1f) / logic.totalMoves.coerceAtLeast(1)
            else -> ((logic.moveIndex + 0.5f) / logic.totalMoves.coerceAtLeast(1)).coerceAtLeast(0.08f)
        }
        ArcadeArt.drawGlassPill(canvas, 24f, 14f, 496f, 94f, 26f, 0xDE131B2E.toInt(), beltColor, 3f)
        val leftLabel = if (logic.stage == TaekwondoStage.BOARD_BREAK) {
            tr("FINALE  •  BOARD BREAK", "فینال  •  شکستن تخته")
        } else {
            tr(
                "MOVE ${logic.moveIndex + 1} / ${logic.totalMoves}  •  ${move.category.label}",
                "حرکت ${logic.moveIndex + 1} از ${logic.totalMoves}  •  ${move.category.label}",
            )
        }
        ArcadeArt.drawOutlinedText(canvas, leftLabel, 48f, 49f, 22f, Color.WHITE, Paint.Align.LEFT, outlineWidth = 4f)
        shapes.bar(canvas, 46f, 64f, 426f, prog.coerceIn(0f, 1f), beltColor)

        ArcadeArt.drawGlassPill(canvas, 520f, 14f, 1400f, 94f, 26f, 0xDE131B2E.toInt(), beltColor, 3.5f)
        drawTaegeukEmblem(canvas, 566f, 54f, 22f)
        val beltTitle = if (logic.stage == TaekwondoStage.BOARD_BREAK) {
            tr("GYEOKPA  •  FINAL TEST", "کیوکپا  •  آزمون نهایی")
        } else {
            tr(
                "${move.belt.shortTitle}  •  ${move.koreanName.uppercase()}",
                "${move.belt.shortTitle}  •  ${move.koreanName}",
            )
        }
        val mainTitle = if (logic.stage == TaekwondoStage.BOARD_BREAK) {
            tr("PINE BOARD BREAK (${move.title})", "شکستن تخته (${move.title})")
        } else {
            move.title
        }
        ArcadeArt.drawOutlinedText(canvas, beltTitle, cx + 16f, 45f, 21f, beltColor, outlineWidth = 3f)
        ArcadeArt.drawOutlinedText(canvas, mainTitle, cx + 16f, 81f, 28f, Color.WHITE, outlineWidth = 4f)

        val visibleSlots = visiblePlayerSlots()
        val totalAll = visibleSlots.sumOf { logic.totalStrikes[it] }
        val totalPts = visibleSlots.sumOf { logic.powerScore[it] }
        val strikeNoun = if (totalAll == 1) "STRIKE" else "STRIKES"
        ArcadeArt.drawGlassPill(canvas, 1424f, 14f, 1896f, 94f, 26f, 0xDE131B2E.toInt(), 0xFFFACC15.toInt(), 3f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("$totalAll $strikeNoun  •  $totalPts PTS", "$totalAll ضربه  •  $totalPts امتیاز"),
            1660f, 52f, 24f, 0xFFFDE68A.toInt(), outlineWidth = 4f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("${logic.masteredMoves} / ${logic.totalMoves} MASTERED", "${logic.masteredMoves} از ${logic.totalMoves} مسلط"),
            1660f, 82f, 20f, 0xFFBAE6FD.toInt(), outlineWidth = 3f,
        )
    }

    /** 6-belt progression strip cleanly below the center HUD so bottom ankles & join overlays stay 100% open. */
    private fun drawBeltTimeline(canvas: Canvas, activeBelt: TaekwondoBeltTier) {
        val tiers = TaekwondoBeltTier.entries
        val chipW = 180f
        val gap = 10f
        val totalW = tiers.size * chipW + (tiers.size - 1) * gap
        val startX = (GameSpace.WIDTH - totalW) / 2f
        val top = 104f
        val bottom = 144f
        tiers.forEachIndexed { idx, tier ->
            val l = startX + idx * (chipW + gap)
            val r = l + chipW
            val active = tier == activeBelt
            val done = logic.isBeltMastered(tier) && !active
            val bg = when {
                active -> ColorUtils.setAlphaComponent(tier.color, 64)
                done -> 0xCC16332D.toInt()
                else -> 0xBA111D32.toInt()
            }
            val border = when {
                active -> tier.color
                done -> 0xFF4ADE80.toInt()
                else -> 0x556E87AB
            }
            val txtCol = when {
                active -> Color.WHITE
                done -> 0xFF7BF1A8.toInt()
                else -> 0xFF93B3D8.toInt()
            }
            ArcadeArt.drawGlassPill(canvas, l, top, r, bottom, 12f, bg, border, if (active) 3f else 1.5f)
            paint.style = Paint.Style.FILL
            paint.color = tier.sashColor
            canvas.drawRoundRect(l + 16f, bottom - 8f, r - 16f, bottom - 3f, 2.5f, 2.5f, paint)
            if (tier == TaekwondoBeltTier.BLACK) {
                strokePaint.color = 0xAA94A3B8.toInt()
                strokePaint.strokeWidth = 1.5f
                canvas.drawRoundRect(l + 16f, bottom - 8f, r - 16f, bottom - 3f, 2.5f, 2.5f, strokePaint)
                paint.color = 0xFFF59E0B.toInt()
                canvas.drawRect(r - 34f, bottom - 8f, r - 24f, bottom - 3f, paint)
            }
            val label = if (done) "✓ ${tier.shortTitle}" else tier.shortTitle
            ArcadeArt.drawOutlinedText(canvas, label, (l + r) / 2f, top + 25f, 15.5f, txtCol, outlineWidth = 2.5f)
        }
    }

    /** Non-blocking left column positioned cleanly below "Phone controls" and above MAX DEPTH floor zone. */
    private fun drawDemoCoachColumn(canvas: Canvas, move: TaekwondoMove) {
        val left = 24f
        val right = 446f
        val top = 188f
        val bottom = 708f
        val cx = (left + right) / 2f
        val gold = 0xFFFACC15.toInt()
        ArcadeArt.drawGlassPill(canvas, left, top, right, bottom, 30f, 0xDE10192D.toInt(), gold, 3.5f)

        ArcadeArt.drawGlassPill(canvas, cx - 148f, top + 14f, cx + 148f, top + 52f, 16f, 0xFF282012.toInt(), gold, 2f)
        ArcadeArt.drawOutlinedText(canvas, tr("WATCH COACH  •  ${logic.stageSecondsLeft}s", "تماشای مربی  •  ${logic.stageSecondsLeft} ث"), cx, top + 40f, 20f, gold, outlineWidth = 3f)

        val gx = cx
        val gy = top + 148f
        val pulse = 0.5f + 0.5f * sin(logic.sessionElapsedMs / 280f)
        strokePaint.color = ColorUtils.setAlphaComponent(gold, 130)
        strokePaint.strokeWidth = 4.5f
        canvas.drawCircle(gx, gy, 82f + pulse * 8f, strokePaint)
        strokePaint.color = ColorUtils.setAlphaComponent(move.belt.color, 95)
        canvas.drawCircle(gx, gy, 76f, strokePaint)
        // Scale 42f fits full [-1.65..+1.70] guide vertically inside 76f radius without clipping
        activeGuide.draw(canvas, shapes, gx, gy, 42f, Color.WHITE, null, logic.sessionElapsedMs / 210f)

        val stepLabel = when (logic.demoStepIndex) {
            0 -> tr("1. READY STANCE", "۱. حالت آماده")
            1 -> tr("2. CHAMBER", "۲. آماده‌سازی")
            else -> tr("3. SNAP STRIKE!", "۳. ضربه سریع!")
        }
        ArcadeArt.drawOutlinedText(canvas, stepLabel, cx, top + 252f, 20f, 0xFFFDE047.toInt(), outlineWidth = 3f)

        val steps = listOf(move.step1, move.step2, move.step3)
        val activeStep = logic.demoStepIndex
        val stepAlign = if (AppLocale.isPersian) Paint.Align.RIGHT else Paint.Align.LEFT
        val stepX = if (AppLocale.isPersian) right - 30f else left + 30f
        steps.forEachIndexed { idx, text ->
            val rTop = top + 268f + idx * 72f
            val rBottom = rTop + 64f
            val isActive = idx == activeStep
            val bg = if (isActive) 0xCC2C2314.toInt() else 0xAA162236.toInt()
            val border = if (isActive) gold else 0x555E7394
            ArcadeArt.drawGlassPill(canvas, left + 16f, rTop, right - 16f, rBottom, 14f, bg, border, if (isActive) 3f else 1.5f)
            val col = if (isActive) 0xFFFDE047.toInt() else 0xFFD9E6F7.toInt()
            drawWrappedText(canvas, "${idx + 1}. $text", stepX, rTop + 26f, right - left - 60f, 18.5f, col, lineHeight = 22f, maxLines = 2, align = stepAlign)
        }

        ArcadeArt.drawOutlinedText(canvas, tr("Shadow along on the mat!", "همراه مربی تمرین کن!"), cx, bottom - 16f, 19f, 0xFF7BF1A8.toInt(), outlineWidth = 3f)
    }

    /** Compact upper-left corner coach card cleared below "Phone controls" with full 3-line cue wrapping. */
    private fun drawCornerCoachCard(canvas: Canvas, move: TaekwondoMove) {
        val left = 24f
        val right = 340f
        val top = 188f
        val bottom = 590f
        val cx = (left + right) / 2f
        val borderColor = if (logic.stage == TaekwondoStage.BOARD_BREAK) 0xFFFACC15.toInt() else move.belt.color
        ArcadeArt.drawGlassPill(canvas, left, top, right, bottom, 28f, 0xDA10192D.toInt(), borderColor, 3f)

        ArcadeArt.drawOutlinedText(canvas, tr("COACH FORM", "فرم مربی"), cx, top + 30f, 20f, borderColor, outlineWidth = 3f)

        val gx = cx
        val gy = top + 114f
        strokePaint.color = ColorUtils.setAlphaComponent(borderColor, 95)
        strokePaint.strokeWidth = 3.5f
        canvas.drawCircle(gx, gy, 70f, strokePaint)

        val leadSlot = visiblePlayerSlots().firstOrNull() ?: 0
        val firstUpdate = logic.lastUpdates.getOrNull(leadSlot) ?: logic.lastUpdates.firstOrNull { it != null }
        val stanceStatus = if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE && logic.stage == TaekwondoStage.PRACTICE) {
            firstUpdate?.formStatus
        } else {
            null
        }
        // Scale 36f keeps all limb tips & raised block wrists cleanly inside 70f ring
        activeGuide.draw(canvas, shapes, gx, gy, 36f, Color.WHITE, stanceStatus, logic.sessionElapsedMs / 210f)

        val rawCue = when {
            logic.stage == TaekwondoStage.MOVE_MASTERED -> tr("TAEKWON! Strong Taekwondo form!", "تکوان! فرم تکواندوی عالی!")
            logic.stage == TaekwondoStage.BOARD_BREAK && !logic.boardBroken -> tr("Snap ${move.shortTitle} straight through board!", "${move.shortTitle} را مستقیم به وسط تخته بکوب!")
            logic.stage == TaekwondoStage.BOARD_BREAK -> tr("GYEOKPA! Clean board shatter!", "کیوکپا! تخته عالی شکست!")
            firstUpdate != null -> firstUpdate.cue
            else -> move.motionHint
        }
        val cueCol = when {
            logic.stage == TaekwondoStage.MOVE_MASTERED -> 0xFF4ADE80.toInt()
            logic.stage == TaekwondoStage.BOARD_BREAK && logic.boardBroken -> 0xFF4ADE80.toInt()
            firstUpdate?.stanceAligned == true || firstUpdate?.repScored == true -> 0xFF4ADE80.toInt()
            firstUpdate?.chamberReady == true -> 0xFFFDE047.toInt()
            else -> 0xFFE2E8F0.toInt()
        }
        drawWrappedText(canvas, rawCue, cx, top + 214f, right - left - 30f, 18.5f, cueCol, lineHeight = 23f, maxLines = 3, align = Paint.Align.CENTER)

        val footer = logic.nextMove?.let { tr("NEXT: ${it.shortTitle}", "بعدی: ${it.shortTitle}") }
            ?: tr("FINAL: PINE BOARD BREAK", "فینال: شکستن تخته")
        ArcadeArt.drawGlassPill(canvas, left + 16f, bottom - 52f, right - 16f, bottom - 14f, 14f, 0xCC172338.toInt(), 0x557EA6D8, 1.5f)
        ArcadeArt.drawOutlinedText(canvas, footer, cx, bottom - 26f, 18f, 0xFF93C5FD.toInt(), outlineWidth = 3f)
    }

    /** Compact upper-right corner status ring, power badge, and active enrolled player pills. */
    private fun drawRightStatusRail(canvas: Canvas, move: TaekwondoMove) {
        val left = 1604f
        val right = 1896f
        val cx = (left + right) / 2f
        val isStance = move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE
        val borderColor = when (logic.stage) {
            TaekwondoStage.MOVE_MASTERED -> 0xFF4ADE80.toInt()
            TaekwondoStage.BOARD_BREAK -> 0xFFFACC15.toInt()
            else -> move.belt.color
        }

        ArcadeArt.drawGlassPill(canvas, left, 114f, right, 372f, 28f, 0xDA10192D.toInt(), borderColor, 3f)

        val rx = cx
        val ry = 212f
        when (logic.stage) {
            TaekwondoStage.BOARD_BREAK -> {
                val frac = if (logic.boardBroken) 1f else 0.15f + 0.12f * sin(logic.sessionElapsedMs / 240f)
                ArcadeArt.drawArcRing(canvas, rx, ry, 68f, 14f, frac.coerceIn(0f, 1f), 0x55293A56, if (logic.boardBroken) 0xFF4ADE80.toInt() else 0xFFFACC15.toInt())
                val centerTxt = if (logic.boardBroken) "✓" else tr("${logic.stageSecondsLeft}s", "${logic.stageSecondsLeft} ث")
                ArcadeArt.drawOutlinedText(canvas, centerTxt, rx, ry + 10f, 40f, Color.WHITE, outlineWidth = 4f)
                ArcadeArt.drawOutlinedText(canvas, if (logic.boardBroken) tr("BROKEN", "شکست!") else tr("BOARD", "تخته"), rx, ry + 37f, 15.5f, 0xFFFDE68A.toInt(), outlineWidth = 3f)
            }

            TaekwondoStage.MOVE_MASTERED -> {
                ArcadeArt.drawArcRing(canvas, rx, ry, 68f, 14f, 1f, 0x55293A56, 0xFF4ADE80.toInt())
                ArcadeArt.drawOutlinedText(canvas, "✓", rx, ry + 12f, 52f, 0xFF4ADE80.toInt(), outlineWidth = 4f)
                ArcadeArt.drawOutlinedText(canvas, tr("DONE!", "عالی!"), rx, ry + 39f, 16f, 0xFF4ADE80.toInt(), outlineWidth = 3f)
            }

            else -> {
                val progress = if (isStance) {
                    logic.bestStanceRatio()
                } else {
                    logic.bestMoveReps().toFloat() / logic.repsPerMove.coerceAtLeast(1)
                }
                val centerTxt = if (isStance) {
                    tr("${(progress * 100f).toInt()}%", "${(progress * 100f).toInt()}٪")
                } else {
                    "${logic.bestMoveReps()}/${logic.repsPerMove}"
                }
                val subTxt = when (move.category) {
                    TaekwondoCategory.STANCE -> tr("HOLD", "نگه دار")
                    TaekwondoCategory.KICK -> tr("KICKS", "لگد")
                    TaekwondoCategory.BLOCK -> tr("BLOCKS", "دفاع")
                    else -> tr("STRIKES", "ضربه")
                }
                ArcadeArt.drawArcRing(canvas, rx, ry, 68f, 14f, progress.coerceIn(0f, 1f), 0x55293A56, borderColor)
                ArcadeArt.drawOutlinedText(canvas, centerTxt, rx, ry + 8f, 36f, Color.WHITE, outlineWidth = 4f)
                ArcadeArt.drawOutlinedText(canvas, subTxt, rx, ry + 36f, 15.5f, borderColor, outlineWidth = 3f)
            }
        }

        if (logic.lastPowerElapsedMs < 1500L) {
            ArcadeArt.drawGlassPill(canvas, left + 18f, 304f, right - 18f, 352f, 16f, 0xCC1F2937.toInt(), logic.lastPower.color, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, logic.lastPower.label, cx, 336f, 19f, logic.lastPower.color, outlineWidth = 3f)
        } else if (logic.stage == TaekwondoStage.BOARD_BREAK) {
            ArcadeArt.drawGlassPill(canvas, left + 18f, 304f, right - 18f, 352f, 16f, 0xCC1F2937.toInt(), 0xFFFACC15.toInt(), 2f)
            ArcadeArt.drawOutlinedText(canvas, tr("GYEOKPA • 1 HIT", "کیوکپا • ۱ ضربه"), cx, 336f, 19f, 0xFFFDE68A.toInt(), outlineWidth = 3f)
        } else if (isStance) {
            shapes.bar(canvas, left + 26f, 322f, right - left - 52f, logic.bestStanceRatio(), 0xFF4ADE80.toInt())
        } else {
            val earned = logic.bestMoveReps()
            val totalOrbs = logic.repsPerMove
            val orbGap = if (totalOrbs > 5) 34f else 42f
            val rowStart = cx - ((totalOrbs - 1) * orbGap) / 2f
            for (i in 0 until totalOrbs) {
                val ox = rowStart + i * orbGap
                val oy = 328f
                val done = i < earned
                paint.style = Paint.Style.FILL
                paint.color = if (done) 0xFFFACC15.toInt() else 0x881A273D.toInt()
                canvas.drawCircle(ox, oy, 14f, paint)
                strokePaint.color = if (done) 0xFFEF4444.toInt() else 0x667890B0
                strokePaint.strokeWidth = 2.5f
                canvas.drawCircle(ox, oy, 14f, strokePaint)
                if (done) ArcadeArt.drawOutlinedText(canvas, "★", ox, oy + 6f, 16f, Color.WHITE, outlineWidth = 2f)
            }
        }

        val activeSlotList = visiblePlayerSlots()
        activeSlotList.forEachIndexed { row, slot ->
            val top = 384f + row * 62f
            val bottom = top + 52f
            if (bottom > 905f) return@forEachIndexed
            val pColor = Palette.player(slot)
            val tag = AppLocale.playerTag(slot)
            val label = if (isStance && logic.stage == TaekwondoStage.PRACTICE) {
                tr("$tag  ${(logic.stanceRatio(slot) * 100f).toInt()}%", "$tag  ${(logic.stanceRatio(slot) * 100f).toInt()}٪")
            } else if (logic.stage == TaekwondoStage.BOARD_BREAK) {
                "$tag  ${logic.totalStrikes[slot]} ★"
            } else {
                "$tag  ${logic.moveReps[slot]} / ${logic.repsPerMove}"
            }
            ArcadeArt.drawGlassPill(canvas, left + 8f, top, right - 8f, bottom, 18f, 0xDC101829.toInt(), pColor, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, label, cx, top + 34f, 24f, pColor, outlineWidth = 3.5f)
        }
    }

    private fun visiblePlayerSlots(): List<Int> {
        val merged = linkedSetOf<Int>()
        merged.addAll(lastPoses.keys)
        merged.addAll(activeEnrolledSlots)
        if (merged.isEmpty()) merged += 0
        return merged.filter { it in 0 until maxSlots }.sorted()
    }

    /** Computes center-arena target coordinates calibrated to torso scale with multi-player separation. */
    private fun targetCoords(pose: MotionPose?, slot: Int, side: Int, move: TaekwondoMove): Pair<Float, Float> {
        val active = visiblePlayerSlots()
        if (pose == null) {
            val idx = active.indexOf(slot).coerceAtLeast(0)
            val fallbackX = (540f + idx * (740f / active.size.coerceAtLeast(1)) + side * 120f).coerceIn(420f, 1500f)
            return fallbackX to 520f
        }
        val effectiveSide = if (side != 0) side else 1
        val reachFactor = if (active.size >= 2) 0.86f else 1.08f
        val tx = (pose.hipCenter.x + effectiveSide * pose.torsoHeight * reachFactor).coerceIn(390f, 1520f)
        val tyRatio = if (move.trackingKind == TaekwondoTrackingKind.PUNCH_KICK_COMBO) {
            if ((logic.lastUpdates.getOrNull(slot)?.comboStage ?: 0) == 0) -0.92f else -0.32f
        } else {
            move.targetYRatio
        }
        val maxY = if (logic.stage == TaekwondoStage.BOARD_BREAK) 560f else 660f
        val ty = (pose.hipCenter.y + tyRatio * pose.torsoHeight).coerceIn(210f, maxY)
        return tx to ty
    }

    /** Renders live AR stance ghosts, kicking paddles, or reactive incoming block batons in open center space. */
    private fun drawLiveTargets(canvas: Canvas, move: TaekwondoMove) {
        val posesToRender = if (lastPoses.isNotEmpty()) lastPoses else mapOf(0 to null)
        val multiPlayer = posesToRender.size >= 2
        val pulse = 0.5f + 0.5f * sin(logic.sessionElapsedMs / 180f)

        if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) {
            posesToRender.forEach { (slot, pose) ->
                val p = pose ?: return@forEach
                val status = logic.lastUpdates.getOrNull(slot)?.formStatus
                val aligned = logic.lastUpdates.getOrNull(slot)?.stanceAligned == true
                val ringColor = if (aligned) 0xFF4ADE80.toInt() else 0xFFFACC15.toInt()
                canvas.withSave {
                    val ghostCol = if (aligned) 0x994ADE80.toInt() else 0x77FFFFFF.toInt()
                    activeGuide.draw(canvas, shapes, p.hipCenter.x, p.hipCenter.y, p.torsoHeight, ghostCol, status, logic.sessionElapsedMs / 210f)
                }
                val trackedFootY = listOfNotNull(p.leftLeg?.ankle?.y, p.rightLeg?.ankle?.y)
                    .takeIf { it.isNotEmpty() }
                    ?.average()
                    ?.toFloat()
                val footY = (trackedFootY ?: (p.hipCenter.y + p.torsoHeight * 1.70f)).coerceIn(700f, 1020f)
                rect.set(p.hipCenter.x - 135f, footY - 26f, p.hipCenter.x + 135f, footY + 26f)
                paint.style = Paint.Style.FILL
                paint.color = ColorUtils.setAlphaComponent(ringColor, 38)
                canvas.drawOval(rect, paint)
                strokePaint.color = ringColor
                strokePaint.strokeWidth = 4.5f
                canvas.drawOval(rect, strokePaint)
                val labelY = (p.shoulderCenter.y - p.torsoHeight * 0.68f).coerceIn(160f, 330f)
                ArcadeArt.drawOutlinedText(
                    canvas,
                    if (aligned) tr("SOLID STANCE!", "ایستادن عالی!") else tr("MATCH STANCE GHOST", "مطابق راهنما بایست"),
                    p.hipCenter.x,
                    labelY,
                    24f,
                    ringColor,
                    outlineWidth = 4f,
                )
            }
            return
        }

        if (move.category == TaekwondoCategory.BLOCK) {
            drawReactiveBlockBaton(canvas, move, posesToRender, pulse)
            return
        }

        // Photorealistic Double-Sided Kicking Paddles (lock struck side during recoil/flash so it never teleports)
        posesToRender.forEach { (slot, pose) ->
            val update = logic.lastUpdates.getOrNull(slot)
            val hintSide = update?.nextSideHint?.takeIf { it != 0 } ?: -1
            val recoil = if (slot in paddleRecoil.indices) paddleRecoil[slot] else 0f
            val rSide = if (slot in paddleRecoilSide.indices) paddleRecoilSide[slot] else hintSide
            val flash = if (slot in paddleFlashMs.indices) paddleFlashMs[slot] > 0L else false
            val animatingHit = flash || recoil > 0f
            val displaySide = if (animatingHit) rSide else hintSide

            val (baseX, baseY) = targetCoords(pose, slot, displaySide, move)
            val bobY = sin(logic.sessionElapsedMs / 220f + slot) * 7f
            val tx = baseX + displaySide * recoil * 52f
            val ty = baseY + bobY - recoil * 20f
            val paddleSize = if (multiPlayer) {
                (pose?.torsoHeight?.times(0.82f) ?: 168f).coerceIn(146f, 186f)
            } else {
                (pose?.torsoHeight?.times(0.98f) ?: 196f).coerceIn(168f, 232f)
            }
            val tiltDeg = (if (displaySide < 0) -14f else 14f) + displaySide * recoil * 28f

            val targetRingCol = when {
                flash -> 0xFFFFFFFF.toInt()
                update?.chamberReady == true -> 0xFF4ADE80.toInt()
                displaySide < 0 -> 0xFFEF4444.toInt()
                else -> 0xFF38BDF8.toInt()
            }

            paint.style = Paint.Style.FILL
            paint.color = ColorUtils.setAlphaComponent(targetRingCol, if (flash) 140 else 58)
            canvas.drawCircle(tx, ty, paddleSize * 0.44f + pulse * 8f, paint)
            strokePaint.color = ColorUtils.setAlphaComponent(targetRingCol, 220)
            strokePaint.strokeWidth = if (flash) 7f else 4f
            canvas.drawCircle(tx, ty, paddleSize * 0.48f + pulse * 6f, strokePaint)

            val paddleBmp = if (displaySide < 0) assets.paddleRed else assets.paddleBlue
            if (paddleBmp != null) {
                canvas.withSave {
                    translate(tx, ty)
                    rotate(tiltDeg)
                    rect.set(-paddleSize * 0.56f, -paddleSize * 0.56f, paddleSize * 0.56f, paddleSize * 0.56f)
                    drawBitmap(paddleBmp, null, rect, bitmapPaint)
                }
            } else {
                paint.style = Paint.Style.FILL
                paint.color = targetRingCol
                canvas.drawCircle(tx, ty, 52f, paint)
            }

            val prompt = when {
                flash -> tr("CLEAN SNAP!", "ضربه عالی!")
                move.trackingKind == TaekwondoTrackingKind.PUNCH_KICK_COMBO && update?.comboStage == 1 -> tr("2. SIDE KICK!", "۲. لگد پهلو!")
                move.trackingKind == TaekwondoTrackingKind.PUNCH_KICK_COMBO -> tr("1. PUNCH PAD!", "۱. مشت به میت!")
                displaySide < 0 -> if (move.category == TaekwondoCategory.KICK) tr("LEFT KICK!", "لگد چپ!") else tr("LEFT STRIKE!", "ضربه چپ!")
                else -> if (move.category == TaekwondoCategory.KICK) tr("RIGHT KICK!", "لگد راست!") else tr("RIGHT STRIKE!", "ضربه راست!")
            }
            val promptY = (ty - paddleSize * 0.56f - 14f).coerceAtLeast(164f)
            ArcadeArt.drawOutlinedText(canvas, prompt, tx, promptY, 22f, 0xFFFDE68A.toInt(), outlineWidth = 4f)
        }
    }

    /** Reactive incoming sparring baton keeping parry side locked so deflection animates smoothly out from contact. */
    private fun drawReactiveBlockBaton(
        canvas: Canvas,
        move: TaekwondoMove,
        posesToRender: Map<Int, MotionPose?>,
        pulse: Float,
    ) {
        val wave = logic.blockAttackPhase
        val approach = (wave / 0.85f).coerceIn(0f, 1f)

        posesToRender.forEach { (slot, pose) ->
            val update = logic.lastUpdates.getOrNull(slot)
            val hintSide = update?.nextSideHint?.takeIf { it != 0 } ?: -1
            val parrying = slot in blockParryMs.indices && blockParryMs[slot] > 0L
            val displaySide = if (parrying && slot in blockParrySide.indices) blockParrySide[slot] else hintSide
            val (destX, destY) = targetCoords(pose, slot, displaySide, move)

            val (startX, startY, arrowText, baseAngle) = when (move.trackingKind) {
                TaekwondoTrackingKind.ALT_HIGH_BLOCK -> Quad(
                    destX + displaySide * 130f,
                    (destY - 210f).coerceAtLeast(162f),
                    tr("BLOCK UP ↑", "دفاع بالا ↑"),
                    if (displaySide < 0) 32f else -32f,
                )
                TaekwondoTrackingKind.ALT_LOW_BLOCK -> Quad(
                    destX + displaySide * 190f,
                    (destY - 110f).coerceAtLeast(240f),
                    tr("SWEEP LOW ↓", "دفاع پایین ↓"),
                    if (displaySide < 0) -25f else 25f,
                )
                else -> Quad(
                    destX + displaySide * 220f,
                    destY,
                    if (displaySide < 0) tr("PARRY ←", "دفاع ←") else tr("PARRY →", "دفاع →"),
                    if (displaySide < 0) 6f else -6f,
                )
            }

            val parryProgress = if (parrying) (1f - blockParryMs[slot] / 480f).coerceIn(0f, 1f) else 0f
            val bx = if (parrying) destX + displaySide * (parryProgress * 220f) else startX + (destX - startX) * approach
            val by = if (parrying) destY - parryProgress * 120f else startY + (destY - startY) * approach
            val rot = if (parrying) baseAngle + displaySide * (parryProgress * 80f) else baseAngle
            val batonSize = (pose?.torsoHeight?.times(0.95f) ?: 190f).coerceIn(160f, 220f)

            strokePaint.color = if (parrying) 0xFF4ADE80.toInt() else ColorUtils.setAlphaComponent(0xFFF59E0B.toInt(), 170 + (pulse * 65).toInt())
            strokePaint.strokeWidth = 4.5f
            canvas.drawCircle(destX, destY, 54f + pulse * 6f, strokePaint)

            val batonBmp = assets.blockPad
            if (batonBmp != null) {
                canvas.withSave {
                    translate(bx, by)
                    rotate(rot)
                    if (displaySide > 0) scale(-1f, 1f)
                    rect.set(-batonSize * 0.56f, -batonSize * 0.56f, batonSize * 0.56f, batonSize * 0.56f)
                    drawBitmap(batonBmp, null, rect, bitmapPaint)
                }
            } else {
                strokePaint.color = 0xFFEF4444.toInt()
                strokePaint.strokeWidth = 14f
                canvas.drawLine(bx - 60f, by - 40f, bx + 60f, by + 40f, strokePaint)
            }

            val label = if (parrying) tr("DEFLECTED!", "دفاع شد!") else arrowText
            ArcadeArt.drawOutlinedText(canvas, label, destX, (destY - 78f).coerceAtLeast(166f), 23f, if (parrying) 0xFF4ADE80.toInt() else 0xFFFDE047.toInt(), outlineWidth = 4f)
        }
    }

    /** Act 3 Finale: Genuine blond Korean pine breaking board (Gyeokpa) with jagged fracture shatter! */
    private fun drawBoardBreakArena(canvas: Canvas, move: TaekwondoMove) {
        val breakerSlot = logic.boardBreakerSlot
        val pose = lastPoses[breakerSlot] ?: lastPoses.values.firstOrNull()
        val side = if (logic.boardBroken) logic.boardBrokenSide else logic.boardTargetSide
        val (tx, ty) = targetCoords(pose, breakerSlot, side, move)
        val boardW = (pose?.torsoHeight?.times(1.24f) ?: 258f).coerceIn(220f, 290f)
        val pulse = 0.5f + 0.5f * sin(logic.sessionElapsedMs / 160f)

        ArcadeArt.drawGlassPill(canvas, 500f, 158f, 1420f, 214f, 22f, 0xDF1B1626.toInt(), 0xFFFACC15.toInt(), 3f)
        val bannerTxt = if (logic.boardBroken) {
            tr("GYEOKPA! BOARD SHATTERED — TAEKWON!", "کیوکپا! تخته خرد شد — تکوان!")
        } else {
            tr(
                "FINAL BREAK TEST! SNAP A POWERFUL ${move.title.uppercase()}!",
                "آزمون نهایی! یک ${move.title} پرقدرت بزن!",
            )
        }
        ArcadeArt.drawOutlinedText(
            canvas,
            bannerTxt,
            GameSpace.WIDTH / 2f,
            195f,
            23f,
            if (logic.boardBroken) 0xFF4ADE80.toInt() else 0xFFFDE047.toInt(),
            outlineWidth = 4f,
        )

        if (!logic.boardBroken) {
            paint.style = Paint.Style.FILL
            paint.color = ColorUtils.setAlphaComponent(0xFFF59E0B.toInt(), 64)
            canvas.drawCircle(tx, ty, boardW * 0.56f + pulse * 10f, paint)
            strokePaint.color = 0xFFFACC15.toInt()
            strokePaint.strokeWidth = 5f
            canvas.drawCircle(tx, ty, boardW * 0.52f + pulse * 7f, strokePaint)

            paint.color = 0xFF4B5563.toInt()
            canvas.drawRoundRect(tx - boardW * 0.53f, ty - 26f, tx - boardW * 0.44f, ty + 26f, 8f, 8f, paint)
            canvas.drawRoundRect(tx + boardW * 0.44f, ty - 26f, tx + boardW * 0.53f, ty + 26f, 8f, 8f, paint)

            val boardBmp = assets.pineBoard
            if (boardBmp != null) {
                rect.set(tx - boardW * 0.5f, ty - boardW * 0.5f, tx + boardW * 0.5f, ty + boardW * 0.5f)
                canvas.drawBitmap(boardBmp, null, rect, bitmapPaint)
            } else {
                paint.color = 0xFFE6C288.toInt()
                canvas.drawRoundRect(tx - 115f, ty - 85f, tx + 115f, ty + 85f, 10f, 10f, paint)
            }
            if (hints.show("dojo-board", logic.moveIndex)) {
                ArcadeArt.drawOutlinedText(canvas, tr("STRIKE BULLSEYE!", "به مرکز تخته بزن!"), tx, (ty - boardW * 0.60f - 14f).coerceAtLeast(242f), 22f, 0xFFFDE68A.toInt(), outlineWidth = 4f)
            }
        } else {
            val t = (logic.boardShatterElapsedMs / 950f).coerceIn(0f, 1.4f)
            val sep = 26f + t * 145f
            val dropY = t * t * 90f
            val rotDeg = 14f + t * 28f
            val alpha = ((1f - (t - 0.85f).coerceAtLeast(0f) / 0.55f) * 255f).toInt().coerceIn(0, 255)
            bitmapPaint.alpha = alpha

            val leftBmp = assets.pineBoardLeft
            val rightBmp = assets.pineBoardRight
            if (leftBmp != null && rightBmp != null) {
                canvas.withSave {
                    translate(tx - sep, ty + dropY)
                    rotate(-rotDeg)
                    rect.set(-boardW * 0.5f, -boardW * 0.5f, boardW * 0.5f, boardW * 0.5f)
                    drawBitmap(leftBmp, null, rect, bitmapPaint)
                }
                canvas.withSave {
                    translate(tx + sep, ty + dropY)
                    rotate(rotDeg)
                    rect.set(-boardW * 0.5f, -boardW * 0.5f, boardW * 0.5f, boardW * 0.5f)
                    drawBitmap(rightBmp, null, rect, bitmapPaint)
                }
            }
            bitmapPaint.alpha = 255
        }
    }

    private fun spawnSplinters(cx: Float, cy: Float, side: Int) {
        val rng = Random(SystemClock.uptimeMillis())
        val colors = intArrayOf(0xFFE6C288.toInt(), 0xFFD9AE6E.toInt(), 0xFFF5DFB0.toInt(), 0xFFB8894B.toInt())
        repeat(26) { idx ->
            val dir = if (idx % 2 == 0) -1f else 1f
            val vx = dir * (160f + rng.nextFloat() * 340f) + side * 45f
            val vy = -120f - rng.nextFloat() * 260f
            splinters += WoodSplinter(
                x = cx + rng.nextFloat() * 24f - 12f,
                y = cy + rng.nextFloat() * 44f - 22f,
                vx = vx,
                vy = vy,
                rotDeg = rng.nextFloat() * 360f,
                rotVel = dir * (220f + rng.nextFloat() * 320f),
                w = 18f + rng.nextFloat() * 22f,
                h = 5f + rng.nextFloat() * 6f,
                color = colors[idx % colors.size],
                lifeMs = 1350L,
                maxLifeMs = 1350L,
            )
        }
    }

    private fun updateSplinters(dtMs: Long) {
        if (splinters.isEmpty()) return
        val dtSec = dtMs / 1000f
        val iter = splinters.iterator()
        while (iter.hasNext()) {
            val s = iter.next()
            s.lifeMs -= dtMs
            if (s.lifeMs <= 0L) {
                iter.remove()
                continue
            }
            s.x += s.vx * dtSec
            s.y += s.vy * dtSec
            s.vy += 680f * dtSec
            s.rotDeg += s.rotVel * dtSec
        }
    }

    private fun drawSplinters(canvas: Canvas) {
        if (splinters.isEmpty()) return
        paint.style = Paint.Style.FILL
        for (s in splinters) {
            val a = ((s.lifeMs.toFloat() / s.maxLifeMs) * 255f).toInt().coerceIn(0, 255)
            paint.color = ColorUtils.setAlphaComponent(s.color, a)
            canvas.withSave {
                translate(s.x, s.y)
                rotate(s.rotDeg)
                drawRect(-s.w * 0.5f, -s.h * 0.5f, s.w * 0.5f, s.h * 0.5f, paint)
            }
        }
    }

    /** Non-blocking celebratory banner neatly below belt strip. */
    private fun drawMasteredBanner(canvas: Canvas, move: TaekwondoMove) {
        val cx = GameSpace.WIDTH / 2f
        val ok = 0xFF4ADE80.toInt()
        ArcadeArt.drawGlassPill(canvas, 450f, 160f, 1470f, 336f, 32f, 0xE610231F.toInt(), ok, 4f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("TAEKWON!  ★  ${move.title.uppercase()} MASTERED!", "تکوان!  ★  ${move.title} با موفقیت انجام شد!"),
            cx, 232f, 36f, ok, outlineWidth = 5f,
        )
        val nextText = logic.nextMove?.let { nxt ->
            tr(
                "UP NEXT: ${nxt.title} (${nxt.koreanName} · ${nxt.belt.shortTitle})",
                "حرکت بعدی: ${nxt.title} (${nxt.koreanName} · ${nxt.belt.shortTitle})",
            )
        } ?: tr("UP NEXT: GYEOKPA — PINE BOARD BREAK FINALE!", "مرحله بعدی: کیوکپا — فینال شکستن تخته چوبی!")
        ArcadeArt.drawOutlinedText(canvas, nextText, cx, 294f, 25f, 0xFFFDE68A.toInt(), outlineWidth = 4f)
    }

    /** Sized identically to MorningWorkout/Yoga completion cards (bottom 772f) to clear footer menu controls. */
    private fun drawCompletion(canvas: Canvas) {
        val center = GameSpace.WIDTH / 2f
        val belt = logic.earnedBeltTier()
        val bg = assets.dojangBackdrop
        if (bg != null) {
            bitmapPaint.alpha = 255
            rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
            canvas.drawBitmap(bg, null, rect, bitmapPaint)
            paint.style = Paint.Style.FILL
            paint.color = 0x7A0B1020
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        } else {
            ArcadeArt.drawGradientBackdrop(canvas, 0xFF151428.toInt(), 0xFF2E1624.toInt())
        }

        ArcadeArt.drawGlassPill(canvas, 330f, 40f, 1590f, 772f, 44f, 0xEA10172A.toInt(), belt.color, 5f)
        ArcadeArt.drawGlassPill(canvas, center - 335f, 68f, center + 335f, 124f, 24f, 0xFF251A2A.toInt(), belt.color, 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("TAEKWONDO DOJO  •  BELT PROMOTION CEREMONY", "دوجوی تکواندو  •  مراسم اهدای کمربند"), center, 107f, 24f, Color.WHITE, outlineWidth = 4f)
        ArcadeArt.drawOutlinedText(canvas, tr("${belt.title.uppercase()} EARNED!", "${belt.title} کسب شد!"), center, 212f, 80f, belt.color, outlineWidth = 8f)

        // Graphic tied martial-arts belt sash bar with high-contrast outlined knot
        paint.style = Paint.Style.FILL
        paint.color = belt.sashColor
        canvas.drawRoundRect(center - 210f, 236f, center + 210f, 264f, 9f, 9f, paint)
        strokePaint.color = belt.color
        strokePaint.strokeWidth = 3f
        canvas.drawRoundRect(center - 210f, 236f, center + 210f, 264f, 9f, 9f, strokePaint)
        paint.color = if (belt == TaekwondoBeltTier.BLACK) 0xFFF59E0B.toInt() else belt.color
        canvas.drawRoundRect(center - 22f, 230f, center + 22f, 270f, 8f, 8f, paint)
        strokePaint.color = 0xFF0F172A.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawRoundRect(center - 22f, 230f, center + 22f, 270f, 8f, 8f, strokePaint)

        val activeSlots = visiblePlayerSlots()
        val totalAll = activeSlots.sumOf { logic.totalStrikes[it] }
        val totalPts = activeSlots.sumOf { logic.powerScore[it] }
        val stars = outcomeRecord?.starsEarned ?: when {
            logic.masteredMoves >= curriculum.size * 0.8f -> 3
            logic.masteredMoves >= curriculum.size * 0.45f -> 2
            else -> 1
        }
        val strikeLabel = if (totalAll == 1) "Strike" else "Strikes"
        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "${logic.masteredMoves} / ${logic.totalMoves} Techniques Mastered  •  $totalAll $strikeLabel  •  $totalPts Pts",
                "${logic.masteredMoves} از ${logic.totalMoves} تکنیک موفق  •  $totalAll ضربه  •  $totalPts امتیاز",
            ),
            center, 318f, 30f, 0xFFDCE8FA.toInt(), outlineWidth = 4f,
        )

        for (i in 0 until 3) {
            val sx = center + (i - 1) * 140f
            val sy = if (i == 1) 416f else 432f
            val delay = i * 200L
            val anim = ((completeElapsedMs - delay).coerceAtLeast(0L) / 260f).coerceIn(0f, 1f)
            val earned = i < stars
            val scale = if (earned) 0.72f + 0.34f * sin(anim * PI * 0.5).toFloat() else 0.9f
            val outer = (if (i == 1) 58f else 48f) * scale
            ArcadeArt.drawStar(
                canvas,
                sx,
                sy,
                outer,
                outer * 0.45f,
                if (earned) 0xFFFFD166.toInt() else 0x44364B6B,
                if (earned) 0xFFFFF7D6.toInt() else 0x88647E9E.toInt(),
                4f,
            )
        }
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Gamsahamnida! True Taekwondo spirit & discipline!", "گامساهامنیدا! روحیه و انضباط واقعی تکواندو!"),
            center, 546f, 30f, 0xFFFDE68A.toInt(), outlineWidth = 4f,
        )

        val count = activeSlots.size.coerceAtLeast(1)
        val cardW = if (count >= 4) 248f else 280f
        val gap = if (count >= 4) 18f else 26f
        val totalW = count * cardW + (count - 1).coerceAtLeast(0) * gap
        val startX = center - totalW / 2f
        activeSlots.forEachIndexed { i, slot ->
            val l = startX + i * (cardW + gap)
            val r = l + cardW
            val pColor = Palette.player(slot)
            val slotStrikes = logic.totalStrikes[slot]
            val slotWord = if (slotStrikes == 1) "strike" else "strikes"
            ArcadeArt.drawGlassPill(canvas, l, 608f, r, 748f, 24f, 0xEE152940.toInt(), pColor, 3f)
            ArcadeArt.drawOutlinedText(canvas, AppLocale.playerLabel(slot), (l + r) / 2f, 650f, 26f, pColor, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(canvas, tr("$slotStrikes $slotWord", "$slotStrikes ضربه"), (l + r) / 2f, 692f, 25f, Color.WHITE, outlineWidth = 4f)
            ArcadeArt.drawOutlinedText(canvas, tr("${logic.powerScore[slot]} pts", "${logic.powerScore[slot]} امتیاز"), (l + r) / 2f, 728f, 21f, 0xFFFDE68A.toInt(), outlineWidth = 3f)
        }
    }

    /** Multi-line helper keeping coaching text completely inside fixed-width cards without mid-word truncation. */
    private fun drawWrappedText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        maxWidth: Float,
        textSize: Float,
        color: Int,
        lineHeight: Float,
        maxLines: Int = 3,
        align: Paint.Align = Paint.Align.LEFT,
    ) {
        paint.typeface = DisplayFont.resolve(null)
        paint.textSize = textSize
        val rendered = AppLocale.digits(text)
        val words = rendered.split(' ')
        val lines = mutableListOf<String>()
        var current = ""
        for (w in words) {
            val candidate = if (current.isEmpty()) w else "$current $w"
            if (paint.measureText(candidate) <= maxWidth || current.isEmpty()) {
                current = candidate
            } else {
                lines += current
                current = w
            }
        }
        if (current.isNotEmpty()) lines += current
        lines.take(maxLines).forEachIndexed { idx, line ->
            ArcadeArt.drawOutlinedText(canvas, line, x, y + idx * lineHeight, textSize, color, align, outlineWidth = 3f)
        }
    }

    private data class Quad(val x: Float, val y: Float, val label: String, val angleDeg: Float)

    companion object {
        private const val POSE_GRACE_MS = 240L
    }
}
