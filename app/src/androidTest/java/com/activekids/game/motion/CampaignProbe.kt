package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import com.activekids.app
import com.activekids.debug.VirtualPoseDriver
import com.activekids.game.Chapter
import com.activekids.game.GameCampaign
import com.activekids.game.GameKind
import com.activekids.game.roundPlaylist
import com.activekids.game.withDifficulty
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import java.io.File

/** Run through the real factory, objectives, pose extraction and Canvas without writing player progress.
 * -e campaign BUBBLE_POP,HORSE_JUMP or -e campaign all. No private camera input or saves.
 */
internal class CampaignProbe(private val context: Context) {
    private val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, false)
    private val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap).apply { scale(.5f, .5f) }

    fun run(spec: String, report: StringBuilder) {
        try {
            val kinds = if (spec == "all") Chapter.entries.map { it.game }.distinct()
                else spec.split(",").map(GameKind::valueOf)
            for (kind in kinds) {
                for (n in 2..Chapter.afterFirst(kind).size + 1) {
                    for (count in 1..minOf(2, kind.supportedPlayers)) play(kind, n, count, report)
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun play(kind: GameKind, number: Int, count: Int, report: StringBuilder) {
        val settings = AppSettings(countdownSeconds = 1, roundSeconds = 36, soundOn = false,
            maxPlayers = count).withDifficulty(kind, GameDifficulty.EASY)
        val driver = VirtualPoseDriver(context.app.engine)
        val game = kind.create(settings, context.app.sound, context = context,
            startLevel = number, horseFullCourse = false) as GameCampaign
        val chapter = checkNotNull(game.chapter)
        var frames = 0
        var elapsed = 0L
        val step = if (count == 1) 16L else 8L
        val deadline = android.os.SystemClock.elapsedRealtime() + 30_000L
        try {
            while (!game.roundFinished && game.number == number && elapsed < 40_000L) {
                val players = List(count) { slot ->
                    TrackedPlayer(slot, driver.buildPlayerPose(slot, count, elapsed / 1000f, false,
                        game.level.innerGame), captureMs = elapsed)
                }
                game.update(step, players, transform, settings)
                if (game.summary().phase == "Waiting for player") {
                    check(android.os.SystemClock.elapsedRealtime() < deadline) { "$chapter never became ready" }
                    Thread.yield()
                    continue
                }
                elapsed += step
                if (game.musicActive) frames++
                if (elapsed % 1000 < step || elapsed == step) {
                    bitmap.eraseColor(0xff233243.toInt())
                    game.draw(canvas)
                    if (count == 1 && elapsed / 1000 in listOf(4L, 9L, 16L)) {
                        File(context.cacheDir, "$chapter-${elapsed / 1000}.png").outputStream().use {
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                        }
                    }
                }
            }
            val info = game.summary()
            report.append("$chapter x$count ${info.phase} ${info.scores} time=$elapsed active=$frames retry=${game.retry}\n")
            check(game.roundFinished || game.number > number) { "$chapter did not finish" }
            if (game.retry != null) check(game.retry == number)
            if (game.roundFinished) check(game.roundPlaylist(settings).isEmpty())
        } finally {
            game.release()
        }
    }
}
