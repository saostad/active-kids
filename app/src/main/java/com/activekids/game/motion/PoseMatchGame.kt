package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.settings.AppSettings
import kotlin.math.abs
import kotlin.math.ceil

internal enum class PosePrompt(
    val label: String,
    val guide: PoseGuide,
    val tip: String,
    val advanced: Boolean = false,
    val tier: String = "WARM-UP",
) {
    HANDS_UP("Hands up", PoseGuide.HIGH, "Reach both hands overhead"),
    ARMS_OUT("Arms out", PoseGuide.WINGS, "Stretch both arms sideways"),
    HANDS_LOW("Hands low", PoseGuide.REST, "Relax your hands by your sides"),
    WARRIOR_LEFT("Warrior · left", PoseGuide.WARRIOR, "Wide stance, bend the left knee", true, "YOGA FLOW"),
    TREE_RIGHT("Tree · right", PoseGuide.TREE.mirrored(), "Raise the right foot toward your shin", true, "YOGA FLOW"),
    GODDESS("Goddess", PoseGuide.GODDESS, "Bend both knees and lift both forearms", true, "YOGA FLOW"),
    WARRIOR_RIGHT("Warrior · right", PoseGuide.WARRIOR.mirrored(), "Wide stance, bend the right knee", true, "YOGA FLOW"),
    TREE_LEFT("Tree · left", PoseGuide.TREE, "Raise the left foot toward your shin", true, "YOGA FLOW"),
    TRIANGLE_LEFT("Triangle · left", PoseGuide.TRIANGLE, "Wide feet, reach left hand down & right up", true, "MASTER YOGA"),
    CHAIR("Chair pose", PoseGuide.CHAIR, "Bend both knees & reach high overhead", true, "MASTER YOGA"),
    CRESCENT_LEFT("Crescent · left", PoseGuide.CRESCENT, "Lunge left knee & lift both arms high", true, "MASTER YOGA"),
    TRIANGLE_RIGHT("Triangle · right", PoseGuide.TRIANGLE.mirrored(), "Wide feet, reach right hand down & left up", true, "MASTER YOGA"),
    CRESCENT_RIGHT("Crescent · right", PoseGuide.CRESCENT.mirrored(), "Lunge right knee & lift both arms high", true, "MASTER YOGA"),
    VICTORY_STAR("Victory star", PoseGuide.VICTORY_STAR, "Wide legs & star arms high in the sky!", true, "MASTER YOGA");

    fun evaluateLimbs(pose: MotionPose, tolerance: Float): LimbMatchStatus {
        if (advanced) return guide.evaluateLimbs(pose, tolerance)
        val left = pose.left.hand
        val right = pose.right.hand
        val minExtension = pose.torsoHeight * (0.5f - tolerance)
        val leftOk = left != null && when (this) {
            HANDS_UP -> left.y - pose.left.shoulder.y <= -minExtension
            ARMS_OUT -> abs(left.y - pose.left.shoulder.y) <= pose.torsoHeight * tolerance &&
                pose.left.shoulder.x - left.x >= minExtension
            HANDS_LOW -> left.y - pose.left.shoulder.y >= pose.torsoHeight * (1f - tolerance)
            else -> false
        }
        val rightOk = right != null && when (this) {
            HANDS_UP -> right.y - pose.right.shoulder.y <= -minExtension
            ARMS_OUT -> abs(right.y - pose.right.shoulder.y) <= pose.torsoHeight * tolerance &&
                right.x - pose.right.shoulder.x >= minExtension
            HANDS_LOW -> right.y - pose.right.shoulder.y >= pose.torsoHeight * (1f - tolerance)
            else -> false
        }
        return LimbMatchStatus(leftArm = leftOk, rightArm = rightOk, leftLeg = true, rightLeg = true, torso = true)
    }

    fun matches(pose: MotionPose, tolerance: Float): Boolean {
        if (advanced) return guide.matches(pose, tolerance)
        val left = pose.left.hand ?: return false
        val right = pose.right.hand ?: return false
        val leftDrop = left.y - pose.left.shoulder.y
        val rightDrop = right.y - pose.right.shoulder.y
        val minExtension = pose.torsoHeight * (0.5f - tolerance)
        return when (this) {
            HANDS_UP -> leftDrop <= -minExtension && rightDrop <= -minExtension
            ARMS_OUT -> abs(leftDrop) <= pose.torsoHeight * tolerance &&
                abs(rightDrop) <= pose.torsoHeight * tolerance &&
                pose.left.shoulder.x - left.x >= minExtension && right.x - pose.right.shoulder.x >= minExtension
            HANDS_LOW -> leftDrop >= pose.torsoHeight * (1f - tolerance) &&
                rightDrop >= pose.torsoHeight * (1f - tolerance)
            else -> false
        }
    }
}

internal class PoseMatchLogic(
    private val promptMs: Long,
    private val holdMs: Long,
    private val tolerance: Float,
    private val scores: IntArray,
    private val advanceEarlyOnAllScored: Boolean = false,
    private val celebrationMs: Long = 650L,
) {
    private var elapsedMs = 0L
    private var index = 0
    private val heldMs = LongArray(scores.size)
    val streaks = IntArray(scores.size)
    var maxStreak = 0
        private set
    private var celebratingRemainingMs = 0L

    val prompt: PosePrompt get() = PosePrompt.entries[index]
    val celebrating: Boolean get() = celebratingRemainingMs > 0L
    val promptFractionRemaining: Float get() = 1f - (elapsedMs.toFloat() / promptMs).coerceIn(0f, 1f)
    val promptSecondsLeft: Int
        get() = ceil(((promptMs - elapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()

    fun progress(slot: Int): Float = heldMs[slot] / holdMs.toFloat()

    fun update(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        if (celebratingRemainingMs > 0L) {
            celebratingRemainingMs = (celebratingRemainingMs - dtMs).coerceAtLeast(0L)
            if (celebratingRemainingMs == 0L) {
                advancePrompt()
            }
            return false
        }

        var scored = false
        val step = dtMs.coerceAtMost(promptMs - elapsedMs)
        for (slot in heldMs.indices) {
            if (heldMs[slot] == holdMs) continue
            val pose = poses[slot]
            if (pose == null || !prompt.matches(pose, tolerance)) {
                heldMs[slot] = 0
                continue
            }
            heldMs[slot] = (heldMs[slot] + step).coerceAtMost(holdMs)
            if (heldMs[slot] == holdMs) {
                streaks[slot]++
                maxStreak = maxOf(maxStreak, streaks[slot])
                val bonus = if (streaks[slot] >= 3) 1 else 0
                scores[slot] += 1 + bonus
                scored = true
            }
        }

        if (advanceEarlyOnAllScored) {
            val activeSlots = poses.keys.filter { it in heldMs.indices }
            if (activeSlots.isNotEmpty() && activeSlots.all { heldMs[it] == holdMs }) {
                celebratingRemainingMs = celebrationMs
                return scored
            }
        }

        elapsedMs += dtMs
        if (elapsedMs >= promptMs) {
            for (slot in heldMs.indices) {
                if (slot in poses && heldMs[slot] < holdMs) streaks[slot] = 0
            }
            val jump = (elapsedMs / promptMs).toInt()
            index = (index + jump) % PosePrompt.entries.size
            elapsedMs %= promptMs
            heldMs.fill(0)
        }
        return scored
    }

    private fun advancePrompt() {
        index = (index + 1) % PosePrompt.entries.size
        elapsedMs = 0L
        heldMs.fill(0)
    }
}

internal class PoseMatchGame(settings: AppSettings, sound: SoundFx) : TimedMotionGame(settings, sound) {
    override val kind = GameKind.POSE_MATCH
    override val scoreSound = SoundFx.Sfx.MATCH
    override val countdownCaption = "Step back so your feet are in view"
    private val shapes = PartyCanvas()
    private var fullBodyVisible = false
    private var lastPoses: Map<Int, MotionPose> = emptyMap()
    private var previousGuide: PoseGuide = PosePrompt.HANDS_UP.guide
    private var currentPromptSeen: PosePrompt = PosePrompt.HANDS_UP
    private var morphMs = MORPH_DURATION_MS

    private val logic = PoseMatchLogic(
        promptMs = settings.posePromptSeconds * 1000L,
        holdMs = (settings.poseHoldSeconds * 1000).toLong(),
        tolerance = settings.poseTolerancePercent / 100f,
        scores = scores,
        advanceEarlyOnAllScored = true,
    )
    private val tolerance = settings.poseTolerancePercent / 100f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        strokeWidth = 9f
        strokeCap = Paint.Cap.ROUND
    }

    internal val currentPrompt: PosePrompt get() = logic.prompt
    override val streak: Int get() = logic.streaks.maxOrNull() ?: 0
    override val wave: Int get() = when {
        currentPrompt.ordinal >= 8 -> 3
        currentPrompt.advanced -> 2
        else -> 1
    }
    override val statusBadge: String? get() = currentPrompt.tier

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        fullBodyVisible = poses.values.any { it.hasFullBody }
        lastPoses = poses
        if (logic.prompt != currentPromptSeen) {
            previousGuide = currentPromptSeen.guide
            currentPromptSeen = logic.prompt
            morphMs = 0L
        } else if (morphMs < MORPH_DURATION_MS) {
            morphMs = (morphMs + dtMs).coerceAtMost(MORPH_DURATION_MS)
        }

        val scored = logic.update(dtMs, poses)
        if (scored) {
            fx.burst(GameSpace.WIDTH / 2f, 405f, ParticleStyle.PETAL, 20, 0xFF6EE7B7.toInt(), 380f, 18f, 900L)
            fx.burst(GameSpace.WIDTH / 2f, 405f, ParticleStyle.SPARKLE, 12, 0xFFFFD166.toInt(), 360f, 18f, 750L)
            val topStreak = streak
            val msg = if (topStreak >= 3) "ZEN STREAK ×$topStreak! +2" else "NAMASTE! +1"
            fx.popup(msg, GameSpace.WIDTH / 2f, 275f, 0xFF7BF1A8.toInt(), 56f, 850L)
            if (topStreak >= 3) cue(SoundFx.Sfx.COMBO_UP)
        }
        return scored
    }

    override fun drawPlay(canvas: Canvas) {
        ArcadeArt.drawAmbientVignette(canvas, 0x5A0A2226, 0x7A092224.toInt(), kind.accentColor)
        val prompt = logic.prompt
        val t = (SystemClock.uptimeMillis() % 6000L) / 6000f

        // Per-player hold progress pills above card
        for (slot in scores.indices) {
            val x = GameSpace.WIDTH * (slot + 1) / (scores.size + 1)
            val progress = logic.progress(slot)
            val pColor = Palette.player(slot)
            ArcadeArt.drawGlassPill(canvas, x - 115f, 182f, x + 115f, 206f, 12f, 0xCC0D1B2A.toInt(), ColorUtils.setAlphaComponent(pColor, 140), 2f)
            if (progress > 0f) {
                paint.color = if (progress >= 1f) 0xFF4ADE80.toInt() else pColor
                canvas.drawRoundRect(x - 111f, 185f, x - 111f + progress * 222f, 203f, 9f, 9f, paint)
            }
        }

        // Keep the example and instructions to either side of the live player.
        val cardBorder = if (logic.celebrating) 0xFF4ADE80.toInt() else kind.accentColor
        ArcadeArt.drawGlassPill(canvas, 36f, 216f, 433f, 628f, 38f, 0xD6101F33.toInt(), cardBorder, 4f)

        // Mandala ring behind guide skeleton
        val guideX = 234f
        val guideY = 452f
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 3f
        paint.color = ColorUtils.setAlphaComponent(cardBorder, 85)
        canvas.drawCircle(guideX, guideY, 152f, paint)
        paint.color = ColorUtils.setAlphaComponent(0xFFFACC15.toInt(), 65)
        canvas.drawCircle(guideX, guideY, 125f, paint)
        paint.style = Paint.Style.FILL

        val firstPose = lastPoses.values.firstOrNull()
        val limbStatus = firstPose?.let { prompt.evaluateLimbs(it, tolerance) }
        val morphT = (morphMs.toFloat() / MORPH_DURATION_MS).coerceIn(0f, 1f)
        val drawGuide = if (morphT < 1f) previousGuide.lerp(prompt.guide, morphT) else prompt.guide
        drawGuide.draw(canvas, shapes, guideX, guideY, 82f, Color.WHITE, limbStatus, t * 12f)

        // Right side info + hold progress ring
        val textCenter = 1562f
        ArcadeArt.drawGlassPill(canvas, 1244f, 216f, 1880f, 628f, 38f, 0xEB101F33.toInt(), cardBorder, 4f)
        ArcadeArt.drawGlassPill(canvas, textCenter - 165f, 236f, textCenter + 165f, 282f, 18f, 0xFF1A314A.toInt(), kind.accentColor, 2f)
        ArcadeArt.drawOutlinedText(canvas, "${prompt.tier}  •  ${prompt.ordinal + 1}/${PosePrompt.entries.size}", textCenter, 268f, 24f, kind.accentColor, outlineWidth = 3f)

        ArcadeArt.drawOutlinedText(canvas, prompt.label, textCenter, 352f, 48f, Color.WHITE, outlineWidth = 6f)
        ArcadeArt.drawOutlinedText(canvas, prompt.tip, textCenter, 416f, 26f, 0xFFCCE7F5.toInt(), outlineWidth = 3f)

        val statusLine = when {
            logic.celebrating -> "POSE HELD! NEXT POSE..."
            prompt.advanced && !fullBodyVisible -> "Step back: keep elbows, knees & feet in view"
            limbStatus?.allMatched == true -> "Great! Hold steady..."
            else -> "Match green limbs & hold steady"
        }
        val statusColor = when {
            logic.celebrating -> 0xFF7BF1A8.toInt()
            prompt.advanced && !fullBodyVisible -> 0xFFFDE047.toInt()
            limbStatus?.allMatched == true -> 0xFF4ADE80.toInt()
            else -> 0xFFBAE6FD.toInt()
        }
        ArcadeArt.drawOutlinedText(canvas, statusLine, textCenter, 480f, 24f, statusColor, outlineWidth = 3f)

        // Prompt timer bar inside bottom of Dojo card
        shapes.bar(canvas, 1300f, 528f, 524f, logic.promptFractionRemaining, kind.accentColor)
        val timerLabel = if (logic.celebrating) "Next pose coming up..." else "${logic.promptSecondsLeft}s left for this pose"
        val timerColor = when {
            logic.celebrating -> 0xFF7BF1A8.toInt()
            logic.promptSecondsLeft <= 3 -> 0xFFFDE047.toInt()
            else -> 0xFF93C5FD.toInt()
        }
        ArcadeArt.drawOutlinedText(canvas, timerLabel, textCenter, 572f, 25f, timerColor, outlineWidth = 3f)

        // Hold Completion Ring on far right
        val bestHold = scores.indices.maxOf { logic.progress(it) }
        val matchRatio = limbStatus?.ratio ?: 0f
        ArcadeArt.drawArcRing(canvas, guideX, guideY, 168f, 10f, if (bestHold > 0f) bestHold else matchRatio, 0x5529405C, if (bestHold >= 1f) 0xFF4ADE80.toInt() else 0xFFFFD166.toInt())
        val pct = ((if (bestHold > 0f) bestHold else matchRatio) * 100).toInt()
        val meter = if (bestHold > 0f) "Hold" else "Match"
        ArcadeArt.drawOutlinedText(canvas, "$meter · $pct%", guideX, 264f, 31f, Color.WHITE, outlineWidth = 4f)
    }

    private companion object {
        const val MORPH_DURATION_MS = 280L
    }
}
