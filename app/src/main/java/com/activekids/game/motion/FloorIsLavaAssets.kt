package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached visual sprites, textures, volcanic sky backdrop, and display font for Floor Is Lava. */
internal class FloorIsLavaAssets(
    val volcano: Bitmap?,
    val gemSapphire: Bitmap?,
    val gemEmerald: Bitmap?,
    val gemGold: Bitmap?,
    val crownRelic: Bitmap?,
    val iconFire: Bitmap?,
    val iconShield: Bitmap?,
    val rockBoulder: Bitmap?,
    val tileLava: Bitmap?,
    val tileStone: Bitmap?,
    val fxFlame1: Bitmap?,
    val fxFlame2: Bitmap?,
    val fxCrack: Bitmap?,
    val fxSmoke: Bitmap?,
    val fxSpark: Bitmap?,
    val lavaBg: Bitmap?,
    val displayTypeface: Typeface?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: FloorIsLavaAssets? = null

        fun load(context: Context?): FloorIsLavaAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = runCatching {
                    Typeface.createFromAsset(appCtx.assets, "fruit_punch/LuckiestGuy-Regular.ttf")
                }.getOrNull()
                val loaded = FloorIsLavaAssets(
                    volcano = decode(appCtx, "volcano.webp"),
                    gemSapphire = decode(appCtx, "gem_sapphire.webp"),
                    gemEmerald = decode(appCtx, "gem_emerald.webp"),
                    gemGold = decode(appCtx, "gem_gold.webp"),
                    crownRelic = decode(appCtx, "crown_relic.webp"),
                    iconFire = decode(appCtx, "icon_fire.webp"),
                    iconShield = decode(appCtx, "icon_shield.webp"),
                    rockBoulder = decode(appCtx, "rock_boulder.webp"),
                    tileLava = decode(appCtx, "tile_lava.webp"),
                    tileStone = decode(appCtx, "tile_stone.webp"),
                    fxFlame1 = decode(appCtx, "fx_flame_1.webp"),
                    fxFlame2 = decode(appCtx, "fx_flame_2.webp"),
                    fxCrack = decode(appCtx, "fx_crack.webp"),
                    fxSmoke = decode(appCtx, "fx_smoke.webp"),
                    fxSpark = decode(appCtx, "fx_spark.webp"),
                    lavaBg = decode(appCtx, "lava_bg.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("floor_is_lava/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = FloorIsLavaAssets(
            null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
