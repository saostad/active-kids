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
import com.activekids.game.motion.AnimalSafariGame
import com.activekids.game.motion.BalloonVolleyGame
import com.activekids.game.motion.CoasterAction
import com.activekids.game.motion.CoasterRushGame
import com.activekids.game.motion.DawnFlight
import com.activekids.game.motion.DawnwingGame
import com.activekids.game.motion.FlightTrick
import com.activekids.game.motion.FloorIsLavaGame
import com.activekids.game.motion.FloorIsLavaLogic
import com.activekids.game.motion.FreezeDanceGame
import com.activekids.game.motion.FruitKind
import com.activekids.game.motion.FruitNinjaGame
import com.activekids.game.motion.HorseJumpGame
import com.activekids.game.motion.LavaPhase
import com.activekids.game.motion.MagicPianoGame
import com.activekids.game.motion.MagicPianoLogic
import com.activekids.game.motion.MeteorShieldGame
import com.activekids.game.motion.PenguinParadeGame
import com.activekids.game.motion.PianoTileState
import com.activekids.game.motion.Point
import com.activekids.game.motion.PoseGuide
import com.activekids.game.motion.SafariAnimal
import com.activekids.game.motion.SoccerGoalieGame
import com.activekids.game.motion.TaekwondoDojoGame
import com.activekids.game.motion.TrailDashGame
import com.activekids.game.motion.TrailLane
import com.activekids.game.motion.TrailObstacleKind
import com.activekids.game.motion.TrailSpecial
import com.activekids.game.motion.TrailThrow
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
    /** A part of the body on its way to a new place: slow, fast, slow. */
    private class Glide {
        private var from = Float.NaN
        private var to = Float.NaN
        private var startedMs = 0L
        private var at = Float.NaN

        fun toward(goal: Float, durationMs: Long): Float {
            val now = SystemClock.uptimeMillis()
            if (at.isNaN()) at = goal
            if (goal != to && (to.isNaN() || now - startedMs >= durationMs / 2)) {
                from = at
                to = goal
                startedMs = now
            }
            val t = ((now - startedMs) / durationMs.toFloat()).coerceIn(0f, 1f)
            at = from + (to - from) * t * t * t * (10f - 15f * t + 6f * t * t)
            return at
        }
    }

    private val handler = Handler(Looper.getMainLooper())
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    private var playerCount = 1
    private var simulateExitGesture = false
    private var seats = 1
    private var startMs = 0L
    private val smoothedHands = Array(4) { arrayOf(Point(820f, 650f), Point(1100f, 650f)) }
    private val lastDanceHands = Array(4) { Point(820f, 520f) to Point(1100f, 520f) }
    private val frozenDanceHands = arrayOfNulls<Pair<Point, Point>>(4)
    private val lastDanceCx = FloatArray(4) { GameSpace.WIDTH / 2f }
    private val frozenDanceCx = arrayOfNulls<Float>(4)
    private val flightGates = IntArray(4)
    private val trailBody = Array(4) { Glide() to Glide() }
    private var pianoCentre = GameSpace.WIDTH / 2f
    private val meteorBodyCx = FloatArray(4) { Float.NaN }
    private var penguinHopAt = -1000L
    private val lavaBodyCx = FloatArray(4) { Float.NaN }
    private val volleyBodyCx = FloatArray(4) { Float.NaN }
    private val bubbleBodyCx = FloatArray(4) { Float.NaN }
    private val keeperBodyCx = FloatArray(2) { Float.NaN }
    private val fruitBodyCx = FloatArray(4) { Float.NaN }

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

    /** With room for more [seats] than [players], others can come and go without anybody having to move over. */
    fun start(players: Int = 1, testRoster: Boolean = false, seats: Int = players) {
        playerCount = players.coerceIn(1, 4)
        this.seats = seats.coerceIn(1, 4)
        penguinHopAt = -1000L
        lavaBodyCx.fill(Float.NaN)
        volleyBodyCx.fill(Float.NaN)
        bubbleBodyCx.fill(Float.NaN)
        keeperBodyCx.fill(Float.NaN)
        fruitBodyCx.fill(Float.NaN)
        meteorBodyCx.fill(Float.NaN)
        pianoCentre = GameSpace.WIDTH / 2f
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
        playerCount = count.coerceIn(1, 4)
    }

    fun setExitGesture(enabled: Boolean) {
        simulateExitGesture = enabled
    }

    // Debug camera distances for emulator checks. Scale around the pelvis so a
    // player's lateral position and arm gestures survive a change of distance.
    var bodyScale = .68f
    var cropFeet = false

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
            is com.activekids.game.GameCampaign -> session.level.innerGame
            else -> session
        }
        val drivingGame = if (engine.game?.roundFinished == true) null else activeGame

        val poses = (0 until playerCount).map { slot ->
            buildPlayerPose(slot, maxOf(playerCount, seats), elapsedSec, mirror, drivingGame)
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
        val soloRecovery = engine.game?.kind == GameKind.ZOMBIE_STREET || engine.game?.kind == GameKind.RETRO_SONIC
        val scenarioStart = if (soloRecovery) rosterFirstJoinMs else rosterSecondJoinMs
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
        if (soloRecovery) {
            // Keep the player hidden past the old timeout, with a bystander at the old location.
            when {
                elapsed < 2.8f -> person(0.31f, 0xFFEF4454.toInt(), raised = firstHandUp)
                elapsed < 13f -> person(0.31f, 0xFFFFD53D.toInt(), raised = false)
                else -> {
                    val position = 0.75f - ((elapsed - 15f) * .18f).coerceIn(0f, .25f)
                    val street = (engine.game as? com.activekids.game.GameCampaign)?.level?.innerGame
                        as? com.activekids.game.motion.ZombieStreetGame
                    val lifting = position <= 0.5f && street?.simulateCloseKick == true && elapsed % 0.76f in 0.18f..0.54f
                    val lift = if (lifting) 118f else 0f
                    person(position, 0xFFEF4454.toInt(), raised = engine.playerPaused, footLift = lift, handsDown = !engine.playerPaused)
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

    internal fun buildPlayerPose(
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
            totalPlayers > 2 -> GameSpace.WIDTH * (0.14f + 0.24f * slot)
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
            is com.activekids.game.motion.PearlQuestGame -> {
                val at = game.choiceForSim
                val low = baseHipY + torso * .23f
                val high = baseHipY - torso * 1.16f
                val left = if (at == 0) Point(baseCx - torso, high) else Point(baseCx - torso * .36f, low)
                val right = when (at) {
                    1 -> Point(baseCx, high)
                    2 -> Point(baseCx + torso, high)
                    else -> Point(baseCx + torso * .36f, low)
                }
                buildStandingPose(baseCx, baseHipY, torso, left, right, mirror)
            }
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
                val bump = when {
                    !simulateShot || closeKick -> 0f
                    pond != null && phase in 3f..3.5f -> torso * 0.55f
                    street != null && phase in 2.4f..3.45f -> torso * .55f * sin((phase - 2.4f) * Math.PI.toFloat() / 1.05f)
                    else -> 0f
                }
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
            is com.activekids.game.motion.RetroSonicGame -> {
                // The bundled course is played by poses only. Imported games get a neutral stance.
                val time = game.practiceTimeMs?.let { (it % 16_000L) / 1000f } ?: 0f
                fun hold(from: Float, to: Float) = (minOf(time - from, to - time) / .14f).coerceIn(0f, 1f)
                fun hop(at: Float) = sin(((time - at) / .5f).coerceIn(0f, 1f) * Math.PI).toFloat()
                val walk = -hold(.6f, 1.85f) + hold(2.23f, 2.63f) + hold(3.39f, 4.13f) +
                    hold(4.71f, 6.22f) - hold(7.55f, 8.1f) - hold(8.8f, 9.64f) -
                    hold(10.25f, 11.1f) - hold(11.65f, 12.17f) + hold(13.5f, 14.75f)
                val cx = baseCx + walk * torso * .76f
                val lift = torso * .48f * (hop(2.17f) + hop(3.34f) + hop(7.52f) + hop(8.8f) + hop(9.97f) + hop(13.5f))
                val hip = baseHipY - lift + torso * .89f * (hold(6.36f, 7.1f) + hold(12.35f, 13.16f))
                val foot = baseHipY + torso * 1.28f + 12f - lift
                buildStandingPose(cx, hip, torso, Point(cx - 124f, hip - 80f), Point(cx + 124f, hip - 80f), mirror,
                    leftFootTarget = Point(cx - 81f, foot), rightFootTarget = Point(cx + 81f, foot))
            }
            is TaekwondoDojoGame -> {
                val lane = GameSpace.WIDTH / totalPlayers
                val inRange = engine.settings.minPlayerTorsoHeight * GameSpace.HEIGHT
                val size = minOf(torso, maxOf(lane / 3.45f, inRange + 1f))
                buildPoseFromGuide(lane * (slot + .5f), baseHipY, size, game.activeGuide, mirror)
            }
            is BubblePopGame -> {
                val lane = GameSpace.WIDTH / totalPlayers
                val home = (slot + .5f) * lane
                val safeBubbles = game.activeBubbles.filter {
                    it.kind != BubbleKind.SPIKY && it.y in 210f..890f && kotlin.math.abs(it.x - home) <= lane / 2
                }
                // Take a step instead of stretching an arm all the way across the TV.
                val last = bubbleBodyCx[slot].takeIf(Float::isFinite) ?: home
                val aim = safeBubbles.minByOrNull { it.y }?.x ?: home
                val space = (lane * .5f - torso * .75f).coerceAtLeast(0f)
                val stop = aim.coerceIn(home - space, home + space)
                val cx = last + (stop - last).coerceIn(-16f, 16f)
                bubbleBodyCx[slot] = cx
                fun reach(side: Float, point: Point): Point {
                    val shoulder = Point(cx + side * torso * .36f, baseHipY - torso)
                    val scale = (torso * 1.18f / point.distanceTo(shoulder).coerceAtLeast(1f)).coerceAtMost(1f)
                    return Point(shoulder.x + (point.x - shoulder.x) * scale, shoulder.y + (point.y - shoulder.y) * scale)
                }
                val leftTarget = safeBubbles.filter { it.x <= cx + 90f }.minByOrNull { Point(it.x, it.y).distanceTo(smoothedHands[slot][0]) }
                val rightTarget = safeBubbles.filter { it.x >= cx - 90f && it.id != leftTarget?.id }.minByOrNull { Point(it.x, it.y).distanceTo(smoothedHands[slot][1]) }
                when {
                    buttOnly -> {
                        val bTarget = safeBubbles.filter { it.y in 440f..880f }
                            .minByOrNull { Point(it.x, it.y).distanceTo(Point(cx, baseHipY)) }
                            ?: safeBubbles.firstOrNull()
                        val targetCx = bTarget?.x ?: (cx + sin(t * 2.1f) * 140f)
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
                        val lowTarget = safeBubbles.filter { it.y >= baseHipY && kotlin.math.abs(it.x - cx) <= torso }.minByOrNull { it.y }
                        val lf = lowTarget?.takeIf { it.x <= cx }?.let { Point(it.x, it.y) }
                        val rf = lowTarget?.takeIf { it.x > cx }?.let { Point(it.x, it.y) }
                        buildStandingPose(
                            cx, baseHipY, torso,
                            Point(cx - torso * 0.55f, baseHipY - torso * 0.05f),
                            Point(cx + torso * 0.55f, baseHipY - torso * 0.05f),
                            mirror, leftFootTarget = lf, rightFootTarget = rf,
                        )
                    }
                    else -> {
                        val lx = leftTarget?.x ?: (cx - torso * 0.72f + sin(t * 2.3f) * 80f)
                        val ly = leftTarget?.y ?: (baseHipY - torso * 0.9f)
                        val rx = rightTarget?.x ?: (cx + torso * 0.72f + sin(t * 2.1f + 1f) * 80f)
                        val ry = rightTarget?.y ?: (baseHipY - torso * 0.9f)
                        val lh = smoothHand(slot, 0, lx, ly, 42f)
                        val rh = smoothHand(slot, 1, rx, ry, 42f)
                        buildStandingPose(cx, baseHipY, torso, reach(-1f, lh), reach(1f, rh), mirror)
                    }
                }
            }
            is TrailDashGame -> {
                if (game.isFlight) {
                    val slot = game.debugSlotAt(baseCx) ?: slot
                    val pilot = game.debugPilot(slot)
                    if (pilot != null && flightGates[slot] != pilot.race.checkpoint) {
                        val race = pilot.race
                        flightGates[slot] = race.checkpoint
                        android.util.Log.i("VirtualFlight", "slot=$slot gate=${race.checkpoint} sector=${race.sector} " +
                            "rings=${race.totalRings} roll=${race.rolling} road=${race.bridge?.road} action=${race.trick} clears=${race.score} hits=${race.hits} points=${pilot.points}")
                    }
                    val shot = pilot?.moves?.incoming
                    val avoid = shot?.takeIf { it.leftMs < 420L }?.kind
                    val lean = if (avoid == TrailThrow.BOMB) (if (shot.aim > 0f) -.28f else .28f) * torso
                        else trailBody[slot].first.toward(game.flightTargetLean(slot) * torso, HOP_MS)
                    val spread = game.flightSpreadArms(slot) && (t + slot * 1.7f) % 5f < 3f
                    val reach = torso * if (spread) 1.4f else 0.45f
                    val row = pilot?.race?.takeIf { it.actionTime && avoid == null }
                    val action = row?.trick ?: row?.rings?.bonusMove?.takeIf {
                        it == FlightTrick.DIVE || row.arrivalMs < 2f * HOP_MS
                    }
                    val kick = if (pilot?.race?.trick == FlightTrick.BREAK) action == FlightTrick.BREAK
                        else pilot?.moves?.held != null && (t + slot * .7f) % 2.4f in 0.4f..0.8f
                    val hipY = trailBody[slot].second.toward(baseHipY + when {
                        avoid == TrailThrow.BALL || action == FlightTrick.CLIMB || action == FlightTrick.RELAY -> -torso * .48f
                        avoid == TrailThrow.ROCKET || action == FlightTrick.DIVE -> torso * .36f
                        else -> 0f
                    }, HOP_MS)
                    val handY = if (spread) hipY - torso else hipY
                    buildStandingPose(
                        baseCx, hipY, torso,
                        Point(baseCx + lean - reach, handY), Point(baseCx + lean + reach, handY),
                        mirror, shoulderShiftX = lean,
                        leftFootTarget = Point(baseCx - torso * .28f - 18f, baseHipY + torso * 1.28f + 12f),
                        rightFootTarget = if (kick) Point(baseCx + torso * .6f, hipY + torso * .7f)
                            else Point(baseCx + torso * .28f + 18f, baseHipY + torso * 1.28f + 12f),
                    )
                } else {
                    val body = trailBody[slot]
                // Seats go to whoever raised a hand first, which need not be the order in which these bodies stand.
                val slot = game.debugSlotAt(baseCx) ?: slot
                var cx = baseCx
                var hipY = baseHipY
                val laneNow = game.currentLane(slot)
                val powerUpNow = game.heldPowerUp(slot)
                val approaching = game.activeObstacles(slot).filter { game.debugObstacleProgress(slot, it) in 0.36f..0.96f && game.debugOnPath(slot, it.road, it.arrivesAtMs) }
                val blockingHere = approaching.firstOrNull { it.blocks(laneNow) }
                val fork = game.debugFork(slot)
                val laneX = { targetLane: TrailLane ->
                    baseCx + targetLane.offset * torso * game.laneStep
                }
                if (blockingHere != null) {
                    val prog = game.debugObstacleProgress(slot, blockingHere)
                    when (blockingHere.kind) {
                        TrailObstacleKind.LOG, TrailObstacleKind.GAP -> if (prog in 0.66f..0.95f) hipY -= torso * 0.34f
                        TrailObstacleKind.VINE -> if (prog > 0.66f) hipY += torso * 0.24f
                        TrailObstacleKind.BOULDER -> {
                            val open = game.runningLanes.firstOrNull { cand ->
                                approaching.none { it.lane == cand && it.kind != TrailObstacleKind.LOG }
                            } ?: game.runningLanes.first { it != blockingHere.lane }
                            cx = laneX(open)
                        }
                    }
                } else if (fork != null) {
                    // A different road at every fork.
                    val (section, metres) = fork
                    val pick = (section.start / 100f).toInt() + slot
                    if (section.kind == TrailSpecial.HIGH_ROAD) { if (metres < 8f) hipY -= torso * 0.34f }
                    else cx = laneX(if (section.kind == TrailSpecial.FORK) (if (pick % 2 == 0) TrailLane.LEFT else TrailLane.RIGHT) else TrailLane.classic[pick % 3])
                } else {
                    val safeItem = game.activeTrackItems(slot).firstOrNull { item ->
                        game.debugItemProgress(slot, item) in 0.35f..0.90f && game.debugOnPath(slot, item.road, item.arrivesAtMs) &&
                            approaching.none { it.lane == item.lane && it.kind != TrailObstacleKind.LOG }
                    }
                    val safeRing = game.activeCoins(slot).firstOrNull { coin ->
                        !coin.elevated && game.debugOnPath(slot, coin.road, coin.arrivesAtMs) && approaching.none { it.lane == coin.lane }
                    }
                    when {
                        safeItem != null -> cx = laneX(safeItem.lane)
                        safeRing != null -> cx = laneX(safeRing.lane)
                    }
                }
                // Every other player gets out of the way of what friends kick at them.
                game.debugIncoming(slot)?.takeIf { slot % 2 == 1 && it.second < 500L }?.let { (thrown, _) ->
                    when (thrown.kind) {
                        TrailThrow.BALL -> hipY = baseHipY - torso * 0.34f
                        TrailThrow.ROCKET -> hipY = baseHipY + torso * 0.24f
                        TrailThrow.BOMB -> cx = laneX(if (thrown.lane == TrailLane.CENTER) TrailLane.LEFT else TrailLane.CENTER)
                    }
                }
                val kicks = game.heldThrow(slot) != null && hipY == baseHipY && (t + slot * 0.7f) % 2.4f in 0.4f..0.8f
                // Steps, jumps and ducks the way people do, not in one instant.
                cx = body.first.toward(cx, STEP_MS)
                hipY = body.second.toward(hipY, HOP_MS)
                val lh = Point(cx - torso * 0.55f, hipY - torso * 0.1f)
                val rh = if (powerUpNow != null) {
                    Point(cx + torso * 0.38f, hipY - torso * 1.48f)
                } else {
                    Point(cx + torso * 0.55f, hipY - torso * 0.1f)
                }
                buildStandingPose(cx, hipY, torso, lh, rh, mirror, rightFootTarget = if (kicks) Point(cx + torso * 0.6f, hipY + torso * 0.7f) else null)
                }
            }
            is HorseJumpGame -> {
                val cue = game.activeCueForSim
                val shouldHop = cue != null && cue.msUntilTakeoff in -100L..250L
                val flag = game.flagForSim
                val hipY = if (shouldHop) baseHipY - torso * 0.34f else baseHipY
                buildStandingPose(
                    baseCx,
                    hipY,
                    torso,
                    Point(baseCx - torso * 0.52f, hipY - torso * if (flag == -1) 1.3f else .1f),
                    Point(baseCx + torso * 0.52f, hipY - torso * if (flag == 1) 1.3f else .1f),
                    mirror,
                )
            }
            is CoasterRushGame -> {
                val cue = game.activeCueForSim
                val action = if (cue != null && cue.msUntilTarget <= 650L) cue.cue.action else null
                val hipY = if (action == CoasterAction.DUCK) baseHipY + torso * 0.50f else baseHipY
                val shiftX = when (action) {
                    CoasterAction.LEAN_LEFT -> -torso * 0.22f
                    CoasterAction.LEAN_RIGHT -> torso * 0.22f
                    else -> 0f
                }
                val wristY = if (action == CoasterAction.HANDS_UP || (game.switchback && shiftX != 0f)) hipY - torso * 1.48f else hipY - torso * 0.15f
                buildStandingPose(
                    baseCx,
                    hipY,
                    torso,
                    Point(baseCx + shiftX - torso * 0.45f, wristY),
                    Point(baseCx + shiftX + torso * 0.45f, wristY),
                    mirror,
                    shoulderShiftX = shiftX,
                    leftFootTarget = Point(baseCx - torso * .28f - 18f, baseHipY + torso * 1.28f + 12f),
                    rightFootTarget = Point(baseCx + torso * .28f + 18f, baseHipY + torso * 1.28f + 12f),
                )
            }
            is FruitNinjaGame -> {
                val fruits = game.activeFruitsForSim.filter { it.isOnScreen }
                val bombs = fruits.filter { it.kind == FruitKind.BOMB }
                val candidates = fruits.filter { it.kind != FruitKind.BOMB && it.y in 185f..855f &&
                    (totalPlayers == 1 || (it.x < GameSpace.WIDTH / 2) == (baseCx < GameSpace.WIDTH / 2)) }
                val primary = candidates
                    .filter { kotlin.math.abs(it.x - baseCx) < 700f }
                    .ifEmpty { candidates }
                    .minByOrNull { kotlin.math.abs(it.x - baseCx) }
                val centre = fruitBodyCx[slot].takeIf { it.isFinite() } ?: baseCx
                val target = (primary?.x ?: baseCx).coerceIn(torso, GameSpace.WIDTH - torso)
                val cx = centre + (target - centre).coerceIn(-18f, 18f)
                fruitBodyCx[slot] = cx
                fun arm(hand: Int, goal: Point): Point {
                    val x = cx + (if (hand == 0) -.36f else .36f) * torso
                    val y = baseHipY - torso
                    val point = smoothHand(slot, hand, goal.x, goal.y, 65f)
                    val scale = minOf(1f, 1.18f * torso / point.distanceTo(Point(x, y)).coerceAtLeast(1f))
                    return Point(x + scale * (point.x - x), y + scale * (point.y - y))
                }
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
                    cx,
                    baseHipY,
                    torso,
                    arm(0, safeL),
                    arm(1, safeR),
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
                val aim = shot?.takeIf { it.inFlight }?.let {
                    if (it.progress >= .68f) it.currentPoint() else Point(it.targetX, it.targetY)
                }
                val leftSide = baseCx < GameSpace.WIDTH / 2
                val minCx = if (totalPlayers >= 2 && !leftSide) 980f else 280f
                val maxCx = if (totalPlayers >= 2 && leftSide) 940f else 1680f
                val old = keeperBodyCx[slot].takeIf { it.isFinite() } ?: baseCx
                val goal = (aim?.x ?: baseCx).coerceIn(minCx, maxCx)
                val cx = old + (goal - old).coerceIn(-18f, 18f)
                keeperBodyCx[slot] = cx
                fun glove(hand: Int): Point {
                    val side = if (hand == 0) -1f else 1f
                    val shoulder = Point(cx + side * .36f * torso, shY)
                    val target = if (aim != null && (aim.x <= cx) == (hand == 0)) aim
                        else Point(cx + side * .85f * torso, shY + .2f * torso)
                    val pt = smoothHand(slot, hand, target.x, target.y, 65f)
                    val k = minOf(1f, torso * 1.18f / pt.distanceTo(shoulder).coerceAtLeast(1f))
                    return Point(shoulder.x + k * (pt.x - shoulder.x), shY + k * (pt.y - shY))
                }
                buildStandingPose(cx, baseHipY, torso, glove(0), glove(1), mirror)
            }
            is FloorIsLavaGame -> {
                val field = game.lavaForSim
                val width = GameSpace.WIDTH / totalPlayers
                val middle = (slot + .5f) * width
                fun inZone(x: Float) = x >= slot * width && x < (slot + 1) * width
                val rocks = field.stoneXs.filter(::inZone)
                val prize = game.gemStoneXForSim?.takeIf(::inZone)
                val safe = game.safeStoneXsForSim.filter(::inZone)
                val ready = rocks[(field.wave + slot) % rocks.size]
                val last = lavaBodyCx[slot].takeIf { it.isFinite() } ?: middle
                val jumping = totalPlayers == 1 && field.wave % 3 == 1
                val step = when {
                    field.phase == LavaPhase.SAFE -> prize ?: ready
                    jumping -> field.dangerIndices.map { field.stoneXs[it] }.minBy { kotlin.math.abs(it - last) }
                    else -> safe.minByOrNull { kotlin.math.abs(it - last) } ?: last
                }
                val cx = last + (step - last).coerceIn(-22f, 22f)
                lavaBodyCx[slot] = cx
                // Place the simulated feet on the same perspective plane as the playable deck.
                val bodyHeight = torso * .82f
                val leapTime = when (field.phase) {
                    LavaPhase.SAFE -> 0f
                    LavaPhase.WARNING -> 180f - field.phaseRemainingMs
                    LavaPhase.ERUPTION -> 180f + field.phaseDurationMs - field.phaseRemainingMs
                }
                val fraction = (leapTime / 580f).coerceIn(0f, 1f)
                val rise = if (jumping) 4f * fraction * (1f - fraction) * bodyHeight * .42f else 0f
                val hip = FloorIsLavaLogic.DECK_Y - bodyHeight * 1.28f - rise
                buildStandingPose(
                    cx, hip, bodyHeight,
                    Point(cx - bodyHeight * .52f, hip - bodyHeight * .12f - rise),
                    Point(cx + bodyHeight * .52f, hip - bodyHeight * .12f - rise),
                    mirror,
                )
            }
            is BalloonVolleyGame -> {
                val ball = game.activeBalloonsForSim.single()
                val left = totalPlayers == 1 || slot == 0
                val sign = if (left) 1f else -1f
                val home = if (left) 520f else 1400f
                val assigned = if (left) game.aimForSim < 960f else game.aimForSim >= 960f
                val watch = if (left) ball.x <= 990f else ball.x >= 930f
                val incoming = watch && ball.vy > 0f
                val previous = volleyBodyCx[slot].takeIf { it.isFinite() } ?: home
                val aim = when {
                    watch -> ball.x
                    assigned -> game.aimForSim
                    else -> home
                }
                val position = (aim - sign * torso * .78f).coerceIn(if (left) 180f else 1060f, if (left) 860f else 1740f)
                val cx = previous + (position - previous).coerceIn(-19f, 19f)
                volleyBodyCx[slot] = cx
                val shY = baseHipY - torso
                fun reach(index: Int): Point {
                    val side = if (index == 0) -1f else 1f
                    val shoulder = Point(cx + side * .36f * torso, shY)
                    val striking = incoming && side == sign && ball.y >= shY - torso * .6f
                    val near = striking && ball.y >= shY - torso * .18f
                    val handX = if (striking) ball.x - sign * (if (near) 44f else 122f) else cx + side * torso * .7f
                    val handY = if (striking) ball.y + (if (near) 48f else 140f) else shY + torso * .52f
                    val hand = smoothHand(slot, index, handX, handY, 48f)
                    val scale = minOf(1f, 1.18f * torso / shoulder.distanceTo(hand).coerceAtLeast(1f))
                    return Point(shoulder.x + scale * (hand.x - shoulder.x), shY + scale * (hand.y - shY))
                }
                buildStandingPose(cx, baseHipY, torso, reach(0), reach(1), mirror)
            }
            is AnimalSafariGame -> {
                val animal = game.activeAnimalForSim
                val body = minOf(torso, GameSpace.WIDTH / (totalPlayers * 2.65f))
                val mid = if (totalPlayers > 1) (slot + .5f) * GameSpace.WIDTH / totalPlayers else baseCx
                val age = game.cardAgeForSim - slot * 95
                val ready = age >= 450L
                val squat = ready && (animal == SafariAnimal.FROG || animal == SafariAnimal.CRAB)
                val hip = baseHipY + if (squat) body * .61f else 0f
                val shoulders = Point(mid, hip - body)
                val feetY = baseHipY + 1.28f * body + 12f
                val lift = if (animal == SafariAnimal.FLAMINGO && ready) .46f * body else 0f
                fun palm(hand: Int): Point {
                    val side = if (hand == 0) -1 else 1
                    val target = when {
                        !ready -> Point(mid + side * body * .42f, hip)
                        animal == SafariAnimal.EAGLE || animal == SafariAnimal.FLAMINGO ->
                            Point(mid + side * body * .95f, shoulders.y)
                        animal == SafariAnimal.FROG -> Point(mid + side * body * .48f, hip)
                        animal == SafariAnimal.GIRAFFE -> Point(mid + side * body * .4f, shoulders.y - body * .74f)
                        animal == SafariAnimal.CRAB -> Point(mid + side * body * .85f, shoulders.y - body * .36f)
                        else -> {
                            val hands = checkNotNull(game.targetHandsForSim(mid))
                            if (hand == 0) hands.left(shoulders, body) else hands.right(shoulders, body)
                        }
                    }
                    return smoothHand(slot, hand, target.x, target.y, body * .15f)
                }
                buildStandingPose(mid, hip, body, palm(0), palm(1), mirror,
                    leftFootTarget = Point(mid - .39f * body, feetY),
                    rightFootTarget = Point(mid + .39f * body, feetY - lift))
            }
            is FreezeDanceGame -> {
                val height = minOf(torso, GameSpace.WIDTH / (totalPlayers * 2.7f))
                val middle = (slot + .5f) * GameSpace.WIDTH / totalPlayers
                val beat = game.beatForSim * Math.PI.toFloat() + slot
                val wave = sin(beat)
                if (game.isFreezing) {
                    val hands = frozenDanceHands[slot] ?: lastDanceHands[slot].also { frozenDanceHands[slot] = it }
                    val cx = frozenDanceCx[slot] ?: lastDanceCx[slot].also { frozenDanceCx[slot] = it }
                    buildStandingPose(cx, baseHipY, height, hands.first, hands.second, mirror)
                } else {
                    frozenDanceHands[slot] = null
                    frozenDanceCx[slot] = null
                    val cx = middle + if (game.warningForSim) 0f else wave * 35f
                    val shoulders = baseHipY - height
                    fun palm(hand: Int): Point {
                        val side = if (hand == 0) -1 else 1
                        val target = if (game.warningForSim) {
                            if (hand == 0) game.poseForSim.left else game.poseForSim.right
                        } else Point(side * (.8f + .22f * wave), side * .65f * sin(beat + .55f))
                        return smoothHand(slot, hand, cx + target.x * height, shoulders + target.y * height, height * .17f)
                    }
                    val lh = palm(0)
                    val rh = palm(1)
                    lastDanceHands[slot] = lh to rh
                    lastDanceCx[slot] = cx
                    buildStandingPose(cx, baseHipY, height, lh, rh, mirror)
                }
            }
            is PenguinParadeGame -> {
                val nextRow = game.pendingRows.firstOrNull()
                val hop = nextRow != null && (nextRow.snowJump || nextRow.index % 7 == 2)
                if (hop) penguinHopAt = checkNotNull(nextRow).arrives - 260
                // Also take one unprotected bank after the warm-up to exercise slip and recovery.
                val aim = if (nextRow?.snowJump == true) nextRow.fish else if (hop || nextRow?.index == 8) checkNotNull(nextRow).bank else nextRow?.fish ?: 0
                val error = (aim - game.penguinPosition).coerceIn(-1f, 1f)
                val tilt = error * torso * .36f
                val fraction = ((game.timeForSim - penguinHopAt) / 550f).coerceIn(0f, 1f)
                val hip = baseHipY - 4f * fraction * (1f - fraction) * torso * .43f
                val lh = Point(baseCx + tilt - torso * .75f, hip - torso * .65f)
                val rh = Point(baseCx + tilt + torso * .75f, hip - torso * .65f)
                buildStandingPose(baseCx, hip, torso, lh, rh, mirror, shoulderShiftX = tilt)
            }
            is MagicPianoGame -> {
                // Keep hands above the rail between notes, then press down at the beat.
                val active = game.activeTilesForSim.filter {
                    (it.state == PianoTileState.FALLING || it.state == PianoTileState.HOLDING) &&
                        (playerCount == 1 || (it.lane / 2) == slot)
                }
                val solo = playerCount == 1
                val next = active.minByOrNull { it.arriveMs }
                val anchor = if (solo) {
                    val step = if (next != null && game.msUntil(next) < 650L) (next.lane - 1.5f) * torso * .54f else 0f
                    GameSpace.WIDTH * .5f + step
                } else MagicPianoLogic.BOARD_LEFT + (1 + slot * 2) * MagicPianoLogic.LANE_WIDTH
                val cx = if (slot == 0) {
                    pianoCentre += (anchor - pianoCentre).coerceIn(-16f, 16f)
                    pianoCentre
                } else anchor
                val hipY = baseHipY + torso * .15f
                fun tap(hand: Int): Point {
                    val target = active.filter { (if (playerCount == 1) it.lane / 2 else it.lane % 2) == hand }
                        .minByOrNull { it.arriveMs }
                    val toBeat = target?.let { game.msUntil(it) } ?: Long.MAX_VALUE
                    val home = cx + (if (hand == 0) -.58f else .58f) * torso
                    val x = if (target != null && toBeat < 520L) MagicPianoLogic.laneCenterX(target.lane) else home
                    val down = target != null && (target.state == PianoTileState.HOLDING || toBeat in -220L..125L)
                    val wrist = smoothHand(slot, hand, x, if (down) MagicPianoLogic.HIT_LINE_Y - 28f else baseHipY - torso * .68f, 58f)
                    val shoulder = Point(cx + (if (hand == 0) -.36f else .36f) * torso, hipY - torso)
                    val scale = minOf(1f, torso * 1.25f / wrist.distanceTo(shoulder).coerceAtLeast(1f))
                    return Point(shoulder.x + (wrist.x - shoulder.x) * scale, shoulder.y + (wrist.y - shoulder.y) * scale)
                }
                buildStandingPose(cx, hipY, torso, tap(0), tap(1), mirror)
            }
            is DawnwingGame -> {
                val f = game.flight
                val dragon = f.dragons.getOrNull(slot) ?: f.dragons.first()
                val goal = f.targets.firstOrNull { !it.thorn && f.x(it) > dragon.nose && f.time - it.spawnMs > 360L }
                val hazard = f.targets.firstOrNull { it.thorn && f.x(it) > dragon.x - 40f }
                // One deliberate miss, then recover. Alternate the lead in co-op.
                val error = hazard?.id == f.rules.intro && slot == 0
                val lead = goal == null || (goal.id % totalPlayers == slot) || goal.seals > 1
                val level = when {
                    error -> checkNotNull(hazard).lane.toFloat()
                    goal != null && lead -> (f.aimY(dragon, goal) - DawnFlight.MID) / DawnFlight.LANE
                    hazard != null -> if (hazard.lane == 1) -1f else 1f
                    else -> .42f * sin(t * 2f + slot)
                }
                val phase = (f.time - (goal?.spawnMs ?: 0L) - slot * 90L) % 1000L
                val close = goal != null && lead && !error && phase in 735L..970L
                val dx = torso * (if (close) .06f else .76f)
                val y = baseHipY + torso * (f.rules.neutral / 100f - 1f + level * f.rules.reach / 200f)
                buildStandingPose(baseCx, baseHipY, torso,
                    smoothHand(slot, 0, baseCx - dx, y, 52f), smoothHand(slot, 1, baseCx + dx, y, 52f), mirror)
            }
            is MeteorShieldGame -> {
                val defenders = game.defendersForSim
                val owner = defenders.getOrNull(slot)
                // A simulated defender needs time to notice a rock, and sometimes reacts too late.
                val target = game.pendingMeteors.filter { m ->
                    val reactionY = when ((m.impact / m.travelDurationMs + slot) % 5L) {
                        0L -> 555f
                        1L -> 290f
                        2L -> 410f
                        3L -> 190f
                        else -> 665f
                    }
                    m.slot == owner && game.meteorPoint(m).y >= reactionY
                }.minByOrNull { it.impact }?.let { game.meteorPoint(it) }
                val width = GameSpace.WIDTH / maxOf(totalPlayers, defenders.size)
                val bounds = (slot * width + torso)..((slot + 1) * width - torso)
                val home = width * (slot + 0.5f)
                val start = meteorBodyCx[slot].takeIf { it.isFinite() } ?: home
                val side = if ((target?.x ?: home) < home) -1f else 1f
                val offset = if (buttOnly) 0f else side * torso * 0.70f
                val goalX = if (target == null) home else (target.x - offset).coerceIn(bounds)
                val cx = start + (goalX - start).coerceIn(-16f, 16f)
                meteorBodyCx[slot] = cx
                fun reach(i: Int, sign: Float): Point {
                    val x = cx + sign * 0.36f * torso
                    val y = baseHipY - torso
                    val goal = target?.takeIf { !buttOnly && !feetOnly && side == sign }
                        ?: Point(cx + sign * torso * 0.65f, baseHipY - torso * 0.55f)
                    val pt = smoothHand(slot, i, goal.x, goal.y, 47f)
                    val scale = minOf(1f, 1.18f * torso / pt.distanceTo(Point(x, y)).coerceAtLeast(1f))
                    return Point(x + scale * (pt.x - x), y + scale * (pt.y - y))
                }
                val kick = target?.takeIf { feetOnly && it.y > baseHipY }?.let {
                    Point(it.x.coerceIn(cx - torso, cx + torso), it.y.coerceIn(baseHipY + 95f, baseHipY + torso))
                }
                buildStandingPose(cx, baseHipY, torso, reach(0, -1f), reach(1, 1f), mirror,
                    leftFootTarget = kick?.takeIf { side < 0f }, rightFootTarget = kick?.takeIf { side > 0f })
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
        val midX = (lh.x + rh.x) / 2
        val midY = (lh.y + rh.y) / 2
        fun lm(p: Point): Landmark {
            val x = midX + (p.x - midX) * bodyScale
            val y = midY + (p.y - midY) * bodyScale
            val px = if (mirror) GameSpace.WIDTH - x else x
            return Landmark((px / GameSpace.WIDTH).coerceIn(0.01f, 0.99f), (y / GameSpace.HEIGHT).coerceIn(0.01f, 0.99f), 0.99f)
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
            if (cropFeet) return@apply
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
        const val STEP_MS = 420L
        const val HOP_MS = 240L
    }
}
