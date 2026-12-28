package com.activekids.game

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Region
import android.graphics.Typeface
import android.os.Build
import android.os.SystemClock
import android.view.MotionEvent
import android.view.Window
import android.widget.FrameLayout
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.core.NoticeLevel
import com.activekids.game.motion.JetstreamCourse
import com.activekids.game.motion.JetstreamLayer
import com.activekids.game.motion.JetstreamRallyGame
import com.activekids.game.motion.TrailDashGame
import com.activekids.game.motion.TrailSurface
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.display.DisplayWatch
import com.activekids.pose.PoseLandmarks
import com.activekids.settings.GameDifficulty
import com.activekids.settings.PianoSpeedLevel
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** Draws the camera picture, skeletons and the current game, scaled to fit any screen. */
@SuppressLint("ViewConstructor")
class GameView(
    context: Context,
    private val engine: GameEngine,
    private val window: Window? = null,
    internal val isTvPresentation: Boolean = false,
) : FrameLayout(context) {
    private var rallyLayer: JetstreamLayer? = null
    private var trailSurface: TrailSurface? = null
    internal var watch: DisplayWatch? = null
        private set

    /** Another screen shows the game: no 3D world of its own, and black during a round. */
    private var spared = false
    internal var dark = false
        private set

    internal fun followTv() {
        val nowSpared = !isTvPresentation && engine.phoneSpared
        val nowDark = !isTvPresentation && engine.phoneDark
        if (nowSpared == spared && nowDark == dark) return
        spared = nowSpared
        dark = nowDark
        syncGameLayer()
        invalidate()
    }

    /** Asks for a new picture, unless leaving one out makes the following ones reach the screen sooner. */
    internal fun refresh() {
        if (watch?.takeLeaveOut() == true && engine.settings.fastDisplay) return
        invalidate()
    }

    /** Asks the display for the best rate the phone can keep up with. */
    internal fun tuneRate(heat: Int) {
        val watch = watch ?: return
        val shown = display ?: return
        // While a TV shows the game, the phone's own picture is only a preview.
        val most = if (engine.onTv && !isTvPresentation) PREVIEW_HZ else engine.settings.maxPictureFps
        val rate = watch.tune(shown, most, heat)
        // Android redraws views at 60 or 90 unless they ask for more.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM && requestedFrameRate != rate) requestedFrameRate = rate
        trailSurface?.let {
            it.askFor(rate)
            it.quick = engine.settings.fastDisplay
        }
    }

    internal fun syncGameLayer() {
        val rally = engine.game?.kind == GameKind.JETSTREAM_RALLY && !dark
        if (rally && rallyLayer == null) {
            rallyLayer = JetstreamLayer(context).also { addView(it, JetstreamCourse.WIDTH, JetstreamCourse.HEIGHT) }
        } else if (!rally) {
            rallyLayer?.let(::removeView)
            rallyLayer = null
        }
        val trail = engine.game?.kind == GameKind.TRAIL_DASH && !spared
        if (trail && trailSurface == null) {
            val lines = engine.settings.trailDetailLines
            trailSurface = TrailSurface(context, if (isTvPresentation || !engine.onTv) lines else minOf(lines, PREVIEW_LINES)).also { addView(it) }
        } else if (!trail) {
            trailSurface?.let(::removeView)
            trailSurface = null
        }
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        // Exactly over the picture's place in the letterbox, in real pixels: a surface ignores canvas scaling.
        val scale = min(width / GameSpace.WIDTH, height / GameSpace.HEIGHT)
        val w = (GameSpace.WIDTH * scale).toInt()
        val h = (GameSpace.HEIGHT * scale).toInt()
        trailSurface?.let {
            it.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
            it.layout((width - w) / 2, (height - h) / 2, (width + w) / 2, (height + h) / 2)
        }
    }

    /** The instruments lie on top of the world. Without this a window that is all world, like the TV's, counts as see-through and is left out. */
    override fun gatherTransparentRegion(region: Region?): Boolean {
        val at = IntArray(2).also(::getLocationInWindow)
        region?.op(at[0], at[1], at[0] + width, at[1] + height, Region.Op.DIFFERENCE)
        return true
    }

    private val bitmapPaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val boneAura = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 22f
        strokeCap = Paint.Cap.ROUND
    }
    private val bone = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 10f
        strokeCap = Paint.Cap.ROUND
    }
    private val joint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tagText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        textSize = 26f
    }
    private val menu = GameMenuOverlay(context)
    private val playZone = PlayZoneOverlay()
    private val playerMarkers = ArrayList<PlayZonePlayerMarker>(4)
    private val badge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 30f
        color = Color.rgb(253, 224, 71)
    }
    private val dest = RectF()
    private val proxRect = RectF()
    private val proxPath = Path()
    private val proxFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val proxStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val backgroundPaint = Paint().apply { color = Color.BLACK }
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var touchTracking = false

    override fun performClick(): Boolean = super.performClick()

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (!engine.menuVisible || engine.menuSuspended || width <= 0 || height <= 0) {
            return super.onTouchEvent(event)
        }
        val scale = min(width / GameSpace.WIDTH, height / GameSpace.HEIGHT)
        if (scale <= 0f) return false
        val offsetX = (width - GameSpace.WIDTH * scale) / 2f
        val offsetY = (height - GameSpace.HEIGHT * scale) / 2f
        val gx = (event.x - offsetX) / scale
        val gy = (event.y - offsetY) / scale

        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                touchDownX = gx
                touchDownY = gy
                touchTracking = true
                return true
            }
            MotionEvent.ACTION_CANCEL -> {
                touchTracking = false
                return true
            }
            MotionEvent.ACTION_UP -> {
                if (!touchTracking) return true
                touchTracking = false
                val dx = gx - touchDownX
                val dy = gy - touchDownY
                when {
                    abs(dx) >= 90f && abs(dx) > abs(dy) * 1.2f -> {
                        engine.browseGames(if (dx < 0f) 1 else -1)
                        performClick()
                    }
                    hypot(dx, dy) < 60f -> if (tapMenu(gx, gy)) performClick()
                }
                return true
            }
        }
        return true
    }

    /** Handles a tap at game-space ([gx], [gy]) on the current menu screen; true when it hit a control. */
    private fun tapMenu(gx: Float, gy: Float): Boolean {
        if (engine.gridActive) {
            when {
                MenuGrid.LEFT_ARROW.contains(gx, gy) -> engine.scrollGrid(-1)
                MenuGrid.RIGHT_ARROW.contains(gx, gy) -> engine.scrollGrid(1)
                else -> {
                    val kind = menu.gameAtPoint(gx, gy, engine.gridFirstColumn) ?: return false
                    engine.pickGame(kind)
                }
            }
            return true
        }
        if (engine.difficultySelection != null) {
            val diffBox = RectF()
            GameDifficulty.entries.forEachIndexed { idx, level ->
                if (GameMenuOverlay.difficultyCardRect(idx, diffBox).contains(gx, gy)) {
                    if (level == engine.difficultySelection) {
                        engine.startGame(engine.selectedGame)
                    } else {
                        engine.selectDifficulty(level)
                    }
                    return true
                }
            }
            when {
                GameMenuOverlay.BACK_CTRL.contains(gx, gy) -> engine.cancelDifficultySelection()
                GameMenuOverlay.PREV_CTRL.contains(gx, gy) -> engine.browseGames(-1)
                GameMenuOverlay.NEXT_CTRL.contains(gx, gy) -> engine.browseGames(1)
                GameMenuOverlay.START_CTRL.contains(gx, gy) -> engine.startGame(engine.selectedGame)
                else -> return false
            }
            return true
        }
        if (engine.segaRomPickerOpen) {
            when {
                GameMenuOverlay.BACK_CTRL.contains(gx, gy) -> engine.cancelSegaRomSelection()
                GameMenuOverlay.PREV_CTRL.contains(gx, gy) || GameMenuOverlay.PREV_CARD.contains(gx, gy) -> engine.browseGames(-1)
                GameMenuOverlay.NEXT_CTRL.contains(gx, gy) || GameMenuOverlay.NEXT_CARD.contains(gx, gy) -> engine.browseGames(1)
                GameMenuOverlay.START_CTRL.contains(gx, gy) || GameMenuOverlay.GAME_CARD.contains(gx, gy) -> engine.startGame(engine.selectedGame)
                else -> return false
            }
            return true
        }
        if (engine.trailCharacterSelection != null) {
            when {
                GameMenuOverlay.BACK_CTRL.contains(gx, gy) -> engine.cancelTrailCharacterSelection()
                GameMenuOverlay.PREV_CTRL.contains(gx, gy) || GameMenuOverlay.PREV_CARD.contains(gx, gy) -> engine.browseGames(-1)
                GameMenuOverlay.NEXT_CTRL.contains(gx, gy) || GameMenuOverlay.NEXT_CARD.contains(gx, gy) -> engine.browseGames(1)
                GameMenuOverlay.START_CTRL.contains(gx, gy) || GameMenuOverlay.GAME_CARD.contains(gx, gy) -> engine.startGame(engine.selectedGame)
                else -> return false
            }
            return true
        }
        if (engine.pianoTrackSelection != null) {
            val speedBox = RectF()
            if (engine.pianoPickerStep == PianoPickerStep.SPEED) {
                PianoSpeedLevel.entries.forEachIndexed { idx, level ->
                    if (GameMenuOverlay.pianoSpeedCardRect(idx, speedBox).contains(gx, gy)) {
                        if (level == engine.pianoSpeedSelection) {
                            engine.startGame(engine.selectedGame)
                        } else {
                            engine.selectPianoSpeed(level)
                        }
                        return true
                    }
                }
                when {
                    GameMenuOverlay.BACK_CTRL.contains(gx, gy) -> engine.cancelPianoSelection()
                    GameMenuOverlay.PREV_CTRL.contains(gx, gy) -> engine.browseGames(-1)
                    GameMenuOverlay.NEXT_CTRL.contains(gx, gy) -> engine.browseGames(1)
                    GameMenuOverlay.START_CTRL.contains(gx, gy) -> engine.startGame(engine.selectedGame)
                    else -> return false
                }
                return true
            }
            PianoSpeedLevel.entries.forEachIndexed { idx, level ->
                if (GameMenuOverlay.pianoSpeedRect(idx, speedBox).contains(gx, gy)) {
                    engine.selectPianoSpeed(level)
                    return true
                }
            }
            when {
                GameMenuOverlay.BACK_CTRL.contains(gx, gy) -> engine.cancelPianoSelection()
                GameMenuOverlay.PREV_CTRL.contains(gx, gy) || GameMenuOverlay.PIANO_PREV_CARD.contains(gx, gy) -> engine.browseGames(-1)
                GameMenuOverlay.NEXT_CTRL.contains(gx, gy) || GameMenuOverlay.PIANO_NEXT_CARD.contains(gx, gy) -> engine.browseGames(1)
                GameMenuOverlay.START_CTRL.contains(gx, gy) || GameMenuOverlay.PIANO_CENTER_CARD.contains(gx, gy) -> engine.startGame(engine.selectedGame)
                else -> return false
            }
            return true
        }
        when {
            engine.nextTrailStart?.checkpoint == true && GameMenuOverlay.RESTART_CTRL.contains(gx, gy) -> engine.restartTrailAct()
            GameMenuOverlay.DETAIL_BACK_CTRL.contains(gx, gy) -> engine.showAllGames()
            GameMenuOverlay.DETAIL_START_CTRL.contains(gx, gy) ||
                (engine.game == null && GameMenuOverlay.DETAIL_PREVIEW.contains(gx, gy)) -> engine.startGame(engine.selectedGame)
            else -> return false
        }
        return true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        watch = window?.let { DisplayWatch(it, display.refreshRate).also(DisplayWatch::start) }
        engine.attach(this)
        syncGameLayer()
    }

    override fun onDetachedFromWindow() {
        engine.detach(this)
        watch?.stop()
        watch = null
        super.onDetachedFromWindow()
    }

    override fun dispatchDraw(canvas: Canvas) {
        canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), backgroundPaint)
        if (dark) return
        val dash = (engine.game as? ObjectiveGame)?.innerGame as? TrailDashGame
        val world = trailSurface
        val worldShown = dash != null && world != null && ridingNow() && !world.failed
        // Clears a window through to the world behind it. While hidden, the background covers it.
        if (dash != null && world?.failed == false) dash.picture?.let(world::present)
        if (worldShown) super.dispatchDraw(canvas)
        val scale = min(width / GameSpace.WIDTH, height / GameSpace.HEIGHT)
        canvas.save()
        canvas.translate((width - GameSpace.WIDTH * scale) / 2f, (height - GameSpace.HEIGHT * scale) / 2f)
        canvas.scale(scale, scale)
        canvas.clipRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)

        val s = engine.settings
        val frame = engine.currentFrame
        val prox = engine.proximity
        val riding = ridingNow()
        val activePlayerLimit = if (!engine.menuVisible) {
            effectiveTrackerMaxSlots(s.maxPlayers, engine.game)
        } else {
            null
        }
        val zonePlayerCount = activePlayerLimit ?: s.maxPlayers
        val guidesEnabled = (s.showPlayerDividerLines || s.showDepthZoneGuides) && !engine.previewCapture
        val calibrationPreview = engine.menuVisible && engine.menuSuspended && guidesEnabled

        var transform: FrameTransform? = null
        if (frame != null) {
            val t = engine.transformFor(frame)
            transform = t
            if (!riding && s.showCameraPicture && (s.cameraBrightnessPercent > 0 || calibrationPreview)) {
                val effectiveBrightness = if (calibrationPreview) maxOf(s.cameraBrightnessPercent, 70) else s.cameraBrightnessPercent
                bitmapPaint.alpha = effectiveBrightness * 255 / 100
                dest.set(t.destLeft, t.destTop, t.destRight, t.destBottom)
                canvas.withSave {
                    if (t.mirror) scale(-1f, 1f, GameSpace.WIDTH / 2f, 0f)
                    if (frame.rotationDegrees == 0) {
                        drawBitmap(frame.bitmap, null, dest, bitmapPaint)
                    } else {
                        translate(dest.centerX(), dest.centerY())
                        rotate(frame.rotationDegrees.toFloat())
                        val halfW = frame.bitmap.width * t.scale / 2f
                        val halfH = frame.bitmap.height * t.scale / 2f
                        dest.set(-halfW, -halfH, halfW, halfH)
                        drawBitmap(frame.bitmap, null, dest, bitmapPaint)
                    }
                }
            }
        }

        playerMarkers.clear()
        val zoneLayout = if (guidesEnabled) {
            PlayZoneGeometry.computeLayout(s, zonePlayerCount, transform).also { layout ->
                if (frame != null && transform != null) {
                    val aspect = frame.width.toFloat() / frame.height.coerceAtLeast(1)
                    for (p in engine.players) {
                        if (activePlayerLimit == null || p.slot < activePlayerLimit) {
                            playerMarkers += PlayZoneGeometry.evaluatePlayer(p, layout, s, transform, aspect)
                        }
                    }
                }
                if (!riding) playZone.drawBaseLayer(canvas, layout, playerMarkers, calibrationMode = calibrationPreview)
            }
        } else {
            null
        }

        val drawSkeletonOverMenu = engine.menuVisible && !calibrationPreview && engine.game?.roundFinished != true
        if (transform != null && s.showSkeleton && engine.menuVisible && !drawSkeletonOverMenu) {
            drawSkeletons(canvas, transform, menuOverlay = !calibrationPreview)
        }

        if (!calibrationPreview) {
            val game = engine.game
            val rally = (game as? ObjectiveGame)?.innerGame as? JetstreamRallyGame
            val layer = rallyLayer
            if (rally != null && layer != null && !game.roundFinished) {
                layer.present(rally.frame)
                if (layer.failed) {
                    rally.drawBackup(canvas)
                } else {
                    canvas.withSave {
                        scale(GameSpace.WIDTH / JetstreamCourse.WIDTH, GameSpace.HEIGHT / JetstreamCourse.HEIGHT)
                        super.dispatchDraw(this)
                    }
                }
            }
            if (dash != null && riding && world?.failed == true) dash.drawBackup(canvas)
            game?.draw(canvas)
        }
        when {
            calibrationPreview && zoneLayout != null -> {
                val untracked = if (frame != null && transform != null) {
                    val aspect = frame.width.toFloat() / frame.height.coerceAtLeast(1)
                    PlayZoneGeometry.evaluateUntrackedPoses(frame.poses, engine.players, s, transform, aspect)
                } else {
                    emptyList()
                }
                playZone.drawCalibrationOverlay(canvas, zoneLayout, playerMarkers, untracked)
                menu.drawSettingsNotice(canvas, calibration = true)
            }
            engine.menuVisible -> {
                menu.draw(canvas, engine)
                if (frame != null && transform != null && s.showSkeleton && drawSkeletonOverMenu) {
                    drawSkeletons(canvas, transform, menuOverlay = true)
                }
                if (engine.exitTracker.isOverlayVisible) drawExitOverlay(canvas, engine)
                if (engine.proximity.state == ProximityState.WARNING) {
                    drawProximityWarningBanner(canvas, engine.proximity, zoneLayout)
                }
            }
            else -> {
                if (transform != null && s.showSkeleton && !riding) {
                    drawSkeletons(canvas, transform, menuOverlay = false)
                }
                if (prox.state == ProximityState.CLEAR) {
                    if (s.showDepthZoneGuides && zoneLayout != null) {
                        playZone.drawForegroundAlerts(canvas, zoneLayout, playerMarkers)
                    }
                } else {
                    drawProximityOverlay(canvas, prox, zoneLayout, zonePlayerCount)
                }
                if (engine.exitTracker.isOverlayVisible) drawExitOverlay(canvas, engine)
                drawRosterOverlays(canvas, engine)
            }
        }
        val idleSecs = engine.idleCloseSecondsLeft
        if (idleSecs != null && !engine.exitTracker.isOverlayVisible) {
            drawIdleCloseBanner(canvas, idleSecs)
        }
        if (!engine.simulatedInputActive) drawFallbackBadges(canvas)
        canvas.restore()
    }

    /** The game fills the screen; the camera picture and skeletons are hidden. */
    private fun ridingNow() = !engine.menuVisible && engine.game?.firstPersonRideActive == true && !engine.playerPaused &&
        engine.proximity.state == ProximityState.CLEAR && !engine.exitTracker.isOverlayVisible &&
        trailSurface?.let { it.ready || it.failed } != false

    private fun drawSkeletons(
        canvas: Canvas,
        transform: FrameTransform,
        menuOverlay: Boolean,
    ) {
        val s = engine.settings
        val inRound = !engine.menuVisible
        val roundAlpha = s.skeletonOpacityPercent * 255 / 100
        val minVis = if (menuOverlay) minOf(s.landmarkVisibility, 0.35f) else s.landmarkVisibility
        val handVis = if (menuOverlay) minOf(s.landmarkVisibility, 0.30f) else s.landmarkVisibility
        val controllerSlot = when {
            !menuOverlay -> null
            engine.gridActive -> engine.gridPointer.controller
            else -> engine.menuGestures.playerSlot
        }
        val activeGesture = when {
            !menuOverlay -> false
            engine.gridActive -> engine.gridPointer.cell != null || engine.gridPointer.scrollDirection != 0
            else -> engine.menuGestures.active != null && engine.menuGestures.active != MenuGesture.NEUTRAL
        }

        // During a live round these are the same enrolled poses the game receives, with roster slot numbers.
        for (p in engine.players) {
            val color = Palette.player(p.slot)
            val isMenuController = controllerSlot == null || p.trackId == controllerSlot
            val isNamedController = menuOverlay && controllerSlot != null && p.trackId == controllerSlot
            boneAura.color = ColorUtils.setAlphaComponent(
                color,
                when {
                    inRound -> roundAlpha / 4
                    menuOverlay && isMenuController -> 48
                    menuOverlay -> 20
                    else -> 72
                },
            )
            bone.color = ColorUtils.setAlphaComponent(
                color,
                when {
                    inRound -> roundAlpha
                    menuOverlay && isMenuController -> 150
                    menuOverlay -> 68
                    else -> 255
                },
            )
            val lm = if (menuOverlay && engine.menuGestures.active == MenuGesture.CONFIRM) {
                engine.menuGestures.confirmedPose?.takeIf { it.slot == p.slot }?.landmarks ?: p.landmarks
            } else p.landmarks
            for ((a, b) in PoseLandmarks.CONNECTIONS) {
                val la = lm.getOrNull(a) ?: continue
                val lb = lm.getOrNull(b) ?: continue
                if (la.visibility < minVis || lb.visibility < minVis) continue
                canvas.drawLine(
                    transform.mapX(la.x),
                    transform.mapY(la.y),
                    transform.mapX(lb.x),
                    transform.mapY(lb.y),
                    boneAura,
                )
                canvas.drawLine(
                    transform.mapX(la.x),
                    transform.mapY(la.y),
                    transform.mapX(lb.x),
                    transform.mapY(lb.y),
                    bone,
                )
            }
            val jointFill = ColorUtils.setAlphaComponent(
                color,
                when {
                    inRound -> roundAlpha
                    menuOverlay && isMenuController -> 165
                    menuOverlay -> 75
                    else -> 255
                },
            )
            val jointCore = ColorUtils.setAlphaComponent(
                Color.WHITE,
                when {
                    inRound -> roundAlpha
                    menuOverlay && isMenuController -> 190
                    menuOverlay -> 85
                    else -> 255
                },
            )
            for (idx in KEY_JOINTS) {
                val pt = lm.getOrNull(idx)?.takeIf { it.visibility >= minVis } ?: continue
                val jx = transform.mapX(pt.x)
                val jy = transform.mapY(pt.y)
                joint.color = jointFill
                canvas.drawCircle(jx, jy, 11f, joint)
                joint.color = jointCore
                canvas.drawCircle(jx, jy, 5f, joint)
            }
            if (menuOverlay && isMenuController) {
                val showHoldRing = activeGesture && controllerSlot == p.trackId
                for (wristIdx in WRIST_JOINTS) {
                    val pt = lm.getOrNull(wristIdx)?.takeIf { it.visibility >= handVis } ?: continue
                    val wx = transform.mapX(pt.x)
                    val wy = transform.mapY(pt.y)
                    proxStrokePaint.strokeWidth = 4f
                    proxStrokePaint.color = ColorUtils.setAlphaComponent(color, 180)
                    canvas.drawCircle(wx, wy, 22f, proxStrokePaint)
                    if (showHoldRing) {
                        proxStrokePaint.strokeWidth = 3f
                        proxStrokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, 145)
                        canvas.drawCircle(wx, wy, 28f, proxStrokePaint)
                    }
                }
            }
            val head = lm.getOrNull(PoseLandmarks.NOSE)?.takeIf { it.visibility >= minVis }
            head?.let {
                val nx = transform.mapX(it.x)
                val ny = transform.mapY(it.y)
                joint.color = ColorUtils.setAlphaComponent(
                    color,
                    when {
                        inRound -> roundAlpha / 3
                        menuOverlay && isMenuController -> 62
                        menuOverlay -> 28
                        else -> 95
                    },
                )
                canvas.drawCircle(nx, ny, 34f, joint)
                joint.color = ColorUtils.setAlphaComponent(
                    color,
                    when {
                        inRound -> roundAlpha
                        menuOverlay && isMenuController -> 142
                        menuOverlay -> 72
                        else -> 255
                    },
                )
                canvas.drawCircle(nx, ny, 22f, joint)
                if (!inRound && (engine.players.size > 1 || isNamedController)) {
                    val pillY = (ny - 44f).coerceIn(132f, GameSpace.HEIGHT - 60f)
                    val tagAlpha = when {
                        menuOverlay && isMenuController -> 215
                        menuOverlay -> 105
                        else -> 255
                    }
                    val bg = if (menuOverlay) {
                        ColorUtils.setAlphaComponent(0xFF0D182A.toInt(), if (isMenuController) 205 else 115)
                    } else 0xD80D182A.toInt()
                    val label = if (isNamedController) {
                        if (engine.players.size > 1) tr("P${p.slot + 1} · CONTROL", "${AppLocale.playerTag(p.slot)} · کنترل")
                        else tr("CONTROL", "کنترل منو")
                    } else {
                        AppLocale.playerTag(p.slot)
                    }
                    tagText.typeface = DisplayFont.uiBold
                    val halfW = maxOf(tagText.measureText(label) * 0.5f + 20f, if (isNamedController) 76f else 34f)
                    val border = ColorUtils.setAlphaComponent(if (isNamedController) 0xFFFACC15.toInt() else color, tagAlpha)
                    ArcadeArt.drawGlassPill(canvas, nx - halfW, pillY - 26f, nx + halfW, pillY + 8f, 14f, bg, border, if (isNamedController) 2.5f else 2f)
                    tagText.color = ColorUtils.setAlphaComponent(if (isNamedController) 0xFFFACC15.toInt() else color, tagAlpha)
                    canvas.drawText(label, nx, pillY, tagText)
                }
            }
            if (inRound) {
                val anchorX: Float
                val anchorY: Float
                if (head != null) {
                    anchorX = transform.mapX(head.x)
                    anchorY = transform.mapY(head.y) - 44f
                } else {
                    // The player number can follow the shoulders when the face is hidden.
                    val left = lm.getOrNull(PoseLandmarks.LEFT_SHOULDER)?.takeIf { it.visibility >= minVis } ?: continue
                    val right = lm.getOrNull(PoseLandmarks.RIGHT_SHOULDER)?.takeIf { it.visibility >= minVis } ?: continue
                    anchorX = transform.mapX((left.x + right.x) / 2f)
                    anchorY = transform.mapY((left.y + right.y) / 2f) - 100f
                }
                val x = anchorX.coerceIn(44f, GameSpace.WIDTH - 44f)
                val y = anchorY.coerceIn(132f, GameSpace.HEIGHT - 60f)
                ArcadeArt.drawGlassPill(canvas, x - 39f, y - 31f, x + 39f, y + 9f, 15f, 0xD80D182A.toInt(), color, 2.5f)
                tagText.typeface = DisplayFont.uiBold
                tagText.color = Color.WHITE
                canvas.drawText(AppLocale.playerTag(p.slot), x, y, tagText)
            }
        }
    }

    private fun drawIdleCloseBanner(canvas: Canvas, secondsLeft: Int) {
        val cx = GameSpace.WIDTH / 2f
        ArcadeArt.drawGlassPill(
            canvas,
            cx - 430f,
            988f,
            cx + 430f,
            1054f,
            26f,
            bgColor = 0xE60B1528.toInt(),
            borderColor = 0xFFF59E0B.toInt(),
            borderWidth = 3f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr(
                "Closing in ${secondsLeft}s to save battery • Tap or gesture to stay open",
                "بسته شدن در ${AppLocale.num(secondsLeft)} ثانیه برای حفظ باتری • لمس یا حرکت کنید تا باز بماند",
            ),
            cx,
            1031f,
            24f,
            0xFFFDE68A.toInt(),
            outlineWidth = 4f,
        )
    }

    private fun drawExitOverlay(canvas: Canvas, engine: GameEngine) {
        val tracker = engine.exitTracker
        val cx = GameSpace.WIDTH / 2f
        val cy = 340f
        ArcadeArt.drawGlassPill(
            canvas,
            cx - 310f,
            cy - 135f,
            cx + 310f,
            cy + 145f,
            38f,
            bgColor = 0xE60B1528.toInt(),
            borderColor = 0xFFFFB703.toInt(),
            borderWidth = 4f,
        )
        ArcadeArt.drawArcRing(
            canvas,
            cx,
            cy - 28f,
            radius = 54f,
            thickness = 12f,
            progress = tracker.progress,
            bgColor = 0x44FFFFFF,
            fgColor = 0xFFFFD166.toInt(),
        )
        ArcadeArt.drawOutlinedText(canvas, "X", cx, cy - 12f, 40f, 0xFFFFD166.toInt(), outlineWidth = 4f)
        val title = when {
            engine.menuVisible -> tr("BACK TO GAMES...", "بازگشت به بازی‌ها...")
            engine.game?.kind == GameKind.RETRO_SONIC -> tr("BACK TO SEGA GAMES...", "بازگشت به بازی‌های سگا...")
            else -> tr("EXITING TO GAMES...", "خروج به فهرست بازی‌ها...")
        }
        ArcadeArt.drawOutlinedText(canvas, title, cx, cy + 72f, 38f, Color.WHITE, outlineWidth = 5f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Keep arms crossed • Lower hands to cancel", "دست‌ها را ضربدری نگه دارید • برای لغو دست‌ها را پایین بیاورید"),
            cx,
            cy + 114f,
            23f,
            0xFFB8D4F5.toInt(),
            outlineWidth = 3f,
        )
    }

    private fun drawProximityOverlay(
        canvas: Canvas,
        prox: ProximitySnapshot,
        zoneLayout: PlayZoneLayout?,
        zonePlayerCount: Int,
    ) {
        when (prox.state) {
            ProximityState.WARNING -> drawProximityWarningBanner(canvas, prox, zoneLayout)
            ProximityState.PAUSED -> drawProximityPausedOverlay(canvas, prox, zonePlayerCount)
            ProximityState.RESUMING -> drawProximityResumingOverlay(canvas, prox)
            ProximityState.CLEAR -> Unit
        }
    }

    private fun drawProximityWarningBanner(
        canvas: Canvas,
        prox: ProximitySnapshot,
        zoneLayout: PlayZoneLayout?,
    ) {
        val cx = GameSpace.WIDTH / 2f
        val cy = (zoneLayout?.nearLineY?.minus(76f) ?: 820f).coerceIn(720f, 940f)
        val halfW = 305f
        val pulse = 0.5f + 0.5f * sin((SystemClock.uptimeMillis() % 800L) / 800f * (2f * PI.toFloat()))
        val borderColor = ColorUtils.setAlphaComponent(0xFFFB7185.toInt(), (180 + pulse * 75).toInt())
        ArcadeArt.drawGlassPill(canvas, cx - halfW, cy - 30f, cx + halfW, cy + 32f, 22f, 0xEC3B0C18.toInt(), borderColor, 3.5f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("⚠ TOO CLOSE TO TV — STEP BACK!", "⚠ خیلی به تلویزیون نزدیک هستید — عقب بروید!"),
            cx, cy + 8f, 27f, 0xFFFFE4E6.toInt(), outlineWidth = 4f,
        )
        if (prox.progress > 0f) {
            val barL = cx - halfW + 24f
            val barR = cx + halfW - 24f
            proxFillPaint.color = 0x55000000
            proxRect.set(barL, cy + 19f, barR, cy + 25f)
            canvas.drawRoundRect(proxRect, 3f, 3f, proxFillPaint)
            proxFillPaint.color = 0xFFFB7185.toInt()
            proxRect.set(barL, cy + 19f, barL + (barR - barL) * prox.progress.coerceIn(0f, 1f), cy + 25f)
            canvas.drawRoundRect(proxRect, 3f, 3f, proxFillPaint)
        }
    }

    private fun drawProximityPausedOverlay(
        canvas: Canvas,
        prox: ProximitySnapshot,
        zonePlayerCount: Int,
    ) {
        val pulse = 0.5f + 0.5f * sin((SystemClock.uptimeMillis() % 900L) / 900f * (2f * PI.toFloat()))
        proxFillPaint.color = 0x920A0E1C.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, proxFillPaint)

        proxStrokePaint.strokeWidth = 14f
        proxStrokePaint.color = ColorUtils.setAlphaComponent(0xFFFB7185.toInt(), (140 + pulse * 105).toInt())
        proxRect.set(7f, 7f, GameSpace.WIDTH - 7f, GameSpace.HEIGHT - 7f)
        canvas.drawRect(proxRect, proxStrokePaint)

        val cx = GameSpace.WIDTH / 2f
        val borderCol = ColorUtils.setAlphaComponent(0xFFFB7185.toInt(), (210 + pulse * 45).toInt())
        ArcadeArt.drawGlassPill(canvas, 400f, 96f, 1520f, 636f, 40f, 0xEE1A0B14.toInt(), borderCol, 5f)
        ArcadeArt.drawGlassPill(canvas, cx - 250f, 118f, cx + 250f, 162f, 22f, 0xFF3F1221.toInt(), 0xFFFDA4AF.toInt(), 2.5f)
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("EYE PROTECTION  •  GAME PAUSED", "محافظت از چشم  •  بازی متوقف شد"),
            cx, 149f, 24f, 0xFFFFE4E6.toInt(), outlineWidth = 3f,
        )

        // Shield + Eye icon
        val iconCy = 236f
        ArcadeArt.drawShield(canvas, cx, iconCy, 54f, 0xFF7F1D1D.toInt(), 0xFFFFB4C0.toInt())
        proxPath.rewind()
        proxPath.moveTo(cx - 28f, iconCy - 4f)
        proxPath.cubicTo(cx - 12f, iconCy - 22f, cx + 12f, iconCy - 22f, cx + 28f, iconCy - 4f)
        proxPath.cubicTo(cx + 12f, iconCy + 14f, cx - 12f, iconCy + 14f, cx - 28f, iconCy - 4f)
        proxPath.close()
        proxFillPaint.color = Color.WHITE
        canvas.drawPath(proxPath, proxFillPaint)
        proxFillPaint.color = 0xFF1E3A8A.toInt()
        canvas.drawCircle(cx, iconCy - 4f, 9f, proxFillPaint)
        proxFillPaint.color = Color.WHITE
        canvas.drawCircle(cx + 3f, iconCy - 7f, 3f, proxFillPaint)

        // Animated downward step-back chevrons beside shield
        val chevShift = pulse * 10f
        proxStrokePaint.strokeWidth = 5f
        proxStrokePaint.color = 0xFFFDE047.toInt()
        for (side in -1..1 step 2) {
            val sx = cx + side * 96f
            for (row in 0..1) {
                val sy = iconCy - 10f + row * 18f + chevShift
                canvas.drawLine(sx - 16f, sy - 8f, sx, sy + 6f, proxStrokePaint)
                canvas.drawLine(sx, sy + 6f, sx + 16f, sy - 8f, proxStrokePaint)
            }
        }

        ArcadeArt.drawOutlinedText(canvas, tr("TOO CLOSE TO THE TV!", "خیلی به تلویزیون نزدیکید!"), cx, 356f, 64f, 0xFFFFE4E6.toInt(), outlineWidth = 8f)
        val whoMsg = when {
            prox.tooCloseSlots.size == 1 && zonePlayerCount > 1 ->
                tr(
                    "Player ${prox.tooCloseSlots[0] + 1}: take 2 steps back to protect your eyes!",
                    "${AppLocale.playerLabel(prox.tooCloseSlots[0])}: برای محافظت از چشم ۲ قدم عقب برو!",
                )
            prox.tooCloseSlots.size > 1 ->
                tr(
                    "Players ${prox.tooCloseSlots.joinToString(" & ") { "P${it + 1}" }}: take 2 steps back to protect your eyes!",
                    "بازیکنان ${prox.tooCloseSlots.joinToString(" و ") { AppLocale.playerTag(it) }}: برای محافظت از چشم ۲ قدم عقب بروید!",
                )
            else ->
                tr("Take 2 steps back to protect your eyes!", "برای محافظت از چشم‌ها ۲ قدم عقب بروید!")
        }
        ArcadeArt.drawOutlinedText(canvas, whoMsg, cx, 412f, 31f, 0xFFFDA4AF.toInt(), outlineWidth = 4f)

        // Live distance meter bar: left 64% green safe zone, right 36% red danger zone
        val barL = 500f
        val barR = 1420f
        val barW = barR - barL
        val barT = 486f
        val barB = 528f
        val safeFraction = 0.64f
        val threshX = barL + barW * safeFraction

        ArcadeArt.drawOutlinedText(canvas, tr("SAFE ZONE", "فاصله امن"), (barL + threshX) * 0.5f, barT - 12f, 20f, 0xFF86EFAC.toInt(), outlineWidth = 3f)
        ArcadeArt.drawOutlinedText(canvas, tr("TOO CLOSE", "خیلی نزدیک"), (threshX + barR) * 0.5f, barT - 12f, 20f, 0xFFFDA4AF.toInt(), outlineWidth = 3f)

        proxFillPaint.color = 0xAA14532D.toInt()
        proxRect.set(barL, barT, threshX, barB)
        canvas.drawRect(proxRect, proxFillPaint)

        proxFillPaint.color = 0xAA7F1D1D.toInt()
        proxRect.set(threshX, barT, barR, barB)
        canvas.drawRect(proxRect, proxFillPaint)

        proxStrokePaint.strokeWidth = 3f
        proxStrokePaint.color = 0xCC94A3B8.toInt()
        proxRect.set(barL, barT, barR, barB)
        canvas.drawRoundRect(proxRect, 14f, 14f, proxStrokePaint)

        proxStrokePaint.strokeWidth = 4.5f
        proxStrokePaint.color = Color.WHITE
        canvas.drawLine(threshX, barT - 5f, threshX, barB + 5f, proxStrokePaint)

        val normPos = if (prox.closestRatio <= 1f) {
            ((prox.closestRatio - 0.4f) / 0.6f).coerceIn(0f, 1f) * safeFraction
        } else {
            safeFraction + ((prox.closestRatio - 1f) / 0.5f).coerceIn(0f, 1f) * (1f - safeFraction)
        }
        val dotX = barL + barW * normPos.coerceIn(0.03f, 0.97f)
        val dotY = (barT + barB) * 0.5f
        proxFillPaint.color = Color.WHITE
        canvas.drawCircle(dotX, dotY, 17f, proxFillPaint)
        proxFillPaint.color = if (prox.closestRatio <= ProximityGuard.RESUME_HYSTERESIS_RATIO) 0xFF4ADE80.toInt() else 0xFFFB7185.toInt()
        canvas.drawCircle(dotX, dotY, 12f, proxFillPaint)

        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Game resumes automatically as soon as you step back", "به‌محض عقب رفتن، بازی به‌طور خودکار ادامه می‌یابد"),
            cx,
            594f,
            27f,
            0xFFE2E8F0.toInt(),
            outlineWidth = 4f,
        )
    }

    private fun drawProximityResumingOverlay(canvas: Canvas, prox: ProximitySnapshot) {
        proxFillPaint.color = 0x66061A14.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, proxFillPaint)

        val cx = GameSpace.WIDTH / 2f
        ArcadeArt.drawGlassPill(canvas, 510f, 180f, 1410f, 580f, 40f, 0xEE09221A.toInt(), 0xFF4ADE80.toInt(), 5f)
        ArcadeArt.drawArcRing(canvas, cx, 305f, 64f, 13f, prox.progress, 0x44FFFFFF, 0xFF4ADE80.toInt())
        ArcadeArt.drawOutlinedText(canvas, "${prox.resumeSecondsLeft}", cx, 327f, 64f, 0xFF4ADE80.toInt(), outlineWidth = 6f)
        ArcadeArt.drawOutlinedText(canvas, tr("SAFE DISTANCE! ✓", "فاصله امن شد! ✓"), cx, 444f, 56f, 0xFF7BF1A8.toInt(), outlineWidth = 7f)
        ArcadeArt.drawOutlinedText(canvas, tr("Great job! Resuming game...", "آفرین! بازی ادامه می‌یابد..."), cx, 504f, 30f, Color.WHITE, outlineWidth = 4f)
    }

    private fun drawRosterOverlays(canvas: Canvas, engine: GameEngine) {
        if (!engine.usesLiveRoster) return
        val roster = engine.roster

        if (roster.waitingForFirstPlayer) {
            val cx = GameSpace.WIDTH / 2f
            val subtitle = if (roster.maxGameSlots <= 1) {
                tr("Hold one hand up to start as Player 1", "یک دست را بالا نگه دارید تا به‌عنوان بازیکن ۱ شروع کنید")
            } else {
                tr(
                    "Hold one hand up to start as Player 1 • Up to ${roster.maxGameSlots} players can join by raising a hand",
                    "یک دست را بالا نگه دارید تا بازیکن ۱ شروع کند • تا ${AppLocale.num(roster.maxGameSlots)} بازیکن می‌توانند با بالا بردن دست بپیوندند",
                )
            }
            ArcadeArt.drawGlassPill(canvas, 280f, 325f, 1640f, 705f, 44f, 0xE6101C32.toInt(), 0xFF38BDF8.toInt(), 4f)
            ArcadeArt.drawOutlinedText(canvas, tr("PLAYER 1: RAISE ONE HAND", "بازیکن ۱: یک دست را بالا ببر!"), cx, 470f, 76f, Color.WHITE, outlineWidth = 7f)
            ArcadeArt.drawOutlinedText(
                canvas,
                subtitle,
                cx,
                575f,
                31f,
                0xFFBAE6FD.toInt(),
                outlineWidth = 4f,
            )
        }

        val missing = roster.missingSlots
        // On a split screen the view of a missing player asks them back.
        val trailDash = (engine.game as? ObjectiveGame)?.innerGame as? TrailDashGame
        val unanswered = missing.filterNot { slot -> trailDash?.hasView(slot) == true }
        if (roster.pausedForMissingPlayers && !engine.proximity.isGamePaused && !engine.exitTracker.isOverlayVisible) {
            canvas.drawColor(0x88060B16.toInt())
            val cx = GameSpace.WIDTH / 2f
            val pausedSlots = roster.pausedSlots.ifEmpty { missing }
            val names = pausedSlots.joinToString(tr(" & ", " و ")) { AppLocale.playerTag(it) }.ifEmpty { tr("Player", "بازیکن") }
            ArcadeArt.drawGlassPill(canvas, 310f, 300f, 1610f, 745f, 44f, 0xEC101C32.toInt(), 0xFFFFD166.toInt(), 4.5f)
            ArcadeArt.drawOutlinedText(canvas, tr("GAME PAUSED", "بازی متوقف شد"), cx, 425f, 82f, 0xFFFFD166.toInt(), outlineWidth = 8f)
            ArcadeArt.drawOutlinedText(canvas, tr("Lost tracking for $names", "ردیابی $names قطع شد"), cx, 515f, 40f, Color.WHITE, outlineWidth = 4.5f)
            ArcadeArt.drawOutlinedText(
                canvas,
                tr("Face the camera & raise one hand to continue", "رو به دوربین بایستید و یک دست را بالا ببرید"),
                cx,
                605f,
                38f,
                0xFFBAE6FD.toInt(),
                outlineWidth = 4.5f,
            )
            ArcadeArt.drawOutlinedText(
                canvas,
                tr("Your score, lives & timer are saved", "امتیاز، قلب‌ها و زمان شما ذخیره شده‌اند"),
                cx,
                682f,
                28f,
                0xFF94A3B8.toInt(),
                outlineWidth = 3f,
            )
        } else if (unanswered.isNotEmpty() && !engine.proximity.isGamePaused && !engine.exitTracker.isOverlayVisible) {
            val cx = GameSpace.WIDTH / 2f
            val names = unanswered.joinToString(tr(" & ", " و ")) { AppLocale.playerTag(it) }
            val msg = if (roster.hasActivePlayers) {
                tr("$names untracked · Raise one hand to rejoin", "$names خارج از کادر · برای بازگشت دست را بالا ببر")
            } else {
                tr("Waiting for $names · Face the camera", "در انتظار $names · رو به دوربین بایست")
            }
            ArcadeArt.drawGlassPill(canvas, cx - 390f, 254f, cx + 390f, 310f, 22f, 0xE80D182A.toInt(), 0xFF38BDF8.toInt(), 3f)
            ArcadeArt.drawOutlinedText(canvas, msg, cx, 291f, 27f, Color.WHITE, outlineWidth = 3f)
        }

        for (cand in roster.joinCandidates) {
            val pColor = Palette.player(cand.targetSlot)
            val rx = cand.headX.coerceIn(190f, GameSpace.WIDTH - 190f)
            val ry = (cand.headY - 82f).coerceIn(130f, GameSpace.HEIGHT - 160f)
            val tag = AppLocale.playerTag(cand.targetSlot)
            val label = when {
                cand.isResume -> tr("RESUMING $tag...", "ادامه $tag...")
                cand.isReclaim -> tr("REJOINING $tag...", "بازگشت $tag...")
                else -> tr("JOINING $tag...", "ورود $tag...")
            }
            ArcadeArt.drawGlassPill(canvas, rx - 175f, ry - 64f, rx + 175f, ry + 78f, 28f, 0xE80D182A.toInt(), pColor, 3.5f)
            ArcadeArt.drawArcRing(canvas, rx, ry - 12f, 36f, 9f, cand.progress, 0x44FFFFFF, pColor)
            ArcadeArt.drawOutlinedText(canvas, tag, rx, ry - 1f, 26f, Color.WHITE, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(canvas, label, rx, ry + 56f, 25f, pColor, outlineWidth = 3.5f)
        }

        val nextSlot = roster.nextOpenSlot
        if (roster.hasActivePlayers && nextSlot != null && roster.hasUnenrolledSpectator &&
            roster.joinCandidates.isEmpty() && !engine.exitTracker.isOverlayVisible
        ) {
            ArcadeArt.drawGlassPill(canvas, 1320f, 996f, 1894f, 1056f, 22f, 0xD80D182A.toInt(), Palette.player(nextSlot), 2.5f)
            ArcadeArt.drawOutlinedText(
                canvas,
                tr("✋ Raise hand to join as P${nextSlot + 1}", "✋ برای ورود به‌عنوان ${AppLocale.playerTag(nextSlot)} دست را بالا ببر"),
                1607f,
                1036f,
                25f,
                Color.WHITE,
                outlineWidth = 3.5f,
            )
        }

        val toast = engine.rosterToastText
        val toastMs = engine.rosterToastMs
        if (toast != null && toastMs > 0L) {
            val alpha = ((toastMs / 450f).coerceIn(0f, 1f) * 255f).toInt()
            val cx = GameSpace.WIDTH / 2f
            ArcadeArt.drawGlassPill(
                canvas,
                cx - 255f,
                186f,
                cx + 255f,
                242f,
                24f,
                ColorUtils.setAlphaComponent(0xFF0E1D38.toInt(), (alpha * 228) / 255),
                ColorUtils.setAlphaComponent(engine.rosterToastColor, alpha),
                3f,
            )
            ArcadeArt.drawOutlinedText(
                canvas,
                toast,
                cx,
                223f,
                28f,
                ColorUtils.setAlphaComponent(engine.rosterToastColor, alpha),
                outlineWidth = 4f,
            )
        }
    }

    /** Degraded modes are always visible on the play screen, not only on the phone. */
    private fun drawFallbackBadges(canvas: Canvas) {
        val fallbacks = engine.notices.items.value.filter { it.fallback || it.level == NoticeLevel.ERROR }
        badge.typeface = DisplayFont.uiBold
        fallbacks.take(3).forEachIndexed { i, n ->
            canvas.drawText("⚠ ${AppLocale.digits(n.message)}", 24f, GameSpace.HEIGHT - 24f - i * 40f, badge)
        }
    }

    private companion object {
        /** The phone shows a small copy while the TV has the game. */
        const val PREVIEW_HZ = 60
        const val PREVIEW_LINES = 540
        val WRIST_JOINTS = intArrayOf(PoseLandmarks.LEFT_WRIST, PoseLandmarks.RIGHT_WRIST)
        val KEY_JOINTS = intArrayOf(
            PoseLandmarks.LEFT_SHOULDER, PoseLandmarks.RIGHT_SHOULDER,
            PoseLandmarks.LEFT_ELBOW, PoseLandmarks.RIGHT_ELBOW,
            PoseLandmarks.LEFT_WRIST, PoseLandmarks.RIGHT_WRIST,
            PoseLandmarks.LEFT_HIP, PoseLandmarks.RIGHT_HIP,
            PoseLandmarks.LEFT_KNEE, PoseLandmarks.RIGHT_KNEE,
            PoseLandmarks.LEFT_ANKLE, PoseLandmarks.RIGHT_ANKLE,
        )
    }
}
