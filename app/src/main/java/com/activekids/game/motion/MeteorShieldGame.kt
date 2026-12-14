package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LightingColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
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
internal data class MeteorEvent(val type: MeteorEventType, val slot: Int, val point: Point, val points: Int = 0)

internal class MeteorShieldLogic(
    private val travelMs: Long,
    private val spacingMs: Long,
    val radius: Float,
    private val random: Random = Random.Default,
    private val enableSpecialMeteors: Boolean = false,
) {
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

    fun center(meteor: Meteor): Point {
        val dur = if (meteor.travelDurationMs > 0L) meteor.travelDurationMs else travelMs
        val progress = (1f - (meteor.impact - elapsed).toFloat() / dur).coerceIn(0f, 1f)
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

    fun advance(dt: Long, zones: Map<Int, ClosedFloatingPointRange<Float>>, hands: Map<Int, List<Point>>): List<Int> {
        _events.clear()
        if (zones.isEmpty()) return emptyList()
        elapsed += dt
        while (nextSpawnMs <= elapsed) {
            val (slot, range) = zones.entries.elementAt(nextOwner % zones.size)
            val kind = when {
                !enableSpecialMeteors || meteorCount < 2 -> MeteorKind.NORMAL
                meteorCount % 6 == 5 -> MeteorKind.CRYSTAL
                wave >= 2 && meteorCount % 4 == 3 -> MeteorKind.MEGA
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
            if (enableSpecialMeteors && span > radius * 4f &&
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
            val point = center(meteor)
            val hitRadius = if (meteor.kind == MeteorKind.MEGA) radius * 1.18f else radius
            if (isVisible(meteor) && elapsed < meteor.impact && hands[meteor.slot].orEmpty().any { it.distanceTo(point) <= hitRadius }) {
                cleared += meteor.slot
                streak++
                bestStreak = maxOf(bestStreak, streak)
                if (meteor.kind == MeteorKind.CRYSTAL) {
                    if (baseHits > 0) baseHits--
                    val slotHits = hitsBySlot[meteor.slot] ?: 0
                    if (slotHits > 0) hitsBySlot[meteor.slot] = slotHits - 1
                    _events += MeteorEvent(MeteorEventType.CRYSTAL_REPAIR, meteor.slot, point, 2)
                } else {
                    val pts = if (meteor.kind == MeteorKind.MEGA) 2 else 1
                    _events += MeteorEvent(MeteorEventType.BLOCKED, meteor.slot, point, pts)
                }
                true
            } else if (elapsed >= meteor.impact) {
                baseHits++
                hitsBySlot[meteor.slot] = (hitsBySlot[meteor.slot] ?: 0) + 1
                streak = 0
                _events += MeteorEvent(MeteorEventType.BASE_HIT, meteor.slot, point, 0)
                true
            } else false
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
    private val lastPoses = HashMap<Int, MotionPose>()
    private val missingMs = HashMap<Int, Long>()

    fun lockRolesIfEmpty(poses: Map<Int, MotionPose>) {
        if (roles.isEmpty() && poses.isNotEmpty()) {
            roles = poses.entries.sortedBy { it.value.hipCenter.x }.map { it.key }
            poses.forEach { (slot, pose) ->
                lastPoses[slot] = pose
                missingMs[slot] = 0L
            }
        }
    }

    fun evaluate(poses: Map<Int, MotionPose>, eliminatedSlots: Set<Int>, dtMs: Long): Boolean {
        _resolvedPoses.clear()
        _absentLongSlots.clear()
        if (roles.isEmpty()) {
            poses.forEach { (slot, pose) ->
                _resolvedPoses[slot] = pose
                lastPoses[slot] = pose
                missingMs[slot] = 0L
            }
            return _resolvedPoses.isNotEmpty()
        }
        val activeRoles = roles.filter { it !in eliminatedSlots }
        if (activeRoles.isEmpty()) return false

        for (slot in activeRoles) {
            val pose = poses[slot] ?: continue
            _resolvedPoses[slot] = pose
            lastPoses[slot] = pose
            missingMs[slot] = 0L
        }

        val unassigned = poses.entries.filter { (s, _) -> s !in roles && s !in eliminatedSlots }.toMutableList()
        for (slot in activeRoles) {
            if (slot in _resolvedPoses || unassigned.isEmpty()) continue
            val anchorX = lastPoses[slot]?.hipCenter?.x ?: (GameSpace.WIDTH * 0.5f)
            val bestIdx = unassigned.indices.minByOrNull { abs(unassigned[it].value.hipCenter.x - anchorX) } ?: continue
            if (bestIdx >= 0) {
                val migrated = unassigned.removeAt(bestIdx).value
                _resolvedPoses[slot] = migrated
                lastPoses[slot] = migrated
                missingMs[slot] = 0L
            }
        }

        if (unassigned.isNotEmpty() && activeRoles.all { it in _resolvedPoses }) {
            val added = ArrayList<Int>(unassigned.size)
            for ((newSlot, newPose) in unassigned) {
                _resolvedPoses[newSlot] = newPose
                lastPoses[newSlot] = newPose
                missingMs[newSlot] = 0L
                added += newSlot
            }
            if (added.isNotEmpty()) {
                roles = (roles + added).sorted()
            }
        }

        for (slot in activeRoles) {
            if (slot in _resolvedPoses) continue
            val m = (missingMs[slot] ?: 0L) + dtMs
            missingMs[slot] = m
            if (m < graceMs) {
                lastPoses[slot]?.let { _resolvedPoses[slot] = it }
            }
        }

        if (_resolvedPoses.isNotEmpty()) {
            for (slot in activeRoles) {
                if (slot !in _resolvedPoses && (missingMs[slot] ?: 0L) >= dropMs) {
                    _absentLongSlots += slot
                }
            }
        }
        return _resolvedPoses.isNotEmpty()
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
) : TimedMotionGame(settings.copy(maxPlayers = settings.maxPlayers.coerceAtMost(2)), sound) {
    override val kind = GameKind.METEOR_SHIELD
    override val countdownCaption: String
        get() = tr(
            "Touch falling meteors to shield your base.",
            "به شهاب‌سنگ‌ها دست بزن تا از پایگاهت دفاع کنی!",
        )
    override val scoreSound = SoundFx.Sfx.SHIELD
    private val meteorField = MeteorShieldLogic(
        (settings.meteorTravelSeconds * 1000).toLong(),
        (settings.meteorSpacingSeconds * 1000).toLong(),
        GameSpace.HEIGHT * settings.meteorRadiusPercent / 100f,
        enableSpecialMeteors = true,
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
    /** Fruit Punch-style deep-space wash over the bright nebula, so the skeleton and meteors stand out. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x04060F, topAlpha = 0x40, bottomAlpha = 0x80, edgeAlpha = 0x90)
    private val nebulaPaint = Paint(Paint.FILTER_BITMAP_FLAG).apply {
        alpha = 148
        xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN)
    }
    private val baseHullPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, MeteorShieldLogic.BASE_Y, 0f, GameSpace.HEIGHT,
            0xEC0C1E3A.toInt(), 0xF5071124.toInt(),
            Shader.TileMode.CLAMP,
        )
    }
    private val arcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val tailPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    private val fullScreenRect = RectF(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT)
    private val spriteRect = RectF()
    private val arcRect = RectF()
    private val escortX = floatArrayOf(GameSpace.WIDTH * 0.5f, GameSpace.WIDTH * 0.75f)
    private val escortAngleDeg = floatArrayOf(0f, 0f)
    private var escortsInitialized = false
    private val presence = MeteorShieldPresence()
    private val roles: List<Int> get() = presence.roles
    private var lastHands: Map<Int, List<Point>> = emptyMap()
    private var lastFeet: Map<Int, List<Point>> = emptyMap()
    private var lastButts: Map<Int, Point> = emptyMap()
    private val handTrails = Array(10) { HandTrail(7) }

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
        presence.lockRolesIfEmpty(poses)
        if (presence.resolvedPoses.isEmpty()) {
            presence.evaluate(poses, eliminatedSlots, 0L)
        }
        for (slot in presence.absentLongSlots) {
            meteorField.clearSlotMeteors(slot)
        }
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
        val hands = if (limbMode.usesHands) activePoses.mapValues { (_, pose) -> pose.handPoints() } else emptyMap()
        val feet = if (limbMode.usesFeet) activePoses.mapValues { (_, pose) -> pose.footPoints() } else emptyMap()
        val butts = if (limbMode.usesButt) activePoses.mapValues { (_, pose) -> pose.buttPoint() } else emptyMap()
        val limbs = activePoses.mapValues { (_, pose) -> pose.limbPoints(limbMode) }
        lastHands = hands
        lastFeet = feet
        lastButts = butts
        roles.forEachIndexed { rIdx, slot ->
            if (slot in eliminatedSlots) return@forEachIndexed
            hands[slot].orEmpty().forEachIndexed { hIdx, pt ->
                val tIdx = rIdx * 5 + hIdx
                if (tIdx < handTrails.size) handTrails[tIdx].record(pt.x, pt.y)
            }
            feet[slot].orEmpty().forEachIndexed { fIdx, pt ->
                val tIdx = rIdx * 5 + 2 + fIdx
                if (tIdx < handTrails.size) handTrails[tIdx].record(pt.x, pt.y)
            }
            butts[slot]?.let { pt ->
                val tIdx = rIdx * 5 + 4
                if (tIdx < handTrails.size) handTrails[tIdx].record(pt.x, pt.y)
            }
        }

        val cleared = meteorField.advance(dtMs, zones, limbs)
        val moveStep = (dtMs / 1000f * 6.5f).coerceAtMost(1f)
        val shipY = MeteorShieldLogic.BASE_Y - 58f
        roles.forEachIndexed { rIdx, slot ->
            if (slot in eliminatedSlots || rIdx !in escortX.indices) return@forEachIndexed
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
        for (ev in meteorField.events) {
            val hitRange = meteorField.radius * 1.25f
            val byHand = limbMode.usesHands && hands[ev.slot].orEmpty().any { it.distanceTo(ev.point) <= hitRange }
            val byFoot = limbMode.usesFeet && feet[ev.slot].orEmpty().any { it.distanceTo(ev.point) <= hitRange } && !byHand
            val byButt = limbMode.usesButt && (butts[ev.slot]?.distanceTo(ev.point) ?: Float.MAX_VALUE) <= hitRange && !byHand && !byFoot
            when (ev.type) {
                MeteorEventType.CRYSTAL_REPAIR -> {
                    scores[ev.slot] += ev.points
                    cue(SoundFx.Sfx.POWERUP)
                    if (byButt) cue(SoundFx.Sfx.BOING)
                    fx.burst(ev.point.x, ev.point.y, ParticleStyle.SPARKLE, 16, if (byButt) 0xFFFF8FAB.toInt() else 0xFF38BDF8.toInt(), 360f, 18f)
                    val repairMsg = when {
                        byButt -> tr("BUTT REPAIR +2!", "تعمیر با نشیمنگاه +۲!")
                        byFoot -> tr("KICK REPAIR +2!", "تعمیر با لگد +۲!")
                        else -> tr("SHIELD REPAIR +2!", "تعمیر سپر +۲!")
                    }
                    fx.popup(repairMsg, ev.point.x, ev.point.y - 24f, if (byButt) 0xFFFF8FAB.toInt() else 0xFF7DD3FC.toInt(), 46f)
                }
                MeteorEventType.BLOCKED -> {
                    scores[ev.slot] += ev.points
                    if (byButt) cue(SoundFx.Sfx.BOING)
                    val c = when {
                        byButt -> 0xFFFF8FAB.toInt()
                        byFoot -> 0xFFFFE066.toInt()
                        else -> Palette.player(ev.slot)
                    }
                    fx.burst(ev.point.x, ev.point.y, ParticleStyle.RING, 1, c, size = meteorField.radius, lifeMs = 340L)
                    fx.burst(ev.point.x, ev.point.y, ParticleStyle.EMBER, 12, 0xFFFFB74D.toInt(), 350f, 14f)
                    val msg = when {
                        ev.points > 1 && byButt -> tr("MEGA BUTT BLOCK +2!", "مگا دفاع نشیمنگاهی +۲!")
                        byButt -> tr("BUTT BLOCK!", "دفاع با نشیمنگاه!")
                        ev.points > 1 && byFoot -> tr("MEGA KICK +2!", "مگا لگد +۲!")
                        ev.points > 1 -> tr("MEGA BLOCK +2!", "مگا دفاع +۲!")
                        byFoot -> tr("KICK BLOCK!", "دفاع با لگد!")
                        else -> tr("BLOCK!", "دفاع!")
                    }
                    fx.popup(msg, ev.point.x, ev.point.y - 20f, c, 40f)
                }
                MeteorEventType.BASE_HIT -> {
                    fx.shake(18f, 260L)
                    fx.flash(0xFFEF4444.toInt(), 85, 200L)
                    fx.burst(ev.point.x, MeteorShieldLogic.BASE_Y, ParticleStyle.EMBER, 18, 0xFFFB7185.toInt(), 400f, 18f)
                    fx.popup(tr("BASE HIT!", "پایگاه آسیب دید!"), ev.point.x, MeteorShieldLogic.BASE_Y - 70f, 0xFFFCA5A5.toInt(), 46f)
                }
            }
        }
        return cleared.isNotEmpty()
    }

    /** The meteor-shower call-out is a new instruction, so it gets its own few meteors of coaching. */
    private fun promptHintKey() = if (meteorField.wave >= 3) "meteor-shower-prompt" else "meteor-prompt"

    override fun drawPlay(canvas: Canvas) {
        val center = GameSpace.WIDTH / 2f
        val nowMs = playTimeMs
        val nowSec = nowMs / 1000f
        val t = (nowMs % 5000L) / 5000f

        // Cosmic vignette, additive nebula sky layer, and twinkling multi-tone starfield
        ArcadeArt.drawAmbientVignette(canvas, 0x86080E22.toInt(), 0x940A162E.toInt(), kind.accentColor)
        val nebulaBmp = assets.nebula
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
            if (!latestSettings.showPlayerDividerLines) {
                shapes.line(canvas, 0x7799BBFF, Point(center, 225f), Point(center, MeteorShieldLogic.BASE_Y), 7f)
            }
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
                    else -> {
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

        // Orbital Lunar Base, Energy Shield Arcs & Escort Interceptors
        val domeColor = when {
            meteorField.baseHits >= 5 -> 0xFFFB7185.toInt()
            meteorField.baseHits >= 2 -> 0xFFFACC15.toInt()
            else -> 0xFF38BDF8.toInt()
        }
        spriteRect.set(0f, MeteorShieldLogic.BASE_Y, GameSpace.WIDTH, GameSpace.HEIGHT)
        canvas.drawRoundRect(spriteRect, 16f, 16f, baseHullPaint)
        shapes.line(canvas, ColorUtils.setAlphaComponent(domeColor, 85), Point(0f, MeteorShieldLogic.BASE_Y), Point(GameSpace.WIDTH, MeteorShieldLogic.BASE_Y), 14f)
        shapes.line(canvas, domeColor, Point(0f, MeteorShieldLogic.BASE_Y), Point(GameSpace.WIDTH, MeteorShieldLogic.BASE_Y), 6f)

        val stationBmp = assets.station
        val healthySegments = 5 - meteorField.baseHits.coerceIn(0, 5)
        for (i in STATION_X.indices) {
            val bx = STATION_X[i]
            if (stationBmp != null) {
                val cy = MeteorShieldLogic.BASE_Y + 6f
                paint.color = ColorUtils.setAlphaComponent(domeColor, 58)
                canvas.drawCircle(bx, cy, 82f, paint)
                arcRect.set(bx - 78f, cy - 78f, bx + 78f, cy + 78f)
                val baseStart = (nowMs % 18_000L) * 0.02f * if (i == 1) -1f else 1f
                arcPaint.strokeWidth = 5.5f
                for (seg in 0 until 5) {
                    arcPaint.color = if (seg < healthySegments) domeColor else 0x44FB7185
                    canvas.drawArc(arcRect, baseStart + seg * 72f + 6f, 56f, false, arcPaint)
                }
                val spin = (nowMs % 36_000L) * 0.01f * if (i == 1) -1f else 1f
                canvas.withSave {
                    translate(bx, cy)
                    rotate(spin)
                    spriteRect.set(-66f, -69f, 66f, 69f)
                    drawBitmap(stationBmp, null, spriteRect, bitmapPaint)
                }
            } else {
                shapes.circle(canvas, 0xFF1E3A5F.toInt(), Point(bx, MeteorShieldLogic.BASE_Y + 12f), 64f)
                shapes.circle(canvas, ColorUtils.setAlphaComponent(domeColor, 175), Point(bx, MeteorShieldLogic.BASE_Y - 6f), 14f)
            }
        }

        val shipBmp = assets.interceptor
        if (shipBmp != null) {
            val shipY = MeteorShieldLogic.BASE_Y - 58f
            val shipW = 68f
            val shipH = shipW * shipBmp.height / shipBmp.width.coerceAtLeast(1)
            val pulse = 0.7f + 0.3f * sin(nowSec * 36f)
            roles.forEachIndexed { rIdx, slot ->
                if (slot in eliminatedSlots || rIdx !in escortX.indices) return@forEachIndexed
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
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("LUNAR BASE  •  SHIELD HITS: ${meteorField.baseHits}", "پایگاه ماه  •  آسیب سپر: ${AppLocale.num(meteorField.baseHits)}"),
            center, 1044f, 38f, 0xFFE2E8F0.toInt(), outlineWidth = 4f,
        )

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
            val len = hypot(dx, dy).coerceAtLeast(1f)
            val tailX = point.x - (dx / len) * r * 2.9f
            val tailY = point.y - (dy / len) * r * 2.9f
            tailPaint.color = when (meteor.kind) {
                MeteorKind.CRYSTAL -> 0x665EEAD4
                MeteorKind.MEGA -> 0xAAFF7043.toInt()
                MeteorKind.NORMAL -> 0x88FF9E54.toInt()
            }
            tailPaint.strokeWidth = r * 1.15f
            canvas.drawLine(tailX, tailY, point.x, point.y, tailPaint)
            tailPaint.color = when (meteor.kind) {
                MeteorKind.CRYSTAL -> 0xBBE0F2FE.toInt()
                MeteorKind.MEGA -> 0xCCFFE082.toInt()
                MeteorKind.NORMAL -> 0xAAFFD180.toInt()
            }
            tailPaint.strokeWidth = r * 0.45f
            canvas.drawLine(
                point.x - (dx / len) * r * 1.85f,
                point.y - (dy / len) * r * 1.85f,
                point.x,
                point.y,
                tailPaint,
            )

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
                        ArcadeArt.drawDisplayText(canvas, tr("REPAIR +2", "تعمیر +۲"), point.x, point.y + r * 0.92f, 24f, 0xFF7DD3FC.toInt(), outlineWidth = 3.5f)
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
                    val spinSpeed = 50f + (abs(seed % 46L)).toFloat()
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

        // Plasma Hand, Foot & Butt Shields
        val shieldArcSpin = (nowMs % 3600L) * 0.1f
        roles.forEachIndexed { rIdx, slot ->
            if (slot in eliminatedSlots) return@forEachIndexed
            val pColor = Palette.player(slot)
            if (limbMode.usesHands) {
                lastHands[slot].orEmpty().forEachIndexed { hIdx, pt ->
                    val tIdx = rIdx * 5 + hIdx
                    if (tIdx < handTrails.size) handTrails[tIdx].draw(canvas, pColor, 18f)
                    shapes.circle(canvas, ColorUtils.setAlphaComponent(pColor, 85), pt, 56f)
                    shapes.ring(canvas, Color.WHITE, pt, 56f, 4f)
                    shapes.ring(canvas, pColor, pt, 44f, 7f)
                    arcRect.set(pt.x - 65f, pt.y - 65f, pt.x + 65f, pt.y + 65f)
                    arcPaint.color = ColorUtils.setAlphaComponent(pColor, 185)
                    arcPaint.strokeWidth = 4f
                    canvas.drawArc(arcRect, shieldArcSpin, 80f, false, arcPaint)
                    canvas.drawArc(arcRect, shieldArcSpin + 180f, 80f, false, arcPaint)
                }
            }
            if (limbMode.usesFeet) {
                lastFeet[slot].orEmpty().forEachIndexed { fIdx, pt ->
                    val tIdx = rIdx * 5 + 2 + fIdx
                    if (tIdx < handTrails.size) handTrails[tIdx].draw(canvas, 0xFFFFE066.toInt(), 16f)
                    shapes.circle(canvas, ColorUtils.setAlphaComponent(pColor, 85), pt, 48f)
                    shapes.ring(canvas, 0xFFFFE066.toInt(), pt, 48f, 4.5f)
                    shapes.ring(canvas, pColor, pt, 38f, 6f)
                }
            }
            if (limbMode.usesButt) {
                lastButts[slot]?.let { pt ->
                    val tIdx = rIdx * 5 + 4
                    if (tIdx < handTrails.size) handTrails[tIdx].draw(canvas, 0xFFFF8FAB.toInt(), 22f)
                    val radius = if (limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY) 54f else 44f
                    ArcadeArt.drawButtBumper(canvas, pt.x, pt.y, radius, pColor, emphasized = limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY)
                }
            }
        }
    }

    private companion object {
        val STATION_X = floatArrayOf(380f, 960f, 1540f)
        val STAR_COLORS = intArrayOf(0xFFE0E7FF.toInt(), 0xFF7DD3FC.toInt(), 0xFFFDE68A.toInt())
    }
}
