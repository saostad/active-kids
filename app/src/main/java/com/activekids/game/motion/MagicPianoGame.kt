package com.activekids.game.motion

import android.graphics.Canvas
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
) : TimedMotionGame(settings.copy(maxPlayers = minOf(settings.maxPlayers, 2)), sound, roundDurationMs) {
    override val kind = GameKind.MAGIC_PIANO
    override val scoreSound: SoundFx.Sfx? = null
    override val showWavePill = false
    override val feverPillLabel: String? = null
    override val countdownCaption: String
        get() = tr(
            "${track.title} · ${speedLevel.label} — Tap the falling piano tiles!",
            "${track.title} · ${speedLevel.label} — کاشی‌های پیانو را به موقع بزن!",
        )

    private val playerCount = minOf(settings.maxPlayers, 2).coerceAtLeast(1)
    private val theme = MagicPianoLibrary.themeFor(track)
    private val logic = MagicPianoLogic(track, speedLevel, playerCount, roundDurationMs)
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
    private var missFlashMs: Long = 0L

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
    private val sceneryCloudColor = ColorUtils.setAlphaComponent(
        theme.cloudColor,
        ((Color.alpha(theme.cloudColor) * stage.sceneryAlpha) / 255).coerceIn(0, 255),
    )

    init {
        val filePath = track.audioFilePath
        val assetPath = track.audioAssetPath
        if (filePath != null) {
            sound.preloadFileTrack(filePath)
        } else if (assetPath != null) {
            sound.preloadAssetTrack(assetPath)
        }
    }

    override val mistakes get() = logic.mistakes
    override val streak get() = logic.streak
    override val feverActive get() = logic.isFeverActive
    override val statusBadge: String get() = "${track.title} · ${speedLevel.shortLabel}"

    internal val activeTilesForSim: List<PianoTile> get() = logic.tiles
    internal fun simTileHeadY(tile: PianoTile): Float = logic.tileHeadY(tile)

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
            val stillReady = missingMs < TRACKING_GRACE_MS
            if (!stillReady && track.hasAudioTrack) {
                sound.pauseExternalTrack()
            }
            stillReady
        }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        handTrails.update(poses)
        if (missFlashMs > 0L) missFlashMs = (missFlashMs - dtMs).coerceAtLeast(0L)

        val expectedVisualTrackPosMs = track.audioStartOffsetMs + (logic.timeMs * speedLevel.audioSpeed).toLong()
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
        for (ev in logic.events) {
            when (ev.type) {
                MagicPianoEventType.TILE_HIT -> {
                    if (track.hasAudioTrack) {
                        cue(SoundFx.Sfx.PIANO_TAP)
                    } else if (latestSettings.soundOn || latestSettings.musicOn) {
                        sound.playPianoNote(ev.midiNote, ev.durationMs, ev.harmonyMidi)
                    }
                    val grade = ev.grade ?: PianoHitGrade.GOOD
                    val burstColor = if (logic.isFeverActive) 0xFFFFE066.toInt() else grade.color
                    fx.burst(ev.x, ev.y, ParticleStyle.RING, 1, burstColor, 0f, 76f, 320L)
                    fx.burst(ev.x, ev.y, ParticleStyle.NOTE, if (grade == PianoHitGrade.PERFECT) 6 else 4, burstColor, 260f, 18f, 520L)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 7, Color.WHITE, 300f, 11f, 400L)
                    val label = if (logic.isFeverActive) tr("${grade.label} ×2", "${grade.label} ×۲") else grade.label
                    fx.popup(label, ev.x, (ev.y - 54f).coerceIn(270f, 690f), burstColor, if (grade == PianoHitGrade.PERFECT) 44f else 36f, 620L)
                }
                MagicPianoEventType.HOLD_COMPLETE -> {
                    cue(SoundFx.Sfx.SPARKLE)
                    fx.burst(ev.x, ev.y, ParticleStyle.SPARKLE, 12, 0xFFFFE066.toInt(), 340f, 14f, 520L)
                    fx.popup(tr("HOLD +${ev.points}!", "نگه‌داشتن +${AppLocale.num(ev.points)}!"), ev.x, ev.y - 46f, 0xFF7DD3FC.toInt(), 42f, 680L)
                }
                MagicPianoEventType.TILE_MISSED -> {
                    cue(SoundFx.Sfx.PIANO_MISS)
                    missFlashMs = 340L
                    fx.shake(14f, 220L)
                    fx.popup(tr("MISS", "جا ماند!"), ev.x, MagicPianoLogic.HIT_LINE_Y - 26f, 0xFFFB7185.toInt(), 40f, 600L)
                }
                MagicPianoEventType.FEVER_STARTED -> {
                    cue(SoundFx.Sfx.FEVER)
                    fx.flash(0xFFFACC15.toInt(), 70, 260L)
                    bannerText = tr("★ MAGIC FEVER ×2! ★", "★ هیجان جادویی ×۲! ★")
                    bannerColor = 0xFFFFE066.toInt()
                    bannerUntilMs = playTimeMs + 1_900L
                }
                MagicPianoEventType.LAP_UP -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.flash(theme.laneGlow, 65, 250L)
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
        // Apply Settings -> Scenery opacity directly to backdrop paints instead of allocating a
        // full-HD saveLayerAlpha offscreen GPU buffer every frame (120+ times/sec on dual display).
        val sceneryAlpha = stage.sceneryAlpha
        if (sceneryAlpha > 0) {
            paint.shader = skyShader
            paint.alpha = sceneryAlpha
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
            paint.shader = null
            paint.alpha = 255

            // Drifting pastel clouds drawn as single seamless paths (no overlapping-circle alpha seams).
            paint.color = sceneryCloudColor
            val drift = (playTimeMs * 0.022f) % (GameSpace.WIDTH + 520f)
            for (i in 0 until CLOUD_SPECS.size) {
                val spec = CLOUD_SPECS[i]
                val cx = ((spec.x + drift * spec.speed) % (GameSpace.WIDTH + 520f)) - 260f
                val cy = spec.y
                val r = spec.radius
                path.rewind()
                path.moveTo(cx - r * 1.45f, cy + r * 0.58f)
                path.quadTo(cx - r * 1.55f, cy - r * 0.12f, cx - r * 0.82f, cy - r * 0.24f)
                path.quadTo(cx - r * 0.42f, cy - r * 0.96f, cx + r * 0.24f, cy - r * 0.88f)
                path.quadTo(cx + r * 0.86f, cy - r * 0.80f, cx + r * 0.94f, cy - r * 0.16f)
                path.quadTo(cx + r * 1.56f, cy - r * 0.06f, cx + r * 1.48f, cy + r * 0.58f)
                path.close()
                canvas.drawPath(path, paint)
            }

            // Twinkling four-point sky sparkles
            for (i in 0 until SPARKLE_POINTS.size) {
                val (sx, sy, phase) = SPARKLE_POINTS[i]
                val twinkle = 0.35f + 0.65f * (0.5f + 0.5f * sin(playTimeMs * 0.0045f + phase))
                val arm = 8f + twinkle * 11f
                val alpha = ((twinkle * 220f * sceneryAlpha) / 255f).toInt().coerceIn(0, 255)
                paint.color = ColorUtils.setAlphaComponent(theme.sparkleColor, alpha)
                drawSparkleStar(canvas, sx, sy, arm)
            }
        }
        stage.shade(canvas)

        if (missFlashMs > 0L) {
            val alpha = ((missFlashMs / 340f) * 90f).toInt().coerceIn(0, 90)
            paint.color = Color.argb(alpha, 244, 63, 94)
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        }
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
            val top = logic.tileTopY(tile)
            val bottom = logic.tileBottomY(tile)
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

                // 3D bottom lip bevel + glossy top sheen (matches Magic Tiles screenshots!)
                if (tile.state == PianoTileState.FALLING || tile.state == PianoTileState.HOLDING) {
                    paint.color = Color.argb((alpha * 0.28f).toInt(), 255, 255, 255)
                    rect.set(left + 14f, tTop + 10f, right - 14f, (tTop + 44f).coerceAtMost(tBottom - 16f))
                    drawRoundRect(rect, 14f, 14f, paint)

                    paint.color = Color.argb((alpha * 0.24f).toInt(), 30, 6, 20)
                    rect.set(left + 6f, (tBottom - 18f).coerceAtLeast(tTop + 12f), right - 6f, tBottom - 4f)
                    drawRoundRect(rect, 10f, 10f, paint)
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
                if (tile.state == PianoTileState.FALLING || tile.state == PianoTileState.HOLDING) {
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
        val beatMs = (60_000f / (track.baseBpm * logic.currentSpeedMultiplier)).coerceAtLeast(220f)
        val beatPulse = 0.5f + 0.5f * sin((playTimeMs % beatMs.toLong()) / beatMs * 2f * PI.toFloat())

        // Translucent piano key pads below the hit line
        for (lane in 0 until MagicPianoLogic.LANE_COUNT) {
            val l = MagicPianoLogic.laneLeftX(lane) + 8f
            val r = l + MagicPianoLogic.LANE_WIDTH - 16f
            val pressed = logic.laneHovered[lane] || (logic.laneFlashMs[lane] > 0L && !logic.laneFlashMiss[lane])
            val keyColor = when {
                logic.laneFlashMs[lane] > 0L && logic.laneFlashMiss[lane] -> 0xAAFB7185.toInt()
                pressed -> ColorUtils.setAlphaComponent(theme.laneGlow, 170)
                else -> 0x44FFFFFF
            }
            paint.color = keyColor
            rect.set(l, y + 6f, r, MagicPianoLogic.KEY_BOTTOM_Y)
            canvas.drawRoundRect(rect, 18f, 18f, paint)
            strokePaint.color = if (pressed) Color.WHITE else 0x88FFFFFF.toInt()
            strokePaint.strokeWidth = if (pressed) 4f else 2f
            canvas.drawRoundRect(rect, 18f, 18f, strokePaint)

            // Small piano key label (1..4 / subtle musical clef dot)
            val cx = (l + r) * 0.5f
            paint.color = if (pressed) Color.WHITE else 0xAAFFFFFF.toInt()
            canvas.drawCircle(cx, y + 84f, if (pressed) 13f else 9f, paint)
        }

        // Decorative black piano accent keys along the top of the key strip between lanes
        paint.color = 0xCC111827.toInt()
        for (i in 1 until MagicPianoLogic.LANE_COUNT) {
            val bx = MagicPianoLogic.BOARD_LEFT + i * MagicPianoLogic.LANE_WIDTH
            rect.set(bx - 18f, y + 6f, bx + 18f, y + 74f)
            canvas.drawRoundRect(rect, 8f, 8f, paint)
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
        val cardTop = 128f
        val cardBottom = 312f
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

    private fun drawSparkleStar(canvas: Canvas, cx: Float, cy: Float, arm: Float) {
        val inner = arm * 0.26f
        path.rewind()
        path.moveTo(cx, cy - arm)
        path.lineTo(cx + inner, cy - inner)
        path.lineTo(cx + arm, cy)
        path.lineTo(cx + inner, cy + inner)
        path.lineTo(cx, cy + arm)
        path.lineTo(cx - inner, cy + inner)
        path.lineTo(cx - arm, cy)
        path.lineTo(cx - inner, cy - inner)
        path.close()
        canvas.drawPath(path, paint)
    }

    private data class CloudSpec(val x: Float, val y: Float, val radius: Float, val speed: Float)

    private companion object {
        const val TRACKING_GRACE_MS = 1_500L

        val CLOUD_SPECS = listOf(
            CloudSpec(220f, 210f, 92f, 0.7f),
            CloudSpec(820f, 165f, 108f, 0.55f),
            CloudSpec(1480f, 240f, 96f, 0.85f),
            CloudSpec(460f, 520f, 116f, 0.45f),
            CloudSpec(1260f, 580f, 102f, 0.65f),
            CloudSpec(1760f, 840f, 120f, 0.5f),
            CloudSpec(180f, 860f, 110f, 0.6f),
        )

        val SPARKLE_POINTS = listOf(
            Triple(160f, 180f, 0.2f),
            Triple(290f, 440f, 1.4f),
            Triple(110f, 680f, 2.7f),
            Triple(520f, 140f, 0.9f),
            Triple(1180f, 220f, 2.1f),
            Triple(1420f, 460f, 3.3f),
            Triple(1710f, 210f, 1.8f),
            Triple(1820f, 510f, 0.5f),
            Triple(1690f, 790f, 2.9f),
            Triple(250f, 920f, 3.8f),
        )
    }
}
