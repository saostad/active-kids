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
import com.activekids.game.HandTrail
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.difficultyFor
import com.activekids.pose.FrameTransform
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class StarTarget(val center: Point, val radius: Float) {
    fun reachedBy(pose: MotionPose, includeFeet: Boolean = true): Boolean =
        pose.limbsNear(center, radius, includeFeet)

    fun reachedBy(pose: MotionPose, mode: LimbInputMode): Boolean =
        pose.limbsNear(center, radius, mode)

    fun reachedByFoot(pose: MotionPose): Boolean = pose.feetNear(center, radius)
}

internal fun starTarget(
    pose: MotionPose,
    score: Int,
    sizeFraction: Float,
    mode: LimbInputMode = LimbInputMode.HANDS_AND_FEET,
): StarTarget {
    val radius = (pose.torsoHeight * sizeFraction).coerceAtMost(GameSpace.HEIGHT / 2f)
    val t = pose.torsoHeight
    val idx = ((score % 8) + 8) % 8
    val rawCenter = when (mode) {
        LimbInputMode.FEET_ONLY -> {
            val (dx, dy) = when (idx) {
                0 -> -0.92f to 0.56f
                1 -> 0.92f to 0.36f
                2 -> -1.04f to 0.16f
                3 -> 1.04f to 0.72f
                4 -> -0.82f to 0.86f
                5 -> 0.86f to 0.14f
                6 -> -1.06f to 0.44f
                else -> 0.96f to 0.62f
            }
            Point(pose.hipCenter.x + dx * t, pose.hipCenter.y + dy * t)
        }
        LimbInputMode.BUTT_ONLY -> {
            val (dx, dy) = when (idx) {
                0 -> -0.62f to -0.10f
                1 -> 0.62f to -0.10f
                2 -> -0.78f to 0.22f
                3 -> 0.78f to 0.22f
                4 -> -0.46f to -0.26f
                5 -> 0.46f to -0.26f
                6 -> -0.88f to 0.04f
                else -> 0.88f to 0.04f
            }
            Point(pose.hipCenter.x + dx * t, pose.hipCenter.y + dy * t)
        }
        else -> {
            val onLeft = idx % 2 == 0
            val (dx, dy) = when (idx) {
                0 -> -0.92f to -0.58f
                1 -> 0.92f to 0.56f
                2 -> -0.52f to -0.94f
                3 -> 1.04f to -0.32f
                4 -> -0.66f to 0.86f
                5 -> 0.52f to -0.94f
                6 -> -1.04f to -0.32f
                else -> 0.66f to 0.86f
            }
            val shoulder = if (onLeft) pose.left.shoulder else pose.right.shoulder
            Point(shoulder.x + dx * t, shoulder.y + dy * t)
        }
    }
    return StarTarget(
        center = Point(
            rawCenter.x.coerceIn(radius, GameSpace.WIDTH - radius),
            rawCenter.y.coerceIn(radius, GameSpace.HEIGHT - radius),
        ),
        radius = radius,
    )
}

internal fun starLifetimeMsFor(difficulty: GameDifficulty): Long = when (difficulty) {
    GameDifficulty.EASY -> 4800L
    GameDifficulty.MEDIUM -> 3200L
    GameDifficulty.HARD -> 2100L
}

internal class StarReachGame(settings: AppSettings, sound: SoundFx) : TimedMotionGame(settings, sound) {
    override val kind = GameKind.STAR_REACH
    override val countdownCaption = "Touch the stars in your color."
    override val scoreSound = SoundFx.Sfx.SPARKLE

    private val difficulty = settings.difficultyFor(GameKind.STAR_REACH)
    private val limbMode = settings.limbInputMode
    private val sizeFraction = settings.starSizePercent / 100f
    internal val starLifetimeMs: Long = starLifetimeMsFor(difficulty)
    private val fastWindowMs: Long = (starLifetimeMs * 0.45f).toLong()

    private val targets = arrayOfNulls<StarTarget>(scores.size)
    private val voidHazards = arrayOfNulls<StarTarget>(scores.size)
    private val voidCooldownMs = LongArray(scores.size)
    private val stepIndex = IntArray(scores.size)
    private val starAgeMs = LongArray(scores.size)
    private val constellations = Array(scores.size) { mutableListOf<Point>() }
    private val streaks = IntArray(scores.size)
    private var maxStreak = 0
    private val poses = arrayOfNulls<MotionPose>(scores.size)
    private val buttAnchorPose = arrayOfNulls<MotionPose>(scores.size)
    private val touchingTarget = BooleanArray(scores.size)
    private val handTrails = Array(scores.size * 5) { HandTrail(8) }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    override val streak: Int get() = streaks.maxOrNull() ?: 0
    override val wave: Int get() = if (roundProgress >= 0.66f) 3 else if (roundProgress >= 0.33f) 2 else 1
    override val statusBadge: String?
        get() = when {
            maxStreak >= 4 -> "STARSTREAK ×$maxStreak"
            difficulty != GameDifficulty.MEDIUM || limbMode != LimbInputMode.HANDS_FEET_BUTT ->
                "${difficulty.shortLabel.uppercase()} · ${limbMode.label.uppercase()}"
            else -> null
        }

    internal fun debugActiveTarget(slot: Int = 0): StarTarget? = targets.getOrNull(slot)
    internal fun debugActiveVoidHazard(slot: Int = 0): StarTarget? = voidHazards.getOrNull(slot)

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        var scored = false
        val hazardsActive = difficulty == GameDifficulty.HARD || (difficulty == GameDifficulty.MEDIUM && wave >= 2)
        for (slot in scores.indices) {
            val pose = poses[slot]
            this.poses[slot] = pose
            voidCooldownMs[slot] = (voidCooldownMs[slot] - dtMs).coerceAtLeast(0L)
            if (pose == null) {
                targets[slot] = null
                voidHazards[slot] = null
                buttAnchorPose[slot] = null
                continue
            }
            if (limbMode == LimbInputMode.BUTT_ONLY && buttAnchorPose[slot] == null) {
                buttAnchorPose[slot] = pose
            }
            if (limbMode.usesHands) {
                pose.left.hand?.let { handTrails[slot * 5].record(it.x, it.y) }
                pose.right.hand?.let { handTrails[slot * 5 + 1].record(it.x, it.y) }
            }
            if (limbMode.usesFeet) {
                pose.leftLeg?.foot?.let { handTrails[slot * 5 + 2].record(it.x, it.y) }
                pose.rightLeg?.foot?.let { handTrails[slot * 5 + 3].record(it.x, it.y) }
            }
            if (limbMode.usesButt) {
                pose.buttPoint().let { handTrails[slot * 5 + 4].record(it.x, it.y) }
            }

            starAgeMs[slot] += dtMs
            if (dtMs > 0L && starAgeMs[slot] >= starLifetimeMs) {
                targets[slot]?.let { escaped ->
                    fx.popup("ESCAPED!", escaped.center.x, escaped.center.y - 20f, 0xFFFB7185.toInt(), 36f, 650L)
                }
                streaks[slot] = 0
                stepIndex[slot]++
                starAgeMs[slot] = 0L
                touchingTarget[slot] = false
                if (limbMode == LimbInputMode.BUTT_ONLY) buttAnchorPose[slot] = pose
                cue(SoundFx.Sfx.MOVE)
            }

            val anchorOrigin = if (limbMode == LimbInputMode.BUTT_ONLY) (buttAnchorPose[slot] ?: pose) else pose
            var target = animatedTarget(anchorOrigin, stepIndex[slot], starAgeMs[slot])
            val hazard = if (hazardsActive) voidTargetFor(anchorOrigin, target, starAgeMs[slot]) else null
            voidHazards[slot] = hazard

            if (dtMs > 0) {
                if (!touchingTarget[slot] && target.reachedBy(pose, limbMode)) {
                    val fastCatch = starAgeMs[slot] <= fastWindowMs
                    val byHand = limbMode.usesHands && pose.handsNear(target.center, target.radius)
                    val byFoot = limbMode.usesFeet && target.reachedByFoot(pose) && !byHand
                    val byButt = limbMode.usesButt && pose.buttNear(target.center, target.radius) && !byHand && !byFoot
                    val pts = if (fastCatch) 2 else 1
                    scores[slot] += pts
                    streaks[slot]++
                    maxStreak = maxOf(maxStreak, streaks[slot])
                    scored = true
                    if (byButt) cue(SoundFx.Sfx.BOING)

                    val pColor = Palette.player(slot)
                    constellations[slot].add(target.center)
                    if (constellations[slot].size >= 4) {
                        scores[slot] += 3
                        constellations[slot].clear()
                        fx.confettiShower(GameSpace.WIDTH, 22)
                        fx.burst(target.center.x, target.center.y, ParticleStyle.SPARKLE, 18, 0xFFFFD166.toInt(), 420f, 22f)
                        fx.popup("CONSTELLATION +3!", target.center.x, target.center.y - 30f, 0xFFFFE066.toInt(), 52f, 1100L)
                        cue(SoundFx.Sfx.STAR_AWARD)
                    } else {
                        fx.burst(target.center.x, target.center.y, ParticleStyle.SPARKLE, 12, pColor, 340f, 16f)
                        fx.burst(target.center.x, target.center.y, ParticleStyle.RING, 1, if (byButt) 0xFFFF8FAB.toInt() else pColor, size = target.radius, lifeMs = 360L)
                        val msg = when {
                            byButt && fastCatch -> "BUTT STAR +2!"
                            byButt -> "BOOTY BUMP +1!"
                            byFoot && fastCatch -> "STAR KICK +2!"
                            byFoot -> "KICK +1!"
                            fastCatch -> "FAST +2!"
                            else -> "+1"
                        }
                        val popColor = when {
                            byButt -> 0xFFFF8FAB.toInt()
                            fastCatch || byFoot -> 0xFFFFD166.toInt()
                            else -> pColor
                        }
                        fx.popup(msg, target.center.x, target.center.y - 20f, popColor, 44f)
                    }

                    stepIndex[slot]++
                    starAgeMs[slot] = 0L
                    val nextOrigin = if (limbMode == LimbInputMode.BUTT_ONLY) pose.also { buttAnchorPose[slot] = pose } else pose
                    target = animatedTarget(nextOrigin, stepIndex[slot], 0L)
                    voidHazards[slot] = if (hazardsActive) voidTargetFor(nextOrigin, target, 0L) else null
                } else if (hazard != null && voidCooldownMs[slot] == 0L && starAgeMs[slot] >= 350L && hazard.reachedBy(pose, limbMode)) {
                    scores[slot] = (scores[slot] - 1).coerceAtLeast(0)
                    streaks[slot] = 0
                    voidCooldownMs[slot] = 900L
                    fx.shake(10f, 180L)
                    fx.flash(0xFFEF4444.toInt(), 55, 140L)
                    fx.burst(hazard.center.x, hazard.center.y, ParticleStyle.EMBER, 12, 0xFFFB7185.toInt(), 300f, 14f)
                    fx.popup("VOID ZAP! -1", hazard.center.x, hazard.center.y - 24f, 0xFFFB7185.toInt(), 40f, 750L)
                    cue(SoundFx.Sfx.HIT)
                }
                // A limb already inside the next star has to leave before it can score again.
                touchingTarget[slot] = target.reachedBy(pose, limbMode)
            }
            targets[slot] = target
        }
        return scored
    }

    private fun animatedTarget(pose: MotionPose, step: Int, ageMs: Long): StarTarget {
        val base = starTarget(pose, step, sizeFraction, limbMode)
        val shouldDrift = when (difficulty) {
            GameDifficulty.EASY -> step % 4 == 3
            GameDifficulty.MEDIUM -> step % 4 == 3 || (wave >= 2 && step % 2 == 1)
            GameDifficulty.HARD -> step > 0
        }
        val center = if (!shouldDrift) {
            base.center
        } else {
            val (ampFrac, period) = when (difficulty) {
                GameDifficulty.EASY -> 0.22f to 700f
                GameDifficulty.MEDIUM -> 0.32f to 480f
                GameDifficulty.HARD -> 0.42f to 340f
            }
            val driftX = sin(ageMs / period) * pose.torsoHeight * ampFrac
            val driftY = if (difficulty == GameDifficulty.HARD) cos(ageMs / (period * 1.15f)) * pose.torsoHeight * 0.18f else 0f
            Point(
                (base.center.x + driftX).coerceIn(base.radius, GameSpace.WIDTH - base.radius),
                (base.center.y + driftY).coerceIn(205f + base.radius * 0.6f, GameSpace.HEIGHT - base.radius - 16f),
            )
        }
        // Keep stars cleanly below the HUD row (y >= 195 + radius)
        val safeY = center.y.coerceIn(195f + base.radius * 0.6f, GameSpace.HEIGHT - base.radius - 16f)
        return StarTarget(Point(center.x, safeY), base.radius)
    }

    private fun voidTargetFor(pose: MotionPose, active: StarTarget, ageMs: Long): StarTarget {
        val r = (active.radius * 0.72f).coerceIn(28f, 62f)
        val mirrorX = (2f * pose.hipCenter.x - active.center.x).coerceIn(r + 40f, GameSpace.WIDTH - r - 40f)
        val minOffsetY = if (limbMode == LimbInputMode.FEET_ONLY) 520f else 225f
        val bobY = sin(ageMs / 420f) * pose.torsoHeight * 0.14f
        val mirrorY = (active.center.y + bobY).coerceIn(minOffsetY, GameSpace.HEIGHT - r - 36f)
        return StarTarget(Point(mirrorX, mirrorY), r)
    }

    override fun drawPlay(canvas: Canvas) {
        ArcadeArt.drawAmbientVignette(canvas, 0x620A1030, 0x800B1130.toInt(), kind.accentColor)
        val t = (SystemClock.uptimeMillis() % 5000L) / 5000f

        // Twinkling cosmic background dots along margins
        paint.style = Paint.Style.FILL
        for (i in 0..13) {
            val sx = (i * 157f + 70f) % GameSpace.WIDTH
            val sy = 205f + ((i * 211f) % 780f)
            val tw = 0.4f + 0.6f * sin(t * 2f * PI.toFloat() + i * 1.1f).let { (it + 1f) * 0.5f }
            paint.color = ColorUtils.setAlphaComponent(0xFFE0F2FE.toInt(), (tw * 160).toInt())
            canvas.drawCircle(sx, sy, 4f + tw * 3f, paint)
        }

        if (targets.all { it == null }) {
            ArcadeArt.drawGlassPill(canvas, 440f, 440f, 1480f, 565f, 32f, 0xCC111D32.toInt(), kind.accentColor, 3f)
            val prompt = when (limbMode) {
                LimbInputMode.BUTT_ONLY -> "Step into view — bump stars with your BUTT only!"
                LimbInputMode.FEET_ONLY -> "Step into full view — kick stars with your FEET only!"
                LimbInputMode.HANDS_ONLY -> "Step into view — reach stars with your HANDS only!"
                LimbInputMode.HANDS_AND_FEET -> "Reach or kick stars in your player color!"
                LimbInputMode.HANDS_FEET_BUTT -> "Show your shoulders and hips to catch stars!"
            }
            ArcadeArt.drawOutlinedText(canvas, prompt, GameSpace.WIDTH / 2f, 518f, 40f, Color.WHITE)
            return
        }

        if (limbMode == LimbInputMode.BUTT_ONLY) {
            ArcadeArt.drawOutlinedText(canvas, "BUTT ONLY! Bump the glowing stars with your butt!", GameSpace.WIDTH / 2f, 226f, 32f, 0xFFFF8FAB.toInt(), outlineWidth = 4f)
        } else if (limbMode == LimbInputMode.FEET_ONLY) {
            ArcadeArt.drawOutlinedText(canvas, "FEET ONLY! Kick the stars before they fade!", GameSpace.WIDTH / 2f, 226f, 32f, 0xFFFFE066.toInt(), outlineWidth = 4f)
        } else if (difficulty == GameDifficulty.HARD) {
            ArcadeArt.drawOutlinedText(canvas, "HARD MODE • Catch moving stars & dodge Void Stars!", GameSpace.WIDTH / 2f, 226f, 30f, 0xFFFB7185.toInt(), outlineWidth = 4f)
        }

        targets.forEachIndexed { slot, target ->
            val color = Palette.player(slot)
            val pose = poses[slot]
            if (pose != null) {
                if (limbMode.usesHands) {
                    handTrails[slot * 5].draw(canvas, color, 20f)
                    handTrails[slot * 5 + 1].draw(canvas, color, 20f)
                }
                if (limbMode.usesFeet) {
                    handTrails[slot * 5 + 2].draw(canvas, 0xFFFFE066.toInt(), 18f)
                    handTrails[slot * 5 + 3].draw(canvas, 0xFFFFE066.toInt(), 18f)
                }
                if (limbMode.usesButt) {
                    handTrails[slot * 5 + 4].draw(canvas, 0xFFFF8FAB.toInt(), 20f)
                }
            }

            // Draw constellation chain built so far
            val chain = constellations[slot]
            if (chain.isNotEmpty()) {
                linePaint.color = ColorUtils.setAlphaComponent(color, 175)
                linePaint.strokeWidth = 6f
                for (i in 0 until chain.size - 1) {
                    canvas.drawLine(chain[i].x, chain[i].y, chain[i + 1].x, chain[i + 1].y, linePaint)
                }
                if (target != null) {
                    linePaint.color = ColorUtils.setAlphaComponent(color, 95)
                    canvas.drawLine(chain.last().x, chain.last().y, target.center.x, target.center.y, linePaint)
                }
                chain.forEach { pt ->
                    ArcadeArt.drawStar(canvas, pt.x, pt.y, 18f, 8f, 0xFFFFD166.toInt(), color, 2.5f)
                }
            }

            // Void Star hazard
            voidHazards[slot]?.let { hazard ->
                val hx = hazard.center.x
                val hy = hazard.center.y
                val hr = hazard.radius
                paint.style = Paint.Style.FILL
                paint.color = 0x55EF4444
                canvas.drawCircle(hx, hy, hr * 1.25f, paint)
                ArcadeArt.drawStar(canvas, hx, hy, hr * 0.9f, hr * 0.35f, 0xFF450A0A.toInt(), 0xFFFB7185.toInt(), 4f, -t * 240f)
                ArcadeArt.drawOutlinedText(canvas, "AVOID", hx, hy + hr + 28f, 20f, 0xFFFCA5A5.toInt(), outlineWidth = 3f)
            }

            if (target == null) return@forEachIndexed
            val (x, y) = target.center
            val radius = target.radius
            val lifeFrac = (1f - starAgeMs[slot].toFloat() / starLifetimeMs).coerceIn(0f, 1f)
            val isFast = starAgeMs[slot] <= fastWindowMs
            val expiringUrgent = lifeFrac < 0.30f
            val isComet = stepIndex[slot] % 4 == 3 || difficulty == GameDifficulty.HARD

            // Outer glow + shrinking lifetime ring (coral when urgent, gold while fast bonus active)
            paint.style = Paint.Style.FILL
            paint.color = ColorUtils.setAlphaComponent(if (expiringUrgent) 0xFFFB7185.toInt() else color, 65)
            canvas.drawCircle(x, y, radius * 1.15f, paint)
            val ringCol = when {
                expiringUrgent -> 0xFFFB7185.toInt()
                isFast -> 0xFFFFD166.toInt()
                else -> color
            }
            ArcadeArt.drawArcRing(
                canvas, x, y, radius, 9f, lifeFrac,
                ColorUtils.setAlphaComponent(color, 90),
                ringCol,
            )

            // Rotating multi-layered star
            val rot = t * 180f + slot * 35f
            val starFill = if (isComet) 0xFFFFD166.toInt() else color
            ArcadeArt.drawStar(canvas, x, y, radius * 0.8f, radius * 0.36f, starFill, Color.WHITE, 4f, rot)
            ArcadeArt.drawStar(canvas, x, y, radius * 0.36f, radius * 0.16f, 0xFFFFFBEB.toInt(), rotationDeg = rot)

            val chainText = if (isFast) "${chain.size + 1}/4 • FAST" else "${chain.size + 1}/4"
            ArcadeArt.drawOutlinedText(canvas, chainText, x, y + radius + 34f, 24f, color, outlineWidth = 4f)

            if (pose != null) {
                if (limbMode.usesHands) {
                    for (hand in pose.handPoints()) {
                        paint.style = Paint.Style.FILL
                        paint.color = color
                        canvas.drawCircle(hand.x, hand.y, 20f, paint)
                        paint.color = Color.WHITE
                        canvas.drawCircle(hand.x, hand.y, 8f, paint)
                    }
                }
                if (limbMode.usesFeet) {
                    for (foot in pose.footPoints()) {
                        paint.style = Paint.Style.FILL
                        paint.color = 0xFFFFE066.toInt()
                        canvas.drawCircle(foot.x, foot.y, 22f, paint)
                        paint.color = color
                        canvas.drawCircle(foot.x, foot.y, 16f, paint)
                        paint.color = Color.WHITE
                        canvas.drawCircle(foot.x, foot.y, 7f, paint)
                    }
                }
                if (limbMode.usesButt) {
                    val butt = pose.buttPoint()
                    val r = if (limbMode == LimbInputMode.BUTT_ONLY) 34f else 26f
                    ArcadeArt.drawButtBumper(canvas, butt.x, butt.y, r, color, emphasized = limbMode == LimbInputMode.BUTT_ONLY)
                }
            }
        }
    }
}
