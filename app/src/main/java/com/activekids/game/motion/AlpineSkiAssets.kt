package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached 3D alpine props, particles, and display font for Alpine Ski. */
internal class AlpineSkiAssets(
    val skis: Bitmap?,
    val skier: Bitmap?,
    val pineTree: Bitmap?,
    val rock: Bitmap?,
    val snowflake: Bitmap?,
    val flag: Bitmap?,
    val trophy: Bitmap?,
    val cocoa: Bitmap?,
    val mountain: Bitmap?,
    val fxSpark: Bitmap?,
    val fxSnow: Bitmap?,
    val realPine: Bitmap?,
    val realAlpineRock: Bitmap?,
    val displayTypeface: Typeface?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: AlpineSkiAssets? = null

        fun load(context: Context?): AlpineSkiAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val font = runCatching {
                    Typeface.createFromAsset(appCtx.assets, "fruit_punch/LuckiestGuy-Regular.ttf")
                }.getOrNull()
                val loaded = AlpineSkiAssets(
                    skis = decode(appCtx, "skis.webp"),
                    skier = decode(appCtx, "skier.webp"),
                    pineTree = decode(appCtx, "pine_tree.webp"),
                    rock = decode(appCtx, "rock.webp"),
                    snowflake = decode(appCtx, "snowflake.webp"),
                    flag = decode(appCtx, "flag.webp"),
                    trophy = decode(appCtx, "trophy.webp"),
                    cocoa = decode(appCtx, "cocoa.webp"),
                    mountain = decode(appCtx, "mountain.webp"),
                    fxSpark = decode(appCtx, "fx_spark.webp"),
                    fxSnow = decode(appCtx, "fx_snow.webp"),
                    realPine = decode(appCtx, "real_pine.webp"),
                    realAlpineRock = decode(appCtx, "real_alpine_rock.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("alpine_ski/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = AlpineSkiAssets(
            null, null, null, null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
