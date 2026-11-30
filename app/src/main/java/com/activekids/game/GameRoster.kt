package com.activekids.game

import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.shoulderCenter
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PlayerTracker
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import kotlin.math.abs
import kotlin.math.hypot

internal enum class RosterEventType { JOINED, LEFT }

internal data class RosterEvent(val type: RosterEventType, val gameSlot: Int)

internal data class JoinCandidate(
    val trackId: Int,
    val targetSlot: Int,
    val progress: Float,
    val headX: Float,
    val headY: Float,
)

internal data class RosterUpdate(
    val activePlayers: List<TrackedPlayer>,
    val joinCandidates: List<JoinCandidate>,
    val events: List<RosterEvent>,
)

/**
 * True when either wrist is raised above the shoulder line to claim an open player slot.
 */
internal fun isRaisingHandToJoin(pose: MotionPose, currentlyHolding: Boolean): Boolean {
    if (pose.torsoHeight <= 1f) return false
    val minUp = pose.torsoHeight * if (currentlyHolding) 0.26f else 0.38f
    val maxSide = pose.torsoHeight * 1.35f
    val center = pose.shoulderCenter
    val leftUp = pose.left.hand?.let { hand ->
        (center.y - hand.y) >= minUp && abs(hand.x - center.x) <= maxSide
    } ?: false
    val rightUp = pose.right.hand?.let { hand ->
        (center.y - hand.y) >= minUp && abs(hand.x - center.x) <= maxSide
    } ?: false
    return leftUp || rightUp
}

/**
 * Manages active enrolled players for a game round:
 * - Tracks the launcher as Player 1 (`gameSlot = 0`) when started via menu gesture.
 * - Enrolls additional players (or Player 1 after touch-start) only when they hold a hand raised.
 * - Retires departed or eliminated players while at least one active player remains,
 *   and pauses only when zero active players remain.
 */
internal class GameRoster(
    private val coastGraceMs: Long = COAST_GRACE_MS,
    private val leaveGraceMs: Long = LEAVE_GRACE_MS,
    private val joinHoldMs: Long = JOIN_HOLD_MS,
) {
    private data class EnrolledPlayer(
        val gameSlot: Int,
        var trackId: Int,
        var x: Float,
        var y: Float,
        var size: Float,
        var lastLandmarks: List<Landmark>,
        var lastSeenMs: Long,
        var missingMs: Long = 0L,
        var eliminated: Boolean = false,
    )

    private data class JoinHoldState(
        var heldMs: Long = 0L,
        var flickerMs: Long = 0L,
    )

    var maxGameSlots: Int = 1
        private set
    private var roundCapacity = 1
    private val enrolled = LinkedHashMap<Int, EnrolledPlayer>()
    private val retiredTrackIds = HashSet<Int>()
    private val spectatorTrackIds = HashSet<Int>()
    private val holdStates = HashMap<Int, JoinHoldState>()
    private var lastJoinFrameMs: Long? = null
    private var lastEliminatedSlots: Set<Int> = emptySet()

    var activePlayers: List<TrackedPlayer> = emptyList()
        private set
    var joinCandidates: List<JoinCandidate> = emptyList()
        private set
    var hasUnenrolledSpectator: Boolean = false
        private set

    val waitingForFirstPlayer: Boolean get() = enrolled.isEmpty()
    val hasActivePlayers: Boolean get() = activePlayers.isNotEmpty()
    val nextOpenSlot: Int?
        get() = (0 until maxGameSlots).firstOrNull { it !in enrolled && it !in lastEliminatedSlots }
    val canAcceptMorePlayers: Boolean get() = nextOpenSlot != null

    fun reset() {
        maxGameSlots = 1
        roundCapacity = 1
        enrolled.clear()
        retiredTrackIds.clear()
        spectatorTrackIds.clear()
        holdStates.clear()
        lastJoinFrameMs = null
        lastEliminatedSlots = emptySet()
        activePlayers = emptyList()
        joinCandidates = emptyList()
        hasUnenrolledSpectator = false
    }

    fun startRound(
        maxGameSlots: Int,
        starter: TrackedPlayer?,
        timestampMs: Long,
        aspectRatio: Float = 16f / 9f,
    ) {
        reset()
        lastJoinFrameMs = timestampMs
        roundCapacity = maxGameSlots.coerceAtLeast(1)
        this.maxGameSlots = roundCapacity
        if (starter != null) {
            val c = PlayerTracker.poseCentre(starter.landmarks)
            val sz = PlayerTracker.apparentTorsoHeight(starter.landmarks, aspectRatio)
            enrolled[0] = EnrolledPlayer(
                gameSlot = 0,
                trackId = starter.slot,
                x = c.first,
                y = c.second,
                size = sz,
                lastLandmarks = starter.landmarks,
                lastSeenMs = timestampMs,
            )
            activePlayers = listOf(TrackedPlayer(0, starter.landmarks))
        }
    }

    fun update(
        dtMs: Long,
        timestampMs: Long,
        roomPlayers: List<TrackedPlayer>,
        transform: FrameTransform?,
        landmarkVisibility: Float,
        eliminatedGameSlots: Set<Int>,
        aspectRatio: Float = 16f / 9f,
        configuredLimit: Int = roundCapacity,
    ): RosterUpdate {
        maxGameSlots = minOf(configuredLimit, roundCapacity)
        enrolled.keys.removeAll { it >= maxGameSlots }
        lastEliminatedSlots = eliminatedGameSlots
        for (slot in eliminatedGameSlots) {
            enrolled[slot]?.let { ep ->
                ep.eliminated = true
                retiredTrackIds += ep.trackId
            }
        }

        val trackIndexById = HashMap<Int, Int>(roomPlayers.size)
        val centres = ArrayList<Pair<Float, Float>>(roomPlayers.size)
        val sizes = FloatArray(roomPlayers.size)
        roomPlayers.forEachIndexed { idx, p ->
            trackIndexById[p.slot] = idx
            centres += PlayerTracker.poseCentre(p.landmarks)
            sizes[idx] = PlayerTracker.apparentTorsoHeight(p.landmarks, aspectRatio)
        }

        val matchedSlots = HashSet<Int>()
        val claimedTrackIds = HashSet<Int>()

        // Pass 1: Direct trackId matches for non-eliminated enrolled players.
        for (ep in enrolled.values) {
            if (ep.eliminated) continue
            val idx = trackIndexById[ep.trackId] ?: continue
            val cand = roomPlayers[idx]
            val c = centres[idx]
            val sz = sizes[idx]
            ep.x = c.first
            ep.y = c.second
            ep.size = if (ep.size > 0.01f && sz > 0.01f) ep.size * 0.7f + sz * 0.3f else sz
            ep.lastLandmarks = cand.landmarks
            ep.lastSeenMs = timestampMs
            ep.missingMs = 0L
            matchedSlots += ep.gameSlot
            claimedTrackIds += cand.slot
            spectatorTrackIds -= cand.slot
        }

        // Remember unjoined bystanders seen while an active player is matched so they cannot steal slots.
        if (matchedSlots.isNotEmpty()) {
            for (p in roomPlayers) {
                if (p.slot !in claimedTrackIds && p.slot !in retiredTrackIds) {
                    spectatorTrackIds += p.slot
                }
            }
        }

        // Pass 2: Re-anchor active enrolled players whose trackId flickered or split.
        val activeEnrolledCount = enrolled.values.count { !it.eliminated }
        val unmatchedActive = enrolled.values.filter { !it.eliminated && it.gameSlot !in matchedSlots }
        if (unmatchedActive.isNotEmpty()) {
            val candidates = roomPlayers.indices.filter { idx ->
                val tid = roomPlayers[idx].slot
                tid !in claimedTrackIds && tid !in retiredTrackIds && tid !in spectatorTrackIds
            }
            val soloReanchor = activeEnrolledCount == 1 && candidates.size == 1
            val maxDist = if (soloReanchor) SOLO_REANCHOR_DIST else REANCHOR_DIST
            for (ep in unmatchedActive) {
                var bestIdx = -1
                var bestDist = Float.MAX_VALUE
                for (idx in candidates) {
                    val tid = roomPlayers[idx].slot
                    if (tid in claimedTrackIds) continue
                    val c = centres[idx]
                    val dist = hypot(c.first - ep.x, c.second - ep.y)
                    if (dist > maxDist) continue
                    val candSize = sizes[idx]
                    if (ep.size > 0.01f && candSize > 0.01f) {
                        val ratio = maxOf(ep.size, candSize) / minOf(ep.size, candSize)
                        if (ratio > MAX_SIZE_RATIO) continue
                    }
                    if (dist < bestDist) {
                        bestDist = dist
                        bestIdx = idx
                    }
                }
                if (bestIdx >= 0) {
                    val cand = roomPlayers[bestIdx]
                    val c = centres[bestIdx]
                    val sz = sizes[bestIdx]
                    ep.trackId = cand.slot
                    ep.x = c.first
                    ep.y = c.second
                    ep.size = if (ep.size > 0.01f && sz > 0.01f) ep.size * 0.7f + sz * 0.3f else sz
                    ep.lastLandmarks = cand.landmarks
                    ep.lastSeenMs = timestampMs
                    ep.missingMs = 0L
                    matchedSlots += ep.gameSlot
                    claimedTrackIds += cand.slot
                }
            }
        }

        val events = ArrayList<RosterEvent>(2)

        // Pass 3: Coast or retire missing active players when another player stays active.
        val liveMatchedCount = matchedSlots.size
        val toLeave = ArrayList<Int>(2)
        for (ep in enrolled.values) {
            if (ep.eliminated || ep.gameSlot in matchedSlots) continue
            ep.missingMs += dtMs
            if (liveMatchedCount >= 1 && ep.missingMs >= leaveGraceMs) {
                toLeave += ep.gameSlot
            }
        }
        for (slot in toLeave) {
            enrolled.remove(slot)
            events += RosterEvent(RosterEventType.LEFT, slot)
        }

        // Pass 4: Raise-Hand-to-Join detection for unenrolled people.
        hasUnenrolledSpectator = roomPlayers.any { it.slot !in claimedTrackIds && it.slot !in retiredTrackIds }
        holdStates.keys.removeIf { tid -> tid in claimedTrackIds || tid in retiredTrackIds || tid !in trackIndexById }

        val previousFrame = lastJoinFrameMs
        val elapsed = previousFrame?.let { (timestampMs - it).coerceAtLeast(0L) } ?: 0L
        if (elapsed > joinHoldMs) holdStates.clear()
        if (previousFrame == null || timestampMs > previousFrame) lastJoinFrameMs = timestampMs
        val choosingStarter = waitingForFirstPlayer
        val candidatesOut = ArrayList<JoinCandidate>(2)
        if (transform != null && nextOpenSlot != null) {
            val headVis = minOf(landmarkVisibility, 0.30f)
            for (idx in roomPlayers.indices) {
                val targetSlot = nextOpenSlot ?: break
                val person = roomPlayers[idx]
                if (person.slot in claimedTrackIds || person.slot in retiredTrackIds) continue

                val pose = person.menuMotionPose(transform, landmarkVisibility)
                val currentlyHolding = holdStates.containsKey(person.slot)
                val raising = !person.isCoasting && pose != null && isRaisingHandToJoin(pose, currentlyHolding)
                if (raising && pose != null) {
                    val st = holdStates.getOrPut(person.slot) { JoinHoldState() }
                    st.heldMs += if (currentlyHolding) elapsed else minOf(elapsed, dtMs)
                    st.flickerMs = 0L
                    if (st.heldMs >= joinHoldMs) {
                        val c = centres[idx]
                        enrolled[targetSlot] = EnrolledPlayer(
                            gameSlot = targetSlot,
                            trackId = person.slot,
                            x = c.first,
                            y = c.second,
                            size = sizes[idx],
                            lastLandmarks = person.landmarks,
                            lastSeenMs = timestampMs,
                        )
                        claimedTrackIds += person.slot
                        matchedSlots += targetSlot
                        spectatorTrackIds -= person.slot
                        holdStates.remove(person.slot)
                        events += RosterEvent(RosterEventType.JOINED, targetSlot)
                        if (choosingStarter) {
                            holdStates.clear()
                            candidatesOut.clear()
                            break
                        }
                    } else if (st.heldMs >= JOIN_SILENT_GRACE_MS) {
                        candidatesOut += buildCandidate(person, targetSlot, st.heldMs, pose, transform, headVis)
                    }
                } else {
                    val st = holdStates[person.slot]
                    if (st != null) {
                        st.flickerMs += elapsed
                        if (st.flickerMs > JOIN_FLICKER_MS) {
                            holdStates.remove(person.slot)
                        } else if (st.heldMs >= JOIN_SILENT_GRACE_MS && pose != null) {
                            candidatesOut += buildCandidate(person, targetSlot, st.heldMs, pose, transform, headVis)
                        }
                    }
                }
            }
        }

        val activeOut = ArrayList<TrackedPlayer>(enrolled.size)
        enrolled.values.sortedBy { it.gameSlot }.forEach { ep ->
            if (ep.eliminated) return@forEach
            if (ep.gameSlot in matchedSlots || ep.missingMs < coastGraceMs) {
                activeOut += TrackedPlayer(ep.gameSlot, ep.lastLandmarks)
            }
        }
        activePlayers = activeOut
        joinCandidates = candidatesOut
        return RosterUpdate(activeOut, candidatesOut, events)
    }

    private fun buildCandidate(
        person: TrackedPlayer,
        targetSlot: Int,
        heldMs: Long,
        pose: MotionPose,
        transform: FrameTransform,
        headVis: Float,
    ): JoinCandidate {
        val span = (joinHoldMs - JOIN_SILENT_GRACE_MS).coerceAtLeast(1L)
        val progress = ((heldMs - JOIN_SILENT_GRACE_MS).toFloat() / span).coerceIn(0.02f, 1f)
        val nose = person.landmarks.getOrNull(PoseLandmarks.NOSE)
            ?.takeIf { it.visibility >= headVis && it.x.isFinite() && it.y.isFinite() }
        val headX = nose?.let { transform.mapX(it.x) } ?: pose.shoulderCenter.x
        val headY = nose?.let { transform.mapY(it.y) } ?: (pose.shoulderCenter.y - pose.torsoHeight * 0.35f)
        return JoinCandidate(person.slot, targetSlot, progress, headX, headY)
    }

    companion object {
        const val COAST_GRACE_MS = 1_500L
        const val LEAVE_GRACE_MS = 2_500L
        const val JOIN_HOLD_MS = 650L
        const val JOIN_SILENT_GRACE_MS = 140L
        const val JOIN_FLICKER_MS = 220L
        private const val REANCHOR_DIST = 0.34f
        private const val SOLO_REANCHOR_DIST = 0.65f
        private const val MAX_SIZE_RATIO = 1.75f
    }
}
