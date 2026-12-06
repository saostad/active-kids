package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import com.activekids.ActiveKidsApp
import java.io.IOException

/**
 * One row of square frames rendered by tools/blender/render_trail_runners.sh:
 * portrait, [RUN_FRAMES] run frames seen from behind, slide, tuck.
 */
internal class RunnerSheet(val bitmap: Bitmap) {
    private val size = bitmap.height
    val portrait: Bitmap = Bitmap.createBitmap(bitmap, 0, 0, size, size)

    fun run(frame: Int, out: Rect) = column(1 + frame.mod(RUN_FRAMES), out)
    fun slide(out: Rect) = column(1 + RUN_FRAMES, out)
    fun tuck(out: Rect) = column(2 + RUN_FRAMES, out)

    private fun column(index: Int, out: Rect): Rect {
        out.set(index * size, 0, (index + 1) * size, size)
        return out
    }

    companion object {
        const val RUN_FRAMES = 8
        const val COLUMNS = RUN_FRAMES + 3
    }
}

internal class TrailDashAssets(
    private val runners: Map<TrailCharacter, RunnerSheet>,
    val propRing: Bitmap?,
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
                    propRing = decode(appCtx, "prop_ring.webp"),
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
            if (bitmap.width == bitmap.height * RunnerSheet.COLUMNS) return RunnerSheet(bitmap)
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
