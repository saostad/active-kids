package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import com.activekids.app
import com.activekids.audio.SoundFx
import com.activekids.debug.VirtualPoseDriver
import com.activekids.game.GameCampaign
import com.activekids.game.GameKind
import com.activekids.game.roundPlaylist
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** One full observation, shuffle, reach and reveal through each real level. Delay
 * pointing to show the entire choice screen. Keep the recorded cues with their frames. */
internal class PearlProbe(private val context: Context) {
    fun record(report: StringBuilder) {
        val folder = checkNotNull(context.getExternalFilesDir("pearl"))
        val settings = AppSettings(soundOn = false, countdownSeconds = 0, maxPlayers = 1)
        val driver = VirtualPoseDriver(context.app.engine)
        val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, false)
        val w = 1280
        val h = 720
        val image = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(image).apply { scale(w / 1920f, h / 1080f) }
        val events = mutableListOf<String>()
        var tick = 0
        fun mark(sound: SoundFx.Sfx) {
            events += "$tick ${sound.name}"
            val file = File(folder, "${sound.name}.pcm")
            if (file.exists()) return
            val data = context.app.sound.cueSamples(sound)
            val bytes = ByteBuffer.allocate(data.size * 2).order(ByteOrder.LITTLE_ENDIAN)
            bytes.asShortBuffer().put(data)
            file.writeBytes(bytes.array())
        }
        try {
            for (level in 1..4) {
                val game = GameKind.PEARL_QUEST.create(settings, context.app.sound, context = context,
                    startLevel = level) as GameCampaign
                try {
                    val stage = game.level.innerGame as PearlQuestGame
                    val puzzle = stage.quest
                    val rest = driver.buildPlayerPose(0, 1, 0f, false, stage)
                    val limit = SystemClock.elapsedRealtime() + 30_000
                    var recorded = false
                    var found = false
                    while (puzzle.turn == 1) {
                        check(SystemClock.elapsedRealtime() < limit)
                        val time = tick * 1000L / 30
                        val pose = if (puzzle.phase == PearlPhase.CHOOSE && puzzle.phaseMs >= 1100)
                            driver.buildPlayerPose(0, 1, time / 1000f, false, stage) else rest
                        val phase = puzzle.phase
                        val moves = puzzle.exchanges
                        game.update((tick + 1) * 1000L / 30 - time, listOf(TrackedPlayer(0, pose, captureMs = time)), transform, settings)
                        if (game.preparingScene || game.summary().phase == "Waiting for player") {
                            Thread.yield()
                            continue
                        }
                        if (!recorded) {
                            val track = game.roundPlaylist(settings).first().resource
                            events += "$tick ${context.resources.getResourceEntryName(track)}"
                            recorded = true
                        }
                        if (puzzle.phase != phase || moves != puzzle.exchanges) when (puzzle.phase) {
                            PearlPhase.SHUFFLE -> {
                                if (moves == 0 && phase == PearlPhase.COVER) mark(SoundFx.Sfx.POP)
                                mark(SoundFx.Sfx.WHOOSH)
                            }
                            PearlPhase.CHOOSE -> mark(SoundFx.Sfx.BROWSE)
                            PearlPhase.REVEAL -> mark(SoundFx.Sfx.SELECT)
                            else -> Unit
                        }
                        if (!found && puzzle.scores[0] == 1) {
                            mark(SoundFx.Sfx.SPARKLE)
                            found = true
                        }
                        if (puzzle.turn != 1) break
                        image.eraseColor(0xff233243.toInt())
                        game.draw(canvas)
                        File(folder, "frame-$tick.jpg").outputStream().use {
                            check(image.compress(Bitmap.CompressFormat.JPEG, 96, it))
                        }
                        tick++
                    }
                    check(puzzle.wins == 1 && found && puzzle.misses == 0)
                    report.appendLine("Pearl level $level correct through frame $tick")
                } finally {
                    game.release()
                }
            }
            File(folder, "events.txt").writeText(events.joinToString("\n"))
        } finally {
            image.recycle()
        }
    }
}
