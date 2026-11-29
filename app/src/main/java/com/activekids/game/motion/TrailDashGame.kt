package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.ParticleStyle
import com.activekids.pose.FrameTransform
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin

internal class TrailDashGame(
    settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    private val leadCharacter: TrailCharacter = TrailCharacter.DASH,
    private val campaign: Boolean = true,
    startZone: TrailZone = TrailZone.EMERALD_COAST,
    roundDurationMs: Long = settings.roundSeconds * 1000L,
) : TimedMotionGame(settings.copy(maxPlayers = settings.maxPlayers.coerceAtMost(2)), sound, roundDurationMs) {
    override val kind = GameKind.TRAIL_DASH
    override val scoreSound = SoundFx.Sfx.CLEAR
    override val countdownCaption = "Stand centered • Lean or Step, Jump, Slide & Raise Hand!"
    override val showPlayerScorePills = false

    private val jumpDurationMs = (settings.runnerJumpSeconds * 1000f).toLong()
    private val assets = TrailDashAssets.load(context)
    private val trail = TrailDashLogic(
        approachMs = (settings.runnerApproachSeconds * 1000f).toLong(),
        spacingMs = (settings.runnerSpacingSeconds * 1000f).toLong(),
        stepFraction = settings.runnerStepPercent / 100f,
        jumpFraction = settings.runnerJumpPercent / 100f,
        jumpMs = jumpDurationMs,
        enableAdvancedFeatures = true,
        centerHoldMs = settings.runnerCenterHoldMs.toLong(),
        heartIntervalMs = settings.runnerHeartIntervalSeconds * 1000L,
        heartProtectionMs = settings.runnerHeartProtectionSeconds * 1000L,
        crossTrackExtraMs = (settings.runnerCrossTrackExtraSeconds * 1000f).toLong(),
        obstacleCueMs = (settings.runnerObstacleCueSeconds * 1000f).toLong(),
        campaignDurationMs = if (campaign) settings.roundSeconds * 1000L else null,
        startZone = startZone,
    )
    val retryZone: TrailZone?
        get() = trail.currentZone.takeIf { campaign && it != TrailZone.EMERALD_COAST }

    fun updateHeartEligibility(eligible: Set<Int>) {
        trail.runnersMissingHearts = eligible
    }

    override val mistakes get() = trail.runners.sumOf { it.collisions }
    override val playerMistakes get() = trail.runners.associate { it.slot to it.collisions }
    override val streak get() = trail.runners.filterNot { it.eliminated }.maxOfOrNull { it.streak } ?: 0
    override val wave get() = trail.wave
    override val feverActive get() = trail.runners.any { !it.eliminated && (it.boostMs > 0L || it.turboActive(true)) }
    override val feverPillLabel
        get() = when {
            trail.runners.any { !it.eliminated && it.boostMs > 0L } -> "BOOST ×2"
            trail.runners.any { !it.eliminated && it.turboActive(true) } -> "SUPER ×2"
            else -> null
        }

    override fun onPlayersEliminated(newlyEliminated: Set<Int>) {
        trail.setEliminated(eliminatedSlots)
        for (slot in newlyEliminated) {
            val r = trail.runner(slot) ?: continue
            val rx = trackX(r.visualLaneOffset, 1f)
            fx.shake(14f, 240L)
            fx.burst(rx, RUNNER_Y - 90f, ParticleStyle.SPARKLE, 18, 0xFFFB7185.toInt(), 380f, 15f, 650L)
            fx.popup("P${slot + 1} OUT OF HEARTS!", rx, RUNNER_Y - 245f, 0xFFFCA5A5.toInt(), 46f, 1200L)
        }
    }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val crestPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        textSkewX = -0.22f
    }
    private val crestOutline = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        textAlign = Paint.Align.CENTER
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD_ITALIC)
        textSkewX = -0.22f
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
        color = 0xEE080E1E.toInt()
    }

    private val path = Path()
    private val kerbPathEven = Path()
    private val kerbPathOdd = Path()
    private val wallPath = Path()
    private val clipPath = Path()
    private val rect = RectF()
    private val srcRect = Rect()
    private val dashMatrix = Matrix()
    private val shaderMatrix = Matrix()
    private val dashSrcPts = FloatArray(8)
    private val dashDstPts = FloatArray(8)

    private val roadPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private var cachedRoadZone: TrailZone? = null
    private var cachedRoadShader: BitmapShader? = null
    private var cachedRailZone: TrailZone? = null
    private var cachedOuterRailShader: LinearGradient? = null
    private var cachedInnerRailShader: LinearGradient? = null

    private val unitGlowShaderP1 = LinearGradient(0f, 0f, 0f, 1f, Color.TRANSPARENT, 0x4E38BDF8.toInt(), Shader.TileMode.CLAMP)
    private val unitGlowShaderP2 = LinearGradient(0f, 0f, 0f, 1f, Color.TRANSPARENT, 0x4EFACC15.toInt(), Shader.TileMode.CLAMP)
    private val unitGlowShaderBoost = LinearGradient(0f, 0f, 0f, 1f, Color.TRANSPARENT, 0x6238BDF8.toInt(), Shader.TileMode.CLAMP)
    private val unitRibbonShaderP1 = LinearGradient(0f, 0f, 0f, 1f, 0x9938BDF8.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP)
    private val unitRibbonShaderP1Boost = LinearGradient(0f, 0f, 0f, 1f, 0xCC38BDF8.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP)
    private val unitRibbonShaderP2 = LinearGradient(0f, 0f, 0f, 1f, 0x99FACC15.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP)
    private val unitRibbonShaderP2Boost = LinearGradient(0f, 0f, 0f, 1f, 0xCCFACC15.toInt(), Color.TRANSPARENT, Shader.TileMode.CLAMP)
    private val ladderShader = LinearGradient(RAIL_X, RAIL_TOP, RAIL_X, RAIL_BOT, 0xFFEC4899.toInt(), 0xFFFACC15.toInt(), Shader.TileMode.CLAMP)

    private val roadVerts = FloatArray((TRACK_SLICES + 1) * TRACK_COLS * 2)
    private val roadTexs = FloatArray((TRACK_SLICES + 1) * TRACK_COLS * 2)
    private val roadColors = IntArray((TRACK_SLICES + 1) * TRACK_COLS)
    private val roadIndices = ShortArray(TRACK_SLICES * (TRACK_COLS - 1) * 6).apply {
        var ptr = 0
        for (s in 0 until TRACK_SLICES) {
            for (c in 0 until TRACK_COLS - 1) {
                val v00 = (s * TRACK_COLS + c).toShort()
                val v01 = (v00 + 1).toShort()
                val v10 = ((s + 1) * TRACK_COLS + c).toShort()
                val v11 = (v10 + 1).toShort()
                this[ptr++] = v00
                this[ptr++] = v01
                this[ptr++] = v11
                this[ptr++] = v00
                this[ptr++] = v11
                this[ptr++] = v10
            }
        }
    }

    private val p1AfterimageFilter = PorterDuffColorFilter(0xFF38BDF8.toInt(), PorterDuff.Mode.SRC_ATOP)
    private val p2AfterimageFilter = PorterDuffColorFilter(0xFFFACC15.toInt(), PorterDuff.Mode.SRC_ATOP)
    private val p2GoldFilter = ColorMatrixColorFilter(
        floatArrayOf(
            0.10f, 0.15f, 0.95f, 0f, 0f,
            0.05f, 0.35f, 0.65f, 0f, 0f,
            0.85f, 0.15f, 0.00f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )

    private val afterimages = Array(2) { Array(AFTERIMAGE_SLOTS) { AfterimageSlot() } }
    private val afterimageWriteIdx = IntArray(2)
    private val afterimageTimerMs = LongArray(2)
    private val scatteredRings = ArrayList<ScatteredRing>(12)
    private val wasAirborne = BooleanArray(2)
    private val wasBoosting = BooleanArray(2)
    private val prevJump = FloatArray(2) { 1f }
    private val prevLane = arrayOf(TrailLane.CENTER, TrailLane.CENTER)
    private val lastRank = intArrayOf(1, 2)
    private var rankPopMs = 0L
    private var roadCurve = 0f

    private var hasStartedPlay = false
    private val lastPoses = LinkedHashMap<Int, MotionPose>(2)
    private val missingMs = LinkedHashMap<Int, Long>(2)
    private val effectivePoses = LinkedHashMap<Int, MotionPose>(2)

    private val scenePool = Array(MAX_SCENE_SLOTS) { SceneSlot() }
    private var sceneCount = 0

    private class AfterimageSlot {
        var valid = false
        var x = 0f
        var y = 0f
        var ducking = false
        var airborne = false
        var useRunB = false
        var strideFlip = 1f
        var tiltDeg = 0f
        var spinAngle = 0f
    }

    private data class ScatteredRing(var x: Float, var y: Float, var vx: Float, var vy: Float, var lifeMs: Long)

    private enum class SceneKind { PROP, TRACK_ITEM, COIN, OBSTACLE, RUNNER }

    private class SceneSlot {
        var kind = SceneKind.PROP
        var depth = 0f
        var laneOffset = 0f
        var prop: Bitmap? = null
        var trackItem: TrailTrackItem? = null
        var coin: TrailCoin? = null
        var obstacle: TrailObstacle? = null
        var runner: TrailRunner? = null
        var runnerExtraX = 0f
        var runnerShowTag = false
    }

    internal val activeObstacles: Iterable<TrailObstacle> get() = trail.obstacles
    internal val activeCoins: Iterable<TrailCoin> get() = trail.coins
    internal val activeTrackItems: Iterable<TrailTrackItem> get() = trail.trackItems
    internal val currentLane: TrailLane get() = trail.lane
    internal fun currentLane(slot: Int = 0): TrailLane = trail.runner(slot)?.lane ?: trail.lane
    internal val heldPowerUp: TrailPowerUp? get() = trail.heldPowerUp
    internal fun heldPowerUp(slot: Int = 0): TrailPowerUp? = trail.runner(slot)?.heldPowerUp
    internal fun debugObstacleProgress(o: TrailObstacle) = trail.progress(o)
    internal fun debugItemProgress(i: TrailTrackItem) = trail.itemProgress(i)
    internal fun debugJumpZone(zone: Int) = trail.debugSetZone(zone)

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean {
        if (!hasStartedPlay) {
            if (poses.isEmpty()) return false
            for ((slot, pose) in poses) {
                lastPoses[slot] = pose
                missingMs[slot] = 0L
                trail.calibrate(slot, pose)
            }
            val toDrop = trail.runners.filter { it.slot !in poses }.map { it.slot }
            for (slot in toDrop) {
                val m = (missingMs[slot] ?: 0L) + dtMs
                missingMs[slot] = m
                if (m > 1200L) {
                    trail.removeRunner(slot)
                    lastPoses.remove(slot)
                    missingMs.remove(slot)
                }
            }
            return true
        }

        val activePoses = poses.filterKeys { it !in eliminatedSlots }
        for ((slot, pose) in activePoses) {
            lastPoses[slot] = pose
            missingMs[slot] = 0L
            if (!trail.hasRunner(slot)) {
                trail.calibrate(slot, pose)
            }
        }
        val currentRunners = trail.runners.toList()
        val activeRunnerCount = currentRunners.count { !it.eliminated }
        for (r in currentRunners) {
            if (r.eliminated || r.slot in activePoses) continue
            val m = (missingMs[r.slot] ?: 0L) + dtMs
            missingMs[r.slot] = m
            if (activeRunnerCount >= 2 && activePoses.isNotEmpty() && m >= PLAYER_DROP_MS) {
                trail.removeRunner(r.slot)
                lastPoses.remove(r.slot)
                missingMs.remove(r.slot)
            }
        }
        return trail.runners.any { r ->
            !r.eliminated && (r.slot in activePoses || (missingMs[r.slot] ?: Long.MAX_VALUE) < TRACKING_GRACE_MS)
        } || activePoses.isNotEmpty()
    }

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        hasStartedPlay = true
        effectivePoses.clear()
        for ((slot, pose) in poses) {
            if (slot !in eliminatedSlots) effectivePoses[slot] = pose
        }
        for (r in trail.runners) {
            if (!r.eliminated && r.slot !in effectivePoses && (missingMs[r.slot] ?: Long.MAX_VALUE) < TRACKING_GRACE_MS) {
                lastPoses[r.slot]?.let { effectivePoses[r.slot] = it }
            }
        }
        if (effectivePoses.isEmpty()) return false

        for (r in trail.runners) {
            if (r.eliminated) continue
            val idx = r.slot.coerceIn(0, 1)
            prevJump[idx] = r.jumpProgress(trail.elapsedMs, jumpDurationMs)
            prevLane[idx] = r.lane
        }

        val gainedBySlot = trail.advancePlayers(dtMs, effectivePoses)
        for ((slot, pts) in gainedBySlot) {
            if (slot in scores.indices) scores[slot] += pts
        }

        if (rankPopMs > 0L) rankPopMs = (rankPopMs - dtMs).coerceAtLeast(0L)
        for (r in trail.runners) {
            if (r.eliminated) continue
            val idx = r.slot.coerceIn(0, 1)
            val rxNow = trackX(r.visualLaneOffset, 1f)
            val jNow = r.jumpProgress(trail.elapsedMs, jumpDurationMs)
            val airborneNow = jNow < 1f
            val boostingNow = r.boostMs > 0L || r.turboActive(true)
            val slotColor = if (r.slot == 0) 0xFF38BDF8.toInt() else 0xFFFACC15.toInt()

            if (jNow < prevJump[idx]) {
                cue(SoundFx.Sfx.JUMP)
                fx.burst(rxNow, RUNNER_Y - 18f, ParticleStyle.SPARKLE, 14, slotColor, 280f, 14f, 400L)
            } else if (r.lane != prevLane[idx]) {
                cue(SoundFx.Sfx.MOVE)
            }
            if (wasAirborne[idx] && !airborneNow) {
                fx.burst(rxNow, RUNNER_Y - 8f, ParticleStyle.RING, 1, slotColor, size = 96f, lifeMs = 320L)
                fx.burst(rxNow, RUNNER_Y - 12f, ParticleStyle.SPARKLE, 10, 0xFFFACC15.toInt(), 220f, 11f, 340L)
            }
            if (!wasBoosting[idx] && boostingNow) {
                fx.burst(rxNow, RUNNER_Y - 105f, ParticleStyle.RING, 1, 0xFF7DD3FC.toInt(), size = 155f, lifeMs = 360L)
            }
            wasAirborne[idx] = airborneNow
            wasBoosting[idx] = boostingNow
            if (trail.runners.size >= 2 && r.rank < lastRank[idx]) rankPopMs = 460L
            lastRank[idx] = r.rank

            afterimageTimerMs[idx] += dtMs
            if (afterimageTimerMs[idx] >= 42L) {
                afterimageTimerMs[idx] = 0L
                val writePos = afterimageWriteIdx[idx]
                val slotObj = afterimages[idx][writePos]
                val hop = if (airborneNow) jumpArc(jNow) * 195f else 0f
                val bounce = if (!airborneNow && !r.ducking) abs(sin(trail.elapsedMs / 75.0)).toFloat() * 12f else 0f
                val cadence = (trail.elapsedMs * r.speedMultiplier(trail.wave, true) / 115f).toInt()
                slotObj.valid = true
                slotObj.x = rxNow
                slotObj.y = RUNNER_Y - hop - bounce
                slotObj.ducking = r.ducking
                slotObj.airborne = airborneNow
                slotObj.useRunB = cadence % 2 == 1
                slotObj.strideFlip = if ((cadence / 2) % 2 == 0) 1f else -1f
                slotObj.tiltDeg = r.bankAngle * 14f
                slotObj.spinAngle = (trail.elapsedMs * 1.4f) % 360f
                afterimageWriteIdx[idx] = (writePos + 1) % AFTERIMAGE_SLOTS
            }
        }

        // Update physical bouncing scattered rings
        var ri = scatteredRings.lastIndex
        while (ri >= 0) {
            val sr = scatteredRings[ri]
            sr.lifeMs -= dtMs
            if (sr.lifeMs <= 0L) {
                scatteredRings.removeAt(ri)
            } else {
                val sec = dtMs / 1000f
                sr.vy += 1750f * sec
                sr.x += sr.vx * sec
                sr.y += sr.vy * sec
                if (sr.y > RUNNER_Y + 20f) {
                    sr.y = RUNNER_Y + 20f
                    sr.vy = -abs(sr.vy) * 0.56f
                }
            }
            ri--
        }

        var scoredObstacle = false
        for (ev in trail.events) {
            val evRunner = trail.runner(ev.slot)
            val rx = trackX(evRunner?.visualLaneOffset ?: ev.lane.offset, 1f)
            val whoPrefix = if (trail.runners.size >= 2) "P${ev.slot + 1} " else ""
            when (ev.type) {
                TrailEventType.COIN -> {
                    cue(SoundFx.Sfx.COLLECT)
                    fx.burst(rx, RUNNER_Y - 110f, ParticleStyle.SPARKLE, 9, 0xFFFFD166.toInt(), 260f, 14f)
                }
                TrailEventType.STYLE_HOP -> {
                    scoredObstacle = true
                    fx.burst(rx, RUNNER_Y - 90f, ParticleStyle.SPARKLE, 12, 0xFF38BDF8.toInt(), 320f, 15f)
                    fx.popup("${whoPrefix}SPIN JUMP +${ev.points}!", rx, RUNNER_Y - 245f, 0xFF7DD3FC.toInt(), 46f)
                }
                TrailEventType.SLIDE_CLEAR -> {
                    scoredObstacle = true
                    fx.burst(rx, RUNNER_Y - 50f, ParticleStyle.SPARKLE, 12, 0xFFFACC15.toInt(), 320f, 15f)
                    fx.popup("${whoPrefix}POWER SLIDE +${ev.points}!", rx, RUNNER_Y - 230f, 0xFFFDE047.toInt(), 46f)
                }
                TrailEventType.BOOST_PAD -> {
                    scoredObstacle = true
                    cue(SoundFx.Sfx.POWERUP)
                    fx.burst(rx, RUNNER_Y - 60f, ParticleStyle.SPARKLE, 16, 0xFF38BDF8.toInt(), 380f, 16f)
                    fx.popup("${whoPrefix}DASH BOOST! +2", rx, RUNNER_Y - 250f, 0xFF38BDF8.toInt(), 50f)
                }
                TrailEventType.HEART_PICKUP -> {
                    cue(SoundFx.Sfx.POWERUP)
                    fx.burst(rx, RUNNER_Y - 120f, ParticleStyle.SPARKLE, 16, 0xFFFB7185.toInt(), 320f, 15f)
                    fx.popup("${whoPrefix}+1 HEART", rx, RUNNER_Y - 245f, 0xFFFFB6CA.toInt(), 49f)
                }
                TrailEventType.POWERUP_PICKUP -> {
                    cue(SoundFx.Sfx.SPARKLE)
                    val pu = ev.powerUp
                    fx.burst(rx, RUNNER_Y - 120f, ParticleStyle.SPARKLE, 14, pu?.accentColor ?: 0xFFFACC15.toInt(), 320f, 15f)
                    fx.popup("${whoPrefix}GOT ${pu?.label ?: "POWER-UP"}!", rx, RUNNER_Y - 245f, pu?.accentColor ?: Color.WHITE, 46f)
                }
                TrailEventType.POWERUP_USED -> {
                    cue(SoundFx.Sfx.FEVER)
                    val pu = ev.powerUp
                    fx.confettiShower(GameSpace.WIDTH, 18)
                    fx.popup("${whoPrefix}${pu?.label ?: "BOOST"}!", CENTER, 295f, pu?.accentColor ?: 0xFF38BDF8.toInt(), 54f, 900L)
                }
                TrailEventType.ZAP_BLAST -> {
                    scoredObstacle = true
                    cue(SoundFx.Sfx.PERFECT)
                    fx.flash(0xFFFACC15.toInt(), 70, 170L)
                    fx.shake(10f, 200L)
                    fx.popup("${whoPrefix}ZAP BLAST! +3", CENTER, 305f, 0xFFFACC15.toInt(), 54f, 1000L)
                }
                TrailEventType.SMASH -> {
                    scoredObstacle = true
                    cue(SoundFx.Sfx.BOMB)
                    fx.shake(10f, 170L)
                    fx.burst(rx, RUNNER_Y - 90f, ParticleStyle.EMBER, 16, 0xFF38BDF8.toInt(), 380f, 16f)
                    fx.popup("${whoPrefix}SMASH! +2", rx, RUNNER_Y - 235f, 0xFF38BDF8.toInt(), 48f)
                }
                TrailEventType.SHIELD_BLOCK -> {
                    cue(SoundFx.Sfx.SHIELD)
                    fx.burst(rx, RUNNER_Y - 90f, ParticleStyle.SPARKLE, 16, 0xFFC084FC.toInt(), 340f, 16f)
                    fx.popup("${whoPrefix}SHIELD SAVED!", rx, RUNNER_Y - 235f, 0xFFD8B4FE.toInt(), 48f)
                }
                TrailEventType.OVERTAKE -> {
                    scoredObstacle = true
                    cue(SoundFx.Sfx.COMBO_UP)
                    fx.confettiShower(GameSpace.WIDTH, 20)
                    fx.popup("P${ev.slot + 1} TAKES THE LEAD! +3", CENTER, 290f, 0xFF4ADE80.toInt(), 52f, 1000L)
                }
                TrailEventType.ZONE_CHANGE -> {
                    cue(SoundFx.Sfx.UNLOCK)
                    fx.confettiShower(GameSpace.WIDTH, 28)
                    fx.popup("ZONE ${ev.zone}: ${trail.currentZone.title}!", CENTER, 310f, 0xFFFFD166.toInt(), 54f, 1250L)
                }
                TrailEventType.TURBO_STARTED -> {
                    scoredObstacle = true
                    cue(SoundFx.Sfx.FEVER)
                    fx.confettiShower(GameSpace.WIDTH, 22)
                    fx.popup("${whoPrefix}SUPER STREAK ×2!", CENTER, 290f, 0xFFFFD166.toInt(), 56f, 1000L)
                }
                TrailEventType.CLEARED -> scoredObstacle = true
                TrailEventType.HIT -> {
                    fx.shake(16f, 260L)
                    fx.flash(0xFFEF4444.toInt(), 75, 190L)
                    val ringScatter = if (ev.ringsLost > 0) ev.ringsLost * 2 else 12
                    val scatterColor = if (ev.ringsLost > 0) 0xFFFFD166.toInt() else 0xFFFB7185.toInt()
                    fx.burst(rx, RUNNER_Y - 90f, ParticleStyle.SPARKLE, ringScatter, scatterColor, 420f, 15f, 650L)
                    if (ev.ringsLost > 0) {
                        val count = minOf(ev.ringsLost, 8)
                        for (i in 0 until count) {
                            if (scatteredRings.size >= 12) scatteredRings.removeAt(0)
                            val ang = -PI * (0.2 + 0.6 * (i / (count - 1).coerceAtLeast(1).toFloat()))
                            val spd = 420f + (i % 3) * 140f
                            scatteredRings += ScatteredRing(
                                x = rx,
                                y = RUNNER_Y - 120f,
                                vx = cos(ang).toFloat() * spd * (if (i % 2 == 0) 1f else -1f),
                                vy = -440f - (i % 3) * 110f,
                                lifeMs = 820L,
                            )
                        }
                    }
                    val msg = if (ev.ringsLost > 0) "${whoPrefix}HIT! -${ev.ringsLost} RINGS" else "${whoPrefix}OUCH!"
                    fx.popup(msg, rx, RUNNER_Y - 220f, 0xFFFCA5A5.toInt(), 48f)
                }
            }
        }
        return scoredObstacle
    }

    override fun drawPlay(canvas: Canvas) {
        roadCurve = sin(trail.trackScroll * 0.42f) * 205f
        val zoneAccent = when (trail.currentZone) {
            TrailZone.EMERALD_COAST -> 0xFFFACC15.toInt()
            TrailZone.SKY_SANCTUARY -> 0xFF38BDF8.toInt()
            else -> trail.currentZone.accent.toInt()
        }
        val (topBand, botBand) = when (trail.currentZone) {
            TrailZone.EMERALD_COAST -> 0x5E082018 to 0x7A081E18
            TrailZone.SKY_SANCTUARY -> 0x5E092038 to 0x7A091D34
            else -> 0x5E10122E to 0x7A091B24
        }
        if (trail.wave > 3) drawNewZoneBackdrop(canvas, trail.currentZone)
        ArcadeArt.drawAmbientVignette(canvas, topBand, botBand, zoneAccent)

        val primaryBank = trail.bankAngle
        canvas.withSave {
            rotate(-primaryBank * 1.5f, CENTER, RUNNER_Y)
            drawTrack(canvas, zoneAccent)

            sceneCount = 0
            val propBmp = when (trail.currentZone) {
                TrailZone.EMERALD_COAST -> assets.propPalm
                TrailZone.SKY_SANCTUARY -> assets.propPillar
                else -> assets.propPillar ?: assets.propPalm
            }
            val propScroll = (trail.trackScroll * 0.65f) % 1f
            for (i in 0 until 6) {
                val p = (0.12f + ((i + propScroll) / 6f) * 0.94f).coerceIn(0.12f, 1.06f)
                val d = projectDepth(p)
                addPropToScene(d, -1.96f, propBmp)
                addPropToScene(d, 1.96f, propBmp)
            }
            for (item in trail.trackItems) {
                val p = trail.visualProgress(item.arrivesAtMs)
                addTrackItemToScene(projectDepth(p), item)
            }
            for (coin in trail.coins) {
                val p = trail.visualProgress(coin.arrivesAtMs)
                addCoinToScene(projectDepth(p), coin)
            }
            for (obstacle in trail.obstacles) {
                val p = trail.visualProgress(obstacle.arrivesAtMs)
                addObstacleToScene(projectDepth(p), obstacle)
            }

            val runners = trail.runners
            val activeRunners = runners.filterNot { it.eliminated }
            when {
                activeRunners.isEmpty() -> {
                    // Nothing to add if uncalibrated or all eliminated
                }
                activeRunners.size == 1 -> {
                    addRunnerToScene(depth = 1.01f, runner = activeRunners[0], extraX = 0f, showTag = runners.size >= 2)
                }
                else -> {
                    val r0 = activeRunners[0]
                    val r1 = activeRunners[1]
                    val leadDist = maxOf(r0.distanceMeters, r1.distanceMeters)
                    val diffDist = abs(r0.distanceMeters - r1.distanceMeters)
                    val d0 = if (diffDist < 2f) 0.94f else 0.82f + ((leadDist - r0.distanceMeters).coerceIn(0f, 55f) / 55f) * 0.16f
                    val d1 = if (diffDist < 2f) 0.94f else 0.82f + ((leadDist - r1.distanceMeters).coerceIn(0f, 55f) / 55f) * 0.16f
                    val crowd = abs(r0.visualLaneOffset - r1.visualLaneOffset) < 0.25f && abs(d0 - d1) < 0.06f
                    val ex0 = if (crowd) -0.18f else 0f
                    val ex1 = if (crowd) 0.18f else 0f
                    addRunnerToScene(d0, r0, ex0, showTag = true)
                    addRunnerToScene(d1, r1, ex1, showTag = true)
                }
            }

            sortSceneByDepth()
            for (i in 0 until sceneCount) {
                val entry = scenePool[i]
                when (entry.kind) {
                    SceneKind.PROP -> drawRoadProp(canvas, entry.laneOffset, entry.depth, entry.prop)
                    SceneKind.TRACK_ITEM -> entry.trackItem?.let { drawTrackItem(canvas, it, entry.depth) }
                    SceneKind.COIN -> entry.coin?.let { drawGoldenRing(canvas, it, entry.depth) }
                    SceneKind.OBSTACLE -> entry.obstacle?.let { drawObstacle(canvas, it, entry.depth) }
                    SceneKind.RUNNER -> entry.runner?.let {
                        drawSpeedster(canvas, it, entry.depth, entry.runnerExtraX, entry.runnerShowTag)
                    }
                }
            }

            for (r in runners) {
                if (!r.eliminated && r.zapFlashMs > 0L) drawLightningBolt(canvas, r)
            }
            drawScatteredRings(canvas)
        }

        if (trail.runners.any { !it.eliminated && (it.boostMs > 0L || it.turboActive(true)) }) {
            drawSpeedLines(canvas)
        }

        drawRacingHud(canvas, zoneAccent)
    }

    private fun acquireSlot(): SceneSlot? {
        if (sceneCount >= MAX_SCENE_SLOTS) return null
        return scenePool[sceneCount++]
    }

    private fun addPropToScene(depth: Float, laneOffset: Float, prop: Bitmap?) {
        val s = acquireSlot() ?: return
        s.kind = SceneKind.PROP
        s.depth = depth
        s.laneOffset = laneOffset
        s.prop = prop
    }

    private fun addTrackItemToScene(depth: Float, item: TrailTrackItem) {
        val s = acquireSlot() ?: return
        s.kind = SceneKind.TRACK_ITEM
        s.depth = depth
        s.trackItem = item
    }

    private fun addCoinToScene(depth: Float, coin: TrailCoin) {
        val s = acquireSlot() ?: return
        s.kind = SceneKind.COIN
        s.depth = depth
        s.coin = coin
    }

    private fun addObstacleToScene(depth: Float, obstacle: TrailObstacle) {
        val s = acquireSlot() ?: return
        s.kind = SceneKind.OBSTACLE
        s.depth = depth
        s.obstacle = obstacle
    }

    private fun addRunnerToScene(depth: Float, runner: TrailRunner, extraX: Float, showTag: Boolean) {
        val s = acquireSlot() ?: return
        s.kind = SceneKind.RUNNER
        s.depth = depth
        s.runner = runner
        s.runnerExtraX = extraX
        s.runnerShowTag = showTag
    }

    private fun sortSceneByDepth() {
        for (i in 1 until sceneCount) {
            val key = scenePool[i]
            val keyDepth = key.depth
            var j = i - 1
            while (j >= 0 && scenePool[j].depth > keyDepth) {
                scenePool[j + 1] = scenePool[j]
                j--
            }
            scenePool[j + 1] = key
        }
    }

    private fun ensureRailShaders(zone: TrailZone, outerRailCol: Int, innerRailCol: Int) {
        if (cachedRailZone == zone && cachedOuterRailShader != null && cachedInnerRailShader != null) return
        cachedRailZone = zone
        cachedOuterRailShader = LinearGradient(0f, HORIZON, 0f, HORIZON + 88f, Color.TRANSPARENT, outerRailCol, Shader.TileMode.CLAMP)
        cachedInnerRailShader = LinearGradient(0f, HORIZON, 0f, HORIZON + 88f, Color.TRANSPARENT, innerRailCol, Shader.TileMode.CLAMP)
    }

    private fun drawNewZoneBackdrop(canvas: Canvas, zone: TrailZone) {
        paint.color = zone.sky.toInt()
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
        paint.color = ColorUtils.setAlphaComponent(zone.accent.toInt(), 142)
        canvas.drawCircle(1460f, 236f, if (zone == TrailZone.SUNSET_CANYON) 105f else 68f, paint)

        for (index in 0..8) {
            val x = index * 248f
            val height = ((index * 101 + zone.ordinal * 67) % 240 + 125).toFloat()
            val top = 585f - height
            val ridge = ColorUtils.blendARGB(zone.sky.toInt(), zone.accent.toInt(), 0.26f + (index % 2) * 0.10f)
            when (zone) {
                TrailZone.LANTERN_HARBOR, TrailZone.STARLIGHT_CIRCUIT, TrailZone.SUNSET_CANYON -> {
                    paint.color = ridge
                    canvas.drawRect(x, top, x + 178f, 620f, paint)
                    paint.color = ColorUtils.setAlphaComponent(zone.accent.toInt(), 115)
                    canvas.drawRect(x + 32f, top + 32f, x + 58f, top + 50f, paint)
                    canvas.drawRect(x + 85f, top + 32f, x + 111f, top + 50f, paint)
                }
                else -> quad(canvas, ridge, x - 88f, 620f, x + 65f, top, x + 123f, top + 52f, x + 220f, 620f)
            }
        }
    }

    private fun drawTrack(canvas: Canvas, zoneAccent: Int) {
        val roadBmp = when (trail.currentZone) {
            TrailZone.EMERALD_COAST -> assets.roadEmerald
            TrailZone.SKY_SANCTUARY -> assets.roadSky
            TrailZone.NEON_SPEEDWAY -> assets.roadMystic
            else -> null
        }

        if (roadBmp != null) {
            if (cachedRoadZone != trail.currentZone || cachedRoadShader == null) {
                cachedRoadZone = trail.currentZone
                cachedRoadShader = BitmapShader(roadBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT).also {
                    roadPaint.shader = it
                }
            }
            val bw = roadBmp.width.toFloat()
            val bh = roadBmp.height.toFloat()
            val u0 = 0f
            val u1 = bw / 3f
            val u2 = bw * 2f / 3f
            val u3 = bw
            val runners = trail.runners
            val active0 = runners.getOrNull(0)?.visualLaneOffset ?: 0f
            val has1 = runners.size >= 2
            val active1 = if (has1) runners[1].visualLaneOffset else 99f
            val anyBoost = runners.any { it.boostMs > 0L || it.turboActive(true) }
            var vPtr = 0
            var cPtr = 0
            for (s in 0..TRACK_SLICES) {
                val p = (s.toFloat() / TRACK_SLICES) * P_BOTTOM
                val d = projectDepth(p)
                val y = trackY(d)
                val hf = (s.toFloat() / 7f).coerceIn(0f, 1f)
                val smoothHf = hf * hf * (3f - 2f * hf)
                val tileAlpha = (152f * smoothHf).toInt().coerceIn(0, 255)
                val worldZ = 1f + (1f - p) * 2.35f
                val texV = (worldZ * 1.85f + trail.trackScroll * 2.35f) * bh
                for (c in 0 until TRACK_COLS) {
                    val colOffset = LANE_COLS[c]
                    roadVerts[vPtr] = trackX(colOffset, d)
                    roadVerts[vPtr + 1] = y
                    roadTexs[vPtr] = when (c) { 0 -> u0; 1 -> u1; 2 -> u2; else -> u3 }
                    roadTexs[vPtr + 1] = texV
                    val nearActive = abs(colOffset - active0) < 0.72f || (has1 && abs(colOffset - active1) < 0.72f)
                    val boostGlow = nearActive && anyBoost
                    val tintR = if (boostGlow) 225 else if (nearActive) 255 else 228
                    val tintG = if (boostGlow) 252 else if (nearActive) 255 else 228
                    val tintB = if (nearActive) 255 else 228
                    roadColors[cPtr++] = Color.argb(tileAlpha, tintR, tintG, tintB)
                    vPtr += 2
                }
            }
            canvas.drawVertices(
                Canvas.VertexMode.TRIANGLES,
                roadVerts.size,
                roadVerts,
                0,
                roadTexs,
                0,
                roadColors,
                0,
                roadIndices,
                0,
                roadIndices.size,
                roadPaint,
            )
        }

        // Batched 3-path floating bridge curbs (plus fallback tiles for software unit renderers without road bitmaps)
        kerbPathEven.rewind()
        kerbPathOdd.rewind()
        wallPath.rewind()
        for (s in 0 until TRACK_SLICES) {
            val p0 = (s.toFloat() / TRACK_SLICES) * P_BOTTOM
            val p1 = ((s + 1).toFloat() / TRACK_SLICES) * P_BOTTOM
            val d0 = projectDepth(p0)
            val d1 = projectDepth(p1)
            val y0 = trackY(d0)
            val y1 = trackY(d1)
            val hf = (s.toFloat() / 7f).coerceIn(0f, 1f)
            val smoothHf = hf * hf * (3f - 2f * hf)
            val even = ((kotlin.math.floor(p0 * 14f - trail.trackScroll * 4.5f).toInt()) and 1) == 0

            if (roadBmp == null) {
                val tileAlpha = (118f * smoothHf).toInt().coerceIn(0, 255)
                val sideTileA: Int
                val sideTileB: Int
                val centerTileA: Int
                val centerTileB: Int
                when (trail.currentZone) {
                    TrailZone.EMERALD_COAST -> {
                        sideTileA = 0xFFEAB308.toInt(); sideTileB = 0xFFCA8A04.toInt()
                        centerTileA = 0xFFB45309.toInt(); centerTileB = 0xFF92400E.toInt()
                    }
                    TrailZone.SKY_SANCTUARY -> {
                        sideTileA = 0xFF06B6D4.toInt(); sideTileB = 0xFF22D3EE.toInt()
                        centerTileA = 0xFF0891B2.toInt(); centerTileB = 0xFF38BDF8.toInt()
                    }
                    TrailZone.NEON_SPEEDWAY -> {
                        sideTileA = 0xFF059669.toInt(); sideTileB = 0xFF047857.toInt()
                        centerTileA = 0xFF4F46E5.toInt(); centerTileB = 0xFF3730A3.toInt()
                    }
                    else -> {
                        sideTileA = zoneAccent; sideTileB = trail.currentZone.sky.toInt()
                        centerTileA = 0xFF192438.toInt(); centerTileB = 0xFF354963.toInt()
                    }
                }
                val sideCol = ColorUtils.setAlphaComponent(if (even) sideTileA else sideTileB, tileAlpha)
                val midCol = ColorUtils.setAlphaComponent(if (even) centerTileA else centerTileB, tileAlpha)
                quad(canvas, sideCol, trackX(-1.48f, d0), y0, trackX(-0.50f, d0), y0, trackX(-0.50f, d1), y1 + 1f, trackX(-1.48f, d1), y1 + 1f)
                quad(canvas, midCol, trackX(-0.50f, d0), y0, trackX(0.50f, d0), y0, trackX(0.50f, d1), y1 + 1f, trackX(-0.50f, d1), y1 + 1f)
                quad(canvas, sideCol, trackX(0.50f, d0), y0, trackX(1.48f, d0), y0, trackX(1.48f, d1), y1 + 1f, trackX(0.50f, d1), y1 + 1f)
            }

            if (s < 2) continue
            val kerbTarget = if (even) kerbPathEven else kerbPathOdd
            val drop0 = 7f + d0 * 22f
            val drop1 = 7f + d1 * 22f
            for (sideIdx in 0..1) {
                val side = if (sideIdx == 0) -1f else 1f
                val inner = side * 1.48f
                val outer = side * 1.66f
                val ix0 = trackX(inner, d0)
                val ox0 = trackX(outer, d0)
                val ox1 = trackX(outer, d1)
                val ix1 = trackX(inner, d1)
                kerbTarget.moveTo(ix0, y0)
                kerbTarget.lineTo(ox0, y0)
                kerbTarget.lineTo(ox1, y1 + 1f)
                kerbTarget.lineTo(ix1, y1 + 1f)
                kerbTarget.close()

                wallPath.moveTo(ox0, y0)
                wallPath.lineTo(ox0 + side * 4f, y0 + drop0)
                wallPath.lineTo(ox1 + side * 4f, y1 + drop1 + 1f)
                wallPath.lineTo(ox1, y1 + 1f)
                wallPath.close()
            }
        }

        val kerbEvenCol: Int
        val kerbOddCol: Int
        val wallCol: Int
        when (trail.currentZone) {
            TrailZone.EMERALD_COAST -> {
                kerbEvenCol = 0xB8B45309.toInt(); kerbOddCol = 0xC8F59E0B.toInt(); wallCol = 0xAA451A03.toInt()
            }
            TrailZone.SKY_SANCTUARY -> {
                kerbEvenCol = 0xC8F8FAFC.toInt(); kerbOddCol = 0xC07DD3FC.toInt(); wallCol = 0xAA0C4A6E.toInt()
            }
            TrailZone.NEON_SPEEDWAY -> {
                kerbEvenCol = 0xB8475569.toInt(); kerbOddCol = 0xC010B981.toInt(); wallCol = 0xAA0F172A.toInt()
            }
            else -> {
                kerbEvenCol = 0xFF36445B.toInt(); kerbOddCol = zoneAccent; wallCol = trail.currentZone.sky.toInt()
            }
        }
        paint.color = wallCol
        canvas.drawPath(wallPath, paint)
        paint.color = kerbEvenCol
        canvas.drawPath(kerbPathEven, paint)
        paint.color = kerbOddCol
        canvas.drawPath(kerbPathOdd, paint)

        val outerRailCol = when (trail.currentZone) {
            TrailZone.EMERALD_COAST -> 0xD8FDE047.toInt()
            TrailZone.SKY_SANCTUARY -> 0xE0E0F2FE.toInt()
            else -> ColorUtils.setAlphaComponent(zoneAccent, 216)
        }
        val innerRailCol = when (trail.currentZone) {
            TrailZone.EMERALD_COAST -> 0xAAFACC15.toInt()
            TrailZone.SKY_SANCTUARY -> 0xBB38BDF8.toInt()
            else -> ColorUtils.setAlphaComponent(zoneAccent, 184)
        }
        ensureRailShaders(trail.currentZone, outerRailCol, innerRailCol)
        strokePaint.shader = cachedOuterRailShader
        strokePaint.strokeWidth = 6f
        for (i in RAIL_EDGE_OFFSETS.indices) {
            traceCurvedRail(RAIL_EDGE_OFFSETS[i])
            canvas.drawPath(path, strokePaint)
        }
        strokePaint.shader = cachedInnerRailShader
        strokePaint.strokeWidth = 4.5f
        for (i in RAIL_DIV_OFFSETS.indices) {
            traceCurvedRail(RAIL_DIV_OFFSETS[i])
            canvas.drawPath(path, strokePaint)
        }
        strokePaint.shader = null

        val hx = trackX(0f, 0.03f)
        val hy = trackY(0.03f)
        rect.set(hx - 122f, hy - 96f, hx + 122f, hy + 88f)
        strokePaint.color = ColorUtils.setAlphaComponent(zoneAccent, 76)
        strokePaint.strokeWidth = 14f
        canvas.drawArc(rect, 182f, 176f, false, strokePaint)
        strokePaint.color = 0x95FFFFFF.toInt()
        strokePaint.strokeWidth = 3.5f
        canvas.drawArc(rect, 186f, 168f, false, strokePaint)

        val gateScroll = (trail.trackScroll * 0.36f) % 1f
        for (i in 0..1) {
            val gp = (0.18f + ((i + gateScroll) / 2f) * 0.86f).coerceIn(0.18f, 1.02f)
            val gd = projectDepth(gp)
            val lx = trackX(-1.66f, gd)
            val rx = trackX(1.66f, gd)
            val gy = trackY(gd)
            val gh = 78f + gd * 310f
            val gAlpha = (105f * ((gd - 0.04f) / 0.25f).coerceIn(0f, 1f)).toInt()
            if (gAlpha > 6) {
                strokePaint.color = ColorUtils.setAlphaComponent(zoneAccent, gAlpha)
                strokePaint.strokeWidth = 7f + gd * 14f
                path.rewind()
                path.moveTo(lx, gy)
                path.lineTo(lx, gy - gh * 0.65f)
                path.quadTo((lx + rx) * 0.5f, gy - gh * 1.18f, rx, gy - gh * 0.65f)
                path.lineTo(rx, gy)
                canvas.drawPath(path, strokePaint)
                strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (gAlpha * 0.85f).toInt())
                strokePaint.strokeWidth = 2f + gd * 4f
                canvas.drawPath(path, strokePaint)
            }
        }

        if (trail.currentZone == TrailZone.NEON_SPEEDWAY) {
            val archScroll = (trail.trackScroll * 0.72f) % 1f
            for (i in 0..1) {
                val p = ((i + archScroll) / 2f).coerceIn(0.14f, 0.90f)
                val d = projectDepth(p)
                val lx = trackX(-1.74f, d)
                val rx = trackX(1.74f, d)
                val gy = trackY(d)
                val h = 110f + d * 440f
                strokePaint.color = 0x7014532D
                strokePaint.strokeWidth = 13f + d * 22f
                path.rewind()
                path.moveTo(lx, gy)
                path.quadTo((lx + rx) * 0.5f, gy - h * 1.42f, rx, gy)
                canvas.drawPath(path, strokePaint)
                strokePaint.color = 0x9010B981.toInt()
                strokePaint.strokeWidth = 3.5f + d * 7f
                canvas.drawPath(path, strokePaint)
            }
        }

        // Perspective glowing active-lane underglow for each active runner
        val uD0 = 0.68f
        val uY0 = trackY(uD0)
        val gradSpan = (GameSpace.HEIGHT - uY0).coerceAtLeast(1f)
        for (r in trail.runners) {
            val lOff = r.visualLaneOffset - 0.46f
            val rOff = r.visualLaneOffset + 0.46f
            val shader = when {
                r.boostMs > 0L -> unitGlowShaderBoost
                r.slot == 0 -> unitGlowShaderP1
                else -> unitGlowShaderP2
            }
            shaderMatrix.setScale(1f, gradSpan)
            shaderMatrix.postTranslate(0f, uY0)
            shader.setLocalMatrix(shaderMatrix)
            paint.shader = shader
            quad(
                canvas, Color.WHITE,
                trackX(lOff, uD0), uY0, trackX(rOff, uD0), uY0,
                trackX(rOff, TRACK_END), GameSpace.HEIGHT, trackX(lOff, TRACK_END), GameSpace.HEIGHT,
            )
        }
        paint.shader = null
    }

    private fun traceCurvedRail(laneOffset: Float) {
        path.rewind()
        path.moveTo(trackX(laneOffset, 0f), trackY(0f))
        for (step in 1..14) {
            val p = (step / 14f) * P_BOTTOM
            val d = projectDepth(p)
            path.lineTo(trackX(laneOffset, d), trackY(d))
        }
    }

    private fun drawRoadProp(canvas: Canvas, laneOffset: Float, depth: Float, prop: Bitmap?) {
        val x = trackX(laneOffset, depth)
        val groundY = trackY(depth)
        val scale = 0.20f + depth * 0.78f
        val propAlpha = (165f * ((depth - 0.04f) / 0.22f).coerceIn(0f, 1f)).toInt().coerceIn(0, 165)
        if (propAlpha <= 2) return
        if (prop != null) {
            val drawH = 290f * scale
            val drawW = drawH * (prop.width.toFloat() / prop.height.coerceAtLeast(1))
            rect.set(x - drawW / 2f, groundY - drawH + 10f * scale, x + drawW / 2f, groundY + 10f * scale)
            bitmapPaint.alpha = propAlpha
            canvas.drawBitmap(prop, null, rect, bitmapPaint)
            bitmapPaint.alpha = 255
        } else {
            paint.color = ColorUtils.setAlphaComponent(0xFF15803D.toInt(), propAlpha)
            canvas.drawCircle(x, groundY - 78f * scale, 42f * scale, paint)
        }
    }

    private fun drawGoldenRing(canvas: Canvas, coin: TrailCoin, depth: Float) {
        var pulledOffset = coin.lane.offset
        var pullRunner: TrailRunner? = null
        var bestMagnetDepth = -1f
        for (r in trail.runners) {
            if (r.magnetMs > 0L) {
                val pull = (depth * 1.15f).coerceIn(0f, 1f)
                pulledOffset = coin.lane.offset + (r.visualLaneOffset - coin.lane.offset) * pull
                if (depth > 0.35f && depth > bestMagnetDepth) {
                    bestMagnetDepth = depth
                    pullRunner = r
                }
                break
            }
        }
        val x = trackX(pulledOffset, depth)
        val groundY = trackY(depth)
        val lift = if (coin.elevated) 34f + depth * 138f else 22f + depth * 56f
        val y = groundY - lift
        val size = 34f + depth * 92f
        val spinFrac = 0.30f + 0.70f * abs(cos(trail.elapsedMs / 160f))

        paint.color = 0x55000000
        canvas.drawOval(x - size * 0.36f, groundY - 6f, x + size * 0.36f, groundY + 6f, paint)

        if (pullRunner != null) {
            val hx = trackX(pullRunner.visualLaneOffset, 1f)
            val hy = RUNNER_Y - 115f
            strokePaint.color = ColorUtils.setAlphaComponent(0xFFC084FC.toInt(), (110f * depth).toInt())
            strokePaint.strokeWidth = 3.5f
            path.rewind()
            path.moveTo(x, y)
            path.quadTo((x + hx) * 0.5f, (y + hy) * 0.5f - 42f, hx, hy)
            canvas.drawPath(path, strokePaint)
        }

        val ringBmp = assets.propRing
        if (ringBmp != null) {
            val halfW = (size * 0.5f) * spinFrac
            val halfH = size * 0.5f
            rect.set(x - halfW, y - halfH, x + halfW, y + halfH)
            canvas.drawBitmap(ringBmp, null, rect, bitmapPaint)
        } else {
            val halfW = (size * 0.44f) * spinFrac
            val halfH = size * 0.44f
            strokePaint.color = 0xFFFFC300.toInt()
            strokePaint.strokeWidth = 4f + depth * 10f
            rect.set(x - halfW, y - halfH, x + halfW, y + halfH)
            canvas.drawOval(rect, strokePaint)
        }
    }

    private fun drawTrackItem(canvas: Canvas, item: TrailTrackItem, depth: Float) {
        val x = trackX(item.lane.offset, depth)
        val groundY = trackY(depth)
        when (item.kind) {
            TrailTrackItemKind.HEART -> {
                val size = 26f + depth * 85f
                ArcadeArt.drawHeart(canvas, x, groundY - size * 0.85f, size,
                    0xFFFF477E.toInt(), 0xFFFFE3EB.toInt())
            }
            TrailTrackItemKind.DASH_PAD -> {
                val padBmp = assets.propDashPad
                val d0 = (depth - 0.055f * (0.35f + depth)).coerceAtLeast(0.01f)
                val d1 = (depth + 0.055f * (0.35f + depth)).coerceAtMost(TRACK_END)
                val lOff = item.lane.offset - 0.36f
                val rOff = item.lane.offset + 0.36f
                val tlX = trackX(lOff, d0)
                val tlY = trackY(d0)
                val trX = trackX(rOff, d0)
                val trY = trackY(d0)
                val brX = trackX(rOff, d1)
                val brY = trackY(d1)
                val blX = trackX(lOff, d1)
                val blY = trackY(d1)
                if (padBmp != null) {
                    dashSrcPts[0] = 0f; dashSrcPts[1] = 0f
                    dashSrcPts[2] = padBmp.width.toFloat(); dashSrcPts[3] = 0f
                    dashSrcPts[4] = padBmp.width.toFloat(); dashSrcPts[5] = padBmp.height.toFloat()
                    dashSrcPts[6] = 0f; dashSrcPts[7] = padBmp.height.toFloat()

                    dashDstPts[0] = tlX; dashDstPts[1] = tlY
                    dashDstPts[2] = trX; dashDstPts[3] = trY
                    dashDstPts[4] = brX; dashDstPts[5] = brY
                    dashDstPts[6] = blX; dashDstPts[7] = blY

                    dashMatrix.setPolyToPoly(dashSrcPts, 0, dashDstPts, 0, 4)
                    canvas.drawBitmap(padBmp, dashMatrix, bitmapPaint)

                    val sweep = 1f - ((trail.elapsedMs % 480L) / 480f)
                    val sxL = tlX + (blX - tlX) * sweep
                    val sxR = trX + (brX - trX) * sweep
                    val sy = tlY + (blY - tlY) * sweep
                    strokePaint.color = 0xAAFFFFFF.toInt()
                    strokePaint.strokeWidth = 2.5f + depth * 4f
                    canvas.drawLine(sxL, sy, sxR, sy, strokePaint)
                } else {
                    val w = 28f + depth * 112f
                    val h = 15f + depth * 58f
                    paint.color = 0xEE0F172A.toInt()
                    canvas.drawRoundRect(x - w, groundY - h, x + w, groundY + 8f, 10f, 10f, paint)
                    val pulse = ((trail.elapsedMs / 110L) % 3L).toInt()
                    for (c in 0..2) {
                        val cy = groundY - h * 0.25f - c * h * 0.26f
                        strokePaint.color = if (c == pulse) Color.WHITE else 0xFF38BDF8.toInt()
                        strokePaint.strokeWidth = 3f + depth * 7f
                        path.rewind()
                        path.moveTo(x - w * 0.62f, cy + h * 0.14f)
                        path.lineTo(x, cy - h * 0.12f)
                        path.lineTo(x + w * 0.62f, cy + h * 0.14f)
                        canvas.drawPath(path, strokePaint)
                    }
                }
            }
            TrailTrackItemKind.ITEM_BOX -> {
                val bob = sin(trail.elapsedMs / 170.0).toFloat() * (4f + depth * 14f)
                val size = 40f + depth * 108f
                val cy = groundY - size * 0.68f + bob
                paint.color = 0x55000000
                canvas.drawOval(x - size * 0.44f, groundY - 6f, x + size * 0.44f, groundY + 6f, paint)

                val iconBmp = iconBitmapFor(item.powerUp)
                val boxBmp = assets.propItemBox
                val auraColor = item.powerUp?.accentColor ?: 0xFF38BDF8.toInt()
                paint.color = ColorUtils.setAlphaComponent(auraColor, 62)
                canvas.drawCircle(x, cy, size * 0.56f, paint)

                if (iconBmp != null) {
                    val ir = size * 0.29f
                    rect.set(x - ir, cy - ir, x + ir, cy + ir)
                    canvas.drawBitmap(iconBmp, null, rect, bitmapPaint)
                }
                if (boxBmp != null) {
                    val br = size * 0.56f
                    rect.set(x - br, cy - br, x + br, cy + br)
                    canvas.drawBitmap(boxBmp, null, rect, bitmapPaint)
                } else if (iconBmp == null) {
                    paint.color = auraColor
                    canvas.drawCircle(x, cy, size * 0.46f, paint)
                    ArcadeArt.drawOutlinedText(canvas, "?", x, cy + size * 0.18f, 18f + depth * 36f, Color.WHITE, outlineWidth = 3f)
                }
            }
        }
    }

    private fun drawObstacle(canvas: Canvas, obstacle: TrailObstacle, depth: Float) {
        val x = trackX(obstacle.lane.offset, depth)
        val y = trackY(depth)
        val size = 24f + depth * 116f
        paint.color = 0x660F172A
        canvas.drawOval(x - size, y - size * 0.15f, x + size, y + size * 0.15f, paint)

        val (bitmap, widthFactor) = when (obstacle.kind) {
            TrailObstacleKind.LOG -> assets.obsHurdle to 2.15f
            TrailObstacleKind.BOULDER -> assets.obsBlock to 1.95f
            TrailObstacleKind.VINE -> assets.obsLaserGate to 2.25f
        }
        val top = if (bitmap != null) {
            val width = size * widthFactor
            val height = width * (bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1))
            rect.set(x - width / 2f, y - height, x + width / 2f, y)
            canvas.drawBitmap(bitmap, null, rect, bitmapPaint)
            y - height
        } else when (obstacle.kind) {
            TrailObstacleKind.LOG -> {
                paint.color = 0xFFEF4444.toInt()
                val obstacleTop = y - size * 0.56f
                canvas.drawRoundRect(x - size, obstacleTop, x + size, y, size * 0.18f, size * 0.18f, paint)
                obstacleTop
            }
            TrailObstacleKind.BOULDER -> {
                paint.color = 0xFF334155.toInt()
                val obstacleTop = y - size * 1.4f
                canvas.drawRect(x - size * 0.8f, obstacleTop, x + size * 0.8f, y, paint)
                obstacleTop
            }
            TrailObstacleKind.VINE -> {
                paint.color = 0xFFF43F5E.toInt()
                val obstacleTop = y - size * 1.35f
                canvas.drawRect(x - size, obstacleTop, x + size, y - size * 1.15f, paint)
                obstacleTop
            }
        }

        val cue = trail.obstacleCue(obstacle) ?: return
        val badgeBottom = top - 8f
        val badgeHeight = 31f + depth * 21f
        val halfWidth = 58f + depth * 38f
        ArcadeArt.drawGlassPill(canvas, x - halfWidth, badgeBottom - badgeHeight, x + halfWidth, badgeBottom,
            badgeHeight / 3f, 0xF0091428.toInt(), 0xFFFFD166.toInt(), 2f)
        ArcadeArt.drawOutlinedText(canvas, cue, x, badgeBottom - badgeHeight * 0.25f,
            21f + depth * 14f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawLightningBolt(canvas: Canvas, r: TrailRunner) {
        val x0 = trackX(r.visualLaneOffset, 1f)
        val y0 = RUNNER_Y - 120f
        val x1 = trackX(r.zapTargetLane.offset, r.zapTargetDepth)
        val y1 = trackY(r.zapTargetDepth) - 65f * (0.26f + r.zapTargetDepth * 0.74f)

        strokePaint.color = 0xFFFACC15.toInt()
        strokePaint.strokeWidth = 14f
        path.rewind()
        path.moveTo(x0, y0)
        path.lineTo((x0 + x1) * 0.5f - 45f, (y0 + y1) * 0.5f + 25f)
        path.lineTo((x0 + x1) * 0.5f + 35f, (y0 + y1) * 0.5f - 30f)
        path.lineTo(x1, y1)
        canvas.drawPath(path, strokePaint)

        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 5f
        canvas.drawPath(path, strokePaint)
    }

    private fun jumpArc(progress: Float): Float {
        val p = progress.coerceIn(0f, 1f)
        val curved = p.toDouble().pow(0.62).toFloat()
        val base = (0.20f + 0.80f * sin(curved * PI).toFloat()).coerceIn(0f, 1f)
        return if (p < 0.95f) base else base * ((1f - p) / 0.05f)
    }

    private fun drawSpeedster(
        canvas: Canvas,
        r: TrailRunner,
        depth: Float,
        extraLaneOffset: Float,
        showPlayerTag: Boolean,
    ) {
        val effDepth = depth.coerceAtMost(1.0f)
        val scale = 0.74f + effDepth * 0.26f
        val groundY = if (depth >= 0.999f) RUNNER_Y else trackY(effDepth)
        val x = trackX(r.visualLaneOffset + extraLaneOffset, effDepth)
        val jumpProg = r.jumpProgress(trail.elapsedMs, jumpDurationMs)
        val airborne = jumpProg < 1f
        val hop = if (airborne) jumpArc(jumpProg) * 195f * scale else 0f
        val bounce = if (!airborne && !r.ducking) abs(sin(trail.elapsedMs / 75.0 + r.slot)).toFloat() * 12f * scale else 0f
        val y = groundY - hop - bounce
        val boosting = r.boostMs > 0L || r.turboActive(true)
        val isGoldP2 = r.slot != 0
        val character = leadCharacter.forRunner(r.slot)

        // Dual tapered glowing sneaker energy ribbons behind racer
        val ribbonShader = when {
            isGoldP2 && boosting -> unitRibbonShaderP2Boost
            isGoldP2 -> unitRibbonShaderP2
            boosting -> unitRibbonShaderP1Boost
            else -> unitRibbonShaderP1
        }
        val tailY = GameSpace.HEIGHT
        val ribbonSpan = (tailY - (groundY - 10f * scale)).coerceAtLeast(1f)
        shaderMatrix.setScale(1f, ribbonSpan)
        shaderMatrix.postTranslate(0f, groundY - 10f * scale)
        ribbonShader.setLocalMatrix(shaderMatrix)
        paint.shader = ribbonShader
        val tailShift = -r.bankAngle * 34f
        for (footIdx in 0..1) {
            val foot = (if (footIdx == 0) -28f else 28f) * scale
            quad(
                canvas, Color.WHITE,
                x + foot - 10f * scale, groundY - 6f * scale,
                x + foot + 10f * scale, groundY - 6f * scale,
                x + foot + tailShift + 26f * scale, tailY,
                x + foot + tailShift - 26f * scale, tailY,
            )
        }
        paint.shader = null

        paint.color = 0x99081020.toInt()
        canvas.drawOval(x - 76f * scale, groundY - 12f * scale, x + 76f * scale, groundY + 16f * scale, paint)

        val heroH = 265f * scale
        val idx = r.slot.coerceIn(0, 1)
        if (boosting && depth >= 0.99f) {
            bitmapPaint.colorFilter = if (isGoldP2) p2AfterimageFilter else p1AfterimageFilter
            val writePos = afterimageWriteIdx[idx]
            for (age in 1..3) {
                val slotIdx = (writePos - age - 1 + AFTERIMAGE_SLOTS * 2) % AFTERIMAGE_SLOTS
                val s = afterimages[idx][slotIdx]
                if (!s.valid) continue
                val lagX = s.x - (age * r.bankAngle * 14f)
                val lagY = s.y + age * 12f
                bitmapPaint.alpha = (115 - age * 28).coerceAtLeast(25)
                drawHeroPose(canvas, lagX, lagY, heroH, s.ducking, s.airborne, s.useRunB, s.strideFlip, s.tiltDeg, s.spinAngle, character, isGoldP2, applyGoldFilter = false)
            }
            bitmapPaint.colorFilter = null
        }

        val ghost = r.invulnerableMs > 0L && (r.invulnerableMs / 80L) % 2L == 1L
        bitmapPaint.alpha = if (ghost) 120 else 255
        val cadence = (trail.elapsedMs * r.speedMultiplier(trail.wave, true) / 115f).toInt()
        drawHeroPose(
            canvas,
            x,
            y,
            heroH,
            r.ducking,
            airborne,
            useRunB = cadence % 2 == 1,
            strideFlip = if ((cadence / 2) % 2 == 0) 1f else -1f,
            tiltDeg = r.bankAngle * 14f,
            spinAngle = (trail.elapsedMs * 1.4f) % 360f,
            character = character,
            isGoldP2 = isGoldP2,
            applyGoldFilter = true,
        )
        bitmapPaint.alpha = 255
        bitmapPaint.colorFilter = null

        if (r.ducking) {
            paint.color = if (isGoldP2) 0xFF38BDF8.toInt() else 0xFFFACC15.toInt()
            for (i in -2..2) {
                val spX = x + i * 24f * scale + sin(trail.elapsedMs / 45.0 + i).toFloat() * 10f
                val spY = groundY - 8f * scale - (i * i) * 3f
                canvas.drawCircle(spX, spY, 7f * scale, paint)
            }
        }

        if (r.hasProtectiveBubble) {
            val shieldColor = if (r.turboSmashMs > 0L) 0xFF38BDF8.toInt() else 0xFFC084FC.toInt()
            val sc = if (r.ducking) 0.62f else 1f
            val expiringBlink = !r.shieldActive && r.turboSmashMs in 1L..400L && (r.turboSmashMs / 75L) % 2L == 0L
            val bubbleAlphaMul = if (expiringBlink) 0.45f else 1f
            val cy = y - 115f * sc * scale
            val bubbleR = 118f * scale
            paint.color = ColorUtils.setAlphaComponent(shieldColor, (52f * bubbleAlphaMul).toInt())
            canvas.drawCircle(x, cy, bubbleR, paint)
            strokePaint.color = ColorUtils.setAlphaComponent(shieldColor, (255f * bubbleAlphaMul).toInt())
            strokePaint.strokeWidth = 5f
            canvas.drawCircle(x, cy, bubbleR, strokePaint)
            rect.set(x - bubbleR * 0.78f, cy - bubbleR * 0.78f, x + bubbleR * 0.78f, cy + bubbleR * 0.78f)
            strokePaint.color = ColorUtils.setAlphaComponent(Color.WHITE, (185f * bubbleAlphaMul).toInt())
            strokePaint.strokeWidth = 4f
            canvas.drawArc(rect, -138f, 68f, false, strokePaint)
        }

        if (showPlayerTag || r.invulnerableMs > 0L) {
            val tagColor = if (isGoldP2) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt()
            val playerTag = if (isGoldP2) "P2" else "P1"
            val protected = r.invulnerableMs > 0L
            val label = if (protected) {
                val seconds = ceil(r.invulnerableMs / 1000.0).toInt()
                val prefix = if (showPlayerTag) "$playerTag  " else ""
                "${prefix}SAFE ${seconds}s"
            } else {
                playerTag
            }
            val halfWidth = if (protected) 80f else 34f
            val tagY = y - heroH - 18f * scale
            ArcadeArt.drawGlassPill(canvas, x - halfWidth, tagY - 26f, x + halfWidth, tagY + 6f, 13f, 0xCC09101E.toInt(), tagColor, 2.5f)
            ArcadeArt.drawOutlinedText(canvas, label, x, tagY - 2f, 22f, tagColor, outlineWidth = 3f)
        }
    }

    private fun drawHeroPose(
        canvas: Canvas,
        x: Float,
        y: Float,
        heroH: Float,
        ducking: Boolean,
        airborne: Boolean,
        useRunB: Boolean,
        strideFlip: Float,
        tiltDeg: Float,
        spinAngle: Float,
        character: TrailCharacter,
        isGoldP2: Boolean,
        applyGoldFilter: Boolean,
    ) {
        val sc = heroH / 265f
        if (character != TrailCharacter.DASH) {
            val portrait = assets.portrait(character)
            if (portrait != null) {
                val height = heroH * if (ducking) 0.62f else 1f
                val width = height * portrait.width / portrait.height
                canvas.withSave {
                    translate(x, y)
                    rotate(if (airborne) tiltDeg - 15f else tiltDeg, 0f, -height / 2f)
                    scale(strideFlip, 1f)
                    rect.set(-width / 2f, -height, width / 2f, 0f)
                    drawBitmap(portrait, null, rect, bitmapPaint)
                }
                return
            }
        }
        when {
            airborne -> {
                val spinBmp = assets.heroSpinball
                val spinY = y - 108f * sc
                val spinSize = 165f * sc
                if (spinBmp != null) {
                    if (isGoldP2 && applyGoldFilter) bitmapPaint.colorFilter = p2GoldFilter
                    canvas.withSave {
                        translate(x, spinY)
                        rotate(spinAngle)
                        rect.set(-spinSize / 2f, -spinSize / 2f, spinSize / 2f, spinSize / 2f)
                        drawBitmap(spinBmp, null, rect, bitmapPaint)
                    }
                    if (isGoldP2 && applyGoldFilter) bitmapPaint.colorFilter = null
                } else {
                    paint.color = if (isGoldP2) 0xFFFACC15.toInt() else 0xFF2563EB.toInt()
                    canvas.drawCircle(x, spinY, 68f * sc, paint)
                }
            }
            ducking -> {
                val slideBmp = assets.heroSlide
                if (slideBmp != null) {
                    val drawH = 212f * sc
                    val drawW = drawH * (slideBmp.width.toFloat() / slideBmp.height.coerceAtLeast(1))
                    if (isGoldP2 && applyGoldFilter) bitmapPaint.colorFilter = p2GoldFilter
                    canvas.withSave {
                        translate(x, y)
                        rotate(tiltDeg * 0.5f, 0f, -75f * sc)
                        rect.set(-drawW / 2f, -drawH, drawW / 2f, 0f)
                        drawBitmap(slideBmp, null, rect, bitmapPaint)
                    }
                    if (isGoldP2 && applyGoldFilter) bitmapPaint.colorFilter = null
                } else {
                    val fallback = if (isGoldP2) assets.rivalVolt else assets.heroRun
                    val crouchScaleY = 0.62f
                    if (fallback != null) {
                        val drawW = heroH * (fallback.width.toFloat() / fallback.height.coerceAtLeast(1))
                        canvas.withSave {
                            translate(x, y)
                            rotate(-24f, 0f, -95f * crouchScaleY * sc)
                            scale(strideFlip, crouchScaleY)
                            rect.set(-drawW / 2f, -heroH, drawW / 2f, 0f)
                            drawBitmap(fallback, null, rect, bitmapPaint)
                        }
                    } else {
                        paint.color = if (isGoldP2) 0xFFFACC15.toInt() else 0xFF2563EB.toInt()
                        canvas.drawCircle(x, y - 65f * sc, 55f * sc, paint)
                    }
                }
            }
            isGoldP2 -> {
                val voltBmp = assets.rivalVolt ?: assets.heroRun
                if (voltBmp != null) {
                    if (assets.rivalVolt == null && applyGoldFilter) bitmapPaint.colorFilter = p2GoldFilter
                    val drawW = heroH * (voltBmp.width.toFloat() / voltBmp.height.coerceAtLeast(1))
                    canvas.withSave {
                        translate(x, y)
                        rotate(tiltDeg, 0f, -95f * sc)
                        scale(strideFlip, 1f)
                        rect.set(-drawW / 2f, -heroH, drawW / 2f, 0f)
                        drawBitmap(voltBmp, null, rect, bitmapPaint)
                    }
                    if (assets.rivalVolt == null && applyGoldFilter) bitmapPaint.colorFilter = null
                } else {
                    paint.color = 0xFFFACC15.toInt()
                    canvas.drawCircle(x, y - 105f * sc, 55f * sc, paint)
                }
            }
            else -> {
                val runBmp = (if (useRunB) assets.heroRunB else assets.heroRun) ?: assets.heroRun
                val flip = if (assets.heroRunB != null) 1f else strideFlip
                if (runBmp != null) {
                    val drawW = heroH * (runBmp.width.toFloat() / runBmp.height.coerceAtLeast(1))
                    canvas.withSave {
                        translate(x, y)
                        rotate(tiltDeg, 0f, -95f * sc)
                        scale(flip, 1f)
                        rect.set(-drawW / 2f, -heroH, drawW / 2f, 0f)
                        drawBitmap(runBmp, null, rect, bitmapPaint)
                    }
                } else {
                    paint.color = 0xFF2563EB.toInt()
                    canvas.drawCircle(x, y - 105f * sc, 55f * sc, paint)
                }
            }
        }
    }

    private fun drawScatteredRings(canvas: Canvas) {
        val ringBmp = assets.propRing
        for (sr in scatteredRings) {
            val alpha = (255f * (sr.lifeMs / 320f).coerceIn(0f, 1f)).toInt()
            val sz = 28f
            val spinFrac = 0.35f + 0.65f * abs(cos(sr.lifeMs / 65f))
            if (ringBmp != null) {
                bitmapPaint.alpha = alpha
                rect.set(sr.x - sz * spinFrac, sr.y - sz, sr.x + sz * spinFrac, sr.y + sz)
                canvas.drawBitmap(ringBmp, null, rect, bitmapPaint)
                bitmapPaint.alpha = 255
            } else {
                strokePaint.color = ColorUtils.setAlphaComponent(0xFFFFD166.toInt(), alpha)
                strokePaint.strokeWidth = 5f
                canvas.drawCircle(sr.x, sr.y, sz * 0.8f, strokePaint)
            }
        }
    }

    private fun drawSpeedLines(canvas: Canvas) {
        val phase = ((trail.elapsedMs % 400L) / 400f)
        strokePaint.color = ColorUtils.setAlphaComponent(0xFFFFFFFF.toInt(), 120)
        strokePaint.strokeWidth = 4.5f
        for (i in 0 until 14) {
            val angle = i * (2f * PI.toFloat() / 14f) + phase * 0.4f
            val r0 = 760f + (i % 3) * 40f
            val r1 = 1090f
            canvas.drawLine(
                CENTER + cos(angle) * r0,
                (GameSpace.HEIGHT / 2f) + sin(angle) * r0 * 0.56f,
                CENTER + cos(angle) * r1,
                (GameSpace.HEIGHT / 2f) + sin(angle) * r1 * 0.56f,
                strokePaint,
            )
        }
    }

    private fun drawRacingHud(canvas: Canvas, zoneAccent: Int) {
        val runners = trail.runners
        val twoPlayers = runners.size >= 2
        val primary = runners.firstOrNull()

        // 1. Top-center Zone Banner + optional P1 vs P2 Rank Chips + Final Sprint Callout
        val zoneBanner = "${trail.wave}/${TrailZone.entries.size}  ${trail.currentZone.title} • ${trail.currentZone.subtitle.uppercase()}"
        ArcadeArt.drawGlassPill(canvas, CENTER - 275f, 118f, CENTER + 275f, 150f, 14f, 0xC80B1424.toInt(), zoneAccent, 2f)
        ArcadeArt.drawOutlinedText(canvas, zoneBanner, CENTER, 141f, 20f, Color.WHITE, outlineWidth = 3f)

        var sprintTop = 158f
        if (twoPlayers) {
            val r0 = runners[0]
            val r1 = runners[1]
            val pop0 = if (rankPopMs > 0L && !r0.eliminated && r0.rank == 1) 1f + 0.14f * sin((rankPopMs / 460f) * PI).toFloat() else 1f
            val pop1 = if (rankPopMs > 0L && !r1.eliminated && r1.rank == 1) 1f + 0.14f * sin((rankPopMs / 460f) * PI).toFloat() else 1f
            drawPlayerPlacePill(canvas, CENTER - 236f, 158f, CENTER - 10f, 198f, "P1", r0.rank, scores.getOrElse(r0.slot) { 0 }, 0xFF38BDF8.toInt(), pop0, r0.eliminated)
            drawPlayerPlacePill(canvas, CENTER + 10f, 158f, CENTER + 236f, 198f, "P2", r1.rank, scores.getOrElse(r1.slot) { 0 }, 0xFFFACC15.toInt(), pop1, r1.eliminated)
            sprintTop = 206f
        }

        if (secondsLeft in 1..15) {
            val flashAlpha = (150 + 100 * abs(sin(trail.elapsedMs / 180.0))).toInt().coerceIn(0, 255)
            ArcadeArt.drawGlassPill(canvas, CENTER - 110f, sprintTop, CENTER + 110f, sprintTop + 28f, 12f, 0xDD450A0A.toInt(), ColorUtils.setAlphaComponent(0xFFF43F5E.toInt(), flashAlpha), 2f)
            ArcadeArt.drawOutlinedText(canvas, "FINAL SPRINT!", CENTER, sprintTop + 21f, 19f, 0xFFFECDD3.toInt(), outlineWidth = 3f)
        }

        // 2. Top-right Brushed-Metal Ring Tachometer & Speed Gauge + MPH
        val dialCx = 1712f
        val dialCy = 186f
        val dialR = 56f
        paint.color = 0xEE09101E.toInt()
        canvas.drawCircle(dialCx, dialCy, dialR + 4f, paint)
        strokePaint.color = 0xFF94A3B8.toInt()
        strokePaint.strokeWidth = 3.5f
        canvas.drawCircle(dialCx, dialCy, dialR + 3f, strokePaint)

        val activeRunners = runners.filterNot { it.eliminated }
        val leadRunner = activeRunners.minByOrNull { it.rank } ?: primary
        val speedMult = leadRunner?.speedMultiplier(trail.wave, true) ?: trail.speedMultiplier
        val speedBoost = (leadRunner?.boostMs ?: trail.boostMs) > 0L
        val shownRings = if (twoPlayers) runners.sumOf { it.rings } else trail.rings
        val shownMph = leadRunner?.displayMph(trail.wave, true) ?: trail.displayMph
        val shownStreak = activeRunners.maxOfOrNull { it.streak } ?: 0
        val anyTurbo = activeRunners.any { it.turboActive(true) }

        val speedFill = ((speedMult - 0.8f) / 1.2f).coerceIn(0f, 1f)
        for (i in 0 until 14) {
            val frac = i / 13f
            val a = Math.toRadians((-210.0 + frac * 240.0))
            val r0 = dialR - 11f
            val r1 = dialR - 3f
            strokePaint.color = when {
                frac <= speedFill && speedBoost -> 0xFF38BDF8.toInt()
                frac <= speedFill -> 0xFFFFD166.toInt()
                else -> 0x44475569
            }
            strokePaint.strokeWidth = 3.5f
            canvas.drawLine(
                dialCx + cos(a).toFloat() * r0,
                dialCy + sin(a).toFloat() * r0,
                dialCx + cos(a).toFloat() * r1,
                dialCy + sin(a).toFloat() * r1,
                strokePaint,
            )
        }
        val ringFill = (shownRings.coerceIn(0, 30) / 30f)
        ArcadeArt.drawArcRing(canvas, dialCx, dialCy, dialR - 14f, 6.5f, ringFill, 0x33475569, 0xFFFFD166.toInt())
        assets.propRing?.let { ringBmp ->
            rect.set(dialCx - 50f, dialCy - 56f, dialCx - 16f, dialCy - 22f)
            canvas.drawBitmap(ringBmp, null, rect, bitmapPaint)
        }
        ArcadeArt.drawOutlinedText(canvas, "$shownRings", dialCx, dialCy + 15f, 44f, Color.WHITE, outlineWidth = 5f)
        ArcadeArt.drawGlassPill(canvas, dialCx - 68f, 250f, dialCx + 68f, 286f, 14f, 0xCC0F172A.toInt(), 0xFF38BDF8.toInt(), 2f)
        ArcadeArt.drawOutlinedText(canvas, "$shownMph MPH", dialCx, 276f, 22f, 0xFF7DD3FC.toInt(), outlineWidth = 3f)
        if (shownStreak >= 3) {
            val comboCol = if (anyTurbo) 0xFFFACC15.toInt() else 0xFF4ADE80.toInt()
            val comboText = if (anyTurbo) "${shownStreak}× SUPERSONIC!" else "${shownStreak}× COMBO!"
            ArcadeArt.drawGlassPill(canvas, dialCx - 86f, 294f, dialCx + 86f, 326f, 12f, 0xCC0F172A.toInt(), comboCol, 2f)
            ArcadeArt.drawOutlinedText(canvas, comboText, dialCx, 317f, 18f, comboCol, outlineWidth = 3f)
        }

        // 3. Right-Edge Chaos-Gem Progress Ladder (1 medallion in 1P, 2 medallions in 2P)
        paint.color = 0xCC09101E.toInt()
        canvas.drawRoundRect(RAIL_X - 11f, RAIL_TOP - 5f, RAIL_X + 11f, RAIL_BOT + 5f, 11f, 11f, paint)
        strokePaint.color = 0xAA64748B.toInt()
        strokePaint.strokeWidth = 2f
        canvas.drawRoundRect(RAIL_X - 11f, RAIL_TOP - 5f, RAIL_X + 11f, RAIL_BOT + 5f, 11f, 11f, strokePaint)
        paint.shader = ladderShader
        canvas.drawRoundRect(RAIL_X - 4.5f, RAIL_TOP, RAIL_X + 4.5f, RAIL_BOT, 4.5f, 4.5f, paint)
        paint.shader = null

        val gemBmp = assets.hudChaosGem
        if (gemBmp != null) {
            val gr = 28f
            rect.set(RAIL_X - gr, RAIL_TOP - 56f, RAIL_X + gr, RAIL_TOP)
            canvas.drawBitmap(gemBmp, null, rect, bitmapPaint)
        } else {
            drawCrystalGem(canvas, RAIL_X, RAIL_TOP - 24f, 20f)
        }

        val yMin = RAIL_TOP + 26f
        val yMax = RAIL_BOT - 26f
        val ySpan = yMax - yMin
        if (activeRunners.size <= 1) {
            val soloRunner = activeRunners.firstOrNull() ?: primary
            val myY = (yMax - roundProgress * ySpan).coerceIn(yMin, yMax)
            val isGold = (soloRunner?.slot ?: 0) != 0
            drawPortraitMedallion(
                canvas,
                RAIL_X,
                myY,
                25f,
                if (isGold) 0xFFFACC15.toInt() else 0xFF38BDF8.toInt(),
                assets.portrait(leadCharacter.forRunner(soloRunner?.slot ?: 0)),
            )
        } else {
            val r0 = activeRunners[0]
            val r1 = activeRunners[1]
            val avgDist = (r0.distanceMeters + r1.distanceMeters) * 0.5f
            val baseFrac = roundProgress
            val f0 = (baseFrac + (r0.distanceMeters - avgDist) / 140f).coerceIn(0.03f, 0.97f)
            val f1 = (baseFrac + (r1.distanceMeters - avgDist) / 140f).coerceIn(0.03f, 0.97f)
            val y0 = (yMax - f0 * ySpan).coerceIn(yMin, yMax)
            val y1 = (yMax - f1 * ySpan).coerceIn(yMin, yMax)
            val dxNudge = if (abs(y0 - y1) < 28f) 8f else 0f
            drawPortraitMedallion(canvas, RAIL_X - dxNudge, y0, 23f, 0xFF38BDF8.toInt(), assets.portrait(leadCharacter.forRunner(r0.slot)))
            drawPortraitMedallion(canvas, RAIL_X + dxNudge, y1, 23f, 0xFFFACC15.toInt(), assets.portrait(leadCharacter.forRunner(r1.slot)))
        }

        // 4. Bottom Power-Up Orbs (Bottom-Left P1, plus Bottom-Right P2 when 2 players are active)
        val p1 = runners.firstOrNull()
        drawPowerUpOrb(
            canvas,
            cx = 136f,
            cy = 928f,
            runner = p1,
            prefix = if (twoPlayers) "P1 • " else "",
            defaultBorder = 0x8838BDF8.toInt(),
        )
        if (twoPlayers) {
            val p2 = runners[1]
            drawPowerUpOrb(
                canvas,
                cx = 1712f,
                cy = 928f,
                runner = p2,
                prefix = "P2 • ",
                defaultBorder = 0x88FACC15.toInt(),
            )
        }

        // 5. Compact Bottom-Center Lane/Posture Strip
        if (!twoPlayers) {
            val r = primary
            val posture = when {
                (r?.boostMs ?: trail.boostMs) > 0L -> "SONIC BOOST"
                (r?.jumpProgress(trail.elapsedMs, jumpDurationMs) ?: trail.jumpProgress) < 1f -> "SPIN JUMP"
                r?.ducking == true -> "POWER SLIDE"
                else -> (r?.lane ?: trail.lane).name
            }
            val activeLane = r?.lane ?: trail.lane
            ArcadeArt.drawGlassPill(canvas, CENTER - 170f, 1018f, CENTER + 170f, 1064f, 18f, 0xC40B1424.toInt(), 0x8838BDF8.toInt(), 2f)
            for (i in 0..2) {
                val dx = CENTER - 118f + i * 38f
                paint.color = if (activeLane.ordinal == i) 0xFF38BDF8.toInt() else 0x55475569
                canvas.drawCircle(dx, 1041f, 10f, paint)
            }
            ArcadeArt.drawOutlinedText(canvas, posture, CENTER + 56f, 1049f, 21f, Color.WHITE, outlineWidth = 3f)
        } else {
            val r0 = runners[0]
            val r1 = runners[1]
            val p1Text = if (r0.eliminated) "P1: OUT" else "P1: ${r0.lane.name}"
            val p2Text = if (r1.eliminated) "P2: OUT" else "P2: ${r1.lane.name}"
            val p1Col = if (r0.eliminated) 0xFF94A3B8.toInt() else 0xFF38BDF8.toInt()
            val p2Col = if (r1.eliminated) 0xFF94A3B8.toInt() else 0xFFFACC15.toInt()
            ArcadeArt.drawGlassPill(canvas, CENTER - 245f, 1018f, CENTER + 245f, 1064f, 18f, 0xC40B1424.toInt(), zoneAccent, 2f)
            ArcadeArt.drawOutlinedText(canvas, p1Text, CENTER - 116f, 1049f, 21f, p1Col, outlineWidth = 3f)
            paint.color = 0x8894A3B8.toInt()
            canvas.drawCircle(CENTER, 1041f, 4f, paint)
            ArcadeArt.drawOutlinedText(canvas, p2Text, CENTER + 116f, 1049f, 21f, p2Col, outlineWidth = 3f)
        }
    }

    private fun drawPlayerPlacePill(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        tag: String,
        rank: Int,
        score: Int,
        accent: Int,
        scale: Float,
        eliminated: Boolean = false,
    ) {
        val border = when {
            eliminated -> 0xFF64748B.toInt()
            rank == 1 -> 0xFFFACC15.toInt()
            else -> accent
        }
        val bg = if (eliminated) 0xCC181824.toInt() else 0xD00B1424.toInt()
        val label = if (eliminated) "$tag · $score  (OUT)" else "$tag · $score  (${ordinalLabel(rank)})"
        val textCol = if (eliminated) 0xFF94A3B8.toInt() else accent
        val cx = (left + right) * 0.5f
        val cy = (top + bottom) * 0.5f
        canvas.withSave {
            translate(cx, cy)
            scale(scale, scale)
            ArcadeArt.drawGlassPill(
                this,
                left - cx,
                top - cy,
                right - cx,
                bottom - cy,
                14f,
                bg,
                border,
                if (!eliminated && rank == 1) 3f else 2f,
            )
            ArcadeArt.drawOutlinedText(this, label, 0f, 8f, 21f, textCol, outlineWidth = 3f)
        }
    }

    private fun drawPowerUpOrb(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        runner: TrailRunner?,
        prefix: String,
        defaultBorder: Int,
    ) {
        val orbR = 82f
        val eliminated = runner?.eliminated == true
        val pu = if (eliminated) null else runner?.heldPowerUp
        val shieldOn = !eliminated && runner?.shieldActive == true
        val magnetOn = !eliminated && (runner?.magnetMs ?: 0L) > 0L
        val smashOn = !eliminated && (runner?.turboSmashMs ?: 0L) > 0L
        val orbBorder = when {
            eliminated -> 0x8864748B.toInt()
            pu != null -> pu.accentColor
            smashOn -> 0xFF38BDF8.toInt()
            shieldOn -> 0xFFC084FC.toInt()
            magnetOn -> 0xFFE879F9.toInt()
            else -> defaultBorder
        }

        paint.color = if (eliminated) 0xB8181824.toInt() else 0xD809101E.toInt()
        canvas.drawCircle(cx, cy, orbR, paint)
        strokePaint.color = 0xAA94A3B8.toInt()
        strokePaint.strokeWidth = 3f
        canvas.drawCircle(cx, cy, orbR + 2f, strokePaint)
        if (pu != null) {
            val pulseAlpha = (145 + 100 * abs(sin(trail.elapsedMs / 180.0))).toInt().coerceIn(0, 255)
            strokePaint.color = ColorUtils.setAlphaComponent(pu.accentColor, pulseAlpha)
            strokePaint.strokeWidth = 8.5f
            canvas.drawCircle(cx, cy, orbR + 5f, strokePaint)
        } else {
            strokePaint.color = orbBorder
            strokePaint.strokeWidth = 4.5f
            canvas.drawCircle(cx, cy, orbR, strokePaint)
        }
        val activeIcon = when {
            pu != null -> iconBitmapFor(pu)
            smashOn -> assets.iconBoost
            shieldOn || magnetOn -> assets.iconMagnet
            else -> null
        }
        if (activeIcon != null) {
            val ir = orbR * 0.86f
            rect.set(cx - ir, cy - ir, cx + ir, cy + ir)
            canvas.drawBitmap(activeIcon, null, rect, bitmapPaint)
        } else if (eliminated) {
            ArcadeArt.drawOutlinedText(canvas, "OUT", cx, cy + 16f, 40f, 0xFFFB7185.toInt(), outlineWidth = 4f)
        } else {
            ArcadeArt.drawOutlinedText(canvas, "?", cx, cy + 24f, 64f, 0xFF94A3B8.toInt(), outlineWidth = 4f)
        }
        val orbLabel = when {
            eliminated -> "${prefix}OUT OF HEARTS"
            pu != null -> "${prefix}RAISE HAND!"
            smashOn -> "${prefix}TURBO SMASH!"
            shieldOn -> "${prefix}SHIELD ON!"
            magnetOn -> "${prefix}RING MAGNET!"
            else -> "${prefix}GET [?] ORB"
        }
        ArcadeArt.drawGlassPill(canvas, cx - 104f, 1020f, cx + 104f, 1060f, 16f, 0xDD0F172A.toInt(), orbBorder, 2f)
        ArcadeArt.drawOutlinedText(canvas, orbLabel, cx, 1048f, 20f, Color.WHITE, outlineWidth = 3f)
    }

    private fun drawPortraitMedallion(canvas: Canvas, cx: Float, cy: Float, r: Float, borderColor: Int, bmp: Bitmap?) {
        paint.color = ColorUtils.setAlphaComponent(borderColor, 220)
        canvas.drawCircle(cx, cy, r + 3f, paint)
        paint.color = 0xFF0F172A.toInt()
        canvas.drawCircle(cx, cy, r, paint)
        if (bmp != null) {
            clipPath.rewind()
            clipPath.addCircle(cx, cy, r - 2f, Path.Direction.CW)
            canvas.withSave {
                clipPath(clipPath)
                srcRect.set(0, 0, bmp.width, (bmp.height * 0.62f).toInt().coerceAtLeast(1))
                rect.set(cx - r, cy - r, cx + r, cy + r)
                drawBitmap(bmp, srcRect, rect, bitmapPaint)
            }
        }
        strokePaint.color = borderColor
        strokePaint.strokeWidth = 3.5f
        canvas.drawCircle(cx, cy, r, strokePaint)
    }

    private fun drawCrystalGem(canvas: Canvas, cx: Float, cy: Float, r: Float) {
        path.rewind()
        path.moveTo(cx, cy - r)
        path.lineTo(cx + r * 0.78f, cy - r * 0.15f)
        path.lineTo(cx, cy + r)
        path.lineTo(cx - r * 0.78f, cy - r * 0.15f)
        path.close()
        paint.color = 0xFFEC4899.toInt()
        canvas.drawPath(path, paint)
        paint.color = 0xFFFBCFE8.toInt()
        canvas.drawCircle(cx - r * 0.18f, cy - r * 0.35f, r * 0.22f, paint)
        strokePaint.color = Color.WHITE
        strokePaint.strokeWidth = 2.5f
        canvas.drawPath(path, strokePaint)
    }

    private fun iconBitmapFor(powerUp: TrailPowerUp?): Bitmap? = when (powerUp) {
        TrailPowerUp.TURBO_BOOST -> assets.iconBoost
        TrailPowerUp.LIGHTNING_ZAP -> assets.iconZap
        TrailPowerUp.RING_MAGNET -> assets.iconMagnet
        null -> null
    }

    private fun ordinalLabel(rank: Int): String = when (rank) {
        1 -> "1st"
        2 -> "2nd"
        3 -> "3rd"
        else -> "${rank}th"
    }

    private val TrailLane.offset get() = (ordinal - TrailLane.CENTER.ordinal).toFloat()

    /** Elevated chase-camera perspective mapping: separates far upcoming waves cleanly while locking depth=1f at the hero. */
    private fun projectDepth(p: Float): Float {
        val clamped = p.coerceIn(0f, 1.12f)
        val z = 1f + (1f - clamped) * 2.35f
        return ((1f / z) - INV_Z_FAR) / (1f - INV_Z_FAR)
    }

    private fun trackX(laneOffset: Float, depth: Float) =
        CENTER + roadCurve * (1f - depth) * (1f - depth) + laneOffset * (36f + 426f * depth)

    private fun trackY(depth: Float): Float {
        val crest = (1f - depth).coerceIn(0f, 1f)
        val hill = sin(trail.trackScroll * 0.55f + crest * 2.4f) * crest * crest * 34f
        return HORIZON + (RUNNER_Y - HORIZON) * depth - hill
    }

    private fun quad(
        canvas: Canvas,
        color: Int,
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        x3: Float,
        y3: Float,
    ) {
        path.rewind()
        path.moveTo(x0, y0)
        path.lineTo(x1, y1)
        path.lineTo(x2, y2)
        path.lineTo(x3, y3)
        path.close()
        paint.color = color
        canvas.drawPath(path, paint)
    }

    private companion object {
        const val CENTER = GameSpace.WIDTH / 2f
        const val HORIZON = 272f
        const val RUNNER_Y = 945f
        const val TRACK_END = (GameSpace.HEIGHT - HORIZON) / (RUNNER_Y - HORIZON)
        const val P_BOTTOM = 1.053f
        const val INV_Z_FAR = 1f / 3.35f
        const val TRACK_SLICES = 36
        const val TRACK_COLS = 4
        const val AFTERIMAGE_SLOTS = 4
        const val MAX_SCENE_SLOTS = 96
        const val TRACKING_GRACE_MS = 1500L
        const val PLAYER_DROP_MS = 1000L
        const val RAIL_X = 1858f
        const val RAIL_TOP = 178f
        const val RAIL_BOT = 890f
        val LANE_COLS = floatArrayOf(-1.48f, -0.50f, 0.50f, 1.48f)
        val RAIL_EDGE_OFFSETS = floatArrayOf(-1.66f, 1.66f)
        val RAIL_DIV_OFFSETS = floatArrayOf(-0.50f, 0.50f)
    }
}
