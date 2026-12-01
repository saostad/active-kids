package com.activekids.game.motion

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.game.ArcadeArt
import com.activekids.game.Game
import com.activekids.game.GameEffects
import com.activekids.game.GameKind
import com.activekids.game.GameProgressRepository
import com.activekids.game.GameSpace
import com.activekids.game.GameSummary
import com.activekids.game.Palette
import com.activekids.game.ParticleStyle
import com.activekids.game.RoundOutcomeRecord
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.sin

internal enum class StudioInstrument(
    val title: String,
    val hint: String,
    val color: Int,
    val sfx: SoundFx.Sfx,
    val footPreferred: Boolean,
) {
    SYNTH("SYNTH", "High Left Hand", 0xFFA78BFA.toInt(), SoundFx.Sfx.STUDIO_SYNTH, footPreferred = false),
    SNARE("SNARE", "Mid Left Hand", 0xFFFB923C.toInt(), SoundFx.Sfx.STUDIO_SNARE, footPreferred = false),
    KICK("KICK", "Left Foot / Low", 0xFF38BDF8.toInt(), SoundFx.Sfx.STUDIO_KICK, footPreferred = true),
    BELL("BELL", "High Right Hand", 0xFFFACC15.toInt(), SoundFx.Sfx.STUDIO_BELL, footPreferred = false),
    LEAD("LEAD", "Mid Right Hand", 0xFFF472B6.toInt(), SoundFx.Sfx.STUDIO_LEAD, footPreferred = false),
    BASS("BASS", "Right Foot / Low", 0xFF34D399.toInt(), SoundFx.Sfx.STUDIO_BASS, footPreferred = true),
}

internal enum class StudioStage { GUIDED, JAM, PLAYBACK, COMPLETE }

internal data class RecordedNote(
    val timeMs: Long,
    val instrument: StudioInstrument,
    val slot: Int,
    val byFoot: Boolean,
    val byButt: Boolean = false,
)

internal data class RecordedPose(
    val timeMs: Long,
    val slot: Int,
    val leftShoulder: Point,
    val rightShoulder: Point,
    val leftElbow: Point?,
    val rightElbow: Point?,
    val leftHand: Point?,
    val rightHand: Point?,
    val hipCenter: Point,
    val leftHip: Point,
    val rightHip: Point,
    val leftKnee: Point?,
    val rightKnee: Point?,
    val leftAnkle: Point?,
    val rightAnkle: Point?,
    val leftFoot: Point?,
    val rightFoot: Point?,
    val torsoHeight: Float,
) {
    fun lerp(other: RecordedPose, t: Float): RecordedPose {
        val f = t.coerceIn(0f, 1f)
        fun pLerp(a: Point, b: Point) = Point(a.x + (b.x - a.x) * f, a.y + (b.y - a.y) * f)
        fun optLerp(a: Point?, b: Point?): Point? = when {
            a != null && b != null -> pLerp(a, b)
            f < 0.5f -> a
            else -> b
        }
        return RecordedPose(
            timeMs = timeMs + ((other.timeMs - timeMs) * f).toLong(),
            slot = slot,
            leftShoulder = pLerp(leftShoulder, other.leftShoulder),
            rightShoulder = pLerp(rightShoulder, other.rightShoulder),
            leftElbow = optLerp(leftElbow, other.leftElbow),
            rightElbow = optLerp(rightElbow, other.rightElbow),
            leftHand = optLerp(leftHand, other.leftHand),
            rightHand = optLerp(rightHand, other.rightHand),
            hipCenter = pLerp(hipCenter, other.hipCenter),
            leftHip = pLerp(leftHip, other.leftHip),
            rightHip = pLerp(rightHip, other.rightHip),
            leftKnee = optLerp(leftKnee, other.leftKnee),
            rightKnee = optLerp(rightKnee, other.rightKnee),
            leftAnkle = optLerp(leftAnkle, other.leftAnkle),
            rightAnkle = optLerp(rightAnkle, other.rightAnkle),
            leftFoot = optLerp(leftFoot, other.leftFoot),
            rightFoot = optLerp(rightFoot, other.rightFoot),
            torsoHeight = torsoHeight + (other.torsoHeight - torsoHeight) * f,
        )
    }
}

internal fun MotionPose.toRecordedPose(timeMs: Long, slot: Int): RecordedPose {
    val halfHip = torsoHeight * 0.18f
    val lHip = leftLeg?.hip ?: Point(hipCenter.x - halfHip, hipCenter.y)
    val rHip = rightLeg?.hip ?: Point(hipCenter.x + halfHip, hipCenter.y)
    return RecordedPose(
        timeMs = timeMs,
        slot = slot,
        leftShoulder = left.shoulder,
        rightShoulder = right.shoulder,
        leftElbow = left.elbow,
        rightElbow = right.elbow,
        leftHand = left.hand,
        rightHand = right.hand,
        hipCenter = hipCenter,
        leftHip = lHip,
        rightHip = rHip,
        leftKnee = leftLeg?.knee,
        rightKnee = rightLeg?.knee,
        leftAnkle = leftLeg?.ankle,
        rightAnkle = rightLeg?.ankle,
        leftFoot = leftLeg?.foot,
        rightFoot = rightLeg?.foot,
        torsoHeight = torsoHeight,
    )
}

internal data class PadTouch(
    val instrument: StudioInstrument,
    val ownerSlot: Int,
    val pressed: Boolean,
    val byFoot: Boolean,
    val byButt: Boolean = false,
)

internal sealed interface StudioEvent {
    data class NoteTriggered(val note: RecordedNote, val guidedMatch: Boolean) : StudioEvent
    data class WrongGuidedPad(val expected: StudioInstrument, val tapped: StudioInstrument) : StudioEvent
    data object GuidedComplete : StudioEvent
    data object EncoreStarted : StudioEvent
    data class PlaybackHit(val note: RecordedNote) : StudioEvent
    data object SessionComplete : StudioEvent
}

/** Pure-Kotlin recording, guided instruction enforcement, and encore playback sequencer for Beat Studio. */
internal class BeatStudioLogic(
    private val jamDurationMs: Long = 12_000L,
    private val guidedStepTimeoutMs: Long = 10_000L,
    playerCount: Int = 1,
) {
    var stage = StudioStage.GUIDED
        private set
    var guidedIndex = 0
        private set
    var guidedCompleted = 0
        private set
    private var guidedStepElapsedMs = 0L

    var recordingElapsedMs = 0L
        private set
    var jamElapsedMs = 0L
        private set
    var playbackElapsedMs = 0L
        private set
    val totalPlaybackMs: Long get() = maxOf(recordingElapsedMs, 3000L)

    val recordedNotes = mutableListOf<RecordedNote>()
    val recordedPoses = Array(playerCount.coerceAtLeast(1)) { mutableListOf<RecordedPose>() }
    val totalNotesBySlot = IntArray(playerCount.coerceAtLeast(1))
    val kicksBySlot = IntArray(playerCount.coerceAtLeast(1))

    private var lastPoseSampleMs = -POSE_SAMPLE_INTERVAL_MS
    private val wasPressed = Array(playerCount.coerceAtLeast(1)) { BooleanArray(StudioInstrument.entries.size) }
    private val lastHitAtMs = Array(playerCount.coerceAtLeast(1)) { LongArray(StudioInstrument.entries.size) { -DEBOUNCE_MS } }
    private var playbackNoteCursor = 0
    private val events = mutableListOf<StudioEvent>()

    val currentGuidedInstrument: StudioInstrument get() = GUIDED_SEQUENCE[guidedIndex.coerceIn(0, GUIDED_SEQUENCE.lastIndex)]
    val isComplete: Boolean get() = stage == StudioStage.COMPLETE
    val jamSecondsLeft: Int get() = ceil(((jamDurationMs - jamElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
    val playbackSecondsLeft: Int get() = ceil(((totalPlaybackMs - playbackElapsedMs).coerceAtLeast(0L)) / 1000.0).toInt()
    val playbackProgress: Float get() = if (totalPlaybackMs <= 0L) 1f else (playbackElapsedMs.toFloat() / totalPlaybackMs).coerceIn(0f, 1f)

    fun consumeEvents(): List<StudioEvent> = events.toList().also { events.clear() }

    fun advance(dtMs: Long, padTouches: List<PadTouch>, poses: Map<Int, MotionPose>) {
        if (stage == StudioStage.COMPLETE || dtMs <= 0L) return

        when (stage) {
            StudioStage.GUIDED, StudioStage.JAM -> {
                recordingElapsedMs += dtMs
                if (stage == StudioStage.GUIDED) guidedStepElapsedMs += dtMs
                if (stage == StudioStage.JAM) jamElapsedMs += dtMs

                if (recordingElapsedMs - lastPoseSampleMs >= POSE_SAMPLE_INTERVAL_MS || recordedPoses.all { it.isEmpty() }) {
                    lastPoseSampleMs = recordingElapsedMs
                    poses.forEach { (slot, pose) ->
                        if (slot in recordedPoses.indices) {
                            recordedPoses[slot] += pose.toRecordedPose(recordingElapsedMs, slot)
                        }
                    }
                }

                for (slot in wasPressed.indices) {
                    val slotTouches = padTouches.filter { it.ownerSlot == slot }
                    for (inst in StudioInstrument.entries) {
                        val touch = slotTouches.firstOrNull { it.instrument == inst }
                        val pressed = touch?.pressed == true
                        val byFoot = touch?.byFoot == true
                        val byButt = touch?.byButt == true
                        val idx = inst.ordinal
                        val fresh = pressed && !wasPressed[slot][idx]
                        wasPressed[slot][idx] = pressed
                        if (!fresh) continue
                        if (recordingElapsedMs - lastHitAtMs[slot][idx] < DEBOUNCE_MS) continue
                        lastHitAtMs[slot][idx] = recordingElapsedMs

                        val note = RecordedNote(recordingElapsedMs, inst, slot, byFoot, byButt)
                        recordedNotes += note
                        totalNotesBySlot[slot]++
                        if (byFoot) kicksBySlot[slot]++

                        if (stage == StudioStage.GUIDED) {
                            val expected = currentGuidedInstrument
                            if (inst == expected) {
                                events += StudioEvent.NoteTriggered(note, guidedMatch = true)
                                guidedCompleted++
                                guidedStepElapsedMs = 0L
                                if (guidedIndex + 1 >= GUIDED_SEQUENCE.size) {
                                    stage = StudioStage.JAM
                                    jamElapsedMs = 0L
                                    events += StudioEvent.GuidedComplete
                                } else {
                                    guidedIndex++
                                }
                            } else {
                                events += StudioEvent.NoteTriggered(note, guidedMatch = false)
                                events += StudioEvent.WrongGuidedPad(expected, inst)
                            }
                        } else {
                            events += StudioEvent.NoteTriggered(note, guidedMatch = false)
                        }
                    }
                }

                if (stage == StudioStage.GUIDED && guidedStepElapsedMs >= guidedStepTimeoutMs) {
                    guidedStepElapsedMs = 0L
                    if (guidedIndex + 1 >= GUIDED_SEQUENCE.size) {
                        stage = StudioStage.JAM
                        jamElapsedMs = 0L
                        events += StudioEvent.GuidedComplete
                    } else {
                        guidedIndex++
                    }
                } else if (stage == StudioStage.JAM && jamElapsedMs >= jamDurationMs) {
                    stage = StudioStage.PLAYBACK
                    playbackElapsedMs = 0L
                    playbackNoteCursor = 0
                    events += StudioEvent.EncoreStarted
                }
            }
            StudioStage.PLAYBACK -> {
                playbackElapsedMs += dtMs
                while (playbackNoteCursor < recordedNotes.size && recordedNotes[playbackNoteCursor].timeMs <= playbackElapsedMs) {
                    events += StudioEvent.PlaybackHit(recordedNotes[playbackNoteCursor])
                    playbackNoteCursor++
                }
                if (playbackElapsedMs >= totalPlaybackMs) {
                    stage = StudioStage.COMPLETE
                    events += StudioEvent.SessionComplete
                }
            }
            StudioStage.COMPLETE -> Unit
        }
    }

    fun playbackPoses(): List<RecordedPose> {
        val result = mutableListOf<RecordedPose>()
        for (frames in recordedPoses) {
            if (frames.isEmpty()) continue
            val t = playbackElapsedMs
            if (t <= frames.first().timeMs) {
                result += frames.first()
                continue
            }
            if (t >= frames.last().timeMs) {
                result += frames.last()
                continue
            }
            var lo = 0
            var hi = frames.lastIndex
            while (lo + 1 < hi) {
                val mid = (lo + hi) ushr 1
                if (frames[mid].timeMs <= t) lo = mid else hi = mid
            }
            val a = frames[lo]
            val b = frames[hi]
            val span = (b.timeMs - a.timeMs).coerceAtLeast(1L)
            result += a.lerp(b, (t - a.timeMs).toFloat() / span)
        }
        return result
    }

    companion object {
        const val POSE_SAMPLE_INTERVAL_MS = 65L
        const val DEBOUNCE_MS = 150L
        val GUIDED_SEQUENCE = listOf(
            // Phrase 1: Rhythm
            StudioInstrument.KICK, StudioInstrument.SNARE, StudioInstrument.BASS, StudioInstrument.SNARE,
            // Phrase 2: Melody
            StudioInstrument.SYNTH, StudioInstrument.LEAD, StudioInstrument.BELL, StudioInstrument.SYNTH,
            // Phrase 3: Full Band
            StudioInstrument.KICK, StudioInstrument.BELL, StudioInstrument.BASS, StudioInstrument.LEAD,
        )
    }
}

internal class BeatStudioGame(
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
) : Game {
    override val kind = GameKind.BEAT_STUDIO

    private val limbMode = settings.limbInputMode
    private val padScale = settings.studioPadPercent / AppSettings().studioPadPercent
    private val maxPlayers = settings.maxPlayers.coerceAtMost(2)
    private val logic = BeatStudioLogic(
        jamDurationMs = settings.studioJamSeconds * 1000L,
        guidedStepTimeoutMs = 10_000L,
        playerCount = maxPlayers,
    )

    private val countdownTotalMs = settings.countdownSeconds * 1000L
    private var countdownRemainingMs = countdownTotalMs
    private var hasStarted = false
    private var lastTick = -1
    private var outcomeRecord: RoundOutcomeRecord? = null
    private val participants = sortedSetOf<Int>()
    private var completeElapsedMs = 0L

    private var roles = emptyList<Int>()
    private val anchorX = mutableMapOf<Int, Float>()
    private val anchorShoulderY = mutableMapOf<Int, Float>()
    private val anchorHipY = mutableMapOf<Int, Float>()
    private val anchorTorso = mutableMapOf<Int, Float>()
    private var lastHands: Map<Int, List<Point>> = emptyMap()
    private var lastFeet: Map<Int, List<Point>> = emptyMap()
    private var lastButts: Map<Int, Point> = emptyMap()
    private var padLayout: List<PadLayout> = emptyList()
    private val padFlashMs = LongArray(StudioInstrument.entries.size)
    private var wrongNudgeMs = 0L
    private var wrongExpected: StudioInstrument? = null

    private val fx = GameEffects()
    private val shapes = PartyCanvas()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }

    private data class PadLayout(
        val instrument: StudioInstrument,
        val ownerSlot: Int,
        val center: Point,
        val radius: Float,
        val pressed: Boolean,
    )

    internal val debugStage: StudioStage get() = logic.stage
    internal val debugGuidedTarget: Pair<StudioInstrument, Point>?
        get() {
            if (logic.stage != StudioStage.GUIDED) return null
            val target = logic.currentGuidedInstrument
            return padLayout.firstOrNull { it.instrument == target }?.let { target to it.center }
        }
    internal val debugPadCenters: Map<StudioInstrument, Point>
        get() = padLayout.associate { it.instrument to it.center }

    override val roundFinished: Boolean get() = logic.isComplete
    override val musicActive: Boolean get() = hasStarted && !roundFinished
    override val currentMusic: SoundFx.Music? get() = if (musicActive) SoundFx.Music.STUDIO_GROOVE else null
    override val currentMusicPlaylist: List<SoundFx.Music>
        get() = if (musicActive) SoundFx.Music.GROOVE_PLAYLIST else emptyList()

    override fun animateResults(dtMs: Long) {
        completeElapsedMs += dtMs
        fx.update(dtMs)
    }

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        fx.update(dtMs)
        for (i in padFlashMs.indices) {
            if (padFlashMs[i] > 0L) padFlashMs[i] = (padFlashMs[i] - dtMs).coerceAtLeast(0L)
        }
        if (wrongNudgeMs > 0L) wrongNudgeMs = (wrongNudgeMs - dtMs).coerceAtLeast(0L)

        if (logic.isComplete) return
        players.forEach { if (it.slot in logic.totalNotesBySlot.indices) participants.add(it.slot) }

        val poses = if (transform == null) emptyMap() else buildMap {
            players.forEach { p ->
                if (p.slot in 0 until maxPlayers) {
                    p.resilientMotionPose(transform, settings.landmarkVisibility)?.let { put(p.slot, it) }
                }
            }
        }

        if (!hasStarted) {
            if (poses.isEmpty()) return
            if (countdownRemainingMs > 0L) {
                countdownRemainingMs = (countdownRemainingMs - dtMs).coerceAtLeast(0L)
                val sec = ceil(countdownRemainingMs / 1000.0).toInt()
                if (sec > 0 && sec != lastTick && settings.soundOn) {
                    sound.play(SoundFx.Sfx.TICK)
                    lastTick = sec
                }
                if (countdownRemainingMs > 0L) return
            }
            hasStarted = true
            if (settings.soundOn) sound.play(SoundFx.Sfx.GO)
        }

        if (poses.isNotEmpty() && poses.keys != roles.toSet()) {
            roles = poses.entries.sortedBy { it.value.hipCenter.x }.map { it.key }
        }

        if (logic.stage == StudioStage.GUIDED || logic.stage == StudioStage.JAM) {
            val alpha = (dtMs / 1400f).coerceIn(0f, 0.08f)
            poses.forEach { (slot, pose) ->
                anchorX[slot] = anchorX[slot]?.let { it + (pose.hipCenter.x - it) * alpha } ?: pose.hipCenter.x
                anchorShoulderY[slot] = anchorShoulderY[slot]?.let { it + (pose.shoulderCenter.y - it) * alpha } ?: pose.shoulderCenter.y
                anchorHipY[slot] = anchorHipY[slot]?.let { it + (pose.hipCenter.y - it) * alpha } ?: pose.hipCenter.y
                anchorTorso[slot] = anchorTorso[slot]?.let { it + (pose.torsoHeight - it) * alpha } ?: pose.torsoHeight
            }
            lastHands = if (limbMode.usesHands) poses.mapValues { (_, p) -> p.handPoints() } else emptyMap()
            lastFeet = if (limbMode.usesFeet) poses.mapValues { (_, p) -> p.footPoints() } else emptyMap()
            lastButts = if (limbMode.usesButt) poses.mapValues { (_, p) -> p.buttPoint() } else emptyMap()

            if (poses.isNotEmpty()) {
                val twoPlayer = poses.size >= 2 && roles.size >= 2
                val soloSlot = roles.firstOrNull() ?: poses.keys.first()
                padLayout = StudioInstrument.entries.map { inst ->
                    val side = if (inst.ordinal < 3) -1f else 1f
                    val row = inst.ordinal % 3 // 0=upper, 1=mid, 2=lower
                    val owner = if (twoPlayer) (if (side < 0f) roles.first() else roles.last()) else soloSlot
                    val ownerPose = poses[owner] ?: poses.values.first()
                    val ax = anchorX[owner] ?: ownerPose.hipCenter.x
                    val sy = anchorShoulderY[owner] ?: ownerPose.shoulderCenter.y
                    val hy = anchorHipY[owner] ?: ownerPose.hipCenter.y
                    val torso = anchorTorso[owner] ?: ownerPose.torsoHeight

                    val upperY: Float
                    val midY: Float
                    val lowerY: Float
                    when (limbMode) {
                        com.activekids.settings.LimbInputMode.FEET_ONLY -> {
                            upperY = (hy - torso * 0.05f).coerceIn(510f, 640f)
                            midY = (hy + torso * 0.38f).coerceIn(upperY + 135f, 790f)
                            lowerY = (hy + torso * 0.80f).coerceIn(midY + 135f, 935f)
                        }
                        com.activekids.settings.LimbInputMode.BUTT_ONLY -> {
                            upperY = (hy - torso * 0.26f).coerceIn(450f, 610f)
                            midY = (hy + torso * 0.04f).coerceIn(upperY + 125f, 750f)
                            lowerY = (hy + torso * 0.34f).coerceIn(midY + 125f, 890f)
                        }
                        else -> {
                            upperY = (sy - torso * 0.42f).coerceIn(335f, 435f)
                            midY = (sy + torso * 0.22f).coerceIn(upperY + 175f, 645f)
                            lowerY = (sy + torso * 0.92f).coerceIn(midY + 185f, 830f)
                        }
                    }
                    val y = when (row) {
                        0 -> upperY
                        1 -> midY
                        else -> lowerY
                    }
                    val xMult = if (limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY) {
                        when (row) {
                            0 -> if (twoPlayer) 0.56f else 0.66f
                            1 -> if (twoPlayer) 0.66f else 0.78f
                            else -> if (twoPlayer) 0.52f else 0.62f
                        }
                    } else {
                        when (row) {
                            0 -> if (twoPlayer) 0.90f else 1.05f
                            1 -> if (twoPlayer) 1.08f else 1.28f
                            else -> if (twoPlayer) 0.78f else 0.92f
                        }
                    }
                    val center = Point((ax + side * torso * xMult).coerceIn(135f, GameSpace.WIDTH - 135f), y)
                    val radius = (torso * 0.30f).coerceIn(58f, 92f) * padScale
                    val hitPose = poses[owner]
                    val pressed = hitPose != null && hitPose.limbsNear(center, radius, limbMode)
                    PadLayout(inst, owner, center, radius, pressed)
                }
            }
        } else {
            lastHands = emptyMap()
            lastFeet = emptyMap()
            lastButts = emptyMap()
        }

        val touches = padLayout.map { pad ->
            val p = poses[pad.ownerSlot]
            val byHand = limbMode.usesHands && p != null && p.handsNear(pad.center, pad.radius)
            val byFoot = limbMode.usesFeet && p != null && p.feetNear(pad.center, pad.radius) && !byHand
            val byButt = limbMode.usesButt && p != null && p.buttNear(pad.center, pad.radius) && !byHand && !byFoot
            PadTouch(pad.instrument, pad.ownerSlot, pad.pressed, byFoot, byButt)
        }

        logic.advance(dtMs, touches, poses)

        for (ev in logic.consumeEvents()) {
            when (ev) {
                is StudioEvent.NoteTriggered -> {
                    val note = ev.note
                    if (settings.soundOn) {
                        sound.play(note.instrument.sfx)
                        if (note.byButt) sound.play(SoundFx.Sfx.BOING)
                    }
                    padFlashMs[note.instrument.ordinal] = 320L
                    val pad = padLayout.firstOrNull { it.instrument == note.instrument }
                    if (pad != null) {
                        val pCol = if (note.byButt) 0xFFFF8FAB.toInt() else note.instrument.color
                        fx.burst(pad.center.x, pad.center.y, ParticleStyle.NOTE, 8, pCol, 270f, 15f)
                        fx.burst(pad.center.x, pad.center.y, ParticleStyle.RING, 1, pCol, size = pad.radius, lifeMs = 340L)
                        val label = when {
                            ev.guidedMatch && note.byButt -> "BUTT ${note.instrument.title}!"
                            ev.guidedMatch -> "GREAT! ${note.instrument.title}"
                            note.byButt -> "BUTT ${note.instrument.title}!"
                            note.byFoot -> "KICK ${note.instrument.title}!"
                            else -> note.instrument.title
                        }
                        val labelColor = when {
                            note.byButt -> 0xFFFF8FAB.toInt()
                            ev.guidedMatch -> 0xFF7BF1A8.toInt()
                            else -> note.instrument.color
                        }
                        fx.popup(label, pad.center.x, pad.center.y - pad.radius - 10f, labelColor, 34f, 650L)
                    }
                }
                is StudioEvent.WrongGuidedPad -> {
                    wrongExpected = ev.expected
                    wrongNudgeMs = 1500L
                    val pad = padLayout.firstOrNull { it.instrument == ev.expected }
                    if (pad != null) {
                        fx.popup("PLAY ${ev.expected.title}!", pad.center.x, pad.center.y - pad.radius - 16f, 0xFFFFE066.toInt(), 36f, 800L)
                    }
                }
                StudioEvent.GuidedComplete -> {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.POWERUP)
                    fx.confettiShower(GameSpace.WIDTH, 28)
                    fx.popup("FREESTYLE JAM! CREATE YOUR TRACK!", GameSpace.WIDTH / 2f, 320f, 0xFFFFE066.toInt(), 50f, 1300L)
                }
                StudioEvent.EncoreStarted -> {
                    if (settings.soundOn) sound.play(SoundFx.Sfx.STAR_AWARD)
                    fx.confettiShower(GameSpace.WIDTH, 32)
                    fx.popup("ENCORE! YOUR TRACK & MOVES!", GameSpace.WIDTH / 2f, 320f, 0xFF38BDF8.toInt(), 52f, 1400L)
                }
                is StudioEvent.PlaybackHit -> {
                    val note = ev.note
                    if (settings.soundOn) sound.play(note.instrument.sfx)
                    padFlashMs[note.instrument.ordinal] = 360L
                    val pad = padLayout.firstOrNull { it.instrument == note.instrument }
                    if (pad != null) {
                        fx.burst(pad.center.x, pad.center.y, ParticleStyle.NOTE, 10, note.instrument.color, 300f, 16f)
                        fx.burst(pad.center.x, pad.center.y, ParticleStyle.RING, 1, 0xFFFFE066.toInt(), size = pad.radius * 1.1f, lifeMs = 380L)
                        fx.popup("♪ ${note.instrument.title}", pad.center.x, pad.center.y - pad.radius - 10f, note.instrument.color, 34f, 600L)
                    }
                }
                StudioEvent.SessionComplete -> {
                    val total = logic.recordedNotes.size
                    outcomeRecord = progressRepo?.recordRound(kind, total, target = 12, won = true, bestStreak = logic.guidedCompleted)
                    fx.confettiShower(GameSpace.WIDTH, 48)
                    if (settings.soundOn) sound.play(SoundFx.Sfx.FINISH)
                }
            }
        }
    }

    override fun summary(): GameSummary {
        val phase = when {
            !hasStarted && countdownRemainingMs == countdownTotalMs -> "Waiting for player"
            !hasStarted -> "Get ready"
            logic.stage == StudioStage.GUIDED -> "Beat Coach (${logic.guidedIndex + 1}/${BeatStudioLogic.GUIDED_SEQUENCE.size})"
            logic.stage == StudioStage.JAM -> "Freestyle Jam"
            logic.stage == StudioStage.PLAYBACK -> "Encore Playback"
            else -> "Track Complete"
        }
        val secs = when (logic.stage) {
            StudioStage.GUIDED -> (logic.recordingElapsedMs / 1000L).toInt()
            StudioStage.JAM -> logic.jamSecondsLeft
            StudioStage.PLAYBACK -> logic.playbackSecondsLeft
            StudioStage.COMPLETE -> (logic.totalPlaybackMs / 1000L).toInt()
        }
        return GameSummary(
            phase = phase,
            secondsLeft = secs,
            scores = logic.totalNotesBySlot.toList(),
            statusBadge = "NOTES: ${logic.recordedNotes.size}",
        )
    }

    override fun draw(canvas: Canvas) {
        if (logic.isComplete) {
            drawCompletion(canvas)
            fx.draw(canvas)
            return
        }
        if (!hasStarted) {
            if (countdownRemainingMs == countdownTotalMs) drawWaiting(canvas) else drawCountdown(canvas)
            return
        }

        val t = (SystemClock.uptimeMillis() % 2000L) / 2000f
        if (logic.stage == StudioStage.PLAYBACK) {
            // Dim live camera slightly so hologram performer + spotlights pop like a real concert stage
            paint.style = Paint.Style.FILL
            paint.color = 0xC8091024.toInt()
            canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, paint)
            drawStageSpotlights(canvas, t)
        }
        ArcadeArt.drawAmbientVignette(canvas, 0x70150E2A, 0x8E101228.toInt(), if (logic.stage == StudioStage.PLAYBACK) 0xFFF472B6.toInt() else kind.accentColor)
        drawEqualizer(canvas, t)
        drawStudioHud(canvas)
        drawPads(canvas, t)

        if (logic.stage == StudioStage.PLAYBACK) {
            for (hologram in logic.playbackPoses()) {
                drawHologramPose(canvas, hologram)
            }
            drawPlaybackBar(canvas)
        } else {
            drawLimbCursors(canvas)
        }
        fx.draw(canvas)
    }

    private fun drawWaiting(canvas: Canvas) {
        ArcadeArt.drawGlassPill(canvas, 300f, 355f, 1620f, 675f, 44f, 0xDF101C32.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawOutlinedText(canvas, "Beat Studio", GameSpace.WIDTH / 2f, 485f, 84f, Color.WHITE, outlineWidth = 7f)
        ArcadeArt.drawOutlinedText(canvas, "Step back so your hands and feet are visible to compose!", GameSpace.WIDTH / 2f, 582f, 38f, 0xFFBAE6FD.toInt(), outlineWidth = 4f)
    }

    private fun drawCountdown(canvas: Canvas) {
        val num = ceil(countdownRemainingMs / 1000.0).toInt().coerceAtLeast(1)
        val frac = ((countdownRemainingMs % 1000L).let { if (it == 0L) 1000L else it }) / 1000f
        val cx = GameSpace.WIDTH / 2f
        val cy = 485f
        ArcadeArt.drawGlassPill(canvas, 340f, 230f, 1580f, 815f, 48f, 0xD20F1C33.toInt(), kind.accentColor, 4f)
        ArcadeArt.drawOutlinedText(canvas, "BEAT STUDIO", cx, 296f, 36f, kind.accentColor, outlineWidth = 4f)
        ArcadeArt.drawArcRing(canvas, cx, cy, 148f, 18f, frac, 0x4436527A, kind.accentColor)
        ArcadeArt.drawOutlinedText(canvas, num.toString(), cx, cy + 56f, 175f, 0xFFFFE066.toInt(), outlineWidth = 10f)
        ArcadeArt.drawOutlinedText(canvas, "Play drums & synths with hands, feet, or butt — then watch your concert!", cx, 718f, 38f, Color.WHITE, outlineWidth = 5f)
    }

    private fun drawStageSpotlights(canvas: Canvas, t: Float) {
        val sway = sin(t * 2f * PI.toFloat()) * 140f
        paint.style = Paint.Style.FILL
        paint.color = 0x2238BDF8
        canvas.drawLine(240f, 0f, GameSpace.WIDTH / 2f - 180f + sway, GameSpace.HEIGHT, linePaint.apply {
            color = 0x2238BDF8
            strokeWidth = 220f
        })
        canvas.drawLine(GameSpace.WIDTH - 240f, 0f, GameSpace.WIDTH / 2f + 180f - sway, GameSpace.HEIGHT, linePaint.apply {
            color = 0x22F472B6
            strokeWidth = 220f
        })
    }

    private fun drawEqualizer(canvas: Canvas, t: Float) {
        val anyFlash = padFlashMs.any { it > 0L }
        val boost = if (anyFlash) 1.55f else 1f
        paint.style = Paint.Style.FILL
        for (i in 0..13) {
            val bx = 120f + i * 126f
            val inst = StudioInstrument.entries[i % StudioInstrument.entries.size]
            val h = (24f + 42f * abs(sin(t * 2f * PI.toFloat() + i * 0.7f))) * boost
            paint.color = ColorUtils.setAlphaComponent(inst.color, if (logic.stage == StudioStage.PLAYBACK) 145 else 95)
            canvas.drawRoundRect(bx, GameSpace.HEIGHT - h, bx + 68f, GameSpace.HEIGHT.toFloat(), 10f, 10f, paint)
        }
    }

    private fun drawStudioHud(canvas: Canvas) {
        val cx = GameSpace.WIDTH / 2f
        val (leftLabel, leftBorder) = when (logic.stage) {
            StudioStage.GUIDED -> "COACH  ${logic.guidedIndex + 1} / ${BeatStudioLogic.GUIDED_SEQUENCE.size}" to 0xFFFFD166.toInt()
            StudioStage.JAM -> "FREESTYLE JAM!" to 0xFF4ADE80.toInt()
            StudioStage.PLAYBACK -> "CONCERT ENCORE ★" to 0xFFF472B6.toInt()
            StudioStage.COMPLETE -> "COMPLETE" to 0xFF4ADE80.toInt()
        }
        ArcadeArt.drawGlassPill(canvas, 24f, 18f, 520f, 106f, 28f, 0xD8111D32.toInt(), leftBorder, 3f)
        ArcadeArt.drawOutlinedText(canvas, leftLabel, 272f, 75f, 34f, leftBorder, outlineWidth = 4f)

        val secs = when (logic.stage) {
            StudioStage.GUIDED -> (logic.recordingElapsedMs / 1000L).toInt()
            StudioStage.JAM -> logic.jamSecondsLeft
            StudioStage.PLAYBACK -> logic.playbackSecondsLeft
            StudioStage.COMPLETE -> 0
        }
        val clockPrefix = when (logic.stage) {
            StudioStage.GUIDED -> "REC "
            StudioStage.JAM -> "JAM "
            StudioStage.PLAYBACK -> "ENCORE "
            StudioStage.COMPLETE -> ""
        }
        ArcadeArt.drawGlassPill(canvas, cx - 210f, 18f, cx + 210f, 106f, 28f, 0xDD111D32.toInt(), kind.accentColor, 3.5f)
        ArcadeArt.drawOutlinedText(canvas, "$clockPrefix%d:%02d".format(secs / 60, secs % 60), cx, 80f, 48f, Color.WHITE, outlineWidth = 5f)

        val totalKicks = logic.kicksBySlot.sum()
        ArcadeArt.drawGlassPill(canvas, 1390f, 18f, 1896f, 106f, 28f, 0xD8111D32.toInt(), 0xFF38BDF8.toInt(), 3f)
        ArcadeArt.drawOutlinedText(canvas, "NOTES ${logic.recordedNotes.size}  •  KICKS $totalKicks", 1643f, 74f, 30f, 0xFFBAE6FD.toInt(), outlineWidth = 4f)

        // Banner instruction below HUD
        val banner = when (logic.stage) {
            StudioStage.GUIDED -> {
                val target = logic.currentGuidedInstrument
                val action = when {
                    limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY -> "BUTT-BUMP"
                    limbMode == com.activekids.settings.LimbInputMode.FEET_ONLY -> "KICK"
                    target.footPreferred && limbMode.usesFeet -> "KICK OR TAP"
                    else -> "TAP"
                }
                if (wrongNudgeMs > 0L && wrongExpected == target) {
                    "FOLLOW COACH: $action THE GOLD ${target.title} PAD!"
                } else {
                    "STEP ${logic.guidedIndex + 1}/12: $action ${target.title}!"
                }
            }
            StudioStage.JAM -> when (limbMode) {
                com.activekids.settings.LimbInputMode.BUTT_ONLY -> "BUTT ONLY JAM! Bump the drums & synths with your butt!"
                com.activekids.settings.LimbInputMode.FEET_ONLY -> "FEET ONLY JAM! Kick the drums & synths!"
                com.activekids.settings.LimbInputMode.HANDS_ONLY -> "MAKE YOUR SONG! Play any drums & synths with hands!"
                com.activekids.settings.LimbInputMode.HANDS_AND_FEET -> "MAKE YOUR SONG! Play any drums & synths with hands & feet!"
                com.activekids.settings.LimbInputMode.HANDS_FEET_BUTT -> "MAKE YOUR SONG! Play with hands, feet, or butt!"
            }
            StudioStage.PLAYBACK -> "★ ENCORE: PLAYING YOUR SONG & MOVES! ★"
            StudioStage.COMPLETE -> ""
        }
        val bannerColor = when (logic.stage) {
            StudioStage.GUIDED -> 0xFFFFE066.toInt()
            StudioStage.JAM -> 0xFF7BF1A8.toInt()
            StudioStage.PLAYBACK -> 0xFFF9A8D4.toInt()
            StudioStage.COMPLETE -> Color.WHITE
        }
        if (banner.isNotEmpty()) {
            ArcadeArt.drawOutlinedText(canvas, banner, cx, 178f, 38f, bannerColor, outlineWidth = 4f)
        }
    }

    private fun drawPads(canvas: Canvas, t: Float) {
        val guidedTarget = if (logic.stage == StudioStage.GUIDED) logic.currentGuidedInstrument else null
        val pulse = 0.5f + 0.5f * sin(t * 2f * PI.toFloat())
        padLayout.forEach { pad ->
            val inst = pad.instrument
            val color = inst.color
            val isTarget = inst == guidedTarget
            val flashing = padFlashMs[inst.ordinal] > 0L

            if (isTarget || flashing) {
                val glowColor = if (isTarget) 0xFFFFD166.toInt() else color
                shapes.circle(canvas, ColorUtils.setAlphaComponent(glowColor, if (flashing) 125 else 75), pad.center, pad.radius * (1.22f + 0.14f * pulse))
            }

            val fillAlpha = when {
                flashing || pad.pressed -> 230
                isTarget -> 185
                logic.stage == StudioStage.GUIDED -> 72
                else -> 145
            }
            shapes.circle(canvas, ColorUtils.setAlphaComponent(color, fillAlpha), pad.center, pad.radius)
            shapes.circle(canvas, if (flashing || pad.pressed) ColorUtils.setAlphaComponent(color, 180) else 0xEE181D38.toInt(), pad.center, pad.radius * 0.78f)
            shapes.ring(
                canvas,
                if (isTarget) 0xFFFFE066.toInt() else ColorUtils.setAlphaComponent(color, if (logic.stage == StudioStage.GUIDED) 130 else 235),
                pad.center,
                pad.radius,
                if (isTarget || flashing) 8f else 4.5f,
            )

            if (isTarget) {
                shapes.ring(canvas, ColorUtils.setAlphaComponent(0xFFFFE066.toInt(), 180), pad.center, pad.radius * (1.15f + 0.25f * (1f - pulse)), 6f)
                val targetVerb = when {
                    limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY -> "BUTT!"
                    limbMode == com.activekids.settings.LimbInputMode.FEET_ONLY || (inst.footPreferred && limbMode.usesFeet) -> "KICK!"
                    else -> "PLAY!"
                }
                ArcadeArt.drawOutlinedText(canvas, targetVerb, pad.center.x, pad.center.y + 6f, 34f, 0xFFFFE066.toInt(), outlineWidth = 4f)
                ArcadeArt.drawOutlinedText(canvas, inst.title, pad.center.x, pad.center.y + 34f, 19f, Color.WHITE, outlineWidth = 3f)
            } else {
                ArcadeArt.drawOutlinedText(canvas, inst.title, pad.center.x, pad.center.y + 8f, 26f, if (flashing) Color.WHITE else 0xFFD9E6F7.toInt(), outlineWidth = 3f)
                if (limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY) {
                    ArcadeArt.drawOutlinedText(canvas, "BUTT", pad.center.x, pad.center.y + 33f, 16f, 0xFFFF8FAB.toInt(), outlineWidth = 2f)
                } else if (limbMode == com.activekids.settings.LimbInputMode.FEET_ONLY) {
                    ArcadeArt.drawOutlinedText(canvas, "KICK", pad.center.x, pad.center.y + 33f, 16f, 0xFFFFE066.toInt(), outlineWidth = 2f)
                } else if (inst.footPreferred && limbMode.usesFeet) {
                    ArcadeArt.drawOutlinedText(canvas, "KICK/TAP", pad.center.x, pad.center.y + 33f, 16f, 0xCC93C5FD.toInt(), outlineWidth = 2f)
                }
            }
        }
    }

    private fun drawLimbCursors(canvas: Canvas) {
        for (slot in roles.distinct()) {
            val pColor = Palette.player(slot)
            for (pt in lastHands[slot].orEmpty()) {
                shapes.circle(canvas, ColorUtils.setAlphaComponent(pColor, 145), pt, 22f)
                shapes.ring(canvas, Color.WHITE, pt, 22f, 3.5f)
            }
            for (pt in lastFeet[slot].orEmpty()) {
                shapes.circle(canvas, ColorUtils.setAlphaComponent(0xFFFFE066.toInt(), 160), pt, 20f)
                shapes.ring(canvas, pColor, pt, 15f, 4f)
            }
            lastButts[slot]?.let { pt ->
                val r = if (limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY) 30f else 22f
                ArcadeArt.drawButtBumper(canvas, pt.x, pt.y, r, pColor, emphasized = limbMode == com.activekids.settings.LimbInputMode.BUTT_ONLY)
            }
        }
    }

    private fun drawHologramPose(canvas: Canvas, p: RecordedPose) {
        val baseColor = if (p.slot == 0) 0xFF38BDF8.toInt() else 0xFFF472B6.toInt()
        val auraColor = ColorUtils.setAlphaComponent(baseColor, 95)

        fun bone(a: Point?, b: Point?) {
            if (a == null || b == null) return
            linePaint.color = auraColor
            linePaint.strokeWidth = 26f
            canvas.drawLine(a.x, a.y, b.x, b.y, linePaint)
            linePaint.color = Color.WHITE
            linePaint.strokeWidth = 9f
            canvas.drawLine(a.x, a.y, b.x, b.y, linePaint)
        }

        // Torso & Limbs
        bone(p.leftShoulder, p.rightShoulder)
        bone(p.leftHip, p.rightHip)
        bone(p.leftShoulder, p.leftHip)
        bone(p.rightShoulder, p.rightHip)
        bone(p.leftShoulder, p.leftElbow)
        bone(p.leftElbow ?: p.leftShoulder, p.leftHand)
        bone(p.rightShoulder, p.rightElbow)
        bone(p.rightElbow ?: p.rightShoulder, p.rightHand)
        bone(p.leftHip, p.leftKnee)
        bone(p.leftKnee ?: p.leftHip, p.leftAnkle)
        bone(p.leftAnkle, p.leftFoot)
        bone(p.rightHip, p.rightKnee)
        bone(p.rightKnee ?: p.rightHip, p.rightAnkle)
        bone(p.rightAnkle, p.rightFoot)

        // Glowing Hologram Head
        val neckX = (p.leftShoulder.x + p.rightShoulder.x) / 2f
        val neckY = (p.leftShoulder.y + p.rightShoulder.y) / 2f
        val headPt = Point(neckX, neckY - p.torsoHeight * 0.34f)
        shapes.circle(canvas, auraColor, headPt, 40f)
        shapes.circle(canvas, baseColor, headPt, 24f)
        ArcadeArt.drawOutlinedText(canvas, "ENCORE P${p.slot + 1}", headPt.x, headPt.y - 46f, 24f, 0xFFFFE066.toInt(), outlineWidth = 3f)

        // Glowing Hand & Foot Strikers
        for (h in listOfNotNull(p.leftHand, p.rightHand)) {
            shapes.circle(canvas, ColorUtils.setAlphaComponent(baseColor, 175), h, 26f)
            shapes.ring(canvas, Color.WHITE, h, 26f, 4f)
        }
        for (f in listOfNotNull(p.leftFoot, p.rightFoot)) {
            shapes.circle(canvas, ColorUtils.setAlphaComponent(0xFFFFE066.toInt(), 175), f, 26f)
            shapes.ring(canvas, baseColor, f, 20f, 5f)
        }
    }

    private fun drawPlaybackBar(canvas: Canvas) {
        val l = 420f
        val r = 1500f
        ArcadeArt.drawGlassPill(canvas, l, 945f, r, 1030f, 26f, 0xE2101A34.toInt(), 0xFFF472B6.toInt(), 3f)
        shapes.bar(canvas, l + 28f, 992f, (r - l) - 56f, logic.playbackProgress, 0xFFF472B6.toInt())
        val cur = (logic.playbackElapsedMs / 1000L).toInt()
        val tot = (logic.totalPlaybackMs / 1000L).toInt()
        ArcadeArt.drawOutlinedText(
            canvas,
            "YOUR CONCERT ENCORE  •  %d:%02d / %d:%02d".format(cur / 60, cur % 60, tot / 60, tot % 60),
            GameSpace.WIDTH / 2f,
            978f,
            24f,
            0xFFF9A8D4.toInt(),
            outlineWidth = 3f,
        )
    }

    private fun drawCompletion(canvas: Canvas) {
        val center = GameSpace.WIDTH / 2f
        ArcadeArt.drawGradientBackdrop(canvas, 0xFF1A1030.toInt(), 0xFF10243E.toInt())
        ArcadeArt.drawGlassPill(canvas, 368f, 44f, 1552f, 772f, 44f, 0xE8131D36.toInt(), 0xFFF472B6.toInt(), 5f)
        ArcadeArt.drawGlassPill(canvas, center - 240f, 74f, center + 240f, 134f, 26f, 0xFF281845.toInt(), kind.accentColor, 3f)
        ArcadeArt.drawOutlinedText(canvas, "BEAT STUDIO", center, 117f, 36f, Color.WHITE, outlineWidth = 4f)
        ArcadeArt.drawOutlinedText(canvas, "TRACK COMPLETE!", center, 245f, 92f, 0xFFF9A8D4.toInt(), outlineWidth = 8f)

        val totalNotes = logic.recordedNotes.size
        val totalSecs = (logic.totalPlaybackMs / 1000L).toInt()
        ArcadeArt.drawOutlinedText(
            canvas,
            "Created $totalNotes notes  •  ${logic.guidedCompleted}/${BeatStudioLogic.GUIDED_SEQUENCE.size} Coach Beats  •  %d:%02d".format(totalSecs / 60, totalSecs % 60),
            center,
            315f,
            34f,
            0xFFDCE8FA.toInt(),
            outlineWidth = 4f,
        )

        val stars = outcomeRecord?.starsEarned ?: if (totalNotes >= 20) 3 else if (totalNotes >= 10) 2 else 1
        for (i in 0 until 3) {
            val sx = center + (i - 1) * 140f
            val sy = if (i == 1) 418f else 434f
            val delay = i * 200L
            val anim = ((completeElapsedMs - delay).coerceAtLeast(0L) / 260f).coerceIn(0f, 1f)
            val earned = i < stars
            val scale = if (earned) 0.7f + 0.35f * sin(anim * PI * 0.5).toFloat() else 0.9f
            val outer = (if (i == 1) 62f else 52f) * scale
            ArcadeArt.drawStar(canvas, sx, sy, outer, outer * 0.45f, if (earned) 0xFFFFD166.toInt() else 0x44364B6B, if (earned) 0xFFFFF7D6.toInt() else 0x88647E9E.toInt(), 4f)
        }
        ArcadeArt.drawOutlinedText(canvas, "Total Foot Kicks: ${logic.kicksBySlot.sum()}", center, 555f, 40f, 0xFF7DD3FC.toInt(), outlineWidth = 4f)

        val count = participants.size
        val cardW = 280f
        val gap = 26f
        val totalW = count * cardW + (count - 1).coerceAtLeast(0) * gap
        val startX = center - totalW / 2f
        for ((index, slot) in participants.withIndex()) {
            val l = startX + index * (cardW + gap)
            val r = l + cardW
            val pColor = Palette.player(slot)
            ArcadeArt.drawGlassPill(canvas, l, 624f, r, 748f, 26f, 0xEE182644.toInt(), pColor, 3f)
            ArcadeArt.drawOutlinedText(canvas, "Player ${slot + 1}", (l + r) / 2f, 672f, 30f, pColor, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(canvas, "${logic.totalNotesBySlot[slot]} notes · ${logic.kicksBySlot[slot]} kicks", (l + r) / 2f, 720f, 28f, Color.WHITE, outlineWidth = 4f)
        }
    }
}
