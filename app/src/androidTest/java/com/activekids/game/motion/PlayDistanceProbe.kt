package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import com.activekids.app
import com.activekids.debug.VirtualPoseDriver
import com.activekids.game.GameEngine
import com.activekids.game.GameKind
import com.activekids.game.GameView
import com.activekids.game.ProximityCause
import com.activekids.game.ProximityState
import com.activekids.pose.Landmark
import com.activekids.pose.PoseFrame
import com.activekids.pose.PoseLandmarks

/** Run with -e campaign distance on a default emulator. Never change the phone's settings or session stats. */
internal fun checkPlayDistance(context: Context, report: StringBuilder) {
    val app = context.app
    val engine = GameEngine(app.settings, app.sound, app.notices, appContext = app)
    val settings = engine.settings
    check(settings.pauseWhenTooClose && settings.closestFeetPercent == 0f && settings.proximityConfirmFrames == 2)
    val view = GameView(context, engine, isTvPresentation = true)
    val image = Bitmap.createBitmap(640, 360, Bitmap.Config.ARGB_8888)
    val base = VirtualPoseDriver(engine).buildPlayerPose(0, 1, 0f, false, null)
    val nose = base[PoseLandmarks.NOSE]
    fun pose(height: Float) = base.toMutableList().apply {
        for (foot in listOf(PoseLandmarks.LEFT_ANKLE, PoseLandmarks.RIGHT_ANKLE)) {
            this[foot] = this[foot].copy(y = nose.y + height * settings.maxPlayerBodyHeight)
        }
    }
    val safe = pose(.85f)
    val edge = pose(1.01f)
    val cropped = safe.mapIndexed { i, p ->
        if (i == PoseLandmarks.LEFT_ANKLE || i == PoseLandmarks.RIGHT_ANKLE) p.copy(visibility = 0f) else p
    }
    var time = 0L
    fun tick(body: List<Landmark>? = null) {
        time += 8
        if (body != null) engine.submitSimulatedFrame(PoseFrame(image, listOf(body), time, 0))
        engine.doFrame(time * 1_000_000)
    }
    engine.simulatedInputActive = true
    engine.attach(view)
    try {
        engine.startDebugGame(GameKind.BUBBLE_POP, countdownOverride = 0, maxPlayersOverride = 1)
        val game = checkNotNull(engine.game)
        repeat(100) { frame ->
            tick(when (frame % 4) { 1 -> edge; 3 -> cropped; else -> safe })
            repeat(7) {
                check(!engine.proximity.showWarning && !engine.proximity.isGamePaused) { "Flash at frame $frame" }
                tick()
            }
        }
        check(engine.players.size == 1)
        tick(safe)
        tick(edge)
        val start = time - 8
        repeat(7) { tick() }
        tick(edge)
        check(engine.proximity.showWarning && engine.proximity.cause == ProximityCause.HEIGHT)
        while (time - start < settings.proximityDelayMs) {
            check(!engine.proximity.isGamePaused)
            tick()
        }
        check(engine.proximity.isGamePaused)
        val stop = time - start
        val frozen = game.summary()
        repeat(250) { tick(cropped) }
        check(game.summary() == frozen && engine.proximity.cause == ProximityCause.INCOMPLETE)
        repeat(300) { tick(safe) }
        check(engine.proximity.state == ProximityState.CLEAR)
        repeat(150) { tick(safe) }
        check(game.summary().secondsLeft < frozen.secondsLeft)
        report.append("Distance: setback=${settings.mechanics.zoneSetbackPercent}%, 800 display ticks, 100 observations, 50 isolated spikes, 0 warnings. " +
            "Sustained crossing paused at ${stop}ms. Frozen 2000ms, visible return resumed gameplay.\n")
    } finally {
        engine.stopGame()
        engine.detach(view)
        image.recycle()
    }
}
