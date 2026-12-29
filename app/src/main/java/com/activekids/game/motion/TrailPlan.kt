package com.activekids.game.motion

import com.activekids.i18n.tr
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** The roads that can run side by side. Outside a fork there is only [MAIN]. */
internal enum class TrailRoad { LEFT, MAIN, RIGHT }

/** What a road in a fork has to offer. */
internal enum class TrailRoadKind(private val enLabel: String, private val faLabel: String) {
    COINS("COINS", "سکه"),
    RUSH("TURBO", "توربو"),
    CAVE("CAVE", "غار"),
    SKY("SKY", "آسمان");

    val label: String get() = tr(enLabel, faLabel)

    fun labelIn(zone: TrailZone): String = when {
        this == CAVE && zone == TrailZone.SNOW_METRO -> tr("SUBWAY", "مترو")
        this == CAVE && zone == TrailZone.COPPER_MINE -> tr("TUNNEL", "تونل")
        this == SKY && zone == TrailZone.SNOW_METRO -> tr("ROOFTOPS", "سقف قطار")
        else -> label
    }
}

internal enum class TrailSpecial {
    LOOP,
    CORKSCREW,
    /** A ramp and a flight over a gorge. */
    BIG_JUMP,
    /** The road splits in two. The side the runner is on decides. */
    FORK,
    /** Three roads, the middle one climbs into the sky. */
    TRIPLE,
    /** A jump at the right spot leads up to a second road beside the first. */
    HIGH_ROAD,
}

/** One special stretch of road. Distances are metres from the start of the course. */
internal class TrailSection(
    val kind: TrailSpecial,
    val start: Float,
    val length: Float,
    val roads: Map<TrailRoad, TrailRoadKind> = emptyMap(),
    /** Length of the flight of a [TrailSpecial.BIG_JUMP]. */
    val flight: Float = 0f,
    /** Half the length of a hole in the sky road. */
    val gapHalf: Float = 0f,
    gapFractions: List<Float> = listOf(0.40f, 0.62f),
    val halfWidth: Float = HALF,
) {
    // Preserve the clear space between the outer kerbs when two decks widen.
    private val separation = 2f * (halfWidth - HALF)
    private val sideDistance = SIDE + separation
    private val highDistance = HIGH_SIDE + separation
    val end = start + length
    val splits = kind == TrailSpecial.FORK || kind == TrailSpecial.TRIPLE || kind == TrailSpecial.HIGH_ROAD
    val sky: TrailRoad? = roads.entries.firstOrNull { it.value == TrailRoadKind.SKY }?.key

    /** The middles of the holes in the sky road. */
    val gaps: List<Float> = if (sky == null) emptyList() else gapFractions.map { start + length * it }

    /** Ground and air commit a lane at the same fork line. */
    fun choose(lane: TrailLane, side: Float, jumping: Boolean): TrailRoad = when (kind) {
        TrailSpecial.TRIPLE -> TrailRoad.entries[1 + lane.offset.coerceIn(-1, 1)]
        TrailSpecial.HIGH_ROAD -> if (jumping) checkNotNull(sky) else TrailRoad.MAIN
        else -> if (side > 0f) TrailRoad.RIGHT else TrailRoad.LEFT
    }

    private fun parted(s: Float, over: Float) = smooth((s - start) / over) * smooth((end - s) / over)

    /** How far a road is from the middle. */
    fun offset(road: TrailRoad, s: Float): Float {
        if (!splits || road == TrailRoad.MAIN || s <= start || s >= end) return 0f
        if (kind == TrailSpecial.HIGH_ROAD && road != sky) return 0f
        val way = if (road == TrailRoad.LEFT) -1f else 1f
        return way * if (kind == TrailSpecial.HIGH_ROAD) highDistance * parted(s, LEAP) else sideDistance * parted(s, PART)
    }

    /** How high a road is, or the runner's way through the air where the road is missing. */
    fun height(road: TrailRoad, s: Float): Float {
        if (s <= start || s >= end) return 0f
        val u = s - start
        return when (kind) {
            TrailSpecial.BIG_JUMP -> {
                val v = u - RAMP
                val w = v - flight
                when {
                    v <= 0f -> RAMP_HEIGHT * (u / RAMP) * (u / RAMP)
                    w <= 0f -> {
                        val rise = 2f * RAMP_HEIGHT / RAMP
                        RAMP_HEIGHT + rise * v - (RAMP_HEIGHT - LANDING_HEIGHT + rise * flight) * (v / flight) * (v / flight)
                    }
                    else -> LANDING_HEIGHT * (1f - w / LANDING).coerceAtLeast(0f).let { it * it }
                }
            }
            TrailSpecial.TRIPLE -> if (road == sky) SKY_HEIGHT * smooth((u - APART) / CLIMB) * smooth((end - APART - s) / CLIMB) else 0f
            TrailSpecial.HIGH_ROAD -> if (road != sky) 0f else {
                val hop = when {
                    u < LEAP -> 3.4f * arch(u / LEAP)
                    end - s < LEAP -> 1.6f * arch((end - s) / LEAP)
                    else -> 0f
                }
                HIGH_HEIGHT * parted(s, LEAP) + hop
            }
            else -> 0f
        }
    }

    /** True where the runner on [road] is in the air whatever they do. */
    fun flying(road: TrailRoad, s: Float): Boolean = when (kind) {
        TrailSpecial.BIG_JUMP -> s > start + RAMP && s < start + RAMP + flight
        TrailSpecial.HIGH_ROAD -> road == sky && s > start && s < end && (s < start + LEAP || s > end - LEAP)
        else -> false
    }

    /** Whether there is road under a runner on [road]. */
    fun paved(road: TrailRoad, s: Float): Boolean {
        val here = when (kind) {
            TrailSpecial.LOOP, TrailSpecial.CORKSCREW -> road == TrailRoad.MAIN
            TrailSpecial.BIG_JUMP -> road == TrailRoad.MAIN && !flying(road, s)
            // One node more at both ends, so the roads meet without a slit.
            TrailSpecial.FORK -> if (road == TrailRoad.MAIN) s < start || s > end else s > start - TrailCourse.STEP && s < end + TrailCourse.STEP
            TrailSpecial.TRIPLE -> road == TrailRoad.MAIN || s > start - TrailCourse.STEP && s < end + TrailCourse.STEP
            TrailSpecial.HIGH_ROAD -> road == TrailRoad.MAIN || road == sky && s > start + LEAP - 3f && s < end - LEAP + 3f
        }
        return here && (road != sky || gaps.none { abs(s - it) < gapHalf })
    }

    /** The edges of a road from its own middle. Where two roads touch, each ends at the line between them. */
    fun edges(road: TrailRoad, s: Float): Pair<Float, Float> {
        if (kind != TrailSpecial.FORK && kind != TrailSpecial.TRIPLE) return -halfWidth to halfWidth
        if (road == TrailRoad.MAIN && (s < start || s > end)) return -halfWidth to halfWidth
        val apart = sideDistance * parted(s, PART)
        val line = if (kind == TrailSpecial.TRIPLE) max(LANE_LINE, min(halfWidth, apart / 2f)) else 0f
        return when (road) {
            TrailRoad.LEFT -> -halfWidth to min(halfWidth, apart - line)
            TrailRoad.MAIN -> -line to line
            TrailRoad.RIGHT -> max(-halfWidth, line - apart) to halfWidth
        }
    }

    /** How much wider than one road all of it is, to each side. */
    fun spread(s: Float): Float = if (!splits) 0f else if (kind == TrailSpecial.HIGH_ROAD) highDistance * parted(s, LEAP) else sideDistance * parted(s, PART)

    /** How deep the land falls away below the road. */
    fun gorge(s: Float): Float =
        if (kind != TrailSpecial.BIG_JUMP) 0f else GORGE * smooth((s - start - RAMP + 6f) / 14f) * smooth((start + RAMP + flight + 6f - s) / 14f)

    companion object {
        /** Half a road with its kerbs. */
        const val HALF = 4.15f
        const val LANE_LINE = 1.15f
        const val SIDE = 14.5f
        const val PART = 54f
        /** From here the roads of a split no longer touch, and the middle one can climb without a step beside it. */
        const val APART = 30f
        const val CLIMB = 66f
        const val SKY_HEIGHT = 9f
        const val HIGH_SIDE = 12.5f
        const val HIGH_HEIGHT = 7.5f
        const val LEAP = 48f
        const val RAMP = 21f
        const val RAMP_HEIGHT = 3f
        const val LANDING = 16f
        const val LANDING_HEIGHT = 1f
        const val GORGE = 13f
        const val LOOP_LENGTH = 96f
        const val CORKSCREW_LENGTH = 132f

        fun smooth(t: Float) = t.coerceIn(0f, 1f).let { it * it * (3f - 2f * it) }
        private fun arch(t: Float) = sin(PI.toFloat() * t.coerceIn(0f, 1f)).let { it * it }
    }
}

/**
 * The special stretches of a course: loops, forks and jumps, one after the other with plain road between them.
 * The game logic and the world read the same plan, so what the player sees is what counts.
 *
 * @param first metres to the first one. @param every metres of plain road between two of them, or 0 for none at all.
 * @param branch length of the roads in a fork.
 */
internal class TrailPlan(
    seed: Int, val metresPerMs: Float, first: Float, private val every: Float, private val branch: Float,
    private val zone: TrailZone? = null,
    val act: Int = 1,
    private val finish: Float? = null,
    val glass: Float = 0f,
    val bridgeDetail: Int = 0,
    val bridgeLines: Int = Int.MAX_VALUE,
    val lanes: List<TrailLane> = TrailLane.classic,
) {
    val extraWidth = (lanes.size - TrailLane.classic.size) / 2 * TrailWorld.LANE
    val halfWidth = TrailSection.HALF + extraWidth
    val widthScale = halfWidth / TrailSection.HALF
    val tour = if (zone == TrailZone.WORLD_TOUR) WorldTour(act, checkNotNull(finish)) else null
    /** Never turn missing road into a pane. Loops and jumps keep their solid approach and landing. */
    fun glassAt(s: Float): Float {
        if (tour == null || glass <= 0f) return 0f
        val width = tour.bridgeAt(s)
        if (width <= 0f) return 0f
        val section = near(s, TrailDashLogic.ARCH_ROOM, TrailDashLogic.ARCH_ROOM)
        if (section != null && !section.splits) return 0f
        return width * glass
    }

    private val random = Random(seed)
    private val sections = ArrayList<TrailSection>()
    private val order = ArrayDeque<TrailSpecial>()
    private var next = first
    private var stopped = false

    /** Metres the longest section takes. */
    val longest = max(max(branch, MIN_BRANCH), TrailSection.CORKSCREW_LENGTH)

    private fun grow(s: Float) {
        while (every > 0f && !stopped && next <= s) {
            val made = section(order.removeFirstOrNull() ?: refill(), next)
            if (finish != null) {
                val room = TrailDashLogic.ARCH_ROOM
                if (tour != null && made.start < tour.landing + room && made.end >= tour.takeoff - room) {
                    next = tour.landing + room
                    continue
                }
                if (made.end >= finish - room) {
                    stopped = true
                    break
                }
                if (made.start < finish / 2 + room && made.end >= finish / 2 - room) {
                    next = finish / 2 + room
                    continue
                }
            }
            sections += made
            next = made.end + every * (0.85f + 0.3f * random.nextFloat())
        }
    }

    /** Rail districts have their own sequences. Other roads alternate forks with stunts. */
    private fun refill(): TrailSpecial {
        if (zone == TrailZone.TIDAL_ISLES) {
            order.addAll(when (act) {
                1 -> listOf(TrailSpecial.BIG_JUMP, TrailSpecial.HIGH_ROAD, TrailSpecial.LOOP, TrailSpecial.TRIPLE)
                2 -> listOf(TrailSpecial.TRIPLE, TrailSpecial.BIG_JUMP, TrailSpecial.FORK, TrailSpecial.CORKSCREW)
                else -> listOf(TrailSpecial.HIGH_ROAD, TrailSpecial.CORKSCREW, TrailSpecial.TRIPLE, TrailSpecial.BIG_JUMP)
            })
            return order.removeFirst()
        }
        // In the city a jump takes the runner up to the train roofs.
        // The mine follows switches and broken track, with a banked spiral.
        if (zone == TrailZone.SNOW_METRO) {
            order.addAll(listOf(TrailSpecial.HIGH_ROAD, TrailSpecial.TRIPLE, TrailSpecial.BIG_JUMP, TrailSpecial.FORK))
            return order.removeFirst()
        }
        if (zone == TrailZone.COPPER_MINE) {
            order.addAll(listOf(TrailSpecial.FORK, TrailSpecial.BIG_JUMP, TrailSpecial.TRIPLE, TrailSpecial.CORKSCREW))
            return order.removeFirst()
        }
        val forks = listOf(TrailSpecial.FORK, TrailSpecial.TRIPLE, TrailSpecial.HIGH_ROAD).shuffled(random).toMutableList()
        // The first one ever is the plain fork, to learn how they work.
        if (sections.isEmpty()) forks.sortBy { it != TrailSpecial.FORK }
        val stunts = listOf(TrailSpecial.BIG_JUMP, TrailSpecial.LOOP, TrailSpecial.CORKSCREW).shuffled(random)
        for (i in forks.indices) {
            order += forks[i]
            order += stunts[i]
        }
        return order.removeFirst()
    }

    private fun section(kind: TrailSpecial, start: Float): TrailSection {
        val ground = listOf(TrailRoadKind.COINS, TrailRoadKind.RUSH, TrailRoadKind.CAVE).shuffled(random)
        val roads = when (kind) {
            TrailSpecial.FORK -> mapOf(TrailRoad.LEFT to ground[0], TrailRoad.RIGHT to ground[1])
            TrailSpecial.TRIPLE -> mapOf(TrailRoad.LEFT to ground[0], TrailRoad.MAIN to TrailRoadKind.SKY, TrailRoad.RIGHT to ground[1])
            TrailSpecial.HIGH_ROAD -> mapOf(TrailRoad.MAIN to ground[0], (if (random.nextBoolean()) TrailRoad.LEFT else TrailRoad.RIGHT) to TrailRoadKind.SKY)
            else -> emptyMap()
        }
        val perSecond = metresPerMs * 1000f
        val flight = (perSecond * 2f).coerceIn(36f, 84f)
        return TrailSection(
            kind, start,
            when (kind) {
                TrailSpecial.LOOP -> TrailSection.LOOP_LENGTH
                TrailSpecial.CORKSCREW -> TrailSection.CORKSCREW_LENGTH
                TrailSpecial.BIG_JUMP -> TrailSection.RAMP + flight + TrailSection.LANDING
                else -> branch.coerceAtLeast(MIN_BRANCH)
            },
            roads, flight, halfWidth = halfWidth, gapHalf = (perSecond * 0.15f).coerceIn(3.9f, 5f),
        )
    }

    /** Nothing special begins after [s] any more. */
    fun stop(s: Float) {
        if (stopped) return
        grow(s)
        stopped = true
        sections.removeAll { it.start > s }
    }

    /** The section that covers [s], or begins within [before] metres of it, or ended less than [after] metres ago. */
    fun near(s: Float, before: Float, after: Float): TrailSection? {
        grow(s + before)
        for (i in sections.indices.reversed()) {
            val it = sections[i]
            if (it.start <= s + before) return it.takeIf { _ -> s <= it.end + after }
        }
        return null
    }

    fun at(s: Float): TrailSection? = near(s, 0f, 0f)

    /** The first section that begins after [s] and meets [wanted]. */
    fun after(s: Float, within: Float = Float.POSITIVE_INFINITY, wanted: (TrailSection) -> Boolean = { true }): TrailSection? {
        var reach = s
        while (true) {
            sections.firstOrNull { it.start > s && it.start <= s + within && wanted(it) }?.let { return it }
            if (every <= 0f || stopped || reach >= s + within) return null
            reach = minOf(reach + every + MIN_BRANCH, s + within)
            grow(reach)
        }
    }

    fun between(from: Float, to: Float): List<TrailSection> {
        grow(to)
        return sections.filter { it.start <= to && it.end >= from }
    }

    fun offset(road: TrailRoad, s: Float) = at(s)?.offset(road, s) ?: 0f
    fun height(road: TrailRoad, s: Float) = at(s)?.height(road, s) ?: tour?.lift(s) ?: 0f
    fun flying(road: TrailRoad, s: Float) = at(s)?.flying(road, s) == true

    companion object {
        const val MIN_BRANCH = 210f
        /** Ribbon data per node: for each road its offset, height, left and right edge. No width means no road. */
        const val RIBBON_FLOATS = 12
        private val NONE = 0f to 0f
    }

    /** Writes the three roads at [s] into [out]. */
    fun ribbons(s: Float, out: FloatArray, index: Int) {
        val here = near(s, TrailCourse.STEP, TrailCourse.STEP)
        if (here == null) {
            out.fill(0f, index, index + RIBBON_FLOATS)
            if (tour != null) {
                val lift = tour.lift(s)
                out[index + 5] = lift
                if (lift > 0f) return
            }
            out[index + 6] = -halfWidth
            out[index + 7] = halfWidth
            return
        }
        for (road in TrailRoad.entries) {
            val i = index + road.ordinal * 4
            out[i] = here.offset(road, s)
            out[i + 1] = here.height(road, s)
            val (left, right) = if (here.paved(road, s)) here.edges(road, s) else NONE
            out[i + 2] = left
            out[i + 3] = right
        }
    }
}
