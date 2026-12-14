package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import com.activekids.ActiveKidsApp
import com.activekids.R
import com.activekids.i18n.tr

/**
 * Zombie Street's own art kit: the Bangers display font and the Blender shell, supply crate, heart and shield
 * (tools/blender/render_street_props.sh). Anything missing falls back to the plain HUD with a notice.
 */
internal class ZombieStreetAssets private constructor(
    val font: Typeface?, val shell: Bitmap?, val crate: Bitmap?, val heart: Bitmap?, val shield: Bitmap?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: ZombieStreetAssets? = null
        private val EMPTY = ZombieStreetAssets(null, null, null, null, null)

        fun load(context: Context?): ZombieStreetAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val loaded = ZombieStreetAssets(
                    font = font(appCtx),
                    shell = decode(appCtx, R.drawable.zombie_shell, "zombie_shell"),
                    crate = decode(appCtx, R.drawable.zombie_crate, "zombie_crate"),
                    heart = decode(appCtx, R.drawable.zombie_heart, "zombie_heart"),
                    shield = decode(appCtx, R.drawable.zombie_shield, "zombie_shield"),
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun font(context: Context): Typeface? = try {
            Typeface.createFromAsset(context.assets, "zombie_street/Bangers-Regular.ttf")
        } catch (e: RuntimeException) {
            (context as? ActiveKidsApp)?.notices?.error(
                "zombie-font",
                tr(
                    "Zombie Street is using the standard font. Reinstall Active Kids to restore its lettering.",
                    "خیابان زامبی از فونت استاندارد استفاده می‌کند. برای بازگردانی فونت اصلی، برنامه را دوباره نصب کنید.",
                ),
                "zombie-street", "Could not load the Zombie Street font", e, mapOf("asset" to "Bangers-Regular.ttf"),
            )
            null
        }

        private fun decode(context: Context, id: Int, name: String): Bitmap? =
            BitmapFactory.decodeResource(context.resources, id) ?: null.also {
                (context as? ActiveKidsApp)?.notices?.fallback(
                    "zombie-art-fallback-$name",
                    tr("Zombie Street is using simplified artwork.", "خیابان زامبی از تصاویر ساده استفاده می‌کند."),
                    "zombie-street", "load artwork", "missing or invalid bitmap", "simplified artwork", mapOf("asset" to name),
                )
            }
    }
}
