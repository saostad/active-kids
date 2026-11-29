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
    private var emptyElapsedMs = 0L
    private var resumeElapsedMs = 0L
    private var sinceWarningCueMs = 0L

    fun reset() {
        warnElapsedMs = 0L
        safeElapsedMs = 0L
        emptyElapsedMs = 0L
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
    ): ProximitySnapshot {
        if (!enabled || !maxTorsoHeight.isFinite() || maxTorsoHeight <= 0f) {
            reset()
            return snapshot
        }

        val stepMs = dtMs.coerceAtLeast(0L)
        val currentlyPaused = snapshot.state == ProximityState.PAUSED || snapshot.state == ProximityState.RESUMING
        val playerThreshold = if (currentlyPaused) RESUME_HYSTERESIS_RATIO else 1.0f
        val bystanderThreshold = if (currentlyPaused) RESUME_HYSTERESIS_RATIO else BYSTANDER_TRIGGER_RATIO

        val tooCloseSlots = ArrayList<Int>(players.size)
        val trackedCentres = ArrayList<Pair<Float, Float>>(players.size)
        var maxRatio = 0f

        for (p in players) {
            trackedCentres += PlayerTracker.poseCentre(p.landmarks)
            val ratio = PlayerTracker.apparentTorsoHeight(p.landmarks, aspectRatio) / maxTorsoHeight
            if (ratio > maxRatio) maxRatio = ratio
            if (ratio > playerThreshold) {
                tooCloseSlots += p.slot
            }
        }

        var usableRawPoseCount = 0
        var bystanderTooClose = false
        for (pose in rawPoses) {
            val usable = pose.count { it.visibility > VISIBILITY_THRESHOLD && it.x.isFinite() && it.y.isFinite() }
            if (usable < MIN_USABLE_LANDMARKS) continue
            usableRawPoseCount++

            val centre = PlayerTracker.poseCentre(pose)
            val matchesTracked = trackedCentres.any { tc ->
                hypot(centre.first - tc.first, centre.second - tc.second) <= MATCH_TRACKED_DIST
            }
            if (matchesTracked) continue

            if (centre.first in BYSTANDER_MIN_X..BYSTANDER_MAX_X) {
                val ratio = PlayerTracker.apparentTorsoHeight(pose, aspectRatio) / maxTorsoHeight
                if (ratio > maxRatio) maxRatio = ratio
                if (ratio > bystanderThreshold) {
                    bystanderTooClose = true
                }
            }
        }

        val anyTooClose = tooCloseSlots.isNotEmpty() || bystanderTooClose
        val anyPersonVisible = players.isNotEmpty() || usableRawPoseCount > 0

        if (!inActiveGame) {
            warnElapsedMs = 0L
            safeElapsedMs = 0L
            emptyElapsedMs = 0L
            resumeElapsedMs = 0L
            sinceWarningCueMs = 0L
            snapshot = ProximitySnapshot(
                state = if (anyTooClose) ProximityState.WARNING else ProximityState.CLEAR,
                tooCloseSlots = tooCloseSlots,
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
                    if (warnElapsedMs >= WARNING_TO_PAUSE_MS) {
                        nextState = ProximityState.PAUSED
                        playWarningCue = true
                        sinceWarningCueMs = 0L
                        safeElapsedMs = 0L
                        emptyElapsedMs = 0L
                    } else {
                        nextState = ProximityState.WARNING
                        progress = (warnElapsedMs.toFloat() / WARNING_TO_PAUSE_MS).coerceIn(0f, 1f)
                    }
                } else {
                    warnElapsedMs = 0L
                }
            }
            ProximityState.WARNING -> {
                if (anyTooClose) {
                    warnElapsedMs += stepMs
                    if (warnElapsedMs >= WARNING_TO_PAUSE_MS) {
                        nextState = ProximityState.PAUSED
                        playWarningCue = true
                        sinceWarningCueMs = 0L
                        safeElapsedMs = 0L
                        emptyElapsedMs = 0L
                    } else {
                        progress = (warnElapsedMs.toFloat() / WARNING_TO_PAUSE_MS).coerceIn(0f, 1f)
                    }
                } else {
                    warnElapsedMs = 0L
                    nextState = ProximityState.CLEAR
                }
            }
            ProximityState.PAUSED -> {
                if (anyTooClose) {
                    safeElapsedMs = 0L
                    emptyElapsedMs = 0L
                    sinceWarningCueMs += stepMs
                    if (sinceWarningCueMs >= WARNING_REPEAT_MS) {
                        sinceWarningCueMs = 0L
                        playWarningCue = true
                    }
                } else if (!anyPersonVisible) {
                    safeElapsedMs = 0L
                    emptyElapsedMs += stepMs
                    if (emptyElapsedMs >= EMPTY_FRAME_CLEAR_MS) {
                        reset()
                        return snapshot
                    }
                } else {
                    emptyElapsedMs = 0L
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
                    emptyElapsedMs = 0L
                    resumeElapsedMs = 0L
                    sinceWarningCueMs = 0L
                    playWarningCue = true
                } else if (!anyPersonVisible) {
                    emptyElapsedMs += stepMs
                    if (emptyElapsedMs >= EMPTY_FRAME_CLEAR_MS) {
                        reset()
                        return snapshot
                    }
                    progress = (resumeElapsedMs.toFloat() / RESUME_COUNTDOWN_MS).coerceIn(0f, 1f)
                    resumeSecondsLeft = ((RESUME_COUNTDOWN_MS - resumeElapsedMs + 999L) / 1000L).toInt().coerceAtLeast(1)
                } else {
                    emptyElapsedMs = 0L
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
            tooCloseSlots = tooCloseSlots,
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
        const val EMPTY_FRAME_CLEAR_MS = 2_500L
        const val RESUME_COUNTDOWN_MS = 1_500L
        const val WARNING_REPEAT_MS = 5_000L
        const val RESUME_HYSTERESIS_RATIO = 0.90f
        const val BYSTANDER_TRIGGER_RATIO = 1.15f
        const val BYSTANDER_MIN_X = 0.12f
        const val BYSTANDER_MAX_X = 0.88f
        const val MATCH_TRACKED_DIST = 0.08f
        private const val VISIBILITY_THRESHOLD = 0.15f
        private const val MIN_USABLE_LANDMARKS = 2
    }
}
