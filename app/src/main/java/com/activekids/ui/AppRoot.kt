package com.activekids.ui

import android.app.Activity
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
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
import com.activekids.game.motion.TrailZone
import com.activekids.game.motion.TrailCharacter
import com.activekids.game.motion.trailStartLabel
import com.activekids.game.ArcadePage
import com.activekids.game.EngineStatus
import com.activekids.game.GameKind
import com.activekids.game.GameView
import com.activekids.game.difficultyFor
import com.activekids.game.motion.GenesisRomInfo
import com.activekids.game.motion.KombatStrike
import com.activekids.game.motion.isKombat
import com.activekids.game.motion.GenesisRomLibrary
import com.activekids.game.motion.SegaCoverArt
import com.activekids.game.withDifficulty
import com.activekids.i18n.AppLanguage
import com.activekids.display.PictureLimit
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.CameraController
import com.activekids.pose.PoseTracker
import com.activekids.settings.CustomPianoSong
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack
import com.activekids.settings.TaekwondoBelt
import com.activekids.settings.YouTubeImportState
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun AppRoot(
    app: ActiveKidsApp,
    permission: StateFlow<CameraPermission>,
    cameraStatus: StateFlow<CameraController.Status>,
    trackerStatus: StateFlow<PoseTracker.Status>,
    tvState: StateFlow<TvState>,
    phoneResting: StateFlow<Boolean>,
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
                        SettingsScreen(app.settings, app.playStats, app.engine::floorLineNow, onBack = app.engine::closeSettings)
                    }
                }
                RestScreen(phoneResting)
            }
        }
    }
}

/** Black pixels of the phone give off no light and hardly any heat. The touch that lights it up does nothing else. */
@Composable
private fun RestScreen(phoneResting: StateFlow<Boolean>) {
    val resting by phoneResting.collectAsStateWithLifecycle()
    AnimatedVisibility(resting, enter = fadeIn(tween(700)), exit = fadeOut(tween(150))) {
        Box(
            Modifier.fillMaxSize().background(Color.Black).pointerInput(Unit) { detectTapGestures { } },
            contentAlignment = Alignment.Center,
        ) {
            Text(tr("Touch for controls", "برای کنترل‌ها صفحه را لمس کن"), color = Color(0xFFB8C4D6), fontSize = 14.sp)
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
        Text(
            tr("Active Kids needs the camera", "اکتیو کیدز به دوربین نیاز دارد"),
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            tr(
                "The camera sees players' movements. Video is processed on this phone only and is never saved or uploaded.",
                "دوربین حرکات بازیکنان را می‌بیند. ویدیو فقط روی همین گوشی پردازش می‌شود و هرگز ذخیره یا ارسال نمی‌گردد.",
            ),
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onRequestPermission) { Text(tr("Allow camera", "اجازه دسترسی به دوربین")) }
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
    val currentSettings by app.settings.settings.collectAsStateWithLifecycle()
    val simRunning = if (simStatus != null) simStatus.collectAsStateWithLifecycle().value else false
    var panelHidden by rememberSaveable { mutableStateOf(true) }
    val showPanel = tv.connected || !panelHidden
    val toggleLanguage: () -> Unit = {
        val next = if (currentSettings.language == AppLanguage.PERSIAN) AppLanguage.ENGLISH else AppLanguage.PERSIAN
        app.settings.update { it.copy(language = next) }
    }

    Row(Modifier.fillMaxSize()) {
        if (showPanel) {
            Column(
                Modifier.width(360.dp).fillMaxHeight().verticalScroll(rememberScrollState()).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        tr("Active Kids", "اکتیو کیدز"),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                    )
                    OutlinedButton(
                        onClick = toggleLanguage,
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                    ) {
                        Text(
                            if (currentSettings.language == AppLanguage.PERSIAN) "English" else "فارسی",
                            fontSize = 12.sp,
                            maxLines = 1,
                        )
                    }
                }
                val customSongs by app.customPianoSongs.songs.collectAsStateWithLifecycle()
                val ytImportState by app.youtubeImporter.state.collectAsStateWithLifecycle()
                val allTracks = remember(customSongs, currentSettings.language) { PianoTrack.catalog(customSongs) }
                val mainHandler = remember { Handler(Looper.getMainLooper()) }
                val onImportYouTube: (String) -> Unit = { url ->
                    app.youtubeImporter.importUrl(url) { track ->
                        mainHandler.post { app.engine.openMagicPianoPicker(track) }
                    }
                }
                val difficulty = engine.difficultySelection
                val character = engine.trailCharacterSelection
                val pianoTrack = engine.pianoTrackSelection
                if (difficulty != null) {
                    Text(
                        tr("${engine.selectedGame.title} — Difficulty", "${engine.selectedGame.title} — درجه سختی"),
                        style = MaterialTheme.typography.titleMedium,
                    )
                    SettingDropdownRow(
                        label = tr("Difficulty", "سختی"),
                        options = GameDifficulty.entries,
                        selectedLabel = difficulty.label,
                        isSelected = { it == difficulty },
                        optionLabel = { it.label },
                        onSelect = app.engine::selectDifficulty,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { app.engine.browseGames(-1) }) { Text(tr("Easier", "آسان‌تر")) }
                        OutlinedButton(onClick = { app.engine.browseGames(1) }) { Text(tr("Harder", "سخت‌تر")) }
                    }
                    Button(onClick = { app.engine.startGame(engine.selectedGame) }) {
                        Text(tr("Play ${engine.selectedGame.title} (${difficulty.shortLabel})", "شروع ${engine.selectedGame.title} (${difficulty.shortLabel})"))
                    }
                    TextButton(onClick = app.engine::cancelDifficultySelection) { Text(tr("Back", "بازگشت")) }
                } else if (engine.choosingTrailWorld) {
                    TrailWorldRow(engine, app.engine::selectTrailWorld)
                    Button(onClick = { app.engine.startGame(GameKind.TRAIL_DASH) }) {
                        Text(tr("Pick runner", "انتخاب دونده"))
                    }
                    TextButton(onClick = app.engine::cancelTrailCharacterSelection) { Text(tr("Back", "بازگشت")) }
                } else if (character != null) {
                    TrailWorldRow(engine, app.engine::selectTrailWorld)
                    SettingDropdownRow(
                        label = tr("Runner", "دونده"),
                        options = TrailCharacter.entries,
                        selectedLabel = character.title,
                        isSelected = { it == character },
                        optionLabel = { it.title },
                        onSelect = app.engine::selectRunner,
                    )
                    Button(onClick = { app.engine.startGame(GameKind.TRAIL_DASH) }) {
                        Text(tr("Next: Pick Difficulty (${character.title})", "بعدی: انتخاب سختی (${character.title})"))
                    }
                    TextButton(onClick = app.engine::cancelTrailCharacterSelection) { Text(tr("Worlds", "دنیاها")) }
                } else if (pianoTrack != null) {
                    Text(tr("Magic Piano — Song & Speed", "پیانوی جادویی — آهنگ و سرعت"), style = MaterialTheme.typography.titleMedium)
                    SettingDropdownRow(
                        label = tr("Song", "آهنگ"),
                        options = allTracks,
                        selectedLabel = pianoTrack.title,
                        isSelected = { it.id == pianoTrack.id },
                        optionLabel = { (if (it.isYouTube) "▶ " else "") + "${it.title} (${it.artist})" },
                        onSelect = app.engine::selectPianoTrack,
                    )
                    SettingDropdownRow(
                        label = tr("Speed", "سرعت"),
                        options = PianoSpeedLevel.entries,
                        selectedLabel = engine.pianoSpeedSelection.label,
                        isSelected = { it == engine.pianoSpeedSelection },
                        optionLabel = { "${it.label} (${AppLocale.decimal(it.speedMultiplier, 2)}×)" },
                        onSelect = app.engine::selectPianoSpeed,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { app.engine.browseGames(-1) }) { Text(tr("Prev", "قبلی")) }
                        OutlinedButton(onClick = { app.engine.browseGames(1) }) { Text(tr("Next", "بعدی")) }
                    }
                    Button(onClick = app.engine::startPianoNow) {
                        Text(
                            tr(
                                "Play ${pianoTrack.title} (${engine.pianoSpeedSelection.shortLabel})",
                                "اجرای ${pianoTrack.title} (${engine.pianoSpeedSelection.shortLabel})",
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    YouTubeSongImporterCard(
                        importState = ytImportState,
                        savedSongs = customSongs,
                        onImportUrl = onImportYouTube,
                        onSelectTrack = app.engine::selectPianoTrack,
                        onDeleteSong = app.engine::deleteCustomPianoSong,
                    )
                    TextButton(onClick = app.engine::cancelPianoSelection) { Text(tr("Back", "بازگشت")) }
                } else {
                    val selectedPianoTrack = allTracks.firstOrNull { it.builtIn == currentSettings.pianoSong }
                        ?: allTracks.first()
                    GameCard(
                        engine, engine.selectedGame,
                        taekwondoBelt = currentSettings.taekwondoBelt,
                        onTaekwondoBeltChange = { belt -> app.settings.update { it.copy(taekwondoBelt = belt) } },
                        pianoTracks = allTracks,
                        selectedPianoTrack = selectedPianoTrack,
                        onPianoTrackChange = { track ->
                            app.engine.selectPianoTrack(track)
                            track.builtIn?.let { b -> app.settings.update { it.copy(pianoSong = b) } }
                        },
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
                        onRestartTrail = app.engine::restartTrailAct,
                        onTrailWorld = app.engine::selectTrailWorld,
                    )
                    if (engine.selectedGame == GameKind.MAGIC_PIANO && engine.game == null) {
                        YouTubeSongImporterCard(
                            importState = ytImportState,
                            savedSongs = customSongs,
                            onImportUrl = onImportYouTube,
                            onSelectTrack = { track -> app.engine.openMagicPianoPicker(track) },
                            onDeleteSong = app.engine::deleteCustomPianoSong,
                        )
                    }
                    if (engine.selectedGame == GameKind.RETRO_SONIC) {
                        SegaRomCard(
                            playing = engine.game == GameKind.RETRO_SONIC,
                            selectedRomId = engine.segaRomSelection?.id,
                            romCountSignal = engine.segaRomCount,
                            onImportSuccess = { imported ->
                                if (engine.game == GameKind.RETRO_SONIC) {
                                    app.engine.selectSegaRom(imported)
                                } else {
                                    app.engine.openSegaRomPicker(imported)
                                }
                            },
                            onSelectRom = { rom ->
                                if (engine.game == GameKind.RETRO_SONIC) {
                                    app.engine.selectSegaRom(rom)
                                } else {
                                    app.engine.openSegaRomPicker(rom)
                                }
                            },
                            onDeleteRom = app.engine::deleteSegaRom,
                            onPressStart = app.engine::retroSonicPressStart,
                            onStrike = app.engine::segaStrike,
                            onFightMenu = app.engine::returnToKombatMenu,
                            onSaveState = app.engine::retroSonicSaveState,
                            onLoadState = app.engine::retroSonicLoadState,
                            onResetConsole = app.engine::retroSonicReset,
                        )
                    }
                }
                NoticeList(notices, onDismiss = app.notices::clear)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = onOpenSettings,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    ) {
                        Text(tr("Settings", "تنظیمات"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (!tv.connected) {
                        OutlinedButton(
                            onClick = { panelHidden = true },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                        ) {
                            Text(tr("Full screen", "تمام‌صفحه"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                if (BuildConfig.DEBUG && onToggleSim != null) {
                    OutlinedButton(onClick = onToggleSim) {
                        Text(if (simRunning) tr("Stop Sim Players", "توقف شبیه‌ساز") else tr("Sim Players", "شبیه‌سازی بازیکن"))
                    }
                }
                StatusCard(tv, cam, trk, engine)
            }
        }
        Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) {
            // With a TV this shows the menu, and the round only if the phone may not rest.
            AndroidView(factory = { GameView(it, app.engine, (it as? Activity)?.window) }, modifier = Modifier.fillMaxSize())
            // Preview capture (debug builds) records the bare game screen, so the chip stays out of the frame.
            if (!showPanel && !app.engine.previewCapture) {
                Row(
                    Modifier.align(if (engine.game == GameKind.TRAIL_DASH) androidx.compose.ui.AbsoluteAlignment.TopLeft else Alignment.TopStart)
                        .padding(horizontal = 10.dp, vertical = 46.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Box(
                        Modifier
                            .background(Color(0x990D182A), RoundedCornerShape(10.dp))
                            .clickable { panelHidden = false }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) { Text(tr("Phone controls", "کنترل گوشی"), color = Color(0xFFDCE8FA), fontSize = 11.sp) }
                    Box(
                        Modifier
                            .background(Color(0x990D182A), RoundedCornerShape(10.dp))
                            .clickable(onClick = toggleLanguage)
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            if (currentSettings.language == AppLanguage.PERSIAN) "EN" else "فارسی",
                            color = Color(0xFFFACC15),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (engine.game == null && (engine.pianoTrackSelection != null || engine.selectedGame == GameKind.MAGIC_PIANO)) {
                        Box(
                            Modifier
                                .background(Color(0xCC7F1D3A), RoundedCornerShape(10.dp))
                                .clickable { panelHidden = false }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                tr("▶ Add YouTube URL", "▶ افزودن لینک یوتیوب"),
                                color = Color(0xFFFFE4EC),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    if (engine.selectedGame == GameKind.RETRO_SONIC) {
                        Box(
                            Modifier
                                .background(Color(0xCC1E3A8A), RoundedCornerShape(10.dp))
                                .clickable { panelHidden = false }
                                .padding(horizontal = 10.dp, vertical = 5.dp),
                        ) {
                            Text(
                                if (engine.game == GameKind.RETRO_SONIC) tr("🎮 START / Save", "🎮 شروع / ذخیره")
                                else tr("🎮 Import Sega ROM", "🎮 وارد کردن رام سگا"),
                                color = Color(0xFFDBEAFE),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Below this the picture looks jerky. */
private const val GOOD_PICTURE_FPS = 50

@Composable
private fun StatusCard(tv: TvState, cam: CameraController.Status, trk: PoseTracker.Status, engine: EngineStatus) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            StatusLine(
                tr("TV", "تلویزیون"),
                if (tv.connected) "${tv.name} (${AppLocale.digits(tv.size.orEmpty())})"
                else tr(
                    "Not connected. Plug in a USB-C → HDMI adapter. The game shows on this phone for now.",
                    "متصل نیست. مبدل USB-C به HDMI را وصل کنید. فعلاً بازی روی گوشی نمایش داده می‌شود.",
                ),
                ok = tv.connected,
            )
            val zoom = cam.zoomRatio?.let { " · ${AppLocale.decimal(it, 2)}×" } ?: ""
            StatusLine(
                tr("Camera", "دوربین"),
                cam.label + zoom + (cam.resolution?.let { " · ${AppLocale.digits(it)}" } ?: "") +
                    (cam.framesPerSecond?.let { tr(" · $it fps", " · ${AppLocale.num(it)} فریم") } ?: "") +
                    if (cam.darkRoom) tr(" · slower in the dark", " · کندتر به خاطر تاریکی") else "",
                ok = cam.active,
            )
            val tracking = when {
                trk.failed -> tr("Failed to start", "خطا در راه‌اندازی")
                !trk.ready -> tr("Starting…", "در حال راه‌اندازی…")
                else -> {
                    val engineName = when (trk.backend) {
                        com.activekids.settings.PoseBackend.YOLO26_LITERT -> "yolo26n"
                        else -> "mediapipe ${trk.model?.name?.lowercase() ?: ""}".trim()
                    }
                    val procName = trk.processorInUse?.name ?: trk.processorInUse?.label
                    val fpsText = AppLocale.digits(String.format(Locale.US, "%.0f", engine.trackingFps))
                    val latText = AppLocale.num(engine.latencyMs)
                    tr(
                        "$engineName on $procName · $fpsText fps · $latText ms",
                        "$engineName روی $procName · $fpsText فریم/ث · $latText میلی‌ث",
                    )
                }
            }
            StatusLine(tr("Tracking", "ردیابی"), tracking, ok = trk.ready && !trk.failed)
            StatusLine(
                tr("Picture", "تصویر"),
                tr("${engine.pictureFps} fps · ${engine.pictureMs} ms", "${AppLocale.num(engine.pictureFps)} فریم/ث · ${AppLocale.num(engine.pictureMs)} میلی‌ث") +
                    if (engine.pictureLimit == PictureLimit.SLOW) tr(" · 120 is too heavy", " · ۱۲۰ سنگین است") else "",
                ok = engine.pictureFps >= GOOD_PICTURE_FPS,
            )
            val heat = engine.heat
            StatusLine(
                tr("Phone heat", "دمای گوشی"),
                when {
                    heat <= PowerManager.THERMAL_STATUS_NONE -> tr("Normal", "عادی")
                    heat <= PowerManager.THERMAL_STATUS_LIGHT -> tr("Warm", "گرم")
                    else -> tr("Hot, so everything runs slower", "داغ است و همه چیز کندتر اجرا می‌شود")
                },
                ok = heat <= PowerManager.THERMAL_STATUS_LIGHT,
            )
            StatusLine(tr("Players", "بازیکنان"), AppLocale.num(engine.playersSeen), ok = engine.playersSeen > 0)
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
    taekwondoBelt: TaekwondoBelt,
    onTaekwondoBeltChange: (TaekwondoBelt) -> Unit,
    pianoTracks: List<PianoTrack>,
    selectedPianoTrack: PianoTrack,
    onPianoTrackChange: (PianoTrack) -> Unit,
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
    onTrailWorld: (TrailZone) -> Unit,
) {
    val running = engine.game
    if (running != null) {
        val summary = engine.summary
        Card {
            Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(running.title, style = MaterialTheme.typography.titleLarge)
                if (summary != null) {
                    val timeLabel = if (running != GameKind.TRAIL_DASH && summary.secondsLeft > 0) AppLocale.timerText(summary.secondsLeft) else null
                    val phaseText = AppLocale.phaseLabel(summary.phase)
                    Text(if (timeLabel != null) "$phaseText · $timeLabel" else phaseText)
                    if (engine.proximityPaused) {
                        Text(
                            tr("⚠ Paused — player too close to TV/camera", "⚠ متوقف شد — بازیکن بیش از حد به دوربین نزدیک است"),
                            color = WarningColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (engine.playerPaused) {
                        Text(
                            tr(
                                "⏸ Tracking paused — face the camera & raise one hand to continue",
                                "⏸ ردیابی متوقف شد — رو به دوربین بایستید و یک دست را بالا ببرید",
                            ),
                            color = WarningColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    if (running != GameKind.TRAIL_DASH) Text(summary.scores.mapIndexed { i, s -> "${AppLocale.playerTag(i)}: ${AppLocale.num(s)}" }.joinToString("   "))
                    summary.goal?.let { Text(AppLocale.digits(it), style = MaterialTheme.typography.bodyMedium) }
                }
                val nextTrail = engine.nextTrailStart
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { onStart(running) }) {
                        Text(when {
                            nextTrail != null -> trailStartLabel(nextTrail)
                            engine.retryLevel != null -> tr("Retry level ${engine.retryLevel}", "تکرار مرحلهٔ ${AppLocale.num(checkNotNull(engine.retryLevel))}")
                            else -> tr("Play again", "بازی مجدد")
                        })
                    }
                    OutlinedButton(onClick = onStop) { Text(tr("Games", "بازی‌ها")) }
                }
                if (running == GameKind.TRAIL_DASH) TrailWorldRow(engine, onTrailWorld)
                if (nextTrail?.checkpoint == true) {
                    TextButton(onClick = onRestartTrail) { Text(tr("Restart stage", "شروع از ابتدا")) }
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
                label = tr("Difficulty", "سختی"),
                options = GameDifficulty.entries,
                selectedLabel = difficulty.label,
                isSelected = { it == difficulty },
                optionLabel = { it.label },
                onSelect = onDifficultyChange,
            )
            if (selected == GameKind.TRAIL_DASH) TrailWorldRow(engine, onTrailWorld)
            if (selected.supportsLimbMode) {
                SettingDropdownRow(
                    label = tr("Play with", "بازی با"),
                    options = LimbInputMode.entries,
                    selectedLabel = limbInputMode.label,
                    isSelected = { it == limbInputMode },
                    optionLabel = { it.label },
                    onSelect = onLimbInputModeChange,
                )
            }
            if (selected == GameKind.TAEKWONDO_DOJO) {
                SettingDropdownRow(
                    label = tr("Belt", "کمربند"),
                    options = TaekwondoBelt.entries,
                    selectedLabel = taekwondoBelt.shortLabel,
                    isSelected = { it == taekwondoBelt },
                    optionLabel = { it.label },
                    onSelect = onTaekwondoBeltChange,
                )
            }
            if (selected == GameKind.MAGIC_PIANO) {
                SettingDropdownRow(
                    label = tr("Song", "آهنگ"),
                    options = pianoTracks,
                    selectedLabel = selectedPianoTrack.title,
                    isSelected = { it.id == selectedPianoTrack.id },
                    optionLabel = { (if (it.isYouTube) "▶ " else "") + "${it.title} (${it.artist})" },
                    onSelect = onPianoTrackChange,
                )
                SettingDropdownRow(
                    label = tr("Speed", "سرعت"),
                    options = PianoSpeedLevel.entries,
                    selectedLabel = pianoSpeedLevel.label,
                    isSelected = { it == pianoSpeedLevel },
                    optionLabel = { "${it.label} (${AppLocale.decimal(it.speedMultiplier, 2)}×)" },
                    onSelect = onPianoSpeedLevelChange,
                )
            }
            if (selected == GameKind.FREEZE_DANCE) {
                val presets = listOf(
                    Triple(tr("Relaxed", "آسان"), 65f, 1.0f),
                    Triple(tr("Normal", "عادی"), 40f, 0.75f),
                    Triple(tr("Strict", "سخت‌گیرانه"), 25f, 0.45f),
                )
                val activePreset = presets.firstOrNull { kotlin.math.abs(freezeTolerancePercent - it.second) < 1f }
                Text(
                    tr(
                        "Tolerance: ${freezeTolerancePercent.toInt()}% · Stop time: ${"%.2f".format(Locale.US, freezeReactionSeconds)}s",
                        "انعطاف: ${AppLocale.num(freezeTolerancePercent.toInt())}٪ · زمان توقف: ${AppLocale.decimal(freezeReactionSeconds, 2)} ثانیه",
                    ),
                    style = MaterialTheme.typography.labelMedium,
                )
                SettingDropdownRow(
                    label = tr("Sensitivity", "حساسیت"),
                    options = presets,
                    selectedLabel = activePreset?.first ?: tr(
                        "Custom (${freezeTolerancePercent.toInt()}%)",
                        "دلخواه (${AppLocale.num(freezeTolerancePercent.toInt())}٪)",
                    ),
                    isSelected = { it == activePreset },
                    optionLabel = {
                        tr(
                            "${it.first} (${it.second.toInt()}% · ${"%.2f".format(Locale.US, it.third)}s)",
                            "${it.first} (${AppLocale.num(it.second.toInt())}٪ · ${AppLocale.decimal(it.third, 2)} ث)",
                        )
                    },
                    onSelect = { (_, tol, react) -> onFreezePresetChange(tol, react) },
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onStart(selected) },
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                ) {
                    Text(tr("Start", "شروع"), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Box(Modifier.weight(1.25f)) {
                    OutlinedButton(
                        onClick = { choosing = true },
                        modifier = Modifier.fillMaxWidth(),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Text(tr("Choose game ▾", "انتخاب بازی ▾"), maxLines = 1, overflow = TextOverflow.Ellipsis)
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
private fun YouTubeSongImporterCard(
    importState: YouTubeImportState,
    savedSongs: List<CustomPianoSong>,
    onImportUrl: (String) -> Unit,
    onSelectTrack: (PianoTrack) -> Unit,
    onDeleteSong: (String) -> Unit,
) {
    val context = LocalContext.current
    var urlText by rememberSaveable { mutableStateOf("") }
    val isLoading = importState is YouTubeImportState.Loading

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                tr("Play Any YouTube Song", "اجرای هر آهنگ از یوتیوب"),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                tr(
                    "Paste a YouTube link below or tap Share → Active Kids from the YouTube app.",
                    "لینک یوتیوب را اینجا بچسبانید یا از برنامه یوتیوب گزینه اشتراک‌گذاری به اکتیو کیدز را بزنید.",
                ),
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedTextField(
                value = urlText,
                onValueChange = { urlText = it },
                placeholder = { Text("https://youtu.be/...", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                singleLine = true,
                enabled = !isLoading,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = {
                    if (urlText.isNotBlank()) onImportUrl(urlText)
                }),
                modifier = Modifier.fillMaxWidth(),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        val clipText = cm?.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                        if (!clipText.isNullOrBlank()) {
                            urlText = clipText.trim()
                        }
                    },
                    enabled = !isLoading,
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) { Text(tr("Paste", "چسباندن"), maxLines = 1) }
                Button(
                    onClick = { onImportUrl(urlText) },
                    enabled = !isLoading && urlText.isNotBlank(),
                    modifier = Modifier.weight(1.4f),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                ) { Text(if (isLoading) tr("Loading...", "در حال بارگذاری...") else tr("Add & Play", "افزودن و اجرا"), maxLines = 1) }
            }
            when (importState) {
                is YouTubeImportState.Loading -> {
                    Text(importState.stage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    val p = importState.progress
                    if (p != null) {
                        LinearProgressIndicator(progress = { p }, modifier = Modifier.fillMaxWidth())
                    } else {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
                is YouTubeImportState.Error -> {
                    Text(importState.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
                }
                is YouTubeImportState.Ready -> {
                    Text(
                        tr(
                            "✓ Ready: ${importState.track.title} (${importState.track.baseBpm} BPM)",
                            "✓ آماده: ${importState.track.title} (${AppLocale.num(importState.track.baseBpm)} ضرب)",
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFF4ADE80),
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                YouTubeImportState.Idle -> Unit
            }
            if (savedSongs.isNotEmpty()) {
                Text(
                    tr("Saved YouTube songs (${savedSongs.size})", "آهنگ‌های ذخیره‌شده یوتیوب (${AppLocale.num(savedSongs.size)})"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                savedSongs.forEach { song ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = { onSelectTrack(PianoTrack.fromCustom(song)) },
                            modifier = Modifier.weight(1f),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                        ) {
                            Text(
                                "▶ ${song.title} · ${AppLocale.num(song.bpm.toInt())} BPM",
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        TextButton(
                            onClick = { onDeleteSong(song.id) },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        ) { Text("✕", color = MaterialTheme.colorScheme.error) }
                    }
                }
            }
        }
    }
}

@Composable
private fun SegaRomCard(
    playing: Boolean,
    selectedRomId: String?,
    romCountSignal: Int,
    onImportSuccess: (GenesisRomInfo) -> Unit,
    onSelectRom: (GenesisRomInfo) -> Unit,
    onDeleteRom: (String) -> Unit,
    onPressStart: () -> Unit,
    onStrike: (KombatStrike) -> Unit,
    onFightMenu: () -> Unit,
    onSaveState: () -> Boolean,
    onLoadState: () -> Boolean,
    onResetConsole: () -> Unit,
) {
    val context = LocalContext.current
    val library = remember(context) { GenesisRomLibrary(context) }
    val imports = rememberCoroutineScope()
    var refreshTick by remember { mutableStateOf(0) }
    val roms = remember(romCountSignal, selectedRomId, refreshTick) { library.listRoms() }
    val activeSelectedId = selectedRomId ?: library.selectedRom()?.id
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var statusError by remember { mutableStateOf(false) }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        imports.launch {
            val result = withContext(Dispatchers.IO) { library.importFromUri(context, uri) }
            result.onSuccess { imported ->
                (context.applicationContext as com.activekids.ActiveKidsApp).notices.clear("sega-import")
                refreshTick++
                statusMsg = tr("Added ${imported.title}", "بازی ${imported.title} اضافه شد")
                statusError = false
                onImportSuccess(imported)
            }.onFailure { error ->
                val message = tr("Choose a supported Sega game or ZIP up to 32 MB.",
                    "بازی سگا یا فایل ZIP سازگار تا ۳۲ مگابایت انتخاب کن.")
                statusMsg = message
                statusError = true
                (context.applicationContext as com.activekids.ActiveKidsApp).notices.error(
                    "sega-import", message, "sega", "Cartridge import failed (${error.javaClass.simpleName})")
            }
        }
    }

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Sega Genesis ROMs", "رام‌های سگا جنسیس"), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(
                tr(
                    "Share any .md, .bin, .gen, .smd, .sms, .gg or .zip Sega ROM to Active Kids — or tap Import below.",
                    "فایل‌های رام سگا (.md, .bin, .gen, .smd, .sms, .gg یا .zip) را به اکتیو کیدز بفرستید یا دکمه وارد کردن را بزنید.",
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (playing) {
                val combat = roms.any { it.id == activeSelectedId && it.isKombat }
                if (combat) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (strike in KombatStrike.entries) {
                            Button(onClick = { onStrike(strike) }, modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(horizontal = 4.dp)) {
                                Text(when (strike) {
                                    KombatStrike.PUNCH -> tr("Punch (A)", "مشت (A)")
                                    KombatStrike.KICK -> tr("Kick (C)", "لگد (C)")
                                    KombatStrike.UPPERCUT -> tr("Uppercut", "آپرکات")
                                }, maxLines = 1)
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = onPressStart,
                        modifier = Modifier.weight(if (combat) 1f else 1.3f),
                        contentPadding = PaddingValues(horizontal = 5.dp, vertical = 8.dp),
                    ) { Text(if (combat) "START" else tr("Press START", "زدن دکمه START"), maxLines = 1) }
                    if (combat) {
                        OutlinedButton(onClick = onFightMenu, modifier = Modifier.weight(1.3f),
                            contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp)) {
                            Text(tr("Fight menu", "منوی مبارزه"), maxLines = 1)
                        }
                    }
                    OutlinedButton(
                        onClick = onResetConsole,
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 4.dp, vertical = 8.dp),
                    ) { Text(tr("Reset", "شروع مجدد"), maxLines = 1) }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val ok = onSaveState()
                            refreshTick++
                            statusMsg = if (ok) tr("Saved state!", "ذخیره شد!") else tr("Could not save state", "ذخیره وضعیت ممکن نشد")
                            statusError = !ok
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    ) { Text(tr("Save State", "ذخیره بازی"), maxLines = 1) }
                    OutlinedButton(
                        onClick = {
                            val ok = onLoadState()
                            statusMsg = if (ok) tr("Loaded state!", "بازی بارگذاری شد!") else tr("No usable save", "ذخیرهٔ قابل بارگذاری پیدا نشد")
                            statusError = !ok
                        },
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                    ) { Text(tr("Load State", "بارگذاری بازی"), maxLines = 1) }
                }
            }
            Button(
                onClick = { picker.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
            ) {
                Text(
                    tr("Import Sega ROM (.md / .bin / .gg / .zip)", "وارد کردن رام سگا (.md / .bin / .gg / .zip)"),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            statusMsg?.let { msg ->
                Text(
                    msg,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (statusError) MaterialTheme.colorScheme.error else Color(0xFF4ADE80),
                    fontWeight = FontWeight.SemiBold,
                )
            }
            if (roms.isNotEmpty()) {
                Text(
                    tr("Available Sega games (${roms.size})", "بازی‌های سگای موجود (${AppLocale.num(roms.size)})"),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                var coverTick by remember { mutableStateOf(0) }
                val mainHandler = remember { Handler(Looper.getMainLooper()) }
                roms.forEach { rom ->
                    val isSelected = rom.id == activeSelectedId
                    val coverBitmap = remember(rom.id, coverTick) {
                        SegaCoverArt.getOrLoad(context, rom) {
                            mainHandler.post { coverTick++ }
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                statusMsg = tr("Selected: ${rom.title}", "انتخاب شد: ${rom.title}")
                                statusError = false
                                onSelectRom(rom)
                            },
                            modifier = Modifier.weight(1f),
                            border = if (isSelected) BorderStroke(2.dp, Color(0xFFFACC15)) else null,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp),
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                if (coverBitmap != null) {
                                    Image(
                                        bitmap = coverBitmap.asImageBitmap(),
                                        contentDescription = rom.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .width(38.dp)
                                            .height(52.dp)
                                            .clip(RoundedCornerShape(6.dp)),
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .width(38.dp)
                                            .height(52.dp)
                                            .clip(RoundedCornerShape(6.dp))
                                            .background(Color(0xFF1E3A8A)),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("🎮", fontSize = 18.sp)
                                    }
                                }
                                Column(Modifier.weight(1f)) {
                                    val prefix = if (isSelected) "● " else ""
                                    val suffix = if (rom.hasSaveState) " ★" else ""
                                    Text(
                                        "$prefix${rom.title}$suffix",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                    )
                                    Text(
                                        if (rom.isPractice) tr("Included training game", "بازی تمرینی همراه برنامه") else SegaCoverArt.consoleLabel(rom),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }
                        if (!rom.isPractice) TextButton(
                            onClick = {
                                onDeleteRom(rom.id)
                                refreshTick++
                            },
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        ) { Text("✕", color = MaterialTheme.colorScheme.error) }
                    }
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
                    (if (n.fallback) tr("Fallback: ", "حالت جایگزین: ") else "") + n.message,
                    color = color,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { onDismiss(n.key) }) { Text(tr("Dismiss", "بستن")) }
            }
        }
    }
}

/** The phone and hands-free menu select the same world, preserving each one's checkpoint. */
@Composable
private fun TrailWorldRow(engine: EngineStatus, onSelect: (TrailZone) -> Unit) = SettingDropdownRow(
    label = tr("World", "دنیا"),
    options = TrailZone.entries,
    selectedLabel = engine.trailStart.stage.zone.title,
    isSelected = { it == engine.trailStart.stage.zone },
    optionLabel = { "${AppLocale.num(it.ordinal + 1)} · ${it.title}" },
    onSelect = onSelect,
)
