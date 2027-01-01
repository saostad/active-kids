package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import com.activekids.ActiveKidsApp
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PoseSmoother
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import java.io.File

/**
 * Opt-in emulator test using a developer-supplied USA cartridge in files/kombat.md.
 * Rewind the same fight and compare the actual game pixels for body, touch and idle input.
 * No cartridge or capture is bundled in either APK.
 */
internal class KombatProbe(private val context: Context) {
    private val core = GenesisCore
    private val sound = ShortArray(8192)
    private val settings = AppSettings(soundOn = false, musicOn = false)
    private val bitmap = Bitmap.createBitmap(960, 540, Bitmap.Config.ARGB_8888)
    private val canvas = Canvas(bitmap).apply { scale(.5f, .5f) }

    private fun hold(button: Int, count: Int) {
        core.nativeSetInput(0, button)
        repeat(count) {
            core.nativeRunFrame()
            core.nativeDrainAudio(sound)
        }
    }

    private fun enterFight() {
        hold(0, 180)
        for (wait in listOf(150, 100, 110)) {
            hold(GenesisButtons.START, 7)
            hold(0, wait)
        }
        for (wait in listOf(145, 115)) {
            hold(GenesisButtons.A, 9)
            hold(0, wait)
        }
        for (wait in listOf(140, 180)) {
            hold(GenesisButtons.START, 8)
            hold(0, wait)
        }
        repeat(3) { hold(GenesisButtons.START, 7); hold(0, 100) }
        repeat(8) { hold(GenesisButtons.A, 7); hold(0, 96) }
        hold(0, 47)
    }

    private enum class Action { IDLE, PUNCH_BUTTON, KICK_BUTTON, CROSS, JAB, KICK, KNEE }

    private fun pose(action: Action, i: Int, side: Int, size: Float, cadence: Int): TrackedPlayer {
        val marks = MutableList(33) { Landmark(.5f, .5f, 0f) }
        fun point(id: Int, x: Float, y: Float) {
            marks[id] = Landmark(.5f + size * x / 1920f, .27f + size * y / 1080f, 1f)
        }
        for (j in 0..1) {
            val sign = if (j == 0) -1f else 1f
            // Extend, hold briefly, and recover. The elbow crosses the guard at frame 14.
            val recovery = ((31 - i) / 7f).coerceIn(0f, 1f)
            val swing = if (j == side) ((i - 10) / 7f).coerceIn(0f, 1f) * recovery else 0f
            val cross = if (action == Action.CROSS) swing else 0f
            val jab = if (action == Action.JAB) swing else 0f
            val lift = if (j == side && (action == Action.KICK || action == Action.KNEE)) {
                ((i - 11 + cadence) * .1f).coerceIn(0f, .6f) * recovery
            } else 0f
            point(11 + j, .31f * sign, 0f)
            point(13 + j, (.39f + .39f * cross) * sign, .53f - .45f * (cross + jab))
            point(15 + j, (.4f + .75f * cross) * sign, .14f)
            point(23 + j, .2f * sign, 1f)
            point(25 + j, .22f * sign, 1.64f - lift)
            if (lift == 0f || action != Action.KNEE) point(27 + j, .3f * sign, 2.29f - lift)
        }
        return TrackedPlayer(0, marks)
    }

    private fun replay(game: RetroSonicGame, state: ByteArray, action: Action, side: Int = 0,
                       mirror: Boolean = false, size: Float = 180f, cadence: Int = 1, pictures: Boolean = false): List<Int> {
        game.resetConsole()
        check(core.nativeUnserialize(state))
        val smoother = PoseSmoother()
        val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, mirror)
        val pixels = IntArray(700 * 520)
        val results = mutableListOf<Int>()
        var body = emptyList<TrackedPlayer>()
        repeat(40) { i ->
            if (i % cadence == 0) {
                body = smoother.smooth(listOf(pose(action, i, side, size, cadence)), i * 17L, keepTakeoff = true)
            }
            if (i == 14) {
                if (action == Action.PUNCH_BUTTON) game.strike(KombatStrike.PUNCH)
                if (action == Action.KICK_BUTTON) game.strike(KombatStrike.KICK)
            }
            game.update(17, body, transform, settings)
            if (i in listOf(18, 22, 25, 28, 32, 39)) {
                game.draw(canvas)
                bitmap.getPixels(pixels, 0, 700, 130, 10, 700, 520)
                results += pixels.contentHashCode()
                if (pictures) {
                    File(context.cacheDir, "probe-${action.name}-$i.png").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
                    }
                }
            }
        }
        return results
    }

    fun run(key: String, report: StringBuilder) {
        val file = File(context.filesDir, "kombat.md")
        val title = checkNotNull(GenesisRomLibrary.parseHeaderTitle(file.readBytes()))
        val rom = GenesisRomInfo("probe", title, file.name, file.absolutePath, file.length(), false)
        check(rom.isKombat)
        val app = context.applicationContext as ActiveKidsApp
        val game = RetroSonicGame(context, app.sound.output, initialRom = rom)
        try {
            enterFight()
            val state = checkNotNull(core.nativeSerialize())
            val idle = replay(game, state, Action.IDLE)
            val punch = replay(game, state, Action.PUNCH_BUTTON)
            val kick = replay(game, state, Action.KICK_BUTTON)
            check(punch != idle && kick != idle && punch != kick) { "Cartridge did not reach the fight" }
            var checks = 0
            for (size in listOf(110f, 185f, 265f)) for (side in 0..1) for (mirror in listOf(false, true)) {
                for (cadence in 1..2) for (action in listOf(Action.CROSS, Action.JAB, Action.KICK, Action.KNEE)) {
                    val frames = replay(game, state, action, side, mirror, size, cadence,
                        pictures = key == "pictures" && side == 0 && size == 185f && !mirror && cadence == 1)
                    val expected = if (action == Action.KICK || action == Action.KNEE) kick else punch
                    check(frames == expected) { "Mismatch for $action at size $size, side $side, mirror $mirror, cadence $cadence" }
                    checks++
                }
            }
            report.append("Matched $checks motion replays to their touch controls in a live fight.\n")
        } finally {
            game.release()
            bitmap.recycle()
        }
    }
}
