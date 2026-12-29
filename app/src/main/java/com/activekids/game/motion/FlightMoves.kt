package com.activekids.game.motion

import android.util.Log
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.sin

/** Side gates alternate between a climb and a dive. The ordinary clear still counts. */
internal enum class FlightTrick(val action: TrailObstacleKind, val lift: Float) {
    CLIMB(TrailObstacleKind.LOG, 3.6f),
    DIVE(TrailObstacleKind.VINE, -1.65f);

    companion object {
        fun at(checkpoint: Int) = when (checkpoint % 4) {
            2 -> CLIMB
            0 -> DIVE
            else -> null
        }
    }
}

/** Only the two participants see a throw. The target gets the entire warning time,
 * then the shot passes between rock rows if the next one is too close. */
internal class FlightShot(val by: Int, val kind: TrailThrow, durationMs: Long, var aim: Float) {
    var leftMs = durationMs
        private set
    var progress = 0f
        private set
    var evaded = false
        private set

    fun advance(dtMs: Long, target: TrailFlightRun): Boolean {
        if (dtMs <= 0L) return false
        val race = target.race
        if (leftMs > TrailIncoming.LOCK_MS) aim = race.position
        // Project the contact into the clear middle half between two rock rows.
        // Recheck on throttle changes without reversing the shot or freezing it at impact.
        val remaining = (leftMs - dtMs).coerceAtLeast(0)
        val spacing = race.remaining + race.sincePass
        val metresPerMs = race.speed / 3600f
        val crossing = (race.sincePass + remaining * metresPerMs) % spacing
        val delay = when {
            crossing < spacing / 4f -> spacing / 4f - crossing
            crossing > spacing * .75f -> spacing * 1.25f - crossing
            else -> 0f
        }
        leftMs = remaining + kotlin.math.ceil(delay / metresPerMs).toLong()
        progress += (1f - progress) * dtMs / (dtMs + leftMs)
        if (leftMs <= TrailIncoming.LOCK_MS) {
            val cleared = when (kind) {
                TrailThrow.BALL -> target.moves.airborne
                TrailThrow.ROCKET -> target.moves.diving
                TrailThrow.BOMB -> abs(race.position - aim) > JetstreamRace.WING_RADIUS
            }
            evaded = evaded || cleared
        }
        return leftMs == 0L
    }
}

/** Per-seat actions. The shared race only receives the consequences, never synthetic input. */
internal class FlightMoves(private val rules: AppSettings, private val slot: Int) {
    private val body = BodyMotion()
    private val tuning = rules.bodyMotionTuning.copy(sitDepth = rules.runnerDuckPercent / 100f)
    private var kick = TrailKick(rules.runnerKickPercent / 100f)
    private var handUp = false
    private val jumpDuration = (rules.runnerJumpSeconds * 1000f).toLong()
    private var jumpLeft = 0L
    val airborne get() = jumpLeft > 0
    val diving get() = body.sitting && !airborne
    var lift = 0f
        private set
    var held: TrailThrow? = null
        private set
    var loadNumber = 0
        private set
    var incoming: FlightShot? = null
    var ready = false
    val byHand get() = kick.unseenMs > rules.runnerHandDelaySeconds * 1000f
    private var reportedHand = false
    private var reloadMs = 0L
    var protectedMs = 0L
        private set
    private val reload = rules.runnerThrowEverySeconds * 1000L
    private val enabled get() = reload > 0L

    fun clearInput() {
        body.clearMotion()
        kick = TrailKick(rules.runnerKickPercent / 100f)
        handUp = false
        ready = false
    }

    fun calibrate(pose: MotionPose) {
        body.update(0L, pose, tuning, airborne = false)
        handUp = pose.throwHandRaised(rules.runnerHandHeightPercent / 100f)
    }

    fun performed(trick: FlightTrick) = when (trick) {
        FlightTrick.CLIMB -> airborne
        FlightTrick.DIVE -> diving
    }

    /** Returns a rising edge, never a level. Holding a kick cannot fire a reload. */
    fun update(dtMs: Long, pose: MotionPose, multiplayer: Boolean): Boolean {
        if (dtMs <= 0) return false
        jumpLeft = (jumpLeft - dtMs).coerceAtLeast(0)
        protectedMs = (protectedMs - dtMs).coerceAtLeast(0)
        reloadMs = (reloadMs - dtMs).coerceAtLeast(0)
        body.update(dtMs, pose, tuning, airborne)
        if (body.takeoff) jumpLeft = jumpDuration
        if (airborne) {
            lift = FlightTrick.CLIMB.lift * sin(Math.PI * jumpLeft / jumpDuration).toFloat()
        } else {
            val target = if (diving) FlightTrick.DIVE.lift else 0f
            lift += (target - lift) * (dtMs / (dtMs + tuning.leadMs.toFloat()))
        }
        val raised = pose.throwHandRaised(rules.runnerHandHeightPercent / 100f)
        val foot = kick.update(dtMs, pose, body.torso)
        val fire = if (byHand) raised && !handUp else foot
        handUp = raised
        if (enabled && multiplayer && held == null && reloadMs == 0L) {
            held = TrailThrow.entries[(slot + loadNumber) % TrailThrow.entries.size]
            loadNumber++
        }
        if (multiplayer && held != null && byHand && !reportedHand) {
            Log.w("TrailDash", "fallback=true attempted=flight_kick reason=legs_not_visible fallback=raise_hand slot=$slot")
            reportedHand = true
        }
        return multiplayer && held != null && fire && !airborne && !diving
    }

    fun launch(race: JetstreamRace): FlightShot {
        val shot = FlightShot(slot, checkNotNull(held), (rules.runnerThrowSeconds * 1000).toLong(), race.position)
        held = null
        ready = false
        reloadMs = reload
        return shot
    }

    fun hit() {
        protectedMs = ((rules.runnerKnockSeconds + rules.runnerKnockSafeSeconds) * 1000f).toLong()
    }
}
