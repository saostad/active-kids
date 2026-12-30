package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.withSave
import com.activekids.audio.FlightAudio
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameEffects
import com.activekids.game.GameSpace
import com.activekids.game.HintBudget
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Flight acts (World 9) of Trail Dash for 1 to 4 players.
 *
 * Each act begins with a short 3D boarding sequence on the Trail Dash runway where every player's chosen
 * character sprints toward their colour-matched fighter jet, leaps into the cockpit, ignites the engines
 * and rockets into the sky before handing off seamlessly into the 3D canyon flight.
 */
internal class TrailFlightParty(
    private val settings: AppSettings,
    private val difficulty: GameDifficulty,
    private val stage: TrailStage,
    private val actMs: Long,
    private val startMs: Long,
    private val leadCharacter: TrailCharacter,
    private val assets: TrailDashAssets,
    private val hints: HintBudget,
    private val cue: (SoundFx.Sfx) -> Unit,
    private val onPrepareFlight: () -> Unit = {},
    private val onFlightAudio: (FlightAudio) -> Unit = {},
    private val seed: Int = Random.nextInt(),
) {
    private val flightRules = stage.flightSettings(settings, difficulty)
    val boardingMs: Long = if (startMs > 0L) 0L else (settings.jetBoardingSeconds * 1000f).roundToInt().toLong().coerceAtLeast(0L)
    var boardingElapsedMs: Long = 0L
        private set
    val isBoarding: Boolean get() = boardingElapsedMs < boardingMs
    val boardingProgress: Float get() = if (boardingMs <= 0L) 1f else (boardingElapsedMs.toFloat() / boardingMs).coerceIn(0f, 1f)

    var flightElapsedMs: Long = startMs
        private set
    var checkpointPassed: Boolean = startMs > 0L
        private set
    val field = TrailRace<TrailFlightRun>(flightRules, seed, actMs - startMs + boardingMs,
        RaceCourse.flight(actMs, startMs, flightRules), boardingMs, difficulty, leadCharacter)
    val runs = field.humans
    private val order = ArrayList<Int>()
    private val stands = HashMap<Int, Float>()
    val screens = TrailScreens()
    var started = false
        private set
    private val lastPoses = LinkedHashMap<Int, MotionPose>()
    private var eliminated: Set<Int> = emptySet()
    private var flightPrepared = false
    private var takeoffFlashMs = 0L
    private var boardingStartCued = false
    private var boardingLaunchCued = false
    private var checkpointBannerMs = 0L
    private var leader: Int? = null

    var picture: TrailPicture? = null
        private set

    val playing: List<TrailFlightRun> get() = runs.values.filter { it.running }
    val anyoneSeen: Boolean get() = runs.values.any { it.running && it.missingMs < TRACKING_GRACE_MS }
    private val patience = settings.runnerViewSeconds * 1000L

    fun eliminate(slots: Set<Int>) {
        val newly = slots - eliminated
        eliminated = slots
        for (slot in newly) runs[slot]?.markOut()
        field.standings()
    }

    private fun makeRun(slot: Int, computer: TrailComputer? = null) =
        TrailFlightRun(
            slot = slot,
            character = leadCharacter.forRunner(slot),
            rules = flightRules,
            route = stage.route,
            runwayZone = stage.runwayZone,
            seed = seed,
            shakeScale = settings.runnerShakePercent / 100f,
            assets = assets,
            computer = computer,
            finishMetres = field.course.finish,
            fromCheckpoint = startMs > 0L,
        )

    private fun meet(slot: Int, pose: MotionPose, late: Boolean) {
        val run = makeRun(slot)
        if (late) playing.filter { it.missingMs == 0L }.maxByOrNull { it.race.distance }?.let(run::join)
        run.calibrate(pose)
        if (slot in eliminated) run.markOut()
        runs[slot] = run
        if (late) place(slot, pose)
    }

    private fun place(slot: Int, pose: MotionPose) {
        stands[slot] = pose.hipCenter.x
        order.remove(slot)
        order.add(order.indexOfFirst { (stands[it] ?: 0f) > pose.hipCenter.x }.takeIf { it >= 0 } ?: order.size, slot)
    }

    fun gather(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!started) {
            if (poses.isEmpty()) return false
            for ((slot, pose) in poses) {
                lastPoses[slot] = pose
                val run = runs[slot]
                if (run == null) meet(slot, pose, late = false) else run.calibrate(pose)
                runs.getValue(slot).missingMs = 0L
            }
            val gone = runs.values.filter { it.slot !in poses }
            for (run in gone) {
                run.missingMs += dtMs
                if (run.missingMs > LEFT_BEFORE_START_MS) {
                    runs.remove(run.slot)
                    lastPoses.remove(run.slot)
                }
            }
            return true
        }
        val seen = poses.filterKeys { it !in eliminated }
        for ((slot, pose) in seen) {
            lastPoses[slot] = pose
            val run = runs[slot]
            if (run == null) {
                meet(slot, pose, late = true)
            } else {
                run.missingMs = 0L
                if (run.away) {
                    run.away = false
                    run.idleMs = 0L
                    run.calibrate(pose)
                    place(slot, pose)
                }
            }
        }
        for (run in runs.values) {
            if (run.out || run.slot in seen) continue
            if (run.missingMs == 0L && seen.isNotEmpty()) run.moves.clearInput()
            run.missingMs += dtMs
            if (!run.away && run.missingMs >= PLAYER_DROP_MS && seen.isNotEmpty()) run.away = true
        }
        return seen.isNotEmpty() || anyoneSeen
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        if (field.humanFinish != null || dtMs <= 0L) {
            for (run in runs.values) run.clearGain()
            return false
        }
        if (!started) {
            started = true
            for (run in runs.values) place(run.slot, checkNotNull(lastPoses[run.slot]))
        }
        val people = runs.values.filter { it.running && it.slot in poses }
        if (people.isEmpty()) {
            for (run in runs.values) run.clearGain()
            return false
        }

        field.fill({ slot, controller ->
            makeRun(slot, controller).also { it.calibrate(controller.pose()) }
        }, { slot ->
            for (run in runs.values + field.computers.values) {
                if (run.moves.incoming?.by == slot) run.moves.incoming = null
            }
            if (leader == slot) leader = null
        })
        field.advance(dtMs)
        val computers = field.computers.values.filter { it.racing }
        val pilots = people + computers
        for (run in people) run.attacks?.advance(dtMs, pilots)
        if (isBoarding) {
            val prevProgress = boardingProgress
            boardingElapsedMs = (boardingElapsedMs + dtMs).coerceAtMost(boardingMs)
            val progress = boardingProgress
            if (!boardingStartCued && prevProgress < BOARD_LAND && progress >= BOARD_LAND) {
                boardingStartCued = true
                cue(SoundFx.Sfx.JET_START)
            }
            if (!boardingLaunchCued && prevProgress < BOARD_LIFTOFF && progress >= BOARD_LIFTOFF) {
                boardingLaunchCued = true
                cue(SoundFx.Sfx.JET_LAUNCH)
            }
            for (run in computers) run.computer?.settle(dtMs, 0)
            for (run in people) {
                // Keep neutral lean updated while waiting to take off so steering begins centered.
                poses[run.slot]?.let(run::calibrate)
                run.advanceBoarding(dtMs, progress, prevProgress)
            }
            if (!isBoarding) {
                takeoffFlashMs = TAKEOFF_FLASH_MS
                prepareFlightAudio()
            }
            field.standings()
            show(dtMs, people)
            return false
        }

        prepareFlightAudio()
        for (run in runs.values) if (run.slot !in poses) run.momentum.clearDraft()
        field.draft(pilots, dtMs)
        if (takeoffFlashMs > 0L) takeoffFlashMs = (takeoffFlashMs - dtMs).coerceAtLeast(0L)
        if (checkpointBannerMs > 0L) checkpointBannerMs = (checkpointBannerMs - dtMs).coerceAtLeast(0L)

        flightElapsedMs += dtMs
        if (!checkpointPassed && people.any { field.course.progress(it.distance) >= .5f }) {
            checkpointPassed = true
            checkpointBannerMs = 2_000L
            cue(SoundFx.Sfx.POWERUP)
        }
        val fire = ArrayList<TrailFlightRun>()
        var scored = false
        var leadAudio: FlightAudio? = null
        for (run in runs.values) {
            if (run in pilots) {
                val pose = poses.getValue(run.slot)
                run.race.sector = stage.flightSector(field.course.progress(run.distance) >= .5f)
                val armed = run.race.activated
                if (run.moves.update(dtMs, pose, pilots.size > 1, run.race)) fire += run
                if (!armed && run.race.activated) {
                    when (run.race.trick) {
                        FlightTrick.BREAK -> {
                            run.breach()
                            cue(SoundFx.Sfx.KICK)
                            cue(SoundFx.Sfx.ROCKET_FLY)
                        }
                        FlightTrick.CLIMB, FlightTrick.RELAY -> cue(SoundFx.Sfx.JUMP)
                        FlightTrick.DIVE -> cue(SoundFx.Sfx.WHOOSH)
                        null -> Unit
                    }
                }
                if (run.advanceRocket(dtMs)) cue(SoundFx.Sfx.SMASH)
                val prevRings = run.race.totalRings
                val rolling = run.race.rolling
                val outcome = run.advanceFlight(dtMs, pose)
                if (run.collectedBox) cue(SoundFx.Sfx.SPARKLE)
                if (run.race.totalRings > prevRings) cue(when (run.race.ringCount) {
                    1 -> SoundFx.Sfx.JET_RING_LOW
                    2 -> SoundFx.Sfx.JET_RING_MID
                    else -> SoundFx.Sfx.JET_RING_HIGH
                })
                if (outcome.trick) cue(if (run.race.rolling) SoundFx.Sfx.WHOOSH else SoundFx.Sfx.POWERUP)
                if (rolling && !run.race.rolling && !outcome.hitRock && !outcome.hitWall) cue(SoundFx.Sfx.PERFECT)
                if (outcome.scored) scored = true
                if (outcome.nearMiss) cue(SoundFx.Sfx.SPARKLE)
                // The engine follows the first pilot, but any pilot can make
                // the single spatial impact in this frame.
                if (leadAudio == null) leadAudio = outcome.audio
                else if (leadAudio.impactPan == null && outcome.audio.impactPan != null) {
                    leadAudio = leadAudio.copy(impactPan = outcome.audio.impactPan)
                }
            } else {
                run.idleMs += dtMs
                run.settleIdle(dtMs)
            }
        }
        for (run in computers) {
            val controller = checkNotNull(run.computer)
            run.race.sector = stage.flightSector(field.course.progress(run.distance) >= .5f)
            val pose = controller.fly(run)
            if (run.moves.update(dtMs, pose, pilots.size > 1, run.race)) fire += run
            run.advanceFlight(dtMs, pose)
            controller.settle(dtMs, run.race.hits)
            if (controller.hearts == 0) run.markOut()
        }
        val racing = pilots.filter { it.running }
        resolveRace(racing, fire, dtMs)
        field.crossLine(dtMs)
        leadAudio?.let(onFlightAudio)
        show(dtMs, racing)
        return scored
    }

    /** First settle all crossings, then select targets using the same instant for every pilot. */
    private fun resolveRace(pilots: List<TrailFlightRun>, fire: List<TrailFlightRun>, dtMs: Long) {
        for (target in runs.values + field.computers.values) {
            val shot = target.moves.incoming ?: continue
            val source = pilots.firstOrNull { it.slot == shot.by }
            if (source == null || target !in pilots) {
                target.moves.incoming = null
                continue
            }
            if (!shot.advance(dtMs, target)) continue
            target.moves.incoming = null
            if (shot.evaded) {
                target.momentum.earn(TrailMomentum.Move.DODGE)
                target.reward(tr("DODGED!", "جاخالی!"))
                if (target.computer == null || source.computer == null) cue(shot.kind.impactSound(TrailAttack.Result.EVADED))
            } else if (shot.protectedLaunch || target.moves.protectedMs > 0L) {
                shot.resolve(TrailAttack.Result.SHIELD)
                cue(shot.kind.impactSound(TrailAttack.Result.SHIELD))
            } else {
                if (shot.kind == TrailThrow.BOMB) {
                    for (other in pilots) {
                        if (other === source || other === target || other.moves.protectedMs > 0L) continue
                        if (source.computer != null && other.computer == null && field.inPractice()) continue
                        val force = target.blastForce(other)
                        if (force <= 0f) continue
                        other.tagged(shot.kind, force)
                        shot.trace?.alsoHit?.add(other)
                        if (other.computer == null) cue(shot.kind.impactSound(TrailAttack.Result.HIT))
                    }
                }
                target.tagged(shot.kind)
                source.reward(tr("HIT!", "زدی!"))
                if (target.computer == null || source.computer == null) cue(shot.kind.impactSound(TrailAttack.Result.HIT))
            }
        }
        for (source in pilots) {
            val open = pilots.filter { it !== source && it.moves.incoming == null && it.moves.protectedMs == 0L }
            val weapon = source.moves.held
            val aligned = if (source.computer != null || source !in fire || weapon == TrailThrow.BALL) null else open.asSequence().filter {
                it.distance > source.distance && it.race.road == source.race.road && it.race.sector == source.race.sector &&
                    abs(it.race.position - source.race.position) <= JetstreamRace.WING_RADIUS
            }.minByOrNull { it.distance }
            val target = aligned ?: field.target(source, open)
            source.moves.ready = target != null
            if (source !in fire || target == null) continue
            val shot = source.moves.launch(target.race, if (aligned === target) target.distance - source.distance else null)
            shot.trace = source.attacks?.fire(shot.kind, target)
            shot.protectedLaunch = field.inPractice() && source.computer != null && target.computer == null
            field.launched(source, target)
            target.moves.incoming = shot
            if (target.computer != null && source.computer != null) continue
            cue(SoundFx.Sfx.KICK)
            cue(shot.kind.launchSound)
        }
        val first = pilots.maxByOrNull { it.race.distance }
        val prior = pilots.firstOrNull { it.slot == leader }
        if (pilots.size < 2 || first == null) leader = null
        else if (prior == null) leader = first.slot
        else if (first.race.distance > prior.race.distance) {
            leader = first.slot
            if (first.computer == null) {
                first.pass()
                cue(SoundFx.Sfx.PERFECT)
            }
        }
    }

    private fun prepareFlightAudio() {
        if (flightPrepared) return
        flightPrepared = true
        onPrepareFlight()
    }

    private fun isShown(run: TrailFlightRun) = run.running || run.idleMs < if (run.out) OUT_SHOWN_MS else patience

    private fun show(dtMs: Long, pilots: List<TrailFlightRun>) {
        val stay = order.filter { isShown(runs.getValue(it)) }
        screens.divide(stay.ifEmpty { order.take(1) }.take(com.activekids.game.GameKind.TRAIL_DASH.supportedPlayers))
        screens.advance(dtMs)
        val tiles = screens.shown.mapNotNull { slot ->
            val at = screens.place(slot)
            if (at[2] < TrailParty.SMALLEST || at[3] < TrailParty.SMALLEST) return@mapNotNull null
            val run = runs.getValue(slot)
            val width = at[2] * GameSpace.WIDTH
            val height = at[3] * GameSpace.HEIGHT
            if (isBoarding) {
                val frame = run.boardingFrame(boardingProgress, width, height)
                TrailPicture.Tile(frame = frame, place = at)
            } else {
                val flight = run.flightFrame(run.race.sector, flightElapsedMs, (takeoffFlashMs.toFloat() / TAKEOFF_FLASH_MS).coerceIn(0f, 1f), pilots)
                TrailPicture.Tile(frame = null, place = at, flight = flight)
            }
        }
        picture = TrailPicture(tiles)
    }

    fun debugSlotAt(x: Float) = stands.minByOrNull { abs(it.value - x) }?.key

    fun targetLean(slot: Int): Float {
        if (isBoarding) return 0f
        val run = runs[slot] ?: return 0f
        val r = run.race
        return when {
            flightElapsedMs == 0L || r.checkpoint % 2 == 0 -> 0f
            r.triple && slot == 0 -> 0f
            r.entry != null -> r.fullLean * (1f + r.skimStart) / 2f * if (slot % 2 == 0) 1f else -1f
            r.openRow -> 0f
            r.route == FlightRoute.SLALOM -> -kotlin.math.sign(r.obstacle) * r.fullLean * (1f + r.skimStart) / 2f
            else -> r.fullLean * (1f + r.skimStart) / 2f * if (r.checkpoint % 4 == 1) 1f else -1f
        }
    }

    fun spreadArms(slot: Int): Boolean {
        if (isBoarding) return false
        val run = runs[slot] ?: return false
        return run.race.checkpoint % 2 == 0 && run.race.fuel > 0f
    }

    fun drawView(
        canvas: Canvas,
        run: TrailFlightRun,
        tileWidth: Float,
        tileHeight: Float,
        alone: Boolean,
        onRight: Boolean,
        onTop: Boolean,
        hearts: Int?,
        heartLimit: Int,
        warmUpSeconds: Int,
    ) {
        val scale = TrailRun.scaleFor(tileWidth, tileHeight)
        val virtualW = tileWidth / scale
        val virtualH = tileHeight / scale
        canvas.withSave {
            scale(scale, scale)
            if (isBoarding) {
                run.drawBoardingHud(this, virtualW, virtualH, boardingProgress, alone)
            } else {
                run.drawFlightHud(
                    this, virtualW, virtualH, alone, onRight, onTop,
                    sector = run.race.sector,
                    place = field.rank(run),
                    hearts = hearts, heartLimit = heartLimit, warmUpSeconds = warmUpSeconds,
                    checkpointBannerMs = checkpointBannerMs, hints = hints,
                )
            }
        }
    }

    fun drawBackup(canvas: Canvas, run: TrailFlightRun, tileWidth: Float, tileHeight: Float) {
        val scale = TrailRun.scaleFor(tileWidth, tileHeight)
        canvas.withSave {
            scale(scale, scale)
            run.drawBackup(this, tileWidth / scale, tileHeight / scale, isBoarding)
        }
    }

    companion object {
        private const val TRACKING_GRACE_MS = 1_500L
        private const val PLAYER_DROP_MS = 1_000L
        private const val LEFT_BEFORE_START_MS = 1_200L
        private const val OUT_SHOWN_MS = 2_600L
        private const val TAKEOFF_FLASH_MS = 380L
        internal const val BOARD_LEAP = 0.50f
        internal const val BOARD_LAND = 0.72f
        internal const val BOARD_LIFTOFF = 0.74f
    }
}

internal data class FlightTickOutcome(
    val scored: Boolean,
    val trick: Boolean,
    val hitRock: Boolean,
    val hitWall: Boolean,
    val nearMiss: Boolean,
    val audio: FlightAudio,
)

/** One player's boarding sequence and supersonic canyon flight. */
internal class TrailFlightRun(
    override val slot: Int,
    override val character: TrailCharacter,
    rules: AppSettings,
    route: FlightRoute,
    private val runwayZone: TrailZone,
    seed: Int,
    private val shakeScale: Float,
    private val assets: TrailDashAssets,
    override val computer: TrailComputer? = null,
    finishMetres: Float = Float.POSITIVE_INFINITY,
    private val fromCheckpoint: Boolean = false,
) : TrailRacer {
    override var finishTimeMs: Double? = null
    override val distance get() = race.distance
    private var opponents: List<TrailFlightRun> = emptyList()
    private fun racerTag(id: Int) = opponents.firstOrNull { it.slot == id }?.tag ?: AppLocale.playerTag(id)
    val accent: Long get() = character.accent
    override val momentum = TrailMomentum(rules)
    private val timingWindow = rules.runnerPerfectMs
    private var precise = false
    private var wasActivated = false
    val race = JetstreamRace(rules, Random(seed), route, computer?.pace ?: 1f, computer?.row ?: 0, finishMetres,
        obstaclePercent = TrailTraffic.density(rules))
    val moves = FlightMoves(rules, slot)
    private val boxSeed = seed
    private val boxPeriod = if (rules.mechanics.runnerBoxSeconds <= 0f) 0 else
        (rules.mechanics.runnerBoxSeconds * rules.jetSpeedKmh / (3.6f * rules.jetSpacingMeters)).roundToInt().coerceAtLeast(1)
    private val boxReveal = rules.mechanics.runnerEffectLifeMs
    private var revealLeft = 0L
    var collectedBox = false
        private set
    private fun boxRow(): Float? {
        if (!moves.rivals || boxPeriod <= 0 || race.lastStraight || race.branch != null ||
            (race.checkpoint - 1) % boxPeriod != 0) return null
        val span = race.remaining + race.sincePass
        return (FlightRings.FIRST * .6f * span - race.sincePass).takeIf { it > 0f }
    }
    val attacks = if (computer == null) TrailAttacks(rules) else null
    private var view: RallyFrame? = null
    private var rank = 0
    private val badgeX = FloatArray(TrailCharacter.entries.size)
    private val badgeY = FloatArray(TrailCharacter.entries.size)
    override var points = 0
        private set
    private val runwayPlan = TrailPlan(seed, 0.02f, 1_000_000f, 0f, 0f)
    private val world by lazy(LazyThreadSafetyMode.NONE) {
        TrailWorld(TrailCourse(Random(seed), runwayPlan), seed, runway = true).apply {
            start(runwayZone, TrailLook.Light.DAY, RUNWAY_START)
        }
    }
    private val sparks = TrailSparks(Random(seed + 7))
    private val fx = GameEffects()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val vignette = Paint()
    private var vignetteHeight = 0f
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val type = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD_ITALIC)
        setShadowLayer(7f, 0f, 3f, 0xEE000010.toInt())
    }
    private val rect = RectF()
    private val accentR = ((accent shr 16) and 0xFF) / 255f
    private val accentG = ((accent shr 8) and 0xFF) / 255f
    private val accentB = (accent and 0xFF) / 255f

    override var out = false
        private set
    override var away = false
    var missingMs = 0L
    var idleMs = 0L
    var gained = 0
        private set

    private val steering = FlightSteering(rules)
    private val chase = FlightChase(rules)
    private val wake = FlightWake()
    private val rollsEnabled = rules.jetRollSeconds > 0f
    private val blastRadius = rules.mechanics.runnerBombRadius
    private val gravity = rules.runnerGravity
    private val knockMs = (rules.runnerKnockSeconds * 1000f).toLong()
    private var blastMs = 0L
    private var blastDuration = 0L
    val blastPhase get() = if (blastMs == 0L) 1f else 1f - blastMs.toFloat() / blastDuration
    private val blastSpin get() = if (blastMs > 0L) -TrailMotion.flip(blastPhase) else 0f
    private val altitude get() = when {
        blastMs > 0L -> TrailMotion.blastLift(blastPhase, blastDuration, gravity)
        race.rolling -> maxOf(moves.lift, race.arcHeight)
        else -> moves.lift
    }
    private val relativeLift get() = altitude - chase.elevation
    private var ringPulse = 0f
    private val ringFadeMs = rules.runnerJumpSeconds * 1000f
    private val crowded = rules.runnerRaceSize > com.activekids.game.GameKind.TRAIL_DASH.supportedPlayers
    private val style = rules.runnerStylePercent / 100f
    private val runnerScale = rules.runnerSizePercent / 100f
    private val size = rules.jetSizePercent / 100f
    private val projectileScale = rules.mechanics.runnerProjectilePercent / 100f
    // Keep enough room for the runner in the cockpit on the runway.
    private val boardingScale = .5f + size * .5f
    private val cameraPosition get() = bridge?.lane(chase.position) ?: chase.position
    private var bridge: FlightBridge? = null
    private var contact: FlightHit? = null
    private var impactMs = 0L
    private val bank get() = chase.bank
    private val thrust get() = chase.thrust
    private var shakeMs = 0L
    private var shakeDuration = 0L
    private var shakeStrength = 0f
    private val effects = TrailEffects(rules)
    private var runwayDistance = RUNWAY_START
    private var runwayTimeMs = 0L
    private var stride = 0f
    private var boardingSparksBurst = false

    fun markOut() {
        out = true
    }

    fun join(other: TrailFlightRun) {
        race.joinAt(other.race)
        chase.join(race.position)
    }

    fun calibrate(pose: MotionPose) {
        moves.calibrate(pose)
        steering.calibrate(pose)
    }

    fun advanceBoarding(dtMs: Long, progress: Float, prevProgress: Float) {
        runwayTimeMs += dtMs
        val dtSec = dtMs / 1000f
        runwayDistance = cameraAt(progress)
        stride = (stride + dtSec * 3.8f) % 1f
        sparks.update(dtMs)

        val jetAt = jetAt(progress)
        if (!boardingSparksBurst && prevProgress < TrailFlightParty.BOARD_LAND && progress >= TrailFlightParty.BOARD_LAND) {
            boardingSparksBurst = true
            sparks.burst(42, 0f, 1.0f, jetAt, accent, 8f, 0.35f, 520f, along = 8f, gravity = 3f)
            sparks.burst(28, 0f, 0.9f, jetAt - 1.5f, 0x35E6FF, 10f, 0.4f, 480f, along = -12f, gravity = 1f)
        }
        if (progress >= TrailFlightParty.BOARD_LAND) {
            val climb = ((progress - TrailFlightParty.BOARD_LAND) / (1f - TrailFlightParty.BOARD_LAND)).coerceIn(0f, 1f)
            val jetY = 7.2f * climb * climb
            sparks.burst(4, 0f, jetY + 0.5f, jetAt - 2.0f * boardingScale, 0x35E6FF, 4.5f, 0.28f, 260f, along = -26f, gravity = 0.5f)
            sparks.burst(2, -1.6f * boardingScale, jetY + 0.5f, jetAt - 1.4f * boardingScale, accent, 3.5f, 0.22f, 220f, along = -24f, gravity = 0.5f)
            sparks.burst(2, 1.6f * boardingScale, jetY + 0.5f, jetAt - 1.4f * boardingScale, accent, 3.5f, 0.22f, 220f, along = -24f, gravity = 0.5f)
        }
        val runnerViews = boardingRunners(progress)
        world.advance(dtMs, runwayDistance, runwayZone, TrailLook.Light.DAY, null, TrailLook.Light.DAY, TrailRoad.MAIN, runnerViews, boosting = progress >= TrailFlightParty.BOARD_LAND)
    }

    private fun cameraAt(progress: Float): Float = when {
        progress < TrailFlightParty.BOARD_LEAP -> {
            val u = (progress / TrailFlightParty.BOARD_LEAP).coerceIn(0f, 1f)
            RUNWAY_START + u * (JET_ANCHOR - RUNWAY_START - LEAP_GAP)
        }
        progress < TrailFlightParty.BOARD_LAND -> {
            val u = ((progress - TrailFlightParty.BOARD_LEAP) / (TrailFlightParty.BOARD_LAND - TrailFlightParty.BOARD_LEAP)).coerceIn(0f, 1f)
            (JET_ANCHOR - LEAP_GAP) + u * (LEAP_GAP - 0.8f)
        }
        else -> {
            val u = ((progress - TrailFlightParty.BOARD_LAND) / (1f - TrailFlightParty.BOARD_LAND)).coerceIn(0f, 1f)
            (JET_ANCHOR - 0.8f) + u * u * 44f
        }
    }

    private fun jetAt(progress: Float): Float = if (progress < TrailFlightParty.BOARD_LAND) {
        JET_ANCHOR
    } else {
        val u = ((progress - TrailFlightParty.BOARD_LAND) / (1f - TrailFlightParty.BOARD_LAND)).coerceIn(0f, 1f)
        JET_ANCHOR + u * u * 52f
    }

    private fun boardingRunners(progress: Float): List<TrailWorld.RunnerView> {
        if (progress >= TrailFlightParty.BOARD_LAND) return emptyList()
        val leaping = progress >= TrailFlightParty.BOARD_LEAP
        val leapU = if (!leaping) 0f else ((progress - TrailFlightParty.BOARD_LEAP) / (TrailFlightParty.BOARD_LAND - TrailFlightParty.BOARD_LEAP)).coerceIn(0f, 1f)
        val hop = if (!leaping) 0f else sin(leapU * PI).toFloat() * 3.3f + leapU * 0.65f
        val runnerAt = if (!leaping) runwayDistance else (JET_ANCHOR - LEAP_GAP) + leapU * LEAP_GAP
        return listOf(
            TrailWorld.RunnerView(
                slot = slot,
                character = character,
                road = TrailRoad.MAIN,
                side = 0f,
                hop = hop,
                airborne = leaping,
                ducking = false,
                landing = false,
                kicking = false,
                boosting = true,
                blink = false,
                bank = 0f,
                stride = stride,
                spin = leapU * 14f,
                accent = accent,
                shield = if (leaping) accent else null,
                behind = runwayDistance - runnerAt,
                scale = runnerScale,
            ),
        )
    }

    fun boardingFrame(progress: Float, width: Float, height: Float): TrailFrame {
        val jetDistance = jetAt(progress)
        val climb = if (progress < TrailFlightParty.BOARD_LAND) 0f
        else ((progress - TrailFlightParty.BOARD_LAND) / (1f - TrailFlightParty.BOARD_LAND)).coerceIn(0f, 1f)
        val jetHeight = 7.2f * climb * climb
        val jetPitch = -0.38f * climb
        val jetGlow = if (progress < TrailFlightParty.BOARD_LAND) 0.14f else 0.25f + 0.45f * climb

        val items = ArrayList<TrailWorld.Item>(18)
        items += TrailWorld.Item(
            mesh = "jet_${character.name.lowercase()}",
            side = 0f,
            height = jetHeight,
            at = jetDistance,
            size = 1.05f * boardingScale,
            glow = jetGlow,
            spin = jetPitch,
            shadow = 2.6f,
            halo = accent,
            haloSize = if (climb > 0f) 2.2f + climb * 1.4f else 1.6f,
        )
        // Stationary launchpad under the parked jet, plus guiding rings along the approach runway.
        items += TrailWorld.Item("pad", 0f, 0.04f, JET_ANCHOR, 1.55f, glow = 0.35f, shadow = 0f)
        for (i in 1..6) {
            val at = RUNWAY_START + i * 5.2f
            if (at < JET_ANCHOR - 3f) {
                items += TrailWorld.Item("ring", -2.7f, 1.15f, at, 0.72f, yaw = runwayTimeMs / 380f + i, shadow = 0.5f)
                items += TrailWorld.Item("ring", 2.7f, 1.15f, at, 0.72f, yaw = runwayTimeMs / 380f + i, shadow = 0.5f)
            }
        }
        // Takeoff runway beacons ahead of the parked jet.
        for (i in 1..5) {
            items += TrailWorld.Item("pad", 0f, 0.04f, JET_ANCHOR + 12f * i, 1.15f, glow = 0.28f, shadow = 0f)
        }

        // TrailWorld.camera expects normalized speed in 0..1 (not m/s).
        val speed = if (climb > 0f) 0.55f + climb * 0.45f else 0.45f
        val shake = if (climb > 0f) {
            val amp = 14f * climb * shakeScale
            Pair(sin(runwayTimeMs * 0.08f) * amp, cos(runwayTimeMs * 0.11f) * amp)
        } else 0f to 0f
        return world.frame(
            distance = runwayDistance,
            timeMs = runwayTimeMs,
            speed = speed,
            items = items,
            runners = boardingRunners(progress),
            sparks = sparks,
            shake = shake,
            wide = width,
            high = height,
        )
    }

    private var rocketMs = 0f
    private var rocketDuration = 0f
    private var breachProgress = 0f

    fun breach() {
        rocketMs = 0f
        // Split the remaining approach between the rocket and the shattering wall.
        rocketDuration = minOf(TrailIncoming.FLIGHT_MS, race.arrivalMs) / 2f
    }

    fun advanceRocket(dtMs: Long): Boolean {
        if (race.trick != FlightTrick.BREAK || !race.activated) return false
        val flying = rocketMs < rocketDuration
        rocketMs += dtMs
        breachProgress = (rocketMs / rocketDuration).coerceAtMost(2f)
        return flying && rocketMs >= rocketDuration
    }

    fun advanceFlight(dtMs: Long, pose: MotionPose): FlightTickOutcome {
        if (computer == null) effects.update(dtMs)
        momentum.advance(dtMs)
        race.trickBoost = momentum.active
        if (race.activated && !wasActivated) precise = abs(race.arrivalMs - race.actionWindowMs / 2f) * 2 <= timingWindow
        val action = race.trick
        val prevScore = race.score
        val prevHits = race.hits
        val prevNearMisses = race.nearMisses
        val prevCheckpoint = race.checkpoint
        val bridgeEntry = race.entry != null
        val halfway = race.finishMetres / 2f
        val beforeMidpoint = race.distance < halfway
        val prevBoosting = race.boosting
        val prevRings = race.totalRings
        val prevSets = race.sets
        val rolling = race.rolling
        val activated = race.activated
        val relay = race.trick == FlightTrick.RELAY && !race.bypassed

        val chosen = race.branch?.section?.roads?.get(race.road)
        collectedBox = false
        revealLeft = (revealLeft - dtMs).coerceAtLeast(0L)
        val nextBoxes = boxRow()
        val wasAt = race.distance
        val previousLane = race.position
        blastMs = (blastMs - dtMs).coerceAtLeast(0L)
        race.advance(dtMs, steering.read(dtMs, pose, race), race.armsOut(pose), altitude, bank + blastSpin)
        if (nextBoxes != null && race.distance - wasAt >= nextBoxes) {
            val t = nextBoxes / (race.distance - wasAt)
            val side = previousLane + (race.position - previousLane) * t
            val lane = FlightBoxes.lane(side)
            if (FlightBoxes.touches(lane, side, altitude, size)) {
                val prize = TrailThrow.entries.shuffled(Random(boxSeed xor prevCheckpoint))[lane]
                moves.collect(prize)
                collectedBox = true
                revealLeft = boxReveal.toLong()
                if (computer == null) effects.jet(TrailEffects.Kind.COLLECT)
            }
        }
        if ((bridgeEntry && race.checkpoint != prevCheckpoint) ||
            (beforeMidpoint && race.distance >= halfway && !fromCheckpoint)) moves.restock()
        bridge = race.bridge
        impactMs += dtMs
        race.impact?.let {
            contact = it
            impactMs = 0L
        }

        if (dtMs > 0L) {
            ringPulse = if (prevRings != race.totalRings) 1f else (ringPulse - dtMs / ringFadeMs).coerceAtLeast(0f)
            chase.advance(dtMs, race.position, altitude, race.boosting)
            wake.push(12f * cameraPosition, -3.91f + relativeLift, race.distance * SCALE, bank + race.spin)
            if (shakeMs > 0L) shakeMs = (shakeMs - dtMs).coerceAtLeast(0L)
        }
        fx.update(dtMs)

        val scored = race.score > prevScore
        gained = (race.score - prevScore).coerceAtLeast(0)
        points += gained
        if (race.checkpoint != prevCheckpoint) breachProgress = 0f
        val bonus = scored && activated
        if (race.sets > prevSets) {
            race.refill()
            reward(tr("RING SET!", "سه حلقه!"))
        }
        if (rolling && !race.rolling && race.hits == prevHits) reward(tr("BARREL ROLL!", "چرخش کامل!"))
        if (bonus) {
            when (chosen) {
                TrailRoadKind.COINS -> {
                    moves.extraThrow()
                    reward(tr("CLEAN JUMP!", "پرش عالی!"), 2)
                }
                TrailRoadKind.CAVE -> {
                    moves.takeCover()
                    race.refill()
                    reward(tr("COVER!", "پناهگاه!"))
                }
                TrailRoadKind.SKY -> {
                    momentum.shortcut()
                    race.refill()
                    reward(tr("SKY!", "آسمان!"), 2)
                }
                else -> {
                    race.refill()
                    if (race.rolling) addPoints(1) else reward(tr("TURBO!", "توربو!"))
                }
            }
        } else if (scored && relay) {
            val before = race.fuel
            race.missRelay()
            if (!crowded && race.fuel < before) fx.popup(tr("CHARGE LOST", "شارژ کم شد"), GameSpace.WIDTH / 2f, 340f, CORAL)
        }
        val hit = race.hits > prevHits
        val hitRock = hit && race.impact != null
        val hitWall = hit && !hitRock
        val nearMiss = race.nearMisses > prevNearMisses
        val move = when {
            rolling && !race.rolling -> TrailMomentum.Move.ROLL
            nearMiss -> TrailMomentum.Move.TURN
            bonus -> when (action) {
                FlightTrick.CLIMB, FlightTrick.RELAY -> TrailMomentum.Move.JUMP
                FlightTrick.DIVE -> TrailMomentum.Move.SLIDE
                FlightTrick.BREAK -> TrailMomentum.Move.BREAK
                null -> null
            }
            else -> null
        }
        if (hit) momentum.crash()
        else if (move != null) momentum.earn(move, precise && bonus)
        if (race.checkpoint != prevCheckpoint) precise = false
        wasActivated = race.activated

        val shipX = GameSpace.WIDTH * shipOnScreen()
        if (nearMiss) {
            if (computer == null) effects.jet(TrailEffects.Kind.COLLECT)
            if (!crowded) fx.popup(tr("NEAR MISS +1", "عبور نزدیک ۱+"), shipX, SHIP_Y - 105f, accent.toInt())
        }
        if (hit) {
            if (computer == null) effects.jet(TrailEffects.Kind.CONTACT,
                if (hitWall) kotlin.math.sign(race.position) * 2.6f else checkNotNull(race.impact).side,
                strength = race.impact?.impulse ?: 1f)
            shakeMs = if (hitRock) 360L else 240L
            shakeDuration = shakeMs
            shakeStrength = (if (hitRock) 0.042f * checkNotNull(contact).impulse else 0.025f) * shakeScale
        }

        if (computer == null && !hit) {
            if (race.boosting && !prevBoosting) effects.jet(TrailEffects.Kind.IGNITE)
            if (rolling && !race.rolling) effects.jet(TrailEffects.Kind.LAND)
        }
        val audio = FlightAudio(
            speed = race.speed,
            thrust = thrust,
            bank = race.position,
            skim = if (race.skimming) 1f else 0f,
            surge = !prevBoosting && race.boosting || !rolling && race.rolling,
            impactPan = if (hit) race.position else null,
            pass = if (race.checkpoint != prevCheckpoint && !hit) race.passedObstacle - race.position else null,
        )
        return FlightTickOutcome(scored, bonus, hitRock, hitWall, nearMiss, audio)
    }

    fun pass() {
        if (!crowded) fx.popup(tr("FIRST!", "اول شدی!"), GameSpace.WIDTH / 2, 315f, accent.toInt())
    }

    private fun addPoints(amount: Int) {
        gained += amount
        points += amount
    }

    fun reward(label: String, amount: Int = 1) {
        addPoints(amount)
        if (computer != null) return
        val x = GameSpace.WIDTH * shipOnScreen()
        effects.jet(TrailEffects.Kind.COLLECT)
        if (!crowded) fx.popup("$label +${AppLocale.num(amount)}", x, SHIP_Y - 120f, accent.toInt())
    }

    fun blastForce(other: TrailFlightRun): Float {
        if (race.road != other.race.road || race.sector != other.race.sector) return 0f
        return TrailMotion.blastForce(blastRadius, (other.race.position - race.position) * 12f,
            other.altitude - altitude, (other.distance - distance) * SCALE)
    }

    fun tagged(kind: TrailThrow, force: Float = 1f) {
        momentum.crash()
        val duration = (knockMs * kotlin.math.sqrt(force)).toLong().coerceAtLeast(1L)
        if (kind.explosive) {
            blastDuration = duration
            blastMs = duration
        }
        race.tagged(duration)
        moves.hit()
        shakeMs = 240L
        shakeDuration = shakeMs
        shakeStrength = .025f * shakeScale
        if (computer == null) effects.jet(TrailEffects.Kind.BLAST)
    }

    fun clearGain() { gained = 0 }

    fun settleIdle(dtMs: Long) {
        clearGain()
        if (shakeMs > 0L) shakeMs = (shakeMs - dtMs).coerceAtLeast(0L)
        fx.update(dtMs)
    }

    /** Compress long gaps for readability. When pilots fly the same line, fan out
     * the nearby silhouettes so that neither jet covers the player's controls. */
    private fun rival(friend: TrailFlightRun, count: Int, sector: RallySector, forShot: Boolean = false): FlightRival? {
        val gap = (friend.race.distance - race.distance) * SCALE
        val z = 13f + gap / (1f + abs(gap) / 80f)
        if (z <= 5f && !forShot) return null
        val overlap = (1f - abs(friend.cameraPosition - cameraPosition) * 2f).coerceAtLeast(0f)
        val near = overlap * (1f - gap.coerceAtLeast(0f) / 24f).coerceAtLeast(0f)
        val wing = if (count == 2) {
            if (slot < friend.slot) 1 else -1
        } else when ((friend.slot - slot).mod(4)) {
            1 -> 1
            2 -> 0
            else -> -1
        }
        // At a wall, stack the formation vertically instead of sending a wingman into the cliff.
        val side = 12f * friend.cameraPosition + wing * 6.6f * near
        val lane = side.coerceIn(-11f, 11f)
        val ahead = z - 13f
        val at = race.distance * SCALE
        val x = lane - 9.55f * cameraPosition + sector.bend(at + ahead) - sector.bend(at) - sector.heading(at) * ahead
        val rise = sector.rise(at, ahead, (race.remaining + race.sincePass) * SCALE) + (friend.bridge?.height ?: 0f) - (bridge?.height ?: 0f)
        val y = -3.91f + friend.altitude - chase.elevation + rise + (if (wing == 0) 5.2f else 2.3f) * near + abs(side - lane) * .42f
        val otherSize = friend.size * .82f * if (forShot) 1f else ((z - 5f) / 6f).coerceIn(0f, 1f)
        return FlightRival(friend.slot, friend.accent.toInt(), x, y, z, otherSize, friend.bank + friend.race.spin + friend.blastSpin, friend.chase.pitch, friend.blastPhase)
    }

    fun flightFrame(sector: RallySector, elapsedMs: Long, flash: Float, pilots: List<TrailFlightRun>): RallyFrame {
        val racing = this in pilots && pilots.size > 1
        opponents = pilots
        rank = if (racing) TrailRace.rankOf(pilots, this) else 0
        val (sx, sy) = if (shakeMs > 0L && shakeStrength > 0f) {
            // A single damped recoil on impact. No high-frequency side shake.
            val t = shakeMs.toFloat() / shakeDuration
            val recoil = sin(t * PI).toFloat() * t * shakeStrength
            Pair(-cameraPosition * recoil * .25f, recoil)
        } else 0f to 0f
        val collision = contact?.takeIf { impactMs < shakeDuration }
        val impactAge = impactMs / 1000f
        val kick = if (collision == null) 0f else collision.impulse * TrailMotion.recoil(impactMs.toFloat() / shakeDuration)
        effects.draft = momentum.draft
        val visible = if (racing) pilots.mapNotNull { friend ->
            if (friend === this) null else rival(friend, pilots.size, sector)
        } else emptyList()
        return RallyFrame(
            sector = sector,
            bridge = bridge,
            hit = collision,
            impactAge = impactAge,
            actions = effects.flight(race.rollFraction.takeIf { race.rolling }, race.boosting, race.skimming, bank + race.spin, visible),
            gateNumber = race.checkpoint,
            time = elapsedMs / 1000f,
            distance = race.distance * SCALE,
            position = race.position,
            cameraPosition = cameraPosition,
            jetScale = size,
            projectileScale = projectileScale,
            skimming = race.skimming,
            pitch = chase.pitch + .26f * kick + character.bound * .12f * style * sin(elapsedMs * .004f * character.cadence),
            wake = wake.snapshot(),
            speed = race.speed,
            bank = bank + race.spin + blastSpin - (collision?.wing ?: 0f) * kick,
            thrust = thrust,
            remaining = race.remaining * SCALE,
            finishAhead = (race.finishMetres - race.distance) * SCALE,
            lastStraight = race.lastStraight,
            openRow = race.openRow,
            obstacle = race.obstacle * 12f,
            radius = race.obstacleRadius * 12f,
            sincePass = if (race.checkpoint > 1 && !race.passedOpenRow) race.sincePass * SCALE else Float.POSITIVE_INFINITY,
            passedObstacle = race.passedObstacle * 12f,
            accentR = accentR,
            accentG = accentG,
            accentB = accentB,
            shakeX = sx,
            shakeY = sy,
            flash = flash,
            lift = altitude,
            cameraLift = chase.elevation,
            spinning = race.rolling,
            rings = race.rings,
            pulse = ringPulse,
            span = (race.remaining + race.sincePass) * SCALE,
            trick = race.trick.takeUnless { race.bypassed },
            breach = breachProgress,
            rivals = visible,
            boxes = boxRow()?.let { FlightBoxes(it * SCALE) },
            shots = if (racing) pilots.mapNotNull { target ->
                val shot = target.moves.incoming ?: return@mapNotNull null
                // A jet hidden behind the camera still has a real position.
                // Only our own end of the path uses the local aircraft.
                fun endpoint(friend: TrailFlightRun) = visible.firstOrNull { it.slot == friend.slot }
                    ?: rival(friend, pilots.size, sector, forShot = true)
                val to = if (target === this) null else endpoint(target)
                val from = if (shot.by == slot) null else {
                    val shooter = pilots.firstOrNull { it.slot == shot.by } ?: return@mapNotNull null
                    endpoint(shooter)
                }
                FlightProjectile(shot.kind, shot.progress, target === this, shot.aim, to, from, shot.direct)
            } else emptyList(),
        ).also { view = it }
    }

    // Project the jet centre just as pilot() and project() do in flight.glsl.
    private fun shipOnScreen(): Float {
        val angle = flightRoll(cameraPosition)
        val x = 2.45f * cameraPosition
        return .5f + (x * cos(angle) + (3.91f - relativeLift) * sin(angle)) * flightLens(thrust) / 26f
    }

    fun drawBoardingHud(canvas: Canvas, width: Float, height: Float, progress: Float, alone: Boolean) {
        val mid = width / 2f
        val caption = when {
            progress < TrailFlightParty.BOARD_LEAP -> tr("RUN TO THE JET!", "بدو سمت هواپیما!")
            progress < TrailFlightParty.BOARD_LAND -> tr("JUMP IN!", "بپر داخل!")
            else -> tr("LIFTOFF!", "پرواز!")
        }
        val y = height * if (alone) 0.24f else 0.28f
        ArcadeArt.drawDisplayText(canvas, caption, mid, y, if (alone) 72f else 52f, accent.toInt(), outlineWidth = 8f)
        if (progress > 0.84f) {
            val alpha = (((progress - 0.84f) / 0.16f).coerceIn(0f, 1f) * 240f).roundToInt()
            paint.color = Color.argb(alpha, 220, 248, 255)
            canvas.drawRect(0f, 0f, width, height, paint)
        }
    }

    fun drawFlightHud(
        canvas: Canvas,
        width: Float,
        height: Float,
        alone: Boolean,
        onRight: Boolean,
        onTop: Boolean,
        sector: RallySector,
        place: Int,
        hearts: Int?,
        heartLimit: Int,
        warmUpSeconds: Int,
        checkpointBannerMs: Long,
        hints: HintBudget,
    ) {
        // Only the split-screen transition changes the gradient's height.
        if (height != vignetteHeight) {
            vignetteHeight = height
            vignette.shader = LinearGradient(
                0f, 0f, 0f, height,
                intArrayOf(0x78071022, 0x00071022, 0x00071022, 0x90030A18.toInt()),
                floatArrayOf(0f, 0.16f, 0.80f, 1f),
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawRect(0f, 0f, width, height, vignette)

        val mid = width / 2f
        val pad = if (alone) 44f else 28f

        // Character portrait + badge: kept on the outer corner in split-screen so the center shared pill never covers it.
        val sz = if (alone) 72f else 56f
        val mirrorHeader = !alone && onRight
        assets.portrait(character)?.let { bmp ->
            val left = if (mirrorHeader) width - pad - sz else pad
            rect.set(left, 24f, left + sz, 24f + sz)
            canvas.drawBitmap(bmp, null, rect, bitmapPaint)
        }
        val textX = if (mirrorHeader) width - pad - sz - 14f else pad + sz + 14f
        val headerAlign = if (mirrorHeader) Paint.Align.RIGHT else Paint.Align.LEFT
        if (alone) {
            if (place > 0) ArcadeArt.drawDisplayText(canvas, TrailRun.placeName(place), textX, 72f, 48f,
                if (place == 1) 0xFFFFD84A.toInt() else Color.WHITE, headerAlign, outlineWidth = 5f)
            if (!crowded) ArcadeArt.drawDisplayText(canvas, sector.title, textX, 114f, 28f, 0xFFBAE6FD.toInt(), headerAlign, outlineWidth = 4f)
        } else {
            val tag = if (place > 0) "${AppLocale.playerTag(slot)}  ·  ${TrailRun.placeName(place)}"
                else AppLocale.playerTag(slot)
            ArcadeArt.drawDisplayText(canvas, tag, textX, 62f, 36f, accent.toInt(), headerAlign, outlineWidth = 5f)
            hearts?.let { left ->
                TrailHearts.draw(canvas, textX, 104f, mirrorHeader, left, heartLimit, warmUpSeconds.toLong(), scale = .73f)
            }
        }

        // Obstacle lane radar (warns even around canyon bends).
        val radarHalf = (width * 0.14f).coerceIn(130f, 238f)
        val radarY = if (alone && race.entry != null) 218f else if (alone) 158f else 136f
        val obsX = mid + race.obstacle * radarHalf
        val obsW = radarHalf * race.obstacleRadius
        val free = race.openRow || race.lastStraight || race.triple || race.branch != null
        val risk = !free && abs(race.position - race.obstacle) <= race.obstacleRadius + 2.96f * size / 12f
        line(canvas, mid - radarHalf, radarY, mid + radarHalf, radarY, 6f, 0x91FFFFFF.toInt())
        if (!free) line(canvas, (obsX - obsW).coerceAtLeast(mid - radarHalf), radarY, (obsX + obsW).coerceAtMost(mid + radarHalf), radarY, 12f, CORAL)
        race.entry?.let { fork ->
            val selected = fork.choose(race.position)
            for ((road, kind) in fork.section.roads) {
                val x = mid + (road.ordinal - 1) * radarHalf
                val tint = if (selected == road) 0xFFFFDC58.toInt() else Color.WHITE
                val symbol = when (fork.action(road)) {
                    FlightTrick.DIVE -> "↓"
                    FlightTrick.BREAK -> "◎"
                    else -> "↑"
                }
                val reward = when (kind) {
                    TrailRoadKind.COINS -> if (moves.ready) tr("+1 THROW", "یک پرتاب") else kind.label
                    TrailRoadKind.CAVE -> tr("COVER", "پناهگاه")
                    TrailRoadKind.SKY -> tr("BOOST", "توربو")
                    else -> kind.label
                }
                val label = if (hints.show("fork-$slot-$kind", race.checkpoint)) "$reward $symbol" else symbol
                ArcadeArt.drawDisplayText(canvas, label, x, radarY - 17f, 26f, tint, outlineWidth = 4f)
            }
        }
        val shipAt = mid + cameraPosition * radarHalf
        line(canvas, shipAt - 11f, radarY + 24f, shipAt + 1f, radarY + 9f, 6f, accent.toInt())
        line(canvas, shipAt + 11f, radarY + 24f, shipAt - 1f, radarY + 9f, 6f, accent.toInt())

        drawRivals(canvas, width, height)
        view?.let { frame ->
            val lens = width * .5f * flightLens(frame.thrust) / 13f
            val x = width * (.5f + frame.shakeX * .5f) + (frame.jetX * cos(frame.roll) - frame.jetY * sin(frame.roll)) * lens
            val y = height * (flightHorizon(width / height) - frame.shakeY * .5f) -
                (frame.jetX * sin(frame.roll) + frame.jetY * cos(frame.roll) + 2.55f * frame.jetScale) * lens
            TrailMarker.draw(canvas, x, y, paint)
        }
        val shot = moves.incoming
        val trick = race.trick.takeUnless { race.bypassed }
        if (shot != null) {
            val y = radarY + 77f
            val color = if (shot.evaded) 0xFF7CF5A0.toInt() else CORAL
            val action = when {
                shot.evaded -> "✓"
                hints.show("flight-incoming-$slot-${shot.kind}", shot) -> shot.kind.escape.cue
                else -> when (shot.kind) {
                    TrailThrow.BALL -> "↑"
                    TrailThrow.ROCKET -> "↓"
                    TrailThrow.BOMB -> "↔"
                }
            }
            ArcadeArt.drawGlassPill(canvas, mid - 180f, y - 43f, mid + 180f, y + 43f, 34f, 0xDF081428.toInt(), color, 3f)
            drawThreat(canvas, shot.kind, mid - 130f, y, 32f, 1f - shot.progress, color)
            ArcadeArt.drawDisplayText(canvas, if (crowded) action else "${racerTag(shot.by)}  $action", mid + 30f, y + 14f, 38f, color, outlineWidth = 4f)
        } else if (risk && hints.show("flight_dodge", race.checkpoint)) {
            val direction = when {
                race.route != FlightRoute.SLALOM -> tr("LEAN TO DODGE", "برای عبور خم شو")
                race.obstacle > 0f -> tr("← LEFT", "← چپ")
                else -> tr("RIGHT →", "راست →")
            }
            ArcadeArt.drawDisplayText(canvas, direction, mid, radarY + 72f, 30f, Color.WHITE, outlineWidth = 4f)
        } else if (!risk && race.rings?.bonusMove != null && race.actionTime) {
            val low = race.rings?.bonusMove == FlightTrick.DIVE
            val note = if (hints.show("flight-pickup-$slot-$low", race.checkpoint)) {
                if (low) tr("↓ DUCK FOR GOLD", "↓ برای طلا بشین") else tr("↑ JUMP FOR GOLD", "↑ برای طلا بپر")
            } else if (low) "↓" else "↑"
            ArcadeArt.drawDisplayText(canvas, note, mid, radarY + 72f, 32f, 0xFFFFCE39.toInt(), outlineWidth = 4f)
        } else if (!risk && trick != null) {
            val breaking = trick == FlightTrick.BREAK
            val now = breaking || race.actionTime
            val hint = now && hints.show("flight-trick-$slot-$trick", race.checkpoint)
            val label = when {
                race.activated -> "✓"
                breaking && moves.byHand -> tr("Feet hidden · Raise hand", "پاها پیدا نیست، دستت رو ببر بالا")
                breaking && hint -> tr("KICK!", "لگد بزن!")
                breaking -> "◎"
                trick == FlightTrick.DIVE -> if (hint) TrailObstacleKind.VINE.cue else "↓"
                hint && rollsEnabled -> tr("↑ JUMP + ARMS OUT", "↑ بپر و دست‌ها رو باز کن")
                else -> if (hint) TrailObstacleKind.LOG.cue else "↑"
            }
            val color = when {
                race.activated -> 0xFF7CF5A0.toInt()
                !now -> Color.WHITE
                breaking -> 0xFFFFCF42.toInt()
                trick == FlightTrick.DIVE -> 0xFFFF75CA.toInt()
                else -> 0xFF63EAFF.toInt()
            }
            val size = when {
                breaking && moves.byHand -> 28f
                label.length > 12 -> if (alone) 40f else 32f
                now -> 52f
                else -> 36f
            }
            ArcadeArt.drawDisplayText(canvas, label, mid, radarY + 81f, size, color, outlineWidth = 6f)
            val half = radarHalf * (race.remaining / (race.remaining + race.sincePass))
            line(canvas, mid - half, radarY + 97f, mid + half, radarY + 97f, 5f, color)
        }

        val held = moves.held
        if (rank > 0 && held != null) {
            val x = if (onRight) width - pad - 56f else pad + 56f
            val y = 205f
            val reveal = TrailMotion.arc(revealLeft.toFloat() / boxReveal)
            assets.drawSupply(canvas, held, x, y, 48f * (1f + .34f * reveal), if (moves.ready) 255 else 130, bitmapPaint, rect)
            if (moves.reserve > 0) ArcadeArt.drawDisplayText(canvas, AppLocale.num(moves.reserve + 1),
                x + 38f, y + 48f, 32f, Color.WHITE, outlineWidth = 5f)
            val direction = if (onRight) -1f else 1f
            assets.drawReserve(canvas, x, y, 48f, direction, moves.reserve, slot + moves.loadNumber, moves.stowed, bitmapPaint, rect)
            val label = when {
                !moves.ready || race.trick == FlightTrick.BREAK -> null
                moves.byHand -> tr("Feet hidden · Raise hand", "پاها پیدا نیست، دستت رو ببر بالا")
                hints.show("flight-kick-$slot", moves.loadNumber) -> tr("KICK!", "لگد بزن!")
                else -> null
            }
            if (label != null) ArcadeArt.drawDisplayText(canvas, label, x + direction * (if (moves.reserve > 0) 158f else 68f), y + 12f,
                if (moves.byHand) 28f else 40f, held.accentColor, headerAlign, outlineWidth = 5f)
        }

        // Keep the target portrait away from the shared course map on the right.
        attacks?.draw(canvas, assets, 172f, 310f, right = false)

        // Airspeed + boost fuel gauge: placed on the outer bottom corner in 4-player top-left so the center pill stays clear.
        val speedOnLeft = !alone && onTop && !onRight
        val bottom = height - 42f
        val barW = if (alone) 290f else 210f
        val barLeft = if (speedOnLeft) pad else width - pad - barW
        val barRight = barLeft + barW
        momentum.draw(canvas, paint, barLeft + (barW - 84f) / 2f, bottom - 146f, 1f)
        rect.set(barLeft - 16f, bottom - 111f, barRight + 16f, bottom + 26f)
        paint.color = 0xB909162C.toInt()
        canvas.drawRoundRect(rect, 22f, 22f, paint)
        text(canvas, AppLocale.num(race.speed.roundToInt()), barRight - 82f, bottom - 46f, if (alone) 66f else 56f, Paint.Align.RIGHT)
        text(canvas, tr("KM/H", "ک‌م/س"), barRight, bottom - 50f, 24f, Paint.Align.RIGHT)
        val fuelColor = if (race.slowed) CORAL else accent.toInt()
        val segment = barW / 10f
        for (i in 0 until 10) {
            val x = barLeft + segment * i
            val fill = (race.fuel * 10f - i).coerceIn(0f, 1f)
            line(canvas, x, bottom - 22f, x + segment - 4f, bottom - 22f, 11f, 0x49ABCFFF)
            if (fill > 0f) line(canvas, x, bottom - 22f, x + (segment - 4f) * fill, bottom - 22f, 11f, fuelColor)
        }
        val fuelLabel = when {
            race.rolling -> tr("ROLL BOOST", "توربوی چرخش")
            race.slowed -> tr("HIT", "ضربه خوردی")
            race.boosting -> tr("BOOSTING", "توربو فعال")
            race.charging -> tr("CHARGING", "در حال شارژ")
            race.fuel == 0f -> tr("EMPTY", "خالی")
            else -> tr("BOOST", "توربو")
        }
        text(canvas, fuelLabel, barLeft, bottom + 14f, 24f, color = fuelColor)
        text(canvas, "${AppLocale.num((race.fuel * 100).roundToInt())}%", barRight, bottom + 14f, 24f, Paint.Align.RIGHT)

        if (!crowded && (alone || !onTop) && hints.show("flight_skim", race.checkpoint)) {
            val hintX = if (speedOnLeft) width - pad else pad
            val hintAlign = if (speedOnLeft) Paint.Align.RIGHT else Paint.Align.LEFT
            ArcadeArt.drawDisplayText(
                canvas,
                tr("Skim walls to recharge · Arms out to boost", "نزدیک دیوار شارژ شو · دست‌ها باز برای توربو"),
                hintX, bottom + 12f, if (alone) 28f else 22f, 0xFFBAE6FD.toInt(), hintAlign, outlineWidth = 4f,
            )
        }

        if (race.totalRings > 0) {
            val x = if (speedOnLeft) width - pad - 42f else pad + 42f
            val y = bottom - 68f
            val gold = 0xFFFFCD36.toInt()
            val r = 19f + 7f * ringPulse * ringPulse
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 13f
            paint.color = 0xA3111629.toInt()
            canvas.drawCircle(x, y, r, paint)
            paint.color = gold
            paint.strokeWidth = 7f
            canvas.drawCircle(x, y, r, paint)
            paint.style = Paint.Style.FILL
            text(canvas, AppLocale.num(race.totalRings), x + if (speedOnLeft) -38f else 38f, y + 14f, 43f,
                if (speedOnLeft) Paint.Align.RIGHT else Paint.Align.LEFT, gold)
        }

        if (checkpointBannerMs > 0L) {
            if (!crowded) ArcadeArt.drawDisplayText(canvas, tr("CHECKPOINT! · ${sector.title}", "نقطه ذخیره! · ${sector.title}"), mid, height * 0.34f, if (alone) 54f else 40f, 0xFF7CF5A0.toInt(), outlineWidth = 6f)
        }
        if (out) {
            paint.color = 0x88080D1C.toInt()
            canvas.drawRect(0f, 0f, width, height, paint)
            ArcadeArt.drawDisplayText(canvas, tr("OUT OF HEARTS", "قلب‌ها تمام شد"), mid, height * 0.52f, 44f, 0xFFFF7A90.toInt(), outlineWidth = 5f)
        }
        canvas.withSave {
            scale(width / GameSpace.WIDTH, height / GameSpace.HEIGHT)
            fx.draw(this)
        }
    }

    private fun drawRivals(canvas: Canvas, width: Float, height: Float) {
        val frame = view ?: return
        if (frame.rivals.isEmpty()) return
        val c = cos(frame.roll)
        val s = sin(frame.roll)
        var badges = 0
        for (jet in frame.rivals) {
            if (opponents.size > TrailLane.classic.size + 1 && opponents.any { it.slot == jet.slot && it.computer != null }) continue
            val scale = width * .5f * flightLens(frame.thrust) / jet.z
            val x = width * (.5f + frame.shakeX * .5f) + (c * jet.x - s * jet.y) * scale
            var y = height * (flightHorizon(width / height) - frame.shakeY * .5f) - (s * jet.x + c * jet.y + 2.4f * jet.size) * scale
            if (x !in 0f..width || y !in 0f..height) continue
            while ((0 until badges).any { abs(badgeX[it] - x) < 100f && abs(badgeY[it] - y) < 54f }) y -= 54f
            if (y < 50f || abs(x - width / 2f) < 230f && y < 310f) continue
            badgeX[badges] = x
            badgeY[badges++] = y
            ArcadeArt.drawGlassPill(canvas, x - 48f, y - 48f, x + 48f, y + 2f, 18f, 0xDC071228.toInt(), jet.color, 3f)
            ArcadeArt.drawDisplayText(canvas, racerTag(jet.slot), x, y - 10f, 35f, jet.color, outlineWidth = 3f)
        }
    }

    private fun drawThreat(canvas: Canvas, kind: TrailThrow, x: Float, y: Float, r: Float, share: Float, color: Int) {
        paint.color = 0xDF071228.toInt()
        canvas.drawCircle(x, y, r, paint)
        ArcadeArt.drawArcRing(canvas, x, y, r, 7f, share, 0x75FFFFFF, color)
        if (kind == TrailThrow.BOMB) {
            ArcadeArt.drawDisplayText(canvas, "!", x, y + .6f * r, r * 1.8f, color, outlineWidth = 3f)
            return
        }
        assets.icon(kind)?.let {
            rect.set(x - r * .84f, y - r * .84f, x + r * .84f, y + r * .84f)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        } ?: ArcadeArt.drawDisplayText(canvas, kind.label, x, y + 7f, 20f, color)
    }

    fun drawBackup(canvas: Canvas, width: Float, height: Float, boarding: Boolean) {
        paint.color = 0xFF193C62.toInt()
        canvas.drawRect(0f, 0f, width, height * 0.42f, paint)
        paint.color = 0xFF233048.toInt()
        canvas.drawRect(0f, height * 0.42f, width, height, paint)
        if (boarding) {
            ArcadeArt.drawDisplayText(canvas, tr("BOARDING JET...", "سوار شدن به هواپیما..."), width / 2f, height * 0.5f, 48f, accent.toInt(), outlineWidth = 5f)
            return
        }
        val scale = 42f / (42f + race.remaining)
        paint.color = CORAL
        if (!race.openRow && !race.lastStraight) canvas.drawCircle(width / 2f + width * 0.34f * race.obstacle * scale, height * (0.42f + 0.30f * scale), race.obstacleRadius * width * 0.34f * scale, paint)
        paint.color = accent.toInt()
        canvas.drawCircle(width / 2f + width * 0.34f * race.position, height * (0.72f - moves.lift * .05f), 34f, paint)
    }

    private fun text(c: Canvas, label: String, x: Float, y: Float, size: Float, align: Paint.Align = Paint.Align.LEFT, color: Int = Color.WHITE) {
        type.textSize = size
        type.textAlign = align
        type.color = color
        type.letterSpacing = if (size <= 26f) 0.06f else 0f
        c.drawText(label, x, y, type)
    }

    private fun line(c: Canvas, x: Float, y: Float, endX: Float, endY: Float, width: Float, color: Int) {
        paint.color = color
        paint.strokeWidth = width
        c.drawLine(x, y, endX, endY, paint)
    }

    companion object {
        private const val SCALE = FlightPlan.SCALE
        private const val SHIP_Y = 755f
        private const val RUNWAY_START = 16f
        private const val JET_ANCHOR = 52f
        private const val LEAP_GAP = 3.6f
        private const val CORAL = 0xFFFF563B.toInt()
    }
}
