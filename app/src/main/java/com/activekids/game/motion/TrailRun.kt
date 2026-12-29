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
    /** Coins, animals or hits this act asks of one player. */
    val missionGoal: Int,
    /** What is in the boxes and what a boss does next. */
    val random: Random = Random(seed),
    val cue: (SoundFx.Sfx) -> Unit,
) {
    val metresPerMs = settings.runnerSpeedKmh / 3_600f
    fun plan(checkpointBefore: Boolean) = (settings.runnerSpecialSeconds * 1000f * metresPerMs).let { every ->
        TrailPlan(
            seed, metresPerMs,
            first = (startMs + settings.runnerApproachSeconds * 1000f) * metresPerMs + every * 0.8f,
            // Behind the checkpoint of the last act only the boss is left.
            every = if (checkpointBefore && stage?.mission == TrailMission.BOSS) 0f else every,
            branch = settings.runnerBranchSeconds * 1000f * metresPerMs, zone = stage?.zone, act = stage?.act ?: 1,
        )
    }
}

/** What the instruments show that a run does not know by itself. */
internal class TrailScore(
    /** Whether the player has the screen alone. */
    val alone: Boolean,
    val missionDone: Int,
    /** What the act asks of everybody who runs. */
    val missionGoal: Int,
    val points: Int,
    val hearts: Int?,
    val heartLimit: Int,
    val warmUpSeconds: Int,
    /** 1 for whoever is in front, 0 while nobody is. */
    val rank: Int,
    val lastSeconds: Boolean,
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
    override var points = 0
        private set
    private var opponents: List<TrailRun> = emptyList()
    private fun racerTag(id: Int) = opponents.firstOrNull { it.slot == id }?.tag ?: AppLocale.playerTag(id)

    private val settings = round.settings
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
        speedGain = settings.runnerSpeedGainPercent / 100f,
        paceScale = computer?.pace ?: 1f,
        stumbleMsOnHit = stumbleDuration,
        plan = plan,
        nearMissMs = settings.runnerNearMissMs.toLong(),
        turboCharge = settings.runnerTurboCharge,
        friendEveryMs = settings.runnerFriendSeconds * 1000L,
        bossHits = settings.runnerBossHits,
        throwEveryMs = settings.runnerThrowEverySeconds * 1000L,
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
    private val sparks = TrailSparks(Random.Default)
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
    private var spin = 0f
    private var landingMs = 0L
    private var dustMs = 0L
    private var wasAirborne = false
    private var flip: Float? = null
    private var boostTrailMs = 0L
    private var wasBoosting = false
    private var zoneShownMs = 0L
    private var powerUpPickups = 0
    private var lastHeldPowerUp: TrailPowerUp? = null
    private var throwPickups = 0
    private var kickMs = 0L
    private var saidThrowByHand = false

    /** What happens when a shot reaches the boss, with the time that is left until then. */
    private val shots = mutableListOf<Shot>()

    private class Shot(var inMs: Long, val lands: () -> Unit)

    private fun cue(sfx: SoundFx.Sfx) = round.cue(sfx)

    private fun shake(strength: Float, ms: Long) = fx.shake(strength * settings.runnerShakePercent / 100f, ms)

    /** Something that was kicked goes off or hits. */
    private fun bang(kind: TrailThrow) = cue(
        when (kind) {
            TrailThrow.BALL -> SoundFx.Sfx.BALL_HIT
            TrailThrow.ROCKET -> SoundFx.Sfx.ROCKET_HIT
            TrailThrow.BOMB -> SoundFx.Sfx.TRAIL_BOMB
        },
    )

    private fun fire(side: Float, height: Float, at: Float) {
        sparks.burst(48, side, height, at, 0xFF8A2E, 11f, 0.5f, 700f, along = speed * 0.8f)
        sparks.burst(26, side, height + 0.3f, at, 0xFFF1A0, 6f, 0.7f, 420f, along = speed * 0.9f, gravity = 1f)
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
        /** Flies up and away, flapping. */
        FREED(2_600L, -3f),
        /** Springs back after it threw a runner. */
        BOUNCES(1_400L, 0f),
        /** On its way to the boss. */
        SHOT(420L, 0f),
        /** Something a friend kicked that has missed. */
        MISSED(900L, 0f),
    }

    private val passed = ArrayDeque<Passed>()

    /** Every half of an act has its own light. */
    private val light get() = lightAfter(trail.checkpointPassed)
    private fun lightAfter(checkpoint: Boolean): TrailLook.Light = when {
        stage == null -> TrailLook.Light.DAY
        stage.mission == TrailMission.BOSS && checkpoint -> TrailLook.Light.STORM
        else -> TrailLook.Light.entries[(stage.act - 1 + if (checkpoint) 1 else 0).coerceAtMost(2)]
    }

    /** Metres from the start of the course. */
    override val distance get() = (trail.course * metresPerMs).toFloat()
    private fun metres(courseMs: Long) = courseMs * metresPerMs
    private val TrailLane.side get() = (ordinal - TrailLane.CENTER.ordinal) * TrailWorld.LANE
    val accent get() = character.accent
    private val side get() = runner.visualLaneOffset * TrailWorld.LANE
    /** 0..1 on the way through a tumble. */
    private val tumble get() = runner.knockedMs.takeIf { it > 0L }?.let { 1f - it.toFloat() / knockMs }
    /** A bomb throws the runner into the air; everything else knocks them down. */
    private val blown get() = tumble != null && runner.knockedBy == TrailThrow.BOMB
    private val hop: Float
        get() = tumble?.let { if (blown) BLOWN_METRES * 4f * it * (1f - it) else 0.35f * abs(sin(it * 9f)) * (1f - it) } ?: runner.jumpProgress(trail.elapsedMs).let {
            if (it >= 1f) 0f else if (runner.sprung) TrailDashLogic.SPRING_METRES * 4f * it * (1f - it) else TrailMotion.arc(it) * HOP_METRES
        }
    private val airborne get() = blown || tumble == null && runner.jumpProgress(trail.elapsedMs) < 1f || trail.flying
    val boosting get() = runner.boostMs > 0L || runner.turboActive(true)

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

    /** Moves the runner along. [settle] shows what came of it, once everybody has moved. */
    fun advance(dtMs: Long, pose: MotionPose) {
        previousCourse = trail.course
        jumpBefore = runner.jumpProgress(trail.elapsedMs)
        laneBefore = runner.lane
        if (computer != null) {
            trail.runnersMissingHearts = if (computer.canHeal) setOf(slot) else emptySet()
            gained = trail.advancePlayers(dtMs, mapOf(slot to pose))[slot] ?: 0
            return
        }
        sparks.road = trail.road
        obstaclesBefore = trail.obstacles.toList()
        coinsBefore = trail.coins.toList()
        itemsBefore = trail.trackItems.toList()
        incomingBefore = trail.incoming.toList()
        gained = trail.advancePlayers(dtMs, mapOf(slot to pose))[slot] ?: 0
    }

    /** True when something happened that is worth the score sound. */
    fun settle(dtMs: Long): Boolean {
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
        shots.forEach { it.inMs -= dtMs }
        shots.filter { it.inMs <= 0L }.forEach { it.lands() }
        shots.removeAll { it.inMs <= 0L }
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
        spin = if (airborne) spin + dtMs * 0.024f else 0f
        if (wasAirborne && !airborne) landingMs = (runStrideMs / 5).toLong()
        else landingMs = (landingMs - dtMs).coerceAtLeast(0L)
        if (computer != null) {
            wasAirborne = airborne
            return
        }
        if (wasAirborne && !airborne) {
            val hard = previousFlip != null
            sparks.burst(if (hard) 24 else 9, side, .1f, at, DUST, if (hard) 5.6f else 2.6f, .2f, 420f,
                along = speed * .55f, gravity = settings.runnerGravity)
            if (hard) {
                cue(SoundFx.Sfx.CLEAR)
                shake(3f, landingMs)
            }
        }
        if (previousFlip != null && previousFlip < .5f && (flip ?: 0f) >= .5f) {
            cue(SoundFx.Sfx.WHOOSH)
            sparks.burst(16, side, hop + .94f, at, accent, 4.4f, .15f, 430f, along = speed * .92f)
        }
        if (jump < jumpBefore) {
            cue(SoundFx.Sfx.JUMP)
            sparks.burst(9, side, 0.15f, at, accent, 3.4f, 0.16f, 380f, along = speed * 0.5f)
        } else if (r.lane != laneBefore) {
            cue(SoundFx.Sfx.MOVE)
        }
        if (!wasBoosting && boosting) sparks.burst(16, side, .26f, at, accent, 5.2f, .12f, 450f, along = speed * .55f)
        // Twin trails start at the shoes, so they follow a turn and peel away behind the runner.
        if (boosting) {
            boostTrailMs += dtMs
            if (boostTrailMs >= runStrideMs / 8f) {
                boostTrailMs = 0L
                for (foot in listOf(-.2f,.2f)) sparks.burst(2, side + foot, hop + .24f, at,
                    if (r.boostMs > 0) 0xFFD048 else accent, 1.4f, .2f, 265f, along = speed * .66f)
            }
        }
        // Shoes throw up dust, a slide throws sparks.
        dustMs += dtMs
        if (!airborne && dustMs >= if (r.ducking) 22L else 95L) {
            dustMs = 0L
            if (r.ducking) sparks.burst(2, side + 0.2f, 0.12f, at, 0xFFC94A, 3.4f, 0.1f, 340f, along = speed * 0.45f)
            else sparks.burst(1, side, 0.08f, at - 0.4f, DUST, 1.1f, 0.13f, 360f, along = speed * 0.3f, gravity = 1f)
        }
        wasAirborne = airborne
        wasBoosting = boosting
    }

    /** Metres per second right now. */
    private val speed get() = metresPerMs * 1000f * trail.courseRate

    private fun leaveBehind(obstacles: List<TrailObstacle>, coins: List<TrailCoin>, items: List<TrailTrackItem>) {
        val now = trail.courseMs
        val struck = trail.events.filter { it.type == TrailEventType.HIT || it.type == TrailEventType.SMASH || it.type == TrailEventType.SHIELD_BLOCK }.map { it.lane }
        // A lightning blast clears a row that nobody has reached yet, and a beaten boss takes its things along.
        val zapped = trail.events.any { it.type == TrailEventType.ZAP_BLAST || it.type == TrailEventType.BOSS_DOWN }
        val standing = if (zapped) trail.obstacles.toHashSet() else emptySet()
        for (o in obstacles) {
            val blasted = zapped && o.arrivesAtMs > now && o !in standing
            if (o.arrivesAtMs > now && !blasted) break
            val item = show(o) ?: continue
            passed += if (blasted || o.lane in struck && trail.onPath(o.road, o.arrivesAtMs)) {
                val away = if (o.lane == TrailLane.CENTER) (if (Random.nextBoolean()) 1f else -1f) else o.lane.side / TrailWorld.LANE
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
                item.kind == TrailTrackItemKind.SPRING -> Passed(shown, fate = Fate.BOUNCES)
                item.kind == TrailTrackItemKind.FRIEND -> {
                    sparks.burst(18, shown.side, 1f, shown.at, 0xBDF4FF, 4f, 0.2f, 520f, along = speed, gravity = 1f)
                    Passed(shown, -shown.side * 0.8f, 3f, speed * 1.12f, Fate.FREED)
                }
                item.kind == TrailTrackItemKind.ORB -> Passed(shown, 0f, 5f, speed + BOSS_METRES * 1000f / Fate.SHOT.lifeMs, Fate.SHOT)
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
            val hit = trail.events.any { it.throwable == thrown.kind && (it.type == TrailEventType.KNOCKED || it.type == TrailEventType.SHIELD_BLOCK) }
            when {
                thrown.kind == TrailThrow.BOMB -> {
                    fire(item.side, 0.8f, item.at)
                    bang(thrown.kind)
                    // Close enough to feel, also for whoever got out of its way.
                    if (!hit) shake(12f, 380L)
                }
                hit -> {
                    bang(thrown.kind)
                    if (thrown.kind == TrailThrow.ROCKET) fire(item.side, 0.8f, item.at)
                    else sparks.burst(26, item.side, 1f, item.at, thrown.kind.accentColor.toLong() and 0xFFFFFF, 8f, 0.26f, 620f, along = speed * 0.8f)
                    // A rocket is gone after its blast.
                    if (thrown.kind == TrailThrow.BALL) passed += Passed(item, if (item.side > 0.5f) -7f else 7f, 9f, speed * 1.2f)
                }
                else -> passed += Passed(item, vs = -speed * comesBy(thrown.kind), fate = Fate.MISSED)
            }
        }
    }

    /**
     * What is on its way to this runner as [eye] sees it. When this runner is behind, it would come down in front of
     * [eye] and look like a danger to them, so only whoever kicked it sees it, flying back past the camera.
     */
    fun thrown(eye: TrailRun): List<TrailWorld.Item> = when {
        !running -> emptyList()
        eye === this -> trail.incoming.filterNot { it.shared && it.landingRoad != null }.map(::show)
        // A duel between other racers is visible on the map. Never fly their ordnance through this camera.
        distance > eye.distance -> trail.incoming.filter { it.by == eye.slot && it.landingRoad == null }.map(::show)
        else -> trail.incoming.filter { it.by == eye.slot && it.flown < BACK_FLIGHT }.map {
            val f = it.flown / BACK_FLIGHT
            TrailWorld.Item(
                it.kind.mesh, it.fromSide * TrailWorld.LANE, 0.5f + 9f * f, eye.distance + 1f - 5f * f * f, 1.15f,
                spin = if (it.kind == TrailThrow.ROCKET) 0f else -9f * f, road = eye.trail.road,
            )
        }
    }

    /** How fast it comes towards the runner by itself, as a share of their speed. */
    private fun comesBy(kind: TrailThrow) = when (kind) {
        TrailThrow.BALL -> 0.45f
        TrailThrow.ROCKET -> 0.7f
        TrailThrow.BOMB -> 0f
    }

    /** Flies from the friend's foot over the runner's head, comes down ahead of them and is then on the road like an obstacle. */
    fun explode(shot: TrailIncoming) {
        val at = metres(shot.arrivesAtMs)
        if (at - distance !in -SEEN_BEHIND..SEEN_AHEAD) return
        val road = sparks.road
        sparks.road = checkNotNull(shot.landingRoad)
        fire(shot.side * TrailWorld.LANE, .7f, at)
        sparks.road = road
        if (trail.onPath(checkNotNull(shot.landingRoad), shot.arrivesAtMs)) bang(TrailThrow.BOMB)
    }

    fun show(it: TrailIncoming): TrailWorld.Item {
        val there = metres(it.arrivesAtMs)
        val ahead = (there - distance).coerceAtLeast(0f)
        val t = it.ageMs / 1000f
        val near = ((40f - ahead) / 30f).coerceIn(0f, 1f)
        val f = it.flown
        val height = TrailMotion.launch(it.kind, f, t, settings.runnerGravity)
        val from = (it.fromCourseMs * metresPerMs).toFloat()
        val turned = ((f - 0.65f) / 0.35f).coerceIn(0f, 1f)
        return TrailWorld.Item(
            it.kind.mesh, (it.fromSide + (it.side - it.fromSide) * f) * TrailWorld.LANE, height,
            from + (there + ahead * comesBy(it.kind) - from) * f, if (it.kind == TrailThrow.BALL) 1.25f else 1.15f,
            // A rocket flies nose first and turns round to its target.
            yaw = if (it.kind == TrailThrow.ROCKET) PI.toFloat() * (1f - turned) else 0f,
            spin = when { it.kind == TrailThrow.BALL -> -ahead * 1.1f; it.kind == TrailThrow.BOMB && f < 1f -> 9f * f; else -> 0f },
            glow = if (it.kind == TrailThrow.BOMB) near * (0.35f + 0.35f * sin(t * 26f)) else 0f, halo = 0xFF3B30, haloSize = 1.9f + 0.4f * sin(t * 14f),
            road = it.landingRoad ?: trail.bombRoad(it),
            stretch = if (it.kind == TrailThrow.BOMB) 0.12f * near * sin(t * 26f) else 0f,
        )
    }

    /** Points for hitting [friend], shown where they were hit. */
    fun hasHit(friend: TrailRun, kind: TrailThrow) {
        gained += trail.hasHit(friend.slot, kind, slot)
        if (computer != null) return
        val ahead = friend.distance - distance
        if (ahead in 0f..SEEN_AHEAD && friend.trail.road == trail.road) sparks.burst(40, friend.side, 1f, friend.distance, 0xFF8A2E, 10f, 0.5f, 700f, along = speed * 0.4f)
    }

    private fun zoneAt(at: Float) = world.zoneAt(at).sceneryNumber

    /** What an obstacle looks like depends on the level. Animals move, rolling things come closer, plants sway. Its arrival is the only thing that counts. */
    private fun show(o: TrailObstacle): TrailWorld.Item? {
        if (o.kind == TrailObstacleKind.GAP) return null
        val there = metres(o.arrivesAtMs)
        val ahead = (there - distance).coerceAtLeast(0f)
        val z = zoneAt(there)
        val t = trail.elapsedMs / 1000f
        val own = (o.arrivesAtMs % 997L) / 997f * 6.28f + o.lane.ordinal
        val near = ((42f - ahead) / 28f).coerceIn(0f, 1f)
        val side = o.lane.side
        val shown = if (z == 9) {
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
            TrailWorld.Item(mesh, side, height, if (cart) there + ahead * ROLLS else there,
                road = o.road, glow = if (cart) .08f * (1f + sin(t * 9f)) else 0f)
        } else when (o.kind) {
            TrailObstacleKind.LOG -> {
                val nearer = there + ahead * if (z in 4..6) ROLLS else 0f
                fun rolling(mesh: String, radius: Float) = TrailWorld.Item(
                    mesh, side, radius, nearer, spin = -ahead * (1f + ROLLS) * 0.45f / radius, road = o.road,
                )
                when (z) {
                    1 -> TrailWorld.Item("jump1", side + 0.22f * sin(t * 3f + own) * (1f - near * 0.5f), 0f, there, 1.05f, stride = 0.13f * sin(t * 16f + own), sway = 0.10f + 0.24f * near * abs(sin(t * 8f)), road = o.road)
                    4 -> TrailWorld.Item("jump4", side, 0.02f, nearer, 1.05f, yaw = 0.12f * sin(t * 4f + own), wing = 0.16f * sin(t * 15f + own), road = o.road)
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
                "duck$z", side + 0.12f * sin(t * 2.4f + own), 1.55f + 0.10f * sin(t * 3f + own), there + ahead * FLIES, 1.08f,
                yaw = if (z == 8) t * 2f else 0f, wing = if (z == 8) 0f else 0.42f * sin(t * (if (z == 7) 15f else 9f) + own), sway = 0.22f * sin(t * 6f + own),
                halo = when (z) { 3 -> 0x58F0D0; 8 -> 0xFFE36A; else -> null }, haloSize = 1.4f, road = o.road, shadow = 0.8f,
            )
        }
        val thrown = o.thrownAtMs ?: return shown
        // Comes straight from the boss, in one high arc and a few short hops.
        val left = ((o.arrivesAtMs - trail.courseMs).toFloat() / (o.arrivesAtMs - thrown)).coerceIn(0f, 1f)
        val from = o.launchSide
        val air = ((left - 0.45f) / 0.55f).coerceIn(0f, 1f)
        return shown.moved(
            side = shown.side + (from * TrailWorld.LANE - shown.side) * air, at = distance + BOSS_METRES * left,
            height = shown.height + 14f * air * (1f - air) + 1.6f * air + if (air == 0f && o.kind == TrailObstacleKind.LOG) TrailMotion.bounce((.45f-left) * (o.arrivesAtMs-thrown) / 1000f, 0f, 3.5f, settings.runnerGravity, .43f) else 0f,
            spin = if (o.kind == TrailObstacleKind.VINE) 0f else shown.spin - air * 7f,
        )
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
            // The animal sees help coming and jumps for joy in its bubble.
            TrailTrackItemKind.FRIEND -> TrailWorld.Item(
                FRIENDS[((item.arrivesAtMs / 7L) % FRIENDS.size).toInt()], side, 0.35f + 0.1f * sin(t * 2.6f) + 0.16f * near * abs(sin(t * 9f)), at, 1f,
                yaw = 0.35f * sin(t * 1.8f), sway = 0.10f + 0.26f * near * sin(t * 12f), halo = 0x9FE8FF, haloSize = 1.05f, road = item.road, bubble = true,
            )
            TrailTrackItemKind.THROW -> {
                val kind = item.throwable ?: TrailThrow.BALL
                // A bomb stands on its feet; the others are measured from their middle.
                val middle = if (kind == TrailThrow.BOMB) 0.6f else 0f
                TrailWorld.Item(
                    kind.mesh, side, 1.05f - middle + 0.12f * sin(t * 3f), at, if (kind == TrailThrow.ROCKET) 0.8f else 1f, yaw = t * 1.6f,
                    halo = kind.accentColor.toLong() and 0xFFFFFF, haloSize = 1.15f, road = item.road, bubble = true, middle = middle,
                )
            }
            TrailTrackItemKind.ORB -> TrailWorld.Item("orb", side, 1f + 0.12f * sin(t * 5f), at, 1.1f + 0.08f * sin(t * 11f), yaw = t * 2f, spin = t * 1.3f, halo = 0xFFD23C, haloSize = 2f, road = item.road)
        }
    }

    /** The boss runs or flies ahead and looks back at the runner. */
    private fun showBoss(items: ArrayList<TrailWorld.Item>) {
        val boss = trail.boss ?: return
        val stage = stage ?: return
        val falling = if (boss.left > 0) 0f else 1f - boss.downMs / BOSS_FALL_MS
        if (falling >= 1f) return
        val z = stage.zone.sceneryNumber
        val t = trail.elapsedMs / 1000f
        val look = BOSSES[z - 1]
        val hurt = boss.hurtMs / 900f
        val coming = kotlin.math.exp(-boss.shownMs / 650f)
        val at = distance + BOSS_METRES + 90f * coming + 26f * falling
        val side = boss.side * TrailWorld.LANE + 0.5f * sin(t * 1.7f) + hurt * 0.7f * sin(t * 45f)
        val wind = if (boss.windingUp) 1f else 0f
        val base = if (look.flies) 2.5f + 0.45f * sin(t * 2.3f) else abs(sin(t * 5.2f)) * 0.5f
        val height = base + falling * 14f * (1f - falling * 1.5f) + 1.2f * wind
        items += TrailWorld.Item(
            look.mesh, side, height, at, look.size * (1f - falling * 0.6f), yaw = if (z == 8) t * 1.4f else 0.2f * sin(t * 1.3f), spin = falling * 11f - 0.35f * wind, glow = hurt * 0.8f,
            halo = 0xFF4A3CL.takeIf { boss.windingUp }, haloSize = look.size * 1.5f, wing = (0.40f + 0.25f * wind) * sin(t * (7f + 6f * wind)),
            stride = 0.13f * sin(t * 18f), sway = 0.10f + 0.25f * wind + 0.12f * sin(t * 4f), stretch = 0.12f * wind + 0.10f * hurt * sin(t * 40f), shadow = 1.3f,
        )
        if (look.mesh == "dragon") for (i in 1..12) items += TrailWorld.Item(
            "dragonbody", side + (1.6f + 0.18f * i) * sin(t * 2.6f - i * 0.42f) - 1.6f * sin(t * 2.6f), height + 0.35f * i * 0.5f + 0.7f * sin(t * 2f - i * 0.5f), at + 1.4f + i * 1.7f,
            look.size * 0.9f * (1f - i / 16f) * (1f - falling * 0.6f), glow = hurt * 0.8f, shadow = 0.7f,
        )
    }

    /** This runner as the camera [metresAhead] of them on [road] sees them. */
    private fun shown(behind: Float = 0f, side: Float = this.side, highlighted: Boolean = false): TrailWorld.RunnerView {
        val r = runner
        val expiring = !r.shieldActive && r.turboSmashMs in 1L..400L && (r.turboSmashMs / 75L) % 2L == 0L
        val onFoot = !airborne && !r.ducking && tumble == null && landingMs == 0L && trail.currentZone != TrailZone.COPPER_MINE
        val strideWave = if (onFoot) sin(stridePhase * 2f * PI.toFloat()) * style else 0f
        val lift = if (character == TrailCharacter.PIP || character == TrailCharacter.LUMI)
            (-strideWave).coerceAtLeast(0f) else abs(strideWave)
        return TrailWorld.RunnerView(
            character, trail.road, side, behind, hop + lift * character.bound, airborne = airborne, ducking = r.ducking, landing = landingMs > 0L, boosting = boosting, stride = stridePhase, bank = r.bankAngle + character.lean * strideWave,
            shield = if (!r.hasProtectiveBubble || expiring) null else if (r.shieldActive) 0xA855F7L else 0x38BDF8L,
            blink = computer != null && r.invulnerableMs > 0L && r.knockedMs == 0L && r.stumbleMs == 0L && (r.invulnerableMs / 80L) % 2L == 1L, accent = accent and 0xFFFFFF, spin = spin, slot = slot,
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
        showBoss(items)
        items += thrown
        for (p in passed) {
            val t = p.ageMs / 1000f
            items += p.item.moved(
                p.side, p.height, p.at, spin = p.spin,
                wing = if (p.fate == Fate.FREED) 0.5f * sin(t * 22f) else p.item.wing,
                stretch = if (p.fate == Fate.BOUNCES) 0.7f * sin(t * 32f) * kotlin.math.exp(-t * 5f) else p.item.stretch,
            )
        }
        val pace = ((trail.courseRate - 1f) / 0.6f).coerceIn(0f, 1f)
        frame = world.frame(
            distance, trail.elapsedMs, pace, items, views, sparks, fx.shakeOffset(), trail.road,
            lane = runner.lane.side, aim = trail.aim, finishAt = trail.finishAt?.let(::metres), wide = wide, high = high,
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
                sparkle(if (flip == null) 7 else 3, 0xFFC43A, 3.4f)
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
                fx.flash(0xFFFACC15.toInt(), 70, 170L)
                shake(10f, 200L)
                announce(tr("ZAP BLAST! +3", "انفجار رعد! +۳"), middle, 305f, 0xFFFACC15.toInt(), 54f, 1000L)
            }
            TrailEventType.SMASH -> {
                cue(SoundFx.Sfx.SMASH)
                shake(10f, 220L)
                say(tr("SMASH! +2", "درهم کوبید! +۲"), 0xFF38BDF8.toInt(), 48f)
            }
            TrailEventType.SHIELD_BLOCK -> {
                cue(SoundFx.Sfx.SHIELD)
                sparkle(26, 0xC084FC, 7f)
                say(tr("SHIELD SAVED!", "سپر نجاتت داد!"), 0xFFD8B4FE.toInt(), 48f)
                return false
            }
            TrailEventType.ZONE_CHANGE -> {
                cue(SoundFx.Sfx.UNLOCK)
                zoneShownMs = ZONE_TITLE_MS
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
            TrailEventType.FRIEND_FREED -> {
                cue(SoundFx.Sfx.GEM_CHIME)
                say(tr("FREE!", "آزاد شد!"), 0xFFBDF4FF.toInt(), 52f)
            }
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
            TrailEventType.BOSS_APPEARS -> {
                cue(SoundFx.Sfx.ROAR)
                shake(14f, 500L)
                announce(tr("HERE COMES THE BOSS!", "غول آمد!"), middle, 330f, 0xFFFF8A7A.toInt(), 80f, 1_700L)
                return false
            }
            TrailEventType.BOSS_HURT -> {
                cue(SoundFx.Sfx.PERFECT)
                shots += Shot(Fate.SHOT.lifeMs) {
                    bang(ev.throwable ?: TrailThrow.ROCKET)
                    sparks.burst(46, ev.lane.side, 2.4f, distance + BOSS_METRES, 0xFFE27A, 11f, 0.42f, 800f, along = speed)
                    shake(10f, 260L)
                }
            }
            TrailEventType.BOSS_DOWN -> {
                cue(SoundFx.Sfx.STAR_AWARD)
                shots += Shot(Fate.SHOT.lifeMs) {
                    bang(TrailThrow.BOMB)
                    fire(ev.lane.side, 2.4f, distance + BOSS_METRES)
                    shake(22f, 650L)
                }
                fx.flash(Color.WHITE, 110, 320L)
                fx.confettiShower(count = 60)
                announce(tr("YOU BEAT THE BOSS!", "غول را شکست دادی!"), middle, 330f, 0xFFFFE066.toInt(), 84f, 2_000L)
            }
            TrailEventType.THROW_PICKUP -> {
                cue(SoundFx.Sfx.SPARKLE)
                val kind = ev.throwable ?: return false
                throwPickups++
                sparkle(22, kind.accentColor.toLong() and 0xFFFFFF)
                say(tr("GOT A ${kind.label}!", "${kind.label} گرفتی!"), kind.accentColor, 52f)
                return false
            }
            TrailEventType.THROWN -> {
                cue(SoundFx.Sfx.KICK)
                val kind = ev.throwable ?: return false
                if (kind == TrailThrow.ROCKET) cue(SoundFx.Sfx.ROCKET_FLY)
                kickMs = KICK_SHOWN_MS
                sparks.burst(24, x, 0.6f, at + 0.6f, kind.accentColor.toLong() and 0xFFFFFF, 7f, 0.2f, 420f, along = speed * 1.3f)
                if (ev.friend == TrailDashLogic.BOSS) {
                    val item = TrailWorld.Item(kind.mesh, x, 0.8f, at + 1f, 1.1f, yaw = PI.toFloat(), halo = 0xFFD23C, haloSize = 1.6f, road = trail.road)
                    passed += Passed(item, 0f, 5f, speed + BOSS_METRES * 1000f / Fate.SHOT.lifeMs, Fate.SHOT)
                }
                return false
            }
            TrailEventType.INCOMING -> {
                cue(SoundFx.Sfx.WARNING)
                val kind = ev.throwable ?: return false
                if (kind == TrailThrow.BOMB) cue(SoundFx.Sfx.BOMB_FALL)
                announce("${racerTag(ev.friend)}: ${kind.label}!", middle, 300f, 0xFFFF8A7A.toInt(), 54f, 1_100L)
                return false
            }
            TrailEventType.DODGED -> {
                if (ev.points == 0) return false
                cue(SoundFx.Sfx.COMBO_UP)
                sparkle(18, 0x7CF5A0, 6f)
                say(tr("DODGED! +${ev.points}", "جاخالی دادی! +${ev.points}"), 0xFF7CF5A0.toInt(), 54f)
            }
            TrailEventType.FRIEND_HIT -> {
                cue(SoundFx.Sfx.PERFECT)
                if (ev.throwable != TrailThrow.BALL) shake(8f, 240L)
                announce(tr("YOU HIT ${racerTag(ev.friend)}! +${ev.points}", "زدی به ${racerTag(ev.friend)}! +${ev.points}"), middle, 300f, 0xFFFFE066.toInt(), 58f, 1_200L)
            }
            TrailEventType.KNOCKED -> {
                when (ev.throwable) {
                    TrailThrow.BOMB -> shake(28f, 600L)
                    TrailThrow.ROCKET -> shake(22f, 440L)
                    else -> shake(12f, 260L)
                }
                fx.flash(0xFFFFB03A.toInt(), 80, 200L)
                loseCoins(ev.ringsLost, x, y, at)
                say(if (ev.ringsLost > 0) tr("BONK! -${ev.ringsLost} COINS", "افتادی! -${ev.ringsLost} سکه") else tr("BONK!", "افتادی!"), 0xFFFFB86B.toInt(), 56f)
                return false
            }
            TrailEventType.HIT -> {
                cue(SoundFx.Sfx.CRASH)
                shake(16f, 280L)
                fx.flash(0xFFEF4444.toInt(), 75, 190L)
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
            if (thrown.flown < 1f) continue
            val item = show(thrown)
            val at = now.project(item.side, 2.75f, item.at - distance + runnerNode, item.road) ?: continue
            // What to do is for the first few of each kind; that something comes is always worth a sign.
            val label = if (hints.show("trail-throw-${thrown.kind}", thrown)) thrown.kind.escape.cue else "!"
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
            val text = if (section.kind == TrailSpecial.HIGH_ROAD) tr("↑ JUMP", "↑ بپر") else kind.labelIn(trail.currentZone)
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
        for (i in 60 downTo 5) quad(0f, 3.5f, i * 2f, i * 2f + 2.1f, if ((i + (distance / 2f).toInt()) % 2 == 0) 0xFF46536E.toInt() else 0xFF303A52.toInt())
        fun mark(side: Float, height: Float, at: Float, size: Float, color: Int) {
            val p = now.project(side, height, at - distance + runnerNode) ?: return
            paint.color = color
            canvas.drawRoundRect(p[0] - size * p[2], p[1] - size * p[2], p[0] + size * p[2], p[1] + size * p[2], size * p[2] * 0.4f, size * p[2] * 0.4f, paint)
        }
        for (o in trail.obstacles.reversed()) if (trail.onPath(o.road, o.arrivesAtMs)) {
            for (lane in TrailLane.entries) if (o.blocks(lane)) when (o.kind) {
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
        val mission = stage?.mission
        if (score.alone) {
            // What the act asks for, big and top left. Elsewhere the coins.
            val coins = when (mission) {
                null -> AppLocale.num(runner.rings)
                TrailMission.BOSS -> AppLocale.num(runner.coinsCollected)
                else -> "${AppLocale.num(score.missionDone)}/${AppLocale.num(score.missionGoal)}"
            }
            drawMissionIcon(canvas, assets, mission, 72f, 58f, 32f, paint, bitmapPaint, rect)
            val reached = stage != null && mission != TrailMission.BOSS && score.missionDone >= score.missionGoal
            ArcadeArt.drawDisplayText(canvas, coins, 122f, 82f, 62f, if (reached) 0xFF7CF5A0.toInt() else 0xFFFFD84A.toInt(), Paint.Align.LEFT, outlineWidth = 7f)
            if (!crowded && runner.streak >= 3) {
                ArcadeArt.drawDisplayText(canvas, tr("${runner.streak}× COMBO", "${AppLocale.num(runner.streak)}× کمبو"), 150f + 36f * coins.length, 76f, 34f, if (runner.turboActive(true)) 0xFFFFD84A.toInt() else 0xFF7CF5A0.toInt(), Paint.Align.LEFT, outlineWidth = 5f)
            }
        } else drawPlayer(canvas, score)

        if (!crowded && zoneShownMs > 0L) {
            val alpha = (minOf(zoneShownMs, ZONE_TITLE_MS - zoneShownMs, 350L) / 350f * 255f).toInt().coerceIn(0, 255)
            val slide = (1f - alpha / 255f) * if (zoneShownMs > ZONE_TITLE_MS / 2) -240f else 240f
            ArcadeArt.drawDisplayText(canvas, stage?.title ?: trail.currentZone.title, middle + slide, 246f, 92f, ColorUtils.setAlphaComponent(Color.WHITE, alpha), outlineWidth = 9f)
            if (stage != null) ArcadeArt.drawDisplayText(canvas, stage.missionText(score.missionGoal), middle - slide, 330f, 56f, ColorUtils.setAlphaComponent(0xFFFFE066.toInt(), alpha), outlineWidth = 7f)
        }
        if (!crowded && score.lastSeconds) {
            val pulse = (190 + 65 * sin(trail.elapsedMs / 160.0)).toInt()
            ArcadeArt.drawDisplayText(canvas, tr("FINAL SPRINT!", "شتاب آخر!"), middle, if (score.alone) 160f else 236f, 36f, ColorUtils.setAlphaComponent(0xFFFFB4C0.toInt(), pulse), outlineWidth = 5f)
        }

        // Speed at the bottom.
        val right = if (score.alone || score.onRight) wide - 44f else 356f
        val low = high - 32f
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

    /** Who this is, with their points, hearts, coins and place in the race. */
    private fun drawPlayer(canvas: Canvas, score: TrailScore) {
        val edge = if (score.onRight) wide - 40f else 40f
        val inward = if (score.onRight) -1f else 1f
        val align = if (score.onRight) Paint.Align.RIGHT else Paint.Align.LEFT
        ArcadeArt.drawDisplayText(canvas, "${AppLocale.playerTag(slot)}  ${AppLocale.num(score.points)}", edge, 76f, 58f, accent.toInt(), align, outlineWidth = 7f)
        val hearts = score.hearts
        if (score.warmUpSeconds > 0) {
            ArcadeArt.drawOutlinedText(canvas, tr("Practice: ${score.warmUpSeconds}s", "تمرین: ${AppLocale.num(score.warmUpSeconds)} ث"), edge, 138f, 36f, 0xFFBAE6FD.toInt(), align, outlineWidth = 5f)
        } else if (hearts != null && score.heartLimit <= MOST_HEARTS) {
            for (i in 0 until score.heartLimit) ArcadeArt.drawHeart(
                canvas, edge + inward * (22f + i * 48f), 124f, 21f, if (i < hearts) 0xFFFF5C8A.toInt() else 0x66303A50, if (i < hearts) 0xFFFFD6E3.toInt() else 0x88788498.toInt(),
            )
        } else if (hearts != null) ArcadeArt.drawDisplayText(canvas, "$hearts♥", edge, 142f, 44f, 0xFFFF5C8A.toInt(), align, outlineWidth = 6f)
        assets.propCoin?.let {
            val x = edge + inward * 24f
            rect.set(x - 24f, 162f, x + 24f, 210f)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        }
        ArcadeArt.drawDisplayText(canvas, AppLocale.num(runner.coinsCollected), edge + inward * 60f, 202f, 44f, 0xFFFFD84A.toInt(), align, outlineWidth = 6f)
        if (score.rank > 0 && running) ArcadeArt.drawDisplayText(canvas, placeName(score.rank), edge, 268f, 48f, if (score.rank == 1) 0xFFFFD84A.toInt() else Color.WHITE, align, outlineWidth = 6f)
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
        val r = (if (crowded) 57f else 78f) * if (ready) 1f + 0.06f * sin(trail.elapsedMs / 110f) else 0.86f
        // Bright, or the dark bomb would vanish at night.
        paint.color = held.accentColor and 0xFFFFFF or (if (ready) 0xD9000000.toInt() else 0x66000000)
        canvas.drawCircle(cx, cy, r, paint)
        ArcadeArt.drawArcRing(canvas, cx, cy, r, 9f, 1f, 0x55FFFFFF, 0xFFFFFFFF.toInt())
        assets.icon(held)?.let {
            rect.set(cx - r * 0.78f, cy - r * 0.78f, cx + r * 0.78f, cy + r * 0.78f)
            bitmapPaint.alpha = if (ready) 255 else 130
            canvas.drawBitmap(it, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        }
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
            !crowded && hints.show("trail-kick", throwPickups + runner.throwsMade) -> tr("KICK!", "لگد بزن!")
            else -> return
        }
        ArcadeArt.drawDisplayText(canvas, text, if (onRight) cx - 96f else cx + 96f, cy + 14f, if (byHand) 32f else 46f, held.accentColor, if (onRight) Paint.Align.RIGHT else Paint.Align.LEFT, outlineWidth = 6f)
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
        private const val BLOWN_METRES = 3.6f
        private const val BACK_FLIGHT = 0.5f
        private const val KICK_SHOWN_MS = 340L
        private const val MAGNET_METRES = 16f
        private const val ZONE_TITLE_MS = 2_600L
        private const val DUST = 0xE8DCC4L
        /** How much farther away than its place on the road a rolling or flying obstacle still is, per metre. */
        private const val ROLLS = 0.35f
        private const val FLIES = 0.25f
        private const val BOSS_METRES = 26f
        /** How far away other runners are still drawn. */
        private const val SEEN_AHEAD = 120f
        private const val SEEN_BEHIND = 2.4f
        private const val RUNNER_WIDTH = 1.15f
        /** More hearts than this are written as a number. */
        private const val MOST_HEARTS = 8
        private const val BOSS_FALL_MS = TrailDashLogic.BOSS_FALL_MS.toFloat()
        private val FRIENDS = listOf("bunny", "chick", "penguin")
        /** Coins, turbo, cave, sky. */
        private val ROAD_COLORS = longArrayOf(0xFFD84A, 0x5CEBFF, 0xC9A5FF, 0xFFFFFF)

        private class BossLook(val mesh: String, val size: Float, val flies: Boolean)

        private val BOSSES = listOf(
            BossLook("jump1", 3.0f, false), BossLook("duck2", 3.4f, true), BossLook("duck3", 3.6f, true), BossLook("penguin", 2.9f, false),
            BossLook("duck5", 3.6f, true), BossLook("dragon", 2.1f, true), BossLook("duck7", 3.6f, true), BossLook("duck8", 3.0f, true),
            BossLook("tide_crab", 1.65f, false),
        )

        /** How much smaller than on the whole screen the instruments are on a part of it. A quarter has them as big as a half, so a child can read them from the play spot. */
        fun scaleFor(width: Float, height: Float) = minOf(1f, width / 1_440f, height / 810f).coerceAtLeast(0.2f)

        fun placeName(rank: Int) = when (rank) {
            1 -> tr("1st", "اول")
            2 -> tr("2nd", "دوم")
            3 -> tr("3rd", "سوم")
            4 -> tr("4th", "چهارم")
            else -> tr("${rank}th", "رتبهٔ ${AppLocale.num(rank)}")
        }

        /** A coin, a jet boost icon for flight stages, or an animal's heart where animals are counted. */
        fun drawMissionIcon(canvas: Canvas, assets: TrailDashAssets, mission: TrailMission?, x: Float, y: Float, half: Float, paint: Paint, bitmapPaint: Paint, rect: RectF) {
            if (mission == TrailMission.FRIENDS) {
                paint.color = 0x99BDF4FF.toInt()
                canvas.drawCircle(x, y, half * 1.06f, paint)
                ArcadeArt.drawHeart(canvas, x, y + 2f, half * 0.56f, 0xFFFF7FA8.toInt(), Color.WHITE)
            } else if (mission == TrailMission.FLIGHT) {
                paint.color = 0xCC35E6FF.toInt()
                canvas.drawCircle(x, y, half * 1.04f, paint)
                ArcadeArt.drawStar(canvas, x, y, half * 0.72f, half * 0.34f, Color.WHITE)
            } else assets.propCoin?.let {
                rect.set(x - half, y - half, x + half, y + half)
                canvas.drawBitmap(it, null, rect, bitmapPaint)
            }
        }
    }
}
