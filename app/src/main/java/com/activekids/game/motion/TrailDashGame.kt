package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.HeartRecoveryGame
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * Runs the course and tells the world what to show. [TrailSurface] draws [frame] in 3D behind the window;
 * this class only draws the instruments, labels and messages on top of it.
 */
internal class TrailDashGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    private val leadCharacter: TrailCharacter = TrailCharacter.DASH,
    /** The act to play. Null runs the first three levels in one short round, for tests and debugging. */
    private val start: TrailStart? = TrailStart(TrailStage.FIRST),
    roundDurationMs: Long = start?.playMs(settings) ?: (settings.roundSeconds * 1000L),
) : TimedMotionGame(settings.copy(maxPlayers = settings.maxPlayers.coerceAtMost(2)), sound, roundDurationMs), HeartRecoveryGame {
    override val kind = GameKind.TRAIL_DASH
    override val scoreSound = SoundFx.Sfx.CLEAR
    override val countdownCaption
        get() = if (stage == null) tr(
            "Step to steer. Jump low barriers and duck high ones.",
            "برای تغییر مسیر قدم بردار. از روی موانع کوتاه بپر و زیر موانع بلند خم شو.",
        ) else "${stage.title}  ·  $missionText"
    override val showPlayerScorePills = false

    /** During play the world fills the screen at full strength. The camera returns whenever the round waits for a player. */
    override val firstPersonRideActive get() = hasStartedPlay && trail.runners.any { !it.eliminated && (missingMs[it.slot] ?: Long.MAX_VALUE) < TRACKING_GRACE_MS }

    private val jumpDurationMs = (settings.runnerJumpSeconds * 1000f).toLong()
    private val powerUpPickups = IntArray(2)
    private val lastHeldPowerUp = arrayOfNulls<TrailPowerUp>(2)
    private val assets = TrailDashAssets.load(context)
    private val metresPerMs = settings.runnerSpeedKmh / 3_600f
    val stage: TrailStage? = start?.stage
    /** Coins, animals or hits this act asks for. */
    val missionGoal = stage?.goal(settings, settings.difficultyFor(GameKind.TRAIL_DASH.name), TrailStage.actSeconds(settings)) ?: 0
    private val missionText get() = stage?.let { if (it.mission == TrailMission.BOSS) it.mission.title else "${it.mission.title}: ${AppLocale.num(missionGoal)}" }.orEmpty()
    private val actMs = TrailStage.actSeconds(settings) * 1000L
    private val startMs = if (start?.checkpoint == true) actMs / 2 else 0L
    private val seed = Random.nextInt()
    private val plan = (settings.runnerSpecialSeconds * 1000f * metresPerMs).let { every ->
        TrailPlan(
            seed, metresPerMs,
            first = (startMs + settings.runnerApproachSeconds * 1000f) * metresPerMs + every * 0.8f,
            // Behind the checkpoint of the last act only the boss is left.
            every = if (startMs > 0L && stage?.mission == TrailMission.BOSS) 0f else every,
            branch = settings.runnerBranchSeconds * 1000f * metresPerMs,
        )
    }
    private val trail = TrailDashLogic(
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
        actMs = actMs,
        startMs = startMs,
        doneBefore = start?.done ?: 0,
        duckFraction = settings.runnerDuckPercent / 100f,
        motionTuning = settings.bodyMotionTuning,
        speedGain = settings.runnerSpeedGainPercent / 100f,
        plan = plan,
        nearMissMs = settings.runnerNearMissMs.toLong(),
        turboCharge = settings.runnerTurboCharge,
        friendEveryMs = settings.runnerFriendSeconds * 1000L,
        bossHits = settings.runnerBossHits,
    )
    private val world = TrailWorld(TrailCourse(Random(seed), plan), seed)
    private val sparks = TrailSparks(Random.Default)

    /** The newest picture of the world, for every display to draw. Null until the round starts. */
    var frame: TrailFrame? = null
        private set

    /** Where to go on after a round that was not won: the checkpoint if it was reached, or the start of the act. */
    val again: TrailStart?
        get() = stage?.let { if (trail.checkpointPassed) TrailStart(it, checkpoint = true, done = trail.doneAtCheckpoint) else TrailStart(it) }
    val bossBeaten get() = trail.boss?.let { it.left == 0 && it.downMs == 0L } == true

    override val objective get() = trail.missionDone.takeIf { stage != null }

    override fun updateHeartEligibility(eligible: Set<Int>) {
        trail.runnersMissingHearts = eligible
    }

    override val mistakes get() = trail.runners.sumOf { it.collisions }
    override val playerMistakes get() = trail.runners.associate { it.slot to it.collisions }
    override val streak get() = trail.runners.filterNot { it.eliminated }.maxOfOrNull { it.streak } ?: 0
    override val wave get() = trail.wave
    override val feverActive get() = trail.runners.any { !it.eliminated && (it.boostMs > 0L || it.turboActive(true)) }
    override val showWavePill = false
    override val feverPillLabel: String? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    private val runStrideMs = settings.runnerStrideSeconds * 1000f
    private val stridePhase = FloatArray(2)
    private val spin = FloatArray(2)
    private val landingMs = LongArray(2)
    private val dustMs = LongArray(2)
    private val wasAirborne = BooleanArray(2)
    private val wasBoosting = BooleanArray(2)
    private val prevJump = FloatArray(2) { 1f }
    private val prevLane = arrayOf(TrailLane.CENTER, TrailLane.CENTER)
    private var zoneShownMs = 0L

    /** Things the runners have reached. They fly off when hit, or stay on the road behind them. */
    private class Passed(
        val item: TrailWorld.Item, val vx: Float = 0f, var vy: Float = 0f, val vs: Float = 0f, val fate: Fate = if (vs == 0f) Fate.STAYS else Fate.FLUNG,
    ) {
        var side = item.side
        var height = item.height
        var at = item.at
        var spin = item.spin
        var ageMs = 0L
    }

    private enum class Fate(val lifeMs: Long, val gravity: Float) {
        STAYS(1_400L, 0f),
        FLUNG(1_400L, 16f),
        /** Flies up and away, flapping. */
        FREED(2_600L, -3f),
        /** Springs back after it threw a runner. */
        BOUNCES(1_400L, 0f),
        /** On its way to the boss. */
        SHOT(420L, 0f),
    }

    private val passed = ArrayDeque<Passed>()

    private var hasStartedPlay = false
    private val lastPoses = LinkedHashMap<Int, MotionPose>(2)
    private val missingMs = LinkedHashMap<Int, Long>(2)
    private val effectivePoses = LinkedHashMap<Int, MotionPose>(2)

    internal val activeObstacles: Iterable<TrailObstacle> get() = trail.obstacles
    internal val activeCoins: Iterable<TrailCoin> get() = trail.coins
    internal val activeTrackItems: Iterable<TrailTrackItem> get() = trail.trackItems
    internal fun currentLane(slot: Int = 0): TrailLane = trail.runner(slot)?.lane ?: trail.lane
    internal fun heldPowerUp(slot: Int = 0): TrailPowerUp? = trail.runner(slot)?.heldPowerUp
    internal fun debugObstacleProgress(o: TrailObstacle) = trail.progress(o)
    internal fun debugItemProgress(i: TrailTrackItem) = trail.itemProgress(i)
    internal fun debugOnPath(road: TrailRoad, arrivesAtMs: Long) = trail.onPath(road, arrivesAtMs)
    /** The fork that comes within the next steps, and the metres to it. */
    internal val debugFork get() = trail.aim?.first?.let { it to it.start - distance }?.takeIf { it.second < 45f }
    internal fun debugJumpZone(zone: Int) {
        trail.debugSetZone(zone)
        passed.clear()
        world.start(trail.currentZone, light, distance)
    }

    /** Every half of an act has its own light. */
    private val light get() = lightAfter(trail.checkpointPassed)
    private fun lightAfter(checkpoint: Boolean): TrailLook.Light = when {
        stage == null -> TrailLook.Light.DAY
        stage.mission == TrailMission.BOSS && checkpoint -> TrailLook.Light.STORM
        else -> TrailLook.Light.entries[(stage.act - 1 + if (checkpoint) 1 else 0).coerceAtMost(2)]
    }

    private val distance get() = (trail.course * metresPerMs).toFloat()
    private fun metres(courseMs: Long) = courseMs * metresPerMs
    private val TrailLane.side get() = (ordinal - TrailLane.CENTER.ordinal) * TrailWorld.LANE
    private fun accent(slot: Int) = leadCharacter.forRunner(slot).accent
    private fun hop(r: TrailRunner): Float = r.jumpProgress(trail.elapsedMs).let {
        if (it >= 1f) 0f else if (r.sprung) TrailDashLogic.SPRING_METRES * 4f * it * (1f - it) else jumpArc(it) * HOP_METRES
    }
    private fun airborne(r: TrailRunner) = r.jumpProgress(trail.elapsedMs) < 1f || trail.flying
    private fun boosting(r: TrailRunner) = r.boostMs > 0L || r.turboActive(true)

    /** Two runners in one lane stand side by side, and the one behind in the race runs behind. */
    private fun side(r: TrailRunner): Float {
        val other = trail.runners.firstOrNull { it !== r && !it.eliminated } ?: return r.visualLaneOffset * TrailWorld.LANE
        val crowd = (1f - abs(other.visualLaneOffset - r.visualLaneOffset) / 0.5f).coerceIn(0f, 1f)
        return r.visualLaneOffset * TrailWorld.LANE + crowd * if (r.slot < other.slot) -0.55f else 0.55f
    }

    private fun behind(r: TrailRunner): Float {
        val lead = trail.runners.filterNot { it.eliminated }.maxOfOrNull { it.distanceMeters } ?: return 0f
        return (lead - r.distanceMeters).coerceIn(0f, 55f) / 55f * 2.6f
    }

    /** Where to write a message about a runner. */
    private fun spot(r: TrailRunner?, height: Float): Pair<Float, Float> {
        val at = r?.let { frame?.project(side(it), hop(it) + height, runnerNode - behind(it)) }
        return if (at == null) CENTER to 640f else at[0].coerceIn(260f, 1660f) to at[1].coerceIn(220f, 900f)
    }

    /** The runners' distance from the first node of the picture's road. */
    private val runnerNode get() = frame?.view?.get(16) ?: 0f

    private fun say(text: String, r: TrailRunner?, color: Int, size: Float = 46f, durationMs: Long = 850L) {
        val (x, y) = spot(r, 3f)
        announce(text, x, y, color, size, durationMs)
    }

    /** Until when each line of the screen is taken by a message. */
    private val lines = LongArray(10)

    /** Writes a message on the first free line from [y] down, where it stays. While two lines are taken, small ones are left out. */
    private fun announce(text: String, x: Float, y: Float, color: Int, size: Float, durationMs: Long) {
        val now = trail.elapsedMs
        val tall = if (size > 60f) 2 else 1
        if (tall == 1 && lines.count { it > now } >= 2) return
        val last = lines.size - tall
        val wanted = ((y - FIRST_LINE) / LINE).roundToInt().coerceIn(0, last)
        val line = (wanted..last).firstOrNull { first -> (first until first + tall).all { lines[it] <= now } } ?: wanted
        for (i in line until line + tall) lines[i] = now + durationMs
        fx.popup(text, x, FIRST_LINE + line * LINE, color, size, durationMs, rise = 0f)
    }

    override fun onPlayersEliminated(newlyEliminated: Set<Int>) {
        for (slot in newlyEliminated) {
            val r = trail.runner(slot) ?: continue
            fx.shake(14f, 240L)
            sparks.burst(30, side(r), 0.9f, distance - behind(r), accent(slot), 7f, 0.22f, 800f, along = 8f)
            say(tr("${AppLocale.playerTag(slot)} OUT OF HEARTS!", "${AppLocale.playerTag(slot)} قلب‌هاش تموم شد!"), r, 0xFFFCA5A5.toInt(), durationMs = 1200L)
        }
        trail.setEliminated(eliminatedSlots)
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!hasStartedPlay) {
            if (poses.isEmpty()) return false
            for ((slot, pose) in poses) {
                lastPoses[slot] = pose
                missingMs[slot] = 0L
                trail.calibrate(slot, pose)
            }
            val toDrop = trail.runners.filter { it.slot !in poses }.map { it.slot }
            for (slot in toDrop) {
                val m = (missingMs[slot] ?: 0L) + dtMs
                missingMs[slot] = m
                if (m > 1200L) {
                    trail.removeRunner(slot)
                    lastPoses.remove(slot)
                    missingMs.remove(slot)
                }
            }
            return true
        }

        val activePoses = poses.filterKeys { it !in eliminatedSlots }
        for ((slot, pose) in activePoses) {
            lastPoses[slot] = pose
            missingMs[slot] = 0L
            if (!trail.hasRunner(slot)) {
                trail.calibrate(slot, pose)
            }
        }
        val currentRunners = trail.runners.toList()
        val activeRunnerCount = currentRunners.count { !it.eliminated }
        for (r in currentRunners) {
            if (r.eliminated || r.slot in activePoses) continue
            val m = (missingMs[r.slot] ?: 0L) + dtMs
            missingMs[r.slot] = m
            if (activeRunnerCount >= 2 && activePoses.isNotEmpty() && m >= PLAYER_DROP_MS) {
                trail.removeRunner(r.slot)
                lastPoses.remove(r.slot)
                missingMs.remove(r.slot)
            }
        }
        return trail.runners.any { r ->
            !r.eliminated && (r.slot in activePoses || (missingMs[r.slot] ?: Long.MAX_VALUE) < TRACKING_GRACE_MS)
        } || activePoses.isNotEmpty()
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        if (!hasStartedPlay) {
            hasStartedPlay = true
            zoneShownMs = ZONE_TITLE_MS
            world.start(trail.currentZone, light, distance)
        }
        effectivePoses.clear()
        for ((slot, pose) in poses) {
            if (slot !in eliminatedSlots) effectivePoses[slot] = pose
        }
        for (r in trail.runners) {
            if (!r.eliminated && r.slot !in effectivePoses && (missingMs[r.slot] ?: Long.MAX_VALUE) < TRACKING_GRACE_MS) {
                lastPoses[r.slot]?.let { effectivePoses[r.slot] = it }
            }
        }
        if (effectivePoses.isEmpty()) return false

        for (r in trail.runners) {
            if (r.eliminated) continue
            prevJump[r.slot] = r.jumpProgress(trail.elapsedMs)
            prevLane[r.slot] = r.lane
        }
        sparks.road = trail.road
        val obstaclesBefore = trail.obstacles.toList()
        val coinsBefore = trail.coins.toList()
        val itemsBefore = trail.trackItems.toList()

        val gainedBySlot = trail.advancePlayers(dtMs, effectivePoses)
        for ((slot, pts) in gainedBySlot) {
            if (slot in scores.indices) scores[slot] += pts
        }
        leaveBehind(obstaclesBefore, coinsBefore, itemsBefore)
        for (r in trail.runners) if (!r.eliminated) moveRunner(r, dtMs)

        sparks.update(dtMs)
        zoneShownMs = (zoneShownMs - dtMs).coerceAtLeast(0L)
        val each = passed.iterator()
        val sec = dtMs / 1000f
        while (each.hasNext()) {
            val p = each.next()
            p.ageMs += dtMs
            if (p.ageMs > p.fate.lifeMs) {
                each.remove()
                continue
            }
            p.vy -= p.fate.gravity * sec
            p.side += p.vx * sec
            p.height += p.vy * sec
            p.at += p.vs * sec
            if (p.fate == Fate.FLUNG) p.spin += 9f * sec
        }

        var scoredObstacle = false
        for (ev in trail.events) scoredObstacle = tell(ev) || scoredObstacle
        picture(dtMs)
        return scoredObstacle
    }

    private fun moveRunner(r: TrailRunner, dtMs: Long) {
        val i = r.slot
        val jump = r.jumpProgress(trail.elapsedMs)
        val airborne = airborne(r)
        val boosting = boosting(r)
        val at = distance - behind(r)
        if (!airborne && !r.ducking) stridePhase[i] = (stridePhase[i] + dtMs * trail.courseRate / runStrideMs) % 1f
        spin[i] = if (airborne) spin[i] + dtMs * 0.024f else 0f
        if (wasAirborne[i] && !airborne) {
            landingMs[i] = (runStrideMs / 5).toLong()
            sparks.burst(9, side(r), 0.1f, at, DUST, 2.6f, 0.2f, 420f, along = speed * 0.55f, gravity = 3f)
        } else landingMs[i] = (landingMs[i] - dtMs).coerceAtLeast(0L)
        if (jump < prevJump[i]) {
            cue(SoundFx.Sfx.JUMP)
            sparks.burst(9, side(r), 0.15f, at, accent(i), 3.4f, 0.16f, 380f, along = speed * 0.5f)
        } else if (r.lane != prevLane[i]) {
            cue(SoundFx.Sfx.MOVE)
        }
        if (!wasBoosting[i] && boosting) sparks.burst(24, side(r), 0.8f, at, accent(i), 6.5f, 0.2f, 520f, along = speed * 0.6f)
        // Shoes throw up dust, a slide throws sparks.
        dustMs[i] += dtMs
        if (!airborne && dustMs[i] >= if (r.ducking) 22L else 95L) {
            dustMs[i] = 0L
            if (r.ducking) sparks.burst(2, side(r) + 0.2f, 0.12f, at, 0xFFC94A, 3.4f, 0.1f, 340f, along = speed * 0.45f)
            else sparks.burst(1, side(r), 0.08f, at - 0.4f, DUST, 1.1f, 0.13f, 360f, along = speed * 0.3f, gravity = 1f)
        }
        wasAirborne[i] = airborne
        wasBoosting[i] = boosting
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
                Passed(item, away * 7f, 8f, speed * 1.15f)
            } else Passed(item)
        }
        for (coin in coins.takeWhile { it.arrivesAtMs <= now }) {
            val taken = trail.onPath(coin.road, coin.arrivesAtMs) && (trail.events.any { it.type == TrailEventType.COIN && it.lane == coin.lane } ||
                trail.runners.any { it.magnetMs > 0L && !it.eliminated })
            if (!taken) passed += Passed(show(coin))
        }
        for (item in items.takeWhile { it.arrivesAtMs <= now }) {
            val shown = show(item)
            val taken = trail.onPath(item.road, item.arrivesAtMs) && trail.runners.any { it.lane == item.lane && !it.eliminated }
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

    private fun zoneAt(at: Float) = world.zoneAt(at).ordinal + 1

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
        val shown = when (o.kind) {
            TrailObstacleKind.LOG -> {
                val nearer = there + ahead * if (z in 4..6) ROLLS else 0f
                fun rolling(mesh: String, radius: Float, bounce: Float) = TrailWorld.Item(
                    mesh, side, radius + bounce * abs(sin(t * 5f + own)), nearer, spin = -ahead * (1f + ROLLS) * 0.45f / radius, road = o.road,
                )
                when (z) {
                    1 -> TrailWorld.Item("jump1", side + 0.22f * sin(t * 3f + own) * (1f - near * 0.5f), 0f, there, 1.05f, stride = 0.13f * sin(t * 16f + own), sway = 0.10f + 0.24f * near * abs(sin(t * 8f)), road = o.road)
                    4 -> TrailWorld.Item("jump4", side, 0.02f, nearer, 1.05f, yaw = 0.12f * sin(t * 4f + own), wing = 0.16f * sin(t * 15f + own), road = o.road)
                    5 -> rolling("jump5", 0.55f, 0.40f)
                    6 -> rolling("jump6", 0.50f, 0f)
                    7 -> TrailWorld.Item("jump7", side, 0f, there, 1.05f, glow = 0.12f + 0.12f * sin(t * 5f + own), halo = 0x9A6BFF, haloSize = 1.1f, road = o.road)
                    // Falls out of the sky and rolls on.
                    8 -> rolling("jump8", 0.5f, 0f).let { it.moved(height = it.height + ((ahead - 48f) * 0.55f).coerceAtLeast(0f)) }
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
        val from = trail.boss?.side ?: 0f
        val air = ((left - 0.45f) / 0.55f).coerceIn(0f, 1f)
        return shown.moved(
            side = shown.side + (from * TrailWorld.LANE - shown.side) * air, at = distance + BOSS_METRES * left,
            height = shown.height + 14f * air * (1f - air) + 1.6f * air + if (air == 0f && o.kind == TrailObstacleKind.LOG) 0.5f * abs(sin(left * 21f)) else 0f,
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
            TrailTrackItemKind.ORB -> TrailWorld.Item("orb", side, 1f + 0.12f * sin(t * 5f), at, 1.1f + 0.08f * sin(t * 11f), yaw = t * 2f, spin = t * 1.3f, halo = 0xFFD23C, haloSize = 2f, road = item.road)
        }
    }

    /** The boss runs or flies ahead and looks back at the runner. */
    private fun showBoss(items: ArrayList<TrailWorld.Item>) {
        val boss = trail.boss ?: return
        val stage = stage ?: return
        val falling = if (boss.left > 0) 0f else 1f - boss.downMs / BOSS_FALL_MS
        if (falling >= 1f) return
        val z = stage.zone.ordinal + 1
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

    private fun picture(dtMs: Long) {
        val active = trail.runners.filterNot { it.eliminated }
        val views = active.map { r ->
            val expiring = !r.shieldActive && r.turboSmashMs in 1L..400L && (r.turboSmashMs / 75L) % 2L == 0L
            TrailWorld.RunnerView(
                leadCharacter.forRunner(r.slot), trail.road, side(r), behind(r), hop(r), airborne = airborne(r),
                ducking = r.ducking, landing = landingMs[r.slot] > 0L, boosting = boosting(r), stride = stridePhase[r.slot], bank = r.bankAngle,
                shield = if (!r.hasProtectiveBubble || expiring) null else if (r.shieldActive) 0xA855F7L else 0x38BDF8L,
                blink = r.invulnerableMs > 0L && (r.invulnerableMs / 80L) % 2L == 1L, accent = accent(r.slot) and 0xFFFFFF, spin = spin[r.slot],
            )
        }
        world.advance(
            dtMs, distance, trail.currentZone, light, trail.checkpointAt?.let(::metres).takeIf { !trail.checkpointPassed }, lightAfter(true),
            trail.road, views, active.any(::boosting),
        )

        val items = ArrayList<TrailWorld.Item>(96)
        for (o in trail.obstacles) show(o)?.let(items::add)
        for (i in trail.trackItems) items += show(i)
        val magnet = active.firstOrNull { it.magnetMs > 0L }
        for (coin in trail.coins) {
            val item = show(coin)
            val pull = if (magnet == null || coin.road != trail.road) 0f else (1f - (item.at - distance) / MAGNET_METRES).coerceIn(0f, 1f).let { it * it }
            items += if (magnet == null || pull == 0f) item
            else item.moved(side = item.side + (side(magnet) - item.side) * pull, height = item.height + (hop(magnet) + 0.8f - item.height) * pull)
        }
        showBoss(items)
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
            lane = (active.minByOrNull { it.rank }?.lane ?: TrailLane.CENTER).side, aim = trail.aim, finishAt = trail.finishAt?.let(::metres),
        )
    }

    /** Shows and sounds what just happened. True when it was worth the score sound. */
    private fun tell(ev: TrailEvent): Boolean {
        val r = trail.runner(ev.slot)
        val x = r?.let(::side) ?: ev.lane.side
        val y = 0.9f + (r?.let(::hop) ?: 0f)
        val at = distance - (r?.let(::behind) ?: 0f)
        val who = if (trail.runners.size >= 2) "${AppLocale.playerTag(ev.slot)} " else ""
        fun sparkle(count: Int, color: Long, power: Float = 5f) = sparks.burst(count, x, y, at, color, power, 0.17f, 480f, along = speed * 0.75f)
        when (ev.type) {
            TrailEventType.COIN -> {
                cue(SoundFx.Sfx.COLLECT)
                sparkle(7, 0xFFC43A, 3.4f)
                return false
            }
            TrailEventType.STYLE_HOP -> {
                sparkle(12, 0x7DD3FC)
                say("$who${tr("SPIN JUMP +${ev.points}!", "پرش چرخشی +${ev.points}!")}", r, 0xFF7DD3FC.toInt())
            }
            TrailEventType.SLIDE_CLEAR -> {
                sparkle(12, 0xFFD23C)
                say("$who${tr("POWER SLIDE +${ev.points}!", "سُرخوردن قوی +${ev.points}!")}", r, 0xFFFDE047.toInt())
            }
            TrailEventType.BOOST_PAD -> {
                cue(SoundFx.Sfx.POWERUP)
                sparkle(26, 0x4BF4FF, 7f)
                say("$who${tr("DASH BOOST! +2", "سرعت توربو! +۲")}", r, 0xFF38BDF8.toInt(), 50f)
            }
            TrailEventType.HEART_PICKUP -> {
                cue(SoundFx.Sfx.POWERUP)
                sparkle(22, 0xFF4F7C)
                say("$who${tr("+1 HEART", "+۱ قلب")}", r, 0xFFFFB6CA.toInt(), 49f)
                return false
            }
            TrailEventType.POWERUP_PICKUP -> {
                cue(SoundFx.Sfx.SPARKLE)
                val pu = ev.powerUp
                sparkle(20, pu?.accentColor?.toLong()?.and(0xFFFFFF) ?: 0xFACC15)
                say("$who${tr("GOT ${pu?.label ?: "POWER-UP"}!", "${pu?.label ?: "قدرت ویژه"} گرفتی!")}", r, pu?.accentColor ?: Color.WHITE)
                return false
            }
            TrailEventType.POWERUP_USED -> {
                cue(SoundFx.Sfx.FEVER)
                sparkle(34, ev.powerUp?.accentColor?.toLong()?.and(0xFFFFFF) ?: 0x38BDF8, 8f)
                announce("$who${ev.powerUp?.label ?: tr("BOOST", "تقویت")}!", CENTER, 295f, ev.powerUp?.accentColor ?: 0xFF38BDF8.toInt(), 54f, 900L)
                return false
            }
            TrailEventType.ZAP_BLAST -> {
                cue(SoundFx.Sfx.PERFECT)
                fx.flash(0xFFFACC15.toInt(), 70, 170L)
                fx.shake(10f, 200L)
                announce("$who${tr("ZAP BLAST! +3", "انفجار رعد! +۳")}", CENTER, 305f, 0xFFFACC15.toInt(), 54f, 1000L)
            }
            TrailEventType.SMASH -> {
                cue(SoundFx.Sfx.BOMB)
                fx.shake(10f, 170L)
                say("$who${tr("SMASH! +2", "درهم کوبید! +۲")}", r, 0xFF38BDF8.toInt(), 48f)
            }
            TrailEventType.SHIELD_BLOCK -> {
                cue(SoundFx.Sfx.SHIELD)
                sparkle(26, 0xC084FC, 7f)
                say("$who${tr("SHIELD SAVED!", "سپر نجاتت داد!")}", r, 0xFFD8B4FE.toInt(), 48f)
                return false
            }
            TrailEventType.OVERTAKE -> {
                cue(SoundFx.Sfx.COMBO_UP)
                val tag = AppLocale.playerTag(ev.slot)
                announce(tr("$tag TAKES THE LEAD! +3", "$tag جلو افتاد! +۳"), CENTER, 290f, 0xFF4ADE80.toInt(), 52f, 1000L)
            }
            TrailEventType.ZONE_CHANGE -> {
                cue(SoundFx.Sfx.UNLOCK)
                zoneShownMs = ZONE_TITLE_MS
                return false
            }
            TrailEventType.TURBO_STARTED -> {
                cue(SoundFx.Sfx.FEVER)
                sparkle(30, 0xFFD166, 7f)
                announce("$who${tr("SUPER STREAK ×2!", "زنجیره فوق‌العاده ×۲!")}", CENTER, 290f, 0xFFFFD166.toInt(), 56f, 1000L)
            }
            TrailEventType.CLEARED -> Unit
            TrailEventType.ROAD_TAKEN -> {
                cue(SoundFx.Sfx.WHOOSH)
                val kind = ev.road ?: return false
                sparkle(26, ROAD_COLORS[kind.ordinal], 7f)
                announce("${kind.label}!", CENTER, 320f, 0xFF000000.toInt() or ROAD_COLORS[kind.ordinal].toInt(), 66f, 1_100L)
                return false
            }
            TrailEventType.LAUNCH -> {
                cue(SoundFx.Sfx.JET_LAUNCH)
                sparks.burst(40, x, 0.3f, at, 0xFFE9A0, 8f, 0.24f, 700f, along = speed * 0.7f)
                fx.shake(8f, 260L)
                return false
            }
            TrailEventType.TRICK -> {
                cue(SoundFx.Sfx.COMBO_UP)
                sparkle(30, 0xFF8AF0, 8f)
                say("$who${tr("TRICK! +${ev.points}", "حرکت نمایشی! +${ev.points}")}", r, 0xFFFF9BEF.toInt(), 56f)
            }
            TrailEventType.NEAR_MISS -> {
                cue(SoundFx.Sfx.WHOOSH)
                sparkle(14, 0xFFFFFF, 6f)
                say("$who${tr("SO CLOSE! +${ev.points}", "از بیخ گوشت رد شد! +${ev.points}")}", r, 0xFFFDE68A.toInt())
            }
            TrailEventType.SPRING -> {
                cue(SoundFx.Sfx.BOING)
                sparkle(18, 0xFF5D5D, 6f)
                return false
            }
            TrailEventType.POT -> cue(SoundFx.Sfx.COLLECT)
            TrailEventType.FRIEND_FREED -> {
                cue(SoundFx.Sfx.GEM_CHIME)
                say("$who${tr("FREE!", "آزاد شد!")}", r, 0xFFBDF4FF.toInt(), 52f)
            }
            TrailEventType.TURBO_READY -> {
                cue(SoundFx.Sfx.SPARKLE)
                sparkle(24, 0x38BDF8)
                say("$who${tr("FREE TURBO!", "توربوی جایزه!")}", r, 0xFF7DD3FC.toInt(), 52f)
                return false
            }
            TrailEventType.CHECKPOINT -> {
                cue(SoundFx.Sfx.UNLOCK)
                fx.confettiShower(count = 40)
                announce(tr("CHECKPOINT!", "نقطه ذخیره!"), CENTER, 330f, 0xFFFFE066.toInt(), 88f, 1_700L)
                return false
            }
            TrailEventType.BOSS_APPEARS -> {
                cue(SoundFx.Sfx.ROAR)
                fx.shake(14f, 500L)
                announce(tr("HERE COMES THE BOSS!", "غول آمد!"), CENTER, 330f, 0xFFFF8A7A.toInt(), 80f, 1_700L)
                return false
            }
            TrailEventType.BOSS_HURT -> {
                cue(SoundFx.Sfx.PERFECT)
                sparks.burst(46, ev.lane.side, 2.4f, distance + BOSS_METRES, 0xFFE27A, 11f, 0.42f, 800f, along = speed)
                fx.shake(9f, 220L)
            }
            TrailEventType.BOSS_DOWN -> {
                cue(SoundFx.Sfx.STAR_AWARD)
                fx.flash(Color.WHITE, 110, 320L)
                fx.confettiShower(count = 60)
                announce(tr("YOU BEAT THE BOSS!", "غول را شکست دادی!"), CENTER, 330f, 0xFFFFE066.toInt(), 84f, 2_000L)
            }
            TrailEventType.HIT -> {
                fx.shake(16f, 260L)
                fx.flash(0xFFEF4444.toInt(), 75, 190L)
                // Lost coins jump out over the road.
                repeat(minOf(ev.ringsLost, 8)) { i ->
                    val coin = TrailWorld.Item("ring", x, y, at, 0.8f, yaw = i.toFloat(), halo = 0xFFB82E, haloSize = 0.6f, road = trail.road)
                    passed += Passed(coin, cos(i * PI.toFloat() / 4f) * 5f, 6f + i % 3, speed * (1f + 0.12f * (i % 4)))
                }
                say(
                    if (ev.ringsLost > 0) "$who${tr("HIT! -${ev.ringsLost} COINS", "برخورد! -${ev.ringsLost} سکه")}" else "$who${tr("OUCH!", "آخ!")}",
                    r, 0xFFFCA5A5.toInt(), 48f,
                )
                return false
            }
        }
        return true
    }

    override fun drawPlay(canvas: Canvas) {
        val now = frame ?: return
        for (o in trail.obstacles) {
            val label = trail.obstacleCue(o) ?: continue
            if (!hints.show("trail-obstacle-${o.kind}", o)) continue
            if (!trail.onPath(o.road, o.arrivesAtMs)) continue
            val shown = show(o)
            val at = now.project(shown?.side ?: 0f, 2.75f, (shown?.at ?: metres(o.arrivesAtMs)) - distance + runnerNode, o.road) ?: continue
            val color = if (o.kind == TrailObstacleKind.BOULDER) 0xFFFFD166.toInt() else 0xFF7DD3FC.toInt()
            ArcadeArt.drawDisplayText(canvas, label, at[0], at[1], (at[2] * 0.62f).coerceIn(26f, 60f), color, outlineWidth = 6f)
        }
        trail.aim?.let { (section, _) -> signLabels(canvas, now, section) }
        val runners = trail.runners
        for (r in runners) {
            if (r.eliminated || (runners.size < 2 && r.invulnerableMs <= 0L)) continue
            val at = now.project(side(r), hop(r) + 2.25f, runnerNode - behind(r)) ?: continue
            val safe = if (r.invulnerableMs > 0L) ceil(r.invulnerableMs / 1000.0).toInt() else 0
            val label = listOfNotNull(
                AppLocale.playerTag(r.slot).takeIf { runners.size >= 2 },
                tr("SAFE ${safe}s", "ایمن ${safe}ث").takeIf { safe > 0 },
            ).joinToString("  ")
            ArcadeArt.drawOutlinedText(canvas, label, at[0], at[1], 32f, accent(r.slot).toInt(), outlineWidth = 5f)
        }
        drawInstruments(canvas)
    }

    /** Names the roads under their boards for the first few forks. A jump leads to a high road, so that one says so. */
    private fun signLabels(canvas: Canvas, now: TrailFrame, section: TrailSection) {
        if (!hints.show("trail-fork-${section.kind}", section)) return
        if (section.start - TrailSights.SIGN_METRES - distance < TrailSights.FOLD_METRES) return
        val shown = if (section.kind == TrailSpecial.HIGH_ROAD) section.roads.filterKeys { it == section.sky } else section.roads
        for ((road, kind) in shown) {
            val side = if (shown.size == 1) 0f else (road.ordinal - 1) * if (shown.size == 3) 2.75f else 1.75f
            val at = now.project(side, 3.1f, section.start - TrailSights.SIGN_METRES - distance + runnerNode, TrailRoad.MAIN) ?: continue
            val text = if (section.kind == TrailSpecial.HIGH_ROAD) tr("↑ JUMP", "↑ بپر") else kind.label
            ArcadeArt.drawDisplayText(canvas, text, at[0], at[1], (at[2] * 0.6f).coerceIn(24f, 60f), 0xFF000000.toInt() or ROAD_COLORS[kind.ordinal].toInt(), outlineWidth = 6f)
        }
    }

    /** A plain road for devices whose 3D renderer failed. The game stays playable. */
    fun drawBackup(canvas: Canvas) {
        val now = frame ?: return
        val look = trail.currentZone
        canvas.drawColor(look.sky.toInt())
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
        for (o in trail.obstacles.reversed()) if (trail.onPath(o.road, o.arrivesAtMs)) when (o.kind) {
            TrailObstacleKind.LOG -> mark(o.lane.side, 0.45f, metres(o.arrivesAtMs), 0.45f, 0xFFF43F5E.toInt())
            TrailObstacleKind.BOULDER -> mark(o.lane.side, 1f, metres(o.arrivesAtMs), 1f, 0xFFF97316.toInt())
            TrailObstacleKind.VINE -> mark(o.lane.side, 2f, metres(o.arrivesAtMs), 0.6f, 0xFFE879F9.toInt())
            TrailObstacleKind.GAP -> for (lane in TrailLane.entries) mark(lane.side, 0f, metres(o.arrivesAtMs), 1.1f, 0xFF05070F.toInt())
        }
        for (c in trail.coins) if (trail.onPath(c.road, c.arrivesAtMs)) mark(c.lane.side, c.height, metres(c.arrivesAtMs), 0.3f, 0xFFFACC15.toInt())
        for (i in trail.trackItems) if (trail.onPath(i.road, i.arrivesAtMs)) mark(i.lane.side, 0.8f, metres(i.arrivesAtMs), 0.55f, if (i.kind == TrailTrackItemKind.HEART) 0xFFFB7185.toInt() else 0xFF38BDF8.toInt())
        for (r in trail.runners) {
            if (r.eliminated) continue
            val p = now.project(side(r), hop(r) + if (r.ducking) 0.6f else 1f, runnerNode - behind(r)) ?: continue
            val picture = assets.portrait(leadCharacter.forRunner(r.slot)) ?: continue
            val half = 1.1f * p[2]
            rect.set(p[0] - half, p[1] - half, p[0] + half, p[1] + half)
            canvas.drawBitmap(picture, null, rect, bitmapPaint)
        }
    }

    private fun drawInstruments(canvas: Canvas) {
        val runners = trail.runners
        val active = runners.filterNot { it.eliminated }
        val lead = active.minByOrNull { it.rank }

        // What the act asks for, big and top left. Elsewhere the coins.
        val mission = stage?.mission
        val coins = when (mission) {
            null -> AppLocale.num(runners.sumOf { it.rings })
            TrailMission.BOSS -> AppLocale.num(runners.sumOf { it.coinsCollected })
            else -> "${AppLocale.num(trail.missionDone)}/${AppLocale.num(missionGoal)}"
        }
        if (mission == TrailMission.FRIENDS) {
            paint.color = 0x99BDF4FF.toInt()
            canvas.drawCircle(72f, 58f, 34f, paint)
            ArcadeArt.drawHeart(canvas, 72f, 60f, 18f, 0xFFFF7FA8.toInt(), Color.WHITE)
        } else assets.propCoin?.let {
            rect.set(40f, 26f, 104f, 90f)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        }
        val reached = stage != null && mission != TrailMission.BOSS && trail.missionDone >= missionGoal
        ArcadeArt.drawDisplayText(canvas, coins, 122f, 82f, 62f, if (reached) 0xFF7CF5A0.toInt() else 0xFFFFD84A.toInt(), Paint.Align.LEFT, outlineWidth = 7f)
        val streak = active.maxOfOrNull { it.streak } ?: 0
        if (streak >= 3) {
            val hot = active.any { it.turboActive(true) }
            ArcadeArt.drawDisplayText(canvas, tr("$streak× COMBO", "${AppLocale.num(streak)}× کمبو"), 150f + 36f * coins.toString().length, 76f, 34f, if (hot) 0xFFFFD84A.toInt() else 0xFF7CF5A0.toInt(), Paint.Align.LEFT, outlineWidth = 5f)
        }
        if (runners.size >= 2) runners.forEachIndexed { i, r ->
            val text = if (r.eliminated) tr("OUT", "حذف") else AppLocale.num(scores.getOrElse(r.slot) { 0 })
            ArcadeArt.drawOutlinedText(canvas, "${AppLocale.playerTag(r.slot)}  $text", 44f, 142f + i * 44f, 32f,
                if (r.eliminated) 0xFF94A3B8.toInt() else accent(r.slot).toInt(), Paint.Align.LEFT, outlineWidth = 5f)
        }

        if (stage != null) drawAct(canvas)
        if (zoneShownMs > 0L) {
            val alpha = (minOf(zoneShownMs, ZONE_TITLE_MS - zoneShownMs, 350L) / 350f * 255f).toInt().coerceIn(0, 255)
            val slide = (1f - alpha / 255f) * if (zoneShownMs > ZONE_TITLE_MS / 2) -240f else 240f
            ArcadeArt.drawDisplayText(canvas, stage?.title ?: trail.currentZone.title, CENTER + slide, 246f, 92f, ColorUtils.setAlphaComponent(Color.WHITE, alpha), outlineWidth = 9f)
            if (stage != null) ArcadeArt.drawDisplayText(canvas, missionText, CENTER - slide, 330f, 56f, ColorUtils.setAlphaComponent(0xFFFFE066.toInt(), alpha), outlineWidth = 7f)
        }
        if (secondsLeft in 1..15) {
            val pulse = (190 + 65 * sin(trail.elapsedMs / 160.0)).toInt()
            ArcadeArt.drawDisplayText(canvas, tr("FINAL SPRINT!", "شتاب آخر!"), CENTER, 160f, 36f, ColorUtils.setAlphaComponent(0xFFFFB4C0.toInt(), pulse), outlineWidth = 5f)
        }

        // Speed, bottom right.
        val boosted = active.any(::boosting)
        val kmh = (speed * 3.6f * if ((lead?.stumbleMs ?: 0L) > 0L) 0.7f else 1f).toInt()
        val color = if (boosted) 0xFF5CEBFF.toInt() else Color.WHITE
        ArcadeArt.drawDisplayText(canvas, AppLocale.num(kmh), 1790f, 1010f, 92f, color, Paint.Align.RIGHT, outlineWidth = 9f)
        ArcadeArt.drawOutlinedText(canvas, tr("KM/H", "ک‌م/س"), 1876f, 1006f, 28f, color, Paint.Align.RIGHT, outlineWidth = 5f)
        val share = (speed * 3.6f / (metresPerMs * 3_600f * 1.7f)).coerceIn(0f, 1f)
        for (i in 0 until 16) {
            paint.color = if (i / 16f < share) (if (boosted) 0xFF5CEBFF.toInt() else 0xFFFFD84A.toInt()) else 0x66081020
            val left = 1564f + i * 19.6f
            canvas.drawRoundRect(left, 1048f - i * 1.2f - 8f, left + 14f, 1048f, 3f, 3f, paint)
        }

        drawPowerUpOrb(canvas, 118f, 930f, runners.firstOrNull(), if (runners.size >= 2) "${AppLocale.playerTag(runners[0].slot)} • " else "")
        if (runners.size >= 2) drawPowerUpOrb(canvas, 1804f, 800f, runners[1], "${AppLocale.playerTag(runners[1].slot)} • ")
    }

    /** The way through the act, with the checkpoint in the middle and the finish at the end. The boss shows its strength instead. */
    private fun drawAct(canvas: Canvas) {
        val left = CENTER - 220f
        val right = CENTER + 220f
        val boss = trail.boss
        if (boss != null) {
            val each = (right - left) / boss.hits
            for (i in 0 until boss.hits) {
                paint.color = if (i < boss.left) (if (boss.hurtMs > 0L) Color.WHITE else 0xFFFF5A4A.toInt()) else 0x66081020
                canvas.drawRoundRect(left + i * each + 3f, 106f, left + (i + 1) * each - 3f, 124f, 6f, 6f, paint)
            }
            return
        }
        val share = (trail.elapsedMs.toFloat() / actMs).coerceIn(0f, 1f)
        paint.color = 0x88081020.toInt()
        canvas.drawRoundRect(left, 110f, right, 120f, 5f, 5f, paint)
        paint.color = Color.WHITE
        canvas.drawRoundRect(left, 110f, left + (right - left) * share, 120f, 5f, 5f, paint)
        for ((x, passed, color) in listOf(Triple(CENTER, trail.checkpointPassed, 0xFFFFD84A.toInt()), Triple(right, false, 0xFFFF5A4A.toInt()))) {
            paint.color = 0xDD081020.toInt()
            canvas.drawCircle(x, 115f, 14f, paint)
            paint.color = if (passed) 0xFF7CF5A0.toInt() else color
            canvas.drawCircle(x, 115f, 10f, paint)
        }
        ArcadeArt.drawGlowDot(canvas, left + (right - left) * share, 115f, 13f, accent(0).toInt())
    }

    override fun drawTopHud(canvas: Canvas) {
        val time = "%d:%02d".format(secondsLeft / 60, secondsLeft % 60)
        ArcadeArt.drawDisplayText(canvas, AppLocale.digits(time), CENTER, 88f, 68f, if (secondsLeft in 1..10) 0xFFFF8FA3.toInt() else Color.WHITE, outlineWidth = 8f)
    }

    private fun drawPowerUpOrb(canvas: Canvas, cx: Float, cy: Float, runner: TrailRunner?, prefix: String) {
        if (runner == null || runner.eliminated) return
        val slot = runner.slot
        val held = runner.heldPowerUp
        if (held != null && lastHeldPowerUp[slot] == null) powerUpPickups[slot]++
        lastHeldPowerUp[slot] = held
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
        val r = 78f * pulse
        paint.color = 0x99081020.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        ArcadeArt.drawArcRing(canvas, cx, cy, r, 9f, if (held != null) 1f else left.coerceIn(0f, 1f), 0x55FFFFFF, shown.accentColor)
        iconBitmapFor(shown)?.let {
            rect.set(cx - r * 0.82f, cy - r * 0.82f, cx + r * 0.82f, cy + r * 0.82f)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        }
        if (held != null && hints.show("trail-raise-hand", slot * 1000 + powerUpPickups[slot])) {
            ArcadeArt.drawDisplayText(canvas, "$prefix${tr("RAISE HAND!", "دستت بالا!")}", cx + 96f, cy + 14f, 38f, shown.accentColor, Paint.Align.LEFT, outlineWidth = 6f)
        }
    }

    private fun iconBitmapFor(powerUp: TrailPowerUp?): Bitmap? = when (powerUp) {
        TrailPowerUp.TURBO_BOOST -> assets.iconBoost
        TrailPowerUp.LIGHTNING_ZAP -> assets.iconZap
        TrailPowerUp.RING_MAGNET -> assets.iconMagnet
        null -> null
    }

    private fun jumpArc(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        val curved = p.toDouble().pow(0.62).toFloat()
        val base = (0.20f + 0.80f * sin(curved * PI).toFloat()).coerceIn(0f, 1f)
        return if (p < 0.95f) base else base * ((1f - p) / 0.05f)
    }

    private companion object {
        /** Height of a line of messages. */
        const val LINE = 66f
        const val FIRST_LINE = 295f
        const val CENTER = GameSpace.WIDTH / 2f
        const val TRACKING_GRACE_MS = 1500L
        const val PLAYER_DROP_MS = 1000L
        const val HOP_METRES = 2.15f
        const val MAGNET_METRES = 16f
        const val ZONE_TITLE_MS = 2_600L
        const val DUST = 0xE8DCC4L
        /** How much farther away than its place on the road a rolling or flying obstacle still is, per metre. */
        const val ROLLS = 0.35f
        const val FLIES = 0.25f
        const val BOSS_METRES = 26f
        const val BOSS_FALL_MS = TrailDashLogic.BOSS_FALL_MS.toFloat()
        val FRIENDS = listOf("bunny", "chick", "penguin")
        /** Coins, turbo, cave, sky. */
        val ROAD_COLORS = longArrayOf(0xFFD84A, 0x5CEBFF, 0xC9A5FF, 0xFFFFFF)

        class BossLook(val mesh: String, val size: Float, val flies: Boolean)

        val BOSSES = listOf(
            BossLook("jump1", 3.0f, false), BossLook("duck2", 3.4f, true), BossLook("duck3", 3.6f, true), BossLook("penguin", 2.9f, false),
            BossLook("duck5", 3.6f, true), BossLook("dragon", 2.1f, true), BossLook("duck7", 3.6f, true), BossLook("duck8", 3.0f, true),
        )
    }
}
