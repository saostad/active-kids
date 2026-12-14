package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.audio.VoiceCue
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
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin

internal data class BreathState(val level: Float, val inhaling: Boolean)

internal fun computeBreathState(restElapsedMs: Long): BreathState {
    val cycleMs = 6000L
    val phase = (restElapsedMs.coerceAtLeast(0L) % cycleMs) / cycleMs.toFloat()
    val inhaling = phase < 0.5f
    val halfT = if (inhaling) phase * 2f else (1f - phase) * 2f
    val level = ((1f - cos(halfT * PI.toFloat())) / 2f).coerceIn(0f, 1f)
    return BreathState(level, inhaling)
}

internal enum class WorkoutStage { REST, WORK, COMPLETE }

internal sealed interface WorkoutEvent {
    data object ENTER_WORK : WorkoutEvent
    data object ENTER_REST : WorkoutEvent
    data class REP_SCORED(val slot: Int, val stepReps: Int, val totalReps: Int) : WorkoutEvent
    data object SESSION_COMPLETE : WorkoutEvent
}

internal class MorningWorkoutLogic(
    private val schedule: List<ScheduledWorkoutStep>,
    private val tolerance: Float,
    playerCount: Int,
) {
    var stepIndex = 0
        private set
    var stage = if (schedule.first().restMs == 0L) WorkoutStage.WORK else WorkoutStage.REST
        private set
    var stageElapsedMs = 0L
        private set
    private val totalDurationMs = schedule.sumOf { it.totalMs }
    var elapsedMs = 0L
        private set

    val totalReps = IntArray(playerCount.coerceAtLeast(1))
    val stepReps = IntArray(playerCount.coerceAtLeast(1))
    val stretchSeconds = IntArray(playerCount.coerceAtLeast(1))
    private val stretchMsAccum = LongArray(playerCount.coerceAtLeast(1))
    var caloriesBurned = 0f
        private set

    private val detectors = Array(playerCount.coerceAtLeast(1)) { ExerciseRepDetector(schedule.first().exercise) }
    val lastUpdates = arrayOfNulls<TrackUpdate>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<WorkoutEvent>()

    val currentStep: ScheduledWorkoutStep get() = schedule[stepIndex.coerceIn(0, schedule.lastIndex)]
    val nextStep: ScheduledWorkoutStep? get() = schedule.getOrNull(stepIndex + 1)
    val totalSteps: Int get() = schedule.size
    val isComplete: Boolean get() = stage == WorkoutStage.COMPLETE

    val remainingSessionSeconds: Int
        get() = ceil(((totalDurationMs - elapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    val stageSecondsLeft: Int
        get() {
            val dur = if (stage == WorkoutStage.REST) currentStep.restMs else currentStep.workMs
            return ceil(((dur - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
        }

    val stageProgress: Float
        get() {
            val dur = (if (stage == WorkoutStage.REST) currentStep.restMs else currentStep.workMs).coerceAtLeast(1L)
            return (stageElapsedMs.toFloat() / dur).coerceIn(0f, 1f)
        }

    val sessionProgress: Float
        get() = if (totalDurationMs <= 0L) 1f else (elapsedMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)

    fun consumeEvents(): List<WorkoutEvent> = events.toList().also { events.clear() }

    internal fun jumpTo(targetStepIndex: Int, targetStage: WorkoutStage) {
        stepIndex = targetStepIndex.coerceIn(0, schedule.lastIndex)
        stage = if (targetStage == WorkoutStage.REST && currentStep.restMs <= 0L) WorkoutStage.WORK else targetStage
        stageElapsedMs = 0L
        stepReps.fill(0)
        detectors.forEach { it.reset(currentStep.exercise) }
        lastUpdates.fill(null)
        events.clear()
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == WorkoutStage.COMPLETE || dtMs <= 0L) return

        var remainingDt = dtMs
        while (remainingDt > 0L && stage != WorkoutStage.COMPLETE) {
            val stageDur = if (stage == WorkoutStage.REST) currentStep.restMs else currentStep.workMs
            val chunk = if (stageDur <= 0L) 0L else remainingDt.coerceAtMost((stageDur - stageElapsedMs).coerceAtLeast(1L))
            remainingDt -= chunk
            elapsedMs += chunk
            stageElapsedMs += chunk

            if (stage == WorkoutStage.WORK && poses.isNotEmpty()) {
                caloriesBurned += currentStep.exercise.kcalPerMin * (chunk / 60_000f)
            }

            for (slot in totalReps.indices) {
                val update = detectors[slot].update(chunk, poses[slot], tolerance)
                lastUpdates[slot] = update
                if (stage == WorkoutStage.WORK) {
                    if (update.repAdded) {
                        stepReps[slot]++
                        totalReps[slot]++
                        events += WorkoutEvent.REP_SCORED(slot, stepReps[slot], totalReps[slot])
                    }
                    if (update.stretchAligned) {
                        stretchMsAccum[slot] += chunk
                        stretchSeconds[slot] = (stretchMsAccum[slot] / 1000L).toInt()
                    }
                }
            }

            if (stage == WorkoutStage.REST && stageElapsedMs >= currentStep.restMs) {
                stage = WorkoutStage.WORK
                stageElapsedMs = 0L
                stepReps.fill(0)
                detectors.forEach { it.reset(currentStep.exercise) }
                events += WorkoutEvent.ENTER_WORK
            } else if (stage == WorkoutStage.WORK && stageElapsedMs >= currentStep.workMs) {
                if (stepIndex + 1 >= schedule.size) {
                    stage = WorkoutStage.COMPLETE
                    stageElapsedMs = 0L
                    events += WorkoutEvent.SESSION_COMPLETE
                } else {
                    stepIndex++
                    stepReps.fill(0)
                    detectors.forEach { it.reset(currentStep.exercise) }
                    if (currentStep.restMs > 0L) {
                        stage = WorkoutStage.REST
                        stageElapsedMs = 0L
                        events += WorkoutEvent.ENTER_REST
                    } else {
                        stage = WorkoutStage.WORK
                        stageElapsedMs = 0L
                        events += WorkoutEvent.ENTER_WORK
                    }
                }
            }
        }
    }
}

internal class MorningWorkoutGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
) : Game {
    override val kind = GameKind.MORNING_WORKOUT

    private val durationMinutes = settings.workoutDuration.minutes
    private val schedule = WorkoutSessionPlanner.buildSchedule(
        duration = settings.workoutDuration,
        workSeconds = settings.workoutWorkSeconds,
        restSeconds = settings.workoutRestSeconds,
    )
    private val logic = MorningWorkoutLogic(
        schedule = schedule,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
    )

    private val countdownTotalMs = settings.countdownSeconds * 1000L
    private var countdownRemainingMs = countdownTotalMs
    private var hasStarted = false
    private var lastCountdownTick = -1
    private var lastStageTick = -1
    private var lastBreathInhaling: Boolean? = null
    private var announcedHalfway = false
    private var sparkleTimerMs = 0L
    private var outcomeRecord: RoundOutcomeRecord? = null
    private val coachCue = CoachCue(610, 37f)
    private val participants = sortedSetOf<Int>()
    private var completeElapsedMs = 0L

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    /** Smoothly animated pose guide between guideA and guideB, or breathing motion during REST. */
    internal val activeGuide: PoseGuide
        get() {
            val ex = logic.currentStep.exercise
            if (logic.stage == WorkoutStage.REST) {
                val breath = currentBreath()
                val exhale = if (ex.seated) WorkoutGuides.BREATHE_SEATED_EXHALE else WorkoutGuides.BREATHE_EXHALE
                val inhale = if (ex.seated) WorkoutGuides.BREATHE_SEATED_INHALE else WorkoutGuides.BREATHE_INHALE
                return exhale.lerp(inhale, breath.level)
            }
            if (ex.trackingKind == ExerciseTrackingKind.HOLD_STRETCH || ex.guideA == ex.guideB) {
                return ex.guideA
            }
            val period = (ex.tempoMs * 2L).coerceAtLeast(400L)
            val cycle = (logic.elapsedMs % period).toFloat() / period
            val tri = 1f - abs(2f * cycle - 1f)
            val eased = ((1f - cos(tri * PI.toFloat())) / 2f).coerceIn(0f, 1f)
            return ex.guideA.lerp(ex.guideB, eased)
        }

    internal fun debugJumpTo(exerciseName: String?, restStage: Boolean) {
        hasStarted = true
        countdownRemainingMs = 0L
        val targetIdx = when {
            exerciseName == null -> if (restStage && schedule.size > 1) 1 else 0
            exerciseName.equals("COOLDOWN", ignoreCase = true) ->
                schedule.indexOfFirst { it.exercise.phase == WorkoutPhase.COOLDOWN }.takeIf { it >= 0 } ?: 0
            exerciseName.equals("SEATED", ignoreCase = true) ->
                schedule.indexOfFirst { it.exercise.seated }.takeIf { it >= 0 } ?: 0
            else -> schedule.indexOfFirst { it.exercise.name.equals(exerciseName, ignoreCase = true) }
                .takeIf { it >= 0 } ?: if (restStage && schedule.size > 1) 1 else 0
        }
        val targetStage = if (restStage && schedule[targetIdx].restMs > 0L) WorkoutStage.REST else WorkoutStage.WORK
        logic.jumpTo(targetIdx, targetStage)
    }

    private fun currentBreath(): BreathState = computeBreathState(logic.stageElapsedMs)

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val currentMusic: SoundFx.Music? get() = if (musicActive) logic.currentStep.exercise.phase.music else null
    override val currentMusicPlaylist: List<SoundFx.Music>
        get() = if (musicActive) logic.currentStep.exercise.phase.playlist else emptyList()

    override fun animateResults(dtMs: Long) {
        completeElapsedMs += dtMs
        fx.update(dtMs)
    }

    /** Game time for ambient particles: it only advances in [update], so it freezes on pause. */
    private var ambientClockMs = 0L

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        ambientClockMs += dtMs
        if (logic.isComplete) return
        players.forEach { if (it.slot in logic.totalReps.indices) participants.add(it.slot) }

        val poses = if (transform == null) emptyMap() else buildMap {
            players.forEach { p ->
                if (p.slot in 0 until settings.maxPlayers) {
                    p.motionPose(transform, settings.landmarkVisibility)?.let { put(p.slot, it) }
                }
            }
        }

        if (!hasStarted) {
            if (poses.isEmpty()) return
            if (countdownRemainingMs > 0L) {
                countdownRemainingMs = (countdownRemainingMs - dtMs).coerceAtLeast(0L)
                val sec = ceil(countdownRemainingMs / 1000.0).toInt()
                if (sec > 0 && sec != lastCountdownTick) {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.TICK)
                    VoiceCue.forCountdown(sec)?.let { sound.speak(it, interrupt = true) }
                    lastCountdownTick = sec
                }
                if (countdownRemainingMs > 0L) return
            }
            hasStarted = true
            if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
            sound.speak(VoiceCue.WORKOUT_GO, interrupt = true)
            lastBreathInhaling = null
            announcedHalfway = false
        }

        sparkleTimerMs += dtMs
        if (sparkleTimerMs >= 520L) {
            sparkleTimerMs = 0L
            val sx = 140f + ((ambientClockMs * 13) % 1640L)
            fx.ambientDrop(
                sx, 175f, ParticleStyle.SPARKLE,
                ColorUtils.setAlphaComponent(logic.currentStep.exercise.phase.accentColor, 130),
                vx = 0f, vy = 52f, size = 11f, lifeMs = 2100L,
            )
        }

        logic.advance(dtMs, poses)

        // Breathing voice cues during rest breaks and cool-down stretches
        val isBreathingStage = logic.stage == WorkoutStage.REST ||
            (logic.stage == WorkoutStage.WORK && logic.currentStep.exercise.phase == WorkoutPhase.COOLDOWN)
        if (isBreathingStage && logic.stageElapsedMs >= 2_500L && logic.stageSecondsLeft > 3) {
            val inhaling = currentBreath().inhaling
            if (inhaling != lastBreathInhaling) {
                lastBreathInhaling = inhaling
                sound.speak(
                    if (inhaling) VoiceCue.BREATHE_IN else VoiceCue.BREATHE_OUT,
                    minGapMs = 2_800L,
                )
            }
        }
        if (logic.stage == WorkoutStage.WORK &&
            logic.currentStep.exercise.phase != WorkoutPhase.COOLDOWN &&
            !announcedHalfway &&
            logic.currentStep.workMs >= 25_000L &&
            logic.stageProgress >= 0.5f
        ) {
            announcedHalfway = true
            sound.speak(VoiceCue.WORKOUT_HALFWAY, minGapMs = 3_000L)
        }

        val secLeft = logic.stageSecondsLeft
        if (secLeft in 1..3 && secLeft != lastStageTick) {
            lastStageTick = secLeft
            if (settings.soundOn) sound.play(SoundFx.Sfx.TICK)
            VoiceCue.forCountdown(secLeft)?.let { sound.speak(it, interrupt = true) }
        } else if (secLeft > 3) {
            lastStageTick = -1
        }

        for (ev in logic.consumeEvents()) {
            when (ev) {
                is WorkoutEvent.REP_SCORED -> {
                    if (settings.soundOn) {
                        sound.play(if (ev.stepReps % 5 == 0) SoundFx.Sfx.COMBO_UP else SoundFx.Sfx.COLLECT)
                    }
                    val cx = GameSpace.WIDTH * (ev.slot + 1) / (logic.totalReps.size + 1)
                    val label = if (ev.stepReps % 5 == 0) {
                        tr("${ev.stepReps} REPS!", "${ev.stepReps} حرکت!")
                    } else {
                        tr("+1 REP", "+۱ حرکت")
                    }
                    fx.popup(label, cx, 710f, Palette.player(ev.slot), if (ev.stepReps % 5 == 0) 44f else 34f, 650L)
                    if (ev.stepReps % 5 == 0) {
                        fx.burst(cx, 660f, ParticleStyle.SPARKLE, 12, 0xFFFFD166.toInt(), 240f, 12f, 700L)
                    }
                }
                WorkoutEvent.ENTER_WORK -> {
                    lastStageTick = -1
                    lastBreathInhaling = null
                    announcedHalfway = false
                    if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
                    sound.speak(VoiceCue.WORKOUT_GO, interrupt = true)
                    val goLabel = tr(
                        "GO! ${logic.currentStep.exercise.title.uppercase()}",
                        "بزن بریم! ${logic.currentStep.exercise.title}",
                    )
                    fx.popup(goLabel, GameSpace.WIDTH / 2f, 190f, 0xFF7BF1A8.toInt(), 42f, 950L)
                }
                WorkoutEvent.ENTER_REST -> {
                    lastStageTick = -1
                    lastBreathInhaling = null
                    announcedHalfway = false
                    if (settings.soundOn) sound.play(SoundFx.Sfx.UNLOCK)
                    sound.speak(VoiceCue.WORKOUT_REST, interrupt = true)
                    fx.burst(GameSpace.WIDTH / 2f, 405f, ParticleStyle.SPARKLE, 14, 0xFFBAE6FD.toInt(), 260f, 14f, 900L)
                }
                WorkoutEvent.SESSION_COMPLETE -> {
                    val bestReps = logic.totalReps.maxOrNull() ?: 0
                    val bestStretch = logic.stretchSeconds.maxOrNull() ?: 0
                    val score = bestReps + bestStretch / 2
                    val target = (schedule.size * 3).coerceAtLeast(10)
                    outcomeRecord = progressRepo?.recordRound(kind, score, target = target, won = true, bestStreak = bestReps)
                    fx.confettiShower(GameSpace.WIDTH, 54)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
                    sound.speak(VoiceCue.WORKOUT_COMPLETE, interrupt = true)
                }
            }
        }
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            !hasStarted && countdownRemainingMs == countdownTotalMs -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.isComplete -> tr("Workout Complete", "ورزش کامل شد")
            else -> tr("$durationMinutes min Morning Workout", "ورزش صبحگاهی ${AppLocale.num(durationMinutes)} دقیقه‌ای")
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = logic.remainingSessionSeconds,
            scores = logic.totalReps.toList(),
            statusBadge = logic.currentStep.exercise.phase.title,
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

        val step = logic.currentStep
        val accent = step.exercise.phase.accentColor
        if (logic.stage == WorkoutStage.REST) {
            ArcadeArt.drawAmbientVignette(canvas, 0x660A2438, 0x84071A2C.toInt(), 0xFF2DD4BF.toInt())
        } else {
            ArcadeArt.drawAmbientVignette(canvas, 0x5C121D33, 0x7A0C182D.toInt(), accent)
        }
        drawTopHud(canvas, step, accent)
        drawCoachCard(canvas, step, accent)
        drawPhaseTimeline(canvas, step.exercise.phase)
        fx.draw(canvas)
    }

    private fun drawWaiting(canvas: Canvas) {
        ArcadeArt.drawGlassPill(canvas, 300f, 345f, 1620f, 685f, 44f, 0xDF101E34.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawDisplayText(canvas, tr("$durationMinutes-Minute Morning Workout", "ورزش صبحگاهی $durationMinutes دقیقه‌ای"), GameSpace.WIDTH / 2f, 475f, 72f, Color.WHITE, outlineWidth = 7f)
        ArcadeArt.drawOutlinedText(canvas, tr("Warm-Up  •  Cardio Wake-Up  •  Strength  •  Cool-Down Stretch", "گرم‌کردن  •  هوازی پرانرژی  •  قدرتی  •  کشش سرد کردن"), GameSpace.WIDTH / 2f, 546f, 32f, 0xFFFDE68A.toInt(), outlineWidth = 4f)
        ArcadeArt.drawOutlinedText(canvas, tr("Step into full view with head, hands, and feet visible to start", "برای شروع کامل وارد کادر شو تا سر، دست‌ها و پاها دیده شوند"), GameSpace.WIDTH / 2f, 614f, 32f, 0xFFBAE6FD.toInt(), outlineWidth = 4f)
    }

    private fun drawCountdown(canvas: Canvas) {
        val num = ceil(countdownRemainingMs / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((countdownRemainingMs % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        val cx = GameSpace.WIDTH / 2f
        val cy = 485f
        ArcadeArt.drawGlassPill(canvas, 390f, 230f, 1530f, 815f, 48f, 0xD2101D34.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawArcRing(canvas, cx, cy, 148f, 18f, frac, 0x4436527A, kind.accentColor)
        ArcadeArt.drawDisplayText(canvas, num.toString(), cx, cy + 60f, 175f, 0xFFFDE68A.toInt(), outlineWidth = 10f)
        ArcadeArt.drawOutlinedText(canvas, tr("$durationMinutes-Minute Morning Workout", "ورزش صبحگاهی $durationMinutes دقیقه‌ای"), cx, 718f, 46f, Color.WHITE, outlineWidth = 5f)
    }

    private fun drawTopHud(canvas: Canvas, step: ScheduledWorkoutStep, accent: Int) {
        // Left: Exercise progress
        ArcadeArt.drawGlassPill(canvas, 24f, 18f, 560f, 106f, 28f, 0xD8111D32.toInt(), accent, 3f)
        shapes.bar(canvas, 46f, 74f, 492f, logic.sessionProgress, accent)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "EXERCISE ${step.index + 1} / ${logic.totalSteps}  •  ${step.exercise.phase.title.uppercase()}",
                "تمرین ${step.index + 1} از ${logic.totalSteps}  •  ${step.exercise.phase.title}",
            ),
            48f, 56f, 24f, Color.WHITE, Paint.Align.LEFT, outlineWidth = 4f,
        )

        // Center: Session clock
        val cx = GameSpace.WIDTH / 2f
        val rem = logic.remainingSessionSeconds
        ArcadeArt.drawGlassPill(canvas, cx - 190f, 18f, cx + 190f, 106f, 28f, 0xDD111D32.toInt(), accent, 3.5f)
        ArcadeArt.drawDisplayText(canvas, "%d:%02d".format(Locale.US, rem / 60, rem % 60), cx, 84f, 56f, Color.WHITE, outlineWidth = 6f)

        // Right: Reps & kcal burned
        val totalAllReps = logic.totalReps.sum()
        val kcal = logic.caloriesBurned.toInt()
        ArcadeArt.drawGlassPill(canvas, 1360f, 18f, 1896f, 106f, 28f, 0xD8111D32.toInt(), 0xFF7BF1A8.toInt(), 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("$totalAllReps REPS  •  ~$kcal KCAL", "$totalAllReps تکرار  •  ~$kcal کالری"), 1628f, 75f, 32f, 0xFF7BF1A8.toInt(), outlineWidth = 4f)

        // Per-player live pill row
        val count = participants.size
        val pillW = 240f
        val gap = 20f
        val totalW = count * pillW + (count - 1).coerceAtLeast(0) * gap
        val startX = cx - totalW / 2f
        val isStretch = step.exercise.trackingKind == ExerciseTrackingKind.HOLD_STRETCH
        for ((index, slot) in participants.withIndex()) {
            val l = startX + index * (pillW + gap)
            val r = l + pillW
            val pColor = Palette.player(slot)
            val tag = AppLocale.playerTag(slot)
            val statLabel = if (isStretch) {
                tr("$tag  ${logic.stretchSeconds[slot]}s", "$tag  ${logic.stretchSeconds[slot]} ث")
            } else {
                tr("$tag  ${logic.stepReps[slot]} REPS", "$tag  ${logic.stepReps[slot]} تکرار")
            }
            ArcadeArt.drawGlassPill(canvas, l, 118f, r, 174f, 22f, 0xD8101C30.toInt(), pColor, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, statLabel, (l + r) / 2f, 158f, 32f, pColor, outlineWidth = 4f)
        }
    }

    private fun drawCoachPanels(canvas: Canvas, accent: Int) {
        ArcadeArt.drawGlassPill(canvas, 50f, 200f, 560f, 860f, 40f, 0xDE0F1E32.toInt(), accent, 4f)
        ArcadeArt.drawGlassPill(canvas, 1190f, 200f, 1870f, 690f, 40f, 0xDE0F1E32.toInt(), accent, 4f)
    }

    private fun drawCoachCard(canvas: Canvas, step: ScheduledWorkoutStep, accent: Int) {
        if (logic.stage == WorkoutStage.REST) {
            drawRestCoachCard(canvas, step)
            return
        }

        val ex = step.exercise
        drawCoachPanels(canvas, accent)

        // Left: Animated coach guide + floor mat (when seated) + motion hint
        val gx = 305f
        val gy = if (ex.seated) 432f else 398f
        val pulse = 0.5f + 0.5f * sin(logic.elapsedMs / 320f)
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = ColorUtils.setAlphaComponent(accent, 115)
        canvas.drawCircle(gx, gy - (if (ex.seated) 34f else 0f), 118f + pulse * 16f, paint)
        paint.color = ColorUtils.setAlphaComponent(accent, 55)
        canvas.drawCircle(gx, gy - (if (ex.seated) 34f else 0f), 104f, paint)
        paint.style = Paint.Style.FILL

        if (ex.seated) {
            drawSeatedFloorMat(canvas, gx, 492f)
        }

        val firstUpdate = logic.lastUpdates.firstOrNull()
        val guideStatus = if (ex.trackingKind == ExerciseTrackingKind.HOLD_STRETCH) firstUpdate?.stretchStatus else null
        activeGuide.draw(canvas, shapes, gx, gy, if (ex.seated) 80f else 76f, Color.WHITE, guideStatus, logic.elapsedMs / 220f)
        ArcadeArt.drawOutlinedText(canvas, ex.motionHint, gx, 586f, 21f, 0xFFFDE68A.toInt(), outlineWidth = 3f)

        // Center: Exercise info & live form feedback
        val infoX = 1530f
        ArcadeArt.drawGlassPill(canvas, infoX - 270f, 222f, infoX + 270f, 268f, 18f, 0xFF193048.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("$durationMinutes MIN MORNING  •  ${ex.phase.title.uppercase()}", "ورزش $durationMinutes دقیقه‌ای  •  ${ex.phase.title}"),
            infoX, 254f, 21f, accent, outlineWidth = 3f,
        )

        ArcadeArt.drawOutlinedText(canvas, ex.title, infoX, 342f, 43f, Color.WHITE, outlineWidth = 6f)

        val liveLine = firstUpdate?.cue ?: ex.cue
        val liveColor = if (firstUpdate?.stretchAligned == true) 0xFF4ADE80.toInt() else 0xFFFDE047.toInt()
        coachCue.draw(canvas, liveLine, infoX, 374f, liveColor)

        if (ex.seated) {
            ArcadeArt.drawGlassPill(canvas, infoX - 185f, 550f, infoX + 185f, 592f, 16f, 0xFF132E3C.toInt(), 0xFF5EEAD4.toInt(), 2.5f)
            ArcadeArt.drawOutlinedText(canvas, tr("⬇  SIT ON THE GROUND", "⬇  روی زمین بنشین"), infoX, 580f, 21f, 0xFF5EEAD4.toInt(), outlineWidth = 3f)
        }

        logic.nextStep?.let { nxt ->
            ArcadeArt.drawOutlinedText(canvas, tr("Next: ${nxt.exercise.title}", "بعدی: ${nxt.exercise.title}"), infoX, 645f, 30f, 0xFF93C5FD.toInt(), outlineWidth = 3f)
        }

        // Right: Work interval countdown ring
        val rx = gx
        val ry = 740f
        val ringProg = 1f - logic.stageProgress
        ArcadeArt.drawArcRing(canvas, rx, ry, 88f, 16f, ringProg, 0x5529405C, accent)
        ArcadeArt.drawOutlinedText(canvas, tr("${logic.stageSecondsLeft}s", "${logic.stageSecondsLeft} ث"), rx, ry + 14f, 48f, Color.WHITE, outlineWidth = 4f)
        val badgeText = if (ex.trackingKind == ExerciseTrackingKind.HOLD_STRETCH) tr("HOLD", "نگه دار") else tr("WORK", "تمرین")
        ArcadeArt.drawOutlinedText(canvas, badgeText, rx, ry + 54f, 21f, accent, outlineWidth = 3f)
    }

    private fun drawRestCoachCard(canvas: Canvas, step: ScheduledWorkoutStep) {
        val ex = step.exercise
        val breath = currentBreath()
        val breathColor = if (breath.inhaling) 0xFF5EEAD4.toInt() else 0xFF7DD3FC.toInt()
        drawCoachPanels(canvas, breathColor)

        // Left: Calm breathing-in / breathing-out coach stage
        val gx = 305f
        val gy = if (ex.seated) 434f else 400f
        val chestCenterY = gy - 44f
        val haloR = 62f + breath.level * 70f
        paint.style = Paint.Style.FILL
        paint.color = ColorUtils.setAlphaComponent(breathColor, 26 + (breath.level * 36).toInt())
        canvas.drawCircle(gx, chestCenterY, haloR, paint)
        paint.color = ColorUtils.setAlphaComponent(breathColor, 44 + (breath.level * 44).toInt())
        canvas.drawCircle(gx, chestCenterY - 12f, 22f + breath.level * 26f, paint)

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = ColorUtils.setAlphaComponent(breathColor, 165)
        canvas.drawCircle(gx, chestCenterY, 52f + breath.level * 60f, paint)
        paint.strokeWidth = 2.5f
        paint.color = ColorUtils.setAlphaComponent(breathColor, 80)
        canvas.drawCircle(gx, chestCenterY, 44f + breath.level * 34f, paint)
        paint.style = Paint.Style.FILL

        if (ex.seated) {
            drawSeatedFloorMat(canvas, gx, 492f)
        }

        activeGuide.draw(canvas, shapes, gx, gy, if (ex.seated) 78f else 74f, 0xFFE6FFFA.toInt(), status = null, pulsePhase = 0f)
        val breathCaption = if (breath.inhaling) tr("↑  BREATHE IN", "↑  دم عمیق") else tr("↓  BREATHE OUT", "↓  بازدم آرام")
        ArcadeArt.drawOutlinedText(canvas, breathCaption, gx, 586f, 23f, breathColor, outlineWidth = 3f)

        // Center: Clear breathing prompt + breath bar + Up Next preview
        val infoX = 1530f
        ArcadeArt.drawGlassPill(canvas, infoX - 285f, 222f, infoX + 285f, 268f, 18f, 0xFF0E2C3E.toInt(), breathColor, 2.5f)
        ArcadeArt.drawOutlinedText(canvas, tr("REST TIME  •  DEEP BREATH & RELAX", "زمان استراحت  •  نفس عمیق و آرامش"), infoX, 254f, 21f, breathColor, outlineWidth = 3f)

        val breathHeadline = if (breath.inhaling) tr("BREATHE IN...", "نفس بکش (دم)...") else tr("BREATHE OUT...", "آرام رها کن (بازدم)...")
        ArcadeArt.drawOutlinedText(canvas, breathHeadline, infoX, 344f, 62f, breathColor, outlineWidth = 6f)

        shapes.bar(canvas, infoX - 180f, 368f, 360f, breath.level, breathColor)

        val breathSub = if (breath.inhaling) {
            tr("Slow deep inhale through your nose", "دم آهسته و عمیق از راه بینی")
        } else {
            tr("Long gentle exhale — relax your shoulders", "بازدم طولانی و آرام — شانه‌ها را رها کن")
        }
        ArcadeArt.drawOutlinedText(canvas, breathSub, infoX, 434f, 26f, 0xFFD9F3FF.toInt(), outlineWidth = 4f)

        ArcadeArt.drawGlassPill(canvas, infoX - 315f, 474f, infoX + 315f, 578f, 22f, 0xCC122238.toInt(), ex.phase.accentColor, 2.5f)
        ArcadeArt.drawOutlinedText(canvas, tr("UP NEXT: ${ex.title}", "حرکت بعدی: ${ex.title}"), infoX, 518f, 28f, Color.WHITE, outlineWidth = 4f)
        val prepLine = if (ex.seated) {
            tr("⬇  Sit on the ground to get ready", "⬇  برای آمادگی روی زمین بنشین")
        } else {
            tr("${ex.phase.title}  •  Get ready when rest ends", "${ex.phase.title}  •  با پایان استراحت آماده باش")
        }
        val prepColor = if (ex.seated) 0xFFFDE68A.toInt() else 0xFF93C5FD.toInt()
        ArcadeArt.drawOutlinedText(canvas, prepLine, infoX, 556f, 22f, prepColor, outlineWidth = 3f)

        // Right: Calm rest countdown ring
        val rx = gx
        val ry = 740f
        ArcadeArt.drawArcRing(canvas, rx, ry, 88f, 16f, 1f - logic.stageProgress, 0x551F3B4D, breathColor)
        ArcadeArt.drawOutlinedText(canvas, tr("${logic.stageSecondsLeft}s", "${logic.stageSecondsLeft} ث"), rx, ry + 14f, 48f, Color.WHITE, outlineWidth = 4f)
        ArcadeArt.drawOutlinedText(canvas, tr("REST", "استراحت"), rx, ry + 54f, 21f, breathColor, outlineWidth = 3f)
    }

    private fun drawSeatedFloorMat(canvas: Canvas, cx: Float, y: Float) {
        ArcadeArt.drawGlassPill(canvas, cx - 108f, y - 6f, cx + 108f, y + 10f, 8f, 0xCC1A4858.toInt(), 0xFF5EEAD4.toInt(), 2f)
    }

    private fun drawPhaseTimeline(canvas: Canvas, activePhase: WorkoutPhase) {
        val phases = WorkoutPhase.entries
        val chipW = 285f
        val gap = 18f
        val totalW = phases.size * chipW + (phases.size - 1) * gap
        val startX = (GameSpace.WIDTH - totalW) / 2f
        val top = 966f
        val bottom = 1016f
        phases.forEachIndexed { idx, p ->
            val l = startX + idx * (chipW + gap)
            val r = l + chipW
            val active = p == activePhase
            val done = p.ordinal < activePhase.ordinal
            val bg = when {
                active -> ColorUtils.setAlphaComponent(p.accentColor, 72)
                done -> 0xBB16332D.toInt()
                else -> 0xB8111D32.toInt()
            }
            val border = when {
                active -> p.accentColor
                done -> 0xFF4ADE80.toInt()
                else -> 0x556E87AB
            }
            val txtCol = when {
                active -> Color.WHITE
                done -> 0xFF7BF1A8.toInt()
                else -> 0xFF93B3D8.toInt()
            }
            val phaseText = if (AppLocale.isPersian) p.title else p.title.uppercase()
            val label = if (done) "✓ $phaseText" else phaseText
            ArcadeArt.drawGlassPill(canvas, l, top, r, bottom, 18f, bg, border, if (active) 3.5f else 2f)
            ArcadeArt.drawOutlinedText(canvas, label, (l + r) / 2f, top + 33f, 21f, txtCol, outlineWidth = 3f)
        }
    }

    private fun drawCompletion(canvas: Canvas) {
        val center = GameSpace.WIDTH / 2f
        ArcadeArt.drawGradientBackdrop(canvas, 0xFF141C34.toInt(), 0xFF2B223C.toInt())
        ArcadeArt.drawGlassPill(canvas, 368f, 44f, 1552f, 772f, 44f, 0xE8101E32.toInt(), 0xFFFBBF24.toInt(), 5f)
        ArcadeArt.drawGlassPill(canvas, center - 335f, 74f, center + 335f, 134f, 26f, 0xFF282038.toInt(), kind.accentColor, 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("$durationMinutes-MINUTE MORNING WORKOUT COMPLETE", "ورزش صبحگاهی $durationMinutes دقیقه‌ای کامل شد"), center, 117f, 28f, Color.WHITE, outlineWidth = 4f)
        ArcadeArt.drawDisplayText(canvas, tr("GREAT MORNING!", "صبح فوق‌العاده‌ای بود!"), center, 244f, 104f, 0xFFFDE68A.toInt(), outlineWidth = 9f)

        val totalReps = logic.totalReps.sum()
        val kcal = logic.caloriesBurned.toInt()
        val stars = outcomeRecord?.starsEarned ?: if (totalReps >= schedule.size * 4) 3 else if (totalReps >= schedule.size * 2) 2 else 1
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("${schedule.size} Stations  •  $totalReps Total Reps  •  ~$kcal kcal", "${schedule.size} ایستگاه  •  $totalReps تکرار  •  ~$kcal کالری"),
            center, 315f, 36f, 0xFFDCE8FA.toInt(), outlineWidth = 4f,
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
        ArcadeArt.drawOutlinedText(canvas, tr("Warm-Up, Cardio, Strength & Stretch Complete!", "گرم‌کردن، هوازی، قدرتی و کشش کامل شد!"), center, 555f, 36f, 0xFF99F6E4.toInt(), outlineWidth = 4f)

        val count = participants.size
        val cardW = if (count >= 4) 256f else 280f
        val gap = if (count >= 4) 18f else 26f
        val totalW = count * cardW + (count - 1).coerceAtLeast(0) * gap
        val startX = center - totalW / 2f
        for ((index, slot) in participants.withIndex()) {
            val l = startX + index * (cardW + gap)
            val r = l + cardW
            val pColor = Palette.player(slot)
            ArcadeArt.drawGlassPill(canvas, l, 624f, r, 748f, 26f, 0xEE152940.toInt(), pColor, 3f)
            ArcadeArt.drawOutlinedText(canvas, AppLocale.playerLabel(slot), (l + r) / 2f, 672f, 30f, pColor, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(
                canvas,
                tr("${logic.totalReps[slot]} reps · ${logic.stretchSeconds[slot]}s", "${logic.totalReps[slot]} تکرار · ${logic.stretchSeconds[slot]} ث"),
                (l + r) / 2f, 720f, 26f, Color.WHITE, outlineWidth = 4f,
            )
        }
    }
}
