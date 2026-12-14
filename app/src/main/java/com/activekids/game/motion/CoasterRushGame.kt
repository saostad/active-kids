package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.withSave
import com.activekids.ActiveKidsApp
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.difficultyFor
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings

internal class CoasterRushGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.COASTER_RUSH
    override val scoreSound: SoundFx.Sfx? = null
    override val countdownCaption
        get() = tr(
            "Lean into turns. Lift your hands on drops.",
            "در پیچ‌ها خم شو. در سقوط‌ها دستت را بالا ببر.",
        )

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = CoasterRushLogic(playerCount, settings.difficultyFor(GameKind.COASTER_RUSH))
    private val notices = (context?.applicationContext as? ActiveKidsApp)?.notices
    private var showingPracticeTrack = false
    private var videoPlayer: PovVideoPlayer? = context?.let {
        PovVideoPlayer(it, VIDEO_ASSET, loop = true)
    }

    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(2)
    private var missingMs = 0L
    private var videoTimeMs = 0L
    private var videoRemainder = 0.0
    private var lastWindowTickCue = -1
    private var cueResult = ""
    private var cueResultUntilMs = 0L

    override val firstPersonRideActive get() = hasStartedPlay && missingMs < TRACKING_GRACE_MS

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val path = Path()
    private val videoDest = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val skyFallback = LinearGradient(
        0f, 0f, 0f, 500f,
        0xFF38BDF8.toInt(), 0xFFBAE6FD.toInt(), Shader.TileMode.CLAMP,
    )
    private val trackFallback = LinearGradient(
        0f, 480f, 0f, GameSpace.HEIGHT,
        0xFFEA580C.toInt(), 0xFF431407.toInt(), Shader.TileMode.CLAMP,
    )

    override val mistakes get() = logic.collisions
    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 3

    internal val activeCueForSim: CoasterCueState? get() = logic.activeCue(LEAD_MS)

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!hasStartedPlay) {
            if (poses.isEmpty()) return false
            for (i in 0 until playerCount) poses[i]?.let {
                lastPoses[i] = it
                logic.calibrate(i, it)
            }
            missingMs = 0L
            return true
        }
        return if (poses.isNotEmpty()) {
            for (i in 0 until playerCount) poses[i]?.let { lastPoses[i] = it }
            missingMs = 0L
            true
        } else {
            missingMs += dtMs
            missingMs < TRACKING_GRACE_MS
        }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        val merged = buildMap {
            for (i in 0 until playerCount) {
                (poses[i] ?: lastPoses[i])?.let { put(i, it) }
            }
        }
        val gained = logic.advance(dtMs, merged)
        var anyScore = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScore = true
            }
        }

        val scaledVideo = dtMs.coerceAtLeast(0L) * PLAYBACK_SPEED.toDouble() + videoRemainder
        val videoStep = scaledVideo.toLong()
        videoRemainder = scaledVideo - videoStep
        videoTimeMs += videoStep
        videoPlayer?.setTargetTimeMs(videoTimeMs)

        val cueState = logic.activeCue(LEAD_MS)
        if (cueState != null && cueState.inActionWindow && lastWindowTickCue != cueState.cue.number) {
            lastWindowTickCue = cueState.cue.number
            cue(SoundFx.Sfx.TICK)
        }

        for (ev in logic.events) {
            when (ev.type) {
                CoasterEventType.CLEARED -> {
                    cue(SoundFx.Sfx.COASTER_THRILL)
                    cue(SoundFx.Sfx.PERFECT)
                    cueResult = "${ev.action?.prompt ?: tr("Nice!", "عالی!")}  +${ev.points}"
                    cueResultUntilMs = logic.elapsedMs + RESULT_MS
                }
                CoasterEventType.DOUBLE_THRILL -> {
                    cue(SoundFx.Sfx.COASTER_DOUBLE)
                    cue(SoundFx.Sfx.FEVER)
                    cueResult = tr("Double thrill!  +${ev.points}", "هیجان دوتایی!  +${ev.points}")
                    cueResultUntilMs = logic.elapsedMs + RESULT_MS
                }
                CoasterEventType.MISSED -> {
                    cue(SoundFx.Sfx.COASTER_MISS)
                    cueResult = tr("Move missed", "حرکت از دست رفت")
                    cueResultUntilMs = logic.elapsedMs + RESULT_MS
                }
                CoasterEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    cueResult += "   ·   ${tr("${ev.streak} in a row", "${ev.streak} تا پشت سر هم")}"
                }
                CoasterEventType.HEART_RECOVERED -> {
                    cue(SoundFx.Sfx.POWERUP)
                    cueResult += "   ·   ${tr("Heart recovered", "یک قلب برگشت")}"
                }
            }
        }
        return anyScore
    }

    override fun drawPlay(canvas: Canvas) {
        // Full-brightness first-person coaster footage with no center clutter, matching Horse Jump.
        if (videoPlayer?.drawFrame(canvas, videoDest, bitmapPaint) != true) {
            if (!showingPracticeTrack) {
                showingPracticeTrack = true
                notices?.fallback(
                    "coaster-ride-video",
                    tr("Coaster footage unavailable. Showing the practice track.", "ویدیوی ترن هوایی در دسترس نیست. مسیر تمرینی نمایش داده می‌شود."),
                    "coaster-rush", "draw ride video", "no decoded frame", "draw practice track",
                )
            }
            drawFallbackTrack(canvas)
        } else if (showingPracticeTrack) {
            showingPracticeTrack = false
            notices?.clear("coaster-ride-video")
        }
        drawRideCue(canvas)
    }

    override fun drawTopHud(canvas: Canvas) {
        val clock = "%d:%02d".format(secondsLeft / 60, secondsLeft % 60)
        val cleared = if (logic.cuesCleared > 0) {
            "    ·    ${tr("${logic.cuesCleared} cleared", "${logic.cuesCleared} حرکت موفق")}"
        } else {
            ""
        }
        ArcadeArt.drawOutlinedText(canvas, clock + cleared, 44f, 64f, 30f, Color.WHITE, Paint.Align.LEFT)
    }

    override fun release() {
        if (showingPracticeTrack) notices?.clear("coaster-ride-video")
        videoPlayer?.release()
        videoPlayer = null
    }

    private fun drawRideCue(canvas: Canvas) {
        val activeCue = logic.activeCue(LEAD_MS)?.takeUnless { cue ->
            (0 until playerCount).all { logic.isSlotClearedForCurrentCue(it) }
        }
        val message = when {
            activeCue != null -> {
                val action = activeCue.cue.action
                val teach = hints.show("coaster-move-$action", activeCue.cue)
                val base = when {
                    activeCue.inActionWindow && teach -> tr("${action.arrow}  ${action.prompt} now", "${action.arrow}  الان ${action.prompt}")
                    activeCue.inActionWindow -> "${action.arrow}  ${action.shortLabel}"
                    teach -> tr("Get ready   ·   ${action.prompt}", "آماده باش   ·   ${action.prompt}")
                    else -> "${action.arrow}  ${action.shortLabel}"
                }
                if (playerCount > 1) {
                    val done = (0 until playerCount).filter { logic.isSlotClearedForCurrentCue(it) }
                    if (done.isNotEmpty()) "$base   ·   ${AppLocale.playerTag(done.first())} ✓" else base
                } else {
                    base
                }
            }
            logic.elapsedMs < cueResultUntilMs && cueResult.isNotEmpty() -> cueResult
            else -> return
        }

        // Edge-only cue keeps the entire roller-coaster track unobstructed, identical to Horse Jump.
        val accent = if (activeCue?.inActionWindow == true) 0xFFFFE29B.toInt() else Color.WHITE
        val right = GameSpace.WIDTH - 44f
        ArcadeArt.drawOutlinedText(canvas, message, right, 998f, 42f, accent, Paint.Align.RIGHT, outlineWidth = 6f)
        if (activeCue != null) {
            val progress = 1f - (activeCue.msUntilTarget.toFloat() / LEAD_MS).coerceIn(0f, 1f)
            paint.color = 0xAA29251E.toInt()
            val left = right - 280f
            canvas.drawRoundRect(left, 1018f, right, 1028f, 5f, 5f, paint)
            paint.color = accent
            canvas.drawRoundRect(left, 1018f, left + (right - left) * progress, 1028f, 5f, 5f, paint)
        }
    }

    private fun drawFallbackTrack(canvas: Canvas) {
        canvas.withSave {
            rotate(logic.cameraTilt, CENTER_X, 540f)
            paint.shader = skyFallback
            drawRect(-200f, -200f, GameSpace.WIDTH + 200f, 520f, paint)
            paint.shader = trackFallback
            drawRect(-200f, 480f, GameSpace.WIDTH + 200f, GameSpace.HEIGHT + 200f, paint)
            paint.shader = null
            strokePaint.color = 0xFFFFEDD5.toInt()
            strokePaint.strokeWidth = 12f
            path.rewind()
            path.moveTo(CENTER_X - 320f, GameSpace.HEIGHT)
            path.lineTo(CENTER_X - 40f, 480f)
            path.moveTo(CENTER_X + 320f, GameSpace.HEIGHT)
            path.lineTo(CENTER_X + 40f, 480f)
            drawPath(path, strokePaint)
        }
    }

    companion object {
        const val VIDEO_ASSET = "pov_adventures/coaster_rush.mp4"
        /** 1.25× turns the 24 fps roller-coaster footage into a fast, smooth 30 fps ride. */
        const val PLAYBACK_SPEED = 1.25f
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
        private const val LEAD_MS = 2_200L
        private const val RESULT_MS = 1_800L
    }
}
