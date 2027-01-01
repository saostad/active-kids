package com.activekids.pose

import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.hypot

data class TrackedPlayer(
    val slot: Int,
    val landmarks: List<Landmark>,
    val isCoasting: Boolean = false,
    val trackId: Int = slot,
    val canEnroll: Boolean = true,
    val sampleIntervalMs: Long? = null,
    /** The same assigned person before smoothing for timing push-offs and fast Sega strikes. */
    val takeoffLandmarks: List<Landmark>? = null,
    val captureMs: Long? = null,
    val captureAgeMs: Long? = null,
)

/**
 * Keeps each person on a consistent "player slot" (colour, character, and score) across frames.
 * Combines bounded scale-aware matching, overlapping-duplicate collapse, brief dropout coasting,
 * depth filtering, and smaller-body (kid-first) slot prioritization.
 */
class PlayerTracker {
    private data class SlotState(
        var x: Float,
        var y: Float,
        var size: Float,
        var lastSeenMs: Long,
        var lastLandmarks: List<Landmark>,
        val trackId: Int,
        val appearance: TorsoAppearance?,
        val previousCentre: CentreSample?,
        val independentBystander: Boolean = true,
    )

    private data class CentreSample(val x: Float, val y: Float, val timestampMs: Long)

    private data class PendingEntry(
        var x: Float,
        var y: Float,
        var size: Float,
        val firstSeenMs: Long,
        var lastSeenMs: Long,
        var framesSeen: Int,
    )

    private val slots = HashMap<Int, SlotState>()
    private val pendingEntries = mutableListOf<PendingEntry>()
    private val returnObservations = HashMap<Int, ReturnObservation>()
    private var nextTrackId = 0

    fun reset() {
        slots.clear()
        pendingEntries.clear()
        returnObservations.clear()
    }

    fun assign(
        poses: List<List<Landmark>>,
        maxSlots: Int,
        minTorsoHeight: Float = 0f,
        maxTorsoHeight: Float = Float.POSITIVE_INFINITY,
        aspectRatio: Float = 16f / 9f,
        timestampMs: Long = 0L,
        preferSmallerBodies: Boolean = true,
        joinZoneHalfWidth: Float = 0.5f,
        joinMinVisibility: Float? = null,
        reservedTrackIds: Set<Int> = emptySet(),
        appearances: List<TorsoAppearance?> = emptyList(),
        lockPercent: Int = AppSettings().playerLockPercent,
        signalGraceMs: Long = (AppSettings().playerSignalGapSeconds * 1000).toLong(),
        trackSpectators: Boolean = false,
        recoverableTrackIds: Set<Int> = reservedTrackIds,
        localRecoveryMs: Long = AppSettings().playerLossToleranceMs,
    ): List<TrackedPlayer> {
        val reserved = slots.filterValues { it.trackId in reservedTrackIds }
        slots.keys.removeAll { it >= maxSlots && it !in reserved }
        if (timestampMs > 0L) {
            slots.entries.removeIf { (id, s) ->
                id !in reserved && s.lastSeenMs > 0L && timestampMs - s.lastSeenMs > SLOT_EXPIRE_MS
            }
            pendingEntries.removeAll { timestampMs - it.lastSeenMs > PENDING_EXPIRE_MS }
        }
        if (maxSlots <= 0) return emptyList()

        val usable = poses.indices.filter { i ->
            poses[i].count { it.visibility > VISIBILITY_THRESHOLD && it.x.isFinite() && it.y.isFinite() } >= 2
        }
        // Always collapse near-identical duplicate detector boxes for the same person;
        // when slots are reserved, require matching torso joints & shirt color so two real crossing people stay distinct.
        val indices = deduplicatePoses(poses, usable, aspectRatio, appearances, strict = reserved.isNotEmpty())
        val activePoses = indices.map(poses::get)
        val colors = indices.map(appearances::getOrNull)
        val centres = activePoses.map(::centre)
        val sizes = activePoses.map { apparentTorsoHeight(it, aspectRatio) }
        val eligible = activePoses.indices.map { pose ->
            sizes[pose] >= minTorsoHeight && canJoin(activePoses[pose], joinZoneHalfWidth, joinMinVisibility)
        }

        val poseToSlot = HashMap<Int, Int>()
        val usedSlots = HashSet<Int>()
        val walkedOutOfDepthSlots = HashSet<Int>()
        val reassignedSlots = HashSet<Int>()

        val tolerance = 1f - lockPercent / 200f
        val locked = lockedMatches(
            reserved, recoverableTrackIds, activePoses, centres, sizes, colors,
            aspectRatio, timestampMs, signalGraceMs, localRecoveryMs, tolerance,
        )
        val protectedPoses = locked.mapTo(HashSet()) { it.pose }
        val localLockedSlots = HashSet<Int>()
        val margin = (1f - tolerance) / 2f
        val observedReturns = HashSet<Int>()
        for (best in locked.sortedBy { it.score }) {
            if (sizes[best.pose] < minTorsoHeight * DEPTH_HYSTERESIS_FACTOR) continue
            if (locked.any { other -> other != best &&
                    (other.slot == best.slot || other.pose == best.pose) && other.score <= best.score + margin
                }
            ) continue
            // An already tracked independent bystander with an equally plausible claim makes the pose unsafe to use.
            if (slots.any { (slot, other) ->
                    slot !in reserved && other.independentBystander && other.appearance != null &&
                        timestampMs - other.lastSeenMs <= maxOf(signalGraceMs, localRecoveryMs) &&
                        identityMatch(other, centres[best.pose], sizes[best.pose], colors[best.pose],
                            aspectRatio, timestampMs, signalGraceMs, localRecoveryMs, tolerance)?.let {
                            it.kind != MatchKind.DISTANT &&
                                (best.match.kind == MatchKind.MOTION || it.score <= best.score + margin)
                        } == true
                }
            ) continue
            if (best.match.kind == MatchKind.DISTANT) {
                val trackId = reserved.getValue(best.slot).trackId
                val centre = centres[best.pose]
                val previous = returnObservations[trackId]?.takeIf {
                    timestampMs - it.lastSeenMs in 1L..signalGraceMs &&
                        centreDistance(it.centre, centre, aspectRatio) <= sizes[best.pose] * tolerance
                }
                val firstSeen = previous?.firstSeenMs ?: timestampMs
                if (timestampMs - firstSeen < signalGraceMs) {
                    observedReturns += trackId
                    returnObservations[trackId] = ReturnObservation(centre, firstSeen, timestampMs)
                    continue
                }
            } else {
                localLockedSlots += best.slot
            }
            poseToSlot[best.pose] = best.slot
            usedSlots += best.slot
        }
        returnObservations.keys.retainAll(observedReturns)

        // Stage B: Bounded, scale-aware matching to existing active or recently seen slots.
        val candidates = buildList {
            centres.forEachIndexed { pose, c ->
                if (pose in poseToSlot) return@forEachIndexed
                val size = sizes[pose]
                slots.forEach { (slotId, seen) ->
                    if (slotId in reserved) return@forEach
                    val colorDiff = seen.appearance?.let { previous -> colors[pose]?.difference(previous) }
                    if (colorDiff != null && colorDiff > tolerance * tolerance / 2f) return@forEach
                    val dist = hypot(c.first - seen.x, c.second - seen.y)
                    val missingMs = if (timestampMs > 0L && seen.lastSeenMs > 0L) {
                        (timestampMs - seen.lastSeenMs).coerceAtLeast(0L)
                    } else {
                        0L
                    }
                    val soloQuickDash = slots.size == 1 && activePoses.size == 1 && missingMs <= VACATE_RECLAIM_MS
                    val maxDist = when {
                        soloQuickDash -> SOLO_MATCH_DIST
                        missingMs > ACTIVE_DROP_THRESHOLD_MS -> RETURN_MATCH_DIST
                        else -> ACTIVE_MATCH_DIST
                    }
                    if (dist > maxDist) return@forEach

                    val withinDepth = trackSpectators || minTorsoHeight <= 0f ||
                        size >= minTorsoHeight ||
                        (dist <= DEPTH_HYSTERESIS_DIST && size >= minTorsoHeight * DEPTH_HYSTERESIS_FACTOR)
                    if (!withinDepth) {
                        if (dist <= DEPTH_HYSTERESIS_DIST) walkedOutOfDepthSlots += slotId
                        return@forEach
                    }

                    val sizePenalty = if (seen.size > MIN_COMPARABLE_SIZE && size > MIN_COMPARABLE_SIZE) {
                        val ratio = maxOf(size, seen.size) / minOf(size, seen.size)
                        if (ratio > MAX_SIZE_SWAP_RATIO && dist > CLOSE_OVERLAP_DIST) return@forEach
                        abs(size - seen.size) * SIZE_PENALTY_WEIGHT
                    } else {
                        0f
                    }
                    add(Triple(pose, slotId, dist + sizePenalty + (colorDiff ?: 0f)))
                }
            }
        }.sortedBy { it.third }

        for ((pose, slotId, _) in candidates) {
            if (pose !in poseToSlot && slotId !in usedSlots) {
                poseToSlot[pose] = slotId
                usedSlots += slotId
            }
        }

        // Stage C: Track and confirm newcomers before handing out slots (blocks 1-frame ghost glitches).
        // Avoid spawning a phantom spectator directly on top of a missing reserved player during a brief lighting/occlusion glitch.
        val colorTolerance = tolerance * tolerance / 2f
        val eligibleNew = activePoses.indices.filter { pose ->
            if (pose in poseToSlot || pose in protectedPoses) return@filter false
            if (!eligible[pose] && !(trackSpectators && colors[pose] != null)) return@filter false
            val onRecentlyMissingReserved = reserved.any { (rSlot, rState) ->
                rSlot !in usedSlots &&
                    timestampMs > 0L && rState.lastSeenMs > 0L &&
                    (timestampMs - rState.lastSeenMs) in 0L..signalGraceMs &&
                    centreDistance(centres[pose], rState.x to rState.y, aspectRatio) <=
                        maxOf(sizes[pose], rState.size) * tolerance * 1.5f &&
                    (rState.appearance == null || colors[pose] == null ||
                        colors[pose]!!.difference(rState.appearance) <= colorTolerance * 1.5f)
            }
            !onRecentlyMissingReserved
        }
        val poseToPending = HashMap<Int, PendingEntry>()
        val confirmedNew = if (timestampMs <= 0L) {
            eligibleNew
        } else {
            matchPendingEntries(eligibleNew, centres, sizes, timestampMs, poseToPending)
            val instantEmptyRoom = slots.isEmpty()
            eligibleNew.filter { pose ->
                val entry = poseToPending[pose]!!
                instantEmptyRoom || entry.framesSeen >= NEW_PLAYER_CONFIRM_FRAMES
            }
        }

        // Stage D: Assign available fresh slots (or long-vacated slots) honoring kid-first size priority.
        val freshSlots = (0 until maxSlots).filter { it !in usedSlots && it !in slots }
        val reclaimableSlots = if (timestampMs > 0L) {
            (0 until maxSlots)
                .filter {
                    it !in usedSlots &&
                        it !in reserved &&
                        it in slots &&
                        slots[it]!!.lastSeenMs > 0L &&
                        timestampMs - slots[it]!!.lastSeenMs >= VACATE_RECLAIM_MS
                }
                .sortedByDescending { timestampMs - slots[it]!!.lastSeenMs }
        } else {
            emptyList()
        }
        val availableSlots = freshSlots + reclaimableSlots
        val orderedNew = orderByPriority(confirmedNew, sizes, centres, preferSmallerBodies, availableSlots.size, maxTorsoHeight)
        orderedNew.take(availableSlots.size).zip(availableSlots).forEach { (pose, slotId) ->
            poseToSlot[pose] = slotId
            usedSlots += slotId
            if (slotId in slots) reassignedSlots += slotId
            poseToPending[pose]?.let { pendingEntries.remove(it) }
        }

        // Stage E: Preempt corner/sofa occupants for center players, or adults for waiting kids when all slots are full.
        if (timestampMs > 0L && orderedNew.size > availableSlots.size) {
            val waiting = orderedNew.drop(availableSlots.size)
            for (newPose in waiting) {
                val entry = poseToPending[newPose] ?: continue
                if (entry.framesSeen < PREEMPT_MIN_FRAMES || timestampMs - entry.firstSeenMs < KID_PREEMPT_MS) continue
                val newCentre = centres[newPose]
                val newSize = sizes[newPose]

                val victimSlot = findPreemptibleSlot(
                    newCentre = newCentre,
                    newSize = newSize,
                    preferSmallerBodies = preferSmallerBodies,
                    maxTorsoHeight = maxTorsoHeight,
                    maxSlots = maxSlots,
                    poseToSlot = poseToSlot,
                    centres = centres,
                    sizes = sizes,
                    timestampMs = timestampMs,
                    reservedSlots = reserved.keys,
                ) ?: continue
                poseToSlot.entries.removeIf { it.value == victimSlot }
                poseToSlot[newPose] = victimSlot
                usedSlots += victimSlot
                reassignedSlots += victimSlot
                pendingEntries.remove(entry)
            }
        }

        // Stage F: Update slot states and emit active + briefly coasting players ordered by slot.
        poseToSlot.forEach { (pose, slotId) ->
            val c = centres[pose]
            val size = sizes[pose]
            val prev = slots[slotId]
            val smoothedSize = if (
                prev != null &&
                slotId !in reassignedSlots &&
                prev.size > MIN_COMPARABLE_SIZE &&
                size > MIN_COMPARABLE_SIZE
            ) {
                prev.size * 0.7f + size * 0.3f
            } else {
                size
            }
            val previous = prev?.takeUnless { slotId in reassignedSlots }
            val appearance = if (slotId in reserved) {
                val prevAppearance = previous?.appearance
                val currentAppearance = colors[pose]
                when {
                    prevAppearance == null -> currentAppearance
                    currentAppearance != null && slotId in localLockedSlots ->
                        prevAppearance.blend(currentAppearance, APPEARANCE_EMA_WEIGHT)
                    else -> prevAppearance
                }
            } else {
                colors[pose] ?: previous?.appearance
            }
            val allReservedMatched = reserved.isNotEmpty() && reserved.keys.all { it in usedSlots }
            val independentBystander = when {
                slotId in reserved -> true
                previous != null -> previous.independentBystander || allReservedMatched
                else -> reserved.none { (rSlot, rState) ->
                    rSlot !in usedSlots &&
                        timestampMs > 0L && rState.lastSeenMs > 0L &&
                        (timestampMs - rState.lastSeenMs) in 0L..maxOf(signalGraceMs, localRecoveryMs) &&
                        centreDistance(c, rState.x to rState.y, aspectRatio) <=
                            maxOf(size, rState.size) * tolerance * 1.5f
                }
            }
            slots[slotId] = SlotState(
                c.first, c.second, smoothedSize, timestampMs, activePoses[pose],
                previous?.trackId ?: nextTrackId++, appearance,
                previous?.takeIf { it.lastSeenMs in 1L until timestampMs }
                    ?.let { CentreSample(it.x, it.y, it.lastSeenMs) },
                independentBystander = independentBystander,
            )
        }

        val result = ArrayList<TrackedPlayer>(poseToSlot.size + slots.size)
        poseToSlot.forEach { (pose, slotId) ->
            result += TrackedPlayer(
                slotId, activePoses[pose], trackId = slots.getValue(slotId).trackId,
                canEnroll = !trackSpectators || eligible[pose],
            )
        }
        if (timestampMs > 0L) {
            slots.forEach { (slotId, state) ->
                if (
                    slotId !in usedSlots &&
                    slotId !in walkedOutOfDepthSlots &&
                    state.lastSeenMs > 0L &&
                    (timestampMs - state.lastSeenMs) in 1L..COAST_MS
                ) {
                    result += TrackedPlayer(slotId, state.lastLandmarks, isCoasting = true, trackId = state.trackId)
                }
            }
        }
        result.sortBy { it.slot }
        return result
    }

    private data class ReturnObservation(val centre: Pair<Float, Float>, val firstSeenMs: Long, val lastSeenMs: Long)
    private enum class MatchKind { LOCAL, MOTION, DISTANT }
    private data class IdentityMatch(val score: Float, val kind: MatchKind)
    private data class LockedMatch(val pose: Int, val slot: Int, val match: IdentityMatch) {
        val score get() = match.score
    }

    private fun lockedMatches(
        reserved: Map<Int, SlotState>,
        recoverableTrackIds: Set<Int>,
        poses: List<List<Landmark>>,
        centres: List<Pair<Float, Float>>,
        sizes: List<Float>,
        colors: List<TorsoAppearance?>,
        aspectRatio: Float,
        timestampMs: Long,
        signalGraceMs: Long,
        localRecoveryMs: Long,
        tolerance: Float,
    ): List<LockedMatch> = buildList {
        for ((slot, state) in reserved) {
            val recoveryMs = if (state.trackId in recoverableTrackIds) localRecoveryMs else 0L
            val candidates = centres.indices.mapNotNull { pose ->
                val match = identityMatch(
                    state, centres[pose], sizes[pose], colors[pose], aspectRatio, timestampMs, signalGraceMs,
                    recoveryMs, tolerance,
                ) ?: return@mapNotNull null
                if (match.kind != MatchKind.LOCAL) {
                    if (state.trackId !in recoverableTrackIds) return@mapNotNull null
                    val referenceWidth = shoulderSpan(state.lastLandmarks, aspectRatio) / state.size
                    val width = shoulderSpan(poses[pose], aspectRatio) / sizes[pose]
                    if (minOf(width, referenceWidth) <= 0f ||
                        abs(width - referenceWidth) > maxOf(width, referenceWidth) * tolerance / 2f
                    ) return@mapNotNull null
                }
                LockedMatch(pose, slot, match)
            }
            // Local matches and recent movement take priority over a distant return that still needs confirmation.
            val continuous = candidates.filterNot { it.match.kind == MatchKind.DISTANT }
            addAll(continuous.ifEmpty { candidates })
        }
    }

    private fun identityMatch(
        state: SlotState,
        centre: Pair<Float, Float>,
        size: Float,
        color: TorsoAppearance?,
        aspectRatio: Float,
        timestampMs: Long,
        signalGraceMs: Long,
        localRecoveryMs: Long,
        tolerance: Float,
    ): IdentityMatch? {
        if (minOf(size, state.size) <= MIN_COMPARABLE_SIZE) return null
        val missingMs = timestampMs - state.lastSeenMs
        val returning = missingMs > signalGraceMs

        val colorTolerance = tolerance * tolerance / 2f
        val colorChange = if (state.appearance != null) {
            val measured = color?.difference(state.appearance)
            if (measured == null) {
                null
            } else {
                if (measured > colorTolerance) return null
                measured
            }
        } else {
            null
        }

        val localReach = maxOf(size, state.size) * tolerance * 1.5f
        val distance = centreDistance(state.x to state.y, centre, aspectRatio)
        // Reconnecting after a longer gap normally requires a shirt match; if no shirt sample is
        // available (e.g. arms across chest or hips clipped at enrollment), allow recovery only
        // when the player is still standing right in their own spot within localRecoveryMs.
        val stationaryWithoutColor = colorChange == null &&
            missingMs <= localRecoveryMs &&
            distance <= localReach * 0.65f
        if (returning && colorChange == null && !stationaryWithoutColor) return null
        // A nearby player can crouch during a camera dropout. Allow active movement scale change
        // when their position and shirt match closely within localRecoveryMs.
        val localRecoveryColorLimit = if (distance <= localReach * 0.5f) colorTolerance else colorTolerance * 0.75f
        val localRecovery = missingMs <= localRecoveryMs && distance <= localReach &&
            (stationaryWithoutColor || (colorChange != null && colorChange <= localRecoveryColorLimit))
        val maxScaleChange = if (!returning || localRecovery) {
            maxOf(tolerance / 2f, ACTIVE_MAX_SCALE_CHANGE)
        } else tolerance / 2f
        val scaleChange = abs(size - state.size) / maxOf(size, state.size)
        if (scaleChange > maxScaleChange) return null
        val reach = if (returning) 2f * localReach else localReach
        val colorCost = when {
            colorChange != null -> colorChange / colorTolerance
            state.appearance != null -> MISSING_COLOR_PENALTY
            else -> 0f
        }
        val otherCost = scaleChange / maxScaleChange + colorCost
        if (distance <= reach) return IdentityMatch(distance / reach + otherCost, MatchKind.LOCAL)

        // A larger move needs a close shirt match. A recent trajectory can bridge a dropped camera frame.
        if (timestampMs <= 0L || colorChange == null || colorChange > colorTolerance / 2f) return null
        if (centre.first !in 0f..1f || centre.second !in 0f..1f) return null
        if (missingMs in 1L..minOf(signalGraceMs, localRecoveryMs)) {
            val prediction = predictCentre(state, missingMs, signalGraceMs)
            if (prediction != null) {
                val residual = centreDistance(prediction, centre, aspectRatio)
                val motionReach = minOf(size, state.size) * tolerance
                if (residual <= motionReach) {
                    return IdentityMatch(1f + residual / motionReach + otherCost, MatchKind.MOTION)
                }
            }
        }

        // Without recent motion, confirm the distant return over a sequence of frames.
        return IdentityMatch(1f + distance / hypot(aspectRatio, 1f) + otherCost, MatchKind.DISTANT)
    }

    private fun predictCentre(state: SlotState, gapMs: Long, signalGraceMs: Long): Pair<Float, Float>? {
        val previous = state.previousCentre ?: return null
        val sampleMs = state.lastSeenMs - previous.timestampMs
        if (sampleMs !in 1L..signalGraceMs) return null
        val steps = gapMs.toFloat() / sampleMs
        val x = state.x + (state.x - previous.x) * steps
        val y = state.y + (state.y - previous.y) * steps
        return if (x in 0f..1f && y in 0f..1f) x to y else null
    }

    private fun centreDistance(a: Pair<Float, Float>, b: Pair<Float, Float>, aspectRatio: Float) =
        hypot((a.first - b.first) * aspectRatio, a.second - b.second)

    private fun shoulderSpan(pose: List<Landmark>, aspectRatio: Float): Float {
        val left = pose.getOrNull(PoseLandmarks.LEFT_SHOULDER) ?: return 0f
        val right = pose.getOrNull(PoseLandmarks.RIGHT_SHOULDER) ?: return 0f
        val span = centreDistance(left.x to left.y, right.x to right.y, aspectRatio)
        return if (span.isFinite()) span else 0f
    }

    private fun matchPendingEntries(
        eligibleNew: List<Int>,
        centres: List<Pair<Float, Float>>,
        sizes: List<Float>,
        timestampMs: Long,
        outPoseToPending: MutableMap<Int, PendingEntry>,
    ) {
        val usedPending = HashSet<PendingEntry>()
        val pairs = buildList {
            for (pose in eligibleNew) {
                val c = centres[pose]
                val size = sizes[pose]
                for (entry in pendingEntries) {
                    val dist = hypot(c.first - entry.x, c.second - entry.y)
                    if (dist > PENDING_MATCH_DIST) continue
                    if (entry.size > MIN_COMPARABLE_SIZE && size > MIN_COMPARABLE_SIZE) {
                        val ratio = maxOf(size, entry.size) / minOf(size, entry.size)
                        if (ratio > MAX_SIZE_SWAP_RATIO) continue
                    }
                    add(Triple(pose, entry, dist + abs(size - entry.size) * 0.6f))
                }
            }
        }.sortedBy { it.third }

        for ((pose, entry, _) in pairs) {
            if (pose !in outPoseToPending && entry !in usedPending) {
                usedPending += entry
                outPoseToPending[pose] = entry
                val c = centres[pose]
                val size = sizes[pose]
                entry.x = c.first
                entry.y = c.second
                entry.size = if (entry.size > MIN_COMPARABLE_SIZE && size > MIN_COMPARABLE_SIZE) {
                    entry.size * 0.6f + size * 0.4f
                } else {
                    size
                }
                entry.lastSeenMs = timestampMs
                entry.framesSeen += 1
            }
        }

        for (pose in eligibleNew) {
            if (pose !in outPoseToPending) {
                val c = centres[pose]
                val entry = PendingEntry(
                    x = c.first,
                    y = c.second,
                    size = sizes[pose],
                    firstSeenMs = timestampMs,
                    lastSeenMs = timestampMs,
                    framesSeen = 1,
                )
                pendingEntries += entry
                outPoseToPending[pose] = entry
            }
        }
    }

    private fun findPreemptibleSlot(
        newCentre: Pair<Float, Float>,
        newSize: Float,
        preferSmallerBodies: Boolean,
        maxTorsoHeight: Float,
        maxSlots: Int,
        poseToSlot: Map<Int, Int>,
        centres: List<Pair<Float, Float>>,
        sizes: List<Float>,
        timestampMs: Long,
        reservedSlots: Set<Int>,
    ): Int? {
        val slotToPose = HashMap<Int, Int>(poseToSlot.size)
        poseToSlot.forEach { (pose, slotId) -> slotToPose[slotId] = pose }

        val newInCenter = isInCenterZone(newCentre)
        val newTooClose = isTooClose(newSize, maxTorsoHeight)
        val newCenterDist = centerDist(newCentre)

        // Priority 1: A steady in-band center-zone player preempts outer corner/sofa spectators or too-close passersby.
        if (newInCenter && !newTooClose) {
            for (slotId in 0 until maxSlots) {
                if (slotId in reservedSlots) continue
                val holder = activeOrCoastingHolder(slotId, slotToPose, centres, sizes, timestampMs) ?: continue
                val holderOutsideCenter = !isInCenterZone(holder.centre) && holder.centerDist > newCenterDist + CENTER_PREEMPT_MARGIN
                val holderTooClose = isTooClose(holder.size, maxTorsoHeight)
                if (holderOutsideCenter || holderTooClose) {
                    return slotId
                }
            }
        }

        // Priority 2: Inside the same zone, a smaller kid preempts a much larger adult (never let a corner or too-close person preempt an ideal center player).
        if (!preferSmallerBodies || newSize <= MIN_COMPARABLE_SIZE) return null
        var bestSlot: Int? = null
        var largestHolderSize = newSize * KID_PREEMPT_RATIO
        for (slotId in 0 until maxSlots) {
            if (slotId in reservedSlots) continue
            val holder = activeOrCoastingHolder(slotId, slotToPose, centres, sizes, timestampMs) ?: continue
            val holderInCenter = isInCenterZone(holder.centre)
            val holderTooClose = isTooClose(holder.size, maxTorsoHeight)
            if (!newInCenter && holderInCenter) continue
            if (newTooClose && !holderTooClose && holderInCenter) continue
            if (holder.size > largestHolderSize) {
                largestHolderSize = holder.size
                bestSlot = slotId
            }
        }
        return bestSlot
    }

    private data class HolderInfo(val centre: Pair<Float, Float>, val centerDist: Float, val size: Float)

    private fun activeOrCoastingHolder(
        slotId: Int,
        slotToPose: Map<Int, Int>,
        centres: List<Pair<Float, Float>>,
        sizes: List<Float>,
        timestampMs: Long,
    ): HolderInfo? {
        val poseIdx = slotToPose[slotId]
        if (poseIdx != null) {
            val c = centres[poseIdx]
            return HolderInfo(c, centerDist(c), sizes[poseIdx])
        }
        val coasting = slots[slotId] ?: return null
        if (coasting.lastSeenMs <= 0L || (timestampMs - coasting.lastSeenMs) !in 1L..COAST_MS) return null
        val c = coasting.x to coasting.y
        return HolderInfo(c, centerDist(c), coasting.size)
    }

    /**
     * Orders candidate poses for slot assignment:
     * 1. Ideal in-band center play-zone players beat too-close passersby and outer corner/sofa spectators.
     * 2. Inside the center play zone, smaller bodies (kids) beat larger adults when [preferSmallerBodies] is true,
     *    choosing the closest-to-center players when a size band exceeds remaining [selectLimit], then ordering selected
     *    players cleanly left-to-right.
     */
    private fun orderByPriority(
        indices: List<Int>,
        sizes: List<Float>,
        centres: List<Pair<Float, Float>>,
        preferSmallerBodies: Boolean,
        selectLimit: Int,
        maxTorsoHeight: Float = Float.POSITIVE_INFINITY,
    ): List<Int> {
        if (indices.size <= 1) return indices

        val idealCenterTier = indices.filter { isInCenterZone(centres[it]) && !isTooClose(sizes[it], maxTorsoHeight) }
        val closeCenterTier = indices.filter { isInCenterZone(centres[it]) && isTooClose(sizes[it], maxTorsoHeight) }
        val edgeTier = indices.filter { !isInCenterZone(centres[it]) }

        val selected = ArrayList<Int>(indices.size)
        val overflow = ArrayList<Int>(indices.size)
        var remaining = selectLimit.coerceAtLeast(0)

        fun takeOrderedBucket(bucket: List<Int>) {
            if (bucket.isEmpty()) return
            val sorted = bucket.sortedWith(
                compareBy<Int> { centerDist(centres[it]) }
                    .thenBy { if (preferSmallerBodies) sizes[it] else -sizes[it] }
                    .thenBy { centres[it].first },
            )
            if (remaining > 0) {
                val pickCount = minOf(remaining, sorted.size)
                selected += sorted.take(pickCount).sortedBy { centres[it].first }
                overflow += sorted.drop(pickCount)
                remaining -= pickCount
            } else {
                overflow += sorted
            }
        }

        fun takeCenterTier() {
            if (idealCenterTier.isEmpty()) return
            if (!preferSmallerBodies) {
                val sorted = idealCenterTier.sortedWith(
                    compareByDescending<Int> { sizes[it] }.thenBy { centerDist(centres[it]) }.thenBy { centres[it].first },
                )
                val pickCount = minOf(remaining, sorted.size)
                selected += sorted.take(pickCount).sortedBy { centres[it].first }
                overflow += sorted.drop(pickCount)
                remaining -= pickCount
                return
            }

            val bySize = idealCenterTier.sortedWith(
                compareBy<Int> { sizes[it] }.thenBy { centerDist(centres[it]) }.thenBy { centres[it].first },
            )
            val bands = ArrayList<MutableList<Int>>()
            var bandAnchor = sizes[bySize[0]]
            var curBand = ArrayList<Int>()
            for (idx in bySize) {
                val s = sizes[idx]
                val startsNewBand = if (bandAnchor <= MIN_COMPARABLE_SIZE) {
                    s > MIN_COMPARABLE_SIZE
                } else {
                    s > bandAnchor * SIMILAR_SIZE_BAND_RATIO
                }
                if (curBand.isNotEmpty() && startsNewBand) {
                    bands += curBand
                    curBand = ArrayList()
                    bandAnchor = s
                }
                curBand += idx
            }
            if (curBand.isNotEmpty()) bands += curBand

            for (band in bands) {
                if (remaining <= 0) {
                    overflow += band.sortedWith(compareBy<Int> { centerDist(centres[it]) }.thenBy { sizes[it] }.thenBy { centres[it].first })
                } else if (band.size <= remaining) {
                    selected += band.sortedBy { centres[it].first }
                    remaining -= band.size
                } else {
                    val closest = band.sortedWith(compareBy<Int> { centerDist(centres[it]) }.thenBy { centres[it].first })
                    selected += closest.take(remaining).sortedBy { centres[it].first }
                    overflow += closest.drop(remaining)
                    remaining = 0
                }
            }
        }

        takeCenterTier()
        takeOrderedBucket(closeCenterTier)
        takeOrderedBucket(edgeTier)

        return selected + overflow
    }

    private fun deduplicatePoses(
        poses: List<List<Landmark>>,
        usable: List<Int>,
        aspectRatio: Float,
        appearances: List<TorsoAppearance?> = emptyList(),
        strict: Boolean = false,
    ): List<Int> {
        if (usable.size <= 1) return usable

        val centres = usable.map { centre(poses[it]) }
        val sizes = usable.map { apparentTorsoHeight(poses[it], aspectRatio) }
        val qualities = usable.map { poseQuality(poses[it]) }
        val order = usable.indices.sortedByDescending { qualities[it] }
        val kept = ArrayList<Int>(usable.size)

        for (idx in order) {
            val c = centres[idx]
            val s = sizes[idx]
            val poseIdx = usable[idx]
            val color = appearances.getOrNull(poseIdx)
            val isDuplicate = kept.any { prevIdx ->
                val pc = centres[prevIdx]
                val ps = sizes[prevIdx]
                val dist = hypot(c.first - pc.first, c.second - pc.second)
                if (dist > DUPLICATE_DIST) return@any false
                if (!strict) {
                    if (s <= MIN_COMPARABLE_SIZE && ps <= MIN_COMPARABLE_SIZE) return@any true
                    if (s <= MIN_COMPARABLE_SIZE || ps <= MIN_COMPARABLE_SIZE) return@any false
                    return@any maxOf(s, ps) / minOf(s, ps) <= DUPLICATE_SIZE_RATIO
                }
                if (s <= MIN_COMPARABLE_SIZE || ps <= MIN_COMPARABLE_SIZE) return@any false
                if (maxOf(s, ps) / minOf(s, ps) > STRICT_DUPLICATE_SIZE_RATIO) return@any false
                val prevPoseIdx = usable[prevIdx]
                val prevColor = appearances.getOrNull(prevPoseIdx)
                if (color != null && prevColor != null && color.difference(prevColor) > STRICT_DUPLICATE_COLOR_DIFF) {
                    return@any false
                }
                averageTorsoJointDist(poses[poseIdx], poses[prevPoseIdx]) <= STRICT_DUPLICATE_JOINT_DIST
            }
            if (!isDuplicate) kept += idx
        }
        return kept.map(usable::get)
    }

    private fun averageTorsoJointDist(a: List<Landmark>, b: List<Landmark>): Float {
        var sum = 0f
        var count = 0
        for (joint in PoseLandmarks.TORSO) {
            val la = a.getOrNull(joint)?.takeIf { it.visibility > VISIBILITY_THRESHOLD && it.x.isFinite() && it.y.isFinite() }
            val lb = b.getOrNull(joint)?.takeIf { it.visibility > VISIBILITY_THRESHOLD && it.x.isFinite() && it.y.isFinite() }
            if (la != null && lb != null) {
                sum += hypot(la.x - lb.x, la.y - lb.y)
                count++
            }
        }
        return if (count >= 2) sum / count else Float.POSITIVE_INFINITY
    }

    private fun poseQuality(pose: List<Landmark>): Float {
        var score = 0f
        for (idx in PoseLandmarks.TORSO) {
            val lm = pose.getOrNull(idx)
            if (lm != null && lm.x.isFinite() && lm.y.isFinite()) {
                score += lm.visibility.coerceIn(0f, 1f) * 2f
            }
        }
        for (lm in pose) {
            if (lm.visibility > VISIBILITY_THRESHOLD && lm.x.isFinite() && lm.y.isFinite()) {
                score += 0.25f + lm.visibility.coerceIn(0f, 1f) * 0.25f
            }
        }
        return score
    }

    /**
     * Gate for people who don't hold a slot yet. They must stand in the middle join zone and,
     * when [minVisibility] is set, show an upright upper body (both shoulders and a hip, hips
     * below shoulders). Feet or legs poking into a corner while someone sits nearby never qualify.
     * Players who already hold a slot keep being tracked anywhere in the frame.
     */
    private fun canJoin(pose: List<Landmark>, zoneHalfWidth: Float, minVisibility: Float?): Boolean {
        if (minVisibility == null) return abs(centre(pose).first - 0.5f) <= zoneHalfWidth
        val torsoVis = minOf(minVisibility, 0.35f)
        fun visible(idx: Int) = pose.getOrNull(idx)
            ?.takeIf { it.visibility >= torsoVis && it.x.isFinite() && it.y.isFinite() }
        val ls = visible(PoseLandmarks.LEFT_SHOULDER) ?: return false
        val rs = visible(PoseLandmarks.RIGHT_SHOULDER) ?: return false
        val shoulderX = (ls.x + rs.x) / 2f
        val shoulderY = (ls.y + rs.y) / 2f
        val lh = visible(PoseLandmarks.LEFT_HIP)
        val rh = visible(PoseLandmarks.RIGHT_HIP)
        val hips = listOfNotNull(lh, rh)
        if (hips.isNotEmpty()) {
            val hipY = hips.map { it.y }.average().toFloat()
            if (hipY <= shoulderY) return false
        } else if (ls.visibility < minVisibility || rs.visibility < minVisibility) {
            return false
        }
        return abs(shoulderX - 0.5f) <= zoneHalfWidth
    }

    private fun isInCenterZone(centre: Pair<Float, Float>): Boolean =
        abs(centre.first - 0.5f) <= CENTER_ZONE_HALF_WIDTH

    private fun isTooClose(size: Float, maxTorsoHeight: Float): Boolean =
        maxTorsoHeight.isFinite() && size > maxTorsoHeight

    private fun centerDist(centre: Pair<Float, Float>): Float =
        hypot(centre.first - 0.5f, (centre.second - 0.52f) * 0.45f)

    internal fun apparentTorsoHeight(pose: List<Landmark>, aspectRatio: Float = 16f / 9f): Float =
        Companion.apparentTorsoHeight(pose, aspectRatio)

    private fun centre(pose: List<Landmark>): Pair<Float, Float> =
        Companion.poseCentre(pose)

    companion object {
        private const val VISIBILITY_THRESHOLD = 0.15f
        private const val MIN_COMPARABLE_SIZE = 0.01f
        private const val ACTIVE_MATCH_DIST = 0.26f
        private const val ACTIVE_MAX_SCALE_CHANGE = 0.45f
        private const val MISSING_COLOR_PENALTY = 0.35f
        private const val APPEARANCE_EMA_WEIGHT = 0.05f
        private const val SOLO_MATCH_DIST = 0.65f
        private const val RETURN_MATCH_DIST = 0.30f
        private const val ACTIVE_DROP_THRESHOLD_MS = 400L
        private const val DEPTH_HYSTERESIS_DIST = 0.25f
        private const val DEPTH_HYSTERESIS_FACTOR = 0.85f
        private const val MAX_SIZE_SWAP_RATIO = 1.75f
        private const val CLOSE_OVERLAP_DIST = 0.10f
        private const val SIZE_PENALTY_WEIGHT = 0.8f
        private const val DUPLICATE_DIST = 0.065f
        private const val DUPLICATE_SIZE_RATIO = 1.45f
        private const val STRICT_DUPLICATE_SIZE_RATIO = 1.28f
        private const val STRICT_DUPLICATE_JOINT_DIST = 0.045f
        private const val STRICT_DUPLICATE_COLOR_DIFF = 0.10f
        private const val SIMILAR_SIZE_BAND_RATIO = 1.22f
        private const val COAST_MS = 320L
        private const val VACATE_RECLAIM_MS = 1200L
        private const val SLOT_EXPIRE_MS = 4000L
        private const val PENDING_EXPIRE_MS = 600L
        private const val PENDING_MATCH_DIST = 0.14f
        private const val NEW_PLAYER_CONFIRM_FRAMES = 2
        private const val PREEMPT_MIN_FRAMES = 3
        private const val KID_PREEMPT_MS = 450L
        private const val KID_PREEMPT_RATIO = 1.28f
        internal const val CENTER_ZONE_HALF_WIDTH = 0.32f
        private const val CENTER_PREEMPT_MARGIN = 0.18f

        internal fun poseCentre(pose: List<Landmark>): Pair<Float, Float> {
            val visibleTorso = PoseLandmarks.TORSO.mapNotNull {
                pose.getOrNull(it)?.takeIf { lm -> lm.visibility > VISIBILITY_THRESHOLD && lm.x.isFinite() && lm.y.isFinite() }
            }
            val points = visibleTorso.ifEmpty {
                pose.filter { it.visibility > VISIBILITY_THRESHOLD && it.x.isFinite() && it.y.isFinite() }
            }.ifEmpty {
                pose.filter { it.x.isFinite() && it.y.isFinite() }
            }
            if (points.isEmpty()) return 0.5f to 0.5f
            return points.map { it.x }.average().toFloat() to points.map { it.y }.average().toFloat()
        }

        internal fun apparentTorsoHeight(pose: List<Landmark>, aspectRatio: Float = 16f / 9f): Float {
            fun valid(idx: Int): Landmark? = pose.getOrNull(idx)
                ?.takeIf { it.visibility > VISIBILITY_THRESHOLD && it.x.isFinite() && it.y.isFinite() }

            val ls = valid(PoseLandmarks.LEFT_SHOULDER)
            val rs = valid(PoseLandmarks.RIGHT_SHOULDER)
            val lh = valid(PoseLandmarks.LEFT_HIP)
            val rh = valid(PoseLandmarks.RIGHT_HIP)

            val shoulderSpan = if (ls != null && rs != null) {
                hypot((ls.x - rs.x) * aspectRatio, ls.y - rs.y)
            } else {
                0f
            }

            val shoulders = listOfNotNull(ls, rs)
            val hips = listOfNotNull(lh, rh)
            val torsoSpan = if (shoulders.isNotEmpty() && hips.isNotEmpty()) {
                val sx = shoulders.map { it.x }.average().toFloat()
                val sy = shoulders.map { it.y }.average().toFloat()
                val hx = hips.map { it.x }.average().toFloat()
                val hy = hips.map { it.y }.average().toFloat()
                hypot((hx - sx) * aspectRatio, hy - sy)
            } else {
                0f
            }

            if (torsoSpan > 0f || shoulderSpan > 0f) {
                return maxOf(torsoSpan, shoulderSpan * 1.25f)
            }

            // Close-up fallback when hips/shoulders clip off-frame as a kid steps right up to the lens.
            val leftEar = valid(PoseLandmarks.LEFT_EAR)
            val rightEar = valid(PoseLandmarks.RIGHT_EAR)
            val leftEye = valid(PoseLandmarks.LEFT_EYE)
            val rightEye = valid(PoseLandmarks.RIGHT_EYE)
            val nose = valid(PoseLandmarks.NOSE)
            val earSpan = if (leftEar != null && rightEar != null) {
                hypot((leftEar.x - rightEar.x) * aspectRatio, leftEar.y - rightEar.y) * 2.6f
            } else 0f
            val eyeSpan = if (leftEye != null && rightEye != null) {
                hypot((leftEye.x - rightEye.x) * aspectRatio, leftEye.y - rightEye.y) * 5.5f
            } else 0f
            val oneShoulder = ls ?: rs
            val headToShoulder = if (nose != null && oneShoulder != null) {
                hypot((nose.x - oneShoulder.x) * aspectRatio, nose.y - oneShoulder.y) * 1.9f
            } else 0f
            val closeUpEstimate = maxOf(earSpan, eyeSpan, headToShoulder)
            if (closeUpEstimate > 0f) {
                return closeUpEstimate
            }

            var minY = Float.POSITIVE_INFINITY
            var maxY = Float.NEGATIVE_INFINITY
            for (lm in pose) {
                if (lm.visibility > VISIBILITY_THRESHOLD && lm.y.isFinite()) {
                    if (lm.y < minY) minY = lm.y
                    if (lm.y > maxY) maxY = lm.y
                }
            }
            return if (maxY > minY) (maxY - minY) * 0.33f else 0f
        }
    }
}
