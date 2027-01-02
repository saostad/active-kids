package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Matrix
import android.opengl.GLES30.*
import com.activekids.app
import com.activekids.audio.SoundFx
import com.activekids.audio.SoundSamples
import com.activekids.i18n.AppLocale
import com.activekids.settings.AppSettings
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** -e springClip true steps onto a spring without jumping. -e jumpClip ORBIT replays
 * four ordinary takeoffs instead. Keep the game's exact cue timing for audio review. */
internal class TrailSpringProbe(private val context: Context) {
    fun capture(renderer: TrailRenderer, report: StringBuilder, jumper: TrailCharacter? = null, seed: Int = 13) {
        val settings = AppSettings(runnerRaceSize = 1)
        val duration = TrailStage.actSeconds(settings) * 1000L
        val folder = checkNotNull(context.getExternalFilesDir(if (jumper == null) "spring" else "jumps"))
        val cues = mutableListOf<Pair<Int, SoundFx.Sfx>>()
        var frame = 0
        val round = TrailRound(settings, TrailStage.FIRST, duration, 0, seed, TrailDashAssets.load(null)) {
            cues += frame to it
        }
        val run = TrailRun(0, jumper ?: TrailCharacter.ORBIT, round)
        val banter = TrailBanter(settings, false, seed)
        banter.speak = { line, voice ->
            report.appendLine("Cheer $frame ${line.assetPath(AppLocale.current, voice)}")
            true
        }
        val input = TrailComputer(0, settings, seed, duration)
        val trail = run.trail
        trail.calibrate(0, input.pose())
        run.begin()
        val place = TrailScreens.places(1).single()
        val w = 1280
        val h = 720
        val pixels = ByteBuffer.allocateDirect(w * h * 4)
        val source = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val flip = Matrix().apply { setScale(1f, -1f) }
        var target: TrailTrackItem? = null
        var recording = jumper != null
        var tick = 0L
        var launches = 0
        var collected = 0
        var landed = false
        var coins = emptyList<TrailCoin>()
        try {
            while (frame < 300) {
                check(trail.elapsedMs < duration) { "No spring in this race" }
                val dt = (tick + 1) * 1000 / 60 - tick * 1000 / 60
                tick++
                val pad = if (jumper != null) null else target ?: trail.trackItems.firstOrNull { it.kind == TrailTrackItemKind.SPRING }
                if (pad != null && target == null) {
                    target = pad
                    coins = trail.coins.filter { it.lane == pad.lane && it.elevated &&
                        it.arrivesAtMs in pad.arrivesAtMs..pad.arrivesAtMs + TrailDashLogic.SPRING_MS }
                    check(coins.size == 7)
                }
                val was = trail.courseMs
                val reach = settings.runnerStepPercent / 100f
                val side = (pad?.lane?.offset ?: 0) * reach / ((trail.lanes.size / 2) * (1 + reach))
                if (pad != null && !recording && pad.arrivesAtMs - was <= 2000 * trail.courseRate) {
                    recording = true
                    cues.clear()
                }
                val up = jumper != null && frame % 72 in 26..37
                run.advance(dt, input.pose(side, up = up))
                run.settle(dt)
                if (jumper != null) banter.afterStep(listOf(run), trail.elapsedMs, false)
                run.picture(dt, listOf(run), emptyList())
                if (!recording) continue
                if (trail.events.any { it.type == TrailEventType.SPRING }) {
                    checkNotNull(pad)
                    check(was < pad.arrivesAtMs && trail.courseMs >= pad.arrivesAtMs)
                    launches++
                    report.appendLine("Spring at frame $frame in ${pad.lane}")
                }
                if (coins.any { it.arrivesAtMs > was && it.arrivesAtMs <= trail.courseMs }) {
                    check(run.runner.sprung && trail.events.any { it.type == TrailEventType.COIN && it.lane == pad?.lane })
                    collected++
                }
                if (launches == 1 && trail.jumpProgress >= 1f) landed = true
                val picture = checkNotNull(run.frame)
                if (run.runner.sprung) {
                    val side = run.runner.visualLaneOffset * TrailWorld.LANE
                    val body = picture.runners.first { it.highlighted }
                    val head = checkNotNull(picture.project(side, body.place[1] + 2.2f, picture.view[16]))
                    check(head[1] > 105f) { "Runner clipped at frame $frame" }
                }
                renderer.render(TrailPicture(listOf(TrailPicture.Tile(picture, place))), w, h)
                pixels.rewind()
                glReadPixels(0, 0, w, h, GL_RGBA, GL_UNSIGNED_BYTE, pixels)
                check(glGetError() == GL_NO_ERROR)
                pixels.rewind()
                source.copyPixelsFromBuffer(pixels)
                val image = Bitmap.createBitmap(source, 0, 0, w, h, flip, true)
                File(folder, "frame-$frame.jpg").outputStream().use {
                    check(image.compress(Bitmap.CompressFormat.JPEG, 96, it))
                }
                image.recycle()
                frame++
            }
            if (jumper == null) {
                check(launches == 1 && collected == 7 && landed)
                check(cues.count { it.second == SoundFx.Sfx.BOING } == 1)
                report.appendLine("$frame frames, $launches launch, $collected elevated coins, landed")
            } else {
                val jumps = cues.filter { it.second == SoundFx.Sfx.JUMP }.map { it.first }
                report.appendLine("$jumper takeoffs at $jumps")
                check(jumps == listOf(26, 98, 170, 242) && trail.jumpProgress >= 1f)
            }
            File(folder, "cues.txt").writeText(cues.joinToString("\n") { (at, sfx) -> "$at ${sfx.name}" })
            for (cue in cues.map { it.second }.distinct()) {
                val samples = context.app.sound.cueSamples(cue)
                val data = ByteBuffer.allocate(samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
                data.asShortBuffer().put(samples)
                File(folder, "${cue.name}.pcm").writeBytes(data.array())
            }
            report.appendLine("${SoundSamples.SAMPLE_RATE} Hz cues")
        } finally {
            source.recycle()
        }
    }
}
