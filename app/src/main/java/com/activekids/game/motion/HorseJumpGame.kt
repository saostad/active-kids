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
import com.activekids.i18n.AppLocale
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
    pennants: Boolean = false,
) : TimedMotionGame(settings.copy(maxPlayers = 1), sound, roundDurationMs) {
    override val kind = GameKind.HORSE_JUMP
    override val scoreSound: SoundFx.Sfx? = null
    override val countdownCaption
        get() = if (flags != null) tr("Jump fences · Reach up on the flag side", "از مانع بپر و دست سمت پرچم را بالا ببر")
        else tr(
            "Stand tall. Jump as the fence reaches you.",
            "صاف بایست. تا مانع به تو رسید بپر.",
        )

    private val logic = HorseJumpLogic(
        jumpFraction = settings.runnerJumpPercent / 100f,
        jumpMs = (settings.runnerJumpSeconds * 1000f).toLong().coerceAtLeast(350L),
        difficulty = settings.difficultyFor(GameKind.HORSE_JUMP),
        fences = HorseJumpCourse.forRide(roundDurationMs),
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
    private var preparingRide = false
    override val waitingTitle get() = if (preparingRide) tr("Preparing the course", "در حال آماده‌سازی مسیر") else super.waitingTitle
    override val waitingCaption get() = if (preparingRide) countdownCaption else super.waitingCaption
    private var lastPose: MotionPose? = null
    private var missingMs = 0L
    private var hoofTimerMs = 0L
    private var lastWindowTickFence = -1
    private val fenceCueMs = (settings.horseFenceCueSeconds * 1000f).toLong()
    private val flags = if (pennants) BridleFlags(logic.fences, fenceCueMs) else null
    internal val flagForSim get() = flags?.side
    private var lastFeetVisible = true
    private var loggedRejections = 0
    override val firstPersonRideActive get() = hasStartedPlay && missingMs < TRACKING_GRACE_MS
    private var jumpResult = ""
    private var resultColor = Color.WHITE
    private var resultDetail = ""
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
            preparingRide = videoPlayer?.preparing == true
            if (preparingRide) return false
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
        if (flags?.collect(logic.elapsedMs, poses[0]) == true) {
            scores[0] += HorseJumpGrade.GREAT.points
            cue(SoundFx.Sfx.POWERUP)
            fx.burst(flags.x, flags.y, com.activekids.game.ParticleStyle.SPARKLE, 16, 0xFFFFD154.toInt())
        }

        videoPlayer?.setTargetTimeMs(logic.courseTimeMs)

        if (logic.rejectedTakeoffs != loggedRejections) {
            loggedRejections = logic.rejectedTakeoffs
            Log.i(NoticeCenter.TAG, "[horse-jump] takeoff rejected: feet did not lift peakFootLift=%.3f elapsedMs=%d".format(logic.lastTakeoffPeakFootLift, logic.elapsedMs))
        }
        if (logic.didJumpThisStep) {
            Log.i(NoticeCenter.TAG, "[horse-jump] jump accepted peakFootLift=%.3f elapsedMs=%d".format(logic.lastTakeoffPeakFootLift, logic.elapsedMs))
            if (gained == 0) cue(SoundFx.Sfx.JUMP)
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

        var accentSound: SoundFx.Sfx? = null
        for (ev in logic.events) {
            when (ev.type) {
                HorseJumpEventType.CLEARED -> {
                    val isWater = ev.fence?.isWater == true
                    val isPerfect = ev.grade == HorseJumpGrade.PERFECT
                    accentSound = when {
                        isWater -> SoundFx.Sfx.WATER_SPLASH
                        isPerfect -> SoundFx.Sfx.PERFECT
                        else -> SoundFx.Sfx.CLEAR
                    }
                    resultColor = checkNotNull(ev.grade).color
                    jumpResult = "${ev.grade.label}  +${AppLocale.num(ev.points)}"
                    resultDetail = when {
                        isPerfect -> ev.fence?.label.orEmpty()
                        ev.timingErrorMs < 0 -> tr("A little early", "کمی زود پریدی")
                        else -> tr("A little late", "کمی دیر پریدی")
                    }
                    jumpResultUntilMs = logic.elapsedMs + fenceCueMs
                }
                HorseJumpEventType.MISSED -> {
                    jumpResult = tr("Fence missed", "مانع از دست رفت")
                    resultColor = 0xFFFF9C88.toInt()
                    resultDetail = ev.fence?.label.orEmpty()
                    jumpResultUntilMs = logic.elapsedMs + fenceCueMs
                }
                HorseJumpEventType.STREAK_MILESTONE -> {
                    if (accentSound != SoundFx.Sfx.WATER_SPLASH) accentSound = SoundFx.Sfx.FEVER
                    resultDetail = tr("${ev.streak} in a row", "${AppLocale.num(ev.streak)} پرش پیاپی")
                }
                HorseJumpEventType.HEART_RECOVERED -> {
                    if (accentSound != SoundFx.Sfx.WATER_SPLASH) accentSound = SoundFx.Sfx.POWERUP
                    resultDetail = tr("Heart recovered", "یک قلب برگشت")
                }
            }
        }
        accentSound?.let { cue(it) }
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
        flags?.draw(canvas)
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

    /** Keep the last result separate from the next cue, especially at the double fences. */
    private fun drawJumpMeter(canvas: Canvas) {
        val result = logic.elapsedMs < jumpResultUntilMs
        val airborne = logic.airborne
        val accent = when {
            result -> resultColor
            airborne -> 0xFF7CF1D4.toInt()
            else -> 0xFFD8B981.toInt()
        }
        val lift = if (airborne) sin(logic.jumpProgress * PI).toFloat() else logic.liveLiftFraction.coerceIn(0f, 1f)
        canvas.drawRoundRect(38f, 884f, 516f, 1038f, 32f, 32f, paint.apply { color = 0xDC0C211F.toInt() })
        // A horseshoe rises with the rider. The side slots are the nail holes.
        val centre = 958f - 23f * lift
        paint.style = Paint.Style.STROKE
        paint.strokeCap = Paint.Cap.ROUND
        paint.strokeWidth = 17f
        paint.color = accent
        canvas.drawArc(74f, centre - 37f, 146f, centre + 37f, -40f, 260f, false, paint)
        paint.style = Paint.Style.FILL
        paint.color = 0xFF163535.toInt()
        for (side in -1..1 step 2) {
            canvas.drawCircle(110f + side * 36f, centre, 3f, paint)
            canvas.drawCircle(110f + side * 31f, centre + 18f, 3f, paint)
        }
        val heading = when {
            result -> jumpResult
            airborne -> tr("Airborne", "در هوا")
            else -> tr("Perfect jumps  ${logic.perfectCount}", "پرش عالی  ${AppLocale.num(logic.perfectCount)}")
        }
        val sub = if (result) resultDetail else tr("Streak  ${logic.streak}", "پیاپی  ${AppLocale.num(logic.streak)}")
        ArcadeArt.drawOutlinedText(canvas, heading, 323f, 935f, 34f, accent, outlineWidth = 2f)
        ArcadeArt.drawOutlinedText(canvas, sub, 323f, 975f, 27f, Color.WHITE, outlineWidth = 2f)
        if (logic.fences.isEmpty()) return
        val step = 422f / logic.fences.size
        logic.fences.forEachIndexed { i, fence ->
            val left = 66f + step * i
            val next = logic.nextFenceIndex == i
            paint.color = when (logic.fenceStatuses[i]) {
                HorseFenceStatus.PERFECT -> 0xFFFFD36E.toInt()
                HorseFenceStatus.CLEARED -> 0xFF7CE7C1.toInt()
                HorseFenceStatus.MISSED -> 0xFFFF907C.toInt()
                HorseFenceStatus.UPCOMING -> when {
                    next -> Color.WHITE
                    fence.isWater -> 0xFF46B4DA.toInt()
                    else -> 0xFF51726C.toInt()
                }
            }
            canvas.drawRoundRect(left, if (next) 994f else 1002f, left + step - 4f, 1013f, 4f, 4f, paint)
        }
    }

    private fun drawFenceCue(canvas: Canvas) {
        val cue = logic.activeCueFence(fenceCueMs)
        if (!logic.feetVisible || logic.feetPlantedHintMs > 0L) {
            val message = if (!logic.feetVisible) tr("Step back until both feet are in view", "کمی عقب برو تا هر دو پایت دیده شود")
                else tr("Lift both feet to jump", "برای پرش هر دو پا را بلند کن")
            ArcadeArt.drawOutlinedText(canvas, message, GameSpace.WIDTH - 44f, 998f, 40f, Color.WHITE, Paint.Align.RIGHT)
            return
        }
        if (cue == null) return
        val teach = hints.show(if (cue.fence.isWater) "horse-splash" else "horse-jump", cue.fence)
        val accent = when {
            cue.inPerfectWindow -> 0xFFFFD36E.toInt()
            cue.inJumpWindow -> 0xFF7CE7C1.toInt()
            cue.fence.isWater -> 0xFF80DDFF.toInt()
            else -> Color.WHITE
        }
        val message = when {
            cue.inJumpWindow && teach -> tr("Jump now", "الان بپر")
            else -> cue.fence.label
        }
        // Bronze gates show a combination. The moving pin and gold segment use the
        // very same takeoff window as the scorer, including its late side.
        val left = 1360f
        val right = GameSpace.WIDTH - 72f
        paint.color = 0xE00C211F.toInt()
        canvas.drawRoundRect(left - 28f, 894f, right + 28f, 1038f, 32f, 32f, paint)
        ArcadeArt.drawOutlinedText(canvas, message, left + 176f, 952f, 35f, accent, outlineWidth = 2f)
        val marker = if (cue.inJumpWindow) "↑" else AppLocale.num(cue.fence.number)
        paint.color = if (cue.fence.isCombo) 0xFFB97743.toInt() else 0xFF306A62.toInt()
        canvas.drawRoundRect(right - 85f, 906f, right, 965f, 20f, 20f, paint)
        ArcadeArt.drawOutlinedText(canvas, marker, right - 43f, 950f, 37f, Color.WHITE, outlineWidth = 1f)
        fun x(fraction: Float) = left + (right - left) * fraction
        paint.color = 0xFF53676A.toInt()
        canvas.drawRoundRect(left, 988f, right, 1006f, 9f, 9f, paint)
        paint.color = 0xFF39B997.toInt()
        canvas.drawRoundRect(x(cue.openAt), 988f, right, 1006f, 9f, 9f, paint)
        paint.color = 0xFFFFD36E.toInt()
        canvas.drawRoundRect(x(cue.perfectStart), 982f, x(cue.perfectEnd), 1012f, 8f, 8f, paint)
        paint.color = 0xFF092221.toInt()
        canvas.drawCircle(x(cue.cursor), 997f, 18f, paint)
        paint.color = Color.WHITE
        canvas.drawCircle(x(cue.cursor), 997f, 12f, paint)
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
