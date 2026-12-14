package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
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
import kotlin.math.ceil
import kotlin.math.sin

internal enum class YogaTrainerStage {
    WAITING, COUNTDOWN, TRANSITION, PRACTICE, MASTERED, COMPLETE,
}

internal enum class TrainerEvent { POSE_MASTERED, POSE_SKIPPED, SESSION_COMPLETE }

internal class YogaTrainerLogic(
    private val curriculum: List<YogaPose>,
    private val masteryHoldMs: Long,
    private val transitionMs: Long,
    private val maxAttemptMs: Long,
    private val tolerance: Float,
    playerCount: Int,
) {
    var poseIndex = 0
        private set
    var stage = YogaTrainerStage.TRANSITION
        private set
    private var stageElapsedMs = 0L
    var sessionElapsedMs = 0L
        private set

    private val holdProgressMs = FloatArray(playerCount.coerceAtLeast(1))
    val masteredCounts = IntArray(playerCount.coerceAtLeast(1))
    val alignmentSums = FloatArray(playerCount.coerceAtLeast(1))
    val alignmentSamples = IntArray(playerCount.coerceAtLeast(1))
    val lastFeedback = arrayOfNulls<YogaFormFeedback>(playerCount.coerceAtLeast(1))
    private val events = mutableListOf<TrainerEvent>()

    val currentPose: YogaPose get() = curriculum[poseIndex.coerceIn(0, curriculum.lastIndex)]
    val nextPose: YogaPose? get() = curriculum.getOrNull(poseIndex + 1)
    val totalPoses: Int get() = curriculum.size
    val isComplete: Boolean get() = stage == YogaTrainerStage.COMPLETE

    val stageSecondsLeft: Int
        get() = when (stage) {
            YogaTrainerStage.TRANSITION -> ceil(((transitionMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
            YogaTrainerStage.PRACTICE -> ceil(((maxAttemptMs - stageElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
            else -> 0
        }

    fun masteryRatio(slot: Int): Float =
        if (slot in holdProgressMs.indices && masteryHoldMs > 0L) (holdProgressMs[slot] / masteryHoldMs).coerceIn(0f, 1f) else 0f

    fun bestMasteryRatio(): Float = holdProgressMs.indices.maxOfOrNull { masteryRatio(it) } ?: 0f

    fun averageAlignmentPercent(slot: Int): Int {
        if (slot !in alignmentSamples.indices || alignmentSamples[slot] == 0) return 0
        return ((alignmentSums[slot] / alignmentSamples[slot]) * 100f).toInt().coerceIn(0, 100)
    }

    fun consumeEvents(): List<TrainerEvent> = events.toList().also { events.clear() }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>) {
        if (stage == YogaTrainerStage.COMPLETE || dtMs <= 0L) return
        sessionElapsedMs += dtMs
        stageElapsedMs += dtMs

        for (slot in holdProgressMs.indices) {
            val fb = YogaFormCoach.coach(currentPose, poses[slot], tolerance)
            lastFeedback[slot] = fb
            if (stage == YogaTrainerStage.PRACTICE && poses[slot] != null) {
                alignmentSums[slot] += fb.alignment
                alignmentSamples[slot]++
            }
        }

        when (stage) {
            YogaTrainerStage.TRANSITION -> {
                if (stageElapsedMs >= transitionMs) {
                    stage = YogaTrainerStage.PRACTICE
                    stageElapsedMs = 0L
                    holdProgressMs.fill(0f)
                }
            }
            YogaTrainerStage.PRACTICE -> {
                var anyMastered = false
                for (slot in holdProgressMs.indices) {
                    val fb = lastFeedback[slot] ?: continue
                    val matched = fb.status?.matchedCount ?: 0
                    val rate = when {
                        fb.aligned -> 1.0f
                        matched >= 4 -> 0.45f
                        else -> -0.25f
                    }
                    holdProgressMs[slot] = (holdProgressMs[slot] + dtMs * rate).coerceIn(0f, masteryHoldMs.toFloat())
                    if (holdProgressMs[slot] >= masteryHoldMs) {
                        anyMastered = true
                    }
                }
                if (anyMastered) {
                    for (slot in holdProgressMs.indices) {
                        if (holdProgressMs[slot] >= masteryHoldMs * 0.65f || lastFeedback[slot]?.aligned == true) {
                            masteredCounts[slot]++
                        }
                    }
                    stage = YogaTrainerStage.MASTERED
                    stageElapsedMs = 0L
                    events += TrainerEvent.POSE_MASTERED
                } else if (stageElapsedMs >= maxAttemptMs) {
                    events += TrainerEvent.POSE_SKIPPED
                    advanceToNextPose()
                }
            }
            YogaTrainerStage.MASTERED -> {
                if (stageElapsedMs >= MASTERED_CELEBRATE_MS) {
                    advanceToNextPose()
                }
            }
            else -> Unit
        }
    }

    private fun advanceToNextPose() {
        holdProgressMs.fill(0f)
        stageElapsedMs = 0L
        if (poseIndex + 1 >= curriculum.size) {
            stage = YogaTrainerStage.COMPLETE
            events += TrainerEvent.SESSION_COMPLETE
        } else {
            poseIndex++
            stage = YogaTrainerStage.TRANSITION
        }
    }

    companion object {
        const val MASTERED_CELEBRATE_MS = 2000L
    }
}

internal class YogaTrainerGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
) : Game {
    override val kind = GameKind.YOGA_TRAINER

    private val curriculum = YogaSessionPlanner.buildTrainingCurriculum()
    private val logic = YogaTrainerLogic(
        curriculum = curriculum,
        masteryHoldMs = (settings.yogaTrainerHoldSeconds * 1000f).toLong().coerceAtLeast(2000L),
        transitionMs = 4000L,
        maxAttemptMs = 25_000L,
        tolerance = settings.poseTolerancePercent / 100f,
        playerCount = settings.maxPlayers,
    )

    private val countdownTotalMs = settings.countdownSeconds * 1000L
    private var countdownRemainingMs = countdownTotalMs
    private var hasStarted = false
    private var lastTick = -1
    private var previousGuide = curriculum.first().guide
    private var lastPoseShown = curriculum.first()
    private var morphMs = MORPH_MS
    private var outcomeRecord: RoundOutcomeRecord? = null
    private val participants = sortedSetOf<Int>()
    private var completeElapsedMs = 0L
    private var petalTimerMs = 0L
    private var lastBreathHalf = -1
    private var practiceVoiceDelayMs = 0L

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    private val coachCue = CoachCue(536, 38f)

    internal val currentYogaPose: YogaPose get() = logic.currentPose

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val currentMusic: SoundFx.Music? get() = if (musicActive) SoundFx.Music.YOGA_ZEN else null
    override val currentMusicPlaylist: List<SoundFx.Music>
        get() = if (musicActive) SoundFx.Music.ZEN_PLAYLIST else emptyList()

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
        players.forEach { if (it.slot in logic.masteredCounts.indices) participants.add(it.slot) }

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
            sound.speakYogaPose(logic.currentPose.name, interrupt = true)
            lastBreathHalf = -1
            practiceVoiceDelayMs = 0L
        }

        petalTimerMs += dtMs
        if (petalTimerMs >= 480L) {
            petalTimerMs = 0L
            val px = 120f + ((ambientClockMs * 13) % 1680L)
            fx.ambientDrop(px, 180f, ParticleStyle.PETAL, 0x885EEAD4.toInt(), vx = -14f, vy = 52f, size = 13f, lifeMs = 2600L)
        }

        if (logic.currentPose != lastPoseShown) {
            previousGuide = lastPoseShown.guide
            lastPoseShown = logic.currentPose
            morphMs = 0L
            lastBreathHalf = -1
            practiceVoiceDelayMs = 0L
            sound.speakYogaPose(logic.currentPose.name, interrupt = true)
        } else if (morphMs < MORPH_MS) {
            morphMs = (morphMs + dtMs).coerceAtMost(MORPH_MS)
        }

        logic.advance(dtMs, poses)

        if (logic.stage == YogaTrainerStage.PRACTICE) {
            practiceVoiceDelayMs += dtMs
            if (practiceVoiceDelayMs >= 1_200L) {
                val breathHalf = if ((logic.sessionElapsedMs % 8000L) < 4000L) 0 else 1
                if (breathHalf != lastBreathHalf) {
                    lastBreathHalf = breathHalf
                    sound.speak(
                        if (breathHalf == 0) VoiceCue.BREATHE_IN else VoiceCue.BREATHE_OUT,
                        minGapMs = 2_800L,
                    )
                }
            }
        } else {
            practiceVoiceDelayMs = 0L
            lastBreathHalf = -1
        }

        for (ev in logic.consumeEvents()) {
            when (ev) {
                TrainerEvent.POSE_MASTERED -> {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.MATCH)
                    sound.speak(VoiceCue.POSE_MASTERED, interrupt = true)
                    fx.burst(GameSpace.WIDTH / 2f, 405f, ParticleStyle.PETAL, 18, 0xFF6EE7B7.toInt(), 300f, 16f, 1000L)
                    fx.burst(GameSpace.WIDTH / 2f, 405f, ParticleStyle.SPARKLE, 12, 0xFFFFD166.toInt(), 320f, 16f, 800L)
                    fx.popup(tr("POSE MASTERED!", "حرکت عالی انجام شد!"), GameSpace.WIDTH / 2f, 300f, 0xFF7BF1A8.toInt(), 56f, 1100L)
                }
                TrainerEvent.POSE_SKIPPED -> {
                    sound.speak(VoiceCue.NEXT_POSE, interrupt = true)
                    fx.popup(tr("NEXT POSE", "حرکت بعدی"), GameSpace.WIDTH / 2f, 300f, 0xFFBAE6FD.toInt(), 44f, 800L)
                }
                TrainerEvent.SESSION_COMPLETE -> {
                    val best = logic.masteredCounts.maxOrNull() ?: 0
                    val target = maxOf(1, (curriculum.size * 0.55f).toInt())
                    outcomeRecord = progressRepo?.recordRound(kind, best, target, won = true, bestStreak = best)
                    fx.confettiShower(GameSpace.WIDTH, 45)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
                    sound.speak(VoiceCue.YOGA_COMPLETE, interrupt = true)
                }
            }
        }
    }

    override fun summary(): GameSummary {
        val phaseLabel = when {
            !hasStarted && countdownRemainingMs == countdownTotalMs -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.isComplete -> tr("Training Complete", "تمرین کامل شد")
            else -> tr("Yoga Training", "تمرین یوگا")
        }
        return GameSummary(
            phase = phaseLabel,
            secondsLeft = (logic.sessionElapsedMs / 1000L).toInt(),
            scores = logic.masteredCounts.toList(),
            statusBadge = logic.currentPose.phase.title,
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

        val pose = logic.currentPose
        val accent = pose.phase.accentColor
        ArcadeArt.drawAmbientVignette(canvas, 0x620A222E, 0x7A091E29.toInt(), accent)
        drawTopHud(canvas, pose, accent)
        drawStudioCard(canvas, pose, accent)
        fx.draw(canvas)
    }

    private fun drawWaiting(canvas: Canvas) {
        ArcadeArt.drawGlassPill(canvas, 330f, 355f, 1590f, 675f, 44f, 0xDF0F1E30.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawDisplayText(canvas, tr("Yoga Training Session", "جلسه آموزش یوگا"), GameSpace.WIDTH / 2f, 485f, 80f, Color.WHITE, outlineWidth = 7f)
        ArcadeArt.drawOutlinedText(canvas, tr("Unroll your mat and step back so your whole body is visible", "زیرانداز را پهن کن و عقب بایست تا کل بدنت دیده شود"), GameSpace.WIDTH / 2f, 580f, 38f, 0xFFBAE6FD.toInt(), outlineWidth = 4f)
    }

    private fun drawCountdown(canvas: Canvas) {
        val num = ceil(countdownRemainingMs / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((countdownRemainingMs % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        val cx = GameSpace.WIDTH / 2f
        val cy = 485f
        ArcadeArt.drawGlassPill(canvas, 390f, 230f, 1530f, 815f, 48f, 0xD20F1C33.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawArcRing(canvas, cx, cy, 148f, 18f, frac, 0x4436527A, kind.accentColor)
        ArcadeArt.drawDisplayText(canvas, num.toString(), cx, cy + 60f, 175f, 0xFF6EE7B7.toInt(), outlineWidth = 10f)
        ArcadeArt.drawOutlinedText(canvas, tr("Take a deep breath and stand in Mountain pose", "نفس عمیق بکش و در حرکت کوه بایست"), cx, 718f, 46f, Color.WHITE, outlineWidth = 5f)
    }

    private fun drawTopHud(canvas: Canvas, pose: YogaPose, accent: Int) {
        // Left: Curriculum Pose Progress
        ArcadeArt.drawGlassPill(canvas, 24f, 18f, 560f, 106f, 28f, 0xD8111D32.toInt(), accent, 3f)
        val frac = ((logic.poseIndex + 1).toFloat() / logic.totalPoses).coerceIn(0f, 1f)
        shapes.bar(canvas, 46f, 74f, 492f, frac, accent)
        val progressLabel = tr(
            "POSE ${logic.poseIndex + 1} / ${logic.totalPoses}  •  ${pose.phase.title.uppercase()}",
            "حرکت ${logic.poseIndex + 1} از ${logic.totalPoses}  •  ${pose.phase.title}",
        )
        ArcadeArt.drawOutlinedText(canvas, progressLabel, 48f, 56f, 28f, Color.WHITE, Paint.Align.LEFT, outlineWidth = 4f)

        // Center: Session Elapsed
        val cx = GameSpace.WIDTH / 2f
        val secs = (logic.sessionElapsedMs / 1000L).toInt()
        ArcadeArt.drawGlassPill(canvas, cx - 190f, 18f, cx + 190f, 106f, 28f, 0xDD111D32.toInt(), accent, 3.5f)
        ArcadeArt.drawDisplayText(canvas, "%d:%02d".format(Locale.US, secs / 60, secs % 60), cx, 84f, 56f, Color.WHITE, outlineWidth = 6f)

        // Right: Breath Pacer & Alignment
        val fb = logic.lastFeedback.firstOrNull()
        val alignPct = ((fb?.alignment ?: 0f) * 100).toInt()
        val breathCycle = (logic.sessionElapsedMs % 8000L) / 8000f
        val breathWord = if (breathCycle < 0.5f) tr("INHALE", "دم") else tr("EXHALE", "بازدم")
        val rColor = if (fb?.aligned == true) 0xFF4ADE80.toInt() else 0xFF7DD3FC.toInt()
        ArcadeArt.drawGlassPill(canvas, 1360f, 18f, 1896f, 106f, 28f, 0xD8111D32.toInt(), rColor, 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("FORM $alignPct%  •  $breathWord", "فرم $alignPct٪  •  $breathWord"), 1628f, 75f, 33f, rColor, outlineWidth = 4f)

        // Player mastered counts row
        val count = participants.size
        val pillW = 210f
        val gap = 22f
        val totalW = count * pillW + (count - 1).coerceAtLeast(0) * gap
        val startX = cx - totalW / 2f
        for ((index, slot) in participants.withIndex()) {
            val l = startX + index * (pillW + gap)
            val r = l + pillW
            val pColor = Palette.player(slot)
            ArcadeArt.drawGlassPill(canvas, l, 118f, r, 174f, 22f, 0xD8101C30.toInt(), pColor, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, "${AppLocale.playerTag(slot)}  ★ ${logic.masteredCounts[slot]}", (l + r) / 2f, 159f, 36f, pColor, outlineWidth = 4f)
        }
    }

    private fun drawStudioCard(canvas: Canvas, pose: YogaPose, accent: Int) {
        val cardBorder = if (logic.stage == YogaTrainerStage.MASTERED) 0xFF4ADE80.toInt() else accent
        ArcadeArt.drawGlassPill(canvas, 52f, 230f, 550f, 875f, 40f, 0xD80F1E32.toInt(), cardBorder, 4f)

        ArcadeArt.drawGlassPill(canvas, 1260f, 230f, 1868f, 735f, 40f, 0xDE0F1E32.toInt(), cardBorder, 4f)

        // Breathing Halo + Morphing Pose Skeleton on Left
        val gx = 301f
        val gy = 465f
        val breathCycle = (logic.sessionElapsedMs % 8000L) / 8000f
        val breathPhase = if (breathCycle < 0.5f) breathCycle * 2f else (1f - breathCycle) * 2f
        val haloR = 122f + breathPhase * 34f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 5f
        paint.color = ColorUtils.setAlphaComponent(cardBorder, 100)
        canvas.drawCircle(gx, gy, haloR, paint)
        paint.color = ColorUtils.setAlphaComponent(0xFF99F6E4.toInt(), 55)
        canvas.drawCircle(gx, gy, 112f, paint)
        paint.style = Paint.Style.FILL

        val fb = logic.lastFeedback.firstOrNull()
        val morphT = (morphMs.toFloat() / MORPH_MS).coerceIn(0f, 1f)
        val drawGuide = if (morphT < 1f) previousGuide.lerp(pose.guide, morphT) else pose.guide
        drawGuide.draw(canvas, shapes, gx, gy, 106f, Color.WHITE, fb?.status, (logic.sessionElapsedMs / 250f))

        // Coaching sits beside the live player.
        val infoX = 1564f
        ArcadeArt.drawGlassPill(canvas, infoX - 220f, 260f, infoX + 220f, 306f, 18f, 0xFF193048.toInt(), accent, 2f)
        val badgeText = tr("YOGA TRAINER  •  ${pose.phase.title.uppercase()}", "مربی یوگا  •  ${pose.phase.title}")
        ArcadeArt.drawOutlinedText(canvas, badgeText, infoX, 292f, 26f, accent, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(canvas, pose.title, infoX, 385f, 48f, Color.WHITE, outlineWidth = 6f)
        ArcadeArt.drawOutlinedText(canvas, pose.sanskrit, infoX, 428f, 32f, 0xFF99F6E4.toInt(), outlineWidth = 3f)

        val primaryCue = when (logic.stage) {
            YogaTrainerStage.TRANSITION -> pose.cue
            YogaTrainerStage.MASTERED -> tr("Beautiful form! Take a calm breath...", "فرم فوق‌العاده! یک نفس آرام بکش...")
            else -> fb?.coachingCue ?: pose.cue
        }
        val cueColor = when {
            logic.stage == YogaTrainerStage.MASTERED || fb?.aligned == true -> 0xFF4ADE80.toInt()
            logic.stage == YogaTrainerStage.TRANSITION -> 0xFFBAE6FD.toInt()
            else -> 0xFFFDE047.toInt()
        }
        coachCue.draw(canvas, primaryCue, infoX, 464f, cueColor)
        logic.nextPose?.let { nxt ->
            ArcadeArt.drawOutlinedText(canvas, tr("Next: ${nxt.title}", "بعدی: ${nxt.title}"), infoX, 695f, 30f, 0xFF93C5FD.toInt(), outlineWidth = 3f)
        }

        val rx = gx
        val ry = 750f
        val ringVal = when (logic.stage) {
            YogaTrainerStage.TRANSITION -> 1f - (logic.stageSecondsLeft / 4f).coerceIn(0f, 1f)
            YogaTrainerStage.MASTERED -> 1f
            else -> logic.bestMasteryRatio()
        }
        val ringColor = when (logic.stage) {
            YogaTrainerStage.TRANSITION -> 0xFF38BDF8.toInt()
            YogaTrainerStage.MASTERED -> 0xFF4ADE80.toInt()
            else -> if (fb?.aligned == true) 0xFF4ADE80.toInt() else 0xFFFFD166.toInt()
        }
        ArcadeArt.drawArcRing(canvas, rx, ry, 86f, 16f, ringVal, 0x5529405C, ringColor)
        val centerNum = when (logic.stage) {
            YogaTrainerStage.TRANSITION -> tr("${logic.stageSecondsLeft}s", "${logic.stageSecondsLeft} ث")
            YogaTrainerStage.MASTERED -> "✓"
            else -> tr("${(ringVal * 100).toInt()}%", "${(ringVal * 100).toInt()}٪")
        }
        val centerSub = when (logic.stage) {
            YogaTrainerStage.TRANSITION -> tr("BREATHE", "نفس بکش")
            YogaTrainerStage.MASTERED -> tr("MASTERED", "تسلط کامل")
            else -> tr("MASTERY", "تسلط")
        }
        ArcadeArt.drawOutlinedText(canvas, centerNum, rx, ry + 14f, 44f, Color.WHITE, outlineWidth = 4f)
        ArcadeArt.drawOutlinedText(canvas, centerSub, rx, ry + 52f, 21f, ringColor, outlineWidth = 3f)
    }

    private fun drawCompletion(canvas: Canvas) {
        val center = GameSpace.WIDTH / 2f
        ArcadeArt.drawGradientBackdrop(canvas, 0xFF0C2032.toInt(), 0xFF173D4A.toInt())
        ArcadeArt.drawGlassPill(canvas, 368f, 44f, 1552f, 772f, 44f, 0xE8102032.toInt(), 0xFF4ADE80.toInt(), 5f)
        ArcadeArt.drawGlassPill(canvas, center - 260f, 74f, center + 260f, 134f, 26f, 0xFF163547.toInt(), kind.accentColor, 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("YOGA TRAINING COMPLETE", "آموزش یوگا کامل شد"), center, 117f, 34f, Color.WHITE, outlineWidth = 4f)
        ArcadeArt.drawDisplayText(canvas, tr("NAMASTE!", "ناماسته!"), center, 245f, 110f, 0xFF7BF1A8.toInt(), outlineWidth = 9f)

        val bestMastered = logic.masteredCounts.maxOrNull() ?: 0
        val avgAlign = if (participants.isEmpty()) 0 else participants.sumOf { logic.averageAlignmentPercent(it) } / participants.size
        val mins = (logic.sessionElapsedMs / 60_000L).toInt()
        val secs = ((logic.sessionElapsedMs / 1000L) % 60L).toInt()
        val timeText = "%d:%02d".format(Locale.US, mins, secs)
        val summaryLine = tr(
            "Session Time: $timeText  •  Poses Mastered: $bestMastered / ${curriculum.size}",
            "زمان تمرین: $timeText  •  حرکات موفق: $bestMastered از ${curriculum.size}",
        )
        ArcadeArt.drawOutlinedText(canvas, summaryLine, center, 315f, 36f, 0xFFDCE8FA.toInt(), outlineWidth = 4f)

        val stars = outcomeRecord?.starsEarned ?: if (bestMastered >= curriculum.size * 0.85f) 3 else if (bestMastered >= curriculum.size * 0.55f) 2 else 1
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
        ArcadeArt.drawOutlinedText(canvas, tr("Average Alignment: $avgAlign%", "میانگین دقت فرم: $avgAlign٪"), center, 555f, 44f, 0xFF99F6E4.toInt(), outlineWidth = 4f)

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
                tr("${logic.masteredCounts[slot]} poses · ${logic.averageAlignmentPercent(slot)}%", "${logic.masteredCounts[slot]} حرکت · ${logic.averageAlignmentPercent(slot)}٪"),
                (l + r) / 2f, 720f, 27f, Color.WHITE, outlineWidth = 4f,
            )
        }
    }

    private companion object {
        const val MORPH_MS = 380L
    }
}
