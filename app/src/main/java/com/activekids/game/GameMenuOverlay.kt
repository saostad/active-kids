package com.activekids.game

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Camera
import android.graphics.Canvas
import kotlin.math.roundToInt
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.activekids.game.motion.isKombat
import android.os.SystemClock
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import androidx.core.graphics.withTranslation
import com.activekids.app
import com.activekids.game.motion.GenesisRomInfo
import com.activekids.game.motion.MagicPianoLibrary
import com.activekids.game.motion.Point
import com.activekids.game.motion.SegaCoverArt
import com.activekids.game.motion.TrailCharacter
import com.activekids.game.motion.TrailDashAssets
import com.activekids.game.motion.TrailStage
import com.activekids.game.motion.TrailZone
import com.activekids.game.motion.trailStartLabel
import com.activekids.i18n.AppLanguage
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack
import com.activekids.settings.YouTubeImportState
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.sin

/** Shared by the phone preview and Android's external-display presentation. */
internal class GameMenuOverlay(private val context: Context? = null) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val descriptionPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        color = 0xFFDAE6F8.toInt()
        textSize = 34f
    }
    private val descriptions = mutableMapOf<GameKind, StaticLayout>()
    private var cachedDescriptionLanguage: AppLanguage? = null
    private val accent = 0xFFA9E5FF.toInt()
    private var lastSelected: GameKind? = null
    private var animStartMs = 0L
    private var animDir = 0

    private val portraits by lazy { TrailDashAssets.load(context) }
    private val portraitPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val portraitBounds = RectF()
    private var lastGridPage: MenuGrid.Page? = null

    private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val camera = Camera()
    private val projection = Matrix()
    private val figureBounds = RectF()
    private val spotlights = mutableMapOf<GameKind, Paint>()
    private val previews = context?.app?.menuPreviews
    private val imageSrc = Rect()
    private val imageDst = RectF()
    private val card = RectF()
    private val clip = Path()
    private val ring = Path()
    private val ringMeasure = PathMeasure()
    private val ringSegment = Path()
    private val chevron = Path()
    private val gridBackdrop = Paint().apply {
        shader = LinearGradient(0f, 0f, 0f, GameSpace.HEIGHT, 0xE6081226.toInt(), 0xEE0D1A33.toInt(), Shader.TileMode.CLAMP)
    }
    /** Where the grid is drawn, in columns; it eases toward the engine's column so a swipe slides the cards across. */
    private var gridScroll = Float.NaN
    private var gridAnimMs = 0L

    fun draw(canvas: Canvas, engine: GameEngine) {
        if (engine.menuSuspended) {
            drawSettingsNotice(canvas)
            return
        }
        if (engine.gridActive) {
            drawGrid(canvas, engine)
            return
        }
        gridScroll = Float.NaN
        engine.difficultySelection?.let {
            drawDifficultyPicker(canvas, engine, engine.selectedGame, it)
            return
        }
        engine.pianoTrackSelection?.let {
            if (engine.pianoPickerStep == PianoPickerStep.SPEED) {
                drawPianoSpeedPicker(canvas, engine, it, engine.pianoSpeedSelection)
            } else {
                drawPianoPicker(canvas, engine, it, engine.pianoSpeedSelection)
            }
            return
        }
        if (engine.segaRomPickerOpen) {
            drawSegaRomPicker(canvas, engine)
            return
        }
        val selected = engine.selectedGame
        val replay = engine.game?.roundFinished == true
        val nextTrail = engine.nextTrailStart
        val gestures = engine.menuGestures

        val slideOffsetX = detailSlide(selected)
        if (!replay) {
            drawDetailBackdrop(canvas, engine)
            canvas.withTranslation(slideOffsetX, 0f) { drawGameDetail(this, engine, selected) }
        }
        val controller = engine.players.firstOrNull { it.trackId == gestures.playerSlot }?.slot
        val cue = mainMenuStatusCue(engine.players.size, controller, gestures.armed)
        ArcadeArt.drawOutlinedText(canvas, cue.text, 960f, 828f, 32f, cue.textColor, outlineWidth = 4f)
        val startLabel = when {
            nextTrail != null -> trailStartLabel(nextTrail)
            engine.retryLevel != null -> tr("Retry level ${engine.retryLevel}", "تکرار مرحلهٔ ${AppLocale.num(checkNotNull(engine.retryLevel))}")
            replay && selected == GameKind.TRAIL_DASH -> tr("Choose world", "انتخاب دنیا")
            replay -> tr("Play again", "بازی مجدد")
            selected == GameKind.MAGIC_PIANO -> tr("Pick Song ›", "انتخاب آهنگ ›")
            selected == GameKind.TRAIL_DASH -> tr("Choose world ›", "انتخاب دنیا ›")
            selected == GameKind.RETRO_SONIC -> tr("Pick Sega Game ›", "انتخاب بازی سگا ›")
            else -> tr("Pick Difficulty ›", "انتخاب سختی ›")
        }
        if (nextTrail?.checkpoint == true) {
            navButton(canvas, RESTART_CTRL, tr("Restart stage", "شروع از ابتدا"))
        }
        if (nextTrail != null) {
            control(canvas, PREV_CTRL, tr("‹ All games", "‹ همه بازی‌ها"), tr("Left arm out", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, engine.menuSuspended)
            control(canvas, START_CTRL, startLabel, tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, engine.menuSuspended)
            control(canvas, NEXT_CTRL, tr("Choose world ›", "انتخاب دنیا ›"), tr("Right arm out", "دست راست به کنار"), MenuGesture.NEXT, gestures, engine.menuSuspended)
            return
        }
        control(canvas, DETAIL_BACK_CTRL, tr("‹  All games", "‹  همه بازی‌ها"), tr("Left arm out", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, engine.menuSuspended)
        control(canvas, DETAIL_START_CTRL, startLabel, tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, engine.menuSuspended)
    }

    /** Slides the game page in from the side when the phone flips to the previous or next game. */
    private fun detailSlide(selected: GameKind): Float {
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
        val offset = if (animDir == 0 || animT >= 1f) 0f else animDir * (1f - ease) * 340f
        if (animT >= 1f) animDir = 0
        return offset
    }

    private fun drawSegaRomPicker(canvas: Canvas, engine: GameEngine) {
        val gestures = engine.menuGestures
        val roms = engine.allSegaRoms()
        val selected = engine.segaRomSelection ?: roms.firstOrNull()
        val selectedIdx = selected?.let { s -> roms.indexOfFirst { it.id == s.id } }?.takeIf { it >= 0 } ?: 0

        paint.color = 0xAA071124.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)

        ArcadeArt.drawOutlinedText(canvas, tr("SEGA GENESIS", "سگا جنسیس"), 960f, 94f, 56f, 0xFF60A5FA.toInt(), outlineWidth = 6f)
        if (roms.size > 1) {
            val subtitle = tr("Game ${selectedIdx + 1} of ${roms.size}",
                "بازی ${AppLocale.num(selectedIdx + 1)} از ${AppLocale.num(roms.size)}")
            ArcadeArt.drawOutlinedText(canvas, subtitle, 960f, 139f, 27f, 0xFFE2E8F0.toInt(), outlineWidth = 3.5f)
        }

        if (selected == null) {
            ArcadeArt.drawGlassPill(canvas, GAME_CARD.left, GAME_CARD.top, GAME_CARD.right, GAME_CARD.bottom, 36f, 0xE60B1733.toInt(), 0xFF3B82F6.toInt(), 5f)
            ArcadeArt.drawOutlinedText(canvas, tr("NO SEGA GAMES YET", "هنوز بازی سگایی اضافه نشده"), 960f, 430f, 46f, Color.WHITE, outlineWidth = 5f)
            ArcadeArt.drawOutlinedText(canvas, tr("Share a .md / .bin / .zip ROM file", "یک فایل رام .md / .bin / .zip"), 960f, 515f, 32f, 0xFFFACC15.toInt(), outlineWidth = 3.5f)
            ArcadeArt.drawOutlinedText(canvas, tr("with Active Kids to add it automatically!", "با اکتیو کیدز به اشتراک بگذارید تا خودکار اضافه شود!"), 960f, 565f, 32f, 0xFFCBD5E1.toInt(), outlineWidth = 3.5f)
            ArcadeArt.drawOutlinedText(canvas, tr("Or open Phone Controls -> Import Sega ROM", "یا از کنترل گوشی گزینه وارد کردن رام سگا را بزنید"), 960f, 645f, 26f, 0xFF94A3B8.toInt(), outlineWidth = 3f)
        } else {
            if (roms.size > 1) {
                val prevRom = roms[(selectedIdx - 1).mod(roms.size)]
                val nextRom = roms[(selectedIdx + 1).mod(roms.size)]
                drawSegaSideCard(canvas, prevRom, PREV_CARD, tr("‹ PREVIOUS", "‹ قبلی"))
                drawSegaSideCard(canvas, nextRom, NEXT_CARD, tr("NEXT ›", "بعدی ›"))
            }

            ArcadeArt.drawGlassPill(canvas, GAME_CARD.left, GAME_CARD.top, GAME_CARD.right, GAME_CARD.bottom, 36f, 0xEA0C1B3D.toInt(), 0xFFFACC15.toInt(), 5f)
            val coverBmp = context?.let { SegaCoverArt.getOrLoad(it, selected) }
            // The selected cover, title and motion controls share a single card.
            imageDst.set(
                GAME_CARD.left + 44f,
                GAME_CARD.top + 84f,
                GAME_CARD.left + 408f,
                GAME_CARD.bottom - 40f,
            )
            drawSegaCoverArt(canvas, coverBmp, imageDst, corner = 22f, borderColor = 0xFFFACC15.toInt(), borderWidth = 4f)

            val infoCenterX = if (selected.isPractice) 1260f else (imageDst.right + GAME_CARD.right) * 0.5f
            ArcadeArt.drawOutlinedText(
                canvas,
                SegaCoverArt.consoleLabel(selected),
                infoCenterX,
                GAME_CARD.top + 128f,
                26f,
                0xFF60A5FA.toInt(),
                outlineWidth = 3f,
            )
            val titleLines = wrapTitle(selected.title, 17)
            var ty = GAME_CARD.centerY() - 22f - (titleLines.size - 1) * 28f
            for (line in titleLines) {
                ArcadeArt.drawOutlinedText(canvas, line, infoCenterX, ty, 46f, Color.WHITE, outlineWidth = 5f)
                ty += 58f
            }
            val sizeKb = (selected.sizeBytes / 1024L).coerceAtLeast(1L)
            val sizeText = if (sizeKb >= 1024L) {
                "${AppLocale.decimal(selected.sizeBytes / (1024f * 1024f), 1)} ${tr("MB", "مگابایت")}"
            } else {
                "${AppLocale.num(sizeKb)} ${tr("KB", "کیلوبایت")}"
            }
            val meta = when {
                selected.isPractice -> tr("Collect five crystals", "پنج بلور جمع کن")
                selected.hasSaveState -> tr("$sizeText  ·  ★ Saved State Ready", "$sizeText  ·  ★ ذخیره آماده است")
                else -> sizeText
            }
            ArcadeArt.drawOutlinedText(canvas, meta, infoCenterX, GAME_CARD.bottom - 118f, 28f, 0xFFFACC15.toInt(), outlineWidth = 3.5f)
            val jump = when {
                selected.isKombat -> tr("Punch or kick to strike", "برای ضربه، مشت یا لگد بزن")
                selected.isPractice -> tr("Jump onto the islands", "روی جزیره‌ها بپر")
                else -> tr("Step to run  ·  Lean in the air to aim", "برای دویدن گام بردار  ·  در هوا خم شو تا جهت بگیری")
            }
            ArcadeArt.drawOutlinedText(canvas, jump, infoCenterX, GAME_CARD.bottom - 72f, 24f, 0xFFCBD5E1.toInt(), outlineWidth = 3f)
            val controls = if (selected.isPractice) tr("Duck under the drone", "زیر پهپاد خم شو")
            else tr("Sit for Down  ·  Hold hand up to start", "برای پایین بنشین  ·  دست بالا برای شروع")
            ArcadeArt.drawOutlinedText(canvas, controls, infoCenterX, GAME_CARD.bottom - 38f, 22f, 0xFF94A3B8.toInt(), outlineWidth = 3f)
        }

        val controller = engine.players.firstOrNull { it.trackId == gestures.playerSlot }?.slot
        val cue = mainMenuStatusCue(engine.players.size, controller, gestures.armed)
        ArcadeArt.drawOutlinedText(canvas, cue.text, 960f, 828f, 32f, cue.textColor, outlineWidth = 4f)

        navButton(canvas, BACK_CTRL, tr("‹ Back", "‹ بازگشت"))
        if (roms.size > 1) {
            control(canvas, PREV_CTRL, tr("‹ Prev Game", "‹ بازی قبلی"), tr("Left arm out", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, engine.menuSuspended)
            control(canvas, NEXT_CTRL, tr("Next Game ›", "بازی بعدی ›"), tr("Right arm out", "دست راست به کنار"), MenuGesture.NEXT, gestures, engine.menuSuspended)
        }
        val playLabel = if (selected != null) tr("Play Game ▶", "شروع بازی ▶") else tr("Open Console", "باز کردن کنسول")
        control(canvas, START_CTRL, playLabel, tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, engine.menuSuspended)
    }

    private fun drawSegaSideCard(canvas: Canvas, rom: GenesisRomInfo, cardBounds: RectF, header: String) {
        ArcadeArt.drawGlassPill(canvas, cardBounds.left, cardBounds.top, cardBounds.right, cardBounds.bottom, 28f, 0xB80B1733.toInt(), 0x7760A5FA, 3f)
        ArcadeArt.drawOutlinedText(canvas, header, cardBounds.centerX(), cardBounds.top + 42f, 22f, 0xFF94A3B8.toInt(), outlineWidth = 3f)
        val thumb = context?.let { SegaCoverArt.getOrLoad(it, rom) }
        val thumbW = 206f
        val thumbH = 290f
        imageDst.set(
            cardBounds.centerX() - thumbW * 0.5f,
            cardBounds.top + 62f,
            cardBounds.centerX() + thumbW * 0.5f,
            cardBounds.top + 62f + thumbH,
        )
        drawSegaCoverArt(canvas, thumb, imageDst, corner = 16f, borderColor = 0x8860A5FA.toInt(), borderWidth = 2.5f)
        val label = rom.title.let { if (it.length > 17) it.take(16) + "…" else it }
        ArcadeArt.drawOutlinedText(canvas, label, cardBounds.centerX(), cardBounds.bottom - 42f, 24f, 0xFFE2E8F0.toInt(), outlineWidth = 3f)
    }

    private fun drawSegaCoverArt(
        canvas: Canvas,
        image: Bitmap?,
        dst: RectF,
        corner: Float,
        borderColor: Int,
        borderWidth: Float,
    ) {
        canvas.withSave {
            clip.rewind()
            clip.addRoundRect(dst, corner, corner, Path.Direction.CW)
            clipPath(clip)
            if (image == null) {
                paint.color = 0xFF13254A.toInt()
                drawRect(dst, paint)
                GameMenuArt.drawEmblem(this, GameKind.RETRO_SONIC, dst.centerX(), dst.centerY(), dst.width() * 0.42f, context)
            } else {
                val dstAspect = dst.width() / dst.height()
                val srcAspect = image.width.toFloat() / image.height
                if (srcAspect > dstAspect) {
                    val w = (image.height * dstAspect).toInt()
                    val x = (image.width - w) / 2
                    imageSrc.set(x, 0, x + w, image.height)
                } else {
                    val h = (image.width / dstAspect).toInt()
                    val y = (image.height - h) / 2
                    imageSrc.set(0, y, image.width, y + h)
                }
                drawBitmap(image, imageSrc, dst, imagePaint)
            }
        }
        stroke.color = borderColor
        stroke.strokeWidth = borderWidth
        canvas.drawRoundRect(dst, corner, corner, stroke)
    }

    private fun wrapTitle(title: String, maxChars: Int): List<String> {
        val words = title.split(" ").filter { it.isNotBlank() }
        if (words.isEmpty()) return listOf(title)
        val lines = mutableListOf<String>()
        var current = StringBuilder()
        for (w in words) {
            if (current.isNotEmpty() && current.length + 1 + w.length > maxChars) {
                lines += current.toString()
                current = StringBuilder(w)
                if (lines.size >= 2) break
            } else {
                if (current.isNotEmpty()) current.append(' ')
                current.append(w)
            }
        }
        if (current.isNotEmpty() && lines.size < 3) lines += current.toString()
        return lines
    }

    internal fun drawSettingsNotice(canvas: Canvas, calibration: Boolean = false) {
        if (!calibration) ArcadeArt.drawGradientBackdrop(canvas, 0xB40B1830.toInt(), 0xC0193A58.toInt())
        val y = if (calibration) 100f else 520f
        ArcadeArt.drawGlassPill(canvas, 600f, y - 65f, 1320f, y + 22f, 24f, 0xFF142740.toInt(), accent, 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("Settings are open on the phone", "تنظیمات روی گوشی باز است"), 960f, y - 8f, 37f, Color.WHITE, outlineWidth = 3f)
    }

    private fun navButton(canvas: Canvas, bounds: RectF, title: String) {
        ArcadeArt.drawGlassPill(canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, 16f, 0xFF15243D.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(canvas, title, bounds.centerX(), bounds.centerY() + 12f, 32f, Color.WHITE, outlineWidth = 3f)
    }

    // ---- Grid of all games ---------------------------------------------------------------------------------------

    fun indexAtPoint(x: Float, y: Float, engine: GameEngine) =
        MenuGrid.indexAtPoint(if (gridScroll.isNaN() || lastGridPage != engine.gridPage) engine.visibleColumn.toFloat()
            else gridScroll, x, y, engine.gridItems)

    private fun drawGrid(canvas: Canvas, engine: GameEngine) {
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, gridBackdrop)
        val page = engine.gridPage
        val worlds = page == MenuGrid.Page.WORLDS
        val runners = page == MenuGrid.Page.RUNNERS
        if (page != lastGridPage) {
            gridScroll = Float.NaN
            lastGridPage = page
        }
        val title = when (page) {
            MenuGrid.Page.GAMES -> tr("PICK A GAME!", "یک بازی انتخاب کن!")
            MenuGrid.Page.WORLDS -> tr("CHOOSE A WORLD", "یک دنیا انتخاب کن")
            MenuGrid.Page.RUNNERS -> tr("CHOOSE YOUR RUNNER", "دونده را انتخاب کن")
        }
        ArcadeArt.drawDisplayText(canvas, title, 960f, 96f, 62f, Color.WHITE, outlineWidth = 7f)
        when (page) {
            MenuGrid.Page.GAMES -> drawStarTotal(canvas, engine)
            MenuGrid.Page.WORLDS -> navButton(canvas, BACK_CTRL, tr("‹ Back", "‹ بازگشت"))
            MenuGrid.Page.RUNNERS -> {
                navButton(canvas, BACK_CTRL, tr("‹ Worlds", "‹ دنیاها"))
                val stage = engine.selectedTrailStart.stage
                ArcadeArt.drawDisplayText(canvas, stage.title, 1760f, 92f, 31f, stage.zone.accent.toInt(), Paint.Align.RIGHT, outlineWidth = 4f)
            }
        }
        val target = engine.visibleColumn.toFloat()
        val nowMs = SystemClock.uptimeMillis()
        gridScroll = if (gridScroll.isNaN()) target else {
            val dt = (nowMs - gridAnimMs).coerceIn(0L, 100L)
            val eased = gridScroll + (target - gridScroll) * (1f - exp(-dt / SCROLL_EASE_MS))
            if (abs(target - eased) < 0.002f) target else eased
        }
        gridAnimMs = nowMs

        val pointer = engine.gridPointer
        // Show the aim immediately. Arming gates the hold timer, not the child's feedback.
        val activeScrollDir = pointer.scrollDirection
        val focusCell = pointer.cell
        val focusColumn = focusCell?.let { engine.visibleColumn + it % MenuGrid.VISIBLE_COLUMNS }
        val focusRow = focusCell?.let { it / MenuGrid.VISIBLE_COLUMNS }
        val index = focusCell?.let { MenuGrid.indexInCell(engine.visibleColumn, it, page.count) }
        val focused = if (page == MenuGrid.Page.GAMES && index != null) GameKind.entries[index] else null
        val zone = if (worlds && index != null) TrailZone.entries[index] else null
        val runner = if (runners && index != null) TrailCharacter.entries[index] else null
        val focusedColor = runner?.accent?.toInt() ?: zone?.accent?.toInt() ?: focused?.accentColor
        val firstDrawn = floor(gridScroll).toInt() - 1
        canvas.withSave {
            // Cards slide in and out under the side margins rather than over the arrows.
            clipRect(MenuGrid.LEFT - 30f, 0f, GameSpace.WIDTH - MenuGrid.LEFT + 30f, GameSpace.HEIGHT)
            for (column in firstDrawn..firstDrawn + MenuGrid.VISIBLE_COLUMNS + 1) {
                for (row in 0 until MenuGrid.ROWS) {
                    if (column == focusColumn && row == focusRow) continue
                    MenuGrid.cardRect(column - gridScroll, row, card)
                    val item = MenuGrid.indexAt(column, row, page.count) ?: continue
                    drawGridCard(this, engine, item, card, focus = false, progress = 0f)
                }
            }
            // The focused card draws last so its grown edge and ring sit above its neighbours.
            if (index != null && focusColumn != null && focusRow != null) {
                MenuGrid.cardRect(focusColumn - gridScroll, focusRow, card)
                drawGridCard(this, engine, index, card, focus = true, progress = pointer.progress)
            }
        }
        if (focusedColor != null) {
            pointer.hand?.let { drawAimBeam(canvas, it, card, focusedColor, engine.settings.mirrorView, nowMs) }
        } else if (activeScrollDir != 0) {
            val arrowBounds = if (activeScrollDir < 0) MenuGrid.LEFT_ARROW else MenuGrid.RIGHT_ARROW
            pointer.scrollHand?.let { drawAimBeam(canvas, it, arrowBounds, accent, engine.settings.mirrorView, nowMs) }
        }
        drawGridArrows(canvas, nowMs, activeScrollDir, if (activeScrollDir != 0) pointer.scrollProgress else 0f)
        drawPageDots(canvas, engine.visibleColumn, engine.gridItems)

        val cue = gridStatusCue(engine.players.size, pointer.controller != null, pointer.armed, focused, activeScrollDir, worlds, zone, runners, runner)
        ArcadeArt.drawOutlinedText(canvas, cue.text, 960f, 1056f, 32f, cue.textColor, outlineWidth = 4f)
    }

    private fun drawGridCard(canvas: Canvas, engine: GameEngine, index: Int, bounds: RectF, focus: Boolean, progress: Float) {
        val page = engine.gridPage
        val world = if (page == MenuGrid.Page.WORLDS) TrailZone.entries[index] else null
        val runner = if (page == MenuGrid.Page.RUNNERS) TrailCharacter.entries[index] else null
        val kind = if (page == MenuGrid.Page.GAMES) GameKind.entries[index] else GameKind.TRAIL_DASH
        val color = runner?.accent?.toInt() ?: world?.accent?.toInt() ?: kind.accentColor
        canvas.withSave {
            if (focus) {
                val grow = 1f + FOCUS_GROW * (0.6f + 0.4f * progress)
                scale(grow, grow, bounds.centerX(), bounds.centerY())
                paint.color = ColorUtils.setAlphaComponent(color, 70)
                drawRoundRect(bounds.left - 14f, bounds.top - 14f, bounds.right + 14f, bounds.bottom + 14f, 36f, 36f, paint)
            }
            ArcadeArt.drawGlassPill(this, bounds.left, bounds.top, bounds.right, bounds.bottom, CARD_CORNER,
                if (focus) 0xFA16264A.toInt() else 0xF0101C34.toInt(),
                if (focus) color else ColorUtils.setAlphaComponent(color, 120), if (focus) 5f else 2.5f)
            imageDst.set(bounds.left + 7f, bounds.top + 7f, bounds.right - 7f, bounds.top + MenuGrid.IMAGE_HEIGHT)
            val start = world?.let { engine.progress.worldStart(it) }
            if (runner != null) {
                drawRunner(this, runner, imageDst, color, progress)
            } else {
                val image = if (start != null) previews?.trailPreview(start.stage) else previews?.thumb(kind)
                drawPreview(this, kind, image, imageDst, CARD_CORNER - 6f,
                    turn = if (focus) sin(progress * PI.toFloat()) else 0f, figure = world == null)
            }
            if (start != null) {
                val badge = if (start.checkpoint) tr("Resume", "ادامه") else start.stage.label
                ArcadeArt.drawGlassPill(this, imageDst.right - 135f, imageDst.top + 10f, imageDst.right - 10f, imageDst.top + 58f,
                    16f, 0xEE0D1932.toInt(), color, 2f)
                label(this, badge, imageDst.right - 72f, imageDst.top + 44f, 27f, Color.WHITE)
            } else if (runner == null) {
                val stars = engine.progress.statsFor(kind).bestStars
                if (stars > 0) drawStarBadge(this, imageDst.right - 14f, imageDst.top + 14f, stars)
            }
            ArcadeArt.drawDisplayText(this, (runner?.title ?: world?.title ?: kind.title).uppercase(), bounds.centerX(), bounds.bottom - 14f,
                if (focus) 34f else 31f, if (focus) Color.WHITE else 0xFFE2ECFA.toInt(), outlineWidth = 5f)
            if (focus && progress > 0f) drawRing(this, bounds, color, progress)
        }
    }

    private fun drawRunner(canvas: Canvas, runner: TrailCharacter, dst: RectF, color: Int, progress: Float) {
        val mid = dst.centerX()
        val y = dst.centerY()
        val half = dst.height() / 2f
        paint.color = ColorUtils.blendARGB(0xFF0D1830.toInt(), color, .18f)
        canvas.drawRoundRect(dst, CARD_CORNER - 6f, CARD_CORNER - 6f, paint)
        paint.color = ColorUtils.setAlphaComponent(color, 54)
        canvas.drawCircle(mid, y, half * .96f, paint)
        paint.color = ColorUtils.setAlphaComponent(color, 85)
        canvas.drawCircle(mid, y, half * .72f, paint)
        paint.color = 0x66071124
        canvas.drawOval(mid - 90f, dst.bottom - 20f, mid + 90f, dst.bottom - 2f, paint)
        val size = half * (1f + .06f * sin(progress * PI.toFloat()))
        portraitBounds.set(mid - size, y - size, mid + size, y + size)
        portraits.portrait(runner)?.let { canvas.drawBitmap(it, null, portraitBounds, portraitPaint) }
    }

    /** A preview fills [dst] like a photo (centre-cropped, rounded corners); the game's emblem stands in if it's missing. */
    private fun drawPreview(canvas: Canvas, kind: GameKind, image: Bitmap?, dst: RectF, corner: Float, turn: Float = 0f, figure: Boolean = true) {
        canvas.withSave {
            clip.rewind()
            clip.addRoundRect(dst, corner, corner, Path.Direction.CW)
            clipPath(clip)
            if (image == null) {
                paint.color = ColorUtils.blendARGB(0xFF0D1830.toInt(), kind.accentColor, 0.35f)
                drawRect(dst, paint)
                GameMenuArt.drawEmblem(this, kind, dst.centerX(), dst.centerY(), dst.height() * 0.4f, context)
                return@withSave
            }
            val dstAspect = dst.width() / dst.height()
            val srcAspect = image.width.toFloat() / image.height
            if (srcAspect > dstAspect) {
                val w = (image.height * dstAspect).toInt()
                val x = (image.width - w) / 2
                imageSrc.set(x, 0, x + w, image.height)
            } else {
                val h = (image.width / dstAspect).toInt()
                val y = (image.height - h) / 2
                imageSrc.set(0, y, image.width, y + h)
            }
            // Project the gameplay and foreground at different depths. Only the card being explored moves.
            withSave {
                scale(1f + 0.045f * abs(turn), 1f + 0.045f * abs(turn), dst.centerX(), dst.centerY())
                projectPreviewPlane(this, dst, turn, 0f)
                drawBitmap(image, imageSrc, dst, imagePaint)
            }
            if (figure) previews?.figure(kind)?.let { figure ->
                withSave {
                    projectPreviewPlane(this, dst, turn, dst.width() * 0.16f)
                    val cx = dst.left + dst.width() * 0.22f
                    val cy = dst.centerY() + dst.height() * 0.025f
                    val height = minOf(dst.height() * 0.83f, dst.width() * 0.39f * figure.height / figure.width)
                    val width = height * figure.width / figure.height
                    val light = spotlights.getOrPut(kind) {
                        Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = RadialGradient(0f, 0f, 1f, ColorUtils.setAlphaComponent(kind.accentColor, 155),
                                Color.TRANSPARENT, Shader.TileMode.CLAMP)
                        }
                    }
                    withSave {
                        translate(cx, cy)
                        scale(dst.width() * 0.29f, dst.height() * 0.74f)
                        drawCircle(0f, 0f, 1f, light)
                    }
                    figureBounds.set(cx - width / 2, cy - height / 2, cx + width / 2, cy + height / 2)
                    drawBitmap(figure, null, figureBounds, imagePaint)
                }
            }
        }
    }

    private fun projectPreviewPlane(canvas: Canvas, dst: RectF, turn: Float, depth: Float) {
        if (turn == 0f && depth == 0f) return
        camera.save()
        camera.setLocation(0f, 0f, -dst.width() * 3f / 72f) // Camera locations are in inches at 72 points per inch.
        camera.rotateY(turn * 9f)
        camera.translate(0f, 0f, -depth)
        camera.getMatrix(projection)
        camera.restore()
        projection.preTranslate(-dst.centerX(), -dst.centerY())
        projection.postTranslate(dst.centerX(), dst.centerY())
        canvas.concat(projection)
    }

    /**
     * A dotted beam from the pointing hand to the card it picks, since aiming is by direction and the hand itself can be
     * over a different card. The menu reads hands as a mirror image; an unmirrored picture flips the hand back.
     */
    private fun drawAimBeam(canvas: Canvas, menuHand: Point, target: RectF, color: Int, mirrored: Boolean, nowMs: Long) {
        val hx = if (mirrored) menuHand.x else GameSpace.WIDTH - menuHand.x
        val hy = menuHand.y
        val tx = hx.coerceIn(target.left + 40f, target.right - 40f)
        val ty = hy.coerceIn(target.top + 30f, target.bottom - 30f)
        val length = hypot(tx - hx, ty - hy)
        if (length < 24f) return
        val step = 26f
        val phase = (nowMs % 600L) / 600f * step
        val dots = ((length - phase) / step).toInt()
        paint.color = ColorUtils.blendARGB(color, Color.WHITE, 0.45f)
        for (i in 0..dots) {
            val d = phase + i * step
            val f = d / length
            paint.alpha = (90 + 140 * f).toInt().coerceAtMost(230)
            canvas.drawCircle(hx + (tx - hx) * f, hy + (ty - hy) * f, 5f + 2f * f, paint)
        }
        paint.alpha = 255
        canvas.drawCircle(tx, ty, 11f, paint)
    }

    private fun drawStarBadge(canvas: Canvas, right: Float, top: Float, stars: Int) {
        val width = 22f + stars * 34f
        ArcadeArt.drawGlassPill(canvas, right - width, top, right, top + 42f, 21f, 0xE00B1424.toInt(), 0xAAFFD166.toInt(), 2f)
        for (i in 0 until stars) {
            ArcadeArt.drawStar(canvas, right - width + 28f + i * 34f, top + 21f, 14f, 6f, 0xFFFFD166.toInt(), Color.WHITE, 1.5f)
        }
    }

    /** The hold ring: a bright line runs clockwise around the focused card as the point is held. */
    private fun drawRing(canvas: Canvas, bounds: RectF, color: Int, progress: Float) {
        ring.rewind()
        ring.addRoundRect(bounds.left - 8f, bounds.top - 8f, bounds.right + 8f, bounds.bottom + 8f, CARD_CORNER + 8f, CARD_CORNER + 8f, Path.Direction.CW)
        ringMeasure.setPath(ring, true)
        ringSegment.rewind()
        ringMeasure.getSegment(0f, ringMeasure.length * progress.coerceIn(0f, 1f), ringSegment, true)
        stroke.color = ColorUtils.blendARGB(color, Color.WHITE, 0.35f)
        stroke.strokeWidth = 10f
        canvas.drawPath(ringSegment, stroke)
    }

    private fun drawGridArrows(
        canvas: Canvas,
        nowMs: Long,
        activeScrollDir: Int = 0,
        scrollProgress: Float = 0f,
    ) {
        if (!MenuGrid.canScroll()) return
        val pulse = 0.5f + 0.5f * sin((nowMs % 1600L) / 1600f * 2f * PI.toFloat())
        drawArrow(canvas, MenuGrid.LEFT_ARROW, -1, pulse, active = activeScrollDir < 0, progress = if (activeScrollDir < 0) scrollProgress else 0f)
        drawArrow(canvas, MenuGrid.RIGHT_ARROW, 1, pulse, active = activeScrollDir > 0, progress = if (activeScrollDir > 0) scrollProgress else 0f)
    }

    private fun drawArrow(
        canvas: Canvas,
        bounds: RectF,
        direction: Int,
        pulse: Float,
        active: Boolean = false,
        progress: Float = 0f,
    ) {
        val cx = bounds.centerX() + direction * pulse * (if (active) 3f else 6f)
        val cy = bounds.centerY()
        val radius = if (active) 48f else 42f
        if (active) {
            paint.color = ColorUtils.setAlphaComponent(accent, 90)
            canvas.drawCircle(cx, cy, radius + 12f, paint)
        }
        paint.color = if (active) 0xF01C3A66.toInt() else ColorUtils.setAlphaComponent(0xFF16264A.toInt(), 225)
        canvas.drawCircle(cx, cy, radius, paint)
        stroke.color = if (active) Color.WHITE else ColorUtils.setAlphaComponent(accent, (150 + pulse * 105).toInt())
        stroke.strokeWidth = if (active) 4f else 3f
        canvas.drawCircle(cx, cy, radius, stroke)
        if (active && progress > 0f) {
            ArcadeArt.drawArcRing(canvas, cx, cy, radius + 5f, 9f, progress, 0x33FFFFFF, Color.WHITE)
        }
        chevron.rewind()
        chevron.moveTo(cx - direction * 9f, cy - 18f)
        chevron.lineTo(cx + direction * 11f, cy)
        chevron.lineTo(cx - direction * 9f, cy + 18f)
        stroke.color = Color.WHITE
        stroke.strokeWidth = 8f
        canvas.drawPath(chevron, stroke)
        val armCaption = if (direction < 0) tr("LEFT", "چپ") else tr("RIGHT", "راست")
        val captionColor = if (active) Color.WHITE else accent
        ArcadeArt.drawOutlinedText(canvas, tr("HOLD", "نگه دار"), cx, cy + radius + 28f, 18f, captionColor, outlineWidth = 3f)
        ArcadeArt.drawOutlinedText(canvas, armCaption, cx, cy + radius + 48f, 19f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawPageDots(canvas: Canvas, firstColumn: Int, total: Int) {
        val count = MenuGrid.columnCount(total)
        if (!MenuGrid.canScroll(total)) return
        val activeStart = MenuGrid.wrappedColumn(firstColumn, total)
        val gap = 32f
        val start = 960f - (count - 1) * gap / 2f
        val y = MenuGrid.BOTTOM + 30f
        for (i in 0 until count) {
            val x = start + i * gap
            val visibleIndex = (i - activeStart).mod(count)
            when {
                visibleIndex == 1 -> {
                    paint.color = accent
                    canvas.drawRoundRect(x - 13f, y - 7f, x + 13f, y + 7f, 7f, 7f, paint)
                }
                visibleIndex < MenuGrid.VISIBLE_COLUMNS -> {
                    paint.color = ColorUtils.setAlphaComponent(accent, 200)
                    canvas.drawCircle(x, y, 7f, paint)
                }
                else -> {
                    paint.color = 0x667A93B8
                    canvas.drawCircle(x, y, 5.5f, paint)
                }
            }
        }
    }

    private fun drawStarTotal(canvas: Canvas, engine: GameEngine) {
        val totalStars = engine.progress.totalStars()
        val maxStars = engine.progress.maxTotalStars()
        ArcadeArt.drawGlassPill(canvas, 1560f, 34f, 1872f, 100f, 28f, 0xE01B2D4B.toInt(), 0xFFFFD166.toInt(), 3f)
        ArcadeArt.drawStar(canvas, 1606f, 67f, 20f, 9f, 0xFFFFD166.toInt(), Color.WHITE, 2f)
        ArcadeArt.drawDisplayText(canvas, "$totalStars / $maxStars", 1740f, 80f, 34f, 0xFFFFE58F.toInt(), outlineWidth = 4f)
    }

    // ---- One game's page -----------------------------------------------------------------------------------------

    private fun drawDetailBackdrop(canvas: Canvas, engine: GameEngine) {
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, gridBackdrop)
        drawStarTotal(canvas, engine)
    }

    private fun drawGameDetail(canvas: Canvas, engine: GameEngine, selected: GameKind) {
        val l = DETAIL_CARD.left
        val t = DETAIL_CARD.top
        val r = DETAIL_CARD.right
        val b = DETAIL_CARD.bottom
        ArcadeArt.drawGlassPill(canvas, l, t, r, b, 40f, 0xF0132342.toInt(), selected.accentColor, 5f)

        // A big look at the game in play, with its emblem on the corner.
        drawPreview(canvas, selected, previews?.full(selected), DETAIL_PREVIEW, 26f,
            turn = sin((SystemClock.uptimeMillis() % 6400L) * (2f * PI.toFloat() / 6400f)))
        stroke.color = ColorUtils.setAlphaComponent(selected.accentColor, 160)
        stroke.strokeWidth = 3f
        canvas.drawRoundRect(DETAIL_PREVIEW, 26f, 26f, stroke)

        val stats = engine.progress.statsFor(selected)
        val statsY = DETAIL_PREVIEW.bottom + 62f
        for (i in 0 until 3) {
            val lit = i < stats.bestStars
            ArcadeArt.drawStar(canvas, DETAIL_PREVIEW.left + 32f + i * 58f, statsY - 12f, 23f, 10f,
                fillColor = if (lit) 0xFFFFD166.toInt() else 0x44364B6B,
                strokeColor = if (lit) 0xFFFFF5D0.toInt() else 0x77627E9F.toInt(), strokeWidth = 2.5f)
        }
        val bestText = if (stats.bestScore > 0) tr("BEST ${stats.bestScore}", "رکورد ${AppLocale.num(stats.bestScore)}") else tr("NEW!", "جدید!")
        ArcadeArt.drawDisplayText(canvas, bestText, DETAIL_PREVIEW.right, statsY, 36f,
            if (stats.bestScore > 0) 0xFF7BF1A8.toInt() else accent, Paint.Align.RIGHT, outlineWidth = 5f)

        // The facts column: who can play, how hard, then the title and what you do.
        val infoX = DETAIL_PREVIEW.right + 44f
        val infoRight = r - 40f
        var pillX = infoX
        pillX = infoPill(canvas, pillX, t + 44f, selected.category, selected.secondaryColor)
        pillX = infoPill(canvas, pillX, t + 44f, selected.playersLabel(engine.settings.maxPlayers), accent)
        val diff = engine.settings.difficultyFor(selected)
        infoPill(canvas, pillX, t + 44f, diff.shortLabel.uppercase(), diff.accentColor)

        val titleSize = fitTitle(selected.title.uppercase(), infoRight - infoX, 74f)
        if (AppLocale.isPersian) {
            ArcadeArt.drawDisplayText(canvas, selected.title, infoRight, t + 196f, titleSize, Color.WHITE, Paint.Align.RIGHT, outlineWidth = 7f)
        } else {
            ArcadeArt.drawDisplayText(canvas, selected.title.uppercase(), infoX, t + 196f, titleSize, Color.WHITE, Paint.Align.LEFT, outlineWidth = 7f)
        }
        if (cachedDescriptionLanguage != AppLocale.current) {
            descriptions.clear()
            cachedDescriptionLanguage = AppLocale.current
            descriptionPaint.typeface = DisplayFont.uiRegular
        }
        val description = descriptions.getOrPut(selected) {
            val descText = selected.description
            StaticLayout.Builder.obtain(descText, 0, descText.length, descriptionPaint, (infoRight - infoX).toInt())
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(6f, 1f).build()
        }
        canvas.withTranslation(infoX, t + 236f) { description.draw(this) }

        val limbMode = engine.settings.limbInputMode
        if (selected.supportsLimbMode && limbMode != LimbInputMode.HANDS_FEET_BUTT && limbMode != LimbInputMode.HANDS_AND_FEET) {
            val (pillColor, pillLabel) = when (limbMode) {
                LimbInputMode.BUTT_ONLY -> 0xFFF472B6.toInt() to tr("BUTT ONLY!", "فقط نشیمنگاه!")
                LimbInputMode.FEET_ONLY -> 0xFFFACC15.toInt() to tr("FEET ONLY", "فقط پا")
                else -> 0xFF38BDF8.toInt() to tr("HANDS ONLY", "فقط دست")
            }
            infoPill(canvas, infoX, b - 92f, pillLabel, pillColor)
        }
    }

    /** Draws a small rounded fact pill at ([x], [top]) and returns where the next one starts. */
    private fun infoPill(canvas: Canvas, x: Float, top: Float, label: String, color: Int): Float {
        text.typeface = DisplayFont.uiBold
        text.textSize = 22f
        val rendered = AppLocale.digits(label)
        val width = text.measureText(rendered) + 44f
        ArcadeArt.drawGlassPill(canvas, x, top, x + width, top + 50f, 20f, 0xFF1C3050.toInt(), color, 2f)
        ArcadeArt.drawOutlinedText(canvas, rendered, x + width / 2f, top + 34f, 22f, color, outlineWidth = 3f)
        return x + width + 12f
    }

    private fun fitTitle(title: String, width: Float, size: Float): Float {
        text.typeface = DisplayFont.resolve(display = true)
        text.textSize = size
        val measured = text.measureText(AppLocale.digits(title))
        text.typeface = DisplayFont.uiBold
        return if (measured <= width) size else size * width / measured
    }

    // ---- Universal pre-game difficulty picker (for all games except Magic Piano's 5-tier speed picker) -----------

    private fun drawDifficultyPicker(
        canvas: Canvas,
        engine: GameEngine,
        selectedGame: GameKind,
        selectedDifficulty: GameDifficulty,
    ) {
        val previous = selectedDifficulty.offset(-1)
        val next = selectedDifficulty.offset(1)
        val gestures = engine.menuGestures
        val suspended = engine.menuSuspended
        paint.color = 0xCC0A1224.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)

        val fromTrail = selectedGame == GameKind.TRAIL_DASH && engine.trailCharacterSelection != null
        val headerTitle = tr("PICK DIFFICULTY", "انتخاب سختی")
        ArcadeArt.drawDisplayText(canvas, headerTitle, 960f, 96f, 60f, selectedDifficulty.accentColor, outlineWidth = 7f)
        val subtitle = if (fromTrail) {
            tr(
                "${engine.selectedTrailStart.stage.title}  ·  Runner: ${engine.trailCharacterSelection!!.title}  ·  ${selectedGame.playersLabel(engine.settings.maxPlayers)}",
                "${engine.selectedTrailStart.stage.title}  ·  دونده: ${engine.trailCharacterSelection!!.title}  ·  ${selectedGame.playersLabel(engine.settings.maxPlayers)}",
            )
        } else {
            "${selectedGame.title}  ·  ${selectedGame.category}  ·  ${selectedGame.playersLabel(engine.settings.maxPlayers)}"
        }
        ArcadeArt.drawOutlinedText(canvas, subtitle, 960f, 144f, 28f, 0xFFE2E8F0.toInt(), outlineWidth = 3.5f)
        ArcadeArt.drawGlassPill(canvas, BACK_CTRL.left, BACK_CTRL.top, BACK_CTRL.right, BACK_CTRL.bottom,
            16f, 0xFF15243D.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(canvas, if (fromTrail) tr("‹ Runners", "‹ دوندگان") else tr("‹ Back", "‹ بازگشت"), 132f, 105f, 32f, Color.WHITE, outlineWidth = 3f)

        val cardRect = RectF()
        GameDifficulty.entries.forEachIndexed { idx, level ->
            difficultyCardRect(idx, cardRect)
            val active = level == selectedDifficulty
            val grow = if (active) 18f else 0f
            val l = cardRect.left - grow * 0.45f
            val t = cardRect.top - grow
            val r = cardRect.right + grow * 0.45f
            val b = cardRect.bottom + grow
            val bg = if (active) ColorUtils.blendARGB(0xFF13223D.toInt(), level.accentColor, 0.30f) else 0xDE101B33.toInt()
            val border = if (active) Color.WHITE else ColorUtils.setAlphaComponent(level.accentColor, 185)
            ArcadeArt.drawGlassPill(canvas, l, t, r, b, 34f, bg, border, if (active) 6f else 3f)

            val cx = (l + r) * 0.5f
            val stars = idx + 1
            ArcadeArt.drawOutlinedText(canvas, tr("LEVEL $stars", "سطح ${AppLocale.num(stars)}"), cx, t + 54f, 26f, level.accentColor, outlineWidth = 3.5f)
            ArcadeArt.drawDisplayText(canvas, level.shortLabel.uppercase(), cx, t + 132f, if (active) 62f else 52f, Color.WHITE, outlineWidth = 7f)

            val starGap = 54f
            val starStart = cx - (stars - 1) * starGap * 0.5f
            for (s in 0 until stars) {
                ArcadeArt.drawStar(canvas, starStart + s * starGap, t + 196f, 22f, 9.5f, 0xFFFFD166.toInt(), Color.WHITE, 2f)
            }

            val paceLabel = when (level) {
                GameDifficulty.EASY -> tr("Relaxed & Forgiving", "آرام و مناسب شروع")
                GameDifficulty.MEDIUM -> tr("Balanced Arcade", "متعادل و هیجان‌انگیز")
                GameDifficulty.HARD -> tr("Fast & Intense", "سریع و چالش‌برانگیز")
            }
            ArcadeArt.drawGlassPill(canvas, l + 36f, t + 248f, r - 36f, t + 308f, 20f, 0xCC0B1426.toInt(), level.accentColor, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, paceLabel, cx, t + 288f, 27f, Color.WHITE, outlineWidth = 3.5f)

            val (detailLine, goalLine) = difficultyPreviewLines(selectedGame, level, engine.settings,
                engine.selectedTrailStart.stage.takeIf { fromTrail })
            ArcadeArt.drawOutlinedText(canvas, detailLine, cx, t + 360f, 25f, 0xFFE2E8F0.toInt(), outlineWidth = 3.5f)
            ArcadeArt.drawOutlinedText(canvas, goalLine, cx, t + 408f, 23f, level.accentColor, outlineWidth = 3f)

            if (active) {
                ArcadeArt.drawGlassPill(canvas, l + 56f, b - 78f, r - 56f, b - 22f, 20f, level.accentColor, Color.WHITE, 2.5f)
                ArcadeArt.drawOutlinedText(canvas, tr("SELECTED", "انتخاب‌شده"), cx, b - 40f, 26f, 0xFF0B1020.toInt(), outlineColor = Color.WHITE, outlineWidth = 2f)
            }
        }

        val instruction = when {
            suspended -> tr("Settings are open on the phone", "تنظیمات روی گوشی باز است")
            gestures.playerSlot == null -> tr("Tap a difficulty card • Stand in the center to use gestures", "یک کارت سختی را لمس کنید • برای کنترل حرکتی وسط بایستید")
            !gestures.armed -> tr("Lower your hands before choosing", "پیش از انتخاب، دست‌ها را پایین بیاورید")
            else -> tr("Hold left or right arm out to change difficulty • Raise one hand to start!", "دست چپ یا راست را باز نگه دارید برای تغییر سختی • دست بالا برای شروع!")
        }
        ArcadeArt.drawOutlinedText(canvas, instruction, 960f, 822f, 31f, Color.WHITE, outlineWidth = 4f)
        control(canvas, PREV_CTRL, "‹  ${previous.shortLabel}", tr("Hold left arm", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, suspended)
        control(canvas, START_CTRL, tr("Play ${selectedDifficulty.shortLabel}!", "شروع (${selectedDifficulty.shortLabel})!"), tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, suspended)
        control(canvas, NEXT_CTRL, "${next.shortLabel}  ›", tr("Hold right arm", "دست راست به کنار"), MenuGesture.NEXT, gestures, suspended)
    }

    private fun difficultyPreviewLines(
        kind: GameKind,
        level: GameDifficulty,
        baseSettings: com.activekids.settings.AppSettings,
        stage: TrailStage?,
    ): Pair<String, String> {
        val detail = when (kind) {
            GameKind.BUBBLE_POP -> when (level) {
                GameDifficulty.EASY -> tr("Bigger, slower bubbles", "حباب‌های بزرگ‌تر و آرام‌تر")
                GameDifficulty.MEDIUM -> tr("Standard bubble pace", "سرعت استاندارد حباب‌ها")
                GameDifficulty.HARD -> tr("Smaller, faster bubbles", "حباب‌های کوچک‌تر و سریع‌تر")
            }
            GameKind.TRAIL_DASH -> if (stage?.isFlight == true) {
                val speed = stage.flightSettings(baseSettings, level).jetSpeedKmh.toInt()
                tr("Cruise speed $speed km/h", "سرعت پرواز ${AppLocale.num(speed)} کیلومتر در ساعت")
            } else when (level) {
                GameDifficulty.EASY -> tr("Slower obstacles · Easy jumps", "موانع آرام‌تر · پرش آسان")
                GameDifficulty.MEDIUM -> tr("Standard pace", "سرعت معمولی")
                GameDifficulty.HARD -> tr("Fast obstacles · Higher jumps", "موانع سریع · پرش بلندتر")
            }
            GameKind.HORSE_JUMP -> when (level) {
                GameDifficulty.EASY -> tr("Forgiving jump height", "ارتفاع پرش آسان‌تر")
                GameDifficulty.MEDIUM -> tr("Standard cross-country", "مسیر استاندارد سوارکاری")
                GameDifficulty.HARD -> tr("Higher jumps · Fewer hearts", "پرش بلندتر · قلب کمتر")
            }
            GameKind.FREEZE_DANCE -> when (level) {
                GameDifficulty.EASY -> tr("Extra wiggle room & reaction", "انعطاف و زمان واکنش بیشتر")
                GameDifficulty.MEDIUM -> tr("Standard freeze check", "سنجش استاندارد بی‌حرکتی")
                GameDifficulty.HARD -> tr("Strict statue freeze", "مجسمه شدن دقیق و سخت")
            }
            GameKind.PENGUIN_PARADE -> when (level) {
                GameDifficulty.EASY -> tr("Slower slide · Gentle lean", "سرخوردن آرام · خم شدن ملایم")
                GameDifficulty.MEDIUM -> tr("Standard ice course", "مسیر یخی استاندارد")
                GameDifficulty.HARD -> tr("Fast slide · Sharp turns", "سرعت بالا · پیچ‌های تند")
            }
            GameKind.PEARL_QUEST -> when (level) {
                GameDifficulty.EASY -> tr("Slow swaps · Time to look", "حرکت آرام · فرصت بیشتر")
                GameDifficulty.MEDIUM -> tr("Follow the pearl", "مروارید را دنبال کن")
                GameDifficulty.HARD -> tr("More moves · Faster swaps", "حرکت بیشتر · سرعت بالاتر")
            }
            GameKind.DAWNWING -> when (level) {
                GameDifficulty.EASY -> tr("Gentle flight · Wide aim", "پرواز آرام · نشانه‌گیری آسان")
                GameDifficulty.MEDIUM -> tr("Moving locks · Thorn traps", "قفل متحرک · خارهای قرمز")
                GameDifficulty.HARD -> tr("Fast flight · Precise aim", "پرواز سریع · نشانه‌گیری دقیق")
            }
            GameKind.METEOR_SHIELD -> when (level) {
                GameDifficulty.EASY -> tr("Slower, bigger meteors", "شهاب‌سنگ‌های آرام‌تر و بزرگ‌تر")
                GameDifficulty.MEDIUM -> tr("Standard meteor shower", "بارش شهابی استاندارد")
                GameDifficulty.HARD -> tr("Fast, rapid meteor swarm", "بارش سریع و پرتعداد")
            }
            GameKind.ZOMBIE_STREET -> when (level) {
                GameDifficulty.EASY -> tr("Slower zombies · More time", "زامبی‌های آرام‌تر · زمان بیشتر")
                GameDifficulty.MEDIUM -> tr("Standard street waves", "موج‌های استاندارد خیابان")
                GameDifficulty.HARD -> tr("Fast zombies · Tight waves", "زامبی‌های سریع · موج‌های فشرده")
            }
            GameKind.DUCK_POND -> when (level) {
                GameDifficulty.EASY -> tr("Slower birds · Quick shots", "پرندگان آرام‌تر · شلیک سریع")
                GameDifficulty.MEDIUM -> tr("Standard pond flights", "پروازهای استاندارد برکه")
                GameDifficulty.HARD -> tr("Fast birds · Precision aim", "پرندگان سریع · نشانه‌گیری دقیق")
            }
            GameKind.TAEKWONDO_DOJO -> when (level) {
                GameDifficulty.EASY -> tr("Fewer reps · Wider tolerance", "تکرار کمتر · انعطاف بیشتر")
                GameDifficulty.MEDIUM -> tr("Standard dojo training", "تمرین استاندارد باشگاه")
                GameDifficulty.HARD -> tr("Extra reps · Strict form", "تکرار بیشتر · فرم دقیق")
            }
            else -> when (level) {
                GameDifficulty.EASY -> tr("More hearts · Lower goal", "قلب بیشتر · هدف آسان‌تر")
                GameDifficulty.MEDIUM -> tr("Standard arcade challenge", "چالش استاندارد بازی")
                GameDifficulty.HARD -> tr("Fewer hearts · High goal", "قلب کمتر · هدف بالاتر")
            }
        }
        val goal = kind.roundGoal(baseSettings.withDifficulty(kind, level))
        val goalLine = buildList {
            if (kind == GameKind.TRAIL_DASH) {
                val speed = if (stage?.isFlight == true) stage.flightSettings(baseSettings, level).jetSpeedKmh
                    else baseSettings.runnerSpeedKmh.toFloat()
                val metres = (speed * (TrailStage.actSeconds(baseSettings) / 3.6f)).roundToInt()
                add(AppLocale.num(metres) + tr(" m", " متر"))
            } else if (goal.target > 0) add(tr("Goal ${goal.target}", "هدف ${AppLocale.num(goal.target)}"))
            goal.mistakeLimit?.let { add(tr("$it Hearts", "${AppLocale.num(it)} قلب")) }
        }.joinToString("  ·  ").ifEmpty {
            when (level) {
                GameDifficulty.EASY -> tr("Great for warming up", "عالی برای گرم کردن")
                GameDifficulty.MEDIUM -> tr("Recommended default", "پیش‌فرض پیشنهادی")
                GameDifficulty.HARD -> tr("For arcade champions", "برای قهرمانان بازی")
            }
        }
        return detail to goalLine
    }

    // ---- Magic Piano song & speed picker -------------------------------------------------------------------------

    private fun drawPianoPicker(canvas: Canvas, engine: GameEngine, selectedTrack: PianoTrack, selectedSpeed: PianoSpeedLevel) {
        val allTracks = engine.allPianoTracks()
        val selectedIndex = allTracks.indexOfFirst { it.id == selectedTrack.id }.coerceAtLeast(0)
        val previous = engine.offsetPianoTrack(selectedTrack, -1)
        val next = engine.offsetPianoTrack(selectedTrack, 1)
        val gestures = engine.menuGestures
        val suspended = engine.menuSuspended
        paint.color = 0xCC0C0A1E.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)

        ArcadeArt.drawDisplayText(canvas, tr("STEP 1 · PICK A SONG", "مرحله ۱ · انتخاب آهنگ"), 960f, 102f, 60f, 0xFFFFB8D0.toInt(), outlineWidth = 7f)
        ArcadeArt.drawGlassPill(canvas, BACK_CTRL.left, BACK_CTRL.top, BACK_CTRL.right, BACK_CTRL.bottom,
            16f, 0xFF15243D.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(canvas, tr("‹ Back", "‹ بازگشت"), 132f, 105f, 34f, Color.WHITE, outlineWidth = 3f)

        // Show live YouTube import status pill at top-right if a song is currently loading or errored.
        val ytState = engine.youtubeImporter?.state?.value
        when (ytState) {
            is YouTubeImportState.Loading -> {
                val pct = ytState.progress?.let { " ${(it * 100).toInt()}%" }.orEmpty()
                ArcadeArt.drawGlassPill(canvas, 1340f, 48f, 1872f, 126f, 18f, 0xE6280B1C.toInt(), 0xFFFF3B6B.toInt(), 3f)
                ArcadeArt.drawOutlinedText(canvas, "▶ ${ytState.stage.take(30)}$pct", 1606f, 97f, 22f, Color.WHITE, outlineWidth = 3f)
            }
            is YouTubeImportState.Error -> {
                ArcadeArt.drawGlassPill(canvas, 1260f, 48f, 1872f, 126f, 18f, 0xE63B0A12.toInt(), 0xFFFB7185.toInt(), 3f)
                ArcadeArt.drawOutlinedText(canvas, "⚠ ${ytState.message.take(38)}", 1566f, 97f, 21f, 0xFFFFE4E6.toInt(), outlineWidth = 3f)
            }
            else -> {
                ArcadeArt.drawGlassPill(canvas, 1456f, 48f, 1872f, 126f, 18f, 0xCC181533.toInt(), 0xFFFF5C8A.toInt(), 2.5f)
                ArcadeArt.drawOutlinedText(canvas, tr("▶ Add YouTube URL on phone", "▶ افزودن لینک یوتیوب از گوشی"), 1664f, 97f, 22f, 0xFFFFC1D6.toInt(), outlineWidth = 3f)
            }
        }

        // 5 Speed Level buttons inspired by Magic Tiles difficulty tiers
        val speedRect = RectF()
        PianoSpeedLevel.entries.forEachIndexed { idx, level ->
            pianoSpeedRect(idx, speedRect)
            val active = level == selectedSpeed
            val bg = if (active) ColorUtils.blendARGB(0xFF161A36.toInt(), level.accentColor, 0.36f) else 0xDC141830.toInt()
            val border = if (active) Color.WHITE else ColorUtils.setAlphaComponent(level.accentColor, 175)
            ArcadeArt.drawGlassPill(canvas, speedRect.left, speedRect.top, speedRect.right, speedRect.bottom, 20f, bg, border, if (active) 4.5f else 2.5f)
            ArcadeArt.drawOutlinedText(
                canvas,
                "${level.shortLabel.uppercase()}  ${AppLocale.decimal(level.speedMultiplier, 2)}×",
                speedRect.centerX(),
                speedRect.top + 35f,
                23f,
                if (active) Color.WHITE else level.accentColor,
                outlineWidth = 3f,
            )
            val starSpacing = 24f
            val starsStart = speedRect.centerX() - (level.stars - 1) * starSpacing * 0.5f
            for (s in 0 until level.stars) {
                ArcadeArt.drawStar(canvas, starsStart + s * starSpacing, speedRect.bottom - 18f, 9f, 4f, 0xFFFFD166.toInt(), Color.WHITE, 1.5f)
            }
        }

        // Song carousel cards
        drawPianoSongCard(canvas, previous, PIANO_PREV_CARD, selected = false, speed = selectedSpeed, trackIndex = (selectedIndex - 1).mod(allTracks.size.coerceAtLeast(1)), trackCount = allTracks.size.coerceAtLeast(1))
        drawPianoSongCard(canvas, selectedTrack, PIANO_CENTER_CARD, selected = true, speed = selectedSpeed, trackIndex = selectedIndex, trackCount = allTracks.size.coerceAtLeast(1))
        drawPianoSongCard(canvas, next, PIANO_NEXT_CARD, selected = false, speed = selectedSpeed, trackIndex = (selectedIndex + 1).mod(allTracks.size.coerceAtLeast(1)), trackCount = allTracks.size.coerceAtLeast(1))

        val instruction = when {
            suspended -> tr("Settings are open on the phone", "تنظیمات روی گوشی باز است")
            gestures.playerSlot == null -> tr("Tap a song or speed above • Stand in the center for gestures", "آهنگ یا سرعت را لمس کنید • برای کنترل حرکتی وسط بایستید")
            !gestures.armed -> tr("Lower your hands before choosing", "پیش از انتخاب، دست‌ها را پایین بیاورید")
            else -> tr("Hold left or right arm out to browse songs • Raise one hand to pick difficulty", "دست چپ یا راست را باز نگه دارید برای مرور آهنگ‌ها • دست بالا برای انتخاب سرعت")
        }
        ArcadeArt.drawOutlinedText(canvas, instruction, 960f, 822f, 31f, Color.WHITE, outlineWidth = 4f)
        val prevLabel = previous.title.let { if (it.length > 16) it.take(15) + "…" else it }
        val nextLabel = next.title.let { if (it.length > 16) it.take(15) + "…" else it }
        control(canvas, PREV_CTRL, "‹  $prevLabel", tr("Hold left arm", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, suspended)
        control(canvas, START_CTRL, tr("Pick Difficulty ›", "انتخاب سرعت ›"), tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, suspended)
        control(canvas, NEXT_CTRL, "$nextLabel  ›", tr("Hold right arm", "دست راست به کنار"), MenuGesture.NEXT, gestures, suspended)
    }

    private fun drawPianoSpeedPicker(canvas: Canvas, engine: GameEngine, selectedTrack: PianoTrack, selectedSpeed: PianoSpeedLevel) {
        val previous = selectedSpeed.offset(-1)
        val next = selectedSpeed.offset(1)
        val gestures = engine.menuGestures
        val suspended = engine.menuSuspended
        paint.color = 0xCC0C0A1E.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)

        ArcadeArt.drawDisplayText(canvas, tr("STEP 2 · PICK DIFFICULTY", "مرحله ۲ · انتخاب سرعت"), 960f, 96f, 60f, selectedSpeed.accentColor, outlineWidth = 7f)
        val titleTrim = selectedTrack.title.let { if (it.length > 36) it.take(35) + "…" else it }
        val artistTrim = selectedTrack.artist.let { if (it.length > 26) it.take(25) + "…" else it }
        val badgePrefix = if (selectedTrack.isYouTube) "▶  " else "♪  "
        ArcadeArt.drawOutlinedText(canvas, "$badgePrefix$titleTrim  ·  $artistTrim", 960f, 144f, 28f, 0xFFE2E8F0.toInt(), outlineWidth = 3.5f)
        ArcadeArt.drawGlassPill(canvas, BACK_CTRL.left, BACK_CTRL.top, BACK_CTRL.right, BACK_CTRL.bottom,
            16f, 0xFF15243D.toInt(), accent, 2f)
        ArcadeArt.drawOutlinedText(canvas, tr("‹ Songs", "‹ آهنگ‌ها"), 132f, 105f, 34f, Color.WHITE, outlineWidth = 3f)

        // All 5 difficulty/speed cards in a clean horizontal showcase (tap any card or hold left/right arm!)
        val speedRect = RectF()
        PianoSpeedLevel.entries.forEachIndexed { idx, level ->
            pianoSpeedCardRect(idx, speedRect)
            val active = level == selectedSpeed
            val grow = if (active) 16f else 0f
            val l = speedRect.left - grow * 0.4f
            val t = speedRect.top - grow
            val r = speedRect.right + grow * 0.4f
            val b = speedRect.bottom + grow
            val bg = if (active) ColorUtils.blendARGB(0xFF161A36.toInt(), level.accentColor, 0.34f) else 0xDE13152B.toInt()
            val border = if (active) Color.WHITE else ColorUtils.setAlphaComponent(level.accentColor, 185)
            ArcadeArt.drawGlassPill(canvas, l, t, r, b, 30f, bg, border, if (active) 6f else 3f)

            val cx = (l + r) * 0.5f
            ArcadeArt.drawOutlinedText(canvas, tr("LEVEL ${level.level}", "سطح ${AppLocale.num(level.level)}"), cx, t + 52f, 24f, level.accentColor, outlineWidth = 3f)
            ArcadeArt.drawDisplayText(canvas, level.shortLabel.uppercase(), cx, t + 124f, if (active) 50f else 42f, Color.WHITE, outlineWidth = 6f)

            // Stars row
            val starGap = 40f
            val starStart = cx - (level.stars - 1) * starGap * 0.5f
            for (s in 0 until level.stars) {
                ArcadeArt.drawStar(canvas, starStart + s * starGap, t + 186f, 16f, 7f, 0xFFFFD166.toInt(), Color.WHITE, 2f)
            }

            // Speed badge
            val paceText = when (level) {
                PianoSpeedLevel.EASY -> tr("Relaxed Pace", "ریتم آرام")
                PianoSpeedLevel.NORMAL -> tr("Brisk Rhythm", "ریتم متعادل")
                PianoSpeedLevel.HARD -> tr("Fast + Chords", "سریع + آکورد")
                PianoSpeedLevel.EXPERT -> tr("Speedy + Offbeats", "تند + ضدضرب")
                PianoSpeedLevel.MASTER -> tr("Turbo Challenge", "چالش توربو")
            }
            val speedText = if (selectedTrack.hasAudioTrack) {
                tr(
                    "${"%.2f".format(level.audioSpeed)}× Audio · ${"%.1f".format(1f / level.fallSeconds)}× Fall",
                    "صدا ${AppLocale.decimal(level.audioSpeed, 2)}× · سقوط ${AppLocale.decimal(1f / level.fallSeconds, 1)}×",
                )
            } else {
                tr("${"%.2f".format(level.speedMultiplier)}× Speed", "سرعت ${AppLocale.decimal(level.speedMultiplier, 2)}×")
            }
            ArcadeArt.drawGlassPill(canvas, l + 18f, t + 236f, r - 18f, t + 292f, 18f, 0xCC0D1024.toInt(), level.accentColor, 2f)
            ArcadeArt.drawOutlinedText(canvas, paceText, cx, t + 273f, 24f, Color.WHITE, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(canvas, speedText, cx, t + 344f, 22f, 0xFFE2E8F0.toInt(), outlineWidth = 3f)

            val features = buildList {
                if (level.allowHoldTiles) add(tr("Hold Tiles", "کاشی کشیده")) else add(tr("Single Tiles", "کاشی تکی"))
                if (level.allowDoubleTiles) add(tr("Double Chords", "دوتایی"))
            }.joinToString(" · ")
            ArcadeArt.drawOutlinedText(canvas, features, cx, t + 392f, 21f, level.accentColor, outlineWidth = 3f)

            if (active) {
                ArcadeArt.drawGlassPill(canvas, l + 28f, b - 74f, r - 28f, b - 20f, 18f, level.accentColor, Color.WHITE, 2.5f)
                ArcadeArt.drawOutlinedText(canvas, tr("SELECTED", "انتخاب‌شده"), cx, b - 38f, 24f, 0xFF0B1020.toInt(), outlineColor = Color.WHITE, outlineWidth = 2f)
            }
        }

        val instruction = when {
            suspended -> tr("Settings are open on the phone", "تنظیمات روی گوشی باز است")
            gestures.playerSlot == null -> tr("Tap a difficulty level • Stand in the center to use gestures", "یک سطح سرعت را لمس کنید • برای کنترل حرکتی وسط بایستید")
            !gestures.armed -> tr("Lower your hands before choosing", "پیش از انتخاب، دست‌ها را پایین بیاورید")
            else -> tr("Hold left or right arm out for slower or faster • Raise one hand to start!", "دست چپ/راست برای آهسته‌تر یا سریع‌تر • یک دست بالا برای شروع!")
        }
        ArcadeArt.drawOutlinedText(canvas, instruction, 960f, 822f, 32f, Color.WHITE, outlineWidth = 4f)
        control(canvas, PREV_CTRL, "‹  ${previous.shortLabel}", tr("Hold left arm", "دست چپ به کنار"), MenuGesture.PREVIOUS, gestures, suspended)
        control(canvas, START_CTRL, tr("Play ${selectedSpeed.shortLabel}!", "شروع (${selectedSpeed.shortLabel})!"), tr("Raise one hand", "یک دست را بالا ببر"), MenuGesture.CONFIRM, gestures, suspended)
        control(canvas, NEXT_CTRL, "${next.shortLabel}  ›", tr("Hold right arm", "دست راست به کنار"), MenuGesture.NEXT, gestures, suspended)
    }

    private fun drawPianoSongCard(
        canvas: Canvas,
        track: PianoTrack,
        bounds: RectF,
        selected: Boolean,
        speed: PianoSpeedLevel,
        trackIndex: Int,
        trackCount: Int,
    ) {
        val theme = MagicPianoLibrary.themeFor(track)
        val borderCol = if (selected) track.accentColor else ColorUtils.setAlphaComponent(track.accentColor, 140)
        ArcadeArt.drawGlassPill(canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, 34f,
            if (selected) 0xF0181533.toInt() else 0xDD131228.toInt(), borderCol, if (selected) 6f else 3f)

        // Mini 4-lane Magic Piano preview stage inside the top half of the card
        val stageRect = RectF(bounds.left + 20f, bounds.top + 20f, bounds.right - 20f, bounds.bottom - (if (selected) 180f else 130f))
        canvas.withSave {
            clip.rewind()
            clip.addRoundRect(stageRect, 22f, 22f, Path.Direction.CW)
            clipPath(clip)
            paint.shader = LinearGradient(0f, stageRect.top, 0f, stageRect.bottom, theme.skyTop, theme.skyBottom, Shader.TileMode.CLAMP)
            drawRect(stageRect, paint)
            paint.shader = null

            // Subtle clouds
            paint.color = theme.cloudColor
            drawCircle(stageRect.left + stageRect.width() * 0.22f, stageRect.top + stageRect.height() * 0.34f, stageRect.height() * 0.22f, paint)
            drawCircle(stageRect.left + stageRect.width() * 0.78f, stageRect.top + stageRect.height() * 0.52f, stageRect.height() * 0.25f, paint)

            // 4 lane dividers + hit line
            stroke.color = 0x88FFFFFF.toInt()
            stroke.strokeWidth = 2f
            val laneW = stageRect.width() / 4f
            for (i in 1..3) {
                val lx = stageRect.left + i * laneW
                drawLine(lx, stageRect.top, lx, stageRect.bottom, stroke)
            }
            val hitY = stageRect.top + stageRect.height() * 0.76f
            stroke.color = Color.WHITE
            stroke.strokeWidth = 4f
            drawLine(stageRect.left, hitY, stageRect.right, hitY, stroke)

            // Animated falling preview tiles
            val t = ((SystemClock.uptimeMillis() % 2400L) / 2400f) * stageRect.height() * 0.35f
            val tileH = stageRect.height() * 0.34f
            val lanes = intArrayOf(0, 2, 1, 3)
            for (i in 0 until 3) {
                val lane = lanes[(trackIndex + i) % 4]
                val tl = stageRect.left + lane * laneW + 8f
                val tr = tl + laneW - 16f
                val ty = stageRect.top + ((i * stageRect.height() * 0.32f + t) % (stageRect.height() * 0.92f)) - tileH * 0.3f
                paint.shader = LinearGradient(0f, ty, 0f, ty + tileH, theme.tileTop, theme.tileBottom, Shader.TileMode.CLAMP)
                card.set(tl, ty, tr, ty + tileH)
                drawRoundRect(card, 12f, 12f, paint)
                paint.shader = null
                stroke.color = theme.tileOutline
                stroke.strokeWidth = 2.5f
                drawRoundRect(card, 12f, 12f, stroke)
            }
        }

        if (selected) {
            if (track.isYouTube) {
                ArcadeArt.drawGlassPill(canvas, bounds.left + 34f, bounds.top + 32f, bounds.left + 258f, bounds.top + 74f, 18f, 0xE63B0A18.toInt(), 0xFFFF3B6B.toInt(), 2.5f)
                ArcadeArt.drawOutlinedText(canvas, tr("▶ YOUTUBE SONG", "▶ آهنگ یوتیوب"), bounds.left + 146f, bounds.top + 61f, 20f, 0xFFFFB8C6.toInt(), outlineWidth = 3f)
            } else if (track.audioAssetPath != null) {
                ArcadeArt.drawGlassPill(canvas, bounds.left + 34f, bounds.top + 32f, bounds.left + 258f, bounds.top + 74f, 18f, 0xD8290A24.toInt(), track.secondaryColor, 2.5f)
                ArcadeArt.drawOutlinedText(canvas, tr("★ FULL AUDIO TRACK", "★ ترک صوتی کامل"), bounds.left + 146f, bounds.top + 61f, 20f, track.secondaryColor, outlineWidth = 3f)
            }
            val songIdx = "${trackIndex + 1} / $trackCount"
            ArcadeArt.drawGlassPill(canvas, bounds.right - 134f, bounds.top + 32f, bounds.right - 34f, bounds.top + 74f, 18f, 0xCC11162C.toInt(), track.accentColor, 2f)
            ArcadeArt.drawOutlinedText(canvas, songIdx, bounds.right - 84f, bounds.top + 62f, 22f, Color.WHITE, outlineWidth = 3f)

            val displayTitle = "♪  ${track.title.uppercase()}"
            val titleSize = fitTitle(displayTitle, bounds.width() - 64f, 52f).coerceAtLeast(28f)
            ArcadeArt.drawDisplayText(canvas, displayTitle, bounds.centerX(), bounds.bottom - 112f, titleSize, Color.WHITE, outlineWidth = 6f)
            val bpmMultiplier = if (track.hasAudioTrack) speed.audioSpeed else speed.speedMultiplier
            val effectiveBpm = (track.baseBpm * bpmMultiplier).toInt()
            val artistShort = track.artist.let { if (it.length > 26) it.take(25) + "…" else it }
            val subtitle = tr(
                "$artistShort  •  $effectiveBpm BPM  •  ${speed.label}",
                "$artistShort  •  ${AppLocale.num(effectiveBpm)} ضرب  •  ${speed.label}",
            )
            ArcadeArt.drawOutlinedText(canvas, subtitle, bounds.centerX(), bounds.bottom - 62f, 27f, 0xFFE2E8F0.toInt(), outlineWidth = 3.5f)
            val modeTags = buildList {
                add(tr("4 Lanes", "۴ ستون"))
                if (speed.allowHoldTiles) add(tr("Hold Tiles", "کاشی کشیده"))
                if (speed.allowDoubleTiles) add(tr("Double Chords", "آکورد دوتایی"))
                if (track.isYouTube) add(tr("Auto Beat-Synced", "همگام‌سازی خودکار ریتم")) else add(tr("Best For: ${track.recommendedSpeed.shortLabel}", "پیشنهادی: ${track.recommendedSpeed.shortLabel}"))
            }.joinToString("  •  ")
            ArcadeArt.drawOutlinedText(canvas, modeTags, bounds.centerX(), bounds.bottom - 24f, 22f, track.secondaryColor, outlineWidth = 3f)
        } else {
            val shortTitle = track.title.let { if (it.length > 15) it.take(14) + "…" else it }
            val shortArtist = track.artist.let { if (it.length > 18) it.take(17) + "…" else it }
            ArcadeArt.drawOutlinedText(canvas, shortTitle, bounds.centerX(), bounds.bottom - 68f, 28f, Color.WHITE, outlineWidth = 4f)
            ArcadeArt.drawOutlinedText(canvas, if (track.isYouTube) "▶ $shortArtist" else shortArtist, bounds.centerX(), bounds.bottom - 30f, 21f, 0xFFCBD5E1.toInt(), outlineWidth = 3f)
        }
    }

    // ---- Controls ------------------------------------------------------------------------------------------------

    private fun control(
        canvas: Canvas, bounds: RectF, action: String, instruction: String, command: MenuGesture,
        gestures: MenuGestures, suspended: Boolean,
    ) {
        val active = !suspended && gestures.active == command
        val center = bounds.centerX()
        val highlight = if (active) accent else 0xFF6787AC.toInt()
        ArcadeArt.drawGlassPill(canvas, bounds.left, bounds.top, bounds.right, bounds.bottom, 26f, 0xEB15243D.toInt(), highlight, if (active) 5f else 3f)
        label(canvas, action, center, bounds.top + 59f, 42f)
        label(canvas, instruction, center, bounds.top + 103f, 29f, accent)
        if (active && gestures.progress > 0f) {
            val width = (bounds.width() - 56f) * gestures.progress
            rect(canvas, accent, bounds.left + 28f, bounds.bottom - 20f, bounds.left + 28f + width, bounds.bottom - 11f, 4.5f)
        }
    }

    private fun rect(canvas: Canvas, color: Int, left: Float, top: Float, right: Float, bottom: Float, corner: Float) {
        paint.color = color
        canvas.drawRoundRect(left, top, right, bottom, corner, corner, paint)
    }

    private fun label(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE) {
        text.typeface = DisplayFont.uiBold
        text.color = color
        text.textSize = size
        canvas.drawText(AppLocale.digits(value), x, y, text)
    }

    companion object {
        const val ANIM_DURATION_MS = 260L
        /** How quickly the grid catches up with a swipe: the time constant of its ease, in ms. */
        const val SCROLL_EASE_MS = 90f
        const val CARD_CORNER = 24f
        /** How much the focused card grows: 60% at once, the rest as the hold ring fills. */
        const val FOCUS_GROW = 0.07f

        val PREV_CARD = RectF(38f, 210f, 330f, 675f)
        val NEXT_CARD = RectF(1590f, 210f, 1882f, 675f)
        val PREV_CTRL = RectF(60f, 855f, 624f, 1002f)
        val BACK_CTRL = RectF(48f, 48f, 216f, 126f)
        val RESTART_CTRL = RectF(1588f, 48f, 1872f, 126f)
        val GAME_CARD = RectF(368f, 152f, 1552f, 746f)
        val START_CTRL = RectF(678f, 855f, 1242f, 1002f)
        val NEXT_CTRL = RectF(1296f, 855f, 1860f, 1002f)

        val DETAIL_CARD = RectF(96f, 120f, 1824f, 790f)
        val DETAIL_PREVIEW = RectF(136f, 160f, 1036f, 666.25f)
        val DETAIL_BACK_CTRL = RectF(300f, 855f, 864f, 1002f)
        val DETAIL_START_CTRL = RectF(1056f, 855f, 1620f, 1002f)

        val PIANO_PREV_CARD = RectF(38f, 256f, 342f, 740f)
        val PIANO_CENTER_CARD = RectF(382f, 236f, 1538f, 766f)
        val PIANO_NEXT_CARD = RectF(1578f, 256f, 1882f, 740f)

        fun pianoSpeedRect(index: Int, out: RectF = RectF()): RectF {
            val count = PianoSpeedLevel.entries.size
            val gap = 18f
            val totalW = 1480f
            val left = (GameSpace.WIDTH - totalW) * 0.5f
            val w = (totalW - gap * (count - 1)) / count
            val l = left + index * (w + gap)
            out.set(l, 134f, l + w, 214f)
            return out
        }

        fun pianoSpeedCardRect(index: Int, out: RectF = RectF()): RectF {
            val count = PianoSpeedLevel.entries.size
            val gap = 24f
            val totalW = 1780f
            val left = (GameSpace.WIDTH - totalW) * 0.5f
            val w = (totalW - gap * (count - 1)) / count
            val l = left + index * (w + gap)
            out.set(l, 214f, l + w, 748f)
            return out
        }

        fun difficultyCardRect(index: Int, out: RectF = RectF()): RectF {
            val count = GameDifficulty.entries.size
            val gap = 42f
            val totalW = 1600f
            val left = (GameSpace.WIDTH - totalW) * 0.5f
            val w = (totalW - gap * (count - 1)) / count
            val l = left + index * (w + gap)
            out.set(l, 214f, l + w, 748f)
            return out
        }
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
        text = tr("No body detected — step in front of the camera", "بدنی دیده نشد — جلوی دوربین بایستید"),
        textColor = 0xFFFDE68A.toInt(),
        dotColor = 0xFFFBBF24.toInt(),
    )
    controllerSlot == null -> MainMenuCue(
        text = tr("Body detected — step into the center to use gestures", "بازیکن دیده شد — برای کنترل حرکتی وسط کادر بایستید"),
        textColor = 0xFFA9E5FF.toInt(),
        dotColor = 0xFF38BDF8.toInt(),
    )
    !armed -> {
        val playerColor = Palette.player(controllerSlot)
        MainMenuCue(
            text = tr("Lower your hands before choosing", "پیش از انتخاب، دست‌ها را پایین بیاورید"),
            textColor = playerColor,
            dotColor = playerColor,
        )
    }
    else -> MainMenuCue(
        text = tr("Raise one hand to start · Left arm out for all games", "یک دست بالا: شروع · دست چپ به کنار: همه بازی‌ها"),
        textColor = Color.WHITE,
        dotColor = 0xFF4ADE80.toInt(),
    )
}

/** The line under the game grid: what to do next, in a kid's words. */
internal fun gridStatusCue(
    playersDetected: Int,
    hasController: Boolean,
    armed: Boolean,
    pointing: GameKind?,
    scrollDirection: Int = 0,
    worlds: Boolean = false,
    world: TrailZone? = null,
    runners: Boolean = false,
    runner: TrailCharacter? = null,
): MainMenuCue = when {
    playersDetected <= 0 && !hasController -> MainMenuCue(
        tr("Step in front of the camera", "جلوی دوربین بایستید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    !hasController -> MainMenuCue(
        tr("Step into the middle", "وسط کادر بایستید"),
        0xFFA9E5FF.toInt(), 0xFF38BDF8.toInt(),
    )
    runners && !armed -> MainMenuCue(
        tr("Lower your hands, then point at a runner", "دست‌ها را پایین بیاور و به یک دونده اشاره کن"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    worlds && !armed -> MainMenuCue(
        tr("Lower your hands, then point at a world", "دست‌ها را پایین بیاور و به یک دنیا اشاره کن"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    !armed && pointing != null -> MainMenuCue(
        tr("Lower your hands or point to another game", "دست‌ها را پایین بیاورید یا به بازی دیگری اشاره کنید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    !armed -> MainMenuCue(
        tr("Put your hands down, then point at a game", "دست‌ها را پایین بیاورید، سپس به یک بازی اشاره کنید"),
        0xFFFDE68A.toInt(), 0xFFFBBF24.toInt(),
    )
    scrollDirection < 0 -> MainMenuCue(
        tr("Keep holding left arm out to scroll left", "دست چپ را باز نگه دارید تا صفحه به چپ برود"),
        0xFFA9E5FF.toInt(), 0xFF38BDF8.toInt(),
    )
    scrollDirection > 0 -> MainMenuCue(
        tr("Keep holding right arm out to scroll right", "دست راست را باز نگه دارید تا صفحه به راست برود"),
        0xFFA9E5FF.toInt(), 0xFF38BDF8.toInt(),
    )
    runner != null -> MainMenuCue(
        tr("Keep pointing to choose ${runner.title}", "برای انتخاب «${runner.title}» اشاره را نگه دار"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
    runners -> MainMenuCue(
        tr("Point at a runner and hold · Hold left or right arm out to scroll", "به یک دونده اشاره کن و نگه دار · دست به کنار برای ورق زدن"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
    world != null -> MainMenuCue(
        tr("Keep pointing to choose ${world.title}", "برای انتخاب «${world.title}» اشاره را نگه دار"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
    worlds -> MainMenuCue(
        tr("Point at a world and hold · Hold left or right arm out to scroll", "به یک دنیا اشاره کن و نگه دار · دست به کنار برای ورق زدن"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
    pointing != null -> MainMenuCue(
        tr("Keep pointing to open ${pointing.title}", "اشاره را نگه دارید تا «${pointing.title}» باز شود"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
    else -> MainMenuCue(
        tr("Point at a game and hold · Hold left or right arm out to scroll", "به یک بازی اشاره کنید و نگه دارید · دست چپ یا راست به کنار برای ورق زدن"),
        Color.WHITE, 0xFF4ADE80.toInt(),
    )
}
