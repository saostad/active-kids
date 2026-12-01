package com.activekids.game

import android.graphics.Canvas
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings

/** A level transition keeps the engine's game and enrolled player in place. Each level has its own objective. */
internal class ZombieStreetCampaign(
    first: ObjectiveGame, private val building: () -> ObjectiveGame, startsIndoors: Boolean,
) : Game {
    var level = first
        private set
    private var indoors = startsIndoors
    val retryBuilding get() = indoors && roundFinished && !level.won
    override val kind = GameKind.ZOMBIE_STREET
    override val musicActive get() = level.musicActive
    override val currentMusic get() = level.currentMusic
    override val currentMusicPlaylist get() = level.currentMusicPlaylist
    override val roundFinished get() = level.roundFinished

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        level.update(dtMs, players, transform, settings)
        if (!indoors && level.won) {
            level = building()
            indoors = true
        }
    }

    override fun animateResults(dtMs: Long) = level.animateResults(dtMs)
    override fun draw(canvas: Canvas) = level.draw(canvas)
    override fun summary() = level.summary()
    override fun release() = level.release()
}
