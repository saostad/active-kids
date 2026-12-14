package com.activekids.audio

import android.util.Log
import com.activekids.i18n.AppLocale
import com.activekids.i18n.tr
import com.activekids.settings.CustomPianoSong
import com.activekids.settings.CustomPianoSongRepository
import com.activekids.settings.PianoTrack
import com.activekids.settings.YouTubeImportState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import okhttp3.OkHttpClient
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfo
import org.schabi.newpipe.extractor.stream.StreamType
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

/**
 * Extracts audio from any YouTube URL using NewPipeExtractor, caches it locally,
 * automatically analyzes BPM/beats/breaks/drops on-device, and adds it to Magic Piano.
 */
class YouTubeSongImporter(private val repository: CustomPianoSongRepository) {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "youtube-song-importer") }
    private val activeJobId = AtomicInteger(0)
    private val _state = MutableStateFlow<YouTubeImportState>(YouTubeImportState.Idle)
    val state: StateFlow<YouTubeImportState> = _state
    internal var lastError: Throwable? = null
        private set

    fun clearStatus() {
        if (_state.value !is YouTubeImportState.Loading) {
            _state.value = YouTubeImportState.Idle
        }
    }

    /**
     * Starts importing [rawInput] (a YouTube URL or Share-sheet text containing one) on a background thread.
     * Invokes [onReady] with the playable [PianoTrack] once cached and beat-analyzed.
     */
    fun importUrl(rawInput: String, onReady: (PianoTrack) -> Unit = {}) {
        val videoId = extractVideoId(rawInput)
        if (videoId == null) {
            _state.value = YouTubeImportState.Error(
                tr("Paste a valid YouTube link (youtube.com or youtu.be).", "لینک معتبر یوتیوب وارد کنید (youtube.com یا youtu.be)."),
            )
            return
        }
        val normalizedUrl = "https://www.youtube.com/watch?v=$videoId"

        // Instant hit when this YouTube song was already downloaded & analyzed earlier.
        repository.findByVideoId(videoId)?.let { existing ->
            val track = PianoTrack.fromCustom(existing)
            _state.value = YouTubeImportState.Ready(track)
            onReady(track)
            return
        }

        val jobId = activeJobId.incrementAndGet()
        _state.value = YouTubeImportState.Loading(tr("Fetching song info from YouTube...", "در حال دریافت اطلاعات آهنگ از یوتیوب..."))

        executor.execute {
            try {
                Log.i(TAG, "Importing YouTube videoId=$videoId url=$normalizedUrl")
                ensureNewPipeInitialized()
                if (activeJobId.get() != jobId) return@execute

                val info = StreamInfo.getInfo(ServiceList.YouTube, normalizedUrl)
                Log.i(TAG, "Fetched StreamInfo: title='${info.name}' uploader='${info.uploaderName}' dur=${info.duration}s audioStreams=${info.audioStreams.size}")
                if (activeJobId.get() != jobId) return@execute

                if (info.streamType != StreamType.VIDEO_STREAM) {
                    _state.value = YouTubeImportState.Error(
                        tr("Live streams aren't supported — pick a regular YouTube song video.", "پخش زنده پشتیبانی نمی‌شود — یک ویدیوی آهنگ عادی انتخاب کنید."),
                    )
                    return@execute
                }
                if (info.duration > MAX_DURATION_SECONDS) {
                    _state.value = YouTubeImportState.Error(
                        tr(
                            "Songs up to 12 minutes are supported (this video is ${info.duration / 60} min).",
                            "آهنگ‌های حداکثر ۱۲ دقیقه‌ای پشتیبانی می‌شوند (این ویدیو ${AppLocale.num(info.duration / 60)} دقیقه است).",
                        ),
                    )
                    return@execute
                }

                val stream = pickBestAudioStream(info.audioStreams)
                if (stream == null) {
                    Log.w(TAG, "No progressive audio stream found among ${info.audioStreams.map { "${it.format}/${it.deliveryMethod}" }}")
                    _state.value = YouTubeImportState.Error(
                        tr("No playable audio stream was available for this video.", "جریان صوتی قابل پخش برای این ویدیو یافت نشد."),
                    )
                    return@execute
                }
                Log.i(TAG, "Picked audio stream: format=${stream.format} bitrate=${stream.averageBitrate} delivery=${stream.deliveryMethod}")

                val ext = when (stream.format) {
                    MediaFormat.M4A -> "m4a"
                    MediaFormat.WEBMA, MediaFormat.WEBMA_OPUS -> "webm"
                    MediaFormat.MP3 -> "mp3"
                    else -> "m4a"
                }
                val targetFile = File(repository.audioDirectory(), "$videoId.$ext")
                val partFile = File(repository.audioDirectory(), "$videoId.$ext.part")

                val cleanTitle = cleanSongTitle(info.name.orEmpty().ifBlank { "YouTube Song" })
                val cleanArtist = info.uploaderName.orEmpty().ifBlank { "YouTube" }

                _state.value = YouTubeImportState.Loading(tr("Downloading \"$cleanTitle\"...", "در حال دانلود «$cleanTitle»..."), progress = 0f)
                downloadStream(stream.content, partFile) { pct ->
                    if (activeJobId.get() == jobId) {
                        _state.value = YouTubeImportState.Loading(tr("Downloading \"$cleanTitle\"...", "در حال دانلود «$cleanTitle»..."), progress = pct)
                    }
                }
                if (activeJobId.get() != jobId) {
                    partFile.delete()
                    return@execute
                }
                if (!partFile.renameTo(targetFile)) {
                    partFile.copyTo(targetFile, overwrite = true)
                    partFile.delete()
                }
                Log.i(TAG, "Downloaded ${targetFile.length()} bytes to ${targetFile.name}")

                _state.value = YouTubeImportState.Loading(tr("Detecting BPM & beats for \"$cleanTitle\"...", "در حال تشخیص ریتم و ضرب‌آهنگ «$cleanTitle»..."), progress = null)
                val analysis = AudioBeatAnalyzer.analyzeFile(targetFile)
                Log.i(TAG, "Analyzed '${cleanTitle}': bpm=${analysis.bpm} dur=${analysis.durationMs}ms offset=${analysis.audioStartOffsetMs}ms firstBeat=${analysis.firstBeatTrackMs}ms breaks=${analysis.breaks.size} drops=${analysis.majorDropHitsMs.size}")
                if (activeJobId.get() != jobId) return@execute

                val (accent, secondary) = CustomPianoSong.paletteForId(videoId)
                val saved = CustomPianoSong(
                    id = videoId,
                    youtubeUrl = normalizedUrl,
                    title = cleanTitle,
                    artist = cleanArtist,
                    audioFilePath = targetFile.absolutePath,
                    durationMs = analysis.durationMs,
                    bpm = analysis.bpm,
                    audioStartOffsetMs = analysis.audioStartOffsetMs,
                    firstBeatTrackMs = analysis.firstBeatTrackMs,
                    breaks = analysis.breaks,
                    dropSections = analysis.dropSections,
                    majorDropHitsMs = analysis.majorDropHitsMs,
                    accentColor = accent,
                    secondaryColor = secondary,
                )
                val track = repository.upsert(saved)
                _state.value = YouTubeImportState.Ready(track)
                Log.i(TAG, "YouTube song ready: ${track.id}")
                onReady(track)
            } catch (t: Throwable) {
                lastError = t
                Log.e(TAG, "YouTube import failed for $normalizedUrl", t)
                if (activeJobId.get() != jobId) return@execute
                val reason = friendlyErrorMessage(t)
                _state.value = YouTubeImportState.Error(reason)
            }
        }
    }

    private fun downloadStream(url: String, destination: File, onProgress: (Float) -> Unit) {
        // Requesting 2 MB byte ranges avoids YouTube's single-stream real-time throttling (~40 KB/s)
        // and downloads a full 3-minute song in ~1-2 seconds instead of >60 seconds.
        val chunkSize = 2L * 1024L * 1024L
        var offset = 0L
        var totalBytes = -1L
        var lastReportedPct = -1f

        FileOutputStream(destination).use { output ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val rangeEnd = if (totalBytes > 0L) {
                    minOf(offset + chunkSize - 1L, totalBytes - 1L)
                } else {
                    offset + chunkSize - 1L
                }
                val req = okhttp3.Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .header("Range", "bytes=$offset-$rangeEnd")
                    .build()

                var done = false
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful && resp.code != 206) {
                        throw IOException("Audio download failed (HTTP ${resp.code})")
                    }
                    val body = resp.body ?: throw IOException("Empty audio response from YouTube")
                    if (resp.code == 206) {
                        val cr = resp.header("Content-Range")
                        val slashTotal = cr?.substringAfterLast('/')?.toLongOrNull()
                        if (slashTotal != null && slashTotal > 0L) {
                            totalBytes = slashTotal
                        }
                    } else {
                        val cl = body.contentLength()
                        if (cl > 0L) totalBytes = cl
                        done = true // Server sent full body (200 OK)
                    }

                    var chunkBytes = 0L
                    body.byteStream().use { input ->
                        while (true) {
                            val read = input.read(buf)
                            if (read < 0) break
                            output.write(buf, 0, read)
                            offset += read
                            chunkBytes += read
                            if (offset > MAX_DOWNLOAD_BYTES) {
                                throw IOException("Audio file is too large to import.")
                            }
                            if (totalBytes > 0L) {
                                val pct = (offset.toFloat() / totalBytes).coerceIn(0f, 1f)
                                if (pct - lastReportedPct >= 0.04f || pct >= 1f) {
                                    lastReportedPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                    }
                    if (chunkBytes == 0L || (totalBytes > 0L && offset >= totalBytes)) {
                        done = true
                    }
                }
                if (done) break
            }
        }
        if (offset < 4_096L) {
            throw IOException("Downloaded audio stream was empty.")
        }
    }

    companion object {
        private const val TAG = "YouTubeImporter"
        private const val MAX_DURATION_SECONDS = 12 * 60L
        private const val MAX_DOWNLOAD_BYTES = 40L * 1024L * 1024L
        private const val USER_AGENT =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64; rv:153.0) Gecko/20100101 Firefox/153.0"

        private val initialized = AtomicBoolean(false)

        private val httpClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(20, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

        private fun ensureNewPipeInitialized() {
            if (initialized.compareAndSet(false, true)) {
                NewPipe.init(OkHttpNewPipeDownloader(httpClient))
            }
        }

        private val YOUTUBE_URL_PATTERNS = listOf(
            Regex("""(?:https?://)?(?:www\.|m\.|music\.)?youtube\.com/watch\?[^\s]*?[&?]v=([A-Za-z0-9_-]{11})"""),
            Regex("""(?:https?://)?(?:www\.|m\.|music\.)?youtube\.com/watch\?v=([A-Za-z0-9_-]{11})"""),
            Regex("""(?:https?://)?youtu\.be/([A-Za-z0-9_-]{11})"""),
            Regex("""(?:https?://)?(?:www\.|m\.)?youtube\.com/shorts/([A-Za-z0-9_-]{11})"""),
            Regex("""(?:https?://)?(?:www\.|m\.)?youtube\.com/embed/([A-Za-z0-9_-]{11})"""),
            Regex("""(?:https?://)?(?:www\.|m\.)?youtube\.com/live/([A-Za-z0-9_-]{11})"""),
        )

        /** Extracts an 11-character YouTube video ID from any YouTube URL or Share-sheet message. */
        fun extractVideoId(rawInput: String?): String? {
            if (rawInput.isNullOrBlank()) return null
            val trimmed = rawInput.trim()
            for (pattern in YOUTUBE_URL_PATTERNS) {
                val match = pattern.find(trimmed)
                if (match != null) return match.groupValues[1]
            }
            return null
        }

        fun normalizeYouTubeUrl(rawInput: String?): String? =
            extractVideoId(rawInput)?.let { "https://www.youtube.com/watch?v=$it" }

        fun cleanSongTitle(raw: String): String = raw
            .replace(Regex("""\s*[\(\[]\s*(?:official\s+)?(?:music\s+)?(?:video|audio|lyric(?:s)?(?:\s+video)?|mv|m/v|hd|4k)\s*[\)\]]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .ifBlank { raw.trim() }
            .take(52)

        internal fun pickBestAudioStream(streams: List<AudioStream>): AudioStream? {
            val candidates = streams.filter {
                it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP && it.content.isNotBlank()
            }
            if (candidates.isEmpty()) return null

            fun formatRank(fmt: MediaFormat?): Int = when (fmt) {
                MediaFormat.M4A -> 4
                MediaFormat.MP3 -> 3
                MediaFormat.WEBMA_OPUS -> 2
                MediaFormat.WEBMA -> 1
                else -> 0
            }

            // Prefer M4A (universal Android MediaPlayer + MediaCodec hardware support) around ~128 kbps.
            return candidates.sortedWith(
                compareByDescending<AudioStream> { formatRank(it.format) }
                    .thenBy { kotlin.math.abs((it.averageBitrate.takeIf { b -> b > 0 } ?: 128) - 128) }
            ).firstOrNull()
        }

        private fun friendlyErrorMessage(e: Throwable): String {
            val msg = e.message.orEmpty()
            return when {
                e is ReCaptchaException -> tr(
                    "YouTube asked for verification. Try again in a moment.",
                    "یوتیوب درخواست تأیید داد. لحظه‌ای دیگر دوباره تلاش کنید.",
                )
                msg.contains("Unable to resolve host", ignoreCase = true) ||
                    msg.contains("Failed to connect", ignoreCase = true) ->
                    tr(
                        "No internet connection. Connect to Wi-Fi and try again.",
                        "اتصال اینترنت برقرار نیست. به وای‌فای وصل شوید و دوباره تلاش کنید.",
                    )
                msg.contains("Sign in", ignoreCase = true) || msg.contains("age", ignoreCase = true) ->
                    tr(
                        "This video is age-restricted or private on YouTube.",
                        "این ویدیو در یوتیوب محدودیت سنی دارد یا خصوصی است.",
                    )
                msg.contains("unavailable", ignoreCase = true) || msg.contains("not available", ignoreCase = true) ->
                    tr(
                        "This YouTube video isn't available to play.",
                        "این ویدیوی یوتیوب در دسترس نیست.",
                    )
                else -> tr(
                    "Could not load YouTube song: ${msg.take(90).ifBlank { e.javaClass.simpleName }}",
                    "بارگذاری آهنگ یوتیوب ممکن نشد: ${msg.take(90).ifBlank { e.javaClass.simpleName }}",
                )
            }
        }
    }

    private class OkHttpNewPipeDownloader(private val client: OkHttpClient) : Downloader() {
        override fun execute(request: Request): Response {
            val httpMethod = request.httpMethod()
            val url = request.url()
            val headers = request.headers()
            val dataToSend = request.dataToSend()

            val requestBody = when {
                dataToSend != null -> dataToSend.toRequestBody(null)
                httpMethod.equals("POST", ignoreCase = true) -> ByteArray(0).toRequestBody(null)
                else -> null
            }

            val builder = okhttp3.Request.Builder()
                .method(httpMethod, requestBody)
                .url(url)
                .header("User-Agent", USER_AGENT)

            for ((headerName, headerValues) in headers) {
                builder.removeHeader(headerName)
                for (value in headerValues) {
                    builder.addHeader(headerName, value)
                }
            }

            client.newCall(builder.build()).execute().use { response ->
                if (response.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", url)
                }
                val bodyString = response.body?.string() ?: ""
                val latestUrl = response.request.url.toString()
                return Response(
                    response.code,
                    response.message,
                    response.headers.toMultimap(),
                    bodyString,
                    latestUrl,
                )
            }
        }
    }
}
