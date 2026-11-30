package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.IOException

/** Cached photorealistic dojang equipment & hall cutouts for Taekwondo Dojo. */
internal class TaekwondoDojoAssets(
    val paddleRed: Bitmap?,
    val paddleBlue: Bitmap?,
    val pineBoard: Bitmap?,
    val pineBoardLeft: Bitmap?,
    val pineBoardRight: Bitmap?,
    val blockPad: Bitmap?,
    val dojangBackdrop: Bitmap?,
) {
    companion object {
        private var cachedContext: Context? = null
        private var cached: TaekwondoDojoAssets? = null

        fun load(context: Context?): TaekwondoDojoAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val loaded = TaekwondoDojoAssets(
                    paddleRed = decode(appCtx, "real_paddle_red.webp"),
                    paddleBlue = decode(appCtx, "real_paddle_blue.webp"),
                    pineBoard = decode(appCtx, "real_pine_board.webp"),
                    pineBoardLeft = decode(appCtx, "real_pine_board_left.webp"),
                    pineBoardRight = decode(appCtx, "real_pine_board_right.webp"),
                    blockPad = decode(appCtx, "real_block_pad.webp"),
                    dojangBackdrop = decode(appCtx, "real_dojang_backdrop.webp"),
                )
                cachedContext = appCtx
                cached = loaded
                return loaded
            }
        }

        private fun decode(context: Context, name: String): Bitmap? = try {
            context.assets.open("taekwondo_dojo/$name").use(BitmapFactory::decodeStream)
        } catch (_: IOException) {
            null
        }

        internal val EMPTY = TaekwondoDojoAssets(null, null, null, null, null, null, null)
    }
}
