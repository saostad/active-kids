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

internal enum class ProximityCause { NONE, TORSO, FLOOR, HEIGHT, INCOMPLETE }

internal data class ProximitySnapshot(
    val state: ProximityState = ProximityState.CLEAR,
    val tooCloseSlots: List<Int> = emptyList(),
    val bystanderTooClose: Boolean = false,
    val cropped: Boolean = false,
    val closestRatio: Float = 0f,
    val progress: Float = 0f,
    val resumeSecondsLeft: Int = 0,
    val cause: ProximityCause = ProximityCause.NONE,
    val confirmed: Boolean = false,
    val playWarningCue: Boolean = false,
    val playResumeCue: Boolean = false,
) {
    val showWarning get() = state == ProximityState.WARNING && confirmed
    val isGamePaused: Boolean get() = state == ProximityState.PAUSED || state == ProximityState.RESUMING
}

/**
 * Eye-safety proximity state machine that warns and pauses active gameplay whenever any child gets too
 * close to the TV/camera, then automatically resumes with a brief countdown once everyone steps back.
 */
internal class ProximityGuard {
    var snapshot: ProximitySnapshot = ProximitySnapshot()
        private set

    private var closeFrames = 0
    private var warnElapsedMs = 0L
    private var safeElapsedMs = 0L
    private var resumeElapsedMs = 0L
    private var sinceWarningCueMs = 0L

    fun reset() {
        closeFrames = 0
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
        maxBodyHeight: Float = DEFAULT_BODY_HEIGHT,
        visibility: Float = VISIBILITY_THRESHOLD,
        freshFrame: Boolean = true,
        confirmFrames: Int = DEFAULT_CONFIRM_FRAMES,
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
        var cause = ProximityCause.NONE
        var measured = false
        var cropped = false
        var bystanderTooClose = false

        fun check(pose: List<Landmark>, slot: Int?, raw: Boolean) {
            val torso = PlayerTracker.apparentTorsoHeight(pose, aspectRatio)
            val height = FloorBoundary.observedHeight(pose, visibility)
            val foot = FloorBoundary.ankles(pose, visibility)
            val boundaryRatio = when {
                floorLine > 0f && foot != null -> 1f + (foot - floorLine) / maxTorsoHeight
                floorLine == 0f && height != null -> height / maxBodyHeight
                else -> 0f
            }
            val torsoRatio = torso / maxTorsoHeight
            val ratio = maxOf(torsoRatio, boundaryRatio)
            if (ratio > maxRatio) {
                maxRatio = ratio
                cause = when {
                    torsoRatio >= boundaryRatio -> ProximityCause.TORSO
                    floorLine > 0f -> ProximityCause.FLOOR
                    else -> ProximityCause.HEIGHT
                }
            }
            // A busy tracker may still have an old, full-length pose. Only a raw
            // observation can prove a safe return, even with another player in view.
            val incomplete = raw && height == null
            if (incomplete) cropped = true
            if (raw && height != null && torso > 0f) measured = true
            if (incomplete || ratio > playerThreshold) {
                if (slot == null) bystanderTooClose = true else tooCloseSlots += slot
            }
        }
        for (p in players) if (!p.isCoasting) check(p.landmarks, p.slot, raw = false)
        for (pose in rawPoses) {
            if (pose.count { it.visibility > VISIBILITY_THRESHOLD && it.x.isFinite() && it.y.isFinite() } < MIN_USABLE_LANDMARKS) continue
            val centre = PlayerTracker.poseCentre(pose)
            val tracked = players.firstOrNull {
                val tc = PlayerTracker.poseCentre(it.landmarks)
                hypot(centre.first - tc.first, centre.second - tc.second) <= MATCH_TRACKED_DIST
            }
            // A close raw detection can be dropped by the tracker or lag behind its smoothed pose.
            if (tracked != null || centre.first in BYSTANDER_MIN_X..BYSTANDER_MAX_X) check(pose, tracked?.slot, raw = true)
        }
        val anyTooClose = tooCloseSlots.isNotEmpty() || bystanderTooClose
        val anyPersonVisible = measured && !cropped
        if (maxRatio <= 1f) {
            cause = when {
                cropped -> ProximityCause.INCOMPLETE
                !measured && snapshot.state == ProximityState.WARNING -> snapshot.cause
                else -> ProximityCause.NONE
            }
        }
        if (!cropped && maxRatio <= 1f) closeFrames = 0
        else if (freshFrame) closeFrames = (closeFrames + 1).coerceAtMost(confirmFrames)
        // A single marginal sample must not replace the 3D view with the camera.
        // Count observations, never display ticks. The stop clock runs from the
        // first sample even when the tracker stalls or the lens becomes covered.
        val confirmed = closeFrames >= confirmFrames || maxRatio * RESUME_HYSTERESIS_RATIO >= 1f ||
            (snapshot.showWarning && anyTooClose)
        if (!inActiveGame) {
            warnElapsedMs = 0L
            safeElapsedMs = 0L
            resumeElapsedMs = 0L
            sinceWarningCueMs = 0L
            snapshot = ProximitySnapshot(
                state = if (anyTooClose) ProximityState.WARNING else ProximityState.CLEAR,
                tooCloseSlots = tooCloseSlots.toList(),
                bystanderTooClose = bystanderTooClose, cropped = cropped,
                closestRatio = maxRatio, cause = cause, confirmed = confirmed,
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
                // Never cancel a close approach just because the child moved out of view.
                if (anyTooClose || !anyPersonVisible) {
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
                    if (freshFrame && safeElapsedMs >= SAFE_CONFIRM_MS) {
                        nextState = ProximityState.RESUMING
                        resumeElapsedMs = 0L
                        progress = 0f
                        resumeSecondsLeft = ((RESUME_COUNTDOWN_MS + 999L) / 1000L).toInt().coerceAtLeast(1)
                    }
                }
            }
            ProximityState.RESUMING -> {
                // A reading inside the return margin is not a new crossing. Stay
                // paused at this countdown position until fully back behind it.
                if (anyTooClose && !confirmed) {
                    progress = snapshot.progress
                    resumeSecondsLeft = snapshot.resumeSecondsLeft
                } else if (anyTooClose) {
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
                    if (freshFrame && resumeElapsedMs >= RESUME_COUNTDOWN_MS) {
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
            bystanderTooClose = bystanderTooClose, cropped = cropped,
            closestRatio = maxRatio,
            cause = cause, confirmed = confirmed,
            progress = progress,
            resumeSecondsLeft = resumeSecondsLeft,
            playWarningCue = playWarningCue,
            playResumeCue = playResumeCue,
        )
        return snapshot
    }

    internal companion object {
        private val DEFAULT_CONFIRM_FRAMES = com.activekids.settings.AppSettings().proximityConfirmFrames
        private val DEFAULT_BODY_HEIGHT = com.activekids.settings.AppSettings().maxBodyHeightPercent / 100f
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
