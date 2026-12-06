package com.activekids.game.motion

import com.activekids.game.GameSpace
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt

internal enum class VolleyBallKind { BALLOON, BEACH_VOLLEY, RAINBOW_PARTY }

internal enum class VolleyHitPart { HAND, HEAD, FOOT }

internal enum class VolleyEventType {
    BOUNCED,
    COOP_RALLY,
    HOOP_BONUS,
    FLOOR_POP,
    HEART_RECOVERED,
    STREAK_MILESTONE,
    PARTY_FEVER_STARTED,
}

internal data class VolleyBalloon(
    val id: Int,
    val x: Float,
    val y: Float,
    val vx: Float,
    val vy: Float,
    val radius: Float,
    val color: Int,
    val isRainbow: Boolean,
    val volleyGravity: Float = 0f,
    val contactY: Float = 0f,
    val lastHitSlot: Int = -1,
    val rallyCount: Int = 0,
    val cooldownMs: Long = 0L,
    val hoopAwardedCooldownMs: Long = 0L,
    val kind: VolleyBallKind = VolleyBallKind.BALLOON,
    val spinDeg: Float = 0f,
    val squashMs: Long = 0L,
    val ribbonPhase: Float = 0f,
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
    val slot: Int = 0,
    val x: Float = 960f,
    val y: Float = 540f,
    val points: Int = 0,
    val rally: Int = 0,
    val streak: Int = 0,
    val hitPart: VolleyHitPart = VolleyHitPart.HAND,
)

/**
 * Pure physics game logic for Balloon Volley / Keepy-Uppy (1–2 Players):
 * keep floaty party balloons, spinning beach volleyballs & rainbow confetti orbs airborne with
 * hands, feet, or head; earn Sky Hoop +3s (1P) or Cross-Net Co-op Rallies (2P) and trigger
 * floaty Party Fever at 100% charge!
 */
internal class BalloonVolleyLogic(
    private val playerCount: Int = 1,
    difficulty: GameDifficulty = GameDifficulty.MEDIUM,
    settings: AppSettings = AppSettings(),
) {
    private val secondsToApex = settings.volleyAirTimeSeconds / 2f
    private val topMargin = settings.volleyTopMarginPercent / 100f * GameSpace.HEIGHT
    private val gravityPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 340f
        GameDifficulty.MEDIUM -> 400f
        GameDifficulty.HARD -> 470f
    }
    private val hitReachPx: Float = when (difficulty) {
        GameDifficulty.EASY -> 82f
        GameDifficulty.MEDIUM -> 68f
        GameDifficulty.HARD -> 54f
    }
    private val targetCountBase: Int = when (difficulty) {
        GameDifficulty.EASY -> 1
        GameDifficulty.MEDIUM -> 2
        GameDifficulty.HARD -> 2
    }

    private val _balloons = mutableListOf<VolleyBalloon>()
    private val _events = mutableListOf<VolleyEvent>()
    private val _ripples = mutableListOf<VolleyRippleFx>()
    private var nextId = 1
    private var cleanForHeal = 0
    private var floorPopGraceMs = 0L

    var elapsedMs = 0L
        private set
    var hoopX = 960f
        private set
    val hoopY = 395f
    val hoopRadius = 118f
    var partyCharge = 0
        private set
    var partyFeverMs = 0L
        private set
    val isPartyFeverActive: Boolean get() = partyFeverMs > 0L
    var hoopFlashMs = 0L
        private set
    var netRallyFlashMs = 0L
        private set
    var collisions = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set
    var volleysCount = 0
        private set

    val balloons: List<VolleyBalloon> get() = _balloons
    val events: List<VolleyEvent> get() = _events
    val ripples: List<VolleyRippleFx> get() = _ripples

    fun advance(dtMs: Long, poses: Map<Int, MotionPose>): IntArray {
        _events.clear()
        val count = playerCount.coerceIn(1, 2)
        val gained = IntArray(count)
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (hoopFlashMs > 0L) hoopFlashMs = (hoopFlashMs - clampedDt).coerceAtLeast(0L)
        if (netRallyFlashMs > 0L) netRallyFlashMs = (netRallyFlashMs - clampedDt).coerceAtLeast(0L)
        if (floorPopGraceMs > 0L) floorPopGraceMs = (floorPopGraceMs - clampedDt).coerceAtLeast(0L)
        if (partyFeverMs > 0L) {
            partyFeverMs = (partyFeverMs - clampedDt).coerceAtLeast(0L)
            partyCharge = if (partyFeverMs > 0L) {
                ((partyFeverMs / PARTY_FEVER_DURATION_MS.toFloat()) * 100f).toInt().coerceIn(0, 100)
            } else {
                0
            }
        }
        tickRipples(clampedDt)
        if (clampedDt == 0L) return gained

        val dtSec = (clampedDt / 1000f).coerceIn(0.008f, 0.15f)
        val effectiveGravity = if (isPartyFeverActive) gravityPx * 0.78f else gravityPx
        hoopX = 960f + sin(elapsedMs / 1_450.0).toFloat() * 440f

        val maxDesired = if (elapsedMs > 22_000L) minOf(3, targetCountBase + 1) else targetCountBase
        if (_balloons.size < maxDesired) {
            spawnBalloon()
        }

        val it = _balloons.listIterator()
        while (it.hasNext()) {
            var b = it.next()
            val cd = (b.cooldownMs - clampedDt).coerceAtLeast(0L)
            val hcd = (b.hoopAwardedCooldownMs - clampedDt).coerceAtLeast(0L)
            val squash = (b.squashMs - clampedDt).coerceAtLeast(0L)

            var vx = b.vx
            val inVolley = b.volleyGravity > 0f && (b.vy < 0f || b.y < b.contactY)
            val gravity = if (inVolley) b.volleyGravity else effectiveGravity
            val vy = b.vy + gravity * dtSec
            var nx = b.x + vx * dtSec
            val ny = b.y + (b.vy + vy) * 0.5f * dtSec
            val nextSpin = (b.spinDeg + vx * dtSec * 0.42f) % 360f
            val nextRibbon = b.ribbonPhase + dtSec * 5.5f

            if (nx < 120f + b.radius) {
                nx = 120f + b.radius
                vx = abs(vx).coerceAtLeast(110f)
            } else if (nx > 1800f - b.radius) {
                nx = 1800f - b.radius
                vx = -abs(vx).coerceAtLeast(110f)
            }

            if (ny >= 1030f) {
                it.remove()
                _ripples += VolleyRippleFx(nx, 1005f, 0xFFFB7185.toInt(), 380L, 380L)
                if (floorPopGraceMs == 0L) {
                    collisions++
                    streak = 0
                    cleanForHeal = 0
                    floorPopGraceMs = 800L
                    _events += VolleyEvent(VolleyEventType.FLOOR_POP, 0, nx, 1000f)
                }
                continue
            }

            b = b.copy(
                x = nx,
                y = ny,
                vx = vx,
                vy = vy,
                cooldownMs = cd,
                hoopAwardedCooldownMs = hcd,
                spinDeg = nextSpin,
                squashMs = squash,
                ribbonPhase = nextRibbon,
            )

            // Solo sky bonus hoop check
            if (count == 1 && b.hoopAwardedCooldownMs == 0L && hypot(b.x - hoopX, b.y - hoopY) <= hoopRadius) {
                val feverBonus = if (isPartyFeverActive) 1 else 0
                val hPts = 3 + feverBonus
                gained[0] += hPts
                b = b.copy(hoopAwardedCooldownMs = 2_400L)
                hoopFlashMs = 460L
                _ripples += VolleyRippleFx(hoopX, hoopY, 0xFFFACC15.toInt(), 460L, 460L)
                _events += VolleyEvent(VolleyEventType.HOOP_BONUS, 0, b.x, b.y, points = hPts)
                addPartyCharge(26, 0, b.x, b.y)
            }

            // Player bounce check (hands, head, feet)
            if (b.cooldownMs == 0L) {
                for (slot in 0 until count) {
                    if (slot == b.lastHitSlot && b.vy < 0f) continue
                    val pose = poses[slot] ?: continue
                    val headPt = Point(pose.shoulderCenter.x, pose.shoulderCenter.y - pose.torsoHeight * 0.25f)
                    val reach = b.radius + hitReachPx
                    val hitPart = when {
                        pose.handPoints().any { pt -> hypot(pt.x - b.x, pt.y - b.y) <= reach } -> VolleyHitPart.HAND
                        hypot(headPt.x - b.x, headPt.y - b.y) <= reach -> VolleyHitPart.HEAD
                        pose.footPoints().any { pt -> hypot(pt.x - b.x, pt.y - b.y) <= reach } -> VolleyHitPart.FOOT
                        else -> null
                    }
                    if (hitPart != null) {
                        val isCoopRally = count >= 2 && b.lastHitSlot != -1 && b.lastHitSlot != slot
                        val nextRally = if (isCoopRally) b.rallyCount + 1 else b.rallyCount.coerceAtLeast(1)
                        val crossVx = when {
                            count >= 2 && pose.hipCenter.x < 920f -> 310f
                            count >= 2 && pose.hipCenter.x > 1000f -> -310f
                            count >= 2 && slot == 0 -> 290f
                            count >= 2 && slot == 1 -> -290f
                            else -> ((b.x - pose.hipCenter.x) * 1.4f + sin(elapsedMs / 300.0).toFloat() * 90f).coerceIn(-340f, 340f)
                        }
                        // Choose a parabola that reaches the top of the court at zero vertical speed.
                        // Reserve room for the widest glow, including on rainbow balloons.
                        val rise = (b.y - topMargin - b.radius * 1.45f).coerceAtLeast(0f)
                        val ascent = secondsToApex * sqrt(gravityPx / effectiveGravity)
                        b = b.copy(
                            vx = crossVx,
                            vy = -2f * rise / ascent,
                            volleyGravity = 2f * rise / (ascent * ascent),
                            contactY = b.y,
                            lastHitSlot = slot,
                            rallyCount = nextRally,
                            cooldownMs = 360L,
                            squashMs = 200L,
                        )
                        streak++
                        bestStreak = maxOf(bestStreak, streak)
                        volleysCount++
                        val base = when (b.kind) {
                            VolleyBallKind.RAINBOW_PARTY -> 3
                            VolleyBallKind.BEACH_VOLLEY -> 2
                            VolleyBallKind.BALLOON -> 1
                        }
                        val coopBonus = if (isCoopRally) 2 else 0
                        val trickBonus = if (hitPart != VolleyHitPart.HAND) 1 else 0
                        val feverBonus = if (isPartyFeverActive) 1 else 0
                        val pts = base + coopBonus + trickBonus + feverBonus
                        gained[slot] += pts
                        if (isCoopRally) netRallyFlashMs = 380L
                        _ripples += VolleyRippleFx(
                            b.x,
                            b.y,
                            if (isCoopRally) 0xFFFACC15.toInt() else b.color,
                            360L,
                            360L,
                        )
                        _events += VolleyEvent(
                            type = if (isCoopRally) VolleyEventType.COOP_RALLY else VolleyEventType.BOUNCED,
                            slot = slot,
                            x = b.x,
                            y = b.y,
                            points = pts,
                            rally = nextRally,
                            streak = streak,
                            hitPart = hitPart,
                        )
                        addPartyCharge(if (isCoopRally || trickBonus > 0) 16 else 10, slot, b.x, b.y)
                        if (streak in MILESTONE_STREAKS) {
                            _events += VolleyEvent(VolleyEventType.STREAK_MILESTONE, slot, b.x, b.y, streak = streak)
                        }
                        cleanForHeal++
                        if (cleanForHeal >= HEAL_VOLLEYS && collisions > 0) {
                            collisions--
                            cleanForHeal = 0
                            _events += VolleyEvent(VolleyEventType.HEART_RECOVERED, slot, b.x, b.y)
                        }
                        break
                    }
                }
            }
            it.set(b)
        }
        return gained
    }

    private fun addPartyCharge(delta: Int, slot: Int, x: Float, y: Float) {
        if (isPartyFeverActive) return
        partyCharge = (partyCharge + delta).coerceAtMost(100)
        if (partyCharge >= 100) {
            partyFeverMs = PARTY_FEVER_DURATION_MS
            _events += VolleyEvent(VolleyEventType.PARTY_FEVER_STARTED, slot, x, y)
        }
    }

    private fun tickRipples(dtMs: Long) {
        if (dtMs <= 0L) return
        val it = _ripples.listIterator()
        while (it.hasNext()) {
            val r = it.next()
            val rem = r.lifeMs - dtMs
            if (rem <= 0L) it.remove() else it.set(r.copy(lifeMs = rem))
        }
    }

    private fun spawnBalloon() {
        val idx = nextId++
        val phase = idx * 1.19
        val kind = when {
            idx % 3 == 0 -> VolleyBallKind.RAINBOW_PARTY
            idx % 2 == 0 -> VolleyBallKind.BEACH_VOLLEY
            else -> VolleyBallKind.BALLOON
        }
        val isRainbow = kind == VolleyBallKind.RAINBOW_PARTY
        val startX = if (playerCount >= 2) {
            if (idx % 2 == 0) 560f else 1360f
        } else {
            960f + sin(phase).toFloat() * 380f
        }
        val color = BALLOON_COLORS[idx % BALLOON_COLORS.size]
        _balloons += VolleyBalloon(
            id = idx,
            x = startX.coerceIn(280f, 1640f),
            y = 260f,
            vx = sin(phase * 1.4).toFloat() * 140f,
            vy = -120f,
            radius = if (isRainbow) 70f else 62f,
            color = color,
            isRainbow = isRainbow,
            kind = kind,
            ribbonPhase = phase.toFloat(),
        )
    }

    private companion object {
        const val PARTY_FEVER_DURATION_MS = 6_500L
        const val HEAL_VOLLEYS = 6
        val MILESTONE_STREAKS = setOf(5, 10, 15, 25)
        val BALLOON_COLORS = intArrayOf(
            0xFFF472B6.toInt(),
            0xFF38BDF8.toInt(),
            0xFF4ADE80.toInt(),
            0xFFFACC15.toInt(),
            0xFFFB923C.toInt(),
        )
    }
}
