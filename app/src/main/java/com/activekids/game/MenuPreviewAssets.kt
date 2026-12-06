package com.activekids.game

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Rect
import com.activekids.ActiveKidsApp
import com.activekids.R
import com.activekids.game.motion.RunnerSheet
import java.io.IOException

/**
 * Gameplay previews for the game picker (tools/capture_menu_previews.sh): a real frame of each game in play, so kids
 * see what they're choosing. Grid cards use a half-size copy; only the open game's page decodes the full frame. A
 * missing preview falls back to the game's emblem art, and the parent sees a notice.
 */
internal class MenuPreviewAssets(private val app: ActiveKidsApp) {
    private val thumbs = mutableMapOf<GameKind, Bitmap?>()
    private val figures = mutableMapOf<GameKind, Bitmap?>()
    private var fullKind: GameKind? = null
    private var full: Bitmap? = null

    fun thumb(kind: GameKind): Bitmap? {
        if (kind !in thumbs) thumbs[kind] = decode(kind, sampleSize = 2)
        return thumbs[kind]
    }

    fun figure(kind: GameKind): Bitmap? {
        if (kind !in figures) figures[kind] = loadFigure(kind)
        return figures[kind]
    }

    // Reuse the games' transparent art. For animation sheets, decode only the portrait frame.
    private fun loadFigure(kind: GameKind): Bitmap? {
        fun asset(path: String) = app.assets.open(path).use(BitmapFactory::decodeStream)
        val bitmap = try {
            when (kind) {
                GameKind.TRAIL_DASH -> firstFrame(ImageDecoder.createSource(app.assets, "trail_dash/runner_dash.webp"), RunnerSheet.COLUMNS, RunnerSheet.ROWS)
                GameKind.ZOMBIE_STREET -> firstFrame(ImageDecoder.createSource(app.resources, R.drawable.zombie_walk), 16, 6)
                GameKind.DUCK_POND -> firstFrame(ImageDecoder.createSource(app.resources, R.drawable.duck_pond_mallard), 4, 2)
                GameKind.SKY_GLIDER -> asset("sky_glider/kite.webp")
                GameKind.ALPINE_SKI -> asset("alpine_ski/skier.webp")
                GameKind.RIVER_KAYAK -> asset("river_kayak/canoe.webp")
                GameKind.COASTER_RUSH -> asset("coaster_rush/coaster.webp")
                GameKind.REEF_DIVE -> asset("reef_dive/real_jellyfish.webp")
                GameKind.FRUIT_NINJA -> asset("fruit_punch/fruit_pineapple.webp")
                GameKind.SOCCER_GOALIE -> asset("soccer_goalie/ball_soccer.webp")
                GameKind.FLOOR_IS_LAVA -> asset("floor_is_lava/volcano.webp")
                GameKind.DINO_STOMP -> asset("dino_stomp/trex.webp")
                GameKind.BALLOON_VOLLEY -> asset("balloon_volley/balloon.webp")
                GameKind.ANIMAL_SAFARI -> asset("animal_safari/giraffe.webp")
                GameKind.PENGUIN_PARADE -> asset("penguin_parade/penguin_hero.webp")
                GameKind.METEOR_SHIELD -> asset("meteor_shield/meteor.webp")
                GameKind.TAEKWONDO_DOJO -> asset("taekwondo_dojo/real_paddle_red.webp")
                GameKind.BUBBLE_POP, GameKind.HORSE_JUMP, GameKind.FREEZE_DANCE,
                GameKind.MORNING_WORKOUT, GameKind.YOGA_FLOW, GameKind.YOGA_TRAINER -> asset("menu/${kind.name.lowercase()}.webp")
            }
        } catch (e: IOException) {
            app.notices.error("menu-figure-io-${kind.name}", "Could not load the figure for ${kind.title}.",
                "game-menu", "open preview figure", e, mapOf("game" to kind.name))
            null
        }
        if (bitmap == null) {
            app.notices.fallback("menu-figure-${kind.name}",
                "${kind.title} is showing a flat gameplay preview.", "game-menu", "load preview figure",
                "missing or invalid bitmap", "gameplay image only", mapOf("game" to kind.name))
        }
        return bitmap
    }

    private fun firstFrame(source: ImageDecoder.Source, columns: Int, rows: Int): Bitmap =
        ImageDecoder.decodeBitmap(source) { decoder, image, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.crop = Rect(0, 0, image.size.width / columns, image.size.height / rows)
        }

    fun full(kind: GameKind): Bitmap? {
        if (fullKind != kind) {
            full = decode(kind, sampleSize = 1)
            fullKind = kind
        }
        return full
    }

    private fun decode(kind: GameKind, sampleSize: Int): Bitmap? {
        val name = "${kind.name.lowercase()}.webp"
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.RGB_565
        }
        val bitmap = try {
            app.assets.open("menu_previews/$name").use { BitmapFactory.decodeStream(it, null, options) }
        } catch (e: IOException) {
            app.notices.error("menu-preview-io-$name", "Could not load the ${kind.title} preview.",
                "game-menu", "open gameplay frame", e, mapOf("asset" to name))
            null
        }
        if (bitmap == null) {
            app.notices.fallback("menu-preview-$name", "Some game cards are showing their emblem instead of a preview.",
                "game-menu", "load game preview", "missing or invalid bitmap", "emblem art", mapOf("asset" to name))
        }
        return bitmap
    }
}
