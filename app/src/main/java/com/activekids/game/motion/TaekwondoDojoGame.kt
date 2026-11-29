package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.Game
import com.activekids.game.GameEffects
import com.activekids.game.GameKind
import com.activekids.game.GameProgressRepository
import com.activekids.game.GameSpace
import com.activekids.game.GameSummary
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.RoundOutcomeRecord
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

internal enum class TaekwondoStage { DEMO, PRACTICE, MOVE_MASTERED, COMPLETE }

internal sealed interface TaekwondoEvent {
    data object ENTER_PRACTICE : TaekwondoEvent
    data class REP_SCORED(val slot: Int, val side: Int, val moveReps: Int, val totalReps: Int) : TaekwondoEvent
    data class MOVE_MASTERED(val move: TaekwondoMove) : TaekwondoEvent
    data class MOVE_SKIPPED(val move: TaekwondoMove) : TaekwondoEvent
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
    val stanceHoldProgressMs = FloatArray(playerCount.coerceAtLeast(1))
    var masteredMoves = 0
        private set

    private val detectors = Array(playerCount.coerceAtLeast(1)) { TaekwondoMoveDetector(curriculum.first()) }
    val lastUpdates = arrayOfNulls<TaekwondoTrackUpdate>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<TaekwondoEvent>()

    val currentMove: TaekwondoMove get() = curriculum[moveIndex.coerceIn(0, curriculum.lastIndex)]
    val nextMove: TaekwondoMove? get() = curriculum.getOrNull(moveIndex + 1)
    val totalMoves: Int get() = curriculum.size
    val isComplete: Boolean get() = stage == TaekwondoStage.COMPLETE

    /** Syncs 3-step textual highlight (0 = Ready, 1 = Chamber, 2 = Strike) with animated coach loop. */
    val demoStepIndex: Int
        get() {
            val phase = (sessionElapsedMs % ANIM_PERIOD_MS).toFloat() / ANIM_PERIOD_MS
            return when {
                phase < 0.28f -> 0
                phase < 0.56f -> 1
                else -> 2
            }
        }

    val stageSecondsLeft: Int
        get() = when (stage) {
            TaekwondoStage.DEMO -> ceil(((demoMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
            TaekwondoStage.PRACTICE -> ceil(((maxPracticeMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
            else -> 0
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
            ratio >= 0.60f -> TaekwondoBeltTier.BLUE
            ratio >= 0.35f -> TaekwondoBeltTier.YELLOW
            else -> TaekwondoBeltTier.WHITE
        }
    }

    fun consumeEvents(): List<TaekwondoEvent> = events.toList().also { events.clear() }

    internal fun jumpTo(targetMoveIndex: Int, targetStage: TaekwondoStage) {
        moveIndex = targetMoveIndex.coerceIn(0, curriculum.lastIndex)
        stage = targetStage
        stageElapsedMs = 0L
        moveReps.fill(0)
        stanceHoldProgressMs.fill(0f)
        detectors.forEach { it.reset(currentMove) }
        lastUpdates.fill(null)
        events.clear()
        if (targetStage == TaekwondoStage.COMPLETE) {
            masteredMoves = curriculum.size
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
                TaekwondoStage.COMPLETE -> 0L
            }
            val chunk = remaining.coerceAtMost(stepCap)
            remaining -= chunk
            sessionElapsedMs += chunk
            stageElapsedMs += chunk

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
                                events += TaekwondoEvent.REP_SCORED(slot, 0, moveReps[slot], totalStrikes[slot])
                            }
                            if (stanceHoldProgressMs[slot] >= stanceHoldMs) {
                                completedNow = true
                            }
                        } else if (update.repScored) {
                            moveReps[slot]++
                            totalStrikes[slot]++
                            events += TaekwondoEvent.REP_SCORED(slot, update.struckSide, moveReps[slot], totalStrikes[slot])
                            if (moveReps[slot] >= repsPerMove) {
                                completedNow = true
                            }
                        }
                    }

                    if (completedNow) {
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

                TaekwondoStage.COMPLETE -> Unit
            }
        }
    }

    private fun advanceToNextMove() {
        moveReps.fill(0)
        stanceHoldProgressMs.fill(0f)
        stageElapsedMs = 0L
        if (moveIndex + 1 >= curriculum.size) {
            stage = TaekwondoStage.COMPLETE
            events += TaekwondoEvent.SESSION_COMPLETE
        } else {
            moveIndex++
            stage = TaekwondoStage.DEMO
            detectors.forEach { it.reset(currentMove) }
        }
    }

    companion object {
        const val ANIM_PERIOD_MS = 2400L
        const val CELEBRATE_MS = 1800L
    }
}

internal class TaekwondoDojoGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
) : Game {
    override val kind = GameKind.TAEKWONDO_DOJO

    private val curriculum = TaekwondoCurriculumPlanner.buildCurriculum(settings.taekwondoBelt)
    private val logic = TaekwondoDojoLogic(
        curriculum = curriculum,
        repsPerMove = settings.taekwondoRepsPerMove.coerceIn(2, 8),
        stanceHoldMs = 3500L,
        demoMs = settings.taekwondoDemoSeconds.coerceIn(2, 10) * 1000L,
        maxPracticeMs = 30_000L,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
    )

    private val countdownTotalMs = settings.countdownSeconds * 1000L
    private var countdownRemainingMs = countdownTotalMs
    private var hasStarted = false
    private var lastCountdownTick = -1
    private var lastStageTick = -1
    private var sparkleTimerMs = 0L
    private var completeElapsedMs = 0L
    private var outcomeRecord: RoundOutcomeRecord? = null
    private val lastPoses = mutableMapOf<Int, MotionPose>()

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** 3-keyframe animated technique guide (Ready → Chamber → Strike → Ready) alternating left/right. */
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
        val idx = moveName?.let { name ->
            curriculum.indexOfFirst { it.name.equals(name, ignoreCase = true) }.takeIf { it >= 0 }
        } ?: 0
        val stage = stageName?.let { s ->
            TaekwondoStage.entries.firstOrNull { it.name.equals(s, ignoreCase = true) }
        } ?: TaekwondoStage.DEMO
        logic.jumpTo(idx, stage)
    }

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        if (logic.isComplete) {
            completeElapsedMs += dtMs
            return
        }

        val poses = if (transform == null) emptyMap() else buildMap {
            players.forEach { p ->
                if (p.slot in 0 until settings.maxPlayers) {
                    p.motionPose(transform, settings.landmarkVisibility)?.let { put(p.slot, it) }
                }
            }
        }
        lastPoses.clear()
        lastPoses.putAll(poses)

        if (!hasStarted) {
            if (poses.isEmpty()) return
            if (countdownRemainingMs > 0L) {
                countdownRemainingMs = (countdownRemainingMs - dtMs).coerceAtLeast(0L)
                val sec = ceil(countdownRemainingMs / 1000.0).toInt()
                if (sec > 0 && sec != lastCountdownTick && settings.soundOn) {
                    sound.play(SoundFx.Sfx.TICK)
                    lastCountdownTick = sec
                }
                if (countdownRemainingMs > 0L) return
            }
            hasStarted = true
            if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
        }

        sparkleTimerMs += dtMs
        if (sparkleTimerMs >= 580L) {
            sparkleTimerMs = 0L
            val sx = 160f + ((SystemClock.uptimeMillis() * 17) % 1600L)
            fx.ambientDrop(
                sx, 170f, ParticleStyle.SPARKLE,
                ColorUtils.setAlphaComponent(logic.currentMove.belt.color, 130),
                vx = 0f, vy = 48f, size = 10f, lifeMs = 2000L,
            )
        }

        logic.advance(dtMs, poses)

        if (logic.stage == TaekwondoStage.DEMO) {
            val secLeft = logic.stageSecondsLeft
            if (secLeft in 1..3 && secLeft != lastStageTick) {
                lastStageTick = secLeft
                if (settings.soundOn) sound.play(SoundFx.Sfx.TICK)
            }
        } else {
            lastStageTick = -1
        }

        for (ev in logic.consumeEvents()) {
            when (ev) {
                TaekwondoEvent.ENTER_PRACTICE -> {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
                    fx.popup("YOUR TURN — KIAI!", GameSpace.WIDTH / 2f, 188f, 0xFFFACC15.toInt(), 42f, 900L)
                }

                is TaekwondoEvent.REP_SCORED -> {
                    if (settings.soundOn) {
                        sound.play(if (ev.moveReps >= logic.repsPerMove) SoundFx.Sfx.PERFECT else SoundFx.Sfx.HIT)
                    }
                    val pose = poses[ev.slot]
                    val burstX = if (pose != null && ev.side != 0) {
                        (pose.hipCenter.x + ev.side * pose.torsoHeight * 1.05f).coerceIn(130f, 1790f)
                    } else {
                        GameSpace.WIDTH * (ev.slot + 1) / (logic.totalStrikes.size + 1)
                    }
                    val burstY = if (pose != null && ev.side != 0) {
                        (pose.hipCenter.y + logic.currentMove.targetYRatio * pose.torsoHeight).coerceIn(240f, 940f)
                    } else {
                        720f
                    }
                    val label = if (ev.moveReps >= logic.repsPerMove) "MASTERED!" else "KIAI! +1"
                    fx.popup(label, burstX, burstY - 40f, Palette.player(ev.slot), 40f, 700L)
                    fx.burst(burstX, burstY, ParticleStyle.SPARKLE, 14, logic.currentMove.belt.color, 280f, 13f, 700L)
                }

                is TaekwondoEvent.MOVE_MASTERED -> {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.UNLOCK)
                    fx.burst(GameSpace.WIDTH / 2f, 405f, ParticleStyle.SPARKLE, 24, 0xFF4ADE80.toInt(), 360f, 16f, 950L)
                }

                is TaekwondoEvent.MOVE_SKIPPED -> {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.MOVE)
                }

                TaekwondoEvent.SESSION_COMPLETE -> {
                    val bestStrikes = logic.totalStrikes.maxOrNull() ?: 0
                    val score = logic.masteredMoves * 2 + bestStrikes / 2
                    val target = curriculum.size * 2
                    outcomeRecord = progressRepo?.recordRound(
                        kind = kind,
                        score = score,
                        target = target,
                        won = logic.masteredMoves >= (curriculum.size / 2).coerceAtLeast(1),
                        bestStreak = logic.masteredMoves,
                    )
                    fx.confettiShower(GameSpace.WIDTH, 60)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
                }
            }
        }
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            !hasStarted && countdownRemainingMs == countdownTotalMs -> "Waiting for player"
            !hasStarted -> "Bow & Get Ready"
            logic.isComplete -> "${logic.earnedBeltTier().title} Complete"
            logic.stage == TaekwondoStage.DEMO -> "Watch Demo: ${logic.currentMove.title}"
            else -> "Taekwondo Practice"
        }
        val remainingApprox = (logic.totalMoves - logic.moveIndex) * 18
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = if (logic.isComplete) 0 else remainingApprox,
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
        ArcadeArt.drawAmbientVignette(canvas, 0x5C151326, 0x7A0C1628.toInt(), move.belt.color)
        drawTopHud(canvas, move)
        drawDojoCard(canvas, move)
        drawBeltTimeline(canvas, move.belt)
        drawLiveTargets(canvas, move)
        fx.draw(canvas)
    }

    private fun drawWaiting(canvas: Canvas) {
        ArcadeArt.drawGlassPill(canvas, 290f, 340f, 1630f, 690f, 44f, 0xE213182A.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawOutlinedText(canvas, "TAEKWONDO DOJO", GameSpace.WIDTH / 2f, 466f, 76f, Color.WHITE, outlineWidth = 8f)
        ArcadeArt.drawOutlinedText(canvas, "Stances  •  Blocks  •  Punches  •  Front, Side & Roundhouse Kicks", GameSpace.WIDTH / 2f, 538f, 30f, 0xFFFDE68A.toInt(), outlineWidth = 4f)
        ArcadeArt.drawOutlinedText(canvas, "Step into full view with hands and feet visible to bow in!", GameSpace.WIDTH / 2f, 610f, 32f, 0xFFBAE6FD.toInt(), outlineWidth = 4f)
    }

    private fun drawCountdown(canvas: Canvas) {
        val num = ceil(countdownRemainingMs / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((countdownRemainingMs % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        val cx = GameSpace.WIDTH / 2f
        val cy = 485f
        ArcadeArt.drawGlassPill(canvas, 390f, 230f, 1530f, 815f, 48f, 0xD813182A.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawArcRing(canvas, cx, cy, 148f, 18f, frac, 0x4436527A, kind.accentColor)
        ArcadeArt.drawOutlinedText(canvas, num.toString(), cx, cy + 56f, 175f, 0xFFFDE68A.toInt(), outlineWidth = 10f)
        ArcadeArt.drawOutlinedText(canvas, "CHA-RYEOT • BOW TO BEGIN!", cx, 718f, 46f, Color.WHITE, outlineWidth = 5f)
    }

    private fun drawTopHud(canvas: Canvas, move: TaekwondoMove) {
        val beltColor = move.belt.color
        // Left: Technique progress
        val prog = (logic.moveIndex + if (logic.stage == TaekwondoStage.MOVE_MASTERED) 1f else 0.35f) / logic.totalMoves.coerceAtLeast(1)
        ArcadeArt.drawGlassPill(canvas, 24f, 18f, 560f, 106f, 28f, 0xDC131B2E.toInt(), beltColor, 3f)
        shapes.bar(canvas, 46f, 74f, 492f, prog.coerceIn(0f, 1f), beltColor)
        ArcadeArt.drawOutlinedText(
            canvas,
            "MOVE ${logic.moveIndex + 1} / ${logic.totalMoves}  •  ${move.category.label}",
            48f, 56f, 24f, Color.WHITE, Paint.Align.LEFT, outlineWidth = 4f,
        )

        // Center: Belt tier + Korean name
        val cx = GameSpace.WIDTH / 2f
        ArcadeArt.drawGlassPill(canvas, cx - 225f, 18f, cx + 225f, 106f, 28f, 0xDC131B2E.toInt(), beltColor, 3.5f)
        ArcadeArt.drawOutlinedText(canvas, move.belt.shortTitle, cx, 55f, 24f, beltColor, outlineWidth = 3f)
        ArcadeArt.drawOutlinedText(canvas, move.koreanName.uppercase(), cx, 91f, 30f, Color.WHITE, outlineWidth = 4f)

        // Right: Strikes & Mastered count
        val totalAll = logic.totalStrikes.sum()
        ArcadeArt.drawGlassPill(canvas, 1360f, 18f, 1896f, 106f, 28f, 0xDC131B2E.toInt(), 0xFFFACC15.toInt(), 3f)
        ArcadeArt.drawOutlinedText(canvas, "$totalAll STRIKES  •  ${logic.masteredMoves} MASTERED", 1628f, 75f, 30f, 0xFFFDE68A.toInt(), outlineWidth = 4f)

        // Per-player live pills
        val count = logic.moveReps.size
        val pillW = 240f
        val gap = 20f
        val totalW = count * pillW + (count - 1).coerceAtLeast(0) * gap
        val startX = cx - totalW / 2f
        val isStance = move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE
        for (slot in 0 until count) {
            val l = startX + slot * (pillW + gap)
            val r = l + pillW
            val pColor = Palette.player(slot)
            val label = if (isStance) {
                "P${slot + 1}  ${(logic.stanceRatio(slot) * 100f).toInt()}%"
            } else {
                "P${slot + 1}  ${logic.moveReps[slot]} / ${logic.repsPerMove}"
            }
            ArcadeArt.drawGlassPill(canvas, l, 118f, r, 174f, 22f, 0xDC101829.toInt(), pColor, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, label, (l + r) / 2f, 158f, 30f, pColor, outlineWidth = 4f)
        }
    }

    private fun drawDojoCard(canvas: Canvas, move: TaekwondoMove) {
        val beltColor = move.belt.color
        val borderColor = when (logic.stage) {
            TaekwondoStage.DEMO -> 0xFFFACC15.toInt()
            TaekwondoStage.MOVE_MASTERED -> 0xFF4ADE80.toInt()
            else -> kind.accentColor
        }
        ArcadeArt.drawGlassPill(canvas, 210f, 196f, 1710f, 624f, 40f, 0xDE10192D.toInt(), borderColor, 4f)

        // Left: 3-Keyframe Animated Taekwondo Coach
        val gx = 445f
        val gy = 408f
        val pulse = 0.5f + 0.5f * sin(logic.sessionElapsedMs / 300f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = ColorUtils.setAlphaComponent(borderColor, 125)
        canvas.drawCircle(gx, gy, 114f + pulse * 16f, paint)
        paint.color = ColorUtils.setAlphaComponent(beltColor, 65)
        canvas.drawCircle(gx, gy, 102f, paint)
        paint.style = Paint.Style.FILL

        val firstUpdate = logic.lastUpdates.firstOrNull()
        val stanceStatus = if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE && logic.stage == TaekwondoStage.PRACTICE) {
            firstUpdate?.formStatus
        } else {
            null
        }
        activeGuide.draw(canvas, shapes, gx, gy, 74f, Color.WHITE, stanceStatus, logic.sessionElapsedMs / 210f)

        val coachCaption = if (logic.stage == TaekwondoStage.DEMO) {
            when (logic.demoStepIndex) {
                0 -> "STEP 1: READY STANCE"
                1 -> "STEP 2: CHAMBER"
                else -> "STEP 3: STRIKE!"
            }
        } else {
            move.motionHint
        }
        ArcadeArt.drawOutlinedText(canvas, coachCaption, gx, 594f, 21f, 0xFFFDE68A.toInt(), outlineWidth = 3f)

        // Center: 3-Step Coaching Breakdown or Live Practice Counter
        val infoX = 1015f
        ArcadeArt.drawGlassPill(canvas, infoX - 295f, 214f, infoX + 295f, 258f, 18f, 0xFF1A2238.toInt(), beltColor, 2f)
        ArcadeArt.drawOutlinedText(canvas, "${move.belt.title.uppercase()}  •  ${move.koreanName.uppercase()}", infoX, 245f, 20f, beltColor, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(canvas, move.title, infoX, 326f, 50f, Color.WHITE, outlineWidth = 6f)

        when (logic.stage) {
            TaekwondoStage.DEMO -> {
                ArcadeArt.drawOutlinedText(canvas, "WATCH THE 3-STEP TECHNIQUE", infoX, 366f, 21f, 0xFFBAE6FD.toInt(), outlineWidth = 3f)
                val steps = listOf(move.step1, move.step2, move.step3)
                val activeStep = logic.demoStepIndex
                steps.forEachIndexed { idx, text ->
                    val top = 386f + idx * 66f
                    val isActive = idx == activeStep
                    val rowBg = if (isActive) 0xCC2C2314.toInt() else 0xAA162236.toInt()
                    val rowBorder = if (isActive) 0xFFFACC15.toInt() else 0x555E7394
                    ArcadeArt.drawGlassPill(canvas, infoX - 355f, top, infoX + 355f, top + 54f, 16f, rowBg, rowBorder, if (isActive) 3f else 1.5f)
                    val txtColor = if (isActive) 0xFFFDE047.toInt() else 0xFFD9E6F7.toInt()
                    ArcadeArt.drawOutlinedText(canvas, "${idx + 1}.  $text", infoX - 332f, top + 36f, 22f, txtColor, Paint.Align.LEFT, outlineWidth = 3f)
                }
            }

            TaekwondoStage.PRACTICE -> {
                val rawCue = firstUpdate?.cue
                val liveLine = when {
                    rawCue != null && rawCue != move.cue -> rawCue
                    move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE -> "Match the green silhouette & hold!"
                    else -> {
                        val sideLabel = if ((firstUpdate?.nextSideHint ?: -1) < 0) "LEFT" else "RIGHT"
                        "Your turn! Strike the glowing $sideLabel target pad!"
                    }
                }
                val liveColor = when {
                    firstUpdate?.stanceAligned == true || firstUpdate?.repScored == true -> 0xFF4ADE80.toInt()
                    firstUpdate?.comboStage == 1 -> 0xFFFACC15.toInt()
                    else -> 0xFFFDE047.toInt()
                }
                ArcadeArt.drawOutlinedText(canvas, liveLine, infoX, 396f, 27f, liveColor, outlineWidth = 4f)

                if (move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) {
                    shapes.bar(canvas, infoX - 210f, 444f, 420f, logic.bestStanceRatio(), 0xFF4ADE80.toInt())
                } else {
                    val earned = logic.bestMoveReps()
                    val orbGap = 58f
                    val rowStart = infoX - ((logic.repsPerMove - 1) * orbGap) / 2f
                    for (i in 0 until logic.repsPerMove) {
                        val ox = rowStart + i * orbGap
                        val oy = 468f
                        val done = i < earned
                        paint.style = Paint.Style.FILL
                        paint.color = if (done) 0xFFFACC15.toInt() else 0x881A273D.toInt()
                        canvas.drawCircle(ox, oy, 20f, paint)
                        paint.style = Paint.Style.STROKE
                        paint.strokeWidth = 3.5f
                        paint.color = if (done) 0xFFEF4444.toInt() else 0x667890B0
                        canvas.drawCircle(ox, oy, 20f, paint)
                        paint.style = Paint.Style.FILL
                        if (done) ArcadeArt.drawOutlinedText(canvas, "★", ox, oy + 9f, 22f, Color.WHITE, outlineWidth = 3f)
                    }
                }

                ArcadeArt.drawOutlinedText(canvas, move.cue, infoX, 540f, 22f, 0xFFD9E6F7.toInt(), outlineWidth = 3f)
                logic.nextMove?.let { nxt ->
                    ArcadeArt.drawOutlinedText(canvas, "NEXT TECHNIQUE: ${nxt.title} (${nxt.koreanName})", infoX, 586f, 21f, 0xFF93C5FD.toInt(), outlineWidth = 3f)
                }
            }

            TaekwondoStage.MOVE_MASTERED -> {
                ArcadeArt.drawOutlinedText(canvas, "TECHNIQUE MASTERED!  ★", infoX, 434f, 46f, 0xFF4ADE80.toInt(), outlineWidth = 6f)
                logic.nextMove?.let { nxt ->
                    ArcadeArt.drawOutlinedText(canvas, "UP NEXT: ${nxt.title} (${nxt.belt.shortTitle})", infoX, 514f, 28f, 0xFFFDE68A.toInt(), outlineWidth = 4f)
                }
            }

            TaekwondoStage.COMPLETE -> Unit
        }

        // Right: Mastery / Demo Countdown Ring
        val rx = 1525f
        val ry = 408f
        when (logic.stage) {
            TaekwondoStage.DEMO -> {
                ArcadeArt.drawArcRing(canvas, rx, ry, 88f, 16f, logic.demoRemainingFraction, 0x55293A56, 0xFFFACC15.toInt())
                ArcadeArt.drawOutlinedText(canvas, "${logic.stageSecondsLeft}s", rx, ry + 14f, 48f, Color.WHITE, outlineWidth = 4f)
                ArcadeArt.drawOutlinedText(canvas, "WATCH", rx, ry + 54f, 21f, 0xFFFACC15.toInt(), outlineWidth = 3f)
            }

            TaekwondoStage.PRACTICE -> {
                val isStance = move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE
                val progress = if (isStance) {
                    logic.bestStanceRatio()
                } else {
                    logic.bestMoveReps().toFloat() / logic.repsPerMove.coerceAtLeast(1)
                }
                val centerTxt = if (isStance) "${(progress * 100f).toInt()}%" else "${logic.bestMoveReps()}/${logic.repsPerMove}"
                val subTxt = when (move.category) {
                    TaekwondoCategory.STANCE -> "HOLD"
                    TaekwondoCategory.KICK -> "KICKS"
                    TaekwondoCategory.BLOCK -> "BLOCKS"
                    else -> "STRIKES"
                }
                ArcadeArt.drawArcRing(canvas, rx, ry, 88f, 16f, progress.coerceIn(0f, 1f), 0x55293A56, borderColor)
                ArcadeArt.drawOutlinedText(canvas, centerTxt, rx, ry + 14f, 44f, Color.WHITE, outlineWidth = 4f)
                ArcadeArt.drawOutlinedText(canvas, subTxt, rx, ry + 54f, 21f, borderColor, outlineWidth = 3f)
            }

            TaekwondoStage.MOVE_MASTERED -> {
                ArcadeArt.drawArcRing(canvas, rx, ry, 88f, 16f, 1f, 0x55293A56, 0xFF4ADE80.toInt())
                ArcadeArt.drawOutlinedText(canvas, "✓", rx, ry + 20f, 64f, 0xFF4ADE80.toInt(), outlineWidth = 4f)
                ArcadeArt.drawOutlinedText(canvas, "OSS!", rx, ry + 58f, 21f, 0xFF4ADE80.toInt(), outlineWidth = 3f)
            }

            TaekwondoStage.COMPLETE -> Unit
        }
    }

    /** Floating Taekwondo strike/kick pad beside each player during practice so aims are crystal-clear. */
    private fun drawLiveTargets(canvas: Canvas, move: TaekwondoMove) {
        if (logic.stage != TaekwondoStage.PRACTICE || move.trackingKind == TaekwondoTrackingKind.HOLD_STANCE) return
        val pulse = 0.5f + 0.5f * sin(logic.sessionElapsedMs / 180f)
        lastPoses.forEach { (slot, pose) ->
            val hintSide = logic.lastUpdates.getOrNull(slot)?.nextSideHint?.takeIf { it != 0 } ?: -1
            val tx = (pose.hipCenter.x + hintSide * pose.torsoHeight * 1.12f).coerceIn(130f, 1790f)
            val ty = (pose.hipCenter.y + move.targetYRatio * pose.torsoHeight).coerceIn(784f, 965f)
            val outerR = 46f + pulse * 6f
            paint.style = Paint.Style.FILL
            paint.color = 0xAAEF4444.toInt()
            canvas.drawCircle(tx, ty, outerR, paint)
            paint.color = 0xDDFACC15.toInt()
            canvas.drawCircle(tx, ty, outerR * 0.62f, paint)
            paint.color = 0xFFFFFFFF.toInt()
            canvas.drawCircle(tx, ty, outerR * 0.28f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 4f
            paint.color = 0xFFFDE047.toInt()
            canvas.drawCircle(tx, ty, outerR + 8f, paint)
            paint.style = Paint.Style.FILL
            ArcadeArt.drawOutlinedText(canvas, "HIT TARGET", tx, ty - outerR - 14f, 20f, 0xFFFDE68A.toInt(), outlineWidth = 3f)
        }
    }

    private fun drawBeltTimeline(canvas: Canvas, activeBelt: TaekwondoBeltTier) {
        val tiers = TaekwondoBeltTier.entries
        val chipW = 285f
        val gap = 18f
        val totalW = tiers.size * chipW + (tiers.size - 1) * gap
        val startX = (GameSpace.WIDTH - totalW) / 2f
        val top = 640f
        val bottom = 690f
        tiers.forEachIndexed { idx, tier ->
            val l = startX + idx * (chipW + gap)
            val r = l + chipW
            val active = tier == activeBelt
            val done = tier.ordinal < activeBelt.ordinal
            val bg = when {
                active -> ColorUtils.setAlphaComponent(tier.color, 72)
                done -> 0xBB16332D.toInt()
                else -> 0xB8111D32.toInt()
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
            val label = if (done) "✓ ${tier.shortTitle}" else tier.shortTitle
            ArcadeArt.drawGlassPill(canvas, l, top, r, bottom, 18f, bg, border, if (active) 3.5f else 2f)
            ArcadeArt.drawOutlinedText(canvas, label, (l + r) / 2f, top + 33f, 21f, txtCol, outlineWidth = 3f)
        }
    }

    private fun drawCompletion(canvas: Canvas) {
        val center = GameSpace.WIDTH / 2f
        val belt = logic.earnedBeltTier()
        ArcadeArt.drawGradientBackdrop(canvas, 0xFF151428.toInt(), 0xFF2E1624.toInt())
        ArcadeArt.drawGlassPill(canvas, 358f, 44f, 1562f, 772f, 44f, 0xEA121A2E.toInt(), belt.color, 5f)
        ArcadeArt.drawGlassPill(canvas, center - 310f, 74f, center + 310f, 134f, 26f, 0xFF281928.toInt(), belt.color, 3f)
        ArcadeArt.drawOutlinedText(canvas, "TAEKWONDO DOJO  •  BELT TEST COMPLETE", center, 117f, 27f, Color.WHITE, outlineWidth = 4f)
        ArcadeArt.drawOutlinedText(canvas, "${belt.title.uppercase()} EARNED!", center, 238f, 92f, belt.color, outlineWidth = 9f)

        val totalAll = logic.totalStrikes.sum()
        val stars = outcomeRecord?.starsEarned ?: when {
            logic.masteredMoves >= curriculum.size * 0.8f -> 3
            logic.masteredMoves >= curriculum.size * 0.45f -> 2
            else -> 1
        }
        ArcadeArt.drawOutlinedText(
            canvas,
            "${logic.masteredMoves} / ${logic.totalMoves} Techniques Mastered  •  $totalAll Strikes Landed",
            center, 312f, 34f, 0xFFDCE8FA.toInt(), outlineWidth = 4f,
        )

        for (i in 0 until 3) {
            val sx = center + (i - 1) * 140f
            val sy = if (i == 1) 418f else 434f
            val delay = i * 200L
            val anim = ((completeElapsedMs - delay).coerceAtLeast(0L) / 260f).coerceIn(0f, 1f)
            val earned = i < stars
            val scale = if (earned) 0.7f + 0.35f * sin(anim * PI * 0.5).toFloat() else 0.9f
            val outer = (if (i == 1) 62f else 52f) * scale
            ArcadeArt.drawStar(canvas, sx, sy, outer, outer * 0.45f, if (earned) 0xFFFFD166.toInt() else 0x44364B6B, if (earned) 0xFFFFF7D6.toInt() else 0x88647E9E.toInt(), 4f)
        }
        ArcadeArt.drawOutlinedText(canvas, "Gamsahamnida! Great spirit & Taekwondo discipline!", center, 555f, 34f, 0xFFFDE68A.toInt(), outlineWidth = 4f)

        val count = logic.totalStrikes.size
        val cardW = if (count >= 4) 256f else 280f
        val gap = if (count >= 4) 18f else 26f
        val totalW = count * cardW + (count - 1).coerceAtLeast(0) * gap
        val startX = center - totalW / 2f
        for (slot in 0 until count) {
            val l = startX + slot * (cardW + gap)
            val r = l + cardW
            val pColor = Palette.player(slot)
            ArcadeArt.drawGlassPill(canvas, l, 624f, r, 748f, 26f, 0xEE152940.toInt(), pColor, 3f)
            ArcadeArt.drawOutlinedText(canvas, "Player ${slot + 1}", (l + r) / 2f, 672f, 30f, pColor, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(canvas, "${logic.totalStrikes[slot]} strikes", (l + r) / 2f, 720f, 28f, Color.WHITE, outlineWidth = 4f)
        }
    }
}
