package com.activekids.game

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withTranslation
import com.activekids.game.motion.TrailCharacter
import com.activekids.game.motion.TrailDashAssets

/** Shared by the phone preview and Android's external-display presentation. */
internal class GameMenuOverlay(private val context: Context? = null) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        strokeCap = Paint.Cap.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val descriptionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFDAE6F8.toInt()
        textSize = 36f
    }
    private val descriptions = mutableMapOf<GameKind, StaticLayout>()
    private val accent = 0xFFA9E5FF.toInt()
    private var lastSelected: GameKind? = null
    private var animStartMs = 0L
    private var animDir = 0

    private val portraits by lazy { TrailDashAssets.load(context) }
    private val portraitPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val portraitBounds = RectF()
    private val characterCard = RectF(390f, 210f, 1530f, 755f)

    fun draw(canvas: Canvas, engine: GameEngine) {
        when (engine.menuPage) {
            ArcadePage.MAIN -> {
                drawMainMenu(canvas, engine)
                return
            }
            ArcadePage.SETTINGS -> {
                drawSettingsNotice(canvas)
                return
            }
            ArcadePage.GAMES -> Unit
        }
        engine.trailCharacterSelection?.let {
            drawCharacterPicker(canvas, engine, it)
            return
        }
        val selected = engine.selectedGame
        val replay = engine.game?.roundFinished == true
        val retryZone = engine.retryTrailZone
        val prevKind = selected.previous
        val nextKind = selected.next
        val gestures = engine.menuGestures

        val nowMs = SystemClock.uptimeMillis()
        val prevSelected = lastSelected
        if (prevSelected == null) {
            lastSelected = selected
        } else if (prevSelected != selected) {
            animDir = when {
                prevSelected.next == selected -> 1
                prevSelected.previous == selected -> -1
                else -> 0
            }
            animStartMs = nowMs
            lastSelected = selected
        }
        val animT = if (animDir == 0 || animStartMs == 0L) {
            1f
        } else {
            ((nowMs - animStartMs).toFloat() / ANIM_DURATION_MS).coerceIn(0f, 1f)
        }
        val ease = 1f - (1f - animT).let { it * it * it }
        val slideOffsetX = if (animDir == 0 || animT >= 1f) 0f else animDir * (1f - ease) * 340f
        if (animT >= 1f) animDir = 0

        if (!replay) {
            drawHubHeaderAndBackdrop(canvas, engine, selected)
            canvas.withTranslation(slideOffsetX, 0f) {
                drawHubShowcaseCard(this, engine, selected)
            }
            ArcadeArt.drawOutlinedText(canvas, "${selected.ordinal + 1} / ${GameKind.entries.size}",
                960f, 782f, 27f, accent, outlineWidth = 3f)
        }
        navButton(canvas, MENU_BACK_CTRL, "‹ Main menu")

        val slot = gestures.playerSlot
        val instruction = when {
            slot == null -> "Stand in the center to use gestures"
            !gestures.armed -> "Lower your hands before choosing"
            engine.settings.exitGestureEnabled -> "Cross your arms to return to the main menu"
            else -> "Reach left or right to browse"
        }
        ArcadeArt.drawOutlinedText(canvas, instruction, 960f, 828f, 34f, slot?.let(Palette::player) ?: Color.WHITE, outlineWidth = 4f)
        val startLabel = when {
            retryZone != null -> "Retry zone ${retryZone.ordinal + 1}"
            replay -> "Play again"
            else -> "Start"
        }
        if (retryZone != null) {
            navButton(canvas, RESTART_CTRL, "Restart run")
        }
        controls(canvas, startLabel, prevKind, nextKind, gestures, engine.menuSuspended)
    }

    private fun drawMainMenu(canvas: Canvas, engine: GameEngine) {
        ArcadeArt.drawGradientBackdrop(canvas, 0xA60B1830.toInt(), 0xB2193A58.toInt())
        ArcadeArt.drawOutlinedText(canvas, "Active Kids", 960f, 228f, 112f, Color.WHITE, outlineWidth = 8f)
        val choices = listOf(
            Triple(MainMenuOption.PLAY, MAIN_PLAY_CTRL, "Play games"),
            Triple(MainMenuOption.SETTINGS, MAIN_SETTINGS_CTRL, "Settings"),
        )
        val gestures = engine.menuGestures
        for ((option, bounds, title) in choices) {
            val selected = engine.mainMenuOption == option
            ArcadeArt.drawGlassPill(canvas, bounds.left, bounds.top, bounds.right, bounds.bottom,
                36f, if (selected) 0xD4234665.toInt() else 0xBE142740.toInt(),
                if (selected) accent else 0xFF4A6786.toInt(), if (selected) 6f else 2f)
            ArcadeArt.drawOutlinedText(canvas, title, bounds.centerX(), 537f, 66f, Color.WHITE, outlineWidth = 5f)
            label(canvas, if (option == MainMenuOption.PLAY) "${GameKind.entries.size} games" else "Adjust on the phone",
                bounds.centerX(), 610f, 34f, accent)
            val showProgress = gestures.progress > 0f && (
                (selected && gestures.active == MenuGesture.CONFIRM) ||
                    (option == MainMenuOption.PLAY && gestures.active == MenuGesture.PREVIOUS) ||
                    (option == MainMenuOption.SETTINGS && gestures.active == MenuGesture.NEXT)
                )
            if (showProgress) {
                rect(canvas, accent, bounds.left + 40f, bounds.bottom - 26f,
                    bounds.left + 40f + (bounds.width() - 80f) * gestures.progress, bounds.bottom - 16f, 5f)
            }
        }
        val centerRadius = GameSpace.WIDTH * engine.settings.menuCenterWidthPercent / 200f
        val leftX = (960f - centerRadius).coerceIn(48f, 920f)
        val rightX = (960f + centerRadius).coerceIn(1000f, GameSpace.WIDTH - 48f)
        tickPaint.color = ColorUtils.setAlphaComponent(accent, 95)
        canvas.drawLine(leftX, 758f, leftX, 784f, tickPaint)
        canvas.drawLine(leftX, 784f, leftX + 18f, 784f, tickPaint)
        canvas.drawLine(rightX, 758f, rightX, 784f, tickPaint)
        canvas.drawLine(rightX - 18f, 784f, rightX, 784f, tickPaint)

        val cue = mainMenuStatusCue(engine.players.size, gestures.playerSlot, gestures.armed)
        text.textSize = 31f
        val textW = text.measureText(cue.text)
        val halfW = (textW / 2f + 56f).coerceIn(340f, 860f)
        ArcadeArt.drawGlassPill(
            canvas,
            960f - halfW,
            814f,
            960f + halfW,
            886f,
            26f,
            bgColor = 0xCC0D182A.toInt(),
            borderColor = ColorUtils.setAlphaComponent(cue.dotColor, 175),
            borderWidth = 2.5f,
        )
        val textX = 960f + 18f
        val dotX = textX - textW / 2f - 26f
        paint.color = ColorUtils.setAlphaComponent(cue.dotColor, 72)
        canvas.drawCircle(dotX, 850f, 16f, paint)
        paint.color = cue.dotColor
        canvas.drawCircle(dotX, 850f, 10f, paint)
        ArcadeArt.drawOutlinedText(canvas, cue.text, textX, 861f, 31f, cue.textColor, outlineWidth = 3.5f)
    }

    internal fun drawSettingsNotice(canvas: Canvas, calibration: Boolean = false) {
        if (!calibration) ArcadeArt.drawGradientBackdrop(canvas, 0xB40B1830.toInt(), 0xC0193A58.toInt())
        val y = if (calibration) 100f else 520f
        ArcadeArt.drawGlassPill(canvas, 600f, y - 65f, 1320f, y + 22f, 24f, 0xFF142740.toInt(), accent, 3f)
        ArcadeArt.drawOutlinedText(canvas, "Settings are open on the phone", 960f, y - 8f, 37f, Color.WHITE, outlineWidth = 3f)
    }

    private fun navButton(canvas: Canvas, bounds: RectF, title: String) {
        ArcadeArt.drawGlassPill(canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, 16f, 0xFF15243D.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(canvas, title, bounds.centerX(), bounds.centerY() + 12f, 32f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawCharacterPicker(canvas: Canvas, engine: GameEngine, selected: TrailCharacter) {
        val previous = selected.offset(-1)
        val next = selected.offset(1)
        val gestures = engine.menuGestures
        val suspended = engine.menuSuspended
        paint.color = 0xB40A1427.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        ArcadeArt.drawOutlinedText(canvas, "Choose your Trail Dash runner", 960f, 153f, 72f, Color.WHITE, outlineWidth = 5f)
        ArcadeArt.drawGlassPill(canvas, BACK_CTRL.left, BACK_CTRL.top, BACK_CTRL.right, BACK_CTRL.bottom,
            16f, 0xFF15243D.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(canvas, "‹ Back", 132f, 105f, 34f, Color.WHITE, outlineWidth = 3f)

        characterCard(canvas, previous, PREV_CARD, false)
        characterCard(canvas, selected, characterCard, true)
        characterCard(canvas, next, NEXT_CARD, false)
        val instruction = when {
            suspended -> "Settings are open on the phone"
            gestures.playerSlot == null -> "Stand in the center to use gestures, or tap to choose"
            !gestures.armed -> "Lower your hands before choosing"
            else -> "Reach left or right to browse • Raise one hand to race"
        }
        ArcadeArt.drawOutlinedText(canvas, instruction, 960f, 824f, 36f, Color.WHITE, outlineWidth = 4f)
        control(canvas, 60f, "‹  ${previous.title}", "Reach left", MenuGesture.PREVIOUS, gestures, suspended)
        control(canvas, 678f, "Race as ${selected.title}", "Raise one hand", MenuGesture.CONFIRM, gestures, suspended)
        control(canvas, 1296f, "${next.title}  ›", "Reach right", MenuGesture.NEXT, gestures, suspended)
    }

    private fun characterCard(canvas: Canvas, character: TrailCharacter, card: RectF, selected: Boolean) {
        val color = character.accent.toInt()
        ArcadeArt.drawGlassPill(canvas, card.left, card.top, card.right, card.bottom, 32f,
            0xFF182740.toInt(), color, if (selected) 6f else 3f)
        val bottom = card.bottom - 96f
        val image = portraits.portrait(character)
        if (image != null) {
            val scale = minOf((card.width() - 48f) / image.width, (card.height() - 140f) / image.height)
            val halfWidth = image.width * scale / 2f
            portraitBounds.set(card.centerX() - halfWidth, bottom - image.height * scale, card.centerX() + halfWidth, bottom)
            canvas.drawBitmap(image, null, portraitBounds, portraitPaint)
        }
        ArcadeArt.drawOutlinedText(canvas, character.title, card.centerX(), card.bottom - 39f,
            if (selected) 58f else 42f, color, outlineWidth = 4f)
    }

    private fun drawHubHeaderAndBackdrop(canvas: Canvas, engine: GameEngine, selected: GameKind) {
        paint.color = 0xB8091224.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)

        ArcadeArt.drawOutlinedText(canvas, "Games", 960f, 105f, 67f, Color.WHITE, outlineWidth = 6f)

        val totalStars = engine.progress.totalStars()
        val maxStars = engine.progress.maxTotalStars()
        ArcadeArt.drawGlassPill(canvas, 1520f, 38f, 1872f, 108f, 28f, 0xE01B2D4B.toInt(), 0xFFFFD166.toInt(), 3f)
        ArcadeArt.drawStar(canvas, 1572f, 73f, 21f, 9f, 0xFFFFD166.toInt(), Color.WHITE, 2f)
        ArcadeArt.drawOutlinedText(canvas, "$totalStars / $maxStars STARS", 1720f, 86f, 32f, 0xFFFFE58F.toInt(), outlineWidth = 4f)

        // Subtle highlight pill behind active index near header
        paint.color = ColorUtils.setAlphaComponent(selected.accentColor, 28)
        canvas.drawCircle(960f, 455f, 340f, paint)
    }

    private fun drawHubShowcaseCard(canvas: Canvas, engine: GameEngine, selected: GameKind) {
        // Center Showcase Card
        val l = 368f
        val t = 152f
        val r = 1552f
        val b = 746f
        ArcadeArt.drawGlassPill(canvas, l, t, r, b, 44f, 0xF0152540.toInt(), selected.accentColor, 5f)

        // Left Emblem Stage inside Center Card
        ArcadeArt.drawGlassPill(canvas, l + 36f, t + 40f, l + 436f, b - 40f, 34f, 0xEE0D182C.toInt(), ColorUtils.setAlphaComponent(selected.accentColor, 140), 2.5f)
        GameMenuArt.drawEmblem(canvas, selected, l + 236f, (t + b) / 2f, 152f, context)

        // Right Info Column inside Center Card
        val infoX = l + 478f
        ArcadeArt.drawGlassPill(canvas, infoX, t + 46f, infoX + 195f, t + 98f, 20f, 0xFF1F3558.toInt(), selected.secondaryColor, 2f)
        ArcadeArt.drawOutlinedText(canvas, selected.category, infoX + 97.5f, t + 82f, 21f, selected.secondaryColor, outlineWidth = 3f)

        ArcadeArt.drawGlassPill(canvas, infoX + 207f, t + 46f, infoX + 382f, t + 98f, 20f, 0xFF1F3558.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(canvas, selected.playersLabel, infoX + 294.5f, t + 82f, 21f, accent, outlineWidth = 3f)

        val diff = engine.settings.difficultyFor(selected)
        ArcadeArt.drawGlassPill(canvas, infoX + 394f, t + 46f, infoX + 548f, t + 98f, 20f, 0xFF162742.toInt(), diff.accentColor, 2.5f)
        ArcadeArt.drawOutlinedText(canvas, diff.shortLabel.uppercase(), infoX + 471f, t + 82f, 21f, diff.accentColor, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(canvas, selected.title, infoX, t + 194f, 76f, Color.WHITE, Paint.Align.LEFT, outlineWidth = 6f)

        val description = descriptions.getOrPut(selected) {
            StaticLayout.Builder.obtain(selected.description, 0, selected.description.length, descriptionPaint, 635)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
        }
        canvas.withTranslation(infoX, t + 230f) { description.draw(this) }

        // Earned Stars, Limb Mode Pill & Best Score Row
        val stats = engine.progress.statsFor(selected)
        val statsY = b - 118f
        ArcadeArt.drawGlassPill(canvas, infoX, statsY, r - 40f, b - 40f, 24f, 0xCC0D182C.toInt(), 0x557AA2D4.toInt(), 2f)
        for (i in 0 until 3) {
            val sx = infoX + 46f + i * 52f
            val sy = statsY + 39f
            val lit = i < stats.bestStars
            ArcadeArt.drawStar(
                canvas, sx, sy, 20f, 9f,
                fillColor = if (lit) 0xFFFFD166.toInt() else 0x44364B6B,
                strokeColor = if (lit) 0xFFFFF5D0.toInt() else 0x77627E9F.toInt(),
                strokeWidth = 2.5f,
            )
        }
        val limbMode = engine.settings.limbInputMode
        if (selected.supportsLimbMode &&
            limbMode != com.activekids.settings.LimbInputMode.HANDS_FEET_BUTT &&
            limbMode != com.activekids.settings.LimbInputMode.HANDS_AND_FEET
        ) {
            val (pillColor, pillLabel) = when (limbMode) {
                com.activekids.settings.LimbInputMode.BUTT_ONLY -> 0xFFF472B6.toInt() to "BUTT ONLY!"
                com.activekids.settings.LimbInputMode.FEET_ONLY -> 0xFFFACC15.toInt() to "FEET ONLY"
                else -> 0xFF38BDF8.toInt() to "HANDS ONLY"
            }
            ArcadeArt.drawGlassPill(canvas, infoX + 215f, statsY + 14f, infoX + 405f, b - 54f, 16f, 0xFF14243D.toInt(), pillColor, 2f)
            ArcadeArt.drawOutlinedText(canvas, pillLabel, infoX + 310f, statsY + 47f, 20f, pillColor, outlineWidth = 3f)
        }
        val bestText = if (stats.bestScore > 0) "BEST: ${stats.bestScore}" else "READY TO PLAY!"
        ArcadeArt.drawOutlinedText(canvas, bestText, r - 66f, statsY + 51f, 30f, if (stats.bestScore > 0) 0xFF7BF1A8.toInt() else accent, Paint.Align.RIGHT, outlineWidth = 4f)
    }

    private fun controls(
        canvas: Canvas,
        startLabel: String,
        prevKind: GameKind,
        nextKind: GameKind,
        gestures: MenuGestures,
        suspended: Boolean,
    ) {
        control(canvas, 60f, "‹  ${prevKind.title}", "Previous  •  Left arm out", MenuGesture.PREVIOUS, gestures, suspended)
        control(canvas, 678f, startLabel, "Raise one hand", MenuGesture.CONFIRM, gestures, suspended)
        control(canvas, 1296f, "${nextKind.title}  ›", "Next  •  Right arm out", MenuGesture.NEXT, gestures, suspended)
    }

    private fun control(
        canvas: Canvas, x: Float, action: String, instruction: String, command: MenuGesture,
        gestures: MenuGestures, suspended: Boolean,
    ) {
        val active = !suspended && gestures.active == command
        val center = x + 282f
        val highlight = if (active) accent else 0xFF6787AC.toInt()
        ArcadeArt.drawGlassPill(canvas, x, 855f, x + 564f, 1002f, 26f, 0xEB15243D.toInt(), highlight, if (active) 5f else 3f)
        label(canvas, action, center, 914f, 42f)
        label(canvas, instruction, center, 958f, 29f, accent)
        if (active && gestures.progress > 0f) {
            val width = 508f * gestures.progress
            rect(canvas, accent, x + 28f, 982f, x + 28f + width, 991f, 4.5f)
        }
    }

    private fun rect(canvas: Canvas, color: Int, left: Float, top: Float, right: Float, bottom: Float, corner: Float) {
        paint.color = color
        canvas.drawRoundRect(left, top, right, bottom, corner, corner, paint)
    }

    private fun label(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE) {
        text.color = color
        text.textSize = size
        canvas.drawText(value, x, y, text)
    }

    companion object {
        const val ANIM_DURATION_MS = 260L
        val PREV_CARD = RectF(38f, 210f, 330f, 675f)
        val NEXT_CARD = RectF(1590f, 210f, 1882f, 675f)
        val PREV_CTRL = RectF(60f, 855f, 624f, 1002f)
        val BACK_CTRL = RectF(48f, 48f, 216f, 126f)
        val MENU_BACK_CTRL = RectF(48f, 48f, 320f, 126f)
        val RESTART_CTRL = RectF(1588f, 48f, 1872f, 126f)
        val MAIN_PLAY_CTRL = RectF(315f, 360f, 925f, 730f)
        val MAIN_SETTINGS_CTRL = RectF(995f, 360f, 1605f, 730f)
        val GAME_CARD = RectF(368f, 152f, 1552f, 746f)
        val START_CTRL = RectF(678f, 855f, 1242f, 1002f)
        val NEXT_CTRL = RectF(1296f, 855f, 1860f, 1002f)
    }
}

internal data class MainMenuCue(
    val text: String,
    val textColor: Int,
    val dotColor: Int,
)

internal fun mainMenuStatusCue(
    playersDetected: Int,
    controllerSlot: Int?,
    armed: Boolean,
): MainMenuCue = when {
    playersDetected <= 0 -> MainMenuCue(
        text = "No body detected — step in front of the camera",
        textColor = 0xFFFDE68A.toInt(),
        dotColor = 0xFFFBBF24.toInt(),
    )
    controllerSlot == null -> MainMenuCue(
        text = "Body detected — step into the center to use gestures",
        textColor = 0xFFA9E5FF.toInt(),
        dotColor = 0xFF38BDF8.toInt(),
    )
    !armed -> {
        val playerColor = Palette.player(controllerSlot)
        MainMenuCue(
            text = "Lower your hands before choosing",
            textColor = playerColor,
            dotColor = playerColor,
        )
    }
    else -> MainMenuCue(
        text = "Body detected · Reach left or right to choose · Raise one hand to open",
        textColor = Color.WHITE,
        dotColor = 0xFF4ADE80.toInt(),
    )
}
