package com.activekids.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.SystemClock
import android.provider.Settings
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.activekids.BuildConfig
import com.activekids.app
import com.activekids.audio.YouTubeSongImporter
import com.activekids.core.Notice
import com.activekids.debug.VirtualPoseDriver
import com.activekids.display.PhoneRest
import com.activekids.display.TvDisplayController
import com.activekids.game.motion.TrailStage
import com.activekids.game.motion.TrailStart
import com.activekids.game.ArcadePage
import com.activekids.game.GameKind
import com.activekids.game.IdleTimeoutTracker
import com.activekids.game.motion.GenesisRomInfo
import com.activekids.game.motion.GenesisRomLibrary
import com.activekids.game.withDifficulty
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.CameraController
import com.activekids.pose.PoseTracker
import com.activekids.settings.GameDifficulty
import com.activekids.settings.LimbInputMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

enum class CameraPermission { UNKNOWN, GRANTED, DENIED }

class MainActivity : ComponentActivity() {
    private lateinit var analysisExecutor: ExecutorService
    private lateinit var camera: CameraController
    private lateinit var tracker: PoseTracker
    private lateinit var tv: TvDisplayController
    private var virtualPose: VirtualPoseDriver? = null
    private val idleTracker = IdleTimeoutTracker()
    private val phoneRest = PhoneRest()
    private val phoneResting = MutableStateFlow(false)
    private var lastObservedEngineInteractionMs = 0L
    private val permission = MutableStateFlow(CameraPermission.UNKNOWN)

    private val requestCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        permission.value = if (granted) CameraPermission.GRANTED else CameraPermission.DENIED
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        volumeControlStream = AudioManager.STREAM_MUSIC
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }

        val app = app
        analysisExecutor = Executors.newSingleThreadExecutor { r -> Thread(r, "camera-analysis") }
        tracker = PoseTracker(this, app.notices, app.engine::submitFrame)
        // Runs on the analysis thread: (re)configure the tracker from current settings, then track.
        camera = CameraController(
            this, app.notices, analysisExecutor, darkIso = { app.settings.settings.value.cameraDarkIso },
        ) { picture ->
            tracker.ensureConfigured(PoseTracker.Config.from(app.settings.settings.value))
            tracker.process(picture)
        }
        tv = TvDisplayController(this, app.engine, app.notices)
        val simDriver = if (BuildConfig.DEBUG) VirtualPoseDriver(app.engine).also { virtualPose = it } else null

        setContent {
            val currentSettings by app.settings.settings.collectAsStateWithLifecycle()
            ActiveKidsTheme(language = currentSettings.language) {
                AppRoot(
                    app = app,
                    permission = permission,
                    cameraStatus = camera.status,
                    trackerStatus = tracker.status,
                    tvState = tv.state,
                    phoneResting = phoneResting,
                    onRequestPermission = ::requestOrOpenSettings,
                    simStatus = simDriver?.running,
                    onToggleSim = {
                        if (simDriver != null) {
                            if (simDriver.running.value) simDriver.stop() else simDriver.start(1)
                        }
                    },
                )
            }
        }

        // The camera (re)binds whenever permission is granted or camera settings change.
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                // A simulated race needs neither camera frames nor a competing pose inference workload.
                combine(permission, app.settings.settings, simDriver?.running ?: flowOf(false)) { p, s, sim ->
                    Triple(p, s, sim)
                }.collect { (p, s, sim) ->
                    // Measuring the speed of a real round needs the camera and tracking to run beside the simulated players.
                    if (sim && !intent.getBooleanExtra("sim_with_camera", false)) camera.unbind()
                    else if (p == CameraPermission.GRANTED && hasCameraPermission()) camera.bind(s.camera, s.resolution, s.cameraFps)
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    val now = SystemClock.uptimeMillis()
                    val engineTouch = app.engine.lastInteractionMs
                    if (engineTouch != lastObservedEngineInteractionMs) {
                        lastObservedEngineInteractionMs = engineTouch
                        idleTracker.recordActivity(now)
                    }
                    val result = idleTracker.evaluate(
                        nowMs = now,
                        isPlayingGame = app.engine.isActivelyPlaying,
                        timeoutMinutes = app.settings.settings.value.idleAutoCloseMinutes,
                    )
                    app.engine.setIdleCloseSecondsLeft(result.warningSecondsLeft)
                    val current = app.settings.settings.value
                    restPhone(phoneRest.resting(now, current.phoneRestsOnTv && tv.state.value.connected, current.phoneRestSeconds, isPhoneNeeded()))
                    if (result.shouldClose) {
                        app.engine.setIdleCloseSecondsLeft(null)
                        app.engine.stopGame()
                        camera.unbind()
                        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                        finishAndRemoveTask()
                        break
                    }
                    delay(1_000L)
                }
            }
        }

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                var known = emptyList<Notice>()
                app.notices.items.collect { items ->
                    // The phone is where a parent reads what went wrong, so a new message lights it up.
                    if (items.any { it !in known }) wakePhone()
                    known = items
                }
            }
        }

        if (intent != null) {
            handleIncomingShareIntent(intent)
            if (BuildConfig.DEBUG) applyDebugIntent(intent)
        }

        if (hasCameraPermission()) {
            permission.value = CameraPermission.GRANTED
        } else if (!BuildConfig.DEBUG || !intent.getBooleanExtra("sim_players", false)) {
            requestCamera.launch(Manifest.permission.CAMERA)
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingShareIntent(intent)
        if (BuildConfig.DEBUG) applyDebugIntent(intent)
    }

    private fun handleIncomingShareIntent(intent: Intent) {
        val sharedText = when {
            intent.action == Intent.ACTION_SEND && (intent.type == null || intent.type?.startsWith("text/") == true) ->
                intent.getStringExtra(Intent.EXTRA_TEXT)
            BuildConfig.DEBUG && intent.hasExtra("sim_youtube_url") ->
                intent.getStringExtra("sim_youtube_url")
            else -> null
        }
        if (sharedText != null && YouTubeSongImporter.extractVideoId(sharedText) != null) {
            val app = app
            app.engine.openMagicPianoPicker()
            app.youtubeImporter.importUrl(sharedText) { track ->
                runOnUiThread { app.engine.openMagicPianoPicker(track) }
            }
            return
        }

        val uris = extractSharedUris(intent)
        if (uris.isEmpty()) return
        val app = app
        app.engine.openSegaRomPicker()
        lifecycleScope.launch {
            val library = GenesisRomLibrary(this@MainActivity)
            var lastImported: GenesisRomInfo? = null
            var importedCount = 0
            app.notices.clear("sega-import")
            withContext(Dispatchers.IO) {
                for (uri in uris) {
                    library.importFromUri(this@MainActivity, uri)
                        .onSuccess { rom ->
                            lastImported = rom
                            importedCount++
                        }
                        .onFailure { err ->
                            app.notices.error(
                                "sega-import",
                                tr("Some files couldn’t be added. Choose Sega games or ZIP files up to 32 MB.",
                                    "بعضی فایل‌ها اضافه نشدند. بازی سگا یا فایل ZIP تا ۳۲ مگابایت انتخاب کن."),
                                "sega", "Shared game import failed (${err.javaClass.simpleName})",
                            )
                        }
                }
            }
            if (importedCount > 0) {
                app.notices.info(
                    "sega-rom-import",
                    if (importedCount == 1) tr("Added Sega game: ${lastImported?.title}", "بازی سگا اضافه شد: ${lastImported?.title}")
                    else tr("Added $importedCount Sega games!", "${AppLocale.num(importedCount)} بازی سگا اضافه شد!"),
                )
                app.engine.openSegaRomPicker(lastImported)
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun extractSharedUris(intent: Intent): List<Uri> {
        val out = LinkedHashSet<Uri>()
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val stream: Uri? = intent.getParcelableExtra(Intent.EXTRA_STREAM)
                if (stream != null) out += stream
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val streams: ArrayList<Uri>? = intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM)
                if (streams != null) out += streams
            }
            Intent.ACTION_VIEW -> {
                intent.data?.let { out += it }
            }
        }
        val clip = intent.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) {
                clip.getItemAt(i).uri?.let { out += it }
            }
        }
        return out.toList()
    }

    private fun applyDebugIntent(intent: Intent) {
        val sim = virtualPose ?: return
        val app = app
        if (intent.hasExtra("sim_body_scale")) sim.bodyScale = intent.getFloatExtra("sim_body_scale", sim.bodyScale)
        if (intent.hasExtra("sim_crop_feet")) sim.cropFeet = intent.getBooleanExtra("sim_crop_feet", false)
        if (intent.hasExtra("sim_players")) {
            val enable = intent.getBooleanExtra("sim_players", false)
            val count = intent.getIntExtra("sim_count", 1)
            if (enable) {
                permission.value = CameraPermission.GRANTED
                sim.start(count, testRoster = intent.getBooleanExtra("sim_roster", false), seats = intent.getIntExtra("sim_seats", count))
            } else {
                sim.stop()
            }
        } else if (intent.hasExtra("sim_count")) {
            sim.setPlayerCount(intent.getIntExtra("sim_count", 1))
        }
        if (intent.hasExtra("sim_exit_gesture")) {
            sim.setExitGesture(intent.getBooleanExtra("sim_exit_gesture", false))
        }
        if (intent.hasExtra("sim_preview_capture")) {
            app.engine.previewCapture = intent.getBooleanExtra("sim_preview_capture", false)
        }

        val simLimbMode = intent.getStringExtra("sim_limb_mode")?.let { m ->
            LimbInputMode.entries.firstOrNull { it.name.equals(m, ignoreCase = true) }
        }
        val simDiff = intent.getStringExtra("sim_difficulty")?.let { d ->
            GameDifficulty.entries.firstOrNull { it.name.equals(d, ignoreCase = true) }
        }
        if (simLimbMode != null || simDiff != null) {
            app.settings.update { cur ->
                var next = if (simLimbMode != null) cur.copy(limbInputMode = simLimbMode) else cur
                if (simDiff != null) {
                    val targetGame = intent.getStringExtra("auto_select")
                        ?.let { sel -> GameKind.entries.firstOrNull { it.name.equals(sel, ignoreCase = true) } }
                        ?: intent.getStringExtra("auto_game")
                            ?.let { g -> GameKind.entries.firstOrNull { it.name.equals(g, ignoreCase = true) } }
                    next = if (targetGame != null) next.withDifficulty(targetGame, simDiff) else next.withAllDifficulties(simDiff)
                }
                next
            }
        }

        val autoGame = intent.getStringExtra("auto_game")
        if (autoGame != null) {
            if (autoGame.equals("MENU", ignoreCase = true)) {
                app.engine.stopGame()
                val selected = intent.getStringExtra("auto_select")?.let { sel ->
                    GameKind.entries.firstOrNull { it.name.equals(sel, ignoreCase = true) }
                }
                if (selected != null) app.engine.selectGame(selected) else app.engine.showAllGames()
                if (intent.hasExtra("sim_grid_column")) app.engine.scrollGrid(intent.getIntExtra("sim_grid_column", 0) - app.engine.gridFirstColumn)
            } else {
                GameKind.entries.firstOrNull { it.name.equals(autoGame, ignoreCase = true) }?.let { kind ->
                    val roundOverride = if (intent.hasExtra("sim_round_seconds")) intent.getIntExtra("sim_round_seconds", 120) else null
                    val countdownOverride = if (intent.hasExtra("sim_countdown")) intent.getIntExtra("sim_countdown", 3) else null
                    val playersOverride = if (intent.hasExtra("sim_count")) intent.getIntExtra("sim_seats", intent.getIntExtra("sim_count", 1)) else null
                    app.engine.startDebugGame(kind, roundOverride, countdownOverride, playersOverride, simDiff, simLimbMode,
                        zombieIndoors = intent.getBooleanExtra("sim_zombie_indoors", false),
                        trailStart = if (intent.hasExtra("sim_trail_stage"))
                            TrailStart(TrailStage.at(intent.getIntExtra("sim_trail_stage", 1) - 1), intent.getBooleanExtra("sim_trail_checkpoint", false))
                        else app.progress.trailStart)
                }
            }
        }

        if (intent.hasExtra("sim_tkd_move") || intent.hasExtra("sim_tkd_stage")) {
            app.engine.debugJumpTaekwondo(
                intent.getStringExtra("sim_tkd_move"),
                intent.getStringExtra("sim_tkd_stage"),
            )
        }
        if (intent.hasExtra("sim_trail_zone")) {
            app.engine.debugJumpTrailZone(intent.getIntExtra("sim_trail_zone", 1))
        }
    }

    private fun hasCameraPermission() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED

    private fun requestOrOpenSettings() {
        if (shouldShowRequestPermissionRationale(Manifest.permission.CAMERA) || permission.value == CameraPermission.UNKNOWN) {
            requestCamera.launch(Manifest.permission.CAMERA)
        } else {
            // "Don't ask again" was chosen: only the system settings page can grant it now.
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", packageName, null)))
        }
    }

    /** Somebody sets something up or types on the phone, or has to allow the camera. */
    private fun isPhoneNeeded() = permission.value != CameraPermission.GRANTED || app.engine.status.value.menuPage == ArcadePage.SETTINGS ||
        ViewCompat.getRootWindowInsets(window.decorView)?.isVisible(WindowInsetsCompat.Type.ime()) == true

    private fun wakePhone() {
        phoneRest.wake(SystemClock.uptimeMillis())
        restPhone(false)
    }

    private fun restPhone(rest: Boolean) {
        if (phoneResting.value == rest) return
        phoneResting.value = rest
        app.engine.phoneResting = rest
        window.attributes = window.attributes.apply {
            screenBrightness = if (rest) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_OFF else WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        }
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        wakePhone()
        idleTracker.recordActivity(SystemClock.uptimeMillis())
        app.engine.setIdleCloseSecondsLeft(null)
    }

    override fun onStart() {
        super.onStart()
        wakePhone()
        idleTracker.recordActivity(SystemClock.uptimeMillis())
        app.engine.setIdleCloseSecondsLeft(null)
        tv.start()
    }

    override fun onResume() {
        super.onResume()
        app.sound.setForeground(true)
        // Returning from the system settings page after granting the camera there.
        if (permission.value == CameraPermission.DENIED && hasCameraPermission()) permission.value = CameraPermission.GRANTED
    }

    override fun onPause() {
        app.sound.setForeground(false)
        super.onPause()
    }

    override fun onStop() {
        tv.stop()
        super.onStop()
    }

    override fun onDestroy() {
        virtualPose?.stop()
        analysisExecutor.execute { tracker.close() }
        analysisExecutor.shutdown()
        super.onDestroy()
    }
}
