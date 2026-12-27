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
    private val campaign: Boolean = true,
    startZone: TrailZone = TrailZone.EMERALD_COAST,
    roundDurationMs: Long = settings.roundSeconds * 1000L,
) : TimedMotionGame(settings.copy(maxPlayers = settings.maxPlayers.coerceAtMost(2)), sound, roundDurationMs), HeartRecoveryGame {
    override val kind = GameKind.TRAIL_DASH
    override val scoreSound = SoundFx.Sfx.CLEAR
    override val countdownCaption
        get() = tr(
            "Step to steer. Jump low barriers and duck high ones.",
            "برای تغییر مسیر قدم بردار. از روی موانع کوتاه بپر و زیر موانع بلند خم شو.",
        )
    override val showPlayerScorePills = false

    /** During play the world fills the screen at full strength. The camera returns whenever the round waits for a player. */
    override val firstPersonRideActive get() = hasStartedPlay && trail.runners.any { !it.eliminated && (missingMs[it.slot] ?: Long.MAX_VALUE) < TRACKING_GRACE_MS }

    private val jumpDurationMs = (settings.runnerJumpSeconds * 1000f).toLong()
    private val powerUpPickups = IntArray(2)
    private val lastHeldPowerUp = arrayOfNulls<TrailPowerUp>(2)
    private val assets = TrailDashAssets.load(context)
    private val metresPerMs = settings.runnerSpeedKmh / 3_600f
    private val campaignMs = if (campaign) settings.roundSeconds * 1000L else null
    private val loopEveryMs = settings.runnerLoopSeconds * 1000L
    /** In course milliseconds. The course and the obstacles share these, so no obstacle stands in a loop. */
    private val loops = TrailLoops(
        first = startZone.startMs(campaignMs ?: 0L) + loopEveryMs * 0.55f,
        every = loopEveryMs.toFloat(),
        length = LOOP_METRES / metresPerMs,
    )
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
        campaignDurationMs = campaignMs,
        startZone = startZone,
        duckFraction = settings.runnerDuckPercent / 100f,
        motionTuning = settings.bodyMotionTuning,
        speedGain = settings.runnerSpeedGainPercent / 100f,
        loops = loops,
    )
    private val world = Random.nextInt().let { seed ->
        TrailWorld(TrailCourse(Random(seed), TrailLoops(loops.first * metresPerMs, loops.every * metresPerMs, LOOP_METRES)), seed)
    }
    private val sparks = TrailSparks(Random.Default)

    /** The newest picture of the world, for every display to draw. Null until the round starts. */
    var frame: TrailFrame? = null
        private set

    val retryZone: TrailZone?
        get() = trail.currentZone.takeIf { campaign && it != TrailZone.EMERALD_COAST }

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
    private class Passed(val item: TrailWorld.Item, var side: Float, var height: Float, var at: Float, val vx: Float, var vy: Float, val vs: Float, var spin: Float = 0f, var ageMs: Long = 0L)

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
    internal fun debugJumpZone(zone: Int) {
        trail.debugSetZone(zone)
        passed.clear()
        world.start(trail.currentZone, distance)
    }

    private val distance get() = (trail.course * metresPerMs).toFloat()
    private fun metres(courseMs: Long) = courseMs * metresPerMs
    private val TrailLane.side get() = (ordinal - TrailLane.CENTER.ordinal) * TrailWorld.LANE
    private fun accent(slot: Int) = leadCharacter.forRunner(slot).accent
    private fun hop(r: TrailRunner): Float = r.jumpProgress(trail.elapsedMs, jumpDurationMs).let { if (it < 1f) jumpArc(it) * HOP_METRES else 0f }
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
        // Two runners side by side need a line each.
        fx.popup(text, x, y + (r?.slot ?: 0) * 62f, color, size, durationMs)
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
            world.start(trail.currentZone, distance)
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
            prevJump[r.slot] = r.jumpProgress(trail.elapsedMs, jumpDurationMs)
            prevLane[r.slot] = r.lane
        }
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
            if (p.ageMs > 1_400L) {
                each.remove()
                continue
            }
            p.vy -= if (p.vs != 0f) 16f * sec else 0f
            p.side += p.vx * sec
            p.height += p.vy * sec
            p.at += p.vs * sec
            if (p.vs != 0f) p.spin += 9f * sec
        }

        var scoredObstacle = false
        for (ev in trail.events) scoredObstacle = tell(ev) || scoredObstacle
        picture(dtMs)
        return scoredObstacle
    }

    private fun moveRunner(r: TrailRunner, dtMs: Long) {
        val i = r.slot
        val jump = r.jumpProgress(trail.elapsedMs, jumpDurationMs)
        val airborne = jump < 1f
        val boosting = boosting(r)
        val at = distance - behind(r)
        if (!airborne && !r.ducking) stridePhase[i] = (stridePhase[i] + dtMs * r.speedMultiplier(trail.wave, true) / runStrideMs) % 1f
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
        // A lightning blast clears a row that nobody has reached yet.
        val zapped = trail.events.any { it.type == TrailEventType.ZAP_BLAST }
        val standing = if (zapped) trail.obstacles.toHashSet() else emptySet()
        for (o in obstacles) {
            val blasted = zapped && o.arrivesAtMs > now && o !in standing
            if (o.arrivesAtMs > now && !blasted) break
            val item = show(o)
            passed += if (blasted || o.lane in struck) {
                val away = if (o.lane == TrailLane.CENTER) (if (Random.nextBoolean()) 1f else -1f) else o.lane.side / TrailWorld.LANE
                sparks.burst(if (blasted) 34 else 22, o.lane.side, 1f, item.at, if (blasted) 0xFFF36B else 0xFFA03A, 7f, 0.24f, 620f, along = speed * 0.7f)
                Passed(item, item.side, item.height + 0.1f, item.at, away * 7f, 8f, speed * 1.15f)
            } else Passed(item, item.side, item.height, item.at, 0f, 0f, 0f)
        }
        val gone = coins.takeWhile { it.arrivesAtMs <= now }
        for (coin in gone) {
            val taker = trail.events.firstOrNull { it.type == TrailEventType.COIN && it.lane == coin.lane }
                ?: trail.runners.firstOrNull { it.magnetMs > 0L && !it.eliminated }
            if (taker == null) show(coin).let { passed += Passed(it, it.side, it.height, it.at, 0f, 0f, 0f) }
        }
        for (item in items.takeWhile { it.arrivesAtMs <= now }) {
            val taken = item.kind != TrailTrackItemKind.DASH_PAD && trail.runners.any { it.lane == item.lane && !it.eliminated }
            if (!taken) show(item).let { passed += Passed(it, it.side, it.height, it.at, 0f, 0f, 0f) }
        }
    }

    private fun show(o: TrailObstacle) = when (o.kind) {
        TrailObstacleKind.LOG -> TrailWorld.Item("hurdle", o.lane.side, 0f, metres(o.arrivesAtMs))
        TrailObstacleKind.BOULDER -> TrailWorld.Item("blocker", o.lane.side, 0.05f + 0.06f * sin(trail.elapsedMs / 160f), metres(o.arrivesAtMs))
        TrailObstacleKind.VINE -> TrailWorld.Item("gate", o.lane.side, 0f, metres(o.arrivesAtMs), halo = 0xFF5AD0, haloSize = 1.9f)
    }

    private fun show(coin: TrailCoin): TrailWorld.Item {
        val at = metres(coin.arrivesAtMs)
        return TrailWorld.Item("ring", coin.lane.side, if (coin.elevated) 2.35f else 0.95f, at, 1.15f, yaw = trail.elapsedMs / 260f + at * 0.12f, halo = 0xFFB82E, haloSize = 0.75f)
    }

    private fun show(item: TrailTrackItem) = when (item.kind) {
        TrailTrackItemKind.DASH_PAD -> TrailWorld.Item("pad", item.lane.side, 0f, metres(item.arrivesAtMs), halo = 0x35E6FF, haloSize = 1.7f)
        TrailTrackItemKind.ITEM_BOX -> TrailWorld.Item("box", item.lane.side, 0.12f + 0.12f * sin(trail.elapsedMs / 300f), metres(item.arrivesAtMs), 1.05f, halo = item.powerUp?.accentColor?.toLong()?.and(0xFFFFFF) ?: 0xFFE95A, haloSize = 1.7f)
        TrailTrackItemKind.HEART -> TrailWorld.Item("heart", item.lane.side, 0.15f + 0.1f * sin(trail.elapsedMs / 240f), metres(item.arrivesAtMs), 1.15f, yaw = sin(trail.elapsedMs / 420f) * 0.7f, halo = 0xFF2F62, haloSize = 1.8f)
    }

    private fun picture(dtMs: Long) {
        val active = trail.runners.filterNot { it.eliminated }
        val views = active.map { r ->
            val expiring = !r.shieldActive && r.turboSmashMs in 1L..400L && (r.turboSmashMs / 75L) % 2L == 0L
            TrailWorld.RunnerView(
                leadCharacter.forRunner(r.slot), side(r), behind(r), hop(r), airborne = r.jumpProgress(trail.elapsedMs, jumpDurationMs) < 1f,
                ducking = r.ducking, landing = landingMs[r.slot] > 0L, boosting = boosting(r), stride = stridePhase[r.slot], bank = r.bankAngle,
                shield = if (!r.hasProtectiveBubble || expiring) null else if (r.shieldActive) 0xA855F7L else 0x38BDF8L,
                blink = r.invulnerableMs > 0L && (r.invulnerableMs / 80L) % 2L == 1L, accent = accent(r.slot) and 0xFFFFFF, spin = spin[r.slot],
            )
        }
        val zoneEnd = campaignMs?.let { TrailZone.entries.getOrNull(trail.currentZone.ordinal + 1)?.startMs(it) }
        world.advance(dtMs, distance, metresPerMs * trail.courseRate, trail.currentZone, zoneEnd?.minus(trail.elapsedMs), views, active.any(::boosting))

        val items = ArrayList<TrailWorld.Item>(64)
        for (o in trail.obstacles) items += show(o)
        for (i in trail.trackItems) items += show(i)
        val magnet = active.firstOrNull { it.magnetMs > 0L }
        for (coin in trail.coins) {
            val item = show(coin)
            val pull = if (magnet == null) 0f else (1f - (item.at - distance) / MAGNET_METRES).coerceIn(0f, 1f).let { it * it }
            items += if (magnet == null || pull == 0f) item else TrailWorld.Item(
                item.mesh, item.side + (side(magnet) - item.side) * pull, item.height + (hop(magnet) + 0.8f - item.height) * pull,
                item.at, item.size, item.yaw, halo = item.halo, haloSize = item.haloSize,
            )
        }
        for (p in passed) items += TrailWorld.Item(p.item.mesh, p.side, p.height, p.at, p.item.size, p.item.yaw, p.spin, halo = p.item.halo, haloSize = p.item.haloSize)
        val pace = ((trail.courseRate - 1f) / 0.6f).coerceIn(0f, 1f)
        frame = world.frame(distance, trail.elapsedMs, pace, items, views, sparks, fx.shakeOffset())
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
                fx.popup("$who${ev.powerUp?.label ?: tr("BOOST", "تقویت")}!", CENTER, 295f, ev.powerUp?.accentColor ?: 0xFF38BDF8.toInt(), 54f, 900L)
                return false
            }
            TrailEventType.ZAP_BLAST -> {
                cue(SoundFx.Sfx.PERFECT)
                fx.flash(0xFFFACC15.toInt(), 70, 170L)
                fx.shake(10f, 200L)
                fx.popup("$who${tr("ZAP BLAST! +3", "انفجار رعد! +۳")}", CENTER, 305f, 0xFFFACC15.toInt(), 54f, 1000L)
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
                fx.popup(tr("$tag TAKES THE LEAD! +3", "$tag جلو افتاد! +۳"), CENTER, 290f, 0xFF4ADE80.toInt(), 52f, 1000L)
            }
            TrailEventType.ZONE_CHANGE -> {
                cue(SoundFx.Sfx.UNLOCK)
                zoneShownMs = ZONE_TITLE_MS
                return false
            }
            TrailEventType.TURBO_STARTED -> {
                cue(SoundFx.Sfx.FEVER)
                sparkle(30, 0xFFD166, 7f)
                fx.popup("$who${tr("SUPER STREAK ×2!", "زنجیره فوق‌العاده ×۲!")}", CENTER, 290f, 0xFFFFD166.toInt(), 56f, 1000L)
            }
            TrailEventType.CLEARED -> Unit
            TrailEventType.HIT -> {
                fx.shake(16f, 260L)
                fx.flash(0xFFEF4444.toInt(), 75, 190L)
                // Lost coins jump out over the road.
                repeat(minOf(ev.ringsLost, 8)) { i ->
                    val coin = TrailWorld.Item("ring", x, y, at, 0.8f, yaw = i.toFloat(), halo = 0xFFB82E, haloSize = 0.6f)
                    passed += Passed(coin, x, y, at, cos(i * PI.toFloat() / 4f) * 5f, 6f + i % 3, speed * (1f + 0.12f * (i % 4)))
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
            val at = now.project(o.lane.side, 2.75f, metres(o.arrivesAtMs) - distance + runnerNode) ?: continue
            val color = if (o.kind == TrailObstacleKind.BOULDER) 0xFFFFD166.toInt() else 0xFF7DD3FC.toInt()
            ArcadeArt.drawDisplayText(canvas, label, at[0], at[1], (at[2] * 0.62f).coerceIn(26f, 60f), color, outlineWidth = 6f)
        }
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
        for (o in trail.obstacles.reversed()) when (o.kind) {
            TrailObstacleKind.LOG -> mark(o.lane.side, 0.45f, metres(o.arrivesAtMs), 0.45f, 0xFFF43F5E.toInt())
            TrailObstacleKind.BOULDER -> mark(o.lane.side, 1f, metres(o.arrivesAtMs), 1f, 0xFFF97316.toInt())
            TrailObstacleKind.VINE -> mark(o.lane.side, 2f, metres(o.arrivesAtMs), 0.6f, 0xFFE879F9.toInt())
        }
        for (c in trail.coins) mark(c.lane.side, if (c.elevated) 2.35f else 0.95f, metres(c.arrivesAtMs), 0.3f, 0xFFFACC15.toInt())
        for (i in trail.trackItems) mark(i.lane.side, 0.8f, metres(i.arrivesAtMs), 0.55f, if (i.kind == TrailTrackItemKind.HEART) 0xFFFB7185.toInt() else 0xFF38BDF8.toInt())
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

        // Coins, big and top left, the way such games always show them.
        assets.propCoin?.let {
            rect.set(40f, 26f, 104f, 90f)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        }
        val coins = runners.sumOf { it.rings }
        ArcadeArt.drawDisplayText(canvas, AppLocale.num(coins), 122f, 82f, 62f, 0xFFFFD84A.toInt(), Paint.Align.LEFT, outlineWidth = 7f)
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

        // Eight short bars, one per level.
        val zones = TrailZone.entries.size
        if (campaign) for (i in 0 until zones) {
            val left = CENTER - 200f + i * 50f
            paint.color = 0x66081020
            canvas.drawRoundRect(left, 108f, left + 44f, 116f, 4f, 4f, paint)
            val done = (roundPosition * zones - i).coerceIn(0f, 1f)
            if (done > 0f) {
                paint.color = if (i == trail.wave - 1) 0xFFFFD84A.toInt() else Color.WHITE
                canvas.drawRoundRect(left, 108f, left + 44f * done, 116f, 4f, 4f, paint)
            }
        }
        if (zoneShownMs > 0L) {
            val alpha = (minOf(zoneShownMs, ZONE_TITLE_MS - zoneShownMs, 350L) / 350f * 255f).toInt().coerceIn(0, 255)
            val slide = (1f - alpha / 255f) * if (zoneShownMs > ZONE_TITLE_MS / 2) -240f else 240f
            ArcadeArt.drawDisplayText(canvas, trail.currentZone.title, CENTER + slide, 236f, 92f, ColorUtils.setAlphaComponent(Color.WHITE, alpha), outlineWidth = 9f)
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

    /** How far the campaign is, 0..1, also when it was started at a later level. */
    private val roundPosition get() = campaignMs?.let { trail.elapsedMs.toFloat() / it } ?: 0f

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
        val shown = held ?: running ?: return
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
        const val CENTER = GameSpace.WIDTH / 2f
        const val TRACKING_GRACE_MS = 1500L
        const val PLAYER_DROP_MS = 1000L
        const val HOP_METRES = 2.15f
        const val LOOP_METRES = 96f
        const val MAGNET_METRES = 16f
        const val ZONE_TITLE_MS = 2_600L
        const val DUST = 0xE8DCC4L
    }
}
