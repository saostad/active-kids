package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import java.io.IOException

/** Flat pictures of Trail Dash: the characters' portraits and the signs on the instruments. The world itself is in world.bin. */
internal class TrailDashAssets(
    private val portraits: Map<TrailCharacter, Bitmap>,
    val propCoin: Bitmap?,
    val iconBoost: Bitmap?,
    val iconZap: Bitmap?,
    val iconMagnet: Bitmap?,
    private val throws: Map<TrailThrow, Bitmap> = emptyMap(),
) {
    /** The same mint corner as the supply crate. Held and queued weapons share
     * this frame. An incoming weapon never uses inventory art. */
    fun drawSupply(canvas: Canvas, kind: TrailThrow, x: Float, y: Float, r: Float, alpha: Int, paint: Paint, rect: RectF) {
        val savedColor = paint.color
        val savedStyle = paint.style
        paint.style = Paint.Style.FILL
        fun panel(width: Float, color: Int) {
            paint.color = color
            canvas.drawRoundRect(x - width, y - width, x + width, y + width, r * .32f, r * .32f, paint)
        }
        panel(r, 0xFF062139.toInt())
        panel(.93f * r, if (alpha == 255) 0xFF55FFE1.toInt() else 0xFF448B94.toInt())
        panel(.81f * r, 0xFF12518A.toInt())
        icon(kind)?.let {
            rect.set(x - .78f * r, y - .78f * r, x + .78f * r, y + .78f * r)
            paint.alpha = alpha
            canvas.drawBitmap(it, null, rect, paint)
        }
        val cx = x + r * .72f
        val cy = y - r * .72f
        val b = r * .45f
        paint.color = 0xFF04293B.toInt()
        canvas.drawRoundRect(cx - b, cy - b, cx + b, cy + b, b * .28f, b * .28f, paint)
        paint.color = 0xFF008659.toInt()
        canvas.drawRoundRect(cx - b * .83f, cy - b * .83f, cx + b * .83f, cy + b * .83f, b * .2f, b * .2f, paint)
        paint.color = Color.WHITE
        canvas.drawRect(cx - .64f*b, cy - .21f*b, cx + .64f*b, cy + .21f*b, paint)
        canvas.drawRect(cx - .21f*b, cy - .64f*b, cx + .21f*b, cy + .64f*b, paint)
        paint.color = savedColor
        paint.style = savedStyle
    }

    fun portrait(character: TrailCharacter): Bitmap? = portraits[character]
    fun icon(throwable: TrailThrow): Bitmap? = throws[throwable]

    companion object {
        private var cachedContext: Context? = null
        private var cached: TrailDashAssets? = null

        fun load(context: Context?): TrailDashAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val loaded = TrailDashAssets(
                    portraits = TrailCharacter.entries.mapNotNull { character ->
                        decode(appCtx, "runner_${character.name.lowercase()}.webp")?.let { character to it }
                    }.toMap(),
                    propCoin = decode(appCtx, "prop_coin.webp"),
                    iconBoost = decode(appCtx, "icon_boost.webp"),
                    iconZap = decode(appCtx, "icon_zap.webp"),
                    iconMagnet = decode(appCtx, "icon_magnet.webp"),
                    throws = TrailThrow.entries.mapNotNull { kind -> decode(appCtx, "icon_${kind.name.lowercase()}.webp")?.let { kind to it } }.toMap(),
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? {
            val notices = (context as? ActiveKidsApp)?.notices
            val bitmap = try {
                context.assets.open("trail_dash/$name").use(BitmapFactory::decodeStream)
            } catch (e: IOException) {
                notices?.error("trail-art-$name",
                    tr("Some Trail Dash art could not load. Reinstall Active Kids to restore it.", "بعضی تصویرهای «مسیر دویدن» باز نشدند. برنامه را دوباره نصب کنید."),
                    "trail-dash", "Could not open Trail Dash artwork", e, mapOf("asset" to name))
                null
            }
            if (bitmap == null) {
                notices?.fallback("trail-art-fallback-$name",
                    tr("Trail Dash is using simplified artwork.", "«مسیر دویدن» با تصویرهای ساده اجرا می‌شود."),
                    "trail-dash", "load artwork", "missing or invalid bitmap", "simplified artwork", mapOf("asset" to name))
            }
            return bitmap
        }

        private val EMPTY = TrailDashAssets(emptyMap(), null, null, null, null)
    }
}

/** Small previews follow the same rotation as the launcher. The large icon is next. */
internal fun TrailDashAssets.drawReserve(
    canvas: Canvas, x: Float, y: Float, radius: Float, direction: Float, count: Int,
    next: Int, stowed: List<TrailThrow>, brush: Paint, bounds: RectF,
) {
    for (index in 0 until minOf(count, TrailThrow.entries.size - 1)) {
        val kind = stowed.getOrNull(index) ?: TrailThrow.entries[(next + index - stowed.size) % TrailThrow.entries.size]
        val cx = x + direction * (1.55f + index * .92f) * radius
        val r = .47f * radius
        drawSupply(canvas, kind, cx, y, r, 225 - index * 38, brush, bounds)
    }
}
