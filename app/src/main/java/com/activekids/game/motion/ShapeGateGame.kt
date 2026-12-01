package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.settings.AppSettings
import kotlin.math.max

internal enum class GateShape(val title: String, val pose: ArmPattern) {
    ARCH("Arch", ArmPattern(Point(-0.55f, -0.90f), Point(0.55f, -0.90f), 0f)),
    KITE_LEFT("Kite left", ArmPattern(Point(-0.86f, -0.65f), Point(0.96f, 0.45f), -0.20f)),
    WINGS("Wings", ArmPattern(Point(-1.22f, 0.07f), Point(1.22f, 0.07f), 0f)),
    KITE_RIGHT("Kite right", ArmPattern(Point(-0.96f, 0.45f), Point(0.86f, -0.65f), 0.20f)),
    STAR_POSE("Star", ArmPattern(Point(-0.98f, -0.78f), Point(0.98f, -0.78f), 0f)),
    POWER_FLEX("Power flex", ArmPattern(Point(-0.72f, -0.48f), Point(0.72f, -0.48f), 0f)),
    DIAGONAL_LEFT("Slash left", ArmPattern(Point(-0.82f, -0.82f), Point(0.82f, 0.55f), -0.15f)),
    DIAGONAL_RIGHT("Slash right", ArmPattern(Point(-0.82f, 0.55f), Point(0.82f, -0.82f), 0.15f)),
}

internal class ShapeGateLogic(
    private val travelMs: Long,
    private val tolerance: Float,
    private val shapeCount: Int = 4,
) {
    private var elapsed = 0L
    private var gate = 0
    val progress get() = elapsed.toFloat() / travelMs
    var lastCleared: Boolean? = null
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set

    fun shape(index: Int): GateShape = GateShape.entries[(gate + index) % shapeCount]

    fun fits(index: Int, pattern: ArmPattern?) = pattern?.matches(shape(index).pose, tolerance) == true

    fun closeness(index: Int, pattern: ArmPattern?): Float {
        if (pattern == null) return 0f
        val target = shape(index).pose
        val maxDist = max(
            max(pattern.left.distanceTo(target.left), pattern.right.distanceTo(target.right)),
            kotlin.math.abs(pattern.lean - target.lean),
        )
        return (1f - (maxDist / (tolerance * 2.2f))).coerceIn(0f, 1f)
    }

    fun advance(dt: Long, patterns: List<ArmPattern?>): Boolean {
        elapsed += dt
        if (elapsed < travelMs) return false
        val cleared = patterns.isNotEmpty() && patterns.indices.all { fits(it, patterns[it]) }
        lastCleared = cleared
        if (cleared) {
            streak++
            bestStreak = maxOf(bestStreak, streak)
        } else {
            streak = 0
        }
        elapsed %= travelMs
        gate = (gate + patterns.size.coerceAtLeast(1)) % shapeCount
        return cleared
    }
}

internal class ShapeGateGame(settings: AppSettings, sound: SoundFx) :
    TimedMotionGame(settings.copy(maxPlayers = settings.maxPlayers.coerceAtMost(2)), sound) {
    override val kind = GameKind.SHAPE_GATE
    override val countdownCaption = "Copy the shape before the gate reaches you."
    override val scoreSound = SoundFx.Sfx.MATCH
    private val gates = ShapeGateLogic(
        (settings.gateTravelSeconds * 1000).toLong(),
        settings.gateTolerancePercent / 100f,
        shapeCount = GateShape.entries.size,
    )
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var roles: List<Int> = emptyList()
    private var tracked: Map<Int, MotionPose> = emptyMap()
    private val lastPoses = LinkedHashMap<Int, MotionPose>(2)
    private val missingMs = LinkedHashMap<Int, Long>(2)
    private val effectivePoses = LinkedHashMap<Int, MotionPose>(2)
    private var hasStartedPlay = false

    override val streak: Int get() = gates.streak
    override val wave: Int get() = if (roundProgress >= 0.66f) 3 else if (roundProgress >= 0.33f) 2 else 1

    internal fun debugExpectedPattern(index: Int = 0): ArmPattern = gates.shape(index).pose

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        for ((slot, pose) in poses) {
            lastPoses[slot] = pose
            missingMs[slot] = 0L
        }
        if (!hasStartedPlay) return poses.isNotEmpty()
        for (slot in roles) {
            if (slot !in poses) {
                missingMs[slot] = (missingMs[slot] ?: 0L) + dtMs
            }
        }
        return poses.isNotEmpty() || roles.any { (missingMs[it] ?: Long.MAX_VALUE) < 1_500L }
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        effectivePoses.clear()
        effectivePoses.putAll(poses)
        for (slot in roles) {
            if (slot !in effectivePoses && (missingMs[slot] ?: Long.MAX_VALUE) < 1_500L) {
                lastPoses[slot]?.let { effectivePoses[slot] = it }
            }
        }
        if (effectivePoses.isEmpty()) return false
        roles = effectivePoses.entries.sortedBy { it.value.hipCenter.x }.map { it.key }
        tracked = effectivePoses.toMap()
        val progressBefore = gates.progress
        val cleared = gates.advance(dtMs, roles.map { effectivePoses.getValue(it).armPattern() })
        if (cleared) {
            val bonus = if (gates.streak >= 3) 2 else 1
            roles.forEach { scores[it] += bonus }
            fx.confettiShower(GameSpace.WIDTH, 24)
            fx.flash(0xFF4ADE80.toInt(), 65, 180L)
            fx.popup(
                if (gates.streak >= 3) "PORTAL STREAK ×${gates.streak}! +$bonus" else "GATE CLEARED!",
                GameSpace.WIDTH / 2f,
                320f,
                0xFF7BF1A8.toInt(),
                54f,
                950L,
            )
            if (gates.streak >= 3) cue(SoundFx.Sfx.COMBO_UP)
        } else if (gates.progress < progressBefore) {
            cue(SoundFx.Sfx.HIT)
            fx.shake(14f, 240L)
            fx.flash(0xFFEF4444.toInt(), 70, 180L)
            fx.popup("MISSED GATE!", GameSpace.WIDTH / 2f, 320f, 0xFFFCA5A5.toInt(), 50f, 800L)
        }
        return cleared
    }

    override fun drawPlay(canvas: Canvas) {
        val center = GameSpace.WIDTH / 2f
        val tunnelCy = 615f
        ArcadeArt.drawAmbientVignette(canvas, 0x621B1136, 0x80180E30.toInt(), kind.accentColor)

        // Receding 3D neon tunnel frames rushing forward
        val phase = (playTimeMs % 1500L) / 1500f
        paint.style = Paint.Style.STROKE
        for (i in 0..4) {
            val t = ((i + phase) / 5f)
            val depth = t * t
            val fw = 360f + depth * 1440f
            val fh = 210f + depth * 590f
            paint.strokeWidth = 3f + depth * 7f
            paint.color = ColorUtils.setAlphaComponent(0xFF22D3EE.toInt(), (35 + depth * 95).toInt())
            canvas.drawRoundRect(center - fw / 2f, tunnelCy - fh / 2f, center + fw / 2f, tunnelCy + fh / 2f, 28f, 28f, paint)
        }
        paint.style = Paint.Style.FILL

        // Approaching Neon Gate Portal
        val depth = gates.progress * gates.progress
        val width = 620f + depth * 1240f
        val height = 360f + depth * 450f
        val l = center - width / 2f
        val r = center + width / 2f
        val t = tunnelCy - height / 2f
        val b = tunnelCy + height / 2f

        val allFit = roles.isNotEmpty() && roles.indices.all {
            val pose = tracked[roles[it]]
            gates.fits(it, pose?.armPattern())
        }
        val portalColor = if (allFit) 0xFF4ADE80.toInt() else 0xFFC084FC.toInt()
        paint.color = ColorUtils.setAlphaComponent(portalColor, 34)
        canvas.drawRoundRect(l, t, r, b, 34f, 34f, paint)
        shapes.line(canvas, portalColor, Point(l, t), Point(r, t), 16f)
        shapes.line(canvas, portalColor, Point(l, t), Point(l, b), 16f)
        shapes.line(canvas, portalColor, Point(r, t), Point(r, b), 16f)

        val cueText = when (gates.lastCleared) {
            true -> "Awesome! Fit the next portal shape!"
            false -> "Missed! Line up your arms with the glowing guide!"
            null -> "Strike the glowing silhouette before the portal arrives!"
        }
        ArcadeArt.drawOutlinedText(canvas, cueText, center, 232f, 42f, Color.WHITE, outlineWidth = 5f)
        shapes.bar(canvas, center - 380f, 260f, 760f, 1f - gates.progress, portalColor)

        roles.forEachIndexed { index, slot ->
            val pose = tracked[slot] ?: return@forEachIndexed
            val shape = gates.shape(index)
            val pattern = pose.armPattern()
            val fits = gates.fits(index, pattern)
            val close = gates.closeness(index, pattern)
            val guideColor = when {
                fits -> 0xFF4ADE80.toInt()
                close >= 0.65f -> 0xFFFACC15.toInt()
                else -> Palette.player(slot)
            }
            shapes.poseGuide(canvas, shape.pose, pose.hipCenter, pose.torsoHeight, guideColor)

            val chipX = GameSpace.WIDTH * (index + 1) / (roles.size + 1)
            ArcadeArt.drawGlassPill(canvas, chipX - 210f, 962f, chipX + 210f, 1038f, 24f, 0xD8121B32.toInt(), guideColor, 3f)
            val prefix = if (roles.size == 2) "P${slot + 1} · " else ""
            val check = if (fits) " ✓" else " (${(close * 100).toInt()}%)"
            ArcadeArt.drawOutlinedText(canvas, prefix + shape.title + check, chipX, 1012f, 34f, guideColor, outlineWidth = 4f)
        }
    }
}
