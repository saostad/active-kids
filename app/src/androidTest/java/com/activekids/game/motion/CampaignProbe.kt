package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.media.MediaPlayer
import android.os.SystemClock
import com.activekids.app
import com.activekids.audio.RacerLine
import com.activekids.audio.RacerVoice
import com.activekids.i18n.AppLanguage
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
    private var specPictures = false
    private val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, false)
    private val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap).apply { scale(.5f, .5f) }

    fun run(spec: String, report: StringBuilder) {
        try {
            if (spec == "street-size") {
                StreetProbe(context, canvas, bitmap).checkStature(report)
                return
            }
            if (spec == "street-close") {
                StreetProbe(context, canvas, bitmap).recordCloseKicks(report)
                return
            }
            if (spec == "hall-kicks") {
                StreetProbe(context, canvas, bitmap).checkKicks(report)
                return
            }
            if (spec == "racer-voices") {
                val clips = linkedSetOf<String>()
                val player = MediaPlayer()
                try {
                    for (language in AppLanguage.entries) for (voice in RacerVoice.entries) for (line in RacerLine.entries) {
                        val path = line.assetPath(language, voice)
                        if (!clips.add(path)) continue
                        context.assets.openFd(path).use { player.setDataSource(it.fileDescriptor, it.startOffset, it.length) }
                        player.prepare()
                        check(player.duration > 0) { "Empty racer clip $path" }
                        player.reset()
                    }
                } finally {
                    player.release()
                }
                report.append("Prepared ${clips.size} racer clips.\n")
                report.append("Racer language: ${context.app.settings.settings.value.mechanics.racerLanguage}\n")
                return
            }
            if (spec == "pearl-clip") {
                PearlProbe(context).record(report)
                return
            }
            if (spec in listOf("market", "market-clip", "roof-clip", "street-walk")) {
                val street = StreetProbe(context, canvas, bitmap)
                if (spec == "street-walk") street.checkWalk(report)
                else street.run(report, capture = spec.endsWith("-clip"), market = spec != "roof-clip")
                return
            }
            specPictures = spec !in listOf("journey", "check", "retry", "full", "reel")
            val kinds = if (spec in listOf("all", "check", "journey", "retry", "full", "reel")) Chapter.entries.map { it.game }.distinct()
                else spec.split(",").map(GameKind::valueOf)
            for (kind in kinds) {
                if (spec == "journey" || spec == "full") play(kind, 1, 1, report, full = spec == "full")
                else if (spec == "reel") capture(kind, report)
                else if (spec == "retry") checkRetry(kind, report)
                else for (n in 2..Chapter.afterFirst(kind).size + 1) {
                    for (count in 1..kind.supportedPlayers) play(kind, n, count, report)
                }
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun checkRetry(kind: GameKind, report: StringBuilder) {
        val n = Chapter.afterFirst(kind).size + 1
        val settings = AppSettings(countdownSeconds = 0, roundSeconds = 18, soundOn = false, maxPlayers = 1)
        val driver = VirtualPoseDriver(context.app.engine)
        val still = listOf(TrackedPlayer(0, driver.buildPlayerPose(0, 1, 0f, false, null)))
        val game = kind.create(settings, context.app.sound, context = context,
            startLevel = n, horseFullCourse = false) as GameCampaign
        val deadline = android.os.SystemClock.elapsedRealtime() + 30_000L
        try {
            while (!game.roundFinished && android.os.SystemClock.elapsedRealtime() < deadline) {
                game.update(16, still, transform, settings)
                if (game.preparingScene || game.summary().phase == "Waiting for player") Thread.yield()
            }
            check(game.roundFinished)
            report.append("$kind still: ${game.summary().scores} retry=${game.retry}\n")
            check(game.retry == n) { "$kind advanced without movement" }
            val before = game.summary()
            game.update(1000, still, transform, settings)
            check(before == game.summary())
        } finally {
            game.release()
        }
    }

    /** Optional camera-free clips for design review. Only the game clock drives the action.
     * The two asynchronous video decoders need real-time pacing to deliver the matching images. */
    private fun capture(kind: GameKind, report: StringBuilder) {
        val settings = AppSettings(countdownSeconds = 1, roundSeconds = 36, soundOn = false,
            maxPlayers = 1).withDifficulty(kind, GameDifficulty.EASY)
        val driver = VirtualPoseDriver(context.app.engine)
        val game = kind.create(settings, context.app.sound, context = context,
            startLevel = 1 + Chapter.afterFirst(kind).size, horseFullCourse = false) as GameCampaign
        val chapter = checkNotNull(game.chapter)
        val folder = File(context.cacheDir, "chapters/$chapter")
        val from = when (chapter) {
            Chapter.FLAGS -> 152
            Chapter.SWITCHBACK -> 164
            Chapter.TWINS -> 150
            Chapter.CHANNEL -> 57
            Chapter.SPOTLIGHT -> 46
            else -> 32
        }
        val relaxed = driver.buildPlayerPose(0, 1, 0f, false, game.level.innerGame)
        var tick = 0
        val deadline = SystemClock.elapsedRealtime() + 60_000
        var start = SystemClock.elapsedRealtime()
        try {
            check(folder.isDirectory || folder.mkdirs())
            while (tick < from + 180) {
                val time = tick * 1000L / 30L
                // Give the pennant time to come into view before reaching for it.
                val pose = if (chapter == Chapter.FLAGS && time < 5800) relaxed
                    else driver.buildPlayerPose(0, 1, time / 1000f, false, game.level.innerGame)
                val player = TrackedPlayer(0, pose, captureMs = time)
                game.update((tick + 1) * 1000L / 30L - time, listOf(player), transform, settings)
                if (game.preparingScene || game.summary().phase == "Waiting for player") {
                    check(SystemClock.elapsedRealtime() < deadline)
                    start = SystemClock.elapsedRealtime() - time
                    Thread.yield()
                    continue
                }
                if (chapter == Chapter.FLAGS || chapter == Chapter.SWITCHBACK) {
                    val delay = start + time - SystemClock.elapsedRealtime()
                    if (delay > 0) SystemClock.sleep(delay)
                }
                if (tick >= from) {
                    bitmap.eraseColor(0xff233243.toInt())
                    game.draw(canvas)
                    File(folder, "frame-${tick - from}.jpg").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it))
                    }
                }
                tick++
            }
            report.append("$chapter captured 180 frames\n")
        } finally {
            game.release()
        }
    }

    private fun play(kind: GameKind, number: Int, count: Int, report: StringBuilder, full: Boolean = false) {
        val settings = AppSettings(countdownSeconds = 1, roundSeconds = if (full) AppSettings().roundSeconds else 36, soundOn = false,
            maxPlayers = count).withDifficulty(kind, GameDifficulty.EASY)
        val driver = VirtualPoseDriver(context.app.engine)
        val game = kind.create(settings, context.app.sound, context = context,
            startLevel = number, horseFullCourse = full) as GameCampaign
        val duration = if (full && kind == GameKind.HORSE_JUMP) HorseJumpCourse.PLAY_DURATION_MS else settings.roundSeconds * 1000L
        val chapter = game.chapter?.name ?: kind.name
        val last = Chapter.afterFirst(kind).size + 1
        var playing = number
        val scores = mutableListOf<List<Int>>()
        var frames = 0
        var elapsed = 0L
        val step = if (count == 1) 16L else 8L
        val deadline = android.os.SystemClock.elapsedRealtime() + 30_000L
        try {
            while (!game.roundFinished && elapsed < duration + settings.countdownSeconds * 1000L + step) {
                val players = List(count) { slot ->
                    TrackedPlayer(slot, driver.buildPlayerPose(slot, count, elapsed / 1000f, false,
                        game.level.innerGame), captureMs = elapsed)
                }
                val previous = game.level
                game.update(step, players, transform, settings)
                if (game.number != playing) {
                    check(game.number == playing + 1 && previous.won && !game.roundFinished)
                    scores += previous.summary().scores
                    check(game.summary().scores.all { it == 0 } && !game.musicActive)
                    playing = game.number
                    elapsed = 0L
                    if (number > 1) break
                }
                if (game.preparingScene || game.summary().phase == "Waiting for player") {
                    check(android.os.SystemClock.elapsedRealtime() < deadline) { "$chapter never became ready" }
                    Thread.yield()
                    continue
                }
                elapsed += step
                if (game.musicActive) frames++
                if (elapsed % 1000 < step || elapsed == step) {
                    bitmap.eraseColor(0xff233243.toInt())
                    game.draw(canvas)
                    if (specPictures && number > 1 && count == 1 && elapsed / 1000 in listOf(4L, 9L, 16L)) {
                        File(context.cacheDir, "$chapter-${elapsed / 1000}.png").outputStream().use {
                            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                        }
                    }
                }
            }
            val info = game.summary()
            if (game.roundFinished) scores += info.scores
            report.append("$chapter x$count levels=$scores active=$frames retry=${game.retry}\n")
            check(frames > 0 && (game.roundFinished || game.number > number)) { "$chapter did not finish" }
            if (game.roundFinished) {
                check(game.roundPlaylist(settings).isEmpty())
                check(if (game.level.won) playing == last else game.retry == playing.takeIf { it > 1 })
            }
            if (number == 1) check(game.roundFinished && playing == last && game.level.won) { "$chapter incomplete" }
        } finally {
            game.release()
        }
    }
}
