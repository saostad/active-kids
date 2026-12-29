package com.activekids.game

import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.Landmark
import com.activekids.pose.PlayerTracker
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.hypot

internal enum class PlayerDepthStatus {
    GOOD,
    NEAR_BACK_EDGE,
    TOO_CLOSE,
    OUTSIDE_SIDE_ZONE,
}

internal data class PlayZoneLayout(
    val playerCount: Int,
    val showDividers: Boolean,
    val showDepthGuides: Boolean,
    val farLimitEnabled: Boolean,
    val nearLimitEnabled: Boolean,
    val detectionDepthPercent: Int,
    val closestDepthPercent: Int,
    val farLineY: Float,
    val nearLineY: Float,
    val dividerTopY: Float,
    val dividerBottomY: Float,
    val farLeftX: Float,
    val farRightX: Float,
    val nearLeftX: Float,
    val nearRightX: Float,
    val midLeftX: Float,
    val midRightX: Float,
    val dividerFractions: List<Float>,
) {
    fun dividerAirX(fraction: Float): Float =
        if (showDepthGuides) farLeftX + (farRightX - farLeftX) * fraction else GameSpace.WIDTH * fraction

    fun dividerNearX(fraction: Float): Float =
        if (showDepthGuides) nearLeftX + (nearRightX - nearLeftX) * fraction else GameSpace.WIDTH * fraction

    fun zoneCenterMidX(slotIndex: Int): Float {
        val count = playerCount.coerceAtLeast(1)
        val f = (slotIndex.coerceIn(0, count - 1) + 0.5f) / count
        return if (showDepthGuides) midLeftX + (midRightX - midLeftX) * f else GameSpace.WIDTH * f
    }

    fun zoneCenterFloorX(slotIndex: Int): Float {
        val count = playerCount.coerceAtLeast(1)
        val f = (slotIndex.coerceIn(0, count - 1) + 0.5f) / count
        return if (showDepthGuides) nearLeftX + (nearRightX - nearLeftX) * f else GameSpace.WIDTH * f
    }

    fun xAtY(fraction: Float, y: Float): Float {
        if (!showDepthGuides) return GameSpace.WIDTH * fraction
        val span = (nearLineY - farLineY).coerceAtLeast(1f)
        val t = ((y - farLineY) / span).coerceIn(0f, 1f)
        val topX = dividerAirX(fraction)
        val botX = dividerNearX(fraction)
        return topX + (botX - topX) * t
    }
}

internal data class PlayZonePlayerMarker(
    val slot: Int,
    val screenX: Float,
    val floorY: Float,
    val headX: Float,
    val headY: Float,
    val apparentTorso: Float,
    val depthProgress: Float,
    val status: PlayerDepthStatus,
)

internal data class UntrackedPoseMarker(
    val screenX: Float,
    val screenY: Float,
    val reason: String,
)

internal object PlayZoneGeometry {
    const val HORIZON_Y = 620f
    const val DEPTH_Y_SCALE = 1100f
    const val MAX_FAR_Y = 930f
    const val MAX_NEAR_Y = 1048f
    const val MIN_BAND_PX = 72f
    const val DIVIDER_TOP_Y = 186f
    const val NEAR_BACK_WARN_RATIO = 1.18f
    const val FAR_WIDTH_RATIO = 0.88f
    const val NEAR_WIDTH_RATIO = 1.08f
    private const val UNTRACKED_MATCH_DIST = 0.08f
    private const val MIN_USABLE_LANDMARKS = 2

    fun computeLayout(
        settings: AppSettings,
        playerCount: Int,
        transform: FrameTransform?,
    ): PlayZoneLayout {
        val normLeft = 0.5f - PlayerTracker.CENTER_ZONE_HALF_WIDTH
        val normRight = 0.5f + PlayerTracker.CENTER_ZONE_HALF_WIDTH
        val mappedA = transform?.mapX(normLeft) ?: (GameSpace.WIDTH * normLeft)
        val mappedB = transform?.mapX(normRight) ?: (GameSpace.WIDTH * normRight)
        val midLeftX = minOf(mappedA, mappedB).coerceIn(80f, GameSpace.WIDTH - 480f)
        val midRightX = maxOf(mappedA, mappedB).coerceIn(midLeftX + 400f, GameSpace.WIDTH - 80f)
        val midCenterX = (midLeftX + midRightX) * 0.5f
        val midHalfW = (midRightX - midLeftX) * 0.5f

        val minTorso = settings.minPlayerTorsoHeight
        val maxTorso = settings.maxPlayerTorsoHeight
        val farLimitEnabled = minTorso > 0f
        val nearLimitEnabled = settings.closestDepthPercent > 0 && maxTorso.isFinite()

        val saved = if (nearLimitEnabled && settings.closestFeetPercent > 0f)
            transform?.mapY(settings.closestFeetPercent / 100f)?.coerceIn(MIN_BAND_PX, MAX_NEAR_Y) else null
        val farLineY = minOf((HORIZON_Y + minTorso * DEPTH_Y_SCALE).coerceIn(HORIZON_Y, MAX_FAR_Y),
            (saved ?: MAX_NEAR_Y) - MIN_BAND_PX)
        val nearLineY = if (!nearLimitEnabled) {
            MAX_NEAR_Y
        } else {
            saved ?: (HORIZON_Y + maxTorso * DEPTH_Y_SCALE).coerceIn(farLineY + MIN_BAND_PX, MAX_NEAR_Y)
        }

        val farHalfW = midHalfW * FAR_WIDTH_RATIO
        val nearHalfW = (midHalfW * NEAR_WIDTH_RATIO).coerceAtMost(GameSpace.WIDTH * 0.5f - 28f)
        val farLeftX = (midCenterX - farHalfW).coerceIn(48f, GameSpace.WIDTH - 360f)
        val farRightX = (midCenterX + farHalfW).coerceIn(farLeftX + 260f, GameSpace.WIDTH - 48f)
        val nearLeftX = (midCenterX - nearHalfW).coerceIn(24f, GameSpace.WIDTH - 420f)
        val nearRightX = (midCenterX + nearHalfW).coerceIn(nearLeftX + 320f, GameSpace.WIDTH - 24f)

        val count = playerCount.coerceIn(1, 4)
        val fractions = if (count >= 2) (1 until count).map { it.toFloat() / count } else emptyList()

        return PlayZoneLayout(
            playerCount = count,
            showDividers = settings.showPlayerDividerLines,
            showDepthGuides = settings.showDepthZoneGuides,
            farLimitEnabled = farLimitEnabled,
            nearLimitEnabled = nearLimitEnabled,
            detectionDepthPercent = settings.detectionDepthPercent,
            closestDepthPercent = settings.closestDepthPercent,
            farLineY = farLineY,
            nearLineY = nearLineY,
            dividerTopY = DIVIDER_TOP_Y,
            dividerBottomY = GameSpace.HEIGHT - 36f,
            farLeftX = farLeftX,
            farRightX = farRightX,
            nearLeftX = nearLeftX,
            nearRightX = nearRightX,
            midLeftX = midLeftX,
            midRightX = midRightX,
            dividerFractions = fractions,
        )
    }

    fun evaluatePlayer(
        player: TrackedPlayer,
        layout: PlayZoneLayout,
        settings: AppSettings,
        transform: FrameTransform,
        aspectRatio: Float,
    ): PlayZonePlayerMarker {
        val centre = PlayerTracker.poseCentre(player.landmarks)
        val torso = PlayerTracker.apparentTorsoHeight(player.landmarks, aspectRatio)
        val screenX = transform.mapX(centre.first).coerceIn(48f, GameSpace.WIDTH - 48f)

        val nose = player.landmarks.getOrNull(PoseLandmarks.NOSE)
            ?.takeIf { it.visibility > 0.15f && it.x.isFinite() && it.y.isFinite() }
        val headX = (nose?.let { transform.mapX(it.x) } ?: screenX).coerceIn(48f, GameSpace.WIDTH - 48f)
        val headY = (nose?.let { transform.mapY(it.y) } ?: (transform.mapY(centre.second) - 90f))
            .coerceIn(60f, GameSpace.HEIGHT - 80f)

        val minT = settings.minPlayerTorsoHeight
        val refMaxT = if (layout.nearLimitEnabled) settings.maxPlayerTorsoHeight else maxOf(0.38f, minT + 0.22f)
        val span = (refMaxT - minT).coerceAtLeast(0.06f)
        val rawProgress = (torso - minT) / span
        val depthProgress = rawProgress.coerceIn(0f, 1.35f)
        val ankle = if (settings.closestFeetPercent > 0f) FloorBoundary.ankles(player.landmarks, settings.landmarkVisibility) else null
        val floorY = ankle?.let { transform.mapY(it) } ?: (layout.farLineY + rawProgress.coerceIn(-0.12f, 1.15f) * (layout.nearLineY - layout.farLineY))
            .coerceIn(layout.farLineY - 26f, GameSpace.HEIGHT - 16f)

        val height = FloorBoundary.observedHeight(player.landmarks, settings.landmarkVisibility)
        val oversized = settings.closestFeetPercent == 0f && height != null && height * 100f > settings.maxBodyHeightPercent
        val status = when {
            layout.nearLimitEnabled && (oversized || torso > settings.maxPlayerTorsoHeight || ankle != null && ankle * 100f > settings.closestFeetPercent) -> PlayerDepthStatus.TOO_CLOSE
            abs(centre.first - 0.5f) > PlayerTracker.CENTER_ZONE_HALF_WIDTH -> PlayerDepthStatus.OUTSIDE_SIDE_ZONE
            layout.farLimitEnabled && torso < minT * NEAR_BACK_WARN_RATIO -> PlayerDepthStatus.NEAR_BACK_EDGE
            else -> PlayerDepthStatus.GOOD
        }

        return PlayZonePlayerMarker(
            slot = player.slot,
            screenX = screenX,
            floorY = floorY,
            headX = headX,
            headY = headY,
            apparentTorso = torso,
            depthProgress = depthProgress,
            status = status,
        )
    }

    fun evaluateUntrackedPoses(
        rawPoses: List<List<Landmark>>,
        trackedPlayers: List<TrackedPlayer>,
        settings: AppSettings,
        transform: FrameTransform,
        aspectRatio: Float,
    ): List<UntrackedPoseMarker> {
        if (rawPoses.isEmpty()) return emptyList()
        val trackedCentres = trackedPlayers.map { PlayerTracker.poseCentre(it.landmarks) }
        val minT = settings.minPlayerTorsoHeight
        val maxT = settings.maxPlayerTorsoHeight
        val nearEnabled = settings.closestDepthPercent > 0 && maxT.isFinite()

        return buildList {
            for (pose in rawPoses) {
                val usableCount = pose.count { it.visibility > 0.15f && it.x.isFinite() && it.y.isFinite() }
                if (usableCount < MIN_USABLE_LANDMARKS) continue
                val c = PlayerTracker.poseCentre(pose)
                val alreadyTracked = trackedCentres.any { tc -> hypot(c.first - tc.first, c.second - tc.second) <= UNTRACKED_MATCH_DIST }
                if (alreadyTracked) continue

                val torso = PlayerTracker.apparentTorsoHeight(pose, aspectRatio)
                val reason = when {
                    minT > 0f && torso < minT -> tr("TOO FAR (IGNORED)", "خیلی دور (نادیده)")
                    nearEnabled && torso > maxT -> tr("TOO CLOSE", "خیلی نزدیک")
                    abs(c.first - 0.5f) > PlayerTracker.CENTER_ZONE_HALF_WIDTH -> tr("OUTSIDE ZONE", "خارج از ناحیه")
                    else -> tr("WAITING (SLOTS FULL)", "در انتظار (ظرفیت پر)")
                }
                add(
                    UntrackedPoseMarker(
                        screenX = transform.mapX(c.first).coerceIn(80f, GameSpace.WIDTH - 80f),
                        screenY = transform.mapY(c.second).coerceIn(140f, GameSpace.HEIGHT - 80f),
                        reason = reason,
                    ),
                )
            }
        }
    }
}
