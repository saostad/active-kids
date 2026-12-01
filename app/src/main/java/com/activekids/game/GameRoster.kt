package com.activekids.game

import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.shoulderCenter
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import kotlin.math.abs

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
    val joinedSlots: List<Int>,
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

/** Owns seat assignments for the whole round. The tracker alone can confirm a person's identity. */
internal class GameRoster(private val joinHoldMs: Long = JOIN_HOLD_MS) {
    private data class JoinHoldState(
        var heldMs: Long = 0L,
        var flickerMs: Long = 0L,
    )

    var maxGameSlots: Int = 1
        private set
    private var roundCapacity = 1
    private val enrolled = LinkedHashMap<Int, Int>()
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
    val reservedTrackIds: Set<Int> get() = enrolled.values.toSet()
    val pendingTrackIds: Set<Int> get() = holdStates.keys
    val missingSlots: List<Int> get() = enrolled.keys.filter { slot ->
        slot < maxGameSlots && slot !in lastEliminatedSlots && activePlayers.none { it.slot == slot }
    }

    fun reset() {
        maxGameSlots = 1
        roundCapacity = 1
        enrolled.clear()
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
    ) {
        reset()
        lastJoinFrameMs = timestampMs
        roundCapacity = maxGameSlots.coerceAtLeast(1)
        this.maxGameSlots = roundCapacity
        if (starter != null && !starter.isCoasting) {
            enrolled[0] = starter.trackId
            activePlayers = listOf(starter.copy(slot = 0))
        }
    }

    fun update(
        dtMs: Long,
        timestampMs: Long,
        roomPlayers: List<TrackedPlayer>,
        transform: FrameTransform?,
        landmarkVisibility: Float,
        eliminatedGameSlots: Set<Int>,
        configuredLimit: Int = roundCapacity,
    ): RosterUpdate {
        maxGameSlots = minOf(configuredLimit, roundCapacity)
        lastEliminatedSlots = eliminatedGameSlots

        val livePlayers = roomPlayers.filterNot { it.isCoasting }.associateBy { it.trackId }
        val claimedTrackIds = reservedTrackIds
        val joinedSlots = ArrayList<Int>()
        hasUnenrolledSpectator = livePlayers.values.any { it.canEnroll && it.trackId !in claimedTrackIds }
        holdStates.keys.removeIf { it in claimedTrackIds || livePlayers[it]?.canEnroll != true }

        val previousFrame = lastJoinFrameMs
        val elapsed = previousFrame?.let { (timestampMs - it).coerceAtLeast(0L) } ?: 0L
        if (elapsed > joinHoldMs) holdStates.clear()
        if (previousFrame == null || timestampMs > previousFrame) lastJoinFrameMs = timestampMs
        val choosingStarter = waitingForFirstPlayer
        val candidatesOut = ArrayList<JoinCandidate>(2)
        if (transform != null && nextOpenSlot != null) {
            val headVis = minOf(landmarkVisibility, 0.30f)
            for (person in livePlayers.values) {
                val targetSlot = nextOpenSlot ?: break
                if (!person.canEnroll || person.trackId in claimedTrackIds) continue

                val pose = person.menuMotionPose(transform, landmarkVisibility)
                val currentlyHolding = holdStates.containsKey(person.trackId)
                if (pose != null && isRaisingHandToJoin(pose, currentlyHolding)) {
                    val st = holdStates.getOrPut(person.trackId) { JoinHoldState() }
                    st.heldMs += if (currentlyHolding) elapsed else minOf(elapsed, dtMs)
                    st.flickerMs = 0L
                    if (st.heldMs >= joinHoldMs) {
                        enrolled[targetSlot] = person.trackId
                        holdStates.remove(person.trackId)
                        joinedSlots += targetSlot
                        if (choosingStarter) {
                            holdStates.clear()
                            candidatesOut.clear()
                            break
                        }
                    } else if (st.heldMs >= JOIN_SILENT_GRACE_MS) {
                        candidatesOut += buildCandidate(person, targetSlot, st.heldMs, pose, transform, headVis)
                    }
                } else {
                    val st = holdStates[person.trackId]
                    if (st != null) {
                        st.flickerMs += elapsed
                        if (st.flickerMs > JOIN_FLICKER_MS) {
                            holdStates.remove(person.trackId)
                        } else if (st.heldMs >= JOIN_SILENT_GRACE_MS && pose != null) {
                            candidatesOut += buildCandidate(person, targetSlot, st.heldMs, pose, transform, headVis)
                        }
                    }
                }
            }
        }

        activePlayers = enrolled.entries.mapNotNull { (slot, trackId) ->
            if (slot >= maxGameSlots || slot in eliminatedGameSlots) null
            else livePlayers[trackId]?.copy(slot = slot)
        }
        joinCandidates = candidatesOut
        return RosterUpdate(activePlayers, candidatesOut, joinedSlots)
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
        return JoinCandidate(person.trackId, targetSlot, progress, headX, headY)
    }

    companion object {
        const val JOIN_HOLD_MS = 650L
        const val JOIN_SILENT_GRACE_MS = 140L
        const val JOIN_FLICKER_MS = 220L
    }
}
