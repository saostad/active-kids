package com.activekids.game.motion

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import com.activekids.BuildConfig
import com.activekids.audio.GameAudioOutput
import com.activekids.core.NoticeCenter
import com.activekids.game.DisplayFont
import com.activekids.game.Game
import com.activekids.game.GameKind
import com.activekids.game.GameSpace
import com.activekids.game.GameSummary
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.pose.FrameTransform
import com.activekids.pose.TrackedPlayer
import com.activekids.settings.AppSettings
import java.io.File
import java.nio.ByteBuffer

/**
 * Runs a real Sega Genesis / Mega Drive ROM inside Active Kids via the embedded
 * Genesis Plus GX libretro core, driven by full-body camera controls.
 *
 * Gameplay advances strictly via [dtMs] inside [update], so engine auto-pause on
 * player exit freezes the console cleanly on the exact frame and resumes seamlessly.
 */
internal class RetroSonicGame(
    private val context: Context?,
    private val output: GameAudioOutput,
    private val romLibrary: GenesisRomLibrary? = context?.let(::GenesisRomLibrary),
    initialRom: GenesisRomInfo? = null,
) : Game {

    private val resolvedInitialRom: GenesisRomInfo? = initialRom ?: romLibrary?.selectedRom()

    override val kind: GameKind = GameKind.RETRO_SONIC
    override val firstPersonRideActive: Boolean get() = romLoaded
    override val musicActive: Boolean = false

    private val controls = RetroSonicControls()
    private var lastInput = RetroSonicInputState(
        buttonMask = 0,
        movingLeft = false,
        movingRight = false,
        jumping = false,
        crouching = false,
        spinDashCharging = false,
        startPulsing = false,
        calibrated = false,
    )

    private var activeRom: GenesisRomInfo? = resolvedInitialRom
    private var floorSit = AppSettings().segaFloorSit
    private var supportsSpinDash = false
    private var romLoaded = false
    private var loadError: String? = null
    private var coreFps = 60.0
    private var frameAccumulatorMs = 0.0
    private var jumpOnLastFrame = false
    private var elapsedMs = 0L
    private var cachedTorsoHeight: Float? = null
    private var statusToast: String? = null
    private var statusToastMs = 0L

    private var frameBitmap: Bitmap? = null
    private var frameBuffer: ByteBuffer? = null
    private var frameW = 320
    private var frameH = 224

    private var audioTrack: AudioTrack? = null
    private val audioScratch = ShortArray(4096 * 2)
    private var lastVolume = -1f

    // Reusable drawing primitives (no per-frame allocations)
    private val bgPaint = Paint()
    private val pixelPaint = Paint().apply {
        isFilterBitmap = false
        isDither = false
    }
    private val cardPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = Typeface.DEFAULT_BOLD
        textAlign = Paint.Align.CENTER
    }
    private val srcRect = Rect()
    private val screenRect = RectF(SCREEN_LEFT, 0f, SCREEN_RIGHT, GameSpace.HEIGHT)
    private val tempRect = RectF()
    private val bezelGrad = LinearGradient(
        0f, 0f, 0f, GameSpace.HEIGHT,
        intArrayOf(0xFF091229.toInt(), 0xFF0E1D42.toInt(), 0xFF081022.toInt()),
        null,
        Shader.TileMode.CLAMP,
    )

    init {
        resolvedInitialRom?.let { loadRom(it) }
    }

    fun loadRom(rom: GenesisRomInfo): Boolean {
        stopAudio()
        activeRom = rom
        supportsSpinDash = RetroSonicControls.supportsSpinDash(rom)
        loadError = null
        romLoaded = false
        frameAccumulatorMs = 0.0
        jumpOnLastFrame = false
        cachedTorsoHeight = null
        controls.reset()

        if (!GenesisCore.isAvailable) {
            loadError = tr(
                "Native Genesis core is unavailable on this device.",
                "هسته شبیه‌ساز سگا روی این دستگاه در دسترس نیست.",
            )
            return false
        }
        val file = File(rom.filePath)
        if (!file.exists()) {
            loadError = tr("ROM file not found: ${rom.fileName}", "فایل بازی پیدا نشد: ${rom.fileName}")
            return false
        }
        val bytes = runCatching { file.readBytes() }.getOrNull()
        if (bytes == null || bytes.isEmpty()) {
            loadError = tr("Could not read ROM file.", "خواندن فایل بازی ممکن نشد.")
            return false
        }
        val ok = GenesisCore.nativeLoadRom(file.absolutePath, bytes)
        if (!ok) {
            loadError = tr("Genesis core could not load ${rom.title}.", "شبیه‌ساز نتوانست ${rom.title} را اجرا کند.")
            return false
        }
        romLoaded = true
        coreFps = GenesisCore.nativeGetFps().coerceIn(45.0, 65.0)
        val sampleRate = GenesisCore.nativeGetSampleRate().coerceIn(22050, 96000)
        startAudio(sampleRate)
        showToast(tr("Loaded ${rom.title}", "${rom.title} بارگذاری شد"))
        return true
    }

    fun pressStart() {
        controls.pulseStart(220L)
        showToast(tr("START", "شروع"))
    }

    fun resetConsole() {
        if (!romLoaded) return
        GenesisCore.nativeReset()
        frameAccumulatorMs = 0.0
        showToast(tr("Console Reset", "راه‌اندازی مجدد کنسول"))
    }

    fun saveQuickState(): Boolean {
        val rom = activeRom ?: return false
        val lib = romLibrary ?: return false
        if (!romLoaded) return false
        val data = GenesisCore.nativeSerialize() ?: return false
        lib.saveState(rom.id, data)
        showToast(tr("State Saved!", "بازی ذخیره شد!"))
        return true
    }

    fun loadQuickState(): Boolean {
        val rom = activeRom ?: return false
        val lib = romLibrary ?: return false
        if (!romLoaded) return false
        val data = lib.loadState(rom.id) ?: run {
            showToast(tr("No saved state yet", "هنوز ذخیره‌ای ثبت نشده"))
            return false
        }
        val ok = GenesisCore.nativeUnserialize(data)
        showToast(if (ok) tr("State Loaded!", "بازی بارگذاری شد!") else tr("Could not load state", "بارگذاری ذخیره ممکن نشد"))
        return ok
    }

    private fun showToast(msg: String) {
        statusToast = msg
        statusToastMs = 2_200L
    }

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        val clampedDt = dtMs.coerceIn(0L, 50L)
        elapsedMs += clampedDt
        if (statusToastMs > 0L) {
            statusToastMs = (statusToastMs - clampedDt).coerceAtLeast(0L)
            if (statusToastMs == 0L) statusToast = null
        }

        floorSit = settings.segaFloorSit
        val p1 = players.firstOrNull()
        val pose = if (p1 != null && transform != null) {
            p1.resilientMotionPose(transform, settings.landmarkVisibility, cachedTorsoHeight)?.also {
                if (!lastInput.crouching) {
                    cachedTorsoHeight = cachedTorsoHeight?.let { prev -> prev * 0.9f + it.torsoHeight * 0.1f } ?: it.torsoHeight
                }
            }
        } else {
            null
        }

        lastInput = controls.update(
            dtMs = clampedDt,
            pose = pose,
            settings = settings,
            startHoldMs = maxOf((settings.menuHoldSeconds * 1000f).toLong(), RetroSonicControls.START_HOLD_MS),
            autoSpinDash = supportsSpinDash,
        )
        if (!romLoaded) return

        // Update audio volume from app settings
        val vol = (maxOf(settings.musicVolumePercent, settings.effectsVolumePercent) / 100f).coerceIn(0f, 1f)
        if (vol != lastVolume) {
            audioTrack?.setVolume(vol)
            lastVolume = vol
        }

        val frameMs = 1000.0 / coreFps
        frameAccumulatorMs += clampedDt.toDouble()
        var stepped = 0
        while (frameAccumulatorMs >= frameMs && stepped < 2) {
            GenesisCore.nativeSetInput(0, controls.buttonsForFrame(lastInput))
            GenesisCore.nativeRunFrame()
            drainAudioToTrack()
            frameAccumulatorMs -= frameMs
            stepped++
        }
        if (frameAccumulatorMs > frameMs * 2.0) {
            frameAccumulatorMs = 0.0
        }

        if (stepped > 0) {
            if (BuildConfig.DEBUG && lastInput.jumping && !jumpOnLastFrame) {
                Log.d(NoticeCenter.TAG, "[sega] Jump B sent to emulator at ${elapsedMs}ms")
            }
            jumpOnLastFrame = lastInput.jumping
            pullVideoFrame()
        }
    }

    private fun pullVideoFrame() {
        val w = GenesisCore.nativeGetVideoWidth().coerceIn(160, 720)
        val h = GenesisCore.nativeGetVideoHeight().coerceIn(144, 576)
        if (frameBitmap == null || w != frameW || h != frameH) {
            frameW = w
            frameH = h
            frameBitmap = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565)
            frameBuffer = ByteBuffer.allocateDirect(w * h * 2)
        }
        val buf = frameBuffer ?: return
        val bmp = frameBitmap ?: return
        if (GenesisCore.nativeCopyVideoRgb565(buf)) {
            buf.rewind()
            bmp.copyPixelsFromBuffer(buf)
        }
    }

    private fun startAudio(sampleRate: Int) {
        stopAudio()
        try {
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_STEREO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(4096)
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_GAME)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setBufferSizeInBytes(minBuf * 2)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            audioTrack = track
            output.attach(track)
            track.play()
            output.notices.clear("sega-audio")
            lastVolume = -1f
        } catch (e: RuntimeException) {
            stopAudio()
            output.notices.error("sega-audio", tr("Sega sound couldn’t start. Reopen the game to retry.",
                "صدای سگا پخش نشد. بازی را دوباره باز کنید."), "audio", "Sega audio startup failed", e)
        }
    }

    private fun drainAudioToTrack() {
        val track = audioTrack ?: return
        val count = GenesisCore.nativeDrainAudio(audioScratch)
        if (count > 0) {
            track.write(audioScratch, 0, count, AudioTrack.WRITE_NON_BLOCKING)
        }
    }

    private fun stopAudio() {
        audioTrack?.let(output::release)
        audioTrack = null
    }

    override fun draw(canvas: Canvas) {
        bgPaint.shader = bezelGrad
        canvas.drawRect(0f, 0f, GameSpace.WIDTH, GameSpace.HEIGHT, bgPaint)
        bgPaint.shader = null

        if (romLoaded) {
            val bmp = frameBitmap
            if (bmp != null) {
                srcRect.set(0, 0, bmp.width, bmp.height)
                canvas.drawBitmap(bmp, srcRect, screenRect, pixelPaint)
            } else {
                cardPaint.color = Color.BLACK
                canvas.drawRect(screenRect, cardPaint)
            }
            strokePaint.color = 0xFF38BDF8.toInt()
            strokePaint.strokeWidth = 4f
            canvas.drawRect(screenRect, strokePaint)
        } else {
            drawNoRomCard(canvas)
        }

        drawLeftBezel(canvas)
        drawRightBezel(canvas)

        statusToast?.let { msg ->
            tempRect.set(700f, 34f, 1220f, 102f)
            cardPaint.color = 0xDD0F172A.toInt()
            canvas.drawRoundRect(tempRect, 24f, 24f, cardPaint)
            strokePaint.color = 0xFF38BDF8.toInt()
            strokePaint.strokeWidth = 3f
            canvas.drawRoundRect(tempRect, 24f, 24f, strokePaint)
            drawCenteredText(canvas, msg, GameSpace.WIDTH * 0.5f, 78f, 30f, Color.WHITE, maxWidth = 480f)
        }
    }

    private fun drawCenteredText(
        canvas: Canvas,
        text: String,
        x: Float,
        y: Float,
        size: Float,
        color: Int,
        display: Boolean = false,
        maxWidth: Float = 0f,
    ) {
        val localized = AppLocale.digits(text)
        textPaint.typeface = DisplayFont.resolve(display = display)
        textPaint.color = color
        textPaint.textSize = size
        if (maxWidth > 0f) {
            val measured = textPaint.measureText(localized)
            if (measured > maxWidth) {
                textPaint.textSize = size * (maxWidth / measured)
            }
        }
        canvas.drawText(localized, x, y, textPaint)
    }

    private fun drawNoRomCard(canvas: Canvas) {
        tempRect.set(SCREEN_LEFT + 60f, 180f, SCREEN_RIGHT - 60f, 900f)
        cardPaint.color = 0xE60B1530.toInt()
        canvas.drawRoundRect(tempRect, 36f, 36f, cardPaint)
        strokePaint.color = 0xFF3B82F6.toInt()
        strokePaint.strokeWidth = 5f
        canvas.drawRoundRect(tempRect, 36f, 36f, strokePaint)

        val cx = GameSpace.WIDTH * 0.5f
        val maxCardTextW = SCREEN_WIDTH - 200f
        drawCenteredText(canvas, tr("SEGA GENESIS", "سگا جنسیس"), cx, 310f, 62f, 0xFF60A5FA.toInt(), display = true, maxWidth = maxCardTextW)

        val headline = loadError ?: tr("No Sega Genesis ROM loaded yet", "هنوز هیچ بازی سگا جنسیس بارگذاری نشده است")
        drawCenteredText(canvas, headline, cx, 420f, 38f, Color.WHITE, maxWidth = maxCardTextW)

        drawCenteredText(
            canvas,
            tr("Open Phone Controls on the left and tap", "کنترل‌های گوشی را در سمت چپ باز کن و بزن روی"),
            cx, 520f, 30f, 0xFFCBD5E1.toInt(), maxWidth = maxCardTextW,
        )
        drawCenteredText(
            canvas,
            tr("\"Import Sega ROM (.md / .bin / .zip)\"", "«وارد کردن رام سگا (.md / .bin / .gg / .zip)»"),
            cx, 575f, 34f, 0xFFFACC15.toInt(), maxWidth = maxCardTextW,
        )

        drawCenteredText(
            canvas,
            tr(
                "Step left or right to run · Jump to jump",
                "گام به چپ و راست برای دویدن · پرش برای پریدن",
            ),
            cx, 700f, 26f, 0xFF94A3B8.toInt(), maxWidth = maxCardTextW,
        )
        drawCenteredText(
            canvas,
            tr(
                "Hold one hand up 1.5s (or tap START on phone) to start or pause",
                "یک دست را ۱.۵ ثانیه بالا نگه دار (یا دکمه شروع گوشی را بزن) برای شروع یا توقف",
            ),
            cx, 748f, 26f, 0xFF94A3B8.toInt(), maxWidth = maxCardTextW,
        )
    }

    private fun drawLeftBezel(canvas: Canvas) {
        val cx = SCREEN_LEFT * 0.5f
        val maxBezelW = SCREEN_LEFT - 44f
        drawCenteredText(canvas, tr("SEGA", "سگا"), cx, 78f, 28f, 0xFF60A5FA.toInt(), display = true, maxWidth = maxBezelW)
        drawCenteredText(canvas, tr("MOTION PAD", "دسته حرکتی"), cx, 110f, 22f, 0xFFFACC15.toInt(), maxWidth = maxBezelW)

        val romTitle = (activeRom?.title ?: tr("NO ROM", "بدون بازی")).take(14)
        tempRect.set(16f, 140f, SCREEN_LEFT - 16f, 206f)
        cardPaint.color = 0xB3111D3A.toInt()
        canvas.drawRoundRect(tempRect, 16f, 16f, cardPaint)
        drawCenteredText(canvas, romTitle, cx, 180f, 18f, Color.WHITE, maxWidth = maxBezelW)

        val downCue = when {
            floorSit -> tr("Sit on floor", "روی زمین بنشین")
            supportsSpinDash -> tr("Squat = Spin", "اسکات = چرخش")
            activeRom?.title?.contains("sonic", ignoreCase = true) == true ||
                activeRom?.fileName?.contains("sonic", ignoreCase = true) == true -> tr("Squat = Roll", "اسکات = غلت")
            else -> tr("Squat = Duck", "اسکات = خم شدن")
        }
        val cues = listOf(
            "◀ ▶" to tr("Step to move", "با گام حرکت کن"),
            "⬆" to tr("Lean in air", "در هوا خم شو"),
            "⬇" to downCue,
            "✋" to tr("Hold Hand=Start", "دست بالا = شروع"),
        )
        var y = 270f
        for ((icon, label) in cues) {
            tempRect.set(16f, y, SCREEN_LEFT - 16f, y + 116f)
            cardPaint.color = 0x99111D3A.toInt()
            canvas.drawRoundRect(tempRect, 18f, 18f, cardPaint)
            drawCenteredText(canvas, icon, cx, y + 48f, 32f, 0xFFFACC15.toInt())
            drawCenteredText(canvas, label, cx, y + 90f, 20f, 0xFFE2E8F0.toInt(), maxWidth = maxBezelW)
            y += 136f
        }
    }

    private fun drawRightBezel(canvas: Canvas) {
        val left = SCREEN_RIGHT + 16f
        val right = GameSpace.WIDTH - 16f
        val cx = (left + right) * 0.5f

        // Live body position meter (Left | Center | Right)
        drawCenteredText(canvas, tr("STANCE", "موقعیت"), cx, 94f, 20f, 0xFF94A3B8.toInt(), maxWidth = right - left - 12f)

        tempRect.set(left, 114f, right, 162f)
        cardPaint.color = 0xCC0F172A.toInt()
        canvas.drawRoundRect(tempRect, 20f, 20f, cardPaint)
        strokePaint.color = 0xFF334155.toInt()
        strokePaint.strokeWidth = 2f
        canvas.drawRoundRect(tempRect, 20f, 20f, strokePaint)

        val travel = (right - left) * 0.42f
        val radius = travel * lastInput.centerRadius
        cardPaint.color = 0x664ADE80
        canvas.drawRoundRect(cx - radius, 118f, cx + radius, 158f, 12f, 12f, cardPaint)
        val markerX = cx + lastInput.stance * travel
        cardPaint.color = when {
            lastInput.moveIntensity >= 1f -> 0xFF38BDF8.toInt()
            lastInput.movingLeft || lastInput.movingRight -> 0xFF7DD3FC.toInt()
            else -> 0xFF4ADE80.toInt()
        }
        canvas.drawCircle(markerX, 138f, 15f, cardPaint)

        // Live button indicators
        val fullSpeed = lastInput.moveIntensity >= 1f
        drawPadButton(
            canvas, left, 220f, right, 320f,
            when {
                lastInput.nudging && lastInput.movingLeft -> tr("◀ NUDGE", "◀ کمی چپ")
                lastInput.movingLeft && !fullSpeed -> tr("◀ WALK", "◀ راه رفتن")
                else -> tr("◀ LEFT", "◀ چپ")
            },
            lastInput.movingLeft && fullSpeed, 0xFF38BDF8.toInt(),
            fillProgress = if (lastInput.movingLeft && !fullSpeed) lastInput.moveIntensity else 0f,
            fillColor = 0xAA0284C7.toInt(),
        )
        drawPadButton(
            canvas, left, 340f, right, 440f,
            when {
                lastInput.nudging && lastInput.movingRight -> tr("NUDGE ▶", "کمی راست ▶")
                lastInput.movingRight && !fullSpeed -> tr("WALK ▶", "راه رفتن ▶")
                else -> tr("RIGHT ▶", "راست ▶")
            },
            lastInput.movingRight && fullSpeed, 0xFF38BDF8.toInt(),
            fillProgress = if (lastInput.movingRight && !fullSpeed) lastInput.moveIntensity else 0f,
            fillColor = 0xAA0284C7.toInt(),
        )
        drawPadButton(canvas, left, 460f, right, 560f, tr("JUMP (B)", "پرش (B)"), lastInput.jumping, 0xFF4ADE80.toInt())
        val spinLabel = when {
            lastInput.spinDashCharging -> tr("SPIN DASH!", "چرخش سریع!")
            lastInput.crouching && (lastInput.movingLeft || lastInput.movingRight) -> tr("ROLL (▼)", "غلت (▼)")
            floorSit && !controls.floorCalibrated -> tr("SHOW FEET", "پاها دیده شوند")
            floorSit -> tr("SIT (▼)", "نشستن (▼)")
            else -> tr("SQUAT (▼)", "اسکات (▼)")
        }
        drawPadButton(canvas, left, 580f, right, 680f, spinLabel, lastInput.crouching, 0xFFFACC15.toInt())
        drawPadButton(
            canvas, left, 700f, right, 780f,
            if (lastInput.startHoldProgress > 0f && !lastInput.startPulsing) tr("HOLD START…", "نگه دار…") else tr("START", "شروع"),
            lastInput.startPulsing, 0xFFF472B6.toInt(),
            fillProgress = lastInput.startHoldProgress,
            fillColor = 0xAAEC4899.toInt(),
        )
    }

    private fun drawPadButton(
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        label: String,
        active: Boolean,
        activeColor: Int,
        fillProgress: Float = 0f,
        fillColor: Int = 0xAAEC4899.toInt(),
    ) {
        tempRect.set(left, top, right, bottom)
        cardPaint.color = if (active) activeColor else 0x99111D3A.toInt()
        canvas.drawRoundRect(tempRect, 20f, 20f, cardPaint)
        if (!active && fillProgress > 0f) {
            val fillRight = left + (right - left) * fillProgress.coerceIn(0f, 1f)
            tempRect.set(left, top, fillRight, bottom)
            cardPaint.color = fillColor
            canvas.drawRoundRect(tempRect, 20f, 20f, cardPaint)
            tempRect.set(left, top, right, bottom)
        }
        strokePaint.color = if (active || fillProgress > 0f) Color.WHITE else 0xFF334155.toInt()
        strokePaint.strokeWidth = if (active || fillProgress > 0f) 3.5f else 2f
        canvas.drawRoundRect(tempRect, 20f, 20f, strokePaint)
        val textColor = if (active) 0xFF091229.toInt() else if (fillProgress > 0f) Color.WHITE else 0xFF94A3B8.toInt()
        drawCenteredText(canvas, label, (left + right) * 0.5f, (top + bottom) * 0.5f + 8f, 23f, textColor, maxWidth = right - left - 18f)
    }

    override fun summary(): GameSummary = GameSummary(
        phase = if (romLoaded) (activeRom?.title ?: tr("Sega Genesis", "سگا جنسیس")) else tr("Import a ROM", "رام بازی وارد کنید"),
        secondsLeft = (elapsedMs / 1000L).toInt(),
        scores = listOf(0),
        statusBadge = when {
            lastInput.spinDashCharging -> tr("SPIN DASH!", "چرخش سریع!")
            lastInput.jumping -> tr("JUMP", "پرش")
            lastInput.crouching -> tr("ROLL", "غلت")
            else -> null
        },
    )

    override fun release() {
        stopAudio()
        if (romLoaded) {
            GenesisCore.nativeUnload()
            romLoaded = false
        }
        frameBitmap?.recycle()
        frameBitmap = null
        frameBuffer = null
    }

    companion object {
        private const val SCREEN_WIDTH = 1440f // 4:3 inside 1920x1080
        private const val SCREEN_LEFT = (GameSpace.WIDTH - SCREEN_WIDTH) * 0.5f // 240f
        private const val SCREEN_RIGHT = SCREEN_LEFT + SCREEN_WIDTH // 1680f
    }
}
