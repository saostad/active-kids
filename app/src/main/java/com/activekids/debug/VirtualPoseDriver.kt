package com.activekids.debug

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.activekids.game.GameEngine
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.ObjectiveGame
import com.activekids.game.bubblepop.BubbleKind
import com.activekids.game.bubblepop.BubblePopGame
import com.activekids.game.motion.AlpineSkiGame
import com.activekids.game.motion.AnimalSafariGame
import com.activekids.game.motion.ArmPattern
import com.activekids.game.motion.BalloonVolleyGame
import com.activekids.game.motion.BeatStudioGame
import com.activekids.game.motion.CoasterAction
import com.activekids.game.motion.CoasterRushGame
import com.activekids.game.motion.DinoStompGame
import com.activekids.game.motion.DinoThreatKind
import com.activekids.game.motion.FloorIsLavaGame
import com.activekids.game.motion.FreezeDanceGame
import com.activekids.game.motion.FruitKind
import com.activekids.game.motion.FruitNinjaGame
import com.activekids.game.motion.HorseJumpGame
import com.activekids.game.motion.KayakFeatureKind
import com.activekids.game.motion.LavaPhase
import com.activekids.game.motion.MeteorShieldGame
import com.activekids.game.motion.MorningWorkoutGame
import com.activekids.game.motion.PenguinParadeGame
import com.activekids.game.motion.Point
import com.activekids.game.motion.PoseGuide
import com.activekids.game.motion.PoseMatchGame
import com.activekids.game.motion.ReefDiveGame
import com.activekids.game.motion.ReefItemKind
import com.activekids.game.motion.RiverKayakGame
import com.activekids.game.motion.SafariAnimal
import com.activekids.game.motion.ShapeGateGame
import com.activekids.game.motion.SkiFeatureKind
import com.activekids.game.motion.SkyGliderGame
import com.activekids.game.motion.SoccerGoalieGame
import com.activekids.game.motion.StarReachGame
import com.activekids.game.motion.StudioInstrument
import com.activekids.game.motion.StudioStage
import com.activekids.game.motion.TaekwondoDojoGame
import com.activekids.game.motion.TrailDashGame
import com.activekids.game.motion.TrailLane
import com.activekids.game.motion.TrailObstacleKind
import com.activekids.game.motion.YogaFlowGame
import com.activekids.game.motion.YogaTrainerGame
import com.activekids.pose.Landmark
import com.activekids.pose.PoseFrame
import com.activekids.pose.PoseLandmarks
import com.activekids.pose.TorsoAppearance
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.PI
import kotlin.math.sin

/**
 * Debug-only virtual player generator that produces smooth 30 FPS articulated BlazePose frames
 * and plays every game autonomously so we can visually inspect and verify everything on an emulator.
 */
class VirtualPoseDriver(private val engine: GameEngine) {
    private val handler = Handler(Looper.getMainLooper())
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    private var playerCount = 1
    private var simulateExitGesture = false
    private var startMs = 0L
    private val smoothedHands = Array(4) { arrayOf(Point(820f, 650f), Point(1100f, 650f)) }
    private val lastDanceHands = Array(4) { Point(820f, 520f) to Point(1100f, 520f) }
    private val frozenDanceHands = arrayOfNulls<Pair<Point, Point>>(4)
    private val lastDanceCx = FloatArray(4) { GameSpace.WIDTH / 2f }
    private val frozenDanceCx = arrayOfNulls<Float>(4)
    private val meteorBodyCx = FloatArray(4) { GameSpace.WIDTH / 2f }
    private val lavaBodyCx = FloatArray(4) { Float.NaN }
    private val dinoBodyCx = FloatArray(4) { Float.NaN }
    private val volleyBodyCx = FloatArray(4) { Float.NaN }

    private val backdrop: Bitmap by lazy { createLivingRoomBackdrop() }
    private val rosterBackdrops by lazy {
        List(3) { Bitmap.createBitmap(backdrop.width, backdrop.height, Bitmap.Config.ARGB_8888) }
    }
    private var rosterBackdropIndex = 0
    private var rosterFirstJoinMs: Long? = null
    private var rosterSecondJoinMs: Long? = null

    private val tick = object : Runnable {
        override fun run() {
            if (!_running.value) return
            emitFrame()
            handler.postDelayed(this, FRAME_INTERVAL_MS)
        }
    }

    fun start(players: Int = 1, testRoster: Boolean = false) {
        playerCount = players.coerceIn(1, 2)
        lavaBodyCx.fill(Float.NaN)
        dinoBodyCx.fill(Float.NaN)
        volleyBodyCx.fill(Float.NaN)
        engine.simulatedInputActive = true
        engine.simulatedRosterActive = testRoster
        rosterFirstJoinMs = null
        rosterSecondJoinMs = null
        if (!_running.value) {
            startMs = SystemClock.uptimeMillis()
            _running.value = true
            handler.post(tick)
        }
    }

    fun stop() {
        _running.value = false
        simulateExitGesture = false
        handler.removeCallbacks(tick)
        engine.simulatedInputActive = false
        engine.simulatedRosterActive = false
    }

    fun setPlayerCount(count: Int) {
        playerCount = count.coerceIn(1, 2)
    }

    fun setExitGesture(enabled: Boolean) {
        simulateExitGesture = enabled
    }

    private fun emitFrame() {
        val now = SystemClock.uptimeMillis()
        val elapsedSec = (now - startMs) / 1000f
        val mirror = engine.settings.mirrorView
        if (engine.simulatedRosterActive) {
            emitRosterFrame(now, mirror)
            return
        }
        val session = engine.game
        val activeGame = when (session) {
            is ObjectiveGame -> session.innerGame
            is com.activekids.game.ZombieStreetCampaign -> session.level.innerGame
            else -> session
        }
        val drivingGame = if (engine.game?.roundFinished == true) null else activeGame

        val poses = (0 until playerCount).map { slot ->
            buildPlayerPose(slot, playerCount, elapsedSec, mirror, drivingGame)
        }
        engine.submitSimulatedFrame(PoseFrame(backdrop, poses, now, 8L))
    }

    /** Exercise the live roster with scripted occlusions and returns. */
    private fun emitRosterFrame(now: Long, mirror: Boolean) {
        val enrolled = engine.roster.reservedTrackIds.size
        if (enrolled >= 1 && rosterFirstJoinMs == null) rosterFirstJoinMs = now
        if (enrolled >= 2 && rosterSecondJoinMs == null) rosterSecondJoinMs = now
        val firstHandUp = rosterFirstJoinMs == null
        val secondHandUp = rosterFirstJoinMs?.let { now - it >= 1_400L } == true && rosterSecondJoinMs == null
        val zombieRecovery = engine.game?.kind == GameKind.ZOMBIE_STREET
        val scenarioStart = if (zombieRecovery) rosterFirstJoinMs else rosterSecondJoinMs
        val elapsed = scenarioStart?.let { (now - it) / 1000f } ?: 0f
        val bitmap = rosterBackdrops[rosterBackdropIndex]
        rosterBackdropIndex = (rosterBackdropIndex + 1) % rosterBackdrops.size
        val canvas = Canvas(bitmap)
        canvas.drawBitmap(backdrop, 0f, 0f, null)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val poses = mutableListOf<List<Landmark>>()
        val appearances = mutableListOf<TorsoAppearance?>()
        fun person(fraction: Float, shirt: Int, raised: Boolean, footLift: Float = 0f, handsDown: Boolean = false) {
            val x = fraction * GameSpace.WIDTH
            val nose = Point(x, 300f)
            val ls = Point(x - 63f, 404f)
            val rs = Point(x + 63f, 404f)
            val handY = if (handsDown) 690f else 606f
            val lw = Point(x - 110f, handY)
            val rw = if (raised) Point(x + 78f, 246f) else Point(x + 110f, handY)
            val lm = packLandmarks(
                nose, ls, rs, Point(x - 105f, 509f), Point(x + 100f, if (raised) 340f else 509f), lw, rw,
                Point(x - 52f, 640f), Point(x + 52f, 640f), Point(x - 60f, 776f), Point(x + 60f, 776f),
                Point(x - 70f, 923f - footLift), Point(x + 70f, 923f), mirror,
            )
            poses += lm
            appearances += TorsoAppearance.sample(lm, 0.5f) { _, _ -> shirt }
            val center = lm[PoseLandmarks.NOSE].x * bitmap.width
            paint.color = shirt
            canvas.drawRoundRect(center - 51f, 263f, center + 51f, 423f, 15f, 15f, paint)
            canvas.drawCircle(center, 209f, 31f, paint)
        }
        if (zombieRecovery) {
            // Keep the player hidden past the old timeout, with a bystander at the old location.
            when {
                elapsed < 2.8f -> person(0.31f, 0xFFEF4454.toInt(), raised = firstHandUp)
                elapsed < 13f -> person(0.31f, 0xFFFFD53D.toInt(), raised = false)
                else -> {
                    val position = 0.75f - ((elapsed - 15f) * .18f).coerceIn(0f, .25f)
                    val street = (engine.game as? com.activekids.game.ZombieStreetCampaign)?.level?.innerGame
                        as? com.activekids.game.motion.ZombieStreetGame
                    val lifting = position <= 0.5f && street?.simulateCloseKick == true && elapsed % 0.65f in 0.31f..0.51f
                    val lift = if (lifting) 118f else 0f
                    person(position, 0xFFEF4454.toInt(), raised = false, footLift = lift, handsDown = true)
                }
            }
        } else {
            if (elapsed !in 2.5f..4.3f) person(0.31f, 0xFFEF4454.toInt(), raised = firstHandUp)
            if (elapsed !in 5.9f..8.1f) person(0.69f, 0xFF388CFF.toInt(), raised = secondHandUp)
            if (elapsed in 1.9f..4.7f) {
                val x = 0.71f - ((elapsed - 1.9f) / 2.8f).coerceIn(0f, 1f) * 0.47f
                person(x, 0xFFFFD53D.toInt(), raised = false)
            }
            if (elapsed in 5.3f..8.5f) {
                val x = 0.38f + ((elapsed - 5.3f) / 3.2f).coerceIn(0f, 1f) * 0.42f
                person(x, 0xFFFFD53D.toInt(), raised = false)
            }
        }
        engine.submitSimulatedFrame(PoseFrame(bitmap, poses, now, 8L, appearances = appearances))
    }

    private fun buildPlayerPose(
        slot: Int,
        totalPlayers: Int,
        t: Float,
        mirror: Boolean,
        game: com.activekids.game.Game?,
    ): List<Landmark> {
        val baseCx = when {
            game is com.activekids.game.motion.ZombieStreetGame -> GameSpace.WIDTH *
                (0.5f + 0.26f * (game.supplySide?.toFloat() ?: sin(t * 0.62f)))
            totalPlayers == 1 -> GameSpace.WIDTH / 2f
            slot == 0 -> GameSpace.WIDTH * 0.30f
            else -> GameSpace.WIDTH * 0.70f
        }
        val torso = 225f
        val baseHipY = 695f

        if (simulateExitGesture && game != null && slot == 0) {
            return buildStandingPose(
                baseCx,
                baseHipY,
                torso,
                Point(baseCx + torso * 0.34f, baseHipY - torso * 0.62f),
                Point(baseCx - torso * 0.34f, baseHipY - torso * 0.62f),
                mirror,
            )
        }

        val limbMode = engine.settings.limbInputMode
        val feetOnly = limbMode == com.activekids.settings.LimbInputMode.FEET_ONLY
        val buttOnly = limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY

        return when (game) {
            is com.activekids.game.motion.DuckPondGame, is com.activekids.game.motion.ZombieStreetGame -> {
                val pond = game as? com.activekids.game.motion.DuckPondGame
                val street = game as? com.activekids.game.motion.ZombieStreetGame
                val zone = pond?.targetZone ?: checkNotNull(street).targetZone
                val simulateShot = pond?.simulateShot ?: checkNotNull(street).simulateShot
                val column = zone % 3
                val reach = if (street != null && column == 1) {
                    val center = GameSpace.WIDTH / 2f
                    val edge = if (baseCx < center) 1430f else 490f
                    val fullReach = engine.settings.duckCenterPercent / 100f
                    torso * fullReach * (center - baseCx) / kotlin.math.abs(edge - baseCx)
                } else (column - 1) * torso
                val phase = t % 4f
                val closeKick = street?.simulateCloseKick == true && t % 0.9f in 0.45f..0.68f
                val kickLift = if (closeKick || (simulateShot && phase in 1f..1.5f)) torso * 0.55f else 0f
                val bump = if (simulateShot && phase in 3f..3.5f) torso * 0.55f else 0f
                val footY = baseHipY + torso * 1.28f + 12f
                val leftX = baseCx + bump - torso * 0.36f
                val rightX = baseCx + bump + torso * 0.36f
                val aimY = baseHipY - torso + (zone / 3 - 1) * torso * 0.62f
                val jump = if (street?.simulateReload == true && phase in 0.3f..0.82f) {
                    torso * .3f * sin((phase - .3f) / .52f * Math.PI).toFloat()
                } else 0f
                val idleY = baseHipY - torso * 0.08f
                val leftHand = if (column == 0) Point(leftX + reach, aimY - jump) else Point(leftX, idleY - jump)
                val rightHand = if (column == 0) Point(rightX, idleY - jump) else Point(rightX + reach, aimY - jump)
                buildStandingPose(baseCx + bump, baseHipY - jump, torso, leftHand, rightHand, mirror,
                    leftFootTarget = Point(baseCx - torso * 0.28f - 18f, footY - kickLift - jump),
                    rightFootTarget = Point(baseCx + torso * 0.28f + 18f, footY - jump))
            }
            is PoseMatchGame -> {
                val guide = game.currentPrompt.guide
                buildPoseFromGuide(baseCx, baseHipY, torso, guide, mirror)
            }
            is YogaTrainerGame -> {
                buildPoseFromGuide(baseCx, baseHipY, torso, game.currentYogaPose.guide, mirror)
            }
            is YogaFlowGame -> {
                buildPoseFromGuide(baseCx, baseHipY, torso, game.currentYogaPose.guide, mirror)
            }
            is MorningWorkoutGame -> {
                buildPoseFromGuide(baseCx, baseHipY, torso, game.activeGuide, mirror)
            }
            is TaekwondoDojoGame -> {
                buildPoseFromGuide(baseCx, baseHipY, torso, game.activeGuide, mirror)
            }
            is BubblePopGame -> {
                val safeBubbles = game.activeBubbles.filter { it.kind != BubbleKind.SPIKY && it.y in 210f..920f }
                val leftTarget = safeBubbles.filter { it.x <= baseCx + 90f }.minByOrNull { Point(it.x, it.y).distanceTo(smoothedHands[slot][0]) }
                val rightTarget = safeBubbles.filter { it.x >= baseCx - 90f && it.id != leftTarget?.id }.minByOrNull { Point(it.x, it.y).distanceTo(smoothedHands[slot][1]) }
                when {
                    buttOnly -> {
                        val bTarget = safeBubbles.filter { it.y in 440f..880f }
                            .minByOrNull { Point(it.x, it.y).distanceTo(Point(baseCx, baseHipY)) }
                            ?: safeBubbles.firstOrNull()
                        val targetCx = bTarget?.x ?: (baseCx + sin(t * 2.1f) * 140f)
                        val targetHipY = bTarget?.y?.coerceIn(470f, 860f) ?: baseHipY
                        val hipPt = smoothHand(slot, 0, targetCx, targetHipY, 45f)
                        buildStandingPose(
                            hipPt.x, hipPt.y, torso,
                            Point(hipPt.x - torso * 0.55f, hipPt.y - torso * 0.05f),
                            Point(hipPt.x + torso * 0.55f, hipPt.y - torso * 0.05f),
                            mirror,
                        )
                    }
                    feetOnly -> {
                        val lowTarget = safeBubbles.filter { it.y >= baseHipY - 30f }.minByOrNull { it.y } ?: leftTarget ?: rightTarget
                        val lf = lowTarget?.takeIf { it.x <= baseCx }?.let { Point(it.x, it.y) }
                        val rf = lowTarget?.takeIf { it.x > baseCx }?.let { Point(it.x, it.y) }
                        buildStandingPose(
                            baseCx, baseHipY, torso,
                            Point(baseCx - torso * 0.55f, baseHipY - torso * 0.05f),
                            Point(baseCx + torso * 0.55f, baseHipY - torso * 0.05f),
                            mirror, leftFootTarget = lf, rightFootTarget = rf,
                        )
                    }
                    else -> {
                        val lx = leftTarget?.x ?: (baseCx - torso * 0.72f + sin(t * 2.3f) * 80f)
                        val ly = leftTarget?.y ?: (baseHipY - torso * 0.9f)
                        val rx = rightTarget?.x ?: (baseCx + torso * 0.72f + sin(t * 2.1f + 1f) * 80f)
                        val ry = rightTarget?.y ?: (baseHipY - torso * 0.9f)
                        val lh = smoothHand(slot, 0, lx, ly, 42f)
                        val rh = smoothHand(slot, 1, rx, ry, 42f)
                        buildStandingPose(baseCx, baseHipY, torso, lh, rh, mirror)
                    }
                }
            }
            is StarReachGame -> {
                val target = game.debugActiveTarget(slot)
                when {
                    buttOnly -> {
                        val tx = target?.center?.x ?: baseCx
                        val ty = target?.center?.y?.coerceIn(450f, 890f) ?: baseHipY
                        val hipPt = smoothHand(slot, 0, tx, ty, 52f)
                        buildStandingPose(
                            hipPt.x, hipPt.y, torso,
                            Point(hipPt.x - torso * 0.55f, hipPt.y - torso * 0.05f),
                            Point(hipPt.x + torso * 0.55f, hipPt.y - torso * 0.05f),
                            mirror,
                        )
                    }
                    feetOnly -> {
                        val lf = target?.takeIf { it.center.x <= baseCx }?.center
                        val rf = target?.takeIf { it.center.x > baseCx }?.center
                        buildStandingPose(
                            baseCx, baseHipY, torso,
                            Point(baseCx - torso * 0.55f, baseHipY - torso * 0.05f),
                            Point(baseCx + torso * 0.55f, baseHipY - torso * 0.05f),
                            mirror, leftFootTarget = lf, rightFootTarget = rf,
                        )
                    }
                    else -> {
                        var lx = baseCx - torso * 0.6f
                        var ly = baseHipY - torso * 0.2f
                        var rx = baseCx + torso * 0.6f
                        var ry = baseHipY - torso * 0.2f
                        if (target != null) {
                            if (target.center.x <= baseCx) {
                                lx = target.center.x
                                ly = target.center.y
                            } else {
                                rx = target.center.x
                                ry = target.center.y
                            }
                        }
                        val lh = smoothHand(slot, 0, lx, ly, 55f)
                        val rh = smoothHand(slot, 1, rx, ry, 55f)
                        buildStandingPose(baseCx, baseHipY, torso, lh, rh, mirror)
                    }
                }
            }
            is TrailDashGame -> {
                var cx = baseCx
                var hipY = baseHipY
                val laneNow = game.currentLane(slot)
                val powerUpNow = game.heldPowerUp(slot)
                val approaching = game.activeObstacles.filter { game.debugObstacleProgress(it) in 0.48f..0.96f }
                val blockingHere = approaching.firstOrNull { it.lane == laneNow }
                val laneX = { targetLane: TrailLane ->
                    when (targetLane) {
                        TrailLane.LEFT -> baseCx - torso * 0.74f
                        TrailLane.RIGHT -> baseCx + torso * 0.74f
                        TrailLane.CENTER -> baseCx
                    }
                }
                if (blockingHere != null) {
                    val prog = game.debugObstacleProgress(blockingHere)
                    when (blockingHere.kind) {
                        TrailObstacleKind.LOG -> if (prog in 0.72f..0.95f) hipY -= torso * 0.34f
                        TrailObstacleKind.VINE -> if (prog > 0.66f) hipY += torso * 0.24f
                        TrailObstacleKind.BOULDER -> {
                            val open = TrailLane.entries.firstOrNull { cand ->
                                approaching.none { it.lane == cand && it.kind != TrailObstacleKind.LOG }
                            } ?: TrailLane.entries.first { it != blockingHere.lane }
                            cx = laneX(open)
                        }
                    }
                } else {
                    val safeItem = game.activeTrackItems.firstOrNull { item ->
                        game.debugItemProgress(item) in 0.35f..0.90f &&
                            approaching.none { it.lane == item.lane && it.kind != TrailObstacleKind.LOG }
                    }
                    val safeRing = game.activeCoins.firstOrNull { coin ->
                        !coin.elevated && approaching.none { it.lane == coin.lane }
                    }
                    when {
                        safeItem != null -> cx = laneX(safeItem.lane)
                        safeRing != null -> cx = laneX(safeRing.lane)
                    }
                }
                val lh = Point(cx - torso * 0.55f, hipY - torso * 0.1f)
                val rh = if (powerUpNow != null) {
                    Point(cx + torso * 0.38f, hipY - torso * 1.48f)
                } else {
                    Point(cx + torso * 0.55f, hipY - torso * 0.1f)
                }
                buildStandingPose(cx, hipY, torso, lh, rh, mirror)
            }
            is HorseJumpGame -> {
                val cue = game.activeCueForSim
                val shouldHop = cue != null && cue.msUntilTakeoff in -100L..250L
                val hipY = if (shouldHop) baseHipY - torso * 0.34f else baseHipY
                buildStandingPose(
                    baseCx,
                    hipY,
                    torso,
                    Point(baseCx - torso * 0.52f, hipY - torso * 0.1f),
                    Point(baseCx + torso * 0.52f, hipY - torso * 0.1f),
                    mirror,
                )
            }
            is SkyGliderGame -> {
                val target = game.nextRingForSim
                val dx = (target?.x ?: 0f) - game.gliderXForSim
                val tilt = (dx * 0.65f).coerceIn(-0.42f, 0.42f)
                val targetY = (target?.y ?: 0f).coerceIn(-0.80f, 0.72f)
                val shoulderY = baseHipY - torso
                val wristBaseY = shoulderY + targetY * torso * 0.65f
                buildStandingPose(
                    baseCx,
                    baseHipY,
                    torso,
                    Point(baseCx - torso * 0.95f, wristBaseY - tilt * torso),
                    Point(baseCx + torso * 0.95f, wristBaseY + tilt * torso),
                    mirror,
                    shoulderShiftX = tilt * torso * 0.25f,
                )
            }
            is AlpineSkiGame -> {
                val feat = game.nextFeatureForSim
                val desiredX = when (feat?.kind) {
                    SkiFeatureKind.SLALOM_GATE -> feat.x
                    SkiFeatureKind.ICE_HAZARD -> if (feat.x >= 0f) -0.6f else 0.6f
                    else -> 0f
                }
                val err = (desiredX - game.skierXForSim).coerceIn(-0.9f, 0.9f)
                val hipY = when {
                    feat?.kind == SkiFeatureKind.SNOW_RAMP && feat.progress > 0.72f -> baseHipY - torso * 0.36f
                    feat?.kind == SkiFeatureKind.TUCK_ZONE && feat.progress > 0.45f -> baseHipY + torso * 0.22f
                    else -> baseHipY
                }
                buildStandingPose(
                    baseCx,
                    hipY,
                    torso,
                    Point(baseCx - torso * 0.52f, hipY - torso * 0.12f),
                    Point(baseCx + torso * 0.52f, hipY - torso * 0.12f),
                    mirror,
                    shoulderShiftX = err * torso * 0.35f,
                )
            }
            is RiverKayakGame -> {
                val feat = game.nextFeatureForSim
                val desiredX = if (feat?.kind == KayakFeatureKind.RIVER_BOULDER) {
                    if (feat.x >= 0f) -0.62f else 0.62f
                } else {
                    feat?.x ?: 0f
                }
                val err = (desiredX - game.boatXForSim).coerceIn(-0.9f, 0.9f)
                val wave = ((sin((t * 9f).toDouble()).toFloat() + 1f) * 0.5f)
                val leftDip = if (err >= 0f) wave * torso * 0.65f else 0f
                val rightDip = if (err < 0f) wave * torso * 0.65f else 0f
                buildStandingPose(
                    baseCx,
                    baseHipY,
                    torso,
                    Point(baseCx - torso * 0.60f, baseHipY - torso * 0.85f + leftDip),
                    Point(baseCx + torso * 0.60f, baseHipY - torso * 0.85f + rightDip),
                    mirror,
                    shoulderShiftX = err * torso * 0.34f,
                )
            }
            is CoasterRushGame -> {
                val cue = game.activeCueForSim
                val action = if (cue != null && cue.msUntilTarget <= 650L) cue.cue.action else null
                val hipY = if (action == CoasterAction.DUCK) baseHipY + torso * 0.24f else baseHipY
                val shiftX = when (action) {
                    CoasterAction.LEAN_LEFT -> -torso * 0.22f
                    CoasterAction.LEAN_RIGHT -> torso * 0.22f
                    else -> 0f
                }
                val wristY = if (action == CoasterAction.HANDS_UP) hipY - torso * 1.48f else hipY - torso * 0.15f
                buildStandingPose(
                    baseCx,
                    hipY,
                    torso,
                    Point(baseCx + shiftX - torso * 0.45f, wristY),
                    Point(baseCx + shiftX + torso * 0.45f, wristY),
                    mirror,
                    shoulderShiftX = shiftX,
                )
            }
            is ReefDiveGame -> {
                val target = game.activeItemsForSim
                    .filter { it.kind != ReefItemKind.JELLYFISH }
                    .minByOrNull { kotlin.math.abs(it.x - baseCx) }
                val lx = target?.takeIf { it.x <= baseCx }?.x ?: (baseCx - torso * 0.6f)
                val ly = target?.takeIf { it.x <= baseCx }?.y ?: (baseHipY - torso * 0.9f)
                val rx = target?.takeIf { it.x > baseCx }?.x ?: (baseCx + torso * 0.6f)
                val ry = target?.takeIf { it.x > baseCx }?.y ?: (baseHipY - torso * 0.9f)
                buildStandingPose(
                    baseCx,
                    baseHipY,
                    torso,
                    smoothHand(slot, 0, lx, ly, 48f),
                    smoothHand(slot, 1, rx, ry, 48f),
                    mirror,
                )
            }
            is FruitNinjaGame -> {
                val fruits = game.activeFruitsForSim.filter { it.isOnScreen }
                val bombs = fruits.filter { it.kind == FruitKind.BOMB }
                val candidates = fruits.filter { it.kind != FruitKind.BOMB && it.y < 1010f }
                val primary = candidates
                    .filter { kotlin.math.abs(it.x - baseCx) < 700f }
                    .ifEmpty { candidates }
                    .minByOrNull { kotlin.math.abs(it.x - baseCx) }
                val sweepX = sin((t * 10f + slot * 1.4f).toDouble()).toFloat() * 110f
                val sweepY = kotlin.math.cos((t * 8f + slot).toDouble()).toFloat() * 48f
                fun dodgeBomb(hx: Float, hy: Float, fallbackX: Float, fallbackY: Float): Point {
                    val b = bombs.minByOrNull { kotlin.math.hypot(hx - it.x, hy - it.y) }
                        ?: return Point(hx, hy)
                    return if (kotlin.math.hypot(hx - b.x, hy - b.y) < b.kind.radius + 95f) {
                        Point(fallbackX, fallbackY)
                    } else {
                        Point(hx, hy)
                    }
                }
                val rawL = if (primary != null && primary.x <= baseCx) {
                    Point((primary.x + sweepX).coerceIn(180f, 1740f), (primary.y + sweepY).coerceIn(180f, 920f))
                } else {
                    Point(baseCx - torso * 0.65f, baseHipY - torso * 0.85f)
                }
                val rawR = if (primary != null && primary.x > baseCx) {
                    Point((primary.x + sweepX).coerceIn(180f, 1740f), (primary.y + sweepY).coerceIn(180f, 920f))
                } else {
                    Point(baseCx + torso * 0.65f, baseHipY - torso * 0.85f)
                }
                val safeL = dodgeBomb(rawL.x, rawL.y, baseCx - torso * 0.65f, baseHipY - torso * 0.25f)
                val safeR = dodgeBomb(rawR.x, rawR.y, baseCx + torso * 0.65f, baseHipY - torso * 0.25f)
                buildStandingPose(
                    baseCx,
                    baseHipY,
                    torso,
                    smoothHand(slot, 0, safeL.x, safeL.y, 115f),
                    smoothHand(slot, 1, safeR.x, safeR.y, 115f),
                    mirror,
                )
            }
            is SoccerGoalieGame -> {
                val shots = game.activeShotsForSim
                val zoneShots = if (totalPlayers >= 2) {
                    shots.filter { s -> if (baseCx >= 960f) s.targetX >= 840f else s.targetX <= 1080f }
                } else {
                    shots
                }
                val shot = zoneShots.filter { it.inFlight }.maxByOrNull { it.progress }
                    ?: zoneShots.firstOrNull()
                    ?: if (totalPlayers == 1) game.nextShotForSim else null
                val shY = baseHipY - torso
                if (shot == null || !shot.inFlight) {
                    buildStandingPose(
                        baseCx,
                        baseHipY,
                        torso,
                        smoothHand(slot, 0, baseCx - torso * 0.85f, shY + torso * 0.20f, 70f),
                        smoothHand(slot, 1, baseCx + torso * 0.85f, shY + torso * 0.20f, 70f),
                        mirror,
                    )
                } else {
                    val aim = if (shot.progress >= 0.68f) shot.currentPoint() else Point(shot.targetX, shot.targetY)
                    val minCx = if (totalPlayers >= 2 && baseCx < 960f) 240f else if (totalPlayers >= 2) 980f else 280f
                    val maxCx = if (totalPlayers >= 2 && baseCx < 960f) 940f else 1680f
                    val cx = aim.x.coerceIn(minCx, maxCx)
                    val lx = if (aim.x <= cx) aim.x else cx - torso * 0.72f
                    val rx = if (aim.x > cx) aim.x else cx + torso * 0.72f
                    val ly = if (aim.x <= cx) aim.y else shY + torso * 0.25f
                    val ry = if (aim.x > cx) aim.y else shY + torso * 0.25f
                    buildStandingPose(
                        cx,
                        baseHipY,
                        torso,
                        smoothHand(slot, 0, lx, ly, 92f),
                        smoothHand(slot, 1, rx, ry, 92f),
                        mirror,
                    )
                }
            }
            is FloorIsLavaGame -> {
                val safeRocks = game.safeStoneXsForSim.sorted()
                val gemX = game.gemStoneXForSim
                val desiredX = when {
                    totalPlayers >= 2 && safeRocks.isNotEmpty() -> {
                        val halfSafe = if (slot == 0) safeRocks.filter { it <= 960f } else safeRocks.filter { it >= 960f }
                        val pool = halfSafe.ifEmpty { safeRocks }
                        val slotGem = gemX?.takeIf { gx -> if (slot == 0) gx <= 960f else gx >= 960f }
                        if (game.phaseForSim == LavaPhase.SAFE && slotGem != null) slotGem
                        else pool.minByOrNull { kotlin.math.abs(it - baseCx) } ?: baseCx
                    }
                    game.phaseForSim == LavaPhase.SAFE && gemX != null -> gemX
                    else -> safeRocks.minByOrNull { kotlin.math.abs(it - baseCx) } ?: baseCx
                }
                val sIdx = slot.coerceIn(0, 3)
                val prevX = lavaBodyCx[sIdx].takeIf { it.isFinite() } ?: baseCx
                val cx = prevX + (desiredX - prevX).coerceIn(-22f, 22f)
                lavaBodyCx[sIdx] = cx
                buildStandingPose(
                    cx,
                    baseHipY,
                    torso,
                    Point(cx - torso * 0.52f, baseHipY - torso * 0.12f),
                    Point(cx + torso * 0.52f, baseHipY - torso * 0.12f),
                    mirror,
                )
            }
            is DinoStompGame -> {
                val threats = game.activeThreatsForSim
                val pool = if (totalPlayers >= 2) {
                    val own = if (slot == 0) threats.filter { it.x <= 960f } else threats.filter { it.x >= 960f }
                    own
                } else {
                    threats
                }
                val threat = pool.minByOrNull { kotlin.math.abs(it.x - 960f) }
                val sIdx = slot.coerceIn(0, 3)
                val prevX = dinoBodyCx[sIdx].takeIf { it.isFinite() } ?: baseCx
                val rawGoalX = when {
                    game.roarReadyForSim -> baseCx
                    threat != null -> threat.x.coerceIn(
                        if (totalPlayers >= 2 && slot == 1) 1020f else 240f,
                        if (totalPlayers >= 2 && slot == 0) 900f else 1680f,
                    )
                    else -> baseCx
                }
                val cx = prevX + (rawGoalX - prevX).coerceIn(-34f, 34f)
                dinoBodyCx[sIdx] = cx
                when {
                    game.roarReadyForSim -> buildStandingPose(
                        cx, baseHipY, torso,
                        Point(cx - torso * 0.45f, baseHipY - torso * 1.48f),
                        Point(cx + torso * 0.45f, baseHipY - torso * 1.48f),
                        mirror,
                    )
                    threat?.kind == DinoThreatKind.UFO -> buildStandingPose(
                        cx, baseHipY, torso,
                        Point(
                            if (threat.x <= cx) threat.x else cx - torso * 0.58f,
                            if (threat.x <= cx) threat.y else baseHipY - torso * 0.72f,
                        ),
                        Point(
                            if (threat.x > cx) threat.x else cx + torso * 0.58f,
                            if (threat.x > cx) threat.y else baseHipY - torso * 0.72f,
                        ),
                        mirror,
                    )
                    threat != null -> {
                        val hop = if (sin((t * 14f).toDouble()) > 0.0) torso * 0.34f else 0f
                        buildStandingPose(
                            cx, baseHipY - hop, torso,
                            Point(cx - torso * 0.5f, baseHipY - torso * 0.2f),
                            Point(cx + torso * 0.5f, baseHipY - torso * 0.2f),
                            mirror,
                        )
                    }
                    else -> buildStandingPose(cx, baseHipY, torso, Point(cx - 90f, baseHipY - 60f), Point(cx + 90f, baseHipY - 60f), mirror)
                }
            }
            is BalloonVolleyGame -> {
                val balloons = game.activeBalloonsForSim
                val pool = if (totalPlayers >= 2) {
                    val own = if (slot == 0) balloons.filter { it.x <= 960f } else balloons.filter { it.x >= 960f }
                    own
                } else {
                    balloons
                }
                val target = pool.maxByOrNull { it.y }
                val sIdx = slot.coerceIn(0, 3)
                val prevX = volleyBodyCx[sIdx].takeIf { it.isFinite() } ?: baseCx
                val rawGoalX = when {
                    target != null -> target.x.coerceIn(
                        if (totalPlayers >= 2 && slot == 1) 1040f else 240f,
                        if (totalPlayers >= 2 && slot == 0) 880f else 1680f,
                    )
                    else -> baseCx
                }
                val cx = prevX + (rawGoalX - prevX).coerceIn(-30f, 30f)
                volleyBodyCx[sIdx] = cx
                val shY = baseHipY - torso
                val lx = if (target != null && target.x <= cx) target.x else cx - torso * 0.56f
                val ly = if (target != null && target.x <= cx) target.y else shY + torso * 0.15f
                val rx = if (target != null && target.x > cx) target.x else cx + torso * 0.56f
                val ry = if (target != null && target.x > cx) target.y else shY + torso * 0.15f
                buildStandingPose(
                    cx,
                    baseHipY,
                    torso,
                    Point(lx, ly),
                    Point(rx, ry),
                    mirror,
                )
            }
            is AnimalSafariGame -> {
                val shY = baseHipY - torso
                when (game.activeAnimalForSim) {
                    SafariAnimal.EAGLE -> buildStandingPose(baseCx, baseHipY, torso, Point(baseCx - torso * 0.95f, shY), Point(baseCx + torso * 0.95f, shY), mirror)
                    SafariAnimal.FROG -> buildStandingPose(baseCx, baseHipY + torso * 0.24f, torso, Point(baseCx - torso * 0.4f, baseHipY + torso * 0.1f), Point(baseCx + torso * 0.4f, baseHipY + torso * 0.1f), mirror)
                    SafariAnimal.FLAMINGO -> buildStandingPose(baseCx, baseHipY, torso, Point(baseCx - torso * 0.85f, shY), Point(baseCx + torso * 0.85f, shY), mirror, shoulderShiftX = torso * 0.14f)
                    SafariAnimal.ELEPHANT -> buildStandingPose(baseCx, baseHipY, torso, Point(baseCx - torso * 0.45f, shY + torso * 0.3f), Point(baseCx, shY + torso * 0.65f), mirror)
                    SafariAnimal.GIRAFFE -> buildStandingPose(baseCx, baseHipY, torso, Point(baseCx - torso * 0.4f, shY - torso * 0.48f), Point(baseCx + torso * 0.4f, shY - torso * 0.48f), mirror)
                    SafariAnimal.CRAB -> buildStandingPose(baseCx, baseHipY + torso * 0.16f, torso, Point(baseCx - torso * 0.85f, shY), Point(baseCx + torso * 0.85f, shY), mirror)
                }
            }
            is FreezeDanceGame -> {
                if (game.isFreezing) {
                    // Hold exact pose from the instant FREEZE starts so FreezeDanceLogic sees zero twitch!
                    val frozen = frozenDanceHands[slot] ?: lastDanceHands[slot].also { frozenDanceHands[slot] = it }
                    val fcx = frozenDanceCx[slot] ?: lastDanceCx[slot].also { frozenDanceCx[slot] = it }
                    buildStandingPose(fcx, baseHipY, torso, frozen.first, frozen.second, mirror)
                } else {
                    frozenDanceHands[slot] = null
                    frozenDanceCx[slot] = null
                    val wave = sin(t * 7.5f)
                    val cx = baseCx + wave * 35f
                    val lh = Point(cx - torso * (0.75f + 0.35f * wave), baseHipY - torso * (0.9f + 0.55f * sin(t * 6f)))
                    val rh = Point(cx + torso * (0.75f - 0.35f * wave), baseHipY - torso * (0.9f - 0.55f * sin(t * 6f)))
                    lastDanceHands[slot] = lh to rh
                    lastDanceCx[slot] = cx
                    buildStandingPose(cx, baseHipY, torso, lh, rh, mirror)
                }
            }
            is PenguinParadeGame -> {
                val nextRow = game.pendingRows.firstOrNull()
                val desiredX = nextRow?.fish?.toFloat() ?: 0f
                val err = (desiredX - game.penguinPosition).coerceIn(-1f, 1f)
                val leanShift = err * torso * 0.28f
                val lh = Point(baseCx + leanShift - torso * 0.75f, baseHipY - torso * 0.65f)
                val rh = Point(baseCx + leanShift + torso * 0.75f, baseHipY - torso * 0.65f)
                buildStandingPose(baseCx, baseHipY, torso, lh, rh, mirror, shoulderShiftX = leanShift)
            }
            is MeteorShieldGame -> {
                val visibleMeteors = game.pendingMeteors.filter { it.slot == slot }.map { game.meteorPoint(it) }.filter { it.y >= 0f }
                val target = visibleMeteors.maxByOrNull { it.y }
                val bounds = when {
                    totalPlayers == 1 -> 260f..1660f
                    slot == 0 -> 220f..780f
                    else -> 1140f..1700f
                }
                if (target != null) {
                    val step = (target.x.coerceIn(bounds) - meteorBodyCx[slot]).coerceIn(-36f, 36f)
                    meteorBodyCx[slot] = (meteorBodyCx[slot] + step).coerceIn(bounds)
                }
                val cx = meteorBodyCx[slot]
                when {
                    buttOnly -> {
                        val hipY = target?.y?.coerceIn(470f, 890f) ?: baseHipY
                        buildStandingPose(
                            cx, hipY, torso,
                            Point(cx - torso * 0.55f, hipY - torso * 0.05f),
                            Point(cx + torso * 0.55f, hipY - torso * 0.05f),
                            mirror,
                        )
                    }
                    feetOnly -> {
                        val lf = target?.takeIf { it.x <= cx }
                        val rf = target?.takeIf { it.x > cx }
                        buildStandingPose(
                            cx, baseHipY, torso,
                            Point(cx - torso * 0.55f, baseHipY - torso * 0.05f),
                            Point(cx + torso * 0.55f, baseHipY - torso * 0.05f),
                            mirror, leftFootTarget = lf, rightFootTarget = rf,
                        )
                    }
                    else -> {
                        val lx = target?.takeIf { it.x <= cx }?.x ?: (cx - torso * 0.7f)
                        val ly = target?.takeIf { it.x <= cx }?.y ?: (baseHipY - torso * 1.1f)
                        val rx = target?.takeIf { it.x > cx }?.x ?: (cx + torso * 0.7f)
                        val ry = target?.takeIf { it.x > cx }?.y ?: (baseHipY - torso * 1.1f)
                        val lh = smoothHand(slot, 0, lx, ly, 58f)
                        val rh = smoothHand(slot, 1, rx, ry, 58f)
                        buildStandingPose(cx, baseHipY, torso, lh, rh, mirror)
                    }
                }
            }
            is ShapeGateGame -> {
                val pattern = game.debugExpectedPattern(slot)
                buildArmPatternPose(baseCx, baseHipY, torso, pattern, mirror)
            }
            is BeatStudioGame -> {
                var lh = Point(baseCx - torso * 0.48f, baseHipY - torso * 0.1f)
                var rh = Point(baseCx + torso * 0.48f, baseHipY - torso * 0.1f)
                var lf: Point? = null
                var rf: Point? = null
                var hipCx = baseCx
                var hipY = baseHipY
                when (game.debugStage) {
                    StudioStage.GUIDED -> {
                        val guided = game.debugGuidedTarget
                        val strike = (t % 0.65f) < 0.38f
                        if (guided != null && strike) {
                            val (inst, pt) = guided
                            when {
                                buttOnly -> {
                                    val hp = smoothHand(slot, 0, pt.x, pt.y, 85f)
                                    hipCx = hp.x
                                    hipY = hp.y
                                    lh = Point(hipCx - torso * 0.48f, hipY - torso * 0.1f)
                                    rh = Point(hipCx + torso * 0.48f, hipY - torso * 0.1f)
                                }
                                feetOnly -> if (inst.ordinal < 3) lf = pt else rf = pt
                                else -> when (inst) {
                                    StudioInstrument.SYNTH, StudioInstrument.SNARE -> lh = pt
                                    StudioInstrument.BELL, StudioInstrument.LEAD -> rh = pt
                                    StudioInstrument.KICK -> lf = pt
                                    StudioInstrument.BASS -> rf = pt
                                }
                            }
                        }
                    }
                    StudioStage.JAM -> {
                        val centers = game.debugPadCenters
                        val inst = StudioInstrument.entries[((t / 0.65f).toInt()) % StudioInstrument.entries.size]
                        val strike = (t % 0.65f) < 0.36f
                        val pt = centers[inst]
                        if (pt != null && strike) {
                            when {
                                buttOnly -> {
                                    val hp = smoothHand(slot, 0, pt.x, pt.y, 85f)
                                    hipCx = hp.x
                                    hipY = hp.y
                                    lh = Point(hipCx - torso * 0.48f, hipY - torso * 0.1f)
                                    rh = Point(hipCx + torso * 0.48f, hipY - torso * 0.1f)
                                }
                                feetOnly -> if (inst.ordinal < 3) lf = pt else rf = pt
                                else -> when (inst) {
                                    StudioInstrument.SYNTH, StudioInstrument.SNARE -> lh = pt
                                    StudioInstrument.BELL, StudioInstrument.LEAD -> rh = pt
                                    StudioInstrument.KICK -> lf = pt
                                    StudioInstrument.BASS -> rf = pt
                                }
                            }
                        }
                    }
                    StudioStage.PLAYBACK, StudioStage.COMPLETE -> Unit
                }
                buildStandingPose(
                    hipCx, hipY, torso,
                    smoothHand(slot, 0, lh.x, lh.y, 85f),
                    smoothHand(slot, 1, rh.x, rh.y, 85f),
                    mirror,
                    leftFootTarget = lf,
                    rightFootTarget = rf,
                )
            }
            else -> {
                // Menu / Neutral standing pose with subtle natural breathing
                val breathe = sin(t * 2f) * 8f
                val lh = Point(baseCx - torso * 0.56f, baseHipY - torso * 0.05f + breathe)
                val rh = Point(baseCx + torso * 0.56f, baseHipY - torso * 0.05f + breathe)
                buildStandingPose(baseCx, baseHipY, torso, lh, rh, mirror)
            }
        }
    }

    private fun smoothHand(slot: Int, handIdx: Int, tx: Float, ty: Float, maxStep: Float): Point {
        val cur = smoothedHands[slot.coerceIn(0, 3)][handIdx]
        val dx = (tx - cur.x).coerceIn(-maxStep, maxStep)
        val dy = (ty - cur.y).coerceIn(-maxStep, maxStep)
        val next = Point(cur.x + dx, cur.y + dy)
        smoothedHands[slot.coerceIn(0, 3)][handIdx] = next
        return next
    }

    private fun buildArmPatternPose(cx: Float, hipY: Float, torso: Float, pattern: ArmPattern, mirror: Boolean): List<Landmark> {
        val shoulderY = hipY - torso
        val sx = cx + pattern.lean * torso
        val lh = Point(sx + pattern.left.x * torso, shoulderY + pattern.left.y * torso)
        val rh = Point(sx + pattern.right.x * torso, shoulderY + pattern.right.y * torso)
        return buildStandingPose(cx, hipY, torso, lh, rh, mirror, shoulderShiftX = pattern.lean * torso)
    }

    private fun buildStandingPose(
        cx: Float,
        hipY: Float,
        torso: Float,
        leftHand: Point,
        rightHand: Point,
        mirror: Boolean,
        shoulderShiftX: Float = 0f,
        leftFootTarget: Point? = null,
        rightFootTarget: Point? = null,
    ): List<Landmark> {
        val ls = Point(cx + shoulderShiftX - torso * 0.36f, hipY - torso)
        val rs = Point(cx + shoulderShiftX + torso * 0.36f, hipY - torso)
        val le = Point((ls.x + leftHand.x) / 2f - 18f, (ls.y + leftHand.y) / 2f + 18f)
        val re = Point((rs.x + rightHand.x) / 2f + 18f, (rs.y + rightHand.y) / 2f + 18f)
        val lHip = Point(cx - torso * 0.22f, hipY)
        val rHip = Point(cx + torso * 0.22f, hipY)
        val lAnkle = leftFootTarget?.let { Point(it.x + 18f, it.y - 12f) } ?: Point(cx - torso * 0.28f, hipY + torso * 1.28f)
        val rAnkle = rightFootTarget?.let { Point(it.x - 18f, it.y - 12f) } ?: Point(cx + torso * 0.28f, hipY + torso * 1.28f)
        val lKnee = if (leftFootTarget != null) Point((lHip.x + lAnkle.x) * 0.5f - 24f, (lHip.y + lAnkle.y) * 0.5f - 18f) else Point(cx - torso * 0.25f, hipY + torso * 0.65f)
        val rKnee = if (rightFootTarget != null) Point((rHip.x + rAnkle.x) * 0.5f + 24f, (rHip.y + rAnkle.y) * 0.5f - 18f) else Point(cx + torso * 0.25f, hipY + torso * 0.65f)
        val nose = Point(cx + shoulderShiftX, hipY - torso - torso * 0.35f)
        return packLandmarks(nose, ls, rs, le, re, leftHand, rightHand, lHip, rHip, lKnee, rKnee, lAnkle, rAnkle, mirror)
    }

    private fun buildPoseFromGuide(cx: Float, hipY: Float, torso: Float, guide: PoseGuide, mirror: Boolean): List<Landmark> {
        fun place(p: Point) = Point(cx + p.x * torso, hipY + p.y * torso)
        val ls = place(guide.leftArm.start)
        val le = place(guide.leftArm.joint)
        val lw = place(guide.leftArm.end)
        val rs = place(guide.rightArm.start)
        val re = place(guide.rightArm.joint)
        val rw = place(guide.rightArm.end)
        val lHip = place(guide.leftLeg.start)
        val lKnee = place(guide.leftLeg.joint)
        val lAnkle = place(guide.leftLeg.end)
        val rHip = place(guide.rightLeg.start)
        val rKnee = place(guide.rightLeg.joint)
        val rAnkle = place(guide.rightLeg.end)
        val neckX = (ls.x + rs.x) / 2f
        val neckY = (ls.y + rs.y) / 2f
        val nose = Point(neckX, neckY - torso * 0.35f)
        return packLandmarks(nose, ls, rs, le, re, lw, rw, lHip, rHip, lKnee, rKnee, lAnkle, rAnkle, mirror)
    }

    private fun packLandmarks(
        nose: Point,
        ls: Point, rs: Point,
        le: Point, re: Point,
        lw: Point, rw: Point,
        lh: Point, rh: Point,
        lk: Point, rk: Point,
        la: Point, ra: Point,
        mirror: Boolean,
    ): List<Landmark> {
        fun lm(p: Point): Landmark {
            val px = if (mirror) GameSpace.WIDTH - p.x else p.x
            return Landmark((px / GameSpace.WIDTH).coerceIn(0.01f, 0.99f), (p.y / GameSpace.HEIGHT).coerceIn(0.01f, 0.99f), 0.99f)
        }
        return MutableList(33) { Landmark(0.5f, 0.5f, 0f) }.apply {
            set(PoseLandmarks.NOSE, lm(nose))
            set(PoseLandmarks.LEFT_SHOULDER, lm(ls))
            set(PoseLandmarks.RIGHT_SHOULDER, lm(rs))
            set(PoseLandmarks.LEFT_ELBOW, lm(le))
            set(PoseLandmarks.RIGHT_ELBOW, lm(re))
            set(PoseLandmarks.LEFT_WRIST, lm(lw))
            set(PoseLandmarks.RIGHT_WRIST, lm(rw))
            set(PoseLandmarks.LEFT_INDEX, lm(lw))
            set(PoseLandmarks.RIGHT_INDEX, lm(rw))
            set(PoseLandmarks.LEFT_HIP, lm(lh))
            set(PoseLandmarks.RIGHT_HIP, lm(rh))
            set(PoseLandmarks.LEFT_KNEE, lm(lk))
            set(PoseLandmarks.RIGHT_KNEE, lm(rk))
            set(PoseLandmarks.LEFT_ANKLE, lm(la))
            set(PoseLandmarks.RIGHT_ANKLE, lm(ra))
            set(PoseLandmarks.LEFT_FOOT_INDEX, lm(Point(la.x - 18f, la.y + 12f)))
            set(PoseLandmarks.RIGHT_FOOT_INDEX, lm(Point(ra.x + 18f, ra.y + 12f)))
        }
    }

    private fun createLivingRoomBackdrop(): Bitmap {
        val bmp = Bitmap.createBitmap(1280, 720, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = LinearGradient(0f, 0f, 0f, 520f, 0xFF1F2B42.toInt(), 0xFF2D3F5E.toInt(), Shader.TileMode.CLAMP)
        c.drawRect(0f, 0f, 1280f, 520f, p)
        p.shader = null
        // Warm wood floor
        p.color = 0xFF473328.toInt()
        c.drawRect(0f, 520f, 1280f, 720f, p)
        p.color = 0xFF5A4132.toInt()
        c.drawRect(0f, 520f, 1280f, 535f, p)
        // Subtle play mat
        p.color = 0xFF29435C.toInt()
        c.drawRoundRect(RectF(260f, 560f, 1020f, 695f), 28f, 28f, p)
        // Wall window glow
        p.color = 0x337DD3FC
        c.drawRoundRect(RectF(80f, 80f, 270f, 340f), 16f, 16f, p)
        c.drawRoundRect(RectF(1010f, 80f, 1200f, 340f), 16f, 16f, p)
        return bmp
    }

    private companion object {
        const val FRAME_INTERVAL_MS = 33L
    }
}
