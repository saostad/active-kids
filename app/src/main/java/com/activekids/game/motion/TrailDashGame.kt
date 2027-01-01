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
import com.activekids.game.GameProgressRepository
import com.activekids.game.HeartRecoveryGame
import com.activekids.game.ObjectiveLogic
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.game.levelScore
import com.activekids.settings.AppSettings
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * A round of Trail Dash for one to four players. Everybody runs a [TrailRun] (or flies a [TrailFlightRun] on
 * World 9 flight stages) on their own part of the screen. The finish line belongs to the course.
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

    private val score = kind.levelScore(settings, SoundFx.Music.DASH_ACTS[stage?.index ?: 0])
    override val currentMusic get() = if (musicActive) score.first() else null
    override val currentMusicPlaylist get() = if (musicActive) score else emptyList()

    override val countdownSound: SoundFx.Sfx get() = if (isFlight) SoundFx.Sfx.JET_START else SoundFx.Sfx.TICK
    override val scoreSound: SoundFx.Sfx? get() = if (isFlight) null else SoundFx.Sfx.CLEAR
    override val countdownCaption
        get() = listOfNotNull(stage?.title, tr("Cross the finish line first!", "اولین نفر از خط پایان رد شو!")).joinToString("  ·  ")
    override val timedRound get() = stage == null
    override val showPlayerScorePills = false
    override val firstPersonRideActive: Boolean
        get() = flightParty?.let { it.started && it.anyoneSeen } ?: (party?.let { it.started && it.anyoneSeen } == true)

    private val assets = TrailDashAssets.load(context)
    private val actMs = TrailStage.actSeconds(settings) * 1000L
    private val startMs = if (start?.checkpoint == true) actMs / 2 else 0L
    private val cued = HashSet<SoundFx.Sfx>()
    private val cueOnce: (SoundFx.Sfx) -> Unit = { if (cued.add(it)) cue(it) }

    private val party: TrailParty? = if (isFlight) null else {
        val round = TrailRound(settings, stage, actMs, startMs, Random.nextInt(), assets, cue = cueOnce)
        TrailParty(round, leadCharacter)
    }
    private val flightParty: TrailFlightParty? = if (!isFlight) null else {
        TrailFlightParty(
            settings = settings,
            difficulty = settings.difficultyFor(GameKind.TRAIL_DASH.name),
            stage = checkNotNull(stage),
            actMs = actMs,
            startMs = startMs,
            leadCharacter = leadCharacter,
            assets = assets,
            hints = hints,
            cue = cueOnce,
            onPrepareFlight = sound::prepareFlight,
            onFlightAudio = sound::updateFlight,
        )
    }

    init {
        val banter = flightParty?.field?.banter ?: checkNotNull(party).race.banter
        banter.speak = sound::speakRacer
    }

    private var pace: TrailPace? = null
    fun loadPace(repository: GameProgressRepository) {
        val act = stage ?: return
        if (settings.runnerGhostOpacity == 0) return
        val difficulty = settings.difficultyFor(kind.name)
        val key = "trail_pace_${act.index}_${difficulty.name}_${course.length.roundToInt()}_${startMs > 0}"
        pace = TrailPace(repository, key, startMs > 0, settings.runnerGhostOpacity)
    }

    fun savePace() = pace?.save()

    private fun updatePace() {
        val record = pace ?: return
        if (standings.count { it.computer == null } > 1) {
            pace = null
            return
        }
        val player = front ?: return
        val time = flightParty?.field?.racingMs ?: checkNotNull(party).race.racingMs
        record.update(time, course.progress(player.distance))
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

    val course get() = flightParty?.field?.course ?: checkNotNull(party).race.course
    private val finisher: TrailRacer? get() = flightParty?.field?.humanFinish ?: party?.race?.humanFinish
    val finishPlace get() = finisher?.let { TrailRace.rankOf(standings, it) }
    val winner get() = standings.firstOrNull()?.takeIf { it.running && it.finishTimeMs != null }
    private val front get() = standings.firstOrNull { it.computer == null && it.running }
    private val remaining get() = course.remaining(front?.distance ?: 0f)
    // Estimate for the phone panel. There is no deadline on the course.
    override val secondsLeft get() = if (timedRound) super.secondsLeft else
        kotlin.math.ceil(remaining / course.length * actMs / 1000f).toInt()
    val raceStatus get() = finishPlace?.let { TrailRun.placeName(it) } ?: metresLeft()
    private fun metresLeft() = AppLocale.num(kotlin.math.ceil(remaining).toInt()) + tr(" m", " متر")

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
    private val reactions = TrailReactions(settings.mechanics.runnerReactionEvery, sound::reactToHeartLoss)
    fun reactToHeartLoss(slot: Int) = reactions.hurt(leadCharacter.forRunner(slot))
    fun hasView(slot: Int) = split && slot in screens.shown

    /** The colour of a player's runner and view. */
    fun playerColor(slot: Int) = flightParty?.runs?.get(slot)?.accent?.toInt() ?: runs[slot]?.accent?.toInt()

    /** Several players share the screen, and each view shows its player's hearts. */
    val split get() = screens.shown.size > 1
    /** Where to go on after a round that was not won: the checkpoint if it was reached, or the start of the act. */
    val again: TrailStart?
        get() = stage?.let { s ->
            TrailStart(s, checkpoint = flightParty?.checkpointPassed ?: (party?.checkpointPassed == true))
        }

    override fun updateHeartEligibility(eligible: Set<Int>) {
        for ((slot, run) in runs) run.trail.runnersMissingHearts = eligible.intersect(setOf(slot))
    }

    fun showHearts(left: Map<Int, Int>) {
        hearts = left
    }

    /** Ground and flight use the same upper-right instruments in every human viewport. */
    fun drawRaceStatus(canvas: Canvas, objective: ObjectiveLogic, limit: Int?) {
        val slots = screens.shown
        val divided = slots.size > 1
        for (slot in slots) {
            val at = screens.place(slot)
            if (screens.leaving(slot) || at[2] < TrailParty.SMALLEST || at[3] < TrailParty.SMALLEST) continue
            val rank = flightParty?.let { it.field.rank(it.runs.getValue(slot)) }
                ?: checkNotNull(party).race.rank(runs.getValue(slot))
            val left = hearts[slot] ?: if (!divided) objective.remainingMistakes else null
            val x = at[0] * GameSpace.WIDTH
            val y = at[1] * GameSpace.HEIGHT
            val width = at[2] * GameSpace.WIDTH
            val height = at[3] * GameSpace.HEIGHT
            val zoom = TrailRun.scaleFor(width, height)
            val inset = TrailScreens.rankInset(screens.count, at)
            val right = x + width - 38f * zoom - inset
            val center = y + when {
                !divided -> 51f
                inset > 0f -> 82f
                else -> 120f
            } * zoom
            canvas.withSave {
                clipRect(x, y, x + width, y + height)
                TrailHearts.draw(this, right, center, true, left ?: 0, if (left == null) 0 else limit ?: 0,
                    objective.practiceSecondsLeft, objective.recoverySecondsLeft(slot),
                    scale = if (divided) zoom * .83f else zoom, racePlace = rank)
            }
        }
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
    internal val runningLanes get() = TrailLane.course(settings.mechanics.runnerLanes)
    internal val laneStep get() = settings.runnerStepPercent / 100f / (runningLanes.size / 2)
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

    override fun extractPose(player: com.activekids.pose.TrackedPlayer, transform: com.activekids.pose.FrameTransform,
                             visibility: Float): MotionPose? {
        val filtered = super.extractPose(player, transform, visibility) ?: return null
        return player.forTakeoff(filtered, transform, visibility)
    }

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
            updatePace()
            for ((slot, run) in flight.runs) if (slot in scores.indices) scores[slot] += run.gained
            return scored
        }
        val ground = checkNotNull(party)
        val scored = ground.advance(dtMs, poses)
        for ((seat, pose) in poses) {
            val stamp = pose.captureMs ?: continue
            val run = ground.runs[seat] ?: continue
            val runner = run.runner
            if (runner.jumpStartedAtMs == run.trail.elapsedMs && dtMs > 0L) {
                // Diagnostic only. No images, body coordinates or identifiers are recorded.
                val source = if (runner.sprung) "spring" else runner.takeoff.source
                android.util.Log.i("TrailJump", "source=$source inputAgeMs=${android.os.SystemClock.uptimeMillis() - stamp} sampleMs=${pose.sampleIntervalMs} tickMs=$dtMs")
            }
        }
        updatePace()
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
            if (!flight.isBoarding) map.getNow(null)?.draw(canvas, standings, split, pace)
            return
        }
        onEachView(canvas) { run, at ->
            run.draw(
                this,
                TrailScore(
                    alone,
                    onRight = at[0] + at[2] / 2f > 0.5f,
                ),
            )
        }
        if (alone) {
            if (stage != null) drawAct(canvas, GameSpace.WIDTH / 2f, 115f, 220f)
        } else {
            drawFrames(canvas)
            if (screens.count == 3) drawBoard(canvas) else drawShared(canvas)
        }
        map.getNow(null)?.draw(canvas, standings, split, pace)
    }

    private fun distanceLabel(racer: TrailRacer): String = when {
        racer.out -> tr("OUT", "حذف")
        racer.away -> tr("AWAY", "غایب")
        racer.finishTimeMs != null -> {
            val time = checkNotNull(racer.finishTimeMs)
            val first = winner?.finishTimeMs ?: time
            if (first < time) "+" + TrailPace.seconds(time - first)
            else TrailPace.seconds(time - (flightParty?.boardingMs ?: 0L))
        }
        else -> AppLocale.num(course.remaining(racer.distance).roundToInt()) + tr(" m left", " متر مانده")
    }

    private fun portrait(canvas: Canvas, racer: TrailRacer, x: Float, y: Float, half: Float) {
        assets.portrait(racer.character)?.let {
            rect.set(x - half, y - half, x + half, y + half)
            canvas.drawBitmap(it, null, rect, bitmapPaint)
        }
    }

    fun drawFinish(canvas: Canvas) {
        val record = pace
        val focus = standings.firstOrNull { it.computer == null }
        if (focus != null && finishPlace == null) {
            val share = course.progress(focus.distance)
            val left = 610f
            val width = 700f
            paint.color = 0xFF344766.toInt()
            canvas.drawRoundRect(left, 335f, left + width, 350f, 7f, 7f, paint)
            paint.color = 0xFF59DDEE.toInt()
            canvas.drawRoundRect(left, 335f, left + width * share, 350f, 7f, 7f, paint)
            record?.bestShare?.let {
                paint.color = Color.WHITE
                canvas.drawRect(left + width * it - 3f, 328f, left + width * it + 3f, 357f, paint)
            }
            ArcadeArt.drawDisplayText(canvas, AppLocale.num((share * 100).toInt()) + "%", left - 75f, 356f,
                34f, Color.WHITE, outlineWidth = 3f)
        } else record?.difference?.let {
            ArcadeArt.drawOutlinedText(canvas, it, GameSpace.WIDTH / 2, 361f, 32f, 0xFF82F2EE.toInt(), outlineWidth = 3f)
        }

        if (standings.size > GameKind.TRAIL_DASH.supportedPlayers) {
            drawField(canvas, 410f, 385f, 1100f, 345f)
            return
        }
        val width = 1100f / standings.size
        standings.forEachIndexed { index, racer ->
            val mid = GameSpace.WIDTH / 2f - 550f + (index + .5f) * width
            val rank = TrailRace.rankOf(standings, racer)
            val gold = rank == 1 && racer.finishTimeMs != null && racer.running
            val color = if (racer.running) racer.character.accent.toInt() else 0xFF94A3B8.toInt()
            val rim = if (gold) 0xFFFFD166.toInt() else color
            val half = minOf(width * .5f - 8f, 182f)
            ArcadeArt.drawGlassPill(canvas, mid - half, 453f, mid + half, 595f, 24f,
                if (gold) 0xFF3C301D.toInt() else 0xFF12233F.toInt(), rim, if (gold) 5f else 2f)
            if (gold) ArcadeArt.drawCrown(canvas, mid - 75f, 471f, 20f, rim)
            portrait(canvas, racer, mid - 75f, 518f, 42f)
            ArcadeArt.drawDisplayText(canvas, name(racer), mid + 41f, 501f, 34f, color, outlineWidth = 4f)
            val place = if (racer.running) TrailRun.placeName(rank) else distanceLabel(racer)
            ArcadeArt.drawDisplayText(canvas, place, mid + 41f, 542f, 33f, rim, outlineWidth = 4f)
            val line = if (racer.running) distanceLabel(racer) else ""
            ArcadeArt.drawOutlinedText(canvas, line, mid, 579f, 27f, Color.WHITE, outlineWidth = 3f)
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
            val gold = rank == 1 && racer.finishTimeMs != null && racer.running
            val fill = if (gold) 0xFF4B340B.toInt() else if (racer.computer == null) 0xFF124877.toInt() else 0xFF0C1A32.toInt()
            ArcadeArt.drawGlassPill(canvas, x + 4f, y + 5f, x + w - 4f, y + h - 2f, 13f, fill,
                if (gold) 0xFFFFD166.toInt() else color, if (racer.computer == null) 3f else 1.5f)
            val cy = y + h / 2f + 2f
            if (gold) ArcadeArt.drawCrown(canvas, x + 34f, cy, 16f, 0xFFFFD166.toInt())
            else ArcadeArt.drawDisplayText(canvas, if (racer.running) AppLocale.num(rank) else "×", x + 34f, cy + 10f, 29f, Color.WHITE, outlineWidth = 3f)
            portrait(canvas, racer, x + 77f, cy, 22f)
            val label = if (racer.computer == null) name(racer) else racer.character.title
            ArcadeArt.drawDisplayText(canvas, label, x + w * .67f, cy - 4f, 28f, color, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(canvas, distanceLabel(racer), x + w * .67f, cy + 28f, 22f, Color.WHITE, outlineWidth = 2f)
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
        val half = TrailScreens.SHARED_HALF_WIDTH
        ArcadeArt.drawGlassPill(canvas, middle - half, top + 6f, middle + half, top + 156f, 34f, 0xE60A1222.toInt(), 0x997AB8FF.toInt(), 3f)
        drawDistance(canvas, middle, top + 70f, 62f)
        if (stage == null) return
        drawAct(canvas, middle, top + 108f, 138f)
    }

    /** The fourth quarter, while there are three players: distance to the flag and race order. */
    private fun drawBoard(canvas: Canvas) {
        val left = GameSpace.WIDTH / 2f
        val top = GameSpace.HEIGHT * (1f - 0.5f * screens.settled)
        val middle = GameSpace.WIDTH * 0.75f
        canvas.withSave {
            translate(0f, top)
            paint.color = 0xFF0B1428.toInt()
            drawRect(left, 0f, GameSpace.WIDTH, GameSpace.HEIGHT / 2f, paint)
            drawDistance(this, middle, 92f, 78f)
            if (stage != null) {
                drawAct(this, middle, 140f, 230f)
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
                (racer.computer?.hearts ?: hearts[racer.slot])?.let {
                    ArcadeArt.drawDisplayText(this, "${AppLocale.num(it)} ♥", left + 860f, low + 13f, 35f, 0xFFFF5C8A.toInt(), outlineWidth = 4f)
                }
            }
        }
    }

    private fun drawAct(canvas: Canvas, middle: Float, y: Float, half: Float) {
        val person = front ?: return
        val share = course.progress(person.distance)
        drawActBar(canvas, middle - half, middle + half, middle, y, share, share >= .5f, person.character.accent.toInt())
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

    private fun drawDistance(canvas: Canvas, middle: Float, low: Float, size: Float) {
        ArcadeArt.drawDisplayText(canvas, metresLeft(), middle, low, size, Color.WHITE, outlineWidth = 7f)
    }

    override fun drawTopHud(canvas: Canvas) {
        if (!split && !isBoarding) drawDistance(canvas, GameSpace.WIDTH / 2f, 88f, 68f)
    }
}
