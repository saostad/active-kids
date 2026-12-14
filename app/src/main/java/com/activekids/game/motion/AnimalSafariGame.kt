package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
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
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 4)), sound) {
    override val kind = GameKind.ANIMAL_SAFARI
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption
        get() = tr(
            "Copy the animal’s move for a photo.",
            "حرکت حیوان را تقلید کن تا عکس بگیریم!",
        )

    private val assets = AnimalSafariAssets.load(context)
    private val displayTypeface = assets.displayTypeface ?: Typeface.DEFAULT_BOLD
    /** Fruit Punch-style warm dusk wash over the camera picture, so the skeleton reads against a bright room. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x120A04, topAlpha = 0x30, bottomAlpha = 0x80, edgeAlpha = 0x90)
    private val playerCount = minOf(settings.maxPlayers, 4).coerceAtLeast(1)
    private val logic = AnimalSafariLogic(playerCount, settings.difficultyFor(GameKind.ANIMAL_SAFARI), settings)

    private var soundedCard = -1
    private var hasStartedPlay = false
    private val lastPoses = arrayOfNulls<MotionPose>(4)
    private var missingMs = 0L

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val tintedBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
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
    private val tintFilters = mutableMapOf<Int, PorterDuffColorFilter>()

    override val streak get() = logic.streak
    override val feverActive get() = logic.streak >= 3

    internal val activeAnimalForSim: SafariAnimal get() = logic.currentAnimal

    internal fun targetHandsForSim(slot: Int) = logic.targetHands(slot)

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
        for (slot in 0 until playerCount) lastPoses[slot] = poses[slot]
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

        for (ev in logic.events) {
            val anchorX = lastPoses[ev.slot]?.shoulderCenter?.x ?: CENTER_X
            val anchorY = (lastPoses[ev.slot]?.shoulderCenter?.y ?: 420f) - 90f
            when (ev.type) {
                SafariEventType.ANIMAL_MASTERED -> {
                    cue(SoundFx.Sfx.SAFARI_SNAP)
                    cue(SoundFx.Sfx.SAFARI_MASTER)
                    fx.burst(anchorX, anchorY, ParticleStyle.SPARKLE, 20, ev.animal.color, 360f, 15f, 500L)
                    fx.popup(
                        tr("SNAP! +${ev.points}", "چیلیک! +${AppLocale.num(ev.points)}"),
                        anchorX,
                        (anchorY - 35f).coerceAtLeast(310f),
                        ev.animal.color,
                        46f,
                        880L,
                    )
                }
                SafariEventType.CARD_COMPLETE -> {
                    cue(SoundFx.Sfx.PERFECT)
                    fx.confettiShower(GameSpace.WIDTH, 24)
                }
                SafariEventType.ALBUM_COMPLETE -> {
                    cue(SoundFx.Sfx.STAR_AWARD)
                    fx.confettiShower(GameSpace.WIDTH, 38)
                    fx.popup(
                        tr("ALBUM COMPLETE! +${ev.points}", "آلبوم کامل شد! +${AppLocale.num(ev.points)}"),
                        CENTER_X,
                        225f,
                        0xFFFACC15.toInt(),
                        56f,
                        1_200L,
                    )
                }
                SafariEventType.STREAK_MILESTONE -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.popup(
                        tr("WILD STREAK ×${ev.streak}!", "رکورد سافاری ×${AppLocale.num(ev.streak)}!"),
                        CENTER_X,
                        740f,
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
        drawSafariTargetCard(canvas)
        drawPlayerHoldAuras(canvas)
        drawBottomSafariAlbum(canvas)
    }

    private fun drawSafariAtmosphere(canvas: Canvas) {
        // Alpha-feathered golden Serengeti horizon softly across top edge; center stays clear
        stage.backdrop(canvas) {
            assets.savannaBg?.let { bg ->
                rect.set(0f, 0f, GameSpace.WIDTH, 265f)
                canvas.drawBitmap(bg, null, rect, bitmapPaint)
            }
        }

        // Subtle savanna meadow floor accent along very bottom
        paint.color = 0xAA14532D.toInt()
        canvas.drawRect(0f, 1028f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        strokePaint.color = 0x994ADE80.toInt()
        strokePaint.strokeWidth = 4f
        canvas.drawLine(0f, 1028f, GameSpace.WIDTH, 1028f, strokePaint)

        // Outer golden camera viewfinder corner brackets
        strokePaint.color = 0xAAFACC15.toInt()
        strokePaint.strokeWidth = 5f
        val arm = 48f
        // Top-left & bottom-left
        canvas.drawLine(36f, 134f, 36f + arm, 134f, strokePaint)
        canvas.drawLine(36f, 134f, 36f, 134f + arm, strokePaint)
        canvas.drawLine(36f, 940f, 36f + arm, 940f, strokePaint)
        canvas.drawLine(36f, 940f - arm, 36f, 940f, strokePaint)
        // Top-right & bottom-right
        canvas.drawLine(GameSpace.WIDTH - 36f - arm, 134f, GameSpace.WIDTH - 36f, 134f, strokePaint)
        canvas.drawLine(GameSpace.WIDTH - 36f, 134f, GameSpace.WIDTH - 36f, 134f + arm, strokePaint)
        canvas.drawLine(GameSpace.WIDTH - 36f - arm, 922f, GameSpace.WIDTH - 36f, 922f, strokePaint)
        canvas.drawLine(GameSpace.WIDTH - 36f, 922f - arm, GameSpace.WIDTH - 36f, 922f, strokePaint)

        // Brief warm camera shutter flash veil on snapshot
        if (logic.snapFlashMs > 0L) {
            val alpha = ((logic.snapFlashMs / 240f) * 85f).toInt().coerceIn(0, 85)
            paint.color = Color.argb(alpha, 254, 249, 195)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        }
    }

    private fun drawSafariTargetCard(canvas: Canvas) {
        val animal = logic.currentAnimal
        val left = 26f
        val top = 218f
        val right = 342f
        // The pose diagram stays; the words only coach the first few cards of each animal, then the card shrinks.
        val showCue = hints.show("safari-cue-${animal.name}", logic.cardNumber)
        val bot = if (showCue) 612f else 566f
        val cardCx = (left + right) * 0.5f

        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 28f, 0xDF0D1C14.toInt(), animal.color, 3.5f)

        // Soft aura behind 3D animal sprite
        paint.color = ColorUtils.setAlphaComponent(animal.color, 44)
        canvas.drawCircle(cardCx, top + 84f, 66f, paint)

        val bob = sin(playTimeMs * 0.006f) * 5f
        val sprite = assets.spriteFor(animal)
        if (sprite != null) {
            spriteRect.set(cardCx - 60f, top + 22f + bob, cardCx + 60f, top + 142f + bob)
            canvas.drawBitmap(sprite, null, spriteRect, bitmapPaint)
        } else {
            ArcadeArt.drawOutlinedText(canvas, animal.emoji, cardCx, top + 114f + bob, 78f, Color.WHITE, outlineWidth = 4f)
        }

        val animalTitle = if (AppLocale.isPersian) animal.title else animal.title.uppercase()
        drawDisplayText(canvas, animalTitle, cardCx, top + 174f, 24f, animal.color, outlineWidth = 4f)

        // Mini visual Stick-Figure Pose Demo diagram box
        rect.set(left + 22f, top + 188f, right - 22f, top + 314f)
        paint.color = 0xAA07110C.toInt()
        canvas.drawRoundRect(rect, 18f, 18f, paint)
        strokePaint.color = ColorUtils.setAlphaComponent(animal.color, 130)
        strokePaint.strokeWidth = 2.5f
        canvas.drawRoundRect(rect, 18f, 18f, strokePaint)
        if (animal.second == null) {
            drawPoseGuideDiagram(canvas, animal, cardCx, top + 252f, animal.color, animal.first)
        } else {
            val onlyPlayer = lastPoses.indices.singleOrNull { lastPoses[it] != null }
            val target = onlyPlayer?.let(logic::targetHands)
            val dim = ColorUtils.setAlphaComponent(animal.color, 135)
            drawPoseGuideDiagram(canvas, animal, cardCx - 62f, top + 252f, if (target == animal.second) dim else animal.color, animal.first)
            drawDisplayText(canvas, "→", cardCx, top + 261f, 28f, Color.WHITE)
            drawPoseGuideDiagram(canvas, animal, cardCx + 62f, top + 252f, if (target == animal.first) dim else animal.color, animal.second)
        }
        if (showCue) {
            val cueText = if (AppLocale.isPersian) animal.cue else animal.cue.uppercase()
            ArcadeArt.drawOutlinedText(canvas, cueText, cardCx, top + 350f, 19f, Color.WHITE, outlineWidth = 3f)
        }

        // Prompt timer progress track along bottom inner edge
        val trackL = left + 22f
        val trackR = right - 22f
        paint.color = 0x8807110C.toInt()
        rect.set(trackL, bot - 20f, trackR, bot - 12f)
        canvas.drawRoundRect(rect, 4f, 4f, paint)
        val remFrac = (1f - logic.promptProgress).coerceIn(0f, 1f)
        if (remFrac > 0.01f) {
            paint.color = animal.color
            rect.set(trackL, bot - 20f, trackL + (trackR - trackL) * remFrac, bot - 12f)
            canvas.drawRoundRect(rect, 4f, 4f, paint)
        }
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
            val done = slot in logic.completedSlots
            val prog = if (done) 1f else logic.holdProgress(slot)
            val holding = logic.isHolding(slot)

            // Live viewfinder reticle brackets locking around player torso while holding pose
            if (holding || done) {
                val tight = 1f - 0.16f * prog
                val bx = pose.shoulderCenter.x
                val by = pose.shoulderCenter.y + pose.torsoHeight * 0.25f
                val hw = 108f * tight
                val hh = 118f * tight
                strokePaint.color = if (done) 0xFF4ADE80.toInt() else 0xFFFACC15.toInt()
                strokePaint.strokeWidth = 5f
                val corner = 26f
                // Top-left, top-right, bottom-left, bottom-right brackets
                canvas.drawLine(bx - hw, by - hh, bx - hw + corner, by - hh, strokePaint)
                canvas.drawLine(bx - hw, by - hh, bx - hw, by - hh + corner, strokePaint)
                canvas.drawLine(bx + hw - corner, by - hh, bx + hw, by - hh, strokePaint)
                canvas.drawLine(bx + hw, by - hh, bx + hw, by - hh + corner, strokePaint)
                canvas.drawLine(bx - hw, by + hh, bx - hw + corner, by + hh, strokePaint)
                canvas.drawLine(bx - hw, by + hh - corner, bx - hw, by + hh, strokePaint)
                canvas.drawLine(bx + hw - corner, by + hh, bx + hw, by + hh, strokePaint)
                canvas.drawLine(bx + hw, by + hh - corner, bx + hw, by + hh, strokePaint)
            }

            // Sleek on-floor player Hold Arc Ring cleanly below their feet
            val px = pose.hipCenter.x.coerceIn(385f, GameSpace.WIDTH - 90f)
            val py = if (px >= 1365f) 888f else 964f
            ArcadeArt.drawArcRing(
                canvas,
                px,
                py,
                32f,
                8f,
                prog,
                0x55FFFFFF,
                if (done) 0xFF4ADE80.toInt() else pColor,
            )
            val badge = if (done) "✓" else AppLocale.playerTag(slot)
            drawDisplayText(
                canvas,
                badge,
                px,
                py + 9f,
                22f,
                if (done) 0xFF4ADE80.toInt() else Color.WHITE,
                outlineWidth = 3.5f,
            )
        }
    }

    private fun drawBottomSafariAlbum(canvas: Canvas) {
        val left = 1408f
        val top = 948f
        val right = 1894f
        val bot = 1052f
        ArcadeArt.drawGlassPill(canvas, left, top, right, bot, 26f, 0xE20B1710.toInt(), 0xFFFACC15.toInt(), 3f)

        val bob = sin(playTimeMs * 0.01f) * 3f
        val cam = assets.camera
        if (cam != null) {
            spriteRect.set(left + 14f, top + 16f + bob, left + 78f, top + 80f + bob)
            canvas.drawBitmap(cam, null, spriteRect, bitmapPaint)
        } else {
            paint.color = 0xFFFACC15.toInt()
            canvas.drawCircle(left + 46f, top + 48f + bob, 22f, paint)
        }

        drawDisplayText(
            canvas,
            tr("SAFARI ALBUM", "آلبوم سافاری"),
            left + 88f,
            top + 36f,
            22f,
            0xFFFACC15.toInt(),
            Paint.Align.LEFT,
            outlineWidth = 3.5f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "${logic.masteredAnimals.size}/${SafariAnimal.entries.size} STAMPS",
                "${AppLocale.num(logic.masteredAnimals.size)}/${AppLocale.num(SafariAnimal.entries.size)} مُهر",
            ),
            right - 18f,
            top + 36f,
            18f,
            0xFFBBF7D0.toInt(),
            Paint.Align.RIGHT,
            outlineWidth = 3f,
        )

        // 6 mini animal stamp slots inside the pill
        val animals = logic.stampPage
        val startX = left + 112f
        val slotGap = 62f
        val cy = top + 74f
        for ((idx, animal) in animals.withIndex()) {
            val cx = startX + idx * slotGap
            val unlocked = animal in logic.masteredAnimals
            val active = animal == logic.currentAnimal
            paint.color = if (unlocked) ColorUtils.setAlphaComponent(animal.color, 64) else 0x55000000
            canvas.drawCircle(cx, cy, 21f, paint)
            strokePaint.color = when {
                active -> Color.WHITE
                unlocked -> animal.color
                else -> 0x44FFFFFF
            }
            strokePaint.strokeWidth = if (active) 3.5f else 2f
            canvas.drawCircle(cx, cy, 21f, strokePaint)

            val sprite = assets.spriteFor(animal)
            if (sprite != null) {
                bitmapPaint.alpha = if (unlocked) 255 else if (active) 200 else 80
                spriteRect.set(cx - 17f, cy - 17f, cx + 17f, cy + 17f)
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
