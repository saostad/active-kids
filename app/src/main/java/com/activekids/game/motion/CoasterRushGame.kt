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
import com.activekids.game.Palette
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
    internal val switchback: Boolean = false,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound) {
    override val kind = GameKind.COASTER_RUSH
    override val scoreSound: SoundFx.Sfx? = null
    override val countdownCaption
        get() = if (switchback) tr("Bank with a hand up · Duck under rails", "توی پیچ با یک دست بالا خم شو")
        else tr(
            "Lean into turns. Lift your hands on drops.",
            "در پیچ‌ها خم شو. در سقوط‌ها دستت را بالا ببر.",
        )

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val logic = CoasterRushLogic(playerCount, settings.difficultyFor(GameKind.COASTER_RUSH),
        settings.bodyMotionTuning.copy(sitDepth = settings.coasterDuckPercent / 100f), switchback)
    private val art = CoasterRushAssets.load(context)
    private val badgeRect = RectF()
    private val present = BooleanArray(playerCount)
    private val award = IntArray(playerCount)
    private var showingResult = 0
    private var preparingRide = false
    override val waitingTitle get() = if (preparingRide) tr("Getting on board", "آماده شدن ترن") else super.waitingTitle
    override val waitingCaption get() = if (preparingRide) countdownCaption else super.waitingCaption
    private val notices = (context?.applicationContext as? ActiveKidsApp)?.notices
    private var showingPracticeTrack = false
    private var videoPlayer: PovVideoPlayer? = context?.let {
        PovVideoPlayer(it, VIDEO_ASSET, loop = true)
    }

    private var hasStartedPlay = false
    private var missingMs = 0L
    private var videoTimeMs = 0L
    private var videoRemainder = 0.0
    private var lastWindowTickCue = -1
    private var cueResult = ""
    private var resultOnLeft = false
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
            preparingRide = videoPlayer?.preparing == true
            if (preparingRide || poses.isEmpty()) return false
            for (i in 0 until playerCount) poses[i]?.let {
                logic.calibrate(i, it)
            }
            missingMs = 0L
            return true
        }
        return if (poses.isNotEmpty()) {
            missingMs = 0L
            true
        } else {
            missingMs += dtMs
            missingMs < TRACKING_GRACE_MS
        }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        // A missing seat cannot clear the next turn by holding its last known pose.
        for (i in present.indices) present[i] = i in poses
        val gained = logic.advance(dtMs, poses)
        val number = logic.activeCue(LEAD_MS)?.cue?.number
        if (number != null && number != showingResult) {
            showingResult = number
            award.fill(0)
        }
        var anyScore = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                award[i] += gained[i]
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
            if (logic.events.isEmpty()) cue(SoundFx.Sfx.TICK)
        }

        if (logic.events.isNotEmpty()) {
            resultOnLeft = logic.events.first().action == CoasterAction.LEAN_LEFT
            val double = logic.events.any { it.type == CoasterEventType.DOUBLE_THRILL }
            val healed = logic.events.any { it.type == CoasterEventType.HEART_RECOVERED }
            val missed = logic.events.any { it.type == CoasterEventType.MISSED }
            cue(when {
                healed -> SoundFx.Sfx.POWERUP
                double -> SoundFx.Sfx.COASTER_DOUBLE
                missed -> SoundFx.Sfx.COASTER_MISS
                else -> SoundFx.Sfx.COASTER_THRILL
            })
            cueResult = when {
                healed -> tr("Heart recovered", "یک قلب برگشت")
                double -> tr("Together!", "با هم!")
                missed -> tr("Move missed", "حرکت از دست رفت")
                else -> tr("Nice move!", "آفرین!")
            }
            cueResultUntilMs = logic.elapsedMs + RESULT_MS
        }
        return anyScore
    }

    override fun drawPlay(canvas: Canvas) {
        // Full-brightness first-person coaster footage with no center clutter, matching Horse Jump.
        val state = canvas.save()
        if (switchback) canvas.scale(-1f, 1f, GameSpace.WIDTH / 2, 0f)
        val rendered = videoPlayer?.drawFrame(canvas, videoDest, bitmapPaint) == true
        canvas.restoreToCount(state)
        if (!rendered) {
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
        val active = logic.activeCue(LEAD_MS)?.takeIf {
            present.indices.any { slot -> present[slot] && !logic.isSlotClearedForCurrentCue(slot) }
        }
        if (active == null && logic.elapsedMs >= cueResultUntilMs) return

        // Keep the train in sight. The instruction sits on the side of the actual bank.
        val action = active?.cue?.action
        val left = if (action == CoasterAction.LEAN_LEFT || (action == null && resultOnLeft)) 44f else GameSpace.WIDTH - 524f
        val right = left + 480f
        val tint = action?.color ?: if (award.any { it > 0 }) 0xFF75F7C7.toInt() else 0xFFFFAA98.toInt()
        paint.color = 0xE6111933.toInt()
        canvas.drawRoundRect(left, 874f, right, 1038f, 34f, 34f, paint)
        if (action != null) {
            val teach = hints.show("coaster-move-$action", active.cue)
            val icon = art.spriteFor(action)
            val x = left + 79f
            val size = if (active.inActionWindow) 66f else 51f
            if (icon != null) {
                badgeRect.set(x - size, 946f - size, x + size, 946f + size)
                canvas.drawBitmap(icon, null, badgeRect, bitmapPaint)
            } else ArcadeArt.drawOutlinedText(canvas, action.arrow, x, 966f, 64f, tint)
            if (switchback && (action == CoasterAction.LEAN_LEFT || action == CoasterAction.LEAN_RIGHT)) {
                val hand = art.spriteFor(CoasterAction.HANDS_UP)
                paint.color = 0xEA111933.toInt()
                canvas.drawCircle(x, 803f, 62f, paint)
                if (hand != null) {
                    badgeRect.set(x - 51f, 752f, x + 51f, 854f)
                    canvas.drawBitmap(hand, null, badgeRect, bitmapPaint)
                } else ArcadeArt.drawOutlinedText(canvas, "↑", x, 825f, 66f, tint)
            }
            val label = when {
                !teach -> action.arrow
                active.inActionWindow -> action.prompt
                else -> tr("Get ready", "آماده باش")
            }
            ArcadeArt.drawOutlinedText(canvas, label, left + 298f, 924f, 37f, tint, outlineWidth = 1f)
            val span = right - left - 64f
            paint.color = 0xFF525C7E.toInt()
            canvas.drawRoundRect(left + 32f, 1003f, right - 32f, 1016f, 6f, 6f, paint)
            paint.color = tint
            canvas.drawRoundRect(left + 32f + active.opensAt * span, 1003f, right - 32f, 1016f, 6f, 6f, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(left + 32f + span * active.progress, 1009f, 12f, paint)
        } else {
            ArcadeArt.drawOutlinedText(canvas, cueResult, left + 240f, 933f, 42f, tint, outlineWidth = 2f)
        }
        val n = present.count { it }
        var column = 0
        for (slot in present.indices) if (present[slot]) {
            val x = (if (active != null) left + 298f else left + 240f) + (column++ - (n - 1) / 2f) * 148f
            val y = if (active != null) 962f else 986f
            val done = award[slot] > 0
            paint.color = if (done) Palette.player(slot) else 0xFF333D5D.toInt()
            canvas.drawRoundRect(x - 68f, y - 24f, x + 68f, y + 24f, 18f, 18f, paint)
            val value = if (done) "+${AppLocale.num(award[slot])}" else action?.arrow ?: "—"
            ArcadeArt.drawOutlinedText(canvas, "${AppLocale.playerTag(slot)}  $value", x, y + 10f, 28f,
                if (done) 0xFF08112A.toInt() else Color.WHITE, outlineWidth = 0f)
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
        const val PLAYBACK_SPEED = CoasterCourse.PLAYBACK_SPEED
        private const val CENTER_X = GameSpace.WIDTH / 2f
        private const val TRACKING_GRACE_MS = 1_500L
        private const val LEAD_MS = 2_200L
        private const val RESULT_MS = 1_800L
    }
}
