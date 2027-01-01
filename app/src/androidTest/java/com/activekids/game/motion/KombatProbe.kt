package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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

    private fun enterFight(game: RetroSonicGame, report: StringBuilder, pictures: Boolean): ByteArray {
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
        hold(GenesisButtons.START, 7)
        hold(0, 100)
        val modes = checkNotNull(core.nativeSerialize())
        checkCredits(game, pictures)
        report.append("Returned from tournament credits to the mode menu.\n")
        game.resetConsole()
        check(core.nativeUnserialize(modes))
        repeat(2) { hold(GenesisButtons.START, 7); hold(0, 100) }
        val grid = checkNotNull(core.nativeSerialize())
        repeat(8) { hold(GenesisButtons.A, 7); hold(0, 96) }
        hold(0, 47)
        return grid
    }

    /** Play all seven pairings on the tournament path, choose the first treasure and let the credits roll. */
    private fun checkCredits(game: RetroSonicGame, pictures: Boolean) {
        val modes = checkNotNull(core.nativeSerialize())
        val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, false)
        fun drawAt(name: String) {
            game.update(17, listOf(pose(Action.IDLE, 0, 0, 185f, 1)), transform, settings)
            game.draw(canvas)
            if (pictures) File(context.cacheDir, "probe-$name.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        drawAt("MENU")
        val expected = IntArray(680 * 300)
        bitmap.getPixels(expected, 0, 680, 140, 120, 680, 300)
        check(core.nativeUnserialize(modes))
        repeat(2) { hold(GenesisButtons.RIGHT, 6); hold(0, 10) }
        hold(GenesisButtons.START, 6)
        hold(0, 110)
        repeat(28) { hold(GenesisButtons.A, 6); hold(0, 24) }
        hold(0, 2130)
        repeat(51 * 12) { hold(GenesisButtons.RIGHT or GenesisButtons.C, 6); hold(GenesisButtons.RIGHT, 14) }
        hold(0, 420)
        hold(GenesisButtons.START, 7)
        hold(0, 2310)
        val actual = IntArray(expected.size)
        drawAt("CREDITS")
        bitmap.getPixels(actual, 0, 680, 140, 120, 680, 300)
        check(!expected.contentEquals(actual))
        check(game.returnToModes())
        drawAt("RETURN")
        bitmap.getPixels(actual, 0, 680, 140, 120, 680, 300)
        check(expected.contentEquals(actual)) { "Return did not restore the mode menu" }
    }

    private enum class Action { IDLE, PUNCH_BUTTON, KICK_BUTTON, UPPER_BUTTON, CROSS, JAB, KICK, KNEE, UPPER }

    private fun pose(action: Action, i: Int, side: Int, size: Float, cadence: Int): TrackedPlayer {
        val marks = MutableList(33) { Landmark(.5f, .5f, 0f) }
        fun point(id: Int, x: Float, y: Float) {
            marks[id] = Landmark(.5f + size * x / 1920f, .27f + size * y / 1080f, 1f)
        }
        for (j in 0..1) {
            val sign = if (j == 0) -1f else 1f
            // Extend, hold briefly, and recover. The elbow crosses the guard at frame 14.
            val recovery = ((31 - i) / 7f).coerceIn(0f, 1f)
            val swing = if (j == side) ((i - 11) / 7f).coerceIn(0f, 1f) * recovery else 0f
            val cross = if (action == Action.CROSS) swing else 0f
            val jab = if (action == Action.JAB) swing else 0f
            val lift = if (j == side && (action == Action.KICK || action == Action.KNEE)) {
                ((i - 11 + cadence) * .1f).coerceIn(0f, .6f) * recovery
            } else 0f
            point(11 + j, .31f * sign, 0f)
            if (j == side && action == Action.UPPER) {
                val arc = ((i - 10) / 4f).coerceIn(0f, 1f) * recovery
                point(13 + j, .45f * sign, .65f - .34f * arc)
                point(15 + j, .46f * sign, .55f - .68f * arc)
            } else {
                point(13 + j, (.39f + .39f * cross) * sign, .53f - .45f * (cross + jab))
                point(15 + j, (.4f + .75f * cross) * sign, .14f)
            }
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
                if (action == Action.UPPER_BUTTON) game.strike(KombatStrike.UPPERCUT)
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

    private fun checkGrid(game: RetroSonicGame, state: ByteArray, mirror: Boolean) {
        game.resetConsole()
        check(core.nativeUnserialize(state))
        val smoother = PoseSmoother()
        val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, mirror)
        var frame = 0
        fun lean(tilt: Float, count: Int, expected: Int) {
            repeat(count) {
                val body = pose(Action.IDLE, 0, 0, 180f, 1)
                val marks = body.landmarks.mapIndexed { i, p ->
                    if (i in 11..16) p.copy(x = p.x + 180f * tilt / 1920f * if (mirror) -1 else 1) else p
                }
                val players = smoother.smooth(listOf(body.copy(landmarks = marks)), (frame++) * 17L, keepTakeoff = true)
                game.update(17, players, transform, settings)
            }
            game.draw(canvas)
            // The lower green edge spans the selected portrait. The vertical sides straddle two columns.
            val green = (0..6).filter { column ->
                val mid = 120 + ((38 + 40 * column) * 720 / 320)
                val y = 67 * 540 / 224
                (mid - 22..mid + 22).all { x ->
                    val color = bitmap.getPixel(x, y)
                    Color.green(color) > Color.red(color) + Color.blue(color)
                }
            }
            check(green == listOf(expected)) { "Expected column $expected after $tilt, got $green at frame $frame" }
        }
        lean(0f, 22, 0)
        lean(.06f, 22, 0)
        lean(.14f, 45, 1)
        lean(.15f, 32, 1)
        lean(0f, 20, 1)
        lean(.13f, 36, 2)
        lean(0f, 20, 2)
        lean(-.14f, 40, 1)
        lean(0f, 32, 1)
    }

    fun run(key: String, report: StringBuilder) {
        val file = File(context.filesDir, "kombat.md")
        val title = checkNotNull(GenesisRomLibrary.parseHeaderTitle(file.readBytes()))
        val rom = GenesisRomInfo("probe", title, file.name, file.absolutePath, file.length(), false)
        check(rom.isKombat)
        val app = context.applicationContext as ActiveKidsApp
        val game = RetroSonicGame(context, app.sound.output, initialRom = rom)
        try {
            val grid = enterFight(game, report, key == "pictures")
            val state = checkNotNull(core.nativeSerialize())
            val idle = replay(game, state, Action.IDLE)
            val punch = replay(game, state, Action.PUNCH_BUTTON)
            val kick = replay(game, state, Action.KICK_BUTTON)
            val upper = replay(game, state, Action.UPPER_BUTTON)
            check(setOf(punch, kick, upper, idle).size == 4) { "Cartridge did not reach the fight" }
            var checks = 0
            for (size in listOf(110f, 185f, 265f)) for (side in 0..1) for (mirror in listOf(false, true)) {
                for (cadence in 1..2) for (action in listOf(Action.CROSS, Action.JAB, Action.KICK, Action.KNEE, Action.UPPER)) {
                    val frames = replay(game, state, action, side, mirror, size, cadence,
                        pictures = key == "pictures" && side == 0 && size == 185f && !mirror && cadence == 1)
                    val expected = when (action) {
                        Action.KICK, Action.KNEE -> kick
                        Action.UPPER -> upper
                        else -> punch
                    }
                    check(frames == expected) { "Mismatch for $action at size $size, side $side, mirror $mirror, cadence $cadence" }
                    checks++
                }
            }
            report.append("Matched $checks motion replays to their touch controls in a live fight.\n")
            for (mirror in listOf(false, true)) checkGrid(game, grid, mirror)
            report.append("Verified one-cell navigation, held leans and neutral stance in both mirror modes.\n")
        } finally {
            game.release()
            bitmap.recycle()
        }
    }
}
