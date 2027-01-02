package com.activekids.game.motion

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.util.Log
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameEffects
import com.activekids.game.GameSpace
import com.activekids.game.HintBudget
import com.activekids.game.within
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** What everybody in a round of Trail Dash shares. */
internal class TrailRound(
    val settings: AppSettings,
    val stage: TrailStage?,
    /** Length of the act, and how much of it was played before this round. */
    val actMs: Long,
    val startMs: Long,
    /** Everybody runs the same course, so a friend ahead really is ahead. */
    val seed: Int,
    val assets: TrailDashAssets,
    val random: Random = Random(seed),
    val cue: (SoundFx.Sfx) -> Unit,
) {
    val metresPerMs = settings.runnerSpeedKmh / 3_600f
    val course = RaceCourse.ground(actMs, metresPerMs)
    fun plan(checkpointBefore: Boolean) = (settings.runnerSpecialSeconds * 1000f * metresPerMs).let { every ->
        TrailPlan(
            seed, metresPerMs,
            first = (startMs + settings.runnerApproachSeconds * 1000f) * metresPerMs + every * 0.8f,
            every = every, finish = course.finish,
            branch = settings.runnerBranchSeconds * 1000f * metresPerMs, zone = stage?.zone, act = stage?.act ?: 1,
            glass = settings.mechanics.runnerGlassPercent / 100f, bridgeDetail = settings.mechanics.runnerBridgeDetail,
            lanes = TrailLane.course(settings.mechanics.runnerLanes), bridgeLines = settings.mechanics.runnerBridgeLines,
        )
    }
}

/** What the instruments show that a run does not know by itself. */
internal class TrailScore(
    /** Whether the player has the screen alone. */
    val alone: Boolean,
    /** The view lies on the right half, so its instruments stand at the right edge. */
    val onRight: Boolean,
)

/**
 * One player's run: a road, a world and a camera of their own, with the instruments on top.
 * [frame] is drawn in 3D by [TrailRenderer]; this class draws the rest on a canvas of [wide] by [high].
 */
internal class TrailRun(
    override val slot: Int,
    override val character: TrailCharacter,
    private val round: TrailRound,
    /** Playing time and place on the course at which this player joins. */
    joinMs: Long = round.startMs,
    joinCourseMs: Long = joinMs,
    checkpointBefore: Boolean = round.startMs > 0L,
    override val computer: TrailComputer? = null,
) : TrailRacer {
    override var finishTimeMs: Double? = null
    override var points = 0
        private set
    private var opponents: List<TrailRun> = emptyList()
    private fun racerTag(id: Int) = opponents.firstOrNull { it.slot == id }?.tag ?: AppLocale.playerTag(id)

    private val settings = round.settings
    override val momentum = TrailMomentum(settings)
    val attacks = if (computer == null) TrailAttacks(settings) else null
    var previousCourse = 0.0
        private set
    private val crowded get() = settings.runnerRaceSize > com.activekids.game.GameKind.TRAIL_DASH.supportedPlayers
    private val runnerScale = settings.runnerSizePercent / 100f
    private val stage = round.stage
    private val assets = round.assets
    private val metresPerMs = round.metresPerMs
    private val jumpDurationMs = (settings.runnerJumpSeconds * 1000f).toLong()
    private val stumbleDuration = (settings.runnerStumbleSeconds * 1000).toLong()
    private val knockMs = (settings.runnerKnockSeconds * 1000f).toLong()
    private val plan = round.plan(checkpointBefore)
    val trail = TrailDashLogic(
        approachMs = (settings.runnerApproachSeconds * 1000f).toLong(),
        spacingMs = (settings.runnerSpacingSeconds * 1000f).toLong(),
        stepFraction = settings.runnerStepPercent / 100f,
        jumpFraction = settings.runnerJumpPercent / 100f,
        jumpMs = jumpDurationMs,
        enableAdvancedFeatures = true,
        steerLeadMs = settings.runnerSteerLeadMs.toLong(),
        heartIntervalMs = settings.runnerHeartIntervalSeconds * 1000L,
        heartProtectionMs = settings.heartRecoveryMs,
        crossTrackExtraMs = (settings.runnerCrossTrackExtraSeconds * 1000f).toLong(),
        obstacleCueMs = (settings.runnerObstacleCueSeconds * 1000f).toLong(),
        stage = stage,
        random = round.random,
        actMs = round.actMs,
        startMs = joinMs,
        startCourseMs = joinCourseMs,
        checkpointBefore = checkpointBefore,
        duckFraction = settings.runnerDuckPercent / 100f,
        motionTuning = settings.bodyMotionTuning,
        jumpRules = settings.mechanics,
        raceSeed = round.seed,
        speedGain = settings.runnerSpeedGainPercent / 100f,
        paceScale = computer?.pace ?: 1f,
        stumbleMsOnHit = stumbleDuration,
        plan = plan,
        nearMissMs = settings.runnerNearMissMs.toLong(),
        turboCharge = settings.runnerTurboCharge,
        throwEveryMs = settings.runnerThrowEverySeconds * 1000L,
        obstaclePercent = TrailTraffic.density(settings),
        openingThrows = settings.runnerOpeningThrows,
        kickFraction = settings.runnerKickPercent / 100f,
        handDelayMs = (settings.runnerHandDelaySeconds * 1000f).toLong(),
        handHeight = settings.runnerHandHeightPercent / 100f,
        throwWarnMs = (settings.runnerThrowSeconds * 1000f).toLong(),
        knockMs = knockMs,
        knockSafeMs = (settings.runnerKnockSafeSeconds * 1000f).toLong(),
    )
    val runner get() = checkNotNull(trail.runner(slot)) { "Runner $slot was never calibrated" }
    private val world by lazy(LazyThreadSafetyMode.NONE) { TrailWorld(TrailCourse(Random(round.seed), plan), round.seed) }
    private val sparks = TrailSparks(Random(round.seed xor slot))
    private val effects = TrailEffects(settings)
    private val hints = HintBudget(settings.helperHintRepeats)
    val fx = GameEffects()

    /** The newest picture of the world. Null until the round starts. */
    var frame: TrailFrame? = null
        private set

    /** Size of the canvas the instruments are drawn on. The world keeps the same shape. */
    private var wide = GameSpace.WIDTH
    private var high = GameSpace.HEIGHT
    private val middle get() = wide / 2f

    /** How long the camera has not seen this player. */
    var missingMs = 0L
    /** The run stands still until the player comes back; the others go on. */
    override var away = false
    /** How long the player has been away or out of hearts. */
    var idleMs = 0L
    /** Points of this step. */
    var gained = 0
        private set
    override val out get() = runner.eliminated

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    private val style = settings.runnerStylePercent / 100f
    private val runStrideMs = settings.runnerStrideSeconds * 1000f / (1f + style * (character.cadence - 1f))
    private var stridePhase = 0f
    private var leap = TrailLeap.FORWARD
    private val looks = TrailJumpLooks(round.seed, slot, settings.mechanics.runnerLookEvery)
    private val landingDuration = (runStrideMs / 5).toLong()
    private var landingMs = 0L
    private var dustMs = 0L
    private var wasAirborne = false
    private var flip: Float? = null
    private var wasBoosting = false
    private var zoneShownMs = 0L
    private var powerUpPickups = 0
    private var lastHeldPowerUp: TrailPowerUp? = null
    private var throwPickups = 0
    private var boxTime = Long.MIN_VALUE
    private var kickMs = 0L
    private var saidThrowByHand = false

    private fun cue(sfx: SoundFx.Sfx) = round.cue(sfx)

    private fun shake(strength: Float, ms: Long) = fx.shake(strength * settings.runnerShakePercent / 100f, ms)

    /** Something that was kicked goes off or hits. */
    private fun fire(side: Float, height: Float, at: Float) {
        effects.emit(TrailEffects.Kind.BLAST, side, height, at, sparks.road, speed * .78f)
    }

    /** Things the runners have reached. They fly off when hit, or stay on the road behind them. */
    private class Passed(
        val item: TrailWorld.Item, val vx: Float = 0f, val vy: Float = 0f, val vs: Float = 0f, val fate: Fate = if (vs == 0f) Fate.STAYS else Fate.FLUNG,
    ) {
        var side = item.side
        var height = item.height
        var at = item.at
        var spin = item.spin
        var ageMs = 0L
    }

    private enum class Fate(val lifeMs: Long, val gravity: Float) {
        STAYS(1_400L, 0f),
        FLUNG(1_400L, 0f),
        /** Springs back after it threw a runner. */
        BOUNCES(1_400L, 0f),
        /** Something a friend kicked that has missed. */
        MISSED(900L, 0f),
    }

    private val passed = ArrayDeque<Passed>()

    /** Every half of an act has its own light. */
    private val light get() = lightAfter(trail.checkpointPassed)
    private fun lightAfter(checkpoint: Boolean): TrailLook.Light = when {
        stage == null -> TrailLook.Light.DAY
        stage.act == TrailStage.ACTS && checkpoint -> TrailLook.Light.STORM
        else -> TrailLook.Light.entries[(stage.act - 1 + if (checkpoint) 1 else 0).coerceAtMost(2)]
    }

    /** Metres from the start of the course. */
    override val distance get() = (trail.course * metresPerMs).toFloat()
    private fun metres(courseMs: Long) = courseMs * metresPerMs
    private val TrailLane.side get() = offset * TrailWorld.LANE
    val accent get() = character.accent
    private val side get() = runner.visualLaneOffset * TrailWorld.LANE
    /** 0..1 on the way through a tumble. */
    private val tumble get() = runner.knockPhase.takeIf { runner.knockedMs > 0L }
    /** A bomb throws the runner into the air; everything else knocks them down. */
    private val blown get() = tumble != null && runner.knockedBy?.explosive == true
    private val hop: Float
        get() = tumble?.let { if (blown) TrailMotion.blastLift(it, runner.knockDurationMs, settings.runnerGravity) else 0.35f * abs(sin(it * 9f)) * (1f - it) } ?: runner.jumpProgress(trail.elapsedMs).let {
            if (it >= 1f) 0f else if (runner.sprung) TrailDashLogic.SPRING_METRES * 4f * it * (1f - it) else TrailMotion.hop(it, runner.hopLeadMs, runner.leapMs) * HOP_METRES
        }
    private val airborne get() = blown || tumble == null && runner.jumpProgress(trail.elapsedMs) < 1f || trail.flying
    val piloting get() = plan.tour?.inAir(distance) == true
    val tookOff get() = runner.jumpStartedAtMs == trail.elapsedMs && !piloting && tumble == null
    private var fuel = settings.jetBoostSeconds * 1000f
    private var thrust = false
    val boosting get() = runner.knockedMs == 0L && (thrust || momentum.active || runner.boostMs > 0L || runner.turboActive(true))

    /** Where to write a message about the runner. */
    private fun spot(height: Float): Pair<Float, Float> {
        val at = frame?.project(side, hop + height, runnerNode)
        return if (at == null) middle to 640f else at[0].within(260f, wide - 260f) to at[1].within(220f, high - 180f)
    }

    /** The runner's distance from the first node of the picture's road. */
    private val runnerNode get() = frame?.view?.get(16) ?: 0f

    private fun say(text: String, color: Int, size: Float = 46f, durationMs: Long = 850L) {
        if (crowded) return
        val (x, y) = spot(3f)
        announce(text, x, y, color, size, durationMs)
    }

    /** Until when each line of the screen is taken by a message. */
    private val lines = LongArray(10)

    /** Writes a message on the first free line from [y] down, where it stays. While two lines are taken, small ones are left out. */
    private fun announce(text: String, x: Float, y: Float, color: Int, size: Float, durationMs: Long) {
        if (crowded) return
        val now = trail.elapsedMs
        val tall = if (size > 60f) 2 else 1
        if (tall == 1 && lines.count { it > now } >= 2) return
        val last = lines.size - tall
        val wanted = ((y - FIRST_LINE) / LINE).roundToInt().coerceIn(0, last)
        val line = (wanted..last).firstOrNull { first -> (first until first + tall).all { lines[it] <= now } } ?: wanted
        for (i in line until line + tall) lines[i] = now + durationMs
        fx.popup(text, x, FIRST_LINE + line * LINE, color, size, durationMs, rise = 0f)
    }

    fun begin() {
        zoneShownMs = ZONE_TITLE_MS
        world.start(trail.currentZone, light, distance)
    }

    fun debugJumpZone(zone: Int) {
        trail.debugSetZone(zone)
        passed.clear()
        begin()
    }

    fun loseLastHeart() {
        shake(14f, 240L)
        sparks.burst(30, side, 0.9f, distance, accent, 7f, 0.22f, 800f, along = 8f)
    }

    /** The others got away while this player was gone. */
    fun comeBack(pose: MotionPose, nowMs: Long) {
        away = false
        idleMs = 0L
        trail.rejoin(slot, pose, nowMs)
    }

    /** Shows the run on a part of the screen that is [width] by [height] in game space. */
    fun resize(width: Float, height: Float) {
        val scale = scaleFor(width, height)
        wide = width / scale
        high = height / scale
        fx.width = wide
        fx.height = high
    }

    private var obstaclesBefore = emptyList<TrailObstacle>()
    private var coinsBefore = emptyList<TrailCoin>()
    private var itemsBefore = emptyList<TrailTrackItem>()
    private var incomingBefore = emptyList<TrailIncoming>()
    private var jumpBefore = 1f
    private var laneBefore = TrailLane.CENTER
    private var routePaid = false

    /** Moves the runner along. [settle] shows what came of it, once everybody has moved. */
    fun advance(dtMs: Long, pose: MotionPose, deferContacts: Boolean = false) {
        momentum.advance(dtMs)
        if (plan.tour != null) {
            thrust = piloting && pose.wingsOut(settings) && fuel > 0f && runner.knockedMs == 0L
            if (thrust) fuel = (fuel - dtMs).coerceAtLeast(0f)
            else if (piloting && abs(runner.visualLaneOffset) / (plan.lanes.size / 2) >= settings.jetSkimPercent / 100f) {
                fuel = minOf(settings.jetBoostSeconds * 1000f, fuel + dtMs * settings.jetBoostSeconds / settings.jetRechargeSeconds)
            }
        }
        trail.trickBoost = momentum.active
        trail.jetThrust = if (thrust && !momentum.active && runner.boostMs <= 0L) settings.jetBoostPercent / 100f else 0f
        if (computer == null) effects.update(dtMs)
        previousCourse = trail.course
        jumpBefore = runner.jumpProgress(trail.elapsedMs)
        laneBefore = runner.lane
        if (computer != null) {
            trail.runnersMissingHearts = if (computer.canHeal) setOf(slot) else emptySet()
            gained = trail.advancePlayers(dtMs, mapOf(slot to pose), deferContacts)[slot] ?: 0
            return
        }
        sparks.road = trail.road
        obstaclesBefore = trail.obstacles.toList()
        coinsBefore = trail.coins.toList()
        itemsBefore = trail.trackItems.toList()
        incomingBefore = trail.incoming.toList()
        gained = trail.advancePlayers(dtMs, mapOf(slot to pose), deferContacts)[slot] ?: 0
    }

    fun resolveContacts() {
        gained = trail.resolveContacts()[slot] ?: 0
    }

    /** True when something happened that is worth the score sound. */
    fun settle(dtMs: Long): Boolean {
        if (trail.events.any { it.type == TrailEventType.HIT || it.type == TrailEventType.KNOCKED }) {
            momentum.crash()
        } else {
            if (trail.events.any { it.type == TrailEventType.ROAD_TAKEN }) routePaid = false
            if (!routePaid) when (trail.routeReward) {
                TrailRoadKind.COINS -> if (trail.hasTarget && settings.runnerThrowEverySeconds > 0 &&
                    trail.events.any { it.type == TrailEventType.COIN }) {
                    runner.extraThrow()
                    routePaid = true
                }
                TrailRoadKind.SKY -> if (trail.events.any {
                    it.type == TrailEventType.STYLE_HOP && it.obstacle == TrailObstacleKind.GAP
                }) {
                    momentum.shortcut()
                    routePaid = true
                    if (computer == null) cue(SoundFx.Sfx.PERFECT)
                }
                else -> Unit
            }
            val move = trail.events.firstNotNullOfOrNull {
                when (it.type) {
                    TrailEventType.STYLE_HOP -> TrailMomentum.Move.JUMP
                    TrailEventType.SLIDE_CLEAR -> TrailMomentum.Move.SLIDE
                    TrailEventType.TRICK -> TrailMomentum.Move.ROLL
                    TrailEventType.NEAR_MISS -> TrailMomentum.Move.TURN
                    TrailEventType.DODGED -> if (it.points > 0) TrailMomentum.Move.DODGE else null
                    else -> null
                }
            }
            if (move != null) {
                val precise = when (move) {
                    TrailMomentum.Move.JUMP -> abs(trail.elapsedMs - runner.jumpStartedAtMs - runner.leapMs / 2) * 2 <= settings.runnerPerfectMs
                    TrailMomentum.Move.TURN -> trail.elapsedMs - runner.laneLeftAtMs <= settings.runnerPerfectMs
                    else -> false
                }
                if (momentum.earn(move, precise) && computer == null) cue(SoundFx.Sfx.PERFECT)
            }
        }
        points += gained
        if (computer != null) {
            computer.settle(dtMs, runner.collisions)
            if (computer.hearts == 0) runner.eliminated = true
            kickMs = if (trail.events.any { it.type == TrailEventType.THROWN }) runStrideMs.toLong()
                else (kickMs - dtMs).coerceAtLeast(0)
            moveRunner(dtMs)
            return false
        }
        leaveBehind(obstaclesBefore, coinsBefore, itemsBefore)
        endThrows()
        moveRunner(dtMs)
        animate(dtMs)
        var worthIt = false
        for (ev in trail.events) worthIt = tell(ev) || worthIt
        return worthIt
    }

    /** Nothing was gained while standing still. */
    fun rest() {
        gained = 0
    }

    /** What moves by itself, also after the last heart. */
    fun animate(dtMs: Long) {
        fx.update(dtMs)
        sparks.update(dtMs)
        zoneShownMs = (zoneShownMs - dtMs).coerceAtLeast(0L)
        kickMs = (kickMs - dtMs).coerceAtLeast(0L)
        val each = passed.iterator()
        while (each.hasNext()) {
            val p = each.next()
            p.ageMs += dtMs
            if (p.ageMs > p.fate.lifeMs) {
                each.remove()
                continue
            }
            val age = p.ageMs / 1000f
            p.side = p.item.side + p.vx * age
            p.at = p.item.at + p.vs * age
            if (p.fate == Fate.FLUNG) {
                val coin = p.item.mesh == "ring"
                val floor = when (p.item.mesh) {
                    "ring" -> .22f
                    TrailThrow.BALL.mesh -> .62f
                    else -> 0f
                }
                val restitution = if (coin) .54f else if (p.item.mesh == TrailThrow.BALL.mesh) .68f else .31f
                p.height = floor + TrailMotion.bounce(age, (p.item.height - floor).coerceAtLeast(0f), p.vy,
                    settings.runnerGravity, restitution)
                p.spin = p.item.spin + age * p.vx * (if (coin) 2.3f else 1f / p.item.size)
            } else p.height = p.item.height + age * (p.vy - .5f * p.fate.gravity * age)
        }
    }

    private fun moveRunner(dtMs: Long) {
        val r = runner
        val jump = r.jumpProgress(trail.elapsedMs)
        val airborne = airborne
        val previousFlip = flip
        val section = plan.at(distance)
        flip = when {
            tumble != null -> null
            section?.kind == TrailSpecial.BIG_JUMP && trail.flying ->
                ((distance - section.start - TrailSection.RAMP) / section.flight).coerceIn(0f, 1f)
            r.sprung && jump in 0f..1f -> jump
            else -> null
        }
        val boosting = boosting
        val at = distance
        if (!airborne && !r.ducking) stridePhase = (stridePhase + dtMs * trail.courseRate / runStrideMs) % 1f
        if (jump < jumpBefore && jump < 1f && flip == null && tumble == null && !piloting) {
            // Use the same on-screen separation the player saw at takeoff.
            val rival = friends.asSequence().filter {
                it.road == trail.road && it.side != side && abs(it.behind) <= TrailWorld.LANE && !it.blink
            }.minByOrNull { abs(it.side - side) + abs(it.behind) }
            leap = looks.next(r.lane.offset, rival?.let { it.side > side })
        }
        if (wasAirborne && !airborne) landingMs = landingDuration
        else landingMs = (landingMs - dtMs).coerceAtLeast(0L)
        if (computer != null) {
            wasAirborne = airborne
            return
        }
        if (wasAirborne && !airborne) {
            val hard = previousFlip != null
            effects.emit(TrailEffects.Kind.LAND, side, .1f, at, trail.road, speed * .68f,
                if (hard) 1.18f else .78f, if (hard) 1f else .72f)
            if (hard) {
                cue(SoundFx.Sfx.CLEAR)
                shake(3f, landingMs)
            }
        }
        if (previousFlip != null && previousFlip < .5f && (flip ?: 0f) >= .5f) {
            cue(SoundFx.Sfx.WHOOSH)
            effects.emit(TrailEffects.Kind.COLLECT, side, hop + .86f, at, trail.road, speed, 1.28f)
        }
        if (jump < jumpBefore) {
            cue(SoundFx.Sfx.JUMP)
            effects.emit(TrailEffects.Kind.LIFT, side, .08f, at, trail.road, speed * .42f)
        } else if (r.lane != laneBefore) {
            effects.emit(TrailEffects.Kind.SKID, side, .1f, at, trail.road, speed * .74f,
                strength = .8f, tilt = (r.lane.offset - laneBefore.offset).toFloat())
            cue(SoundFx.Sfx.MOVE)
        }
        if (!wasBoosting && boosting) {
            effects.emit(TrailEffects.Kind.IGNITE, side, hop + .27f, at, trail.road, speed * .79f)
        }
        // Shoes throw up dust, a slide throws sparks.
        dustMs += dtMs
        if (!airborne && dustMs >= if (r.ducking) 22L else 95L) {
            dustMs = 0L
            if (!r.ducking && !boosting) sparks.burst(1, side, 0.08f, at - 0.4f, DUST, 1.1f, 0.13f, 360f, along = speed * 0.3f, gravity = 1f)
        }
        wasAirborne = airborne
        wasBoosting = boosting
    }

    /** Metres per second right now. */
    private val speed get() = metresPerMs * 1000f * trail.courseRate

    private fun leaveBehind(obstacles: List<TrailObstacle>, coins: List<TrailCoin>, items: List<TrailTrackItem>) {
        val now = trail.courseMs
        val struck = trail.events.filter { it.type == TrailEventType.HIT || it.type == TrailEventType.SMASH || it.type == TrailEventType.SHIELD_BLOCK }.map { it.lane }
        // A lightning blast clears a row that nobody has reached yet.
        val zapped = trail.events.any { it.type == TrailEventType.ZAP_BLAST }
        val standing = if (zapped) trail.obstacles.toHashSet() else emptySet()
        for (o in obstacles) {
            if (trail.demolished(o)) continue
            val blasted = zapped && o.arrivesAtMs > now && o !in standing
            if (o.arrivesAtMs > now && !blasted) break
            val item = show(o) ?: continue
            passed += if (blasted || o.lane in struck && trail.onPath(o.road, o.arrivesAtMs)) {
                val away = if (o.lane == TrailLane.CENTER) (if (Random.nextBoolean()) 1f else -1f) else o.lane.offset.coerceIn(-1, 1).toFloat()
                sparks.burst(if (blasted) 34 else 22, o.lane.side, 1f, item.at, if (blasted) 0xFFF36B else 0xFFA03A, 7f, 0.24f, 620f, along = speed * 0.7f)
                // A heavy train never tumbles through the sky like a loose hurdle.
                if (item.railVehicle || o.fullWidth) continue
                // A heavy block stays grounded. A loose barrier takes momentum from the runner.
                val push = speed * .075f
                if (o.kind == TrailObstacleKind.BOULDER) {
                    Passed(item, away * push, push * .5f, speed * .28f)
                } else Passed(item, away * push * 2.4f, push * 2.9f, speed * .91f)
            } else if (o.fullWidth && o.kind == TrailObstacleKind.VINE) {
                // A lowered sail would fill the entire camera after the duck.
                continue
            } else if (item.railVehicle) {
                Passed(item, vs = -speed * ROLLS, fate = Fate.MISSED)
            } else Passed(item)
        }
        for (coin in coins.takeWhile { it.arrivesAtMs <= now }) {
            val taken = trail.onPath(coin.road, coin.arrivesAtMs) && (trail.events.any { it.type == TrailEventType.COIN && it.lane == coin.lane } ||
                runner.magnetMs > 0L)
            if (!taken) passed += Passed(show(coin))
        }
        for (item in items.takeWhile { it.arrivesAtMs <= now }) {
            val shown = show(item)
            val taken = trail.onPath(item.road, item.arrivesAtMs) && runner.lane == item.lane
            passed += when {
                !taken || item.kind == TrailTrackItemKind.DASH_PAD -> Passed(shown)
                item.kind == TrailTrackItemKind.SPRING && runner.sprung -> Passed(shown, fate = Fate.BOUNCES)
                item.kind == TrailTrackItemKind.POT -> {
                    sparks.burst(16, shown.side, 0.5f, shown.at, 0xD9713F, 6f, 0.26f, 560f, along = speed * 0.9f)
                    for (i in 0..2) passed += Passed(TrailWorld.Item("ring", shown.side, 0.9f, shown.at, 0.8f, yaw = i * 2f, road = item.road, shadow = 0f), (i - 1) * 3f, 6f + i, speed * 1.1f)
                    continue
                }
                else -> continue
            }
        }
    }

    /** What friends kicked at this runner and is over now: it bursts, bounces off or flies past. */
    private fun endThrows() {
        for (thrown in incomingBefore) {
            if (thrown.shared || thrown in trail.incoming) continue
            val item = show(thrown)
            when (thrown.result) {
                TrailAttack.Result.HIT -> {
                    if (thrown.kind == TrailThrow.BOMB) fire(item.side, .8f, item.at)
                    else if (thrown.kind == TrailThrow.ROCKET) fire(item.side, 0.8f, item.at)
                    else sparks.burst(26, item.side, 1f, item.at, thrown.kind.accentColor.toLong() and 0xFFFFFF, 8f, 0.26f, 620f, along = speed * 0.8f)
                    // A rocket is gone after its blast.
                    if (thrown.kind == TrailThrow.BALL) passed += Passed(item, if (item.side > 0.5f) -7f else 7f, 9f, speed * 1.2f)
                }
                TrailAttack.Result.EVADED -> passed += Passed(item, vs = -speed * comesBy(thrown.kind), fate = Fate.MISSED)
                TrailAttack.Result.SHIELD, null -> Unit
            }
        }
    }

    /** All views share the same path. A kick backwards leaves the foot on
     * the road behind its owner. Never substitute an overhead animation. */
    fun thrown(eye: TrailRun): List<TrailWorld.Item> {
        if (!running) return emptyList()
        return trail.incoming.mapNotNull { shot ->
            if (shot.shared && shot.landingRoad != null) return@mapNotNull null
            val item = show(shot)
            val gap = item.at - eye.distance
            when {
                eye === this -> item.takeIf { gap >= -SEEN_BEHIND }
                shot.by == eye.slot -> item.takeIf { gap >= -SEEN_BEHIND && (!shot.backward || gap <= 0f) }
                distance <= eye.distance || gap !in TrailWorld.LANE..SEEN_AHEAD -> null
                gap < TrailWorld.VIEW_BEHIND -> {
                    val size = item.size * gap / TrailWorld.VIEW_BEHIND
                    item.moved(size = size, height = TrailMotion.roadHeight(shot.kind, size))
                }
                else -> item
            }
        }
    }

    /** How fast it comes towards the runner by itself, as a share of their speed. */
    private fun comesBy(kind: TrailThrow) = when (kind) {
        TrailThrow.BALL -> 0.45f
        TrailThrow.ROCKET -> 0.7f
        TrailThrow.BOMB -> 0f
    }

    /** Burst at the shared contact point in every nearby view. */
    fun explode(shot: TrailIncoming) {
        val at = shot.direct?.let { (it.at * metresPerMs).toFloat() } ?: metres(shot.arrivesAtMs)
        if (at - distance !in -SEEN_BEHIND..SEEN_AHEAD) return
        val road = sparks.road
        sparks.road = checkNotNull(shot.landingRoad)
        fire(shot.side * TrailWorld.LANE, .7f, at)
        sparks.road = road
    }

    /** Use the front of a rolling cart or flying obstacle, not its future meeting point. */
    fun obstacleCourse(o: TrailObstacle, eye: Double): Double {
        val there = metres(o.arrivesAtMs)
        val z = zoneAt(there)
        val approach = when {
            plan.tour?.inAir(there) == true || z == 9 -> 0f
            z == 5 || z == 7 -> if (o.kind == TrailObstacleKind.BOULDER) ROLLS else 0f
            o.kind == TrailObstacleKind.LOG && z in 4..6 -> ROLLS
            o.kind == TrailObstacleKind.VINE -> FLIES
            else -> 0f
        }
        return o.arrivesAtMs + (o.arrivesAtMs - eye).coerceAtLeast(0.0) * approach
    }

    fun seeDemolition(o: TrailObstacle, contact: Double, lane: Float): Boolean {
        val at = (contact * metresPerMs).toFloat()
        if (at - distance !in -SEEN_BEHIND..SEEN_AHEAD || !trail.onPath(o.road, o.arrivesAtMs)) return false
        val x = (if (o.fullWidth) lane else o.lane.offset.toFloat()) * TrailWorld.LANE
        val y = show(o)?.height?.coerceAtLeast(.7f) ?: return false
        val previous = sparks.road
        sparks.road = o.road
        fire(x, y, at)
        sparks.burst(34, x, y, at, 0xFFF36B, 7f, .24f, settings.mechanics.runnerEffectLifeMs.toFloat(),
            along = speed * .7f)
        sparks.road = previous
        return true
    }

    fun show(shot: TrailIncoming): TrailWorld.Item {
        val direct = shot.direct?.takeIf { shot.landingRoad == null }
        val mine = shot.kind == TrailThrow.BOMB
        val t = when {
            direct != null -> direct.progress
            shot.landingRoad != null || shot.result != null -> 1f
            mine -> shot.flown
            else -> shot.travel
        }
        val from = (shot.fromCourseMs * metresPerMs).toFloat()
        val goal = metres(shot.arrivesAtMs)
        // Straight shots use the exact swept position tested by TrailParty.
        // Other shots run to their reserved contact point, without first
        // overshooting it and turning around above the intended victim.
        val at = if (direct != null) (direct.at * metresPerMs).toFloat() else from + (goal - from) * t
        val size = settings.mechanics.runnerProjectilePercent / 100f
        val foot = TrailSection.LANE_LINE * runnerScale.coerceAtMost(1f)
        val x = TrailMotion.kickSide(shot.fromSide * TrailWorld.LANE, shot.side * TrailWorld.LANE, t, foot)
        val travelled = at - from
        val time = shot.ageMs * .001f
        val color = when (shot.kind) {
            TrailThrow.BALL -> 0xFFAA33L
            TrailThrow.ROCKET -> 0x64FF8CL
            TrailThrow.BOMB -> 0xFF360CL
        }
        // Use the same ribbon that supports the road beneath the projectile
        // at this instant, including ramps and the approach to a fork.
        val road = shot.landingRoad ?: direct?.road ?: trail.roadAt((at / metresPerMs).toLong())
        val wake = if (t < 1f && settings.mechanics.runnerEffectsPercent > 0) {
            val span = abs(travelled).coerceAtMost(TrailWorld.LANE * 2f)
            val along = if (travelled < 0f) span else -span
            val previous = if (span > 0f) t * (1f - span / abs(travelled)) else 0f
            val tail = TrailMotion.kickSide(shot.fromSide * TrailWorld.LANE, shot.side * TrailWorld.LANE, previous, foot)
            TrailWorld.Skid(tail, along, settings.mechanics.runnerEffectsPercent / 100f)
        } else null
        return TrailWorld.Item(
            shot.kind.mesh, x, TrailMotion.roadHeight(shot.kind, size), at, size,
            yaw = if (shot.kind == TrailThrow.ROCKET && !shot.backward) PI.toFloat() else 0f,
            spin = if (shot.kind == TrailThrow.BALL) -travelled / (.5f * size) else 0f,
            halo = color, haloSize = size * (if (mine) 1.22f + .16f * sin(time * 14f) else .8f),
            road = road, shadow = .66f, skid = wake,
        )
    }

    /** Points for hitting [friend], shown where they were hit. */
    fun hasHit(friend: TrailRun, kind: TrailThrow) {
        gained += trail.hasHit(friend.slot, kind, slot)
        if (computer == null) seeHit(friend, kind)
    }

    fun seeHit(friend: TrailRun, kind: TrailThrow) {
        val ahead = friend.distance - distance
        if (ahead in 0f..SEEN_AHEAD && friend.trail.road == trail.road && kind != TrailThrow.BOMB) {
            effects.emit(if (kind == TrailThrow.ROCKET) TrailEffects.Kind.BLAST else TrailEffects.Kind.CONTACT,
                friend.side, 1f, friend.distance, friend.trail.road, friend.speed * .75f)
        }
    }

    private fun zoneAt(at: Float) = world.zoneAt(at).sceneryNumber

    /** What an obstacle looks like depends on the level. Animals move, rolling things come closer, plants sway. Its arrival is the only thing that counts. */
    private fun show(o: TrailObstacle): TrailWorld.Item? {
        if (o.kind == TrailObstacleKind.GAP) return null
        val there = metres(o.arrivesAtMs)
        val front = (obstacleCourse(o, trail.course) * metresPerMs).toFloat()
        val ahead = (there - distance).coerceAtLeast(0f)
        val z = zoneAt(there)
        val t = trail.elapsedMs / 1000f
        val own = (o.arrivesAtMs % 997L) / 997f * 6.28f + o.lane.ordinal
        val near = ((42f - ahead) / 28f).coerceIn(0f, 1f)
        val side = o.lane.side
        val shown = if (plan.tour?.inAir(there) == true) {
            // A low patrol can be climbed over, a high one dived under. Full-height
            // drones guard one lane. Their lights and altitude match the actual row.
            val altitude = when (o.kind) {
                TrailObstacleKind.LOG -> .05f
                TrailObstacleKind.VINE -> 1.45f
                else -> .62f
            }
            TrailWorld.Item(if (o.kind == TrailObstacleKind.BOULDER) "block8" else "jet_blaze",
                side, altitude, there, if (o.kind == TrailObstacleKind.BOULDER) .82f else .34f,
                yaw = PI.toFloat(), glow = .24f, halo = 0xFF431C, haloSize = .92f, road = o.road, shadow = 0f)
        } else if (z == 9) {
            val sail = o.kind == TrailObstacleKind.VINE
            val mesh = when (o.kind) {
                TrailObstacleKind.VINE -> if (o.fullWidth) "tide_sail" else "duck9"
                TrailObstacleKind.BOULDER -> "block9"
                else -> if (o.fullWidth) "tide_boom" else "jump9"
            }
            TrailWorld.Item(mesh, side, if (sail) 1.52f else 0f, there, road = o.road,
                sway = if (sail) .12f * sin(t * 5f + own) else 0f)
        } else if (z == 5 || z == 7) {
            val mesh = when (o.kind) {
                TrailObstacleKind.BOULDER -> "block$z"
                TrailObstacleKind.VINE -> "duck$z"
                else -> "jump$z"
            }
            val cart = o.kind == TrailObstacleKind.BOULDER
            val height = if (o.kind == TrailObstacleKind.VINE) 1.48f else 0f
            // Lead faces are at the collision plane. Oncoming traffic travels
            // down the same rail and reaches the runner at the scheduled time.
            TrailWorld.Item(mesh, side, height, front,
                road = o.road, glow = if (cart) .08f * (1f + sin(t * 9f)) else 0f)
        } else when (o.kind) {
            TrailObstacleKind.LOG -> {
                fun rolling(mesh: String, radius: Float) = TrailWorld.Item(
                    mesh, side, radius, front, spin = -ahead * (1f + ROLLS) * 0.45f / radius, road = o.road,
                )
                when (z) {
                    1 -> TrailWorld.Item("jump1", side + 0.22f * sin(t * 3f + own) * (1f - near * 0.5f), 0f, there, 1.05f, stride = 0.13f * sin(t * 16f + own), sway = 0.10f + 0.24f * near * abs(sin(t * 8f)), road = o.road)
                    4 -> TrailWorld.Item("jump4", side, 0.02f, front, 1.05f, yaw = 0.12f * sin(t * 4f + own), wing = 0.16f * sin(t * 15f + own), road = o.road)
                    6 -> rolling("jump6", 0.50f)
                    // Falls out of the sky and rolls on.
                    8 -> rolling("jump8", .5f).let { it.moved(height = it.height + TrailMotion.fallingHeight(ahead, metresPerMs * settings.runnerApproachSeconds * 1000f, TrailSection.SKY_HEIGHT)) }
                        .let { TrailWorld.Item(it.mesh, it.side, it.height, it.at, 1f, spin = it.spin, halo = 0xFF7A2E, haloSize = 1.5f, road = o.road) }
                    else -> TrailWorld.Item("jump$z", side, 0f, there, road = o.road)
                }
            }
            TrailObstacleKind.BOULDER -> TrailWorld.Item(
                "block$z", side, if (z == 8) 0.12f + 0.12f * sin(t * 2f + own) else 0f, there,
                yaw = if (z == 8) t * 0.7f + own else 0.1f * sin(own), sway = if (z == 4) 0.10f + 0.30f * near * sin(t * 9f) else 0.07f * sin(t * 2.2f + own) + 0.10f * near * sin(t * 10f),
                stretch = if (z == 3) 0.05f * sin(t * 4f + own) else 0f, halo = when (z) { 6 -> 0xFF8A3C; 7 -> 0xB264FF; 8 -> 0xFF72D2; else -> null }, haloSize = 1.9f, road = o.road,
            )
            else -> TrailWorld.Item(
                "duck$z", side + 0.12f * sin(t * 2.4f + own), 1.55f + 0.10f * sin(t * 3f + own), front, 1.08f,
                yaw = if (z == 8) t * 2f else 0f, wing = if (z == 8) 0f else 0.42f * sin(t * (if (z == 7) 15f else 9f) + own), sway = 0.22f * sin(t * 6f + own),
                halo = when (z) { 3 -> 0x58F0D0; 8 -> 0xFFE36A; else -> null }, haloSize = 1.4f, road = o.road, shadow = 0.8f,
            )
        }
        return shown
    }

    private fun show(coin: TrailCoin): TrailWorld.Item {
        val at = metres(coin.arrivesAtMs)
        return TrailWorld.Item("ring", coin.lane.side, coin.height, at, 1.15f, yaw = trail.elapsedMs / 260f + at * 0.12f, halo = 0xFFB82E, haloSize = 0.75f, road = coin.road, shadow = 0.39f)
    }

    private fun show(item: TrailTrackItem): TrailWorld.Item {
        val at = metres(item.arrivesAtMs)
        val side = item.lane.side
        val t = trail.elapsedMs / 1000f
        val near = ((40f - (at - distance)) / 25f).coerceIn(0f, 1f)
        return when (item.kind) {
            TrailTrackItemKind.DASH_PAD -> TrailWorld.Item("pad", side, 0f, at, halo = 0x35E6FF, haloSize = 1.7f, road = item.road, shadow = 0f)
            TrailTrackItemKind.ITEM_BOX -> TrailWorld.Item(
                "box", side, 0.1f + 0.35f * abs(sin(t * 3.4f)), at, 1.05f, yaw = t * 0.9f, halo = item.powerUp?.accentColor?.toLong()?.and(0xFFFFFF) ?: 0xFFE95A, haloSize = 1.7f,
                road = item.road, stretch = 0.10f * sin(t * 6.8f),
            )
            TrailTrackItemKind.HEART -> TrailWorld.Item("heart", side, 0.15f + 0.1f * sin(t * 4f), at, 1.15f, yaw = sin(t * 2.4f) * 0.7f, halo = 0xFF2F62, haloSize = 1.8f, road = item.road)
            TrailTrackItemKind.SPRING -> TrailWorld.Item("spring", side, 0f, at, 1.1f, stretch = 0.06f * sin(t * 7f), road = item.road, shadow = 1f)
            TrailTrackItemKind.POT -> TrailWorld.Item("pot", side, 0f, at, 1.05f, yaw = 0.15f * sin(t * 9f) * near, road = item.road, shadow = 0.6f)
            TrailTrackItemKind.THROW -> {
                val phase = t * 3f + item.lane.ordinal * .7f
                TrailWorld.Item("relay_${item.lane.boxColor}", side, 1f + .14f * sin(phase), at,
                    1.08f, yaw = .32f * sin(phase * .71f), spin = .08f * cos(phase),
                    road = item.road, shadow = .9f, halo = 0xACF5FF, haloSize = .72f)
            }
        }
    }

    private fun shown(behind: Float = 0f, side: Float = this.side, highlighted: Boolean = false): TrailWorld.RunnerView {
        val r = runner
        val expiring = !r.shieldActive && r.turboSmashMs in 1L..400L && (r.turboSmashMs / 75L) % 2L == 0L
        val onFoot = !piloting && !airborne && !r.ducking && tumble == null && landingMs == 0L && trail.currentZone != TrailZone.COPPER_MINE
        val strideWave = if (onFoot) sin(stridePhase * 2f * PI.toFloat()) * style else 0f
        val lift = if (character == TrailCharacter.PIP || character == TrailCharacter.LUMI)
            (-strideWave).coerceAtLeast(0f) else abs(strideWave)
        return TrailWorld.RunnerView(
            character, trail.road, side, behind, hop + lift * character.bound, airborne = airborne || piloting, ducking = r.ducking, landing = landingMs > 0L, boosting = boosting, stride = stridePhase, bank = r.bankAngle + character.lean * strideWave,
            shield = if (!r.hasProtectiveBubble || expiring) null else if (r.shieldActive) 0xA855F7L else 0x38BDF8L,
            blink = computer != null && r.invulnerableMs > 0L && r.knockedMs == 0L && r.stumbleMs == 0L && (r.invulnerableMs / 80L) % 2L == 1L, accent = accent and 0xFFFFFF, spin = 0f, slot = slot,
            leap = leap, jumpPhase = r.jumpProgress(trail.elapsedMs), landingPhase = 1f - landingMs.toFloat() / landingDuration,
            jetScale = if (piloting) settings.jetSizePercent / 100f * .60f else 0f,
            jetBlend = plan.tour?.boarding(distance, jumpDurationMs * metresPerMs) ?: 0f,
            blasted = blown, spring = r.sprung && tumble == null,
            tumble = tumble, kicking = kickMs > 0L, scale = runnerScale, flip = flip, highlighted = highlighted, steeringBank = r.bankAngle,
            recoil = if (r.stumbleMs == 0L) 0f else TrailMotion.recoil(1f - r.stumbleMs.toFloat() / stumbleDuration),
        )
    }

    /** The other runners near enough to be seen, where they are on the same course. */
    private fun seen(others: List<TrailRun>) = others.mapNotNull { other ->
        val behind = distance - other.distance
        // Any closer to the camera they would stand in front of the runner.
        if (other === this || behind > SEEN_BEHIND || behind < -SEEN_AHEAD) return@mapNotNull null
        // Separate neighbours on the same lane even when both are away from the camera runner.
        // Pairwise offsets fade with depth and lateral separation. They never change the actual lanes.
        fun overlap(peer: TrailRun): Float {
            if (peer.trail.road != other.trail.road) return 0f
            val near = (1f - abs(peer.distance - other.distance) / SEEN_BEHIND).coerceAtLeast(0f)
            return near * (1f - abs(peer.side - other.side) / RUNNER_WIDTH).coerceAtLeast(0f)
        }
        val nearMe = overlap(this)
        val position = if (others.size == 2) {
            if (other.slot > slot) 1f else -1f
        } else when ((other.slot - slot).mod(4)) {
            1 -> 1f
            2 -> -1f
            else -> if (side > 0f) -2f else 2f
        }
        var offset = position * RUNNER_WIDTH * nearMe
        for (peer in others) {
            if (peer === other || peer === this) continue
            val sign = if (other.slot > peer.slot) 1f else -1f
            offset += sign * .5f * RUNNER_WIDTH * overlap(peer) * (1f - nearMe)
        }
        other.shown(behind, other.side + offset)
    }

    /** Makes [frame]. [others] are the runners who are on the way, too, and [thrown] is what they kick at each other. */
    fun picture(dtMs: Long, others: List<TrailRun>, thrown: List<TrailWorld.Item>) {
        opponents = others
        val me = shown(highlighted = true)
        val views = (if (out) emptyList() else listOf(me)) + seen(others)
        friends = views.filter { it !== me }
        world.advance(
            dtMs, distance, trail.currentZone, light, trail.checkpointAt?.let(::metres).takeIf { !trail.checkpointPassed }, lightAfter(true),
            trail.road, if (out) listOf(me) else views, !out && boosting,
        )

        val items = ArrayList<TrailWorld.Item>(96)
        for (o in trail.obstacles) show(o)?.let(items::add)
        for (i in trail.trackItems) items += show(i)
        val magnet = runner.magnetMs > 0L && !out
        for (coin in trail.coins) {
            val item = show(coin)
            val pull = if (!magnet || coin.road != trail.road) 0f else (1f - (item.at - distance) / MAGNET_METRES).coerceIn(0f, 1f).let { it * it }
            items += if (pull == 0f) item
            else item.moved(side = item.side + (side - item.side) * pull, height = item.height + (hop + 0.8f - item.height) * pull)
        }
        items += thrown
        for (p in passed) {
            val t = p.ageMs / 1000f
            items += p.item.moved(
                p.side, p.height, p.at, spin = p.spin,
                stretch = if (p.fate == Fate.BOUNCES) 0.7f * sin(t * 32f) * kotlin.math.exp(-t * 5f) else p.item.stretch,
            )
        }
        val pace = ((trail.courseRate - 1f) / 0.6f).coerceIn(0f, 1f)
        effects.draft = momentum.draft
        frame = world.frame(
            distance, trail.elapsedMs, pace, items, views, sparks, fx.shakeOffset(), trail.road,
            lane = runner.lane.side, aim = trail.aim, finishAt = trail.finishAt?.let(::metres), wide = wide, high = high, effects = effects,
        )
    }

    private var friends = emptyList<TrailWorld.RunnerView>()

    /** Shows and sounds what just happened. True when it was worth the score sound. */
    private fun tell(ev: TrailEvent): Boolean {
        val x = side
        val y = 0.9f + hop
        val at = distance
        fun sparkle(count: Int, color: Long, power: Float = 5f) =
            sparks.burst(count, x, y, at, color, power, if (flip != null) .085f else .15f, 480f, along = speed * .62f)
        when (ev.type) {
            TrailEventType.COIN -> {
                cue(SoundFx.Sfx.COLLECT)
                effects.emit(TrailEffects.Kind.COLLECT, x, y, at, trail.road, speed * .94f)
                return false
            }
            TrailEventType.STYLE_HOP -> {
                sparkle(12, 0x7DD3FC)
                say(tr("SPIN JUMP +${ev.points}!", "پرش چرخشی +${ev.points}!"), 0xFF7DD3FC.toInt())
            }
            TrailEventType.SLIDE_CLEAR -> {
                sparkle(12, 0xFFD23C)
                say(tr("POWER SLIDE +${ev.points}!", "سُرخوردن قوی +${ev.points}!"), 0xFFFDE047.toInt())
            }
            TrailEventType.BOOST_PAD -> {
                cue(SoundFx.Sfx.POWERUP)
                sparkle(26, 0x4BF4FF, 7f)
                say(tr("DASH BOOST! +2", "سرعت توربو! +۲"), 0xFF38BDF8.toInt(), 50f)
            }
            TrailEventType.HEART_PICKUP -> {
                cue(SoundFx.Sfx.POWERUP)
                sparkle(22, 0xFF4F7C)
                say(tr("+1 HEART", "+۱ قلب"), 0xFFFFB6CA.toInt(), 49f)
                return false
            }
            TrailEventType.POWERUP_PICKUP -> {
                cue(SoundFx.Sfx.SPARKLE)
                val pu = ev.powerUp
                sparkle(20, pu?.accentColor?.toLong()?.and(0xFFFFFF) ?: 0xFACC15)
                say(tr("GOT ${pu?.label ?: "POWER-UP"}!", "${pu?.label ?: "قدرت ویژه"} گرفتی!"), pu?.accentColor ?: Color.WHITE)
                return false
            }
            TrailEventType.POWERUP_USED -> {
                cue(SoundFx.Sfx.FEVER)
                sparkle(34, ev.powerUp?.accentColor?.toLong()?.and(0xFFFFFF) ?: 0x38BDF8, 8f)
                announce("${ev.powerUp?.label ?: tr("BOOST", "تقویت")}!", middle, 295f, ev.powerUp?.accentColor ?: 0xFF38BDF8.toInt(), 54f, 900L)
                return false
            }
            TrailEventType.ZAP_BLAST -> {
                cue(SoundFx.Sfx.PERFECT)
                effects.emit(TrailEffects.Kind.IGNITE, x, y, at, trail.road, speed * .88f)
                shake(10f, 200L)
                announce(tr("ZAP BLAST! +3", "انفجار رعد! +۳"), middle, 305f, 0xFFFACC15.toInt(), 54f, 1000L)
            }
            TrailEventType.SMASH -> {
                cue(SoundFx.Sfx.SMASH)
                shake(10f, 220L)
                say(tr("SMASH! +2", "درهم کوبید! +۲"), 0xFF38BDF8.toInt(), 48f)
            }
            TrailEventType.SHIELD_BLOCK -> {
                if (ev.throwable == null) cue(SoundFx.Sfx.SHIELD)
                sparkle(26, 0xC084FC, 7f)
                say(tr("SHIELD SAVED!", "سپر نجاتت داد!"), 0xFFD8B4FE.toInt(), 48f)
                return false
            }
            TrailEventType.ZONE_CHANGE -> {
                if (plan.tour == null) {
                    cue(SoundFx.Sfx.UNLOCK)
                    zoneShownMs = ZONE_TITLE_MS
                } else if (piloting) {
                    cue(SoundFx.Sfx.JET_LAUNCH)
                }
                return false
            }
            TrailEventType.TURBO_STARTED -> {
                cue(SoundFx.Sfx.FEVER)
                sparkle(30, 0xFFD166, 7f)
                announce(tr("SUPER STREAK ×2!", "زنجیره فوق‌العاده ×۲!"), middle, 290f, 0xFFFFD166.toInt(), 56f, 1000L)
            }
            TrailEventType.CLEARED -> Unit
            TrailEventType.ROAD_TAKEN -> {
                cue(SoundFx.Sfx.WHOOSH)
                val kind = ev.road ?: return false
                sparkle(26, ROAD_COLORS[kind.ordinal], 7f)
                announce("${kind.labelIn(trail.currentZone)}!", middle, 320f, 0xFF000000.toInt() or ROAD_COLORS[kind.ordinal].toInt(), 66f, 1_100L)
                return false
            }
            TrailEventType.LAUNCH -> {
                cue(SoundFx.Sfx.JET_LAUNCH)
                sparks.burst(24, x, .2f, at, 0xFFE9A0, 7f, .12f, 480f, along = speed * .48f)
                shake(8f, 260L)
                return false
            }
            TrailEventType.TRICK -> {
                cue(SoundFx.Sfx.COMBO_UP)
                sparkle(30, 0xFF8AF0, 8f)
                say(tr("TRICK! +${ev.points}", "حرکت نمایشی! +${ev.points}"), 0xFFFF9BEF.toInt(), 56f)
            }
            TrailEventType.NEAR_MISS -> {
                cue(SoundFx.Sfx.WHOOSH)
                sparkle(14, 0xFFFFFF, 6f)
                say(tr("SO CLOSE! +${ev.points}", "از بیخ گوشت رد شد! +${ev.points}"), 0xFFFDE68A.toInt())
            }
            TrailEventType.SPRING -> {
                cue(SoundFx.Sfx.BOING)
                sparkle(18, 0xFF5D5D, 6f)
                return false
            }
            TrailEventType.POT -> cue(SoundFx.Sfx.COLLECT)
            TrailEventType.TURBO_READY -> {
                cue(SoundFx.Sfx.SPARKLE)
                sparkle(24, 0x38BDF8)
                say(tr("FREE TURBO!", "توربوی جایزه!"), 0xFF7DD3FC.toInt(), 52f)
                return false
            }
            TrailEventType.CHECKPOINT -> {
                cue(SoundFx.Sfx.UNLOCK)
                fx.confettiShower(count = 40)
                announce(tr("CHECKPOINT!", "نقطه ذخیره!"), middle, 330f, 0xFFFFE066.toInt(), 88f, 1_700L)
                return false
            }
            TrailEventType.THROW_PICKUP -> {
                cue(SoundFx.Sfx.SPARKLE)
                val kind = ev.throwable ?: return false
                throwPickups++
                boxTime = trail.elapsedMs
                effects.emit(TrailEffects.Kind.COLLECT, x, 1f, at, trail.road, speed * .94f, 1.5f)
                sparkle(22, kind.accentColor.toLong() and 0xFFFFFF)
                say(tr("GOT A ${kind.label}!", "${kind.label} گرفتی!"), kind.accentColor, 52f)
                return false
            }
            TrailEventType.THROWN -> {
                val kind = ev.throwable ?: return false
                kickMs = KICK_SHOWN_MS
                sparks.burst(12, x, .1f, at, kind.accentColor.toLong() and 0xFFFFFF, 2f, .1f,
                    settings.mechanics.runnerEffectLifeMs.toFloat(), along = speed)
                return false
            }
            TrailEventType.INCOMING -> {
                val kind = ev.throwable ?: return false
                announce("${racerTag(ev.friend)}: ${kind.label}!", middle, 300f, 0xFFFF8A7A.toInt(), 54f, 1_100L)
                return false
            }
            TrailEventType.DODGED -> {
                if (ev.points == 0) return false
                sparkle(18, 0x7CF5A0, 6f)
                say(tr("DODGED! +${ev.points}", "جاخالی دادی! +${ev.points}"), 0xFF7CF5A0.toInt(), 54f)
            }
            TrailEventType.FRIEND_HIT -> {
                if (ev.throwable != TrailThrow.BALL) shake(8f, 240L)
                announce(tr("YOU HIT ${racerTag(ev.friend)}! +${ev.points}", "زدی به ${racerTag(ev.friend)}! +${ev.points}"), middle, 300f, 0xFFFFE066.toInt(), 58f, 1_200L)
            }
            TrailEventType.KNOCKED -> {
                when (ev.throwable) {
                    TrailThrow.BOMB -> shake(28f, 600L)
                    TrailThrow.ROCKET -> shake(22f, 440L)
                    else -> shake(12f, 260L)
                }
                if (ev.throwable != TrailThrow.BOMB) effects.emit(TrailEffects.Kind.CONTACT,
                    x, y, at, trail.road, speed * .83f, tilt = runner.bankAngle)
                loseCoins(ev.ringsLost, x, y, at)
                say(if (ev.ringsLost > 0) tr("BONK! -${ev.ringsLost} COINS", "افتادی! -${ev.ringsLost} سکه") else tr("BONK!", "افتادی!"), 0xFFFFB86B.toInt(), 56f)
                return false
            }
            TrailEventType.HIT -> {
                cue(SoundFx.Sfx.CRASH)
                shake(16f, 280L)
                effects.emit(TrailEffects.Kind.CONTACT, x, y, at, trail.road, speed * .83f, tilt = runner.bankAngle)
                loseCoins(ev.ringsLost, x, y, at)
                say(
                    if (ev.ringsLost > 0) tr("HIT! -${ev.ringsLost} COINS", "برخورد! -${ev.ringsLost} سکه") else tr("OUCH!", "آخ!"),
                    0xFFFCA5A5.toInt(), 48f,
                )
                return false
            }
        }
        return true
    }

    /** Lost coins jump out over the road. */
    private fun loseCoins(count: Int, x: Float, y: Float, at: Float) = repeat(minOf(count, 8)) { i ->
        val coin = TrailWorld.Item("ring", x, y, at, 0.8f, yaw = i.toFloat(), halo = 0xFFB82E, haloSize = 0.6f, road = trail.road)
        passed += Passed(coin, cos(i * PI.toFloat() / 4f) * 5f, 6f + i % 3, speed * (1f + 0.12f * (i % 4)))
    }

    fun takeLead() {
        cue(SoundFx.Sfx.COMBO_UP)
        announce(tr("YOU TAKE THE LEAD!", "جلو افتادی!"), middle, 290f, 0xFF4ADE80.toInt(), 58f, 1_100L)
    }

    fun draw(canvas: Canvas, score: TrailScore) {
        val now = frame ?: return
        val (sx, sy) = fx.shakeOffset()
        canvas.translate(sx, sy)
        if (running) {
            drawLabels(canvas, now)
            now.project(side, hop + 2.44f * runnerScale, runnerNode, trail.road)?.let {
                TrailMarker.draw(canvas, it[0], it[1], paint)
            }
        }
        for (f in friends) {
            if (crowded && opponents.any { it.slot == f.slot && it.computer != null }) continue
            val at = now.project(f.side, f.hop + 2.25f, runnerNode - f.behind, f.road) ?: continue
            ArcadeArt.drawOutlinedText(canvas, racerTag(f.slot), at[0], at[1], (at[2] * 0.36f).coerceIn(18f, 38f), 0xFF000000.toInt() or f.accent.toInt(), outlineWidth = 5f)
        }
        drawInstruments(canvas, score)
        canvas.translate(-sx, -sy)
        if (running) fx.draw(canvas) else drawWaiting(canvas)
    }

    /** Over a run that stands still. */
    private fun drawWaiting(canvas: Canvas) {
        paint.color = 0x99060A16.toInt()
        canvas.drawRect(0f, 0f, wide, high, paint)
        val size = if (high > GameSpace.HEIGHT) 74f else 64f
        ArcadeArt.drawDisplayText(canvas, AppLocale.playerTag(slot), middle, high / 2f - 70f, size * 1.3f, accent.toInt(), outlineWidth = 9f)
        if (out) ArcadeArt.drawDisplayText(canvas, tr("OUT OF HEARTS!", "قلب‌ها تمام شد!"), middle, high / 2f + 40f, size, 0xFFFCA5A5.toInt(), outlineWidth = 8f)
        else ArcadeArt.drawDisplayText(canvas, tr("Raise a hand to come back!", "برای برگشتن دستت را بالا ببر!"), middle, high / 2f + 40f, size, Color.WHITE, outlineWidth = 8f)
    }

    /** What to do with the things ahead, for the first few of each kind. */
    private fun drawLabels(canvas: Canvas, now: TrailFrame) {
        for (o in trail.obstacles) {
            if (crowded && trail.incoming.isNotEmpty()) break
            val label = trail.obstacleCue(o) ?: continue
            if (!hints.show("trail-obstacle-${o.kind}-${o.fullWidth}", o)) continue
            if (!trail.onPath(o.road, o.arrivesAtMs)) continue
            val shown = show(o)
            val at = now.project(shown?.side ?: 0f, 2.75f, (shown?.at ?: metres(o.arrivesAtMs)) - distance + runnerNode, o.road) ?: continue
            val color = if (o.kind == TrailObstacleKind.BOULDER) 0xFFFFD166.toInt() else 0xFF7DD3FC.toInt()
            ArcadeArt.drawDisplayText(canvas, label, at[0], at[1], (at[2] * 0.62f).coerceIn(26f, if (crowded) 39f else 60f), color, outlineWidth = 5f)
            if (crowded) break
        }
        for (thrown in trail.incoming) {
            // A live bomb carries its own permanent warning plate, including
            // shared mines whose intended target is a different racer.
            if (thrown.flown < 1f) continue
            val item = show(thrown)
            val at = now.project(item.side, 2.75f, item.at - distance + runnerNode, item.road) ?: continue
            // What to do is for the first few of each kind; that something comes is always worth a sign.
            val label = when {
                hints.show("trail-throw-${thrown.kind}", thrown) -> thrown.kind.escape.cue
                thrown.kind == TrailThrow.BOMB -> continue
                else -> "!"
            }
            ArcadeArt.drawDisplayText(canvas, label, at[0], at[1], (at[2] * 0.8f).coerceIn(34f, if (crowded) 45f else 78f), 0xFFFF8A7A.toInt(), outlineWidth = 5f)
            if (crowded) break
        }
        if (crowded) return
        trail.aim?.let { (section, _) -> signLabels(canvas, now, section) }
        val safe = ceil(runner.invulnerableMs / 1000.0).toInt()
        if (safe > 0) now.project(side, hop + 2.25f, runnerNode)?.let {
            ArcadeArt.drawOutlinedText(canvas, tr("SAFE ${safe}s", "ایمن ${AppLocale.num(safe)}ث"), it[0], it[1], 32f, accent.toInt(), outlineWidth = 5f)
        }
    }

    /** Names the roads under their boards for the first few forks. A jump leads to a high road, so that one says so. */
    private fun signLabels(canvas: Canvas, now: TrailFrame, section: TrailSection) {
        if (!hints.show("trail-fork-${section.kind}", section)) return
        if (section.start - TrailSights.SIGN_METRES - distance < TrailSights.FOLD_METRES) return
        val shown = if (section.kind == TrailSpecial.HIGH_ROAD) section.roads.filterKeys { it == section.sky } else section.roads
        for ((road, kind) in shown) {
            val side = if (shown.size == 1) 0f else (road.ordinal - 1) * if (shown.size == 3) 2.75f else 1.75f
            val at = now.project(side, 3.1f, section.start - TrailSights.SIGN_METRES - distance + runnerNode, TrailRoad.MAIN) ?: continue
            val text = when {
                section.kind == TrailSpecial.HIGH_ROAD -> tr("↑ JUMP", "↑ بپر")
                kind == TrailRoadKind.COINS && trail.hasTarget && settings.runnerThrowEverySeconds > 0 -> tr("+1 THROW", "یک پرتاب")
                kind == TrailRoadKind.CAVE -> tr("COVER", "پناهگاه")
                kind == TrailRoadKind.SKY -> tr("↑ BOOST", "↑ توربو")
                else -> kind.labelIn(trail.currentZone)
            }
            ArcadeArt.drawDisplayText(canvas, text, at[0], at[1], (at[2] * 0.6f).coerceIn(24f, 60f), 0xFF000000.toInt() or ROAD_COLORS[kind.ordinal].toInt(), outlineWidth = 6f)
        }
    }

    /** A plain road for devices whose 3D renderer failed. The game stays playable. */
    fun drawBackup(canvas: Canvas) {
        val now = frame ?: return
        val look = trail.currentZone
        paint.color = look.sky.toInt()
        canvas.drawRect(0f, 0f, wide, high, paint)
        fun quad(side: Float, half: Float, near: Float, far: Float, color: Int) {
            val a = now.project(side - half, 0f, near) ?: return
            val b = now.project(side + half, 0f, near) ?: return
            val c = now.project(side, 0f, far) ?: return
            paint.color = color
            strokePaint.color = color
            strokePaint.strokeWidth = (b[0] - a[0] + half * 2f * c[2]) / 2f
            strokePaint.strokeCap = Paint.Cap.BUTT
            canvas.drawLine((a[0] + b[0]) / 2f, a[1], c[0], c[1], strokePaint)
            strokePaint.strokeCap = Paint.Cap.ROUND
        }
        for (i in 60 downTo 5) quad(0f, 3.5f + plan.extraWidth, i * 2f, i * 2f + 2.1f, if ((i + (distance / 2f).toInt()) % 2 == 0) 0xFF46536E.toInt() else 0xFF303A52.toInt())
        fun mark(side: Float, height: Float, at: Float, size: Float, color: Int) {
            val p = now.project(side, height, at - distance + runnerNode) ?: return
            paint.color = color
            canvas.drawRoundRect(p[0] - size * p[2], p[1] - size * p[2], p[0] + size * p[2], p[1] + size * p[2], size * p[2] * 0.4f, size * p[2] * 0.4f, paint)
        }
        for (o in trail.obstacles.reversed()) if (trail.onPath(o.road, o.arrivesAtMs)) {
            for (lane in trail.lanes) if (o.blocks(lane)) when (o.kind) {
                TrailObstacleKind.LOG -> mark(lane.side, 0.45f, metres(o.arrivesAtMs), 0.45f, 0xFFF43F5E.toInt())
                TrailObstacleKind.BOULDER -> mark(lane.side, 1f, metres(o.arrivesAtMs), 1f, 0xFFF97316.toInt())
                TrailObstacleKind.VINE -> mark(lane.side, 2f, metres(o.arrivesAtMs), 0.6f, 0xFFE879F9.toInt())
                TrailObstacleKind.GAP -> mark(lane.side, 0f, metres(o.arrivesAtMs), 1.1f, 0xFF05070F.toInt())
            }
        }
        for (c in trail.coins) if (trail.onPath(c.road, c.arrivesAtMs)) mark(c.lane.side, c.height, metres(c.arrivesAtMs), 0.3f, 0xFFFACC15.toInt())
        for (i in trail.trackItems) if (trail.onPath(i.road, i.arrivesAtMs)) mark(i.lane.side, 0.8f, metres(i.arrivesAtMs), 0.55f, if (i.kind == TrailTrackItemKind.HEART) 0xFFFB7185.toInt() else 0xFF38BDF8.toInt())
        val p = now.project(side, hop + runnerScale * (if (runner.ducking) 0.6f else 1f), runnerNode) ?: return
        val picture = assets.portrait(character) ?: return
        val half = 1.1f * p[2] * runnerScale
        rect.set(p[0] - half, p[1] - half, p[0] + half, p[1] + half)
        canvas.drawBitmap(picture, null, rect, bitmapPaint)
    }

    private fun drawInstruments(canvas: Canvas, score: TrailScore) {
        // Everything a player needs stands at the outer edge of their view; what the team shares is between the views.
        if (!score.alone) drawPlayer(canvas, score)
        if (!crowded && zoneShownMs > 0L) {
            val alpha = (minOf(zoneShownMs, ZONE_TITLE_MS - zoneShownMs, 350L) / 350f * 255f).toInt().coerceIn(0, 255)
            val slide = (1f - alpha / 255f) * if (zoneShownMs > ZONE_TITLE_MS / 2) -240f else 240f
            ArcadeArt.drawDisplayText(canvas, stage?.title ?: trail.currentZone.title, middle + slide, 246f, 92f, ColorUtils.setAlphaComponent(Color.WHITE, alpha), outlineWidth = 9f)
        }

        // Speed at the bottom.
        val right = if (score.alone || score.onRight) wide - 44f else 356f
        val low = high - 32f
        momentum.draw(canvas, paint, right - 136f, low - 147f, 1f)
        val boosted = boosting
        val kmh = if (running) (speed * 3.6f * if (runner.stumbleMs > 0L) 0.7f else 1f).toInt() else 0
        val color = if (boosted) 0xFF5CEBFF.toInt() else Color.WHITE
        ArcadeArt.drawDisplayText(canvas, AppLocale.num(kmh), right - 86f, low - 38f, 92f, color, Paint.Align.RIGHT, outlineWidth = 9f)
        ArcadeArt.drawOutlinedText(canvas, tr("KM/H", "ک‌م/س"), right, low - 42f, 28f, color, Paint.Align.RIGHT, outlineWidth = 5f)
        val share = (kmh / (metresPerMs * 3_600f * 1.7f)).coerceIn(0f, 1f)
        for (i in 0 until 16) {
            paint.color = if (i / 16f < share) (if (boosted) 0xFF5CEBFF.toInt() else 0xFFFFD84A.toInt()) else 0x66081020
            val left = right - 312f + i * 19.6f
            canvas.drawRoundRect(left, low - i * 1.2f - 8f, left + 14f, low, 3f, 3f, paint)
        }
        val orbX = if (score.onRight && !score.alone) wide - 118f else 118f
        val orbY = high - if (score.alone) 150f else 260f
        drawPowerUpOrb(canvas, orbX, orbY, orbX > middle)
        drawThrowOrb(canvas, orbX, orbY - 176f, orbX > middle)
        val rightEdge = orbX > middle
        attacks?.draw(canvas, assets, if (rightEdge) wide - 172f else 172f, orbY - 326f, rightEdge)
    }

    /** Player identity and coins stay on the outer edge of the split screen. */
    private fun drawPlayer(canvas: Canvas, score: TrailScore) {
        val edge = if (score.onRight) wide - 40f else 40f
        val inward = if (score.onRight) -1f else 1f
        val align = if (score.onRight) Paint.Align.RIGHT else Paint.Align.LEFT
        ArcadeArt.drawDisplayText(canvas, AppLocale.playerTag(slot), edge, 76f, 58f, accent.toInt(), align, outlineWidth = 7f)
        assets.propCoin?.let {
            val x = edge + inward * 24f
            rect.set(x - 24f, 162f, x + 24f, 210f)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        }
        ArcadeArt.drawDisplayText(canvas, AppLocale.num(runner.coinsCollected), edge + inward * 60f, 202f, 44f, 0xFFFFD84A.toInt(), align, outlineWidth = 6f)
    }

    private fun drawPowerUpOrb(canvas: Canvas, cx: Float, cy: Float, onRight: Boolean) {
        val runner = runner
        if (!running) return
        val held = runner.heldPowerUp
        if (held != null && lastHeldPowerUp == null) powerUpPickups++
        lastHeldPowerUp = held
        // What is running right now, with the time it has left.
        val (running, left) = when {
            runner.turboSmashMs > 0L -> TrailPowerUp.TURBO_BOOST to runner.turboSmashMs / 3000f
            runner.magnetMs > 0L -> TrailPowerUp.RING_MAGNET to runner.magnetMs / 5500f
            runner.shieldActive -> TrailPowerUp.RING_MAGNET to 1f
            else -> null to 0f
        }
        val shown = held ?: running
        if (shown == null) {
            // Style fills the ring. A full one is a turbo.
            if (runner.charge <= 0f) return
            paint.color = 0x77081020
            canvas.drawCircle(cx, cy, 46f, paint)
            ArcadeArt.drawArcRing(canvas, cx, cy, 46f, 9f, runner.charge, 0x44FFFFFF, TrailPowerUp.TURBO_BOOST.accentColor)
            iconBitmapFor(TrailPowerUp.TURBO_BOOST)?.let {
                rect.set(cx - 32f, cy - 32f, cx + 32f, cy + 32f)
                bitmapPaint.alpha = 150
                canvas.drawBitmap(it, null, rect, bitmapPaint)
                bitmapPaint.alpha = 255
            }
            return
        }
        val pulse = if (held != null) 1f + 0.05f * sin(trail.elapsedMs / 130f) else 0.86f
        val r = (if (crowded) 56f else 78f) * pulse
        paint.color = 0x99081020.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        ArcadeArt.drawArcRing(canvas, cx, cy, r, 9f, if (held != null) 1f else left.coerceIn(0f, 1f), 0x55FFFFFF, shown.accentColor)
        iconBitmapFor(shown)?.let {
            rect.set(cx - r * 0.82f, cy - r * 0.82f, cx + r * 0.82f, cy + r * 0.82f)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        }
        if (!crowded && held != null && hints.show("trail-raise-hand", powerUpPickups)) {
            ArcadeArt.drawDisplayText(canvas, tr("RAISE HAND!", "دستت بالا!"), if (onRight) cx - 96f else cx + 96f, cy + 14f, 38f, shown.accentColor, if (onRight) Paint.Align.RIGHT else Paint.Align.LEFT, outlineWidth = 6f)
        }
    }

    /** What a kick would send to a friend. */
    private fun drawThrowOrb(canvas: Canvas, cx: Float, cy: Float, onRight: Boolean) {
        val held = runner.heldThrow ?: return
        if (!running) return
        val ready = trail.hasTarget
        val reveal = if (boxTime < 0) 0f else TrailMotion.arc((trail.elapsedMs - boxTime).toFloat() / settings.mechanics.runnerEffectLifeMs)
        val r = (if (crowded) 57f else 78f) * (1f + .34f * reveal) * if (ready) 1f + 0.06f * sin(trail.elapsedMs / 110f) else 0.86f
        assets.drawSupply(canvas, held, cx, cy, r, if (ready) 255 else 130, bitmapPaint, rect)
        assets.drawReserve(canvas, cx, cy, r, if (onRight) -1f else 1f, runner.reserve,
            runner.nextWeapon, runner.stowed, bitmapPaint, rect)
        if (runner.reserve > 0) ArcadeArt.drawDisplayText(canvas, AppLocale.num(runner.reserve + 1),
            cx + r * .76f, cy + r * .85f, 36f, Color.WHITE, outlineWidth = 6f)
        if (!ready) return
        val byHand = runner.throwsByHand
        if (byHand && !saidThrowByHand) {
            saidThrowByHand = true
            Log.w("TrailDash", "fallback=true attempted=\"see a kick\" reason=\"legs out of the picture\" fallback=\"raised hand throws\" slot=$slot")
        }
        val text = when {
            byHand -> tr("NO FEET IN VIEW: RAISE HAND!", "پاها دیده نمی‌شود: دستت بالا!")
            hints.show("trail-kick", throwPickups + runner.throwsMade) -> tr("KICK!", "لگد بزن!")
            else -> return
        }
        ArcadeArt.drawDisplayText(canvas, text, cx + (if (onRight) -1 else 1) * r * (if (runner.reserve > 0) 3.2f else 1.3f), cy + 14f, if (byHand) 32f else 38f, held.accentColor, if (onRight) Paint.Align.RIGHT else Paint.Align.LEFT, outlineWidth = 6f)
    }

    private fun iconBitmapFor(powerUp: TrailPowerUp?): Bitmap? = when (powerUp) {
        TrailPowerUp.TURBO_BOOST -> assets.iconBoost
        TrailPowerUp.LIGHTNING_ZAP -> assets.iconZap
        TrailPowerUp.RING_MAGNET -> assets.iconMagnet
        null -> null
    }

    companion object {
        /** Height of a line of messages. */
        private const val LINE = 66f
        private const val FIRST_LINE = 295f
        private const val HOP_METRES = 2.15f
        /** How high a bomb throws a runner, and how high things fly on their way to a friend. */
        private const val KICK_SHOWN_MS = 340L
        private const val MAGNET_METRES = 16f
        private const val ZONE_TITLE_MS = 2_600L
        private const val DUST = 0xE8DCC4L
        /** How much farther away than its place on the road a rolling or flying obstacle still is, per metre. */
        private const val ROLLS = 0.35f
        private const val FLIES = 0.25f
        /** How far away other runners are still drawn. */
        private const val SEEN_AHEAD = 120f
        private const val SEEN_BEHIND = 2.4f
        private const val RUNNER_WIDTH = 1.15f
        /** Coins, turbo, cave, sky. */
        private val ROAD_COLORS = longArrayOf(0xFFD84A, 0x5CEBFF, 0xC9A5FF, 0xFFFFFF)

        /** How much smaller than on the whole screen the instruments are on a part of it. A quarter has them as big as a half, so a child can read them from the play spot. */
        fun scaleFor(width: Float, height: Float) = minOf(1f, width / 1_440f, height / 810f).coerceAtLeast(0.2f)

        fun placeName(rank: Int) = when (rank) {
            1 -> tr("1st", "اول")
            2 -> tr("2nd", "دوم")
            3 -> tr("3rd", "سوم")
            4 -> tr("4th", "چهارم")
            else -> tr("${rank}th", "رتبهٔ ${AppLocale.num(rank)}")
        }

    }
}
