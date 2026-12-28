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
import kotlin.random.Random

/**
 * A round of Trail Dash for one to four players. Everybody runs a [TrailRun] of their own, on their own part of the
 * screen: they pick their own roads and run at their own speed. The mission, the boss and the clock belong to all of them.
 * [TrailSurface] draws the [picture] in 3D behind the window; this class draws what lies on top of it.
 */
internal class TrailDashGame(
    private val settings: AppSettings,
    sound: SoundFx,
    context: Context? = null,
    private val leadCharacter: TrailCharacter = TrailCharacter.DASH,
    /** The act to play. Null runs the first three levels in one short round, for tests and debugging. */
    private val start: TrailStart? = TrailStart(TrailStage.FIRST),
    roundDurationMs: Long = start?.playMs(settings) ?: (settings.roundSeconds * 1000L),
) : TimedMotionGame(settings, sound, roundDurationMs), HeartRecoveryGame {
    override val kind = GameKind.TRAIL_DASH
    override val scoreSound = SoundFx.Sfx.CLEAR
    override val countdownCaption
        get() = if (stage == null) tr(
            "Step to steer. Jump low barriers and duck high ones.",
            "برای تغییر مسیر قدم بردار. از روی موانع کوتاه بپر و زیر موانع بلند خم شو.",
        ) else "${stage.title}  ·  ${stage.missionText(missionGoal)}"
    override val showPlayerScorePills = false
    override val firstPersonRideActive get() = party.started && party.anyoneSeen

    private val assets = TrailDashAssets.load(context)
    val stage: TrailStage? = start?.stage
    /** Coins, animals or hits this act asks of one player. More players get more to do; [objective] says how far they are in these numbers. */
    val missionGoal = stage?.goal(settings, settings.difficultyFor(GameKind.TRAIL_DASH.name), TrailStage.actSeconds(settings)) ?: 0
    private val actMs = TrailStage.actSeconds(settings) * 1000L
    private val startMs = if (start?.checkpoint == true) actMs / 2 else 0L
    private val cued = HashSet<SoundFx.Sfx>()
    private val round = TrailRound(settings, stage, actMs, startMs, Random.nextInt(), assets, missionGoal) {
        // Two views often have the same thing to sound at the same moment.
        if (cued.add(it)) cue(it)
    }

    private val party = TrailParty(round, leadCharacter, start?.done ?: 0)
    private val runs get() = party.runs
    private val screens get() = party.screens
    /** The newest picture of the world, for every display to draw. Null until the round starts. */
    val picture get() = party.picture
    private var hearts: Map<Int, Int> = emptyMap()
    private var heartLimit = 0
    private var warmUpSeconds = 0

    fun hasView(slot: Int) = split && slot in screens.shown

    /** The colour of a player's runner and view. */
    fun playerColor(slot: Int) = runs[slot]?.accent?.toInt()

    /** Several players share the screen, and each view shows its player's hearts. */
    val split get() = screens.shown.size > 1

    /** Where to go on after a round that was not won: the checkpoint if it was reached, or the start of the act. */
    val again: TrailStart?
        get() = stage?.let { party.doneAtCheckpoint?.let { done -> TrailStart(it, checkpoint = true, done = done) } ?: TrailStart(it) }

    override val objective get() = party.shareDone.takeIf { stage != null }

    override fun updateHeartEligibility(eligible: Set<Int>) {
        for ((slot, run) in runs) run.trail.runnersMissingHearts = eligible.intersect(setOf(slot))
    }

    fun showHearts(left: Map<Int, Int>, limit: Int?, warmUp: Long) {
        hearts = left
        heartLimit = limit ?: 0
        warmUpSeconds = warmUp.toInt()
    }

    override val mistakes get() = runs.values.sumOf { it.runner.collisions }
    override val playerMistakes get() = runs.mapValues { it.value.runner.collisions }
    override val streak get() = party.playing.maxOfOrNull { it.runner.streak } ?: 0
    override val wave get() = party.first?.trail?.wave ?: 1
    override val feverActive get() = party.playing.any { it.boosting }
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
    internal fun debugSlotAt(x: Float) = runs.values.minByOrNull { kotlin.math.abs((it.runner.origin?.x ?: Float.MAX_VALUE) - x) }?.slot
    internal fun debugObstacleProgress(slot: Int, o: TrailObstacle) = run(slot)?.trail?.progress(o) ?: 0f
    internal fun debugItemProgress(slot: Int, i: TrailTrackItem) = run(slot)?.trail?.itemProgress(i) ?: 0f
    internal fun debugOnPath(slot: Int, road: TrailRoad, arrivesAtMs: Long) = run(slot)?.trail?.onPath(road, arrivesAtMs) == true
    /** The fork that comes within the next steps, and the metres to it. */
    internal fun debugFork(slot: Int) = run(slot)?.let { at -> at.trail.aim?.first?.let { it to it.start - at.distance }?.takeIf { it.second < 45f } }
    internal fun debugJumpZone(zone: Int) = runs.values.forEach { it.debugJumpZone(zone) }

    override fun onPlayersEliminated(newlyEliminated: Set<Int>) = party.eliminate(eliminatedSlots)

    override fun readyToPlay(poses: Map<Int, MotionPose>, dtMs: Long) = party.gather(poses, dtMs)

    override fun updatePlay(dtMs: Long, poses: Map<Int, MotionPose>): Boolean {
        cued.clear()
        val scored = party.advance(dtMs, poses)
        for ((slot, run) in runs) if (slot in scores.indices) scores[slot] += run.gained
        return scored
    }

    /** Draws on each view with its own canvas. */
    private inline fun onEachView(canvas: Canvas, draw: Canvas.(TrailRun, FloatArray) -> Unit) {
        for (slot in screens.shown) {
            val at = screens.place(slot)
            if (screens.leaving(slot) || at[2] < TrailParty.SMALLEST || at[3] < TrailParty.SMALLEST) continue
            val width = at[2] * GameSpace.WIDTH
            val height = at[3] * GameSpace.HEIGHT
            canvas.withSave {
                translate(at[0] * GameSpace.WIDTH, at[1] * GameSpace.HEIGHT)
                clipRect(0f, 0f, width, height)
                val scale = TrailRun.scaleFor(width, height)
                scale(scale, scale)
                draw(runs.getValue(slot), at)
            }
        }
    }

    /** A plain road for devices whose 3D renderer failed. The game stays playable. */
    fun drawBackup(canvas: Canvas) = onEachView(canvas) { run, _ -> run.drawBackup(this) }

    override fun drawPlay(canvas: Canvas) {
        val alone = !split
        onEachView(canvas) { run, at ->
            run.draw(
                this,
                TrailScore(
                    alone, party.missionDone, party.missionGoal, scores.getOrElse(run.slot) { 0 }, hearts[run.slot], heartLimit, warmUpSeconds, party.rank(run),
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
            paint.color = runs.getValue(slot).accent.toInt()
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
        TrailRun.drawMissionIcon(canvas, assets, stage?.mission, middle - size * 2.1f, low - size * 0.36f, size * 0.56f, paint, bitmapPaint, rect)
        ArcadeArt.drawDisplayText(
            canvas, "${AppLocale.num(party.missionDone)}/${AppLocale.num(party.missionGoal)}", middle + size * 0.5f, low, size, if (party.missionDone >= party.missionGoal) 0xFF7CF5A0.toInt() else 0xFFFFD84A.toInt(), outlineWidth = 5f,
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
            val places = runs.values.sortedWith(compareBy({ !it.running }, { party.rank(it) }, { -it.trail.course }))
            places.forEachIndexed { i, run ->
                val low = 290f + i * 92f
                if (run.running && party.leader != null) ArcadeArt.drawDisplayText(this, TrailRun.placeName(party.rank(run)), left + 118f, low, 44f, if (party.rank(run) == 1) 0xFFFFD84A.toInt() else Color.WHITE, outlineWidth = 5f)
                assets.portrait(run.character)?.let {
                    rect.set(left + 210f, low - 62f, left + 292f, low + 20f)
                    drawBitmap(it, null, rect, bitmapPaint)
                }
                ArcadeArt.drawDisplayText(this, AppLocale.playerTag(run.slot), left + 370f, low, 48f, run.accent.toInt(), outlineWidth = 5f)
                ArcadeArt.drawDisplayText(this, if (run.out) tr("OUT", "حذف") else AppLocale.num(scores.getOrElse(run.slot) { 0 }), left + 600f, low, 48f, if (run.running) Color.WHITE else 0xFF94A3B8.toInt(), outlineWidth = 5f)
                hearts[run.slot]?.let { ArcadeArt.drawDisplayText(this, "${AppLocale.num(it)} ♥", left + 800f, low, 44f, 0xFFFF5C8A.toInt(), outlineWidth = 5f) }
            }
        }
    }

    /** The way through the act, with the checkpoint in the middle and the finish at the end. The boss shows its strength instead. */
    private fun drawAct(canvas: Canvas, middle: Float, y: Float, half: Float) {
        val run = party.first ?: return
        val left = middle - half
        val right = middle + half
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
        paint.color = if (split) 0x55AFC6FF else 0x88081020.toInt()
        canvas.drawRoundRect(left, y - 5f, right, y + 5f, 5f, 5f, paint)
        paint.color = Color.WHITE
        canvas.drawRoundRect(left, y - 5f, left + (right - left) * share, y + 5f, 5f, 5f, paint)
        for ((x, passed, color) in listOf(Triple(middle, run.trail.checkpointPassed, 0xFFFFD84A.toInt()), Triple(right, false, 0xFFFF5A4A.toInt()))) {
            paint.color = 0xDD081020.toInt()
            canvas.drawCircle(x, y, 14f, paint)
            paint.color = if (passed) 0xFF7CF5A0.toInt() else color
            canvas.drawCircle(x, y, 10f, paint)
        }
        ArcadeArt.drawGlowDot(canvas, left + (right - left) * share, y, 13f, run.accent.toInt())
    }

    private fun drawClock(canvas: Canvas, middle: Float, low: Float, size: Float) {
        val time = "%d:%02d".format(secondsLeft / 60, secondsLeft % 60)
        ArcadeArt.drawDisplayText(canvas, AppLocale.digits(time), middle, low, size, if (secondsLeft in 1..10) 0xFFFF8FA3.toInt() else Color.WHITE, outlineWidth = 8f)
    }

    override fun drawTopHud(canvas: Canvas) {
        if (!split) drawClock(canvas, GameSpace.WIDTH / 2f, 88f, 68f)
    }
}
