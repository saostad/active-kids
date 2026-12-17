package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import com.activekids.audio.FlightAudio
import com.activekids.audio.SoundFx
import com.activekids.game.GameKind
import com.activekids.game.MenuIconAssets
import com.activekids.game.ParticleStyle
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings

internal class JetstreamRallyGame(settings: AppSettings, sound: SoundFx, context: Context?) :
    TimedMotionGame(settings, sound) {
    override val kind = GameKind.JETSTREAM_RALLY
    override val countdownCaption get() = tr(
        "Stand straight, lean to steer, spread arms to boost",
        "صاف بایست، برای هدایت خم شو و برای شتاب دست‌ها را باز کن",
    )
    private val flightSound = sound
    override val countdownSound = SoundFx.Sfx.JET_START
    override val launchSound = SoundFx.Sfx.JET_LAUNCH
    override val scoreSound: SoundFx.Sfx? = null
    override val mistakes get() = race.hits
    override val streak get() = race.streak
    override val showPlayerScorePills = false
    private val race = JetstreamRace(settings)
    private val trails = LimbTrails(1)
    private val scene = JetstreamScene(settings.sceneryOpacityPercent, MenuIconAssets.icon(context, kind))
    var frame = scene.snapshot(race, 0, 0f)
        private set
    private var neutral = 0f

    internal val targetLean get() = when {
        playTimeMs == 0L || race.obstacle != 0f -> 0f
        else -> race.fullLean * (1f + race.skimStart) / 2 * if (race.checkpoint % 4 == 1) 1 else -1
    }
    internal val spreadArms get() = race.obstacle != 0f && race.fuel > 0f

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        val pilot = poses[0] ?: return false
        if (!pilot.measuredTorso) return false
        if (playTimeMs == 0L) {
            neutral = pilot.lean
            flightSound.prepareFlight()
        }
        return true
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        val hits = race.hits
        val pilot = poses.getValue(0)
        val boosted = race.boosting
        val checkpoint = race.checkpoint
        val nearMisses = race.nearMisses
        trails.update(poses)
        val previous = race.position
        race.advance(dtMs, pilot.lean - neutral, race.armsOut(pilot))
        scene.animate(race, previous, dtMs)
        frame = scene.snapshot(race, playTimeMs, roundProgress)
        flightSound.updateFlight(FlightAudio(
            speed = race.speed,
            thrust = frame.thrust,
            bank = race.position,
            skim = if (race.skimming) 1f else 0f,
            surge = !boosted && race.boosting,
            impact = race.hits > hits,
            pass = if (race.checkpoint != checkpoint && race.hits == hits) race.passedObstacle - race.position else null,
        ))
        val scored = race.score > scores[0]
        scores[0] = race.score
        val x = scene.shipX(race.position)
        if (race.nearMisses > nearMisses) {
            fx.burst(x, JetstreamScene.SHIP_Y, ParticleStyle.SPARKLE, 16, kind.accentColor)
            val message = tr("NEAR MISS +1", "عبور نزدیک ۱+")
            fx.popup(message, x, JetstreamScene.SHIP_Y - 100f, kind.accentColor)
        }
        if (race.hits > hits) {
            fx.burst(x, JetstreamScene.SHIP_Y, ParticleStyle.EMBER, 22, kind.secondaryColor)
            fx.shake(12f)
            fx.flash(0xFFFF413B.toInt())
        }
        return scored
    }

    fun drawBackup(canvas: Canvas) = scene.backup(canvas, race)

    fun drawStatus(canvas: Canvas, goal: String, hearts: String?) = scene.status(canvas, goal, hearts)

    override fun drawTopHud(canvas: Canvas) = Unit

    override fun drawPlay(canvas: Canvas) {
        scene.draw(canvas, race, frame, roundProgress, secondsLeft, hints)
        trails.draw(canvas, if (race.boosting) kind.secondaryColor else kind.accentColor)
    }
}
