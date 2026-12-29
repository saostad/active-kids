package com.activekids.game.motion

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.media.Image
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaExtractor
import android.media.MediaFormat
import androidx.core.graphics.withSave
import com.activekids.ActiveKidsApp
import com.activekids.i18n.tr
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlin.math.abs

/**
 * Hardware-decoded H.264 MP4 player rendering into a swappable ARGB [Bitmap] ring synchronized
 * to game elapsed time. Supports optional seamless looping and camera-style roll/zoom/pan so
 * both phone and TV canvases stay locked in sync.
 */
internal class PovVideoPlayer(
    context: Context?,
    private val assetPath: String,
    private val loop: Boolean = true,
) {
    private val clockLock = ReentrantLock()
    private val clockChanged = clockLock.newCondition()
    @Volatile
    private var released = false
    @Volatile
    private var targetTimeUs = 0L
    @Volatile
    private var latestBitmap: Bitmap? = null

    private var workerThread: Thread? = null
    private val notices = (context?.applicationContext as? ActiveKidsApp)?.notices
    private val playbackNotice = "ride-decoder-$assetPath"

    /** Reading the first picture is asynchronous. An exited decoder with no picture needs the practice track. */
    val preparing get() = latestBitmap == null && workerThread?.isAlive == true

    init {
        val appContext = context?.applicationContext
        if (appContext != null) {
            workerThread = Thread({ runDecoderLoop(appContext) }, "pov-video-decoder").apply {
                isDaemon = true
                priority = (Thread.NORM_PRIORITY + 1).coerceAtMost(Thread.MAX_PRIORITY)
                start()
            }
        }
    }

    fun setTargetTimeMs(timeMs: Long) {
        if (released) return
        val nextUs = timeMs.coerceAtLeast(0L) * 1000L
        if (nextUs == targetTimeUs) return
        clockLock.withLock {
            targetTimeUs = nextUs
            clockChanged.signalAll()
        }
    }

    fun drawFrame(
        canvas: Canvas,
        dest: RectF,
        paint: Paint,
        tiltDegrees: Float = 0f,
        zoom: Float = 1f,
        offsetY: Float = 0f,
    ): Boolean {
        val bmp = latestBitmap ?: return false
        if (abs(tiltDegrees) > 0.05f || zoom > 1.001f || abs(offsetY) > 0.5f) {
            val shiftZoom = if (dest.height() > 1f) 1f + abs(offsetY) * 2f / dest.height() else 1f
            val safeZoom = maxOf(zoom, 1f + abs(tiltDegrees) * 0.022f, shiftZoom)
            canvas.withSave {
                if (abs(tiltDegrees) > 0.05f) rotate(tiltDegrees, dest.centerX(), dest.centerY())
                if (safeZoom > 1.001f) scale(safeZoom, safeZoom, dest.centerX(), dest.centerY())
                if (abs(offsetY) > 0.5f) translate(0f, offsetY)
                drawBitmap(bmp, null, dest, paint)
            }
        } else {
            canvas.drawBitmap(bmp, null, dest, paint)
        }
        return true
    }

    fun release() {
        released = true
        clockLock.withLock { clockChanged.signalAll() }
        val thread = workerThread
        workerThread = null
        if (thread != null && thread !== Thread.currentThread()) {
            try {
                thread.join(400L)
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                notices?.error(playbackNotice, tr("Could not finish closing the ride. Reopen the game.",
                    "بستن مسیر کامل نشد. بازی را دوباره باز کنید."), "ride", "Wait for decoder of $assetPath", e)
            }
        }
        latestBitmap = null
    }

    private fun runDecoderLoop(context: Context) {
        var afd: AssetFileDescriptor? = null
        var extractor: MediaExtractor? = null
        var codec: MediaCodec? = null
        try {
            afd = context.assets.openFd(assetPath)
            extractor = MediaExtractor().apply {
                setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
            }
            val videoTrackIndex = (0 until extractor.trackCount).firstOrNull { idx ->
                extractor.getTrackFormat(idx).getString(MediaFormat.KEY_MIME)?.startsWith("video/") == true
            } ?: error("No video track")
            extractor.selectTrack(videoTrackIndex)
            val format = extractor.getTrackFormat(videoTrackIndex)
            val mime = checkNotNull(format.getString(MediaFormat.KEY_MIME))
            val containerDurationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                format.getLong(MediaFormat.KEY_DURATION).coerceAtLeast(0L)
            } else {
                0L
            }
            format.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible)

            codec = MediaCodec.createDecoderByType(mime)
            try {
                codec.configure(format, null, null, 0)
            } catch (e: RuntimeException) {
                notices?.fallback("$playbackNotice-format",
                    tr("Playing the ride in the device's default video format.", "مسیر با قالب پیش‌فرض ویدیوی دستگاه پخش می‌شود."),
                    "ride", "Configure flexible YUV for $assetPath", e.javaClass.simpleName, "default video format")
                codec.reset()
                codec.configure(extractor.getTrackFormat(videoTrackIndex), null, null, 0)
            }
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var cycleOffsetUs = 0L
            var lastPtsUs = 0L
            val ringBitmaps = arrayOfNulls<Bitmap>(RING_SIZE)
            var ringIndex = 0
            var argbScratch = IntArray(0)
            var rowY = ByteArray(0)
            var rowY2 = ByteArray(0)
            var rowU = ByteArray(0)
            var rowV = ByteArray(0)

            while (!released && !outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(2_000L)
                    if (inIdx >= 0) {
                        val buf = codec.getInputBuffer(inIdx)
                        val sampleSize = if (buf != null) extractor.readSampleData(buf, 0) else -1
                        if (sampleSize < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 4_000L)
                when {
                    outIdx >= 0 -> {
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                        val ptsUs = info.presentationTimeUs
                        if (info.size > 0 && ptsUs > lastPtsUs) {
                            lastPtsUs = ptsUs
                        }
                        val effectivePtsUs = cycleOffsetUs + ptsUs
                        val catchUpLagUs = targetTimeUs - effectivePtsUs
                        val shouldRender = !released && info.size > 0 &&
                            (latestBitmap == null || catchUpLagUs <= CATCH_UP_SKIP_US)

                        // Convert into the next spare ring bitmap BEFORE waiting for the presentation
                        // timestamp so the frame flips with zero conversion lag the instant its time arrives.
                        var readyBitmap: Bitmap? = null
                        if (shouldRender) {
                            val image = codec.getOutputImage(outIdx)
                            if (image != null) {
                                try {
                                    val w = image.cropRect.width()
                                    val h = image.cropRect.height()
                                    if (w > 0 && h > 0) {
                                        if (argbScratch.size < w * h) argbScratch = IntArray(w * h)
                                        val bmp = ensureRingBitmap(ringBitmaps, ringIndex, w, h)
                                        ringIndex = (ringIndex + 1) % RING_SIZE
                                        val neededY = w * 2
                                        if (rowY.size < neededY) rowY = ByteArray(neededY)
                                        if (rowY2.size < neededY) rowY2 = ByteArray(neededY)
                                        if (rowU.size < neededY) rowU = ByteArray(neededY)
                                        if (rowV.size < neededY) rowV = ByteArray(neededY)
                                        yuv420ImageToArgb(image, argbScratch, rowY, rowY2, rowU, rowV)
                                        bmp.setPixels(argbScratch, 0, w, 0, 0, w, h)
                                        readyBitmap = bmp
                                    }
                                } finally {
                                    image.close()
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)

                        if (readyBitmap != null && !released) {
                            if (latestBitmap != null) {
                                val waitUs = effectivePtsUs - targetTimeUs
                                if (waitUs > WAIT_TOLERANCE_US) {
                                    clockLock.withLock {
                                        while (!released) {
                                            val remUs = effectivePtsUs - targetTimeUs
                                            if (remUs <= WAIT_TOLERANCE_US) break
                                            clockChanged.awaitNanos(minOf(remUs, 16_000L) * 1_000L)
                                        }
                                    }
                                }
                            }
                            if (!released) {
                                if (latestBitmap == null) notices?.clear(playbackNotice)
                                latestBitmap = readyBitmap
                            }
                        }

                        if (outputDone && !released) check(latestBitmap != null) { "Video produced no images" }
                        if (outputDone && loop && !released) {
                            val cycleDuration = maxOf(containerDurationUs, lastPtsUs + DEFAULT_FRAME_US)
                            if (cycleDuration > 0L) {
                                cycleOffsetUs += cycleDuration
                                lastPtsUs = 0L
                                extractor.seekTo(0L, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
                                codec.flush()
                                inputDone = false
                                outputDone = false
                            }
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> Unit
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER && inputDone -> Unit
                }
            }
        } catch (e: Exception) {
            latestBitmap = null
            notices?.error(playbackNotice,
                tr("Ride video unavailable. Reopen the game to retry.", "ویدیوی مسیر پخش نشد. برای تلاش دوباره بازی را باز کنید."),
                "ride", "Decode $assetPath", e)
        } finally {
            fun close(name: String, release: () -> Unit) {
                try {
                    release()
                } catch (e: Exception) {
                    notices?.error("$playbackNotice-close",
                        tr("Could not close the ride video. Restart Active Kids.", "ویدیوی مسیر بسته نشد. برنامه را دوباره باز کنید."),
                        "ride", "Release $name for $assetPath", e)
                }
            }
            close("decoder") { codec?.release() }
            close("extractor") { extractor?.release() }
            close("asset") { afd?.close() }
        }
    }

    private fun ensureRingBitmap(ring: Array<Bitmap?>, index: Int, width: Int, height: Int): Bitmap {
        val current = ring[index]
        if (current != null && current.width == width && current.height == height) return current
        return Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { ring[index] = it }
    }

    private fun yuv420ImageToArgb(
        image: Image,
        out: IntArray,
        rowY: ByteArray,
        rowY2: ByteArray,
        rowU: ByteArray,
        rowV: ByteArray,
    ) {
        val planes = image.planes
        if (planes.size < 3) return
        val crop = image.cropRect
        val width = crop.width()
        val height = crop.height()
        val cropLeft = crop.left
        val cropTop = crop.top

        val yPlane = planes[0]
        val uPlane = planes[1]
        val vPlane = planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer

        val yRowStride = yPlane.rowStride
        val yPixStride = yPlane.pixelStride
        val uRowStride = uPlane.rowStride
        val uPixStride = uPlane.pixelStride
        val vRowStride = vPlane.rowStride
        val vPixStride = vPlane.pixelStride

        val yCap = yBuf.limit()
        val uCap = uBuf.limit()
        val vCap = vBuf.limit()
        val chromaW = (width + 1) shr 1
        val neededYBytes = (width - 1) * yPixStride + 1
        val neededUBytes = (chromaW - 1) * uPixStride + 1
        val neededVBytes = (chromaW - 1) * vPixStride + 1

        // Fast 2x2 path for standard planar/semi-planar YUV420 (I420 / NV12 / NV21): computes chroma once per 4 pixels.
        if (yPixStride == 1 && (cropTop and 1) == 0 && (cropLeft and 1) == 0 && (width and 1) == 0 && (height and 1) == 0) {
            val chromaLeft = cropLeft shr 1
            var r = 0
            while (r < height) {
                val srcRow0 = cropTop + r
                val yStart0 = srcRow0 * yRowStride + cropLeft
                val yStart1 = yStart0 + yRowStride
                val yLen0 = minOf(width, yCap - yStart0).coerceAtLeast(0)
                val yLen1 = minOf(width, yCap - yStart1).coerceAtLeast(0)
                if (yLen0 > 0) {
                    yBuf.position(yStart0)
                    yBuf.get(rowY, 0, minOf(yLen0, rowY.size))
                }
                if (yLen1 > 0) {
                    yBuf.position(yStart1)
                    yBuf.get(rowY2, 0, minOf(yLen1, rowY2.size))
                }

                val chromaRow = srcRow0 shr 1
                val uStart = chromaRow * uRowStride + chromaLeft * uPixStride
                val vStart = chromaRow * vRowStride + chromaLeft * vPixStride
                val uLen = minOf(neededUBytes, uCap - uStart).coerceAtLeast(0)
                val vLen = minOf(neededVBytes, vCap - vStart).coerceAtLeast(0)
                if (uLen > 0) {
                    uBuf.position(uStart)
                    uBuf.get(rowU, 0, minOf(uLen, rowU.size))
                }
                if (vLen > 0) {
                    vBuf.position(vStart)
                    vBuf.get(rowV, 0, minOf(vLen, rowV.size))
                }

                val outRow0 = r * width
                val outRow1 = outRow0 + width
                var c = 0
                var uIdx = 0
                var vIdx = 0
                while (c < width) {
                    val uVal = if (uIdx < uLen) (rowU[uIdx].toInt() and 0xFF) else 128
                    val vVal = if (vIdx < vLen) (rowV[vIdx].toInt() and 0xFF) else 128
                    val d = uVal - 128
                    val e = vVal - 128
                    val rChroma = 409 * e + 128
                    val gChroma = -100 * d - 208 * e + 128
                    val bChroma = 516 * d + 128

                    out[outRow0 + c] = yuvToArgb(if (c < yLen0) (rowY[c].toInt() and 0xFF) else 16, rChroma, gChroma, bChroma)
                    val c1 = c + 1
                    out[outRow0 + c1] = yuvToArgb(if (c1 < yLen0) (rowY[c1].toInt() and 0xFF) else 16, rChroma, gChroma, bChroma)
                    out[outRow1 + c] = yuvToArgb(if (c < yLen1) (rowY2[c].toInt() and 0xFF) else 16, rChroma, gChroma, bChroma)
                    out[outRow1 + c1] = yuvToArgb(if (c1 < yLen1) (rowY2[c1].toInt() and 0xFF) else 16, rChroma, gChroma, bChroma)

                    c += 2
                    uIdx += uPixStride
                    vIdx += vPixStride
                }
                r += 2
            }
            return
        }

        for (r in 0 until height) {
            val srcRow = cropTop + r
            val yStart = srcRow * yRowStride + cropLeft * yPixStride
            val yLen = minOf(neededYBytes, yCap - yStart).coerceAtLeast(0)
            if (yLen > 0) {
                yBuf.position(yStart)
                yBuf.get(rowY, 0, minOf(yLen, rowY.size))
            }

            val chromaRow = srcRow shr 1
            val chromaLeft = cropLeft shr 1
            val uStart = chromaRow * uRowStride + chromaLeft * uPixStride
            val vStart = chromaRow * vRowStride + chromaLeft * vPixStride
            val uLen = minOf(neededUBytes, uCap - uStart).coerceAtLeast(0)
            val vLen = minOf(neededVBytes, vCap - vStart).coerceAtLeast(0)
            if (uLen > 0) {
                uBuf.position(uStart)
                uBuf.get(rowU, 0, minOf(uLen, rowU.size))
            }
            if (vLen > 0) {
                vBuf.position(vStart)
                vBuf.get(rowV, 0, minOf(vLen, rowV.size))
            }

            val outRow = r * width
            for (c in 0 until width) {
                val yIdx = c * yPixStride
                val uvIdx = (c shr 1) * uPixStride
                val vvIdx = (c shr 1) * vPixStride
                val yVal = if (yIdx < yLen) (rowY[yIdx].toInt() and 0xFF) else 16
                val uVal = if (uvIdx < uLen) (rowU[uvIdx].toInt() and 0xFF) else 128
                val vVal = if (vvIdx < vLen) (rowV[vvIdx].toInt() and 0xFF) else 128

                val d = uVal - 128
                val e = vVal - 128
                out[outRow + c] = yuvToArgb(yVal, 409 * e + 128, -100 * d - 208 * e + 128, 516 * d + 128)
            }
        }
    }

    private fun yuvToArgb(yVal: Int, rChroma: Int, gChroma: Int, bChroma: Int): Int {
        val yAdjusted = yVal - 16
        val yTerm = if (yAdjusted > 0) 298 * yAdjusted else 0
        val rRaw = (yTerm + rChroma) shr 8
        val gRaw = (yTerm + gChroma) shr 8
        val bRaw = (yTerm + bChroma) shr 8
        val rr = if (rRaw < 0) 0 else if (rRaw > 255) 255 else rRaw
        val gg = if (gRaw < 0) 0 else if (gRaw > 255) 255 else gRaw
        val bb = if (bRaw < 0) 0 else if (bRaw > 255) 255 else bRaw
        return (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
    }

    private companion object {
        const val RING_SIZE = 4
        const val WAIT_TOLERANCE_US = 2_000L
        const val CATCH_UP_SKIP_US = 70_000L
        const val DEFAULT_FRAME_US = 41_667L
    }
}
