package com.activekids.game.motion

import com.activekids.game.DisplayFont
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import java.io.IOException

/** Cached visual sprites, splat decals, particle textures, and display font for Fruit Punch. */
internal class FruitPunchAssets(
    val watermelon: Bitmap?,
    val orange: Bitmap?,
    val apple: Bitmap?,
    val strawberry: Bitmap?,
    val kiwi: Bitmap?,
    val mango: Bitmap?,
    val pineapple: Bitmap?,
    val banana: Bitmap?,
    val pinata: Bitmap?,
    val bomb: Bitmap?,
    val boxingGlove: Bitmap?,
    val punchCup: Bitmap?,
    val dojoLantern: Bitmap?,
    val blossomPetal: Bitmap?,
    val iconFreeze: Bitmap?,
    val iconFire: Bitmap?,
    val fxCollision: Bitmap?,
    val iconStar: Bitmap?,
    val splats: List<Bitmap>,
    val slash1: Bitmap?,
    val slash2: Bitmap?,
    val spark: Bitmap?,
    val smoke: Bitmap?,
    val orchard: Bitmap?,
    val displayTypeface: Typeface?,
) {
    fun fruitBitmap(kind: FruitKind): Bitmap? = when (kind) {
        FruitKind.WATERMELON -> watermelon
        FruitKind.ORANGE -> orange
        FruitKind.APPLE -> apple
        FruitKind.STRAWBERRY -> strawberry
        FruitKind.KIWI -> kiwi
        FruitKind.MANGO -> mango
        FruitKind.PINEAPPLE -> pineapple
        FruitKind.FREEZE_BANANA -> banana
        FruitKind.PINATA -> pinata
        FruitKind.BOMB -> bomb
    }

    companion object {
        private var cachedContext: Context? = null
        private var cached: FruitPunchAssets? = null

        fun load(context: Context?): FruitPunchAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val splatList = (0..4).mapNotNull { decode(appCtx, "splat_$it.webp") }
                val font = DisplayFont.load(appCtx)
                val loaded = FruitPunchAssets(
                    watermelon = decode(appCtx, "fruit_watermelon.webp"),
                    orange = decode(appCtx, "fruit_orange.webp"),
                    apple = decode(appCtx, "fruit_apple.webp"),
                    strawberry = decode(appCtx, "fruit_strawberry.webp"),
                    kiwi = decode(appCtx, "fruit_kiwi.webp"),
                    mango = decode(appCtx, "fruit_mango.webp"),
                    pineapple = decode(appCtx, "fruit_pineapple.webp"),
                    banana = decode(appCtx, "fruit_banana.webp"),
                    pinata = decode(appCtx, "fruit_pinata.webp"),
                    bomb = decode(appCtx, "fruit_bomb.webp"),
                    boxingGlove = decode(appCtx, "boxing_glove.webp"),
                    punchCup = decode(appCtx, "punch_cup.webp"),
                    dojoLantern = decode(appCtx, "dojo_lantern.webp"),
                    blossomPetal = decode(appCtx, "blossom_petal.webp"),
                    iconFreeze = decode(appCtx, "icon_freeze.webp"),
                    iconFire = decode(appCtx, "icon_fire.webp"),
                    fxCollision = decode(appCtx, "fx_collision.webp"),
                    iconStar = decode(appCtx, "icon_star.webp"),
                    splats = splatList,
                    slash1 = decode(appCtx, "fx_slash_1.webp"),
                    slash2 = decode(appCtx, "fx_slash_2.webp"),
                    spark = decode(appCtx, "fx_spark.webp"),
                    smoke = decode(appCtx, "fx_smoke.webp"),
                    orchard = decode(appCtx, "orchard_stall.webp") ?: decode(appCtx, "dojo_wood.webp"),
                    displayTypeface = font,
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("fruit_punch/$name").use(BitmapFactory::decodeStream)
                ?: throw IOException("Unreadable artwork")
        } catch (e: IOException) {
            (context.applicationContext as? ActiveKidsApp)?.notices?.fallback("fruit-art",
                tr("Some Fruit Punch artwork is unavailable. Reinstall to restore it.", "چند تصویر برش میوه در دسترس نیست. برنامه را دوباره نصب کنید."),
                "fruit", "Load $name", e.javaClass.simpleName, "simplified fruit or scenery")
            null
        }

        internal val EMPTY = FruitPunchAssets(
            null, null, null, null, null, null, null, null, null, null,
            null, null, null, null, null, null, null, null,
            emptyList(), null, null, null, null, null, null,
        )
    }
}
