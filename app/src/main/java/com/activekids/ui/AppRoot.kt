package com.activekids.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.activekids.ActiveKidsApp
import com.activekids.BuildConfig
import com.activekids.core.Notice
import com.activekids.core.NoticeLevel
import com.activekids.display.TvDisplayController.TvState
import com.activekids.game.ArcadePage
import com.activekids.game.EngineStatus
import com.activekids.game.GameKind
import com.activekids.game.GameView
import com.activekids.game.difficultyFor
import com.activekids.game.withDifficulty
import com.activekids.pose.CameraController
import com.activekids.pose.PoseTracker
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import com.activekids.settings.PianoSong
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.TaekwondoBelt
import com.activekids.settings.WorkoutDuration
import com.activekids.settings.YogaDuration
import kotlinx.coroutines.flow.StateFlow

@Composable
fun AppRoot(
    app: ActiveKidsApp,
    permission: StateFlow<CameraPermission>,
    cameraStatus: StateFlow<CameraController.Status>,
    trackerStatus: StateFlow<PoseTracker.Status>,
    tvState: StateFlow<TvState>,
    onRequestPermission: () -> Unit,
    simStatus: StateFlow<Boolean>? = null,
    onToggleSim: (() -> Unit)? = null,
) {
    val perm by permission.collectAsStateWithLifecycle()
    val menu by app.engine.status.collectAsStateWithLifecycle()
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        if (perm == CameraPermission.DENIED) {
            PermissionScreen(onRequestPermission)
        } else {
            BackHandler(enabled = menu.menuPage == ArcadePage.GAMES && menu.canGoBackInMenu) {
                app.engine.goBackInMenu()
            }
            Box(Modifier.fillMaxSize()) {
                HomeScreen(app, cameraStatus, trackerStatus, tvState, onOpenSettings = app.engine::openSettings, simStatus = simStatus, onToggleSim = onToggleSim)
                if (menu.menuPage == ArcadePage.SETTINGS) {
                    Surface(Modifier.fillMaxSize()) {
                        SettingsScreen(app.settings, onBack = app.engine::closeSettings)
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionScreen(onRequestPermission: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Active Kids needs the camera", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(12.dp))
        Text(
            "The camera sees players' movements. Video is processed on this phone only and is never saved or uploaded.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequestPermission) { Text("Allow camera") }
    }
}

@Composable
private fun HomeScreen(
    app: ActiveKidsApp,
    cameraStatus: StateFlow<CameraController.Status>,
    trackerStatus: StateFlow<PoseTracker.Status>,
    tvState: StateFlow<TvState>,
    onOpenSettings: () -> Unit,
    simStatus: StateFlow<Boolean>? = null,
    onToggleSim: (() -> Unit)? = null,
) {
    val tv by tvState.collectAsStateWithLifecycle()
    val cam by cameraStatus.collectAsStateWithLifecycle()
    val trk by trackerStatus.collectAsStateWithLifecycle()
    val engine by app.engine.status.collectAsStateWithLifecycle()
    val notices by app.notices.items.collectAsStateWithLifecycle()
    val simRunning = if (simStatus != null) simStatus.collectAsStateWithLifecycle().value else false
    var panelHidden by rememberSaveable { mutableStateOf(true) }
    val showPanel = tv.connected || !panelHidden

    Row(Modifier.fillMaxSize()) {
        if (showPanel) {
            Column(
                Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Active Kids", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                val currentSettings by app.settings.settings.collectAsStateWithLifecycle()
                val difficulty = engine.difficultySelection
                val character = engine.trailCharacterSelection
                val pianoSong = engine.pianoSongSelection
                if (difficulty != null) {
                    Text("${engine.selectedGame.title} — Difficulty", style = MaterialTheme.typography.titleMedium)
                    SettingDropdownRow(
                        label = "Difficulty",
                        options = GameDifficulty.entries,
                        selectedLabel = difficulty.label,
                        isSelected = { it == difficulty },
                        optionLabel = { it.label },
                        onSelect = app.engine::selectDifficulty,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { app.engine.browseGames(-1) }) { Text("Easier") }
                        OutlinedButton(onClick = { app.engine.browseGames(1) }) { Text("Harder") }
                    }
                    Button(onClick = { app.engine.startGame(engine.selectedGame) }) {
                        Text("Play ${engine.selectedGame.title} (${difficulty.shortLabel})")
                    }
                    TextButton(onClick = app.engine::cancelDifficultySelection) { Text("Back") }
                } else if (character != null) {
                    Text("Trail Dash runner", style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { app.engine.browseGames(-1) }) { Text("Previous") }
                        OutlinedButton(onClick = { app.engine.browseGames(1) }) { Text("Next") }
                    }
                    Button(onClick = { app.engine.startGame(GameKind.TRAIL_DASH) }) { Text("Next: Pick Difficulty (${character.title})") }
                    TextButton(onClick = app.engine::cancelTrailCharacterSelection) { Text("Back to games") }
                } else if (pianoSong != null) {
                    Text("Magic Piano — Song & Speed", style = MaterialTheme.typography.titleMedium)
                    SettingDropdownRow(
                        label = "Song",
                        options = PianoSong.entries,
                        selectedLabel = pianoSong.title,
                        isSelected = { it == pianoSong },
                        optionLabel = { "${it.title} (${it.artist})" },
                        onSelect = app.engine::selectPianoSong,
                    )
                    SettingDropdownRow(
                        label = "Speed",
                        options = PianoSpeedLevel.entries,
                        selectedLabel = engine.pianoSpeedSelection.label,
                        isSelected = { it == engine.pianoSpeedSelection },
                        optionLabel = { "${it.label} (${"%.2f".format(it.speedMultiplier)}×)" },
                        onSelect = app.engine::selectPianoSpeed,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { app.engine.browseGames(-1) }) { Text("Prev") }
                        OutlinedButton(onClick = { app.engine.browseGames(1) }) { Text("Next") }
                    }
                    Button(onClick = app.engine::startPianoNow) { Text("Play ${pianoSong.title} (${engine.pianoSpeedSelection.shortLabel})") }
                    TextButton(onClick = app.engine::cancelPianoSelection) { Text("Back") }
                } else GameCard(
                    engine, engine.selectedGame,
                    yogaDuration = currentSettings.yogaSessionDuration,
                    onYogaDurationChange = { dur -> app.settings.update { it.copy(yogaSessionDuration = dur) } },
                    workoutDuration = currentSettings.workoutDuration,
                    onWorkoutDurationChange = { dur -> app.settings.update { it.copy(workoutDuration = dur) } },
                    taekwondoBelt = currentSettings.taekwondoBelt,
                    onTaekwondoBeltChange = { belt -> app.settings.update { it.copy(taekwondoBelt = belt) } },
                    pianoSong = currentSettings.pianoSong,
                    onPianoSongChange = { song -> app.settings.update { it.copy(pianoSong = song) } },
                    pianoSpeedLevel = currentSettings.pianoSpeedLevel,
                    onPianoSpeedLevelChange = { speed -> app.settings.update { it.copy(pianoSpeedLevel = speed) } },
                    difficulty = currentSettings.difficultyFor(engine.selectedGame),
                    onDifficultyChange = { diff ->
                        app.settings.update { it.withDifficulty(engine.selectedGame, diff) }
                    },
                    limbInputMode = currentSettings.limbInputMode,
                    onLimbInputModeChange = { mode -> app.settings.update { it.copy(limbInputMode = mode) } },
                    freezeTolerancePercent = currentSettings.freezeTolerancePercent,
                    freezeReactionSeconds = currentSettings.freezeReactionSeconds,
                    onFreezePresetChange = { tol, react ->
                        app.settings.update { it.copy(freezeTolerancePercent = tol, freezeReactionSeconds = react) }
                    },
                    onSelect = app.engine::selectGame,
                    onStart = app.engine::startGame, onStop = app.engine::stopGame,
                    onRestartTrail = app.engine::restartTrailFromBeginning,
                )
                NoticeList(notices, onDismiss = app.notices::clear)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text("Settings", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!tv.connected) {
                        OutlinedButton(
                            onClick = { panelHidden = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text("Full screen", maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (BuildConfig.DEBUG && onToggleSim != null) {
                    OutlinedButton(onClick = onToggleSim) {
                        Text(if (simRunning) "Stop Sim Players" else "Sim Players")
                    }
                }
                StatusCard(tv, cam, trk, engine)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            // When a TV is connected this is a live preview of what the TV shows.
            AndroidView(factory = { GameView(it, app.engine) }, modifier = Modifier.fillMaxSize())
            // Preview capture (debug builds) records the bare game screen, so the chip stays out of the frame.
            if (!showPanel && !app.engine.previewCapture) {
                Box(
                    Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 46.dp)
                        .background(Color(0x990D182A), RoundedCornerShape(10.dp))
                        .clickable { panelHidden = false }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                ) { Text("Phone controls", color = Color(0xFFDCE8FA), fontSize = 11.sp) }
            }
        }
    }
}

@Composable
private fun StatusCard(tv: TvState, cam: CameraController.Status, trk: PoseTracker.Status, engine: EngineStatus) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StatusLine(
                "TV",
                if (tv.connected) "${tv.name} (${tv.size})" else "Not connected. Plug in a USB-C → HDMI adapter. The game shows on this phone for now.",
                ok = tv.connected,
            )
            val zoom = cam.zoomRatio?.let { " · %.2f×".format(it) } ?: ""
            StatusLine("Camera", cam.label + zoom + (cam.resolution?.let { " · $it" } ?: ""), ok = cam.active)
            val tracking = when {
                trk.failed -> "Failed to start"
                !trk.ready -> "Starting…"
                else -> {
                    val engineName = when (trk.backend) {
                        com.activekids.settings.PoseBackend.YOLO26_LITERT -> "yolo26n"
                        else -> "mediapipe ${trk.model?.name?.lowercase() ?: ""}".trim()
                    }
                    "$engineName on ${trk.processorInUse?.name ?: trk.processorInUse?.label} · %.0f fps · %d ms".format(engine.trackingFps, engine.latencyMs)
                }
            }
            StatusLine("Tracking", tracking, ok = trk.ready && !trk.failed)
            StatusLine("Players", engine.playersSeen.toString(), ok = engine.playersSeen > 0)
        }
    }
}

@Composable
private fun StatusLine(label: String, value: String, ok: Boolean) {
    Row {
        Text(if (ok) "● " else "○ ", color = if (ok) Color(0xFF4ADE80) else WarningColor)
        Text("$label: ", fontWeight = FontWeight.SemiBold)
        Text(value)
    }
}

@Composable
private fun GameCard(
    engine: EngineStatus,
    selected: GameKind,
    yogaDuration: YogaDuration,
    onYogaDurationChange: (YogaDuration) -> Unit,
    workoutDuration: WorkoutDuration,
    onWorkoutDurationChange: (WorkoutDuration) -> Unit,
    taekwondoBelt: TaekwondoBelt,
    onTaekwondoBeltChange: (TaekwondoBelt) -> Unit,
    pianoSong: PianoSong,
    onPianoSongChange: (PianoSong) -> Unit,
    pianoSpeedLevel: PianoSpeedLevel,
    onPianoSpeedLevelChange: (PianoSpeedLevel) -> Unit,
    difficulty: GameDifficulty,
    onDifficultyChange: (GameDifficulty) -> Unit,
    limbInputMode: LimbInputMode,
    onLimbInputModeChange: (LimbInputMode) -> Unit,
    freezeTolerancePercent: Float,
    freezeReactionSeconds: Float,
    onFreezePresetChange: (Float, Float) -> Unit,
    onSelect: (GameKind) -> Unit,
    onStart: (GameKind) -> Unit,
    onStop: () -> Unit,
    onRestartTrail: () -> Unit,
) {
    val running = engine.game
    if (running != null) {
        val summary = engine.summary
        Card {
            Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(running.title, style = MaterialTheme.typography.titleLarge)
                if (summary != null) {
                    val timeLabel = when {
                        summary.secondsLeft >= 60 -> "${summary.secondsLeft / 60}:${"%02d".format(summary.secondsLeft % 60)}"
                        summary.secondsLeft > 0 -> "${summary.secondsLeft}s"
                        else -> null
                    }
                    Text(if (timeLabel != null) "${summary.phase} · $timeLabel" else summary.phase)
                    if (engine.proximityPaused) {
                        Text(
                            "⚠ Paused — player too close to TV/camera",
                            color = WarningColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (engine.playerPaused) {
                        Text(
                            "⏸ Tracking paused — face the camera & raise one hand to continue",
                            color = WarningColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(summary.scores.mapIndexed { i, s -> "P${i + 1}: $s" }.joinToString("   "))
                    summary.goal?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
                }
                val retryZone = engine.retryTrailZone
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onStart(running) }) {
                        Text(when {
                            retryZone != null -> "Retry zone ${retryZone.ordinal + 1}"
                            engine.retryZombieBuilding -> "Retry building"
                            else -> "Play again"
                        })
                    }
                    OutlinedButton(onClick = onStop) { Text("Games") }
                }
                if (retryZone != null) {
                    TextButton(onClick = onRestartTrail) { Text("Restart run") }
                }
            }
        }
        return
    }
    var choosing by remember { mutableStateOf(false) }
    Card {
        Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(selected.title, style = MaterialTheme.typography.titleLarge)
            Text(selected.description, style = MaterialTheme.typography.bodyMedium)
            SettingDropdownRow(
                label = "Difficulty",
                options = GameDifficulty.entries,
                selectedLabel = difficulty.label,
                isSelected = { it == difficulty },
                optionLabel = { it.label },
                onSelect = onDifficultyChange,
            )
            if (selected.supportsLimbMode) {
                SettingDropdownRow(
                    label = "Play with",
                    options = LimbInputMode.entries,
                    selectedLabel = limbInputMode.label,
                    isSelected = { it == limbInputMode },
                    optionLabel = { it.label },
                    onSelect = onLimbInputModeChange,
                )
            }
            if (selected == GameKind.YOGA_FLOW) {
                SettingDropdownRow(
                    label = "Duration",
                    options = YogaDuration.entries,
                    selectedLabel = yogaDuration.label,
                    isSelected = { it == yogaDuration },
                    optionLabel = { it.label },
                    onSelect = onYogaDurationChange,
                )
            }
            if (selected == GameKind.MORNING_WORKOUT) {
                SettingDropdownRow(
                    label = "Duration",
                    options = WorkoutDuration.entries,
                    selectedLabel = workoutDuration.label,
                    isSelected = { it == workoutDuration },
                    optionLabel = { it.label },
                    onSelect = onWorkoutDurationChange,
                )
            }
            if (selected == GameKind.TAEKWONDO_DOJO) {
                SettingDropdownRow(
                    label = "Belt",
                    options = TaekwondoBelt.entries,
                    selectedLabel = taekwondoBelt.shortLabel,
                    isSelected = { it == taekwondoBelt },
                    optionLabel = { it.label },
                    onSelect = onTaekwondoBeltChange,
                )
            }
            if (selected == GameKind.MAGIC_PIANO) {
                SettingDropdownRow(
                    label = "Song",
                    options = PianoSong.entries,
                    selectedLabel = pianoSong.title,
                    isSelected = { it == pianoSong },
                    optionLabel = { "${it.title} (${it.artist})" },
                    onSelect = onPianoSongChange,
                )
                SettingDropdownRow(
                    label = "Speed",
                    options = PianoSpeedLevel.entries,
                    selectedLabel = pianoSpeedLevel.label,
                    isSelected = { it == pianoSpeedLevel },
                    optionLabel = { "${it.label} (${"%.2f".format(it.speedMultiplier)}×)" },
                    onSelect = onPianoSpeedLevelChange,
                )
            }
            if (selected == GameKind.FREEZE_DANCE) {
                val presets = remember {
                    listOf(
                        Triple("Relaxed", 65f, 1.0f),
                        Triple("Normal", 40f, 0.75f),
                        Triple("Strict", 25f, 0.45f),
                    )
                }
                val activePreset = presets.firstOrNull { kotlin.math.abs(freezeTolerancePercent - it.second) < 1f }
                Text(
                    "Tolerance: ${freezeTolerancePercent.toInt()}% · Stop time: ${"%.2f".format(freezeReactionSeconds)}s",
                    style = MaterialTheme.typography.labelMedium,
                )
                SettingDropdownRow(
                    label = "Sensitivity",
                    options = presets,
                    selectedLabel = activePreset?.first ?: "Custom (${freezeTolerancePercent.toInt()}%)",
                    isSelected = { it == activePreset },
                    optionLabel = { "${it.first} (${it.second.toInt()}% · ${"%.2f".format(it.third)}s)" },
                    onSelect = { (_, tol, react) -> onFreezePresetChange(tol, react) },
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onStart(selected) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Text("Start", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.weight(1.25f)) {
                    OutlinedButton(
                        onClick = { choosing = true },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Text("Choose game ▾", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(expanded = choosing, onDismissRequest = { choosing = false }) {
                        GameKind.entries.forEach { kind ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        if (kind == selected) "✓ ${kind.title}" else kind.title,
                                        fontWeight = if (kind == selected) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                                onClick = {
                                    onSelect(kind)
                                    choosing = false
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun <T> SettingDropdownRow(
    label: String,
    options: List<T>,
    selectedLabel: String,
    isSelected: (T) -> Boolean,
    optionLabel: (T) -> String,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(0.38f),
        )
        Box(Modifier.weight(0.62f)) {
            OutlinedButton(
                onClick = { expanded = true },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        selectedLabel,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text("▾")
                }
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                options.forEach { option ->
                    val chosen = isSelected(option)
                    DropdownMenuItem(
                        text = {
                            Text(
                                if (chosen) "✓ ${optionLabel(option)}" else optionLabel(option),
                                fontWeight = if (chosen) FontWeight.Bold else FontWeight.Normal,
                            )
                        },
                        onClick = {
                            onSelect(option)
                            expanded = false
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun NoticeList(notices: List<Notice>, onDismiss: (String) -> Unit) {
    notices.forEach { n ->
        val color = when (n.level) {
            NoticeLevel.ERROR -> MaterialTheme.colorScheme.error
            NoticeLevel.WARNING -> WarningColor
            NoticeLevel.INFO -> MaterialTheme.colorScheme.primary
        }
        Card(colors = CardDefaults.cardColors(containerColor = color.copy(alpha = 0.16f))) {
            Row(Modifier.padding(start = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    (if (n.fallback) "Fallback: " else "") + n.message,
                    color = color,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onDismiss(n.key) }) { Text("Dismiss") }
            }
        }
    }
}
