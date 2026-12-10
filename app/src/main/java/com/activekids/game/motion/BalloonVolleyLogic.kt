package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class VolleySide {
    LEFT,
    RIGHT;

    val other: VolleySide get() = if (this == LEFT) RIGHT else LEFT
}

internal enum class VolleyHitPart { HAND, HEAD, FOOT }

internal enum class VolleyPhase { RALLY, POINT_PAUSE }

internal enum class VolleyEventType {
    HIT,
    NET_HIT,
    WALL_BOUNCE,
    POINT_SCORED,
    STREAK_MILESTONE,
}

/** Single physical volleyball / beach-balloon body on the court. */
internal data class VolleyBall(
    val id: Int = 1,
    val x: Float = 520f,
    val y: Float = 440f,
    val vx: Float = 0f,
    val vy: Float = -220f,
    val radius: Float = BalloonVolleyLogic.BALL_RADIUS,
    val spinDeg: Float = 0f,
    val omegaDeg: Float = 0f,
    val squash: Float = 0f,
    val squashAngleDeg: Float = 0f,
    val squashMs: Long = 0L,
    val lastHitSide: VolleySide? = null,
    val lastHitSlot: Int = -1,
    val lastHitPart: VolleyHitPart = VolleyHitPart.HAND,
)

/** Animated physical AI Beach Buddy state for 1-player matches (occupies the Right court until P2 joins). */
internal data class VolleyBotState(
    val active: Boolean = true,
    val x: Float = 1420f,
    val y: Float = BalloonVolleyLogic.FLOOR_Y,
    val vx: Float = 0f,
    val vy: Float = 0f,
    val reachX: Float = 1360f,
    val reachY: Float = 660f,
    val torsoHeight: Float = 220f,
)

internal data class VolleyRippleFx(
    val x: Float,
    val y: Float,
    val color: Int,
    val lifeMs: Long,
    val maxLifeMs: Long,
)

internal data class VolleyEvent(
    val type: VolleyEventType,
    val side: VolleySide = VolleySide.LEFT,
    val slot: Int = -1,
    val x: Float = BalloonVolleyLogic.NET_X,
    val y: Float = 540f,
    val points: Int = 0,
    val rally: Int = 0,
    val streak: Int = 0,
    val hitPart: VolleyHitPart = VolleyHitPart.HAND,
    val impactSpeed: Float = 0f,
    val scorerIsBot: Boolean = false,
    val loserIsBot: Boolean = false,
)

/**
 * Real-world 2D physics volleyball simulation (Left vs Right competition with ONE single ball):
 * - Constant gravity, linear + quadratic aerodynamic drag, Magnus spin curve, and fixed 120 Hz sub-stepping.
 * - Swept-sphere limb collision (hands, feet, head) with real limb velocities, surface-normal elastic restitution,
 *   tangential spin transfer, and penetration separation.
 * - Physical center volleyball net (rounded top tape + damped mesh) and elastic court walls/ceiling.
 * - Competitive scoring: when the ball touches the floor on a side, that side loses 1 heart and the opposing side
 *   scores 1 point. In 1-player games, a physically simulated AI opponent plays the Right court until P2 joins.
 */
internal class BalloonVolleyLogic(
    private val maxPlayers: Int = 2,
    private val difficulty: GameDifficulty = GameDifficulty.MEDIUM,
    settings: AppSettings = AppSettings(),
) {
    private val airScale = (3.4f / settings.volleyAirTimeSeconds.coerceIn(2f, 5f)).coerceIn(0.68f, 1.7f)
    val gravityPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 430f
        GameDifficulty.MEDIUM -> 540f
        GameDifficulty.HARD -> 670f
    } * airScale

    private val reachPad: Float = when (difficulty) {
        GameDifficulty.EASY -> 20f
        GameDifficulty.MEDIUM -> 12f
        GameDifficulty.HARD -> 4f
    }

    // AI Bot tuning (1-player mode only): lively rallies on lobs, genuinely beatable by angled or fast hits.
    private val botMaxSpeed: Float = when (difficulty) {
        GameDifficulty.EASY -> 210f
        GameDifficulty.MEDIUM -> 285f
        GameDifficulty.HARD -> 410f
    }
    private val botReactionMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 360L
        GameDifficulty.MEDIUM -> 260L
        GameDifficulty.HARD -> 140L
    }
    private val botAimJitter: Float = when (difficulty) {
        GameDifficulty.EASY -> 240f
        GameDifficulty.MEDIUM -> 175f
        GameDifficulty.HARD -> 85f
    }

    private data class TrackedCollider(
        val key: Int,
        val side: VolleySide,
        val slot: Int,
        val part: VolleyHitPart,
        val prevX: Float,
        val prevY: Float,
        val x: Float,
        val y: Float,
        val vx: Float,
        val vy: Float,
        val radius: Float,
    )

    private data class LimbState(
        var x: Float,
        var y: Float,
        var vx: Float = 0f,
        var vy: Float = 0f,
        var lastSeenMs: Long = 0L,
    )

    private val limbStates = HashMap<Int, LimbState>(16)
    private val limbCooldownMs = HashMap<Int, Long>(16)
    private val _events = mutableListOf<VolleyEvent>()
    private val _ripples = mutableListOf<VolleyRippleFx>()
    private val trailBuf = ArrayDeque<Point>(TRAIL_POINTS)

    var elapsedMs = 0L
        private set
    var phase: VolleyPhase = VolleyPhase.RALLY
        private set
    var servePauseMs = 0L
        private set
    var nextServeSide: VolleySide = VolleySide.LEFT
        private set
    var serveCount = 1
        private set

    var ball: VolleyBall = createServeBall(VolleySide.LEFT, 1)
        private set
    var bot: VolleyBotState = VolleyBotState(active = true)
        private set

    /** True once a second human player joins (or in 2-player tests); switches cleanly from vs-Bot to P1 vs P2. */
    var twoPlayerMode: Boolean = false
        private set
    var leftSlot: Int = 0
        private set
    var rightSlot: Int = 1
        private set

    var leftScore = 0
        private set
    var rightScore = 0
        private set
    private val mistakesBySlot = IntArray(2)
    var botMistakes = 0
        private set

    var rallyCount = 0
        private set
    var bestRally = 0
        private set
    var streak = 0
        private set
    var volleysCount = 0
        private set
    var netShake = 0f
        private set
    var lastPointWinnerSide: VolleySide? = null
        private set

    private var botTargetX = 1420f
    private var botPlanTimerMs = 0L
    private var botJumpCooldownMs = 0L
    private var botSeed = 17
    private var trailSampleMs = 0L

    val events: List<VolleyEvent> get() = _events
    val ripples: List<VolleyRippleFx> get() = _ripples
    val trail: List<Point> get() = trailBuf.toList()
    val balloons: List<VolleyBall> get() = listOf(ball)

    /** Total human mistakes (used as fallback when ObjectiveGame inspects single-pool mistakes). */
    val collisions: Int
        get() = if (twoPlayerMode) mistakesBySlot[0] + mistakesBySlot[1] else mistakesBySlot[0]

    /** Independent per-player heart loss map so each player has separate hearts & recovery timers. */
    val playerMistakes: Map<Int, Int>
        get() = if (twoPlayerMode) {
            mapOf(0 to mistakesBySlot[0], 1 to mistakesBySlot[1])
        } else {
            mapOf(0 to mistakesBySlot[0])
        }

    fun mistakesFor(slot: Int): Int = if (slot in mistakesBySlot.indices) mistakesBySlot[slot] else 0

    fun scoreFor(side: VolleySide): Int = if (side == VolleySide.LEFT) leftScore else rightScore

    fun humanSlotFor(side: VolleySide): Int? = when {
        twoPlayerMode -> if (side == VolleySide.LEFT) leftSlot else rightSlot
        side == VolleySide.LEFT -> 0
        else -> null
    }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = maxPlayers.coerceIn(1, 2)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        tickTimers(clampedDt)
        if (clampedDt == 0L) return gained

        // Transition seamlessly to 2P head-to-head the instant a second human player is enrolled.
        if (count >= 2 && poses.containsKey(0) && poses.containsKey(1)) {
            if (!twoPlayerMode) {
                twoPlayerMode = true
                bot = bot.copy(active = false)
                assignSidesFromPositions(poses, force = true)
            } else if (phase == VolleyPhase.POINT_PAUSE) {
                assignSidesFromPositions(poses, force = false)
            }
        } else if (!twoPlayerMode) {
            leftSlot = 0
            bot = bot.copy(active = true)
        }

        val dtSec = (clampedDt / 1000f).coerceIn(0.001f, 0.12f)

        // Update AI Bot movement and synthesize its physical pose when playing solo.
        val botPose = if (!twoPlayerMode) updateBot(clampedDt, dtSec) else null

        // Build tracked physical colliders for all active players (and AI Bot in 1P).
        val colliders = buildColliders(poses, botPose, dtSec)

        // Advance physics in fixed <= 1/120s substeps so fast swings never tunnel through ball or net.
        val steps = (dtSec / MAX_SUBSTEP_SEC).toInt().coerceAtLeast(1)
        val subDt = dtSec / steps
        val subDtMs = (clampedDt / steps).coerceAtLeast(1L)

        for (step in 0 until steps) {
            val t0 = step.toFloat() / steps
            val t1 = (step + 1).toFloat() / steps
            stepPhysics(subDt, subDtMs, colliders, t0, t1, gained)
        }

        // Handle post-point serve countdown.
        if (phase == VolleyPhase.POINT_PAUSE) {
            servePauseMs = (servePauseMs - clampedDt).coerceAtLeast(0L)
            if (servePauseMs == 0L) {
                serveCount++
                ball = createServeBall(nextServeSide, serveCount)
                trailBuf.clear()
                phase = VolleyPhase.RALLY
            }
        }

        // Sample smooth visual motion trail when ball is moving briskly.
        trailSampleMs += clampedDt
        if (trailSampleMs >= 24L) {
            trailSampleMs = 0L
            if (phase == VolleyPhase.RALLY && hypot(ball.vx, ball.vy) >= 260f) {
                if (trailBuf.size >= TRAIL_POINTS) trailBuf.removeFirst()
                trailBuf.addLast(Point(ball.x, ball.y))
            } else if (trailBuf.isNotEmpty()) {
                trailBuf.removeFirst()
            }
        }

        return gained
    }

    private fun assignSidesFromPositions(poses: Map<Int, MotionPose>, force: Boolean) {
        val p0 = poses[0] ?: return
        val p1 = poses[1] ?: return
        val dx = p1.hipCenter.x - p0.hipCenter.x
        if (!force && abs(dx) < 140f) return
        if (p0.hipCenter.x <= p1.hipCenter.x) {
            leftSlot = 0
            rightSlot = 1
        } else {
            leftSlot = 1
            rightSlot = 0
        }
    }

    private fun tickTimers(dtMs: Long) {
        if (dtMs <= 0L) return
        if (ball.squashMs > 0L) {
            val rem = (ball.squashMs - dtMs).coerceAtLeast(0L)
            ball = ball.copy(squashMs = rem, squash = if (rem == 0L) 0f else ball.squash)
        }
        if (netShake > 0f) {
            netShake = (netShake - dtMs / 420f).coerceAtLeast(0f)
        }
        if (botJumpCooldownMs > 0L) {
            botJumpCooldownMs = (botJumpCooldownMs - dtMs).coerceAtLeast(0L)
        }
        val cdIter = limbCooldownMs.entries.iterator()
        while (cdIter.hasNext()) {
            val e = cdIter.next()
            val rem = e.value - dtMs
            if (rem <= 0L) cdIter.remove() else e.setValue(rem)
        }
        val rIter = _ripples.listIterator()
        while (rIter.hasNext()) {
            val r = rIter.next()
            val rem = r.lifeMs - dtMs
            if (rem <= 0L) rIter.remove() else rIter.set(r.copy(lifeMs = rem))
        }
    }

    private fun updateBot(dtMs: Long, dtSec: Float): MotionPose {
        botPlanTimerMs += dtMs
        val ballComingRight = phase == VolleyPhase.RALLY && (ball.x > NET_X - 90f || ball.vx > 70f)

        if (botPlanTimerMs >= botReactionMs) {
            botPlanTimerMs = 0L
            botTargetX = if (ballComingRight) {
                val isOwnServe = ball.lastHitSide == null && nextServeSide == VolleySide.RIGHT
                val predictedX = if (isOwnServe) ball.x else predictBallLandingX(targetY = 690f)
                val jitter = if (isOwnServe) {
                    0f
                } else {
                    // Deterministic human-like judgment offset so angled or fast shots beat the bot.
                    botSeed = (botSeed * 1103515245 + 12345) and 0x7FFFFFFF
                    val norm = ((botSeed % 1001) / 500f) - 1f
                    norm * botAimJitter
                }
                // Stand slightly to the right of the ball so hitting normal sends it back LEFT over the net.
                (predictedX + 42f + jitter).coerceIn(NET_X + 115f, RIGHT_WALL - 115f)
            } else {
                1420f
            }
        }

        val dx = botTargetX - bot.x
        val desiredVx = (dx * 4.2f).coerceIn(-botMaxSpeed, botMaxSpeed)
        val newVx = bot.vx + (desiredVx - bot.vx) * minOf(1f, dtSec * 8f)
        val newX = (bot.x + newVx * dtSec).coerceIn(NET_X + 100f, RIGHT_WALL - 100f)

        // Vertical jump physics for the bot when the ball is high and close.
        var newY = bot.y
        var newVy = bot.vy
        val onGround = newY >= FLOOR_Y - 1f
        if (onGround && ballComingRight && botJumpCooldownMs == 0L &&
            ball.x > NET_X + 35f && abs(ball.x - newX) < 120f && ball.y in 340f..590f && ball.vy > -100f
        ) {
            newVy = -720f
            botJumpCooldownMs = 820L
        }
        if (!onGround || newVy < 0f) {
            newVy += 1_900f * dtSec
            newY += newVy * dtSec
            if (newY >= FLOOR_Y) {
                newY = FLOOR_Y
                newVy = 0f
            }
        }

        val torso = bot.torsoHeight
        val hipY = newY - 235f
        val shY = hipY - torso

        // Extend striking hand physically toward the incoming ball when within realistic arm reach.
        val reachTargetX = if (ballComingRight && ball.x > NET_X + 10f && hypot(ball.x - newX, ball.y - shY) < 235f) {
            (ball.x + 24f).coerceIn(newX - 96f, newX + 96f)
        } else {
            newX - 64f
        }
        val reachTargetY = if (ballComingRight && ball.x > NET_X + 10f && hypot(ball.x - newX, ball.y - shY) < 235f) {
            (ball.y + 30f).coerceIn(shY - 125f, hipY + 55f)
        } else {
            shY - 25f
        }
        val handLerp = minOf(1f, dtSec * 10f)
        val reachX = bot.reachX + (reachTargetX - bot.reachX) * handLerp
        val reachY = bot.reachY + (reachTargetY - bot.reachY) * handLerp

        bot = bot.copy(
            active = true,
            x = newX,
            y = newY,
            vx = newVx,
            vy = newVy,
            reachX = reachX,
            reachY = reachY,
        )

        val lShoulder = Point(newX - 52f, shY)
        val rShoulder = Point(newX + 52f, shY)
        val leftHand = Point(reachX, reachY)
        val rightHand = Point(newX + 90f, shY + 28f)
        val leftFoot = Point(newX - 44f, newY - 18f)
        val rightFoot = Point(newX + 44f, newY - 18f)
        return MotionPose(
            left = Arm(lShoulder, leftHand),
            right = Arm(rShoulder, rightHand),
            hipCenter = Point(newX, hipY),
            torsoHeight = torso,
            leftLeg = Leg(Point(newX - 30f, hipY), Point(newX - 36f, hipY + 115f), leftFoot, leftFoot),
            rightLeg = Leg(Point(newX + 30f, hipY), Point(newX + 36f, hipY + 115f), rightFoot, rightFoot),
        )
    }

    private fun predictBallLandingX(targetY: Float): Float {
        var x = ball.x
        var y = ball.y
        var vx = ball.vx
        var vy = ball.vy
        val step = 0.04f
        repeat(45) {
            val speed = hypot(vx, vy)
            val drag = AIR_LIN_DRAG + AIR_QUAD_DRAG * speed
            vx -= vx * drag * step
            vy += (gravityPx - vy * drag) * step
            x += vx * step
            y += vy * step
            if (x - ball.radius < LEFT_WALL) {
                x = LEFT_WALL + ball.radius
                vx = abs(vx) * WALL_RESTITUTION
            } else if (x + ball.radius > RIGHT_WALL) {
                x = RIGHT_WALL - ball.radius
                vx = -abs(vx) * WALL_RESTITUTION
            }
            if (vy > 0f && y >= targetY) return x
        }
        return x
    }

    private fun buildColliders(
        poses: Map<Int, MotionPose>,
        botPose: MotionPose?,
        dtSec: Float,
    ): List<TrackedCollider> {
        val out = ArrayList<TrackedCollider>(10)

        fun addPose(slot: Int, side: VolleySide, pose: MotionPose, pad: Float, includeFeet: Boolean = true, includeOffHand: Boolean = true) {
            val keyBase = (slot + 1) * 10
            pose.left.hand?.let { addLimb(out, keyBase + 0, side, slot, VolleyHitPart.HAND, it, HAND_RADIUS + pad, dtSec) }
            if (includeOffHand) {
                pose.right.hand?.let { addLimb(out, keyBase + 1, side, slot, VolleyHitPart.HAND, it, HAND_RADIUS + pad, dtSec) }
            }
            val head = Point(pose.shoulderCenter.x, pose.shoulderCenter.y - pose.torsoHeight * 0.26f)
            addLimb(out, keyBase + 2, side, slot, VolleyHitPart.HEAD, head, HEAD_RADIUS + pad * 0.7f, dtSec)
            if (includeFeet) {
                pose.leftLeg?.let { it.foot ?: it.ankle }?.let {
                    addLimb(out, keyBase + 3, side, slot, VolleyHitPart.FOOT, it, FOOT_RADIUS + pad, dtSec)
                }
                pose.rightLeg?.let { it.foot ?: it.ankle }?.let {
                    addLimb(out, keyBase + 4, side, slot, VolleyHitPart.FOOT, it, FOOT_RADIUS + pad, dtSec)
                }
            }
        }

        if (twoPlayerMode) {
            poses[leftSlot]?.let { addPose(leftSlot, VolleySide.LEFT, it, reachPad) }
            poses[rightSlot]?.let { addPose(rightSlot, VolleySide.RIGHT, it, reachPad) }
        } else {
            poses[0]?.let { addPose(0, VolleySide.LEFT, it, reachPad) }
            botPose?.let { addPose(BOT_SLOT, VolleySide.RIGHT, it, -6f, includeFeet = false, includeOffHand = false) }
        }
        return out
    }

    private fun addLimb(
        out: MutableList<TrackedCollider>,
        key: Int,
        side: VolleySide,
        slot: Int,
        part: VolleyHitPart,
        pt: Point,
        radius: Float,
        dtSec: Float,
    ) {
        val prev = limbStates[key]
        val prevX: Float
        val prevY: Float
        val vx: Float
        val vy: Float
        if (prev != null && elapsedMs - prev.lastSeenMs <= 220L && dtSec > 0.0005f) {
            val jumpDist = hypot(pt.x - prev.x, pt.y - prev.y)
            val maxPlausibleStep = maxOf(MAX_LIMB_SPEED * dtSec * 1.6f, 260f)
            if (jumpDist <= maxPlausibleStep) {
                prevX = prev.x
                prevY = prev.y
                val rawVx = (pt.x - prev.x) / dtSec
                val rawVy = (pt.y - prev.y) / dtSec
                val rawSpeed = hypot(rawVx, rawVy)
                val clampScale = if (rawSpeed > MAX_LIMB_SPEED) MAX_LIMB_SPEED / rawSpeed else 1f
                vx = prev.vx * 0.35f + (rawVx * clampScale) * 0.65f
                vy = prev.vy * 0.35f + (rawVy * clampScale) * 0.65f
                prev.x = pt.x
                prev.y = pt.y
                prev.vx = vx
                prev.vy = vy
                prev.lastSeenMs = elapsedMs
            } else {
                // Reject single-frame tracking teleports so a glitched hand never sweeps across the court.
                prevX = pt.x
                prevY = pt.y
                vx = 0f
                vy = 0f
                prev.x = pt.x
                prev.y = pt.y
                prev.vx = 0f
                prev.vy = 0f
                prev.lastSeenMs = elapsedMs
            }
        } else {
            prevX = pt.x
            prevY = pt.y
            vx = 0f
            vy = 0f
            limbStates[key] = LimbState(pt.x, pt.y, 0f, 0f, elapsedMs)
        }
        out += TrackedCollider(key, side, slot, part, prevX, prevY, pt.x, pt.y, vx, vy, radius)
    }

    private fun stepPhysics(
        dtSec: Float,
        dtMs: Long,
        colliders: List<TrackedCollider>,
        t0: Float,
        t1: Float,
        gained: IntArray,
    ) {
        var bx = ball.x
        var by = ball.y
        var vx = ball.vx
        var vy = ball.vy
        var omegaDeg = ball.omegaDeg
        var spinDeg = ball.spinDeg

        // 1. Real aerodynamic forces: gravity + linear/quadratic air drag + Magnus spin curve.
        val speed = hypot(vx, vy)
        val drag = AIR_LIN_DRAG + AIR_QUAD_DRAG * speed
        val omegaRad = omegaDeg * (PI.toFloat() / 180f)
        val ax = -vx * drag - vy * omegaRad * MAGNUS_COEFF
        val ay = gravityPx - vy * drag + vx * omegaRad * MAGNUS_COEFF

        // Semi-implicit Euler integration (symplectic: stable energy conservation).
        vx += ax * dtSec
        vy += ay * dtSec
        bx += vx * dtSec
        by += vy * dtSec
        omegaDeg *= exp(-SPIN_DRAG * dtSec)
        spinDeg = (spinDeg + omegaDeg * dtSec) % 360f

        // 2. Side wall & ceiling elastic bounces.
        if (bx - ball.radius < LEFT_WALL) {
            bx = LEFT_WALL + ball.radius
            val impact = abs(vx)
            vx = impact * WALL_RESTITUTION
            omegaDeg = (omegaDeg * 0.8f - vy * 0.25f).coerceIn(-MAX_SPIN_DEG, MAX_SPIN_DEG)
            if (phase == VolleyPhase.RALLY && impact > 90f) {
                _events += VolleyEvent(VolleyEventType.WALL_BOUNCE, VolleySide.LEFT, x = LEFT_WALL, y = by, impactSpeed = impact)
            }
        } else if (bx + ball.radius > RIGHT_WALL) {
            bx = RIGHT_WALL - ball.radius
            val impact = abs(vx)
            vx = -impact * WALL_RESTITUTION
            omegaDeg = (omegaDeg * 0.8f + vy * 0.25f).coerceIn(-MAX_SPIN_DEG, MAX_SPIN_DEG)
            if (phase == VolleyPhase.RALLY && impact > 90f) {
                _events += VolleyEvent(VolleyEventType.WALL_BOUNCE, VolleySide.RIGHT, x = RIGHT_WALL, y = by, impactSpeed = impact)
            }
        }

        if (by - ball.radius < CEILING_Y) {
            by = CEILING_Y + ball.radius
            val impact = abs(vy)
            vy = impact * CEILING_RESTITUTION
            if (phase == VolleyPhase.RALLY && impact > 90f) {
                _events += VolleyEvent(VolleyEventType.WALL_BOUNCE, if (bx < NET_X) VolleySide.LEFT else VolleySide.RIGHT, x = bx, y = CEILING_Y, impactSpeed = impact)
            }
        }

        // 3. Real physical center volleyball net (rounded top tape + damped mesh wall).
        if (by < NET_TOP_Y) {
            val ndx = bx - NET_X
            val ndy = by - NET_TOP_Y
            val dist = hypot(ndx, ndy)
            val minDist = ball.radius + NET_HALF_W
            if (dist < minDist && dist > 1e-3f) {
                val nx = ndx / dist
                val ny = ndy / dist
                bx = NET_X + nx * minDist
                by = NET_TOP_Y + ny * minDist
                val vn = vx * nx + vy * ny
                if (vn < 0f) {
                    val impact = -vn
                    vx -= (1f + NET_TAPE_RESTITUTION) * vn * nx
                    vy -= (1f + NET_TAPE_RESTITUTION) * vn * ny
                    omegaDeg = (omegaDeg + (vx * ny - vy * nx) * 0.22f).coerceIn(-MAX_SPIN_DEG, MAX_SPIN_DEG)
                    netShake = maxOf(netShake, (impact / 520f).coerceIn(0.35f, 1f))
                    if (phase == VolleyPhase.RALLY) {
                        _events += VolleyEvent(VolleyEventType.NET_HIT, if (bx < NET_X) VolleySide.LEFT else VolleySide.RIGHT, x = NET_X, y = NET_TOP_Y, impactSpeed = impact)
                    }
                }
            }
        } else if (abs(bx - NET_X) < ball.radius + NET_HALF_W) {
            val onLeft = bx < NET_X || (bx == NET_X && vx >= 0f)
            val impact = abs(vx)
            if (onLeft) {
                bx = NET_X - (ball.radius + NET_HALF_W)
                if (vx > 0f) vx = -vx * NET_MESH_RESTITUTION
            } else {
                bx = NET_X + (ball.radius + NET_HALF_W)
                if (vx < 0f) vx = -vx * NET_MESH_RESTITUTION
            }
            vy *= 0.84f
            if (impact > 40f) {
                netShake = maxOf(netShake, (impact / 500f).coerceIn(0.3f, 0.95f))
                if (phase == VolleyPhase.RALLY) {
                    _events += VolleyEvent(VolleyEventType.NET_HIT, if (onLeft) VolleySide.LEFT else VolleySide.RIGHT, x = NET_X, y = by, impactSpeed = impact)
                }
            }
        }

        ball = ball.copy(x = bx, y = by, vx = vx, vy = vy, spinDeg = spinDeg, omegaDeg = omegaDeg)

        // 4. Swept-sphere player limb collisions (only while rally is live).
        if (phase == VolleyPhase.RALLY) {
            resolveLimbCollisions(colliders, t0, t1)
        }

        // 5. Sand floor contact -> decides the point immediately and bounces naturally on the sand!
        if (ball.y + ball.radius >= FLOOR_Y) {
            val landedX = ball.x
            val floorY = FLOOR_Y - ball.radius
            val impact = abs(ball.vy)
            val bounceVy = if (impact > 110f) -impact * FLOOR_RESTITUTION else 0f
            val bounceVx = ball.vx * 0.72f
            ball = ball.copy(
                y = floorY,
                vx = bounceVx,
                vy = bounceVy,
                omegaDeg = (bounceVx / ball.radius) * (180f / PI.toFloat()) * 0.5f,
                squash = (impact / 850f).coerceIn(0.15f, 0.36f),
                squashAngleDeg = 90f,
                squashMs = 170L,
            )

            if (phase == VolleyPhase.RALLY) {
                val landedSide = if (landedX < NET_X) VolleySide.LEFT else VolleySide.RIGHT
                val winnerSide = landedSide.other
                if (winnerSide == VolleySide.LEFT) leftScore++ else rightScore++

                val winnerSlot = humanSlotFor(winnerSide)
                val loserSlot = humanSlotFor(landedSide)
                if (winnerSlot != null && winnerSlot in gained.indices) {
                    gained[winnerSlot] += 1
                }
                if (loserSlot != null && loserSlot in mistakesBySlot.indices) {
                    mistakesBySlot[loserSlot]++
                } else {
                    botMistakes++
                }

                lastPointWinnerSide = winnerSide
                nextServeSide = landedSide
                val completedRally = rallyCount
                rallyCount = 0
                streak = 0
                phase = VolleyPhase.POINT_PAUSE
                servePauseMs = SERVE_PAUSE_MS
                _ripples += VolleyRippleFx(landedX, FLOOR_Y - 6f, 0xFFF59E0B.toInt(), 420L, 420L)
                _events += VolleyEvent(
                    type = VolleyEventType.POINT_SCORED,
                    side = winnerSide,
                    slot = winnerSlot ?: BOT_SLOT,
                    x = landedX,
                    y = FLOOR_Y - 12f,
                    points = 1,
                    rally = completedRally,
                    impactSpeed = impact,
                    scorerIsBot = winnerSlot == null,
                    loserIsBot = loserSlot == null,
                )
            }
        }
    }

    private fun resolveLimbCollisions(colliders: List<TrackedCollider>, t0: Float, t1: Float) {
        val bx = ball.x
        val by = ball.y
        var best: TrackedCollider? = null
        var bestCx = 0f
        var bestCy = 0f
        var bestDist = Float.MAX_VALUE

        for (c in colliders) {
            if ((limbCooldownMs[c.key] ?: 0L) > 0L) continue
            // Keep each player defending their own side (with slight reach right over the top of the net).
            if (c.side == VolleySide.LEFT && bx > NET_X + NET_REACH_ALLOWANCE) continue
            if (c.side == VolleySide.RIGHT && bx < NET_X - NET_REACH_ALLOWANCE) continue

            val sx0 = c.prevX + (c.x - c.prevX) * t0
            val sy0 = c.prevY + (c.y - c.prevY) * t0
            val sx1 = c.prevX + (c.x - c.prevX) * t1
            val sy1 = c.prevY + (c.y - c.prevY) * t1
            val (cx, cy) = closestPointOnSegment(sx0, sy0, sx1, sy1, bx, by)
            val d = hypot(bx - cx, by - cy)
            val minDist = ball.radius + c.radius
            if (d < minDist && d < bestDist) {
                bestDist = d
                best = c
                bestCx = cx
                bestCy = cy
            }
        }

        val hit = best ?: return
        val minDist = ball.radius + hit.radius
        var nx: Float
        var ny: Float
        if (bestDist > 1e-3f) {
            nx = (bx - bestCx) / bestDist
            ny = (by - bestCy) / bestDist
        } else {
            nx = if (hit.side == VolleySide.LEFT) 0.45f else -0.45f
            ny = -0.89f
        }

        // Separate penetration immediately so the ball never sticks inside a hand or foot.
        val sepX = (bestCx + nx * (minDist + 1.5f)).coerceIn(LEFT_WALL + ball.radius, RIGHT_WALL - ball.radius)
        val sepY = (bestCy + ny * (minDist + 1.5f)).coerceIn(CEILING_Y + ball.radius, FLOOR_Y - ball.radius - 2f)

        val restitution = when (hit.part) {
            VolleyHitPart.FOOT -> 0.96f
            VolleyHitPart.HAND -> 0.88f
            VolleyHitPart.HEAD -> 0.85f
        }

        // Relative velocity at impact: v_rel = v_ball - v_limb
        val rvx = ball.vx - hit.vx
        val rvy = ball.vy - hit.vy
        val rvn = rvx * nx + rvy * ny
        val limbVn = hit.vx * nx + hit.vy * ny

        // Elastic bounce off heavy moving limb (Newton's restitution + crisp natural platform pop).
        val reflectedOut = if (rvn < 0f) -rvn * restitution else 0f
        val minPop = when (hit.part) {
            VolleyHitPart.FOOT -> 520f
            VolleyHitPart.HAND -> 430f
            VolleyHitPart.HEAD -> 420f
        }
        val outNormalSpeed = maxOf(reflectedOut, minPop)
        val finalVn = limbVn + outNormalSpeed

        // Tangential component: blend ball tangential speed with limb brush speed & impart real spin.
        val tx = -ny
        val ty = nx
        val ballVt = ball.vx * tx + ball.vy * ty
        val limbVt = hit.vx * tx + hit.vy * ty
        val finalVt = ballVt * (1f - TANGENTIAL_FRICTION) + limbVt * TANGENTIAL_FRICTION

        var newVx = nx * finalVn + tx * finalVt
        var newVy = ny * finalVn + ty * finalVt

        // Real forearm-bump / instep-kick physics: hitting upward from underneath while below net height gives
        // enough upward loft to clear the net cleanly, while side hits / spikes obey pure contact angles.
        val belowNet = sepY > NET_TOP_Y - 50f
        if (belowNet && ny < -0.35f && newVy > -MIN_CLEAR_UP_VY) {
            newVy = -MIN_CLEAR_UP_VY
        }
        // Subtle directional assist only when a static flat-underneath bump has almost zero horizontal velocity,
        // so the rally naturally tends toward the net unless the player intentionally angles sideways.
        if (abs(newVx) < 75f && abs(hit.vx) < 90f && ny < -0.82f) {
            newVx += if (hit.side == VolleySide.LEFT) 140f else -140f
        }

        // Clamp total velocity to realistic physical max.
        val speed = hypot(newVx, newVy)
        if (speed > MAX_BALL_SPEED) {
            val scale = MAX_BALL_SPEED / speed
            newVx *= scale
            newVy *= scale
        }

        val relTangential = limbVt - ballVt
        val nextOmega = (ball.omegaDeg * 0.45f + relTangential * SPIN_TRANSFER_GAIN).coerceIn(-MAX_SPIN_DEG, MAX_SPIN_DEG)
        val impactSpeed = maxOf(-rvn, speed * 0.55f)
        val squashAmt = (impactSpeed / 1_100f).coerceIn(0.16f, 0.38f)
        val squashAngle = atan2(ny, nx) * (180f / PI.toFloat())

        val crossedFromOpponent = ball.lastHitSide != null && ball.lastHitSide != hit.side
        if (crossedFromOpponent) {
            rallyCount++
            bestRally = maxOf(bestRally, rallyCount)
            streak++
        } else if (ball.lastHitSide == null) {
            rallyCount = 1
            bestRally = maxOf(bestRally, 1)
        }
        volleysCount++

        ball = ball.copy(
            x = sepX,
            y = sepY,
            vx = newVx,
            vy = newVy,
            omegaDeg = nextOmega,
            squash = squashAmt,
            squashAngleDeg = squashAngle,
            squashMs = 180L,
            lastHitSide = hit.side,
            lastHitSlot = hit.slot,
            lastHitPart = hit.part,
        )
        limbCooldownMs[hit.key] = LIMB_COOLDOWN_MS

        val rippleColor = when (hit.part) {
            VolleyHitPart.FOOT -> 0xFF4ADE80.toInt()
            VolleyHitPart.HEAD -> 0xFFFACC15.toInt()
            VolleyHitPart.HAND -> if (hit.side == VolleySide.LEFT) 0xFF38BDF8.toInt() else 0xFFFB923C.toInt()
        }
        _ripples += VolleyRippleFx(sepX, sepY, rippleColor, 320L, 320L)
        _events += VolleyEvent(
            type = VolleyEventType.HIT,
            side = hit.side,
            slot = hit.slot,
            x = sepX,
            y = sepY,
            rally = rallyCount,
            streak = streak,
            hitPart = hit.part,
            impactSpeed = impactSpeed,
        )
        if (crossedFromOpponent && rallyCount in RALLY_MILESTONES) {
            _events += VolleyEvent(
                type = VolleyEventType.STREAK_MILESTONE,
                side = hit.side,
                slot = hit.slot,
                x = sepX,
                y = sepY,
                rally = rallyCount,
                streak = rallyCount,
            )
        }
    }

    private fun closestPointOnSegment(ax: Float, ay: Float, bx: Float, by: Float, px: Float, py: Float): Pair<Float, Float> {
        val abx = bx - ax
        val aby = by - ay
        val abLenSq = abx * abx + aby * aby
        if (abLenSq < 1e-4f) return ax to ay
        val t = (((px - ax) * abx + (py - ay) * aby) / abLenSq).coerceIn(0f, 1f)
        return (ax + abx * t) to (ay + aby * t)
    }

    private fun createServeBall(side: VolleySide, id: Int): VolleyBall {
        val startX = if (side == VolleySide.LEFT) 520f else 1400f
        return VolleyBall(
            id = id,
            x = startX,
            y = 430f,
            vx = 0f,
            vy = -240f,
            radius = BALL_RADIUS,
        )
    }

    internal companion object {
        const val LEFT_WALL = 72f
        const val RIGHT_WALL = 1848f
        const val CEILING_Y = 72f
        const val FLOOR_Y = 988f
        const val NET_X = GameSpace.WIDTH / 2f
        const val NET_TOP_Y = 600f
        const val NET_HALF_W = 14f
        const val BALL_RADIUS = 62f

        const val BOT_SLOT = -1
        private const val HAND_RADIUS = 44f
        private const val FOOT_RADIUS = 48f
        private const val HEAD_RADIUS = 52f
        private const val NET_REACH_ALLOWANCE = 70f

        private const val MAX_SUBSTEP_SEC = 1f / 120f
        private const val AIR_LIN_DRAG = 0.24f
        private const val AIR_QUAD_DRAG = 0.00038f
        private const val MAGNUS_COEFF = 0.028f
        private const val SPIN_DRAG = 0.55f
        private const val SPIN_TRANSFER_GAIN = 0.45f
        private const val MAX_SPIN_DEG = 540f

        private const val WALL_RESTITUTION = 0.78f
        private const val CEILING_RESTITUTION = 0.72f
        private const val NET_TAPE_RESTITUTION = 0.56f
        private const val NET_MESH_RESTITUTION = 0.44f
        private const val FLOOR_RESTITUTION = 0.52f
        private const val TANGENTIAL_FRICTION = 0.38f

        private const val MIN_CLEAR_UP_VY = 560f
        private const val MAX_LIMB_SPEED = 2_400f
        private const val MAX_BALL_SPEED = 1_550f
        private const val LIMB_COOLDOWN_MS = 135L
        private const val SERVE_PAUSE_MS = 1_100L
        private const val TRAIL_POINTS = 10
        val RALLY_MILESTONES = setOf(4, 8, 12, 20)
    }
}
