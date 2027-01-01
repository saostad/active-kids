package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.audio.VoiceCue
import com.activekids.game.ArcadeArt
import com.activekids.game.DisplayFont
import com.activekids.game.EliminationAwareGame
import com.activekids.game.Game
import com.activekids.game.GameEffects
import com.activekids.game.GameSpace
import com.activekids.game.GameSummary
import com.activekids.game.HintBudget
import com.activekids.game.Palette
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.ceil
import kotlin.math.sin

internal abstract class TimedMotionGame(
    settings: AppSettings,
    private val sound: SoundFx,
    roundDurationMs: Long = settings.roundSeconds * 1000L,
) : Game, EliminationAwareGame {
    internal var chapterBackdrop: android.graphics.Bitmap? = null
    internal var levelTitle: String? = null
    private val countdownMs = settings.countdownSeconds * 1000L
    private val endMs = countdownMs + roundDurationMs
    private var elapsedMs = 0L
    private var lastTick = 0
    private var waiting = true
    private var soundEnabled = false
    private var hasPlayed = false
    private val lastTorsoHeights = HashMap<Int, Float>()
    protected val participants = sortedSetOf<Int>()
    protected val scores = IntArray(settings.maxPlayers)
    protected val fx = GameEffects()
    /** Helper labels on objects show for the first few of each kind per round (Settings → All games). */
    protected val hints = HintBudget(settings.helperHintRepeats)
    protected var playTimeMs = 0L
        private set
    protected var latestSettings: AppSettings = settings
        private set

    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        setShadowLayer(8f, 0f, 3f, Color.BLACK)
    }
    private val scrim = Paint().apply { color = 0xBB000000.toInt() }
    private val countdown get() = elapsedMs < countdownMs
    protected open val timedRound get() = true
    private val finished get() = timedRound && elapsedMs >= endMs
    protected open val secondsLeft get() = seconds(endMs - maxOf(countdownMs, elapsedMs))
    protected val roundProgress: Float
        get() {
            val dur = (endMs - countdownMs).coerceAtLeast(1L)
            return ((elapsedMs - countdownMs).toFloat() / dur).coerceIn(0f, 1f)
        }
    final override val musicActive get() = hasPlayed && !finished

    final override fun update(
        dtMs: Long,
        players: List<TrackedPlayer>,
        transform: FrameTransform?,
        settings: AppSettings,
    ) {
        latestSettings = settings
        if (finished) return
        soundEnabled = settings.soundOn
        players.forEach { if (it.slot in scores.indices) participants.add(it.slot) }
        val poses = if (transform == null) emptyMap() else buildMap {
            players.forEach { player ->
                if (player.slot in scores.indices) {
                    extractPose(player, transform, settings.landmarkVisibility)?.let { put(player.slot, it) }
                }
            }
        }
        waiting = !readyToPlay(poses, dtMs)
        if (waiting) return

        val previousPlayMs = (elapsedMs - countdownMs).coerceAtLeast(0)
        elapsedMs = if (timedRound) (elapsedMs + dtMs).coerceAtMost(endMs) else elapsedMs + dtMs
        if (countdown) {
            val tick = seconds(countdownMs - elapsedMs)
            if (tick != lastTick) {
                if (settings.soundOn) sound.play(countdownSound)
                VoiceCue.forCountdown(tick)?.let { sound.speak(it, interrupt = true) }
            }
            lastTick = tick
            return
        }

        if (!hasPlayed) {
            hasPlayed = true
            cue(launchSound)
            sound.speak(VoiceCue.COUNT_GO, interrupt = true)
        }
        val playDt = elapsedMs - countdownMs - previousPlayMs
        playTimeMs += playDt
        fx.update(playDt)
        val scored = updatePlay(playDt, poses)
        if (!finished && settings.soundOn && scored) scoreSound?.let(sound::play)
    }

    protected open fun extractPose(player: TrackedPlayer, transform: FrameTransform, visibility: Float): MotionPose? {
        val strict = player.motionPose(transform, visibility)
        if (strict != null) {
            lastTorsoHeights[player.slot] = strict.torsoHeight
            return strict
        }
        val resilient = player.resilientMotionPose(transform, visibility, lastTorsoHeights[player.slot])
        if (resilient != null && player.slot !in lastTorsoHeights) {
            lastTorsoHeights[player.slot] = resilient.torsoHeight
        }
        return resilient
    }
    protected open fun readyToPlay(poses: Map<Int, MotionPose>) = true
    protected open fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean = readyToPlay(poses)
    protected open val waitingCaption: String get() = tr("Keep your shoulders and hips visible", "شانه‌ها و لگن خود را داخل کادر نگه دارید")
    protected open val waitingTitle: String get() = tr("Step into view", "وارد کادر دوربین شوید")
    protected open val countdownSound = SoundFx.Sfx.TICK
    protected open val launchSound = SoundFx.Sfx.GO
    protected open val scoreSound: SoundFx.Sfx? = SoundFx.Sfx.POP
    protected open val mistakes: Int get() = 0
    protected open val playerMistakes: Map<Int, Int> get() = emptyMap()
    protected var eliminatedSlots: Set<Int> = emptySet()
        private set
    protected open fun onPlayersEliminated(newlyEliminated: Set<Int>) {}
    final override fun setEliminatedPlayers(slots: Set<Int>) {
        val newlyEliminated = slots - eliminatedSlots
        if (slots != eliminatedSlots) {
            eliminatedSlots = slots
            if (newlyEliminated.isNotEmpty()) {
                onPlayersEliminated(newlyEliminated)
            }
        }
    }
    protected open val streak: Int get() = 0
    protected open val wave: Int get() = 1
    protected open val feverActive: Boolean get() = false
    protected open val statusBadge: String? get() = null
    protected open val objective: Int? get() = null
    protected open val showWavePill: Boolean get() = wave > 1
    protected open val showPlayerScorePills: Boolean get() = true
    protected open val feverPillLabel: String? get() = if (feverActive) tr("FEVER ×2", "داغ ×۲") else null

    protected fun cue(sfx: SoundFx.Sfx) {
        if (soundEnabled) sound.play(sfx)
    }

    protected fun speak(cue: VoiceCue, interrupt: Boolean = false, minGapMs: Long = 0L) {
        sound.speak(cue, interrupt = interrupt, minGapMs = minGapMs)
    }

    protected fun musicCue(sfx: SoundFx.Sfx) = sound.playMusicCue(sfx)
    protected fun stopMusicCues() = sound.stopMusicCues()
    protected abstract fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean
    protected abstract fun drawPlay(canvas: Canvas)

    final override fun summary() = GameSummary(
        phase = when {
            waiting -> "Waiting for player"
            countdown -> "Get ready"
            finished -> "Finished"
            else -> "Playing"
        },
        secondsLeft = secondsLeft,
        scores = scores.toList(),
        mistakes = mistakes,
        playerMistakes = playerMistakes,
        streak = streak,
        wave = wave,
        feverActive = feverActive,
        statusBadge = statusBadge,
        objective = objective,
    )

    final override fun draw(canvas: Canvas) {
        when {
            finished -> {
                canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, scrim)
                label(canvas, tr("Time’s up!", "وقت تمام شد!"), GameSpace.WIDTH / 2f, 320f, 128f)
                participants.forEachIndexed { index, slot ->
                    label(canvas, "${AppLocale.playerLabel(slot)}: ${AppLocale.num(scores[slot])}", GameSpace.WIDTH / 2f, 480f + index * 115f, 82f, Palette.player(slot))
                }
            }
            waiting -> drawWaitingOverlay(canvas)
            countdown -> drawCountdownOverlay(canvas)
            else -> {
                val (sx, sy) = fx.shakeOffset()
                canvas.withSave {
                    if (sx != 0f || sy != 0f) translate(sx, sy)
                    drawPlay(this)
                }
                fx.draw(canvas)
                drawTopHud(canvas)
            }
        }
    }

    private fun drawWaitingOverlay(canvas: Canvas) {
        ArcadeArt.drawGlassPill(canvas, 340f, 355f, 1580f, 675f, 44f, 0xDF101C32.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawOutlinedText(canvas, waitingTitle, GameSpace.WIDTH / 2f, 490f, 84f, Color.WHITE, outlineWidth = 7f)
        ArcadeArt.drawOutlinedText(canvas, waitingCaption, GameSpace.WIDTH / 2f, 588f, 44f, 0xFFBAE6FD.toInt(), outlineWidth = 4f)
    }

    private fun drawCountdownOverlay(canvas: Canvas) {
        val remMs = (countdownMs - elapsedMs).coerceAtLeast(0L)
        val num = seconds(remMs)
        val frac = (remMs % 1000L).let { if (it == 0L && remMs > 0L) 1000L else it } / 1000f
        val cx = GameSpace.WIDTH / 2f
        val cy = 485f
        ArcadeArt.drawGlassPill(canvas, 390f, 230f, 1530f, 815f, 48f, 0xD20F1C33.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawArcRing(canvas, cx, cy, 148f, 18f, frac, 0x4436527A, kind.accentColor)
        val pulse = 1f + 0.12f * sin(frac * Math.PI).toFloat()
        canvas.withSave {
            translate(cx, cy + 56f)
            scale(pulse, pulse)
            ArcadeArt.drawOutlinedText(this, num.toString(), 0f, 0f, 175f, 0xFFFFE066.toInt(), outlineWidth = 10f)
        }
        text.typeface = DisplayFont.uiBold
        text.textSize = 46f
        val captionSize = 46f * minOf(1f, 1040f / text.measureText(countdownCaption).coerceAtLeast(1f))
        ArcadeArt.drawOutlinedText(canvas, countdownCaption, cx, 718f, captionSize, Color.WHITE, outlineWidth = 5f)
        ArcadeArt.drawOutlinedText(canvas, levelTitle ?: kind.title.uppercase(), cx, 296f, 36f, kind.accentColor, outlineWidth = 4f)
    }

    protected open fun drawTopHud(canvas: Canvas) {
        val cx = GameSpace.WIDTH / 2f
        val timerUrgent = secondsLeft in 1..10
        val timerBorder = if (timerUrgent) 0xFFFB7185.toInt() else kind.accentColor
        ArcadeArt.drawGlassPill(canvas, cx - 190f, 18f, cx + 190f, 106f, 28f, 0xDD111D32.toInt(), timerBorder, 3.5f)
        ArcadeArt.drawOutlinedText(
            canvas,
            "%d:%02d".format(secondsLeft / 60, secondsLeft % 60),
            cx,
            82f,
            58f,
            if (timerUrgent) 0xFFFFA8B8.toInt() else Color.WHITE,
            outlineWidth = 6f,
        )

        if (showWavePill) {
            ArcadeArt.drawGlassPill(canvas, 578f, 26f, 744f, 98f, 24f, 0xD8152440.toInt(), kind.secondaryColor, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, tr("WAVE $wave", "موج ${AppLocale.num(wave)}"), 661f, 74f, 32f, kind.secondaryColor, outlineWidth = 4f)
        }

        feverPillLabel?.let { badge ->
            val pulseColor = 0xFFFFD166.toInt()
            ArcadeArt.drawGlassPill(canvas, 1176f, 26f, 1342f, 98f, 24f, 0xE63D2406.toInt(), pulseColor, 3f)
            ArcadeArt.drawOutlinedText(canvas, badge, 1259f, 73f, 28f, pulseColor, outlineWidth = 4f)
        }

        if (showPlayerScorePills) {
            val pillW = 200f
            val gap = 22f
            val totalW = participants.size * pillW + (participants.size - 1).coerceAtLeast(0) * gap
            val startX = cx - totalW / 2f
            participants.forEachIndexed { index, slot ->
                val l = startX + index * (pillW + gap)
                val r = l + pillW
                val pColor = Palette.player(slot)
                ArcadeArt.drawGlassPill(canvas, l, 118f, r, 174f, 22f, 0xD8101C30.toInt(), pColor, 2.5f)
                ArcadeArt.drawOutlinedText(canvas, "${AppLocale.playerTag(slot)}  ${scores[slot]}", (l + r) / 2f, 159f, 38f, pColor, outlineWidth = 4f)
            }
        }
    }

    internal abstract val countdownCaption: String

    protected fun label(canvas: Canvas, value: String, x: Float, y: Float, size: Float, color: Int = Color.WHITE) {
        text.typeface = DisplayFont.uiBold
        text.textSize = size
        text.color = color
        canvas.drawText(AppLocale.digits(value), x, y, text)
    }

    private fun seconds(ms: Long): Int = ceil(ms / 1000.0).toInt()
}
