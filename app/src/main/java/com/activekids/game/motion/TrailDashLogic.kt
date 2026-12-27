package com.activekids.game.motion

import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.random.Random

internal enum class TrailLane(private val enLabel: String, private val faLabel: String) {
    LEFT("LEFT", "چپ"),
    CENTER("CENTER", "وسط"),
    RIGHT("RIGHT", "راست");

    val label: String get() = tr(enLabel, faLabel)
}

internal enum class TrailObstacleKind(private val enCue: String, private val faCue: String) {
    LOG("↑ JUMP", "↑ بپر"),
    BOULDER("↔ DODGE", "↔ جاخالی"),
    VINE("↓ DUCK", "↓ خم شو");

    val cue: String get() = tr(enCue, faCue)
}
internal enum class TrailOutcome { CLEARED, HIT }

internal enum class TrailEventType {
    CLEARED,
    STYLE_HOP,
    COIN,
    HIT,
    TURBO_STARTED,
    SLIDE_CLEAR,
    BOOST_PAD,
    POWERUP_PICKUP,
    HEART_PICKUP,
    POWERUP_USED,
    ZAP_BLAST,
    SHIELD_BLOCK,
    SMASH,
    OVERTAKE,
    ZONE_CHANGE,
}

internal enum class TrailPowerUp(
    private val enLabel: String,
    private val faLabel: String,
    val accentColor: Int,
) {
    TURBO_BOOST("TURBO BOOST", "توربو سرعت", 0xFF38BDF8.toInt()),
    LIGHTNING_ZAP("ZAP BLAST", "رعدوبرق", 0xFFFACC15.toInt()),
    RING_MAGNET("MAGNET SHIELD", "سپر آهنربایی", 0xFFA855F7.toInt());

    val label: String get() = tr(enLabel, faLabel)
}

internal enum class TrailTrackItemKind { DASH_PAD, ITEM_BOX, HEART }

internal data class TrailTrackItem(
    val lane: TrailLane,
    val kind: TrailTrackItemKind,
    val arrivesAtMs: Long,
    val powerUp: TrailPowerUp? = null,
)

enum class TrailZone private constructor(
    private val enTitle: String,
    private val faTitle: String,
    private val enSubtitle: String,
    private val faSubtitle: String,
    val accent: Long = 0xFF34D399,
    val sky: Long = 0xFF101C35,
    internal val signature: TrailObstacleKind = TrailObstacleKind.LOG,
) {
    EMERALD_COAST("PALM COAST", "ساحل نخل", "Sunny Cliffs & Palms", "صخره‌های آفتابی و نخلستان"),
    SKY_SANCTUARY("CLOUD TEMPLE", "معبد ابرها", "Floating Ruins & Clouds", "خرابه‌های معلق میان ابرها"),
    NEON_SPEEDWAY("MYSTIC GROVE", "بیشه جادویی", "Moonlit Jungle & Temple Ruins", "جنگل مهتابی و معبد کهن"),
    GLACIER_PASS("GLACIER PASS", "گذرگاه یخی", "Ice Peaks", "قله‌های یخی", 0xFF93E5FF, 0xFF152D57, TrailObstacleKind.BOULDER),
    SUNSET_CANYON("SUNSET CANYON", "دره غروب", "Red Rock Mesas", "صخره‌های سرخ غروب", 0xFFFFAF67, 0xFF4A162A, TrailObstacleKind.LOG),
    LANTERN_HARBOR("LANTERN HARBOR", "بندر فانوس", "Night Docks", "اسکله شبانه", 0xFFFFCF85, 0xFF123238, TrailObstacleKind.VINE),
    CRYSTAL_CAVERNS("CRYSTAL CAVERNS", "غارهای بلورین", "Underground Spires", "مناره‌های زیرزمینی", 0xFFD3A6FF, 0xFF2D1856, TrailObstacleKind.BOULDER),
    STARLIGHT_CIRCUIT("STARLIGHT CIRCUIT", "پیست ستارگان", "Orbital Skyline", "افق کهکشانی", 0xFFFF91D2, 0xFF15163C, TrailObstacleKind.VINE);

    val title: String get() = tr(enTitle, faTitle)
    val subtitle: String get() = tr(enSubtitle, faSubtitle)

    internal fun startMs(campaignDurationMs: Long): Long = campaignDurationMs / entries.size * ordinal
}

internal data class TrailEvent(
    val type: TrailEventType,
    val lane: TrailLane,
    val points: Int = 0,
    val powerUp: TrailPowerUp? = null,
    val rank: Int = 0,
    val zone: Int = 0,
    val ringsLost: Int = 0,
    val slot: Int = 0,
)

internal data class TrailObstacle(val lane: TrailLane, val kind: TrailObstacleKind, val arrivesAtMs: Long)
internal data class TrailCoin(val lane: TrailLane, val arrivesAtMs: Long, val elevated: Boolean = false)

internal class TrailRunner(val slot: Int, jumpMs: Long) {
    internal var origin: Point? = null
    internal var originShoulderX = 0f
    internal val steering = LaneSteering()
    internal var torsoHeight = 0f
    internal var baselineY = 0f
    internal var baselineShoulderY = 0f
    internal var prevHipY = Float.NaN
    internal var prevShoulderY = Float.NaN
    internal var poseDtMs = 0L
    internal var crouchTroughY = Float.NaN
    internal var crouchTroughMs = -10_000L
    internal var jumpStartedAtMs = -jumpMs
    internal var wasRaised = false
    internal var jumpArmed = true
    internal val feet = FootLiftTracker(minLiftFraction = 0.06f, confirmMs = 240L)
    internal val motion = BodyMotion()
    internal var lastBodyTakeoffMs = Long.MIN_VALUE
    internal var wasHandRaised = false

    var lane = TrailLane.CENTER
        internal set
    var visualLaneOffset = 0f
        internal set
    var bankAngle = 0f
        internal set
    var ducking = false
        internal set
    var outcome: TrailOutcome? = null
        internal set
    var eliminated = false
        internal set
    var collisions = 0
        internal set
    var streak = 0
        internal set
    var bestStreak = 0
        internal set
    var coinsCollected = 0
        internal set
    var rings = 0
        internal set
    var bonusPoints = 0
        internal set
    var invulnerableMs = 0L
        internal set
    var heldPowerUp: TrailPowerUp? = null
        internal set
    var boostMs = 0L
        internal set
    var turboSmashMs = 0L
        internal set
    var magnetMs = 0L
        internal set
    var shieldActive = false
        internal set
    var stumbleMs = 0L
        internal set
    var zapFlashMs = 0L
        internal set
    var zapTargetLane = TrailLane.CENTER
        internal set
    var zapTargetDepth = 0.35f
        internal set
    var distanceMeters = 0f
        internal set
    var rank = 1
        internal set

    val hasProtectiveBubble: Boolean get() = shieldActive || turboSmashMs > 0L

    fun jumpProgress(elapsedMs: Long, jumpMs: Long): Float =
        (elapsedMs - jumpStartedAtMs).toFloat() / jumpMs

    fun turboActive(enableAdvancedFeatures: Boolean): Boolean =
        enableAdvancedFeatures && streak >= 5

    fun speedMultiplier(wave: Int, enableAdvancedFeatures: Boolean): Float {
        val zoneBase = when (wave) {
            1 -> 1.0f
            2 -> 1.12f
            else -> 1.24f
        }
        val ringBonus = minOf(rings, 30) * 0.01f
        val boostBonus = if (boostMs > 0L) 0.55f else 0f
        val streakBonus = if (turboActive(enableAdvancedFeatures)) 0.12f else 0f
        val penalty = if (stumbleMs > 0L) 0.38f else 0f
        return (zoneBase + ringBonus + boostBonus + streakBonus - penalty).coerceIn(0.62f, 2.15f)
    }

    fun displayMph(wave: Int, enableAdvancedFeatures: Boolean): Int =
        (speedMultiplier(wave, enableAdvancedFeatures) * 145f).toInt()
}

internal class TrailDashLogic(
    private val approachMs: Long,
    private val spacingMs: Long,
    private val stepFraction: Float,
    private val jumpFraction: Float,
    private val jumpMs: Long,
    private val random: Random = Random.Default,
    private val enableAdvancedFeatures: Boolean = false,
    private val campaignDurationMs: Long? = null,
    private val heartIntervalMs: Long? = null,
    private val steerLeadMs: Long = AppSettings().runnerSteerLeadMs.toLong(),
    private val heartProtectionMs: Long = AppSettings().heartRecoveryMs,
    private val crossTrackExtraMs: Long = (AppSettings().runnerCrossTrackExtraSeconds * 1000f).toLong(),
    private val obstacleCueMs: Long = (AppSettings().runnerObstacleCueSeconds * 1000f).toLong(),
    startZone: TrailZone = TrailZone.EMERALD_COAST,
    private val duckFraction: Float = AppSettings().runnerDuckPercent / 100f,
    private val motionTuning: BodyMotionTuning = DEFAULT_BODY_MOTION_TUNING,
    /** How strongly boosts, coins and later levels speed up the course itself, 0..1. */
    private val speedGain: Float = 0f,
    /** Where the road loops, in course milliseconds. Rows of obstacles leave room for them. */
    private val loops: TrailLoops? = null,
) {
    private val visualApproachMs: Long = if (enableAdvancedFeatures) (approachMs * 1.45f).toLong() else approachMs
    private val startMs = campaignDurationMs?.let(startZone::startMs) ?: 0L
    private var nextArrivalMs = startMs + approachMs
    private var spawnIndex = 0
    private var previousOnlyOpenLane: TrailLane? = null
    private var nextHeartAtMs = heartIntervalMs?.let { startMs + it } ?: Long.MAX_VALUE
    var runnersMissingHearts: Set<Int> = emptySet()
    private var pendingDebugZone: Int? = null
    private val pending = ArrayDeque<TrailObstacle>()
    private val pendingCoins = ArrayDeque<TrailCoin>()
    private val pendingItems = ArrayDeque<TrailTrackItem>()
    private val _events = mutableListOf<TrailEvent>()
    private val runnerMap = LinkedHashMap<Int, TrailRunner>(2)
    private val sortedRunners = ArrayList<TrailRunner>(2)
    private val stepGained = LinkedHashMap<Int, Int>(2)
    private val defaultRunner = TrailRunner(0, jumpMs)

    val obstacles: Iterable<TrailObstacle> get() = pending
    val coins: Iterable<TrailCoin> get() = pendingCoins
    val trackItems: Iterable<TrailTrackItem> get() = pendingItems
    val runners: List<TrailRunner> get() = sortedRunners
    val events: List<TrailEvent> get() = _events

    /** Playing time. Levels, jumps and power-ups run on it. */
    var elapsedMs = startMs
        private set

    /** The place on the course. It runs faster than the clock at speed, and everything on the road has its spot on it. */
    val courseMs: Long get() = course.toLong()
    var course = startMs.toDouble()
        private set
    /** Course milliseconds per millisecond. */
    var courseRate = 1f
        private set
    var trackScroll = 0f
        private set

    private val primary: TrailRunner
        get() = runnerMap[0] ?: sortedRunners.firstOrNull() ?: defaultRunner

    val lane: TrailLane get() = primary.lane
    val visualLaneOffset: Float get() = primary.visualLaneOffset
    val bankAngle: Float get() = primary.bankAngle
    val ducking: Boolean get() = primary.ducking
    val outcome: TrailOutcome? get() = primary.outcome
    val collisions: Int get() = primary.collisions
    val streak: Int get() = primary.streak
    val bestStreak: Int get() = primary.bestStreak
    val coinsCollected: Int get() = primary.coinsCollected
    val rings: Int get() = primary.rings
    val bonusPoints: Int get() = primary.bonusPoints
    val invulnerableMs: Long get() = primary.invulnerableMs
    val heldPowerUp: TrailPowerUp? get() = primary.heldPowerUp
    val boostMs: Long get() = primary.boostMs
    val turboSmashMs: Long get() = primary.turboSmashMs
    val magnetMs: Long get() = primary.magnetMs
    val shieldActive: Boolean get() = primary.shieldActive
    val hasProtectiveBubble: Boolean get() = primary.hasProtectiveBubble
    val stumbleMs: Long get() = primary.stumbleMs
    val zapFlashMs: Long get() = primary.zapFlashMs
    val zapTargetLane: TrailLane get() = primary.zapTargetLane
    val zapTargetDepth: Float get() = primary.zapTargetDepth
    val distanceMeters: Float get() = primary.distanceMeters
    val playerRank: Int get() = primary.rank

    val turboActive: Boolean get() = primary.turboActive(enableAdvancedFeatures)
    val jumpProgress: Float get() = primary.jumpProgress(elapsedMs, jumpMs)

    val wave: Int
        get() = if (campaignDurationMs != null) {
            (elapsedMs / (campaignDurationMs / TrailZone.entries.size)).toInt()
                .coerceIn(0, TrailZone.entries.lastIndex) + 1
        } else if (enableAdvancedFeatures) {
            when {
                elapsedMs >= 48_000L -> 3
                elapsedMs >= 22_000L -> 2
                else -> 1
            }
        } else {
            when {
                elapsedMs >= 55_000L -> 3
                elapsedMs >= 25_000L -> 2
                else -> 1
            }
        }

    val currentZone: TrailZone
        get() = TrailZone.entries[wave - 1]

    fun obstacleCue(obstacle: TrailObstacle): String? =
        obstacle.kind.cue.takeIf { obstacle.arrivesAtMs - courseMs in 1L..obstacleCueMs }

    val speedMultiplier: Float get() = primary.speedMultiplier(wave, enableAdvancedFeatures)
    val displayMph: Int get() = primary.displayMph(wave, enableAdvancedFeatures)

    fun runner(slot: Int): TrailRunner? = runnerMap[slot]
    fun hasRunner(slot: Int): Boolean = slot in runnerMap

    fun removeRunner(slot: Int) {
        if (runnerMap.remove(slot) != null) {
            rebuildSortedRunners()
            updateRanks(emitOvertake = false)
        }
    }

    fun setEliminated(slots: Set<Int>) {
        var changed = false
        for (r in sortedRunners) {
            val nowOut = r.slot in slots
            if (r.eliminated != nowOut) {
                r.eliminated = nowOut
                changed = true
            }
        }
        if (changed) updateRanks(emitOvertake = false)
    }

    fun calibrate(hipCenter: Point, height: Float) {
        calibrate(slot = 0, hipCenter = hipCenter, height = height, shoulderX = hipCenter.x, shoulderY = hipCenter.y - height)
    }

    fun calibrate(slot: Int, pose: MotionPose) {
        calibrate(slot, pose.hipCenter, pose.torsoHeight, pose.shoulderCenter.x, pose.shoulderCenter.y)
    }

    private fun calibrate(slot: Int, hipCenter: Point, height: Float, shoulderX: Float, shoulderY: Float) {
        val r = getOrCreateRunner(slot)
        // Use the last pose from the countdown so players have time to stand centered,
        // or initialize immediately when uncalibrated (such as when a 2nd player joins mid-game).
        if (r.origin == null || (pending.isEmpty() && elapsedMs == startMs)) {
            if (r.origin == null && elapsedMs > startMs) {
                var leadDist = 0f
                for (other in sortedRunners) {
                    if (other !== r && other.distanceMeters > leadDist) leadDist = other.distanceMeters
                }
                r.distanceMeters = leadDist
            }
            r.origin = hipCenter
            r.originShoulderX = shoulderX
            r.torsoHeight = height
            r.baselineY = hipCenter.y
            r.baselineShoulderY = shoulderY
            r.prevHipY = hipCenter.y
            r.prevShoulderY = shoulderY
            r.poseDtMs = 0L
            r.crouchTroughY = Float.NaN
            r.crouchTroughMs = -10_000L
            r.jumpArmed = true
            r.feet.reset()
            r.motion.reset()
            r.lastBodyTakeoffMs = Long.MIN_VALUE
        }
    }

    private fun getOrCreateRunner(slot: Int): TrailRunner {
        return runnerMap[slot] ?: TrailRunner(slot, jumpMs).also { r ->
            val z = pendingDebugZone
            if (z != null) {
                val baseDist = when (z) {
                    1 -> 0f
                    2 -> 800f
                    else -> 1600f
                }
                r.distanceMeters = baseDist + if (slot == 0) 0f else 14f
                if (z >= 2) {
                    r.rings = if (z == 2) 16 else 27
                    r.coinsCollected = r.rings
                    if (z == 2) r.boostMs = 3500L else r.shieldActive = true
                }
            }
            runnerMap[slot] = r
            rebuildSortedRunners()
            updateRanks(emitOvertake = false)
        }
    }

    private fun rebuildSortedRunners() {
        sortedRunners.clear()
        runnerMap.keys.sorted().forEach { key ->
            runnerMap[key]?.let { sortedRunners.add(it) }
        }
    }

    fun progress(obstacle: TrailObstacle): Float =
        (1f - (obstacle.arrivesAtMs - courseMs).toFloat() / approachMs).coerceIn(0f, 1f)

    fun coinProgress(coin: TrailCoin): Float =
        (1f - (coin.arrivesAtMs - courseMs).toFloat() / approachMs).coerceIn(0f, 1f)

    fun itemProgress(item: TrailTrackItem): Float =
        (1f - (item.arrivesAtMs - courseMs).toFloat() / approachMs).coerceIn(0f, 1f)

    /** Deeper visual progress spanning [visualApproachMs] so elevated camera views see upcoming waves further ahead. */
    fun visualProgress(arrivesAtMs: Long): Float =
        (1f - (arrivesAtMs - courseMs).toFloat() / visualApproachMs).coerceIn(0f, 1f)

    fun triggerPowerUp(slot: Int = 0): Boolean {
        val r = runnerMap[slot] ?: return false
        val powerUp = r.heldPowerUp ?: return false
        r.heldPowerUp = null
        applyPowerUp(r, powerUp)
        return true
    }

    internal fun debugSetZone(zone: Int) {
        val clamped = zone.coerceIn(1, if (campaignDurationMs == null) 3 else TrailZone.entries.size)
        pendingDebugZone = if (sortedRunners.isEmpty()) clamped else null
        elapsedMs = campaignDurationMs?.let { it / TrailZone.entries.size * (clamped - 1) } ?: when (clamped) {
            1 -> 0L
            2 -> 23_000L
            else -> 49_000L
        }
        course = elapsedMs.toDouble()
        pending.clear()
        pendingCoins.clear()
        pendingItems.clear()
        previousOnlyOpenLane = null
        nextHeartAtMs = heartIntervalMs?.let { courseMs + it } ?: Long.MAX_VALUE
        spawnIndex = if (clamped == 1) 1 else 3
        nextArrivalMs = courseMs + (approachMs * 0.45f).toLong()
        val baseDist = when (clamped) {
            1 -> 0f
            2 -> 800f
            else -> 1600f
        }
        sortedRunners.forEachIndexed { idx, r ->
            r.distanceMeters = baseDist + if (idx == 0) 0f else 14f
            if (clamped >= 2) {
                r.rings = if (clamped == 2) 16 else 27
                r.coinsCollected = r.rings
                if (clamped == 2) r.boostMs = 3500L else r.shieldActive = true
            }
        }
        updateRanks(emitOvertake = false)
    }

    /** Advances all active players for this frame and returns points gained keyed by player slot. */
    fun advancePlayers(dtMs: Long, poses: Map<Int, MotionPose>): Map<Int, Int> {
        stepGained.clear()
        _events.clear()
        if (poses.isEmpty()) return stepGained

        val previousZone = currentZone
        advanceClocks(dtMs)

        if (enableAdvancedFeatures && currentZone != previousZone) {
            _events += TrailEvent(TrailEventType.ZONE_CHANGE, primary.lane, zone = wave)
        }

        for (slot in poses.keys.sorted()) {
            val pose = poses.getValue(slot)
            val existing = runnerMap[slot]
            if (existing?.eliminated == true) continue
            val r = existing ?: run {
                calibrate(slot, pose)
                runnerMap.getValue(slot)
            }
            checkNotNull(r.origin)
            stepGained[slot] = 0
            tickRunnerTimersAndInput(
                dtMs = dtMs,
                r = r,
                hipCenter = pose.hipCenter,
                shoulderY = pose.shoulderCenter.y,
                lean = pose.lean,
                poseTorsoHeight = pose.torsoHeight,
                handRaised = isAnyHandRaised(pose),
                pose = pose,
            )
        }

        spawnWavesIfNeeded()
        resolveCoins()
        resolveTrackItems()
        resolveObstacles()
        advanceDistances(dtMs)
        return stepGained
    }

    /** Advances the track with full upper-body pose for slot 0 (lean steering + raise hand power-ups). */
    fun advance(dtMs: Long, pose: MotionPose): Int {
        stepGained.clear()
        _events.clear()
        val r = runnerMap[0] ?: error("Calibrate slot 0 before advance")
        checkNotNull(r.origin)
        val previousZone = currentZone
        advanceClocks(dtMs)
        if (enableAdvancedFeatures && currentZone != previousZone) {
            _events += TrailEvent(TrailEventType.ZONE_CHANGE, r.lane, zone = wave)
        }
        stepGained[0] = 0
        tickRunnerTimersAndInput(
            dtMs = dtMs,
            r = r,
            hipCenter = pose.hipCenter,
            shoulderY = pose.shoulderCenter.y,
            lean = pose.lean,
            poseTorsoHeight = pose.torsoHeight,
            handRaised = isAnyHandRaised(pose),
            pose = pose,
        )
        spawnWavesIfNeeded()
        resolveCoins()
        resolveTrackItems()
        resolveObstacles()
        advanceDistances(dtMs)
        return stepGained[0] ?: 0
    }

    /** Advances the track using hip center only for slot 0. Returns total points gained. */
    fun advance(dtMs: Long, hipCenter: Point): Int {
        stepGained.clear()
        _events.clear()
        val r = runnerMap[0] ?: error("Calibrate slot 0 before advance")
        checkNotNull(r.origin)
        val previousZone = currentZone
        advanceClocks(dtMs)
        if (enableAdvancedFeatures && currentZone != previousZone) {
            _events += TrailEvent(TrailEventType.ZONE_CHANGE, r.lane, zone = wave)
        }
        stepGained[0] = 0
        tickRunnerTimersAndInput(
            dtMs = dtMs,
            r = r,
            hipCenter = hipCenter,
            shoulderY = hipCenter.y - r.torsoHeight,
            lean = 0f,
            poseTorsoHeight = r.torsoHeight,
            handRaised = false,
        )
        spawnWavesIfNeeded()
        resolveCoins()
        resolveTrackItems()
        resolveObstacles()
        advanceDistances(dtMs)
        return stepGained[0] ?: 0
    }

    private fun advanceClocks(dtMs: Long) {
        elapsedMs += dtMs
        val lead = sortedRunners.filterNot { it.eliminated }.maxByOrNull { it.speedMultiplier(wave, enableAdvancedFeatures) }
        val target = if (lead == null) 1f else {
            val boost = if (lead.boostMs > 0L) BOOST_RATE else 0f
            val steady = lead.speedMultiplier(wave, enableAdvancedFeatures) - (if (lead.boostMs > 0L) 0.55f else 0f) - 1f
            1f + speedGain * (steady * STEADY_RATE + boost)
        }
        courseRate += (target - courseRate) * (dtMs / (dtMs + RATE_FOLLOW_MS))
        course += dtMs * (if (speedGain == 0f) 1.0 else courseRate.toDouble())
    }

    /** Moves the next row behind a loop it would land in and fills the loop with coins instead. */
    private fun makeRoomForLoop(): Boolean {
        val start = loops?.near(nextArrivalMs.toFloat(), LOOP_ROOM_BEFORE_MS, LOOP_ROOM_AFTER_MS)?.toLong() ?: return false
        val length = loops.length.toLong()
        nextArrivalMs = start + length + LOOP_ROOM_AFTER_MS.toLong() + 1L
        previousOnlyOpenLane = null
        // Three short trails, each one lane over from the last.
        val lanes = listOf(TrailLane.CENTER, if (random.nextBoolean()) TrailLane.LEFT else TrailLane.RIGHT, TrailLane.CENTER)
        for (i in 0 until LOOP_COINS) {
            val at = start + length * (i + 1) / (LOOP_COINS + 1)
            if (at > courseMs) pendingCoins.addLast(TrailCoin(lanes[i * lanes.size / LOOP_COINS], at))
        }
        return true
    }

    private fun isAnyHandRaised(pose: MotionPose): Boolean {
        val threshold = pose.shoulderCenter.y - pose.torsoHeight * 0.32f
        val leftUp = pose.left.hand?.let { it.y < threshold } == true
        val rightUp = pose.right.hand?.let { it.y < threshold } == true
        return leftUp || rightUp
    }

    private fun tickRunnerTimersAndInput(
        dtMs: Long,
        r: TrailRunner,
        hipCenter: Point,
        shoulderY: Float,
        lean: Float,
        poseTorsoHeight: Float,
        handRaised: Boolean,
        pose: MotionPose? = null,
    ) {
        val start = checkNotNull(r.origin)
        if (r.invulnerableMs > 0L) r.invulnerableMs = (r.invulnerableMs - dtMs).coerceAtLeast(0L)
        if (r.boostMs > 0L) r.boostMs = (r.boostMs - dtMs).coerceAtLeast(0L)
        val hadTurboSmash = r.turboSmashMs > 0L
        if (r.turboSmashMs > 0L) r.turboSmashMs = (r.turboSmashMs - dtMs).coerceAtLeast(0L)
        if (hadTurboSmash && r.turboSmashMs == 0L) {
            r.invulnerableMs = maxOf(r.invulnerableMs, 350L)
        }
        if (r.magnetMs > 0L) r.magnetMs = (r.magnetMs - dtMs).coerceAtLeast(0L)
        if (r.stumbleMs > 0L) r.stumbleMs = (r.stumbleMs - dtMs).coerceAtLeast(0L)
        if (r.zapFlashMs > 0L) r.zapFlashMs = (r.zapFlashMs - dtMs).coerceAtLeast(0L)

        val airborne = r.jumpProgress(elapsedMs, jumpMs) < 1f
        val torso = r.torsoHeight.coerceAtLeast(1f)
        if (!enableAdvancedFeatures) {
            val raised = start.y - hipCenter.y >= torso * jumpFraction
            if (raised && !r.wasRaised) r.jumpStartedAtMs = elapsedMs
            r.wasRaised = raised
            r.ducking = false
        } else {
            r.poseDtMs += dtMs
            val poseMoved = !r.prevHipY.isFinite() || !r.prevShoulderY.isFinite() ||
                abs(hipCenter.y - r.prevHipY) >= 0.01f || abs(shoulderY - r.prevShoulderY) >= 0.01f
            val hipUpVel: Float
            val shoulderUpVel: Float
            if (poseMoved && r.prevHipY.isFinite() && r.prevShoulderY.isFinite() && r.poseDtMs > 0L) {
                val dtSec = ((pose?.sampleIntervalMs ?: r.poseDtMs) / 1000f).coerceIn(0.030f, 0.15f)
                hipUpVel = (r.prevHipY - hipCenter.y) / (torso * dtSec)
                shoulderUpVel = (r.prevShoulderY - shoulderY) / (torso * dtSec)
                r.prevHipY = hipCenter.y
                r.prevShoulderY = shoulderY
                r.poseDtMs = 0L
            } else {
                hipUpVel = 0f
                shoulderUpVel = 0f
                if (!r.prevHipY.isFinite()) r.prevHipY = hipCenter.y
                if (!r.prevShoulderY.isFinite()) r.prevShoulderY = shoulderY
            }
            // Both hips and shoulders must move upward together in a real jump.
            val upVel = minOf(hipUpVel, shoulderUpVel)

            val baseY = if (r.baselineY > 0f) r.baselineY else start.y
            val baseShoulderY = if (r.baselineShoulderY > 0f) r.baselineShoulderY else (baseY - torso)
            if (hipCenter.y > baseY + torso * 0.05f) {
                if (!r.crouchTroughY.isFinite() || hipCenter.y > r.crouchTroughY || elapsedMs - r.crouchTroughMs > 280L) {
                    r.crouchTroughY = hipCenter.y
                }
                r.crouchTroughMs = elapsedMs
            } else if (r.crouchTroughY.isFinite() && elapsedMs - r.crouchTroughMs > 280L) {
                r.crouchTroughY = Float.NaN
            }

            val liftAboveBase = (baseY - hipCenter.y) / torso
            val shoulderLift = (baseShoulderY - shoulderY) / torso
            val springFromCrouch = if (r.crouchTroughY.isFinite() && elapsedMs - r.crouchTroughMs <= 280L) {
                (r.crouchTroughY - hipCenter.y) / torso
            } else {
                0f
            }

            val highEnough = liftAboveBase >= jumpFraction * 0.72f && shoulderLift >= jumpFraction * 0.55f
            val fastTakeoff = upVel >= 0.95f &&
                liftAboveBase >= minOf(jumpFraction * 0.36f, 0.09f) &&
                shoulderLift >= minOf(jumpFraction * 0.30f, 0.07f)
            val crouchSpringTakeoff = upVel >= 1.10f && springFromCrouch >= 0.14f && liftAboveBase >= -0.04f
            val bodyJumpDetected = highEnough || fastTakeoff || crouchSpringTakeoff

            if (pose != null) {
                r.motion.update(dtMs, pose, motionTuning, airborne = airborne)
                r.feet.update(
                    nowMs = elapsedMs,
                    dtMs = dtMs,
                    pose = pose,
                    torso = torso,
                    standingStill = !airborne && !r.ducking && !bodyJumpDetected && abs(upVel) < 0.40f && abs(liftAboveBase) < 0.14f,
                )
            }
            if (bodyJumpDetected && r.jumpArmed && r.lastBodyTakeoffMs == Long.MIN_VALUE) {
                r.lastBodyTakeoffMs = elapsedMs
            }
            val bodyRoseRecently = r.lastBodyTakeoffMs != Long.MIN_VALUE && elapsedMs - r.lastBodyTakeoffMs <= 240L
            if (r.lastBodyTakeoffMs != Long.MIN_VALUE && !bodyRoseRecently) {
                r.lastBodyTakeoffMs = Long.MIN_VALUE
            }
            val feetVisible = r.feet.feetVisible(elapsedMs)
            val feetConfirmed = !feetVisible ||
                r.feet.liftedRecently(elapsedMs) ||
                (liftAboveBase >= jumpFraction * 1.15f && shoulderLift >= jumpFraction * 0.90f)
            // A push-off this fast has to leave the floor, so there is no need to wait for the feet.
            val jumpDetected = r.motion.takeoff || if (feetVisible) bodyRoseRecently && feetConfirmed else bodyJumpDetected

            val jProg = r.jumpProgress(elapsedMs, jumpMs)
            val canTriggerJump = !airborne || jProg >= 0.78f
            if (jumpDetected && r.jumpArmed && canTriggerJump) {
                r.jumpStartedAtMs = elapsedMs
                r.jumpArmed = false
                r.ducking = false
                r.crouchTroughY = Float.NaN
                r.lastBodyTakeoffMs = Long.MIN_VALUE
                r.feet.consumeLift()
            } else if ((liftAboveBase < jumpFraction * 0.32f && upVel <= 0.35f) || (jProg >= 0.65f && upVel < -0.25f)) {
                r.jumpArmed = true
            }
            r.wasRaised = jumpDetected

            val airborneAfterTrigger = r.jumpProgress(elapsedMs, jumpMs) < 1f
            // A moved camera shifts the whole picture, so when the legs are in view they have to look bent too.
            // Going down this fast is a duck, not the bounce of running on the spot, so act on where it is heading.
            val sinking = -r.motion.riseSpeed
            val sinkAhead = if (sinking >= DUCK_SPEED) sinking * motionTuning.leadMs / 1000f else 0f
            val droppedLow = hipCenter.y - baseY >= torso * (duckFraction - sinkAhead).coerceAtLeast(duckFraction * 0.4f)
            val low = if (pose == null || !r.motion.legsSeen) droppedLow
            else r.motion.lowered >= duckFraction * if (droppedLow) 0.3f else 1.25f
            r.ducking = low && upVel < 0.70f && !airborneAfterTrigger

            val feetPlanted = feetVisible && !r.feet.liftedRecently(elapsedMs)
            val maxDriftAdapt = if (feetPlanted) 0.35f else 0.14f
            if (!airborneAfterTrigger && !r.ducking && abs(upVel) < 0.40f && abs(liftAboveBase) < maxDriftAdapt) {
                val baseAlpha = (dtMs / 1800f).coerceIn(0f, 0.05f)
                r.baselineY = baseY + (hipCenter.y - baseY) * baseAlpha
                r.baselineShoulderY = baseShoulderY + (shoulderY - baseShoulderY) * baseAlpha
            } else if (r.baselineY <= 0f) {
                r.baselineY = baseY
                r.baselineShoulderY = baseShoulderY
            }
        }

        if (enableAdvancedFeatures && !airborne && !r.ducking && poseTorsoHeight > 0f) {
            val torsoAlpha = (dtMs / 1500f).coerceIn(0f, 0.08f)
            r.torsoHeight += (poseTorsoHeight - r.torsoHeight) * torsoAlpha
        }

        // Keep the countdown's center fixed even after a large sidestep.
        val hipShift = (hipCenter.x - start.x) / r.torsoHeight.coerceAtLeast(1f)

        if (enableAdvancedFeatures) {
            r.steering.update(dtMs, hipCenter.x, start.x, lean, r.torsoHeight.coerceAtLeast(1f), pose?.sampleIntervalMs, stepFraction, steerLeadMs)
            r.lane = r.steering.lane
            r.visualLaneOffset = r.steering.offset
            r.bankAngle = r.steering.bank
        } else {
            r.lane = when {
                hipShift <= -stepFraction -> TrailLane.LEFT
                hipShift >= stepFraction -> TrailLane.RIGHT
                else -> TrailLane.CENTER
            }
            val targetOffset = (r.lane.ordinal - TrailLane.CENTER.ordinal).toFloat()
            r.visualLaneOffset = targetOffset
            r.bankAngle = 0f
        }

        if (enableAdvancedFeatures && handRaised && !r.wasHandRaised && r.heldPowerUp != null) {
            addPoints(r.slot, triggerAndCollectPoints(r))
        }
        r.wasHandRaised = handRaised
    }

    private fun addPoints(slot: Int, pts: Int) {
        if (pts <= 0) return
        stepGained[slot] = (stepGained[slot] ?: 0) + pts
    }

    private fun triggerAndCollectPoints(r: TrailRunner): Int {
        val powerUp = r.heldPowerUp ?: return 0
        r.heldPowerUp = null
        return applyPowerUp(r, powerUp)
    }

    private fun applyPowerUp(r: TrailRunner, powerUp: TrailPowerUp): Int {
        when (powerUp) {
            TrailPowerUp.TURBO_BOOST -> {
                r.boostMs = maxOf(r.boostMs, 3000L)
                r.turboSmashMs = maxOf(r.turboSmashMs, 3000L)
                _events += TrailEvent(TrailEventType.POWERUP_USED, r.lane, points = 0, powerUp = powerUp, slot = r.slot)
                return 0
            }
            TrailPowerUp.LIGHTNING_ZAP -> {
                val minArrives = pending.firstOrNull()?.arrivesAtMs
                val targetLane = if (minArrives != null) {
                    val rowObs = pending.filter { it.arrivesAtMs == minArrives }
                    val bestLane = rowObs.firstOrNull { it.lane == r.lane }?.lane ?: rowObs.first().lane
                    pending.removeAll { it.arrivesAtMs == minArrives }
                    r.zapTargetDepth = visualProgress(minArrives).coerceIn(0.10f, 0.90f)
                    bestLane
                } else {
                    r.zapTargetDepth = 0.25f
                    r.lane
                }
                r.zapTargetLane = targetLane
                r.zapFlashMs = 520L
                r.boostMs = maxOf(r.boostMs, 1200L)
                r.turboSmashMs = maxOf(r.turboSmashMs, 1200L)
                r.bonusPoints += 3
                _events += TrailEvent(
                    TrailEventType.ZAP_BLAST,
                    targetLane,
                    points = 3,
                    powerUp = powerUp,
                    slot = r.slot,
                )
                return 3
            }
            TrailPowerUp.RING_MAGNET -> {
                r.magnetMs = maxOf(r.magnetMs, 5500L)
                r.shieldActive = true
                _events += TrailEvent(TrailEventType.POWERUP_USED, r.lane, points = 0, powerUp = powerUp, slot = r.slot)
                return 0
            }
        }
    }

    private fun spawnWavesIfNeeded() {
        val lookAheadMs = if (enableAdvancedFeatures) visualApproachMs else approachMs
        while (nextArrivalMs - lookAheadMs <= courseMs) {
            if (makeRoomForLoop()) continue
            if (!enableAdvancedFeatures) {
                val first = nextArrivalMs == approachMs
                val obstacleLane = if (first) TrailLane.CENTER else TrailLane.entries[random.nextInt(TrailLane.entries.size)]
                val kind = when {
                    first -> TrailObstacleKind.LOG
                    random.nextBoolean() -> TrailObstacleKind.LOG
                    else -> TrailObstacleKind.BOULDER
                }
                pending.addLast(TrailObstacle(obstacleLane, kind, nextArrivalMs))
                nextArrivalMs += spacingMs
                continue
            }

            val first = spawnIndex == 0
            val twoObstacles = !first && ((wave == 2 && random.nextFloat() < 0.45f) || (wave >= 3 && random.nextFloat() < 0.60f))
            val allLanes = TrailLane.entries
            val heartRow = !first && runnersMissingHearts.isNotEmpty() && nextArrivalMs >= nextHeartAtMs
            val openLane = when {
                first -> TrailLane.LEFT
                heartRow -> TrailLane.CENTER
                else -> allLanes[random.nextInt(allLanes.size)]
            }
            val blockedLanes = if (first) {
                listOf(TrailLane.CENTER)
            } else {
                val candidates = allLanes.filter { it != openLane }
                if (twoObstacles) candidates else listOf(candidates[random.nextInt(candidates.size)])
            }
            val previousLane = previousOnlyOpenLane
            if (twoObstacles && previousLane != null && abs(openLane.ordinal - previousLane.ordinal) == allLanes.lastIndex) {
                nextArrivalMs += crossTrackExtraMs
            }
            previousOnlyOpenLane = openLane.takeIf { twoObstacles }

            var hurdleLane: TrailLane? = null
            for (obsLane in blockedLanes) {
                val kind = when {
                    first && startMs == 0L -> TrailObstacleKind.LOG
                    wave > 3 && obsLane == blockedLanes.first() -> currentZone.signature
                    wave >= 2 && random.nextFloat() < 0.28f -> TrailObstacleKind.VINE
                    random.nextBoolean() -> TrailObstacleKind.LOG
                    else -> TrailObstacleKind.BOULDER
                }
                if (kind == TrailObstacleKind.LOG && hurdleLane == null) hurdleLane = obsLane
                pending.addLast(TrailObstacle(obsLane, kind, nextArrivalMs))
            }

            if (heartRow) {
                pendingItems.addLast(TrailTrackItem(TrailLane.CENTER, TrailTrackItemKind.HEART, nextArrivalMs))
                nextHeartAtMs = nextArrivalMs + checkNotNull(heartIntervalMs)
            } else if (!first) {
                if (hurdleLane != null && random.nextFloat() < 0.65f) {
                    for (offset in listOf(-180L, -90L, 0L, 90L, 180L)) {
                        val t = (nextArrivalMs + offset).coerceAtLeast(courseMs + 1L)
                        pendingCoins.addLast(TrailCoin(hurdleLane, t, elevated = true))
                    }
                } else if (random.nextFloat() < 0.72f) {
                    for (offset in listOf(-240L, -120L, 0L, 120L, 240L)) {
                        val t = (nextArrivalMs + offset).coerceAtLeast(courseMs + 1L)
                        pendingCoins.addLast(TrailCoin(openLane, t, elevated = false))
                    }
                }

                val dashRow = spawnIndex >= 2 && spawnIndex % 3 == 0
                val itemRow = !dashRow && spawnIndex >= 3 && spawnIndex % 4 == 1
                if (dashRow) {
                    pendingItems.addLast(TrailTrackItem(openLane, TrailTrackItemKind.DASH_PAD, nextArrivalMs))
                } else if (itemRow) {
                    val chosen = pickPowerUpForBox()
                    pendingItems.addLast(TrailTrackItem(openLane, TrailTrackItemKind.ITEM_BOX, nextArrivalMs, chosen))
                }
            }

            spawnIndex++
            val waveGap = when {
                wave >= 3 -> (spacingMs * 0.84f).toLong().coerceAtLeast(920L)
                wave == 2 -> (spacingMs * 0.92f).toLong().coerceAtLeast(1050L)
                else -> spacingMs
            }
            nextArrivalMs += waveGap
        }
    }

    private fun pickPowerUpForBox(): TrailPowerUp =
        TrailPowerUp.entries[random.nextInt(TrailPowerUp.entries.size)]

    private fun resolveCoins() {
        while (pendingCoins.isNotEmpty() && pendingCoins.first().arrivesAtMs <= courseMs) {
            val coin = pendingCoins.removeFirst()
            for (r in sortedRunners) {
                if (r.eliminated) continue
                val airborne = r.jumpProgress(elapsedMs, jumpMs) < 1f
                val pulledByMagnet = enableAdvancedFeatures && r.magnetMs > 0L
                if (pulledByMagnet || (coin.lane == r.lane && (!coin.elevated || airborne))) {
                    r.coinsCollected++
                    r.rings++
                    r.bonusPoints++
                    addPoints(r.slot, 1)
                    _events += TrailEvent(TrailEventType.COIN, if (pulledByMagnet) r.lane else coin.lane, 1, slot = r.slot)
                }
            }
        }
    }

    private fun resolveTrackItems() {
        while (pendingItems.isNotEmpty() && pendingItems.first().arrivesAtMs <= courseMs) {
            val item = pendingItems.removeFirst()
            for (r in sortedRunners) {
                if (r.eliminated || item.lane != r.lane) continue
                when (item.kind) {
                    TrailTrackItemKind.HEART -> {
                        if (r.slot in runnersMissingHearts && r.collisions > 0) {
                            r.collisions--
                            _events += TrailEvent(TrailEventType.HEART_PICKUP, r.lane, slot = r.slot)
                        }
                    }
                    TrailTrackItemKind.DASH_PAD -> {
                        r.boostMs = maxOf(r.boostMs, 1600L)
                        r.turboSmashMs = maxOf(r.turboSmashMs, 1600L)
                        r.bonusPoints += 2
                        addPoints(r.slot, 2)
                        _events += TrailEvent(TrailEventType.BOOST_PAD, r.lane, 2, slot = r.slot)
                    }
                    TrailTrackItemKind.ITEM_BOX -> {
                        val nextPower = item.powerUp ?: pickPowerUpForBox()
                        if (r.heldPowerUp != null) {
                            addPoints(r.slot, triggerAndCollectPoints(r))
                        }
                        r.heldPowerUp = nextPower
                        _events += TrailEvent(TrailEventType.POWERUP_PICKUP, r.lane, 0, powerUp = nextPower, slot = r.slot)
                    }
                }
            }
        }
    }

    private fun resolveObstacles() {
        while (pending.isNotEmpty() && pending.first().arrivesAtMs <= courseMs) {
            val obstacle = pending.removeFirst()
            for (r in sortedRunners) {
                if (r.eliminated) continue
                val airborne = r.jumpProgress(elapsedMs, jumpMs) < 1f
                val inSameLane = obstacle.lane == r.lane
                val clearedByHop = obstacle.kind == TrailObstacleKind.LOG && inSameLane && airborne
                val clearedByDuck = obstacle.kind == TrailObstacleKind.VINE && inSameLane && r.ducking
                val smashedByTurbo = enableAdvancedFeatures && inSameLane && r.turboSmashMs > 0L && !clearedByHop && !clearedByDuck
                val safe = !inSameLane || clearedByHop || clearedByDuck

                when {
                    smashedByTurbo -> {
                        r.outcome = TrailOutcome.CLEARED
                        r.streak++
                        r.bestStreak = maxOf(r.bestStreak, r.streak)
                        val pts = 2
                        addPoints(r.slot, pts)
                        _events += TrailEvent(TrailEventType.SMASH, r.lane, pts, slot = r.slot)
                    }
                    safe -> {
                        r.outcome = TrailOutcome.CLEARED
                        val wasTurbo = r.turboActive(enableAdvancedFeatures)
                        r.streak++
                        r.bestStreak = maxOf(r.bestStreak, r.streak)
                        val pts = (if (r.turboActive(enableAdvancedFeatures)) 2 else 1) +
                            (if (enableAdvancedFeatures && (clearedByHop || clearedByDuck)) 1 else 0)
                        addPoints(r.slot, pts)
                        when {
                            !wasTurbo && r.turboActive(enableAdvancedFeatures) ->
                                _events += TrailEvent(TrailEventType.TURBO_STARTED, r.lane, pts, slot = r.slot)
                            clearedByHop -> _events += TrailEvent(TrailEventType.STYLE_HOP, r.lane, pts, slot = r.slot)
                            clearedByDuck -> _events += TrailEvent(TrailEventType.SLIDE_CLEAR, r.lane, pts, slot = r.slot)
                            else -> _events += TrailEvent(TrailEventType.CLEARED, r.lane, pts, slot = r.slot)
                        }
                    }
                    r.invulnerableMs > 0L -> {
                        r.outcome = TrailOutcome.CLEARED
                    }
                    enableAdvancedFeatures && r.shieldActive -> {
                        r.shieldActive = false
                        r.invulnerableMs = maxOf(r.invulnerableMs, 1100L)
                        r.outcome = TrailOutcome.CLEARED
                        _events += TrailEvent(TrailEventType.SHIELD_BLOCK, r.lane, 0, slot = r.slot)
                    }
                    else -> {
                        r.collisions++
                        r.invulnerableMs = heartProtectionMs
                        r.streak = 0
                        r.outcome = TrailOutcome.HIT
                        val lost = if (enableAdvancedFeatures) minOf(r.rings, 6) else 0
                        if (enableAdvancedFeatures) {
                            r.rings -= lost
                            r.stumbleMs = 900L
                        }
                        _events += TrailEvent(TrailEventType.HIT, r.lane, 0, ringsLost = lost, slot = r.slot)
                    }
                }
            }
        }
    }

    private fun advanceDistances(dtMs: Long) {
        val dtSec = dtMs / 1000f
        var maxMult = 0f
        for (r in sortedRunners) {
            if (r.eliminated) continue
            val mult = r.speedMultiplier(wave, enableAdvancedFeatures)
            if (mult > maxMult) maxMult = mult
            r.distanceMeters += mult * dtSec * 42f
        }
        if (maxMult == 0f) maxMult = 1f
        trackScroll += maxMult * dtSec

        if (sortedRunners.size == 2) {
            val a = sortedRunners[0]
            val b = sortedRunners[1]
            if (!a.eliminated && !b.eliminated) {
                val diff = a.distanceMeters - b.distanceMeters
                if (diff > 55f) {
                    b.distanceMeters = a.distanceMeters - 55f
                } else if (diff < -55f) {
                    a.distanceMeters = b.distanceMeters - 55f
                }
            }
        }
        updateRanks(emitOvertake = enableAdvancedFeatures)
    }

    private fun updateRanks(emitOvertake: Boolean) {
        if (sortedRunners.size <= 1) {
            sortedRunners.firstOrNull()?.rank = 1
            return
        }
        val r0 = sortedRunners[0]
        val r1 = sortedRunners[1]
        val prev0 = r0.rank
        val prev1 = r1.rank
        when {
            r0.eliminated != r1.eliminated -> {
                r0.rank = if (r0.eliminated) 2 else 1
                r1.rank = if (r1.eliminated) 2 else 1
                return
            }
            r0.distanceMeters >= r1.distanceMeters -> {
                r0.rank = 1
                r1.rank = 2
            }
            else -> {
                r0.rank = 2
                r1.rank = 1
            }
        }
        if (!emitOvertake) return
        if (r0.rank == 1 && prev0 > 1) {
            r0.bonusPoints += 3
            addPoints(r0.slot, 3)
            _events += TrailEvent(TrailEventType.OVERTAKE, r0.lane, points = 3, rank = 1, slot = r0.slot)
        } else if (r1.rank == 1 && prev1 > 1) {
            r1.bonusPoints += 3
            addPoints(r1.slot, 3)
            _events += TrailEvent(TrailEventType.OVERTAKE, r1.lane, points = 3, rank = 1, slot = r1.slot)
        }
    }

    private companion object {
        /** Torso heights per second. */
        const val DUCK_SPEED = 1.3f

        /** At full gain, how much of the level and coin speed-up, and how much of a boost, reaches the course. */
        const val STEADY_RATE = 0.45f
        const val BOOST_RATE = 1f
        const val RATE_FOLLOW_MS = 260f
        const val LOOP_ROOM_BEFORE_MS = 700f
        const val LOOP_ROOM_AFTER_MS = 1_100f
        const val LOOP_COINS = 12
    }
}
