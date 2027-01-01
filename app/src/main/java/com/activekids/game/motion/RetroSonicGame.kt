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
import com.activekids.game.HintBudget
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
    hintRepeats: Int = AppSettings().helperHintRepeats,
) : Game {

    private val resolvedInitialRom: GenesisRomInfo? = initialRom ?: romLibrary?.selectedRom()

    override val kind: GameKind = GameKind.RETRO_SONIC
    override val firstPersonRideActive: Boolean get() = romLoaded
    private var practice = SkyRelayPlayback()
    override val musicActive get() = romLoaded && activeRom?.isPractice == true && elapsedMs > 0
    override val holdMusic get() = musicActive && practice.paused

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
    private var supportsSpinDash = false
    internal var kombat = false
        private set
    private var romLoaded = false
    private var loadError: String? = null
    private var coreFps = 60.0
    private val frameClock = GenesisFrameClock()
    private val hints = HintBudget(hintRepeats)
    private var gestureId = 0L
    internal val practiceTimeMs: Long? get() = elapsedMs.takeIf { activeRom?.isPractice == true && romLoaded }
    private var jumpOnLastFrame = false
    private var elapsedMs = 0L
    private var cachedTorsoHeight: Float? = null
    private var statusToast: String? = null
    private var statusToastMs = 0L

    private var choosingFighter = false
    private var modeMenu: ByteArray? = null
    private var attemptedMenu = false
    private var punchUntil = 0L
    private var kickUntil = 0L
    private var upperUntil = 0L
    private var lastStrikeMask = 0
    private var frameBitmap: Bitmap? = null
    private var frameBuffer: ByteBuffer? = null
    private var frameW = 320
    private var frameH = 224

    private var audioTrack: AudioTrack? = null
    private val audioQueue = GenesisAudioQueue()
    private var lastVolume = -1f
    private var audioSuspended = false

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

    private fun resetPlayback() {
        choosingFighter = false
        frameClock.reset()
        audioQueue.reset()
        audioTrack?.let {
            it.pause()
            it.flush()
            if (!audioSuspended) it.play()
        }
        reclaimControls()
    }

    // A returning player can have a new tracking ID and be standing in a different spot.
    fun reclaimControls() {
        jumpOnLastFrame = false
        cachedTorsoHeight = null
        controls.reset()
        punchUntil = 0L
        kickUntil = 0L
        upperUntil = 0L
        lastStrikeMask = 0
    }

    private fun cartridgeError(message: String, detail: String): Boolean {
        loadError = message
        output.notices.error("sega-load", message, "sega", detail)
        return false
    }

    fun loadRom(rom: GenesisRomInfo): Boolean {
        release()
        activeRom = rom
        modeMenu = null
        attemptedMenu = false
        practice = SkyRelayPlayback()
        statusToast = null
        supportsSpinDash = RetroSonicControls.supportsSpinDash(rom)
        kombat = rom.isKombat
        loadError = null
        elapsedMs = 0L
        resetPlayback()
        if (!GenesisCore.isAvailable) {
            return cartridgeError(tr("Genesis is unavailable. Reinstall the app.",
                "شبیه‌ساز سگا در دسترس نیست. برنامه را دوباره نصب کن."), "Core unavailable")
        }
        val (file, bytes) = runCatching {
            if (rom.isPractice) {
                checkNotNull(context).assets.open(GenesisRomLibrary.PRACTICE_FILE).use {
                    checkNotNull(romLibrary).stagePractice(it)
                }
            } else {
                val file = File(rom.filePath)
                file to file.inputStream().use { GenesisRomLibrary.readLimited(it) }.also { require(it.isNotEmpty()) }
            }
        }.getOrElse {
            return cartridgeError(tr("Can’t read this game. Choose another cartridge.",
                "خواندن بازی ممکن نشد. بازی دیگری انتخاب کن."), "Cartridge read failed (${it.javaClass.simpleName})")
        }
        if (!GenesisCore.nativeLoadRom(file.absolutePath, bytes)) {
            return cartridgeError(tr("Can’t run this game. Check the file and try again.",
                "اجرای بازی ممکن نشد. فایل را بررسی کن و دوباره امتحان کن."), "Core rejected cartridge")
        }
        output.notices.clear("sega-load")
        romLoaded = true
        coreFps = GenesisCore.nativeGetFps().coerceIn(45.0, 65.0)
        val sampleRate = GenesisCore.nativeGetSampleRate().coerceIn(22050, 96000)
        startAudio(sampleRate)
        if (!rom.isPractice) showToast(tr("Loaded ${rom.title}", "${rom.title} بارگذاری شد"))
        return true
    }

    fun strike(action: KombatStrike) {
        if (romLoaded && kombat && !audioSuspended) controls.strike(action)
    }

    fun pressStart() {
        controls.pulseStart()
        showToast(tr("START", "شروع"))
    }

    /** A session-only bookmark, separate from any quick save the player made. */
    fun returnToModes(): Boolean {
        val state = modeMenu ?: return false
        if (!romLoaded || !kombat) return false
        if (!GenesisCore.nativeUnserialize(state)) {
            output.notices.error("sega-modes", tr("Can't return to the game menu. Reopen the game.",
                "بازگشت به منوی مبارزه ممکن نشد. بازی را دوباره باز کن."), "sega", "Mode bookmark restore failed")
            return false
        }
        resetPlayback()
        elapsedMs = 0L
        statusToast = null
        output.notices.clear("sega-modes")
        return true
    }

    fun resetConsole() {
        if (!romLoaded) return
        GenesisCore.nativeReset()
        practice = SkyRelayPlayback()
        elapsedMs = 0L
        resetPlayback()
        showToast(tr("Console Reset", "راه‌اندازی مجدد کنسول"))
    }

    fun saveQuickState(): Boolean {
        val rom = activeRom ?: return false
        val lib = romLibrary ?: return false
        if (!romLoaded) return false
        runCatching {
            val state = checkNotNull(GenesisCore.nativeSerialize())
            lib.saveState(rom.id, if (rom.isPractice) practice.save(state) else state)
        }.getOrElse {
            val message = tr("Couldn’t save. Check free space and retry.", "ذخیره نشد. فضای خالی را بررسی کن و دوباره امتحان کن.")
            output.notices.error("sega-save", message, "sega", "Save failed (${it.javaClass.simpleName})")
            showToast(message)
            return false
        }
        output.notices.clear("sega-save")
        showToast(tr("State Saved!", "بازی ذخیره شد!"))
        return true
    }

    fun loadQuickState(): Boolean {
        val rom = activeRom ?: return false
        val lib = romLibrary ?: return false
        if (!romLoaded) return false
        runCatching {
            val data = lib.loadState(rom.id) ?: run {
                showToast(tr("No saved state yet", "هنوز ذخیره‌ای ثبت نشده"))
                return false
            }
            check(if (rom.isPractice) practice.restore(data, GenesisCore::nativeUnserialize)
                else GenesisCore.nativeUnserialize(data))
        }.getOrElse {
            val message = tr("Can’t restore this save. Restart the game.", "ذخیره باز نشد. بازی را از نو اجرا کن.")
            output.notices.error("sega-restore", message, "sega", "Restore failed (${it.javaClass.simpleName})")
            showToast(message)
            return false
        }
        output.notices.clear("sega-restore")
        resetPlayback()
        showToast(tr("State Loaded!", "بازی بارگذاری شد!"))
        return true
    }

    private fun showToast(msg: String) {
        statusToast = msg
        statusToastMs = 2_200L
    }

    override fun update(dtMs: Long, players: List<TrackedPlayer>, transform: FrameTransform?, settings: AppSettings) {
        val clampedDt = dtMs.coerceAtLeast(0L)
        elapsedMs += clampedDt
        if (statusToastMs > 0L) {
            statusToastMs = (statusToastMs - clampedDt).coerceAtLeast(0L)
            if (statusToastMs == 0L) statusToast = null
        }

        val p1 = players.firstOrNull()
        val pose = if (p1 != null && transform != null && !(kombat && p1.isCoasting)) {
            p1.resilientMotionPose(transform, settings.landmarkVisibility, cachedTorsoHeight)?.also {
                if (!lastInput.crouching) {
                    cachedTorsoHeight = cachedTorsoHeight?.let { prev -> prev * 0.9f + it.torsoHeight * 0.1f } ?: it.torsoHeight
                }
            }
        } else {
            null
        }

        val previous = lastInput
        lastInput = controls.update(
            dtMs = clampedDt,
            pose = if (kombat && pose != null && p1 != null && transform != null)
                p1.forTakeoff(pose, transform, settings.landmarkVisibility) else pose,
            settings = settings,
            startHoldMs = maxOf((settings.menuHoldSeconds * 1000f).toLong(), RetroSonicControls.START_HOLD_MS),
            autoSpinDash = supportsSpinDash,
            kombat = kombat,
            choosingFighter = choosingFighter,
        )
        if (!romLoaded) return

        if ((lastInput.movingLeft && !previous.movingLeft) || (lastInput.movingRight && !previous.movingRight)) {
            hints.show("step", gestureId++)
        }
        if (lastInput.jumping && !previous.jumping) hints.show("jump", gestureId++)
        if (lastInput.crouching && !previous.crouching) hints.show("duck", gestureId++)
        if (lastInput.startPulsing && !previous.startPulsing) hints.show("start", gestureId++)
        if (kombat) {
            val tapped = lastInput.buttonMask and previous.buttonMask.inv()
            if (tapped and GenesisButtons.A != 0) hints.show("punch", gestureId++)
            if (tapped and GenesisButtons.C != 0) hints.show("kick", gestureId++)
            if (tapped and GenesisButtons.X != 0) hints.show("uppercut", gestureId++)
        }

        val included = activeRom?.isPractice == true
        val vol = settings.cartridgeGain(included)
        if (vol != lastVolume) {
            audioTrack?.setVolume(vol)
            lastVolume = vol
        }

        val stepped = frameClock.advance(clampedDt, coreFps)
        repeat(stepped) {
            val buttons = controls.buttonsForFrame(lastInput)
            if (kombat) {
                val hits = buttons and (GenesisButtons.A or GenesisButtons.C or GenesisButtons.X)
                val taps = hits and lastStrikeMask.inv()
                lastStrikeMask = hits
                if (taps != 0) {
                    val until = elapsedMs + settings.mechanics.segaStrikeLightMs
                    if (taps and GenesisButtons.A != 0) punchUntil = until
                    if (taps and GenesisButtons.C != 0) kickUntil = until
                    if (taps and GenesisButtons.X != 0) upperUntil = until
                    Log.i(NoticeCenter.TAG, "[sega] strike mask=$taps sent at ${elapsedMs}ms")
                }
            }
            if (included) practice.frame(buttons)
            GenesisCore.nativeSetInput(0, if (included) buttons or settings.skyRelayButtons() else buttons)
            GenesisCore.nativeRunFrame()
            drainAudioToTrack()
        }

        if (stepped > 0) {
            if (BuildConfig.DEBUG && lastInput.jumping && !jumpOnLastFrame) {
                Log.d(NoticeCenter.TAG, "[sega] Jump sent to emulator at ${elapsedMs}ms")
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
            choosingFighter = kombat && KombatPicker.visible(buf, w, h)
            if (kombat && !attemptedMenu && KombatPicker.modes(buf, w, h)) {
                attemptedMenu = true
                modeMenu = GenesisCore.nativeSerialize()
                if (modeMenu == null) output.notices.error("sega-modes",
                    tr("Game menu shortcut unavailable. Use Games to leave the credits.",
                        "میان‌بر منو آماده نشد. برای خروج از تیتراژ «بازی‌ها» را بزن."),
                    "sega", "Mode bookmark could not be created")
            }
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
            if (!audioSuspended) track.play()
            output.notices.clear("sega-audio")
            lastVolume = -1f
        } catch (e: RuntimeException) {
            stopAudio()
            output.notices.error("sega-audio", tr("Sega sound couldn’t start. Reopen the game to retry.",
                "صدای سگا پخش نشد. بازی را دوباره باز کنید."), "audio", "Sega audio startup failed", e)
        }
    }

    fun suspendAudio(suspended: Boolean) {
        if (audioSuspended == suspended) return
        audioSuspended = suspended
        val track = audioTrack ?: return
        try {
            if (suspended) track.pause() else track.play()
        } catch (e: IllegalStateException) {
            stopAudio()
            output.notices.error("sega-audio", tr("Sega sound stopped. Reopen the game to retry.",
                "صدای سگا قطع شد. بازی را دوباره باز کن."), "audio", "Sega pause or resume failed", e)
        }
    }

    private fun drainAudioToTrack() {
        val track = audioTrack
        val written = audioQueue.pump(GenesisCore::nativeDrainAudio) { samples, offset, count ->
            track?.write(samples, offset, count, AudioTrack.WRITE_NON_BLOCKING) ?: count
        }
        if (written < 0) {
            stopAudio()
            output.notices.error("sega-audio", tr("Sega sound stopped. Reopen the game to retry.",
                "صدای سگا قطع شد. بازی را دوباره باز کن."), "audio", "Sega write failed ($written)")
        }
    }

    private fun stopAudio() {
        audioQueue.reset()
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
                "Hold one hand up or tap START on your phone",
                "یک دست را بالا نگه دار یا دکمهٔ شروع گوشی را بزن",
            ),
            cx, 748f, 26f, 0xFF94A3B8.toInt(), maxWidth = maxCardTextW,
        )
    }

    private fun drawLeftBezel(canvas: Canvas) {
        val cx = SCREEN_LEFT * 0.5f
        val maxBezelW = SCREEN_LEFT - 44f
        drawCenteredText(canvas, tr("SEGA", "سگا"), cx, 78f, 28f, 0xFF60A5FA.toInt(), display = true, maxWidth = maxBezelW)
        drawCenteredText(canvas, tr("MOTION PAD", "دسته حرکتی"), cx, 110f, 22f, 0xFFFACC15.toInt(), maxWidth = maxBezelW)

        val romTitle = if (kombat) "UMK 3" else (activeRom?.title ?: tr("NO ROM", "بدون بازی")).take(14)
        tempRect.set(16f, 140f, SCREEN_LEFT - 16f, 206f)
        cardPaint.color = 0xB3111D3A.toInt()
        canvas.drawRoundRect(tempRect, 16f, 16f, cardPaint)
        drawCenteredText(canvas, romTitle, cx, 180f, 25f, Color.WHITE, maxWidth = maxBezelW)

        val downCue = when {
            supportsSpinDash -> tr("Sit to spin", "بنشین و بچرخ")
            activeRom?.isPractice == true -> tr("Duck or drop", "خم شو یا پایین بیا")
            else -> tr("Sit for Down", "بنشین")
        }
        if (kombat) {
            drawGesture(canvas, 4, "punch", tr("Punch", "مشت بزن"), lastInput.buttonMask and GenesisButtons.A != 0)
            drawGesture(canvas, 5, "kick", tr("Lift one knee", "یک زانو بالا"), elapsedMs < kickUntil)
        }
        drawGesture(canvas, 0, "step", if (choosingFighter) tr("Lean to choose", "کمی کج شو") else tr("Step sideways", "قدم به طرفین"), lastInput.movingLeft || lastInput.movingRight)
        drawGesture(canvas, 1, "jump", tr("Jump", "بپر"), lastInput.jumping)
        drawGesture(canvas, 2, "duck", downCue, lastInput.crouching)
        drawGesture(canvas, 3, "start", tr("Hold a hand up", "دست را بالا نگه دار"),
            lastInput.startHoldProgress > 0f)
    }

    // Use the side rail to demonstrate each pose. The cartridge always keeps its full 4:3 viewport.
    private fun drawGesture(canvas: Canvas, index: Int, key: String, label: String, active: Boolean) {
        val cx = SCREEN_LEFT * .5f
        val y = if (kombat) 267f + 137f * index else 300f + 177f * index
        val tint = when (index) {
            0 -> 0xFF38BDF8.toInt()
            1 -> 0xFF4ADE80.toInt()
            2 -> 0xFFFACC15.toInt()
            4 -> 0xFFFF9A48.toInt()
            5 -> 0xFF56E4CF.toInt()
            else -> 0xFFF472B6.toInt()
        }
        cardPaint.color = if (active) tint else 0xFF1B2D52.toInt()
        canvas.drawCircle(cx, y, if (kombat) 42f else 54f, cardPaint)
        val ink = if (active) 0xFF091229.toInt() else tint
        val duck = index == 2
        val hop = index == 1
        val stride = index == 0
        val hip = if (duck) y + 19f else if (hop) y - 2f else y + 7f
        val shoulder = hip - 20f
        val x = cx + if (stride && active) lastInput.stance * 9f else if (duck || index >= 4) -9f else 0f
        cardPaint.color = ink
        canvas.drawCircle(x, shoulder - 13f, 8f, cardPaint)
        strokePaint.color = ink
        strokePaint.strokeWidth = 7f
        strokePaint.strokeCap = Paint.Cap.ROUND
        canvas.drawLine(x, shoulder, x, hip, strokePaint)
        for (side in -1..1 step 2) {
            val wristY = when {
                hop || (index == 3 && side == 1) -> shoulder - 17f
                stride || duck -> shoulder
                else -> shoulder + 17f
            }
            val kneeX = if (duck) x + 16f + side * 6f else x + side * 12f
            val kneeY = if (duck || hop) hip - 2f else hip + 12f
            val footY = if (hop) y + 14f else y + 34f
            if (index == 4 && side == 1) {
                canvas.drawLine(x, shoulder, x + 37f, shoulder, strokePaint)
                canvas.drawCircle(x + 37f, shoulder, 6f, cardPaint)
            } else canvas.drawLine(x, shoulder, x + side * 23f, wristY, strokePaint)
            if (index == 5 && side == 1) {
                canvas.drawLine(x, hip, x + 37f, hip - 12f, strokePaint)
            } else {
                canvas.drawLine(x, hip, kneeX, kneeY, strokePaint)
                canvas.drawLine(kneeX, kneeY, if (stride) x + side * 24f else kneeX, footY, strokePaint)
            }
        }
        if (hop) canvas.drawLine(cx - 13f, y + 36f, cx + 13f, y + 36f, strokePaint)
        strokePaint.strokeCap = Paint.Cap.BUTT
        if (!hints.exhausted(key)) {
            drawCenteredText(canvas, label, cx, y + (if (kombat) 71f else 90f), 24f, Color.WHITE, maxWidth = SCREEN_LEFT - 30f)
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
        val jumpLabel = if (kombat) tr("JUMP ↑", "پرش ↑") else tr("JUMP (B)", "پرش (B)")
        drawPadButton(canvas, left, 460f, right, 560f, jumpLabel, lastInput.jumping, 0xFF4ADE80.toInt())
        if (kombat) {
            drawPadButton(canvas, left, 794f, right, 871f, tr("PUNCH (A)", "مشت (A)"),
                elapsedMs < punchUntil, 0xFFFF9A48.toInt())
            val lift = controls.kickHeight
            val kickLabel = if (lift == null && elapsedMs >= kickUntil) tr("Show knees", "زانوها در کادر")
                else tr("KICK (C)", "لگد (C)")
            drawPadButton(canvas, left, 885f, right, 962f, kickLabel,
                elapsedMs < kickUntil, 0xFF56E4CF.toInt(),
                fillProgress = lift ?: 0f, fillColor = 0xA012807E.toInt())
            drawPadButton(canvas, left, 976f, right, 1053f, tr("UPPERCUT", "آپرکات"),
                elapsedMs < upperUntil, 0xFFFFCB5B.toInt())
        }
        val downPressed = (lastInput.buttonMask and GenesisButtons.DOWN) != 0
        val downLabel = when {
            lastInput.spinDashCharging -> tr("DOWN + B", "پایین + B")
            else -> tr("DOWN (▼)", "پایین (▼)")
        }
        drawPadButton(canvas, left, 580f, right, 680f, downLabel, downPressed, 0xFFFACC15.toInt())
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
            kombat && lastInput.buttonMask and GenesisButtons.X != 0 -> tr("UPPERCUT", "آپرکات")
            kombat && lastInput.buttonMask and GenesisButtons.A != 0 -> tr("PUNCH", "مشت")
            kombat && lastInput.buttonMask and GenesisButtons.C != 0 -> tr("KICK", "لگد")
            lastInput.spinDashCharging -> tr("SPIN DASH!", "چرخش سریع!")
            lastInput.jumping -> tr("JUMP", "پرش")
            lastInput.crouching -> tr("DOWN", "پایین")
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
