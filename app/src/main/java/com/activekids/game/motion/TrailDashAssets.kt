package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.activekids.ActiveKidsApp
import java.io.IOException

/** Square cells packed by tools/blender/render_trail_runners.sh. The first cell is the picker portrait. */
internal class RunnerSheet(val bitmap: Bitmap) {
    private val size = bitmap.width / COLUMNS
    val portrait: Bitmap = Bitmap.createBitmap(bitmap, 0, 0, size, size)

    fun frame(index: Int, out: Rect): Rect {
        val x = index % COLUMNS * size
        val y = index / COLUMNS * size
        out.set(x, y, x + size, y + size)
        return out
    }

    companion object {
        const val COLUMNS = 7
        const val ROWS = 4
        const val RUN_FRAMES = 16
        const val BOOST_FRAMES = 8
        const val SLIDE = 1 + RUN_FRAMES + BOOST_FRAMES
        const val SPIN = SLIDE + 1
        const val LAND = SPIN + 1

        fun strideFrame(phase: Float, boosting: Boolean): Int = if (boosting) {
            1 + RUN_FRAMES + (phase * BOOST_FRAMES).toInt()
        } else 1 + (phase * RUN_FRAMES).toInt()
    }
}

internal class TrailDashAssets(
    private val runners: Map<TrailCharacter, RunnerSheet>,
    val propCoin: Bitmap?,
    val propPalm: Bitmap?,
    val propPillar: Bitmap?,
    val propItemBox: Bitmap?,
    val propDashPad: Bitmap?,
    val hudChaosGem: Bitmap?,
    val obsBlock: Bitmap?,
    val obsHurdle: Bitmap?,
    val obsLaserGate: Bitmap?,
    val iconBoost: Bitmap?,
    val iconZap: Bitmap?,
    val iconMagnet: Bitmap?,
    val roadEmerald: Bitmap?,
    val roadSky: Bitmap?,
    val roadMystic: Bitmap?,
) {
    fun runner(character: TrailCharacter): RunnerSheet? = runners[character]
    fun portrait(character: TrailCharacter): Bitmap? = runners[character]?.portrait

    companion object {
        private var cachedContext: Context? = null
        private var cached: TrailDashAssets? = null

        fun load(context: Context?): TrailDashAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val loaded = TrailDashAssets(
                    runners = TrailCharacter.entries.mapNotNull { character ->
                        val name = "runner_${character.name.lowercase()}.webp"
                        decode(appCtx, name)?.let { sheet -> runnerSheet(appCtx, name, sheet)?.let { character to it } }
                    }.toMap(),
                    propCoin = decode(appCtx, "prop_coin.webp"),
                    propPalm = decode(appCtx, "prop_palm.webp"),
                    propPillar = decode(appCtx, "prop_pillar.webp"),
                    propItemBox = decode(appCtx, "prop_item_box.webp"),
                    propDashPad = decode(appCtx, "prop_dash_pad.webp"),
                    hudChaosGem = decode(appCtx, "hud_chaos_gem.webp"),
                    obsBlock = decode(appCtx, "obs_block.webp"),
                    obsHurdle = decode(appCtx, "obs_hurdle.webp"),
                    obsLaserGate = decode(appCtx, "obs_laser_gate.webp"),
                    iconBoost = decode(appCtx, "icon_boost.webp"),
                    iconZap = decode(appCtx, "icon_zap.webp"),
                    iconMagnet = decode(appCtx, "icon_magnet.webp"),
                    roadEmerald = decode(appCtx, "road_emerald.webp"),
                    roadSky = decode(appCtx, "road_sky.webp"),
                    roadMystic = decode(appCtx, "road_mystic.webp"),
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
                notices?.error("trail-art-$name", "Some Trail Dash art could not load. Reinstall Active Kids to restore it.",
                    "trail-dash", "Could not open Trail Dash artwork", e, mapOf("asset" to name))
                null
            }
            if (bitmap == null) {
                notices?.fallback("trail-art-fallback-$name", "Trail Dash is using simplified artwork.",
                    "trail-dash", "load artwork", "missing or invalid bitmap", "simplified artwork", mapOf("asset" to name))
            }
            return bitmap
        }

        private fun runnerSheet(context: Context, name: String, bitmap: Bitmap): RunnerSheet? {
            if (bitmap.width % RunnerSheet.COLUMNS == 0 && bitmap.width / RunnerSheet.COLUMNS * RunnerSheet.ROWS == bitmap.height) return RunnerSheet(bitmap)
            (context as? ActiveKidsApp)?.notices?.fallback("trail-art-fallback-$name", "Trail Dash is using simplified artwork.",
                "trail-dash", "load runner sheet", "unexpected sheet size ${bitmap.width}x${bitmap.height}",
                "simplified artwork", mapOf("asset" to name))
            return null
        }

        private val EMPTY = TrailDashAssets(
            emptyMap(), null, null, null, null, null, null, null, null, null, null,
            null, null, null, null, null,
        )
    }
}
