package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.activekids.ActiveKidsApp
import java.io.IOException

internal class TrailDashAssets(
    val heroRun: Bitmap?,
    val heroRunB: Bitmap?,
    val heroSlide: Bitmap?,
    val heroSpinball: Bitmap?,
    val rivalBlaze: Bitmap?,
    val rivalVolt: Bitmap?,
    val rivalNova: Bitmap?,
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
    fun portrait(character: TrailCharacter): Bitmap? = when (character) {
        TrailCharacter.DASH -> heroRun
        TrailCharacter.VOLT -> rivalVolt
        TrailCharacter.NOVA -> rivalNova
        TrailCharacter.BLAZE -> rivalBlaze
    }

    companion object {
        private var cachedContext: Context? = null
        private var cached: TrailDashAssets? = null

        fun load(context: Context?): TrailDashAssets {
            val appCtx = context?.applicationContext ?: return EMPTY
            synchronized(this) {
                cached?.takeIf { cachedContext === appCtx }?.let { return it }
                val loaded = TrailDashAssets(
                    heroRun = decode(appCtx, "hero_run.webp"),
                    heroRunB = decode(appCtx, "hero_run_b.webp"),
                    heroSlide = decode(appCtx, "hero_slide.webp"),
                    heroSpinball = decode(appCtx, "hero_spinball.webp"),
                    rivalBlaze = decode(appCtx, "rival_blaze.webp"),
                    rivalVolt = decode(appCtx, "rival_volt.webp"),
                    rivalNova = decode(appCtx, "rival_nova.webp"),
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

        private val EMPTY = TrailDashAssets(
            null, null, null, null, null, null, null, null, null, null, null,
            null, null, null, null, null, null, null, null, null, null, null,
        )
    }
}
