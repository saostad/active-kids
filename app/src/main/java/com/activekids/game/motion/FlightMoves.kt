package com.activekids.game.motion

import android.util.Log
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.exp

/** A relay is a bonus climb. The other barriers must be cleared to pass. */
internal enum class FlightTrick(val lift: Float) {
    CLIMB(3.6f), DIVE(-1.65f), BREAK(0f), RELAY(CLIMB.lift);
}

/** Guided throws wait for a gap in the gates. A straight shot reaches the visible jet first. */
internal class FlightShot(val by: Int, val kind: TrailThrow, durationMs: Long, var aim: Float, val direct: Boolean = false) {
    var trace: TrailAttack? = null
    var leftMs = durationMs
        private set
    var progress = 0f
        private set
    var protectedLaunch = false
    var result: TrailAttack.Result? = null
        private set
    fun resolve(outcome: TrailAttack.Result) {
        result = outcome
        trace?.result = outcome
    }

    var evaded = false
        private set

    fun advance(dtMs: Long, target: TrailFlightRun): Boolean {
        if (dtMs <= 0L) return false
        val race = target.race
        if (!direct && leftMs > TrailIncoming.LOCK_MS) aim = race.position
        // Project the contact into the clear middle half between two rock rows.
        // Recheck on throttle changes without reversing the shot or freezing it at impact.
        val remaining = (leftMs - dtMs).coerceAtLeast(0)
        val spacing = race.remaining + race.sincePass
        val metresPerMs = race.speed / 3600f
        val crossing = (race.sincePass + remaining * metresPerMs) % spacing
        val delay = when {
            direct -> 0f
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
        trace?.progress = progress
        if (leftMs == 0L) resolve(when {
            evaded -> TrailAttack.Result.EVADED
            protectedLaunch -> TrailAttack.Result.SHIELD
            else -> TrailAttack.Result.HIT
        })
        return leftMs == 0L
    }
}

/** Per-seat actions. The shared race only receives the consequences, never synthetic input. */
internal class FlightMoves(private val rules: AppSettings, private val slot: Int) {
    private val body = BodyMotion()
    private val takeoff = TrailTakeoff()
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
    var reserve = (rules.runnerOpeningThrows - 1).coerceAtLeast(0)
        private set
    var protectedMs = 0L
        private set
    private val reload = rules.runnerThrowEverySeconds * 1000L
    private val enabled get() = reload > 0L
    var rivals = false
        private set
    val stowed = ArrayDeque<TrailThrow>()

    fun collect(kind: TrailThrow) {
        held?.let {
            stowed.addFirst(it)
            reserve++
        }
        held = kind
        reloadMs = 0
    }

    fun clearInput() {
        body.clearMotion()
        takeoff.reset()
        kick = TrailKick(rules.runnerKickPercent / 100f)
        handUp = false
        ready = false
    }

    fun calibrate(pose: MotionPose) {
        body.update(0L, pose, tuning, airborne = false)
        takeoff.reset(pose)
        handUp = pose.throwHandRaised(rules.runnerHandHeightPercent / 100f)
    }

    /** Returns a rising edge, never a level. Holding a kick cannot fire a reload. */
    fun update(dtMs: Long, pose: MotionPose, multiplayer: Boolean, race: JetstreamRace): Boolean {
        if (dtMs <= 0) return false
        rivals = multiplayer && enabled
        jumpLeft = (jumpLeft - dtMs).coerceAtLeast(0)
        protectedMs = (protectedMs - dtMs).coerceAtLeast(0)
        reloadMs = (reloadMs - dtMs).coerceAtLeast(0)
        body.update(dtMs, pose, tuning, airborne)
        if (takeoff.update(dtMs, pose, body, tuning, rules.runnerJumpPercent / 100f, rules.mechanics, airborne, pushOnly = true)) jumpLeft = jumpDuration
        val raised = pose.throwHandRaised(rules.runnerHandHeightPercent / 100f)
        val foot = kick.update(dtMs, pose, body.torso)
        val fire = (if (byHand) raised && !handUp else foot) && !airborne && !diving
        val breaker = race.trick == FlightTrick.BREAK
        race.respond(airborne, diving, fire, incoming != null)
        // Carry a well-timed movement through the opening, even after landing.
        // Only the real body state can dodge a friend's shot.
        val target = when {
            race.activated && !breaker -> checkNotNull(race.trick).lift
            airborne -> FlightTrick.CLIMB.lift * sin(Math.PI * jumpLeft / jumpDuration).toFloat()
            diving -> FlightTrick.DIVE.lift
            else -> 0f
        }
        lift += (target - lift) * (1f - exp(-dtMs / rules.jetAttitudeMs))
        handUp = raised
        if (enabled && multiplayer && held == null && reloadMs == 0L) {
            held = TrailThrow.entries[(slot + loadNumber) % TrailThrow.entries.size]
            loadNumber++
        }
        if ((breaker || multiplayer && held != null) && byHand && !reportedHand) {
            Log.w("TrailDash", "fallback=true attempted=flight_kick reason=legs_not_visible fallback=raise_hand slot=$slot")
            reportedHand = true
        }
        return !breaker && multiplayer && held != null && fire
    }

    /** A bridge or sector start can supply an empty launcher even mid-reload. */
    fun restock() {
        if (!enabled || rules.runnerOpeningThrows <= 0) return
        if (held == null) extraThrow()
        reserve = maxOf(reserve, rules.runnerOpeningThrows - 1)
    }

    fun extraThrow() {
        if (!enabled) return
        if (held == null) {
            held = TrailThrow.entries[(slot + loadNumber) % TrailThrow.entries.size]
            loadNumber++
            reloadMs = 0
        } else reserve++
    }

    fun takeCover() {
        protectedMs = maxOf(protectedMs, (rules.runnerKnockSafeSeconds * 1000).toLong())
    }

    fun launch(race: JetstreamRace, gapMetres: Float? = null): FlightShot {
        val warning = (rules.runnerThrowSeconds * 1000).toLong()
        val duration = if (gapMetres == null) warning else {
            val closing = rules.mechanics.runnerShotSpeedKmh / 3600f
            minOf(warning, kotlin.math.ceil(gapMetres * FlightPlan.SCALE / closing).toLong().coerceAtLeast(1L))
        }
        val shot = FlightShot(slot, checkNotNull(held), duration, race.position, gapMetres != null)
        held = null
        ready = false
        if (reserve > 0) {
            reserve--
            held = stowed.removeFirstOrNull() ?: TrailThrow.entries[(slot + loadNumber++) % TrailThrow.entries.size]
        } else reloadMs = reload
        return shot
    }

    fun hit() {
        protectedMs = ((rules.runnerKnockSeconds + rules.runnerKnockSafeSeconds) * 1000f).toLong()
    }
}
