package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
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
    canvas: android.graphics.Canvas, x: Float, y: Float, radius: Float, direction: Float, count: Int,
    next: Int, stowed: List<TrailThrow>, brush: android.graphics.Paint, bounds: android.graphics.RectF,
) {
    val old = brush.alpha
    for (index in 0 until minOf(count, TrailThrow.entries.size - 1)) {
        val kind = stowed.getOrNull(index) ?: TrailThrow.entries[(next + index - stowed.size) % TrailThrow.entries.size]
        val image = icon(kind) ?: continue
        val cx = x + direction * (1.55f + index * .92f) * radius
        val r = .47f * radius
        brush.alpha = 225 - index * 38
        bounds.set(cx - r, y - r, cx + r, y + r)
        canvas.drawBitmap(image, null, bounds, brush)
    }
    brush.alpha = old
}
