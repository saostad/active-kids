package com.activekids.game.bubblepop

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RadialGradient
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.audio.VoiceCue
import com.activekids.game.ArcadeArt
import com.activekids.game.Game
import com.activekids.game.GameEffects
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.GameSummary
import com.activekids.game.HandTrail
import com.activekids.game.Hands
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.motion.SeeThroughStage
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.LimbInputMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

class BubblePopGame(settings: AppSettings, private val sound: SoundFx, context: Context? = null) : Game {
    override val kind = GameKind.BUBBLE_POP

    private val limbMode = settings.limbInputMode
    private val logic = BubblePopLogic(
        BubblePopConfig(
            roundMs = settings.roundSeconds * 1000L,
            countdownMs = settings.countdownSeconds * 1000L,
            spawnPerSecond = settings.bubblesPerSecond,
            bubbleRadius = GameSpace.HEIGHT * settings.bubbleSizePercent / 100f,
            handRadius = GameSpace.HEIGHT * settings.handRadiusPercent / 100f,
            riseMs = (settings.bubbleRiseSeconds * 1000).toLong(),
            players = settings.maxPlayers,
            buttHitsSpiky = limbMode == LimbInputMode.BUTT_ONLY,
        ),
        GameSpace.WIDTH,
        GameSpace.HEIGHT,
    )
    private val handRadius = GameSpace.HEIGHT * settings.handRadiusPercent / 100f
    override val musicActive get() = logic.phase == BubblePhase.PLAYING
    private var announcedStart = false
    private var lastWave = 1
    private var ambientTimerMs = 0L
    /** Game time for animation (sunbeams, rainbow ring, urchin spin): it only advances in [update], so it freezes on pause. */
    private var clockMs = 0L
    private val art = BubblePopAssets.load(context)
    private val reefStage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x03142A, topAlpha = 0x48, bottomAlpha = 0x8C)
    private val feverStage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x1E0A2E, topAlpha = 0x50, bottomAlpha = 0x96)
    private val sprite = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val spriteDst = RectF()
    private var hands: List<HandPoint> = emptyList()
    private val handTrails = Array(settings.maxPlayers.coerceAtLeast(1) * 5) { HandTrail(8) }
    private val fx = GameEffects()

    internal val activeBubbles: List<Bubble> get() = logic.bubbles

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val bubbleFilm = Array(BubblePopLogic.BUBBLE_COLORS) { index ->
        val tint = Palette.bubble(index)
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(-0.18f, -0.22f, 1.35f,
                intArrayOf(ColorUtils.setAlphaComponent(tint, 44), ColorUtils.setAlphaComponent(tint, 92),
                    ColorUtils.blendARGB(tint, Color.WHITE, 0.48f), tint),
                floatArrayOf(0f, 0.62f, 0.86f, 1f), Shader.TileMode.CLAMP)
        }
    }
    private val spikePath = Path()

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        hands = if (transform == null) emptyList() else players.flatMap {
            Hands.points(it, transform, settings.landmarkVisibility, settings.limbInputMode)
        }
        clockMs += dtMs
        if (logic.phase == BubblePhase.PLAYING) {
            fx.update(dtMs)
            ambientTimerMs += dtMs
            if (ambientTimerMs >= 160L) {
                ambientTimerMs = 0L
                val rx = 60f + (clockMs % 1800L)
                fx.ambientDrop(rx, GameSpace.HEIGHT - 20f, ParticleStyle.BUBBLE_DROP, 0x8893C5FD.toInt(), vx = 0f, vy = -85f, size = 7f, lifeMs = 2200L)
            }
            hands.forEachIndexed { idx, hand ->
                if (idx < handTrails.size) handTrails[idx].record(hand.x, hand.y)
            }
        }

        val events = logic.update(dtMs, hands)
        if (musicActive && !announcedStart) {
            announcedStart = true
            if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
            sound.speak(VoiceCue.COUNT_GO, interrupt = true)
        }
        if (logic.phase == BubblePhase.PLAYING && logic.wave > lastWave) {
            lastWave = logic.wave
            fx.popup(tr("WAVE ${logic.wave}!", "موج ${logic.wave}!"), GameSpace.WIDTH / 2f, 290f, 0xFF7DD3FC.toInt(), 64f, 1100L)
            if (settings.soundOn) sound.play(SoundFx.Sfx.POWERUP)
        }
        for (detail in logic.lastPopDetails) {
            if (detail.kind == BubbleKind.SPIKY) {
                fx.burst(detail.x, detail.y, ParticleStyle.EMBER, 14, 0xFFFB7185.toInt(), speed = 340f, size = 14f)
                fx.shake(12f, 220L)
                fx.flash(0xFFEF4444.toInt(), 65, 160L)
                fx.popup(
                    if (detail.byButt) tr("OUCH! SPIKY BUTT!", "آخ! حباب خاردار!") else tr("OUCH! STREAK LOST", "آخ! زنجیره قطع شد"),
                    detail.x,
                    detail.y - 20f,
                    0xFFFCA5A5.toInt(),
                    42f,
                )
                if (settings.soundOn) sound.play(SoundFx.Sfx.HIT)
            } else {
                val color = when {
                    detail.kind == BubbleKind.GOLDEN -> 0xFFFFD166.toInt()
                    detail.kind == BubbleKind.RAINBOW -> 0xFFE879F9.toInt()
                    detail.byButt -> 0xFFFF8FAB.toInt()
                    else -> Palette.player(detail.slot)
                }
                fx.burst(detail.x, detail.y, ParticleStyle.BUBBLE_DROP, 10, color, speed = 300f, size = 13f)
                fx.burst(detail.x, detail.y, ParticleStyle.RING, 1, color, size = 64f, lifeMs = 380L)
                if (detail.byButt) {
                    fx.burst(detail.x, detail.y, ParticleStyle.SPARKLE, 10, 0xFFFF8FAB.toInt(), speed = 340f, size = 15f)
                }
                if (detail.triggeredFever) {
                    fx.confettiShower(GameSpace.WIDTH, 32)
                    fx.flash(0xFFEC4899.toInt(), 75, 220L)
                    val feverMsg = if (detail.byButt) {
                        tr("RAINBOW BOOTY FEVER ×2!", "تب رنگین‌کمانی ویژه ×۲!")
                    } else {
                        tr("RAINBOW FEVER ×2!", "تب رنگین‌کمانی ×۲!")
                    }
                    fx.popup(feverMsg, detail.x, detail.y - 30f, 0xFFFFE066.toInt(), 58f, 1200L)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.FEVER)
                } else if (detail.kind == BubbleKind.GOLDEN) {
                    fx.burst(detail.x, detail.y, ParticleStyle.SPARKLE, 12, 0xFFFFE066.toInt(), speed = 360f, size = 18f)
                    val goldMsg = when {
                        detail.byButt -> tr("+${detail.points} GOLD BUTT POP!", "+${detail.points} طلایی ویژه!")
                        detail.byFoot -> tr("+${detail.points} GOLD KICK!", "+${detail.points} شوت طلایی!")
                        else -> tr("+${detail.points} GOLD!", "+${detail.points} طلایی!")
                    }
                    fx.popup(goldMsg, detail.x, detail.y - 18f, 0xFFFFD166.toInt(), 52f)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
                } else {
                    val label = when {
                        detail.byButt && detail.streak >= 4 -> tr(
                            "BOOTY STREAK ×${detail.streak}! +${detail.points}",
                            "زنجیره ویژه ×${detail.streak}! +${detail.points}",
                        )
                        detail.byButt -> tr("BUTT POP! +${detail.points}", "ضربه ویژه! +${detail.points}")
                        detail.byFoot && detail.streak >= 4 -> tr(
                            "KICK +${detail.points}  ×${detail.streak}",
                            "شوت +${detail.points}  ×${detail.streak}",
                        )
                        detail.byFoot -> tr("KICK +${detail.points}", "شوت +${detail.points}")
                        detail.streak >= 4 -> "+${detail.points}  ×${detail.streak}"
                        else -> "+${detail.points}"
                    }
                    val popColor = when {
                        detail.byButt -> 0xFFFF8FAB.toInt()
                        detail.byFoot -> 0xFFFFE066.toInt()
                        else -> color
                    }
                    fx.popup(label, detail.x, detail.y - 15f, popColor, 44f)
                    if (detail.streak > 0 && detail.streak % 5 == 0 && settings.soundOn) {
                        sound.play(SoundFx.Sfx.COMBO_UP)
                    }
                }
            }
        }
        var popIdx = 0
        for (event in events) {
            when (event) {
                is BubbleEvent.CountdownTick -> {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.TICK)
                    VoiceCue.forCountdown(event.secondsLeft)?.let { sound.speak(it, interrupt = true) }
                }
                is BubbleEvent.Popped -> {
                    val detail = logic.lastPopDetails.getOrNull(popIdx++)
                    if (settings.soundOn) {
                        val sfx = if (detail?.byButt == true && detail.kind != BubbleKind.SPIKY) SoundFx.Sfx.BOING else SoundFx.Sfx.POP
                        sound.play(sfx)
                    }
                }
                BubbleEvent.Go, BubbleEvent.Finished -> Unit
            }
        }
    }

    override fun summary() = GameSummary(
        phase = when (logic.phase) {
            BubblePhase.COUNTDOWN -> "Get ready"
            BubblePhase.PLAYING -> "Playing"
            BubblePhase.FINISHED -> "Finished"
        },
        secondsLeft = logic.secondsLeft,
        scores = logic.scores.toList(),
        streak = logic.currentStreak,
        wave = logic.wave,
        feverActive = logic.feverActive,
        statusBadge = if (logic.wave == 3) tr("BUBBLE STORM!", "توفان حباب!") else null,
    )

    override fun draw(canvas: Canvas) {
        val (sx, sy) = fx.shakeOffset()
        canvas.withSave {
            if (sx != 0f || sy != 0f) translate(sx, sy)
            drawAmbientReef(this)
            drawBubbles(this)
            drawPops(this)
            drawHands(this)
        }
        fx.draw(canvas)
        drawHud(canvas)
        when (logic.phase) {
            BubblePhase.COUNTDOWN -> drawCountdown(canvas)
            BubblePhase.FINISHED -> drawResults(canvas)
            BubblePhase.PLAYING -> Unit
        }
    }

    private fun drawAmbientReef(canvas: Canvas) {
        (if (logic.feverActive) feverStage else reefStage).shade(canvas)
        val t = (clockMs % 6000L) / 6000f
        // Subtle sunbeams at top edges
        fill.color = 0x107DD3FC
        for (i in 0..2) {
            val bx = 260f + i * 620f + sin(t * 2f * PI.toFloat() + i) * 35f
            spikePath.rewind()
            spikePath.moveTo(bx - 60f, 0f)
            spikePath.lineTo(bx + 60f, 0f)
            spikePath.lineTo(bx + 180f, 520f)
            spikePath.lineTo(bx - 160f, 520f)
            spikePath.close()
            canvas.drawPath(spikePath, fill)
        }
    }

    private fun drawBubbles(canvas: Canvas) {
        val pulse = (clockMs % 1200L) / 1200f
        for (b in logic.bubbles) {
            if (drawSprite(canvas, b, pulse)) continue
            when (b.kind) {
                BubbleKind.SPIKY -> {
                    val cx = b.x
                    val cy = b.y
                    val r = b.radius
                    spikePath.rewind()
                    val pts = 16
                    for (i in 0 until pts) {
                        val a = i * 2.0 * PI / pts + pulse * 0.4
                        val rr = if (i % 2 == 0) r * 1.18f else r * 0.78f
                        val px = cx + cos(a).toFloat() * rr
                        val py = cy + sin(a).toFloat() * rr
                        if (i == 0) spikePath.moveTo(px, py) else spikePath.lineTo(px, py)
                    }
                    spikePath.close()
                    fill.color = 0xCC7F1D1D.toInt()
                    canvas.drawPath(spikePath, fill)
                    stroke.color = 0xFFFB7185.toInt()
                    stroke.strokeWidth = 5f
                    canvas.drawPath(spikePath, stroke)
                    ArcadeArt.drawOutlinedText(canvas, "!", cx, cy + 16f, r * 0.7f, 0xFFFEE2E2.toInt(), outlineWidth = 4f)
                }
                BubbleKind.GOLDEN -> {
                    fill.color = 0x55FACC15
                    canvas.drawCircle(b.x, b.y, b.radius * 1.2f, fill)
                    fill.color = 0xCCEAB308.toInt()
                    canvas.drawCircle(b.x, b.y, b.radius, fill)
                    stroke.color = 0xFFFEF08A.toInt()
                    stroke.strokeWidth = b.radius * 0.1f
                    canvas.drawCircle(b.x, b.y, b.radius, stroke)
                    ArcadeArt.drawStar(canvas, b.x, b.y, b.radius * 0.46f, b.radius * 0.21f, 0xFFFFFBEB.toInt())
                }
                BubbleKind.RAINBOW -> {
                    val ringColor = RAINBOW_RING[((pulse * RAINBOW_RING.size).toInt()) % RAINBOW_RING.size]
                    fill.color = ColorUtils.setAlphaComponent(ringColor, 75)
                    canvas.drawCircle(b.x, b.y, b.radius * 1.25f, fill)
                    fill.color = 0xAA312E81.toInt()
                    canvas.drawCircle(b.x, b.y, b.radius, fill)
                    stroke.color = ringColor
                    stroke.strokeWidth = b.radius * 0.12f
                    canvas.drawCircle(b.x, b.y, b.radius, stroke)
                    ArcadeArt.drawOutlinedText(canvas, "2×", b.x, b.y + b.radius * 0.24f, b.radius * 0.65f, Color.WHITE, outlineWidth = 4f)
                }
                BubbleKind.CLUSTER -> {
                    val c = Palette.bubble(b.colorIndex)
                    fill.color = ColorUtils.setAlphaComponent(c, 130)
                    canvas.drawCircle(b.x, b.y, b.radius, fill)
                    stroke.color = Color.WHITE
                    stroke.strokeWidth = b.radius * 0.08f
                    canvas.drawCircle(b.x, b.y, b.radius, stroke)
                    fill.color = ColorUtils.setAlphaComponent(c, 210)
                    canvas.drawCircle(b.x - b.radius * 0.26f, b.y - b.radius * 0.14f, b.radius * 0.24f, fill)
                    canvas.drawCircle(b.x + b.radius * 0.26f, b.y - b.radius * 0.14f, b.radius * 0.24f, fill)
                    canvas.drawCircle(b.x, b.y + b.radius * 0.24f, b.radius * 0.24f, fill)
                }
                else -> {
                    val c = Palette.bubble(b.colorIndex)
                    canvas.withSave {
                        translate(b.x, b.y)
                        scale(b.radius, b.radius)
                        drawCircle(0f, 0f, 1f, bubbleFilm[b.colorIndex])
                    }
                    stroke.color = ColorUtils.setAlphaComponent(c, 245)
                    stroke.strokeWidth = b.radius * 0.085f
                    canvas.drawCircle(b.x, b.y, b.radius, stroke)
                    fill.color = Color.argb(215, 255, 255, 255)
                    canvas.drawCircle(b.x - b.radius * 0.34f, b.y - b.radius * 0.34f, b.radius * 0.16f, fill)
                    fill.color = Color.argb(110, 255, 255, 255)
                    canvas.drawCircle(b.x - b.radius * 0.18f, b.y - b.radius * 0.50f, b.radius * 0.08f, fill)
                }
            }
        }
    }

    /** Draws [b] with its Blender sprite; false when that sprite didn't load, so the vector shape stands in. */
    private fun drawSprite(canvas: Canvas, b: Bubble, pulse: Float): Boolean {
        val bitmap = when (b.kind) {
            BubbleKind.SPIKY -> art.spiky
            BubbleKind.GOLDEN -> art.gold
            BubbleKind.RAINBOW -> art.rainbow
            else -> art.tinted.getOrNull(b.colorIndex)
        } ?: return false
        val wave = sin((pulse + b.id * 0.37f) * 2f * PI.toFloat())
        when (b.kind) {
            BubbleKind.SPIKY -> canvas.withSave {
                // Spike tips reach 1.18 radii, as the vector urchin did; it rocks a little so it looks alive.
                rotate(wave * URCHIN_ROCK_DEGREES, b.x, b.y)
                drawBitmapAt(this, bitmap, b.x, b.y, b.radius * SPIKY_TIP / BubblePopAssets.SPIKY_FILL)
            }
            BubbleKind.GOLDEN -> {
                fill.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), (70 + wave * 30).toInt())
                canvas.drawCircle(b.x, b.y, b.radius * (1.22f + wave * 0.04f), fill)
                drawBitmapAt(canvas, bitmap, b.x, b.y, b.radius / BubblePopAssets.BUBBLE_FILL)
            }
            BubbleKind.RAINBOW -> {
                val ringColor = RAINBOW_RING[((pulse * RAINBOW_RING.size).toInt()) % RAINBOW_RING.size]
                fill.color = ColorUtils.setAlphaComponent(ringColor, 70)
                canvas.drawCircle(b.x, b.y, b.radius * 1.25f, fill)
                drawBitmapAt(canvas, bitmap, b.x, b.y, b.radius / BubblePopAssets.BUBBLE_FILL)
                stroke.color = ringColor
                stroke.strokeWidth = b.radius * 0.07f
                canvas.drawCircle(b.x, b.y, b.radius * 0.98f, stroke)
                ArcadeArt.drawDisplayText(canvas, "2×", b.x, b.y + b.radius * 0.24f, b.radius * 0.7f, Color.WHITE, outlineWidth = 5f)
            }
            BubbleKind.CLUSTER -> {
                drawBitmapAt(canvas, bitmap, b.x, b.y, b.radius / BubblePopAssets.BUBBLE_FILL)
                fill.color = ColorUtils.setAlphaComponent(Palette.bubble(b.colorIndex), 220)
                canvas.drawCircle(b.x - b.radius * 0.26f, b.y - b.radius * 0.1f, b.radius * 0.22f, fill)
                canvas.drawCircle(b.x + b.radius * 0.26f, b.y - b.radius * 0.1f, b.radius * 0.22f, fill)
                canvas.drawCircle(b.x, b.y + b.radius * 0.28f, b.radius * 0.22f, fill)
            }
            else -> canvas.withSave {
                // Soap film wobbles a little as it rises.
                scale(1f + wave * WOBBLE, 1f - wave * WOBBLE, b.x, b.y)
                drawBitmapAt(this, bitmap, b.x, b.y, b.radius / BubblePopAssets.BUBBLE_FILL)
            }
        }
        return true
    }

    private fun drawBitmapAt(canvas: Canvas, bitmap: Bitmap, x: Float, y: Float, half: Float) {
        spriteDst.set(x - half, y - half, x + half, y + half)
        canvas.drawBitmap(bitmap, null, spriteDst, sprite)
    }

    private fun drawPops(canvas: Canvas) {
        for (p in logic.pops) {
            val t = p.ageMs / BubblePopLogic.POP_EFFECT_MS.toFloat()
            val c = if (p.kind == BubbleKind.SPIKY) 0xFFFB7185.toInt() else Palette.player(p.slot)
            stroke.color = ColorUtils.setAlphaComponent(c, ((1f - t) * 255).toInt().coerceIn(0, 255))
            stroke.strokeWidth = 14f * (1f - t) + 2f
            canvas.drawCircle(p.x, p.y, p.radius * (1f + t * 0.9f), stroke)
        }
    }

    private fun drawHands(canvas: Canvas) {
        hands.forEachIndexed { idx, h ->
            val pColor = Palette.player(h.slot)
            if (h.isButt) {
                val r = handRadius * if (limbMode == LimbInputMode.BUTT_ONLY) 1.05f else 0.88f
                if (idx < handTrails.size) handTrails[idx].draw(canvas, 0xFFFF8FAB.toInt(), r * 0.55f)
                ArcadeArt.drawButtBumper(canvas, h.x, h.y, r, pColor, emphasized = limbMode == LimbInputMode.BUTT_ONLY)
            } else {
                val r = if (h.isFoot) handRadius * 0.92f else handRadius
                if (idx < handTrails.size) handTrails[idx].draw(canvas, if (h.isFoot) 0xFFFFE066.toInt() else pColor, r * 0.55f)
                fill.color = ColorUtils.setAlphaComponent(pColor, 48)
                canvas.drawCircle(h.x, h.y, r * 1.28f, fill)
                fill.color = ColorUtils.setAlphaComponent(pColor, 105)
                canvas.drawCircle(h.x, h.y, r, fill)
                stroke.color = if (h.isFoot) 0xFFFFE066.toInt() else Color.WHITE
                stroke.strokeWidth = if (h.isFoot) 5f else 4f
                canvas.drawCircle(h.x, h.y, r, stroke)
                stroke.color = if (h.isFoot) Color.WHITE else pColor
                stroke.strokeWidth = 7f
                canvas.drawCircle(h.x, h.y, r * 0.80f, stroke)
            }
        }
    }

    private fun drawHud(canvas: Canvas) {
        val cx = GameSpace.WIDTH / 2f
        val secs = logic.secondsLeft
        val urgent = secs in 1..10
        ArcadeArt.drawGlassPill(canvas, cx - 190f, 18f, cx + 190f, 106f, 28f, 0xDD111D32.toInt(), if (urgent) 0xFFFB7185.toInt() else kind.accentColor, 3.5f)
        ArcadeArt.drawDisplayText(canvas, "%d:%02d".format(secs / 60, secs % 60), cx, 84f, 58f, if (urgent) 0xFFFFA8B8.toInt() else Color.WHITE, outlineWidth = 6f)

        if (logic.wave > 1) {
            ArcadeArt.drawGlassPill(canvas, 578f, 26f, 744f, 98f, 24f, 0xD8152440.toInt(), kind.secondaryColor, 2.5f)
            ArcadeArt.drawDisplayText(canvas, tr("WAVE ${logic.wave}", "موج ${logic.wave}"), 661f, 76f, 32f, kind.secondaryColor, outlineWidth = 4f)
        }
        if (logic.feverActive) {
            ArcadeArt.drawGlassPill(canvas, 1176f, 26f, 1342f, 98f, 24f, 0xE642124D.toInt(), 0xFFE879F9.toInt(), 3f)
            val feverSec = (logic.feverRemainingMs + 999L) / 1000L
            ArcadeArt.drawDisplayText(canvas, tr("×2 · ${feverSec}s", "×۲ · ${feverSec} ث"), 1259f, 75f, 28f, 0xFFF5D0FE.toInt(), outlineWidth = 4f)
        }

        val scores = logic.scores
        val pillW = 200f
        val gap = 22f
        val totalW = scores.size * pillW + (scores.size - 1).coerceAtLeast(0) * gap
        val startX = cx - totalW / 2f
        scores.forEachIndexed { slot, score ->
            val l = startX + slot * (pillW + gap)
            val r = l + pillW
            val pColor = Palette.player(slot)
            ArcadeArt.drawGlassPill(canvas, l, 118f, r, 174f, 22f, 0xD8101C30.toInt(), pColor, 2.5f)
            ArcadeArt.drawDisplayText(canvas, "${AppLocale.playerTag(slot)}  $score", (l + r) / 2f, 161f, 38f, pColor, outlineWidth = 4f)
        }
    }

    private fun drawCountdown(canvas: Canvas) {
        val cx = GameSpace.WIDTH / 2f
        val cy = 485f
        ArcadeArt.drawGlassPill(canvas, 390f, 230f, 1530f, 815f, 48f, 0xD20F1C33.toInt(), kind.accentColor, 4f)
        val heading = if (AppLocale.isPersian) kind.title else kind.title.uppercase()
        ArcadeArt.drawDisplayText(canvas, heading, cx, 298f, 40f, kind.accentColor, outlineWidth = 4f)
        ArcadeArt.drawDisplayText(canvas, logic.countdownSecondsLeft.toString(), cx, cy + 60f, 195f, 0xFFFFE066.toInt(), outlineWidth = 10f)
        val subtitle = when (limbMode) {
            LimbInputMode.BUTT_ONLY -> tr(
                "BUTT ONLY! Wiggle & bump bubbles with your butt!",
                "فقط با نشیمنگاه! تکان بخور و حباب‌ها را بترکان!",
            )
            LimbInputMode.FEET_ONLY -> tr(
                "FEET ONLY! Kick bubbles — dodge spiky urchins!",
                "فقط با پا! به حباب‌ها شوت بزن — مراقب خاردارها باش!",
            )
            LimbInputMode.HANDS_ONLY -> tr(
                "Pop bubbles with hands — dodge spiky urchins!",
                "حباب‌ها را با دست بترکان — مراقب خاردارها باش!",
            )
            LimbInputMode.HANDS_AND_FEET -> tr(
                "Pop & kick bubbles — dodge spiky urchins!",
                "با دست و پا حباب بترکان — مراقب خاردارها باش!",
            )
            LimbInputMode.HANDS_FEET_BUTT -> tr(
                "Pop with hands, feet, or BUTT — dodge spiky urchins!",
                "با دست، پا یا نشیمنگاه حباب بترکان — مراقب خاردارها باش!",
            )
        }
        ArcadeArt.drawOutlinedText(canvas, subtitle, cx, 718f, 44f, Color.WHITE, outlineWidth = 5f)
    }

    private fun drawResults(canvas: Canvas) {
        fill.color = Color.argb(170, 0, 0, 0)
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, fill)
        ArcadeArt.drawDisplayText(canvas, tr("TIME'S UP!", "وقت تمام شد!"), GameSpace.WIDTH / 2f, 360f, 140f, Color.WHITE, outlineWidth = 10f)
    }

    private companion object {
        /** How far the urchin's spike tips reach, in bubble radii (the hit circle is one radius). */
        const val SPIKY_TIP = 1.18f
        /** How much a soap bubble squashes and stretches as it wobbles. */
        const val WOBBLE = 0.035f
        const val URCHIN_ROCK_DEGREES = 9f
        val RAINBOW_RING = intArrayOf(0xFFF472B6.toInt(), 0xFF60A5FA.toInt(), 0xFF4ADE80.toInt(), 0xFFFACC15.toInt())
    }
}
