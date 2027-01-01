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
import com.activekids.pose.PoseSmoother
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import java.io.File

/** Exercise the real pointing, foot lift, projectile, HUD and heart pool. No camera or saved progress. */
internal class StreetProbe(private val context: Context, private val canvas: Canvas, private val bitmap: Bitmap) {
    private val transform = FrameTransform(1920f, 1080f, 1920f, 1080f, false)
    private val kind = GameKind.ZOMBIE_STREET

    /** Measure painted pixels at one distance, independent of lane randomisation and HUD. */
    fun checkStature(report: StringBuilder) {
        val view = Canvas(bitmap)
        val pixels = IntArray(320 * 320)
        val heights = mutableListOf<Int>()
        val widths = mutableListOf<Int>()
        val groups = listOf(null to 0..5, Chapter.HALL to 6..7, Chapter.ROOF to 8..15, Chapter.MARKET to 16..23)
        for ((chapter, costumes) in groups) {
            val art = StreetZombieArt(context.resources, chapter)
            for (costume in costumes) repeat(StreetAnimation.WALK) { frame ->
                bitmap.eraseColor(0)
                art.draw(view, costume, frame, 160f, 280f, 270f, 1f, 255)
                bitmap.getPixels(pixels, 0, 320, 0, 0, 320, 320)
                var left = 320
                var right = -1
                var top = 320
                var bottom = -1
                for (i in pixels.indices) if (pixels[i] ushr 24 > 64) {
                    left = minOf(left, i % 320)
                    right = maxOf(right, i % 320)
                    top = minOf(top, i / 320)
                    bottom = maxOf(bottom, i / 320)
                }
                check(left in 1 until right && top in 1 until bottom && right < 319 && bottom < 319) {
                    "Missing or cropped costume $costume, frame $frame"
                }
                heights += bottom - top + 1
                widths += right - left + 1
            }
        }
        report.appendLine("Stride samples ${heights.size}, mean height ${heights.average()}, width ${widths.average()} px")
        // v197 averaged 224 by 111 px. Keep the longer limbs without enlarging the entire sprite.
        check(heights.average() in 236.0..244.0 && widths.average() in 108.0..114.0)
    }

    /** Stage two with slow, irregular camera input and much faster display updates. */
    fun checkKicks(report: StringBuilder) {
        var shots = 0
        val settings = AppSettings(maxPlayers = 1, soundOn = false, musicOn = false, countdownSeconds = 0)
        for (interval in listOf(84L, 91L, 117L)) for (mirror in listOf(false, true))
            for (side in 0..1) for (blur in listOf(false, true)) {
                val view = FrameTransform(1920f, 1080f, 1920f, 1080f, mirror)
                val smoother = PoseSmoother()
                val game = kind.create(settings, context.app.sound, context = context, startLevel = 2) as GameCampaign
                try {
                    check(game.chapter == Chapter.HALL)
                    val street = game.level.innerGame as ZombieStreetGame
                    // Do not spend camera samples on scene decoding. Start the trace on the first playable tick.
                    val still = listOf(pose(0, false, 0))
                    val deadline = SystemClock.elapsedRealtime() + 30_000
                    do {
                        game.update(0L, still, view, settings)
                        check(SystemClock.elapsedRealtime() < deadline) { "Hall art did not load" }
                    } while (game.preparingScene || game.summary().phase == "Waiting for player")
                    var last = street.lastShotForSim
                    var count = 0
                    repeat(13) { i ->
                        val time = interval * i
                        val up = i == 4 || i == 9 || blur && (i == 5 || i == 10)
                        val raw = pose(0, false, time)
                        val marks = raw.landmarks.toMutableList()
                        if (up) {
                            marks[25 + side] = marks[25 + side].let { it.copy(y = it.y - .07f) }
                            marks[27 + side] = marks[27 + side].let {
                                it.copy(y = it.y - .10f, visibility = if (blur) .1f else 1f)
                            }
                        }
                        val people = smoother.smooth(listOf(raw.copy(landmarks = marks)), time, keepTakeoff = true)
                        var left = interval
                        while (left > 0) {
                            val dt = minOf(8L, left)
                            game.update(dt, people, view, settings)
                            if (street.lastShotForSim != last) {
                                check(up) { "Delayed or duplicate shot on frame $i" }
                                count++
                                last = street.lastShotForSim
                            }
                            left -= dt
                        }
                    }
                    check(count == 2) { "Hall: $count shots, interval=$interval mirror=$mirror side=$side blur=$blur" }
                    shots += count
                } finally {
                    game.release()
                }
            }
        report.appendLine("Hall kicks: $shots shots for 48 kicks, no delayed shots on landing.")
    }

    /** Let the cast reach kicking range. Short replays use real hit windows, including a second kick. */
    fun recordCloseKicks(report: StringBuilder) {
        val settings = AppSettings(maxPlayers = 1, soundOn = false, musicOn = false, countdownSeconds = 0,
            zombieApproachSeconds = 5f, zombieIntervalSeconds = 2.3f, zombieFinalSpeed = 1f)
        for (number in 1..4) {
            val game = kind.create(settings, context.app.sound, context = context, startLevel = number) as GameCampaign
            try {
                val folder = File(context.cacheDir, "close/$number")
                check(folder.isDirectory || folder.mkdirs())
                val street = game.level.innerGame as ZombieStreetGame
                val deadline = SystemClock.elapsedRealtime() + 30_000
                do {
                    game.update(0L, listOf(pose(0, false, 0)), transform, settings)
                    check(SystemClock.elapsedRealtime() < deadline) { "Chapter $number did not load" }
                } while (game.preparingScene || game.summary().phase == "Waiting for player")
                var lastKick = -30
                var kicks = 0
                repeat(330) { tick ->
                    val ms = tick * 1000L / 30
                    if (street.simulateCloseKick && tick - lastKick >= 24) {
                        lastKick = tick
                        kicks++
                    }
                    val pose = pose(street.targetZone - 4, tick - lastKick < 8, ms)
                    game.update((tick + 1) * 1000L / 30 - ms, listOf(pose), transform, settings)
                    bitmap.eraseColor(0xff233243.toInt())
                    game.draw(canvas)
                    File(folder, "frame-$tick.jpg").outputStream().use {
                        check(bitmap.compress(Bitmap.CompressFormat.JPEG, 95, it))
                    }
                }
                report.appendLine("Street chapter $number, $kicks kicks, score ${game.summary().scores.single()}")
                check(game.summary().scores.single() > 0 && kicks > 1)
            } finally {
                game.release()
            }
        }
    }

    /** Sample the edges and the floor, away from walkers, aiming cues and the HUD. */
    fun checkWalk(report: StringBuilder) {
        val settings = AppSettings(maxPlayers = 1, soundOn = false, countdownSeconds = 0, zombieShake = 0f)
        val still = listOf(pose(0, false, 0))
        for (chapter in listOf(Chapter.MARKET, Chapter.ROOF)) {
            val game = kind.create(settings, context.app.sound, context = context,
                startLevel = Chapter.afterFirst(kind).indexOf(chapter) + 2) as GameCampaign
            try {
                val deadline = SystemClock.elapsedRealtime() + 30_000
                do {
                    game.update(16L, still, transform, settings)
                    check(SystemClock.elapsedRealtime() < deadline)
                } while (game.preparingScene || game.summary().phase == "Waiting for player")
                fun pixels(): IntArray {
                    bitmap.eraseColor(0xff233243.toInt())
                    game.draw(canvas)
                    return IntArray(3520) { i ->
                        val x = if (i % 2 == 0) 25 + i % 80 else 935 - i % 80
                        val y = (if (i < 1760) 174 else 376) + (i % 1760) / 40
                        bitmap.getPixel(x, y)
                    }
                }
                var start = pixels()
                check(start.contentEquals(pixels())) { "$chapter drifted without a game tick" }
                val intervals = 25
                var leastMovement = 100
                repeat(intervals) { window ->
                    repeat(30) { game.update(16L, still, transform, settings) }
                    val after = pixels()
                    val changes = listOf(0 until 1760, 1760 until start.size).map { region ->
                        region.count { i ->
                            (0..2).sumOf { k ->
                                kotlin.math.abs((start[i] shr (k * 8) and 255) - (after[i] shr (k * 8) and 255))
                            } > 9
                        } * 100 / region.count()
                    }
                    if (window == 0) {
                        report.append("$chapter moving edges and ground (%) $changes\n")
                        check(changes.all { it > 15 }) { "$chapter stationary scenery $changes" }
                    }
                    leastMovement = minOf(leastMovement, changes.min())
                    check(leastMovement > 0) { "$chapter stopped walking in window $window" }
                    start = after
                }
                report.append("$chapter $intervals moving windows, minimum change $leastMovement%\n")
            } finally {
                game.release()
            }
        }
    }

    fun run(report: StringBuilder, capture: Boolean, market: Boolean) {
        val settings = AppSettings(maxPlayers = 1, soundOn = false, musicOn = false, countdownSeconds = 0)
        val game = kind.create(settings, context.app.sound, context = context,
            startLevel = Chapter.afterFirst(kind).indexOf(if (market) Chapter.MARKET else Chapter.ROOF) + 2) as GameCampaign
        try {
            check(game.chapter == if (market) Chapter.MARKET else Chapter.ROOF)
            val street = game.level.innerGame as ZombieStreetGame
            val deadline = SystemClock.elapsedRealtime() + 30_000
            val folder = File(context.cacheDir, if (market) "grocery" else "bridge")
            if (capture) check(folder.isDirectory || folder.mkdirs())
            val frames = if (capture) 660 else 120
            var tick = 0
            var firstCustomer = 0
            var hit = -1
            while (tick < frames) {
                val time = tick * 1000L / 30
                val shopper = street.shopperLaneForSim
                if (market && tick == 1) firstCustomer = checkNotNull(shopper)
                val aim = if (market && tick < 75) firstCustomer else street.targetZone - 4
                // First point without firing. Then make one mistake. Switch to the nearest threat.
                val kick = tick in 45..57 || (tick >= 85 && (tick - 85) % 43 < 12 && street.simulateShot)
                game.update((tick + 1) * 1000L / 30 - time, listOf(pose(aim, kick, time)), transform, settings)
                if (game.preparingScene || game.summary().phase == "Waiting for player") {
                    check(SystemClock.elapsedRealtime() < deadline) { "Street art did not load" }
                    Thread.yield()
                    continue
                }
                val status = game.summary()
                if (tick < 45) check(status.mistakes == 0)
                if (status.mistakes > 0 && hit < 0) hit = tick
                if (market && tick == 74) {
                    check(hit in 46..74 && status.mistakes == 1 && status.scores.single() == 0)
                    check(street.shopperLaneForSim == null)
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
            report.append("${game.chapter} score ${game.summary().scores.single()}, $frames frames\n")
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
