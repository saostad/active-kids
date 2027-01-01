package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import com.activekids.audio.SoundFx
import com.activekids.game.Chapter
import com.activekids.game.GameKind
import com.activekids.game.ParticleStyle
import com.activekids.game.instrumentals
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import java.util.concurrent.CompletableFuture

internal class PearlQuestGame(
    settings: AppSettings, sound: SoundFx, context: Context?, chapter: Chapter?,
) : TimedMotionGame(settings, sound) {
    override val kind = GameKind.PEARL_QUEST
    private val classic = chapter?.instrumentals ?: listOf(SoundFx.Music.BREAK_PEARL_QUEST)
    override val currentMusicPlaylist get() = if (musicActive) classic else emptyList()
    override val currentMusic get() = currentMusicPlaylist.firstOrNull()
    private val art = context?.resources?.let { resources ->
        CompletableFuture.supplyAsync { PearlArt(resources, chapter, settings.sceneryOpacityPercent) }
    }
    internal val quest = PearlQuest(settings, chapter, cue = ::soundEvent)
    private val trails = LimbTrails(settings.maxPlayers)
    override val scoreSound = null
    override val objective get() = quest.wins
    override val mistakes get() = quest.misses
    override val streak get() = quest.streak
    override val showPlayerScorePills get() = participants.size > 1
    override val countdownCaption get() = tr("Point left or right. Hand up for the middle.",
        "برای کناره‌ها اشاره کن. برای وسط دستت را بالا ببر.")
    override val waitingCaption get() = tr("Show your hands and shoulders", "دست‌ها و شانه‌هایت را نشان بده")
    internal val choiceForSim get() = quest.answer.takeIf { quest.phase == PearlPhase.CHOOSE }

    override fun readyToPlay(poses: Map<Int, MotionPose>): Boolean {
        if (art?.isDone == false) return false
        art?.join() // A failed load reaches the shared engine error handler before play.
        return poses.values.any { it.left.hand != null || it.right.hand != null }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        quest.advance(dtMs, poses)
        trails.update(if (quest.phase == PearlPhase.CHOOSE) poses else emptyMap())
        quest.scores.copyInto(scores)
        return false
    }

    private fun soundEvent(event: PearlCue) {
        cue(when (event) {
            PearlCue.HIDE -> SoundFx.Sfx.POP
            PearlCue.GLIDE -> SoundFx.Sfx.WHOOSH
            PearlCue.ASK -> SoundFx.Sfx.BROWSE
            PearlCue.LOCK -> SoundFx.Sfx.SELECT
            PearlCue.FOUND -> SoundFx.Sfx.SPARKLE
            PearlCue.MISS -> SoundFx.Sfx.MOVE
        })
        if (event == PearlCue.FOUND) {
            fx.burst(PearlArt.column(quest.answer), PearlArt.BASE, ParticleStyle.SPARKLE, 26, PearlArt.GOLD)
        }
    }

    override fun drawPlay(canvas: Canvas) {
        art?.join()?.draw(canvas, chapterBackdrop, quest, playTimeMs, hints)
        if (quest.phase == PearlPhase.CHOOSE) trails.draw(canvas)
    }
}
