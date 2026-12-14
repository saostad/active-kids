package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.audio.VoiceCue
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.sin
import kotlin.random.Random

/** Shuffled bag of dance tracks that plays every track before repeating and avoids back-to-back repeats. */
internal class DanceTrackDeck(
    private val tracks: List<SoundFx.Music>,
    private val random: Random = Random.Default,
) {
    private val bag = ArrayDeque<SoundFx.Music>()
    private var lastDrawn: SoundFx.Music? = null
    var current: SoundFx.Music = drawNext()
        private set

    fun next(): SoundFx.Music {
        current = drawNext()
        return current
    }

    private fun drawNext(): SoundFx.Music {
        require(tracks.isNotEmpty()) { "DanceTrackDeck requires at least one track" }
        if (bag.isEmpty()) {
            val fresh = tracks.shuffled(random).toMutableList()
            if (tracks.size > 1 && fresh.first() == lastDrawn) {
                fresh.add(fresh.removeAt(0))
            }
            bag.addAll(fresh)
        }
        return bag.removeFirst().also { lastDrawn = it }
    }
}

internal class FreezeDanceLogic(
    private val danceMs: Long,
    private val freezeMs: Long,
    private val tolerance: Float,
    private val graceMs: Long,
    private val reactionMs: Long = 0L,
    private val spikeMs: Long = 100L,
) {
    private val eligible = mutableMapOf<Int, MotionPose>()
    private val lastVisible = mutableMapOf<Int, Pair<Long, MotionPose>>()
    private val prevPose = mutableMapOf<Int, MotionPose>()
    private val grooveCharge = mutableMapOf<Int, Float>()
    private val superFreezeSlots = mutableSetOf<Int>()
    private val wobbleRatios = mutableMapOf<Int, Float>()
    private val overLimitMs = mutableMapOf<Int, Long>()

    val stillPlayers: Set<Int> get() = eligible.keys
    var freezing = false
        private set
    private var poseLocked = false
    private val effectiveReactionMs = reactionMs.coerceIn(0L, (freezeMs * 0.5f).toLong())
    val settling: Boolean get() = freezing && !poseLocked && elapsed < effectiveReactionMs
    val settleProgress: Float get() = if (effectiveReactionMs <= 0L) 1f else (elapsed.toFloat() / effectiveReactionMs).coerceIn(0f, 1f)
    private var elapsed = 0L
    private var clock = 0L
    val remaining get() = 1f - elapsed.toFloat() / if (freezing) freezeMs else danceMs
    val beat get() = (elapsed * 8 / danceMs).toInt()
    val warningWindow: Boolean get() = !freezing && (danceMs - elapsed) <= 700L
    var freezeIndex = 0
        private set

    fun grooveFor(slot: Int): Float = (grooveCharge[slot] ?: 0f).coerceIn(0f, 1f)
    fun wobbleFor(slot: Int): Float = (wobbleRatios[slot] ?: 0f).coerceIn(0f, 1.5f)
    fun isSuperFreeze(slot: Int): Boolean = slot in superFreezeSlots

    fun advance(dt: Long, poses: Map<Int, MotionPose>): List<Int> {
        clock += dt
        val visible = poses.filterValues { it.left.hand != null && it.right.hand != null }
        visible.forEach { (slot, pose) -> lastVisible[slot] = clock to pose }
        lastVisible.entries.removeAll { clock - it.value.first > graceMs }
        elapsed += dt

        if (freezing) {
            if (!poseLocked) {
                // Give players a short braking window after FREEZE! appears before locking the statue baseline.
                visible.forEach { (slot, pose) -> eligible[slot] = pose }
                lastVisible.forEach { (slot, entry) -> eligible.putIfAbsent(slot, entry.second) }
                eligible.keys.removeAll { it !in lastVisible }
                overLimitMs.clear()
                wobbleRatios.clear()
                if (elapsed < effectiveReactionMs) return emptyList()
                poseLocked = true
            } else {
                eligible.entries.removeAll { (slot, starting) ->
                    val current = visible[slot]
                    val limit = starting.torsoHeight * tolerance
                    if (current == null) {
                        overLimitMs.remove(slot)
                        slot !in lastVisible
                    } else {
                        val dHip = current.hipCenter.distanceTo(starting.hipCenter)
                        val dLS = current.left.shoulder.distanceTo(starting.left.shoulder)
                        val dRS = current.right.shoulder.distanceTo(starting.right.shoulder)
                        val dLH = current.left.hand?.distanceTo(starting.left.hand ?: current.left.shoulder) ?: Float.MAX_VALUE
                        val dRH = current.right.hand?.distanceTo(starting.right.hand ?: current.right.shoulder) ?: Float.MAX_VALUE
                        val maxMove = max(max(dHip, max(dLS, dRS)), max(dLH, dRH))
                        wobbleRatios[slot] = if (limit > 0f) maxMove / limit else 0f
                        val exceeded = dHip > limit || dLS > limit || dRS > limit ||
                            !handStayed(current.left.hand, starting.left.hand, limit) ||
                            !handStayed(current.right.hand, starting.right.hand, limit)
                        if (exceeded) {
                            val over = (overLimitMs[slot] ?: 0L) + dt
                            overLimitMs[slot] = over
                            over >= spikeMs
                        } else {
                            overLimitMs[slot] = 0L
                            false
                        }
                    }
                }
            }
            if (elapsed < freezeMs) return emptyList()
            val winners = eligible.keys.toList()
            eligible.clear()
            wobbleRatios.clear()
            overLimitMs.clear()
            poseLocked = false
            elapsed -= freezeMs
            freezing = false
            freezeIndex++
            return winners
        }

        // Accumulate dance groove energy from actual hand/shoulder motion during DANCE
        visible.forEach { (slot, pose) ->
            val prev = prevPose[slot]
            if (prev != null && pose.torsoHeight > 0f) {
                val move = ((pose.left.hand?.distanceTo(prev.left.hand ?: pose.left.shoulder) ?: 0f) +
                    (pose.right.hand?.distanceTo(prev.right.hand ?: pose.right.shoulder) ?: 0f)) / pose.torsoHeight
                val cur = grooveCharge[slot] ?: 0f
                grooveCharge[slot] = (cur + move * 0.45f).coerceIn(0f, 1f)
            }
            prevPose[slot] = pose
        }

        if (elapsed >= danceMs) {
            freezing = true
            elapsed -= danceMs
            poseLocked = effectiveReactionMs == 0L
            eligible.clear()
            eligible.putAll(lastVisible.mapValues { it.value.second })
            overLimitMs.clear()
            wobbleRatios.clear()
            superFreezeSlots.clear()
            grooveCharge.forEach { (slot, charge) ->
                if (charge >= 0.65f) superFreezeSlots += slot
            }
            grooveCharge.clear()
            prevPose.clear()
        }
        return emptyList()
    }

    private fun handStayed(current: Point?, starting: Point?, limit: Float) =
        current != null && starting != null && current.distanceTo(starting) <= limit
}

internal class FreezeDanceGame(settings: AppSettings, sound: SoundFx) : TimedMotionGame(settings, sound) {
    override val kind = GameKind.FREEZE_DANCE
    override val countdownCaption
        get() = tr(
            "Move to the music. Freeze when it stops.",
            "با موسیقی برقص! وقتی قطع شد یخ بزن.",
        )
    override val scoreSound = SoundFx.Sfx.MATCH
    /** Fruit Punch-style dance-floor wash over the camera picture, so dancers see their skeleton clearly. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x0C0616, topAlpha = 0x30, bottomAlpha = 0x80, edgeAlpha = 0x90)
    private val dance = FreezeDanceLogic(
        (settings.danceSeconds * 1000).toLong(),
        (settings.freezeSeconds * 1000).toLong(),
        settings.freezeTolerancePercent / 100f,
        (settings.freezeTrackingGraceSeconds * 1000).toLong(),
        reactionMs = (settings.freezeReactionSeconds * 1000).toLong(),
    )
    private val djDeck = DanceTrackDeck(SoundFx.Music.FREEZE_DANCE_PLAYLIST)
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val beamPath = Path()
    private var started = false
    private var lastBeat = -1
    private var streakCount = 0

    internal val isFreezing: Boolean get() = dance.freezing
    override val currentMusic: SoundFx.Music? get() = if (musicActive && !dance.freezing) djDeck.current else null
    override val currentMusicPlaylist: List<SoundFx.Music>
        get() = if (musicActive && !dance.freezing) listOf(djDeck.current) else emptyList()
    override val streak: Int get() = streakCount
    override val wave: Int get() = (dance.freezeIndex / 3 + 1).coerceAtMost(3)
    // The phase card already names the freeze style, so the generic wave pill stays hidden.
    override val showWavePill = false
    override val statusBadge: String? get() = if (dance.freezing) null else "♪ ${trackTitle(djDeck.current)}"

    private fun trackTitle(track: SoundFx.Music): String = when (track) {
        SoundFx.Music.DANCE_DISCO -> tr("Disco Boogie", "رقص دیسکو")
        SoundFx.Music.DANCE_POP -> tr("Bubblegum Pop", "پاپ شاد")
        SoundFx.Music.DANCE_TROPICAL -> tr("Tropical Bounce", "ریتم ساحلی")
        SoundFx.Music.DANCE_ROBOT -> tr("Robot Funk", "فانک رباتی")
        SoundFx.Music.DANCE_FIESTA -> tr("Carnival Fiesta", "جشن کارناوال")
        else -> track.title
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>) = (started || poses.isNotEmpty()).also { started = it }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        val wasFrozen = dance.freezing
        val awarded = dance.advance(dtMs, poses)
        if (dance.freezing) {
            if (!wasFrozen) {
                cue(SoundFx.Sfx.FREEZE)
                speak(VoiceCue.FREEZE_STOP, interrupt = true)
                fx.flash(0xFF7DD3FC.toInt(), 85, 220L)
                for (i in 0..14) {
                    val sx = i * 130f + 40f + ((i * 37) % 60)
                    val sy = 110f + ((i * 59) % 190)
                    val svy = 95f + ((i * 23) % 75)
                    fx.ambientDrop(sx, sy, ParticleStyle.SNOW, Color.WHITE, vx = ((i % 3) - 1) * 18f, vy = svy, size = 12f, lifeMs = 1900L)
                }
            }
            lastBeat = -1
        } else {
            if (wasFrozen) {
                djDeck.next()
                if (awarded.isNotEmpty()) {
                    streakCount++
                    speak(VoiceCue.FREEZE_GREAT, interrupt = true)
                    fx.confettiShower(GameSpace.WIDTH, 28)
                    val superHit = awarded.any { dance.isSuperFreeze(it) }
                    fx.popup(
                        if (superHit) tr("SUPER FREEZE +2!", "یخ طلایی +۲!") else tr("PERFECT FREEZE!", "یخ بی‌نقص!"),
                        GameSpace.WIDTH / 2f,
                        320f,
                        0xFF7BF1A8.toInt(),
                        56f,
                        1000L,
                    )
                } else {
                    streakCount = 0
                    speak(VoiceCue.FREEZE_DANCE, interrupt = true)
                    fx.shake(10f, 180L)
                }
            }
            if (dance.beat != lastBeat) {
                lastBeat = dance.beat
                fx.ambientDrop(300f + (lastBeat * 190f), 850f, ParticleStyle.NOTE, 0xFFFDE047.toInt(), vx = 0f, vy = -130f, size = 18f, lifeMs = 1100L)
            }
        }
        awarded.forEach { slot ->
            scores[slot] += if (dance.isSuperFreeze(slot)) 2 else 1
        }
        return awarded.isNotEmpty()
    }

    override fun drawPlay(canvas: Canvas) {
        val cx = GameSpace.WIDTH / 2f
        val t = (playTimeMs % 4000L) / 4000f
        stage.shade(canvas)

        if (!dance.freezing) {
            // Sweeping disco spotlight beams synced to the beat
            val beamColors = intArrayOf(0x28F472B6, 0x2838BDF8, 0x28FACC15)
            for (i in 0..2) {
                val swing = sin(t * 2f * PI.toFloat() + i * 2.1f) * 420f
                beamPath.rewind()
                beamPath.moveTo(cx, 200f)
                beamPath.lineTo(cx + swing - 240f, GameSpace.HEIGHT)
                beamPath.lineTo(cx + swing + 240f, GameSpace.HEIGHT)
                beamPath.close()
                paint.color = beamColors[i]
                canvas.drawPath(beamPath, paint)
            }
            // Disco ball
            shapes.line(canvas, 0xAA94A3B8.toInt(), Point(cx, 174f), Point(cx, 222f), 5f)
            shapes.glowCircle(canvas, 0xFFE2E8F0.toInt(), 0x44F472B6, Point(cx, 242f), 46f)

            // Equalizer pillars along bottom
            for (i in 0..15) {
                val bx = 96f + i * 114f
                val bh = 38f + 56f * kotlin.math.abs(sin(t * 4f * PI.toFloat() + i * 0.7f))
                val col = Palette.bubble(i)
                paint.color = ColorUtils.setAlphaComponent(col, 150)
                canvas.drawRoundRect(bx, GameSpace.HEIGHT - bh, bx + 64f, GameSpace.HEIGHT.toFloat(), 12f, 12f, paint)
            }
        } else {
            // Icy frost border
            ArcadeArt.drawAmbientVignette(canvas, 0x770D324D, 0x770D324D, 0xFF7DD3FC.toInt())
        }

        val bannerColor = when {
            dance.settling -> 0xFFBAE6FD.toInt()
            dance.freezing -> 0xFF7DD3FC.toInt()
            dance.warningWindow -> 0xFFFB7185.toInt()
            else -> 0xFFFFCB74.toInt()
        }
        // Keep the phase cue at the side so kids can see themselves stop and hold.
        val cueX = 370f
        ArcadeArt.drawGlassPill(canvas, 65f, 250f, 675f, 565f, 36f, 0xDE18223C.toInt(), bannerColor, 4f)
        val (enStyle, faStyle) = STYLES[dance.freezeIndex % STYLES.size]
        val styleTitle = tr(enStyle, faStyle)
        val mainTitle = when {
            dance.freezing -> tr("FREEZE!", "یخ بزن!")
            dance.warningWindow -> tr("GET READY", "آماده باش!")
            else -> tr("DANCE!", "برقص!")
        }
        ArcadeArt.drawDisplayText(canvas, styleTitle, cueX, 316f, 38f, Color.WHITE, outlineWidth = 4f)
        ArcadeArt.drawDisplayText(canvas, mainTitle, cueX, 412f, 86f, bannerColor, outlineWidth = 7f)
        val subtitle = when {
            dance.settling -> tr("Stop moving now", "همین الان بایست!")
            dance.freezing -> tr("Hold still", "اصلاً تکان نخور!")
            dance.warningWindow -> tr("Get ready to freeze", "آماده یخ زدن باش!")
            else -> tr("Fill your groove for +2", "ریتمت را پر کن برای +۲")
        }
        ArcadeArt.drawOutlinedText(canvas, subtitle, cueX, 482f, 42f, Color.WHITE, outlineWidth = 4f)
        shapes.bar(canvas, 130f, 518f, 480f, dance.remaining, bannerColor)

        // Per-player Groove / Stability cards stack in a right-hand column that mirrors the phase card,
        // keeping the middle of the screen clear so kids can watch themselves dance and freeze.
        participants.forEachIndexed { index, slot ->
            val cardX = GameSpace.WIDTH - cueX
            val top = 250f + index * 135f
            val pColor = Palette.player(slot)
            val tag = AppLocale.playerTag(slot)
            if (dance.settling) {
                val col = 0xFFBAE6FD.toInt()
                ArcadeArt.drawGlassPill(canvas, cardX - 165f, top, cardX + 165f, top + 120f, 24f, 0xD8111F33.toInt(), col, 3f)
                ArcadeArt.drawOutlinedText(canvas, tr("P${slot + 1} STOP & LOCK", "$tag بایست و قفل شو"), cardX, top + 50f, 28f, col, outlineWidth = 3f)
                shapes.bar(canvas, cardX - 135f, top + 72f, 270f, dance.settleProgress, col)
            } else if (dance.freezing) {
                val still = slot in dance.stillPlayers
                val wobble = dance.wobbleFor(slot)
                val statusCol = when {
                    !still -> 0xFFFB7185.toInt()
                    wobble > 0.72f -> 0xFFFDE047.toInt()
                    else -> 0xFF7DD3FC.toInt()
                }
                ArcadeArt.drawGlassPill(canvas, cardX - 165f, top, cardX + 165f, top + 120f, 24f, 0xD8111F33.toInt(), statusCol, 3f)
                val txt = if (!still) {
                    tr("P${slot + 1} MOVED!", "$tag تکان خورد!")
                } else if (wobble > 0.72f) {
                    tr("P${slot + 1} HOLD STILL!", "$tag ثابت بمون!")
                } else {
                    tr("P${slot + 1} FROZEN ✓", "$tag یخ زده ✓")
                }
                ArcadeArt.drawOutlinedText(canvas, txt, cardX, top + 50f, 30f, statusCol, outlineWidth = 4f)
                shapes.bar(canvas, cardX - 135f, top + 72f, 270f, if (!still) 1f else wobble.coerceIn(0f, 1f), statusCol)
            } else {
                val groove = dance.grooveFor(slot)
                val ready = groove >= 0.65f
                ArcadeArt.drawGlassPill(canvas, cardX - 165f, top, cardX + 165f, top + 120f, 24f, 0xD8152038.toInt(), if (ready) 0xFFFFD166.toInt() else pColor, 3f)
                val grooveLabel = if (ready) {
                    tr("P${slot + 1} GROOVE +2 READY!", "$tag ریتم +۲ آماده!")
                } else {
                    tr("P${slot + 1} GROOVE", "$tag ریتم رقص")
                }
                ArcadeArt.drawOutlinedText(canvas, grooveLabel, cardX, top + 50f, 26f, if (ready) 0xFFFFE066.toInt() else pColor, outlineWidth = 3f)
                shapes.bar(canvas, cardX - 135f, top + 72f, 270f, groove, if (ready) 0xFFFFD166.toInt() else pColor)
            }
        }
    }

    private companion object {
        val STYLES = listOf(
            "STATUE FREEZE" to "مجسمه شو!",
            "STAR FREEZE" to "ستاره شو!",
            "NINJA FREEZE" to "نینجا شو!",
            "ROBOT FREEZE" to "ربات شو!",
        )
    }
}
