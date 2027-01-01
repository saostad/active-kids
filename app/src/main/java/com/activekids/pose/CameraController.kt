package com.activekids.pose

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CaptureRequest
import android.hardware.camera2.CaptureResult
import android.hardware.camera2.TotalCaptureResult
import android.os.SystemClock
import android.util.Log
import android.util.Range
import android.util.Size
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.annotation.OptIn
import androidx.camera.camera2.interop.Camera2CameraControl
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.camera2.interop.CaptureRequestOptions
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import androidx.lifecycle.Observer
import com.activekids.core.NoticeCenter
import com.activekids.i18n.tr
import com.activekids.settings.AnalysisResolution
import com.activekids.settings.CameraChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/** One camera picture. Call [done] once, from any thread, to receive the newest picture taken since. */
class CameraPicture(val bitmap: Bitmap, val rotationDegrees: Int, val capturedAtMs: Long, val done: () -> Unit)

/** Opens the chosen camera with CameraX and hands RGBA pictures to [onPicture] on [analysisExecutor]. */
class CameraController(
    private val activity: ComponentActivity,
    private val notices: NoticeCenter,
    private val analysisExecutor: Executor,
    /** Read for every picture, so a changed setting applies at once. */
    private val darkIso: () -> Int,
    private val onPicture: (CameraPicture) -> Unit,
) {
    data class Status(
        val active: Boolean = false,
        val label: String = "Camera not started",
        val zoomRatio: Float? = null,
        val resolution: String? = null,
        /** Highest frame rate requested from the camera. */
        val framesPerSecond: Int? = null,
        /** The room is too dark for the full frame rate, so the camera slows down for a clearer picture. */
        val darkRoom: Boolean = false,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private var bound: Triple<CameraChoice, AnalysisResolution, Int>? = null
    private var frameErrorReported = false
    private var clockReported = false
    private var boundCamera: Camera? = null
    private var zoomObserver: Observer<CameraState>? = null
    private var zoomRequest = 0L
    // Ring of reusable RGBA bitmaps touched strictly on analysisExecutor to avoid 3.7 MB LOS allocations per frame.
    private val bitmapRing = arrayOfNulls<Bitmap>(BITMAP_RING_SIZE)
    private var ringIndex = 0
    private var tightRowBuffer: ByteBuffer? = null
    private var rowScratch = ByteArray(0)

    fun bind(choice: CameraChoice, resolution: AnalysisResolution, framesPerSecond: Int) {
        val wanted = Triple(choice, resolution, framesPerSecond)
        if (bound == wanted) return
        detachZoomObserver()
        bound = wanted
        _status.value = Status(label = tr("Starting camera…", "در حال روشن کردن دوربین…"))
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            if (bound !== wanted) return@addListener
            try {
                bindWith(future.get(), choice, resolution, framesPerSecond)
                notices.clear(KEY_START)
            } catch (e: Exception) {
                bound = null
                _status.value = Status(label = tr("Camera failed to start", "خطا در روشن شدن دوربین"))
                notices.error(
                    KEY_START,
                    tr(
                        "The camera could not start. Close other camera apps and reopen Active Kids.",
                        "دوربین روشن نشد. برنامه‌های دیگر دوربین را ببندید و اکتیو کیدز را دوباره باز کنید.",
                    ),
                    "camera",
                    "bindToLifecycle failed",
                    e,
                    mapOf("choice" to choice.name, "resolution" to resolution.name),
                )
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    fun unbind() {
        if (bound == null) return
        bound = null
        detachZoomObserver()
        boundCamera = null
        _status.value = Status(active = false, label = tr("Camera stopped", "دوربین متوقف شد"))
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            if (bound != null) return@addListener
            try {
                future.get().unbindAll()
                notices.clear("camera-stop")
            } catch (e: Exception) {
                notices.error("camera-stop", tr("Camera could not stop. Close Active Kids and reopen it.",
                    "دوربین متوقف نشد. برنامه را ببندید و دوباره باز کنید."), "camera", "unbindAll failed", e)
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun bindWith(
        provider: ProcessCameraProvider, choice: CameraChoice, resolution: AnalysisResolution, framesPerSecond: Int,
    ) {
        val (selector, label) = chooseCamera(provider, choice)
        val ranges = CameraSpeed.rangesOf(Camera2Interop.getCameraCharacteristics(provider.getCameraInfo(selector)))
        val speed = CameraSpeed.steady(ranges, framesPerSecond)
        val darkSpeed = CameraSpeed.darkRoom(ranges, framesPerSecond)
        if (speed == null || speed.second < framesPerSecond) {
            // The camera line on the home screen shows the frame rate in use.
            Log.w(TAG, "fallback=true attempted=${framesPerSecond}fps reason=unsupported fallback=${speed ?: "camera default"}")
        }

        val builder = ImageAnalysis.Builder()
            .setResolutionSelector(
                ResolutionSelector.Builder()
                    .setResolutionStrategy(
                        ResolutionStrategy(
                            Size(resolution.width, resolution.height),
                            ResolutionStrategy.FALLBACK_RULE_CLOSEST_HIGHER_THEN_LOWER,
                        ),
                    )
                    .build(),
            )
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setOutputImageFormat(ImageAnalysis.OUTPUT_IMAGE_FORMAT_RGBA_8888)
            .setTargetRotation(activity.display?.rotation ?: Surface.ROTATION_90)
        if (speed != null) {
            Camera2Interop.Extender(builder)
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(speed.first, speed.second))
                .apply { if (darkSpeed != null && darkSpeed != speed) setSessionCaptureCallback(watchLight(speed, darkSpeed)) }
        }
        val analysis = builder.build()
        analysis.setAnalyzer(analysisExecutor, ::analyze)

        provider.unbindAll()
        val camera = provider.bindToLifecycle(activity, selector, analysis)
        boundCamera = camera
        val actual = analysis.resolutionInfo?.resolution?.let { "${it.width}×${it.height}" }
        _status.value = Status(active = true, label = label, resolution = actual, framesPerSecond = speed?.second)
        if (choice == CameraChoice.REAR_WIDEST) {
            // CameraX resets zoom when the camera closes. A request while the
            // lifecycle is still opening can be cancelled before the first frame.
            val observer = Observer<CameraState> { state ->
                if (camera !== boundCamera) return@Observer
                zoomRequest++
                if (state.type == CameraState.Type.OPEN) zoomOutFully(camera, zoomRequest)
            }
            zoomObserver = observer
            camera.cameraInfo.cameraState.observe(activity, observer)
        } else {
            notices.clear(KEY_ZOOM)
        }
    }

    private fun detachZoomObserver() {
        zoomRequest++
        zoomObserver?.let { boundCamera?.cameraInfo?.cameraState?.removeObserver(it) }
        zoomObserver = null
    }

    /** Keeps the fast frame rate while there is light for it, and follows the light when that changes. */
    @OptIn(ExperimentalCamera2Interop::class)
    private fun watchLight(fast: Pair<Int, Int>, dark: Pair<Int, Int>) = object : CameraCaptureSession.CaptureCallback() {
        private val light = CameraSpeed.LightWatch(fastFrameNs = 1_000_000_000L / fast.second)

        override fun onCaptureCompleted(session: CameraCaptureSession, request: CaptureRequest, result: TotalCaptureResult) {
            val iso = result.get(CaptureResult.SENSOR_SENSITIVITY) ?: return
            val exposure = result.get(CaptureResult.SENSOR_EXPOSURE_TIME) ?: return
            if (!light.update(iso, exposure, darkIso(), SystemClock.uptimeMillis())) return
            val isDark = light.dark
            ContextCompat.getMainExecutor(activity).execute { applySpeed(if (isDark) dark else fast, isDark, iso) }
        }
    }

    @OptIn(ExperimentalCamera2Interop::class)
    private fun applySpeed(speed: Pair<Int, Int>, isDark: Boolean, iso: Int) {
        val camera = boundCamera ?: return
        val done = Camera2CameraControl.from(camera.cameraControl).setCaptureRequestOptions(
            CaptureRequestOptions.Builder()
                .setCaptureRequestOption(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(speed.first, speed.second)).build(),
        )
        done.addListener({
            try {
                done.get()
                // The camera line on the home screen shows that the room is dark.
                if (isDark) Log.w(TAG, "fallback=true attempted=steady ${speed.second}fps reason=dark room, iso $iso fallback=$speed")
                _status.value = _status.value.copy(darkRoom = isDark)
            } catch (e: Exception) {
                if (camera !== boundCamera) return@addListener
                notices.fallback(
                    KEY_SPEED,
                    tr("The camera couldn't adjust to the light in the room.", "دوربین نتوانست خود را با نور اتاق تنظیم کند."),
                    "camera", "frame rate $speed", e.javaClass.simpleName + ": " + e.message, "previous frame rate",
                )
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    /** Picks the camera; for "widest", the rear camera with the shortest focal length. */
    private fun chooseCamera(provider: ProcessCameraProvider, choice: CameraChoice): Pair<CameraSelector, String> {
        val wantFront = choice == CameraChoice.FRONT
        val primary = if (wantFront) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA
        if (!provider.hasCamera(primary)) {
            val other = if (wantFront) CameraSelector.DEFAULT_BACK_CAMERA else CameraSelector.DEFAULT_FRONT_CAMERA
            notices.fallback(
                KEY_CHOICE,
                if (wantFront) tr("The front camera isn't available, so the other camera is used.", "دوربین جلو در دسترس نیست؛ از دوربین پشت استفاده می‌شود.")
                else tr("The rear camera isn't available, so the other camera is used.", "دوربین پشت در دسترس نیست؛ از دوربین جلو استفاده می‌شود."),
                "camera", "open ${choice.name}", "no such camera", "opposite camera",
            )
            return other to if (wantFront) tr("Rear camera", "دوربین پشت") else tr("Front camera", "دوربین جلو")
        }
        notices.clear(KEY_CHOICE)
        if (choice != CameraChoice.REAR_WIDEST) return primary to choice.label

        val backCameras = provider.availableCameraInfos.filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
        val widest: CameraInfo? = backCameras.minByOrNull { info ->
            Camera2Interop.getCameraCharacteristics(info)
                .get(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)
                ?.minOrNull() ?: Float.MAX_VALUE
        }
        if (widest == null) return primary to tr("Rear camera", "دوربین پشت")
        val selector = CameraSelector.Builder().addCameraFilter { infos -> infos.filter { it == widest } }.build()
        return selector to tr("Rear camera (widest lens)", "دوربین پشت (عریض‌ترین لنز)")
    }

    /** On Pixels the ultrawide is reached through zoom below 1×. If that's not offered, say so. */
    private fun zoomOutFully(camera: Camera, request: Long) {
        val minZoom = camera.cameraInfo.zoomState.value?.minZoomRatio ?: 1f
        if (minZoom >= 0.99f) {
            notices.fallback(
                KEY_ZOOM,
                tr(
                    "This camera doesn't offer an ultrawide view to apps, so the normal rear view is used. Stand further back.",
                    "این دوربین نمای فوق‌عریض در اختیار برنامه‌ها نمی‌گذارد؛ از نمای عادی استفاده می‌شود. کمی عقب‌تر بایستید.",
                ),
                "camera", "zoom below 1x", "minZoomRatio=$minZoom", "zoom 1x",
            )
            _status.value = _status.value.copy(zoomRatio = 1f)
            return
        }
        val zoomFuture = camera.cameraControl.setZoomRatio(minZoom)
        zoomFuture.addListener({
            // A superseded session must never overwrite the active lens status.
            if (request != zoomRequest || camera !== boundCamera ||
                camera.cameraInfo.cameraState.value?.type != CameraState.Type.OPEN) return@addListener
            try {
                zoomFuture.get()
                notices.clear(KEY_ZOOM)
                _status.value = _status.value.copy(zoomRatio = minZoom)
                Log.i(TAG, "Wide camera ready zoom=$minZoom")
            } catch (e: Exception) {
                notices.fallback(
                    KEY_ZOOM,
                    tr(
                        "Couldn't switch to the ultrawide view, so the normal rear view is used.",
                        "تغییر به نمای فوق‌عریض ممکن نشد؛ از نمای عادی دوربین پشت استفاده می‌شود.",
                    ),
                    "camera", "setZoomRatio($minZoom)", e.javaClass.simpleName + ": " + e.message, "zoom 1x",
                )
                _status.value = _status.value.copy(zoomRatio = 1f)
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    private fun analyze(proxy: ImageProxy) {
        // Only the handed-over picture decides when CameraX may send the next one.
        var handedOver = false
        try {
            val captured = capturedAtMs(proxy.imageInfo.timestamp)
            val raw = copyToReusableBitmap(proxy)
            val open = AtomicBoolean(true)
            frameErrorReported = false
            handedOver = true
            onPicture(CameraPicture(raw, proxy.imageInfo.rotationDegrees, captured) { if (open.getAndSet(false)) proxy.close() })
        } catch (e: Exception) {
            if (handedOver) proxy.close()
            if (!frameErrorReported) {
                frameErrorReported = true
                notices.error(
                    KEY_FRAME,
                    tr("Some camera frames could not be read.", "برخی فریم‌های دوربین قابل خواندن نبودند."),
                    "camera", "analyze frame failed", e,
                )
            }
        } finally {
            if (!handedOver) proxy.close()
        }
    }

    private fun capturedAtMs(sensorNs: Long): Long {
        CaptureClock.toUptimeMs(sensorNs, System.nanoTime(), SystemClock.elapsedRealtimeNanos())?.let { return it }
        if (!clockReported) {
            clockReported = true
            notices.fallback(
                KEY_CLOCK,
                tr("This camera doesn't report when pictures are taken, so jumps may register a little late.",
                    "این دوربین زمان گرفتن تصویر را گزارش نمی‌کند؛ ممکن است پرش‌ها کمی دیرتر ثبت شوند."),
                "camera", "sensor timestamp", "timestamp fits no clock", "arrival time",
            )
        }
        return SystemClock.uptimeMillis()
    }

    private fun copyToReusableBitmap(proxy: ImageProxy): Bitmap {
        val plane = proxy.planes.firstOrNull()
        val w = proxy.width
        val h = proxy.height
        if (plane == null || plane.pixelStride != 4 || w <= 0 || h <= 0) {
            return proxy.toBitmap()
        }
        return try {
            var bmp = bitmapRing[ringIndex]
            if (bmp == null || bmp.isRecycled || bmp.width != w || bmp.height != h) {
                bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                bitmapRing[ringIndex] = bmp
            }
            ringIndex = (ringIndex + 1) % BITMAP_RING_SIZE

            val src = plane.buffer.duplicate()
            src.clear()
            val tightRowBytes = w * 4
            val neededBytes = tightRowBytes * h
            val rowStride = plane.rowStride

            if (rowStride == tightRowBytes && src.remaining() >= neededBytes) {
                bmp.copyPixelsFromBuffer(src)
                return bmp
            }
            if (rowStride > tightRowBytes && src.remaining() >= (h - 1) * rowStride + tightRowBytes) {
                val tight = tightRowBuffer?.takeIf { it.capacity() >= neededBytes }
                    ?: ByteBuffer.allocateDirect(neededBytes).also { tightRowBuffer = it }
                if (rowScratch.size != tightRowBytes) rowScratch = ByteArray(tightRowBytes)
                tight.clear()
                for (row in 0 until h) {
                    src.position(row * rowStride)
                    src.get(rowScratch, 0, tightRowBytes)
                    tight.put(rowScratch)
                }
                tight.flip()
                bmp.copyPixelsFromBuffer(tight)
                return bmp
            }
            proxy.toBitmap()
        } catch (_: RuntimeException) {
            proxy.toBitmap()
        }
    }

    private companion object {
        const val KEY_START = "camera-start"
        const val KEY_CHOICE = "camera-choice"
        const val KEY_ZOOM = "camera-zoom"
        const val KEY_FRAME = "camera-frame"
        const val KEY_SPEED = "camera-speed"
        const val KEY_CLOCK = "camera-clock"
        const val TAG = "CameraController"
        const val BITMAP_RING_SIZE = 5
    }
}
