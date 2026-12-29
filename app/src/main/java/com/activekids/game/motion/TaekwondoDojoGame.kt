package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.audio.VoiceCue
import com.activekids.game.ArcadeArt
import com.activekids.game.HandTrail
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
import com.activekids.game.StarRating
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
        val points: Int = power.points,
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
    val boardTargetSide = -1
    var boardBrokenSide = boardTargetSide
        private set
    var boardBreakerSlot = 0
        private set
    private var boardBreakCompleted = false

    var lastPower = TaekwondoStrikePower.CLEAN
        private set
    var lastPowerElapsedMs = 9999L
        private set

    val boardBreakMove: TaekwondoMove = curriculum.lastOrNull { it == TaekwondoMove.SIDE_KICK }
        ?: curriculum.lastOrNull { it.category == TaekwondoCategory.KICK }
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
        get() = (stageElapsedMs % ANIM_PERIOD_MS).toFloat() / ANIM_PERIOD_MS

    /** Syncs 3-step textual highlight monotonically (0 = Ready, 1 = Chamber, 2 = Strike) with animated coach loop. */
    val demoStepIndex: Int
        get() {
            val phase = (stageElapsedMs % ANIM_PERIOD_MS).toFloat() / ANIM_PERIOD_MS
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

    /** 3-keyframe animated technique guide (Ready -> Chamber -> Strike -> Ready) alternating left/right. */
    val guide: PoseGuide
        get() {
            val move = currentMove
            if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) {
                return move.guideStrike
            }
            val period = TaekwondoDojoLogic.ANIM_PERIOD_MS
            val cycleIdx = (stageElapsedMs / period).toInt()
            val t = (stageElapsedMs % period).toFloat() / period
            val mirrorSide = stage != TaekwondoStage.BOARD_BREAK && move.alternatesSides && cycleIdx % 2 == 1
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

    fun padSide(slot: Int): Int = if (stage == TaekwondoStage.BOARD_BREAK) boardTargetSide
        else lastUpdates[slot]?.nextSideHint?.takeIf { it != 0 } ?: -1

    fun bestMoveReps(): Int = moveReps.maxOrNull() ?: 0

    fun stanceRatio(slot: Int): Float =
        if (slot in stanceHoldProgressMs.indices && stanceHoldMs > 0L) {
            (stanceHoldProgressMs[slot] / stanceHoldMs).coerceIn(0f, 1f)
        } else {
            0f
        }

    fun bestStanceRatio(): Float = stanceHoldProgressMs.indices.maxOfOrNull { stanceRatio(it) } ?: 0f

    val promotion: TaekwondoBeltTier?
        get() = curriculum.map { it.belt }.distinct().takeWhile(::isBeltMastered).lastOrNull()

    fun earnedBeltTier(): TaekwondoBeltTier = promotion ?: curriculum.first().belt

    val lessonPoints get() = masteredMoves * 2 + (totalStrikes.maxOrNull() ?: 0) + if (boardBroken) 4 else 0
    val lessonTarget get() = (totalMoves * 2).coerceAtLeast(2)
    val passed get() = masteredMoves >= (totalMoves / 2).coerceAtLeast(1)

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
        boardBroken = forceShattered && targetStage == TaekwondoStage.BOARD_BREAK
        boardShatterElapsedMs = if (boardBroken) 140L else 0L
        boardBrokenSide = boardTargetSide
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
                        lastUpdates.fill(null)
                        events += TaekwondoEvent.ENTER_PRACTICE
                    }
                }

                TaekwondoStage.PRACTICE -> {
                    val isStance = currentMove.trackingKind == TaekwondoTrackingKind.HOLD_STANCE
                    for (slot in moveReps.indices) {
                        if (moveReps[slot] >= repsPerMove) continue
                        val update = detectors[slot].update(chunk, poses[slot], tolerance, padSide(slot))
                        lastUpdates[slot] = update
                        if (slot !in poses) continue
                        if (isStance) {
                            val rate = when {
                                update.stanceAligned -> 1.0f
                                (update.formStatus?.matchedCount ?: 0) >= 3 -> 0f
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
                                points = update.power.points + bonus,
                            )
                        }
                    }

                    val attending = poses.keys.filter { it in moveReps.indices }
                    val everyoneDone = attending.isNotEmpty() && attending.all { moveReps[it] >= repsPerMove }
                    if (everyoneDone || (stageElapsedMs >= maxPracticeMs && bestMoveReps() >= repsPerMove)) {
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
                            val update = detectors[slot].update(chunk, poses[slot], tolerance, boardTargetSide)
                            lastUpdates[slot] = update
                            if (update.repScored) {
                                boardBroken = true
                                boardShatterElapsedMs = 0L
                                boardBreakerSlot = slot
                                // Keep shattered board anchored cleanly where the board holder held it
                                boardBrokenSide = update.struckSide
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
                boardBrokenSide = boardTargetSide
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
        stanceHoldMs = (settings.taekwondoHoldSeconds * 1000).toLong(),
        demoMs = settings.taekwondoDemoSeconds.coerceIn(2, 10) * 1000L,
        maxPracticeMs = (settings.taekwondoPracticeSeconds * 1000).toLong(),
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
    private var brokenAt: Point? = null
    private val activeEnrolledSlots = linkedSetOf<Int>()

    private val coach = DojoCoach()
    private var demoX = 248f
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, 0x100C21, 0x51, 0x59, 0x58)
    private val tolerance = settings.poseTolerancePercent / 100f
    private val trails = Array(maxSlots) { Array(4) { HandTrail() } }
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

    internal val activeGuide get() = logic.guide

    internal fun debugJumpTo(moveName: String?, stageName: String?) {
        hasStarted = true
        countdownRemainingMs = 0L
        hitStopMs = 0L
        splinters.clear()
        brokenAt = null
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

        // GameRoster owns seats across temporary absences. Retain earned credit, never stale input.
        lastPoses.clear()
        if (transform != null) {
            for (player in players) {
                val slot = player.slot
                if (slot !in 0 until maxSlots) continue
                activeEnrolledSlots += slot
                val pose = extractTaekwondoPose(player, transform, settings.landmarkVisibility, settings.horseFootVisibility) ?: continue
                cachedTorsoHeights[slot] = pose.torsoHeight
                lastPoses[slot] = pose
            }
        }
        cachedTorsoHeights.keys.retainAll(lastPoses.keys)
        val poses = lastPoses
        if (poses.size == 1 && (logic.stage == TaekwondoStage.DEMO || logic.stageElapsedMs == 0L)) {
            demoX = if (poses.values.first().hipCenter.x >= GameSpace.WIDTH / 2f) 248f else 1672f
        }
        for (slot in trails.indices) {
            val pose = poses[slot]
            val tips = listOf(pose?.left?.hand, pose?.right?.hand, pose?.leftLeg?.foot, pose?.rightLeg?.foot)
            tips.forEachIndexed { i, pt ->
                val trail = trails[slot][i]
                if (pt == null) trail.clear() else trail.record(pt.x, pt.y)
            }
        }
        if (pendingShatterSplinters) {
            val slot = logic.boardBreakerSlot
            val (bx, by) = targetCoords(lastPoses[slot] ?: lastPoses.values.firstOrNull(), slot, logic.boardBrokenSide, logic.boardBreakMove)
            brokenAt = Point(bx, by)
            brokenWidth = (lastPoses[slot]?.torsoHeight ?: return) * tolerance * 3f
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

        val events = logic.consumeEvents()
        // A group landing together produces a single impact, with the strongest accent.
        if (settings.soundOn && events.none { it is TaekwondoEvent.MOVE_MASTERED }) {
            events.filterIsInstance<TaekwondoEvent.REP_SCORED>().maxByOrNull { it.power.points }?.let {
                sound?.play(when {
                    it.moveReps >= logic.repsPerMove -> SoundFx.Sfx.PERFECT
                    logic.currentMove.category == TaekwondoCategory.BLOCK -> SoundFx.Sfx.TAEKWONDO_BLOCK
                    else -> SoundFx.Sfx.TAEKWONDO_PADDLE
                })
            }
        }
        for (ev in events) {
            when (ev) {
                TaekwondoEvent.ENTER_PRACTICE -> {
                    if (settings.soundOn) sound?.play(SoundFx.Sfx.GO)
                    sound?.speak(VoiceCue.TKD_YOUR_TURN, interrupt = true)
                }

                is TaekwondoEvent.REP_SCORED -> {
                    val move = logic.currentMove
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
                    val (burstX, burstY) = targetCoords(poses[ev.slot], ev.slot, ev.side, move)
                    val label = when {
                        ev.moveReps >= logic.repsPerMove -> tr("MASTERED!", "تسلط کامل!")
                        ev.power == TaekwondoStrikePower.KIHAP -> tr("KIHAP! +${ev.points}", "کی‌هاپ! +${ev.points}")
                        ev.power == TaekwondoStrikePower.SOLID -> tr("SOLID! +${ev.points}", "محکم! +${ev.points}")
                        ev.power == TaekwondoStrikePower.CRISP -> tr("CRISP! +${ev.points}", "سریع! +${ev.points}")
                        else -> tr("TAEKWON! +${ev.points}", "تکوان! +${ev.points}")
                    }
                    if (logic.stage != TaekwondoStage.MOVE_MASTERED) {
                        val labelX = burstX.coerceIn(146f, GameSpace.WIDTH - 146f)
                        fx.popup(label, labelX, (burstY - 72f).coerceAtLeast(205f), ev.power.color, 34f, 760L)
                    }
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
                }

                is TaekwondoEvent.BOARD_BROKEN -> {
                    if (settings.soundOn) sound?.play(SoundFx.Sfx.TAEKWONDO_BOARD_CRACK)
                    sound?.speak(VoiceCue.TKD_AWESOME, interrupt = true)
                    hitStopMs = 75L
                    val (bx, by) = targetCoords(poses[ev.slot], ev.slot, ev.side, logic.boardBreakMove)
                    brokenAt = Point(bx, by)
                    brokenWidth = poses.getValue(ev.slot).torsoHeight * tolerance * 3f
                    spawnSplinters(bx, by, ev.side)
                    fx.popup(tr("BOARD SHATTERED! KIHAP!", "تخته خرد شد! کی‌هاپ!"), bx, (by - 95f).coerceAtLeast(180f), 0xFFFACC15.toInt(), 42f, 1200L)
                    fx.burst(bx, by, ParticleStyle.SPARKLE, 28, 0xFFFDE047.toInt(), 420f, 16f, 1100L)
                }

                TaekwondoEvent.SESSION_COMPLETE -> {
                    outcomeRecord = progressRepo?.recordRound(
                        kind = kind,
                        score = logic.lessonPoints,
                        target = logic.lessonTarget,
                        won = logic.passed,
                        bestStreak = logic.masteredMoves,
                    )
                    if (logic.passed) {
                        fx.confettiShower(GameSpace.WIDTH, 64)
                        if (settings.soundOn) sound?.play(SoundFx.Sfx.STAR_AWARD)
                        sound?.speak(VoiceCue.TKD_COMPLETE, interrupt = true)
                    }
                }
            }
        }
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            !hasStarted && countdownRemainingMs == countdownTotalMs -> "Waiting for player"
            !hasStarted -> tr("Bow & Get Ready", "ادای احترام و آمادگی")
            logic.isComplete -> tr("Session complete", "پایان تمرین")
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
        drawDojangFrame(canvas)
        if (!hasStarted) {
            if (countdownRemainingMs == countdownTotalMs) drawWaiting(canvas) else drawCountdown(canvas)
            return
        }
        val move = logic.currentMove
        drawTopHud(canvas, move)
        if (logic.stage == TaekwondoStage.DEMO) {
            val guide = activeGuide
            for ((_, pose) in lastPoses) {
                val size = minOf(pose.torsoHeight, (GameSpace.HEIGHT - pose.hipCenter.y) / 1.84f,
                    (pose.hipCenter.y - 185f) / 1.8f).coerceAtLeast(1f)
                coach.draw(canvas, guide, pose.hipCenter.x, pose.hipCenter.y, size, move.belt.sashColor)
            }
        } else {
            for ((slot, pose) in lastPoses) {
                val colour = Palette.player(slot)
                trails[slot].forEach { it.draw(canvas, colour, pose.torsoHeight * .064f) }
            }
            when (logic.stage) {
                TaekwondoStage.PRACTICE -> {
                    if (lastPoses.size == 1 && hints.show("dojo-coach-$move", logic.bestMoveReps())) {
                        coach.draw(canvas, activeGuide, demoX, 624f, 118f, move.belt.sashColor)
                    }
                    drawLiveTargets(canvas, move)
                }
                TaekwondoStage.MOVE_MASTERED -> drawMasteredBanner(canvas, move)
                TaekwondoStage.BOARD_BREAK -> drawBoardBreakArena(canvas, move)
                else -> Unit
            }
        }
        drawSplinters(canvas)
        fx.draw(canvas)
    }

    private fun drawDojangFrame(canvas: Canvas) {
        assets.dojangBackdrop?.let { bg ->
            bitmapPaint.alpha = stage.sceneryAlpha
            rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
            canvas.drawBitmap(bg, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        stage.shade(canvas)
        for ((_, pose) in lastPoses) {
            val foot = maxOf(pose.leftLeg?.foot?.y ?: 0f, pose.rightLeg?.foot?.y ?: 0f)
            if (foot <= 0f) continue
            val w = pose.torsoHeight
            paint.color = 0x490B0D1A
            canvas.drawOval(pose.hipCenter.x - w, foot - 14f, pose.hipCenter.x + w, foot + 26f, paint)
        }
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
        val belt = move.belt
        val accent = belt.color
        val demo = logic.stage == TaekwondoStage.DEMO
        val finale = logic.stage == TaekwondoStage.BOARD_BREAK
        paint.color = 0xD410192D.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 98f, paint)
        drawTaegeukEmblem(canvas, 56f, 48f, 27f)
        val progress = if (finale) tr("Final test", "آزمون پایانی") else tr(
            "Move ${logic.moveIndex + 1} of ${logic.totalMoves}", "حرکت ${logic.moveIndex + 1} از ${logic.totalMoves}")
        ArcadeArt.drawOutlinedText(canvas, progress, 252f, 45f, 31f, Color.WHITE, outlineWidth = 3f)
        for ((i, tier) in TaekwondoBeltTier.entries.withIndex()) {
            val x = 107f + i * 50f
            paint.color = if (tier == belt || logic.isBeltMastered(tier)) tier.color else ColorUtils.setAlphaComponent(tier.color, 82)
            canvas.drawRoundRect(x, if (tier == belt) 59f else 66f, x + 43f, 79f, 5f, 5f, paint)
        }
        ArcadeArt.drawOutlinedText(canvas, move.title, 960f, 44f, 38f, Color.WHITE, outlineWidth = 4f)
        val caption = when {
            demo -> tr("Coach", "مربی")
            finale -> tr("Board break", "شکستن تخته")
            else -> belt.shortTitle
        }
        ArcadeArt.drawOutlinedText(canvas, "$caption   ·   ${move.koreanName}", 960f, 82f, 25f, accent, outlineWidth = 3f)
        val score = logic.powerScore.sum()
        ArcadeArt.drawOutlinedText(canvas, tr("$score pts", "$score امتیاز"), 1550f, 59f, 32f, 0xFFFFDD82.toInt(), outlineWidth = 3f)
        val clock = if (logic.stage == TaekwondoStage.MOVE_MASTERED) "✓" else tr("${logic.stageSecondsLeft}s", "${logic.stageSecondsLeft} ث")
        ArcadeArt.drawOutlinedText(canvas, clock, 1814f, 62f, 41f, accent, outlineWidth = 3f)
        if (demo && hints.show("dojo-lesson-$move", logic.moveIndex)) {
            val step = when (logic.demoStepIndex) {
                0 -> move.step1
                1 -> move.step2
                else -> move.step3
            }
            ArcadeArt.drawOutlinedText(canvas, step, 960f, 153f, 33f, Color.WHITE, outlineWidth = 6f)
        } else if (logic.stage == TaekwondoStage.PRACTICE) {
            for ((slot, pose) in lastPoses) {
                val x = pose.hipCenter.x.coerceIn(172f, 1748f)
                val progressRatio = if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE)
                    logic.stanceRatio(slot) else logic.moveReps[slot].toFloat() / logic.repsPerMove
                val colour = Palette.player(slot)
                val count = logic.moveReps[slot]
                val label = "${AppLocale.playerTag(slot)}   $count / ${logic.repsPerMove}    ·    ${logic.powerScore[slot]}"
                ArcadeArt.drawOutlinedText(canvas, label, x, 138f, 28f, colour, outlineWidth = 5f)
                shapes.bar(canvas, x - 135f, 153f, 270f, progressRatio, colour)
            }
        }
    }

    private fun visiblePlayerSlots(): List<Int> {
        val merged = linkedSetOf<Int>()
        merged.addAll(lastPoses.keys)
        merged.addAll(activeEnrolledSlots)
        if (merged.isEmpty()) merged += 0
        return merged.filter { it in 0 until maxSlots }.sorted()
    }

    private fun targetCoords(pose: MotionPose?, slot: Int, side: Int, move: TaekwondoMove): Pair<Float, Float> {
        if (pose == null) return GameSpace.WIDTH / 2f to GameSpace.HEIGHT / 2f
        if (side == 0) return pose.hipCenter.x to pose.shoulderCenter.y
        val punch = move.category == TaekwondoCategory.COMBO &&
            logic.lastUpdates[slot]?.comboStage != 1 && paddleFlashMs[slot] == 0L
        val point = move.pad(pose, side, punch)
        return point.x to point.y
    }

    private fun showAction(move: TaekwondoMove, slot: Int): Boolean =
        hints.show("dojo-$move-$slot", logic.moveReps[slot])

    /** Renders live AR stance ghosts, kicking paddles, or reactive incoming block batons in open center space. */
    private fun drawLiveTargets(canvas: Canvas, move: TaekwondoMove) {
        val posesToRender = lastPoses
        val pulse = 0.5f + 0.5f * sin(logic.sessionElapsedMs / 180f)

        if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) {
            posesToRender.forEach { (slot, pose) ->
                val p = pose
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
                if (!showAction(move, slot)) return@forEach
                val labelY = (p.hipCenter.y + p.torsoHeight * .3f).coerceIn(365f, 855f)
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
            if (logic.moveReps[slot] >= logic.repsPerMove && paddleFlashMs[slot] == 0L && blockParryMs[slot] == 0L) return@forEach
            val update = logic.lastUpdates.getOrNull(slot)
            val hintSide = update?.nextSideHint?.takeIf { it != 0 } ?: -1
            val recoil = if (slot in paddleRecoil.indices) paddleRecoil[slot] else 0f
            val rSide = if (slot in paddleRecoilSide.indices) paddleRecoilSide[slot] else hintSide
            val flash = if (slot in paddleFlashMs.indices) paddleFlashMs[slot] > 0L else false
            val animatingHit = flash || recoil > 0f
            val displaySide = if (animatingHit) rSide else hintSide

            val (baseX, baseY) = targetCoords(pose, slot, displaySide, move)
            val tx = baseX + displaySide * recoil * pose.torsoHeight * .18f
            val ty = baseY - recoil * 20f
            val paddleSize = pose.torsoHeight * tolerance * 2f
            val tiltDeg = (if (displaySide < 0) -14f else 14f) + displaySide * recoil * 28f

            val targetRingCol = when {
                flash -> 0xFFFFFFFF.toInt()
                update?.chamberReady == true -> 0xFF4ADE80.toInt()
                displaySide < 0 -> 0xFFEF4444.toInt()
                else -> 0xFF38BDF8.toInt()
            }

            if (move.trackingKind == TaekwondoTrackingKind.AXE_KICK) {
                // A descending heel lands on a floor pad. Compress it vertically on contact.
                val radius = paddleSize * .5f
                val depth = radius * (.34f - recoil * .17f)
                val y = baseY.coerceIn(depth + 6f, GameSpace.HEIGHT - depth - 6f)
                paint.color = 0xCE131E2E.toInt()
                canvas.drawOval(baseX - radius, y - depth, baseX + radius, y + depth + 5f, paint)
                paint.color = ColorUtils.setAlphaComponent(targetRingCol, 186)
                canvas.drawOval(baseX - radius, y - depth, baseX + radius, y + depth, paint)
                strokePaint.color = Color.WHITE
                strokePaint.strokeWidth = 4f
                canvas.drawOval(baseX - radius, y - depth, baseX + radius, y + depth, strokePaint)
                val tip = y - depth - radius * (.32f + .3f * pulse)
                canvas.drawLine(baseX - .27f * radius, tip - .26f * radius, baseX, tip, strokePaint)
                canvas.drawLine(baseX + .27f * radius, tip - .26f * radius, baseX, tip, strokePaint)
                if (showAction(move, slot)) {
                    ArcadeArt.drawOutlinedText(canvas, tr("HEEL ↓", "پاشنه ↓"), baseX, y - radius * 1.44f, 26f, targetRingCol, outlineWidth = 4f)
                }
                return@forEach
            }

            paint.style = Paint.Style.FILL
            paint.color = ColorUtils.setAlphaComponent(targetRingCol, if (flash) 140 else 58)
            canvas.drawCircle(tx, ty, paddleSize * 0.44f + pulse * 8f, paint)
            strokePaint.color = ColorUtils.setAlphaComponent(targetRingCol, 220)
            strokePaint.strokeWidth = if (flash) 7f else 4f
            canvas.drawCircle(tx, ty, paddleSize * 0.5f, strokePaint)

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

            if (!showAction(move, slot)) return@forEach
            val prompt = when {
                flash -> tr("CLEAN SNAP!", "ضربه عالی!")
                move.trackingKind == TaekwondoTrackingKind.PUNCH_KICK_COMBO && update?.comboStage == 1 -> tr("2. SIDE KICK!", "۲. لگد پهلو!")
                move.trackingKind == TaekwondoTrackingKind.PUNCH_KICK_COMBO -> tr("1. PUNCH PAD!", "۱. مشت به میت!")
                displaySide < 0 -> if (move.category == TaekwondoCategory.KICK) tr("LEFT KICK!", "لگد چپ!") else tr("LEFT STRIKE!", "ضربه چپ!")
                else -> if (move.category == TaekwondoCategory.KICK) tr("RIGHT KICK!", "لگد راست!") else tr("RIGHT STRIKE!", "ضربه راست!")
            }
            val promptY = (ty - paddleSize * 0.56f - 14f).coerceAtLeast(164f)
            ArcadeArt.drawOutlinedText(canvas, prompt, tx.coerceIn(104f, GameSpace.WIDTH - 104f), promptY, 22f, 0xFFFDE68A.toInt(), outlineWidth = 4f)
        }
    }

    /** Reactive incoming sparring baton keeping parry side locked so deflection animates smoothly out from contact. */
    private fun drawReactiveBlockBaton(
        canvas: Canvas,
        move: TaekwondoMove,
        posesToRender: Map<Int, MotionPose>,
        pulse: Float,
    ) {
        val wave = logic.blockAttackPhase
        val approach = (wave / 0.46f).coerceIn(0f, 1f)

        posesToRender.forEach { (slot, pose) ->
            if (logic.moveReps[slot] >= logic.repsPerMove && paddleFlashMs[slot] == 0L && blockParryMs[slot] == 0L) return@forEach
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
            val batonSize = pose.torsoHeight * tolerance * 2.5f

            strokePaint.color = if (parrying) 0xFF4ADE80.toInt() else ColorUtils.setAlphaComponent(0xFFF59E0B.toInt(), 170 + (pulse * 65).toInt())
            strokePaint.strokeWidth = 4.5f
            canvas.drawCircle(destX, destY, pose.torsoHeight * tolerance, strokePaint)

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

            if (!showAction(move, slot)) return@forEach
            val label = if (parrying) tr("DEFLECTED!", "دفاع شد!") else arrowText
            ArcadeArt.drawOutlinedText(canvas, label, destX, (destY - 78f).coerceAtLeast(166f), 23f, if (parrying) 0xFF4ADE80.toInt() else 0xFFFDE047.toInt(), outlineWidth = 4f)
        }
    }

    /** Act 3 Finale: Genuine blond Korean pine breaking board (Gyeokpa) with jagged fracture shatter! */
    private fun drawBoardBreakArena(canvas: Canvas, move: TaekwondoMove) {
        if (logic.boardBroken) {
            val point = brokenAt ?: return
            drawBoard(canvas, point.x, point.y, brokenWidth)
        } else {
            for ((_, pose) in lastPoses) {
                val point = move.pad(pose, logic.boardTargetSide)
                drawBoard(canvas, point.x, point.y, pose.torsoHeight * tolerance * 3f)
            }
        }
    }

    private var brokenWidth = 0f

    private fun drawBoard(canvas: Canvas, tx: Float, ty: Float, boardW: Float) {
        val pulse = 0.5f + 0.5f * sin(logic.sessionElapsedMs / 160f)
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
            strokePaint.color = 0xFFE75230.toInt()
            strokePaint.strokeWidth = 5f
            canvas.drawCircle(tx, ty, boardW / 3f, strokePaint)
            if (hints.show("dojo-board", logic.moveIndex)) {
                ArcadeArt.drawOutlinedText(canvas, tr("STRIKE BULLSEYE!", "به مرکز تخته بزن!"), tx, (ty - boardW * 0.60f - 14f).coerceAtLeast(242f), 22f, 0xFFFDE68A.toInt(), outlineWidth = 4f)
            }
        } else {
            val t = (logic.boardShatterElapsedMs / 950f).coerceIn(0f, 1.4f)
            val sep = boardW * (0.04f + t * .72f)
            val dropY = boardW * (t * t * 1.5f - .31f * t)
            val rotDeg = t * 78f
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
        val rng = Random(logic.sessionElapsedMs)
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
        drawDojangFrame(canvas)
        ArcadeArt.drawGlassPill(canvas, 330f, 40f, 1590f, 772f, 44f, 0xEA10172A.toInt(), belt.color, 5f)
        ArcadeArt.drawGlassPill(canvas, center - 335f, 68f, center + 335f, 124f, 24f, 0xFF251A2A.toInt(), belt.color, 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("Dojo results", "نتیجهٔ تمرین"), center, 107f, 28f, Color.WHITE, outlineWidth = 4f)
        val award = logic.promotion?.let { tr("${it.title.uppercase()} EARNED!", "${it.title} کسب شد!") }
            ?: tr("Keep practicing", "به تمرین ادامه بده")
        ArcadeArt.drawOutlinedText(canvas, award, center, 212f, 78f, belt.color, outlineWidth = 8f)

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
        val stars = outcomeRecord?.starsEarned ?: StarRating.compute(logic.lessonPoints, logic.lessonTarget, logic.passed)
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
            if (logic.boardBroken) tr("Board broken by P${logic.boardBreakerSlot + 1}", "تخته را ${AppLocale.playerTag(logic.boardBreakerSlot)} شکست")
            else tr("Board still standing", "تخته سالم ماند"),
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

    private data class Quad(val x: Float, val y: Float, val label: String, val angleDeg: Float)

}
