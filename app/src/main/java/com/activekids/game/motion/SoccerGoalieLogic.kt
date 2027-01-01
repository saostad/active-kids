package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sin

internal const val SOCCER_SAVE_START = 0.72f

internal enum class SoccerShotKind {
    STANDARD,
    CURVEBALL,
    LOB_CHIP,
    GOLDEN_POWER,
}

internal enum class SaveStyle {
    CLEAN_CATCH,
    PUNCH_CLEAR,
    DIVE_SAVE,
    KICK_SAVE,
}

internal enum class SoccerEventType {
    SHOT_KICKED,
    SAVED,
    GOLDEN_SAVE,
    GOAL_CONCEDED,
    GOLDEN_GLOVE_ACTIVATED,
    HEART_RECOVERED,
    STREAK_MILESTONE,
}

internal data class SoccerShot(
    val id: Int,
    val startX: Float,
    val startY: Float,
    val targetX: Float,
    val targetY: Float,
    val curveX: Float,
    val progress: Float,
    val travelMs: Float,
    val isGolden: Boolean,
    val kind: SoccerShotKind = if (isGolden) SoccerShotKind.GOLDEN_POWER else SoccerShotKind.STANDARD,
    val windupMs: Long = 0L,
    val windupTotalMs: Long = 440L,
    val loftPx: Float = 85f,
    val spinDeg: Float = 0f,
    val spinDegPerSec: Float = 360f,
    val skips: Boolean = false,
) {
    val inFlight: Boolean get() = windupMs <= 0L

    val windupFraction: Float
        get() = if (windupTotalMs <= 0L) 1f else (1f - windupMs.toFloat() / windupTotalMs).coerceIn(0f, 1f)

    fun pointAtProgress(prog: Float): Point {
        val p = prog.coerceIn(0f, 1.2f)
        val arc = sin(p * PI).toFloat()
        val x = startX + (targetX - startX) * p + curveX * arc
        // A low cross hits the grass before the save window. The rebound loses energy.
        val y = if (skips) {
            val ground = startY + (GROUND_LINE_Y - startY) * p
            val high = GROUND_LINE_Y - targetY
            val strike = ground - radiusAt(p)
            val bounce = bounceAt
            if (p < bounce) {
                val t = p / bounce
                strike + (1 - t) * radiusAt(0f) - 4 * loftPx * t * (1 - t)
            } else {
                val t = (p - bounce) / (1 - bounce)
                strike - (high - radiusAt(1f)) * t * (2 - t)
            }
        } else startY + (targetY - startY) * p - loftPx * arc
        return Point(x, y)
    }

    val bounceAt get() = SOCCER_SAVE_START / 2f
    fun currentPoint(): Point = if (!inFlight) Point(startX, startY) else pointAtProgress(progress)

    fun radiusAt(p: Float): Float = 17f + 56f * p.coerceIn(0f, 1f).pow(1.65f)

    fun shadowPoint(): Point {
        val p = if (!inFlight) 0f else progress.coerceIn(0f, 1.05f)
        val pt = currentPoint()
        val groundY = startY + (GROUND_LINE_Y - startY) * p
        return Point(pt.x, groundY)
    }

    private companion object {
        const val GROUND_LINE_Y = 935f
    }
}

internal data class DeflectedBall(
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val radius: Float,
    val isGolden: Boolean,
    val lifeMs: Long = 720L,
    val angleDeg: Float = 0f,
    val spinDegPerSec: Float = 540f,
    val gravity: Float = 620f,
)

internal data class SaveBurstFx(
    val x: Float,
    val y: Float,
    val color: Int,
    val style: SaveStyle,
    val lifeMs: Long = 380L,
    val maxLifeMs: Long = 380L,
)

internal data class NetRippleFx(
    val x: Float,
    val y: Float,
    val lifeMs: Long = 520L,
    val maxLifeMs: Long = 520L,
)

internal data class SoccerEvent(
    val type: SoccerEventType,
    val slot: Int = 0,
    val x: Float = 960f,
    val y: Float = 540f,
    val points: Int = 0,
    val streak: Int = 0,
    val saveStyle: SaveStyle? = null,
)

/**
 * Pure penalty-shootout physics & goalkeeper save logic for Soccer Goalie (1–2 Players Co-op):
 * striker winds up at the penalty spot before launching curved free-kicks, high lob chips,
 * and golden power blasts toward the net. Players catch, punch-clear, dive-save, or kick-save
 * to charge up Golden Glove mode.
 */
internal class SoccerGoalieLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
    private val heartRecoveryMs: Long = AppSettings().heartRecoveryMs,
    private val crosses: Boolean = false,
) {
    private val baseTravelMs: Float = when (difficulty) {
        GameDifficulty.EASY -> 2_750f
        GameDifficulty.MEDIUM -> 2_250f
        GameDifficulty.HARD -> 1_800f
    }
    private val spawnIntervalMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 2_200L
        GameDifficulty.MEDIUM -> 1_850L
        GameDifficulty.HARD -> 1_450L
    }
    private val windupDurationMs: Long = when (difficulty) {
        GameDifficulty.EASY -> 560L
        GameDifficulty.MEDIUM -> 420L
        GameDifficulty.HARD -> 340L
    }
    private val saveRadiusPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 134f
        GameDifficulty.MEDIUM -> 112f
        GameDifficulty.HARD -> 90f
    }

    private val _shots = mutableListOf<SoccerShot>()
    private val _deflected = mutableListOf<DeflectedBall>()
    private val _saveBursts = mutableListOf<SaveBurstFx>()
    private val _netRipples = mutableListOf<NetRippleFx>()
    private val _events = mutableListOf<SoccerEvent>()
    private val previous = arrayOfNulls<MotionPose>(2)

    private var nextId = 1
    private var spawnTimerMs = 0L
    private var cleanForHeal = 0
    private var protectedUntilMs = 0L
    var heartsAtRisk = true
    var canRecover = false

    var elapsedMs = 0L
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var savesCount = 0
        private set
    var keeperCharge = 0
        private set
    var goldenGloveMs = 0L
        private set
    var netFlashMs = 0L
        private set

    val isGoldenGloveActive: Boolean get() = goldenGloveMs > 0L

    val shots: List<SoccerShot> get() = _shots
    val deflected: List<DeflectedBall> get() = _deflected
    val saveBursts: List<SaveBurstFx> get() = _saveBursts
    val netRipples: List<NetRippleFx> get() = _netRipples
    val events: List<SoccerEvent> get() = _events

    fun nextIncomingShot(): SoccerShot? =
        _shots.filter { it.inFlight }.maxByOrNull { it.progress } ?: _shots.maxByOrNull { it.windupFraction }

    fun activeStrikerShot(): SoccerShot? =
        _shots.firstOrNull { !it.inFlight } ?: _shots.firstOrNull { it.inFlight && it.progress < 0.25f }

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 2)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (netFlashMs > 0L) netFlashMs = (netFlashMs - clampedDt).coerceAtLeast(0L)
        if (clampedDt == 0L) return gained

        if (goldenGloveMs > 0L) {
            goldenGloveMs = (goldenGloveMs - clampedDt).coerceAtLeast(0L)
            keeperCharge = if (goldenGloveMs > 0L) {
                ((goldenGloveMs * 100L) / GOLDEN_GLOVE_DURATION_MS).toInt().coerceIn(0, 100)
            } else {
                0
            }
        }

        val dtSec = clampedDt / 1000f
        decayVisualFx(clampedDt, dtSec)

        if (_shots.isEmpty() && nextId == 1) {
            spawnShot()
        }

        spawnTimerMs += clampedDt
        if (spawnTimerMs >= spawnIntervalMs) {
            val earlyInFlight = poses.size <= 1 && _shots.any { !it.inFlight || it.progress < 0.45f }
            if (!earlyInFlight && _shots.size < MAX_SHOTS) {
                spawnTimerMs -= spawnIntervalMs
                spawnShot()
            } else {
                spawnTimerMs = spawnIntervalMs
            }
        }

        val effectiveRadius = if (isGoldenGloveActive) saveRadiusPx * 1.28f else saveRadiusPx
        val it = _shots.listIterator()
        while (it.hasNext()) {
            val s = it.next()
            if (!s.inFlight) {
                val remWindup = s.windupMs - clampedDt
                if (remWindup > 0L) {
                    it.set(s.copy(windupMs = remWindup))
                    continue
                }
                val flightDt = (-remWindup).toFloat()
                _events += SoccerEvent(SoccerEventType.SHOT_KICKED, x = s.startX, y = s.startY)
                val nextProg = (flightDt / s.travelMs).coerceAtLeast(0f)
                val kicked = s.copy(
                    windupMs = 0L,
                    progress = nextProg,
                    spinDeg = (s.spinDeg + s.spinDegPerSec * (flightDt / 1000f)) % 360f,
                )
                it.set(kicked)
                continue
            }

            val nextProg = s.progress + clampedDt / s.travelMs
            val updated = s.copy(
                progress = nextProg,
                spinDeg = (s.spinDeg + s.spinDegPerSec * dtSec) % 360f,
            )
            val saveMatch = if (nextProg >= SOCCER_SAVE_START && s.progress <= SAVE_END) {
                firstSave(s, updated, poses, effectiveRadius, dtSec)
            } else null

            if (saveMatch != null) {
                val (savedBySlot, style, at, dx) = saveMatch
                val impact = s.progress + (nextProg - s.progress) * at
                val ballPt = s.pointAtProgress(impact)
                it.remove()
                streak++
                bestStreak = maxOf(bestStreak, streak)
                savesCount++
                val isCorner = abs(updated.targetX - 960f) >= 420f
                val base = if (updated.isGolden) 4 else 2
                val cornerBonus = if (isCorner) 1 else 0
                val streakBonus = if (streak >= 4) 1 else 0
                val punchBonus = if (style == SaveStyle.PUNCH_CLEAR) 1 else 0
                val goldenGloveBonus = if (isGoldenGloveActive) 1 else 0
                val pts = base + cornerBonus + streakBonus + punchBonus + goldenGloveBonus
                gained[savedBySlot] += pts

                val burstColor = when {
                    updated.isGolden || isGoldenGloveActive -> 0xFFFACC15.toInt()
                    style == SaveStyle.PUNCH_CLEAR -> 0xFF38BDF8.toInt()
                    else -> 0xFF4ADE80.toInt()
                }
                if (_saveBursts.size >= MAX_BURSTS) _saveBursts.removeAt(0)
                _saveBursts += SaveBurstFx(ballPt.x, ballPt.y, burstColor, style)

                if (!isGoldenGloveActive) {
                    val chargeGain = when {
                        updated.isGolden -> 30
                        style == SaveStyle.DIVE_SAVE || style == SaveStyle.PUNCH_CLEAR -> 26
                        else -> 20
                    }
                    keeperCharge = (keeperCharge + chargeGain).coerceAtMost(100)
                    if (keeperCharge >= 100) {
                        goldenGloveMs = GOLDEN_GLOVE_DURATION_MS
                        _events += SoccerEvent(SoccerEventType.GOLDEN_GLOVE_ACTIVATED, savedBySlot, ballPt.x, ballPt.y)
                    }
                }

                _events += SoccerEvent(
                    type = if (updated.isGolden) SoccerEventType.GOLDEN_SAVE else SoccerEventType.SAVED,
                    slot = savedBySlot,
                    x = ballPt.x,
                    y = ballPt.y,
                    points = pts,
                    streak = streak,
                    saveStyle = style,
                )
                if (streak in MILESTONE_STREAKS) {
                    _events += SoccerEvent(SoccerEventType.STREAK_MILESTONE, savedBySlot, ballPt.x, ballPt.y, streak = streak)
                }
                cleanForHeal++
                if (canRecover && cleanForHeal >= HEAL_SAVES && collisions > 0) {
                    collisions--
                    cleanForHeal = 0
                    _events += SoccerEvent(SoccerEventType.HEART_RECOVERED, savedBySlot, ballPt.x, ballPt.y)
                }
                if (style != SaveStyle.CLEAN_CATCH) {
                    val kickDir = if (style == SaveStyle.PUNCH_CLEAR && dx != 0f) kotlin.math.sign(dx)
                        else if (ballPt.x >= 960f) 1f else -1f
                    val deflectSpeed = if (style == SaveStyle.PUNCH_CLEAR || style == SaveStyle.KICK_SAVE) 620f else 430f
                    _deflected += DeflectedBall(
                        x = ballPt.x,
                        y = ballPt.y,
                        vx = kickDir * deflectSpeed,
                        vy = if (style == SaveStyle.KICK_SAVE) -640f else -460f,
                        radius = s.radiusAt(impact),
                        isGolden = updated.isGolden,
                        spinDegPerSec = kickDir * 680f,
                    )
                }
            } else if (nextProg > SAVE_END) {
                it.remove()
                streak = 0
                cleanForHeal = 0
                netFlashMs = 440L
                if (_netRipples.size >= MAX_RIPPLES) _netRipples.removeAt(0)
                _netRipples += NetRippleFx(s.targetX, s.targetY)
                if (elapsedMs >= protectedUntilMs) {
                    if (heartsAtRisk) {
                        collisions++
                        protectedUntilMs = elapsedMs + heartRecoveryMs
                    }
                    _events += SoccerEvent(SoccerEventType.GOAL_CONCEDED, 0, s.targetX, s.targetY)
                }
            } else {
                it.set(updated)
            }
        }

        for (slot in 0 until count) previous[slot] = poses[slot]
        return gained
    }

    private data class Save(val slot: Int, val style: SaveStyle, val at: Float, val dx: Float)

    /** Clip both trajectories to the playable part of the shot before comparing keepers. */
    private fun firstSave(
        shot: SoccerShot, next: SoccerShot, poses: Map<Int, MotionPose>, radius: Float, dtSec: Float,
    ): Save? {
        val delta = next.progress - shot.progress
        val from = ((SOCCER_SAVE_START - shot.progress) / delta).coerceIn(0f, 1f)
        val to = ((SAVE_END - shot.progress) / delta).coerceIn(from, 1f)
        val a = shot.pointAtProgress(maxOf(SOCCER_SAVE_START, shot.progress))
        val b = shot.pointAtProgress(minOf(SAVE_END, next.progress))
        var first: Save? = null
        for (slot in previous.indices) {
            if (slot >= playerCount) break
            val pose = poses[slot] ?: continue
            val old = previous[slot]
            fun consider(point: Point?, last: Point?, glove: Boolean = false, foot: Boolean = false) {
                if (point == null) return
                // A lost limb or tracker discontinuity cannot sweep across the screen.
                val start = last?.takeIf { it.distanceTo(point) <= GameSpace.HEIGHT / 3f }
                val dx = if (start == null) 0f else point.x - start.x
                val dy = if (start == null) 0f else point.y - start.y
                val t = if (start == null) {
                    if (to < 1f || point.distanceTo(b) > radius) return
                    1f
                } else {
                    val hit = firstDiscContact(
                        start.x + dx * from - a.x, start.y + dy * from - a.y,
                        start.x + dx * to - b.x, start.y + dy * to - b.y, radius,
                    ) ?: return
                    from + hit * (to - from)
                }
                if (t >= (first?.at ?: Float.POSITIVE_INFINITY)) return
                val seconds = pose.sampleIntervalMs?.takeIf { it > 0 }?.let { it / 1000f } ?: dtSec
                val style = when {
                    foot -> SaveStyle.KICK_SAVE
                    glove && start != null && point.distanceTo(start) >= PUNCH_CLEAR_SPEED_PX_SEC * seconds ->
                        SaveStyle.PUNCH_CLEAR
                    abs(shot.pointAtProgress(shot.progress + delta * t).x - 960f) >= 420f -> SaveStyle.DIVE_SAVE
                    else -> SaveStyle.CLEAN_CATCH
                }
                first = Save(slot, style, t, dx)
            }
            consider(pose.left.hand, old?.left?.hand, glove = true)
            consider(pose.right.hand, old?.right?.hand, glove = true)
            consider(pose.leftLeg?.foot, old?.leftLeg?.foot, foot = true)
            consider(pose.rightLeg?.foot, old?.rightLeg?.foot, foot = true)
            consider(pose.left.elbow, old?.left?.elbow)
            consider(pose.right.elbow, old?.right?.elbow)
            consider(pose.left.shoulder, old?.left?.shoulder)
            consider(pose.right.shoulder, old?.right?.shoulder)
            consider(pose.shoulderCenter, old?.shoulderCenter)
            consider(pose.hipCenter, old?.hipCenter)
        }
        return first
    }

    private fun decayVisualFx(clampedDt: Long, dtSec: Float) {
        val defIt = _deflected.listIterator()
        while (defIt.hasNext()) {
            val d = defIt.next()
            val rem = d.lifeMs - clampedDt
            if (rem <= 0L) {
                defIt.remove()
            } else {
                val nvy = d.vy + d.gravity * dtSec
                defIt.set(
                    d.copy(
                        x = d.x + d.vx * dtSec,
                        y = d.y + (d.vy + nvy) * .5f * dtSec,
                        vy = nvy,
                        radius = (d.radius * (1f - dtSec * 0.42f)).coerceAtLeast(18f),
                        angleDeg = (d.angleDeg + d.spinDegPerSec * dtSec) % 360f,
                        lifeMs = rem,
                    ),
                )
            }
        }

        val burstIt = _saveBursts.listIterator()
        while (burstIt.hasNext()) {
            val b = burstIt.next()
            val rem = b.lifeMs - clampedDt
            if (rem <= 0L) burstIt.remove() else burstIt.set(b.copy(lifeMs = rem))
        }

        val ripIt = _netRipples.listIterator()
        while (ripIt.hasNext()) {
            val r = ripIt.next()
            val rem = r.lifeMs - clampedDt
            if (rem <= 0L) ripIt.remove() else ripIt.set(r.copy(lifeMs = rem))
        }
    }

    private fun spawnShot() {
        val idx = nextId++
        val phase = idx * 1.37
        val isGolden = idx % 5 == 0
        val kind = when {
            isGolden -> SoccerShotKind.GOLDEN_POWER
            idx % 4 == 0 -> SoccerShotKind.LOB_CHIP
            idx % 3 == 0 -> SoccerShotKind.CURVEBALL
            else -> SoccerShotKind.STANDARD
        }
        val targetX = (960f + sin(phase).toFloat() * 590f).coerceIn(320f, 1600f)
        val skips = crosses && kind == SoccerShotKind.STANDARD
        val targetY = if (skips) 840f else if (kind == SoccerShotKind.LOB_CHIP) {
            (250f + abs(sin(phase * 0.85)).toFloat() * 170f).coerceIn(250f, 420f)
        } else {
            (290f + abs(sin(phase * 0.85)).toFloat() * 510f).coerceIn(270f, 840f)
        }
        val curveX = when (kind) {
            SoccerShotKind.CURVEBALL -> (if (idx % 2 == 0) 1f else -1f) * 215f
            SoccerShotKind.LOB_CHIP -> sin(phase * 1.9).toFloat() * 65f
            else -> sin(phase * 2.1).toFloat() * 115f
        }
        val loftPx = when (kind) {
            SoccerShotKind.LOB_CHIP -> 185f
            SoccerShotKind.CURVEBALL -> 100f
            SoccerShotKind.GOLDEN_POWER -> 75f
            SoccerShotKind.STANDARD -> 85f
        }
        val spin = if (curveX >= 0f) 420f else -420f
        _shots += SoccerShot(
            id = idx,
            startX = if (crosses) (if (targetX < 960f) 1550f else 370f) else 960f + sin(phase * 0.6).toFloat() * 45f,
            skips = skips,
            startY = 710f,
            targetX = targetX,
            targetY = targetY,
            curveX = curveX,
            progress = 0f,
            travelMs = if (isGolden) baseTravelMs * 0.90f else baseTravelMs,
            isGolden = isGolden,
            kind = kind,
            windupMs = windupDurationMs,
            windupTotalMs = windupDurationMs,
            loftPx = loftPx,
            spinDegPerSec = spin,
        )
    }

    private companion object {
        const val SAVE_END = 1.03f
        const val MAX_SHOTS = 3
        const val MAX_BURSTS = 8
        const val MAX_RIPPLES = 4
        const val HEAL_SAVES = 5
        const val PUNCH_CLEAR_SPEED_PX_SEC = 1_050f
        const val GOLDEN_GLOVE_DURATION_MS = 6_000L
        val MILESTONE_STREAKS = setOf(4, 8, 12, 20)
    }
}
