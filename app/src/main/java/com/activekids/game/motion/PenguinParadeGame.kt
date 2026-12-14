package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.DisplayFont
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.ParticleStyle
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

internal enum class IceRowKind { NORMAL, GOLDEN_FISH, BOOST_GATE }

internal enum class PenguinEvent { FISH, GOLDEN_FISH, BOOST_GATE, SNOWBANK }

internal data class IceRow(
    val fish: Int,
    val bank: Int,
    val arrives: Long,
    val kind: IceRowKind = IceRowKind.NORMAL,
)

internal class PenguinParadeLogic(
    private val travelMs: Long,
    private val fullLean: Float,
    private val steerSpeed: Float,
    private val random: Random = Random.Default,
    private val enableSpecialRows: Boolean = false,
) {
    private val pending = ArrayDeque<IceRow>()
    private val spacingMs = rowSpacingMs(travelMs, steerSpeed)
    val rows: Iterable<IceRow> get() = pending
    private var next = travelMs
    private var elapsed = 0L
    private var rowIndex = 0
    private val _events = mutableListOf<PenguinEvent>()

    val events: List<PenguinEvent> get() = _events
    var position = 0f
        private set
    var neutralLean = 0f
        private set
    var currentLeanInput = 0f
        private set
    var snowbanks = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var boostRemainingMs = 0L
        private set
    var slipRemainingMs = 0L
        private set

    val boostActive: Boolean get() = boostRemainingMs > 0L
    val wave: Int
        get() = when {
            elapsed >= 55_000L -> 3
            elapsed >= 25_000L -> 2
            else -> 1
        }

    fun calibrate(lean: Float) {
        if (pending.isEmpty() && elapsed == 0L) neutralLean = lean
    }

    fun progress(row: IceRow) = (1f - (row.arrives - elapsed).toFloat() / travelMs).coerceIn(0f, 1f)

    fun advance(dt: Long, lean: Float): Int {
        _events.clear()
        val normLean = ((lean - neutralLean) / fullLean).coerceIn(-1f, 1f)
        currentLeanInput = normLean
        position = (position + normLean * steerSpeed * dt / 1000f).coerceIn(-1f, 1f)
        elapsed += dt
        if (boostRemainingMs > 0L) boostRemainingMs = (boostRemainingMs - dt).coerceAtLeast(0L)
        if (slipRemainingMs > 0L) slipRemainingMs = (slipRemainingMs - dt).coerceAtLeast(0L)

        while (next - travelMs <= elapsed) {
            val fish = if (next == travelMs) 0 else random.nextInt(-1, 2)
            val bank = listOf(-1, 0, 1).filter { it != fish }.random(random)
            val kind = when {
                !enableSpecialRows || rowIndex < 2 -> IceRowKind.NORMAL
                rowIndex % 6 == 5 -> IceRowKind.BOOST_GATE
                rowIndex % 4 == 3 -> IceRowKind.GOLDEN_FISH
                else -> IceRowKind.NORMAL
            }
            pending.addLast(IceRow(fish, bank, next, kind))
            rowIndex++
            next += spacingMs
        }
        var collected = 0
        while (pending.isNotEmpty() && pending.first().arrives <= elapsed) {
            val row = pending.removeFirst()
            if (abs(position - row.fish) <= ITEM_HALF_WIDTH) {
                streak++
                bestStreak = maxOf(bestStreak, streak)
                when (row.kind) {
                    IceRowKind.NORMAL -> {
                        collected += 1
                        _events += PenguinEvent.FISH
                    }
                    IceRowKind.GOLDEN_FISH -> {
                        collected += 3
                        _events += PenguinEvent.GOLDEN_FISH
                    }
                    IceRowKind.BOOST_GATE -> {
                        collected += 2
                        boostRemainingMs = 3500L
                        _events += PenguinEvent.BOOST_GATE
                    }
                }
            }
            if (abs(position - row.bank) <= ITEM_HALF_WIDTH) {
                snowbanks++
                streak = 0
                slipRemainingMs = 550L
                _events += PenguinEvent.SNOWBANK
            }
        }
        return collected
    }

    companion object {
        const val ITEM_HALF_WIDTH = 0.37f

        // A player has time to notice the next row and get across the whole slide.
        fun rowSpacingMs(travelMs: Long, steerSpeed: Float): Long =
            maxOf(travelMs / 2, ceil(2000.0 / steerSpeed).toLong() + travelMs / 4)
    }
}

internal class PenguinParadeGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
) : TimedMotionGame(settings.copy(maxPlayers = 1), sound) {
    override val kind = GameKind.PENGUIN_PARADE
    override val scoreSound = SoundFx.Sfx.COLLECT
    override val countdownCaption
        get() = tr(
            "Stand upright to set your balance",
            "صاف بایست تا تعادلت تنظیم شود.",
        )
    private val slope = PenguinParadeLogic(
        (settings.penguinTravelSeconds * 1000).toLong(),
        settings.penguinLeanPercent / 100f,
        settings.penguinSteerSpeed,
        enableSpecialRows = true,
    )
    override val mistakes get() = slope.snowbanks
    override val streak get() = slope.streak
    override val wave get() = slope.wave
    override val feverActive get() = slope.boostActive
    override val feverPillLabel get() = if (slope.boostActive) tr("AURORA RUSH", "شتاب شفق") else null

    private val assets = PenguinParadeAssets.load(context)
    /** Fruit Punch-style see-through ice chute under an arctic-night wash, so the skeleton reads over the pale ice. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x061226, topAlpha = 0x30, bottomAlpha = 0x80, edgeAlpha = 0x90)
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val chutePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val normalChuteShader = LinearGradient(
        0f, CHUTE_TOP_Y, 0f, GameSpace.HEIGHT,
        intArrayOf(0x4C1D4ED8, 0x6A38BDF8.toInt(), 0x7EBAE6FD),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val boostChuteShader = LinearGradient(
        0f, CHUTE_TOP_Y, 0f, GameSpace.HEIGHT,
        intArrayOf(0x560D9488, 0x722DD4BF, 0x8699F6E4.toInt()),
        floatArrayOf(0f, 0.55f, 1f),
        Shader.TileMode.CLAMP,
    )
    private val laneHighlightPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val railGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 18f
        color = 0x4838BDF8
    }
    private val railPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeWidth = 7f
        color = 0xE6E0F2FE.toInt()
    }
    private val dividerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val fishFillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fishStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val meterPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val meterStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }
    private val meterTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
    }

    private val drawRect = RectF()
    private val shadowRect = RectF()
    private val gaugeRect = RectF()
    private val pillRect = RectF()
    private val path = Path()
    private val lanePath = Path()
    private val sheenPath = Path()
    private val fishBodyPath = Path()
    private val fishTailPath = Path()
    private val fishFinPath = Path()
    private val crystalPath = Path()
    private val beakPath = Path()

    private var snowTimerMs = 0L
    private var hasStartedPlay = false
    private var lastPose: MotionPose? = null
    private var missingMs = 0L
    private var lastTorsoHeight = 0f

    internal val pendingRows: Iterable<IceRow> get() = slope.rows
    internal val penguinPosition: Float get() = slope.position
    internal val neutralLean: Float get() = slope.neutralLean

    override fun extractPose(player: TrackedPlayer, transform: FrameTransform, visibility: Float): MotionPose? {
        val primary = player.motionPose(transform, visibility)
        if (primary != null) {
            lastTorsoHeight = primary.torsoHeight
            return primary
        }
        val relaxed = player.motionPose(transform, (visibility * 0.45f).coerceAtMost(0.25f))
        if (relaxed != null) {
            lastTorsoHeight = relaxed.torsoHeight
            return relaxed
        }
        if (lastTorsoHeight <= 0f) return null
        val fallbackVis = (visibility * 0.5f).coerceAtMost(0.25f)
        fun pt(index: Int): Point? = player.landmarks.getOrNull(index)
            ?.takeIf { it.visibility >= fallbackVis && it.x.isFinite() && it.y.isFinite() }
            ?.let { Point(transform.mapX(it.x), transform.mapY(it.y)) }
        val ls = pt(PoseLandmarks.LEFT_SHOULDER) ?: return null
        val rs = pt(PoseLandmarks.RIGHT_SHOULDER) ?: return null
        val hip = Point((ls.x + rs.x) * 0.5f, (ls.y + rs.y) * 0.5f + lastTorsoHeight)
        val left = Arm(ls, pt(PoseLandmarks.LEFT_WRIST), pt(PoseLandmarks.LEFT_ELBOW))
        val right = Arm(rs, pt(PoseLandmarks.RIGHT_WRIST), pt(PoseLandmarks.RIGHT_ELBOW))
        return if (ls.x <= rs.x) MotionPose(left, right, hip, lastTorsoHeight) else MotionPose(right, left, hip, lastTorsoHeight)
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        val pose = poses[0]
        if (pose != null) {
            lastPose = pose
            missingMs = 0L
            slope.calibrate(pose.lean)
            return true
        }
        if (!hasStartedPlay || lastPose == null) return false
        missingMs += dtMs
        return missingMs < TRACKING_GRACE_MS
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        val pose = poses[0] ?: lastPose ?: return false
        snowTimerMs += dtMs
        if (snowTimerMs >= 140L) {
            snowTimerMs = 0L
            val sx = ((playTimeMs * 7) % 1860L) + 30f
            fx.ambientDrop(sx, 160f, ParticleStyle.SNOW, Color.WHITE, vx = -22f, vy = 120f, size = 10f, lifeMs = 2400L)
        }
        val gained = slope.advance(dtMs, pose.lean)
        scores[0] += gained

        val px = GameSpace.WIDTH / 2f + slope.position * 430f
        for (ev in slope.events) {
            when (ev) {
                PenguinEvent.FISH -> {
                    fx.burst(px, 860f, ParticleStyle.BUBBLE_DROP, 8, 0xFFFFA36B.toInt(), 240f, 12f)
                    fx.popup("+1", px, 745f, 0xFFFFB870.toInt(), 42f)
                }
                PenguinEvent.GOLDEN_FISH -> {
                    cue(SoundFx.Sfx.STAR_AWARD)
                    fx.burst(px, 860f, ParticleStyle.SPARKLE, 14, 0xFFFFD166.toInt(), 320f, 16f)
                    fx.popup(tr("GOLD FISH +3!", "ماهی طلایی +۳!"), px, 735f, 0xFFFFE066.toInt(), 50f)
                }
                PenguinEvent.BOOST_GATE -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.flash(0xFF2DD4BF.toInt(), 75, 200L)
                    fx.confettiShower(GameSpace.WIDTH, 20)
                    fx.popup(tr("AURORA BOOST +2!", "شتاب شفق +۲!"), px, 725f, 0xFF5EEAD4.toInt(), 54f, 950L)
                }
                PenguinEvent.SNOWBANK -> {
                    fx.shake(14f, 240L)
                    fx.burst(px, 880f, ParticleStyle.SNOW, 16, Color.WHITE, 340f, 15f)
                    fx.popup(tr("BRR! SNOWBANK!", "وای! توده برف!"), px, 745f, 0xFFFCA5A5.toInt(), 46f)
                }
            }
        }
        return gained > 0
    }

    override fun drawPlay(canvas: Canvas) {
        val cx = GameSpace.WIDTH / 2f
        val nowMs = playTimeMs
        val t = (nowMs % 6000L) / 6000f
        val edgeScroll = (playTimeMs % 1200L) / 1200f

        // Translucent Arctic ambient framing & subtle aurora ribbons so the live camera and skeletons remain clearly visible
        val accent = if (slope.boostActive) 0xFF2DD4BF.toInt() else kind.accentColor
        ArcadeArt.drawAmbientVignette(canvas, 0x580A1B38, 0x6C0B2239, accent)
        drawAurora(canvas, t)
        stage.scenery(canvas) { drawGlacierChute(canvas, cx, edgeScroll) }
        stage.shade(canvas)
        drawHintBanner(canvas, cx)
        drawRowItems(canvas, cx, nowMs)
        drawPenguinHero(canvas, cx, nowMs)
        drawLeanBalanceGauge(canvas, cx)
    }

    private fun drawGlacierChute(canvas: Canvas, cx: Float, edgeScroll: Float) {
        // Translucent vertical gradient ice chute
        path.rewind()
        path.moveTo(cx - CHUTE_TOP_HALF, CHUTE_TOP_Y)
        path.lineTo(cx + CHUTE_TOP_HALF, CHUTE_TOP_Y)
        path.lineTo(cx + CHUTE_BOT_HALF, GameSpace.HEIGHT)
        path.lineTo(cx - CHUTE_BOT_HALF, GameSpace.HEIGHT)
        path.close()
        chutePaint.shader = if (slope.boostActive) boostChuteShader else normalChuteShader
        canvas.drawPath(path, chutePaint)

        // Subtle frosted active-lane highlight so players feel lane alignment immediately
        val activeLane = when {
            slope.position < -0.34f -> -1
            slope.position > 0.34f -> 1
            else -> 0
        }
        val laneStart = when (activeLane) { -1 -> -0.96f; 0 -> -0.34f; else -> 0.36f }
        val laneEnd = when (activeLane) { -1 -> -0.36f; 0 -> 0.34f; else -> 0.96f }
        lanePath.rewind()
        lanePath.moveTo(cx + laneStart * 255f, CHUTE_TOP_Y)
        lanePath.lineTo(cx + laneEnd * 255f, CHUTE_TOP_Y)
        lanePath.lineTo(cx + laneEnd * 698f, GameSpace.HEIGHT)
        lanePath.lineTo(cx + laneStart * 698f, GameSpace.HEIGHT)
        lanePath.close()
        laneHighlightPaint.color = if (slope.boostActive) 0x3A99F6E4 else 0x2CFFFFFF
        canvas.drawPath(lanePath, laneHighlightPaint)

        // Scrolling glossy white ice sheen bands inside the chute
        sheenPaint.color = if (slope.boostActive) 0x26CCFBF1 else 0x22FFFFFF
        for (band in 0..1) {
            val d0 = (band * 0.5f + edgeScroll) % 1f
            val d1 = (d0 + 0.085f).coerceAtMost(1f)
            if (d1 <= d0 + 0.01f) continue
            val y0 = CHUTE_TOP_Y + d0 * d0 * (GameSpace.HEIGHT - CHUTE_TOP_Y)
            val y1 = CHUTE_TOP_Y + d1 * d1 * (GameSpace.HEIGHT - CHUTE_TOP_Y)
            val w0 = CHUTE_TOP_HALF + d0 * d0 * (CHUTE_BOT_HALF - CHUTE_TOP_HALF) - 8f
            val w1 = CHUTE_TOP_HALF + d1 * d1 * (CHUTE_BOT_HALF - CHUTE_TOP_HALF) - 8f
            sheenPath.rewind()
            sheenPath.moveTo(cx - w0, y0)
            sheenPath.lineTo(cx + w0, y0)
            sheenPath.lineTo(cx + w1, y1)
            sheenPath.lineTo(cx - w1, y1)
            sheenPath.close()
            canvas.drawPath(sheenPath, sheenPaint)
        }

        // Animated dashed perspective lane dividers
        dividerPaint.color = if (slope.boostActive) 0xA899F6E4.toInt() else 0x8CE0F2FE.toInt()
        for (div in LANE_DIVS) {
            for (seg in 0 until 6) {
                val p0 = (seg + edgeScroll) / 6f
                val p1 = (p0 + 0.085f).coerceAtMost(1f)
                if (p1 <= p0) continue
                val d0 = p0 * p0
                val d1 = p1 * p1
                val y0 = CHUTE_TOP_Y + d0 * (GameSpace.HEIGHT - CHUTE_TOP_Y)
                val y1 = CHUTE_TOP_Y + d1 * (GameSpace.HEIGHT - CHUTE_TOP_Y)
                val w0 = 250f + d0 * 440f
                val w1 = 250f + d1 * 440f
                dividerPaint.strokeWidth = 3f + p0 * 5f
                canvas.drawLine(cx + div * w0, y0, cx + div * w1, y1, dividerPaint)
            }
        }

        // Glowing frosted glacier rails + outer edge speed markers
        railGlowPaint.color = if (slope.boostActive) 0x5A2DD4BF else 0x4838BDF8
        canvas.drawLine(cx - CHUTE_TOP_HALF, CHUTE_TOP_Y, cx - CHUTE_BOT_HALF, GameSpace.HEIGHT, railGlowPaint)
        canvas.drawLine(cx + CHUTE_TOP_HALF, CHUTE_TOP_Y, cx + CHUTE_BOT_HALF, GameSpace.HEIGHT, railGlowPaint)
        canvas.drawLine(cx - CHUTE_TOP_HALF, CHUTE_TOP_Y, cx - CHUTE_BOT_HALF, GameSpace.HEIGHT, railPaint)
        canvas.drawLine(cx + CHUTE_TOP_HALF, CHUTE_TOP_Y, cx + CHUTE_BOT_HALF, GameSpace.HEIGHT, railPaint)

        for (i in 0..4) {
            val depth = (i + edgeScroll) / 5f
            val sq = depth * depth
            val y = 450f + sq * 600f
            val railSpread = 266f + sq * 452f
            val tick = 10f + depth * 18f
            shapes.line(canvas, 0x82E0F2FE.toInt(), Point(cx - railSpread, y), Point(cx - railSpread - tick, y + tick * 0.45f), 4f + depth * 4f)
            shapes.line(canvas, 0x82E0F2FE.toInt(), Point(cx + railSpread, y), Point(cx + railSpread + tick, y + tick * 0.45f), 4f + depth * 4f)
        }
    }

    private fun drawHintBanner(canvas: Canvas, cx: Float) {
        val alphaFrac = 1f - ((playTimeMs - 5_000f) / 2_000f).coerceIn(0f, 1f)
        if (alphaFrac <= 0.02f) return
        val bgAlpha = (0xBE * alphaFrac).toInt().coerceIn(0, 255)
        val borderAlpha = (0xCC * alphaFrac).toInt().coerceIn(0, 255)
        val textAlpha = (255 * alphaFrac).toInt().coerceIn(0, 255)
        val accent = if (slope.boostActive) 0x2DD4BF else 0x60A5FA
        ArcadeArt.drawGlassPill(
            canvas,
            cx - 410f, 166f, cx + 410f, 232f,
            28f,
            (bgAlpha shl 24) or 0x0C1A32,
            (borderAlpha shl 24) or accent,
            3f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("Lean left or right to steer toward fish!", "به چپ یا راست خم شو تا ماهی‌ها را بگیری!"),
            cx, 211f, 34f,
            (textAlpha shl 24) or 0xFFFFFF,
            outlineColor = (textAlpha shl 24) or 0x081326,
            outlineWidth = 4f,
        )
    }

    private fun drawRowItems(canvas: Canvas, cx: Float, nowMs: Long) {
        val rowList = slope.rows as? List<IceRow> ?: slope.rows.toList()
        val timeSec = nowMs / 1000f
        for (i in rowList.indices.reversed()) {
            val row = rowList[i]
            val rowT = slope.progress(row)
            val depth = rowT * rowT
            val y = 425f + depth * 510f
            val span = 210f + depth * 225f
            val radius = span * PenguinParadeLogic.ITEM_HALF_WIDTH * (0.45f + 0.34f * depth)
            val targetX = cx + span * row.fish
            val bankX = cx + span * row.bank

            drawSnowbank(canvas, bankX, y, radius)

            val phase = (row.arrives % 10_000L) * 0.002f
            when (row.kind) {
                IceRowKind.BOOST_GATE -> drawBoostGate(canvas, targetX, y, radius, depth, timeSec, hints.show("penguin-boost", row.arrives))
                IceRowKind.GOLDEN_FISH -> {
                    val facing = if (row.fish > 0) -1f else 1f
                    drawFishCharacter(
                        canvas = canvas,
                        cx = targetX,
                        cy = y,
                        radius = radius,
                        depth = depth,
                        phase = phase,
                        timeSec = timeSec,
                        facing = facing,
                        golden = true,
                        isSalmon = true,
                        bitmap = assets.fishGolden,
                        showValue = hints.show("penguin-golden", row.arrives),
                    )
                }
                IceRowKind.NORMAL -> {
                    val isSalmon = ((row.arrives / 100L).toInt() and 1) == 0
                    val facing = when {
                        row.fish > 0 -> -1f
                        row.fish < 0 -> 1f
                        isSalmon -> 1f
                        else -> -1f
                    }
                    drawFishCharacter(
                        canvas = canvas,
                        cx = targetX,
                        cy = y,
                        radius = radius,
                        depth = depth,
                        phase = phase,
                        timeSec = timeSec,
                        facing = facing,
                        golden = false,
                        isSalmon = isSalmon,
                        bitmap = if (isSalmon) assets.fishSalmon else assets.fishArcticBlue,
                    )
                }
            }
        }
    }

    private fun drawSnowbank(canvas: Canvas, x: Float, y: Float, radius: Float) {
        shadowPaint.color = 0x52091E38
        shadowRect.set(x - radius * 1.05f, y + radius * 0.22f, x + radius * 1.05f, y + radius * 0.72f)
        canvas.drawOval(shadowRect, shadowPaint)

        val bmp = assets.snowbankIce
        if (bmp != null) {
            val aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1)
            val w = radius * 2.25f
            val h = w * aspect
            drawRect.set(x - w * 0.5f, y - h * 0.56f, x + w * 0.5f, y + h * 0.44f)
            canvas.drawBitmap(bmp, null, drawRect, bitmapPaint)
            return
        }

        // Vector glacier snowbank & angular ice crystals fallback
        crystalPath.rewind()
        crystalPath.moveTo(x - radius * 0.36f, y + radius * 0.04f)
        crystalPath.lineTo(x - radius * 0.14f, y - radius * 0.84f)
        crystalPath.lineTo(x + radius * 0.08f, y - radius * 0.94f)
        crystalPath.lineTo(x + radius * 0.30f, y - radius * 0.46f)
        crystalPath.lineTo(x + radius * 0.50f, y + radius * 0.04f)
        crystalPath.close()
        fishFillPaint.color = 0xFF38BDF8.toInt()
        canvas.drawPath(crystalPath, fishFillPaint)

        crystalPath.rewind()
        crystalPath.moveTo(x - radius * 0.10f, y - radius * 0.02f)
        crystalPath.lineTo(x + radius * 0.08f, y - radius * 0.94f)
        crystalPath.lineTo(x + radius * 0.22f, y - radius * 0.32f)
        crystalPath.close()
        fishFillPaint.color = 0xFFBAE6FD.toInt()
        canvas.drawPath(crystalPath, fishFillPaint)

        // Sculpted layered snowdrift base
        fishFillPaint.color = 0xFFD9EEF8.toInt()
        shadowRect.set(x - radius * 0.96f, y - radius * 0.28f, x + radius * 0.96f, y + radius * 0.48f)
        canvas.drawOval(shadowRect, fishFillPaint)
        fishFillPaint.color = 0xFFFFFFFF.toInt()
        shadowRect.set(x - radius * 0.82f, y - radius * 0.36f, x + radius * 0.70f, y + radius * 0.26f)
        canvas.drawOval(shadowRect, fishFillPaint)
    }

    private fun drawBoostGate(canvas: Canvas, x: Float, y: Float, radius: Float, depth: Float, timeSec: Float, showLabel: Boolean) {
        val pulse = 1f + sin(timeSec * 8f) * 0.07f
        ringPaint.color = 0x665EEAD4
        ringPaint.strokeWidth = (6f + depth * 6f)
        canvas.drawCircle(x, y, radius * 1.12f * pulse, ringPaint)

        val bmp = assets.boostGate
        if (bmp != null) {
            val aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1)
            val w = radius * 2.40f * pulse
            val h = w * aspect
            drawRect.set(x - w * 0.5f, y - h * 0.54f, x + w * 0.5f, y + h * 0.46f)
            canvas.drawBitmap(bmp, null, drawRect, bitmapPaint)
        } else {
            shapes.ring(canvas, 0xFF2DD4BF.toInt(), Point(x, y), radius * 0.95f * pulse, 9f + depth * 8f)
            shapes.circle(canvas, 0x445EEAD4, Point(x, y), radius * 0.82f * pulse)
        }
        if (showLabel) ArcadeArt.drawDisplayText(canvas, tr("BOOST +2", "شتاب +۲"), x, y + radius * 0.72f + 12f, 15f + depth * 17f, 0xFF99F6E4.toInt(), outlineWidth = 3.5f)
    }

    private fun drawFishCharacter(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        depth: Float,
        phase: Float,
        timeSec: Float,
        facing: Float,
        golden: Boolean,
        isSalmon: Boolean,
        bitmap: Bitmap?,
        showValue: Boolean = false,
    ) {
        val bob = sin(timeSec * 7.5f + phase) * radius * 0.14f
        val tilt = sin(timeSec * 6.2f + phase) * 9f * facing
        val swimStretch = 1f + sin(timeSec * 10f + phase) * 0.045f
        val fishY = cy - radius * 0.18f + bob

        // Water-ice splash ripple & soft shadow right on the chute
        shadowPaint.color = if (golden) 0x58B45309 else 0x4A0C2D4D
        shadowRect.set(cx - radius * 0.82f, cy + radius * 0.24f, cx + radius * 0.82f, cy + radius * 0.54f)
        canvas.drawOval(shadowRect, shadowPaint)
        ringPaint.color = if (golden) 0x80FDE047.toInt() else 0x5AE0F2FE
        ringPaint.strokeWidth = 2.5f + depth * 2f
        shadowRect.set(cx - radius * 0.95f, cy + radius * 0.16f, cx + radius * 0.95f, cy + radius * 0.56f)
        canvas.drawOval(shadowRect, ringPaint)

        // Radiant golden halo & orbiting sparkles for trophy fish
        if (golden) {
            val haloPulse = 1f + sin(timeSec * 8f + phase) * 0.08f
            shadowPaint.color = 0x4CFACC15
            canvas.drawCircle(cx, fishY, radius * 1.18f * haloPulse, shadowPaint)
            ringPaint.color = 0xB8FDE047.toInt()
            ringPaint.strokeWidth = 3f + depth * 3f
            canvas.drawCircle(cx, fishY, radius * 1.05f * haloPulse, ringPaint)
            for (s in 0 until 3) {
                val ang = timeSec * 3.6f + s * (2f * PI.toFloat() / 3f) + phase
                val sx = cx + cos(ang) * radius * 1.12f
                val sy = fishY + sin(ang) * radius * 0.72f
                ArcadeArt.drawStar(canvas, sx, sy, radius * 0.19f, radius * 0.08f, 0xFFFFF59D.toInt(), Color.WHITE, 1.5f)
            }
        }

        canvas.save()
        canvas.translate(cx, fishY)
        canvas.rotate(tilt)
        canvas.scale(facing * swimStretch, 2f - swimStretch)

        if (bitmap != null) {
            val aspect = bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1)
            val w = radius * (if (golden) 2.52f else 2.38f)
            val h = w * aspect
            drawRect.set(-w * 0.5f, -h * 0.5f, w * 0.5f, h * 0.5f)
            canvas.drawBitmap(bitmap, null, drawRect, bitmapPaint)
        } else {
            val wag = sin(timeSec * 14f + phase) * 0.16f
            drawAnatomicalFishVector(canvas, radius * 0.92f, golden, isSalmon, wag)
        }
        canvas.restore()

        if (golden && showValue && depth > 0.22f) {
            val pillW = 36f + depth * 26f
            val pillH = 16f + depth * 10f
            val pillY = fishY - radius * 0.85f
            pillRect.set(cx - pillW, pillY - pillH, cx + pillW, pillY + pillH)
            meterPaint.color = 0xE678350F.toInt()
            canvas.drawRoundRect(pillRect, pillH, pillH, meterPaint)
            meterStrokePaint.color = 0xFFFACC15.toInt()
            canvas.drawRoundRect(pillRect, pillH, pillH, meterStrokePaint)
            ArcadeArt.drawDisplayText(canvas, "+3", cx, pillY + pillH * 0.55f, 16f + depth * 12f, 0xFFFEF08A.toInt(), outlineWidth = 3f)
        }
    }

    /** Anatomical cubic-Bezier fish fallback facing +X when bitmap assets aren't loaded (e.g. headless unit tests). */
    private fun drawAnatomicalFishVector(
        canvas: Canvas,
        r: Float,
        golden: Boolean,
        isSalmon: Boolean,
        wagFrac: Float,
    ) {
        val bodyColor = when {
            golden -> 0xFFFBBF24.toInt()
            isSalmon -> 0xFFFB923C.toInt()
            else -> 0xFF38BDF8.toInt()
        }
        val backColor = when {
            golden -> 0xFFD97706.toInt()
            isSalmon -> 0xFFEA580C.toInt()
            else -> 0xFF0284C7.toInt()
        }
        val finColor = when {
            golden -> 0xFFF59E0B.toInt()
            isSalmon -> 0xFFC2410C.toInt()
            else -> 0xFF0369A1.toInt()
        }
        val bellyColor = when {
            golden -> 0xFFFEF08A.toInt()
            else -> 0xFFF1F5F9.toInt()
        }

        // Flared forked V-tail fin with dynamic swimming wag
        val tailTipY = r * wagFrac
        fishTailPath.rewind()
        fishTailPath.moveTo(-r * 0.68f, 0f)
        fishTailPath.lineTo(-r * 1.28f, -r * 0.52f + tailTipY)
        fishTailPath.quadTo(-r * 0.96f, tailTipY * 0.5f, -r * 1.28f, r * 0.52f + tailTipY)
        fishTailPath.close()
        fishFillPaint.color = finColor
        canvas.drawPath(fishTailPath, fishFillPaint)

        // Sculpted curved dorsal fin on top
        fishFinPath.rewind()
        fishFinPath.moveTo(-r * 0.30f, -r * 0.34f)
        fishFinPath.quadTo(-r * 0.04f, -r * 0.82f, r * 0.24f, -r * 0.38f)
        fishFinPath.close()
        canvas.drawPath(fishFinPath, fishFillPaint)

        // Small ventral fin underneath
        fishFinPath.rewind()
        fishFinPath.moveTo(-r * 0.22f, r * 0.36f)
        fishFinPath.quadTo(-r * 0.14f, r * 0.66f, r * 0.06f, r * 0.42f)
        fishFinPath.close()
        canvas.drawPath(fishFinPath, fishFillPaint)

        // Tapered streamlined body
        fishBodyPath.rewind()
        fishBodyPath.moveTo(r * 0.96f, 0f)
        fishBodyPath.cubicTo(r * 0.62f, -r * 0.54f, -r * 0.30f, -r * 0.50f, -r * 0.74f, 0f)
        fishBodyPath.cubicTo(-r * 0.30f, r * 0.50f, r * 0.62f, r * 0.54f, r * 0.96f, 0f)
        fishBodyPath.close()
        fishFillPaint.color = bodyColor
        canvas.drawPath(fishBodyPath, fishFillPaint)

        // Bright belly highlight arc
        fishBodyPath.rewind()
        fishBodyPath.moveTo(r * 0.76f, r * 0.10f)
        fishBodyPath.cubicTo(r * 0.40f, r * 0.46f, -r * 0.28f, r * 0.42f, -r * 0.60f, r * 0.08f)
        fishBodyPath.cubicTo(-r * 0.18f, r * 0.24f, r * 0.34f, r * 0.24f, r * 0.76f, r * 0.10f)
        fishBodyPath.close()
        fishFillPaint.color = bellyColor
        canvas.drawPath(fishBodyPath, fishFillPaint)

        // Dorsal shading stripe
        fishStrokePaint.color = backColor
        fishStrokePaint.strokeWidth = r * 0.10f
        canvas.drawLine(r * 0.44f, -r * 0.24f, -r * 0.44f, -r * 0.22f, fishStrokePaint)

        // Pectoral side fin
        fishFinPath.rewind()
        fishFinPath.moveTo(r * 0.24f, r * 0.08f)
        fishFinPath.quadTo(-r * 0.06f, r * 0.30f, r * 0.02f, r * 0.02f)
        fishFinPath.close()
        fishFillPaint.color = finColor
        canvas.drawPath(fishFinPath, fishFillPaint)

        // Gill cover curve + smiling mouth
        fishStrokePaint.color = backColor
        fishStrokePaint.strokeWidth = (r * 0.055f).coerceAtLeast(2f)
        drawRect.set(r * 0.14f, -r * 0.26f, r * 0.46f, r * 0.26f)
        canvas.drawArc(drawRect, -55f, 110f, false, fishStrokePaint)
        canvas.drawLine(r * 0.72f, r * 0.08f, r * 0.90f, r * 0.02f, fishStrokePaint)

        // Scale crescent accents
        fishStrokePaint.color = bellyColor
        fishStrokePaint.strokeWidth = (r * 0.035f).coerceAtLeast(1.5f)
        for (col in 0..2) {
            val sx = r * (0.14f - col * 0.22f)
            drawRect.set(sx - r * 0.08f, -r * 0.12f, sx + r * 0.08f, r * 0.06f)
            canvas.drawArc(drawRect, -65f, 130f, false, fishStrokePaint)
        }

        // Glossy fish eye with catchlight
        fishFillPaint.color = Color.WHITE
        canvas.drawCircle(r * 0.56f, -r * 0.09f, r * 0.13f, fishFillPaint)
        fishFillPaint.color = 0xFF0F172A.toInt()
        canvas.drawCircle(r * 0.58f, -r * 0.09f, r * 0.075f, fishFillPaint)
        fishFillPaint.color = Color.WHITE
        canvas.drawCircle(r * 0.60f, -r * 0.12f, r * 0.03f, fishFillPaint)
    }

    private fun drawPenguinHero(canvas: Canvas, cx: Float, nowMs: Long) {
        val px = cx + slope.position * 430f
        val py = 910f
        val lean = slope.currentLeanInput
        val tiltDeg = lean * 22f + (if (slope.slipRemainingMs > 0L) sin(playTimeMs / 45f) * 18f else 0f)
        val bounce = sin(nowMs / 130f) * 4f

        // Dynamic carving snow-powder wake (heavier on the outer edge while steering)
        val leftSpray = 1f + (-lean).coerceAtLeast(0f) * 0.65f
        val rightSpray = 1f + lean.coerceAtLeast(0f) * 0.65f
        shadowPaint.color = 0x440B1E38
        shadowRect.set(px - 108f, py + 52f, px + 108f, py + 92f)
        canvas.drawOval(shadowRect, shadowPaint)

        shapes.circle(canvas, 0xD8FFFFFF.toInt(), Point(px - 68f * leftSpray, py + 56f), 20f * leftSpray)
        shapes.circle(canvas, 0x90E0F2FE.toInt(), Point(px - 102f * leftSpray, py + 72f), 14f * leftSpray)
        shapes.circle(canvas, 0xD8FFFFFF.toInt(), Point(px + 68f * rightSpray, py + 56f), 20f * rightSpray)
        shapes.circle(canvas, 0x90E0F2FE.toInt(), Point(px + 102f * rightSpray, py + 72f), 14f * rightSpray)

        if (slope.boostActive) {
            shadowPaint.color = 0x542DD4BF
            canvas.drawCircle(px, py - 8f, 138f, shadowPaint)
            ringPaint.color = 0xB899F6E4.toInt()
            ringPaint.strokeWidth = 5f
            canvas.drawCircle(px, py - 8f, 126f, ringPaint)
        }

        canvas.save()
        canvas.translate(px, py + bounce)
        canvas.rotate(tiltDeg)

        val bmp = assets.penguinHero
        if (bmp != null) {
            val aspect = bmp.height.toFloat() / bmp.width.coerceAtLeast(1)
            val w = 248f
            val h = w * aspect
            drawRect.set(-w * 0.5f, -12f - h * 0.5f, w * 0.5f, -12f + h * 0.5f)
            canvas.drawBitmap(bmp, null, drawRect, bitmapPaint)
        } else {
            drawPenguinVector(canvas, nowMs)
        }
        canvas.restore()
    }

    private fun drawPenguinVector(canvas: Canvas, nowMs: Long) {
        val flap = sin(nowMs / 140f) * 14f
        shapes.line(canvas, 0xFF1E293B.toInt(), Point(-68f, -14f), Point(-116f, 14f + flap), 26f)
        shapes.line(canvas, 0xFF1E293B.toInt(), Point(68f, -14f), Point(116f, 14f - flap), 26f)
        shapes.circle(canvas, 0xFF1E293B.toInt(), Point(0f, 0f), 92f)
        shapes.circle(canvas, 0xFFF4F9FF.toInt(), Point(0f, 24f), 64f)

        // Orange webbed feet peeking bottom edges
        for (side in SIDES) {
            shapes.circle(canvas, 0xFFF97316.toInt(), Point(side * 42f, 80f), 16f)
        }

        // Scarf
        val scarfWave = sin(nowMs / 130f) * 14f
        shapes.line(canvas, 0xFFEF4444.toInt(), Point(-46f, -42f), Point(52f, -42f), 20f)
        shapes.line(canvas, 0xFFFACC15.toInt(), Point(-22f, -42f), Point(26f, -42f), 12f)
        shapes.line(canvas, 0xFFEF4444.toInt(), Point(38f, -42f), Point(90f, -10f + scarfWave), 16f)

        // Head, eyes with catchlights, pointed triangular beak
        shapes.circle(canvas, 0xFF1E293B.toInt(), Point(0f, -88f), 66f)
        for (side in SIDES) {
            shapes.circle(canvas, 0xFFF4F9FF.toInt(), Point(side * 22f, -94f), 19f)
            shapes.circle(canvas, 0xFF0F172A.toInt(), Point(side * 20f, -94f), 8f)
            shapes.circle(canvas, Color.WHITE, Point(side * 20f + 3f, -97f), 3f)
        }
        beakPath.rewind()
        beakPath.moveTo(-18f, -76f)
        beakPath.lineTo(18f, -76f)
        beakPath.lineTo(0f, -52f)
        beakPath.close()
        fishFillPaint.color = 0xFFF59E0B.toInt()
        canvas.drawPath(beakPath, fishFillPaint)
    }

    private fun drawLeanBalanceGauge(canvas: Canvas, cx: Float) {
        val gaugeY = 1044f
        val halfW = 166f
        val halfH = 11f

        gaugeRect.set(cx - halfW, gaugeY - halfH, cx + halfW, gaugeY + halfH)
        meterPaint.color = 0xD20C1A32.toInt()
        canvas.drawRoundRect(gaugeRect, halfH, halfH, meterPaint)
        meterStrokePaint.color = if (slope.boostActive) 0xCC5EEAD4.toInt() else 0x8893C5FD.toInt()
        canvas.drawRoundRect(gaugeRect, halfH, halfH, meterStrokePaint)

        // Center tick mark
        dividerPaint.color = 0x99BAE6FD.toInt()
        dividerPaint.strokeWidth = 3f
        canvas.drawLine(cx, gaugeY - halfH + 3f, cx, gaugeY + halfH - 3f, dividerPaint)

        // L / R labels flanking the track
        meterTextPaint.typeface = DisplayFont.uiBold
        meterTextPaint.textSize = 20f
        meterTextPaint.color = 0xCCE0F2FE.toInt()
        val labelOffset = if (AppLocale.isPersian) 30f else 22f
        canvas.drawText(AppLocale.digits(tr("L", "چپ")), cx - halfW - labelOffset, gaugeY + 7f, meterTextPaint)
        canvas.drawText(AppLocale.digits(tr("R", "راست")), cx + halfW + labelOffset, gaugeY + 7f, meterTextPaint)

        // Live balance indicator puck
        val puckX = cx + slope.currentLeanInput.coerceIn(-1f, 1f) * (halfW - 22f)
        meterPaint.color = if (slope.boostActive) 0x662DD4BF else 0x6638BDF8
        canvas.drawCircle(puckX, gaugeY, 17f, meterPaint)
        meterPaint.color = if (slope.boostActive) 0xFF5EEAD4.toInt() else 0xFF7DD3FC.toInt()
        canvas.drawCircle(puckX, gaugeY, 11f, meterPaint)
        meterPaint.color = Color.WHITE
        canvas.drawCircle(puckX, gaugeY, 4.5f, meterPaint)
    }

    private fun drawAurora(canvas: Canvas, t: Float) {
        for (band in 0..2) {
            path.rewind()
            path.moveTo(0f, 150f + band * 26f)
            for (step in 0..6) {
                val x = step * (GameSpace.WIDTH / 6f)
                val y = 140f + band * 26f + sin(t * 2f * PI.toFloat() + step * 0.9f + band) * 26f
                path.lineTo(x, y)
            }
            path.lineTo(GameSpace.WIDTH, 275f)
            path.lineTo(0f, 275f)
            path.close()
            paint.color = AURORA_COLORS[band]
            canvas.drawPath(path, paint)
        }
    }

    private companion object {
        const val TRACKING_GRACE_MS = 900L
        const val CHUTE_TOP_Y = 435f
        const val CHUTE_TOP_HALF = 260f
        const val CHUTE_BOT_HALF = 710f
        val LANE_DIVS = floatArrayOf(-0.35f, 0.35f)
        val SIDES = intArrayOf(-1, 1)
        val AURORA_COLORS = intArrayOf(0x282DD4BF, 0x2438BDF8, 0x20A78BFA)
    }
}
