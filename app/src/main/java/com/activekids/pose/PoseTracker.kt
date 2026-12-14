package com.activekids.pose

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.os.SystemClock
import com.activekids.core.NoticeCenter
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings
import com.activekids.settings.PoseBackend
import com.activekids.settings.PoseModel
import com.activekids.settings.Processor
import com.google.ai.edge.litert.Accelerator
import com.google.ai.edge.litert.CompiledModel
import com.google.ai.edge.litert.Environment
import com.google.ai.edge.litert.TensorBuffer
import com.google.mediapipe.framework.image.BitmapExtractor
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.framework.image.MPImage
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.core.Delegate
import com.google.mediapipe.tasks.vision.core.ImageProcessingOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarkerResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/** Tracks whether an async MediaPipe LIVE_STREAM request is currently in flight, auto-recovering after [timeoutMs]. */
internal class InFlightGate(private val timeoutMs: Long = 350L) {
    private val activeTs = AtomicLong(0L)

    fun isBusy(nowMs: Long): Boolean {
        val ts = activeTs.get()
        return ts != 0L && (nowMs - ts) in 0L until timeoutMs
    }

    fun markStarted(ts: Long) {
        activeTs.set(ts)
    }

    fun markFinished(ts: Long) {
        activeTs.compareAndSet(ts, 0L)
    }

    fun reset() {
        activeTs.set(0L)
    }
}

/**
 * Dual-engine pose tracker running either MediaPipe BlazePose (tasks-vision 1.2+ on LiteRT GPU/NPU/CPU)
 * or YOLO26-Pose directly on LiteRT 2.4 (`CompiledModel` targeting NPU -> GPU -> CPU).
 * All lifecycle & frame methods must run on the single camera-analysis thread.
 */
class PoseTracker(
    private val context: Context,
    private val notices: NoticeCenter,
    private val onFrame: (PoseFrame) -> Unit,
) {
    data class Config(
        val backend: PoseBackend,
        val model: PoseModel,
        val processor: Processor,
        val maxPlayers: Int,
        val detectionConfidence: Float,
        val trackingConfidence: Float,
        val landmarkVisibility: Float,
    ) {
        companion object {
            fun from(s: AppSettings) = Config(
                s.poseBackend, s.model, s.processor, s.maxPlayers, s.detectionConfidence, s.trackingConfidence, s.landmarkVisibility,
            )
        }
    }

    data class Status(
        val ready: Boolean = false,
        val backend: PoseBackend? = null,
        val model: PoseModel? = null,
        val processorInUse: Processor? = null,
        val failed: Boolean = false,
    )

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status

    @Volatile private var activeConfig: Config? = null
    private var lastTimestampMs = 0L
    private var detectErrorReported = false

    private data class PendingFrame(val rotationDegrees: Int, val bitmap: Bitmap)

    // MediaPipe BlazePose backend state
    private var landmarker: PoseLandmarker? = null
    private val pendingFrames = ConcurrentHashMap<Long, PendingFrame>()
    private val mediaPipeGate = InFlightGate(IN_FLIGHT_TIMEOUT_MS)
    private val mpInputBitmaps = arrayOfNulls<Bitmap>(2)
    private val mpInputCanvases = arrayOfNulls<Canvas>(2)
    private var mpInputIndex = 0
    private val mpScalePaint = Paint(Paint.FILTER_BITMAP_FLAG)
    private val mpDstRect = Rect()
    @Volatile
    private var lastRotationDegrees = 0

    fun isBusy(): Boolean = activeConfig?.backend == PoseBackend.MEDIAPIPE &&
        mediaPipeGate.isBusy(SystemClock.uptimeMillis())

    // YOLO26-Pose LiteRT backend state
    private var yoloEnv: Environment? = null
    private var yoloModel: CompiledModel? = null
    private var yoloInputs: List<TensorBuffer> = emptyList()
    private var yoloOutputs: List<TensorBuffer> = emptyList()
    private var rawPixels = IntArray(0)
    private val inputFloats = FloatArray(YOLO_INPUT_SIZE * YOLO_INPUT_SIZE * 3)

    /** Rebuilds the active backend only when [config] changed. A failed config is not retried until it changes. */
    fun ensureConfigured(config: Config) {
        if (config == activeConfig) return
        close()
        activeConfig = config
        when (config.backend) {
            PoseBackend.MEDIAPIPE -> landmarker = buildMediaPipeWithFallback(config)
            PoseBackend.YOLO26_LITERT -> buildYoloWithFallback(config)
        }
    }

    fun process(bitmap: Bitmap, rotationDegrees: Int = 0) {
        val cfg = activeConfig ?: return
        var ts = SystemClock.uptimeMillis()
        if (ts <= lastTimestampMs) ts = lastTimestampMs + 1
        lastTimestampMs = ts

        when (cfg.backend) {
            PoseBackend.MEDIAPIPE -> processMediaPipe(bitmap, rotationDegrees, ts)
            PoseBackend.YOLO26_LITERT -> processYolo(bitmap, rotationDegrees, ts, cfg)
        }
    }

    fun close() {
        try {
            landmarker?.close()
        } catch (e: RuntimeException) {
            notices.error(
                "tracker-close",
                tr("Body tracking did not shut down cleanly.", "ردیابی بدن به‌طور کامل بسته نشد."),
                "pose", "PoseLandmarker.close failed", e,
            )
        }
        landmarker = null
        pendingFrames.clear()
        mediaPipeGate.reset()
        mpInputBitmaps.fill(null)
        mpInputCanvases.fill(null)

        closeYoloResources()
        activeConfig = null
        _status.value = Status()
    }

    private fun closeYoloResources() {
        yoloInputs.forEach { runCatching { it.close() } }
        yoloOutputs.forEach { runCatching { it.close() } }
        yoloInputs = emptyList()
        yoloOutputs = emptyList()
        runCatching { yoloModel?.close() }
        runCatching { yoloEnv?.close() }
        yoloModel = null
        yoloEnv = null
    }

    private fun fallbackOrder(preferred: Processor): List<Processor> = when (preferred) {
        Processor.NPU -> listOf(Processor.NPU, Processor.GPU, Processor.CPU)
        Processor.GPU -> listOf(Processor.GPU, Processor.CPU)
        Processor.CPU -> listOf(Processor.CPU)
    }

    private fun buildMediaPipeWithFallback(config: Config): PoseLandmarker? {
        val ctx = mapOf(
            "backend" to config.backend.name,
            "model" to config.model.name,
            "processor" to config.processor.name,
            "players" to config.maxPlayers,
        )
        val order = fallbackOrder(config.processor)
        var lastError: Throwable? = null
        for ((idx, proc) in order.withIndex()) {
            try {
                val lm = buildMediaPipe(config, proc)
                if (idx == 0) {
                    notices.clear(KEY_PROCESSOR)
                } else {
                    notices.fallback(
                        key = KEY_PROCESSOR,
                        userMessage = tr(
                            "${config.processor.name} body tracking could not start, so ${proc.name} is used.",
                            "ردیابی بدن روی ${config.processor.name} شروع نشد؛ از ${proc.name} استفاده می‌شود.",
                        ),
                        area = "pose",
                        attempted = "PoseLandmarker on ${config.processor.name}",
                        reason = lastError?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "unavailable",
                        fallback = "${proc.name} delegate",
                        context = ctx,
                    )
                }
                notices.clear(KEY_START)
                _status.value = Status(ready = true, backend = PoseBackend.MEDIAPIPE, model = config.model, processorInUse = proc)
                return lm
            } catch (e: Throwable) {
                lastError = e
                if (e is UnsatisfiedLinkError) break
            }
        }
        failStart(lastError ?: IllegalStateException("No delegate available"), ctx)
        return null
    }

    private fun buildMediaPipe(config: Config, processor: Processor): PoseLandmarker {
        val delegate = when (processor) {
            Processor.NPU -> Delegate.NPU
            Processor.GPU -> Delegate.GPU
            Processor.CPU -> Delegate.CPU
        }
        val base = BaseOptions.builder()
            .setModelAssetPath(config.model.assetName)
            .setDelegate(delegate)
            .build()
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(base)
            .setRunningMode(RunningMode.LIVE_STREAM)
            .setNumPoses(mediaPipeCandidateLimit(config.maxPlayers))
            .setMinPoseDetectionConfidence(config.detectionConfidence)
            .setMinPosePresenceConfidence(mediaPipePresenceConfidence(config.detectionConfidence))
            .setMinTrackingConfidence(mediaPipeTrackingConfidence(config.trackingConfidence))
            .setResultListener(::onMediaPipeResult)
            .setErrorListener { e ->
                mediaPipeGate.reset()
                reportDetectError("result listener error", e)
            }
            .build()
        return PoseLandmarker.createFromOptions(context, options)
    }

    private fun prepareMediaPipeInput(src: Bitmap): Bitmap {
        val (tw, th) = mediaPipeInputSize(src.width, src.height)
        if (tw == src.width && th == src.height) return src
        var dst = mpInputBitmaps[mpInputIndex]
        var canvas = mpInputCanvases[mpInputIndex]
        if (dst == null || dst.isRecycled || dst.width != tw || dst.height != th || canvas == null) {
            dst = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888)
            canvas = Canvas(dst)
            mpInputBitmaps[mpInputIndex] = dst
            mpInputCanvases[mpInputIndex] = canvas
        }
        mpInputIndex = (mpInputIndex + 1) and 1
        mpDstRect.set(0, 0, tw, th)
        canvas.drawBitmap(src, null, mpDstRect, mpScalePaint)
        return dst
    }

    private fun processMediaPipe(bitmap: Bitmap, rotationDegrees: Int, ts: Long) {
        val lm = landmarker ?: return
        lastRotationDegrees = rotationDegrees
        if (pendingFrames.size > 4) {
            pendingFrames.entries.removeIf { ts - it.key > 1500L }
        }
        mediaPipeGate.markStarted(ts)
        pendingFrames[ts] = PendingFrame(rotationDegrees, bitmap)
        try {
            val inferBitmap = prepareMediaPipeInput(bitmap)
            val imageOptions = ImageProcessingOptions.builder()
                .setRotationDegrees(rotationDegrees)
                .build()
            lm.detectAsync(BitmapImageBuilder(inferBitmap).build(), imageOptions, ts)
        } catch (e: RuntimeException) {
            pendingFrames.remove(ts)
            mediaPipeGate.markFinished(ts)
            reportDetectError("detectAsync threw", e)
        }
    }

    private fun onMediaPipeResult(result: PoseLandmarkerResult, input: MPImage) {
        mediaPipeGate.markFinished(result.timestampMs())
        val pending = pendingFrames.remove(result.timestampMs())
        val rot = pending?.rotationDegrees ?: lastRotationDegrees
        val bitmap = pending?.bitmap ?: try {
            BitmapExtractor.extract(input)
        } catch (e: IllegalArgumentException) {
            reportDetectError("could not read frame bitmap", e)
            return
        }
        if (pending != null) {
            runCatching {
                val callbackBmp = BitmapExtractor.extract(input)
                if (
                    callbackBmp !== bitmap &&
                    callbackBmp !== mpInputBitmaps[0] &&
                    callbackBmp !== mpInputBitmaps[1] &&
                    !callbackBmp.isRecycled
                ) {
                    callbackBmp.recycle()
                }
            }
        }
        // MediaPipe PoseLandmarker projects landmarks back into the unrotated input bitmap space;
        // rotate normalized coords into upright space to match FrameTransform & GameView.
        val poses = result.landmarks().map { pose ->
            pose.map { lm ->
                val (ux, uy) = Yolo26PoseDecoder.rotateNormalized(lm.x(), lm.y(), rot)
                Landmark(ux, uy, lm.visibility().orElse(1f))
            }
        }
        val visibility = activeConfig?.landmarkVisibility ?: return
        try {
            publishFrame(bitmap, poses, result.timestampMs(), rot, visibility)
        } catch (e: RuntimeException) {
            reportDetectError("could not sample camera frame", e)
        }
    }

    private fun buildYoloWithFallback(config: Config) {
        val ctx = mapOf(
            "backend" to config.backend.name,
            "processor" to config.processor.name,
            "players" to config.maxPlayers,
        )
        val env = try {
            Environment.create(context)
        } catch (e: Throwable) {
            failStart(e, ctx)
            return
        }
        yoloEnv = env

        val available = runCatching { env.getAvailableAccelerators() }.getOrDefault(setOf(Accelerator.CPU))
        val order = fallbackOrder(config.processor)
        var lastError: Throwable? = null
        var attemptedUnavailable = false
        for ((idx, proc) in order.withIndex()) {
            val accel = when (proc) {
                Processor.NPU -> Accelerator.NPU
                Processor.GPU -> Accelerator.GPU
                Processor.CPU -> Accelerator.CPU
            }
            if (proc != Processor.CPU && accel !in available) {
                if (idx == 0) attemptedUnavailable = true
                lastError = IllegalStateException("${proc.name} accelerator not reported by LiteRT Environment ($available)")
                continue
            }
            try {
                val model = CompiledModel.create(context.assets, YOLO_ASSET, CompiledModel.Options(accel), env)
                yoloModel = model
                yoloInputs = model.createInputBuffers()
                yoloOutputs = model.createOutputBuffers()
                if (idx == 0 && !attemptedUnavailable) {
                    notices.clear(KEY_PROCESSOR)
                } else {
                    notices.fallback(
                        key = KEY_PROCESSOR,
                        userMessage = tr(
                            "${config.processor.name} YOLO26 tracking could not start, so ${proc.name} is used.",
                            "ردیابی YOLO26 روی ${config.processor.name} شروع نشد؛ از ${proc.name} استفاده می‌شود.",
                        ),
                        area = "pose",
                        attempted = "YOLO26 on ${config.processor.name}",
                        reason = lastError?.let { "${it.javaClass.simpleName}: ${it.message}" } ?: "unavailable",
                        fallback = "${proc.name} accelerator",
                        context = ctx,
                    )
                }
                notices.clear(KEY_START)
                _status.value = Status(ready = true, backend = PoseBackend.YOLO26_LITERT, model = null, processorInUse = proc)
                return
            } catch (e: Throwable) {
                lastError = e
                closeYoloResourcesKeepEnv()
                if (e is UnsatisfiedLinkError) break
            }
        }
        closeYoloResources()
        failStart(lastError ?: IllegalStateException("No LiteRT accelerator available"), ctx)
    }

    private fun closeYoloResourcesKeepEnv() {
        yoloInputs.forEach { runCatching { it.close() } }
        yoloOutputs.forEach { runCatching { it.close() } }
        yoloInputs = emptyList()
        yoloOutputs = emptyList()
        runCatching { yoloModel?.close() }
        yoloModel = null
    }

    private fun processYolo(bitmap: Bitmap, rotationDegrees: Int, ts: Long, config: Config) {
        val model = yoloModel ?: return
        if (yoloInputs.isEmpty() || yoloOutputs.isEmpty()) return
        try {
            val swapped = rotationDegrees == 90 || rotationDegrees == 270
            val uprightW = if (swapped) bitmap.height else bitmap.width
            val uprightH = if (swapped) bitmap.width else bitmap.height
            val lb = LetterboxInfo.compute(uprightW, uprightH, YOLO_INPUT_SIZE)

            fillYoloInput(bitmap, rotationDegrees, lb)
            yoloInputs[0].writeFloat(inputFloats)
            model.run(yoloInputs, yoloOutputs)
            val rawOut = yoloOutputs[0].readFloat()
            val outShape = when {
                rawOut.size % 57 == 0 -> intArrayOf(1, rawOut.size / 57, 57)
                rawOut.size % 56 == 0 -> intArrayOf(1, 56, rawOut.size / 56)
                else -> intArrayOf(1, 0, 0)
            }

            val rawPoses = Yolo26PoseDecoder.decode(
                output = rawOut,
                outputShape = outShape,
                letterbox = lb,
                minConfidence = yoloConfidence(config.detectionConfidence),
                maxPlayers = yoloCandidateLimit(config.maxPlayers),
            )
            publishFrame(bitmap, rawPoses, ts, rotationDegrees, config.landmarkVisibility)
        } catch (e: Throwable) {
            reportDetectError("LiteRT inference failed", e)
        }
    }

    private fun publishFrame(
        bitmap: Bitmap, poses: List<List<Landmark>>, timestamp: Long, rotation: Int, minVisibility: Float,
    ) {
        val appearances = poses.map { pose ->
            TorsoAppearance.sample(pose, minVisibility) { x, y ->
                val (rawX, rawY) = Yolo26PoseDecoder.rotateNormalized(x, y, -rotation)
                val px = (rawX * bitmap.width).toInt().coerceIn(0, bitmap.width - 1)
                val py = (rawY * bitmap.height).toInt().coerceIn(0, bitmap.height - 1)
                bitmap.getPixel(px, py)
            }
        }
        if (detectErrorReported) {
            detectErrorReported = false
            notices.clear(KEY_DETECT)
        }
        onFrame(PoseFrame(bitmap, poses, timestamp, SystemClock.uptimeMillis() - timestamp, rotation, appearances))
    }

    private fun fillYoloInput(bitmap: Bitmap, rotationDegrees: Int, lb: LetterboxInfo) {
        val srcW = bitmap.width
        val srcH = bitmap.height
        val needed = srcW * srcH
        if (rawPixels.size != needed) rawPixels = IntArray(needed)
        bitmap.getPixels(rawPixels, 0, srcW, 0, 0, srcW, srcH)

        inputFloats.fill(PAD_GRAY)
        val size = lb.inputSize
        val planeSize = size * size
        val planeG = planeSize
        val planeB = planeSize * 2
        val x0 = lb.padX.toInt().coerceIn(0, size)
        val y0 = lb.padY.toInt().coerceIn(0, size)
        val x1 = (lb.padX + lb.uprightWidth * lb.scale).toInt().coerceIn(x0, size)
        val y1 = (lb.padY + lb.uprightHeight * lb.scale).toInt().coerceIn(y0, size)
        val invScale = 1f / lb.scale
        val rot = ((rotationDegrees % 360) + 360) % 360
        val maxRx = srcW - 1
        val maxRy = srcH - 1

        for (dy in y0 until y1) {
            val uy = ((dy - lb.padY) * invScale).toInt().coerceIn(0, lb.uprightHeight - 1)
            val rowBase = dy * size
            for (dx in x0 until x1) {
                val ux = ((dx - lb.padX) * invScale).toInt().coerceIn(0, lb.uprightWidth - 1)
                val rx: Int
                val ry: Int
                when (rot) {
                    90 -> { rx = uy.coerceIn(0, maxRx); ry = (maxRy - ux).coerceIn(0, maxRy) }
                    180 -> { rx = (maxRx - ux).coerceIn(0, maxRx); ry = (maxRy - uy).coerceIn(0, maxRy) }
                    270 -> { rx = (maxRx - uy).coerceIn(0, maxRx); ry = ux.coerceIn(0, maxRy) }
                    else -> { rx = ux.coerceIn(0, maxRx); ry = uy.coerceIn(0, maxRy) }
                }
                val px = rawPixels[ry * srcW + rx]
                val outIdx = rowBase + dx
                inputFloats[outIdx] = ((px shr 16) and 0xFF) / 255f
                inputFloats[planeG + outIdx] = ((px shr 8) and 0xFF) / 255f
                inputFloats[planeB + outIdx] = (px and 0xFF) / 255f
            }
        }
    }

    private fun failStart(e: Throwable, context: Map<String, Any?>) {
        notices.error(
            KEY_START,
            tr(
                "Body tracking could not start. Try the Lite model or CPU in Settings.",
                "ردیابی بدن شروع نشد. در تنظیمات مدل سبک یا CPU را امتحان کنید.",
            ),
            "pose",
            "Pose tracker creation failed",
            e,
            context,
        )
        _status.value = Status(failed = true)
    }

    /** Reported once per failure streak so a broken frame loop doesn't flood the log. */
    private fun reportDetectError(detail: String, e: Throwable) {
        if (detectErrorReported) return
        detectErrorReported = true
        notices.error(
            KEY_DETECT,
            tr("Body tracking hit an error on some frames.", "ردیابی بدن در برخی فریم‌ها با خطا روبه‌رو شد."),
            "pose", detail, e,
        )
    }

    companion object {
        private const val KEY_PROCESSOR = "tracker-processor"
        private const val KEY_START = "tracker-start"
        private const val KEY_DETECT = "tracker-detect"
        private const val YOLO_ASSET = "yolo26n_pose.tflite"
        private const val YOLO_INPUT_SIZE = LetterboxInfo.DEFAULT_INPUT_SIZE
        private const val PAD_GRAY = 114f / 255f
        private const val IN_FLIGHT_TIMEOUT_MS = 350L
        private const val MEDIAPIPE_MAX_INPUT_EDGE = 512

        /** Scales camera frames proportionally to at most [maxEdge] on the long side for BlazePose inference while preserving exact aspect ratio. */
        internal fun mediaPipeInputSize(width: Int, height: Int, maxEdge: Int = MEDIAPIPE_MAX_INPUT_EDGE): Pair<Int, Int> {
            val maxDim = maxOf(width, height)
            if (maxDim <= maxEdge || width <= 0 || height <= 0) return width to height
            val scale = maxEdge.toFloat() / maxDim.toFloat()
            val sw = (width * scale).toInt().coerceAtLeast(2)
            val sh = (height * scale).toInt().coerceAtLeast(2)
            return sw to sh
        }

        /** Ask MediaPipe for extra candidates so depth filtering and kid-first prioritization see everyone. */
        internal fun mediaPipeCandidateLimit(maxPlayers: Int): Int = (maxPlayers + 2).coerceIn(3, 5)

        /** Decode extra YOLO26 candidates at zero extra inference cost before depth and size filtering. */
        internal fun yoloCandidateLimit(maxPlayers: Int): Int = (maxPlayers + 4).coerceIn(6, 10)

        internal fun mediaPipePresenceConfidence(detectionConfidence: Float): Float =
            (detectionConfidence * 0.72f).coerceIn(0.20f, detectionConfidence)

        internal fun mediaPipeTrackingConfidence(trackingConfidence: Float): Float =
            (trackingConfidence * 0.72f).coerceIn(0.20f, trackingConfidence)

        internal fun yoloConfidence(detectionConfidence: Float): Float =
            (detectionConfidence * 0.80f).coerceIn(0.20f, detectionConfidence)
    }
}
