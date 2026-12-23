package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.util.Log
import com.activekids.ActiveKidsApp
import com.activekids.audio.SoundFx
import com.activekids.core.NoticeCenter
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.difficultyFor
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

internal class HorseJumpGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    roundDurationMs: Long = HorseJumpCourse.PLAY_DURATION_MS,
) : TimedMotionGame(settings.copy(maxPlayers = 1), sound, roundDurationMs) {
    override val kind = GameKind.HORSE_JUMP
    override val scoreSound: SoundFx.Sfx? = null
    override val countdownCaption
        get() = tr(
            "Stand tall. Jump as the fence reaches you.",
            "صاف بایست. تا مانع به تو رسید بپر.",
        )

    private val logic = HorseJumpLogic(
        jumpFraction = settings.runnerJumpPercent / 100f,
        jumpMs = (settings.runnerJumpSeconds * 1000f).toLong().coerceAtLeast(350L),
        difficulty = settings.difficultyFor(GameKind.HORSE_JUMP),
        fences = HorseJumpCourse.fencesWithin(
            (roundDurationMs * HorseJumpCourse.PLAYBACK_SPEED).toLong().coerceAtMost(HorseJumpCourse.DURATION_MS),
        ),
        footLiftFraction = settings.horseFootLiftPercent / 100f,
        footConfirmMs = (settings.horseFootConfirmSeconds * 1000f).toLong(),
        playbackSpeed = HorseJumpCourse.PLAYBACK_SPEED,
        motionTuning = settings.bodyMotionTuning,
    )
    private val notices = (context?.applicationContext as? ActiveKidsApp)?.notices
    private var showingPracticeCourse = false
    private var videoPlayer: PovVideoPlayer? = context?.let {
        PovVideoPlayer(it, HorseJumpCourse.VIDEO_ASSET, loop = false)
    }

    private var hasStartedPlay = false
    private var lastPose: MotionPose? = null
    private var missingMs = 0L
    private var hoofTimerMs = 0L
    private var lastWindowTickFence = -1
    private var lastFeetVisible = true
    private var loggedRejections = 0
    override val firstPersonRideActive get() = hasStartedPlay && missingMs < TRACKING_GRACE_MS
    private val fenceCueMs = (settings.horseFenceCueSeconds * 1000f).toLong()
    private var jumpResult = ""
    private var jumpResultUntilMs = 0L
    private val footVisibility = settings.horseFootVisibility

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()
    private val path = Path()
    private val videoDest = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val skyFallback = LinearGradient(
        0f, 0f, 0f, 480f,
        0xFF38BDF8.toInt(), 0xFFBAE6FD.toInt(), Shader.TileMode.CLAMP,
    )
    private val turfFallback = LinearGradient(
        0f, 440f, 0f, GameSpace.HEIGHT,
        0xFF3F7D20.toInt(), 0xFF1F4E17.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val playerMistakes get() = mapOf(0 to logic.collisions)
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 3

    internal val activeCueForSim: HorseCueState?
        get() = logic.activeCueFence(fenceCueMs)

    /**
     * Ankles blur and lose confidence mid-jump, so they are read at [footVisibility] (usually lower
     * than the general body-point threshold); everything else keeps the normal threshold.
     */
    override fun extractPose(player: TrackedPlayer, transform: FrameTransform, visibility: Float): MotionPose? {
        val pose = super.extractPose(player, transform, visibility) ?: return null
        fun ankle(index: Int): Point? = player.landmarks.getOrNull(index)
            ?.takeIf { it.visibility >= footVisibility && it.x.isFinite() && it.y.isFinite() }
            ?.let { Point(transform.mapX(it.x), transform.mapY(it.y)) }
        val a = ankle(PoseLandmarks.LEFT_ANKLE)
        val b = ankle(PoseLandmarks.RIGHT_ANKLE)
        // MotionPose orders legs by screen position; match each ankle to the nearer hip.
        val (screenLeft, screenRight) = when {
            a != null && b != null -> if (a.x <= b.x) a to b else b to a
            else -> {
                val only = a ?: b
                val leftHipX = pose.leftLeg?.hip?.x ?: pose.hipCenter.x
                val rightHipX = pose.rightLeg?.hip?.x ?: pose.hipCenter.x
                if (only == null) null to null
                else if (kotlin.math.abs(only.x - leftHipX) <= kotlin.math.abs(only.x - rightHipX)) only to null
                else null to only
            }
        }
        return pose.copy(
            leftLeg = (pose.leftLeg ?: Leg(pose.hipCenter, null, null)).copy(ankle = screenLeft, foot = screenLeft),
            rightLeg = (pose.rightLeg ?: Leg(pose.hipCenter, null, null)).copy(ankle = screenRight, foot = screenRight),
        )
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        val pose = poses[0] ?: poses.values.firstOrNull()
        if (!hasStartedPlay) {
            if (pose == null) return false
            lastPose = pose
            missingMs = 0L
            logic.calibrate(pose)
            return true
        }
        return if (pose != null) {
            lastPose = pose
            missingMs = 0L
            true
        } else {
            missingMs += dtMs
            missingMs < TRACKING_GRACE_MS
        }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        val pose = poses[0] ?: poses.values.firstOrNull() ?: lastPose ?: return false
        val gained = logic.advance(dtMs, pose)
        if (logic.feetVisible != lastFeetVisible) {
            lastFeetVisible = logic.feetVisible
            if (!lastFeetVisible) {
                Log.w(NoticeCenter.TAG, "[horse-jump] feet out of view; jumps paused until feet are visible elapsedMs=${logic.elapsedMs}")
            }
        }
        scores[0] += gained

        videoPlayer?.setTargetTimeMs(logic.courseTimeMs)

        if (logic.rejectedTakeoffs != loggedRejections) {
            loggedRejections = logic.rejectedTakeoffs
            Log.i(NoticeCenter.TAG, "[horse-jump] takeoff rejected: feet did not lift peakFootLift=%.3f elapsedMs=%d".format(logic.lastTakeoffPeakFootLift, logic.elapsedMs))
        }
        if (logic.didJumpThisStep) {
            Log.i(NoticeCenter.TAG, "[horse-jump] jump accepted peakFootLift=%.3f elapsedMs=%d".format(logic.lastTakeoffPeakFootLift, logic.elapsedMs))
            cue(SoundFx.Sfx.JUMP)
        }

        if (!logic.airborne && logic.stumbleMs == 0L) {
            hoofTimerMs += dtMs
            if (hoofTimerMs >= HOOFBEAT_INTERVAL_MS) {
                hoofTimerMs = 0L
                cue(SoundFx.Sfx.HOOFBEAT)
            }
        } else {
            hoofTimerMs = 0L
        }

        val cueState = logic.activeCueFence(fenceCueMs)
        if (cueState != null && cueState.inJumpWindow && lastWindowTickFence != cueState.fence.number) {
            lastWindowTickFence = cueState.fence.number
            cue(SoundFx.Sfx.TICK)
        }

        for (ev in logic.events) {
            when (ev.type) {
                HorseJumpEventType.CLEARED -> {
                    val isWater = ev.fence?.isWater == true
                    val isPerfect = ev.grade == HorseJumpGrade.PERFECT
                    when {
                        isWater -> cue(SoundFx.Sfx.WATER_SPLASH)
                        isPerfect -> cue(SoundFx.Sfx.PERFECT)
                        else -> cue(SoundFx.Sfx.CLEAR)
                    }
                    jumpResult = "${ev.grade?.label ?: tr("Cleared!", "رد شد!")}  +${ev.points}"
                    jumpResultUntilMs = logic.elapsedMs + fenceCueMs
                }
                HorseJumpEventType.MISSED -> {
                    jumpResult = tr("Fence missed", "مانع از دست رفت")
                    jumpResultUntilMs = logic.elapsedMs + fenceCueMs
                }
                HorseJumpEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    jumpResult += "   ·   ${tr("${ev.streak} in a row", "${ev.streak} تا پشت سر هم")}"
                }
                HorseJumpEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    jumpResult += "   ·   ${tr("Heart recovered", "یک قلب برگشت")}"
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        // The helmet camera already records the horse's stride, takeoff and landing.
        if (videoPlayer?.drawFrame(canvas, videoDest, bitmapPaint) != true) {
            if (!showingPracticeCourse) {
                showingPracticeCourse = true
                notices?.fallback(
                    "horse-course-video",
                    tr("Riding footage unavailable. Showing the practice course.", "ویدیوی سوارکاری در دسترس نیست. مسیر تمرینی نمایش داده می‌شود."),
                    "horse-jump",
                    "draw course video",
                    "no decoded frame",
                    "draw practice course",
                )
            }
            val jumpArc = if (logic.airborne) sin(logic.jumpProgress * PI).toFloat() else 0f
            drawFallbackRideScene(canvas, jumpArc)
        } else if (showingPracticeCourse) {
            showingPracticeCourse = false
            notices?.clear("horse-course-video")
        }
        drawJumpMeter(canvas)
        drawFenceCue(canvas)
    }

    override fun drawTopHud(canvas: Canvas) {
        val clock = "%d:%02d".format(secondsLeft / 60, secondsLeft % 60)
        val count = if (logic.fences.isEmpty()) {
            ""
        } else {
            "    ·    ${tr("${logic.clearedCount}/${logic.fences.size} cleared", "${logic.clearedCount}/${logic.fences.size} رد شده")}"
        }
        ArcadeArt.drawOutlinedText(canvas, clock + count, 44f, 64f, 30f, Color.WHITE, Paint.Align.LEFT)
    }

    override fun release() {
        if (showingPracticeCourse) notices?.clear("horse-course-video")
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawJumpMeter(canvas: Canvas) {
        val airborne = logic.airborne
        val accent = if (airborne) 0xFF4ADE80.toInt() else 0xFF38BDF8.toInt()
        ArcadeArt.drawGlassPill(canvas, 28f, 836f, 276f, 1054f, 26f, 0xCC0A1526.toInt(), accent, 3f)
        ArcadeArt.drawDisplayText(canvas, if (airborne) tr("AIRBORNE!", "در هوا!") else tr("JUMP METER", "سنجش پرش"),
            152f, 872f, 22f, accent, outlineWidth = 3f)

        val lift = logic.liveLiftFraction.coerceIn(0f, 1f)
        val barTop = 890f
        val barBottom = 1030f
        paint.color = 0xAA08101E.toInt()
        canvas.drawRoundRect(64f, barTop, 104f, barBottom, 12f, 12f, paint)
        paint.color = accent
        val fillTop = barBottom - 4f - (barBottom - barTop - 8f) * lift
        canvas.drawRoundRect(68f, fillTop, 100f, barBottom - 4f, 9f, 9f, paint)
        paint.color = 0xFFFACC15.toInt()
        canvas.drawRoundRect(56f, barTop + 2f, 112f, barTop + 6f, 2f, 2f, paint)

        val riderLift = if (airborne) sin(logic.jumpProgress * PI).toFloat() else lift * 0.65f
        val riderY = 1010f - 98f * riderLift
        paint.color = if (airborne) accent else 0xFFBAE6FD.toInt()
        canvas.drawCircle(190f, riderY - 22f, 13f, paint)
        canvas.drawRoundRect(186.5f, riderY - 10f, 193.5f, riderY + 17f, 3.5f, 3.5f, paint)
        canvas.drawRoundRect(171f, riderY - 7.5f, 209f, riderY - 0.5f, 3.5f, 3.5f, paint)
        if (!hints.exhausted("horse-jump")) {
            ArcadeArt.drawOutlinedText(canvas, tr("HOP ↑", "بپر ↑"), 190f, 1036f, 20f, Color.WHITE, outlineWidth = 3f)
        }
    }

    private fun drawFenceCue(canvas: Canvas) {
        val cue = logic.activeCueFence(fenceCueMs)
        val message = when {
            !logic.feetVisible -> tr("Step back until both feet are in view", "کمی عقب برو تا هر دو پایت دیده شود")
            logic.feetPlantedHintMs > 0L -> tr("Lift both feet to jump", "برای پرش هر دو پا را بلند کن")
            cue != null -> {
                val teach = hints.show(if (cue.fence.isWater) "horse-splash" else "horse-jump", cue.fence)
                when {
                    cue.inJumpWindow && teach -> tr("↑  Jump now", "↑  الان بپر")
                    cue.inJumpWindow -> "↑  ${cue.fence.label}"
                    teach -> tr("Get ready   ·   ${cue.fence.label}", "آماده باش   ·   ${cue.fence.label}")
                    else -> cue.fence.label
                }
            }
            logic.elapsedMs < jumpResultUntilMs -> jumpResult
            else -> return
        }
        // A small cue at the edge leaves the approaching fence and the horse's ears in view.
        val accent = if (cue?.inJumpWindow == true) 0xFFFFE29B.toInt() else Color.WHITE
        val right = GameSpace.WIDTH - 44f
        ArcadeArt.drawOutlinedText(canvas, message, right, 998f, 42f, accent, Paint.Align.RIGHT, outlineWidth = 6f)
        if (cue != null && logic.feetVisible && logic.feetPlantedHintMs == 0L) {
            val progress = 1f - (cue.msUntilTakeoff.toFloat() / fenceCueMs).coerceIn(0f, 1f)
            paint.color = 0xAA29251E.toInt()
            val left = right - 280f
            canvas.drawRoundRect(left, 1018f, right, 1028f, 5f, 5f, paint)
            paint.color = accent
            canvas.drawRoundRect(left, 1018f, left + (right - left) * progress, 1028f, 5f, 5f, paint)
        }
    }

    private fun drawFallbackRideScene(canvas: Canvas, jumpArc: Float) {
        paint.shader = skyFallback
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, 470f, paint)
        paint.shader = turfFallback
        canvas.drawRect(0f, 470f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.shader = null

        val gallopBob = abs(sin(logic.elapsedMs / 150.0)).toFloat() * 14f
        val fenceScale = (1f - ((logic.activeCueFence(fenceCueMs)?.msUntilTakeoff ?: fenceCueMs).toFloat() / fenceCueMs)).coerceIn(0f, 1f)
        if (fenceScale > 0.05f) {
            val fw = 120f + fenceScale * 480f
            val fh = 38f + fenceScale * 150f
            val fy = 490f + fenceScale * 260f
            paint.color = 0xFF6B3E26.toInt()
            rect.set(CENTER_X - fw * 0.5f, fy - fh, CENTER_X + fw * 0.5f, fy)
            canvas.drawRoundRect(rect, 12f, 12f, paint)
            paint.color = 0xFFE2E8F0.toInt()
            rect.set(CENTER_X - fw * 0.46f, fy - fh * 0.72f, CENTER_X + fw * 0.46f, fy - fh * 0.56f)
            canvas.drawRect(rect, paint)
        }

        // Horse neck + ears centered at bottom foreground
        val hx = CENTER_X
        val hy = GameSpace.HEIGHT - gallopBob - jumpArc * 75f
        paint.color = 0xFFE2E8F0.toInt()
        path.rewind()
        path.moveTo(hx - 150f, GameSpace.HEIGHT + 20f)
        path.quadTo(hx - 115f, hy - 210f, hx, hy - 255f)
        path.quadTo(hx + 115f, hy - 210f, hx + 150f, GameSpace.HEIGHT + 20f)
        path.close()
        canvas.drawPath(path, paint)

        // Pointed horse ears
        for (side in -1..1 step 2) {
            val ex = hx + side * 62f
            path.rewind()
            path.moveTo(ex - 26f, hy - 215f)
            path.lineTo(ex + side * 12f, hy - 345f)
            path.lineTo(ex + 26f, hy - 215f)
            path.close()
            canvas.drawPath(path, paint)
        }
    }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val TRACKING_GRACE_MS = 1_500L
        const val HOOFBEAT_INTERVAL_MS = 352L
    }
}
