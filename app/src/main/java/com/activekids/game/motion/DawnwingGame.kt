package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.activekids.ActiveKidsApp
import com.activekids.core.NoticeCenter
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.game.levelScore
import com.activekids.settings.AppSettings
import java.io.IOException
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/** Decode the layered scenery off the game thread. Publish one complete set per round. */
private class DawnArt(context: Context?) {
    @Volatile var ready = context == null
        private set
    private val images = mutableMapOf<String, Bitmap>()
    operator fun get(name: String) = images[name]

    init {
        if (context != null) {
            val app = context.applicationContext
            thread(name = "Dawnwing artwork") { decode(app, (app as? ActiveKidsApp)?.notices ?: NoticeCenter()) }
        }
    }

    private fun decode(source: Context, notices: NoticeCenter) {
        val keys = listOf("lock", "cage", "light", "thorn", "rotor") +
            (0..2).flatMap { listOf("sky$it", "land$it", "body$it", "wing$it") }
        for (key in keys) {
            try {
                images[key] = source.assets.open("dawnwing/$key.webp").use { BitmapFactory.decodeStream(it) }
                    ?: throw IOException("Invalid Dawnwing art")
            } catch (e: IOException) {
                notices.error("dawn-art-$key",
                    tr("Dawnwing artwork is missing. Reinstall the game.", "تصاویر بال سپیده ناقص است. بازی را دوباره نصب کن."),
                    "dawnwing", "decode $key", e)
                notices.fallback("dawn-basic",
                    tr("Dawnwing is using simple icons.", "بال سپیده با نشانه‌های ساده اجرا می‌شود."),
                    "dawnwing", "load $key", e.javaClass.simpleName, "vector shapes")
            }
        }
        ready = true
    }
}

internal class DawnwingGame(settings: AppSettings, sound: SoundFx, context: Context?, private val twins: Boolean = false) :
    TimedMotionGame(settings, sound) {
    override val kind = GameKind.DAWNWING
    override val countdownCaption get() = if (twins) tr("Two cages · Switch height and fire again", "دو قفس! ارتفاعت را عوض کن و دوباره شلیک کن")
        else tr("Hands up or down to fly · Bring together to fire",
        "دست‌ها بالا و پایین برای پرواز، نزدیک هم برای شلیک")
    internal val flight = DawnFlight(settings.mechanics.dawn, settings.roundSeconds * 1000L, settings.maxPlayers, twins)
    private val art = DawnArt(context)
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, 0x10163A, 24, 42, 76)
    private val brushes = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val box = RectF()
    private val gold = 0xFFFFCE51.toInt()
    private val aqua = 0xFF5BFFF6.toInt()
    private val rose = 0xFFFF493F.toInt()
    private val colors = listOf(gold, aqua, rose, Color.WHITE).associateWith {
        PorterDuffColorFilter(it, PorterDuff.Mode.SRC_IN)
    }
    private val themes = listOf(SoundFx.Music.DAWN_MEADOW, SoundFx.Music.DAWN_HOLLOW, SoundFx.Music.DAWN_FORGE)
        .map { kind.levelScore(settings, it) }
    override val currentMusicPlaylist get() = if (musicActive) themes[flight.sky.ordinal] else emptyList()
    override val currentMusic get() = currentMusicPlaylist.firstOrNull()
    override val mistakes get() = flight.mistakes
    override val objective get() = flight.rescued
    override val wave get() = flight.sky.ordinal + 1
    override val showWavePill get() = false
    override val showPlayerScorePills get() = false
    override val waitingTitle get() = tr("Preparing the sky", "آماده‌سازی آسمان")
    override val waitingCaption get() = countdownCaption

    override fun readyToPlay(poses: Map<Int, MotionPose>) = art.ready
    override fun extractPose(player: TrackedPlayer, transform: FrameTransform, visibility: Float) =
        if (player.isCoasting) null else player.motionPose(transform, visibility)

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        if (dtMs <= 0) return false
        flight.advance(dtMs, poses)
        for (d in flight.dragons) scores[d.slot] = d.saved
        for (sound in flight.sounds) when (sound) {
            DawnFlight.Effect.SHOT -> cue(SoundFx.Sfx.DAWN_SPARK)
            DawnFlight.Effect.FREE -> cue(SoundFx.Sfx.DAWN_FREE)
            DawnFlight.Effect.CRACK -> if (DawnFlight.Effect.FREE !in flight.sounds) cue(SoundFx.Sfx.DAWN_CRACK)
            DawnFlight.Effect.BUMP -> cue(SoundFx.Sfx.DAWN_BUMP)
        }
        return false
    }

    private val clock get() = flight.time / 1000f

    private fun Canvas.image(name: String, x: Float, y: Float, w: Float, h: Float, alpha: Int = 255) {
        val bitmap = art[name]
        if (bitmap != null) {
            box.set(x, y, x + w, y + h)
            brushes.alpha = alpha
            drawBitmap(bitmap, null, box, brushes)
            return
        }
        pen.color = when (name) {
            "thorn" -> rose
            "lock" -> gold
            "body1" -> 0xFFFF915C.toInt()
            "body0", "body2" -> aqua
            else -> 0x98364864.toInt()
        }
        drawOval(x, y, x + w, y + h, pen)
    }

    private fun Canvas.glow(x: Float, y: Float, r: Float, color: Int, opacity: Float = 1f) {
        if (art["light"] == null) return
        brushes.colorFilter = colors[color]
        image("light", x-r, y-r, r*2, r*2, (opacity.coerceIn(0f, 1f)*255).toInt())
        brushes.colorFilter = null
    }

    private fun Canvas.line(x: Float, y: Float, u: Float, v: Float, width: Float, color: Int) {
        pen.color = color
        pen.strokeWidth = width
        drawLine(x, y, u, v, pen)
    }

    private fun Canvas.ring(x: Float, y: Float, radius: Float, width: Float, color: Int) {
        pen.style = Paint.Style.STROKE
        pen.color = color
        pen.strokeWidth = width
        drawCircle(x, y, radius, pen)
        pen.style = Paint.Style.FILL
    }

    private fun Canvas.world(zone: Int, alpha: Int) {
        val w = GameSpace.WIDTH
        val h = GameSpace.HEIGHT
        val sky = chapterBackdrop
        if (sky == null) image("sky$zone", 0f, 0f, w, h, alpha)
        else {
            box.set(0f, 0f, w, h)
            brushes.alpha = alpha
            drawBitmap(sky, null, box, brushes)
        }
        val scroll = (clock * 74f) % w
        for (i in 0..1) {
            val x = i * w - scroll
            image("land$zone", x, 0f, w, h, alpha)
            if (zone == 0) {
                withSave {
                    rotate(clock * 32f, x + 310f, 647f)
                    image("rotor", x + 177f, 514f, 266f, 266f, alpha)
                }
                for (island in ISLANDS) {
                    val px = x + island.first
                    val py = island.second
                    for (k in 0..7) {
                        val yy = py + (clock * 296f + k * 43f) % 280f
                        val xx = px + (k * 29f) % 42f
                        line(xx, yy, xx, yy + 26f, 3f, 0xB9CCFEFF.toInt())
                    }
                }
            }
            if (zone == 2) for ((cx, cy) in GEARS) {
                withSave {
                    translate(x + cx, cy)
                    rotate(22f * clock)
                    for (j in 0 until 14) {
                        rotate(360f / 14)
                        line(0f, -85f, 0f, -122f, 30f, 0xFF362337.toInt())
                        line(0f, -87f, 0f, -117f, 12f, 0xFFB25A40.toInt())
                    }
                    ring(0f, 0f, 78f, 41f, 0xFF402338.toInt())
                    ring(0f, 0f, 88f, 8f, 0xFFFB9143.toInt())
                    for (j in 0..5) {
                        rotate(60f)
                        line(0f, 0f, 0f, 67f, 16f, 0xFF44253E.toInt())
                    }
                    ring(0f, 0f, 18f, 15f, 0xFFFFAC57.toInt())
                }
            }
        }
    }

    private fun Canvas.background() {
        val zone = flight.sky.ordinal
        val shift = (flight.time - flight.durationMs * zone / themes.size) / flight.rules.effectMs.toFloat()
        stage.backdrop(this) {
            if (zone > 0 && shift < 1f) world(zone - 1, 255)
            world(zone, if (zone == 0) 255 else (shift * 255).toInt().coerceIn(0, 255))
        }
        // Windblown motes, cave fireflies, then rising embers.
        val color = when (zone) { 1 -> aqua; 2 -> rose; else -> gold }
        for (i in 1..35) {
            val x = 1960f - ((i * 283f + clock * (114 + i * 4)) % 2000f)
            val y = 1110f - ((i * 409f + clock * (if (zone == 2) 118 else 13)) % 1140f) + 16f * sin(clock + i)
            glow(x, y, 20f, color, .58f)
            pen.color = 0xB3FFF5BC.toInt()
            drawCircle(x, y, (i % 4 + 1).toFloat(), pen)
        }
    }

    private fun Canvas.dragon(x: Float, y: Float, skin: Int, scale: Float, angle: Float, recent: Boolean) = withSave {
        translate(x, y)
        rotate(angle)
        scale(scale, scale)
        val stroke = sin(clock * (7.4f + skin) + skin)
        val fold = .74f + .24f * cos(clock * (7.4f + skin) + skin)
        fun wing(back: Boolean) = withSave {
            translate(if (back) 26f else 7f, if (back) 4f else 15f)
            rotate((if (back) 24f else -3f) + stroke * 28f)
            scale(if (back) .83f else .98f, fold)
            image("wing$skin", -165f, -134f, 180f, 150f)
        }
        wing(true)
        image("body$skin", -160f, -110f, 320f, 220f)
        wing(false)
        if (recent) glow(144f, 0f, 92f, gold)
    }

    private fun Canvas.drawTarget(t: DawnFlight.Target) {
        val x = flight.x(t)
        val y = flight.y(t)
        if (t.thorn) {
            glow(x, y, 150f + 24f * sin(clock * 11f), rose)
            withSave {
                rotate(clock * 64f, x, y)
                image("thorn", x-84, y-84, 168f, 168f)
            }
            ArcadeArt.drawDisplayText(this, "!", x, y+23f, 69f, Color.WHITE, outlineWidth = 4f)
            if (hints.show("thorn", t.id)) {
                ArcadeArt.drawOutlinedText(this, tr("Dodge", "جاخالی"), x, y+117f, 33f, Color.WHITE)
            }
            return
        }
        if (twins) {
            val mate = flight.targets.firstOrNull { it !== t && !it.thorn && it.id == t.id }
            if (mate != null && t.lane < mate.lane) {
                line(x, y, x, flight.y(mate), 4f, 0x99FFE3A3.toInt())
            }
        }
        val pulse = t.struck?.let { (1f - (flight.time - it) / 320f).coerceAtLeast(0f) } ?: 0f
        val aligned = flight.dragons.any { it.present && flight.sight(it) === t }
        glow(x, y, if (aligned) 185f else 128f, gold, if (aligned) .95f else .5f)
        withSave {
            translate(x, y)
            rotate((4f + 11f * pulse) * sin(clock * 3f + t.id))
            image("cage", -112f, -181f, 224f, 248f)
            if (t.seals == 1) {
                image("lock", -49f, -63f, 98f, 105f)
            } else {
                image("lock", -77f, -53f, 80f, 86f)
                image("lock", -3f, -53f, 80f, 86f)
            }
        }
        if (aligned) {
            for (sign in SIDES) {
                val at = x + sign * (105f + 6f * sin(clock * 8f))
                for (dir in SIDES) {
                    line(at, y, at + sign * 20f, y + dir * 20f, 15f, 0xFF52294B.toInt())
                    line(at, y, at + sign * 20f, y + dir * 20f, 8f, gold)
                }
            }
        }
    }

    private fun Canvas.fly(d: DawnFlight.Dragon) {
        val color = if (d.slot == 0) aqua else gold
        val x = d.x
        val y = d.y
        val recent = flight.time - (d.fired ?: -1000L) < 175L
        val recoil = d.bumped?.let { (1f - (flight.time-it) / 460f).coerceAtLeast(0f) } ?: 0f
        val target = flight.sight(d)
        val end = target?.let { flight.x(it) } ?: (d.nose + 365f)
        val tint = if (target == null) 0x88FFFFFF.toInt() else color
        var u = d.nose + 32f
        pen.color = tint
        while (u < end - 58f) {
            drawCircle(u, y, if (target == null) 3f else 5f, pen)
            u += 39f
        }
        if (d.armed) glow(d.nose, y, 54f, color)
        dragon(x, y, d.slot, .8f, (d.climb * 6f).coerceIn(-17f, 17f) + 24f * recoil * sin(recoil * 7f), recent)
        if (participants.size > 1) {
            ArcadeArt.drawOutlinedText(this, AppLocale.playerTag(d.slot) + "  " + AppLocale.num(d.saved),
                x, y+118f, 31f, Palette.player(d.slot), outlineWidth = 5f)
        }
        fun wrist(hand: Point?) {
            if (hand == null) return
            glow(hand.x, hand.y, 48f, color, .72f)
            ring(hand.x, hand.y, 16f, 4f, color)
        }
        wrist(d.handL)
        wrist(d.handR)
    }

    private fun Canvas.bolt(b: DawnFlight.Spark) {
        val x = b.x(flight.time, flight.sparkSpeed)
        val y = b.y(x)
        val hue = if (b.owner == 0) aqua else gold
        val tail = (x-149f).coerceAtLeast(b.from)
        line(tail, b.y(tail), x, y, 21f, hue)
        line(tail, b.y(tail), x, y, 8f, Color.WHITE)
        glow(x, y, 92f, hue)
        pen.color = Color.WHITE
        drawCircle(x, y, 18f, pen)
    }

    private fun Canvas.burst(e: DawnFlight.Flash) {
        val age = (flight.time - e.at).toFloat() / flight.rules.effectMs
        val free = e.kind == DawnFlight.Effect.FREE
        val hue = when (e.kind) {
            DawnFlight.Effect.SHOT -> aqua
            DawnFlight.Effect.BUMP -> rose
            else -> gold
        }
        val t = (age * if (free) 1.6f else 3.8f).coerceAtMost(1f)
        if (t < 1f) {
            glow(e.x, e.y, 200f, hue, 1f-t)
            for (i in 0..15) {
                val angle = i * PI.toFloat() * .125f
                val distance = (1f - (1f-t)*(1f-t)) * (if (free) 175f else 80f) * (.6f + i%4*.18f)
                val x = e.x + cos(angle) * distance
                val y = e.y + sin(angle) * distance + t*t * 115f
                line(x, y, x + cos(angle)*20f, y + sin(angle)*20f, 11f*(1f-t), hue)
            }
        }
        if (free) {
            val x = e.x + age * 410f
            val y = e.y - 76f - 140f * sin(PI.toFloat()*age) - 80f * age
            glow(x, y, 123f, gold, .8f)
            dragon(x, y, 2, .54f * (1f - age * age * age), -23f + 26f * age, false)
        }
    }

    override fun drawPlay(canvas: Canvas) = with(canvas) {
        background()
        for (t in flight.targets) drawTarget(t)
        for (d in flight.dragons) if (d.present) fly(d)
        for (b in flight.bolts) bolt(b)
        for (e in flight.effects) burst(e)
        val active = flight.dragons.firstOrNull { it.present && it.armed && flight.sight(it) != null }
            ?: flight.dragons.firstOrNull { it.present && it.armed }
            ?: flight.dragons.firstOrNull { it.present }
        val aligned = active?.let(flight::sight)
        val cage = aligned ?: flight.targets.firstOrNull { !it.thorn && flight.x(it) > DawnFlight.SNOUT + (active?.x ?: 0f) }
        val text = when {
            active != null && (active.handL == null || active.handR == null) ->
                tr("Show both hands", "هر دو دستت را نشان بده")
            active != null && cage != null && hints.show("lock-${cage.sky}", cage.id) -> when {
                !active.armed -> tr("Open your arms", "دست‌ها را باز کن")
                aligned == null -> tr("Move both hands up or down", "دست‌ها را بالا یا پایین ببر")
                aligned.seals == 2 -> tr("Clap twice", "دو بار دست بزن")
                else -> tr("Bring hands together", "دست‌ها را به هم نزدیک کن")
            }
            else -> null
        }
        if (text != null) {
            ArcadeArt.drawGlassPill(this, 594f, 957f, 1326f, 1047f, 37f, 0xDC111933.toInt(), gold, 3f)
            ArcadeArt.drawOutlinedText(this, text, 960f, 1017f, 43f, Color.WHITE, outlineWidth = 3f)
        }
    }

    companion object {
        private val SIDES = intArrayOf(-1, 1)
        private val ISLANDS = listOf(139f to 797f, 938f to 887f, 1455f to 711f)
        private val GEARS = listOf(190f to 778f, 795f to 865f, 1530f to 680f)
    }
}
