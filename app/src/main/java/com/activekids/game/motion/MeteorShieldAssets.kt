package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import java.io.IOException

internal class MeteorShieldAssets(
    val nebula: Bitmap?,
    val meteor: Bitmap?,
    val station: Bitmap?,
    val interceptor: Bitmap?,
    val crystal: Bitmap?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: MeteorShieldAssets? = null

        fun load(context: Context?): MeteorShieldAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val loaded = MeteorShieldAssets(
                    nebula = decode(appCtx, "outpost.webp"),
                    meteor = decode(appCtx, "meteor.webp"),
                    station = null,
                    interceptor = decode(appCtx, "interceptor.webp"),
                    crystal = decode(appCtx, "crystal.webp"),
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("meteor_shield/$name").use(BitmapFactory::decodeStream)
                ?: throw IOException("Unreadable artwork")
        } catch (e: IOException) {
            (context.applicationContext as? ActiveKidsApp)?.notices?.fallback("meteor-art",
                tr("Moon artwork unavailable. Reinstall to restore it.", "تصاویر ماه در دسترس نیست. برنامه را دوباره نصب کنید."),
                "meteor", "Load $name", e.javaClass.simpleName, "simple background or object")

            null
        }

        internal val EMPTY = MeteorShieldAssets(null, null, null, null, null)
    }
}
