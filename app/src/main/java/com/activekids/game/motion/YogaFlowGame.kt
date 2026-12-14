package com.activekids.game.motion

import android.graphics.Canvas
import com.activekids.audio.SoundFx
import com.activekids.audio.VoiceCue
import com.activekids.game.Game
import com.activekids.game.GameKind
import com.activekids.game.GameProgressRepository
import com.activekids.game.GameSummary
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.ceil

internal enum class YogaFlowStage { TRANSITION, HOLD, COMPLETE }
internal enum class FlowEvent { ENTER_HOLD, ENTER_TRANSITION, SESSION_COMPLETE }

internal class YogaFlowLogic(
    private val schedule: List<ScheduledYogaStep>,
    private val tolerance: Float,
    playerCount: Int,
) {
    var stepIndex = 0
        private set
    var stage = YogaFlowStage.TRANSITION
        private set
    private var stageElapsedMs = 0L
    private val totalDurationMs = schedule.sumOf { it.totalMs }
    var elapsedMs = 0L
        private set

    val alignedSeconds = IntArray(playerCount.coerceAtLeast(1))
    private val alignedMsAccum = LongArray(playerCount.coerceAtLeast(1))
    private val alignmentSums = FloatArray(playerCount.coerceAtLeast(1))
    private val alignmentSamples = IntArray(playerCount.coerceAtLeast(1))
    val participants = linkedSetOf<Int>()
    var visibleSlots: Set<Int> = emptySet()
        private set
    val lastFeedback = arrayOfNulls<YogaFormFeedback>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<FlowEvent>()

    val currentStep: ScheduledYogaStep get() = schedule[stepIndex.coerceIn(0, schedule.lastIndex)]
    val nextStep: ScheduledYogaStep? get() = schedule.getOrNull(stepIndex + 1)
    val totalSteps: Int get() = schedule.size
    val isComplete: Boolean get() = stage == YogaFlowStage.COMPLETE

    val remainingSessionSeconds: Int
        get() = ceil(((totalDurationMs - elapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    val stageSecondsLeft: Int
        get() {
            val dur = if (stage == YogaFlowStage.TRANSITION) currentStep.restMs else currentStep.holdMs
            return ceil(((dur - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
        }

    val stageProgress: Float
        get() {
            val dur = (if (stage == YogaFlowStage.TRANSITION) currentStep.restMs else currentStep.holdMs).coerceAtLeast(1L)
            return (stageElapsedMs.toFloat() / dur).coerceIn(0f, 1f)
        }

    val sessionProgress: Float
        get() = if (totalDurationMs <= 0L) 1f else (elapsedMs.toFloat() / totalDurationMs).coerceIn(0f, 1f)

    fun averageAlignmentPercent(slot: Int): Int {
        if (slot !in alignmentSamples.indices || alignmentSamples[slot] == 0) return 0
        return ((alignmentSums[slot] / alignmentSamples[slot]) * 100f).toInt().coerceIn(0, 100)
    }

    fun consumeEvents(): List<FlowEvent> = events.toList().also { events.clear() }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == YogaFlowStage.COMPLETE || dtMs <= 0L) return

        visibleSlots = poses.keys.filter { it in alignedSeconds.indices }.toSet()
        participants.addAll(visibleSlots)

        var remainingDt = dtMs
        while (remainingDt > 0L && stage != YogaFlowStage.COMPLETE) {
            val stageDur = if (stage == YogaFlowStage.TRANSITION) currentStep.restMs else currentStep.holdMs
            val chunk = remainingDt.coerceAtMost((stageDur - stageElapsedMs).coerceAtLeast(1L))
            remainingDt -= chunk
            elapsedMs += chunk
            stageElapsedMs += chunk

            for (slot in alignedSeconds.indices) {
                val fb = YogaFormCoach.coach(currentStep.pose, poses[slot], tolerance)
                lastFeedback[slot] = fb
                if (stage == YogaFlowStage.HOLD && poses[slot] != null) {
                    alignmentSums[slot] += fb.alignment
                    alignmentSamples[slot]++
                    if (fb.aligned || (fb.status?.matchedCount ?: 0) >= 4) {
                        alignedMsAccum[slot] += chunk
                        alignedSeconds[slot] = (alignedMsAccum[slot] / 1000L).toInt()
                    }
                }
            }

            if (stage == YogaFlowStage.TRANSITION && stageElapsedMs >= currentStep.restMs) {
                stage = YogaFlowStage.HOLD
                stageElapsedMs = 0L
                events += FlowEvent.ENTER_HOLD
            } else if (stage == YogaFlowStage.HOLD && stageElapsedMs >= currentStep.holdMs) {
                if (stepIndex + 1 >= schedule.size) {
                    stage = YogaFlowStage.COMPLETE
                    stageElapsedMs = 0L
                    events += FlowEvent.SESSION_COMPLETE
                } else {
                    lastFeedback.fill(null)
                    stepIndex++
                    stage = YogaFlowStage.TRANSITION
                    stageElapsedMs = 0L
                    events += FlowEvent.ENTER_TRANSITION
                }
            }
        }
    }
}

internal class YogaFlowGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
) : Game {
    override val kind = GameKind.YOGA_FLOW

    private val durationMinutes = settings.yogaSessionDuration.minutes
    private val schedule = YogaSessionPlanner.buildFlowSchedule(
        duration = settings.yogaSessionDuration,
        holdSeconds = settings.yogaFlowHoldSeconds,
        restSeconds = settings.yogaFlowRestSeconds,
    )
    private val logic = YogaFlowLogic(
        schedule = schedule,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
    )

    private val countdownTotalMs = settings.countdownSeconds * 1000L
    private var countdownRemainingMs = countdownTotalMs
    private var hasStarted = false
    private var lastTick = -1
    private var previousGuide = schedule.first().pose.guide
    private var lastPoseShown = schedule.first().pose
    private var morphMs = MORPH_MS
    private var holdBreathMs = 0L
    private var lastBreathPhase = -1
    private val studio = YogaFlowStudio(durationMinutes, logic)

    internal val currentYogaPose: YogaPose get() = logic.currentStep.pose

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val currentMusic: SoundFx.Music? get() = if (musicActive) SoundFx.Music.YOGA_ZEN else null
    override val currentMusicPlaylist: List<SoundFx.Music>
        get() = if (musicActive) SoundFx.Music.ZEN_PLAYLIST else emptyList()

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        if (logic.isComplete) return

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
                if (sec > 0 && sec != lastTick) {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.TICK)
                    VoiceCue.forCountdown(sec)?.let { sound.speak(it, interrupt = true) }
                    lastTick = sec
                }
                if (countdownRemainingMs > 0L) return
            }
            hasStarted = true
            if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
            sound.speakYogaPose(logic.currentStep.pose.name, interrupt = true)
        }

        logic.advance(dtMs, poses)
        if (logic.stage == YogaFlowStage.HOLD) {
            holdBreathMs += dtMs
            // Calm 8-second breathing pacer (4s inhale, 4s exhale) after a brief settle pause.
            if (holdBreathMs >= 1_200L) {
                val breathPhase = (((holdBreathMs - 1_200L) / 4_000L) % 2L).toInt()
                if (breathPhase != lastBreathPhase) {
                    lastBreathPhase = breathPhase
                    sound.speak(
                        if (breathPhase == 0) VoiceCue.BREATHE_IN else VoiceCue.BREATHE_OUT,
                        minGapMs = 2_800L,
                    )
                }
            }
        }
        if (logic.currentStep.pose != lastPoseShown) {
            previousGuide = lastPoseShown.guide
            lastPoseShown = logic.currentStep.pose
            morphMs = 0L
        } else if (morphMs < MORPH_MS) {
            morphMs = (morphMs + dtMs).coerceAtMost(MORPH_MS)
        }

        for (ev in logic.consumeEvents()) {
            when (ev) {
                FlowEvent.ENTER_HOLD -> {
                    holdBreathMs = 0L
                    lastBreathPhase = -1
                    if (settings.soundOn) sound.play(SoundFx.Sfx.UNLOCK)
                }
                FlowEvent.ENTER_TRANSITION -> {
                    holdBreathMs = 0L
                    lastBreathPhase = -1
                    if (settings.soundOn) sound.play(SoundFx.Sfx.COLLECT)
                    sound.speakYogaPose(logic.currentStep.pose.name, interrupt = true)
                }
                FlowEvent.SESSION_COMPLETE -> {
                    val bestSecs = logic.alignedSeconds.maxOrNull() ?: 0
                    val bestAlign = logic.alignedSeconds.indices.maxOfOrNull { logic.averageAlignmentPercent(it) } ?: 0
                    progressRepo?.recordRound(kind, bestAlign, target = 35, won = true, bestStreak = bestSecs)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.FINISH)
                    sound.speak(VoiceCue.YOGA_COMPLETE, interrupt = true)
                }
            }
        }
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            !hasStarted && countdownRemainingMs == countdownTotalMs -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.isComplete -> tr("Class Complete", "کلاس کامل شد")
            else -> tr("$durationMinutes min Yoga Flow", "یوگا فلو ${AppLocale.num(durationMinutes)} دقیقه‌ای")
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = logic.remainingSessionSeconds,
            scores = logic.alignedSeconds.toList(),
            statusBadge = logic.currentStep.phase.title,
        )
    }

    override fun draw(canvas: Canvas) {
        when {
            logic.isComplete -> studio.drawCompletion(canvas)
            !hasStarted -> studio.drawArrival(
                canvas,
                if (countdownRemainingMs == countdownTotalMs) null else ceil(countdownRemainingMs / 1000.0).toInt(),
            )
            else -> {
                val guide = lastPoseShown.guide
                val progress = morphMs.toFloat() / MORPH_MS
                studio.drawPractice(canvas, if (progress < 1f) previousGuide.lerp(guide, progress) else guide)
            }
        }
    }

    private companion object {
        const val MORPH_MS = 380L
    }
}
