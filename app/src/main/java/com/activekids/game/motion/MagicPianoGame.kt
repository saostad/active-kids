package com.activekids.game.motion

import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Canvas
import com.activekids.ActiveKidsApp
import com.activekids.R
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.ExternalTrackSync
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import com.activekids.settings.LimbInputMode
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack
import kotlin.math.PI
import kotlin.math.sin

internal class MagicPianoGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val track: PianoTrack = PianoTrack.fromBuiltIn(settings.pianoSong),
    private val speedLevel: PianoSpeedLevel = settings.pianoSpeedLevel,
    roundDurationMs: Long = settings.roundSeconds * 1000L,
    context: Context? = null,
    private val mirrorKeys: Boolean = false,
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound, roundDurationMs) {
    override val kind = GameKind.MAGIC_PIANO
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption: String
        get() = if (mirrorKeys) tr("Mirror keys · Follow the falling notes", "جای کلیدها آینه‌ای است. نت‌ها را دنبال کن")
        else if (logic.echoEnabled) tr("Listen, then play the same keys", "گوش کن، بعد همان کلیدها را بزن") else tr(
            "${track.title} · ${speedLevel.label} — Tap the falling piano tiles!",
            "${track.title} · ${speedLevel.label} — کاشی‌های پیانو را به موقع بزن!",
        )

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val theme = MagicPianoLibrary.themeFor(track)
    private val logic = MagicPianoLogic(track, speedLevel, playerCount, roundDurationMs, settings.pianoWindowMs, settings.mechanics.pianoEchoNotes, mirrorKeys)
    private val stage = SeeThroughStage(
        opacityPercent = settings.sceneryOpacityPercent,
        tint = theme.washTint,
        topAlpha = 0x52,
        bottomAlpha = 0x86,
        edgeAlpha = 0x7A,
        edgeWidth = 260f,
    )
    private val handTrails = LimbTrails(playerCount, LimbInputMode.HANDS_ONLY, maxPoints = 10)

    private var hasStartedPlay = false
    private var missingMs = 0L
    private var bannerText: String? = null
    private var bannerColor: Int = 0xFFFFE066.toInt()
    private var bannerUntilMs: Long = 0L
    private val app = context?.applicationContext as? ActiveKidsApp
    private val concert = context?.let {
        BitmapFactory.decodeResource(it.resources, R.drawable.piano_concert) ?: null.also { _ ->
            (it.applicationContext as? ActiveKidsApp)?.notices?.fallback("piano-concert",
                tr("Concert scenery missing. Reinstall to restore it.", "تصویر صحنهٔ کنسرت در دسترس نیست. برنامه را دوباره نصب کنید."),
                "piano", "Load concert", "missing artwork", "gradient sky")
        }
    }
    private val sceneryPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = stage.sceneryAlpha }
    private val highlights = intArrayOf(0xFF54D8FB.toInt(), 0xFFBE9AFF.toInt(), 0xFFFF9389.toInt(), 0xFFFFD46B.toInt())
    private fun hue(lane: Int) = logic.owner(lane)?.let(Palette::player) ?: highlights[lane]
    private val ivory = LinearGradient(0f, MagicPianoLogic.HIT_LINE_Y, 0f, MagicPianoLogic.KEY_BOTTOM_Y,
        intArrayOf(0xFF8898B9.toInt(), 0xFFFCFAF6.toInt(), 0xFFCCD7EC.toInt()), floatArrayOf(0f, .33f, 1f), Shader.TileMode.CLAMP)
    private val keyShade = LinearGradient(0f, MagicPianoLogic.HIT_LINE_Y, 0f, MagicPianoLogic.HIT_LINE_Y + 82f,
        0xFF10101F.toInt(), 0xFF364269.toInt(), Shader.TileMode.CLAMP)
    private val beatLength = 60_000f / (track.baseBpm * if (track.hasAudioTrack) speedLevel.audioSpeed else speedLevel.speedMultiplier)
    private val beatPulse: Float
        get() {
            val beat = logic.timeMs - (logic.chart.firstOrNull()?.arriveMs ?: 0L)
            val phase = ((beat % beatLength + beatLength) % beatLength) / beatLength
            return (1f - phase) * (1f - phase)
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val rect = RectF()
    private val path = Path()

    private val skyShader = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        theme.skyTop, theme.skyBottom, Shader.TileMode.CLAMP,
    )
    private val boardBackdropShader = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        0x360C0818, 0x620C0818, Shader.TileMode.CLAMP,
    )
    private val feverTileShader = LinearGradient(
        0f, 0f, 0f, MagicPianoLogic.BASE_TILE_HEIGHT,
        0xFFFFF3B0.toInt(), 0xFFF59E0B.toInt(), Shader.TileMode.CLAMP,
    )
    private val normalTileShader = LinearGradient(
        0f, 0f, 0f, MagicPianoLogic.BASE_TILE_HEIGHT,
        theme.tileTop, theme.tileBottom, Shader.TileMode.CLAMP,
    )
    private val holdFillShader = LinearGradient(
        0f, 0f, 0f, MagicPianoLogic.MAX_HOLD_HEIGHT,
        0xFFFFF7D6.toInt(), 0xFF38BDF8.toInt(), Shader.TileMode.CLAMP,
    )

    private val displayTitle: String
        get() = "♪ " + track.title.let { if (AppLocale.isPersian) it else it.uppercase() }
            .let { if (it.length > 18) it.take(17) + "…" else it }
    private val displayArtist: String
        get() = track.artist.let { if (it.length > 22) it.take(21) + "…" else it }
    private val speedLabelDisplay: String
        get() = speedLevel.label.let { if (AppLocale.isPersian) it else it.uppercase() }
    init {
        val filePath = track.audioFilePath
        val assetPath = track.audioAssetPath
        if (filePath != null) {
            sound.preloadFileTrack(filePath)
        } else if (assetPath != null) {
            sound.preloadAssetTrack(assetPath)
        }
    }

    override val objective get() = logic.notesPlayed
    internal fun noteTarget(requested: Int) = logic.noteTarget(requested)
    override val mistakes get() = logic.mistakes
    override val streak get() = logic.streak
    override val feverActive get() = logic.isFeverActive
    override val statusBadge: String get() = "${track.title} · ${speedLevel.shortLabel}"

    internal val activeTilesForSim: List<PianoTile> get() = logic.tiles
    internal fun msUntil(tile: PianoTile): Long = tile.arriveMs - logic.timeMs

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!hasStartedPlay) {
            if (poses.isEmpty()) return false
            missingMs = 0L
            return true
        }
        return if (poses.isNotEmpty()) {
            missingMs = 0L
            true
        } else {
            missingMs += dtMs
            val stillReady = missingMs < latestSettings.playerLossToleranceMs
            if (!stillReady && track.hasAudioTrack) {
                sound.pauseExternalTrack()
            }
            stillReady
        }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        handTrails.update(poses)

        val lead = if (app?.engine?.onTv == true) latestSettings.pianoTvLeadMs else latestSettings.pianoScreenLeadMs
        val expectedVisualTrackPosMs = logic.accompanimentPosition(lead)
        val filePath = track.audioFilePath
        val assetPath = track.audioAssetPath
        val liveAudioPosMs = when {
            filePath != null -> sound.syncFileTrack(filePath, expectedVisualTrackPosMs, speedLevel.audioSpeed, loopStartMs = track.audioStartOffsetMs)
            assetPath != null -> sound.syncAssetTrack(assetPath, expectedVisualTrackPosMs, speedLevel.audioSpeed)
            else -> null
        }

        val logicDtMs = ExternalTrackSync.nudgeVisualDt(
            dtMs = dtMs,
            visualTrackPosMs = expectedVisualTrackPosMs,
            audioTrackPosMs = liveAudioPosMs,
            audioSpeed = speedLevel.audioSpeed,
        )
        val gained = logic.advance(logicDtMs, poses)
        var anyScored = false
        for (i in 0 until playerCount) {
            if (gained[i] > 0) {
                scores[i] += gained[i]
                anyScored = true
            }
        }

        handleEvents()
        return anyScored
    }

    private fun handleEvents() {
        var tap = false
        var miss = false
        for (ev in logic.events) {
            when (ev.type) {
                MagicPianoEventType.CALL_NOTE -> {
                    if (track.hasAudioTrack) {
                        if (!tap) cue(SoundFx.Sfx.PIANO_TAP)
                        tap = true
                    } else if (latestSettings.soundOn || latestSettings.musicOn) {
                        sound.playPianoNote(ev.midiNote, ev.durationMs, ev.harmonyMidi)
                    }
                }
                MagicPianoEventType.TILE_HIT -> {
                    if (track.hasAudioTrack) {
                        if (!tap) cue(SoundFx.Sfx.PIANO_TAP)
                        tap = true
                    } else if (latestSettings.soundOn || latestSettings.musicOn) {
                        sound.playPianoNote(ev.midiNote, ev.durationMs, ev.harmonyMidi)
                    }
                    val grade = ev.grade ?: PianoHitGrade.GOOD
                    val burstColor = if (logic.isFeverActive) 0xFFFFE066.toInt() else grade.color
                    fx.burst(ev.x, ev.y, ParticleStyle.RING, 1, burstColor, 0f, 76f, 320L)
                    fx.burst(ev.x, ev.y, ParticleStyle.NOTE, if (grade == PianoHitGrade.PERFECT) 6 else 4, burstColor, 260f, 18f, 520L)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 7, Color.WHITE, 300f, 11f, 400L)
                    val label = if (logic.isFeverActive) tr("${grade.label} ×2", "${grade.label} ×۲") else grade.label
                    fx.popup(label, ev.x, (ev.y - 129f).coerceIn(270f, 640f), burstColor,
                        if (grade == PianoHitGrade.PERFECT) 40f else 35f, 410L)
                }
                MagicPianoEventType.HOLD_COMPLETE -> {
                    cue(SoundFx.Sfx.SPARKLE)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 12, 0xFFFFE066.toInt(), 340f, 14f, 520L)
                    fx.popup("+${AppLocale.num(ev.points)}", ev.x, ev.y - 30f, 0xFF7DD3FC.toInt(), 42f, 470L)
                }
                MagicPianoEventType.TILE_MISSED -> {
                    if (!miss) cue(SoundFx.Sfx.PIANO_MISS)
                    miss = true
                    fx.popup(tr("MISS", "جا ماند!"), ev.x, MagicPianoLogic.HIT_LINE_Y - 26f, 0xFFFB7185.toInt(), 40f, 600L)
                }
                MagicPianoEventType.FEVER_STARTED -> {
                    cue(SoundFx.Sfx.FEVER)
                    bannerText = tr("★ MAGIC FEVER ×2! ★", "★ هیجان جادویی ×۲! ★")
                    bannerColor = 0xFFFFE066.toInt()
                    bannerUntilMs = playTimeMs + 1_900L
                }
                MagicPianoEventType.LAP_UP -> {
                    cue(SoundFx.Sfx.POWERUP)
                    bannerText = tr("SPEED UP!  •  LAP ${ev.lap}", "سرعت بیشتر!  •  دور ${AppLocale.num(ev.lap)}")
                    bannerColor = 0xFF7DD3FC.toInt()
                    bannerUntilMs = playTimeMs + 2_200L
                }
            }
        }
    }

    override fun drawPlay(canvas: Canvas) {
        drawBackdrop(canvas)
        drawPianoHighway(canvas)
        drawLaneTelegraphs(canvas)
        drawTiles(canvas)
        drawHitLineAndKeys(canvas)
        handTrails.draw(canvas, if (logic.isFeverActive) 0xFFFEF08A.toInt() else Color.WHITE)
        drawSideCards(canvas)
        drawBannerAndHowTo(canvas)
    }

    private fun drawBackdrop(canvas: Canvas) {
        val alpha = stage.sceneryAlpha
        rect.set(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
        val scene = chapterBackdrop ?: concert
        if (scene != null) {
            canvas.drawBitmap(scene, null, rect, sceneryPaint)
        } else {
            paint.shader = skyShader
            paint.alpha = alpha
            canvas.drawRect(rect, paint)
            paint.shader = null
            paint.alpha = 255
        }
        val pulse = beatPulse
        for (side in 0..1) {
            val origin = if (side == 0) 395f else 1525f
            val sweep = sin(logic.timeMs * .001f + side * PI.toFloat()) * 205f
            val x = origin + sweep
            path.rewind()
            path.moveTo(origin, 0f)
            path.lineTo(x - 185f, 870f)
            path.lineTo(x + 185f, 870f)
            path.close()
            val colour = if (logic.isFeverActive) 0xFFFFE099.toInt() else highlights[side]
            paint.color = ColorUtils.setAlphaComponent(colour, (alpha * (.055f + .18f * pulse)).toInt())
            canvas.drawPath(path, paint)
            canvas.drawOval(x - 185f, 837f, x + 185f, 903f, paint)
        }
        stage.shade(canvas)
    }

    private fun drawPianoHighway(canvas: Canvas) {
        val left = MagicPianoLogic.BOARD_LEFT
        val right = MagicPianoLogic.BOARD_RIGHT

        // Subtle darkened center playfield for contrast
        paint.shader = boardBackdropShader
        canvas.drawRect(left, 0f, right, GameSpace.HEIGHT, paint)
        paint.shader = null

        // Active lane hover & hit flash columns
        for (lane in 0 until MagicPianoLogic.LANE_COUNT) {
            val l = MagicPianoLogic.laneLeftX(lane)
            val r = l + MagicPianoLogic.LANE_WIDTH
            val colour = hue(lane)
            paint.color = ColorUtils.setAlphaComponent(colour, 21)
            canvas.drawRect(l, 0f, r, MagicPianoLogic.HIT_LINE_Y, paint)
            if (logic.laneHovered[lane]) {
                val slot = logic.laneHoverSlot[lane].coerceAtLeast(0)
                val hoverCol = Palette.player(slot)
                paint.color = ColorUtils.setAlphaComponent(hoverCol, 38)
                canvas.drawRect(l, 0f, r, MagicPianoLogic.KEY_BOTTOM_Y, paint)
            }
            val flash = logic.laneFlashMs[lane]
            if (flash > 0L) {
                val frac = (flash / 230f).coerceIn(0f, 1f)
                val col = if (logic.laneFlashMiss[lane]) 0xFFFB7185.toInt() else theme.laneGlow
                paint.color = ColorUtils.setAlphaComponent(col, (frac * 95f).toInt())
                canvas.drawRect(l, 0f, r, MagicPianoLogic.KEY_BOTTOM_Y, paint)
            }
        }

        // Crisp vertical lane dividers (white translucent rails like Magic Tiles)
        val feverBorder = logic.isFeverActive
        val railColor = if (feverBorder) 0xCCFFE066.toInt() else 0x88FFFFFF.toInt()
        strokePaint.color = railColor
        strokePaint.strokeWidth = 3f
        for (i in 1 until MagicPianoLogic.LANE_COUNT) {
            val x = MagicPianoLogic.BOARD_LEFT + i * MagicPianoLogic.LANE_WIDTH
            canvas.drawLine(x, 0f, x, MagicPianoLogic.KEY_BOTTOM_Y, strokePaint)
        }

        // Glowing outer board rails
        strokePaint.color = if (feverBorder) 0xFFFFD166.toInt() else ColorUtils.setAlphaComponent(theme.laneGlow, 215)
        strokePaint.strokeWidth = if (feverBorder) 6f else 4f
        canvas.drawLine(left, 0f, left, GameSpace.HEIGHT, strokePaint)
        canvas.drawLine(right, 0f, right, GameSpace.HEIGHT, strokePaint)
    }

    private fun drawLaneTelegraphs(canvas: Canvas) {
        for (tile in logic.tiles) {
            if (!logic.isTelegraphing(tile)) continue
            val cx = MagicPianoLogic.laneCenterX(tile.lane)
            val pulse = 0.6f + 0.4f * sin(playTimeMs * 0.02f)
            val col = if (logic.isFeverActive) 0xFFFFE066.toInt() else theme.tileTop
            val alpha = (pulse * 225f).toInt().coerceIn(80, 230)
            paint.color = ColorUtils.setAlphaComponent(col, alpha)
            path.rewind()
            path.moveTo(cx, 54f)
            path.lineTo(cx - 26f, 20f)
            path.lineTo(cx + 26f, 20f)
            path.close()
            canvas.drawPath(path, paint)
            strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, alpha)
            strokePaint.strokeWidth = 3f
            canvas.drawPath(path, strokePaint)
        }
    }

    private fun drawTiles(canvas: Canvas) {
        val corner = 26f
        for (tile in logic.tiles) {
            val top = if (tile.state == PianoTileState.HOLDING)
                MagicPianoLogic.HIT_LINE_Y + 52f - MagicPianoLogic.BASE_TILE_HEIGHT -
                    (logic.tileHeight(tile) - MagicPianoLogic.BASE_TILE_HEIGHT) * (1f - tile.holdProgress)
            else logic.tileTopY(tile)
            val bottom = if (tile.state == PianoTileState.HOLDING) MagicPianoLogic.HIT_LINE_Y + 52f else logic.tileBottomY(tile)
            if (bottom < -20f || top > GameSpace.HEIGHT + 40f) continue

            val laneLeft = MagicPianoLogic.laneLeftX(tile.lane) + MagicPianoLogic.TILE_MARGIN_X
            val laneRight = laneLeft + MagicPianoLogic.LANE_WIDTH - MagicPianoLogic.TILE_MARGIN_X * 2f

            val fade = when (tile.state) {
                PianoTileState.HIT, PianoTileState.MISSED -> 1f - logic.fadeProgress(tile)
                else -> 1f
            }
            val alpha = (fade * 255f).toInt().coerceIn(0, 255)
            if (alpha <= 0) continue

            val expand = if (tile.state == PianoTileState.HIT) (1f - fade) * 14f else 0f
            val left = laneLeft - expand
            val right = laneRight + expand
            val tTop = top - expand * 0.5f
            val tBottom = bottom + expand * 0.5f

            canvas.withSave {
                // Soft drop shadow
                paint.color = Color.argb((alpha * 0.35f).toInt(), 12, 8, 24)
                rect.set(left + 4f, tTop + 8f, right + 4f, tBottom + 10f)
                drawRoundRect(rect, corner, corner, paint)

                // Main glossy tile fill
                rect.set(left, tTop, right, tBottom)
                when (tile.state) {
                    PianoTileState.MISSED -> {
                        paint.shader = null
                        paint.color = ColorUtils.setAlphaComponent(0xFFEF4444.toInt(), alpha)
                        drawRoundRect(rect, corner, corner, paint)
                    }
                    PianoTileState.HIT -> {
                        paint.shader = null
                        paint.color = ColorUtils.setAlphaComponent(Color.WHITE, alpha)
                        drawRoundRect(rect, corner, corner, paint)
                    }
                    PianoTileState.FALLING, PianoTileState.HOLDING -> {
                        canvas.withSave {
                            translate(0f, tTop)
                            paint.shader = if (logic.isFeverActive) feverTileShader else normalTileShader
                            paint.alpha = alpha
                            rect.set(left, 0f, right, tBottom - tTop)
                            drawRoundRect(rect, corner, corner, paint)
                            paint.shader = null
                            paint.alpha = 255
                        }
                    }
                }

                // The illuminated lip shows which side of a duet owns the note.
                if (tile.state == PianoTileState.FALLING || tile.state == PianoTileState.HOLDING) {
                    paint.color = Color.argb((alpha * 0.28f).toInt(), 255, 255, 255)
                    rect.set(left + 14f, tTop + 10f, right - 14f, (tTop + 44f).coerceAtMost(tBottom - 16f))
                    drawRoundRect(rect, 14f, 14f, paint)

                    paint.color = Color.argb((alpha * 0.24f).toInt(), 30, 6, 20)
                    rect.set(left + 6f, (tBottom - 18f).coerceAtLeast(tTop + 12f), right - 6f, tBottom - 4f)
                    drawRoundRect(rect, 10f, 10f, paint)
                }

                if (tile.state == PianoTileState.FALLING || tile.state == PianoTileState.HOLDING) {
                    val key = hue(tile.lane)
                    paint.color = ColorUtils.setAlphaComponent(key, 241)
                    drawRoundRect(left + 6f, tTop + 24f, left + 16f, tBottom - 16f, 5f, 5f, paint)
                    drawRoundRect(right - 16f, tTop + 24f, right - 6f, tBottom - 16f, 5f, 5f, paint)
                    val at = if (tile.state == PianoTileState.HOLDING) MagicPianoLogic.HIT_LINE_Y else logic.tileHeadY(tile)
                    drawRoundRect(left + 10f, at - 4f, right - 10f, at + 4f, 4f, 4f, paint)
                }

                // Hold tile inner track + live fill progress bar
                if (tile.isHoldTile && (tile.state == PianoTileState.FALLING || tile.state == PianoTileState.HOLDING)) {
                    val barLeft = (left + right) * 0.5f - 18f
                    val barRight = (left + right) * 0.5f + 18f
                    val barTop = tTop + 34f
                    val barBottom = tBottom - 62f
                    if (barBottom > barTop + 20f) {
                        paint.color = 0x55120A22
                        rect.set(barLeft, barTop, barRight, barBottom)
                        drawRoundRect(rect, 16f, 16f, paint)

                        val fillH = (barBottom - barTop) * tile.holdProgress
                        if (fillH > 4f) {
                            canvas.withSave {
                                translate(0f, barBottom - fillH)
                                paint.shader = holdFillShader
                                rect.set(barLeft, 0f, barRight, fillH)
                                drawRoundRect(rect, 16f, 16f, paint)
                                paint.shader = null
                            }
                        }
                        // Glowing circle anchor at the head of the hold bar
                        paint.color = if (tile.state == PianoTileState.HOLDING) 0xFFFFE066.toInt() else Color.WHITE
                        drawCircle((left + right) * 0.5f, barBottom, 20f, paint)
                    }
                }

                // Crisp dark border outline around the tile
                rect.set(left, tTop, right, tBottom)
                strokePaint.color = if (tile.state == PianoTileState.HOLDING) {
                    0xFFFFE066.toInt()
                } else {
                    ColorUtils.setAlphaComponent(theme.tileOutline, alpha)
                }
                strokePaint.strokeWidth = if (tile.state == PianoTileState.HOLDING) 6f else 4.5f
                drawRoundRect(rect, corner, corner, strokePaint)

                // Note icon & HintBudget-gated teaching labels ("START!", "TAP!", "HOLD!")
                val labelCx = (left + right) * 0.5f
                val labelY = tBottom - 78f
                if (tile.state == PianoTileState.FALLING) {
                    val helperLabel = when {
                        tile.isFirstTile && hints.show("start", tile.id) -> tr("START!", "شروع!")
                        tile.isHoldTile && hints.show("hold", tile.id) -> tr("HOLD!", "نگه دار!")
                        !tile.isHoldTile && hints.show("tap", tile.id) -> tr("TAP!", "بزن!")
                        else -> null
                    }
                    if (helperLabel != null) {
                        ArcadeArt.drawOutlinedText(this, helperLabel, labelCx, labelY, 44f, Color.WHITE, outlineColor = theme.tileOutline, outlineWidth = 7f)
                    } else {
                        ArcadeArt.drawOutlinedText(this, "♪", labelCx, labelY + 4f, 44f, ColorUtils.setAlphaComponent(Color.WHITE, 220), outlineColor = theme.tileOutline, outlineWidth = 5f)
                    }
                }
            }
        }
    }

    private fun drawHitLineAndKeys(canvas: Canvas) {
        val y = MagicPianoLogic.HIT_LINE_Y
        val left = MagicPianoLogic.BOARD_LEFT
        val right = MagicPianoLogic.BOARD_RIGHT
        for (lane in 0 until MagicPianoLogic.LANE_COUNT) {
            val l = MagicPianoLogic.laneLeftX(lane) + 5f
            val r = l + MagicPianoLogic.LANE_WIDTH - 10f
            val flash = (logic.laneFlashMs[lane] / 230f).coerceIn(0f, 1f)
            val pressed = logic.laneHovered[lane] || flash > 0f
            val shade = if (logic.laneFlashMiss[lane] && flash > 0f) 0xFFFF5269.toInt() else hue(lane)
            val depth = if (pressed) 4f else 20f
            paint.color = 0xFF445578.toInt()
            canvas.drawRoundRect(l, y + 4f, r, MagicPianoLogic.KEY_BOTTOM_Y + 9f, 13f, 13f, paint)
            val end = MagicPianoLogic.KEY_BOTTOM_Y + 8f - depth
            paint.shader = ivory
            paint.alpha = 255
            canvas.drawRoundRect(l, y + 3f + 20f - depth, r, end, 12f, 12f, paint)
            paint.shader = null
            paint.color = ColorUtils.setAlphaComponent(shade, if (pressed) 185 else 48)
            canvas.drawRoundRect(l, y + 3f, r, end, 12f, 12f, paint)
            paint.color = shade
            canvas.drawRoundRect(l + 8f, end - 19f, r - 8f, end - 8f, 5f, 5f, paint)
            paint.color = 0xC3232943.toInt()
            canvas.drawCircle((l + r) * .5f, end - 48f, if (pressed) 14f else 10f, paint)
        }
        for (i in 1 until MagicPianoLogic.LANE_COUNT) {
            val bx = MagicPianoLogic.BOARD_LEFT + i * MagicPianoLogic.LANE_WIDTH
            paint.color = 0xFF030613.toInt()
            canvas.drawRoundRect(bx - 26f, y, bx + 26f, y + 99f, 7f, 7f, paint)
            paint.shader = keyShade
            paint.alpha = 255
            canvas.drawRoundRect(bx - 22f, y, bx + 22f, y + 82f, 7f, 7f, paint)
            paint.shader = null
            paint.color = 0x80889ABB.toInt()
            canvas.drawLine(bx - 15f, y + 77f, bx + 15f, y + 77f, paint)
        }

        // Crisp glowing white horizontal hit line across all 4 lanes
        strokePaint.color = ColorUtils.setAlphaComponent(theme.laneGlow, (110 + beatPulse * 90).toInt())
        strokePaint.strokeWidth = 18f
        canvas.drawLine(left, y, right, y, strokePaint)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 7f
        canvas.drawLine(left, y, right, y, strokePaint)
    }

    private fun drawSideCards(canvas: Canvas) {
        // Left margin card: Song title, artist, speed level & lap (tucked cleanly under ObjectiveGame Goal pill)
        val lLeft = 24f
        val lRight = 340f
        val cardTop = 191f
        val cardBottom = cardTop + 184f
        ArcadeArt.drawGlassPill(canvas, lLeft, cardTop, lRight, cardBottom, 26f, 0xD811192E.toInt(), track.accentColor, 3f)
        ArcadeArt.drawOutlinedText(canvas, displayTitle, (lLeft + lRight) / 2f, cardTop + 44f, 24f, Color.WHITE, outlineWidth = 3.5f)
        ArcadeArt.drawOutlinedText(canvas, displayArtist, (lLeft + lRight) / 2f, cardTop + 78f, 20f, 0xFFCBD5E1.toInt(), outlineWidth = 2.5f)

        // Speed level pill inside left card
        ArcadeArt.drawGlassPill(canvas, lLeft + 18f, cardTop + 96f, lRight - 18f, cardTop + 144f, 18f, 0xCC1A2644.toInt(), speedLevel.accentColor, 2.5f)
        ArcadeArt.drawOutlinedText(canvas, speedLabelDisplay, (lLeft + lRight) / 2f, cardTop + 129f, 22f, speedLevel.accentColor, outlineWidth = 3f)

        // Speed stars & Lap indicator
        val starsCx = (lLeft + lRight) / 2f
        for (i in 0 until 5) {
            val sx = starsCx + (i - 2) * 32f
            val lit = i < speedLevel.stars
            ArcadeArt.drawStar(
                canvas, sx, cardTop + 166f, 11f, 5f,
                fillColor = if (lit) 0xFFFFD166.toInt() else 0x44475569,
                strokeColor = if (lit) Color.WHITE else 0x6664748B,
                strokeWidth = 1.5f,
            )
        }
        if (logic.currentLap > 1) {
            ArcadeArt.drawGlassPill(canvas, lLeft, cardBottom + 14f, lRight, cardBottom + 66f, 20f, 0xDC1B2B4B.toInt(), 0xFF7DD3FC.toInt(), 2.5f)
            ArcadeArt.drawOutlinedText(
                canvas,
                tr(
                    "LAP ${logic.currentLap}  •  ${AppLocale.decimal(logic.currentSpeedMultiplier, 2)}×",
                    "دور ${AppLocale.num(logic.currentLap)}  •  ${AppLocale.decimal(logic.currentSpeedMultiplier, 2)}×",
                ),
                (lLeft + lRight) / 2f, cardBottom + 49f, 23f, 0xFFBAE6FD.toInt(), outlineWidth = 3f,
            )
        }

        // Right margin card: Combo, Fever Meter & Accuracy (tucked cleanly under ObjectiveGame Hearts pill)
        val rLeft = 1580f
        val rRight = 1896f
        val rCx = (rLeft + rRight) / 2f
        val fever = logic.isFeverActive
        val comboBorder = if (fever) 0xFFFFD166.toInt() else theme.laneGlow
        ArcadeArt.drawGlassPill(canvas, rLeft, cardTop, rRight, cardBottom, 26f, 0xD811192E.toInt(), comboBorder, 3f)
        val comboTitle = if (fever) tr("★ FEVER ×2 ★", "★ هیجان ×۲ ★") else tr("COMBO", "زنجیره")
        ArcadeArt.drawOutlinedText(canvas, comboTitle, rCx, cardTop + 42f, 23f, if (fever) 0xFFFFE066.toInt() else 0xFFBAE6FD.toInt(), outlineWidth = 3f)
        ArcadeArt.drawOutlinedText(canvas, "×${AppLocale.num(logic.streak)}", rCx, cardTop + 106f, 56f, if (fever) 0xFFFFE066.toInt() else Color.WHITE, outlineWidth = 5f)

        // Fever charge progress bar
        val barL = rLeft + 22f
        val barR = rRight - 22f
        val barT = cardTop + 124f
        val barB = cardTop + 146f
        paint.color = 0xAA0A0E1C.toInt()
        rect.set(barL, barT, barR, barB)
        canvas.drawRoundRect(rect, 11f, 11f, paint)
        val feverFrac = (logic.streak.toFloat() / MagicPianoLogic.FEVER_STREAK).coerceIn(0f, 1f)
        if (feverFrac > 0f) {
            paint.color = if (fever) 0xFFFFD166.toInt() else theme.laneGlow
            rect.set(barL, barT, barL + (barR - barL) * feverFrac, barB)
            canvas.drawRoundRect(rect, 11f, 11f, paint)
        }
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("ACCURACY  ${logic.accuracyPercent}%", "دقت  ${AppLocale.num(logic.accuracyPercent)}٪"),
            rCx, cardTop + 174f, 21f, 0xFFE2E8F0.toInt(), outlineWidth = 3f,
        )
    }

    private fun drawBannerAndHowTo(canvas: Canvas) {
        val cx = GameSpace.WIDTH / 2f
        if (logic.echoEnabled) {
            val listen = logic.listening
            val color = if (listen) 0xFFFFD166.toInt() else 0xFF58F4D9.toInt()
            ArcadeArt.drawGlassPill(canvas, cx - 186f, 953f, cx + 186f, 1022f, 23f, 0xEA0B1832.toInt(), color, 3f)
            ArcadeArt.drawDisplayText(canvas, if (listen) tr("LISTEN", "گوش کن") else tr("YOUR TURN", "نوبت تو"),
                cx, 1001f, 36f, color, outlineWidth = 4f)
            logic.demoLane?.let { lane ->
                val x = MagicPianoLogic.laneCenterX(lane)
                ArcadeArt.drawGlowDot(canvas, x, MagicPianoLogic.HIT_LINE_Y, 35f, color)
                ArcadeArt.drawDisplayText(canvas, "♪", x, MagicPianoLogic.HIT_LINE_Y + 17f, 54f, Color.WHITE, outlineWidth = 4f)
            }
            return
        }
        // Standing how-to line retires automatically once the first few tiles have been introduced (Rule 6).
        if (!hints.exhausted("tap")) {
            ArcadeArt.drawGlassPill(canvas, cx - 340f, 956f, cx + 340f, 1020f, 24f, 0xDC11192E.toInt(), theme.laneGlow, 3f)
            ArcadeArt.drawOutlinedText(canvas, tr("Tap the falling tiles on the white line!", "کاشی‌ها را روی خط سفید بزن!"), cx, 999f, 29f, Color.WHITE, outlineWidth = 4f)
        }

        val text = bannerText ?: return
        if (playTimeMs >= bannerUntilMs) return
        val remaining = (bannerUntilMs - playTimeMs).toFloat()
        val alpha = (remaining / 400f).coerceIn(0f, 1f)
        val a = (alpha * 255f).toInt()
        ArcadeArt.drawGlassPill(
            canvas, cx - 310f, 196f, cx + 310f, 256f, 26f,
            ColorUtils.setAlphaComponent(0xFF141830.toInt(), (a * 228) / 255),
            ColorUtils.setAlphaComponent(bannerColor, a),
            3.5f,
        )
        ArcadeArt.drawOutlinedText(canvas, text, cx, 238f, 34f, ColorUtils.setAlphaComponent(bannerColor, a), outlineWidth = 4.5f)
    }

}
