package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.core.graphics.withSave
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.HandTrail
import com.activekids.game.ParticleStyle
import com.activekids.game.HeartRecoveryGame
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.GameDifficulty
import com.activekids.game.difficultyFor
import com.activekids.settings.AppSettings
import com.activekids.ActiveKidsApp
import com.activekids.R
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

internal enum class DuckShotMove { KICK, HIP_BUMP }

internal class DuckControls(
    private val centerFraction: Float, private val middleFraction: Float,
    private val kickFraction: Float, private val bumpFraction: Float,
) {
    var aim: Int? = null
        private set
    var ready = false
        private set
    var feetVisible = false
        private set
    var horizontalReach: Float? = null
        private set
    /** The hand currently doing the aiming, in game space; null while neither hand points. */
    var pointingHand: Point? = null
        private set
    private var aimLeft: Boolean? = null

    fun update(pose: MotionPose?, aimOnly: Boolean = false): DuckShotMove? {
        val previousAim = aim
        val previousReach = horizontalReach
        val leftFoot = pose?.leftLeg?.ankle
        val rightFoot = pose?.rightLeg?.ankle
        feetVisible = leftFoot != null && rightFoot != null
        if (pose == null || pose.torsoHeight <= 0f) {
            aim = null
            horizontalReach = null
            pointingHand = null
            aimLeft = null
            ready = false
            return null
        }
        // A resting hand can sit above the hip. Prefer the hand actually reaching out,
        // and keep the current hand when the two reaches are almost equal.
        fun reach(arm: Arm): Float {
            val hand = arm.hand ?: return 0f
            val lift = pose.hipCenter.y - hand.y
            val sideways = kotlin.math.abs(hand.x - arm.shoulder.x)
            if (lift <= 0f && sideways <= centerFraction * pose.torsoHeight) return 0f
            return kotlin.math.hypot(lift.coerceAtLeast(0f), sideways)
        }
        val leftReach = reach(pose.left)
        val rightReach = reach(pose.right)
        val handMargin = middleFraction * pose.torsoHeight / 2f
        aimLeft = when {
            maxOf(leftReach, rightReach) == 0f -> null
            leftReach == 0f -> false
            rightReach == 0f -> true
            aimLeft == true && rightReach <= leftReach + handMargin -> true
            aimLeft == false && leftReach <= rightReach + handMargin -> false
            else -> leftReach >= rightReach
        }
        val arm = if (aimLeft == true) pose.left else pose.right
        fun band(offset: Float, halfWidth: Float) = when {
            offset < -halfWidth * pose.torsoHeight -> 0
            offset > halfWidth * pose.torsoHeight -> 2
            else -> 1
        }
        val pointingHand = arm.hand?.takeIf { aimLeft != null }
        this.pointingHand = pointingHand
        horizontalReach = pointingHand?.let { (it.x - arm.shoulder.x) / pose.torsoHeight }
        aim = pointingHand?.let {
            3 * band(it.y - arm.shoulder.y, middleFraction) + band(it.x - arm.shoulder.x, centerFraction)
        }
        if (aimOnly) return null
        if (leftFoot == null || rightFoot == null || aim == null) {
            ready = false
            return null
        }
        val kick = kotlin.math.abs(leftFoot.y - rightFoot.y) / pose.torsoHeight
        val stanceCenter = (leftFoot.x + rightFoot.x) / 2f
        val bump = kotlin.math.abs(pose.hipCenter.x - stanceCenter) / pose.torsoHeight
        if (kick < kickFraction / 2f && bump < bumpFraction / 2f) {
            ready = true
            return null
        }
        val move = when {
            kick >= kickFraction -> DuckShotMove.KICK
            bump >= bumpFraction -> DuckShotMove.HIP_BUMP
            else -> return null
        }
        if (!ready) return null
        ready = false
        aim = previousAim ?: aim
        horizontalReach = previousReach ?: horizontalReach
        return move
    }
}

internal class PondBubble(
    var x: Float, var y: Float, val vx: Float, val vy: Float, val move: DuckShotMove,
) {
    val originY = y
    val radius = RADIUS
    companion object { const val RADIUS = 22f }
}

internal enum class PondHazard(private val enWarning: String, private val faWarning: String) {
    FLOAT("Incoming float!", "شناور در حال نزدیک شدن!"),
    GOOSE("Goose swoop!", "حمله غاز!"),
    FROG("Incoming frog!", "قورباغه می‌آید!");

    val warning: String get() = tr(enWarning, faWarning)
}

/** A miss or contact with protected traffic ends the run. */
internal class PondChain(val interval: Int) {
    var count = 0
        private set
    fun hit(): Int {
        count++
        return if (interval > 0 && count % interval == 0) 2 else 1
    }
    fun reset() { count = 0 }
}

internal data class PondScreenContact(
    val hazard: PondHazard, val x: Float, val y: Float, val radius: Float, val roll: Float, val age: Long,
)

internal class DuckFlight(
    private val baseDuration: Long, val hold: Long, private val random: Random = Random.Default,
    val assisted: Boolean = true, val capacity: Int = 0, private val incomingInterval: Int = 4,
    private val protectionMs: Long = AppSettings().heartRecoveryMs,
    trafficInterval: Int = 3,
    private val maxBirds: Int = 3, private val roundMs: Long = 120_000L,
    private val finalSpeed: Float = 1.6f,
    private val impactScale: Float = 3f, private val rollTurns: Float = 1f,
    private val islands: Boolean = false,
) {
    var pass = 1
        private set
    val incoming get() = !assisted && pass % incomingInterval == 0
    var duration = baseDuration
        private set
    private val flockLimit = if (assisted) maxBirds else minOf(maxBirds, capacity.coerceAtLeast(1))
    private var waveSize = if (islands) flockLimit else 1
    private val trafficPeriod = baseDuration * trafficInterval
    private var trafficClock = 0L
    private val trafficAge get() = trafficClock % trafficPeriod - (trafficPeriod - baseDuration)
    val trafficVisible get() = trafficAge >= 0
    /** Which crossing the plane or helicopter is on; each pass is a new object for the helper-label budget. */
    val trafficCrossing get() = trafficClock / trafficPeriod
    val plane get() = trafficCrossing % 2 == 0L
    val trafficX get() = trafficXAt(trafficAge, plane)
    val trafficY get() = if (plane) 476f else 350f
    private fun trafficXAt(age: Long, plane: Boolean): Float {
        val x = -130f + 2180f * age / baseDuration
        return if (plane) x else 1920f - x
    }
    private var animalWave = 0
    val flock get() = !incoming && (islands || waveSize > 1 || animalWave % 3 != 0)
    val birdCount get() = if (flock) waveSize else 0
    private val caught = BooleanArray(maxBirds)
    private val leadingBird get() = (0 until birdCount).firstOrNull { !caught[it] } ?: 0
    fun birdCaught(index: Int) = caught[index]
    private val firstApproach = random.nextInt(3)
    private val encounter get() = pass / incomingInterval - 1
    val hazard get() = PondHazard.entries[encounter.coerceAtLeast(0) % PondHazard.entries.size]
    private val approachColumn get() = (firstApproach + encounter + encounter / 3) % 3
    fun facing(index: Int) = if (islands && index % 2 != 0) -direction else direction
    fun birdX(index: Int, ms: Long = age) =
        ((destination + index) % 3 + 0.5f) * 640f + facing(index) * (ms.toFloat() / duration - 0.5f) * 510f

    fun takeoffPhase(index: Int, ms: Long = age) =
        ((ms.toFloat() / duration - index * 0.16f) / (1f - index * 0.16f)).coerceIn(0f, 1f)

    fun birdY(index: Int, ms: Long = age): Float {
        val phase = takeoffPhase(index, ms)
        val climb = 1f - (1f - phase) * (1f - phase)
        val altitude = 435f + ((destination + index) % 3) * 72f
        return 830f - climb * altitude + 10f * sin(phase * 4f * PI.toFloat())
    }

    fun birdFrame(index: Int): Int {
        val speciesRow = (animalWave + index) % 2
        val beat = ((age / 110L + index) % 4).toInt()
        return speciesRow * 3 + if (beat == 3) 1 else beat
    }

    private fun birdIn(cell: Int?): Int? = (0 until birdCount).firstOrNull { index ->
        !caught[index] && cell == laneAt(birdX(index), birdY(index))
    }

    var ammo = capacity
        private set
    var shots = 0
        private set
    var impacts = 0
        private set
    private var protectedMs = 0L
    var atRisk = true

    private fun takeHit() {
        if (atRisk && protectedMs == 0L) {
            impacts++
            protectedMs = protectionMs
        }
    }

    private var destination = random.nextInt(9)
    var direction = if (destination % 3 == 0) -1 else 1
        private set
    private val t get() = (if (tagged) taggedAt else age).toFloat() / duration
    private fun approach(phase: Float) = (phase / ((duration - hold).toFloat() / duration * 0.5f)).coerceIn(0f, 1f)

    // The sight, rendering and contact sweep all follow the same path, including late dives.
    private fun xAt(ms: Long): Float {
        val phase = ms.toFloat() / duration
        if (incoming) return 960f + (approachColumn - 1) * (495f + 235f * depth(phase)) + 45f * sin(phase * PI.toFloat())
        if (flock) return birdX(leadingBird, ms)
        if (!assisted) return -120f + 2160f * (if (direction > 0) phase else 1f - phase)
        val left = 1f - approach(phase)
        return ((destination % 3 + 0.5f) * 640f +
            direction * (-730f * left * left + 220f * (phase - 0.5f))).coerceIn(85f, 1835f)
    }

    private fun yAt(ms: Long): Float {
        val t = ms.toFloat() / duration
        if (flock) return birdY(leadingBird, ms)
        if (!incoming) return 300f + destination / 3 * 244f + 64f * (1f - approach(t)) - 38f * sin(PI.toFloat() * t)
        val depth = depth(t)
        val farY = when (hazard) {
            PondHazard.FLOAT -> 594f
            PondHazard.GOOSE -> 355f
            PondHazard.FROG -> 740f
        }
        val airborneOffset = when (hazard) {
            PondHazard.FLOAT -> 0f
            PondHazard.GOOSE -> -40f * sin(t * PI.toFloat())
            PondHazard.FROG -> -150f * kotlin.math.abs(sin(t * 2f * PI.toFloat()))
        }
        return farY + (1080f - 26f * perspective(t) - farY) * depth + airborneOffset * (1f - depth)
    }
    val x get() = xAt(if (tagged) taggedAt else age)
    val y get() = yAt(if (tagged) taggedAt else age)
    val lane get() = laneAt(x, y)
    private fun laneAt(x: Float, y: Float) = ((y - 178f) / 244f).toInt().coerceIn(0, 2) * 3 + (x / 640f).toInt().coerceIn(0, 2)
    var age = 0L
        private set
    var tagged = false
        private set
    private var taggedAt = 0L
    val burstProgress get() = ((age - taggedAt).toFloat() / hold).coerceIn(0f, 1f)
    var escaped = 0
        private set

    private val arrival get() = age + hold
    fun onTarget(cell: Int?): Boolean {
        if (cell == null || tagged || (!assisted && ammo == 0) || arrival > duration) return false
        if (flock) return birdIn(cell) != null
        return cell == lane && x in 0f..1920f && xAt(arrival) in 0f..1920f
    }

    var contact: PondBubble? = null
        private set
    val bubbles = mutableListOf<PondBubble>()
    private fun perspective(phase: Float) = impactScale / (impactScale + (1f - impactScale) * phase.coerceIn(0f, 1f))
    private fun depth(phase: Float) = (perspective(phase) - 1f) / (impactScale - 1f)
    val floatRadius get() = 26f * perspective(t)
    val floatRoll get() = direction * 360f * rollTurns * t
    fun sightX(cell: Int): Float {
        if (!onTarget(cell)) return (cell % 3 + 0.5f) * 640f
        return birdIn(cell)?.let { birdX(it, arrival) } ?: xAt(arrival)
    }
    fun sightY(cell: Int): Float {
        if (!onTarget(cell)) return 300f + cell / 3 * 244f
        return birdIn(cell)?.let { birdY(it, arrival) } ?: yAt(arrival)
    }

    /** The protected aircraft and the bubble both move during the shot. */
    private fun crossing(start: Long, plane: Boolean, step: Long, x: Float, y: Float, endX: Float, endY: Float): Float {
        if (start + step < 0L || start >= baseDuration) return Float.POSITIVE_INFINITY
        val rx = PondBubble.RADIUS + if (plane) 84f else 54f
        val ry = PondBubble.RADIUS + if (plane) 31f else 72f
        val cy = if (plane) 476f else 350f
        val from = maxOf(0L, start)
        val to = minOf(start + step, baseDuration)
        val begin = (from - start).toFloat() / step
        val end = (to - start).toFloat() / step
        val at = firstDiscContact(
            (x + (endX - x) * begin - trafficXAt(from, plane)) / rx, (y + (endY - y) * begin - cy) / ry,
            (x + (endX - x) * end - trafficXAt(to, plane)) / rx, (y + (endY - y) * end - cy) / ry, 1f,
        ) ?: return Float.POSITIVE_INFINITY
        return begin + (end - begin) * at
    }

    fun crossingRisk(cell: Int): Boolean = trafficAge + hold >= 0L &&
        crossing(trafficAge, plane, hold, muzzleX(cell), muzzleY(cell), sightX(cell), sightY(cell)).isFinite()

    private fun barrelScale(cell: Int) = (120f / kotlin.math.hypot(sightX(cell) - 960f, sightY(cell) - 1030f)).coerceAtMost(0.5f)
    fun muzzleX(cell: Int) = 960f + (sightX(cell) - 960f) * barrelScale(cell)
    fun muzzleY(cell: Int) = 1030f + (sightY(cell) - 1030f) * barrelScale(cell)

    fun shoot(cell: Int, move: DuckShotMove = DuckShotMove.KICK): Boolean {
        if (tagged || (!assisted && ammo == 0)) return false
        val startX = muzzleX(cell)
        val startY = muzzleY(cell)
        bubbles += PondBubble(startX, startY, (sightX(cell) - startX) / hold, (sightY(cell) - startY) / hold, move)
        shots++
        if (!assisted) ammo--
        return true
    }

    fun advance(dt: Long, onScreenContact: (PondScreenContact) -> Unit = {}, onTrafficHit: (PondBubble) -> Unit = {}, resolved: (PondBubble, Boolean) -> Unit = { _, _ -> }) {
        var remaining = dt
        while (remaining > 0) {
            val end = if (tagged) taggedAt + hold else duration
            val step = minOf(remaining, end - age, if (bubbles.isEmpty()) remaining else 16L)
            val oldAge = age
            val oldX = x
            val oldY = y
            protectedMs = (protectedMs - step).coerceAtLeast(0L)
            val trafficStart = trafficAge
            val crossingPlane = plane
            trafficClock += step
            age += step
            remaining -= step
            val iterator = bubbles.iterator()
            while (iterator.hasNext()) {
                val bubble = iterator.next()
                val startX = bubble.x
                val startY = bubble.y
                bubble.x += bubble.vx * step
                bubble.y += bubble.vy * step
                // Sweep the visible bubble relative to the moving body, including between frames.
                var firstContact = Float.POSITIVE_INFINITY
                var hitBird = -1
                for (index in 0 until (if (flock) birdCount else 1)) {
                    if (tagged || (flock && caught[index])) continue
                    val targetX = if (flock) birdX(index) else x
                    if (targetX !in 0f..1920f) continue
                    val targetY = if (flock) birdY(index) else y
                    val prevX = if (flock) birdX(index, oldAge) else oldX
                    val prevY = if (flock) birdY(index, oldAge) else oldY
                    val rx = bubble.radius + if (incoming) floatRadius * 0.91f else 67f
                    val ry = bubble.radius + if (incoming) floatRadius * 0.88f else if (flock) 60f else 37f
                    val ax = (startX - prevX) / rx
                    val ay = (startY - prevY) / ry
                    val entry = firstDiscContact(ax, ay, (bubble.x - targetX) / rx, (bubble.y - targetY) / ry, 1f)
                        ?: continue
                    if (entry in 0f..1f && entry < firstContact) {
                        firstContact = entry
                        hitBird = index
                    }
                }
                val crossing = crossing(trafficStart, crossingPlane, step, startX, startY, bubble.x, bubble.y)
                if (crossing.isFinite() && crossing <= firstContact) {
                    val entry = crossing
                    iterator.remove()
                    bubble.x = startX + (bubble.x - startX) * entry
                    bubble.y = startY + (bubble.y - startY) * entry
                    takeHit()
                    onTrafficHit(bubble)
                    continue
                }
                val hit = firstContact.isFinite()
                val outside = bubble.x < -bubble.radius || bubble.x > 1920f + bubble.radius || bubble.y < -bubble.radius || bubble.y > 1080f + bubble.radius
                if (hit || outside) {
                    iterator.remove()
                    if (hit) {
                        bubble.x = startX + (bubble.x - startX) * firstContact
                        bubble.y = startY + (bubble.y - startY) * firstContact
                        contact = bubble
                        taggedAt = age
                        if (flock) caught[hitBird] = true
                        tagged = !flock || (0 until birdCount).all { caught[it] }
                    }
                    resolved(bubble, hit)
                }
            }
            if (age == end && (!tagged || age >= taggedAt + hold)) {
                if (!tagged) {
                    escaped++
                    if (incoming) {
                        takeHit()
                        onScreenContact(PondScreenContact(hazard, x, y, floatRadius, floatRoll, age))
                    }
                }
                // Each pass has its own ammunition and targets. Resolve misses before refilling.
                bubbles.forEach { resolved(it, false) }
                bubbles.clear()
                pass++
                if (incoming) {
                    duration = baseDuration
                } else {
                    animalWave++
                    val progress = (trafficClock.toFloat() / roundMs).coerceIn(0f, 1f)
                    val speed = 1f + (finalSpeed - 1f) * progress
                    duration = (baseDuration / speed).toLong().coerceAtLeast(hold + 1)
                    waveSize = if (islands) flockLimit else (1 + (progress * maxBirds).toInt()).coerceAtMost(flockLimit)
                }
                caught.fill(false)
                ammo = capacity
                destination = (destination + random.nextInt(1, 9)) % 9
                direction = when (destination % 3) {
                    0 -> -1
                    2 -> 1
                    else -> if (random.nextBoolean()) 1 else -1
                }
                age = 0
                tagged = false
                contact = null
            }
        }
    }
}

internal object MallardArt {
    private var atlas: Bitmap? = null
    private val src = Rect()
    private val dest = RectF()
    private val brush = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

    fun draw(canvas: Canvas, context: Context?, x: Float, y: Float, radius: Float, frame: Int) {
        val resources = context?.resources ?: return
        val sheet = atlas ?: BitmapFactory.decodeResource(resources, R.drawable.duck_pond_mallard).also { atlas = it }
        val edge = sheet.width / 4
        val left = frame % 4 * edge
        val top = frame / 4 * edge
        src.set(left, top, left + edge, top + edge)
        dest.set(x - radius, y - radius, x + radius, y + radius)
        canvas.drawBitmap(sheet, src, dest, brush)
    }
}

internal class DuckPondGame(settings: AppSettings, sound: SoundFx, private val context: Context?, private val islands: Boolean = false) : TimedMotionGame(settings, sound), HeartRecoveryGame {
    override val kind = GameKind.DUCK_POND
    private val difficulty = settings.difficultyFor(kind)
    override val countdownCaption: String
        get() = if (islands) tr("Tag the whole flock for a bonus", "همهٔ پرنده‌های دسته را بزن و جایزه بگیر")
        else tr(
            "Aim with one hand. Kick or bump your hips to fire!",
            "با یک دست نشانه بگیر. با لگد یا حرکت لگن حباب بزن!",
        )
    private val chain = PondChain(settings.duckChainInterval)
    override val streak get() = chain.count
    override val scoreSound = null
    override fun updateHeartEligibility(eligible: Set<Int>) = Unit
    override fun updateHeartsAtRisk(atRisk: Boolean) { flight.atRisk = atRisk }
    private val tip = HandTrail()
    private val bubbler = decodeArt(R.drawable.duck_pond_bubbler, "duck_pond_bubbler")
    private val launcherBounds = RectF()
    private var shotTime = Long.MIN_VALUE / 2
    private var firedX = 0f
    private var firedY = 0f
    private val background = decodeArt(R.drawable.duck_pond_marsh, "duck_pond_marsh")
    private val netFloat = decodeArt(R.drawable.duck_pond_net_float, "duck_pond_net_float")
    private val trafficArt = decodeArt(R.drawable.duck_pond_air_traffic, "duck_pond_air_traffic")
    private val animals = decodeArt(R.drawable.duck_pond_animals, "duck_pond_animals")
    /** Fruit Punch-style see-through marsh under an evening wash, so the camera picture and skeleton read through. */
    private val stage = SeeThroughStage(settings.sceneryOpacityPercent, tint = 0x06100C, topAlpha = 0x50, bottomAlpha = 0x90, edgeAlpha = 0x90)

    private fun decodeArt(id: Int, name: String): Bitmap? {
        val ctx = context ?: return null
        return BitmapFactory.decodeResource(ctx.resources, id) ?: null.also {
            (ctx.applicationContext as? ActiveKidsApp)?.notices?.fallback(
                "duck-art-fallback-$name",
                tr("Duck Pond is using simplified artwork.", "برکه اردک‌ها از تصاویر ساده استفاده می‌کند."),
                "duck-pond", "load artwork", "missing or invalid bitmap", "simplified artwork", mapOf("asset" to name),
            )
        }
    }
    private val animalSrc = Rect()
    private val animalDst = RectF()
    private val floatBounds = RectF()
    private var splashAt = Long.MIN_VALUE / 2
    private var screenContact: PondScreenContact? = null
    private val impactShake = settings.duckImpactShake
    private val bounds = RectF(0f, 0f, 1920f, 1080f)
    private val middleFraction = settings.duckMiddlePercent / 100f
    private val flight = DuckFlight(
        (settings.duckFlightSeconds * 1000).toLong(), (settings.duckHoldSeconds * 1000).toLong(),
        assisted = difficulty == GameDifficulty.EASY,
        capacity = settings.duckShotsPerPass - if (difficulty == GameDifficulty.HARD) 1 else 0,
        trafficInterval = settings.duckTrafficInterval, roundMs = settings.roundSeconds * 1000L,
        finalSpeed = settings.duckFinalSpeed, islands = islands,
        maxBirds = settings.duckMaxBirds, impactScale = settings.duckImpactScale, rollTurns = settings.duckRollTurns,
        incomingInterval = settings.duckBalloonInterval, protectionMs = settings.heartRecoveryMs,
    )
    private val centerFraction = settings.duckCenterPercent / 100f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val controls = DuckControls(centerFraction, middleFraction, settings.duckKickPercent / 100f, settings.duckBumpPercent / 100f)
    private val aim get() = controls.aim
    internal val targetZone get() = flight.lane
    // Alternate unopposed approaches and deflections in the emulator playtest.
    internal val simulateShot get() = !flight.incoming || (flight.pass / latestSettings.duckBalloonInterval) % 2 == 0
    override val mistakes get() = flight.impacts
    private var shotCell = 4
    // Hip bumps need measured hips. An inferred hip position can follow an arm or shoulder lean.
    override fun extractPose(player: TrackedPlayer, transform: FrameTransform, visibility: Float) =
        player.motionPose(transform, visibility)

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        val pose = poses[0]
        val move = controls.update(pose)
        val hand = controls.pointingHand
        if (hand == null) tip.clear() else tip.record(hand.x, hand.y)
        var reward: SoundFx.Sfx? = null
        val wasIncoming = flight.incoming
        var scored = false

        flight.advance(dtMs, onScreenContact = { contact ->
            chain.reset()
            splashAt = playTimeMs
            screenContact = contact
            if (flight.atRisk) fx.shake(impactShake, flight.hold)
            cue(SoundFx.Sfx.POND_IMPACT)
        }, onTrafficHit = { bubble ->
            chain.reset()
            fx.popup(tr("Let it pass!", "بگذار رد شود!"), bubble.x.coerceIn(150f, 1770f), bubble.y, 0xFFFFDC88.toInt(), 60f, 800L)
            cue(SoundFx.Sfx.WARNING)
        }) { bubble, hit ->
            if (hit) {
                scored = true
                val complete = islands && flight.flock && flight.tagged && flight.birdCount > 1
                val points = chain.hit() + if (complete) flight.birdCount else 0
                if (complete) fx.confettiShower(GameSpace.WIDTH, 24)
                scores[0] += points
                reward = if (points >= 2) SoundFx.Sfx.POWERUP else SoundFx.Sfx.POP
                val color = if (points >= 2) 0xFFFFDB76.toInt() else 0xFFACFFF6.toInt()
                fx.burst(bubble.x, bubble.y, ParticleStyle.SPARKLE, 12, color, 260f, 14f, flight.hold)
                fx.popup(tr("+$points", "+${AppLocale.num(points)}"), bubble.x.coerceIn(70f, 1850f),
                    (bubble.y - 45f).coerceIn(217f, 902f), color, 57f, 700L)
            } else {
                chain.reset()
                fx.burst(bubble.x.coerceIn(30f, 1890f), bubble.y.coerceIn(145f, 990f),
                    ParticleStyle.RING, 1, 0x80CBF5FE.toInt(), size = bubble.radius, lifeMs = flight.hold)
            }
        }
        reward?.let { cue(it) }
        val cell = aim
        if (move != null && cell != null && flight.shoot(cell, move)) {
            shotCell = cell
            shotTime = playTimeMs
            val launched = flight.bubbles.last()
            firedX = launched.x - 960f
            firedY = launched.y - 1030f
            val source = if (move == DuckShotMove.HIP_BUMP) pose?.hipCenter else {
                listOfNotNull(pose?.leftLeg?.ankle, pose?.rightLeg?.ankle).minByOrNull { it.y }
            }
            if (source != null) fx.burst(source.x, source.y, ParticleStyle.RING, 1,
                0xFFFFD278.toInt(), size = 54f, lifeMs = flight.hold)
            cue(SoundFx.Sfx.BUBBLE_SHOT)
        }
        if (flight.incoming && !wasIncoming) {
            cue(SoundFx.Sfx.WARNING)
            if (hints.show("pond-${flight.hazard}", flight.pass)) {
                fx.popup(flight.hazard.warning, flight.x, flight.y - 70f, Color.WHITE, 38f, 950L)
            }
        }
        return scored
    }

    override fun drawPlay(canvas: Canvas) {
        paint.color = Color.WHITE
        (chapterBackdrop ?: background)?.let {
            paint.alpha = stage.sceneryAlpha
            canvas.drawBitmap(it, null, bounds, paint)
            paint.alpha = 255
        }
        stage.shade(canvas)
        drawWater(canvas)
        if (flight.assisted) {
            for (cell in 0 until 9) {
                val left = cell % 3 * 640f
                val top = 178f + cell / 3 * 244f
                val selected = aim == cell
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = if (selected) 6f else 2f
                paint.color = if (selected) 0xFF92FFDE.toInt() else 0x33F8EDCA
                canvas.drawRoundRect(left + 6f, top + 5f, left + 634f, top + 239f, 24f, 24f, paint)
            }
            paint.style = Paint.Style.FILL
        }
        controls.pointingHand?.let {
            tip.draw(canvas, 0xFF4CF6DC.toInt(), 19f)
            paint.color = 0xAA63FFF3.toInt()
            canvas.drawCircle(it.x, it.y, 22f, paint)
        }
        val x = flight.x
        val y = flight.y
        val inForeground = flight.incoming && !flight.tagged && y + flight.floatRadius >= 934f
        if (flight.flock && !flight.tagged) {
            for (i in 0 until flight.birdCount) {
                if (flight.birdCaught(i)) continue
                val cx = flight.birdX(i)
                val cy = flight.birdY(i)
                val lift = flight.takeoffPhase(i)
                if (lift < .5f) {
                    val waterX = flight.birdX(i, (i * .16f * flight.duration).toLong())
                    val spread = 52f + 210f * lift
                    paint.color = Color.argb((130f * (1f - lift * 2f)).toInt(), 193, 244, 255)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 4f
                    canvas.drawOval(waterX - spread, 862f - spread * .19f, waterX + spread, 862f + spread * .19f, paint)
                    paint.style = Paint.Style.FILL
                    for (drop in 0..7) {
                        val rise = 1f - (lift * 4f - 1f) * (lift * 4f - 1f)
                        canvas.drawCircle(waterX + (drop - 3.5f) * spread * .35f, 853f - rise * (40f + drop % 3 * 25f), 6f, paint)
                    }
                }
                drawAnimal(canvas, flight.birdFrame(i), cx, cy, 112f, flight.facing(i).toFloat())
            }
        } else if (!flight.tagged) {
            val t = flight.age.toFloat() / flight.duration
            val wingFrame = if (flight.assisted && t > 0.72f) 2 else ((flight.age / 75) % 8).toInt()
            if (flight.incoming) {
                val radius = flight.floatRadius
                if (flight.hazard != PondHazard.GOOSE) {
                    val surface = y + radius * 0.74f
                    paint.color = 0x60304D49
                    canvas.drawOval(x - radius, surface - radius * 0.16f, x + radius, surface + radius * 0.18f, paint)
                    paint.style = Paint.Style.STROKE
                    paint.strokeWidth = 2f + radius * 0.02f
                    paint.color = 0x99E3F7EA.toInt()
                    canvas.drawArc(x - 1.45f * radius, surface - radius * 0.24f,
                        x + 1.45f * radius, surface + radius * 0.32f, 12f, 156f, false, paint)
                    paint.style = Paint.Style.FILL
                }
                if (!inForeground) drawHazard(canvas, x, y, radius, flight.floatRoll)
            } else canvas.withSave {
                translate(x, y)
                scale(flight.direction.toFloat(), 1f)
                rotate(-14f * (1f - t) + 8f * sin(t * PI.toFloat()))
                MallardArt.draw(this, context, 0f, 0f, 112f, wingFrame)
            }
        } else {
            val burst = flight.burstProgress
            if (flight.incoming) {
                drawHazard(canvas, x + flight.direction * 240f * burst, y - 160f * sin(burst * PI.toFloat()),
                    flight.floatRadius * (1f - burst), flight.floatRoll + flight.direction * 95f * burst)
            } else if (!flight.flock) canvas.withSave {
                translate(x, y + 36f * burst)
                scale(flight.direction.toFloat(), 1f)
                rotate(24f * burst)
                MallardArt.draw(this, context, 0f, 0f, 112f * (1f - burst), 2)
            }
        }
        if (flight.trafficVisible) drawTraffic(canvas)
        val cell = aim ?: shotCell
        val risk = aim != null && !flight.tagged && flight.crossingRisk(cell)
        if (aim != null && !flight.tagged) {
            val locked = flight.onTarget(cell)
            val cx = flight.sightX(cell)
            val cy = flight.sightY(cell)
            val radius = if (locked) 62f else 32f
            val tint = when {
                risk -> 0xFFFF805B.toInt()
                locked -> 0xFFFFDF75.toInt()
                else -> Color.WHITE
            }
            val mx = flight.muzzleX(cell)
            val my = flight.muzzleY(cell)
            val phase = (playTimeMs % flight.hold).toFloat() / flight.hold
            for (i in 0 until 8) {
                val t = (i + phase) / 9f
                paint.color = androidx.core.graphics.ColorUtils.setAlphaComponent(tint, 138)
                canvas.drawCircle(mx + (cx - mx) * t, my + (cy - my) * t, 5.5f - 2f * t, paint)
            }
            paint.style = Paint.Style.STROKE
            for (i in 0..3) {
                val angle = 90f * i + 19f
                for (outline in 0..1) {
                    paint.color = if (outline == 0) 0xFF19383F.toInt() else tint
                    paint.strokeWidth = if (outline == 0) 12f else 6f
                    canvas.drawArc(cx - radius, cy - radius, cx + radius, cy + radius, angle, 52f, false, paint)
                }
            }
            paint.style = Paint.Style.FILL
            paint.color = tint
            if (risk) ArcadeArt.drawDisplayText(canvas, "!", cx, cy + 21f, 65f, tint)
            else canvas.drawCircle(cx, cy, 6f, paint)
        }
        val kickback = (1f - (playTimeMs - shotTime).toFloat() / flight.hold).coerceIn(0f, 1f)
        val follow = kickback * kickback
        val dx = (flight.muzzleX(cell) - 960f) * (1f - follow) + firedX * follow
        val dy = (flight.muzzleY(cell) - 1030f) * (1f - follow) + firedY * follow
        canvas.withSave {
            translate(960f, 1030f)
            rotate(Math.toDegrees(kotlin.math.atan2(dx, -dy).toDouble()).toFloat())
            val length = kotlin.math.hypot(dx, dy)
            val recoil = 16f * sin(kickback * PI.toFloat())
            val top = -length - 16f + recoil
            if (bubbler != null) {
                launcherBounds.set(-113f, top, 117f, top + 230f)
                paint.color = Color.WHITE
                drawBitmap(bubbler, null, launcherBounds, paint)
            } else {
                paint.color = 0xFF32CCBB.toInt()
                drawRoundRect(-34f, top, 34f, 3f, 16f, 16f, paint)
                paint.color = 0xFFFFC663.toInt()
                drawOval(-49f, top, 49f, top + 30f, paint)
            }
        }
        for (bubble in flight.bubbles) {
            val speed = kotlin.math.hypot(bubble.vx, bubble.vy)
            val tail = if (bubble.vy == 0f) 0f else minOf(bubble.radius * 3f / speed, (bubble.y - bubble.originY) / bubble.vy)
            paint.color = 0xBBEAFFFF.toInt()
            paint.strokeWidth = 11f
            canvas.drawLine(bubble.x - bubble.vx * tail, bubble.y - bubble.vy * tail, bubble.x, bubble.y, paint)
            paint.color = 0xFF154B60.toInt()
            canvas.drawCircle(bubble.x, bubble.y, bubble.radius, paint)
            paint.color = 0xFF79E7F5.toInt()
            canvas.drawCircle(bubble.x, bubble.y, bubble.radius - 4f, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(bubble.x - 6f, bubble.y - 7f, 6f, paint)
        }
        val cue = when {
            !flight.assisted && flight.ammo == 0 -> tr("Reload on next pass", "نوبت بعد پر می‌شود")
            !controls.feetVisible -> tr("Show hips and feet", "لگن و پاها را نشان بده")
            risk -> tr("Wait for clear sky", "صبر کن تا رد شود")
            aim == null -> tr("Point with one hand", "با یک دست نشانه بگیر")
            !controls.ready -> tr("Return to centre", "به وسط برگرد")
            hints.show("pond-fire", flight.pass) -> tr("Kick or hip bump", "لگد یا حرکت لگن")
            else -> null
        }
        if (cue != null) {
            ArcadeArt.drawGlassPill(canvas, 48f, 934f, 594f, 1014f, 28f, 0xDD18393B.toInt(), 0xFFBEDCCA.toInt(), 2f)
            ArcadeArt.drawOutlinedText(canvas, cue, 321f, 988f, 36f, Color.WHITE)
        } else if (chain.interval > 0 && chain.count > 0) {
            val progress = (chain.count - 1) % chain.interval + 1
            for (i in 0 until chain.interval) {
                paint.color = if (i < progress) 0xFFFFD667.toInt() else 0x880A2737.toInt()
                canvas.drawCircle(94f + 52f * i, 976f, 18f, paint)
                paint.color = Color.WHITE
                canvas.drawCircle(89f + 52f * i, 970f, 5f, paint)
            }
            ArcadeArt.drawOutlinedText(canvas, tr("+2", "+۲"), 110f + 52f * chain.interval, 989f, 34f, Color.WHITE)
        }
        if (!flight.assisted) {
            ArcadeArt.drawGlassPill(canvas, 1450f, 934f, 1872f, 1020f, 30f, 0xDD18393B.toInt(), 0xFFFFC663.toInt(), 2f)
            ArcadeArt.drawOutlinedText(
                canvas,
                tr("BUBBLES  ${flight.ammo} / ${flight.capacity}", "حباب  ${AppLocale.num(flight.ammo)} / ${AppLocale.num(flight.capacity)}"),
                1661f, 992f, 39f, Color.WHITE,
            )
        }
        if (inForeground) drawHazard(canvas, x, y, flight.floatRadius, flight.floatRoll)
        val splash = (playTimeMs - splashAt).toFloat() / flight.hold
        val contact = screenContact
        if (contact != null && splash < 1f) {
            val fade = 1f - splash
            paint.color = Color.argb((65 * fade * fade).toInt(), 198, 239, 249)
            canvas.drawRect(bounds, paint)
            canvas.withSave {
                scale(1f + 0.12f * fade, 1f - 0.15f * fade, contact.x, contact.y)
                drawHazard(this, contact.x, contact.y + splash * contact.radius * 2f,
                    contact.radius, contact.roll, contact.hazard, contact.age)
            }
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 14f * fade
            paint.color = Color.argb((220 * fade).toInt(), 204, 246, 255)
            canvas.drawCircle(contact.x, contact.y, contact.radius * (1f + splash * 3f), paint)
            paint.style = Paint.Style.FILL
            for (i in 0..10) {
                val angle = (i + 1) * PI.toFloat() / 12f
                val distance = contact.radius * (0.65f + splash * (2f + i % 3))
                val dx = kotlin.math.cos(angle) * distance
                val dy = -sin(angle) * distance + splash * splash * 64f
                canvas.drawCircle(contact.x + dx, contact.y + dy, (6f + i % 4) * fade, paint)
            }
        }
    }

    private fun drawWater(canvas: Canvas) {
        val time = playTimeMs / 1000f
        for (i in 0..36) {
            val angle = i * 1.8f + time * (1.4f + i % 3)
            val x = 160f + (i * 337f) % 1600f + sin(angle) * 12f
            val y = 718f + (i * 67f) % 198f
            val light = (sin(angle * .8f) + 1f) / 2f
            paint.color = Color.argb((light * stage.sceneryAlpha * .53f).toInt(), 255, 239, 181)
            val width = 6f + light * (10f + i % 6 * 4f)
            canvas.drawOval(x - width, y, x + width, y + 3f + light, paint)
        }
    }

    private fun drawTraffic(canvas: Canvas) {
        val sheet = trafficArt ?: return
        val cx = flight.trafficX
        val cy = flight.trafficY
        val edge = sheet.width / 2
        val left = if (flight.plane) 0 else edge
        animalSrc.set(left, 0, left + edge, edge)
        animalDst.set(cx - 102f, cy - 102f, cx + 102f, cy + 102f)
        paint.color = Color.WHITE
        canvas.drawBitmap(sheet, animalSrc, animalDst, paint)
        paint.color = 0xFFE8614E.toInt()
        canvas.drawCircle(cx + 69f, cy - 59f, 23f, paint)
        paint.color = Color.WHITE
        canvas.drawRoundRect(cx + 54f, cy - 64f, cx + 84f, cy - 54f, 4f, 4f, paint)
        if (!hints.show("duck-traffic", flight.trafficCrossing)) return
        ArcadeArt.drawGlassPill(canvas, cx - 64f, cy - 146f, cx + 64f, cy - 95f, 20f,
            0xFF77292D.toInt(), Color.WHITE, 3f)
        ArcadeArt.drawDisplayText(canvas, tr("SKIP", "نزن"), cx, cy - 109f, 33f, Color.WHITE)
    }

    private fun drawAnimal(canvas: Canvas, frame: Int, x: Float, y: Float, radius: Float, facing: Float) {
        val sheet = animals ?: return
        val edge = sheet.width / 3
        val left = frame % 3 * edge
        val top = frame / 3 * edge
        animalSrc.set(left, top, left + edge, top + edge)
        animalDst.set(-radius, -radius, radius, radius)
        paint.color = Color.WHITE
        canvas.withSave {
            translate(x, y)
            scale(facing, 1f)
            drawBitmap(sheet, animalSrc, animalDst, paint)
        }
    }

    private fun drawHazard(canvas: Canvas, x: Float, y: Float, radius: Float, angle: Float,
        hazard: PondHazard = flight.hazard, age: Long = flight.age) {
        if (hazard != PondHazard.FLOAT) {
            val frog = hazard == PondHazard.FROG
            val frame = if (frog) 8 else 6 + ((age / 165L) % 2).toInt()
            drawAnimal(canvas, frame, x, y, radius * 1.2f, 1f)
            return
        }
        val bitmap = netFloat ?: return
        val width = radius * bitmap.width / bitmap.height
        floatBounds.set(-width, -radius, width, radius)
        paint.color = Color.WHITE
        canvas.withSave {
            translate(x, y)
            rotate(angle)
            drawBitmap(bitmap, null, floatBounds, paint)
        }
    }
}
