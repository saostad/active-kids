package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.DisplayFont
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.sin

internal class AnimalSafariGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    private val pairs: Boolean = false,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 4)), sound) {
    override val kind = GameKind.ANIMAL_SAFARI
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption
        get() = if (pairs) tr("Copy both animals in order for double points", "حرکت هر دو حیوان را به‌ترتیب انجام بده")
        else tr(
            "Copy the animal’s move for a photo.",
            "حرکت حیوان را تقلید کن تا عکس بگیریم!",
        )

    private val assets = AnimalSafariAssets.load(context)
    private val displayTypeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD
    /** Fruit Punch-style warm dusk wash over the camera picture, so the skeleton reads against a bright room. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x120A04, topAlpha = 0x30, bottomAlpha = 0x80, edgeAlpha = 0x90)
    private val playerCount = minOf(settings.maxPlayers, 4).coerceAtLeast(1)
    private val logic = AnimalSafariLogic(playerCount, settings.difficultyFor(GameKind.ANIMAL_SAFARI), settings, pairs = pairs)

    private var soundedCard = -1
    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(4)
    private var missingMs = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val displayTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val displayOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()
    private val spriteRect = RectF()

    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 3

    internal val cardAgeForSim get() = logic.cardAgeMs
    internal val activeAnimalForSim: SafariAnimal get() = logic.currentAnimal

    private val displayX = FloatArray(4) { Float.POSITIVE_INFINITY }
    override val showPlayerScorePills = false

    // Synthetic tracks are enrolled in tracker order. Ask for the instruction at the body
    // position on screen, without assigning a real person's seat from their position.
    internal fun targetHandsForSim(x: Float): SafariHands? {
        val slot = lastPoses.indices.filter { lastPoses[it] != null }.minByOrNull { abs(displayX[it] - x) }
        return if (slot == null) logic.currentAnimal.first else logic.targetHands(slot)
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!hasStartedPlay) {
            if (poses.isEmpty()) return false
            for ((slot, pose) in poses) logic.calibrate(slot, pose)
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
        for (slot in 0 until playerCount) {
            lastPoses[slot] = poses[slot]
            poses[slot]?.let { displayX[slot] = it.hipCenter.x }
        }
        val gained = logic.advance(dtMs, poses)
        if (soundedCard != logic.cardNumber) {
            cue(logic.currentAnimal.sound)
            soundedCard = logic.cardNumber
        }
        var anyScored = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScored = true
            }
        }

        when {
            logic.events.any { it.type == SafariEventType.ALBUM_COMPLETE } -> cue(SoundFx.Sfx.STAR_AWARD)
            logic.events.any { it.type == SafariEventType.ANIMAL_MASTERED } -> cue(SoundFx.Sfx.SAFARI_SNAP)
        }
        for (ev in logic.events) {
            val anchorX = lastPoses[ev.slot]?.shoulderCenter?.x ?: CENTER_X
            val anchorY = (lastPoses[ev.slot]?.shoulderCenter?.y ?: 420f) - 90f
            when (ev.type) {
                SafariEventType.ANIMAL_MASTERED -> {
                    fx.burst(anchorX, anchorY, ParticleStyle.SPARKLE, 20, ev.animal.color, 360f, 15f, 500L)
                    fx.popup(
                        "+${AppLocale.num(ev.points)}",
                        anchorX + 83f,
                        anchorY + 157f,
                        ev.animal.color,
                        46f,
                        880L,
                    )
                }
                SafariEventType.CARD_COMPLETE -> Unit
                SafariEventType.ALBUM_COMPLETE -> {
                    fx.confettiShower(GameSpace.WIDTH, 38)
                    fx.popup(
                        tr("ALBUM COMPLETE! +${ev.points}", "آلبوم کامل شد! +${AppLocale.num(ev.points)}"),
                        CENTER_X,
                        877f,
                        0xFFFACC15.toInt(),
                        56f,
                        1_200L,
                    )
                }
                SafariEventType.STREAK_MILESTONE -> {
                    fx.confettiShower(GameSpace.WIDTH, 24)
                    fx.popup(
                        tr("WILD STREAK ×${ev.streak}!", "رکورد سافاری ×${AppLocale.num(ev.streak)}!"),
                        CENTER_X,
                        863f,
                        0xFFFACC15.toInt(),
                        46f,
                        950L,
                    )
                }
            }
        }
        return anyScored
    }

    override fun drawPlay(canvas: Canvas) {
        drawSafariAtmosphere(canvas)
        canvas.withSave {
            translate(0f, -68f)
            drawSafariTargetCard(this)
        }
        logic.partner?.let { buddy ->
            val x = if (logic.answering) 482f else 1438f
            ArcadeArt.drawGlassPill(canvas, x - 64, 115f, x + 64, 265f, 28f, 0xEB142341.toInt(), buddy.color, 3f)
            val sprite = assets.spriteFor(buddy)
            if (sprite != null) {
                spriteRect.set(x - 50, 122f, x + 50, 222f)
                canvas.drawBitmap(sprite, null, spriteRect, bitmapPaint)
            } else drawDisplayText(canvas, buddy.emoji, x, 200f, 70f, Color.WHITE)
            drawDisplayText(canvas, if (logic.answering) "1 →" else "→ 2", x, 248f, 31f, Color.WHITE)
        }
        drawPlayerHoldAuras(canvas)
        drawBottomSafariAlbum(canvas)
    }

    private fun drawSafariAtmosphere(canvas: Canvas) {
        assets.savannaBg?.let { bg ->
            rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
            bitmapPaint.alpha = stage.sceneryAlpha
            canvas.drawBitmap(bg, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
        stage.shade(canvas)
        if (pairs) {
            paint.color = 0x66071652
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
            paint.color = 0xFFFDEAC2.toInt()
            canvas.drawCircle(202f, 202f, 66f, paint)
            for (i in 1..42) {
                val glow = .5f + .5f * sin(playTimeMs * .003f + i)
                paint.color = Color.argb((glow * 200).toInt(), 215, 255, 87)
                canvas.drawCircle(i * 377f % GameSpace.WIDTH, 720f + 135f * sin(i * 1.8f + glow), 5f * glow, paint)
            }
        }
        // Sunlit pollen drifts across the distant valley on the simulation clock.
        for (i in 0..21) {
            val t = (playTimeMs * .00012f + i * .137f) % 1f
            paint.color = Color.argb((sin(t * Math.PI) * 136).toInt(), 255, 224, 140)
            canvas.drawCircle((i * 327f + 180f * t) % GameSpace.WIDTH, 915f - t * 620f, 2f + i % 4, paint)
        }
    }

    private fun drawSafariTargetCard(canvas: Canvas) {
        val animal = logic.currentAnimal
        val showCue = hints.show("safari-cue-${animal.name}", logic.cardNumber)
        val shade = ColorUtils.setAlphaComponent(animal.color, 145)
        // Keep the upper strip clear of the outside players in a four-person round.
        ArcadeArt.drawGlassPill(canvas, 570f, 181f, 1350f, 335f, 34f, 0xEB092728.toInt(), animal.color, 3f)
        val bob = sin(playTimeMs * .006f) * 4f
        paint.color = ColorUtils.setAlphaComponent(animal.color, 48)
        canvas.drawCircle(657f, 257f, 64f, paint)
        val sprite = assets.spriteFor(animal)
        if (sprite != null) {
            spriteRect.set(592f, 192f + bob, 722f, 322f + bob)
            canvas.drawBitmap(sprite, null, spriteRect, bitmapPaint)
        } else {
            drawDisplayText(canvas, animal.emoji, 657f, 283f, 78f, Color.WHITE)
        }
        drawDisplayText(canvas, animal.title, 909f, if (showCue) 244f else 271f, 35f, animal.color)
        if (showCue) {
            drawDisplayText(canvas, animal.cue, 909f, 288f, 26f, Color.WHITE, outlineWidth = 3f)
        }
        if (animal.second == null) {
            drawPoseGuideDiagram(canvas, animal, 1208f, 248f, animal.color, animal.first)
        } else {
            fun active(hands: SafariHands?) = lastPoses.indices.any {
                lastPoses[it] != null && !logic.isDone(it) && logic.targetHands(it) == hands
            }
            drawPoseGuideDiagram(canvas, animal, 1140f, 248f, if (active(animal.first)) animal.color else shade, animal.first)
            drawDisplayText(canvas, "→", 1205f, 257f, 28f, Color.WHITE)
            drawPoseGuideDiagram(canvas, animal, 1270f, 248f, if (active(animal.second)) animal.color else shade, animal.second)
        }
        paint.color = 0x77000000
        canvas.drawRoundRect(735f, 308f, 1314f, 318f, 5f, 5f, paint)
        paint.color = animal.color
        canvas.drawRoundRect(735f, 308f, 735f + 579f * (1f - logic.promptProgress), 318f, 5f, 5f, paint)
    }

    private fun drawPoseGuideDiagram(canvas: Canvas, animal: SafariAnimal, cx: Float, cy: Float, color: Int, hands: SafariHands?) {
        val crouch = if (animal == SafariAnimal.FROG || animal == SafariAnimal.CRAB) 11f else 0f
        val lean = if (animal == SafariAnimal.FLAMINGO) 7f else 0f
        val shY = cy - 16f + crouch
        val hipY = cy + 16f + crouch * 0.7f
        val headY = shY - 14f

        paint.color = color
        canvas.drawCircle(cx + lean * 0.6f, headY, 9f, paint)
        strokePaint.color = color
        strokePaint.strokeWidth = 5f
        // Torso
        canvas.drawLine(cx + lean * 0.4f, shY, cx, hipY, strokePaint)

        // Legs
        when (animal) {
            SafariAnimal.FROG, SafariAnimal.CRAB -> {
                canvas.drawLine(cx, hipY, cx - 18f, hipY + 14f, strokePaint)
                canvas.drawLine(cx - 18f, hipY + 14f, cx - 14f, hipY + 30f, strokePaint)
                canvas.drawLine(cx, hipY, cx + 18f, hipY + 14f, strokePaint)
                canvas.drawLine(cx + 18f, hipY + 14f, cx + 14f, hipY + 30f, strokePaint)
            }
            SafariAnimal.FLAMINGO -> {
                canvas.drawLine(cx, hipY, cx - 6f, hipY + 34f, strokePaint)
                canvas.drawLine(cx, hipY, cx + 22f, hipY + 6f, strokePaint)
                canvas.drawLine(cx + 22f, hipY + 6f, cx + 8f, hipY + 18f, strokePaint)
            }
            else -> {
                canvas.drawLine(cx, hipY, cx - 12f, hipY + 34f, strokePaint)
                canvas.drawLine(cx, hipY, cx + 12f, hipY + 34f, strokePaint)
            }
        }

        if (hands != null) {
            val center = Point(cx, shY)
            fun arm(side: Float, hand: Point) {
                val shoulder = cx + side * 8f
                val elbowX = (shoulder + hand.x) / 2f + side * 6f
                val elbowY = (shY + hand.y) / 2f + 6f
                canvas.drawLine(shoulder, shY, elbowX, elbowY, strokePaint)
                canvas.drawLine(elbowX, elbowY, hand.x, hand.y, strokePaint)
                canvas.drawCircle(hand.x, hand.y, 4.5f, paint)
            }
            canvas.drawLine(cx - 8f, shY, cx + 8f, shY, strokePaint)
            arm(-1f, hands.left(center, 34f))
            arm(1f, hands.right(center, 34f))
            return
        }

        // Arms
        when (animal) {
            SafariAnimal.EAGLE, SafariAnimal.FLAMINGO -> {
                val flap = sin(playTimeMs * 0.008f) * 6f
                canvas.drawLine(cx + lean * 0.4f, shY, cx - 42f, shY - 4f + flap, strokePaint)
                canvas.drawLine(cx + lean * 0.4f, shY, cx + 42f, shY - 4f + flap, strokePaint)
            }
            SafariAnimal.GIRAFFE -> {
                canvas.drawLine(cx, shY, cx - 14f, shY - 34f, strokePaint)
                canvas.drawLine(cx, shY, cx + 14f, shY - 34f, strokePaint)
            }
            SafariAnimal.ELEPHANT -> {
                val sway = sin(playTimeMs * 0.008f) * 8f
                canvas.drawLine(cx, shY, cx - 22f, shY + 16f, strokePaint)
                canvas.drawLine(cx, shY, cx + 4f + sway, shY + 34f, strokePaint)
            }
            SafariAnimal.FROG -> {
                canvas.drawLine(cx, shY, cx - 22f, shY + 20f, strokePaint)
                canvas.drawLine(cx, shY, cx + 22f, shY + 20f, strokePaint)
            }
            SafariAnimal.CRAB -> {
                canvas.drawLine(cx, shY, cx - 28f, shY - 8f, strokePaint)
                canvas.drawLine(cx - 28f, shY - 8f, cx - 32f, shY - 24f, strokePaint)
                canvas.drawLine(cx, shY, cx + 28f, shY - 8f, strokePaint)
                canvas.drawLine(cx + 28f, shY - 8f, cx + 32f, shY - 24f, strokePaint)
            }
            else -> error("Missing guide for $animal")
        }
    }

    private fun drawPlayerHoldAuras(canvas: Canvas) {
        for (slot in 0 until playerCount) {
            val pose = lastPoses[slot] ?: continue
            val pColor = Palette.player(slot)
            val done = logic.isDone(slot)
            val prog = if (done) 1f else logic.holdProgress(slot)
            val cx = pose.shoulderCenter.x
            val cy = pose.shoulderCenter.y + pose.torsoHeight * .52f
            val size = (pose.torsoHeight * .34f).coerceIn(42f, 88f)
            val badgeY = minOf(913f, pose.hipCenter.y + .21f * pose.torsoHeight)
            ArcadeArt.drawGlassPill(canvas, cx - 61f, badgeY - 24f, cx + 61f, badgeY + 24f,
                20f, 0xDE0B252C.toInt(), pColor, 2f)
            drawDisplayText(canvas, "${AppLocale.playerTag(slot)}  ${AppLocale.num(scores[slot])}",
                cx, badgeY + 9f, 26f, pColor, outlineWidth = 3f)
            if (!done) {
                logic.targetHands(slot)?.let { target ->
                    val left = target.left(pose.shoulderCenter, pose.torsoHeight)
                    val right = target.right(pose.shoulderCenter, pose.torsoHeight)
                    markHand(canvas, left, pose.left.hand, pose.torsoHeight, pColor)
                    markHand(canvas, right, pose.right.hand, pose.torsoHeight, pColor)
                }
            }
            // Every participant sees their own shutter and earns their own portrait.
            val radius = if (done) size else size * .57f
            paint.color = 0xC509282A.toInt()
            canvas.drawCircle(cx, cy, radius, paint)
            ArcadeArt.drawArcRing(canvas, cx, cy, radius, 7f, prog, 0x77FFFFFF, if (done) 0xFF67E39B.toInt() else pColor)
            val sprite = if (done) assets.spriteFor(logic.currentAnimal) else null
            if (sprite != null) {
                val t = logic.rewardAge(slot).coerceIn(0f, 1f)
                val r = radius * (.92f + .13f * sin(t * Math.PI).toFloat())
                spriteRect.set(cx - r, cy - r, cx + r, cy + r)
                canvas.drawBitmap(sprite, null, spriteRect, bitmapPaint)
            } else {
                val second = logic.currentAnimal.second
                val status = if (second == null) "${(prog * 100).toInt()}%"
                    else if (logic.targetHands(slot) == second) "2/2" else "1/2"
                drawDisplayText(canvas, status, cx, cy + 9f, 25f, Color.WHITE)
            }
        }
    }

    private fun markHand(canvas: Canvas, target: Point, hand: Point?, torso: Float, color: Int) {
        val reached = hand != null && hand.distanceTo(target) <= torso * logic.tolerance
        val tint = if (reached) 0xFF76F7B5.toInt() else color
        strokePaint.strokeWidth = 4f
        strokePaint.color = ColorUtils.setAlphaComponent(tint, 220)
        if (!reached && hand != null) {
            paint.color = ColorUtils.setAlphaComponent(tint, 160)
            for (step in 1..4) {
                val t = (step + (playTimeMs % 480) / 480f) / 6f
                canvas.drawCircle(hand.x + (target.x - hand.x) * t, hand.y + (target.y - hand.y) * t, 5f, paint)
            }
        }
        val radius = torso * logic.tolerance * .42f
        paint.color = ColorUtils.setAlphaComponent(tint, 74)
        canvas.drawCircle(target.x, target.y, radius, paint)
        canvas.drawCircle(target.x, target.y, radius, strokePaint)
    }

    private fun drawBottomSafariAlbum(canvas: Canvas) {
        val album = logic.stampPage
        ArcadeArt.drawGlassPill(canvas, 608f, 970f, 1312f, 1067f, 26f, 0xDB092728.toInt(), 0xFFFFCF63.toInt(), 3f)
        assets.camera?.let {
            spriteRect.set(624f, 985f, 688f, 1049f)
            canvas.drawBitmap(it, null, spriteRect, bitmapPaint)
        }
        drawDisplayText(canvas, "${logic.masteredAnimals.size}/${SafariAnimal.entries.size}", 752f, 1029f, 29f, Color.WHITE)
        for ((idx, animal) in album.withIndex()) {
            val cx = 852f + idx * 81f
            val unlocked = animal in logic.masteredAnimals
            paint.color = if (unlocked) ColorUtils.setAlphaComponent(animal.color, 86) else 0x99000000.toInt()
            canvas.drawCircle(cx, 1018f, 34f, paint)
            strokePaint.color = if (animal == logic.currentAnimal) Color.WHITE else if (unlocked) animal.color else 0x44FFFFFF
            strokePaint.strokeWidth = 3f
            canvas.drawCircle(cx, 1018f, 34f, strokePaint)
            assets.spriteFor(animal)?.let { sprite ->
                bitmapPaint.alpha = if (unlocked) 255 else if (animal == logic.currentAnimal) 200 else 65
                spriteRect.set(cx - 30f, 988f, cx + 30f, 1048f)
                canvas.drawBitmap(sprite, null, spriteRect, bitmapPaint)
                bitmapPaint.alpha = 255
            }
        }
    }

    private fun drawDisplayText(
        canvas: Canvas,
        value: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        align: Paint.Align = Paint.Align.CENTER,
        outlineColor: Int = 0xFF0A1220.toInt(),
        outlineWidth: Float = 5f,
    ) {
        val face = DisplayFont.resolve(displayTypeface, display = true)
        val rendered = AppLocale.digits(value)
        displayOutlinePaint.typeface = face
        displayOutlinePaint.textSize = size
        displayOutlinePaint.textAlign = align
        displayOutlinePaint.color = outlineColor
        displayOutlinePaint.strokeWidth = outlineWidth
        canvas.drawText(rendered, x, y, displayOutlinePaint)
        displayTextPaint.typeface = face
        displayTextPaint.textSize = size
        displayTextPaint.textAlign = align
        displayTextPaint.color = color
        canvas.drawText(rendered, x, y, displayTextPaint)
    }

    private companion object {
        const val CENTER_X = GameSpace.WIDTH / 2f
        const val TRACKING_GRACE_MS = 1_500L
    }
}
