package com.activekids.game

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import androidx.core.graphics.ColorUtils
import com.activekids.audio.SoundFx
import com.activekids.audio.VoiceCue
import com.activekids.game.motion.CoasterCourse
import com.activekids.game.motion.DawnFlight
import com.activekids.game.motion.HorseJumpCourse
import com.activekids.game.motion.MagicPianoLibrary
import com.activekids.game.motion.MagicPianoGame
import com.activekids.game.motion.BalloonVolleyGame
import com.activekids.game.motion.TrailDashGame
import com.activekids.game.motion.TrailHearts
import com.activekids.game.motion.TrailStart
import com.activekids.game.motion.PenguinParadeLogic
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.GoalSetting
import com.activekids.settings.PianoSpeedLevel
import kotlin.math.ceil
import kotlin.math.sin

internal enum class RoundResult(
    private val enTitle: String,
    private val faTitle: String,
    private val enReason: String,
    private val faReason: String,
) {
    WON("Goal reached!", "به هدف رسیدی!", "You won this round!", "این دور را بردی!"),
    PLACED("Race finished", "پایان مسابقه", "You crossed the finish line!", "از خط پایان گذشتی!"),
    TIME_OUT("Time's up!", "وقت تمام شد!", "Almost there — try again to reach the goal!", "خیلی نزدیک بودی — دوباره تلاش کن تا به هدف برسی!"),
    TOO_MANY_MISTAKES("Out of hearts!", "قلب‌ها تمام شد!", "You reached the mistake limit.", "همه قلب‌ها از دست رفت."),
    PLAYER_LEFT("Round paused out", "دور متوقف شد", "A player stayed out of view too long.", "بازیکن بیش از حد از کادر دوربین خارج بود.");

    val title: String get() = tr(enTitle, faTitle)
    val reason: String get() = tr(enReason, faReason)
}

internal data class RoundGoal(
    val target: Int, val shared: Boolean, val mistakeLimit: Int?, val returnMs: Long?,
    val earliestWinMs: Long, val practiceMs: Long, val heartRecoveryMs: Long,
    val playFullRound: Boolean = true,
    val race: Boolean = false,
)

internal class HeartPool(private val limit: Int) {
    var remaining = limit
        private set
    var protectedUntilMs = 0L
        private set
    private var previousMistakes = 0

    fun advance(mistakes: Int, playedMs: Long, recoveryMs: Long, heartsEnabled: Boolean): Boolean {
        val change = mistakes - previousMistakes
        previousMistakes = mistakes
        if (!heartsEnabled || remaining == 0) return false
        if (change < 0) remaining = (remaining - change).coerceAtMost(limit)
        // Consume every reported hit, even when protected. Only one can cost a heart per update.
        if (change <= 0 || playedMs < protectedUntilMs) return false
        remaining--
        protectedUntilMs = playedMs + recoveryMs
        return true
    }
}

internal class ObjectiveLogic(private val goal: RoundGoal) {
    var points = 0
        private set
    var remainingMistakes = goal.mistakeLimit
        private set
    private val sharedHearts = goal.mistakeLimit?.let(::HeartPool)
    private val playerHearts = LinkedHashMap<Int, HeartPool>()
    private val _eliminatedSlots = LinkedHashSet<Int>()
    val playerRemainingMistakes: Map<Int, Int> get() = playerHearts.mapValues { it.value.remaining }
    /** One audible reaction per frame on the shared TV, even when several players collide. */
    var firstHeartLossSlot: Int? = null
        private set
    val eliminatedSlots: Set<Int> get() = _eliminatedSlots
    var result: RoundResult? = null
        private set
    private var started = false
    private var waitingMs = 0L
    private var playedMs = 0L
    val winSecondsLeft: Long get() = if (goal.playFullRound) 0L else seconds(goal.earliestWinMs - playedMs)
    val practiceSecondsLeft: Long get() = if (goal.mistakeLimit == null) 0 else seconds(goal.practiceMs - playedMs)
    val goalMet get() = !goal.race && points >= goal.target
    val returnSecondsLeft: Long? get() = goal.returnMs?.takeIf { waitingMs > 0L }?.let { seconds(it - waitingMs) }

    /**
     * Players a heart pickup can heal: per-player pools below the limit, or every slot when a shared
     * pool is missing a heart. Eliminated players and full pools are never eligible.
     */
    fun heartRecoveryEligible(slots: Iterable<Int>): Set<Int> {
        val limit = goal.mistakeLimit ?: return emptySet()
        if (playerHearts.isNotEmpty()) return playerHearts.filterValues { it.remaining in 1 until limit }.keys.toSet()
        val shared = sharedHearts ?: return emptySet()
        return if (shared.remaining in 1 until limit) slots.toSet() else emptySet()
    }

    /** Whether a hit can cost a heart right now: hearts are on and the warm-up is over. */
    val heartsAtRisk get() = goal.mistakeLimit != null && playedMs >= goal.practiceMs

    fun recoverySecondsLeft(slot: Int? = null): Long {
        val pool = if (slot == null) sharedHearts else playerHearts[slot]
        return if (pool == null || pool.remaining == 0) 0L else seconds(pool.protectedUntilMs - playedMs)
    }

    /** Returns whether the update cost a heart in any pool. */
    fun advance(summary: GameSummary, dtMs: Long, finishPlace: Int? = null): Boolean {
        firstHeartLossSlot = null
        if (result != null) return false
        val playing = summary.phase == "Playing" || summary.phase == "Finished"
        if (playing) {
            started = true
            playedMs += dtMs
        }
        val returnLimit = goal.returnMs
        waitingMs = if (returnLimit != null && started && summary.phase == "Waiting for player") {
            (waitingMs + dtMs).coerceAtMost(returnLimit)
        } else 0L
        points = summary.objective ?: if (goal.shared) summary.scores.sum() else summary.scores.maxOrNull() ?: 0
        val heartsEnabled = playing && playedMs >= goal.practiceMs
        var heartLost = false
        if (goal.mistakeLimit != null && summary.playerMistakes.isNotEmpty()) {
            for ((slot, count) in summary.playerMistakes) {
                val pool = playerHearts.getOrPut(slot) { HeartPool(goal.mistakeLimit) }
                if (pool.advance(count, playedMs, goal.heartRecoveryMs, heartsEnabled)) {
                    if (!heartLost) firstHeartLossSlot = slot
                    heartLost = true
                }
                if (pool.remaining == 0) _eliminatedSlots += slot
            }
            remainingMistakes = summary.playerMistakes.keys.maxOf { playerHearts.getValue(it).remaining }
        } else if (sharedHearts != null && playerHearts.isEmpty()) {
            heartLost = sharedHearts.advance(summary.mistakes, playedMs, goal.heartRecoveryMs, heartsEnabled)
            remainingMistakes = sharedHearts.remaining
        }
        val canWinEarly = !goal.playFullRound && winSecondsLeft == 0L
        result = when {
            remainingMistakes == 0 -> RoundResult.TOO_MANY_MISTAKES
            goalMet && (canWinEarly || summary.secondsLeft == 0) -> RoundResult.WON
            returnLimit != null && waitingMs >= returnLimit -> RoundResult.PLAYER_LEFT
            goal.race -> when (finishPlace) {
                null -> null
                1 -> RoundResult.WON
                else -> RoundResult.PLACED
            }
            summary.secondsLeft == 0 -> RoundResult.TIME_OUT
            else -> null
        }
        return heartLost
    }

    private fun seconds(ms: Long) = (ms.coerceAtLeast(0) + 999L) / 1000L
}

internal fun GameKind.roundGoal(settings: AppSettings, playableMs: Long = settings.roundSeconds * 1000L): RoundGoal {
    val diff = settings.difficultyFor(this)
    val tuned = if (this == GameKind.PEARL_QUEST) settings.pearlRound() else settings.effectiveFor(this)
    val duration = if (this == GameKind.PEARL_QUEST) minOf(playableMs, tuned.roundSeconds * 1000L) else playableMs
    fun ms(seconds: Float) = (seconds * 1000).toLong()
    fun opportunities(first: Long, gap: Long) = if (first > duration) 1 else (1 + (duration - first) / gap).toInt()
    val limit = when (this) {
        GameKind.BUBBLE_POP -> ((tuned.roundSeconds - tuned.bubbleRiseSeconds / 2) * tuned.bubblesPerSecond).toInt()
        GameKind.TRAIL_DASH -> opportunities(ms(tuned.runnerApproachSeconds), ms(tuned.runnerSpacingSeconds + tuned.runnerCrossTrackExtraSeconds))
        GameKind.HORSE_JUMP -> (HorseJumpCourse.forRide(duration).size * 3).coerceAtLeast(1)
        GameKind.COASTER_RUSH -> CoasterCourse.count(duration).toInt() * 3
        GameKind.FRUIT_NINJA -> opportunities(900L, 820L) * 4
        GameKind.SOCCER_GOALIE -> opportunities(1_800L, 1_450L) * 4
        GameKind.FLOOR_IS_LAVA -> opportunities(4_000L, 4_000L) * 4
        GameKind.BALLOON_VOLLEY -> opportunities(1_000L, 800L) * 4
        GameKind.ANIMAL_SAFARI -> opportunities(700L, 2_500L) * 4
        GameKind.FREEZE_DANCE -> (duration / ms(tuned.danceSeconds + tuned.freezeSeconds)).toInt()
        GameKind.PENGUIN_PARADE -> {
            val travel = ms(tuned.penguinTravelSeconds)
            opportunities(travel, PenguinParadeLogic.rowSpacingMs(travel, tuned.penguinSteerSpeed))
        }
        GameKind.PEARL_QUEST -> com.activekids.game.motion.PearlQuest.capacity(tuned, duration)
        GameKind.DAWNWING -> DawnFlight.capacity(duration, tuned.mechanics.dawn)
        GameKind.METEOR_SHIELD -> opportunities(ms(tuned.meteorTravelSeconds), ms(tuned.meteorSpacingSeconds))
        GameKind.ZOMBIE_STREET -> {
            val interval = ms(tuned.zombieIntervalSeconds)
            val group = tuned.zombieWaveSize
            val opening = minOf(group, 4)
            val recovery = 3 * ms(tuned.zombiePulseSeconds) + ms(tuned.zombieBreakSeconds)
            val openingEnd = (opening - 1) * interval + recovery
            if (duration < openingEnd) {
                minOf(opening.toLong(), maxOf(0L, duration - ms(tuned.zombiePulseSeconds)) / interval + 1).toInt()
            } else {
                val remaining = duration - openingEnd
                val spacing = interval / 3
                val cycle = (group - 1) * spacing + recovery
                (opening + (remaining / cycle) * group + minOf(group.toLong(), (remaining % cycle) / spacing + 1)).toInt()
            }
        }
        GameKind.DUCK_POND -> opportunities(ms(tuned.duckHoldSeconds), ms(tuned.duckFlightSeconds))
        GameKind.MAGIC_PIANO -> MagicPianoLibrary.estimatedTilesIn(tuned.pianoSong, tuned.pianoSpeedLevel, duration).coerceAtLeast(1)
        GameKind.TAEKWONDO_DOJO, GameKind.RETRO_SONIC -> Int.MAX_VALUE
    }
    val durationFraction = duration.toDouble() / (tuned.roundSeconds * 1000L)
    val speedGoalScale = if (this == GameKind.MAGIC_PIANO) {
        when (tuned.pianoSpeedLevel) {
            PianoSpeedLevel.EASY -> 0.65f
            PianoSpeedLevel.NORMAL -> 0.85f
            PianoSpeedLevel.HARD -> 1.0f
            PianoSpeedLevel.EXPERT -> 1.2f
            PianoSpeedLevel.MASTER -> 1.4f
        }
    } else 1f
    val scaledTarget = ceil(GoalSetting.valueOf(name).target(tuned) * diff.goalMultiplier * speedGoalScale * durationFraction).toInt().coerceAtLeast(1)
    return RoundGoal(
        target = minOf(scaledTarget, limit.coerceAtLeast(1)),
        shared = this == GameKind.PEARL_QUEST || this == GameKind.DAWNWING || this == GameKind.METEOR_SHIELD || this == GameKind.SOCCER_GOALIE || this == GameKind.MAGIC_PIANO,
        mistakeLimit = when (this) {
            GameKind.MAGIC_PIANO -> (tuned.mistakeLimit + when (tuned.pianoSpeedLevel) {
                PianoSpeedLevel.EASY -> 4
                PianoSpeedLevel.NORMAL -> 2
                PianoSpeedLevel.HARD -> 0
                PianoSpeedLevel.EXPERT -> -2
                PianoSpeedLevel.MASTER -> -3
            }).coerceIn(3, 15)
            GameKind.TRAIL_DASH, GameKind.HORSE_JUMP,
            GameKind.COASTER_RUSH,
            GameKind.FRUIT_NINJA, GameKind.SOCCER_GOALIE, GameKind.FLOOR_IS_LAVA, GameKind.BALLOON_VOLLEY,
            GameKind.PENGUIN_PARADE, GameKind.METEOR_SHIELD, GameKind.DAWNWING -> tuned.mistakeLimit
            GameKind.PEARL_QUEST, GameKind.DUCK_POND, GameKind.ZOMBIE_STREET -> tuned.mistakeLimit
            else -> null
        },
        returnMs = (tuned.playerReturnSeconds * 1000L).takeIf {
            (!tuned.pauseWhenPlayerLeaves && this != GameKind.ZOMBIE_STREET) ||
                (this == GameKind.ZOMBIE_STREET && tuned.zombieTrackingTimeoutEnabled)
        },
        earliestWinMs = if (tuned.playFullRound) duration else minOf(tuned.minimumWinSeconds * 1000L, duration),
        practiceMs = if (this in POV_NO_PRACTICE_GAMES) 0L else minOf(tuned.hazardPracticeSeconds * 1000L, duration / 2),
        heartRecoveryMs = tuned.heartRecoveryMs,
        playFullRound = tuned.playFullRound,
    )
}

private val POV_NO_PRACTICE_GAMES = setOf(
    GameKind.HORSE_JUMP,
    GameKind.COASTER_RUSH,
    GameKind.FRUIT_NINJA,
    GameKind.SOCCER_GOALIE,
    GameKind.FLOOR_IS_LAVA,
    GameKind.BALLOON_VOLLEY,
    GameKind.MAGIC_PIANO,
)

internal class ObjectiveGame(
    val innerGame: Game,
    settings: AppSettings,
    private val sound: SoundFx,
    private val progressRepo: GameProgressRepository? = null,
    playableMs: Long = settings.roundSeconds * 1000L,
    private val levelTitle: String? = null,
) : Game {
    override val kind get() = innerGame.kind
    private val trail = (innerGame as? TrailDashGame)?.takeIf { it.stage != null }
    private val goal = kind.roundGoal(settings, playableMs).let {
        when {
            trail != null -> it.copy(race = true)
            innerGame is MagicPianoGame -> it.copy(target = innerGame.noteTarget(it.target))
            else -> it
        }
    }
    private val objective = ObjectiveLogic(goal)
    init {
        if (progressRepo != null) trail?.loadPace(progressRepo)
    }
    internal val eliminatedSlots: Set<Int> get() = objective.eliminatedSlots
    internal val won get() = objective.result == RoundResult.WON
    override val roundFinished get() = objective.result != null
    override val firstPersonRideActive get() = !roundFinished && innerGame.firstPersonRideActive
    /** Where Trail Dash goes on after this round: the next act, the checkpoint, or the same act again. */
    val nextTrailStart: TrailStart?
        get() = when {
            trail == null || !roundFinished -> null
            won || objective.result == RoundResult.PLACED -> trail.stage?.nextInWorld?.let { TrailStart(it) }
            else -> trail.again
        }
    private var checkpointSaved = false
    override val musicActive get() = !roundFinished && innerGame.musicActive
    override val holdMusic get() = innerGame.holdMusic
    override val currentMusic get() = if (roundFinished) null else innerGame.currentMusic
    override val currentMusicPlaylist get() = if (roundFinished) emptyList() else innerGame.currentMusicPlaylist
    private var current = innerGame.summary()
    private var maxStreak = 0
    private var outcomeRecord: RoundOutcomeRecord? = null
    private val participants = sortedSetOf<Int>()
    private var resultElapsedMs = 0L
    private var celebratedGoal = false
    private var goalBannerMs = 0L
    private var eliminatedBannerMs = 0L
    private var eliminatedBannerText: String? = null
    private val celebrationFx = GameEffects()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD }
    private val rect = RectF()

    override fun release() {
        innerGame.release()
    }

    override fun animateResults(dtMs: Long) {
        resultElapsedMs += dtMs
        celebrationFx.update(dtMs)
    }

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        if (roundFinished) return
        players.forEach { if (it.slot in current.scores.indices) participants.add(it.slot) }
        celebrationFx.update(dtMs)
        goalBannerMs = (goalBannerMs - dtMs).coerceAtLeast(0L)
        eliminatedBannerMs = (eliminatedBannerMs - dtMs).coerceAtLeast(0L)
        val prevEliminated = objective.eliminatedSlots.toSet()
        (innerGame as? HeartRecoveryGame)?.let {
            it.updateHeartEligibility(objective.heartRecoveryEligible(current.scores.indices))
            it.updateHeartsAtRisk(objective.heartsAtRisk)
        }
        innerGame.update(dtMs, players, transform, settings)
        current = innerGame.summary()
        maxStreak = maxOf(maxStreak, current.streak)
        val heartLost = objective.advance(current, dtMs, trail?.finishPlace)
        (innerGame as? EliminationAwareGame)?.setEliminatedPlayers(objective.eliminatedSlots)
        (innerGame as? TrailDashGame)?.showHearts(objective.playerRemainingMistakes)
        val newlyEliminated = objective.eliminatedSlots - prevEliminated
        val result = objective.result
        if (result != null) {
            sound.stopRound()
            innerGame.release()
            val won = result == RoundResult.WON
            outcomeRecord = when {
                trail != null -> progressRepo?.recordRound(kind, current.scores.maxOrNull() ?: 0, goal.target, won, maxStreak, trailStars)
                innerGame is MagicPianoGame -> progressRepo?.recordRound(kind, current.scores.sum(), goal.target, won, maxStreak,
                    earned = StarRating.compute(objective.points, goal.target, won))
                else -> progressRepo?.recordRound(kind, objective.points, goal.target, won, maxStreak)
            }
            trail?.savePace()
            trail?.stage?.let { stage ->
                if (won || result == RoundResult.PLACED) progressRepo?.finishTrailStage(stage, trailStars) else trail.again?.let { progressRepo?.saveTrailStart(it) }
            }
            if (won) {
                celebrationFx.confettiShower(GameSpace.WIDTH, 55)
                if (settings.soundOn) {
                    sound.play(when {
                        trail?.isFlight == true -> SoundFx.Sfx.JET_WIN
                        (outcomeRecord?.starsEarned ?: 1) >= 2 -> SoundFx.Sfx.STAR_AWARD
                        else -> SoundFx.Sfx.FINISH
                    })
                }
                if (trail?.winner?.computer == null) sound.speak(VoiceCue.VICTORY, interrupt = true)
            } else if (result == RoundResult.PLACED) {
                if (settings.soundOn) sound.play(SoundFx.Sfx.FINISH)
            } else {
                if (settings.soundOn) sound.play(if (trail?.isFlight == true) SoundFx.Sfx.JET_LOSS else SoundFx.Sfx.LOSS)
                if (result == RoundResult.TIME_OUT) sound.speak(VoiceCue.TIMES_UP, interrupt = true)
            }
        } else {
            // Kept at once, so leaving the game after a checkpoint loses nothing.
            if (!checkpointSaved) trail?.again?.takeIf { it.checkpoint }?.let {
                checkpointSaved = true
                progressRepo?.saveTrailStart(it)
            }
            if (objective.goalMet && !celebratedGoal) {
                celebratedGoal = true
                goalBannerMs = 2_400L
                if (!firstPersonRideActive) celebrationFx.confettiShower(GameSpace.WIDTH, 32)
                if (settings.soundOn && trail?.isFlight != true) sound.play(SoundFx.Sfx.STAR_AWARD)
                sound.speak(VoiceCue.GOAL_REACHED, minGapMs = 2_000L)
            }
            if (newlyEliminated.isNotEmpty()) {
                val who = newlyEliminated.sorted().joinToString(tr(" & ", " و ")) { AppLocale.playerTag(it) }
                eliminatedBannerText = tr("💔 $who OUT OF HEARTS!  KEEP GOING!", "💔 قلب‌های $who تمام شد!  ادامه بده!")
                eliminatedBannerMs = 2_600L
                if (settings.soundOn) sound.play(SoundFx.Sfx.LOSS)
            } else if (heartLost && settings.soundOn && trail == null && kind != GameKind.FRUIT_NINJA && kind != GameKind.DAWNWING && kind != GameKind.PEARL_QUEST) {
                // Trail Dash, Dawnwing and Fruit Punch already play the impact at contact.
                sound.play(SoundFx.Sfx.HIT)
            }
        }
        // Do this after stopRound so that the last heart is audible too.
        if (settings.soundOn && innerGame is TrailDashGame) {
            objective.firstHeartLossSlot?.let(innerGame::reactToHeartLoss)
        }
    }

    /** A completed race always opens the next act. Only first place counts as a win. */
    private val trailStars get() = when (trail?.finishPlace) {
        null -> 0
        1 -> 3
        2 -> 2
        else -> 1
    }

    private val threeStarTarget = maxOf(goal.target + 2, ceil(goal.target * 1.85).toInt())

    private val progressLabel: String
        get() = when {
            trail != null -> trail.raceStatus
            innerGame is MagicPianoGame && !objective.goalMet -> tr("Notes  ${objective.points} / ${goal.target}",
                "نت  ${AppLocale.num(objective.points)} / ${AppLocale.num(goal.target)}")
            objective.goalMet && objective.result == null && !goal.playFullRound && objective.winSecondsLeft > 0 ->
                tr("Goal met · ${objective.winSecondsLeft}s", "هدف تکمیل · ${AppLocale.num(objective.winSecondsLeft)} ث")
            objective.goalMet && objective.result == null && StarRating.compute(objective.points, goal.target, true) >= 3 ->
                tr("3★ MAX!  ${objective.points}", "۳★ کامل!  ${AppLocale.num(objective.points)}")
            objective.goalMet && objective.result == null ->
                "3★: ${objective.points} / $threeStarTarget"
            else ->
                "${if (goal.shared) tr("Team", "تیم") else tr("Goal", "هدف")}: ${objective.points} / ${goal.target}"
        }

    private val livesSummaryText: String?
        get() = objective.remainingMistakes?.let {
            val entries = activeHeartEntries
            when {
                objective.practiceSecondsLeft > 0 && objective.result == null ->
                    tr("Practice: ${objective.practiceSecondsLeft}s", "تمرین: ${AppLocale.num(objective.practiceSecondsLeft)} ث")
                entries.size >= 2 -> entries.joinToString("  ·  ") { (slot, rem) ->
                    val tag = AppLocale.playerTag(slot)
                    if (rem == 0) tr("$tag: OUT", "$tag: حذف") else "$tag: $rem♥${recoveryText(slot)}"
                }
                else -> tr("Hearts left: $it${recoveryText(entries.singleOrNull()?.key)}", "قلب‌ها: ${AppLocale.num(it)}${recoveryText(entries.singleOrNull()?.key)}")
            }
        }

    private val activeHeartEntries
        get() = objective.playerRemainingMistakes.entries
            .filter { it.key in current.playerMistakes || it.key in objective.eliminatedSlots }
            .sortedBy { it.key }

    private fun recoveryText(slot: Int?): String {
        val remaining = objective.recoverySecondsLeft(slot)
        return if (remaining > 0) tr(" · Safe ${remaining}s", " · ایمن ${AppLocale.num(remaining)}ث") else ""
    }

    override fun summary() = current.copy(
        phase = if (trail != null && roundFinished) trail.raceHeadline ?: objective.result!!.title else objective.result?.title ?: current.phase,
        secondsLeft = if (objective.result == null) current.secondsLeft else 0,
        goal = listOfNotNull(progressLabel, livesSummaryText, returnPrompt).joinToString("  •  "),
    )

    override fun draw(canvas: Canvas) {
        val result = objective.result
        if (result == null) {
            innerGame.draw(canvas)
            celebrationFx.draw(canvas)
            val split = (innerGame as? TrailDashGame)?.split == true
            if (firstPersonRideActive && innerGame is TrailDashGame) {
                if (!innerGame.isBoarding) innerGame.drawRaceStatus(canvas, objective, goal.mistakeLimit)
            } else if (firstPersonRideActive) {
                val status = listOfNotNull(progressLabel, livesSummaryText).joinToString("    ·    ")
                ArcadeArt.drawOutlinedText(canvas, status, GameSpace.WIDTH - 44f, 64f, 30f, Color.WHITE, Paint.Align.RIGHT)
            } else if (kind == GameKind.BALLOON_VOLLEY) {
                val volley = innerGame as? BalloonVolleyGame
                val progress = if (volley != null) {
                    val count = AppLocale.num(volley.sharedReturns % volley.returnsPerPoint)
                    val interval = AppLocale.num(volley.returnsPerPoint)
                    tr("Team  $progressLabel   ·   Returns $count / $interval",
                        "تیم  $progressLabel   ·   برگشت $count / $interval")
                } else progressLabel
                ArcadeArt.drawOutlinedText(canvas, progress, 44f, 1048f, 29f, Color.WHITE, Paint.Align.LEFT)
                livesSummaryText?.let { lives ->
                    ArcadeArt.drawOutlinedText(canvas, lives, GameSpace.WIDTH - 44f, 1048f, 30f, Color.WHITE, Paint.Align.RIGHT)
                }
            } else {
                drawLiveGoalPill(canvas)
                drawGoalMetToast(canvas)
                if ((kind == GameKind.DAWNWING || kind == GameKind.PEARL_QUEST) && goal.mistakeLimit != null) {
                    TrailHearts.draw(canvas, 1896f, 62f, true, checkNotNull(objective.remainingMistakes),
                        goal.mistakeLimit, objective.practiceSecondsLeft, objective.recoverySecondsLeft())
                } else drawLiveRightPill(canvas)
            }
            if (!split) drawPlayerEliminatedToast(canvas)
            returnPrompt?.let {
                ArcadeArt.drawGlassPill(canvas, 560f, 755f, 1360f, 845f, 32f, 0xEC1A142E.toInt(), 0xFFFFB86C.toInt(), 4f)
                ArcadeArt.drawOutlinedText(canvas, it, GameSpace.WIDTH / 2f, 818f, 52f, 0xFFFFE082.toInt())
            }
            return
        }
        drawResultsScreen(canvas, result)
    }

    private fun drawPlayerEliminatedToast(canvas: Canvas) {
        if (eliminatedBannerMs <= 0L) return
        val msg = eliminatedBannerText ?: return
        val alpha = ((eliminatedBannerMs / 500f).coerceIn(0f, 1f) * 255f).toInt()
        val cx = GameSpace.WIDTH / 2f
        ArcadeArt.drawGlassPill(
            canvas,
            cx - 320f,
            246f,
            cx + 320f,
            302f,
            24f,
            ColorUtils.setAlphaComponent(0xFF33111E.toInt(), (alpha * 228) / 255),
            ColorUtils.setAlphaComponent(0xFFFB7185.toInt(), alpha),
            3f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            msg,
            cx,
            283f,
            27f,
            ColorUtils.setAlphaComponent(0xFFFFE4E6.toInt(), alpha),
            outlineWidth = 4f,
        )
    }

    private fun drawGoalMetToast(canvas: Canvas) {
        if (goalBannerMs <= 0L) return
        val alpha = ((goalBannerMs / 500f).coerceIn(0f, 1f) * 255f).toInt()
        ArcadeArt.drawGlassPill(
            canvas,
            24f,
            114f,
            560f,
            160f,
            20f,
            ColorUtils.setAlphaComponent(0xFF0E2B1E.toInt(), (alpha * 224) / 255),
            ColorUtils.setAlphaComponent(0xFF4ADE80.toInt(), alpha),
            2.5f,
        )
        ArcadeArt.drawOutlinedText(
            canvas,
            tr("★ GOAL REACHED! ★", "★ به هدف رسیدی! ★"),
            292f,
            146f,
            25f,
            ColorUtils.setAlphaComponent(0xFFFFF3B0.toInt(), alpha),
            outlineWidth = 3.5f,
        )
    }

    private fun drawLiveGoalPill(canvas: Canvas) {
        val left = 24f
        val top = 18f
        val right = 560f
        val bottom = 106f
        val accent = if (objective.goalMet) 0xFF4ADE80.toInt() else kind.accentColor
        ArcadeArt.drawGlassPill(canvas, left, top, right, bottom, 28f, 0xD8111D32.toInt(), accent, 3f)

        val starCount = StarRating.compute(objective.points, goal.target, objective.goalMet)
        val barLeft = left + 22f
        val barRight = right - 22f
        val barTop = top + 64f
        val barBottom = bottom - 14f
        val fillFrac = (objective.points.toFloat() / threeStarTarget.coerceAtLeast(1)).coerceIn(0f, 1f)

        fillPaint.color = 0xAA0A1120.toInt()
        rect.set(barLeft, barTop, barRight, barBottom)
        canvas.drawRoundRect(rect, 10f, 10f, fillPaint)

        if (fillFrac > 0f) {
            fillPaint.color = accent
            rect.set(barLeft, barTop, barLeft + (barRight - barLeft) * fillFrac, barBottom)
            canvas.drawRoundRect(rect, 10f, 10f, fillPaint)
        }

        // Goal tier marker at 1 star
        val oneStarX = barLeft + (barRight - barLeft) * (goal.target.toFloat() / threeStarTarget).coerceIn(0.15f, 0.9f)
        fillPaint.color = 0xCCFFFFFF.toInt()
        canvas.drawRect(oneStarX - 2f, barTop - 3f, oneStarX + 2f, barBottom + 3f, fillPaint)

        ArcadeArt.drawOutlinedText(canvas, progressLabel, left + 24f, top + 50f, 34f, Color.WHITE, Paint.Align.LEFT, outlineWidth = 4f)
        for (i in 0 until 3) {
            val sx = right - 118f + i * 38f
            val sy = top + 36f
            val lit = i < starCount
            ArcadeArt.drawStar(
                canvas, sx, sy, 15f, 7f,
                fillColor = if (lit) 0xFFFFD166.toInt() else 0x55334866,
                strokeColor = if (lit) 0xFFFFF3C4.toInt() else 0x88647D9E.toInt(),
                strokeWidth = 2f,
            )
        }
    }

    private fun drawLiveRightPill(canvas: Canvas) {
        val left = 1360f
        val top = 18f
        val right = 1896f
        val bottom = 106f
        val remaining = objective.remainingMistakes
        if (remaining != null) {
            val entries = activeHeartEntries
            val practice = objective.practiceSecondsLeft
            if (practice > 0) {
                ArcadeArt.drawGlassPill(canvas, left, top, right, bottom, 28f, 0xD812273A.toInt(), 0xFF38BDF8.toInt(), 3f)
                ArcadeArt.drawShield(canvas, left + 46f, (top + bottom) / 2f, 24f, 0xFF38BDF8.toInt(), Color.WHITE)
                ArcadeArt.drawOutlinedText(
                    canvas,
                    tr("WARM-UP  ${practice}s", "گرم‌کردن  ${AppLocale.num(practice)} ث"),
                    left + 86f, top + 64f, 36f, 0xFFBAE6FD.toInt(), Paint.Align.LEFT, outlineWidth = 4f,
                )
            } else if (entries.size >= 2) {
                val limit = goal.mistakeLimit ?: remaining
                val gap = 10f
                val cardW = ((right - left) - gap * (entries.size - 1)) / entries.size
                entries.forEachIndexed { idx, (slot, rem) ->
                    val cl = left + idx * (cardW + gap)
                    val cr = cl + cardW
                    val pColor = trail?.playerColor(slot) ?: Palette.player(slot)
                    val out = rem == 0
                    val bg = if (out) 0xCC1B1520.toInt() else 0xD81A1428.toInt()
                    val border = when {
                        out -> 0xFF64748B.toInt()
                        rem <= 1 -> 0xFFFB7185.toInt()
                        else -> pColor
                    }
                    ArcadeArt.drawGlassPill(canvas, cl, top, cr, bottom, 24f, bg, border, 3f)
                    val titleCol = if (out) ColorUtils.setAlphaComponent(pColor, 140) else pColor
                    ArcadeArt.drawOutlinedText(canvas, AppLocale.playerTag(slot), cl + 16f, top + 36f, 25f, titleCol, Paint.Align.LEFT, outlineWidth = 3f)
                    val remLabel = if (out) tr("OUT", "حذف") else "$rem ♥"
                    val remColor = if (out) 0xFFFB7185.toInt() else Color.WHITE
                    ArcadeArt.drawOutlinedText(canvas, remLabel, cr - 16f, top + 36f, 25f, remColor, Paint.Align.RIGHT, outlineWidth = 3f)
                    val recovery = objective.recoverySecondsLeft(slot)
                    if (recovery > 0) {
                        ArcadeArt.drawOutlinedText(canvas, tr("SAFE ${recovery}s", "ایمن ${AppLocale.num(recovery)}ث"), (cl + cr) / 2f, top + 72f, 24f, 0xFFBAE6FD.toInt(), outlineWidth = 3f)
                        return@forEachIndexed
                    }
                    val maxIcons = limit.coerceAtMost(5)
                    val shownHearts = if (out) 0 else if (limit <= 5) rem else ceil((rem.toFloat() / limit) * maxIcons).toInt().coerceIn(1, maxIcons)
                    val iconStep = ((cardW - 36f) / maxIcons.coerceAtLeast(1)).coerceAtMost(32f)
                    val iconsWidth = (maxIcons - 1) * iconStep
                    val startHx = (cl + cr - iconsWidth) * 0.5f
                    for (i in 0 until maxIcons) {
                        val hx = startHx + i * iconStep
                        val alive = i < shownHearts
                        ArcadeArt.drawHeart(
                            canvas, hx, top + 72f, 11.5f,
                            if (alive) 0xFFFF5C8A.toInt() else 0x444B5563,
                            if (alive) 0xFFFFD6E3.toInt() else 0x666B7280,
                        )
                    }
                }
            } else {
                val border = if (remaining <= 2) 0xFFFB7185.toInt() else 0xFFF472B6.toInt()
                ArcadeArt.drawGlassPill(canvas, left, top, right, bottom, 28f, 0xD8221329.toInt(), border, 3f)
                val limit = goal.mistakeLimit ?: remaining
                val maxIcons = limit.coerceAtMost(5)
                val shownHearts = if (limit <= 5) remaining else ((remaining.toFloat() / limit) * maxIcons).toInt().coerceIn(0, maxIcons)
                for (i in 0 until maxIcons) {
                    val hx = left + 44f + i * 44f
                    val alive = i < shownHearts
                    ArcadeArt.drawHeart(
                        canvas, hx, (top + bottom) / 2f, 18f,
                        if (alive) 0xFFFF5C8A.toInt() else 0x444B5563,
                        if (alive) 0xFFFFD6E3.toInt() else 0x666B7280,
                    )
                }
                val recovery = objective.recoverySecondsLeft(entries.singleOrNull()?.key)
                val heartLabelY = if (recovery > 0) top + 39f else top + 64f
                ArcadeArt.drawOutlinedText(canvas, tr("$remaining left", "${AppLocale.num(remaining)} قلب"), right - 24f, heartLabelY, 36f, Color.WHITE, Paint.Align.RIGHT, outlineWidth = 4f)
                if (recovery > 0) {
                    ArcadeArt.drawOutlinedText(canvas, tr("SAFE ${recovery}s", "ایمن ${AppLocale.num(recovery)}ث"), right - 24f, top + 72f, 24f, 0xFFBAE6FD.toInt(), Paint.Align.RIGHT, outlineWidth = 3f)
                }
            }
            return
        }

        if (current.streak >= 2) {
            val hotColor = if (current.streak >= 5) 0xFFFF9F43.toInt() else 0xFFFACC15.toInt()
            ArcadeArt.drawGlassPill(canvas, left, top, right, bottom, 28f, 0xD8291B0E.toInt(), hotColor, 3f)
            ArcadeArt.drawStar(canvas, left + 46f, (top + bottom) / 2f, 18f, 8f, hotColor, Color.WHITE, 2f)
            ArcadeArt.drawOutlinedText(canvas, tr("STREAK  ×${current.streak}", "پیاپی  ×${AppLocale.num(current.streak)}"), left + 84f, top + 64f, 38f, hotColor, Paint.Align.LEFT, outlineWidth = 4f)
        } else if (current.statusBadge != null) {
            ArcadeArt.drawGlassPill(canvas, left, top, right, bottom, 28f, 0xD8111D32.toInt(), kind.secondaryColor, 3f)
            ArcadeArt.drawOutlinedText(canvas, current.statusBadge!!, (left + right) / 2f, top + 64f, 34f, Color.WHITE, Paint.Align.CENTER, outlineWidth = 4f)
        }
    }

    private fun drawResultsScreen(canvas: Canvas, result: RoundResult) {
        val center = GameSpace.WIDTH / 2f
        val won = result == RoundResult.WON
        ArcadeArt.drawGradientBackdrop(
            canvas,
            if (won) 0xFF0E1D3B.toInt() else 0xFF1F1630.toInt(),
            if (won) 0xFF1B3A5C.toInt() else 0xFF2D1E3E.toInt(),
        )
        celebrationFx.draw(canvas)

        // Main results showcase card sized cleanly between side preview cards (x=38..330, 1590..1882) and dock (y>=805)
        val borderColor = if (won) 0xFF6EE7B7.toInt() else 0xFFFBBF24.toInt()
        ArcadeArt.drawGlassPill(canvas, 368f, 44f, 1552f, 772f, 44f, 0xE8132038.toInt(), borderColor, 5f)

        // Category & game badge
        ArcadeArt.drawGlassPill(canvas, center - 360f, 74f, center + 360f, 134f, 26f, 0xFF1E3256.toInt(), kind.accentColor, 3f)
        ArcadeArt.drawOutlinedText(canvas, levelTitle ?: kind.title.uppercase(), center, 117f, 36f, Color.WHITE, outlineWidth = 4f)

        // Big celebratory banner
        val race = trail
        val headline = race?.raceHeadline ?: when {
            !won -> result.title.uppercase()
            innerGame is BalloonVolleyGame -> tr("TEAM GOAL!", "هدف تیم کامل شد!")
            else -> tr("VICTORY!", "پیروزی!")
        }
        val headlineColor = if (race?.winner?.computer != null) 0xFFFFD166.toInt() else if (won) 0xFF7BF1A8.toInt() else 0xFFFFCA80.toInt()
        val headlineSize = if (headline.length > 12) 92f else 110f
        ArcadeArt.drawOutlinedText(canvas, headline, center, 245f, headlineSize, headlineColor, outlineWidth = 9f)
        val next = nextTrailStart
        val reason = when {
            race != null && race.finishPlace != null -> listOfNotNull(
                race.raceStatus, next?.let { tr("Next · ${it.stage.title}", "بعدی · ${it.stage.title}") }
            ).joinToString("  ·  ")
            race != null && next?.checkpoint == true -> tr("Retry from the checkpoint", "دوباره از ایستگاه میانی شروع کن")
            race != null -> race.stage?.title.orEmpty()
            result == RoundResult.PLAYER_LEFT || won -> result.reason
            innerGame is com.activekids.game.motion.TimedMotionGame -> innerGame.countdownCaption
            kind == GameKind.BUBBLE_POP -> tr("Pop a rainbow bubble to double your points.", "حباب رنگین‌کمانی را بترکان تا امتیازت دو برابر شود.")
            else -> result.reason
        }
        ArcadeArt.drawOutlinedText(canvas, reason, center, 308f, 38f, 0xFFDCE8FA.toInt(), outlineWidth = 4f)

        if (race != null) {
            if (race.standings.isNotEmpty()) race.drawFinish(canvas)
            return
        }

        // 3 Star Medals
        val starsEarned = outcomeRecord?.starsEarned ?: StarRating.compute(objective.points, goal.target, won)
        for (i in 0 until 3) {
            val sx = center + (i - 1) * 140f
            val sy = if (i == 1) 412f else 428f
            val delayMs = i * 220L
            val anim = ((resultElapsedMs - delayMs).coerceAtLeast(0L) / 260f).coerceIn(0f, 1f)
            val earned = i < starsEarned
            val scale = if (earned) 0.7f + 0.35f * sin(anim * Math.PI * 0.5).toFloat() else 0.9f
            val outer = (if (i == 1) 62f else 52f) * scale
            ArcadeArt.drawStar(
                canvas, sx, sy, outer, outer * 0.45f,
                fillColor = if (earned) 0xFFFFD166.toInt() else 0x44364B6B,
                strokeColor = if (earned) 0xFFFFF7D6.toInt() else 0x88647E9E.toInt(),
                strokeWidth = 4f,
            )
        }

        // Score + Goal + New High Score Ribbon
        val volley = innerGame as? BalloonVolleyGame
        val scoreLine = if (innerGame is MagicPianoGame) {
            val count = AppLocale.num(objective.points)
            val needed = AppLocale.num(goal.target)
            val total = AppLocale.num(current.scores.sum())
            tr("Notes  $count / $needed   ·   $total pts", "نت  $count / $needed   ·   $total امتیاز")
        } else if (volley != null) {
            val returns = AppLocale.num(volley.sharedReturns)
            val earned = AppLocale.num(objective.points)
            val needed = AppLocale.num(goal.target)
            tr("Goal  $earned / $needed   ·   $returns returns", "هدف  $earned / $needed   ·   $returns برگشت")
        } else tr(
            "${if (goal.shared) "Team Score" else "Best Score"}: ${objective.points}   •   Goal: ${goal.target}",
            "${if (goal.shared) "امتیاز تیم" else "بهترین امتیاز"}: ${AppLocale.num(objective.points)}   •   هدف: ${AppLocale.num(goal.target)}",
        )
        ArcadeArt.drawOutlinedText(canvas, scoreLine, center, 535f, 44f, Color.WHITE, outlineWidth = 5f)

        if (outcomeRecord?.isNewBest == true) {
            ArcadeArt.drawGlassPill(canvas, center - 245f, 558f, center + 245f, 610f, 24f, 0xFF4B3000.toInt(), 0xFFFFD166.toInt(), 3f)
            ArcadeArt.drawOutlinedText(canvas, tr("★ NEW HIGH SCORE! ★", "★ رکورد جدید! ★"), center, 597f, 33f, 0xFFFFE066.toInt(), outlineWidth = 4f)
        } else if (maxStreak >= 3) {
            ArcadeArt.drawOutlinedText(canvas, tr("Best Streak: ×$maxStreak", "بهترین پیاپی: ×${AppLocale.num(maxStreak)}"), center, 595f, 34f, 0xFF93C5FD.toInt(), outlineWidth = 4f)
        }


        // Player podium chips
        val scores = current.scores
        val bestScore = participants.maxOfOrNull { scores[it] } ?: 0
        val cardW = if (participants.size >= 4) 256f else 280f
        val gap = if (participants.size >= 4) 18f else 26f
        val totalW = participants.size * cardW + (participants.size - 1).coerceAtLeast(0) * gap
        val startX = center - totalW / 2f
        participants.forEachIndexed { index, slot ->
            val score = scores[slot]
            val l = startX + index * (cardW + gap)
            val r = l + cardW
            val pColor = trail?.playerColor(slot) ?: Palette.player(slot)
            val eliminated = slot in objective.eliminatedSlots && objective.playerRemainingMistakes.size >= 2
            val isMvp = !eliminated && bestScore > 0 && score == bestScore
            val chipBg = if (eliminated) 0xCC181824.toInt() else 0xEE182947.toInt()
            val chipBorder = if (eliminated) 0xFF64748B.toInt() else pColor
            ArcadeArt.drawGlassPill(canvas, l, 624f, r, 748f, 26f, chipBg, chipBorder, if (isMvp) 4f else 2.5f)
            if (isMvp) {
                ArcadeArt.drawCrown(canvas, (l + r) / 2f, 646f, 16f, 0xFFFFD166.toInt())
            }
            val playerTitle = if (eliminated) {
                tr("Player ${slot + 1} · OUT", "${AppLocale.playerLabel(slot)} · حذف")
            } else {
                AppLocale.playerLabel(slot)
            }
            val titleColor = if (eliminated) 0xFFFCA5A5.toInt() else pColor
            ArcadeArt.drawOutlinedText(canvas, playerTitle, (l + r) / 2f, 694f, if (eliminated) 24f else 30f, titleColor, outlineWidth = 3f)
            ArcadeArt.drawOutlinedText(canvas, "$score", (l + r) / 2f, 734f, 38f, Color.WHITE, outlineWidth = 4f)
        }
    }

    private val returnPrompt get() = objective.returnSecondsLeft?.let {
        tr("Return to the camera in ${it}s!", "تا ${AppLocale.num(it)} ثانیه دیگر جلوی دوربین برگرد!")
    }
}
