package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.LightingColorFilter
import android.graphics.RectF
import android.graphics.Canvas
import com.activekids.ActiveKidsApp
import java.io.IOException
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
import com.activekids.game.songs
import com.activekids.game.instrumentals
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.cos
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

/** Pose for the optional second point. Wrist heights are relative to the shoulders. */
internal enum class DanceFinish(val left: Point, val right: Point) {
    FREE(Point(-.76f, .32f), Point(.76f, .32f)),
    STAR(Point(-1.02f, -.15f), Point(1.02f, -.15f)),
    WAVE(Point(-.72f, -.70f), Point(.72f, .62f)),
    CROWN(Point(-.44f, -.86f), Point(.44f, -.86f)),
    LIGHTNING(Point(-1f, .36f), Point(.70f, -.83f)),
    WINGS(Point(-.98f, -.58f), Point(.98f, -.58f)),
    BOW(Point(-1.10f, .02f), Point(.39f, .45f));

    fun matches(pose: MotionPose, tolerance: Float): Boolean {
        if (this == FREE) return true
        val center = pose.shoulderCenter
        fun near(hand: Point?, offset: Point): Boolean {
            val expected = Point(center.x + pose.torsoHeight * offset.x, center.y + pose.torsoHeight * offset.y)
            return hand != null && hand.distanceTo(expected) <= pose.torsoHeight * tolerance
        }
        return near(pose.left.hand, left) && near(pose.right.hand, right)
    }
}

internal class FreezeDanceLogic(
    private val danceMs: Long,
    private val freezeMs: Long,
    private val tolerance: Float,
    private val graceMs: Long,
    private val reactionMs: Long = 0L,
    private val spikeMs: Long = 100L,
    private val moveFraction: Float = AppSettings().danceMovePercent / 100f,
    private val spotlight: Boolean = false,
) {
    private val eligible = mutableMapOf<Int, MotionPose>()
    private val lastVisible = mutableMapOf<Int, Pair<Long, MotionPose>>()
    private val prevPose = mutableMapOf<Int, MotionPose>()
    private val grooveCharge = mutableMapOf<Int, Float>()
    private val superFreezeSlots = mutableSetOf<Int>()
    private val charged = mutableSetOf<Int>()
    private val danced = mutableSetOf<Int>()
    private val choreography = if (spotlight) listOf(DanceFinish.WINGS, DanceFinish.LIGHTNING,
        DanceFinish.BOW, DanceFinish.CROWN, DanceFinish.WAVE, DanceFinish.STAR)
        else listOf(DanceFinish.FREE, DanceFinish.STAR, DanceFinish.WAVE, DanceFinish.CROWN)
    val finish get() = choreography[freezeIndex % choreography.size]
    val phaseTime get() = elapsed
    val dancedMs get() = freezeIndex * danceMs + if (freezing) danceMs else elapsed

    /** Schedule audio on gameplay time. The visible cue and pose lock stay on their own boundaries. */
    fun requestMusic(leadMs: Int): Boolean =
        if (freezing) elapsed + leadMs >= freezeMs else elapsed + leadMs < danceMs
    fun hasDanced(slot: Int) = if (freezing) slot in danced else grooveFor(slot) >= 1f / 3f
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
    val warningWindow: Boolean get() = !freezing && (danceMs - elapsed) <= effectiveReactionMs
    var freezeIndex = 0
        private set

    fun grooveFor(slot: Int): Float = (grooveCharge[slot] ?: 0f).coerceIn(0f, 1f)
    fun wobbleFor(slot: Int): Float = (wobbleRatios[slot] ?: 0f).coerceIn(0f, 1.5f)
    fun isSuperFreeze(slot: Int): Boolean = slot in superFreezeSlots

    fun advance(dt: Long, poses: Map<Int, MotionPose>): List<Int> {
        if (dt <= 0L) return emptyList()
        clock += dt
        val visible = poses.filterValues { it.left.hand != null && it.right.hand != null }
        visible.forEach { (slot, pose) -> lastVisible[slot] = clock to pose }
        lastVisible.entries.removeAll { clock - it.value.first > graceMs }
        elapsed += dt

        if (freezing) {
            if (!poseLocked) {
                // Give players a short braking window after FREEZE! appears before locking the statue baseline.
                visible.forEach { (slot, pose) -> if (slot in danced) eligible[slot] = pose }
                eligible.keys.removeAll { it !in lastVisible }
                overLimitMs.clear()
                wobbleRatios.clear()
                if (elapsed < effectiveReactionMs) return emptyList()
                poseLocked = true
                lockBonuses()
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
                        val leftStep = footTravel(starting.leftLeg, current.leftLeg)
                        val rightStep = footTravel(starting.rightLeg, current.rightLeg)
                        val maxMove = max(max(dHip, max(dLS, dRS)), max(max(dLH, dRH), max(leftStep, rightStep)))
                        wobbleRatios[slot] = if (limit > 0f) maxMove / limit else 0f
                        val exceeded = maxMove > limit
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
            lastVisible.clear()
            wobbleRatios.clear()
            overLimitMs.clear()
            poseLocked = false
            elapsed -= freezeMs
            freezing = false
            freezeIndex++
            return winners
        }

        // Follow an anchor until the hand clears the noise band. Summing frame-to-frame
        // jitter made identical stationary input earn more points on a high-refresh display.
        prevPose.keys.removeAll { it !in visible }
        grooveCharge.keys.removeAll { it !in lastVisible }
        visible.forEach { (slot, pose) ->
            val prev = prevPose.getOrPut(slot) { pose }
            val move = max(
                checkNotNull(pose.left.hand).distanceTo(checkNotNull(prev.left.hand)),
                checkNotNull(pose.right.hand).distanceTo(checkNotNull(prev.right.hand)),
            ) / pose.torsoHeight.coerceAtLeast(1f)
            if (move >= moveFraction / 4f) {
                grooveCharge[slot] = (grooveFor(slot) + move / (3f * moveFraction)).coerceAtMost(1f)
                prevPose[slot] = pose
            }
        }

        if (elapsed >= danceMs) {
            freezing = true
            elapsed -= danceMs
            poseLocked = elapsed >= effectiveReactionMs
            eligible.clear()
            danced.clear()
            charged.clear()
            superFreezeSlots.clear()
            for ((slot, seen) in lastVisible) {
                if (grooveFor(slot) >= 1f / 3f) {
                    danced += slot
                    eligible[slot] = seen.second
                }
                if (grooveFor(slot) >= 1f) charged += slot
            }
            overLimitMs.clear()
            wobbleRatios.clear()
            if (poseLocked) lockBonuses()
            grooveCharge.clear()
            prevPose.clear()
        }
        return emptyList()
    }

    private fun lockBonuses() {
        for ((slot, pose) in eligible) {
            if (slot in charged && finish.matches(pose, tolerance)) superFreezeSlots += slot
        }
    }

    private fun footTravel(start: Leg?, current: Leg?): Float {
        val from = start?.ankle ?: start?.foot ?: return 0f
        val to = current?.ankle ?: current?.foot ?: return 0f
        return from.distanceTo(to)
    }
}

/** Tempo of each dance recording, including both vocal arrangements. */
internal fun danceTempo(track: SoundFx.Music): Int = when (track) {
    SoundFx.Music.FREEZE_DANCE_SUITE1 -> 122
    SoundFx.Music.FREEZE_DANCE_SUITE2 -> 126
    SoundFx.Music.DANCE_DISCO -> 122
    SoundFx.Music.DANCE_POP -> 128
    SoundFx.Music.DANCE_TROPICAL -> 114
    SoundFx.Music.DANCE_ROBOT, SoundFx.Music.SONG_FREEZE_DANCE_FA -> 120
    SoundFx.Music.SONG_FREEZE_DANCE_EN -> 119
    SoundFx.Music.DANCE_FIESTA -> 132
    else -> error("Missing beat map for ${track.name}")
}

private object DanceStageArt {
    private var rooftop: Bitmap? = null
    fun load(context: Context?): Bitmap? {
        if (context == null) return null
        rooftop?.let { return it }
        return try {
            val bitmap = context.assets.open("freeze_dance/rooftop.webp").use(BitmapFactory::decodeStream)
                ?: throw IOException("Unreadable stage backdrop")
            rooftop = bitmap
            bitmap
        } catch (e: IOException) {
            (context.applicationContext as? ActiveKidsApp)?.notices?.fallback("dance-art",
                tr("Stage art unavailable. Reinstall to restore it.", "تصویر صحنه در دسترس نیست. برنامه را دوباره نصب کنید."),
                "dance", "Read rooftop", e.javaClass.simpleName, "stage lights only")
            null
        }
    }
}

internal class FreezeDanceGame(settings: AppSettings, sound: SoundFx, context: Context? = null, private val spotlight: Boolean = false) :
    TimedMotionGame(settings, sound) {
    override val kind = GameKind.FREEZE_DANCE
    override val countdownCaption
        get() = if (spotlight) tr("Dance, then freeze in the spotlight pose", "برقص و با ژست روی تابلو بی‌حرکت شو")
        else tr(
            "Move to the music. Freeze when it stops.",
            "با موسیقی برقص! وقتی قطع شد یخ بزن.",
        )
    override val scoreSound: SoundFx.Sfx? = null
    override val showPlayerScorePills = false
    private val rooftop = DanceStageArt.load(context)
    private val background = Paint(Paint.FILTER_BITMAP_FLAG)
    private val fullScreen = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val icy = LightingColorFilter(0xFF72D5FF.toInt(), 0x000B2436)
    private var dancers = emptyMap<Int, MotionPose>()
    private val trails = LimbTrails(settings.maxPlayers)
    private val spotlightColors = intArrayOf(0x34F472B6, 0x332DD4FE, 0x32FFE98C)
    private val lamps = floatArrayOf(322f, 960f, 1598f)
    /** Fruit Punch-style dance-floor wash over the camera picture, so dancers see their skeleton clearly. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x0C0616, topAlpha = 0x30, bottomAlpha = 0x80, edgeAlpha = 0x90)
    private val dance = FreezeDanceLogic(
        (settings.danceSeconds * 1000).toLong(),
        (settings.freezeSeconds * 1000).toLong(),
        settings.freezeTolerancePercent / 100f,
        (settings.freezeTrackingGraceSeconds * 1000).toLong(),
        reactionMs = (settings.freezeReactionSeconds * 1000).toLong(),
        moveFraction = settings.danceMovePercent / 100f, spotlight = spotlight,
    )
    private val djDeck = DanceTrackDeck(when {
        settings.soundtrack == com.activekids.settings.Soundtrack.CLASSIC -> SoundFx.Music.FREEZE_DANCE_PLAYLIST
        spotlight -> checkNotNull(com.activekids.game.Chapter.SPOTLIGHT.instrumentals)
        else -> checkNotNull(kind.songs(settings))
    })
    private val audioLeadMs = settings.danceAudioLeadMs
    private var playlist = listOf(djDeck.current)
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val beamPath = Path()
    private var started = false
    private var lastBeat = -1
    private var streakCount = 0
    private val consecutive = IntArray(settings.maxPlayers)
    private val earned = IntArray(settings.maxPlayers)
    private val beats: Float get() {
        val track = djDeck.current
        // The two recorded pickups land at 351 ms and 491 ms. Restart the beat phase on each audio loop.
        return when (track) {
            SoundFx.Music.SONG_FREEZE_DANCE_FA -> 1f + (dance.dancedMs % 39_840 - 351) * 119.8f / 60_000f
            SoundFx.Music.SONG_FREEZE_DANCE_EN -> 1f + (dance.dancedMs % 40_000 - 491) * 118.85f / 60_000f
            else -> dance.phaseTime * danceTempo(track) / 60_000f
        }
    }
    internal val poseForSim get() = dance.finish
    internal val warningForSim get() = dance.warningWindow
    internal val beatForSim get() = beats

    internal val isFreezing: Boolean get() = dance.freezing
    override val holdMusic get() = !dance.requestMusic(audioLeadMs)
    override val currentMusic: SoundFx.Music?
        get() = if (musicActive && !holdMusic) djDeck.current else null
    override val currentMusicPlaylist: List<SoundFx.Music>
        get() = if (musicActive) playlist else emptyList()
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
        dancers = poses
        trails.update(poses)
        val wasFrozen = dance.freezing
        val awarded = dance.advance(dtMs, poses)
        if (dance.freezing) {
            if (!wasFrozen) {
                playlist = listOf(djDeck.next())
                if (latestSettings.voiceCoachOn && latestSettings.voiceVolumePercent > 0f) {
                    speak(VoiceCue.FREEZE_STOP, interrupt = true)
                } else {
                    cue(SoundFx.Sfx.FREEZE)
                }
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
                for (slot in scores.indices) {
                    consecutive[slot] = if (slot in awarded) consecutive[slot] + 1 else 0
                    earned[slot] = if (slot !in awarded) 0 else if (dance.isSuperFreeze(slot)) 2 else 1
                }
                streakCount = consecutive.max()
                if (awarded.isNotEmpty()) {
                    speak(VoiceCue.FREEZE_GREAT, interrupt = true)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                } else {
                    speak(VoiceCue.FREEZE_DANCE, interrupt = true)
                }
            }
            if (beats.toInt() != lastBeat) {
                lastBeat = beats.toInt()
                fx.ambientDrop(300f + (lastBeat % 8 * 190f), 850f, ParticleStyle.NOTE, 0xFFFDE047.toInt(), vx = 0f, vy = -130f, size = 18f, lifeMs = 1100L)
            }
        }
        awarded.forEach { slot ->
            scores[slot] += earned[slot]
            poses[slot]?.let {
                fx.popup("+${AppLocale.num(earned[slot])}", it.shoulderCenter.x, it.shoulderCenter.y - 40f,
                    if (earned[slot] > 1) 0xFFFFD166.toInt() else 0xFF7BF1A8.toInt(), 52f, 760L)
            }
        }
        return awarded.isNotEmpty()
    }

    override fun drawPlay(canvas: Canvas) {
        (chapterBackdrop ?: rooftop)?.let {
            background.alpha = stage.sceneryAlpha
            background.colorFilter = if (dance.freezing) icy else null
            canvas.drawBitmap(it, null, fullScreen, background)
        }
        stage.shade(canvas)
        if (dance.freezing) {
            ArcadeArt.drawAmbientVignette(canvas, 0x550D324D, 0x550D324D, 0xFF7DD3FC.toInt())
        } else {
            val pulse = 1f - beats % 1f
            for (i in lamps.indices) {
                val swing = sin(beats * .5f + i * 2.1f) * 385f
                val base = lamps[i] + swing
                beamPath.rewind()
                beamPath.moveTo(lamps[i], 73f)
                beamPath.lineTo(base - 258f, GameSpace.HEIGHT)
                beamPath.lineTo(base + 258f, GameSpace.HEIGHT)
                beamPath.close()
                paint.color = ColorUtils.setAlphaComponent(spotlightColors[i], 18 + (pulse * 32).toInt())
                canvas.drawPath(beamPath, paint)
            }
            for (i in 0..23) {
                val x = 30f + i * 78f
                val height = 12f + pulse * (38f + 28f * cos(lastBeat + i * .88f))
                paint.color = ColorUtils.setAlphaComponent(Palette.bubble(i), 165)
                canvas.drawRoundRect(x, GameSpace.HEIGHT - height, x + 57f, GameSpace.HEIGHT, 8f, 8f, paint)
            }
        }
        trails.draw(canvas, if (dance.freezing) 0xFFBAE6FD.toInt() else Color.WHITE)
        drawPhase(canvas)
        for ((slot, pose) in dancers) drawMeter(canvas, slot, pose)
    }

    private fun drawPhase(canvas: Canvas) {
        val accent = when {
            dance.freezing -> 0xFF7DD3FC.toInt()
            dance.warningWindow -> 0xFFFFBD68.toInt()
            else -> 0xFFFA92D1.toInt()
        }
        if (spotlight) {
            // Light the requested hand positions while there is still time to copy the figure.
            if (dance.warningWindow || dance.settling) for (pose in dancers.values) {
                val center = pose.shoulderCenter
                for (offset in listOf(dance.finish.left, dance.finish.right)) {
                    val point = Point(center.x + offset.x * pose.torsoHeight, center.y + offset.y * pose.torsoHeight)
                    shapes.circle(canvas, 0x77FFE46E, point, 48f)
                    shapes.circle(canvas, Color.WHITE, point, 13f)
                }
            }
        }
        val title = when {
            dance.freezing -> tr("FREEZE!", "یخ بزن!")
            dance.warningWindow -> tr("GET READY", "آماده باش!")
            else -> tr("DANCE!", "برقص!")
        }
        val label = when (dance.finish) {
            DanceFinish.LIGHTNING -> tr("Lightning", "برق")
            DanceFinish.WINGS -> tr("Wings", "بال‌ها")
            DanceFinish.BOW -> tr("Archer", "کمانگیر")
            DanceFinish.FREE -> tr("Freestyle", "آزاد")
            DanceFinish.STAR -> tr("Star", "ستاره")
            DanceFinish.WAVE -> tr("Wave", "موج")
            DanceFinish.CROWN -> tr("Crown", "تاج")
        }
        val cx = GameSpace.WIDTH / 2
        ArcadeArt.drawGlassPill(canvas, cx - 320f, 124f, cx + 320f, 244f, 32f, 0xEC101631.toInt(), accent, 3f)
        ArcadeArt.drawDisplayText(canvas, title, cx - 123f, 197f, 48f, accent, outlineWidth = 4f)
        ArcadeArt.drawOutlinedText(canvas, "$label  +${AppLocale.num(2)}", cx + 110f, 190f, 30f,
            0xFFFFDE94.toInt(), outlineWidth = 3f)
        val x = cx + 245f
        val y = 168f
        val center = Point(x, y)
        val hip = Point(x, y + 29f)
        shapes.circle(canvas, Color.WHITE, Point(x, y - 12f), 8f)
        shapes.line(canvas, Color.WHITE, center, hip, 5f)
        for (side in -1..1 step 2) {
            val target = if (side < 0) dance.finish.left else dance.finish.right
            val hand = Point(x + 33f * target.x, y + 33f * target.y)
            shapes.line(canvas, accent, center, hand, 5f)
            shapes.circle(canvas, accent, hand, 5f)
            shapes.line(canvas, Color.WHITE, hip, Point(x + side * 13f, y + 49f), 5f)
        }
        shapes.bar(canvas, cx - 278f, 219f, 556f, dance.remaining.coerceIn(0f, 1f), accent)
    }

    private fun drawMeter(canvas: Canvas, slot: Int, pose: MotionPose) {
        val x = pose.hipCenter.x.coerceIn(134f, GameSpace.WIDTH - 134f)
        val y = (pose.hipCenter.y + pose.torsoHeight * 1.64f).coerceIn(520f, 1012f)
        val active = dance.hasDanced(slot)
        val still = slot in dance.stillPlayers
        val color = when {
            !dance.freezing -> if (active) 0xFF84F2C8.toInt() else Palette.player(slot)
            !still -> 0xFFFFA293.toInt()
            dance.isSuperFreeze(slot) -> 0xFFFFDB72.toInt()
            else -> 0xFF88D9FF.toInt()
        }
        val status = when {
            !dance.freezing -> if (dance.grooveFor(slot) >= 1f) "★" else if (active) "✓" else "♪"
            !active -> tr("Next", "دور بعد")
            !still -> tr("Moved", "تکان")
            dance.settling -> tr("Stop", "بایست")
            dance.isSuperFreeze(slot) -> "+${AppLocale.num(2)}"
            else -> "+${AppLocale.num(1)}"
        }
        val meter = when {
            !dance.freezing -> dance.grooveFor(slot)
            !still -> 0f
            dance.settling -> dance.settleProgress
            else -> (1f - dance.wobbleFor(slot)).coerceIn(0f, 1f)
        }
        ArcadeArt.drawGlassPill(canvas, x - 122f, y - 44f, x + 122f, y + 44f, 24f,
            0xE5111738.toInt(), Palette.player(slot), 3f)
        ArcadeArt.drawOutlinedText(canvas, "${AppLocale.playerTag(slot)}  ${AppLocale.num(scores[slot])}",
            x - 48f, y + 1f, 29f, Palette.player(slot), outlineWidth = 3f)
        ArcadeArt.drawOutlinedText(canvas, status, x + 58f, y + 1f, 27f, color, outlineWidth = 3f)
        shapes.bar(canvas, x - 94f, y + 17f, 188f, meter, color)
    }
}
