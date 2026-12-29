package com.activekids.game.motion

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import androidx.core.graphics.withSave
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.HeartRecoveryGame
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * A round of Trail Dash for one to four players. Everybody runs a [TrailRun] (or flies a [TrailFlightRun] on
 * World 9 flight stages) on their own part of the screen. The mission, the boss and the clock belong to all of them.
 * [TrailSurface] draws the [picture] in 3D behind the window; this class draws what lies on top of it.
 */
internal class TrailDashGame(
    private val settings: AppSettings,
    private val sound: SoundFx,
    context: Context? = null,
    private val leadCharacter: TrailCharacter = TrailCharacter.DASH,
    /** The act to play. Null runs the first three levels in one short round, for tests and debugging. */
    private val start: TrailStart? = TrailStart(TrailStage.FIRST),
    roundDurationMs: Long = (start?.playMs(settings) ?: (settings.roundSeconds * 1000L)) +
        if (start?.stage?.isFlight == true && !start.checkpoint) (settings.jetBoardingSeconds * 1000f).roundToInt().toLong().coerceAtLeast(0L) else 0L,
) : TimedMotionGame(settings, sound, roundDurationMs), HeartRecoveryGame {
    override val kind = GameKind.TRAIL_DASH
    val stage: TrailStage? = start?.stage
    val isFlight: Boolean get() = stage?.isFlight == true
    val isBoarding: Boolean get() = flightParty?.isBoarding == true

    private val score = listOf(SoundFx.Music.DASH_ACTS[stage?.index ?: 0])
    override val currentMusic get() = if (musicActive) score.first() else null
    override val currentMusicPlaylist get() = if (musicActive) score else emptyList()

    override val countdownSound: SoundFx.Sfx get() = if (isFlight) SoundFx.Sfx.JET_START else SoundFx.Sfx.TICK
    override val scoreSound: SoundFx.Sfx? get() = if (isFlight) null else SoundFx.Sfx.CLEAR
    override val countdownCaption
        get() = when {
            stage == null -> tr(
                "Step to steer. Jump low barriers and duck high ones.",
                "برای تغییر مسیر قدم بردار. از روی موانع کوتاه بپر و زیر موانع بلند خم شو.",
            )
            isFlight -> "${stage.title}  ·  " + tr(
                "Jump ↑   Duck ↓   Kick ◎   Spread arms to boost",
                "↑ بپر   ↓ بشین   ◎ لگد بزن   دست‌ها باز برای توربو",
            )
            else -> "${stage.title}  ·  ${stage.missionText(missionGoal)}"
        }
    override val showPlayerScorePills = false
    override val firstPersonRideActive: Boolean
        get() = flightParty?.let { it.started && it.anyoneSeen } ?: (party?.let { it.started && it.anyoneSeen } == true)

    private val assets = TrailDashAssets.load(context)
    /** Coins, animals, hits or flight passes this act asks of one player. More players get more to do; [objective] says how far they are in these numbers. */
    val missionGoal = stage?.goal(settings, settings.difficultyFor(GameKind.TRAIL_DASH.name), TrailStage.actSeconds(settings)) ?: 0
    private val actMs = TrailStage.actSeconds(settings) * 1000L
    private val startMs = if (start?.checkpoint == true) actMs / 2 else 0L
    private val cued = HashSet<SoundFx.Sfx>()
    private val cueOnce: (SoundFx.Sfx) -> Unit = { if (cued.add(it)) cue(it) }

    private val party: TrailParty? = if (isFlight) null else {
        val round = TrailRound(settings, stage, actMs, startMs, Random.nextInt(), assets, missionGoal, cue = cueOnce)
        TrailParty(round, leadCharacter, start?.done ?: 0)
    }
    private val flightParty: TrailFlightParty? = if (!isFlight) null else {
        TrailFlightParty(
            settings = settings,
            difficulty = settings.difficultyFor(GameKind.TRAIL_DASH.name),
            stage = checkNotNull(stage),
            actMs = actMs,
            startMs = startMs,
            doneBefore = start?.done ?: 0,
            baseMissionGoal = missionGoal,
            leadCharacter = leadCharacter,
            assets = assets,
            hints = hints,
            cue = cueOnce,
            onPrepareFlight = sound::prepareFlight,
            onFlightAudio = sound::updateFlight,
        )
    }

    val standings: List<TrailRacer> get() = flightParty?.field?.places ?: checkNotNull(party).race.places
    // Plan the complete map once during the countdown, off the display thread.
    private val map = java.util.concurrent.CompletableFuture.supplyAsync {
        val route = party?.let { TrailMapRoute.ground(it.round) }
            ?: TrailMapRoute.flight(checkNotNull(stage), settings, actMs, startMs)
        TrailMap(assets, route)
    }
    private fun name(racer: TrailRacer) =
        if (racer.computer == null && standings.count { it.computer == null } == 1) tr("YOU", "تو") else racer.tag

    val winner get() = standings.firstOrNull()?.takeIf { it.running && standings.size > 1 }
    val raceHeadline: String?
        get() {
            val first = winner ?: return null
            if (standings.count { TrailRace.rankOf(standings, it) == 1 } > 1) return tr("TIED FOR FIRST", "مقام اول مشترک")
            if (first.computer == null && standings.count { it.computer == null } == 1) return tr("YOU WON THE RACE!", "مسابقه را بردی!")
            val winnerName = if (first.computer != null && standings.size > GameKind.TRAIL_DASH.supportedPlayers)
                first.character.title else first.tag
            return tr("${winnerName.uppercase()} WINS!", "$winnerName برنده شد!")
        }

    private val runs get() = party?.runs ?: emptyMap()
    private val screens get() = flightParty?.screens ?: checkNotNull(party).screens
    /** The newest picture of the world, for every display to draw. Null until the round starts. */
    val picture get() = flightParty?.picture ?: party?.picture
    private var hearts: Map<Int, Int> = emptyMap()
    private var heartLimit = 0
    private var warmUpSeconds = 0

    fun hasView(slot: Int) = split && slot in screens.shown

    /** The colour of a player's runner and view. */
    fun playerColor(slot: Int) = flightParty?.runs?.get(slot)?.accent?.toInt() ?: runs[slot]?.accent?.toInt()

    /** Several players share the screen, and each view shows its player's hearts. */
    val split get() = screens.shown.size > 1

    /** Where to go on after a round that was not won: the checkpoint if it was reached, or the start of the act. */
    val again: TrailStart?
        get() = stage?.let { s ->
            val checkpointDone = flightParty?.doneAtCheckpoint ?: party?.doneAtCheckpoint
            checkpointDone?.let { done -> TrailStart(s, checkpoint = true, done = done) } ?: TrailStart(s)
        }

    override val objective get() = (flightParty?.shareDone ?: party?.shareDone)?.takeIf { stage != null }

    override fun updateHeartEligibility(eligible: Set<Int>) {
        for ((slot, run) in runs) run.trail.runnersMissingHearts = eligible.intersect(setOf(slot))
    }

    fun showHearts(left: Map<Int, Int>, limit: Int?, warmUp: Long) {
        hearts = left
        heartLimit = limit ?: 0
        warmUpSeconds = warmUp.toInt()
    }

    override val mistakes: Int
        get() = flightParty?.runs?.values?.sumOf { it.race.hits } ?: runs.values.sumOf { it.runner.collisions }
    override val playerMistakes: Map<Int, Int>
        get() = flightParty?.runs?.mapValues { it.value.race.hits } ?: runs.mapValues { it.value.runner.collisions }
    override val streak: Int
        get() = flightParty?.playing?.maxOfOrNull { it.race.streak } ?: party?.playing?.maxOfOrNull { it.runner.streak } ?: 0
    override val wave: Int
        get() = if (isFlight) TrailZone.JETSTREAM.ordinal + 1 else party?.first?.trail?.wave ?: 1
    override val feverActive: Boolean
        get() = flightParty?.playing?.any { it.race.boosting } ?: (party?.playing?.any { it.boosting } == true)
    override val showWavePill = false
    override val feverPillLabel: String? = null

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val bitmapPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rect = RectF()

    private fun run(slot: Int) = runs[slot] ?: runs.values.firstOrNull()
    internal fun activeObstacles(slot: Int): Iterable<TrailObstacle> = run(slot)?.trail?.obstacles ?: emptyList()
    internal fun activeCoins(slot: Int): Iterable<TrailCoin> = run(slot)?.trail?.coins ?: emptyList()
    internal fun activeTrackItems(slot: Int): Iterable<TrailTrackItem> = run(slot)?.trail?.trackItems ?: emptyList()
    internal fun currentLane(slot: Int = 0): TrailLane = runs[slot]?.runner?.lane ?: TrailLane.CENTER
    internal fun heldPowerUp(slot: Int = 0): TrailPowerUp? = runs[slot]?.runner?.heldPowerUp
    internal fun heldThrow(slot: Int = 0): TrailThrow? = runs[slot]?.takeIf { it.trail.hasTarget }?.runner?.heldThrow
    /** What a friend kicked at this player, with the milliseconds until it arrives. */
    internal fun debugIncoming(slot: Int) = runs[slot]?.trail?.let { trail -> trail.incoming.firstOrNull()?.let { it to it.arrivesAtMs - trail.courseMs } }
    /** The player who stands nearest to [x] in the picture. */
    internal fun debugSlotAt(x: Float) = flightParty?.debugSlotAt(x) ?: runs.values.minByOrNull { kotlin.math.abs((it.runner.origin?.x ?: Float.MAX_VALUE) - x) }?.slot
    internal fun debugObstacleProgress(slot: Int, o: TrailObstacle) = run(slot)?.trail?.progress(o) ?: 0f
    internal fun debugItemProgress(slot: Int, i: TrailTrackItem) = run(slot)?.trail?.itemProgress(i) ?: 0f
    internal fun debugOnPath(slot: Int, road: TrailRoad, arrivesAtMs: Long) = run(slot)?.trail?.onPath(road, arrivesAtMs) == true
    /** The fork that comes within the next steps, and the metres to it. */
    internal fun debugFork(slot: Int) = run(slot)?.let { at -> at.trail.aim?.first?.let { it to it.start - at.distance }?.takeIf { it.second < 45f } }
    internal fun debugJumpZone(zone: Int) = runs.values.forEach { it.debugJumpZone(zone) }
    internal fun debugPilot(slot: Int) = flightParty?.runs?.get(slot)
    internal fun flightTargetLean(slot: Int): Float = flightParty?.targetLean(slot) ?: 0f
    internal fun flightSpreadArms(slot: Int): Boolean = flightParty?.spreadArms(slot) == true

    override fun onPlayersEliminated(newlyEliminated: Set<Int>) {
        party?.eliminate(eliminatedSlots)
        flightParty?.eliminate(eliminatedSlots)
    }

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long): Boolean =
        flightParty?.gather(poses, dtMs) ?: checkNotNull(party).gather(poses, dtMs)

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        cued.clear()
        val flight = flightParty
        if (flight != null) {
            val scored = flight.advance(dtMs, poses)
            for ((slot, run) in flight.runs) if (slot in scores.indices) scores[slot] += run.gained
            return scored
        }
        val ground = checkNotNull(party)
        val scored = ground.advance(dtMs, poses)
        for ((slot, run) in ground.runs) if (slot in scores.indices) scores[slot] += run.gained
        return scored
    }

    /** Draws on each view with its own canvas. */
    private inline fun onEachView(canvas: Canvas, draw: Canvas.(TrailRun, FloatArray) -> Unit) {
        val ground = party ?: return
        for (slot in ground.screens.shown) {
            val at = ground.screens.place(slot)
            if (ground.screens.leaving(slot) || at[2] < TrailParty.SMALLEST || at[3] < TrailParty.SMALLEST) continue
            val width = at[2] * GameSpace.WIDTH
            val height = at[3] * GameSpace.HEIGHT
            canvas.withSave {
                translate(at[0] * GameSpace.WIDTH, at[1] * GameSpace.HEIGHT)
                clipRect(0f, 0f, width, height)
                val scale = TrailRun.scaleFor(width, height)
                scale(scale, scale)
                draw(ground.runs.getValue(slot), at)
            }
        }
    }

    /** A plain road or horizon for devices whose 3D renderer failed. The game stays playable. */
    fun drawBackup(canvas: Canvas) {
        val flight = flightParty
        if (flight != null) {
            for (slot in flight.screens.shown) {
                val at = flight.screens.place(slot)
                if (flight.screens.leaving(slot) || at[2] < TrailParty.SMALLEST || at[3] < TrailParty.SMALLEST) continue
                val width = at[2] * GameSpace.WIDTH
                val height = at[3] * GameSpace.HEIGHT
                canvas.withSave {
                    translate(at[0] * GameSpace.WIDTH, at[1] * GameSpace.HEIGHT)
                    clipRect(0f, 0f, width, height)
                    flight.drawBackup(this, flight.runs.getValue(slot), width, height)
                }
            }
            return
        }
        onEachView(canvas) { run, _ -> run.drawBackup(this) }
    }

    override fun drawPlay(canvas: Canvas) {
        val alone = !split
        val flight = flightParty
        if (flight != null) {
            for (slot in flight.screens.shown) {
                val at = flight.screens.place(slot)
                if (flight.screens.leaving(slot) || at[2] < TrailParty.SMALLEST || at[3] < TrailParty.SMALLEST) continue
                val width = at[2] * GameSpace.WIDTH
                val height = at[3] * GameSpace.HEIGHT
                canvas.withSave {
                    translate(at[0] * GameSpace.WIDTH, at[1] * GameSpace.HEIGHT)
                    clipRect(0f, 0f, width, height)
                    flight.drawView(
                        this, flight.runs.getValue(slot), width, height, alone,
                        onRight = at[0] + at[2] / 2f > 0.5f,
                        onTop = at[1] + at[3] / 2f < 0.5f,
                        hearts = hearts[slot], heartLimit = heartLimit, warmUpSeconds = warmUpSeconds,
                    )
                }
            }
            if (alone) {
                if (!flight.isBoarding && stage != null) drawAct(canvas, GameSpace.WIDTH / 2f, 115f, 220f)
            } else {
                drawFrames(canvas)
                if (!flight.isBoarding) {
                    if (screens.count == 3) drawBoard(canvas) else drawShared(canvas)
                }
            }
            if (!flight.isBoarding) map.getNow(null)?.draw(canvas, standings, split, flight.flightElapsedMs)
            return
        }
        val ground = checkNotNull(party)
        onEachView(canvas) { run, at ->
            run.draw(
                this,
                TrailScore(
                    alone, ground.missionDone, ground.missionGoal, scores.getOrElse(run.slot) { 0 }, hearts[run.slot], heartLimit, warmUpSeconds, ground.rank(run),
                    lastSeconds = secondsLeft in 1..15, onRight = at[0] + at[2] / 2f > 0.5f,
                ),
            )
        }
        if (alone) {
            if (stage != null) drawAct(canvas, GameSpace.WIDTH / 2f, 115f, 220f)
        } else {
            drawFrames(canvas)
            if (screens.count == 3) drawBoard(canvas) else drawShared(canvas)
        }
        map.getNow(null)?.draw(canvas, standings, split, ground.first?.trail?.elapsedMs ?: startMs)
    }

    private fun distanceLabel(racer: TrailRacer): String = when {
        racer.out -> tr("OUT", "حذف")
        racer.away -> tr("AWAY", "غایب")
        else -> AppLocale.num(racer.distance.roundToInt()) + tr(" m", " متر")
    }

    private fun portrait(canvas: Canvas, racer: TrailRacer, x: Float, y: Float, half: Float) {
        assets.portrait(racer.character)?.let {
            rect.set(x - half, y - half, x + half, y + half)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        }
    }

    fun drawFinish(canvas: Canvas) {
        if (standings.size > GameKind.TRAIL_DASH.supportedPlayers) {
            drawField(canvas, 410f, 596f, 1100f, 158f)
            return
        }
        val width = 1100f / standings.size
        standings.forEachIndexed { index, racer ->
            val mid = GameSpace.WIDTH / 2f - 550f + (index + .5f) * width
            val rank = TrailRace.rankOf(standings, racer)
            val gold = rank == 1 && racer.running
            val color = if (racer.running) racer.character.accent.toInt() else 0xFF94A3B8.toInt()
            val rim = if (gold) 0xFFFFD166.toInt() else color
            val half = minOf(width * .5f - 8f, 182f)
            ArcadeArt.drawGlassPill(canvas, mid - half, 609f, mid + half, 751f, 24f,
                if (gold) 0xFF3C301D.toInt() else 0xFF12233F.toInt(), rim, if (gold) 5f else 2f)
            if (gold) ArcadeArt.drawCrown(canvas, mid - 75f, 627f, 20f, rim)
            portrait(canvas, racer, mid - 75f, 674f, 42f)
            ArcadeArt.drawDisplayText(canvas, name(racer), mid + 41f, 657f, 34f, color, outlineWidth = 4f)
            val place = if (racer.running) TrailRun.placeName(rank) else distanceLabel(racer)
            ArcadeArt.drawDisplayText(canvas, place, mid + 41f, 698f, 33f, rim, outlineWidth = 4f)
            val points = AppLocale.num(racer.points)
            val line = if (racer.running) "${distanceLabel(racer)}  ·  ★ $points" else "★ $points"
            ArcadeArt.drawOutlinedText(canvas, line, mid, 735f, 27f, Color.WHITE, outlineWidth = 3f)
        }
    }

    /** Four columns of three finishers fit the result card without covering the buttons. */
    private fun drawField(canvas: Canvas, left: Float, top: Float, width: Float, height: Float) {
        val columns = GameKind.TRAIL_DASH.supportedPlayers
        val w = width / columns
        val h = height / ((standings.size + columns - 1) / columns)
        for ((i, racer) in standings.withIndex()) {
            val x = left + i % columns * w
            val y = top + i / columns * h
            val rank = TrailRace.rankOf(standings, racer)
            val color = if (racer.running) racer.character.accent.toInt() else 0xFF94A3B8.toInt()
            val gold = rank == 1 && racer.running
            val fill = if (gold) 0xFF4B340B.toInt() else if (racer.computer == null) 0xFF124877.toInt() else 0xFF0C1A32.toInt()
            ArcadeArt.drawGlassPill(canvas, x + 4f, y + 5f, x + w - 4f, y + h - 2f, 13f, fill,
                if (gold) 0xFFFFD166.toInt() else color, if (racer.computer == null) 3f else 1.5f)
            val cy = y + h / 2f + 2f
            if (gold) ArcadeArt.drawCrown(canvas, x + 34f, cy, 16f, 0xFFFFD166.toInt())
            else ArcadeArt.drawDisplayText(canvas, if (racer.running) AppLocale.num(rank) else "–", x + 34f, cy + 10f, 29f, Color.WHITE, outlineWidth = 3f)
            portrait(canvas, racer, x + 77f, cy, 22f)
            val label = if (racer.computer == null) name(racer) else racer.character.title
            ArcadeArt.drawDisplayText(canvas, label, x + w * .67f, cy + 10f, 28f, color, outlineWidth = 3f)
        }
    }

    /** Every view has an edge in its player's colour. */
    private fun drawFrames(canvas: Canvas) {
        paint.style = Paint.Style.STROKE
        for (slot in screens.shown) {
            if (screens.leaving(slot)) continue
            val (left, top, width, height) = screens.place(slot)
            rect.set(left * GameSpace.WIDTH, top * GameSpace.HEIGHT, (left + width) * GameSpace.WIDTH, (top + height) * GameSpace.HEIGHT)
            rect.inset(4f, 4f)
            paint.strokeWidth = 8f
            paint.color = 0xFF060A16.toInt()
            canvas.drawRect(rect, paint)
            rect.inset(5f, 5f)
            paint.strokeWidth = 4f
            paint.color = playerColor(slot) ?: TrailZone.JETSTREAM.accent.toInt()
            canvas.drawRect(rect, paint)
        }
        paint.style = Paint.Style.FILL
    }

    /** What belongs to all of them, where their views meet. */
    private fun drawShared(canvas: Canvas) {
        val middle = GameSpace.WIDTH / 2f
        val top = if (screens.count > 2) GameSpace.HEIGHT / 2f - 78f else 0f
        ArcadeArt.drawGlassPill(canvas, middle - 172f, top + 6f, middle + 172f, top + 156f, 34f, 0xE60A1222.toInt(), 0x997AB8FF.toInt(), 3f)
        drawClock(canvas, middle, top + 70f, 62f)
        if (stage == null) return
        if (stage.mission != TrailMission.BOSS) drawMission(canvas, middle, top + 114f, 36f)
        drawAct(canvas, middle, top + if (stage.mission == TrailMission.BOSS) 112f else 136f, 138f)
    }

    private fun drawMission(canvas: Canvas, middle: Float, low: Float, size: Float) {
        val done = flightParty?.missionDone ?: party?.missionDone ?: 0
        val goal = flightParty?.missionGoal ?: party?.missionGoal ?: 1
        TrailRun.drawMissionIcon(canvas, assets, stage?.mission, middle - size * 2.1f, low - size * 0.36f, size * 0.56f, paint, bitmapPaint, rect)
        ArcadeArt.drawDisplayText(
            canvas, "${AppLocale.num(done)}/${AppLocale.num(goal)}", middle + size * 0.5f, low, size, if (done >= goal) 0xFF7CF5A0.toInt() else 0xFFFFD84A.toInt(), outlineWidth = 5f,
        )
    }

    /** The fourth quarter, while there are three players: the clock, the mission and who runs where. */
    private fun drawBoard(canvas: Canvas) {
        val left = GameSpace.WIDTH / 2f
        val top = GameSpace.HEIGHT * (1f - 0.5f * screens.settled)
        val middle = GameSpace.WIDTH * 0.75f
        canvas.withSave {
            translate(0f, top)
            paint.color = 0xFF0B1428.toInt()
            drawRect(left, 0f, GameSpace.WIDTH, GameSpace.HEIGHT / 2f, paint)
            drawClock(this, middle, 92f, 78f)
            if (stage != null) {
                if (stage.mission != TrailMission.BOSS) drawMission(this, middle, 160f, 50f)
                drawAct(this, middle, 192f, 260f)
            }
            if (standings.size > GameKind.TRAIL_DASH.supportedPlayers) {
                drawField(this, left + 18f, 222f, left - 36f, 292f)
                return@withSave
            }
            val row = 320f / standings.size.coerceAtLeast(1)
            standings.forEachIndexed { i, racer ->
                val low = 214f + (i + .5f) * row
                val rank = TrailRace.rankOf(standings, racer)
                val color = if (racer.running) racer.character.accent.toInt() else 0xFF94A3B8.toInt()
                if (racer.running) ArcadeArt.drawDisplayText(this, TrailRun.placeName(rank), left + 110f, low + 13f, 39f,
                    if (rank == 1) 0xFFFFD84A.toInt() else Color.WHITE, outlineWidth = 4f)
                portrait(this, racer, left + 225f, low, 35f)
                ArcadeArt.drawDisplayText(this, racer.tag, left + 365f, low + 13f, 38f, color, outlineWidth = 4f)
                ArcadeArt.drawOutlinedText(this, distanceLabel(racer), left + 545f, low + 13f, 34f, Color.WHITE, outlineWidth = 4f)
                ArcadeArt.drawDisplayText(this, "★ ${AppLocale.num(racer.points)}", left + 715f, low + 13f, 35f, color, outlineWidth = 4f)
                (racer.computer?.hearts ?: hearts[racer.slot])?.let {
                    ArcadeArt.drawDisplayText(this, "${AppLocale.num(it)} ♥", left + 860f, low + 13f, 35f, 0xFFFF5C8A.toInt(), outlineWidth = 4f)
                }
            }
        }
    }

    /** The way through the act, with the checkpoint in the middle and the finish at the end. The boss shows its strength instead. */
    private fun drawAct(canvas: Canvas, middle: Float, y: Float, half: Float) {
        val left = middle - half
        val right = middle + half
        val flight = flightParty
        if (flight != null) {
            val share = (flight.flightElapsedMs.toFloat() / actMs.coerceAtLeast(1L)).coerceIn(0f, 1f)
            val dotColor = flight.playing.firstOrNull()?.accent?.toInt() ?: TrailZone.JETSTREAM.accent.toInt()
            drawActBar(canvas, left, right, middle, y, share, flight.checkpointPassed, dotColor)
            return
        }
        val run = party?.first ?: return
        val boss = runs.values.firstNotNullOfOrNull { it.trail.boss }
        if (boss != null) {
            val each = (right - left) / boss.hits
            for (i in 0 until boss.hits) {
                paint.color = if (i < boss.left) (if (boss.hurtMs > 0L) Color.WHITE else 0xFFFF5A4A.toInt()) else if (split) 0x55AFC6FF else 0x66081020
                canvas.drawRoundRect(left + i * each + 3f, y - 9f, left + (i + 1) * each - 3f, y + 9f, 6f, 6f, paint)
            }
            return
        }
        val share = (run.trail.elapsedMs.toFloat() / actMs).coerceIn(0f, 1f)
        drawActBar(canvas, left, right, middle, y, share, run.trail.checkpointPassed, run.accent.toInt())
    }

    private fun drawActBar(canvas: Canvas, left: Float, right: Float, middle: Float, y: Float, share: Float, checkpointPassed: Boolean, dotColor: Int) {
        paint.color = if (split) 0x55AFC6FF else 0x88081020.toInt()
        canvas.drawRoundRect(left, y - 5f, right, y + 5f, 5f, 5f, paint)
        paint.color = Color.WHITE
        canvas.drawRoundRect(left, y - 5f, left + (right - left) * share, y + 5f, 5f, 5f, paint)
        for ((x, passed, color) in listOf(Triple(middle, checkpointPassed, 0xFFFFD84A.toInt()), Triple(right, false, 0xFFFF5A4A.toInt()))) {
            paint.color = 0xDD081020.toInt()
            canvas.drawCircle(x, y, 14f, paint)
            paint.color = if (passed) 0xFF7CF5A0.toInt() else color
            canvas.drawCircle(x, y, 10f, paint)
        }
        ArcadeArt.drawGlowDot(canvas, left + (right - left) * share, y, 13f, dotColor)
    }

    private fun drawClock(canvas: Canvas, middle: Float, low: Float, size: Float) {
        val time = "%d:%02d".format(secondsLeft / 60, secondsLeft % 60)
        ArcadeArt.drawDisplayText(canvas, AppLocale.digits(time), middle, low, size, if (secondsLeft in 1..10) 0xFFFF8FA3.toInt() else Color.WHITE, outlineWidth = 8f)
    }

    override fun drawTopHud(canvas: Canvas) {
        if (!split && !isBoarding) drawClock(canvas, GameSpace.WIDTH / 2f, 88f, 68f)
    }
}
