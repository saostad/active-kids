package com.activekids.game

import com.activekids.game.motion.MotionPose
import com.activekids.game.motion.shoulderCenter
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.abs

internal data class JoinCandidate(
    val trackId: Int,
    val targetSlot: Int,
    val progress: Float,
    val headX: Float,
    val headY: Float,
    val isResume: Boolean = false,
    val isReclaim: Boolean = false,
)

internal data class RosterUpdate(
    val activePlayers: List<TrackedPlayer>,
    val joinCandidates: List<JoinCandidate>,
    val joinedSlots: List<Int>,
    val resumedSlots: List<Int> = emptyList(),
    val pausedNow: Boolean = false,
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
 * Owns seat assignments, absence auto-pause, raised-hand resume, and multiplayer seat reclaim for a round.
 *
 * Rules enforced centrally for all games:
 * - A round starts only after Player 1 completes a raised-hand hold (or confirmed menu starter).
 * - When all active enrolled players leave frame past the configured tracking loss tolerance (if enabled), the round pauses
 *   instead of finishing; a returning player must complete a raised-hand hold to reclaim a paused seat
 *   and continue from the exact paused state (even if assigned a new trackId).
 * - In multiplayer, if some enrolled players leave while at least one remains active, the active players
 *   continue uninterrupted; a missing seat stays reserved and can reconnect automatically on its original
 *   trackId, or be reclaimed by a deliberate raised-hand hold after [missingReclaimGraceMs].
 * - Eliminated seats stay closed for the remainder of the round.
 */
internal class GameRoster(
    private val joinHoldMs: Long = JOIN_HOLD_MS,
    private val missingReclaimGraceMs: Long = MISSING_RECLAIM_GRACE_MS,
) {
    private data class JoinHoldState(
        var heldMs: Long = 0L,
        var flickerMs: Long = 0L,
    )

    var maxGameSlots: Int = 1
        private set
    private var roundCapacity = 1
    private val enrolled = LinkedHashMap<Int, Int>()
    private val holdStates = HashMap<Int, JoinHoldState>()
    private val slotMissingMs = HashMap<Int, Long>()
    private var allMissingElapsedMs = 0L
    private var lastJoinFrameMs: Long? = null
    private var lastEliminatedSlots: Set<Int> = emptySet()

    var pausedForMissingPlayers: Boolean = false
        private set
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
    val pausedSlots: List<Int> get() = if (pausedForMissingPlayers) playableEnrolledSlots() else emptyList()

    private fun playableEnrolledSlots(): List<Int> = enrolled.keys.filter { slot ->
        slot < maxGameSlots && slot !in lastEliminatedSlots
    }

    private fun nextReclaimableSlot(livePlayers: Map<Int, TrackedPlayer>): Int? =
        playableEnrolledSlots().firstOrNull { slot ->
            val trackId = enrolled[slot]
            trackId != null && livePlayers[trackId] == null && (slotMissingMs[slot] ?: 0L) >= missingReclaimGraceMs
        }

    fun reset() {
        maxGameSlots = 1
        roundCapacity = 1
        enrolled.clear()
        holdStates.clear()
        slotMissingMs.clear()
        allMissingElapsedMs = 0L
        pausedForMissingPlayers = false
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
            slotMissingMs[0] = 0L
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
        pauseOnAllMissing: Boolean = true,
        absencePauseMs: Long = AppSettings().playerLossToleranceMs,
    ): RosterUpdate {
        maxGameSlots = minOf(configuredLimit, roundCapacity)
        lastEliminatedSlots = eliminatedGameSlots
        val stepMs = dtMs.coerceAtLeast(0L)

        val livePlayers = roomPlayers.filterNot { it.isCoasting }.associateBy { it.trackId }
        val playableSlots = playableEnrolledSlots()
        var pausedNow = false

        if (!pauseOnAllMissing && pausedForMissingPlayers) {
            pausedForMissingPlayers = false
            allMissingElapsedMs = 0L
        }

        // Update per-slot absence timers and detect when all active enrolled players have left view.
        if (playableSlots.isNotEmpty()) {
            var liveEnrolledCount = 0
            for (slot in playableSlots) {
                val trackId = enrolled[slot]
                if (trackId != null && livePlayers[trackId] != null) {
                    liveEnrolledCount++
                    if (!pausedForMissingPlayers) {
                        slotMissingMs[slot] = 0L
                    }
                } else {
                    slotMissingMs[slot] = (slotMissingMs[slot] ?: 0L) + stepMs
                }
            }
            if (pausedForMissingPlayers) {
                allMissingElapsedMs += stepMs
            } else if (liveEnrolledCount == 0) {
                allMissingElapsedMs += stepMs
                if (pauseOnAllMissing && allMissingElapsedMs >= absencePauseMs) {
                    pausedForMissingPlayers = true
                    pausedNow = true
                    holdStates.clear()
                }
            } else {
                allMissingElapsedMs = 0L
            }
        } else {
            allMissingElapsedMs = 0L
            pausedForMissingPlayers = false
        }

        val claimedTrackIds = reservedTrackIds
        val joinedSlots = ArrayList<Int>()
        val resumedSlots = ArrayList<Int>()
        hasUnenrolledSpectator = livePlayers.values.any { it.canEnroll && it.trackId !in claimedTrackIds }
        holdStates.keys.removeIf { tid ->
            livePlayers[tid]?.canEnroll != true || (!pausedForMissingPlayers && tid in claimedTrackIds)
        }

        val previousFrame = lastJoinFrameMs
        val elapsed = previousFrame?.let { (timestampMs - it).coerceAtLeast(0L) } ?: 0L
        if (elapsed > joinHoldMs) holdStates.clear()
        if (previousFrame == null || timestampMs > previousFrame) lastJoinFrameMs = timestampMs
        val choosingStarter = waitingForFirstPlayer
        val candidatesOut = ArrayList<JoinCandidate>(2)

        if (transform != null) {
            val headVis = minOf(landmarkVisibility, 0.30f)
            if (pausedForMissingPlayers) {
                for (person in livePlayers.values) {
                    if (!person.canEnroll) continue
                    val targetSlot = playableSlots.firstOrNull { enrolled[it] == person.trackId }
                        ?: playableSlots.firstOrNull { livePlayers[enrolled[it]] == null }
                        ?: playableSlots.firstOrNull()
                        ?: break
                    val pose = person.menuMotionPose(transform, landmarkVisibility)
                    val currentlyHolding = holdStates.containsKey(person.trackId)
                    if (pose != null && isRaisingHandToJoin(pose, currentlyHolding)) {
                        val st = holdStates.getOrPut(person.trackId) { JoinHoldState() }
                        st.heldMs += if (currentlyHolding) elapsed else minOf(elapsed, stepMs)
                        st.flickerMs = 0L
                        if (st.heldMs >= joinHoldMs) {
                            enrolled[targetSlot] = person.trackId
                            slotMissingMs[targetSlot] = 0L
                            allMissingElapsedMs = 0L
                            pausedForMissingPlayers = false
                            holdStates.clear()
                            candidatesOut.clear()
                            resumedSlots += targetSlot
                            break
                        } else if (st.heldMs >= JOIN_SILENT_GRACE_MS) {
                            candidatesOut += buildCandidate(
                                person = person,
                                targetSlot = targetSlot,
                                heldMs = st.heldMs,
                                pose = pose,
                                transform = transform,
                                headVis = headVis,
                                isResume = true,
                                isReclaim = false,
                            )
                        }
                    } else {
                        val st = holdStates[person.trackId]
                        if (st != null) {
                            st.flickerMs += elapsed
                            if (st.flickerMs > JOIN_FLICKER_MS) {
                                holdStates.remove(person.trackId)
                            } else if (st.heldMs >= JOIN_SILENT_GRACE_MS && pose != null) {
                                candidatesOut += buildCandidate(
                                    person = person,
                                    targetSlot = targetSlot,
                                    heldMs = st.heldMs,
                                    pose = pose,
                                    transform = transform,
                                    headVis = headVis,
                                    isResume = true,
                                    isReclaim = false,
                                )
                            }
                        }
                    }
                }
            } else {
                for (person in livePlayers.values) {
                    val reclaimSlot = if (choosingStarter || (pauseOnAllMissing && allMissingElapsedMs > 0L)) {
                        null
                    } else {
                        nextReclaimableSlot(livePlayers)
                    }
                    val openSlot = nextOpenSlot
                    val targetSlot = reclaimSlot ?: openSlot ?: break
                    val isReclaim = reclaimSlot != null
                    if (!person.canEnroll || person.trackId in reservedTrackIds) continue

                    val pose = person.menuMotionPose(transform, landmarkVisibility)
                    val currentlyHolding = holdStates.containsKey(person.trackId)
                    if (pose != null && isRaisingHandToJoin(pose, currentlyHolding)) {
                        val st = holdStates.getOrPut(person.trackId) { JoinHoldState() }
                        st.heldMs += if (currentlyHolding) elapsed else minOf(elapsed, stepMs)
                        st.flickerMs = 0L
                        if (st.heldMs >= joinHoldMs) {
                            enrolled[targetSlot] = person.trackId
                            slotMissingMs[targetSlot] = 0L
                            holdStates.remove(person.trackId)
                            if (isReclaim) {
                                resumedSlots += targetSlot
                            } else {
                                joinedSlots += targetSlot
                            }
                            if (choosingStarter) {
                                holdStates.clear()
                                candidatesOut.clear()
                                break
                            }
                        } else if (st.heldMs >= JOIN_SILENT_GRACE_MS) {
                            candidatesOut += buildCandidate(
                                person = person,
                                targetSlot = targetSlot,
                                heldMs = st.heldMs,
                                pose = pose,
                                transform = transform,
                                headVis = headVis,
                                isResume = false,
                                isReclaim = isReclaim,
                            )
                        }
                    } else {
                        val st = holdStates[person.trackId]
                        if (st != null) {
                            st.flickerMs += elapsed
                            if (st.flickerMs > JOIN_FLICKER_MS) {
                                holdStates.remove(person.trackId)
                            } else if (st.heldMs >= JOIN_SILENT_GRACE_MS && pose != null) {
                                candidatesOut += buildCandidate(
                                    person = person,
                                    targetSlot = targetSlot,
                                    heldMs = st.heldMs,
                                    pose = pose,
                                    transform = transform,
                                    headVis = headVis,
                                    isResume = false,
                                    isReclaim = isReclaim,
                                )
                            }
                        }
                    }
                }
            }
        }

        activePlayers = if (pausedForMissingPlayers) {
            emptyList()
        } else {
            enrolled.entries.mapNotNull { (slot, trackId) ->
                if (slot >= maxGameSlots || slot in eliminatedGameSlots) null
                else livePlayers[trackId]?.copy(slot = slot)
            }
        }
        joinCandidates = candidatesOut
        return RosterUpdate(
            activePlayers = activePlayers,
            joinCandidates = candidatesOut,
            joinedSlots = joinedSlots,
            resumedSlots = resumedSlots,
            pausedNow = pausedNow,
        )
    }

    private fun buildCandidate(
        person: TrackedPlayer,
        targetSlot: Int,
        heldMs: Long,
        pose: MotionPose,
        transform: FrameTransform,
        headVis: Float,
        isResume: Boolean,
        isReclaim: Boolean,
    ): JoinCandidate {
        val span = (joinHoldMs - JOIN_SILENT_GRACE_MS).coerceAtLeast(1L)
        val progress = ((heldMs - JOIN_SILENT_GRACE_MS).toFloat() / span).coerceIn(0.02f, 1f)
        val nose = person.landmarks.getOrNull(PoseLandmarks.NOSE)
            ?.takeIf { it.visibility >= headVis && it.x.isFinite() && it.y.isFinite() }
        val headX = nose?.let { transform.mapX(it.x) } ?: pose.shoulderCenter.x
        val headY = nose?.let { transform.mapY(it.y) } ?: (pose.shoulderCenter.y - pose.torsoHeight * 0.35f)
        return JoinCandidate(person.trackId, targetSlot, progress, headX, headY, isResume = isResume, isReclaim = isReclaim)
    }

    companion object {
        const val JOIN_HOLD_MS = 650L
        const val JOIN_SILENT_GRACE_MS = 140L
        const val JOIN_FLICKER_MS = 220L
        const val MISSING_RECLAIM_GRACE_MS = 1_500L
    }
}
