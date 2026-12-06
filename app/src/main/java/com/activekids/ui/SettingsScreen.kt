package com.activekids.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.activekids.game.GameKind
import com.activekids.game.difficultyFor
import com.activekids.game.withDifficulty
import com.activekids.settings.AnalysisResolution
import com.activekids.settings.AppSettings
import com.activekids.settings.CameraChoice
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import com.activekids.settings.NumberSpec
import com.activekids.settings.PoseBackend
import com.activekids.settings.PoseModel
import com.activekids.settings.Processor
import com.activekids.settings.SettingSpecs
import com.activekids.settings.SettingsRepository
import com.activekids.settings.TaekwondoBelt
import com.activekids.settings.WorkoutDuration
import com.activekids.settings.YogaDuration

private val SettingsBackground = Color(0xFF0D182A)
private val SettingsCard = Color(0xFF20324D)
private val SettingsText = Color(0xFFF7FAFF)
private val SettingsHelp = Color(0xFFDAE6F8)
private val SettingsAccent = Color(0xFF9ED4FF)
private val SettingsControl = Color(0xFF405A7E)

private enum class SettingsCategory(val title: String, val description: String) {
    GESTURES("Hands-free game menu", "Arm reach, gesture hold time, and how to exit"),
    GAMES("Game rules", "Difficulty, round length, goals, and individual games"),
    CAMERA("Camera & tracking", "Play zone, camera, and body detection"),
    DISPLAY("Display & sound", "Camera picture, skeletons, music, and effects"),
}

@Composable
fun SettingsScreen(repo: SettingsRepository, onBack: () -> Unit) {
    val s by repo.settings.collectAsStateWithLifecycle()
    var category by rememberSaveable { mutableStateOf<SettingsCategory?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val update: ((AppSettings) -> AppSettings) -> Unit = { error = repo.update(it) }
    val back = { if (category == null) onBack() else category = null }
    BackHandler(onBack = back)

    Column(Modifier.fillMaxSize().background(SettingsBackground).padding(horizontal = 24.dp, vertical = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = back) { Text("← Back") }
            Spacer(Modifier.width(16.dp))
            Text(category?.title ?: "Settings", color = SettingsText,
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        key(category) {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f),
                contentPadding = PaddingValues(vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (category == null) {
                    SettingsCategory.entries.forEach { choice ->
                        item(choice.name) {
                            Surface(
                                onClick = { category = choice },
                                modifier = Modifier.fillMaxWidth(),
                                shape = RoundedCornerShape(16.dp),
                                color = SettingsCard,
                                contentColor = SettingsText,
                            ) {
                                Row(
                                    Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        Text(choice.title, style = MaterialTheme.typography.titleMedium)
                                        Text(choice.description, color = SettingsText.copy(alpha = 0.78f))
                                    }
                                    Text("›", color = SettingsAccent, style = MaterialTheme.typography.headlineSmall)
                                }
                            }
                        }
                    }
                    item {
                        OutlinedButton(onClick = { error = repo.resetToDefaults() }) { Text("Reset to defaults") }
                    }
                }
                if (category == SettingsCategory.CAMERA) {
                    item { Section("Camera") }
                    item { ChoiceRow("Camera", CameraChoice.entries, s.camera, { it.label }) { v -> update { it.copy(camera = v) } } }
                    item { ChoiceRow("Resolution", AnalysisResolution.entries, s.resolution, { it.label }) { v -> update { it.copy(resolution = v) } } }
                    SettingSpecs.power.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section("Play zone & eye safety") }
                    item("pauseWhenTooClose") {
                        SwitchRow(
                            label = "Eye-safety pause when too close",
                            checked = s.pauseWhenTooClose,
                            help = if (s.closestDepthPercent > 0) {
                                "Pauses the game with a step-back warning whenever a kid gets too close to the TV/camera, then resumes automatically once they step back."
                            } else {
                                "Pauses the game with a step-back warning whenever a kid gets too close to the TV/camera, then resumes automatically once they step back. (Currently inactive while Closest distance limit is Off.)"
                            },
                        ) { v -> update { it.copy(pauseWhenTooClose = v) } }
                    }
                    item("pauseWhenPlayerLeaves") {
                        SwitchRow(
                            label = "Auto-pause when player leaves",
                            checked = s.pauseWhenPlayerLeaves,
                            help = "Pauses the game instead of ending the round when all active players leave the camera view. Step back in and raise one hand to continue right where you left off.",
                        ) { v -> update { it.copy(pauseWhenPlayerLeaves = v) } }
                    }
                    item(SettingSpecs.playerLossTolerance.key) { NumberRow(SettingSpecs.playerLossTolerance, s, update) }
                    item("showPlayerDividerLines") {
                        SwitchRow(
                            label = "Show player divider lines",
                            checked = s.showPlayerDividerLines,
                            help = "Draws virtual separating lines between players in all games so each player knows their play area.",
                        ) { v -> update { it.copy(showPlayerDividerLines = v) } }
                    }
                    item("showDepthZoneGuides") {
                        SwitchRow(
                            label = "Show depth & play-zone lines",
                            checked = s.showDepthZoneGuides,
                            help = "Draws the play-zone floor mat, far detection limit, closest-distance line, side edges, and live step-back alerts.",
                        ) { v -> update { it.copy(showDepthZoneGuides = v) } }
                    }
                    SettingSpecs.playZone.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section("Body tracking") }
                    item { ChoiceRow("Tracking engine", PoseBackend.entries, s.poseBackend, { it.label }) { v -> update { it.copy(poseBackend = v) } } }
                    if (s.poseBackend == PoseBackend.MEDIAPIPE) {
                        item { ChoiceRow("Model", PoseModel.entries, s.model, { it.label }) { v -> update { it.copy(model = v) } } }
                    }
                    item { ChoiceRow("Run on", Processor.entries, s.processor, { it.label }) { v -> update { it.copy(processor = v) } } }
                    SettingSpecs.tracking.forEach { spec ->
                        item(spec.key) { NumberRow(spec, s, update) }
                        if (spec.key == "maxPlayers") {
                            item("prioritizeSmallerBodies") {
                                SwitchRow(
                                    label = "Prioritize kids (smaller bodies)",
                                    checked = s.prioritizeSmallerBodies,
                                    help = "Prefer players in the center play zone, giving smaller bodies (kids) priority first.",
                                ) { v -> update { it.copy(prioritizeSmallerBodies = v) } }
                            }
                        }
                    }
                    item {
                        ChoiceRow("Play with (hands, feet & butt)", LimbInputMode.entries, s.limbInputMode, { it.label }) { v ->
                            update { it.copy(limbInputMode = v) }
                        }
                    }
                }
                if (category == SettingsCategory.GAMES) {
                    item { Section("Game difficulty") }
                    item {
                        ChoiceRow(
                            "Set all games",
                            GameDifficulty.entries,
                            null,
                            { it.label },
                        ) { v -> update { it.withAllDifficulties(v) } }
                    }
                    GameKind.entries.forEach { kind ->
                        item("diff_${kind.name}") {
                            ChoiceRow(kind.title, GameDifficulty.entries, s.difficultyFor(kind), { it.label }) { v ->
                                update { it.withDifficulty(kind, v) }
                            }
                        }
                    }
                }
                if (category == SettingsCategory.GESTURES || category == SettingsCategory.GAMES) {
                    val sections = if (category == SettingsCategory.GESTURES) {
                        listOf("Hands-free game menu" to SettingSpecs.gestureMenu)
                    } else listOf(
                        "All games" to SettingSpecs.round,
                        "Round goals" to SettingSpecs.goals,
                        "Bubble Pop" to SettingSpecs.bubblePop,
                        "Trail Dash" to SettingSpecs.trailDash,
                    ) + SettingSpecs.partyGames
                    for ((title, specs) in sections) {
                        if (category == SettingsCategory.GAMES) item { Section(title) }
                        if (title == "Zombie Street") {
                            item("zombieTrackingTimeoutEnabled") {
                                SwitchRow("End after tracking loss", s.zombieTrackingTimeoutEnabled,
                                    "When enabled, uses the Time to return setting. When off, the level stays paused.") { v ->
                                    update { it.copy(zombieTrackingTimeoutEnabled = v) }
                                }
                            }
                            item("zombieManualReload") {
                                SwitchRow("Manual reload", s.zombieManualReload,
                                    "Hop to reload on any difficulty. When off, an empty gun reloads automatically.") { v ->
                                    update { it.copy(zombieManualReload = v) }
                                }
                            }
                        }
                        specs.forEach { spec ->
                            if (spec.key == "exitHoldSeconds") {
                                item("exitGestureEnabled") {
                                    SwitchRow("Cross arms (X) to exit game", s.exitGestureEnabled) { v ->
                                        update { it.copy(exitGestureEnabled = v) }
                                    }
                                }
                            }
                            if (spec.key == "minimumWinSeconds") {
                                item("playFullRound") {
                                    SwitchRow(
                                        label = "Play full round after goal",
                                        checked = s.playFullRound,
                                        help = "Keep playing until the round timer finishes even after reaching the goal, so kids can enjoy the whole game and chase 3 stars.",
                                    ) { v ->
                                        update { it.copy(playFullRound = v) }
                                    }
                                }
                            }
                            if (spec.key != "minimumWinSeconds" || !s.playFullRound) {
                                item(spec.key) { NumberRow(spec, s, update) }
                            }
                        }
                    }
                }
                if (category == SettingsCategory.GAMES) {
                    item { Section("Yoga sessions") }
                    item { ChoiceRow("Yoga Flow duration", YogaDuration.entries, s.yogaSessionDuration, { it.label }) { v -> update { it.copy(yogaSessionDuration = v) } } }
                    SettingSpecs.yogaSessions.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section("Morning Workout") }
                    item { ChoiceRow("Workout duration", WorkoutDuration.entries, s.workoutDuration, { it.label }) { v -> update { it.copy(workoutDuration = v) } } }
                    SettingSpecs.morningWorkout.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }

                    item { Section("Taekwondo Dojo") }
                    item { ChoiceRow("Belt curriculum", TaekwondoBelt.entries, s.taekwondoBelt, { it.label }) { v -> update { it.copy(taekwondoBelt = v) } } }
                    SettingSpecs.taekwondo.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                }
                if (category == SettingsCategory.DISPLAY) {
                    item { SwitchRow("Show camera picture", s.showCameraPicture) { v -> update { it.copy(showCameraPicture = v) } } }
                    if (s.showCameraPicture) {
                        item(SettingSpecs.cameraBrightnessPercent.key) { NumberRow(SettingSpecs.cameraBrightnessPercent, s, update) }
                    }
                    item {
                        SwitchRow("Show player skeletons", s.showSkeleton, "See which players are controlling the game, even with the camera picture off.") { v ->
                            update { it.copy(showSkeleton = v) }
                        }
                    }
                    if (s.showSkeleton) {
                        item(SettingSpecs.skeletonOpacityPercent.key) { NumberRow(SettingSpecs.skeletonOpacityPercent, s, update) }
                    }
                    item(SettingSpecs.sceneryOpacityPercent.key) { NumberRow(SettingSpecs.sceneryOpacityPercent, s, update) }
                    item { SwitchRow("Mirror picture (like a mirror)", s.mirrorView) { v -> update { it.copy(mirrorView = v) } } }
                    item { SwitchRow("Sound effects", s.soundOn) { v -> update { it.copy(soundOn = v) } } }
                    item { SwitchRow("Background music", s.musicOn) { v -> update { it.copy(musicOn = v) } } }
                    SettingSpecs.audio.forEach { spec -> item(spec.key) { NumberRow(spec, s, update) } }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) {
    Text(title, color = SettingsAccent, style = MaterialTheme.typography.titleLarge,
        fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp))
}

@Composable
private fun SettingCard(content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
        color = SettingsCard, contentColor = SettingsText,
    ) {
        Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            content()
        }
    }
}

@Composable
private fun <T> ChoiceRow(label: String, options: List<T>, selected: T?, name: (T) -> String, onSelect: (T) -> Unit) {
    SettingCard {
        Text(label, fontWeight = FontWeight.SemiBold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { option ->
                FilterChip(
                    selected = option == selected,
                    onClick = { onSelect(option) },
                    label = { Text(name(option)) },
                    colors = FilterChipDefaults.filterChipColors(
                        containerColor = SettingsControl, labelColor = SettingsText,
                        selectedContainerColor = SettingsAccent, selectedLabelColor = SettingsBackground,
                    ),
                )
            }
        }
    }
}

@Composable
private fun NumberRow(spec: NumberSpec, s: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    val stored = spec.read(s)
    // Local value while dragging; saved when the finger lifts.
    var dragging by remember(stored) { mutableStateOf(stored) }
    SettingCard {
        Row {
            Text(spec.label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Text(spec.display(dragging), color = SettingsAccent, fontWeight = FontWeight.SemiBold)
        }
        Text(spec.help, color = SettingsHelp, style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = dragging,
            onValueChange = { dragging = spec.snap(it) },
            onValueChangeFinished = { update { cur -> spec.write(cur, dragging) } },
            valueRange = spec.min..spec.max,
            steps = spec.sliderSteps.coerceAtLeast(0),
            colors = SliderDefaults.colors(
                thumbColor = SettingsAccent, activeTrackColor = SettingsAccent, inactiveTrackColor = SettingsControl,
                activeTickColor = SettingsBackground, inactiveTickColor = SettingsHelp,
            ),
        )
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, help: String? = null, onChange: (Boolean) -> Unit) {
    SettingCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
            Switch(
                checked = checked, onCheckedChange = onChange,
                colors = SwitchDefaults.colors(
                    checkedTrackColor = SettingsAccent, checkedThumbColor = SettingsBackground,
                    uncheckedTrackColor = SettingsControl, uncheckedThumbColor = SettingsHelp, uncheckedBorderColor = SettingsHelp,
                ),
            )
        }
        if (help != null) {
            Text(help, color = SettingsHelp, style = MaterialTheme.typography.bodyMedium)
        }
    }
}
