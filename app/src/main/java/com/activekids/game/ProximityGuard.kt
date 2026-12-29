package com.activekids.game

import com.activekids.pose.Landmark
import com.activekids.pose.PlayerTracker
import com.activekids.pose.TrackedPlayer
import kotlin.math.hypot

internal enum class ProximityState {
    CLEAR,
    WARNING,
    PAUSED,
    RESUMING,
}

internal data class ProximitySnapshot(
    val state: ProximityState = ProximityState.CLEAR,
    val tooCloseSlots: List<Int> = emptyList(),
    val bystanderTooClose: Boolean = false,
    val closestRatio: Float = 0f,
    val progress: Float = 0f,
    val resumeSecondsLeft: Int = 0,
    val playWarningCue: Boolean = false,
    val playResumeCue: Boolean = false,
) {
    val isGamePaused: Boolean get() = state == ProximityState.PAUSED || state == ProximityState.RESUMING
}

/**
 * Eye-safety proximity state machine that warns and pauses active gameplay whenever any child gets too
 * close to the TV/camera, then automatically resumes with a brief countdown once everyone steps back.
 */
internal class ProximityGuard {
    var snapshot: ProximitySnapshot = ProximitySnapshot()
        private set

    private var warnElapsedMs = 0L
    private var safeElapsedMs = 0L
    private var resumeElapsedMs = 0L
    private var sinceWarningCueMs = 0L

    fun reset() {
        warnElapsedMs = 0L
        safeElapsedMs = 0L
        resumeElapsedMs = 0L
        sinceWarningCueMs = 0L
        snapshot = ProximitySnapshot()
    }

    fun evaluate(
        dtMs: Long,
        enabled: Boolean,
        inActiveGame: Boolean,
        players: List<TrackedPlayer>,
        rawPoses: List<List<Landmark>>,
        maxTorsoHeight: Float,
        aspectRatio: Float,
        floorLine: Float = 0f,
        warningMs: Long = WARNING_TO_PAUSE_MS,
    ): ProximitySnapshot {
        if (!enabled || !maxTorsoHeight.isFinite() || maxTorsoHeight <= 0f) {
            reset()
            return snapshot
        }

        val stepMs = dtMs.coerceAtLeast(0L)
        val currentlyPaused = snapshot.state == ProximityState.PAUSED || snapshot.state == ProximityState.RESUMING
        val playerThreshold = if (currentlyPaused) RESUME_HYSTERESIS_RATIO else 1.0f
        val tooCloseSlots = linkedSetOf<Int>()
        var maxRatio = 0f
        var measured = false
        var bystanderTooClose = false

        fun check(pose: List<Landmark>, slot: Int?) {
            val torso = PlayerTracker.apparentTorsoHeight(pose, aspectRatio)
            val foot = if (floorLine > 0f) FloorBoundary.ankles(pose, VISIBILITY_THRESHOLD) else null
            val feetRatio = if (foot == null) 0f else 1f + (foot - floorLine) / maxTorsoHeight
            val ratio = maxOf(torso / maxTorsoHeight, feetRatio)
            if (ratio > maxRatio) maxRatio = ratio
            // A cropped, coasting or missing body cannot prove a safe return.
            if (torso > 0f && (floorLine == 0f || foot != null)) measured = true
            if (ratio > playerThreshold) {
                if (slot == null) bystanderTooClose = true else tooCloseSlots += slot
            }
        }
        for (p in players) if (!p.isCoasting) check(p.landmarks, p.slot)
        for (pose in rawPoses) {
            if (pose.count { it.visibility > VISIBILITY_THRESHOLD && it.x.isFinite() && it.y.isFinite() } < MIN_USABLE_LANDMARKS) continue
            val centre = PlayerTracker.poseCentre(pose)
            val tracked = players.firstOrNull {
                val tc = PlayerTracker.poseCentre(it.landmarks)
                hypot(centre.first - tc.first, centre.second - tc.second) <= MATCH_TRACKED_DIST
            }
            // A close raw detection can be dropped by the tracker or lag behind its smoothed pose.
            if (tracked != null || centre.first in BYSTANDER_MIN_X..BYSTANDER_MAX_X) check(pose, tracked?.slot)
        }
        val anyTooClose = tooCloseSlots.isNotEmpty() || bystanderTooClose
        val anyPersonVisible = measured && rawPoses.isNotEmpty()
        if (!inActiveGame) {
            warnElapsedMs = 0L
            safeElapsedMs = 0L
            resumeElapsedMs = 0L
            sinceWarningCueMs = 0L
            snapshot = ProximitySnapshot(
                state = if (anyTooClose) ProximityState.WARNING else ProximityState.CLEAR,
                tooCloseSlots = tooCloseSlots.toList(),
                bystanderTooClose = bystanderTooClose,
                closestRatio = maxRatio,
            )
            return snapshot
        }

        var nextState = snapshot.state
        var progress = 0f
        var resumeSecondsLeft = 0
        var playWarningCue = false
        var playResumeCue = false

        when (snapshot.state) {
            ProximityState.CLEAR -> {
                if (anyTooClose) {
                    warnElapsedMs = stepMs
                    if (warnElapsedMs >= warningMs) {
                        nextState = ProximityState.PAUSED
                        playWarningCue = true
                        sinceWarningCueMs = 0L
                        safeElapsedMs = 0L
                    } else {
                        nextState = ProximityState.WARNING
                        progress = (warnElapsedMs.toFloat() / warningMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                    }
                } else {
                    warnElapsedMs = 0L
                }
            }
            ProximityState.WARNING -> {
                if (anyTooClose) {
                    warnElapsedMs += stepMs
                    if (warnElapsedMs >= warningMs) {
                        nextState = ProximityState.PAUSED
                        playWarningCue = true
                        sinceWarningCueMs = 0L
                        safeElapsedMs = 0L
                    } else {
                        progress = (warnElapsedMs.toFloat() / warningMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
                    }
                } else {
                    warnElapsedMs = 0L
                    nextState = ProximityState.CLEAR
                }
            }
            ProximityState.PAUSED -> {
                if (anyTooClose) {
                    safeElapsedMs = 0L
                    sinceWarningCueMs += stepMs
                    if (sinceWarningCueMs >= WARNING_REPEAT_MS) {
                        sinceWarningCueMs = 0L
                        playWarningCue = true
                    }
                } else if (!anyPersonVisible) {
                    safeElapsedMs = 0L
                } else {
                    safeElapsedMs += stepMs
                    if (safeElapsedMs >= SAFE_CONFIRM_MS) {
                        nextState = ProximityState.RESUMING
                        resumeElapsedMs = 0L
                        progress = 0f
                        resumeSecondsLeft = ((RESUME_COUNTDOWN_MS + 999L) / 1000L).toInt().coerceAtLeast(1)
                    }
                }
            }
            ProximityState.RESUMING -> {
                if (anyTooClose) {
                    nextState = ProximityState.PAUSED
                    safeElapsedMs = 0L
                    resumeElapsedMs = 0L
                    sinceWarningCueMs = 0L
                    playWarningCue = true
                } else if (!anyPersonVisible) {
                    nextState = ProximityState.PAUSED
                    resumeElapsedMs = 0L
                    safeElapsedMs = 0L
                } else {
                    resumeElapsedMs += stepMs
                    if (resumeElapsedMs >= RESUME_COUNTDOWN_MS) {
                        reset()
                        snapshot = ProximitySnapshot(
                            state = ProximityState.CLEAR,
                            closestRatio = maxRatio,
                            playResumeCue = true,
                        )
                        return snapshot
                    }
                    progress = (resumeElapsedMs.toFloat() / RESUME_COUNTDOWN_MS).coerceIn(0f, 1f)
                    resumeSecondsLeft = ((RESUME_COUNTDOWN_MS - resumeElapsedMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                }
            }
        }

        snapshot = ProximitySnapshot(
            state = nextState,
            tooCloseSlots = tooCloseSlots.toList(),
            bystanderTooClose = bystanderTooClose,
            closestRatio = maxRatio,
            progress = progress,
            resumeSecondsLeft = resumeSecondsLeft,
            playWarningCue = playWarningCue,
            playResumeCue = playResumeCue,
        )
        return snapshot
    }

    internal companion object {
        const val WARNING_TO_PAUSE_MS = 550L
        const val SAFE_CONFIRM_MS = 350L
        const val RESUME_COUNTDOWN_MS = 1_500L
        const val WARNING_REPEAT_MS = 5_000L
        const val RESUME_HYSTERESIS_RATIO = 0.90f
        const val BYSTANDER_MIN_X = 0.12f
        const val BYSTANDER_MAX_X = 0.88f
        const val MATCH_TRACKED_DIST = 0.08f
        private const val VISIBILITY_THRESHOLD = 0.15f
        private const val MIN_USABLE_LANDMARKS = 2
    }
}
