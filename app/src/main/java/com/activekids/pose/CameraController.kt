package com.activekids.pose

import android.graphics.Bitmap
import android.hardware.camera2.CameraCharacteristics
import android.util.Size
import android.view.Surface
import androidx.activity.ComponentActivity
import androidx.camera.camera2.interop.Camera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.core.content.ContextCompat
import com.activekids.core.NoticeCenter
import com.activekids.i18n.tr
import com.activekids.settings.AnalysisResolution
import com.activekids.settings.CameraChoice
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.nio.ByteBuffer
import java.util.concurrent.Executor

/** Opens the chosen camera with CameraX and hands RGBA bitmaps + rotationDegrees to [onBitmap] on [analysisExecutor]. */
class CameraController(
    private val activity: ComponentActivity,
    private val notices: NoticeCenter,
    private val analysisExecutor: Executor,
    private val shouldProcess: () -> Boolean = { true },
    private val onBitmap: (Bitmap, Int) -> Unit,
) {
    data class Status(
        val active: Boolean = false,
        val label: String = "Camera not started",
        val zoomRatio: Float? = null,
        val resolution: String? = null,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    private var bound: Pair<CameraChoice, AnalysisResolution>? = null
    private var frameErrorReported = false
    // Ring of reusable RGBA bitmaps touched strictly on analysisExecutor to avoid 3.7 MB LOS allocations per frame.
    private val bitmapRing = arrayOfNulls<Bitmap>(BITMAP_RING_SIZE)
    private var ringIndex = 0
    private var tightRowBuffer: ByteBuffer? = null
    private var rowScratch = ByteArray(0)

    fun bind(choice: CameraChoice, resolution: AnalysisResolution) {
        if (bound == choice to resolution) return
        bound = choice to resolution
        _status.value = Status(label = tr("Starting camera…", "در حال روشن کردن دوربین…"))
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            try {
                bindWith(future.get(), choice, resolution)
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
        _status.value = Status(active = false, label = tr("Camera stopped", "دوربین متوقف شد"))
        val future = ProcessCameraProvider.getInstance(activity)
        future.addListener({
            try {
                future.get().unbindAll()
                notices.clear("camera-stop")
            } catch (e: Exception) {
                notices.error("camera-stop", tr("Camera could not stop. Close Active Kids and reopen it.",
                    "دوربین متوقف نشد. برنامه را ببندید و دوباره باز کنید."), "camera", "unbindAll failed", e)
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    private fun bindWith(provider: ProcessCameraProvider, choice: CameraChoice, resolution: AnalysisResolution) {
        val (selector, label) = chooseCamera(provider, choice)

        val analysis = ImageAnalysis.Builder()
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
            .build()
        analysis.setAnalyzer(analysisExecutor, ::analyze)

        provider.unbindAll()
        val camera = provider.bindToLifecycle(activity, selector, analysis)
        val actual = analysis.resolutionInfo?.resolution?.let { "${it.width}×${it.height}" }
        _status.value = Status(active = true, label = label, resolution = actual)
        if (choice == CameraChoice.REAR_WIDEST) zoomOutFully(camera, label, actual)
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
    private fun zoomOutFully(camera: Camera, label: String, resolution: String?) {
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
            _status.value = Status(active = true, label = label, zoomRatio = 1f, resolution = resolution)
            return
        }
        val zoomFuture = camera.cameraControl.setZoomRatio(minZoom)
        zoomFuture.addListener({
            try {
                zoomFuture.get()
                notices.clear(KEY_ZOOM)
                _status.value = Status(active = true, label = label, zoomRatio = minZoom, resolution = resolution)
            } catch (e: Exception) {
                notices.fallback(
                    KEY_ZOOM,
                    tr(
                        "Couldn't switch to the ultrawide view, so the normal rear view is used.",
                        "تغییر به نمای فوق‌عریض ممکن نشد؛ از نمای عادی دوربین پشت استفاده می‌شود.",
                    ),
                    "camera", "setZoomRatio($minZoom)", e.javaClass.simpleName + ": " + e.message, "zoom 1x",
                )
                _status.value = Status(active = true, label = label, zoomRatio = 1f, resolution = resolution)
            }
        }, ContextCompat.getMainExecutor(activity))
    }

    private fun analyze(proxy: ImageProxy) {
        try {
            if (!shouldProcess()) return
            val raw = copyToReusableBitmap(proxy)
            val degrees = proxy.imageInfo.rotationDegrees
            frameErrorReported = false
            onBitmap(raw, degrees)
        } catch (e: Exception) {
            if (!frameErrorReported) {
                frameErrorReported = true
                notices.error(
                    KEY_FRAME,
                    tr("Some camera frames could not be read.", "برخی فریم‌های دوربین قابل خواندن نبودند."),
                    "camera", "analyze frame failed", e,
                )
            }
        } finally {
            proxy.close()
        }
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
        const val BITMAP_RING_SIZE = 5
    }
}
