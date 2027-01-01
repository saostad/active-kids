package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import com.activekids.game.HeartRecoveryGame
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.HandTrail
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.random.Random

internal enum class MeteorKind { NORMAL, CRYSTAL, MEGA }

internal data class Meteor(
    val slot: Int,
    val x: Float,
    val impact: Long,
    val kind: MeteorKind = MeteorKind.NORMAL,
    val startX: Float = x,
    val travelDurationMs: Long = 0L,
)

internal enum class MeteorEventType { BLOCKED, CRYSTAL_REPAIR, BASE_HIT }
internal data class MeteorEvent(val type: MeteorEventType, val slot: Int, val point: Point, val points: Int = 0,
    val limb: Int? = null, val healed: Boolean = false,
)

internal class MeteorShieldLogic(
    private val travelMs: Long,
    private val spacingMs: Long,
    val radius: Float,
    private val random: Random = Random.Default,
    private val enableSpecialMeteors: Boolean = false,
    private val movePercent: Float = 0f,
    private val orbit: Boolean = false,
) {
    // Indexed by enrolled seat and anatomical limb. A missing wrist must leave a hole.
    private val guards = mutableMapOf<Pair<Int, Int>, Guard>()
    private class Guard(var previous: Point, var anchor: Point, var charged: Boolean, var continuous: Boolean = false)
    private data class Contact(val fraction: Float, val limb: Int, val at: Point)
    private val pending = mutableListOf<Meteor>()
    private val _events = mutableListOf<MeteorEvent>()
    val meteors: List<Meteor> get() = pending
    val events: List<MeteorEvent> get() = _events
    private var elapsed = 0L
    private var nextSpawnMs = 0L
    private var nextOwner = 0
    private var meteorCount = 0
    private val lastSpawnX = mutableMapOf<Int, Float>()
    private val hitsBySlot = LinkedHashMap<Int, Int>()
    var baseHits = 0
        private set
    var streak = 0
        private set
    var bestStreak = 0
        private set

    fun baseHitsFor(slot: Int): Int = hitsBySlot[slot] ?: 0

    fun clearSlotMeteors(slot: Int) {
        pending.removeAll { it.slot == slot }
    }

    val wave: Int
        get() = when {
            elapsed >= 45_000L -> 3
            elapsed >= 20_000L -> 2
            else -> 1
        }

    fun isVisible(meteor: Meteor): Boolean {
        val dur = if (meteor.travelDurationMs > 0L) meteor.travelDurationMs else travelMs
        return elapsed >= meteor.impact - dur
    }

    fun center(meteor: Meteor, time: Long = elapsed): Point {
        val dur = if (meteor.travelDurationMs > 0L) meteor.travelDurationMs else travelMs
        val progress = (1f - (meteor.impact - time).toFloat() / dur).coerceIn(0f, 1f)
        val mx = meteor.startX + (meteor.x - meteor.startX) * progress
        return Point(mx, -radius + (BASE_Y + radius) * progress)
    }

    private fun pickTargetX(slot: Int, range: ClosedFloatingPointRange<Float>): Float {
        val span = range.endInclusive - range.start
        if (span <= 1f || !enableSpecialMeteors) {
            return range.start + random.nextFloat() * span
        }
        val prev = lastSpawnX[slot]
        val mid = (range.start + range.endInclusive) * 0.5f
        var best = range.start + random.nextFloat() * span
        var bestDist = -1f
        for (attempt in 0 until 10) {
            val candidate = range.start + random.nextFloat() * span
            val dist = if (prev == null) abs(candidate - mid) else abs(candidate - prev)
            val targetDist = if (prev == null) span * 0.25f else span * 0.38f
            if (dist >= targetDist) {
                lastSpawnX[slot] = candidate
                return candidate
            }
            if (dist > bestDist) {
                bestDist = dist
                best = candidate
            }
        }
        lastSpawnX[slot] = best
        return best
    }

    private fun pickStartX(targetX: Float, range: ClosedFloatingPointRange<Float>): Float {
        val span = range.endInclusive - range.start
        if (!enableSpecialMeteors || span <= radius * 3f) return targetX
        val maxDrift = span * when (wave) {
            3 -> 0.32f
            2 -> 0.24f
            else -> 0.14f
        }
        var drift = (random.nextFloat() * 2f - 1f) * maxDrift
        val mid = (range.start + range.endInclusive) * 0.5f
        if (abs(drift) < span * 0.05f) {
            drift = if (targetX >= mid) span * 0.08f else -span * 0.08f
        }
        return (targetX + drift).coerceIn(range.start, range.endInclusive)
    }

    fun guardRadius(limb: Int) = radius * (if (limb < 2) 0.66f else 0.52f)

    fun charged(slot: Int, limb: Int) = guards[slot to limb]?.charged == true

    private fun intercept(m: Meteor, points: List<Point?>, dt: Long): Contact? {
        val start = maxOf(elapsed - dt, m.impact - m.travelDurationMs)
        val end = minOf(elapsed, m.impact)
        if (end < start || start >= m.impact) return null
        val a = center(m, start)
        val b = center(m, end)
        val rockRadius = if (m.kind == MeteorKind.MEGA) radius * 1.18f else radius
        var first: Contact? = null
        for (i in points.indices) {
            val current = points[i] ?: continue
            val guard = guards.getValue(m.slot to i)
            if (!guard.charged) continue
            val combined = rockRadius + guardRadius(i)
            if (!guard.continuous) {
                if (elapsed < m.impact && current.distanceTo(b) <= combined && first == null) first = Contact(1f, i, b)
                continue
            }
            val previous = guard.previous
            val vx = (current.x - previous.x) / dt.coerceAtLeast(1L)
            val vy = (current.y - previous.y) / dt.coerceAtLeast(1L)
            val t = firstDiscContact(
                current.x - vx * (elapsed - start) - a.x, current.y - vy * (elapsed - start) - a.y,
                current.x - vx * (elapsed - end) - b.x, current.y - vy * (elapsed - end) - b.y, combined,
            ) ?: continue
            if (t == 1f && end == m.impact) continue
            if (first == null || t < first.fraction) {
                first = Contact(t, i, Point(a.x + (b.x - a.x) * t, a.y + (b.y - a.y) * t))
            }
        }
        return first
    }

    fun advance(
        dt: Long, zones: Map<Int, ClosedFloatingPointRange<Float>>, hands: Map<Int, List<Point?>>,
        eligible: Set<Int> = emptySet(),
    ): List<Int> {
        _events.clear()
        guards.keys.removeAll { (slot, limb) -> slot !in zones || hands[slot]?.getOrNull(limb) == null }
        if (zones.isEmpty()) return emptyList()
        // Do not leave a solo target behind the new boundary, or penalize a missing partner.
        pending.removeAll { m -> zones[m.slot]?.let { m.x !in it || m.startX !in it } != false }
        for ((slot, limbs) in hands) {
            if (slot !in zones) continue
            for ((i, p) in limbs.withIndex()) {
                if (p == null) continue
                val g = guards.getOrPut(slot to i) { Guard(p, p, movePercent == 0f) }
                if (g.previous.distanceTo(p) > GameSpace.HEIGHT / 3f) {
                    g.continuous = false
                    g.previous = p
                    g.anchor = p
                    g.charged = movePercent == 0f
                }
                if (g.anchor.distanceTo(p) >= radius * movePercent / 100f) g.charged = true
            }
        }
        elapsed += dt
        while (nextSpawnMs <= elapsed) {
            val (slot, range) = zones.entries.elementAt(nextOwner % zones.size)
            val kind = when {
                !enableSpecialMeteors || meteorCount < 2 -> MeteorKind.NORMAL
                meteorCount % 6 == 5 - (meteorCount / 6 % 2) -> MeteorKind.CRYSTAL
                wave >= 2 && meteorCount % 4 == 3 - (meteorCount / 4 % 2) -> MeteorKind.MEGA
                else -> MeteorKind.NORMAL
            }
            val effectiveTravelMs = if (!enableSpecialMeteors) {
                travelMs
            } else when (wave) {
                3 -> (travelMs * 0.76f).toLong().coerceAtLeast(950L)
                2 -> (travelMs * 0.88f).toLong().coerceAtLeast(1100L)
                else -> travelMs
            }
            val targetX = pickTargetX(slot, range)
            val startX = pickStartX(targetX, range)
            pending += Meteor(slot, targetX, nextSpawnMs + effectiveTravelMs, kind, startX, effectiveTravelMs)

            val span = range.endInclusive - range.start
            if (orbit && span > radius * 4f && kind != MeteorKind.CRYSTAL) {
                // A high interception is one save. Reach across for the companion crystal.
                // Its path splits off the same entry point and missing it cannot hurt the base.
                val opposite = if (targetX < (range.start + range.endInclusive) / 2) range.endInclusive else range.start
                pending += Meteor(slot, opposite, nextSpawnMs + effectiveTravelMs + spacingMs / 2,
                    MeteorKind.CRYSTAL, startX, effectiveTravelMs + spacingMs / 2)
            } else if (enableSpecialMeteors && span > radius * 4f &&
                ((wave == 2 && meteorCount % 6 == 4) || (wave == 3 && meteorCount % 4 == 2))
            ) {
                val jitter = (random.nextFloat() - 0.5f) * span * 0.12f
                val oppX = (range.start + range.endInclusive - targetX + jitter).coerceIn(range.start, range.endInclusive)
                val oppStart = pickStartX(oppX, range)
                val staggerMs = if (wave == 3) 450L else 550L
                pending += Meteor(slot, oppX, nextSpawnMs + staggerMs + effectiveTravelMs, MeteorKind.NORMAL, oppStart, effectiveTravelMs)
                lastSpawnX[slot] = oppX
            }

            meteorCount++
            nextOwner++
            val waveGap = if (!enableSpecialMeteors) {
                spacingMs
            } else when (wave) {
                3 -> (spacingMs * 0.72f).toLong().coerceAtLeast(550L)
                2 -> (spacingMs * 0.86f).toLong().coerceAtLeast(650L)
                else -> spacingMs
            }
            nextSpawnMs += waveGap
        }
        val cleared = mutableListOf<Int>()
        pending.removeAll { meteor ->
            val contact = intercept(meteor, hands[meteor.slot].orEmpty(), dt)
            if (contact != null) {
                val slot = meteor.slot
                val guard = guards.getValue(slot to contact.limb)
                guard.anchor = hands.getValue(slot)[contact.limb]!!
                guard.charged = movePercent == 0f
                cleared += slot
                streak++
                bestStreak = maxOf(bestStreak, streak)
                val crystal = meteor.kind == MeteorKind.CRYSTAL
                val heal = crystal && slot in eligible && baseHitsFor(slot) > 0
                if (heal) {
                    baseHits--
                    hitsBySlot[slot] = baseHitsFor(slot) - 1
                }
                val type = if (crystal) MeteorEventType.CRYSTAL_REPAIR else MeteorEventType.BLOCKED
                val points = if (meteor.kind == MeteorKind.NORMAL) 1 else 2
                _events += MeteorEvent(type, slot, contact.at, points, contact.limb, heal)
                true
            } else if (elapsed >= meteor.impact) {
                if (meteor.kind == MeteorKind.CRYSTAL) return@removeAll true
                baseHits++
                hitsBySlot[meteor.slot] = (hitsBySlot[meteor.slot] ?: 0) + 1
                streak = 0
                _events += MeteorEvent(MeteorEventType.BASE_HIT, meteor.slot, center(meteor))
                true
            } else false
        }
        for ((key, guard) in guards) {
            guard.previous = hands.getValue(key.first)[key.second]!!
            guard.continuous = true
        }
        return cleared
    }

    companion object {
        const val BASE_Y = 965f
    }
}

internal class MeteorShieldPresence(
    private val graceMs: Long = TRACKING_GRACE_MS,
    private val dropMs: Long = PLAYER_DROP_MS,
) {
    var roles: List<Int> = emptyList()
        private set
    private val _resolvedPoses = LinkedHashMap<Int, MotionPose>()
    val resolvedPoses: Map<Int, MotionPose> get() = _resolvedPoses
    private val _absentLongSlots = LinkedHashSet<Int>()
    val absentLongSlots: Set<Int> get() = _absentLongSlots
    private val lastX = HashMap<Int, Float>()
    private val missingMs = HashMap<Int, Long>()

    fun lockRolesIfEmpty(poses: Map<Int, MotionPose>) {
        if (roles.isEmpty()) roles = poses.keys.sortedBy { poses.getValue(it).hipCenter.x }
        for ((slot, pose) in poses) lastX[slot] = pose.hipCenter.x
    }

    fun evaluate(poses: Map<Int, MotionPose>, eliminatedSlots: Set<Int>, dtMs: Long): Boolean {
        _resolvedPoses.clear()
        _absentLongSlots.clear()
        for ((slot, pose) in poses) {
            if (slot in eliminatedSlots) continue
            _resolvedPoses[slot] = pose
            lastX[slot] = pose.hipCenter.x
            missingMs[slot] = 0L
        }
        // Only a new enrollment can change sides. Crossing the centre never swaps identities.
        val joined = _resolvedPoses.keys - roles.toSet()
        if (joined.isNotEmpty()) roles = (roles + joined).sortedBy { lastX.getValue(it) }
        var grace = false
        for (slot in roles) {
            if (slot in eliminatedSlots || slot in _resolvedPoses) continue
            val missing = (missingMs[slot] ?: 0L) + dtMs
            missingMs[slot] = missing
            if (missing >= dropMs) _absentLongSlots += slot
            if (missing < graceMs) grace = true
        }
        return _resolvedPoses.isNotEmpty() || grace
    }

    companion object {
        const val TRACKING_GRACE_MS = 1_500L
        const val PLAYER_DROP_MS = 2_500L
    }
}

internal class MeteorShieldGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    private val orbit: Boolean = false,
) : TimedMotionGame(settings.copy(maxPlayers = settings.maxPlayers.coerceAtMost(2)), sound), HeartRecoveryGame {
    private var eligible = emptySet<Int>()
    private var atRisk = false
    override fun updateHeartEligibility(eligible: Set<Int>) { this.eligible = eligible }
    override fun updateHeartsAtRisk(atRisk: Boolean) { this.atRisk = atRisk }
    override val kind = GameKind.METEOR_SHIELD
    override val countdownCaption: String
        get() = if (orbit) tr("Block fire · Reach across for blue crystals", "آتش را بگیر، بعد به بلور آبی برس")
        else tr(
            "Move to charge your shields and block meteors.",
            "حرکت کن تا سپرها شارژ شوند و جلوی شهاب‌سنگ‌ها را بگیر!",
        )
    override val scoreSound = null
    private val meteorField = MeteorShieldLogic(
        (settings.meteorTravelSeconds * 1000).toLong(),
        (settings.meteorSpacingSeconds * 1000).toLong(),
        GameSpace.HEIGHT * settings.meteorRadiusPercent / 100f,
        enableSpecialMeteors = true, orbit = orbit,
        movePercent = settings.meteorGuardPercent,
    )
    override val mistakes get() = meteorField.baseHits
    override val playerMistakes
        get() = roles
            .filter { it !in presence.absentLongSlots || it in eliminatedSlots }
            .associateWith { meteorField.baseHitsFor(it) }
    override val streak get() = meteorField.streak
    override val wave get() = meteorField.wave
    private val assets = MeteorShieldAssets.load(context)
    private val limbMode = settings.limbInputMode
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val megaBitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = LightingColorFilter(0xFFFFD8A8.toInt(), 0x004A1400)
    }
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x040914, topAlpha = 0x36, bottomAlpha = 0x1C, edgeAlpha = 0x30)
    private val nebulaPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = stage.sceneryAlpha }
    private val wake = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, -1f,
            intArrayOf(0xFFFFF4BC.toInt(), 0xDEFF9F37.toInt(), 0x7AFA5427, 0x00DA381A),
            null, Shader.TileMode.CLAMP)
    }
    private val ion = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, 0f, 0f, -1f, 0xFFDBFFFF.toInt(), 0x0030E6FF, Shader.TileMode.CLAMP)
    }
    private val flare = android.graphics.Path().apply {
        moveTo(-0.82f, -0.10f)
        cubicTo(-0.58f, -0.46f, -0.24f, -0.49f, 0f, -1f)
        cubicTo(0.38f, -0.47f, 0.54f, -0.55f, 0.82f, -0.10f)
        close()
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fullScreenRect = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val spriteRect = RectF()
    private val arcRect = RectF()
    private val escortX = floatArrayOf(GameSpace.WIDTH * 0.5f, GameSpace.WIDTH * 0.75f)
    private val escortAngleDeg = floatArrayOf(0f, 0f)
    private var escortsInitialized = false
    private val presence = MeteorShieldPresence(settings.playerLossToleranceMs, settings.playerLossToleranceMs)
    private val roles: List<Int> get() = presence.roles
    private var limbs: Map<Int, List<Point?>> = emptyMap()
    private val handTrails = Array(10) { HandTrail(7) }

    internal val defendersForSim get() = roles
    internal val pendingMeteors: List<Meteor> get() = meteorField.meteors
    internal fun meteorPoint(m: Meteor) = meteorField.center(m)

    override fun onPlayersEliminated(newlyEliminated: Set<Int>) {
        val count = roles.size.coerceAtLeast(1)
        for (slot in newlyEliminated) {
            meteorField.clearSlotMeteors(slot)
            val rIdx = roles.indexOf(slot).coerceAtLeast(0)
            val zoneCx = GameSpace.WIDTH * (rIdx + 0.5f) / count
            fx.popup(
                tr("P${slot + 1} OUT OF HEARTS!", "${AppLocale.playerTag(slot)} قلبش تمام شد!"),
                zoneCx, 460f, 0xFFFCA5A5.toInt(), 46f, 1200L,
            )
        }
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean =
        presence.evaluate(poses, eliminatedSlots, dtMs)

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        val roleCount = roles.size.coerceAtLeast(1)
        if (!escortsInitialized) {
            roles.forEachIndexed { rIdx, _ ->
                if (rIdx in escortX.indices) escortX[rIdx] = GameSpace.WIDTH * (rIdx + 0.5f) / roleCount
            }
            escortsInitialized = true
        }
        val activePoses = presence.resolvedPoses
        val zones = roles.mapIndexedNotNull { index, slot ->
            if (slot in eliminatedSlots || slot !in activePoses) return@mapIndexedNotNull null
            val zoneWidth = GameSpace.WIDTH / roles.size
            val margin = if (roles.size == 1) meteorField.radius + 70f else meteorField.radius + 35f
            val min = index * zoneWidth + margin
            val max = (index + 1) * zoneWidth - margin
            slot to (min..max)
        }.toMap()
        limbs = activePoses.mapValues { (_, pose) ->
            listOf(
                pose.left.hand.takeIf { limbMode.usesHands }, pose.right.hand.takeIf { limbMode.usesHands },
                (pose.leftLeg?.foot ?: pose.leftLeg?.ankle).takeIf { limbMode.usesFeet },
                (pose.rightLeg?.foot ?: pose.rightLeg?.ankle).takeIf { limbMode.usesFeet },
                pose.hipCenter.takeIf { limbMode.usesButt && pose.measuredHip },
            )
        }
        for (slot in roles) for (i in 0 until 5) {
            val pt = limbs[slot]?.get(i)
            val trail = handTrails[slot * 5 + i]
            if (pt == null) trail.clear() else trail.record(pt.x, pt.y)
        }
        val cleared = meteorField.advance(dtMs, zones, limbs, if (atRisk) eligible else emptySet())
        val moveStep = (dtMs / 1000f * 6.5f).coerceAtMost(1f)
        val shipY = MeteorShieldLogic.BASE_Y + 52f
        roles.forEachIndexed { rIdx, slot ->
            if (slot !in limbs || rIdx !in escortX.indices) return@forEachIndexed
            val zoneCx = GameSpace.WIDTH * (rIdx + 0.5f) / roleCount
            var urgent: Meteor? = null
            for (m in meteorField.meteors) {
                if (m.slot == slot && meteorField.isVisible(m)) {
                    if (urgent == null || m.impact < urgent.impact) urgent = m
                }
            }
            val zoneRange = zones[slot]
            val targetX = if (urgent != null) {
                if (zoneRange != null) urgent.x.coerceIn(zoneRange.start, zoneRange.endInclusive) else urgent.x
            } else {
                zoneCx
            }
            escortX[rIdx] += (targetX - escortX[rIdx]) * moveStep
            val targetAngle = if (urgent != null) {
                val pt = meteorField.center(urgent)
                (atan2(pt.y - shipY, pt.x - escortX[rIdx]) * 180f / PI.toFloat() + 90f).coerceIn(-52f, 52f)
            } else {
                0f
            }
            escortAngleDeg[rIdx] += (targetAngle - escortAngleDeg[rIdx]) * moveStep
        }
        var accent: SoundFx.Sfx? = null
        for (ev in meteorField.events) {
            val byButt = ev.limb == 4
            val byFoot = ev.limb == 2 || ev.limb == 3
            when (ev.type) {
                MeteorEventType.CRYSTAL_REPAIR -> {
                    scores[ev.slot] += ev.points
                    accent = SoundFx.Sfx.POWERUP
                    fx.burst(ev.point.x, ev.point.y, ParticleStyle.SPARKLE, 16, if (byButt) 0xFFFF8FAB.toInt() else 0xFF38BDF8.toInt(), 360f, 18f)
                    val repairMsg = if (ev.healed) tr("+1 ♥  +2", "+۱ ♥  +۲") else tr("+2", "+۲")
                    fx.popup(repairMsg, ev.point.x, ev.point.y - 24f, if (byButt) 0xFFFF8FAB.toInt() else 0xFF7DD3FC.toInt(), 46f)
                }
                MeteorEventType.BLOCKED -> {
                    scores[ev.slot] += ev.points
                    if (accent == null) accent = SoundFx.Sfx.SHIELD
                    val c = when {
                        byButt -> 0xFFFF8FAB.toInt()
                        byFoot -> 0xFFFFE066.toInt()
                        else -> Palette.player(ev.slot)
                    }
                    fx.burst(ev.point.x, ev.point.y, ParticleStyle.RING, 1, c, size = meteorField.radius, lifeMs = 340L)
                    fx.burst(ev.point.x, ev.point.y, ParticleStyle.EMBER, 12, 0xFFFFB74D.toInt(), 350f, 14f)
                    val msg = if (ev.points > 1) tr("+2", "+۲") else tr("+1", "+۱")
                    fx.popup(msg, ev.point.x, ev.point.y - 20f, c, 40f)
                }
                MeteorEventType.BASE_HIT -> {
                    fx.burst(ev.point.x, MeteorShieldLogic.BASE_Y, ParticleStyle.EMBER, 18, 0xFFFB7185.toInt(), 400f, 18f)
                    fx.popup(tr("BASE HIT!", "پایگاه آسیب دید!"), ev.point.x, MeteorShieldLogic.BASE_Y - 70f, 0xFFFCA5A5.toInt(), 46f)
                }
            }
        }
        accent?.let { cue(it) }
        return cleared.isNotEmpty()
    }

    /** The meteor-shower call-out is a new instruction, so it gets its own few meteors of coaching. */
    private fun promptHintKey() = if (meteorField.wave >= 3) "meteor-shower-prompt" else "meteor-prompt"

    override fun drawPlay(canvas: Canvas) {
        val center = GameSpace.WIDTH / 2f
        val nowMs = playTimeMs
        val nowSec = nowMs / 1000f
        val t = (nowMs % 5000L) / 5000f

        val nebulaBmp = chapterBackdrop ?: assets.nebula
        if (nebulaBmp != null) {
            canvas.drawBitmap(nebulaBmp, null, fullScreenRect, nebulaPaint)
        } else {
            shapes.circle(canvas, 0x55818CF8, Point(245f, 300f), 58f)
            shapes.ring(canvas, 0x66C7D2FE, Point(245f, 300f), 82f, 5f)
        }
        for (i in 0 until 24) {
            val sx = (i * 173f + 45f) % GameSpace.WIDTH
            val sy = (175f + (i * 139f + nowSec * (8f + (i % 3) * 4f))) % (MeteorShieldLogic.BASE_Y - 80f)
            val twinkle = (sin(t * 2f * PI.toFloat() + i * 1.1f) + 1f) * 0.5f
            paint.color = ColorUtils.setAlphaComponent(STAR_COLORS[i % STAR_COLORS.size], (115 + twinkle * 125).toInt())
            canvas.drawCircle(sx, sy, 2f + 2.2f * twinkle, paint)
        }
        stage.shade(canvas)

        if (roles.size == 2) {
            val zoneWidth = GameSpace.WIDTH / 2f
            roles.forEachIndexed { index, slot ->
                when {
                    slot in eliminatedSlots -> {
                        shapes.rect(canvas, 0x55120916, index * zoneWidth, 170f, (index + 1) * zoneWidth, MeteorShieldLogic.BASE_Y, 0f)
                        ArcadeArt.drawDisplayText(canvas, tr("P${slot + 1} OUT OF HEARTS", "${AppLocale.playerTag(slot)} بدون قلب"), GameSpace.WIDTH * (index + 0.5f) / 2, 232f, 36f, 0xFF94A3B8.toInt(), outlineWidth = 4f)
                    }
                    slot in presence.absentLongSlots -> {
                        shapes.rect(canvas, 0x33120916, index * zoneWidth, 170f, (index + 1) * zoneWidth, MeteorShieldLogic.BASE_Y, 0f)
                        ArcadeArt.drawDisplayText(canvas, tr("P${slot + 1} STEPPED AWAY", "${AppLocale.playerTag(slot)} بیرون کادر رفت"), GameSpace.WIDTH * (index + 0.5f) / 2, 232f, 36f, 0xFF94A3B8.toInt(), outlineWidth = 4f)
                    }
                    !hints.exhausted(promptHintKey()) -> {
                        ArcadeArt.drawDisplayText(canvas, tr("P${slot + 1} SHIELD ZONE", "منطقه سپر ${AppLocale.playerTag(slot)}"), GameSpace.WIDTH * (index + 0.5f) / 2, 232f, 40f, Palette.player(slot), outlineWidth = 4f)
                    }
                }
            }
        } else {
            val promptMsg = when {
                meteorField.wave >= 3 && limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY ->
                    tr("METEOR SHOWER! Butt-bump meteors fast!", "بارش شهاب‌سنگ! تند با نشیمنگاه بزن!")
                meteorField.wave >= 3 && limbMode == com.activekids.settings.LimbInputMode.FEET_ONLY ->
                    tr("METEOR SHOWER! Kick fast to guard the base!", "بارش شهاب‌سنگ! تند لگد بزن و از پایگاه دفاع کن!")
                meteorField.wave >= 3 && limbMode.usesFeet ->
                    tr("METEOR SHOWER! Block & kick fast!", "بارش شهاب‌سنگ! تند دفاع کن و لگد بزن!")
                meteorField.wave >= 3 ->
                    tr("METEOR SHOWER! Move across the base!", "بارش شهاب‌سنگ! سریع در پایگاه جابه‌جا شو!")
                limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY ->
                    tr("BUTT ONLY! Bump meteors away with your butt!", "فقط نشیمنگاه! شهاب‌سنگ‌ها را با نشیمنگاه دور کن!")
                limbMode == com.activekids.settings.LimbInputMode.FEET_ONLY ->
                    tr("FEET ONLY! Kick meteors away from the lunar base!", "فقط پا! شهاب‌سنگ‌ها را با لگد از پایگاه دور کن!")
                limbMode == com.activekids.settings.LimbInputMode.HANDS_FEET_BUTT ->
                    tr("Use hands, kick, or butt-bump meteors!", "با دست، لگد یا نشیمنگاه شهاب‌سنگ‌ها را بزن!")
                limbMode.usesFeet ->
                    tr("Use hands or kick with feet to block meteors!", "با دست یا لگد جلوی شهاب‌سنگ‌ها را بگیر!")
                else ->
                    tr("Move hands across the base to block meteors!", "دست‌ها را حرکت بده تا جلوی شهاب‌سنگ‌ها را بگیری!")
            }
            val promptColor = if (meteorField.wave >= 3) 0xFFFDE047.toInt() else Color.WHITE
            // The how-to line only coaches the first few meteors of each phase, then frees the sky.
            if (!hints.exhausted(promptHintKey())) {
                ArcadeArt.drawOutlinedText(canvas, promptMsg, center, 232f, 42f, promptColor, outlineWidth = 5f)
            }
        }

        // Ground beacons follow the two defenders. Keep the landing strip transparent.
        val zone = GameSpace.WIDTH / roles.size.coerceAtLeast(1)
        roles.forEachIndexed { i, slot ->
            val colour = if (slot in limbs) Palette.player(slot) else 0xFF899BB9.toInt()
            val start = Point(i * zone + 5f, MeteorShieldLogic.BASE_Y)
            val end = Point((i + 1) * zone - 5f, start.y)
            shapes.line(canvas, ColorUtils.setAlphaComponent(colour, 50), start, end, 16f)
            shapes.line(canvas, colour, start, end, 3f)
        }

        val shipBmp = assets.interceptor
        if (shipBmp != null) {
            val shipY = MeteorShieldLogic.BASE_Y + 52f
            val shipW = 68f
            val shipH = shipW * shipBmp.height / shipBmp.width.coerceAtLeast(1)
            val pulse = 0.7f + 0.3f * sin(nowSec * 36f)
            roles.forEachIndexed { rIdx, slot ->
                if (slot !in limbs || rIdx !in escortX.indices) return@forEachIndexed
                val sx = escortX[rIdx]
                paint.color = ColorUtils.setAlphaComponent(Palette.player(slot), 55)
                canvas.drawCircle(sx, shipY, 44f, paint)
                canvas.withSave {
                    translate(sx, shipY)
                    rotate(escortAngleDeg[rIdx])
                    paint.color = ColorUtils.setAlphaComponent(0xFFFFB74D.toInt(), (165 * pulse).toInt())
                    drawCircle(0f, 38f, 10f + 4f * pulse, paint)
                    spriteRect.set(-shipW * 0.5f, -shipH * 0.5f, shipW * 0.5f, shipH * 0.5f)
                    drawBitmap(shipBmp, null, spriteRect, bitmapPaint)
                }
            }
        }

        // Incoming trajectory guides + meteor / crystal sprites
        val meteorBmp = assets.meteor
        val crystalBmp = assets.crystal
        meteorField.meteors.forEach { meteor ->
            if (!meteorField.isVisible(meteor)) return@forEach
            hints.show(promptHintKey(), meteor)
            val point = meteorField.center(meteor)
            val color = when (meteor.kind) {
                MeteorKind.CRYSTAL -> 0xFF38BDF8.toInt()
                MeteorKind.MEGA -> 0xFFF97316.toInt()
                MeteorKind.NORMAL -> Palette.player(meteor.slot)
            }
            val r = if (meteor.kind == MeteorKind.MEGA) meteorField.radius * 1.18f else meteorField.radius
            shapes.line(canvas, ColorUtils.setAlphaComponent(color, 55), point, Point(meteor.x, MeteorShieldLogic.BASE_Y), 4f)
            shapes.ring(canvas, ColorUtils.setAlphaComponent(color, 130), Point(meteor.x, MeteorShieldLogic.BASE_Y), 22f, 4f)

            val dx = meteor.x - meteor.startX
            val dy = MeteorShieldLogic.BASE_Y + meteorField.radius
            val icy = meteor.kind == MeteorKind.CRYSTAL
            val phase = nowSec * 7f + meteor.impact % 17
            canvas.withSave {
                translate(point.x, point.y)
                rotate(-atan2(dx, dy) * 180f / PI.toFloat())
                for (i in -1..1) {
                    withSave {
                        translate(i * r * 0.34f, 0f)
                        rotate(i * 6f + sin(phase + i) * 3f)
                        scale(if (i == 0) r else r * 0.48f, r * (3.9f - abs(i) + 0.35f * cos(phase * 2f + i)))
                        drawPath(flare, if (icy) ion else wake)
                    }
                }
                for (i in 1..12) {
                    val age = (phase * 0.12f + 0.38f * i) % 1f
                    paint.color = ColorUtils.setAlphaComponent(if (icy) 0xFF95FAFF.toInt() else 0xFFFFBF68.toInt(), (220 * (1f - age)).toInt())
                    val side = sin(i * 2.41f) * (1.04f + age * 0.2f)
                    drawCircle(side * r, -r * age * 3.6f, 1f + (1f - age) * 4.5f, paint)
                }
            }

            val seed = (meteor.impact xor meteor.x.toBits().toLong())
            if (meteor.kind == MeteorKind.CRYSTAL) {
                val pulse = 1f + 0.08f * sin(nowSec * 6f + (seed and 0xF))
                paint.color = 0x5538BDF8
                canvas.drawCircle(point.x, point.y, r * 1.38f * pulse, paint)
                shapes.ring(canvas, 0xCC5EEAD4.toInt(), point, r * 1.15f * pulse, 5.5f)
                if (crystalBmp != null) {
                    val cH = r * 2.45f
                    val cW = cH * crystalBmp.width / crystalBmp.height.coerceAtLeast(1)
                    val sway = sin(nowSec * 3.5f + (seed and 0xFF)) * 12f
                    canvas.withSave {
                        translate(point.x, point.y)
                        rotate(sway)
                        spriteRect.set(-cW * 0.5f, -cH * 0.5f, cW * 0.5f, cH * 0.5f)
                        drawBitmap(crystalBmp, null, spriteRect, bitmapPaint)
                    }
                    for (g in 0 until 2) {
                        val ang = nowSec * 3.2f + g * PI.toFloat() + (seed and 7)
                        ArcadeArt.drawStar(
                            canvas,
                            point.x + cos(ang) * r * 1.05f,
                            point.y + sin(ang) * r * 0.72f,
                            r * 0.20f,
                            r * 0.08f,
                            0xFFE0F2FE.toInt(),
                        )
                    }
                    if (hints.show("meteor-repair", meteor)) {
                        ArcadeArt.drawDisplayText(canvas, if (atRisk && meteor.slot in eligible) tr("REPAIR +2", "تعمیر +۲") else tr("+2", "+۲"), point.x, point.y + r * 1.5f, 32f, 0xFF7DD3FC.toInt(), outlineWidth = 3.5f)
                    }
                } else {
                    shapes.glowCircle(canvas, color, ColorUtils.setAlphaComponent(color, 70), point, r)
                    shapes.circle(canvas, 0xFFFAE8D6.toInt(), point, r * 0.65f)
                    ArcadeArt.drawStar(canvas, point.x, point.y, r * 0.45f, r * 0.2f, 0xFFE0F2FE.toInt())
                }
            } else {
                val ownerColor = Palette.player(meteor.slot)
                paint.color = ColorUtils.setAlphaComponent(ownerColor, 68)
                canvas.drawCircle(point.x, point.y, r * 1.32f, paint)
                if (meteor.kind == MeteorKind.MEGA) {
                    val megaPulse = 1f + 0.07f * sin(nowSec * 7.5f)
                    shapes.ring(canvas, 0xFFF97316.toInt(), point, r * 1.24f * megaPulse, 7f)
                    shapes.ring(canvas, ownerColor, point, r * 1.08f, 5f)
                } else {
                    shapes.ring(canvas, ColorUtils.setAlphaComponent(ownerColor, 200), point, r * 1.08f, 5f)
                }

                if (meteorBmp != null) {
                    val spinSpeed = (50f + abs(seed % 46L)) * (meteorField.radius / r)
                    val dir = if ((seed and 1L) == 0L) 1f else -1f
                    val deg = (nowSec * spinSpeed * dir) % 360f
                    val drawSize = r * (if (meteor.kind == MeteorKind.MEGA) 2.52f else 2.34f)
                    canvas.withSave {
                        translate(point.x, point.y)
                        rotate(deg)
                        spriteRect.set(-drawSize * 0.5f, -drawSize * 0.5f, drawSize * 0.5f, drawSize * 0.5f)
                        drawBitmap(meteorBmp, null, spriteRect, if (meteor.kind == MeteorKind.MEGA) megaBitmapPaint else bitmapPaint)
                    }
                    if (meteor.kind == MeteorKind.MEGA) {
                        ArcadeArt.drawDisplayText(canvas, tr("2X", "۲×"), point.x + r * 0.72f, point.y - r * 0.56f, 28f, 0xFFFDE047.toInt(), outlineWidth = 4f)
                    }
                } else {
                    shapes.glowCircle(canvas, color, ColorUtils.setAlphaComponent(color, 70), point, r)
                    shapes.circle(canvas, 0xFFFAE8D6.toInt(), point, r * 0.65f)
                    shapes.circle(canvas, 0xFFD98C75.toInt(), Point(point.x - r * 0.24f, point.y), r * 0.17f)
                }
            }
        }

        // A charged guard has a white rim. A spent one fills again as its limb moves.
        for ((slot, points) in limbs) {
            val colour = Palette.player(slot)
            for ((i, pt) in points.withIndex()) {
                if (pt == null) continue
                val ready = meteorField.charged(slot, i)
                val size = meteorField.guardRadius(i)
                handTrails[slot * 5 + i].draw(canvas, colour, size * 0.32f)
                shapes.circle(canvas, ColorUtils.setAlphaComponent(colour, if (ready) 90 else 27), pt, size)
                shapes.ring(canvas, colour, pt, size, if (ready) 6f else 3f)
                if (ready) {
                    val ring = size + 7f
                    arcRect.set(pt.x - ring, pt.y - ring, pt.x + ring, pt.y + ring)
                    arcPaint.color = Color.WHITE
                    arcPaint.strokeWidth = 4f
                    val spin = (nowMs % 3600L) * 0.1f
                    canvas.drawArc(arcRect, spin, 86f, false, arcPaint)
                    canvas.drawArc(arcRect, spin + 180f, 86f, false, arcPaint)
                }
            }
        }
    }

    private companion object {
        val STAR_COLORS = intArrayOf(0xFFE0E7FF.toInt(), 0xFF7DD3FC.toInt(), 0xFFFDE68A.toInt())
    }
}
