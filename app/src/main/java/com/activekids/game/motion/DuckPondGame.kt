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
    val radius = 22f
}

internal enum class PondHazard(private val enWarning: String, private val faWarning: String) {
    FLOAT("Incoming float!", "شناور در حال نزدیک شدن!"),
    GOOSE("Goose swoop!", "حمله غاز!"),
    FROG("Incoming frog!", "قورباغه می‌آید!");

    val warning: String get() = tr(enWarning, faWarning)
}

/** Earliest bubble contact with a moving ellipse during one simulation step. */
private fun contactFraction(ax: Float, ay: Float, dx: Float, dy: Float): Float {
    val c = ax * ax + ay * ay - 1f
    if (c <= 0f) return 0f
    val lengthSq = dx * dx + dy * dy
    val dot = ax * dx + ay * dy
    val discriminant = dot * dot - lengthSq * c
    if (lengthSq == 0f || discriminant < 0f) return Float.POSITIVE_INFINITY
    val entry = (-dot - kotlin.math.sqrt(discriminant)) / lengthSq
    return if (entry in 0f..1f) entry else Float.POSITIVE_INFINITY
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
) {
    var pass = 1
        private set
    val incoming get() = !assisted && pass % incomingInterval == 0
    var duration = baseDuration
        private set
    private var waveSize = 1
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
    val flock get() = !incoming && (waveSize > 1 || animalWave % 3 != 0)
    val birdCount get() = if (flock) waveSize else 0
    private val caught = BooleanArray(maxBirds)
    private val leadingBird get() = (0 until birdCount).firstOrNull { !caught[it] } ?: 0
    fun birdCaught(index: Int) = caught[index]
    private val firstApproach = random.nextInt(3)
    private val encounter get() = pass / incomingInterval - 1
    val hazard get() = PondHazard.entries[encounter.coerceAtLeast(0) % PondHazard.entries.size]
    private val approachColumn get() = (firstApproach + encounter + encounter / 3) % 3
    fun birdX(index: Int, ms: Long = age) =
        ((destination + index) % 3 + 0.5f) * 640f + direction * (ms.toFloat() / duration - 0.5f) * 510f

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
    private var destination = random.nextInt(9)
    var direction = if (destination % 3 == 0) -1 else 1
        private set
    private val t get() = (if (tagged) taggedAt else age).toFloat() / duration
    // Approach from the neighboring column, then coast through the destination.
    private val approach get() = (t / ((duration - hold).toFloat() / duration * 0.5f)).coerceIn(0f, 1f)
    val x: Float get() {
        if (incoming) return 960f + (approachColumn - 1) * (495f + 235f * approachDepth) + 45f * sin(t * PI.toFloat())
        if (flock) return birdX(leadingBird)
        if (!assisted) {
            val progress = if (direction > 0) t else 1f - t
            return -120f + 2160f * progress
        }
        return ((destination % 3 + 0.5f) * 640f +
        direction * (-730f * (1f - approach) * (1f - approach) + 220f * (t - 0.5f))).coerceIn(85f, 1835f)
    }
    val y get() = if (incoming) incomingY else if (flock) birdY(leadingBird) else 300f + destination / 3 * 244f + 64f * (1f - approach) - 38f * sin(PI.toFloat() * t)
    private val incomingY: Float get() {
        val depth = approachDepth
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
        return farY + (1080f - floatRadius - farY) * depth + airborneOffset * (1f - depth)
    }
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

    fun onTarget(cell: Int?) = !tagged && (assisted || ammo > 0) && (if (flock) birdIn(cell) != null else cell == lane) && x in 0f..1920f

    var contact: PondBubble? = null
        private set
    val bubbles = mutableListOf<PondBubble>()
    // Perspective projection as the float travels from the far bank to the camera.
    private val perspective get() = impactScale / (impactScale + (1f - impactScale) * t.coerceIn(0f, 1f))
    private val approachDepth get() = (perspective - 1f) / (impactScale - 1f)
    val floatRadius get() = 26f * perspective
    val floatRoll get() = direction * 360f * rollTurns * t
    fun sightX(cell: Int): Float {
        if (!onTarget(cell)) return (cell % 3 + 0.5f) * 640f
        birdIn(cell)?.let { return birdX(it, (age + hold).coerceAtMost(duration)) }
        val lead = if (!assisted && !incoming) direction * 2160f * hold / duration else 0f
        return (x + lead).coerceIn(0f, 1920f)
    }
    fun sightY(cell: Int) = if (onTarget(cell)) birdIn(cell)?.let { birdY(it, age + hold) } ?: y else 300f + cell / 3 * 244f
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
                    val dx = (bubble.x - targetX) / rx - ax
                    val dy = (bubble.y - targetY) / ry - ay
                    val entry = contactFraction(ax, ay, dx, dy)
                    if (entry in 0f..1f && entry < firstContact) {
                        firstContact = entry
                        hitBird = index
                    }
                }
                if (trafficStart >= 0) {
                    val rx = bubble.radius + if (crossingPlane) 84f else 54f
                    val ry = bubble.radius + if (crossingPlane) 31f else 72f
                    val prev = trafficXAt(trafficStart, crossingPlane)
                    val next = trafficXAt(trafficStart + step, crossingPlane)
                    val cy = if (crossingPlane) 476f else 350f
                    val ax = (startX - prev) / rx
                    val ay = (startY - cy) / ry
                    val entry = contactFraction(ax, ay, (bubble.x - next) / rx - ax, (bubble.y - startY) / ry)
                    if (entry.isFinite() && entry <= firstContact) {
                        iterator.remove()
                        bubble.x = startX + (bubble.x - startX) * entry
                        bubble.y = startY + (bubble.y - startY) * entry
                        if (protectedMs == 0L) {
                            impacts++
                            protectedMs = protectionMs
                        }
                        onTrafficHit(bubble)
                        continue
                    }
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
                        if (protectedMs == 0L) {
                            impacts++
                            protectedMs = protectionMs
                        }
                        onScreenContact(PondScreenContact(hazard, x, y, floatRadius, floatRoll, age))
                    }
                }
                pass++
                if (incoming) {
                    duration = baseDuration
                } else {
                    animalWave++
                    val progress = (trafficClock.toFloat() / roundMs).coerceIn(0f, 1f)
                    val speed = 1f + (finalSpeed - 1f) * progress
                    duration = (baseDuration / speed).toLong().coerceAtLeast(hold + 1)
                    waveSize = (1 + (progress * maxBirds).toInt()).coerceAtMost(maxBirds)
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

internal class DuckPondGame(settings: AppSettings, sound: SoundFx, private val context: Context?) : TimedMotionGame(settings, sound) {
    override val kind = GameKind.DUCK_POND
    private val difficulty = settings.difficultyFor(kind)
    override val countdownCaption: String
        get() = tr(
            "Aim with one hand. Kick or bump your hips to fire!",
            "با یک دست نشانه بگیر. با لگد یا حرکت لگن حباب بزن!",
        )
    override val scoreSound = SoundFx.Sfx.POP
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
        finalSpeed = settings.duckFinalSpeed,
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
        val move = controls.update(poses[0])
        val previousMisses = flight.escaped
        val wasIncoming = flight.incoming
        var scored = false
        var screenHit = false
        flight.advance(dtMs, onScreenContact = { contact ->
            screenHit = true
            splashAt = playTimeMs
            screenContact = contact
            fx.shake(impactShake, flight.hold)
            cue(SoundFx.Sfx.POND_IMPACT)
        }, onTrafficHit = { bubble ->
            fx.popup(tr("Let it pass!", "بگذار رد شود!"), bubble.x.coerceIn(150f, 1770f), bubble.y, 0xFFFFDC88.toInt(), 60f, 800L)
            cue(SoundFx.Sfx.WARNING)
        }) { bubble, hit ->
            if (hit) {
                scored = true
                scores[0]++
                fx.popup(
                    if (bubble.move == DuckShotMove.HIP_BUMP) tr("Hip pop! +1", "ضربه لگن! +۱") else tr("+1", "+۱"),
                    bubble.x, bubble.y - 65f, Color.WHITE, 78f, 800L,
                )
            } else {
                fx.popup(
                    tr("MISS", "خطا!"),
                    bubble.x.coerceIn(120f, 1800f), bubble.y.coerceIn(225f, 880f),
                    0xFFFFCE88.toInt(), 64f, 700L,
                )
            }
        }
        val cell = aim
        if (move != null && cell != null && flight.shoot(cell, move)) {
            shotCell = cell
            cue(SoundFx.Sfx.BUBBLE_SHOT)
        }
        if (flight.incoming && !wasIncoming) {
            cue(SoundFx.Sfx.WARNING)
            fx.popup(flight.hazard.warning, flight.x, flight.y - 70f, Color.WHITE, 58f, 950L)
        }
        if (flight.escaped > previousMisses && !screenHit) {
            cue(SoundFx.Sfx.WHOOSH)
            fx.popup(tr("Flew away", "پرید رفت!"), 960f, 390f, 0xFFFFE7B3.toInt(), 52f, 800L)
        }
        return scored
    }

    override fun drawPlay(canvas: Canvas) {
        paint.color = Color.WHITE
        background?.let {
            paint.alpha = stage.sceneryAlpha
            canvas.drawBitmap(it, null, bounds, paint)
            paint.alpha = 255
        }
        stage.shade(canvas)
        for (cell in 0 until 9) {
            val left = cell % 3 * 640f
            val top = 178f + cell / 3 * 244f
            val selected = flight.assisted && aim == cell
            // Unselected cells stay a faint guide so the marsh and the player read through, like Fruit Punch's stall.
            paint.color = if (selected) 0x6652EED1 else 0x0C15333C
            canvas.drawRoundRect(left + 6f, top + 5f, left + 634f, top + 239f, 24f, 24f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = if (selected) 7f else 2f
            paint.color = if (selected) 0xFF92FFDE.toInt() else 0x33F8EDCA
            canvas.drawRoundRect(left + 6f, top + 5f, left + 634f, top + 239f, 24f, 24f, paint)
            paint.style = Paint.Style.FILL
        }
        val x = flight.x
        val y = flight.y
        val inForeground = flight.incoming && !flight.tagged && y + flight.floatRadius >= 934f
        if (flight.flock && !flight.tagged) {
            for (i in 0 until flight.birdCount) {
                if (flight.birdCaught(i)) continue
                val cx = flight.birdX(i)
                val cy = flight.birdY(i)
                drawAnimal(canvas, flight.birdFrame(i), cx, cy, 112f, flight.direction.toFloat())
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
            flight.contact?.let { impact ->
                paint.color = Color.argb((255 * (1f - burst)).toInt(), 148, 249, 255)
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 5f
                canvas.drawCircle(impact.x, impact.y, impact.radius * (1f + burst), paint)
                paint.style = Paint.Style.FILL
            }
            paint.color = 0xAAADFFF3.toInt()
            for (i in 0 until 8) {
                val angle = i * PI / 4
                val distance = 55f + 85f * burst
                canvas.drawCircle(x + kotlin.math.cos(angle).toFloat() * distance, y + sin(angle).toFloat() * distance, 20f - 12f * burst, paint)
            }
            ArcadeArt.drawDisplayText(canvas, if (flight.incoming) tr("Deflected!", "دفع شد!") else tr("POP!", "تق!"), x, y + 15f, 46f, Color.WHITE)
        }
        if (flight.trafficVisible) drawTraffic(canvas)
        val cell = aim ?: shotCell
        if (aim != null && !flight.tagged) {
            val locked = flight.onTarget(cell)
            val cx = flight.sightX(cell)
            val cy = flight.sightY(cell)
            val radius = if (locked) 84f else 33f
            paint.style = Paint.Style.STROKE
            paint.color = 0xFF19383F.toInt()
            paint.strokeWidth = 10f
            canvas.drawCircle(cx, cy, radius, paint)
            paint.color = if (locked) 0xFFFFD65C.toInt() else Color.WHITE
            paint.strokeWidth = 5f
            canvas.drawCircle(cx, cy, radius, paint)
            paint.style = Paint.Style.FILL
        }
        // A foreshortened toy launcher. The muzzle shifts and rises with the selected row.
        val dx = flight.muzzleX(cell) - 960f
        val dy = flight.muzzleY(cell) - 1030f
        canvas.withSave {
            translate(960f, 1030f)
            rotate(Math.toDegrees(kotlin.math.atan2(dx, -dy).toDouble()).toFloat())
            val length = kotlin.math.hypot(dx, dy)
            paint.color = 0xFF173E56.toInt()
            drawRoundRect(-46f, -length, 46f, 30f, 24f, 24f, paint)
            paint.color = 0xFF32CCBB.toInt()
            drawRoundRect(-34f, -length, 34f, 3f, 16f, 16f, paint)
            paint.color = 0xFFFFC663.toInt()
            drawOval(-49f, -length - 13f, 49f, -length + 17f, paint)
            paint.color = 0xFF173E56.toInt()
            drawOval(-33f, -length - 6f, 33f, -length + 8f, paint)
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
            !flight.assisted && flight.ammo == 0 -> tr("Reload on next pass", "در نوبت بعد پر می‌شود")
            !controls.feetVisible -> tr("Show hips and both feet", "لگن و پاها را نشان بده")
            aim == null -> tr("Point with one hand", "با یک دست نشانه بگیر")
            !controls.ready -> tr("Stand centered to reload", "صاف بایست تا آماده شوی")
            flight.tagged -> tr("Tagged!", "زدی!")
            else -> tr("Kick or hip bump to fire", "لگد یا ضربه لگن بزن")
        }
        ArcadeArt.drawGlassPill(canvas, 48f, 934f, 665f, 1020f, 30f, 0xDD18393B.toInt(), 0xFFBEDCCA.toInt(), 2f)
        ArcadeArt.drawOutlinedText(canvas, cue, 356f, 992f, 40f, Color.WHITE)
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
