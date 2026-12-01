package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import androidx.core.graphics.withRotation
import com.activekids.R
import com.activekids.audio.SoundFx
import com.activekids.game.GameKind
import com.activekids.game.ParticleStyle
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.sin

internal object StreetZombieArt {
    private var sheet: Bitmap? = null
    private val src = Rect()
    private val dst = RectF()
    private val paint = Paint().apply { isFilterBitmap = false }

    fun draw(canvas: Canvas, context: Context?, cx: Float, feet: Float, height: Float, costume: Int, age: Long, alpha: Int = 255) {
        val resources = context?.resources ?: return
        val bitmap = sheet ?: BitmapFactory.decodeResource(resources, R.drawable.zombie_walk).also { sheet = it }
        val beat = ((age / 155L) % 4).toInt()
        val frame = if (beat == 3) 1 else beat
        val width = bitmap.width / 3
        val row = bitmap.height / 6
        src.set(frame * width, costume * row, (frame + 1) * width, (costume + 1) * row)
        val half = height * width / row / 2
        dst.set(cx - half, feet - height, cx + half, feet)
        paint.alpha = alpha
        canvas.drawBitmap(bitmap, src, dst, paint)
    }
}

internal class ZombieStreetGame(settings: AppSettings, sound: SoundFx, private val context: Context?) :
    TimedMotionGame(settings, sound) {
    override val kind = GameKind.ZOMBIE_STREET
    override val countdownCaption = "Step to move. Point to aim. Kick or hip bump to fire!"
    override val waitingCaption = "Step back until your shoulders, hips and feet are visible"
    override val scoreSound = SoundFx.Sfx.REEF_ZAP
    private val fullReach = settings.duckCenterPercent / 100f
    private val lockMargin = settings.zombieAimLockPercent / 100f
    private val controls = DuckControls(fullReach, settings.duckMiddlePercent / 100f,
        settings.duckKickPercent / 100f, settings.duckBumpPercent / 100f)
    private val street = ZombieStreetLogic((settings.zombieApproachSeconds * 1000).toLong(),
        (settings.zombieIntervalSeconds * 1000).toLong(), (settings.zombiePulseSeconds * 1000).toLong(),
        (settings.zombieProtectionSeconds * 1000).toLong(), settings.roundSeconds * 1000L, settings.zombieFinalSpeed)
    private val background = context?.let { BitmapFactory.decodeResource(it.resources, R.drawable.zombie_street) }
    private val bounds = RectF()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val mint = 0xFFB5FFF1.toInt()
    private val shotgun = context?.let { BitmapFactory.decodeResource(it.resources, R.drawable.zombie_shotgun) }
    private var aim = StreetAim.from(StreetAim.CENTER, null, fullReach)
    private val shake = settings.zombieShake
    private var lastContact: StreetWalker? = null
    internal val targetZone get() = 4 + (street.walkers.firstOrNull()?.side ?: 0)
    internal val simulateShot get() = street.walkers.firstOrNull()?.id?.rem(5) != 0
    override val mistakes get() = street.impacts

    override fun extractPose(player: TrackedPlayer, transform: FrameTransform, visibility: Float) =
        player.motionPose(transform, visibility)

    override fun readyToPlay(poses: Map<Int, MotionPose>): Boolean {
        val pose = poses[0]
        val visible = pose?.leftLeg?.ankle != null && pose.rightLeg?.ankle != null
        if (!visible) {
            controls.update(null)
            aim = StreetAim(aim.stanceX, aim.stanceX, null)
        }
        return visible
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        val previous = street.cleared
        val pose = poses.getValue(0)
        val move = controls.update(pose)
        // The feet stay planted during a hip bump, so a firing gesture won't slide the stock sideways.
        val stanceX = (checkNotNull(pose.leftLeg?.ankle).x + checkNotNull(pose.rightLeg?.ankle).x) / 2f
        aim = StreetAim.from(stanceX, controls.horizontalReach, fullReach, aim.side, lockMargin)
        if (move != null) street.fire(aim)?.let { shot ->
            fx.burst(shot.origin.x, shot.origin.y, ParticleStyle.EMBER, 7, kind.secondaryColor,
                speed = 215f, size = 10f, lifeMs = 150L)
            cue(SoundFx.Sfx.STONE_CRACK)
        }
        street.advance(dtMs, onShot = { pulse, hit ->
            if (hit) {
                scores[0]++
                fx.burst(pulse.x, pulse.y, ParticleStyle.SPARKLE, 18, mint)
                fx.popup("+1", pulse.x, pulse.y - 35f, mint, 58f, 650L)
            } else fx.popup("Miss", pulse.x, pulse.y, Color.WHITE, 40f, 550L)
        }, onContact = { walker, damaged ->
            lastContact = walker
            fx.shake(shake, 320L)
            cue(if (damaged) SoundFx.Sfx.POND_IMPACT else SoundFx.Sfx.SHIELD)
        }, onSpawn = { cue(SoundFx.Sfx.ROAR) })
        return street.cleared > previous
    }

    override fun drawPlay(canvas: Canvas) {
        val now = street.now
        drawStreet(canvas, now)
        for (i in street.walkers.indices.reversed()) drawWalker(canvas, street.walkers[i], now)
        val aimed = aim.side
        val target = aimed?.let(street::nearest)
        val (aimX, aimY) = street.sight(aim)
        if (aimed != null) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 5f
            paint.color = if (target == null) Color.WHITE else mint
            for (i in 0..3) canvas.drawArc(aimX - 42f, aimY - 42f, aimX + 42f, aimY + 42f, i * 90f + 14f, 56f, false, paint)
            paint.style = Paint.Style.FILL
            canvas.drawCircle(aimX, aimY, 4f, paint)
        }
        val gun = StreetGun(aim.stanceX, aimX, aimY)
        shotgun?.let { image ->
            val halfWidth = gun.length * image.width / image.height * .5f
            bounds.set(gun.baseX - halfWidth, gun.baseY - gun.length, gun.baseX + halfWidth, gun.baseY)
            paint.color = Color.WHITE
            canvas.withRotation(gun.rotation, gun.baseX, gun.baseY) {
                drawBitmap(image, null, bounds, paint)
            }
        }
        paint.strokeCap = Paint.Cap.ROUND
        for (pulse in street.pulses) {
            val t = (now - pulse.fired).toFloat() / (pulse.arrives - pulse.fired).coerceAtLeast(1)
            val tail = (t - 0.28f).coerceAtLeast(0f)
            val (startX, startY) = pulse.origin
            val dx = pulse.x - startX
            val dy = pulse.y - startY
            paint.color = mint
            paint.strokeWidth = 13f - 7f * t
            canvas.drawLine(startX + dx * tail, startY + dy * tail, startX + dx * t, startY + dy * t, paint)
            canvas.drawCircle(startX + dx * t, startY + dy * t, 12f - 4f * t, paint)
        }
        val hint = when {
            aimed == null -> "Point left or right"
            !controls.ready -> "Set both feet down to fire again"
            target != null -> "Locked  •  Kick or hip bump to fire"
            else -> "Point toward an alley"
        }
        label(canvas, hint, 960f, 792f, 36f, if (target == null) Color.WHITE else mint)
        lastContact?.let { walker ->
            val fade = (1f - (now - walker.arrives) / 390f).coerceIn(0f, 1f)
            if (fade > 0f) {
                drawWalker(canvas, walker, walker.arrives, (255 * fade).toInt())
                paint.color = Color.argb((fade * 82).toInt(), 238, 100, 45)
                canvas.drawRect(0f, 0f, 1920f, 1080f, paint)
                paint.color = Color.argb((fade * 230).toInt(), 255, 210, 160)
                paint.strokeWidth = 14f * fade
                val x = walker.x(walker.arrives)
                for (i in -1..1) canvas.drawLine(x + i * 75, 360f, x + i * 84 - 135f, 665f, paint)
            }
        }
    }

    private fun drawWalker(canvas: Canvas, walker: StreetWalker, time: Long, alpha: Int = 255) {
        val x = walker.x(time)
        val y = walker.feet(time)
        val h = walker.height(time)
        paint.color = 0x99101B29.toInt()
        canvas.drawOval(x - h * .35f, y - h * .055f, x + h * .35f, y + h * .055f, paint)
        StreetZombieArt.draw(canvas, context, x, y, h, walker.costume, time - walker.born, alpha)
    }

    private fun drawStreet(canvas: Canvas, now: Long) {
        val stride = now / 360f
        val sway = sin(stride) * 7f
        val bob = sin(stride * 2f) * 4f
        bounds.set(-10f + sway, -6f + bob, 1930f + sway, 1086f + bob)
        paint.color = Color.WHITE
        background?.let { canvas.drawBitmap(it, null, bounds, paint) }
        // Reflector posts start near the vanishing point and pass the player's shoulders.
        for (i in 0 until 5) {
            val distance = (5f + i - (now / 2300f) % 5f) % 5f
            val z = 1f / (0.5f + distance * 2f)
            val ground = 574f + 434f * z + bob
            for (sign in -1..1 step 2) {
                val x = 960f + sign * 890f * z + sway
                paint.color = 0xFF192A36.toInt()
                canvas.drawRoundRect(x - 12f * z, ground - 110f * z, x + 12f * z, ground,
                    5f * z, 5f * z, paint)
                paint.color = 0xFFD89C60.toInt()
                canvas.drawRect(x - 11f * z, ground - 95f * z, x + 11f * z, ground - 81f * z, paint)
            }
        }
        // Reflective curb studs fan out from the vanishing point as the player walks.
        for (i in 0 until 12) {
            val depth = ((i + now / 650f) % 12) / 12f
            val z = depth * depth
            val y = 580f + 555f * z + bob
            paint.color = Color.argb((z * 165).toInt(), 245, 163, 84)
            for (sign in -1..1 step 2) {
                val x = 960f + sign * (30f + 1270f * z) + sway
                canvas.drawOval(x - z * 16f, y, x + z * 16f, y + 4f * z, paint)
            }
        }
    }
}
