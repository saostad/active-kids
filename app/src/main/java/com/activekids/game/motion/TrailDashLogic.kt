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
    VINE("↓ DUCK", "↓ خم شو"),
    /** A hole across the whole road. */
    GAP("↑ JUMP", "↑ بپر");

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
    ZONE_CHANGE,
    /** A road of a fork was taken. */
    ROAD_TAKEN,
    LAUNCH,
    /** A jump in the middle of a flight. */
    TRICK,
    NEAR_MISS,
    SPRING,
    POT,
    FRIEND_FREED,
    TURBO_READY,
    CHECKPOINT,
    BOSS_APPEARS,
    BOSS_HURT,
    BOSS_DOWN,
    THROW_PICKUP,
    /** Something was kicked at a friend, or at the boss. */
    THROWN,
    /** A friend kicked something at this runner. */
    INCOMING,
    DODGED,
    /** Hit by a friend: tumbles for a moment, but loses no heart. */
    KNOCKED,
    /** What this runner kicked has hit. */
    FRIEND_HIT,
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

internal enum class TrailTrackItemKind {
    DASH_PAD, ITEM_BOX, HEART,
    /** Throws the runner high over whatever comes next. */
    SPRING,
    /** Breaks into coins. */
    POT,
    /** An animal in a bubble. */
    FRIEND,
    /** Flies at the boss when touched. */
    ORB,
    /** Something to kick at a friend. */
    THROW,
}

internal data class TrailTrackItem(
    val lane: TrailLane,
    val kind: TrailTrackItemKind,
    val arrivesAtMs: Long,
    val powerUp: TrailPowerUp? = null,
    val road: TrailRoad = TrailRoad.MAIN,
    val throwable: TrailThrow? = null,
)

enum class TrailZone private constructor(
    private val enTitle: String,
    private val faTitle: String,
    private val enSubtitle: String,
    private val faSubtitle: String,
    val accent: Long = 0xFF34D399,
    val sky: Long = 0xFF101C35,
    internal val signature: TrailObstacleKind = TrailObstacleKind.LOG,
    val flight: Boolean = false,
) {
    EMERALD_COAST("PALM COAST", "ساحل نخل", "Sunny Cliffs & Palms", "صخره‌های آفتابی و نخلستان"),
    SKY_SANCTUARY("CLOUD TEMPLE", "معبد ابرها", "Floating Ruins & Clouds", "خرابه‌های معلق میان ابرها"),
    NEON_SPEEDWAY("MYSTIC GROVE", "بیشه جادویی", "Moonlit Jungle & Temple Ruins", "جنگل مهتابی و معبد کهن"),
    GLACIER_PASS("GLACIER PASS", "گذرگاه یخی", "Ice Peaks", "قله‌های یخی", 0xFF93E5FF, 0xFF152D57, TrailObstacleKind.BOULDER),
    SNOW_METRO("SNOWLINE EXPRESS", "قطار شهر برفی", "Platforms & Rooftops", "سکو و سقف قطار", 0xFF47D9FC, 0xFF12356A, TrailObstacleKind.BOULDER),
    LANTERN_HARBOR("LANTERN HARBOR", "بندر فانوس", "Night Docks", "اسکله شبانه", 0xFFFFCF85, 0xFF123238, TrailObstacleKind.VINE),
    COPPER_MINE("COPPER RUN", "واگن معدن مس", "Ride the mine rails", "ریل‌های زیرزمینی", 0xFFFFBC4A, 0xFF482431, TrailObstacleKind.VINE),
    STARLIGHT_CIRCUIT("STARLIGHT CIRCUIT", "پیست ستارگان", "Orbital Skyline", "افق کهکشانی", 0xFFFF91D2, 0xFF15163C, TrailObstacleKind.VINE),
    JETSTREAM("JETSTREAM SKY", "پرواز جت", "Supersonic Canyon Flight", "پرواز مافوق صوت در دره‌ها", 0xFF35E6FF, 0xFF102448, TrailObstacleKind.BOULDER, flight = true),
    TIDAL_ISLES("TIDAL ISLES", "جزایر مد", "Cliffs, sailboats and a storm beacon", "صخره‌های ساحلی، قایق‌ها و فانوس دریایی", 0xFF42E5C5, 0xFF103858);

    val title: String get() = tr(enTitle, faTitle)
    val subtitle: String get() = tr(enSubtitle, faSubtitle)
    /** Ground assets are numbered independently of the flight chapter. */
    internal val sceneryNumber: Int get() = when (this) {
        JETSTREAM -> 5
        TIDAL_ISLES -> 9
        else -> ordinal + 1
    }

    companion object {
        val running: List<TrailZone> get() = entries.filterNot { it.flight }
    }
}

internal data class TrailEvent(
    val type: TrailEventType,
    val lane: TrailLane,
    val points: Int = 0,
    val powerUp: TrailPowerUp? = null,
    val zone: Int = 0,
    val ringsLost: Int = 0,
    val slot: Int = 0,
    val road: TrailRoadKind? = null,
    val obstacle: TrailObstacleKind? = null,
    val throwable: TrailThrow? = null,
    /** The friend on the other end of a throw. */
    val friend: Int = -1,
)

internal data class TrailObstacle(
    val lane: TrailLane, val kind: TrailObstacleKind, val arrivesAtMs: Long, val road: TrailRoad = TrailRoad.MAIN,
    /** When the boss threw it, in course milliseconds. */
    val thrownAtMs: Long? = null,
    val fullWidth: Boolean = false,
    val launchSide: Float = 0f,
) {
    fun blocks(at: TrailLane) = fullWidth || kind == TrailObstacleKind.GAP || lane == at
}
internal data class TrailCoin(
    val lane: TrailLane, val arrivesAtMs: Long, val elevated: Boolean = false, val road: TrailRoad = TrailRoad.MAIN,
    val height: Float = if (elevated) 2.35f else 0.95f,
)

/** The boss of an act: it runs ahead, throws things back, and is hit with what it drops. */
internal class TrailBoss(var hits: Int) {
    var left = hits
        internal set
    var lane = TrailLane.CENTER
        internal set
    /** Glides after [lane]: -1 left, 1 right. */
    var side = 0f
        internal set
    var shownMs = 0L
        internal set
    var hurtMs = 0L
        internal set
    var downMs = 0L
        internal set
    internal var attackInMs = 2_600L
    internal var attacks = 0
    val windingUp get() = left > 0 && attackInMs < 600L
}

internal class TrailRunner(val slot: Int, jumpMs: Long, kickFraction: Float, private val handDelayMs: Long) {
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
    internal val kick = TrailKick(kickFraction)
    internal var lastBodyTakeoffMs = Long.MIN_VALUE
    internal var wasHandRaised = false
    internal var leapMs = jumpMs
    internal var laneLeft: TrailLane? = null
    internal var laneLeftAtMs = 0L
    /** The side the runner was on last: -1 or 1. */
    internal var lastSide = 0
    internal var tricks = 0

    /** Style on the way to a free turbo, 0..1. */
    var charge = 0f
        internal set
    /** Thrown up by a spring. */
    var sprung = false
        internal set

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
    private var armedAtStart = false
    var reserve = 0
        private set
    var throwsMade = 0
        private set
    fun equipOnce(count: Int) {
        if (armedAtStart) return
        armedAtStart = true
        reserve = count
        if (heldThrow == null) reload()
    }

    fun spendThrow() {
        throwsMade++
        heldThrow = null
        reload()
    }

    private fun reload() {
        if (reserve == 0) return
        reserve--
        heldThrow = TrailThrow.entries[(slot + throwsMade) % TrailThrow.entries.size]
    }

    var heldThrow: TrailThrow? = null
        internal set
    /** Tumbling after a friend's hit: the time left, and what it was. */
    var knockedMs = 0L
        internal set
    var knockedBy: TrailThrow? = null
        internal set
    /** Without feet in the picture nobody can kick, so a raised hand throws as well. */
    val throwsByHand get() = kick.unseenMs > handDelayMs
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

    val hasProtectiveBubble: Boolean get() = shieldActive || turboSmashMs > 0L

    fun jumpProgress(elapsedMs: Long): Float = (elapsedMs - jumpStartedAtMs).toFloat() / leapMs

    fun turboActive(enableAdvancedFeatures: Boolean): Boolean =
        enableAdvancedFeatures && streak >= 5

    fun speedMultiplier(intensity: Int, enableAdvancedFeatures: Boolean): Float {
        val zoneBase = when (intensity) {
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
}

internal class TrailDashLogic(
    private val approachMs: Long,
    private val spacingMs: Long,
    private val stepFraction: Float,
    private val jumpFraction: Float,
    private val jumpMs: Long,
    private val random: Random = Random.Default,
    private val enableAdvancedFeatures: Boolean = false,
    private val stage: TrailStage? = null,
    /** Length of the whole act, and how much of it was played before the checkpoint this round starts at. */
    private val actMs: Long = 0L,
    private val startMs: Long = 0L,
    /** The place on the course this runner begins at. Whoever joins later begins where the others are. */
    startCourseMs: Long = startMs,
    checkpointBefore: Boolean = startMs > 0L,
    /** What the mission had counted at that checkpoint. */
    private val doneBefore: Int = 0,
    private val heartIntervalMs: Long? = null,
    private val steerLeadMs: Long = AppSettings().runnerSteerLeadMs.toLong(),
    private val heartProtectionMs: Long = AppSettings().heartRecoveryMs,
    private val crossTrackExtraMs: Long = (AppSettings().runnerCrossTrackExtraSeconds * 1000f).toLong(),
    private val obstacleCueMs: Long = (AppSettings().runnerObstacleCueSeconds * 1000f).toLong(),
    private val duckFraction: Float = AppSettings().runnerDuckPercent / 100f,
    private val motionTuning: BodyMotionTuning = DEFAULT_BODY_MOTION_TUNING,
    /** How strongly boosts, coins and later levels speed up the course itself, 0..1. */
    private val speedGain: Float = 0f,
    private val paceScale: Float = 1f,
    private val stumbleMsOnHit: Long = (AppSettings().runnerStumbleSeconds * 1000).toLong(),
    /** The forks, loops and jumps of the road. */
    private val plan: TrailPlan? = null,
    private val nearMissMs: Long = 0L,
    private val turboCharge: Int = AppSettings().runnerTurboCharge,
    private val friendEveryMs: Long = AppSettings().runnerFriendSeconds * 1000L,
    bossHits: Int = AppSettings().runnerBossHits,
    /** How often something to kick at a friend lies on the road. 0 turns it off. */
    private val throwEveryMs: Long = 0L,
    private val openingThrows: Int = 0,
    private val kickFraction: Float = AppSettings().runnerKickPercent / 100f,
    private val handDelayMs: Long = (AppSettings().runnerHandDelaySeconds * 1000f).toLong(),
    private val handHeight: Float = AppSettings().runnerHandHeightPercent / 100f,
    /** From the kick to the hit. */
    private val throwWarnMs: Long = (AppSettings().runnerThrowSeconds * 1000f).toLong(),
    private val knockMs: Long = (AppSettings().runnerKnockSeconds * 1000f).toLong(),
    /** After a hit nothing harms the runner for this long. */
    private val knockSafeMs: Long = (AppSettings().runnerKnockSafeSeconds * 1000f).toLong(),
) {
    private val visualApproachMs: Long = if (enableAdvancedFeatures) (approachMs * 1.45f).toLong() else approachMs
    private var nextArrivalMs = startCourseMs + approachMs
    private var spawnIndex = 0
    private var previousOnlyOpenLane: TrailLane? = null
    private var nextHeartAtMs = heartIntervalMs?.let { startCourseMs + it } ?: Long.MAX_VALUE
    var runnersMissingHearts: Set<Int> = emptySet()
    private var pendingDebugZone: Int? = null
    private val pending = ArrayDeque<TrailObstacle>()
    private val pendingCoins = ArrayDeque<TrailCoin>()
    private val pendingItems = ArrayDeque<TrailTrackItem>()
    private val _events = mutableListOf<TrailEvent>()
    private val runnerMap = LinkedHashMap<Int, TrailRunner>(2)
    private val sortedRunners = ArrayList<TrailRunner>(2)
    private val stepGained = LinkedHashMap<Int, Int>(2)
    private val defaultRunner = TrailRunner(0, jumpMs, kickFraction, handDelayMs)

    private var section: TrailSection? = null
    private var launched = false
    private var nextFriendAtMs = startCourseMs + friendEveryMs / 2
    private var friends = 0
    private var nextThrowAtMs = startCourseMs + throwEveryMs / 2
    /** Friends run along, so there is somebody to kick things at. */
    var rivals = false
    private val _incoming = ArrayList<TrailIncoming>()
    val incoming: List<TrailIncoming> get() = _incoming
    fun retireThrowsFrom(slot: Int) { _incoming.removeAll { it.by == slot } }
    var checkpointPassed = checkpointBefore
        private set

    /** The road the runner is on. */
    var road = TrailRoad.MAIN
        private set
    var boss: TrailBoss? = null
        private set
    /** What the mission had counted at the checkpoint. */
    var doneAtCheckpoint = doneBefore
        private set

    /** Coins, freed animals or hits on the boss so far. */
    val missionDone: Int
        get() = when (stage?.mission) {
            null -> 0
            TrailMission.COINS -> doneBefore + sortedRunners.sumOf { it.coinsCollected }
            TrailMission.FRIENDS -> doneBefore + friends
            // The last hit counts when the boss has fallen.
            TrailMission.BOSS -> boss?.let { it.hits - maxOf(it.left, if (it.downMs > 0L) 1 else 0) } ?: 0
            TrailMission.FLIGHT -> 0
        }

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
    var course = startCourseMs.toDouble()
        private set
    /** Course milliseconds per millisecond when nothing holds the runner up. */
    private var pace = 1f
    /** 1, or less while a runner tumbles. */
    private var drag = 1f
    /** Course milliseconds per millisecond. */
    val courseRate get() = pace * drag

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

    val turboActive: Boolean get() = primary.turboActive(enableAdvancedFeatures)
    val jumpProgress: Float get() = primary.jumpProgress(elapsedMs)

    val wave: Int
        get() = if (stage != null) {
            stage.zone.ordinal + 1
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

    private val intensity get() = stage?.intensity ?: wave

    val currentZone: TrailZone
        get() = TrailZone.entries[wave - 1]

    fun obstacleCue(obstacle: TrailObstacle): String? =
        obstacle.kind.cue.takeIf { obstacle.arrivesAtMs - courseMs in 1L..obstacleCueMs }

    val speedMultiplier: Float get() = primary.speedMultiplier(intensity, enableAdvancedFeatures)

    fun runner(slot: Int): TrailRunner? = runnerMap[slot]
    fun hasRunner(slot: Int): Boolean = slot in runnerMap

    fun setEliminated(slots: Set<Int>) {
        for (r in sortedRunners) r.eliminated = r.slot in slots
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
        return runnerMap[slot] ?: TrailRunner(slot, jumpMs, kickFraction, handDelayMs).also { r ->
            val z = pendingDebugZone
            if (z != null) {
                if (z >= 2) {
                    r.rings = if (z == 2) 16 else 27
                    r.coinsCollected = r.rings
                    if (z == 2) r.boostMs = 3500L else r.shieldActive = true
                }
            }
            runnerMap[slot] = r
            rebuildSortedRunners()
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
        val clamped = zone.coerceIn(1, 3)
        pendingDebugZone = if (sortedRunners.isEmpty()) clamped else null
        elapsedMs = when (clamped) {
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
        for (r in sortedRunners) {
            if (clamped >= 2) {
                r.rings = if (clamped == 2) 16 else 27
                r.coinsCollected = r.rings
                if (clamped == 2) r.boostMs = 3500L else r.shieldActive = true
            }
        }
    }

    /** Whether something on [on] that arrives at [arrivesAtMs] lies on the runners' way, as far as that is known yet. */
    fun onPath(on: TrailRoad, arrivesAtMs: Long): Boolean {
        val there = plan?.at(arrivesAtMs * plan.metresPerMs) ?: return on == TrailRoad.MAIN
        return on == when {
            there === section -> road
            !there.splits || there.kind == TrailSpecial.HIGH_ROAD -> TrailRoad.MAIN
            else -> choose(there)
        }
    }

    /** The next fork within sight and the road it would be right now. */
    val aim: Pair<TrailSection, TrailRoad>?
        get() {
            val here = place
            val next = plan?.after(here, within = AIM_METRES) { it.splits } ?: return null
            return next to choose(next)
        }

    /** Metres from the start of the course. */
    private val place get() = (course * (plan?.metresPerMs ?: 0f)).toFloat()
    private val leader get() = sortedRunners.firstOrNull { !it.eliminated } ?: primary

    /** Whether the road itself carries the runners through the air. */
    val flying get() = plan?.flying(road, place) == true
    private fun airborne(r: TrailRunner) = r.jumpProgress(elapsedMs) < 1f || flying

    private fun choose(fork: TrailSection): TrailRoad {
        val r = leader
        val side = if (abs(r.visualLaneOffset) > 0.08f) r.visualLaneOffset else r.lastSide.toFloat()
        return fork.choose(r.lane, side, r.jumpProgress(elapsedMs) < 1f)
    }

    private fun followRoad() {
        val plan = plan ?: return
        val here = place
        val now = plan.at(here)
        fun took(on: TrailRoad) {
            road = on
            _events += TrailEvent(TrailEventType.ROAD_TAKEN, leader.lane, slot = leader.slot, road = now?.roads?.get(on))
        }
        if (now !== section) {
            section = now
            road = TrailRoad.MAIN
            launched = false
            sortedRunners.forEach { it.tricks = 0 }
            if (now != null && now.splits && now.kind != TrailSpecial.HIGH_ROAD) took(choose(now))
        }
        if (now == null) return
        // A jump that comes a moment late still counts.
        if (now.kind == TrailSpecial.HIGH_ROAD && road == TrailRoad.MAIN && here <= now.start + LATE_JUMP_METRES && choose(now) == now.sky) took(checkNotNull(now.sky))
        if (now.kind == TrailSpecial.BIG_JUMP && !launched && now.flying(road, here)) {
            launched = true
            for (r in sortedRunners) if (!r.eliminated) r.boostMs = maxOf(r.boostMs, LAUNCH_BOOST_MS)
            _events += TrailEvent(TrailEventType.LAUNCH, leader.lane, slot = leader.slot)
        }
    }

    /** Good style fills the charge; a full one is a turbo for free. */
    private fun style(r: TrailRunner, worth: Int) {
        if (plan == null || turboCharge <= 0) return
        r.charge += worth / turboCharge.toFloat()
        if (r.charge < 1f || r.heldPowerUp != null) {
            r.charge = r.charge.coerceAtMost(1f)
            return
        }
        r.charge = 0f
        r.heldPowerUp = TrailPowerUp.TURBO_BOOST
        _events += TrailEvent(TrailEventType.TURBO_READY, r.lane, powerUp = r.heldPowerUp, slot = r.slot)
    }

    /** Where the arches stand, in course milliseconds. Known once they come into view; from then on they stay put. */
    var checkpointAt: Long? = null
        private set
    var finishAt: Long? = null
        private set

    /** The place on the course that will be reached in [ms], but never on a special stretch. */
    private fun arch(ms: Long): Long {
        val at = (course + ms * pace).toLong()
        val there = plan?.near(at * plan.metresPerMs, ARCH_ROOM, ARCH_ROOM) ?: return at
        return ((there.end + ARCH_ROOM) / plan.metresPerMs).toLong() + 1L
    }

    private fun passCheckpoint() {
        if (stage == null) return
        val toEnd = actMs - elapsedMs
        if (finishAt == null && toEnd < ARCH_IN_SIGHT_MS) finishAt = arch((toEnd - FINISH_EARLY_MS).coerceAtLeast(0L))
        if (checkpointPassed) return
        val toCheckpoint = actMs / 2 - elapsedMs
        if (checkpointAt == null && toCheckpoint < ARCH_IN_SIGHT_MS) checkpointAt = arch(toCheckpoint.coerceAtLeast(0L))
        if (courseMs < (checkpointAt ?: return)) return
        checkpointPassed = true
        doneAtCheckpoint = missionDone
        _events += TrailEvent(TrailEventType.CHECKPOINT, leader.lane, slot = leader.slot)
        for (r in sortedRunners) if (r.slot in runnersMissingHearts && r.collisions > 0) {
            r.collisions--
            _events += TrailEvent(TrailEventType.HEART_PICKUP, r.lane, slot = r.slot)
        }
    }

    private val bossTime get() = stage?.mission == TrailMission.BOSS && checkpointPassed

    private fun runBoss(dtMs: Long) {
        if (!bossTime) return
        val now = boss ?: run {
            // The last fork and the last row come first.
            if (section != null || plan?.after(place) != null || pending.isNotEmpty()) return
            val left = bossHits - hitsElsewhere
            if (left <= 0) return
            _events += TrailEvent(TrailEventType.BOSS_APPEARS, TrailLane.CENTER)
            TrailBoss(bossHits).also {
                it.left = left
                boss = it
            }
        }
        now.shownMs += dtMs
        now.hurtMs = (now.hurtMs - dtMs).coerceAtLeast(0L)
        if (now.left == 0) {
            now.downMs = (now.downMs - dtMs).coerceAtLeast(0L)
            return
        }
        val target = now.lane.ordinal - 1f
        val step = dtMs * BOSS_LANES_PER_MS
        now.side += (target - now.side).coerceIn(-step, step)
        now.attackInMs -= dtMs
        if (now.attackInMs > 0L) return
        val angry = 1f - now.left / now.hits.toFloat()
        now.attackInMs = (BOSS_REST_MS * (1f - 0.35f * angry)).toLong()
        now.attacks++
        val arrives = courseMs + (BOSS_THROW_MS * pace).toLong()
        val kinds = listOf(TrailObstacleKind.LOG, TrailObstacleKind.BOULDER, TrailObstacleKind.VINE)
        val free = TrailLane.entries.filter { it != now.lane }.shuffled(random)
        pending += TrailObstacle(now.lane, kinds[random.nextInt(kinds.size)], arrives, thrownAtMs = courseMs, launchSide = now.side)
        // Tired bosses throw two at once. One lane always stays open.
        if (angry >= 0.5f) pending += TrailObstacle(free[0], kinds[random.nextInt(kinds.size)], arrives, thrownAtMs = courseMs, launchSide = now.side)
        pendingCoins += (1..5).map { TrailCoin(free[1], arrives + it * 90L) }
        // On a short act the usual alternating drops can leave the last orb
        // beyond the finish. Reserve the pickup flight and the boss's fall.
        val orbArrival = arrives + 620L
        val timeForAttacks = actMs - elapsedMs - BOSS_FALL_MS - (orbArrival - courseMs) / courseRate
        val needsEveryDrop = timeForAttacks < now.left * 2 * BOSS_REST_MS
        if (now.attacks % 2 == 0 || needsEveryDrop) {
            pendingItems += TrailTrackItem(free[1], TrailTrackItemKind.ORB, orbArrival)
        }
        // It keeps an eye on the runner.
        now.lane = if (random.nextFloat() < 0.6f) leader.lane else TrailLane.entries[random.nextInt(3)]
    }

    private fun hurtBoss(r: TrailRunner, with: TrailThrow? = null) {
        val now = boss ?: return
        if (now.left == 0) return
        r.bonusPoints += 5
        addPoints(r.slot, 5)
        _events += TrailEvent(TrailEventType.BOSS_HURT, now.lane, 5, slot = r.slot, throwable = with)
        weaken(now, r.slot)
    }

    private fun weaken(now: TrailBoss, by: Int) {
        now.left--
        now.hurtMs = 900L
        if (now.left > 0) return
        now.downMs = BOSS_FALL_MS
        pending.clear()
        _events += TrailEvent(TrailEventType.BOSS_DOWN, now.lane, slot = by)
    }

    /** Hits the boss can take. It gets stronger when a friend joins the fight, never weaker, and stays down once beaten. */
    var bossHits = bossHits
        set(value) {
            val now = boss
            if (now != null) {
                if (now.left == 0 || value <= now.hits) return
                now.left += value - now.hits
                now.hits = value
            }
            field = value
        }

    /** What other players' hits took from the boss before it came into view here. */
    private var hitsElsewhere = 0
    val bossHitsTaken get() = boss?.let { it.hits - it.left } ?: hitsElsewhere

    /** Player [by], on a road of their own, hit the boss that everybody fights. */
    fun hitElsewhere(by: Int) {
        val now = boss
        if (now == null) hitsElsewhere++ else if (now.left > 0) weaken(now, by)
    }

    /** Someone who was away goes on where they stopped, but the act's clock ran on without them. */
    fun rejoin(slot: Int, pose: MotionPose, nowMs: Long) {
        val r = runnerMap[slot] ?: return
        r.origin = null
        calibrate(slot, pose)
        r.invulnerableMs = maxOf(r.invulnerableMs, REJOIN_SAFE_MS)
        _incoming.clear()
        // The finish was set for a runner who kept running.
        if (nowMs - elapsedMs > REJOIN_SAFE_MS) finishAt = null
        elapsedMs = maxOf(elapsedMs, nowMs)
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
            if (rivals && throwEveryMs > 0L) r.equipOnce(openingThrows)
            stepGained[slot] = 0
            tickRunnerTimersAndInput(
                dtMs = dtMs,
                r = r,
                hipCenter = pose.hipCenter,
                shoulderY = pose.shoulderCenter.y,
                lean = pose.lean,
                poseTorsoHeight = pose.torsoHeight,
                handRaised = pose.throwHandRaised(handHeight),
                pose = pose,
            )
        }

        followRoad()
        passCheckpoint()
        runBoss(dtMs)
        spawnWavesIfNeeded()
        resolveCoins()
        resolveTrackItems()
        resolveObstacles()
        resolveIncoming(dtMs)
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
            handRaised = pose.throwHandRaised(handHeight),
            pose = pose,
        )
        followRoad()
        passCheckpoint()
        runBoss(dtMs)
        spawnWavesIfNeeded()
        resolveCoins()
        resolveTrackItems()
        resolveObstacles()
        resolveIncoming(dtMs)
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
        followRoad()
        passCheckpoint()
        runBoss(dtMs)
        spawnWavesIfNeeded()
        resolveCoins()
        resolveTrackItems()
        resolveObstacles()
        resolveIncoming(dtMs)
        return stepGained[0] ?: 0
    }

    private fun advanceClocks(dtMs: Long) {
        elapsedMs += dtMs
        val lead = sortedRunners.filterNot { it.eliminated }.maxByOrNull { it.speedMultiplier(intensity, enableAdvancedFeatures) }
        val target = if (lead == null) 1f else {
            val boost = if (lead.boostMs > 0L) BOOST_RATE else 0f
            val steady = lead.speedMultiplier(intensity, enableAdvancedFeatures) - (if (lead.boostMs > 0L) 0.55f else 0f) - 1f
            1f + speedGain * (steady * STEADY_RATE + boost)
        }
        pace += (target * paceScale - pace) * (dtMs / (dtMs + RATE_FOLLOW_MS))
        val held = sortedRunners.any { it.knockedMs > 0L && !it.eliminated }
        drag += ((if (held) KNOCKED_DRAG else 1f) - drag) * (dtMs / (dtMs + if (held) FALL_MS else RATE_FOLLOW_MS))
        if (!held && drag > 0.995f) drag = 1f
        course += dtMs * courseRate.toDouble()
    }

    /** Moves the next row behind a special stretch it would land in and fills that one with things of its own. */
    private fun makeRoomForSpecial(): Boolean {
        val plan = plan ?: return false
        fun metres(ms: Float) = ms * plan.metresPerMs
        val found = plan.near(metres(nextArrivalMs.toFloat()), metres(ROOM_BEFORE_FORK_MS), metres(ROOM_AFTER_MS)) ?: return false
        if (!found.splits && metres(nextArrivalMs.toFloat()) < found.start - metres(ROOM_BEFORE_MS)) return false
        // Well past the end: one millisecond could be rounded away, and this stretch would be found and filled for ever.
        nextArrivalMs = ((found.end / plan.metresPerMs) + ROOM_AFTER_MS).toLong() + 10L
        previousOnlyOpenLane = null
        SectionFiller(found, plan.metresPerMs).fill()
        return true
    }

    /** Puts coins, obstacles and pickups on every road of a section. */
    private inner class SectionFiller(val section: TrailSection, val metresPerMs: Float) {
        private val coins = ArrayList<TrailCoin>()
        private val obstacles = ArrayList<TrailObstacle>()
        private val items = ArrayList<TrailTrackItem>()
        private var lastThrowMs = 0L

        private fun ms(metres: Float) = (metres / metresPerMs).toLong()
        private fun anyLane() = TrailLane.entries[random.nextInt(TrailLane.entries.size)]

        fun fill() {
            when (section.kind) {
                TrailSpecial.LOOP, TrailSpecial.CORKSCREW -> trail(section.start, section.end, STUNT_COINS)
                TrailSpecial.BIG_JUMP -> trail(section.start + TrailSection.RAMP + 2f, section.start + TrailSection.RAMP + section.flight - 2f, FLIGHT_COINS)
                else -> for ((road, kind) in section.roads) {
                    val lead = if (section.kind == TrailSpecial.HIGH_ROAD) TrailSection.LEAP + 8f else TrailSection.PART * 0.8f
                    road(road, kind, ms(section.start + lead), ms(section.end - lead))
                }
            }
            if (section.kind == TrailSpecial.HIGH_ROAD) {
                // Leads the eye up to the sky road. A jump at its foot reaches them.
                val sky = checkNotNull(section.sky)
                for (i in 1..9) coins += TrailCoin(TrailLane.CENTER, ms(section.start + i * TrailSection.LEAP / 10f), road = sky)
            }
            if (lastThrowMs > 0L) nextThrowAtMs = lastThrowMs + throwEveryMs
            pendingCoins += coins.filter { it.arrivesAtMs > courseMs }.sortedBy { it.arrivesAtMs }
            pending += obstacles.filter { it.arrivesAtMs > courseMs }.sortedBy { it.arrivesAtMs }
            pendingItems += items.filter { it.arrivesAtMs > courseMs }.sortedBy { it.arrivesAtMs }
        }

        /** Short rows of coins, each one lane over from the last. */
        private fun trail(from: Float, to: Float, count: Int) {
            val lanes = listOf(TrailLane.CENTER, if (random.nextBoolean()) TrailLane.LEFT else TrailLane.RIGHT, TrailLane.CENTER)
            for (i in 0 until count) coins += TrailCoin(lanes[i * lanes.size / count], ms(from + (to - from) * (i + 1) / (count + 1)))
        }

        private fun road(road: TrailRoad, kind: TrailRoadKind, from: Long, to: Long) {
            when (kind) {
                TrailRoadKind.COINS -> winding(road, from, to, hurdles = true)
                TrailRoadKind.RUSH -> {
                    var at = from
                    while (at + 1_500L < to) {
                        for (lane in TrailLane.entries) items += TrailTrackItem(lane, TrailTrackItemKind.DASH_PAD, at, road = road)
                        // Everything here is meant to be run through.
                        for (row in 1..3) {
                            val when0 = at + row * 480L
                            val open = anyLane()
                            for (lane in TrailLane.entries) {
                                if (lane == open || row == 2) items += TrailTrackItem(lane, TrailTrackItemKind.POT, when0, road = road)
                                else obstacles += TrailObstacle(lane, if (random.nextBoolean()) TrailObstacleKind.LOG else TrailObstacleKind.BOULDER, when0, road)
                            }
                        }
                        at += 2_900L
                    }
                    if (at + 500L < to) items += TrailTrackItem(anyLane(), TrailTrackItemKind.ITEM_BOX, to, pickPowerUpForBox(), road)
                }
                TrailRoadKind.CAVE -> {
                    val gap = maxOf(spacingMs, 1_350L)
                    var at = from + 500L
                    var row = 0
                    while (at < to) {
                        val duck = row % 2 == 0
                        val first = anyLane()
                        val kinds = if (duck) TrailObstacleKind.VINE else TrailObstacleKind.LOG
                        obstacles += TrailObstacle(first, kinds, at, road)
                        if (intensity >= 2) obstacles += TrailObstacle(TrailLane.entries.filter { it != first }.random(random), kinds, at, road)
                        for (i in 2..6) coins += TrailCoin(first, at + gap * i / 8, road = road)
                        if (row == 1) items += TrailTrackItem(anyLane(), TrailTrackItemKind.ITEM_BOX, at + gap * 7 / 8, pickPowerUpForBox(), road)
                        at += gap
                        row++
                    }
                }
                TrailRoadKind.SKY -> {
                    val holes = section.gaps.map(::ms)
                    winding(road, from, to, hurdles = false, holes = holes)
                    for (hole in holes) {
                        obstacles += TrailObstacle(TrailLane.CENTER, TrailObstacleKind.GAP, hole, road)
                        for (i in -2..2) coins += TrailCoin(TrailLane.CENTER, hole + i * 85L, elevated = true, road = road)
                    }
                    val heart = runnersMissingHearts.isNotEmpty()
                    items += TrailTrackItem(TrailLane.CENTER, if (heart) TrailTrackItemKind.HEART else TrailTrackItemKind.ITEM_BOX, (holes[0] + holes[1]) / 2, if (heart) null else pickPowerUpForBox(), road)
                }
            }
            if (stage?.mission == TrailMission.FRIENDS) freeSpot(road, from, to)?.let { (lane, at) ->
                items += TrailTrackItem(lane, TrailTrackItemKind.FRIEND, at, road = road)
                nextFriendAtMs = maxOf(nextFriendAtMs, at + friendEveryMs / 2)
            }
            // Every road of a fork has one, whichever the runner takes.
            if (throwDue(from)) freeSpot(road, from, to)?.let { (lane, at) ->
                items += TrailTrackItem(lane, TrailTrackItemKind.THROW, at, road = road, throwable = anyThrow())
                lastThrowMs = maxOf(lastThrowMs, at)
            }
        }

        private fun freeSpot(road: TrailRoad, from: Long, to: Long): Pair<TrailLane, Long>? {
            repeat(8) {
                val at = from + ((to - from) * (0.15f + 0.7f * random.nextFloat())).toLong()
                val lane = anyLane()
                if (obstacles.none { it.road == road && it.blocks(lane) && abs(it.arrivesAtMs - at) < 420L } && items.none { it.road == road && it.lane == lane && abs(it.arrivesAtMs - at) < 200L }) return lane to at
            }
            return null
        }

        /** A band of coins that winds over the lanes. */
        private fun winding(road: TrailRoad, from: Long, to: Long, hurdles: Boolean, holes: List<Long> = emptyList()) {
            var lane = 1
            var way = if (random.nextBoolean()) 1 else -1
            var i = 0
            var at = from
            while (at < to) {
                val hurdle = hurdles && i % 14 == 9
                if (hurdle) obstacles += TrailObstacle(TrailLane.entries[lane], TrailObstacleKind.LOG, at, road)
                val high = hurdles && i >= 7 && i % 14 in 8..10
                if (holes.none { abs(it - at) < 420L }) coins += TrailCoin(TrailLane.entries[lane], at, elevated = high, road = road)
                if (i % 14 == 5 || i % 14 == 13) {
                    if (lane + way !in 0..2) way = -way
                    lane += way
                    at += 260L
                }
                at += 130L
                i++
            }
        }
    }

    private fun throwDue(afterMs: Long) = rivals && throwEveryMs > 0L && afterMs >= nextThrowAtMs
    private fun anyThrow() = TrailThrow.entries[random.nextInt(TrailThrow.entries.size)]

    private fun friendDue(afterMs: Long) = stage?.mission == TrailMission.FRIENDS && afterMs >= nextFriendAtMs

    /** Small things between two rows, in the way of nobody: pots, springs and animals to free. */
    private fun scatter(afterMs: Long, gapMs: Long, openLane: TrailLane) {
        val plan = plan ?: return
        val middle = afterMs + gapMs / 2
        if (plan.near((middle + SPRING_MS) * plan.metresPerMs, SPRING_MS * 2 * plan.metresPerMs, 0f) != null) return
        val lane = TrailLane.entries[random.nextInt(TrailLane.entries.size)]
        when {
            friendDue(afterMs) -> {
                // Never further than one step from the way through the last row.
                val near = TrailLane.entries.filter { abs(it.ordinal - openLane.ordinal) <= 1 }
                pendingItems += TrailTrackItem(near[random.nextInt(near.size)], TrailTrackItemKind.FRIEND, middle)
                nextFriendAtMs = middle + friendEveryMs
            }
            throwDue(afterMs) -> {
                pendingItems += TrailTrackItem(openLane, TrailTrackItemKind.THROW, middle, throwable = anyThrow())
                nextThrowAtMs = middle + throwEveryMs
            }
            random.nextFloat() < 0.16f -> {
                pendingItems += TrailTrackItem(openLane, TrailTrackItemKind.SPRING, middle)
                for (i in 1..7) {
                    val share = i / 8f
                    pendingCoins += TrailCoin(openLane, middle + (SPRING_MS * share).toLong(), elevated = true, height = 1.1f + SPRING_METRES * 4f * share * (1f - share))
                }
            }
            random.nextFloat() < 0.45f -> for (l in TrailLane.entries) if (l == lane || random.nextFloat() < 0.35f) {
                pendingItems += TrailTrackItem(l, TrailTrackItemKind.POT, middle)
            }
        }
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
        if (r.knockedMs > 0L) r.knockedMs = (r.knockedMs - dtMs).coerceAtLeast(0L)

        val airborne = r.jumpProgress(elapsedMs) < 1f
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

            val jProg = r.jumpProgress(elapsedMs)
            val canTriggerJump = !airborne || jProg >= 0.78f
            if (jumpDetected && r.jumpArmed && canTriggerJump) {
                r.jumpStartedAtMs = elapsedMs
                r.leapMs = jumpMs
                r.sprung = false
                if (flying && r.tricks < MAX_TRICKS) {
                    r.tricks++
                    r.bonusPoints += 3
                    addPoints(r.slot, 3)
                    _events += TrailEvent(TrailEventType.TRICK, r.lane, 3, slot = r.slot)
                    style(r, 5)
                }
                r.jumpArmed = false
                r.ducking = false
                r.crouchTroughY = Float.NaN
                r.lastBodyTakeoffMs = Long.MIN_VALUE
                r.feet.consumeLift()
            } else if ((liftAboveBase < jumpFraction * 0.32f && upVel <= 0.35f) || (jProg >= 0.65f && upVel < -0.25f)) {
                r.jumpArmed = true
            }
            r.wasRaised = jumpDetected

            val airborneAfterTrigger = r.jumpProgress(elapsedMs) < 1f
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
            if (r.steering.lane != r.lane) {
                r.laneLeft = r.lane
                r.laneLeftAtMs = elapsedMs
                r.lane = r.steering.lane
                if (r.lane != TrailLane.CENTER) r.lastSide = r.lane.ordinal - TrailLane.CENTER.ordinal
            }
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

        if (enableAdvancedFeatures && handRaised && !r.wasHandRaised) {
            if (r.heldPowerUp != null) addPoints(r.slot, triggerAndCollectPoints(r))
            else if (r.throwsByHand) kickAway(r)
        }
        // In a jump both feet are up, and a tumbling runner has nothing to stand on.
        if (pose != null && r.kick.update(dtMs, pose, torso) && r.jumpProgress(elapsedMs) >= 1f && !r.ducking && r.knockedMs == 0L) kickAway(r)
        r.wasHandRaised = handRaised
    }

    private fun addPoints(slot: Int, pts: Int) {
        if (pts <= 0) return
        stepGained[slot] = (stepGained[slot] ?: 0) + pts
    }

    /** Whether a kick would hit anything now. */
    val hasTarget get() = rivals || boss?.let { it.left > 0 } == true

    private fun kickAway(r: TrailRunner) {
        val throwable = r.heldThrow ?: return
        if (!hasTarget) return
        r.spendThrow()
        // Together against the boss; at each other the rest of the time.
        val atBoss = boss?.let { it.left > 0 } == true
        _events += TrailEvent(TrailEventType.THROWN, r.lane, slot = r.slot, throwable = throwable, friend = if (atBoss) BOSS else -1)
        if (atBoss) hurtBoss(r, throwable)
    }

    /** A friend kicked [kind] from their place on the course at this runner. */
    fun receive(kind: TrailThrow, by: Int, fromCourseMs: Double, fromSide: Float): TrailIncoming {
        val soonest = courseMs + (throwWarnMs * pace).toLong()
        // Nobody can duck and jump at once, so it comes between two rows, and not in the middle of a loop or a flight.
        fun room(at: Long): Long {
            if (plan?.near(at * plan.metresPerMs, STUNT_ROOM, STUNT_ROOM)?.splits == false) return 0L
            val others = pending.asSequence().filter { onPath(it.road, it.arrivesAtMs) }.map { it.arrivesAtMs } + _incoming.asSequence().map { it.arrivesAtMs }
            return minOf(others.minOfOrNull { abs(it - at) } ?: ENOUGH_ROOM, ENOUGH_ROOM)
        }
        val arrives = (0L..LATEST_MS step 120L).map { soonest + it }.maxBy(::room)
        val shot = TrailIncoming(kind, by, fromCourseMs, fromSide, arrives, leader.lane)
        _incoming += shot
        _events += TrailEvent(TrailEventType.INCOMING, leader.lane, slot = leader.slot, throwable = kind, friend = by)
        return shot
    }

    /** What this runner kicked has hit [friend]. */
    fun hasHit(friend: Int, kind: TrailThrow, slot: Int): Int {
        val r = runnerMap[slot] ?: return 0
        r.bonusPoints += FRIEND_HIT_POINTS
        _events += TrailEvent(TrailEventType.FRIEND_HIT, r.lane, FRIEND_HIT_POINTS, slot = slot, throwable = kind, friend = friend)
        return FRIEND_HIT_POINTS
    }

    private fun resolveIncoming(dtMs: Long) {
        if (_incoming.isEmpty()) return
        val each = _incoming.iterator()
        while (each.hasNext()) {
            val it = each.next()
            it.ageMs += dtMs
            // A ball and a rocket keep after the runner. A bomb stays where it came down.
            if (it.arrivesAtMs - course > TrailIncoming.LOCK_MS * pace && (it.kind != TrailThrow.BOMB || it.flown < 1f)) it.lane = leader.lane
            val step = dtMs * INCOMING_LANES_PER_MS
            if (it.landingRoad == null) it.side += (it.lane.ordinal - 1f - it.side).coerceIn(-step, step)
            val remaining = (it.arrivesAtMs - courseMs).coerceAtLeast(0L) / courseRate
            it.trace?.let { mark -> mark.progress = maxOf(mark.progress, it.ageMs / (it.ageMs + remaining).coerceAtLeast(1f)) }
            if (it.shared || it.arrivesAtMs > courseMs) continue
            each.remove()
            for (r in sortedRunners) if (!r.eliminated) meet(r, it)
        }
    }

    fun removeBomb(shot: TrailIncoming) { _incoming.remove(shot) }

    fun passBomb(shot: TrailIncoming) {
        removeBomb(shot)
        if (!leader.eliminated) {
            style(leader, 4)
            addPoints(leader.slot, DODGE_POINTS)
            leader.bonusPoints += DODGE_POINTS
            _events += TrailEvent(TrailEventType.DODGED, leader.lane, DODGE_POINTS, slot = leader.slot,
                throwable = shot.kind, friend = shot.by)
        }
    }

    fun bombRoad(shot: TrailIncoming) = TrailRoad.entries.firstOrNull { onPath(it, shot.arrivesAtMs) } ?: TrailRoad.MAIN

    fun touchesBomb(shot: TrailIncoming): Boolean {
        if (airborne(leader) || !onPath(checkNotNull(shot.landingRoad), shot.arrivesAtMs)) return false
        return abs(leader.visualLaneOffset - shot.side) <= TrailSection.LANE_LINE / TrailWorld.LANE
    }

    fun detonate(shot: TrailIncoming, practice: Boolean) = meet(leader, shot, contact = true, practice = practice)

    private fun meet(r: TrailRunner, it: TrailIncoming, contact: Boolean = false, practice: Boolean = false) {
        val overIt = r.sprung && r.jumpProgress(elapsedMs) in 0.08f..0.92f
        val dodged = !contact && (r.lane != it.lane || overIt || when (it.kind) {
            TrailThrow.BALL -> airborne(r)
            TrailThrow.ROCKET -> r.ducking
            TrailThrow.BOMB -> airborne(r)
        })
        fun tell(type: TrailEventType, points: Int = 0, lost: Int = 0) {
            addPoints(r.slot, points)
            r.bonusPoints += points
            it.trace?.result = when (type) {
                TrailEventType.KNOCKED -> TrailAttack.Result.HIT
                TrailEventType.SHIELD_BLOCK -> TrailAttack.Result.SHIELD
                else -> TrailAttack.Result.EVADED
            }
            _events += TrailEvent(type, r.lane, points, ringsLost = lost, slot = r.slot, throwable = it.kind, friend = it.by)
        }
        when {
            practice -> tell(TrailEventType.SHIELD_BLOCK)
            dodged || r.turboSmashMs > 0L -> {
                style(r, 4)
                tell(TrailEventType.DODGED, DODGE_POINTS)
            }
            r.invulnerableMs > 0L -> tell(TrailEventType.DODGED)
            r.shieldActive -> {
                r.shieldActive = false
                r.invulnerableMs = maxOf(r.invulnerableMs, 1_100L)
                tell(TrailEventType.SHIELD_BLOCK)
            }
            else -> {
                val lost = minOf(r.rings, 6)
                r.rings -= lost
                r.streak = 0
                r.boostMs = 0L
                r.knockedMs = knockMs
                r.knockedBy = it.kind
                r.invulnerableMs = maxOf(r.invulnerableMs, knockMs + knockSafeMs)
                tell(TrailEventType.KNOCKED, lost = lost)
            }
        }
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
                val minArrives = pending.firstOrNull { it.kind != TrailObstacleKind.GAP && onPath(it.road, it.arrivesAtMs) }?.arrivesAtMs
                val targetLane = if (minArrives != null) {
                    val rowObs = pending.filter { it.arrivesAtMs == minArrives }
                    val bestLane = rowObs.firstOrNull { it.lane == r.lane }?.lane ?: rowObs.first().lane
                    pending.removeAll { it.arrivesAtMs == minArrives && it.kind != TrailObstacleKind.GAP }
                    r.zapTargetDepth = visualProgress(minArrives).coerceIn(0.10f, 0.90f)
                    bestLane
                } else {
                    r.zapTargetDepth = 0.25f
                    r.lane
                }
                _incoming.clear()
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
        // The boss has the road to itself, and the finish stands on a plain road.
        if (plan != null && stage != null) {
            val quiet = if (stage.mission == TrailMission.BOSS && !checkpointPassed) actMs / 2 - elapsedMs else if (bossTime) 0L else actMs - elapsedMs
            if (quiet < QUIET_MS) plan.stop(maxOf(place + CLEAR_METRES, place + quiet * pace * plan.metresPerMs - plan.longest))
        }
        while (nextArrivalMs - lookAheadMs <= courseMs) {
            if (bossTime && plan?.after(place) == null) break
            if (makeRoomForSpecial()) continue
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
            val metro = currentZone == TrailZone.SNOW_METRO
            val mine = currentZone == TrailZone.COPPER_MINE
            val twoObstacles = !first && (metro || (intensity == 2 && random.nextFloat() < 0.45f) || (intensity >= 3 && random.nextFloat() < 0.60f))
            val allLanes = TrailLane.entries
            val heartRow = !first && runnersMissingHearts.isNotEmpty() && nextArrivalMs >= nextHeartAtMs
            // A breaker spans the whole deck, a lowered sail demands a duck.
            // Keep all recovery rows free of compulsory moves.
            val crossing = if (currentZone == TrailZone.TIDAL_ISLES && !heartRow) {
                when (spawnIndex % 4) {
                    1 -> if (stage?.act == 2) TrailObstacleKind.VINE else TrailObstacleKind.LOG
                    3 -> if (stage?.act == 2) TrailObstacleKind.LOG else TrailObstacleKind.VINE
                    else -> null
                }
            } else null
            val openLane = when {
                first -> TrailLane.LEFT
                heartRow -> TrailLane.CENTER
                metro -> when (spawnIndex % 4) {
                    1 -> TrailLane.RIGHT
                    3 -> TrailLane.LEFT
                    else -> TrailLane.CENTER
                }
                else -> allLanes[random.nextInt(allLanes.size)]
            }
            val blockedLanes = if (first || crossing != null) {
                listOf(TrailLane.CENTER)
            } else {
                val candidates = allLanes.filter { it != openLane }
                if (twoObstacles) candidates else listOf(candidates[random.nextInt(candidates.size)])
            }
            val previousLane = previousOnlyOpenLane
            if (crossing == null && twoObstacles && previousLane != null && abs(openLane.ordinal - previousLane.ordinal) == allLanes.lastIndex) {
                nextArrivalMs += crossTrackExtraMs
            }
            previousOnlyOpenLane = openLane.takeIf { twoObstacles && crossing == null }

            var hurdleLane: TrailLane? = null
            for (obsLane in blockedLanes) {
                val kind = when {
                    crossing != null -> crossing
                    first && startMs == 0L -> TrailObstacleKind.LOG
                    metro && obsLane == blockedLanes.first() -> TrailObstacleKind.BOULDER
                    metro -> if (spawnIndex % 2 == 0) TrailObstacleKind.LOG else TrailObstacleKind.VINE
                    mine -> when ((spawnIndex + obsLane.ordinal) % 3) {
                        0 -> TrailObstacleKind.LOG
                        1 -> TrailObstacleKind.VINE
                        else -> TrailObstacleKind.BOULDER
                    }
                    wave > 3 && obsLane == blockedLanes.first() && random.nextBoolean() -> currentZone.signature
                    (intensity >= 2 || stage != null) && random.nextFloat() < 0.28f -> TrailObstacleKind.VINE
                    random.nextBoolean() -> TrailObstacleKind.LOG
                    else -> TrailObstacleKind.BOULDER
                }
                if (kind == TrailObstacleKind.LOG && hurdleLane == null) hurdleLane = obsLane
                pending.addLast(TrailObstacle(obsLane, kind, nextArrivalMs, fullWidth = crossing != null))
            }

            if (heartRow) {
                pendingItems.addLast(TrailTrackItem(TrailLane.CENTER, TrailTrackItemKind.HEART, nextArrivalMs))
                nextHeartAtMs = nextArrivalMs + checkNotNull(heartIntervalMs)
            } else if (crossing != null) {
                for (offset in listOf(-180L, -90L, 0L, 90L, 180L)) {
                    pendingCoins.addLast(TrailCoin(openLane, (nextArrivalMs + offset).coerceAtLeast(courseMs + 1L),
                        elevated = crossing == TrailObstacleKind.LOG))
                }
            } else if (!first) {
                if (!metro && hurdleLane != null && random.nextFloat() < 0.65f) {
                    for (offset in listOf(-180L, -90L, 0L, 90L, 180L)) {
                        val t = (nextArrivalMs + offset).coerceAtLeast(courseMs + 1L)
                        pendingCoins.addLast(TrailCoin(hurdleLane, t, elevated = true))
                    }
                } else if (metro || random.nextFloat() < 0.72f) {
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
                intensity >= 3 -> (spacingMs * 0.84f).toLong().coerceAtLeast(920L)
                intensity == 2 -> (spacingMs * 0.92f).toLong().coerceAtLeast(1050L)
                else -> spacingMs
            } + if (!first && friendDue(nextArrivalMs)) FRIEND_ROOM_MS else 0L
            if (!first) scatter(nextArrivalMs, waveGap, openLane)
            nextArrivalMs += waveGap
        }
        if (plan == null) return
        // Things from different sources overlap in time.
        if (pendingCoins.asSequence().zipWithNext().any { (a, b) -> a.arrivesAtMs > b.arrivesAtMs }) pendingCoins.sortBy { it.arrivesAtMs }
        if (pendingItems.asSequence().zipWithNext().any { (a, b) -> a.arrivesAtMs > b.arrivesAtMs }) pendingItems.sortBy { it.arrivesAtMs }
    }

    private fun pickPowerUpForBox(): TrailPowerUp =
        TrailPowerUp.entries[random.nextInt(TrailPowerUp.entries.size)]

    private fun resolveCoins() {
        while (pendingCoins.isNotEmpty() && pendingCoins.first().arrivesAtMs <= courseMs) {
            val coin = pendingCoins.removeFirst()
            if (!onPath(coin.road, coin.arrivesAtMs)) continue
            for (r in sortedRunners) {
                if (r.eliminated) continue
                val airborne = airborne(r)
                val pulledByMagnet = enableAdvancedFeatures && r.magnetMs > 0L
                if (pulledByMagnet || (coin.lane == r.lane && (!coin.elevated || airborne))) {
                    r.coinsCollected++
                    r.rings++
                    r.bonusPoints++
                    addPoints(r.slot, 1)
                    style(r, 1)
                    _events += TrailEvent(TrailEventType.COIN, if (pulledByMagnet) r.lane else coin.lane, 1, slot = r.slot)
                }
            }
        }
    }

    private fun resolveTrackItems() {
        while (pendingItems.isNotEmpty() && pendingItems.first().arrivesAtMs <= courseMs) {
            val item = pendingItems.removeFirst()
            if (!onPath(item.road, item.arrivesAtMs)) continue
            // Two runners in one lane take an animal or an orb together.
            var untouched = true
            for (r in sortedRunners) {
                if (r.eliminated || item.lane != r.lane) continue
                when (item.kind) {
                    TrailTrackItemKind.SPRING -> if (!airborne(r)) {
                        r.jumpStartedAtMs = elapsedMs
                        r.leapMs = SPRING_MS
                        r.sprung = true
                        r.ducking = false
                        _events += TrailEvent(TrailEventType.SPRING, r.lane, slot = r.slot)
                    }
                    TrailTrackItemKind.POT -> {
                        r.coinsCollected += POT_COINS
                        r.rings += POT_COINS
                        r.bonusPoints += POT_COINS
                        addPoints(r.slot, POT_COINS)
                        style(r, 2)
                        _events += TrailEvent(TrailEventType.POT, r.lane, POT_COINS, slot = r.slot)
                    }
                    TrailTrackItemKind.FRIEND -> if (untouched) {
                        untouched = false
                        friends++
                        r.bonusPoints += 5
                        addPoints(r.slot, 5)
                        style(r, 4)
                        _events += TrailEvent(TrailEventType.FRIEND_FREED, r.lane, 5, slot = r.slot)
                    }
                    TrailTrackItemKind.ORB -> if (untouched) {
                        untouched = false
                        hurtBoss(r)
                    }
                    TrailTrackItemKind.THROW -> {
                        r.heldThrow = item.throwable
                        _events += TrailEvent(TrailEventType.THROW_PICKUP, r.lane, slot = r.slot, throwable = item.throwable)
                    }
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
            if (!onPath(obstacle.road, obstacle.arrivesAtMs)) continue
            for (r in sortedRunners) {
                if (r.eliminated) continue
                val airborne = airborne(r)
                val inSameLane = obstacle.blocks(r.lane)
                val overIt = r.sprung && r.jumpProgress(elapsedMs) in 0.08f..0.92f
                val clearedByHop = inSameLane && when (obstacle.kind) {
                    TrailObstacleKind.LOG -> overIt || airborne
                    // A turbo is fast enough to reach the other side.
                    TrailObstacleKind.GAP -> overIt || airborne || r.turboSmashMs > 0L
                    else -> overIt
                }
                val clearedByDuck = obstacle.kind == TrailObstacleKind.VINE && inSameLane && r.ducking
                val smashedByTurbo = enableAdvancedFeatures && inSameLane && r.turboSmashMs > 0L && !clearedByHop && !clearedByDuck
                val safe = !inSameLane || clearedByHop || clearedByDuck
                val close = !inSameLane && obstacle.lane == r.laneLeft && elapsedMs - r.laneLeftAtMs <= nearMissMs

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
                        if (clearedByHop || clearedByDuck || close) style(r, 3)
                        when {
                            !wasTurbo && r.turboActive(enableAdvancedFeatures) ->
                                _events += TrailEvent(TrailEventType.TURBO_STARTED, r.lane, pts, slot = r.slot)
                            clearedByHop -> _events += TrailEvent(TrailEventType.STYLE_HOP, r.lane, pts, slot = r.slot)
                            clearedByDuck -> _events += TrailEvent(TrailEventType.SLIDE_CLEAR, r.lane, pts, slot = r.slot)
                            close -> {
                                r.laneLeft = null
                                addPoints(r.slot, 2)
                                _events += TrailEvent(TrailEventType.NEAR_MISS, r.lane, pts + 2, slot = r.slot)
                            }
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
                            r.stumbleMs = stumbleMsOnHit
                        }
                        _events += TrailEvent(TrailEventType.HIT, r.lane, 0, ringsLost = lost, slot = r.slot, obstacle = obstacle.kind)
                    }
                }
            }
        }
    }

    companion object {
        /** The [TrailEvent.friend] of what is kicked at the boss. */
        const val BOSS = 100
        private const val DODGE_POINTS = 3
        private const val FRIEND_HIT_POINTS = 5
        /** How fast a tumbling runner still gets along, and how quickly they are down to it. */
        private const val KNOCKED_DRAG = 0.22f
        private const val FALL_MS = 70f
        private const val INCOMING_LANES_PER_MS = 0.006f
        /** Between a row and something a friend kicked. */
        private const val ENOUGH_ROOM = 800L
        private const val LATEST_MS = 1_800L
        private const val STUNT_ROOM = 12f
        const val SPRING_MS = 1_150L
        /** Extra time between two rows for an animal to free. */
        const val FRIEND_ROOM_MS = 700L
        const val SPRING_METRES = 5.2f
        const val BOSS_FALL_MS = 2_400L
        /** Nothing hurts this long after a runner comes back into the picture. */
        private const val REJOIN_SAFE_MS = 1_500L

        /** Torso heights per second. */
        private const val DUCK_SPEED = 1.3f

        /** At full gain, how much of the level and coin speed-up, and how much of a boost, reaches the course. */
        private const val STEADY_RATE = 0.45f
        private const val BOOST_RATE = 1f
        private const val RATE_FOLLOW_MS = 260f
        private const val ROOM_BEFORE_MS = 700f
        /** Time to read the signs and step to a side. */
        private const val ROOM_BEFORE_FORK_MS = 1_900f
        private const val ROOM_AFTER_MS = 1_100f
        private const val STUNT_COINS = 12
        private const val FLIGHT_COINS = 15
        private const val AIM_METRES = 130f
        private const val LATE_JUMP_METRES = 5f
        private const val LAUNCH_BOOST_MS = 1_400L
        private const val MAX_TRICKS = 3
        private const val POT_COINS = 3
        /** Everything nearer than this is already in the picture. */
        private const val CLEAR_METRES = 200f
        /** From here on the end of the act decides what may still begin. */
        private const val QUIET_MS = 30_000L
        /** An arch is placed this long before it is reached, which is beyond the horizon. */
        private const val ARCH_IN_SIGHT_MS = 14_000L
        /** The runner is through the finish a moment before the clock stops. */
        private const val FINISH_EARLY_MS = 500L
        private const val ARCH_ROOM = 24f

        private const val BOSS_LANES_PER_MS = 0.0024f
        private const val BOSS_REST_MS = 2_700f
        private const val BOSS_THROW_MS = 2_000f
    }
}
