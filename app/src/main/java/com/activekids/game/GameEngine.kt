package com.activekids.game

import android.content.Context
import android.graphics.Color
import android.os.PowerManager
import android.os.SystemClock
import android.view.Choreographer
import com.activekids.audio.SoundFx
import com.activekids.audio.VoiceCue
import com.activekids.audio.YouTubeSongImporter
import com.activekids.core.NoticeCenter
import com.activekids.game.motion.GenesisRomInfo
import com.activekids.game.motion.GenesisRomLibrary
import com.activekids.game.motion.KombatStrike
import com.activekids.game.motion.RetroSonicGame
import com.activekids.game.motion.TaekwondoDojoGame
import com.activekids.game.motion.TrailCharacter
import com.activekids.game.motion.TrailDashGame
import com.activekids.game.motion.TrailStage
import com.activekids.game.motion.TrailStart
import com.activekids.game.motion.TrailZone
import com.activekids.game.motion.shoulderCenter
import com.activekids.display.PictureLimit
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.PlayerTracker
import com.activekids.pose.PoseFrame
import com.activekids.pose.PoseSmoother
import com.activekids.pose.PoseTracker
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import com.activekids.settings.CustomPianoSongRepository
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import com.activekids.settings.PianoSong
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack
import com.activekids.settings.PlayStatsRepository
import com.activekids.settings.PoseBackend
import com.activekids.settings.SettingsRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.roundToInt

enum class ArcadePage { GAMES, SETTINGS }
enum class PianoPickerStep { SONG, SPEED }

data class EngineStatus(
    val trackingFps: Float = 0f,
    val latencyMs: Long = 0,
    /** Pictures per second on the screen being played on, and how long one takes to get ready. */
    val pictureFps: Int = 0,
    val pictureMs: Int = 0,
    val pictureLimit: PictureLimit? = null,
    /** A `PowerManager.THERMAL_STATUS_*`. */
    val heat: Int = PowerManager.THERMAL_STATUS_NONE,
    val playersSeen: Int = 0,
    val game: GameKind? = null,
    val summary: GameSummary? = null,
    val selectedGame: GameKind = GameKind.BUBBLE_POP,
    val proximityPaused: Boolean = false,
    val playerPaused: Boolean = false,
    val trailCharacterSelection: TrailCharacter? = null,
    val pianoTrackSelection: PianoTrack? = null,
    val pianoSpeedSelection: PianoSpeedLevel = PianoSpeedLevel.NORMAL,
    val pianoPickerStep: PianoPickerStep = PianoPickerStep.SONG,
    val segaRomPickerOpen: Boolean = false,
    val segaRomSelection: GenesisRomInfo? = null,
    val segaRomCount: Int = 0,
    val difficultySelection: GameDifficulty? = null,
    /** Where Trail Dash goes on after the round on screen, or where the next one would begin. */
    val nextTrailStart: TrailStart? = null,
    val trailStart: TrailStart = TrailStart(TrailStage.FIRST),
    val choosingTrailWorld: Boolean = false,
    val retryLevel: Int? = null,
    val menuPage: ArcadePage = ArcadePage.GAMES,
    val canGoBackInMenu: Boolean = false,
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
    val customPianoSongs: CustomPianoSongRepository? = null,
    val youtubeImporter: YouTubeSongImporter? = null,
    val playStats: PlayStatsRepository? = null,
) : Choreographer.FrameCallback {
    private val latest = AtomicReference<PoseFrame?>(null)
    private val tracker = PlayerTracker()
    private val poseSmoother = PoseSmoother()
    private val views = LinkedHashSet<GameView>()
    private var running = false
    private var lastFrameNanos = 0L
    private var lastFrameTs = Long.MIN_VALUE
    private var lastFrameReceivedMs = 0L
    internal val onTv get() = views.any { it.isTvPresentation }
    private var mirrorDrawnMs = 0L
    /** Nobody has touched the phone for a while and its screen is black. */
    internal var phoneResting = false
    /** A TV shows the game and the phone saves its strength for that. */
    internal val phoneSpared get() = onTv && settings.phoneRestsOnTv
    /** The phone draws nothing of the game. In the menu its picture stays, so that a game can be touched. */
    internal val phoneDark get() = phoneSpared && (phoneResting || !menuVisible)
    private var activeSessionKind: GameKind? = null
    private var activeSessionStartedAtMs = 0L
    private var activeSessionDurationMs = 0L

    private fun beginPlaySession(kind: GameKind) {
        flushPlaySession()
        activeSessionKind = kind
        activeSessionStartedAtMs = System.currentTimeMillis()
        activeSessionDurationMs = 0L
    }

    internal fun flushPlaySession() {
        val kind = activeSessionKind ?: return
        val duration = activeSessionDurationMs
        val startedAt = activeSessionStartedAtMs
        activeSessionKind = null
        activeSessionStartedAtMs = 0L
        activeSessionDurationMs = 0L
        playStats?.recordSession(kind, startedAt, duration)
    }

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
        private set(value) {
            field = value
            views.forEach { it.syncGameLayer() }
        }
    internal var selectedGame = GameKind.BUBBLE_POP
        private set
    internal val menuGestures = MenuGestures()
    /** The game picker shows the grid of all games, or one game's page with its Start button. */
    internal var menuView = MenuView.GRID
        private set
    /** The grid column shown at the left edge; swipes move it one column at a time. */
    internal var gridFirstColumn = 0
        private set
    private var worldColumn = 0
    private var runnerColumn = 0
    internal val gridPage get() = when {
        trailCharacterSelection == null -> MenuGrid.Page.GAMES
        choosingTrailWorld -> MenuGrid.Page.WORLDS
        else -> MenuGrid.Page.RUNNERS
    }
    internal val visibleColumn get() = when (gridPage) {
        MenuGrid.Page.GAMES -> gridFirstColumn
        MenuGrid.Page.WORLDS -> worldColumn
        MenuGrid.Page.RUNNERS -> runnerColumn
    }
    internal val gridItems get() = gridPage.count
    internal val gridPointer = MenuGridPointer()
    internal val gridActive get() =
        menuPage == ArcadePage.GAMES && game == null && pianoTrackSelection == null &&
            !segaRomPickerOpen && difficultySelection == null && (trailCharacterSelection != null || menuView == MenuView.GRID)
    /** Debug builds only: hides the floor guides so tools/capture_menu_previews.sh records clean gameplay frames. */
    internal var previewCapture = false
    internal val exitTracker = ExitGestureTracker()
    private val proximityGuard = ProximityGuard()
    private val floorBoundary = FloorBoundary()
    internal fun floorLineNow(): Float? {
        if (!menuSuspended || SystemClock.uptimeMillis() - lastFrameReceivedMs > settings.playerSignalGapSeconds * 1000) return null
        return floorBoundary.readPercent()
    }
    internal val proximity: ProximitySnapshot get() = proximityGuard.snapshot
    internal var trailCharacterSelection: TrailCharacter? = null
        private set
    private var lastTrailCharacter = TrailCharacter.DASH
    private var trailWorld = progress.trailStart.stage.zone
    internal var choosingTrailWorld = false
        private set
    internal val selectedTrailStart get() = if (trailCharacterSelection != null) progress.worldStart(trailWorld) else progress.trailStart
    internal var pianoTrackSelection: PianoTrack? = null
        private set
    private var lastPianoTrackId: String? = null
    internal var pianoSpeedSelection: PianoSpeedLevel = settingsRepo.settings.value.pianoSpeedLevel
        private set
    internal var pianoPickerStep: PianoPickerStep = PianoPickerStep.SONG
        private set
    internal var segaRomPickerOpen: Boolean = false
        private set
    internal var segaRomSelection: GenesisRomInfo? = null
        private set

    // Library reads open every ROM header. Refresh on picker entry and library changes,
    // never from the display loop or the periodic tracking status update.
    private var segaRoms: List<GenesisRomInfo> = emptyList()
    fun allSegaRoms(): List<GenesisRomInfo> = segaRoms

    internal fun offsetSegaRom(current: GenesisRomInfo?, delta: Int): GenesisRomInfo? {
        val roms = allSegaRoms()
        if (roms.isEmpty()) return null
        val idx = current?.let { c -> roms.indexOfFirst { it.id == c.id } }?.takeIf { it >= 0 } ?: 0
        return roms[(idx + delta).mod(roms.size)]
    }

    fun allPianoTracks(): List<PianoTrack> =
        customPianoSongs?.allTracks() ?: PianoTrack.catalog(emptyList())

    internal fun offsetPianoTrack(current: PianoTrack, delta: Int): PianoTrack {
        val tracks = allPianoTracks()
        if (tracks.isEmpty()) return current
        val idx = tracks.indexOfFirst { it.id == current.id }.takeIf { it >= 0 } ?: 0
        return tracks[(idx + delta).mod(tracks.size)]
    }

    private fun defaultPianoTrack(): PianoTrack {
        val tracks = allPianoTracks()
        lastPianoTrackId?.let { savedId -> tracks.firstOrNull { it.id == savedId }?.let { return it } }
        return tracks.firstOrNull { it.builtIn == settings.pianoSong } ?: PianoTrack.fromBuiltIn(settings.pianoSong)
    }
    internal var difficultySelection: GameDifficulty? = null
        private set
    internal val retryLevel get() = (game as? GameCampaign)?.takeIf { it.kind == selectedGame }?.retry
    internal val nextTrailStart get() = (game as? ObjectiveGame)?.nextTrailStart
    internal var menuPage = ArcadePage.GAMES
        private set
    internal val menuSuspended get() = menuPage == ArcadePage.SETTINGS
    internal val menuVisible get() = menuSuspended || game?.roundFinished != false
    // Let a second emulator race replay split times without writing a child's progress.
    private val simulatedRaces by lazy { GameProgressRepository() }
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
    private var rateCheckedMs = 0L
    /** A `PowerManager.THERMAL_STATUS_*`. Asking for it takes milliseconds, so Android tells us instead. */
    private var heat = PowerManager.THERMAL_STATUS_NONE
    private val heatListener = PowerManager.OnThermalStatusChangedListener { heat = it }
    private var pictureLimit: PictureLimit? = null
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

    /** Plays the act from its start instead of going on at the checkpoint. */
    internal fun restartTrailAct() {
        val next = nextTrailStart?.takeIf { it.checkpoint } ?: return
        roundSettingsOverride = null
        startGameInternal(GameKind.TRAIL_DASH, settings, trailStart = TrailStart(next.stage))
    }

    /** A tap and an arm hold both pick a world. Neither enrolls a player or changes a save. */
    internal fun openTrailWorldPicker() {
        if (selectedGame != GameKind.TRAIL_DASH) return
        val current = selectedTrailStart.stage.zone
        game?.release()
        flushPlaySession()
        game = null
        menuPage = ArcadePage.GAMES
        menuView = MenuView.DETAIL
        trailWorld = current
        worldColumn = firstPickerColumn(current.ordinal)
        choosingTrailWorld = true
        trailCharacterSelection = lastTrailCharacter
        pianoTrackSelection = null
        difficultySelection = null
        sound.stopRound()
        sound.configure(settings)
        changePage(ArcadePage.GAMES)
        sound.play(SoundFx.Sfx.SELECT)
    }

    internal fun selectTrailWorld(zone: TrailZone) {
        if (trailCharacterSelection == null) openTrailWorldPicker()
        trailWorld = zone
        runnerColumn = firstPickerColumn((trailCharacterSelection ?: lastTrailCharacter).ordinal)
        choosingTrailWorld = false
        changePage(ArcadePage.GAMES)
        sound.play(SoundFx.Sfx.SELECT)
    }

    private fun firstPickerColumn(index: Int) =
        (index / MenuGrid.ROWS - MenuGrid.VISIBLE_COLUMNS + 1).coerceAtLeast(0)

    internal fun selectRunner(runner: TrailCharacter) {
        if (gridPage != MenuGrid.Page.RUNNERS || !gridActive) return
        trailCharacterSelection = runner
        gridPointer.reset()
        requestStart(GameKind.TRAIL_DASH)
    }

    internal fun pickCard(index: Int) {
        if (!gridActive || index !in 0 until gridItems) return
        when (gridPage) {
            MenuGrid.Page.GAMES -> pickGame(GameKind.entries[index])
            MenuGrid.Page.WORLDS -> selectTrailWorld(TrailZone.entries[index])
            MenuGrid.Page.RUNNERS -> selectRunner(TrailCharacter.entries[index])
        }
    }

    private fun requestStart(kind: GameKind, starterTrackId: Int? = null) {
        // From act to act the runner and the difficulty stay the same.
        if (kind == GameKind.TRAIL_DASH && nextTrailStart != null) {
            startGameInternal(kind, settings, starterTrackId, trailStart = nextTrailStart)
            return
        }
        val retry = retryLevel
        if (kind == selectedGame && retry != null) {
            startGameInternal(kind, settings, starterTrackId, startLevel = retry)
            return
        }
        if (kind == GameKind.TRAIL_DASH && trailCharacterSelection == null) {
            openTrailWorldPicker()
            return
        }
        if (kind == GameKind.TRAIL_DASH && choosingTrailWorld) {
            selectTrailWorld(trailWorld)
            return
        }
        if (kind == GameKind.MAGIC_PIANO && pianoTrackSelection == null) {
            game?.release()
            menuPage = ArcadePage.GAMES
            game = null
            selectedGame = kind
            trailCharacterSelection = null
            difficultySelection = null
            pianoTrackSelection = defaultPianoTrack()
            pianoSpeedSelection = settings.pianoSpeedLevel
            pianoPickerStep = PianoPickerStep.SONG
            menuGestures.reset()
            sound.stopRound()
            sound.configure(settings)
            sound.play(SoundFx.Sfx.SELECT)
            touchInteraction()
            publishStatus(_status.value.trackingFps)
            return
        }
        if (kind == GameKind.MAGIC_PIANO && pianoTrackSelection != null && pianoPickerStep == PianoPickerStep.SONG) {
            pianoPickerStep = PianoPickerStep.SPEED
            menuGestures.reset()
            touchInteraction()
            sound.configure(settings)
            sound.play(SoundFx.Sfx.SELECT)
            publishStatus(_status.value.trackingFps)
            return
        }
        if (kind == GameKind.RETRO_SONIC && !segaRomPickerOpen) {
            openSegaRomPicker()
            return
        }
        if (kind != GameKind.MAGIC_PIANO && kind != GameKind.RETRO_SONIC && difficultySelection == null) {
            game?.release()
            menuPage = ArcadePage.GAMES
            game = null
            selectedGame = kind
            if (kind != GameKind.TRAIL_DASH) trailCharacterSelection = null
            pianoTrackSelection = null
            difficultySelection = settings.difficultyFor(kind)
            menuGestures.reset()
            sound.stopRound()
            sound.configure(settings)
            sound.play(SoundFx.Sfx.SELECT)
            touchInteraction()
            publishStatus(_status.value.trackingFps)
            return
        }
        startGameInternal(kind, settings, starterTrackId)
    }

    internal fun cancelTrailCharacterSelection() {
        gridPointer.reset()
        if (!choosingTrailWorld) {
            worldColumn = firstPickerColumn(trailWorld.ordinal)
            choosingTrailWorld = true
        } else {
            trailCharacterSelection = null
            choosingTrailWorld = false
        }
        difficultySelection = null
        menuGestures.reset()
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    internal fun cancelDifficultySelection() {
        gridPointer.reset()
        difficultySelection = null
        menuGestures.reset()
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    internal fun selectDifficulty(difficulty: GameDifficulty) {
        if (difficultySelection != null) {
            difficultySelection = difficulty
        }
        settingsRepo.update { it.withDifficulty(selectedGame, difficulty) }
        touchInteraction()
        sound.configure(settings)
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    internal fun cancelPianoSelection() {
        if (pianoTrackSelection != null && pianoPickerStep == PianoPickerStep.SPEED) {
            pianoPickerStep = PianoPickerStep.SONG
            menuGestures.reset()
            touchInteraction()
            sound.play(SoundFx.Sfx.BROWSE)
            publishStatus(_status.value.trackingFps)
            return
        }
        pianoTrackSelection = null
        pianoPickerStep = PianoPickerStep.SONG
        menuGestures.reset()
        touchInteraction()
        publishStatus(_status.value.trackingFps)
    }

    internal fun startPianoNow() {
        if (pianoTrackSelection == null) return
        pianoPickerStep = PianoPickerStep.SPEED
        requestStart(GameKind.MAGIC_PIANO)
    }

    internal fun openMagicPianoPicker(track: PianoTrack? = null) {
        flushPlaySession()
        game?.release()
        game = null
        menuPage = ArcadePage.GAMES
        menuView = MenuView.DETAIL
        selectedGame = GameKind.MAGIC_PIANO
        gridFirstColumn = MenuGrid.firstColumnShowing(GameKind.MAGIC_PIANO, gridFirstColumn)
        trailCharacterSelection = null
        difficultySelection = null
        val chosen = track ?: pianoTrackSelection ?: defaultPianoTrack()
        pianoTrackSelection = chosen
        lastPianoTrackId = chosen.id
        pianoSpeedSelection = settings.pianoSpeedLevel
        pianoPickerStep = PianoPickerStep.SONG
        chosen.builtIn?.let { builtIn -> settingsRepo.update { it.copy(pianoSong = builtIn) } }
        menuGestures.reset()
        sound.stopRound()
        sound.configure(settings)
        sound.play(SoundFx.Sfx.SELECT)
        touchInteraction()
        publishStatus(_status.value.trackingFps)
        views.forEach { it.invalidate() }
    }

    internal fun selectPianoTrack(track: PianoTrack) {
        lastPianoTrackId = track.id
        if (pianoTrackSelection != null) {
            pianoTrackSelection = track
        }
        track.builtIn?.let { builtIn ->
            settingsRepo.update { it.copy(pianoSong = builtIn) }
        }
        touchInteraction()
        sound.configure(settings)
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
        views.forEach { it.invalidate() }
    }

    internal fun selectPianoSong(song: PianoSong) = selectPianoTrack(PianoTrack.fromBuiltIn(song))

    internal fun deleteCustomPianoSong(songId: String) {
        customPianoSongs?.delete(songId)
        val removedTrackId = "yt:$songId"
        if (lastPianoTrackId == removedTrackId) lastPianoTrackId = null
        if (pianoTrackSelection?.id == removedTrackId) {
            pianoTrackSelection = defaultPianoTrack()
        }
        touchInteraction()
        publishStatus(_status.value.trackingFps)
        views.forEach { it.invalidate() }
    }

    internal fun openSegaRomPicker(rom: GenesisRomInfo? = null) {
        flushPlaySession()
        game?.release()
        game = null
        roster.reset()
        rosterToastMs = 0L
        rosterToastText = null
        proximityGuard.reset()
        gridPointer.reset()
        menuPage = ArcadePage.GAMES
        menuView = MenuView.DETAIL
        selectedGame = GameKind.RETRO_SONIC
        gridFirstColumn = MenuGrid.firstColumnShowing(GameKind.RETRO_SONIC, gridFirstColumn)
        trailCharacterSelection = null
        pianoTrackSelection = null
        difficultySelection = null
        roundSettingsOverride = null
        segaRomPickerOpen = true
        val lib = appContext?.let(::GenesisRomLibrary)
        segaRoms = lib?.listRoms().orEmpty()
        val chosen = rom ?: segaRomSelection?.let { cur -> segaRoms.firstOrNull { it.id == cur.id } } ?: lib?.selectedRom()
        segaRomSelection = chosen
        chosen?.let { lib?.selectRom(it.id) }
        menuGestures.reset()
        exitTracker.reset()
        sound.stopRound()
        sound.configure(settings)
        sound.play(SoundFx.Sfx.SELECT)
        touchInteraction()
        publishStatus(_status.value.trackingFps)
        views.forEach { it.invalidate() }
    }

    internal fun selectSegaRom(rom: GenesisRomInfo) {
        appContext?.let(::GenesisRomLibrary)?.let { lib ->
            lib.selectRom(rom.id)
            segaRoms = lib.listRoms()
        }
        segaRomSelection = rom
        (game as? RetroSonicGame)?.loadRom(rom)
        touchInteraction()
        sound.configure(settings)
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
        views.forEach { it.invalidate() }
    }

    internal fun deleteSegaRom(romId: String) {
        val lib = appContext?.let(::GenesisRomLibrary) ?: return
        lib.deleteRom(romId)
        segaRoms = lib.listRoms()
        if (segaRomSelection?.id == romId) {
            segaRomSelection = lib.selectedRom()
            segaRomSelection?.let { (game as? RetroSonicGame)?.loadRom(it) }
        }
        touchInteraction()
        publishStatus(_status.value.trackingFps)
        views.forEach { it.invalidate() }
    }

    internal fun cancelSegaRomSelection() {
        segaRomPickerOpen = false
        menuGestures.reset()
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    internal fun selectPianoSpeed(speed: PianoSpeedLevel) {
        pianoSpeedSelection = speed
        settingsRepo.update { it.copy(pianoSpeedLevel = speed) }
        touchInteraction()
        sound.configure(settings)
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    internal fun startDebugGame(
        kind: GameKind,
        roundSecondsOverride: Int? = null,
        countdownOverride: Int? = null,
        maxPlayersOverride: Int? = null,
        difficultyOverride: GameDifficulty? = null,
        limbModeOverride: LimbInputMode? = null,
        zombieIndoors: Boolean = false,
        trailStart: TrailStart = progress.trailStart,
    ) {
        val base = settingsRepo.settings.value
        var overridden = base.copy(
            roundSeconds = roundSecondsOverride ?: base.roundSeconds,
            countdownSeconds = countdownOverride ?: base.countdownSeconds,
            // Simulated players come in any number and stand anywhere, whatever this phone's own settings say.
            maxPlayers = maxPlayersOverride?.coerceIn(1, 4) ?: base.maxPlayers,
            playerJoinZonePercent = if (simulatedInputActive) 100 else base.playerJoinZonePercent,
            limbInputMode = limbModeOverride ?: base.limbInputMode,
        )
        if (difficultyOverride != null) {
            overridden = overridden.withDifficulty(kind, difficultyOverride)
        }
        roundSettingsOverride = overridden
        startGameInternal(
            kind,
            overridden,
            trailStart = trailStart.takeIf { roundSecondsOverride == null },
            horseFullCourse = roundSecondsOverride == null,
            startLevel = if (kind == GameKind.ZOMBIE_STREET && zombieIndoors) 2 else 1,
        )
    }

    internal fun debugJumpTaekwondo(moveName: String?, stageName: String?) {
        (game as? TaekwondoDojoGame)?.debugJumpTo(moveName, stageName)
    }

    internal fun debugJumpTrailZone(zone: Int) {
        val target = ((game as? ObjectiveGame)?.innerGame ?: game) as? TrailDashGame
        target?.debugJumpZone(zone)
    }

    private fun startGameInternal(
        kind: GameKind, effectiveSettings: AppSettings, starterTrackId: Int? = null, trailStart: TrailStart? = selectedTrailStart, horseFullCourse: Boolean = true,
        startLevel: Int = 1,
    ) {
        game?.release()
        val character = trailCharacterSelection ?: lastTrailCharacter
        val chosenPianoTrack = pianoTrackSelection ?: defaultPianoTrack()
        val chosenPianoSong = chosenPianoTrack.builtIn ?: effectiveSettings.pianoSong
        val chosenPianoSpeed = if (pianoTrackSelection != null) pianoSpeedSelection else effectiveSettings.pianoSpeedLevel
        val chosenDifficulty = difficultySelection
        val runSettings = when {
            kind == GameKind.MAGIC_PIANO -> effectiveSettings.copy(pianoSong = chosenPianoSong, pianoSpeedLevel = chosenPianoSpeed)
            chosenDifficulty != null -> effectiveSettings.withDifficulty(kind, chosenDifficulty)
            else -> effectiveSettings
        }
        val next = try {
            kind.create(
                // What a simulated player does is not the child's progress.
                runSettings, sound, when {
                    !simulatedInputActive -> progress
                    kind == GameKind.TRAIL_DASH -> simulatedRaces
                    else -> null
                }, appContext, character, trailStart,
                horseFullCourse, startLevel, chosenPianoSong, chosenPianoSpeed, chosenPianoTrack,
                segaRom = segaRomSelection,
            )
        } catch (e: RuntimeException) {
            notices.error(
                "game-start",
                tr("${kind.title} could not start. Try selecting it again.", "اجرای «${kind.title}» ممکن نشد. دوباره انتخابش کنید."),
                "game", "start failed", e,
                mapOf("game" to kind.name),
            )
            return
        }
        if (simulatedInputActive) {
            tracker.reset()
            poseSmoother.reset()
            roster.reset()
        }
        if (usesLiveRoster) {
            val maxGameSlots = effectiveTrackerMaxSlots(runSettings.maxPlayers, next)
            val starter = starterTrackId?.let { id -> roomPlayers.firstOrNull { it.trackId == id } }
            roster.startRound(maxGameSlots, starter, currentFrame?.timestampMs ?: 0L)
        }
        if (kind == GameKind.TRAIL_DASH) {
            lastTrailCharacter = character
            if (trailStart != null && !simulatedInputActive) progress.saveTrailStart(trailStart)
        }
        if (kind == GameKind.MAGIC_PIANO && pianoTrackSelection != null) {
            lastPianoTrackId = chosenPianoTrack.id
            settingsRepo.update { it.copy(pianoSong = chosenPianoSong, pianoSpeedLevel = chosenPianoSpeed) }
        }
        if (kind != GameKind.MAGIC_PIANO && chosenDifficulty != null) {
            settingsRepo.update { it.withDifficulty(kind, chosenDifficulty) }
        }
        trailCharacterSelection = null
        pianoTrackSelection = null
        pianoPickerStep = PianoPickerStep.SONG
        segaRomPickerOpen = false
        difficultySelection = null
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
        menuView = MenuView.DETAIL
        gridFirstColumn = MenuGrid.firstColumnShowing(kind, gridFirstColumn)
        game = next
        beginPlaySession(kind)
        touchInteraction()
        notices.clear("game-start")
        publishStatus(_status.value.trackingFps)
    }

    internal fun segaStrike(action: KombatStrike) {
        (game as? RetroSonicGame)?.strike(action)
        touchInteraction()
    }

    fun retroSonicPressStart() {
        (game as? RetroSonicGame)?.pressStart()
        touchInteraction()
    }

    internal fun returnToKombatMenu() {
        val session = game as? RetroSonicGame ?: return
        if (!session.kombat) return
        if (!session.returnToModes()) {
            notices.fallback("sega-return", tr("Game menu unavailable. Choose a Sega game.",
                "منوی مبارزه در دسترس نیست. یک بازی سگا انتخاب کن."),
                "sega", "Return to mode selection", "No usable mode bookmark", "Open Sega library")
            openSegaRomPicker()
        }
        touchInteraction()
    }

    fun retroSonicReset() {
        (game as? RetroSonicGame)?.resetConsole()
        touchInteraction()
    }

    fun retroSonicSaveState(): Boolean {
        val ok = (game as? RetroSonicGame)?.saveQuickState() == true
        if (ok) segaRoms = appContext?.let(::GenesisRomLibrary)?.listRoms().orEmpty()
        touchInteraction()
        return ok
    }

    fun retroSonicLoadState(): Boolean {
        val ok = (game as? RetroSonicGame)?.loadQuickState() == true
        touchInteraction()
        return ok
    }

    fun retroSonicLoadRom(rom: GenesisRomInfo) {
        (game as? RetroSonicGame)?.loadRom(rom)
        touchInteraction()
    }

    fun stopGame() {
        flushPlaySession()
        menuView = MenuView.GRID
        gridPointer.reset()
        game?.release()
        trailCharacterSelection = null
        pianoTrackSelection = null
        pianoPickerStep = PianoPickerStep.SONG
        segaRomPickerOpen = false
        difficultySelection = null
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

    /** Opens [kind]'s page from the phone; the round still starts on a raised hand. */
    fun selectGame(kind: GameKind) = openGame(kind, SoundFx.Sfx.BROWSE)

    /** Opens [kind]'s page from a tapped or pointed-at grid card. */
    internal fun pickGame(kind: GameKind) = openGame(kind, SoundFx.Sfx.SELECT)

    private fun openGame(kind: GameKind, sfx: SoundFx.Sfx) {
        menuPage = ArcadePage.GAMES
        menuView = MenuView.DETAIL
        trailCharacterSelection = null
        pianoTrackSelection = null
        pianoPickerStep = PianoPickerStep.SONG
        segaRomPickerOpen = false
        difficultySelection = null
        selectedGame = kind
        gridFirstColumn = MenuGrid.firstColumnShowing(kind, gridFirstColumn)
        if (game?.roundFinished == true) {
            game?.release()
            game = null
        }
        touchInteraction()
        menuGestures.reset()
        sound.configure(settings)
        sound.play(sfx)
        publishStatus(_status.value.trackingFps)
    }

    /** Back to the grid of all games, with the last chosen game's column on screen. */
    internal fun showAllGames() {
        if (game != null) stopGame()
        trailCharacterSelection = null
        pianoTrackSelection = null
        pianoPickerStep = PianoPickerStep.SONG
        segaRomPickerOpen = false
        difficultySelection = null
        menuPage = ArcadePage.GAMES
        menuView = MenuView.GRID
        gridFirstColumn = MenuGrid.firstColumnShowing(selectedGame, gridFirstColumn)
        gridPointer.reset()
        menuGestures.reset()
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    /** Moves the grid [columns] columns (+1 shows the next column), wrapping infinitely in both directions. */
    internal fun scrollGrid(columns: Int) {
        touchInteraction()
        if (columns == 0 || !MenuGrid.canScroll(gridItems)) return
        when (gridPage) {
            MenuGrid.Page.GAMES -> gridFirstColumn += columns
            MenuGrid.Page.WORLDS -> worldColumn += columns
            MenuGrid.Page.RUNNERS -> runnerColumn += columns
        }
        gridPointer.clearPoint()
        sound.play(SoundFx.Sfx.BROWSE)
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
            difficultySelection != null -> cancelDifficultySelection()
            trailCharacterSelection != null -> cancelTrailCharacterSelection()
            pianoTrackSelection != null -> cancelPianoSelection()
            segaRomPickerOpen -> cancelSegaRomSelection()
            game?.roundFinished == true || menuView == MenuView.DETAIL -> showAllGames()
        }
    }

    private fun changePage(page: ArcadePage) {
        menuPage = page
        gridPointer.reset()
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
            appContext?.getSystemService(PowerManager::class.java)?.addThermalStatusListener(appContext.mainExecutor, heatListener)
            Choreographer.getInstance().postFrameCallback(this)
        }
    }

    internal fun detach(view: GameView) {
        views -= view
        if (views.isEmpty() && running) {
            running = false
            appContext?.getSystemService(PowerManager::class.java)?.removeThermalStatusListener(heatListener)
            lastFrameReceivedMs = 0L
            rosterToastMs = 0L
            rosterToastText = null
            menuGestures.reset()
            exitTracker.reset()
            proximityGuard.reset()
            sound.stopRound()
            flushPlaySession()
            Choreographer.getInstance().removeFrameCallback(this)
        }
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (!running) return
        val dtMs = if (lastFrameNanos == 0L) 16L else frameDeltaMs(lastFrameNanos, frameTimeNanos).coerceIn(0L, MAX_STEP_MS)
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
            if (!menuSuspended || now - lastFrameReceivedMs > signalGraceMs) floorBoundary.clear()
            if (menuSuspended) floorBoundary.observe(frame.poses, frame.timestampMs, s.landmarkVisibility)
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
            poseSmoother.beta = s.motionResponse
            roomPlayers = if (usesLiveRoster) poseSmoother.smooth(
                tracked, frame.timestampMs,
                keepTakeoff = game?.kind == GameKind.TRAIL_DASH || game?.kind == GameKind.ZOMBIE_STREET ||
                    (game as? RetroSonicGame)?.kombat == true,
                captureAgeMs = frame.latencyMs.coerceAtLeast(0L),
            ) else tracked
            statsFrames++
        }

        val currentGame = game
        val aspectRatio = currentFrame?.let { it.width.toFloat() / it.height.coerceAtLeast(1) } ?: (16f / 9f)
        val wasPlayerPaused = playerPaused
        if (currentGame == null || currentGame.roundFinished || !usesLiveRoster || menuSuspended) {
            players = roomPlayers
        } else {
            val eliminated = when (currentGame) {
                is GameCampaign -> currentGame.eliminatedSlots
                is ObjectiveGame -> currentGame.eliminatedSlots
                else -> emptySet()
            }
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
            if (rosterUpdate.pausedNow) {
                if (s.soundOn) sound.play(SoundFx.Sfx.WARNING)
                sound.speak(VoiceCue.PAUSED_RAISE_HAND, interrupt = true, allowDuringPause = true)
            }
            for (slot in rosterUpdate.joinedSlots) {
                if (s.soundOn) sound.play(SoundFx.Sfx.POWERUP)
                rosterToastText = tr(
                    "★ PLAYER ${slot + 1} JOINED! ★",
                    "★ ${AppLocale.playerLabel(slot)} وارد بازی شد! ★",
                )
                rosterToastColor = Palette.player(slot)
                rosterToastMs = 2_000L
            }
            for (slot in rosterUpdate.resumedSlots) {
                if (currentGame is RetroSonicGame) currentGame.reclaimControls()
                if (s.soundOn) sound.play(SoundFx.Sfx.GO)
                rosterToastText = tr(
                    "★ PLAYER ${slot + 1} RESUMED! ★",
                    "★ ${AppLocale.playerLabel(slot)} به بازی برگشت! ★",
                )
                rosterToastColor = Palette.player(slot)
                rosterToastMs = 2_000L
            }
        }

        val g = game
        val finishedBeforeUpdate = g?.roundFinished == true
        val inActiveGame = g != null && !finishedBeforeUpdate && !menuSuspended
        val previousProximity = proximityGuard.snapshot
        val wasPaused = previousProximity.isGamePaused
        val prox = proximityGuard.evaluate(
            dtMs = dtMs,
            enabled = s.pauseWhenTooClose && s.closestDepthPercent > 0 && s.maxPlayerTorsoHeight.isFinite(),
            inActiveGame = inActiveGame,
            players = players,
            rawPoses = if (now - lastFrameReceivedMs <= signalGraceMs) currentFrame?.poses.orEmpty() else emptyList(),
            maxTorsoHeight = s.maxPlayerTorsoHeight,
            aspectRatio = aspectRatio,
            floorLine = s.closestFeetPercent / 100f,
            warningMs = s.proximityDelayMs.toLong(),
            maxBodyHeight = s.maxPlayerBodyHeight,
            visibility = s.landmarkVisibility,
            freshFrame = freshFrame,
            confirmFrames = s.proximityConfirmFrames,
        )
        if (prox.showWarning != previousProximity.showWarning || wasPaused != prox.isGamePaused ||
            prox.state == ProximityState.RESUMING && previousProximity.state != prox.state) {
            // Log the trigger, not the image, positions, track IDs or body measurements.
            android.util.Log.i("PlayDistance", "state=${prox.state} cause=${prox.cause} " +
                "confirmed=${prox.confirmed} cropped=${prox.cropped} fresh=$freshFrame " +
                "floor=${s.closestFeetPercent > 0f} paused=${prox.isGamePaused}")
        }
        if (s.soundOn) {
            if (prox.playWarningCue) sound.play(SoundFx.Sfx.WARNING)
            if (prox.playResumeCue) sound.play(SoundFx.Sfx.GO)
        }
        if (!wasPaused && prox.isGamePaused && prox.cause != ProximityCause.INCOMPLETE) {
            sound.speak(VoiceCue.STEP_BACK, interrupt = true, allowDuringPause = true)
        } else if (prox.playResumeCue) {
            sound.speak(VoiceCue.SAFE_DISTANCE, interrupt = true, allowDuringPause = true)
        }
        val waitingForFirstJoin = usesLiveRoster && !menuVisible && roster.waitingForFirstPlayer
        val holdingForMissingPlayers = usesLiveRoster && !menuVisible && s.pauseWhenPlayerLeaves &&
            !roster.waitingForFirstPlayer && !roster.hasActivePlayers
        val pausedByAbsence = playerPaused || holdingForMissingPlayers
        val suspended = prox.isGamePaused || waitingForFirstJoin || pausedByAbsence || menuSuspended
        if (g is RetroSonicGame) g.suspendAudio(suspended)
        if (g != null && !suspended) {
            try {
                if (finishedBeforeUpdate) g.animateResults(dtMs)
                else {
                    g.update(dtMs, players, currentFrame?.let(::transformFor), s)
                    activeSessionDurationMs += dtMs
                }
            } catch (e: RuntimeException) {
                notices.error(
                    "game-crash",
                    tr("${g.kind.title} hit a problem and was stopped.", "بازی «${g.kind.title}» با مشکل مواجه شد و متوقف گردید."),
                    "game", "update failed", e, mapOf("game" to g.kind.name),
                )
                stopGame()
            }
            if (!finishedBeforeUpdate && g.roundFinished) {
                flushPlaySession()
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
                if (trailCharacterSelection != null || pianoTrackSelection != null || segaRomPickerOpen || difficultySelection != null ||
                    game?.roundFinished == true || menuView == MenuView.DETAIL) {
                    updateExitGesture(frame, freshFrame, now, s, fromMenu = true)
                } else exitTracker.reset()
                if (prox.state != ProximityState.CLEAR) {
                    menuGestures.reset()
                    gridPointer.reset()
                } else if (!exitTracker.isOverlayVisible) updateMenu(frame, freshFrame, now, s)
            }
        } else {
            updateExitGesture(frame, freshFrame, now, s)
        }
        val activeGame = game
        sound.setMusicPaused(suspended)
        sound.setBackgroundPlaylist(
            activeGame?.roundPlaylist(s).orEmpty(),
            hold = activeGame?.holdMusic == true,
            boostPercent = activeGame?.kind.musicBoostPercent(s),
        )
        if (statsStartMs == 0L) statsStartMs = now
        if (now - statsStartMs >= (if (onTv && !menuVisible) TV_STATS_WINDOW_MS else STATS_WINDOW_MS)) {
            publishStatus(statsFrames * 1000f / (now - statsStartMs))
            statsFrames = 0
            statsStartMs = now
        }
        // The TV shares its render thread and GPU with the phone's own picture, so that one gets only a few frames.
        val redrawPhoneMirror = !onTv || menuVisible || now - mirrorDrawnMs >= 1000L / s.tvPreviewFps - HALF_VSYNC_MS
        if (redrawPhoneMirror) mirrorDrawnMs = now
        for (v in views) {
            v.followTv()
            if (v.isTvPresentation || (redrawPhoneMirror && !v.dark)) v.refresh()
        }

        if (now - rateCheckedMs >= RATE_CHECK_MS) {
            rateCheckedMs = now
            tunePictureRate()
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun tunePictureRate() {
        views.forEach { it.tuneRate(heat) }
        val limit = (views.firstOrNull { it.isTvPresentation } ?: views.firstOrNull())?.watch?.limit
        if (limit == pictureLimit) return
        pictureLimit = limit
        when (limit) {
            null -> notices.clear(PICTURE_RATE_KEY)
            PictureLimit.HOT -> notices.fallback(
                PICTURE_RATE_KEY, tr("The phone is hot. Showing 60 pictures a second.", "گوشی داغ است. تصویر با ۶۰ فریم در ثانیه نشان داده می‌شود."),
                "display", "fast pictures", "thermal status $heat", "60 Hz",
            )
            PictureLimit.SLOW -> notices.fallback(
                PICTURE_RATE_KEY, tr("This game is too heavy for 120 pictures a second. Showing 60.", "این بازی برای ۱۲۰ فریم در ثانیه سنگین است. با ۶۰ فریم نشان داده می‌شود."),
                "display", "fast pictures", "pictures late", "60 Hz", mapOf("game" to game?.kind?.name),
            )
        }
    }

    private fun updateMenu(frame: PoseFrame?, fresh: Boolean, now: Long, settings: AppSettings) {
        val graceSeconds = if (menuGestures.active == MenuGesture.CONFIRM) {
            settings.menuRaiseGraceSeconds
        } else settings.menuTrackingGraceSeconds
        val gapMs = (graceSeconds * 1000).toLong()
        if (frame == null || lastFrameReceivedMs == 0L || now - lastFrameReceivedMs > gapMs) {
            menuGestures.reset()
            gridPointer.reset()
            return
        }
        if (!fresh) return

        // Menu directions follow the player's own hands even when the picture isn't mirrored.
        val transform = FrameTransform(GameSpace.WIDTH, GameSpace.HEIGHT, frame.width.toFloat(), frame.height.toFloat(), mirror = true)
        if (gridActive) {
            updateGrid(frame, transform, settings, gapMs)
            return
        }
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
        val inPicker = trailCharacterSelection != null || pianoTrackSelection != null || segaRomPickerOpen || difficultySelection != null
        when (command) {
            MenuGesture.CONFIRM -> when (menuPage) {
                ArcadePage.GAMES -> requestStart(selectedGame, starterTrackId = slot)
                ArcadePage.SETTINGS -> Unit
            }
            MenuGesture.PREVIOUS -> if (inPicker) browseGames(-1) else showAllGames()
            MenuGesture.NEXT -> if (inPicker) browseGames(1)
                else if (selectedGame == GameKind.TRAIL_DASH && game?.roundFinished == true) openTrailWorldPicker()
            else -> Unit
        }
    }

    private fun updateGrid(frame: PoseFrame, transform: FrameTransform, settings: AppSettings, gapMs: Long) {
        val candidates = players.mapNotNull { player ->
            if (player.isCoasting) return@mapNotNull null
            val pose = player.menuMotionPose(transform, settings.landmarkVisibility) ?: return@mapNotNull null
            GridCandidate(player.trackId, pose, abs(pose.shoulderCenter.x - GameSpace.WIDTH / 2f))
        }
        val tuning = GridTuning(
            columnFraction = settings.menuGridColumnPercent / 100f,
            rowFraction = settings.menuGridRowPercent / 100f,
            aimToleranceFraction = settings.menuGridAimTolerancePercent / 100f,
            holdMs = (settings.menuGridHoldSeconds * 1000).toLong(),
            gapMs = gapMs,
            neutralMs = (settings.menuGridNeutralSeconds * 1000).toLong(),
            centerRadius = GameSpace.WIDTH * settings.menuCenterWidthPercent / 200f,
            scrollReachFraction = settings.menuGridScrollReachPercent / 100f,
            scrollHoldMs = (settings.menuGridScrollHoldSeconds * 1000).toLong(),
            scrollCooldownMs = (settings.menuGridScrollCooldownSeconds * 1000).toLong(),
            canScrollLeft = MenuGrid.canScroll(gridItems),
            canScrollRight = MenuGrid.canScroll(gridItems),
        )
        when (val command = gridPointer.advance(candidates, frame.timestampMs, tuning)) {
            is GridCommand.Pick -> MenuGrid.indexInCell(visibleColumn, command.cell, gridItems)?.let(::pickCard)
            is GridCommand.Scroll -> scrollGrid(command.columns)
            null -> Unit
        }
    }

    internal fun browseGames(direction: Int) {
        val diff = difficultySelection
        val pianoTrack = pianoTrackSelection
        if (gridActive) {
            scrollGrid(direction)
            return
        }
        when {
            diff != null -> {
                val nextDiff = diff.offset(direction)
                difficultySelection = nextDiff
                settingsRepo.update { it.withDifficulty(selectedGame, nextDiff) }
            }
            segaRomPickerOpen -> {
                val nextRom = offsetSegaRom(segaRomSelection, direction)
                if (nextRom != null) {
                    segaRomSelection = nextRom
                    appContext?.let(::GenesisRomLibrary)?.selectRom(nextRom.id)
                }
            }
            pianoTrack != null -> {
                if (pianoPickerStep == PianoPickerStep.SPEED) {
                    val nextSpeed = pianoSpeedSelection.offset(direction)
                    pianoSpeedSelection = nextSpeed
                    settingsRepo.update { it.copy(pianoSpeedLevel = nextSpeed) }
                } else {
                    val nextTrack = offsetPianoTrack(pianoTrack, direction)
                    pianoTrackSelection = nextTrack
                    lastPianoTrackId = nextTrack.id
                    nextTrack.builtIn?.let { builtIn ->
                        settingsRepo.update { it.copy(pianoSong = builtIn) }
                    }
                }
            }
            else -> {
                selectedGame = selectedGame.offset(direction)
                gridFirstColumn = MenuGrid.firstColumnShowing(selectedGame, gridFirstColumn)
            }
        }
        game?.release()
        game = null
        touchInteraction()
        sound.play(SoundFx.Sfx.BROWSE)
        publishStatus(_status.value.trackingFps)
    }

    private fun publishStatus(fps: Float) {
        val g = game
        val screen = (views.firstOrNull { it.isTvPresentation } ?: views.firstOrNull())?.watch
        val next = EngineStatus(
            trackingFps = fps,
            latencyMs = currentFrame?.latencyMs ?: 0,
            pictureFps = screen?.perSecond ?: 0,
            pictureMs = screen?.delayMs?.roundToInt() ?: 0,
            pictureLimit = screen?.limit,
            heat = heat,
            playersSeen = players.size,
            game = g?.kind,
            summary = g?.summary(),
            selectedGame = selectedGame,
            proximityPaused = proximity.isGamePaused,
            playerPaused = playerPaused,
            trailCharacterSelection = trailCharacterSelection,
            pianoTrackSelection = pianoTrackSelection,
            pianoSpeedSelection = pianoSpeedSelection,
            pianoPickerStep = pianoPickerStep,
            segaRomPickerOpen = segaRomPickerOpen,
            segaRomSelection = segaRomSelection,
            segaRomCount = allSegaRoms().size,
            difficultySelection = difficultySelection,
            nextTrailStart = nextTrailStart,
            trailStart = selectedTrailStart,
            choosingTrailWorld = choosingTrailWorld && trailCharacterSelection != null,
            retryLevel = retryLevel,
            menuPage = menuPage,
            canGoBackInMenu = menuVisible && (menuView == MenuView.DETAIL || trailCharacterSelection != null ||
                pianoTrackSelection != null || segaRomPickerOpen || difficultySelection != null),
        )
        if (next == _status.value) return
        _status.value = next
        // The panel beside the phone's picture redraws the same window now. Twice in a row would hold up the TV.
        mirrorDrawnMs = SystemClock.uptimeMillis()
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
            when {
                fromMenu -> {
                    sound.play(SoundFx.Sfx.SELECT)
                    goBackInMenu()
                }
                game?.kind == GameKind.RETRO_SONIC -> openSegaRomPicker()
                else -> {
                    sound.play(SoundFx.Sfx.SELECT)
                    stopGame()
                }
            }
        }
    }

    private companion object {
        /** Cap on one simulation step so a stalled frame doesn't teleport bubbles. */
        const val MAX_STEP_MS = 100L
        const val HALF_VSYNC_MS = 8L
        const val STATS_WINDOW_MS = 500L
        /** Redrawing the phone's panel takes time from the picture on the TV. */
        const val TV_STATS_WINDOW_MS = 2_000L
        const val RATE_CHECK_MS = 1_000L
        const val PICTURE_RATE_KEY = "picture-rate"
    }
}

/** Quantize timestamps before subtraction so fractional milliseconds carry into the next frame. */
internal fun frameDeltaMs(previousNs: Long, currentNs: Long): Long =
    currentNs / 1_000_000L - previousNs / 1_000_000L

/** Clamps tracker slots during an active game to both the Settings limit and the game's supported capacity. */
internal fun effectiveTrackerMaxSlots(settingsMaxPlayers: Int, activeGame: Game?): Int {
    if (activeGame == null || activeGame.roundFinished) return settingsMaxPlayers
    val kindLimit = activeGame.kind.playerLimit(settingsMaxPlayers)
    val gameSlots = activeGame.summary().scores.size
    return if (gameSlots > 0) minOf(kindLimit, gameSlots) else kindLimit
}

internal enum class MenuView { GRID, DETAIL }
