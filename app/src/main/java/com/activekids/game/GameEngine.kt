package com.activekids.game

import android.content.Context
import android.graphics.Color
import android.os.SystemClock
import android.view.Choreographer
import com.activekids.audio.SoundFx
import com.activekids.core.NoticeCenter
import com.activekids.game.motion.MorningWorkoutGame
import com.activekids.game.motion.TaekwondoDojoGame
import com.activekids.game.motion.TrailCharacter
import com.activekids.game.motion.TrailDashGame
import com.activekids.game.motion.TrailZone
import com.activekids.game.motion.shoulderCenter
import com.activekids.pose.FrameTransform
import com.activekids.pose.PlayerTracker
import com.activekids.pose.PoseFrame
import com.activekids.pose.PoseSmoother
import com.activekids.pose.PoseTracker
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import com.activekids.settings.PoseBackend
import com.activekids.settings.SettingsRepository
import com.activekids.settings.YogaDuration
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs

enum class ArcadePage { GAMES, SETTINGS }

data class EngineStatus(
    val trackingFps: Float = 0f,
    val latencyMs: Long = 0,
    val playersSeen: Int = 0,
    val game: GameKind? = null,
    val summary: GameSummary? = null,
    val selectedGame: GameKind = GameKind.BUBBLE_POP,
    val proximityPaused: Boolean = false,
    val playerPaused: Boolean = false,
    val trailCharacterSelection: TrailCharacter? = null,
    val retryTrailZone: TrailZone? = null,
    val retryZombieBuilding: Boolean = false,
    val menuPage: ArcadePage = ArcadePage.GAMES,
)

/**
 * Runs the game loop once per display frame on the main thread, for every attached screen
 * (TV and/or phone). Pose frames arrive from the tracking thread via [submitFrame].
 */
class GameEngine(
    private val settingsRepo: SettingsRepository,
    private val sound: SoundFx,
    val notices: NoticeCenter,
    val progress: GameProgressRepository = GameProgressRepository(),
    private val appContext: Context? = null,
) : Choreographer.FrameCallback {
    private val latest = AtomicReference<PoseFrame?>(null)
    private val tracker = PlayerTracker()
    private val poseSmoother = PoseSmoother()
    private val views = LinkedHashSet<GameView>()
    private var running = false
    private var lastFrameNanos = 0L
    private var lastFrameTs = Long.MIN_VALUE
    private var lastFrameReceivedMs = 0L

    var currentFrame: PoseFrame? = null
        private set
    var players: List<TrackedPlayer> = emptyList()
        private set
    private var roomPlayers: List<TrackedPlayer> = emptyList()
    internal val roster = GameRoster()
    internal var rosterToastText: String? = null
        private set
    internal var rosterToastColor: Int = Color.WHITE
        private set
    internal var rosterToastMs: Long = 0L
        private set
    var game: Game? = null
        private set
    internal var selectedGame = GameKind.BUBBLE_POP
        private set
    internal val menuGestures = MenuGestures()
    internal val exitTracker = ExitGestureTracker()
    private val proximityGuard = ProximityGuard()
    internal val proximity: ProximitySnapshot get() = proximityGuard.snapshot
    internal var trailCharacterSelection: TrailCharacter? = null
        private set
    private var lastTrailCharacter = TrailCharacter.DASH
    internal val retryZombieBuilding get() = selectedGame == GameKind.ZOMBIE_STREET &&
        (game as? ZombieStreetCampaign)?.retryBuilding == true
    internal val retryTrailZone get() = (game as? ObjectiveGame)?.retryTrailZone
    internal var menuPage = ArcadePage.GAMES
        private set
    internal val menuSuspended get() = menuPage == ArcadePage.SETTINGS
    internal val menuVisible get() = menuSuspended || game?.roundFinished != false
    internal var simulatedInputActive = false
    internal var simulatedRosterActive = false
    internal val usesLiveRoster get() = !simulatedInputActive || simulatedRosterActive
    private var roundSettingsOverride: AppSettings? = null
    val settings: AppSettings get() = roundSettingsOverride ?: settingsRepo.settings.value

    internal val playerPaused: Boolean
        get() = usesLiveRoster && !menuVisible && roster.pausedForMissingPlayers

    val isActivelyPlaying: Boolean
        get() = !menuVisible && !playerPaused && (players.isNotEmpty() || game?.summary()?.phase != "Waiting for player")

    @Volatile
    var lastInteractionMs: Long = 0L
        private set

    var idleCloseSecondsLeft: Int? = null
        private set

    fun setIdleCloseSecondsLeft(seconds: Int?) {
        if (idleCloseSecondsLeft != seconds) {
            idleCloseSecondsLeft = seconds
            views.forEach { it.invalidate() }
        }
    }

    private fun touchInteraction() {
        lastInteractionMs = SystemClock.uptimeMillis()
    }

    private val _status = MutableStateFlow(EngineStatus())
    val status: StateFlow<EngineStatus> = _status
    private var statsStartMs = 0L
    private var statsFrames = 0

    /** Thread-safe; called from the tracking thread. */
    fun submitFrame(frame: PoseFrame) {
        if (!simulatedInputActive) latest.set(frame)
    }

    /** Thread-safe; called from the debug virtual pose driver. */
    internal fun submitSimulatedFrame(frame: PoseFrame) {
        latest.set(frame)
    }

    fun startGame(kind: GameKind) {
        roundSettingsOverride = null
        requestStart(kind)
    }

    internal fun restartTrailFromBeginning() {
        if (retryTrailZone == null) return
        roundSettingsOverride = null
        requestStart(GameKind.TRAIL_DASH, retryCheckpoint = false)
    }

    private fun requestStart(kind: GameKind, starterTrackId: Int? = null, retryCheckpoint: Boolean = true) {
        if (kind == GameKind.TRAIL_DASH && retryCheckpoint) {
            retryTrailZone?.let { zone ->
                startGameInternal(kind, settings, starterTrackId, trailStartZone = zone)
                return
            }
        }
        if (kind == GameKind.TRAIL_DASH && trailCharacterSelection == null) {
            game?.release()
            menuPage = ArcadePage.GAMES
            game = null
            selectedGame = kind
            trailCharacterSelection = lastTrailCharacter
            menuGestures.reset()
            sound.stopRound()
            touchInteraction()
            publishStatus(_status.value.trackingFps)
            return
        }
        startGameInternal(kind, settings, starterTrackId, zombieStartIndoors = kind == GameKind.ZOMBIE_STREET && retryCheckpoint && retryZombieBuilding)
    }

    internal fun cancelTrailCharacterSelection() {
        trailCharacterSelection = null
        menuGestures.reset()
        touchInteraction()
        publishStatus(_status.value.trackingFps)
    }

    internal fun startDebugGame(
        kind: GameKind,
        roundSecondsOverride: Int? = null,
        countdownOverride: Int? = null,
        maxPlayersOverride: Int? = null,
        yogaDurationOverride: YogaDuration? = null,
        difficultyOverride: GameDifficulty? = null,
        limbModeOverride: LimbInputMode? = null,
        zombieIndoors: Boolean = false,
    ) {
        val base = settingsRepo.settings.value
        var overridden = base.copy(
            roundSeconds = roundSecondsOverride ?: base.roundSeconds,
            countdownSeconds = countdownOverride ?: base.countdownSeconds,
            maxPlayers = maxPlayersOverride?.coerceIn(1, base.maxPlayers) ?: base.maxPlayers,
            yogaSessionDuration = yogaDurationOverride ?: base.yogaSessionDuration,
            limbInputMode = limbModeOverride ?: base.limbInputMode,
        )
        if (difficultyOverride != null) {
            overridden = overridden.withDifficulty(kind, difficultyOverride)
        }
        roundSettingsOverride = overridden
        startGameInternal(
            kind,
            overridden,
            trailCampaign = roundSecondsOverride == null,
            horseFullCourse = roundSecondsOverride == null,
            zombieStartIndoors = kind == GameKind.ZOMBIE_STREET && zombieIndoors,
        )
    }

    internal fun debugJumpMorningWorkout(exerciseName: String?, restStage: Boolean) {
        (game as? MorningWorkoutGame)?.debugJumpTo(exerciseName, restStage)
    }

    internal fun debugJumpTaekwondo(moveName: String?, stageName: String?) {
        (game as? TaekwondoDojoGame)?.debugJumpTo(moveName, stageName)
    }

    internal fun debugJumpTrailZone(zone: Int) {
        val target = ((game as? ObjectiveGame)?.innerGame ?: game) as? TrailDashGame
        target?.debugJumpZone(zone)
    }

    private fun startGameInternal(
        kind: GameKind, effectiveSettings: AppSettings, starterTrackId: Int? = null, trailCampaign: Boolean = true,
        trailStartZone: TrailZone = TrailZone.EMERALD_COAST, horseFullCourse: Boolean = true,
        zombieStartIndoors: Boolean = false,
    ) {
        game?.release()
        val character = trailCharacterSelection ?: lastTrailCharacter
        val next = try {
            kind.create(effectiveSettings, sound, progress, appContext, character, trailCampaign, trailStartZone, horseFullCourse, zombieStartIndoors)
        } catch (e: RuntimeException) {
            notices.error("game-start", "${kind.title} could not start. Try selecting it again.", "game", "start failed", e,
                mapOf("game" to kind.name))
            return
        }
        if (simulatedInputActive) {
            tracker.reset()
            poseSmoother.reset()
            roster.reset()
        }
        if (usesLiveRoster) {
            val maxGameSlots = effectiveTrackerMaxSlots(effectiveSettings.maxPlayers, next)
            val starter = starterTrackId?.let { id -> roomPlayers.firstOrNull { it.trackId == id } }
            roster.startRound(maxGameSlots, starter, currentFrame?.timestampMs ?: 0L)
        }
        if (kind == GameKind.TRAIL_DASH) lastTrailCharacter = character
        trailCharacterSelection = null
        rosterToastMs = 0L
        rosterToastText = null
        menuGestures.reset()
        exitTracker.reset()
        proximityGuard.reset()
        sound.stopRound()
        sound.configure(effectiveSettings)
        sound.play(SoundFx.Sfx.SELECT)
        selectedGame = kind
        menuPage = ArcadePage.GAMES
        game = next
        touchInteraction()
        notices.clear("game-start")
        publishStatus(_status.value.trackingFps)
    }

    fun stopGame() {
        game?.release()
        trailCharacterSelection = null
        roundSettingsOverride = null
        game = null
        roster.reset()
        rosterToastMs = 0L
        rosterToastText = null
        touchInteraction()
        proximityGuard.reset()
        sound.stopRound()
        menuGestures.reset()
        exitTracker.reset()
        publishStatus(_status.value.trackingFps)
    }

    fun selectGame(kind: GameKind) {
        menuPage = ArcadePage.GAMES
        trailCharacterSelection = null
        selectedGame = kind
        if (game?.roundFinished == true) {
            game?.release()
            game = null
        }
        touchInteraction()
        menuGestures.reset()
        sound.configure(settings)
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    internal fun openSettings() {
        if (menuSuspended) return
        changePage(ArcadePage.SETTINGS)
    }

    internal fun closeSettings() {
        if (menuSuspended) changePage(ArcadePage.GAMES)
    }

    internal fun goBackInMenu() {
        when {
            menuSuspended -> closeSettings()
            trailCharacterSelection != null -> cancelTrailCharacterSelection()
            game?.roundFinished == true -> stopGame()
        }
    }

    private fun changePage(page: ArcadePage) {
        menuPage = page
        menuGestures.reset()
        exitTracker.reset()
        touchInteraction()
        publishStatus(_status.value.trackingFps)
        views.forEach { it.invalidate() }
    }

    fun transformFor(frame: PoseFrame) =
        FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, frame.width.toFloat(), frame.height.toFloat(), settings.mirrorView)

    internal fun attach(view: GameView) {
        views += view
        if (!running) {
            running = true
            lastFrameNanos = 0L
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    internal fun detach(view: GameView) {
        views -= view
        if (views.isEmpty() && running) {
            running = false
            lastFrameReceivedMs = 0L
            rosterToastMs = 0L
            rosterToastText = null
            menuGestures.reset()
            exitTracker.reset()
            proximityGuard.reset()
            sound.stopRound()
            Choreographer.getInstance().removeFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dtMs = if (lastFrameNanos == 0L) 16L else ((frameTimeNanos - lastFrameNanos) / 1_000_000L).coerceIn(0L, MAX_STEP_MS)
        lastFrameNanos = frameTimeNanos
        val s = settings
        sound.configure(s)
        val now = SystemClock.uptimeMillis()
        if (rosterToastMs > 0L) {
            rosterToastMs = (rosterToastMs - dtMs).coerceAtLeast(0L)
            if (rosterToastMs == 0L) rosterToastText = null
        }

        val frame = latest.get()
        val freshFrame = frame != null && frame.timestampMs > lastFrameTs
        val signalGraceSeconds = if (game?.kind == GameKind.ZOMBIE_STREET) s.zombieTrackingGrace else s.playerSignalGapSeconds
        val signalGraceMs = (signalGraceSeconds * 1000).toLong()
        if (frame != null && freshFrame) {
            lastFrameTs = frame.timestampMs
            lastFrameReceivedMs = now
            currentFrame = frame
            val liveRound = usesLiveRoster && !menuVisible
            val trackerMax = when {
                !usesLiveRoster -> effectiveTrackerMaxSlots(s.maxPlayers, game)
                !liveRound -> s.maxPlayers
                s.poseBackend == PoseBackend.MEDIAPIPE -> PoseTracker.mediaPipeCandidateLimit(s.maxPlayers)
                else -> PoseTracker.yoloCandidateLimit(s.maxPlayers)
            }
            val reservedIds = when {
                !usesLiveRoster -> emptySet()
                !menuVisible -> roster.reservedTrackIds + roster.pendingTrackIds
                else -> {
                    val confirming = menuGestures.playerSlot.takeIf { menuGestures.active == MenuGesture.CONFIRM }
                    roster.reservedTrackIds + listOfNotNull(confirming)
                }
            }
            val tracked = tracker.assign(
                poses = frame.poses,
                maxSlots = trackerMax,
                minTorsoHeight = s.minPlayerTorsoHeight,
                maxTorsoHeight = s.maxPlayerTorsoHeight,
                aspectRatio = frame.width.toFloat() / frame.height.coerceAtLeast(1),
                timestampMs = frame.timestampMs,
                preferSmallerBodies = s.prioritizeSmallerBodies,
                joinZoneHalfWidth = s.playerJoinZonePercent / 200f,
                joinMinVisibility = s.landmarkVisibility,
                reservedTrackIds = reservedIds,
                appearances = frame.appearances,
                lockPercent = s.playerLockPercent,
                signalGraceMs = signalGraceMs,
                localRecoveryMs = s.playerLossToleranceMs,
                trackSpectators = liveRound,
                recoverableTrackIds = if (liveRound) roster.reservedTrackIds else emptySet(),
            )
            roomPlayers = if (usesLiveRoster) poseSmoother.smooth(tracked, frame.timestampMs) else tracked
            statsFrames++
        }

        val currentGame = game
        val aspectRatio = currentFrame?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: (16f / 9f)
        val wasPlayerPaused = playerPaused
        if (currentGame == null || currentGame.roundFinished || !usesLiveRoster || menuSuspended) {
            players = roomPlayers
        } else {
            val eliminated = (currentGame as? ObjectiveGame)?.eliminatedSlots ?: emptySet()
            val rosterUpdate = roster.update(
                dtMs = dtMs,
                timestampMs = currentFrame?.timestampMs ?: now,
                roomPlayers = if (now - lastFrameReceivedMs <= signalGraceMs) roomPlayers else emptyList(),
                transform = currentFrame?.let(::transformFor),
                landmarkVisibility = s.landmarkVisibility,
                eliminatedGameSlots = eliminated,
                configuredLimit = s.maxPlayers,
                pauseOnAllMissing = s.pauseWhenPlayerLeaves,
                absencePauseMs = s.playerLossToleranceMs,
            )
            players = rosterUpdate.activePlayers
            if (rosterUpdate.pausedNow && s.soundOn) {
                sound.play(SoundFx.Sfx.WARNING)
            }
            for (slot in rosterUpdate.joinedSlots) {
                if (s.soundOn) sound.play(SoundFx.Sfx.POWERUP)
                rosterToastText = "★ PLAYER ${slot + 1} JOINED! ★"
                rosterToastColor = Palette.player(slot)
                rosterToastMs = 2_000L
            }
            for (slot in rosterUpdate.resumedSlots) {
                if (s.soundOn) sound.play(SoundFx.Sfx.GO)
                rosterToastText = "★ PLAYER ${slot + 1} RESUMED! ★"
                rosterToastColor = Palette.player(slot)
                rosterToastMs = 2_000L
            }
        }

        val g = game
        val finishedBeforeUpdate = g?.roundFinished == true
        val inActiveGame = g != null && !finishedBeforeUpdate && !menuSuspended
        val wasPaused = proximityGuard.snapshot.isGamePaused
        val prox = proximityGuard.evaluate(
            dtMs = dtMs,
            enabled = s.pauseWhenTooClose && s.closestDepthPercent > 0 && s.maxPlayerTorsoHeight.isFinite(),
            inActiveGame = inActiveGame,
            players = players,
            rawPoses = if (now - lastFrameReceivedMs <= signalGraceMs) currentFrame?.poses.orEmpty() else emptyList(),
            maxTorsoHeight = s.maxPlayerTorsoHeight,
            aspectRatio = aspectRatio,
        )
        if (s.soundOn) {
            if (prox.playWarningCue) sound.play(SoundFx.Sfx.WARNING)
            if (prox.playResumeCue) sound.play(SoundFx.Sfx.GO)
        }
        val waitingForFirstJoin = usesLiveRoster && !menuVisible && roster.waitingForFirstPlayer
        val holdingForMissingPlayers = usesLiveRoster && !menuVisible && s.pauseWhenPlayerLeaves &&
            !roster.waitingForFirstPlayer && !roster.hasActivePlayers
        val pausedByAbsence = playerPaused || holdingForMissingPlayers
        if (g != null && !prox.isGamePaused && !waitingForFirstJoin && !pausedByAbsence && !menuSuspended) {
            try {
                if (finishedBeforeUpdate) g.animateResults(dtMs)
                else g.update(dtMs, players, currentFrame?.let(::transformFor), s)
            } catch (e: RuntimeException) {
                notices.error("game-crash", "${g.kind.title} hit a problem and was stopped.", "game", "update failed", e, mapOf("game" to g.kind.name))
                stopGame()
            }
            if (!finishedBeforeUpdate && g.roundFinished) {
                roster.reset()
                menuGestures.reset()
                exitTracker.reset()
                publishStatus(_status.value.trackingFps)
            }
        }
        if (wasPaused != prox.isGamePaused || wasPlayerPaused != playerPaused) {
            publishStatus(_status.value.trackingFps)
        }
        if (menuVisible) {
            if (!menuSuspended) {
                if (trailCharacterSelection != null || game?.roundFinished == true) {
                    updateExitGesture(frame, freshFrame, now, s, fromMenu = true)
                } else exitTracker.reset()
                if (!exitTracker.isOverlayVisible) updateMenu(frame, freshFrame, now, s)
            }
        } else {
            updateExitGesture(frame, freshFrame, now, s)
        }
        val activeGame = game
        sound.setMusicPaused(prox.isGamePaused || playerPaused || menuSuspended)
        sound.setBackgroundPlaylist(activeGame?.currentMusicPlaylist.orEmpty())
        views.forEach { it.invalidate() }

        if (statsStartMs == 0L) statsStartMs = now
        if (now - statsStartMs >= STATS_WINDOW_MS) {
            publishStatus(statsFrames * 1000f / (now - statsStartMs))
            statsFrames = 0
            statsStartMs = now
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun updateMenu(frame: PoseFrame?, fresh: Boolean, now: Long, settings: AppSettings) {
        val graceSeconds = if (menuGestures.active == MenuGesture.CONFIRM) {
            settings.menuRaiseGraceSeconds
        } else settings.menuTrackingGraceSeconds
        val gapMs = (graceSeconds * 1000).toLong()
        if (frame == null || lastFrameReceivedMs == 0L || now - lastFrameReceivedMs > gapMs) {
            menuGestures.reset()
            return
        }
        if (!fresh) return

        // Menu directions follow the player's own hands even when the picture isn't mirrored.
        val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, frame.width.toFloat(), frame.height.toFloat(), mirror = true)
        val reach = settings.menuReachPercent / 100f
        val candidates = players.mapNotNull { player ->
            if (player.isCoasting) return@mapNotNull null
            val pose = player.menuMotionPose(transform, settings.landmarkVisibility) ?: return@mapNotNull null
            val gesture = pose.menuGesture(
                reach,
                currentActive = if (player.trackId == menuGestures.playerSlot) menuGestures.active else null,
                leftReachFraction = settings.menuLeftReachPercent / 100f,
                rightReachFraction = settings.menuRightReachPercent / 100f,
            ) ?: return@mapNotNull null
            MenuCandidate(player.trackId, gesture, abs(pose.shoulderCenter.x - GameSpace.WIDTH / 2f), player)
        }
        val (slot, command) = menuGestures.advanceCandidates(
            candidates, frame.timestampMs, (settings.menuHoldSeconds * 1000).toLong(), gapMs,
            centerRadius = GameSpace.WIDTH * settings.menuCenterWidthPercent / 200f,
        ) ?: return
        when (command) {
            MenuGesture.CONFIRM -> when (menuPage) {
                ArcadePage.GAMES -> requestStart(selectedGame, starterTrackId = slot)
                ArcadePage.SETTINGS -> Unit
            }
            MenuGesture.PREVIOUS -> browseGames(-1)
            MenuGesture.NEXT -> browseGames(1)
            else -> Unit
        }
    }

    internal fun browseGames(direction: Int) {
        val character = trailCharacterSelection
        if (character != null) trailCharacterSelection = character.offset(direction)
        else selectedGame = selectedGame.offset(direction)
        game?.release()
        game = null
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    private fun publishStatus(fps: Float) {
        val g = game
        _status.value = EngineStatus(
            trackingFps = fps,
            latencyMs = currentFrame?.latencyMs ?: 0,
            playersSeen = players.size,
            game = g?.kind,
            summary = g?.summary(),
            selectedGame = selectedGame,
            proximityPaused = proximity.isGamePaused,
            playerPaused = playerPaused,
            trailCharacterSelection = trailCharacterSelection,
            retryTrailZone = retryTrailZone,
            retryZombieBuilding = retryZombieBuilding,
            menuPage = menuPage,
        )
    }

    private fun updateExitGesture(frame: PoseFrame?, fresh: Boolean, now: Long, settings: AppSettings, fromMenu: Boolean = false) {
        if (!settings.exitGestureEnabled || menuSuspended) {
            exitTracker.reset()
            return
        }
        val gapMs = ExitGestureTracker.DROPOUT_TOLERANCE_MS
        if (frame == null || lastFrameReceivedMs == 0L || now - lastFrameReceivedMs > gapMs) {
            exitTracker.reset()
            return
        }
        if (!fresh) return

        val transform = transformFor(frame)
        val candidates = if (players.isNotEmpty() || fromMenu) {
            players
        } else {
            roomPlayers.filter { !it.isCoasting && it.canEnroll }
        }
        val matched = candidates.filter { player ->
            !player.isCoasting && player.menuMotionPose(transform, settings.landmarkVisibility)
                ?.let { pose ->
                    (!fromMenu || abs(pose.shoulderCenter.x - GameSpace.WIDTH / 2f) <= GameSpace.WIDTH * settings.menuCenterWidthPercent / 200f) &&
                        pose.isCrossedArmsExit(settings.exitPoseTolerancePercent / 100f)
                } == true
        }
        val preferredSlot = matched.firstOrNull { it.trackId == exitTracker.playerSlot }?.trackId
            ?: matched.minByOrNull { it.slot }?.trackId
        if (exitTracker.advance(preferredSlot, frame.timestampMs, (settings.exitHoldSeconds * 1000).toLong())) {
            sound.play(SoundFx.Sfx.SELECT)
            if (fromMenu) goBackInMenu() else stopGame()
        }
    }

    private companion object {
        /** Cap on one simulation step so a stalled frame doesn't teleport bubbles. */
        const val MAX_STEP_MS = 100L
        const val STATS_WINDOW_MS = 500L
    }
}

/** Clamps tracker slots during an active game to both the Settings limit and the game's supported capacity. */
internal fun effectiveTrackerMaxSlots(settingsMaxPlayers: Int, activeGame: Game?): Int {
    if (activeGame == null || activeGame.roundFinished) return settingsMaxPlayers
    val kindLimit = activeGame.kind.playerLimit(settingsMaxPlayers)
    val gameSlots = activeGame.summary().scores.size
    return if (gameSlots > 0) minOf(kindLimit, gameSlots) else kindLimit
}
