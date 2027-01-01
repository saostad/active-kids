package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import com.activekids.app
import com.activekids.game.Chapter
import com.activekids.game.GameCampaign
import com.activekids.game.GameKind
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import java.io.File

/** Exercise the real pointing, foot lift, projectile, HUD and heart pool. No camera or saved progress. */
internal class MarketProbe(private val context: Context, private val canvas: Canvas, private val bitmap: Bitmap) {
    private val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, false)
    private val kind = GameKind.ZOMBIE_STREET

    fun run(report: StringBuilder, capture: Boolean) {
        val settings = AppSettings(maxPlayers = 1, soundOn = false, musicOn = false, countdownSeconds = 0)
        val game = kind.create(settings, context.app.sound, context = context,
            startLevel = Chapter.afterFirst(kind).size + 1) as GameCampaign
        try {
            check(game.chapter == Chapter.MARKET)
            val store = game.level.innerGame as ZombieStreetGame
            val deadline = SystemClock.elapsedRealtime() + 30_000
            val folder = File(context.cacheDir, "grocery")
            if (capture) check(folder.isDirectory || folder.mkdirs())
            val frames = if (capture) 660 else 120
            var tick = 0
            var firstCustomer = 0
            var hit = -1
            while (tick < frames) {
                val time = tick * 1000L / 30
                val shopper = store.shopperLaneForSim
                if (tick == 1) firstCustomer = checkNotNull(shopper)
                val aim = if (tick < 75) firstCustomer else store.targetZone - 4
                // First point without firing. Then make one mistake. Switch to the nearest threat.
                val kick = tick in 45..57 || (tick >= 85 && (tick - 85) % 43 < 12 && store.simulateShot)
                game.update((tick + 1) * 1000L / 30 - time, listOf(pose(aim, kick, time)), transform, settings)
                if (game.preparingScene || game.summary().phase == "Waiting for player") {
                    check(SystemClock.elapsedRealtime() < deadline) { "Grocery art did not load" }
                    Thread.yield()
                    continue
                }
                val status = game.summary()
                if (tick < 45) check(status.mistakes == 0)
                if (status.mistakes > 0 && hit < 0) hit = tick
                if (tick == 74) {
                    check(hit in 46..74 && status.mistakes == 1 && status.scores.single() == 0)
                    check(store.shopperLaneForSim == null)
                    val left = settings.mistakeLimit - 1
                    check(checkNotNull(status.goal).contains(tr("Hearts left: $left", "قلب‌ها: ${AppLocale.num(left)}")))
                    report.append("Cart hit at frame $hit, one heart lost, score 0, ${status.goal}\n")
                }
                if (capture || tick == 40 || tick == 66) {
                    bitmap.eraseColor(0xff233243.toInt())
                    game.draw(canvas)
                    if (capture) File(folder, "frame-$tick.jpg").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it))
                    }
                }
                tick++
            }
            check(game.summary().scores.single() > 0)
            report.append("Returned to zombies, score ${game.summary().scores.single()}, $frames frames\n")
        } finally {
            game.release()
        }
    }

    private fun pose(lane: Int, kick: Boolean, time: Long): TrackedPlayer {
        val marks = MutableList(33) { Landmark(.5f, .5f, 0f) }
        fun add(id: Int, x: Float, y: Float) {
            marks[id] = Landmark(.5f + 220 * x / 1920f, .38f + 220 * y / 1080f, 1f)
        }
        for (side in 0..1) {
            val sign = if (side == 0) -1f else 1f
            val reach = if (side == 1) lane.toFloat() else 0f
            val lift = if (kick && side == 0) .55f else 0f
            add(11 + side, .36f * sign, 0f)
            add(13 + side, .36f * sign + reach / 2, .3f)
            add(15 + side, .36f * sign + reach, if (side == 1) 0f else .95f)
            add(23 + side, .2f * sign, 1f)
            add(25 + side, .24f * sign, 1.64f - lift)
            add(27 + side, .29f * sign, 2.29f - lift)
        }
        return TrackedPlayer(0, marks, captureMs = time)
    }
}
