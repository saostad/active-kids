package com.activekids.settings

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs

/** A user-imported YouTube track cached locally with its automatically analyzed beat grid. */
data class CustomPianoSong(
    val id: String,
    val youtubeUrl: String,
    val title: String,
    val artist: String,
    val audioFilePath: String,
    val durationMs: Long,
    val bpm: Double,
    val audioStartOffsetMs: Long,
    val firstBeatTrackMs: Double,
    val breaks: List<LongRange>,
    val dropSections: List<LongRange>,
    val majorDropHitsMs: List<Double>,
    val accentColor: Int,
    val secondaryColor: Int,
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("youtubeUrl", youtubeUrl)
        put("title", title)
        put("artist", artist)
        put("audioFilePath", audioFilePath)
        put("durationMs", durationMs)
        put("bpm", bpm)
        put("audioStartOffsetMs", audioStartOffsetMs)
        put("firstBeatTrackMs", firstBeatTrackMs)
        put("breaks", encodeRanges(breaks))
        put("dropSections", encodeRanges(dropSections))
        put("majorDropHitsMs", JSONArray().apply { majorDropHitsMs.forEach { put(it) } })
        put("accentColor", accentColor)
        put("secondaryColor", secondaryColor)
    }

    companion object {
        fun fromJson(obj: JSONObject): CustomPianoSong? {
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: return null
            val audioFilePath = obj.optString("audioFilePath").takeIf { it.isNotBlank() } ?: return null
            val title = obj.optString("title").takeIf { it.isNotBlank() } ?: "YouTube Song"
            val artist = obj.optString("artist").takeIf { it.isNotBlank() } ?: "YouTube"
            val durationMs = obj.optLong("durationMs", 120_000L).coerceAtLeast(5_000L)
            val bpm = obj.optDouble("bpm", 120.0).coerceIn(60.0, 200.0)
            val audioStartOffsetMs = obj.optLong("audioStartOffsetMs", 0L).coerceAtLeast(0L)
            val firstBeatTrackMs = obj.optDouble("firstBeatTrackMs", 1_450.0).coerceAtLeast(500.0)
            val palette = paletteForId(id)
            return CustomPianoSong(
                id = id,
                youtubeUrl = obj.optString("youtubeUrl", ""),
                title = title,
                artist = artist,
                audioFilePath = audioFilePath,
                durationMs = durationMs,
                bpm = bpm,
                audioStartOffsetMs = audioStartOffsetMs,
                firstBeatTrackMs = firstBeatTrackMs,
                breaks = decodeRanges(obj.optJSONArray("breaks")),
                dropSections = decodeRanges(obj.optJSONArray("dropSections")),
                majorDropHitsMs = decodeDoubles(obj.optJSONArray("majorDropHitsMs")),
                accentColor = obj.optInt("accentColor", palette.first),
                secondaryColor = obj.optInt("secondaryColor", palette.second),
            )
        }

        private fun encodeRanges(ranges: List<LongRange>): JSONArray = JSONArray().apply {
            for (r in ranges) {
                put(JSONArray().apply {
                    put(r.first)
                    put(r.last)
                })
            }
        }

        private fun decodeRanges(arr: JSONArray?): List<LongRange> {
            if (arr == null) return emptyList()
            val out = ArrayList<LongRange>(arr.length())
            for (i in 0 until arr.length()) {
                val pair = arr.optJSONArray(i) ?: continue
                if (pair.length() >= 2) {
                    val s = pair.optLong(0)
                    val e = pair.optLong(1)
                    if (e >= s) out += s..e
                }
            }
            return out
        }

        private fun decodeDoubles(arr: JSONArray?): List<Double> {
            if (arr == null) return emptyList()
            val out = ArrayList<Double>(arr.length())
            for (i in 0 until arr.length()) {
                val v = arr.optDouble(i, Double.NaN)
                if (v.isFinite()) out += v
            }
            return out
        }

        private val YOUTUBE_PALETTES = listOf(
            0xFFFF3B6B.toInt() to 0xFF38BDF8.toInt(),
            0xFF22D3EE.toInt() to 0xFFFACC15.toInt(),
            0xFFA855F7.toInt() to 0xFF34D399.toInt(),
            0xFFFB923C.toInt() to 0xFFF472B6.toInt(),
            0xFF4ADE80.toInt() to 0xFF60A5FA.toInt(),
            0xFFF43F5E.toInt() to 0xFFFDE047.toInt(),
        )

        fun paletteForId(id: String): Pair<Int, Int> =
            YOUTUBE_PALETTES[abs(id.hashCode()) % YOUTUBE_PALETTES.size]
    }
}

/**
 * Unified playable Magic Piano track: either a built-in [PianoSong] or a user-imported YouTube [CustomPianoSong].
 */
data class PianoTrack(
    val id: String,
    val title: String,
    val artist: String,
    val baseBpm: Int,
    val recommendedSpeed: PianoSpeedLevel,
    val accentColor: Int,
    val secondaryColor: Int,
    val builtIn: PianoSong? = null,
    val custom: CustomPianoSong? = null,
) {
    val audioAssetPath: String? get() = builtIn?.audioAssetPath
    val audioFilePath: String? get() = custom?.audioFilePath
    val audioStartOffsetMs: Long get() = custom?.audioStartOffsetMs ?: 0L
    val hasAudioTrack: Boolean get() = audioAssetPath != null || audioFilePath != null
    val isYouTube: Boolean get() = custom != null

    companion object {
        fun fromBuiltIn(song: PianoSong): PianoTrack = PianoTrack(
            id = "builtin:${song.name}",
            title = song.title,
            artist = song.artist,
            baseBpm = song.baseBpm,
            recommendedSpeed = song.recommendedSpeed,
            accentColor = song.accentColor,
            secondaryColor = song.secondaryColor,
            builtIn = song,
        )

        fun fromCustom(song: CustomPianoSong): PianoTrack = PianoTrack(
            id = "yt:${song.id}",
            title = song.title,
            artist = song.artist,
            baseBpm = song.bpm.toInt().coerceIn(60, 200),
            recommendedSpeed = PianoSpeedLevel.NORMAL,
            accentColor = song.accentColor,
            secondaryColor = song.secondaryColor,
            custom = song,
        )

        fun catalog(customSongs: List<CustomPianoSong>): List<PianoTrack> =
            customSongs.map(::fromCustom) + PianoSong.entries.map(::fromBuiltIn)
    }
}

sealed interface YouTubeImportState {
    data object Idle : YouTubeImportState
    data class Loading(val stage: String, val progress: Float? = null) : YouTubeImportState
    data class Ready(val track: PianoTrack) : YouTubeImportState
    data class Error(val message: String) : YouTubeImportState
}

/**
 * Persists user-added YouTube songs and their cached audio files in app-private storage so kids can
 * replay them offline anytime right from the Magic Piano song carousel.
 */
class CustomPianoSongRepository(private val storageDir: File) {
    constructor(context: Context) : this(File(context.filesDir, "youtube_songs"))

    private val catalogFile = File(storageDir, "catalog.json")
    private val _songs = MutableStateFlow(load())
    val songs: StateFlow<List<CustomPianoSong>> = _songs

    fun audioDirectory(): File = storageDir.apply { mkdirs() }

    fun allTracks(): List<PianoTrack> = PianoTrack.catalog(_songs.value)

    fun findByVideoId(videoId: String): CustomPianoSong? =
        _songs.value.firstOrNull { it.id == videoId && File(it.audioFilePath).let { f -> f.exists() && f.length() > 1024L } }

    fun findTrackById(trackId: String): PianoTrack? = allTracks().firstOrNull { it.id == trackId }

    @Synchronized
    fun upsert(song: CustomPianoSong): PianoTrack {
        val next = listOf(song) + _songs.value.filterNot { it.id == song.id }
        _songs.value = next
        save(next)
        return PianoTrack.fromCustom(song)
    }

    @Synchronized
    fun delete(songId: String) {
        val removed = _songs.value.firstOrNull { it.id == songId } ?: return
        val next = _songs.value.filterNot { it.id == songId }
        _songs.value = next
        save(next)
        runCatching { File(removed.audioFilePath).delete() }
    }

    private fun load(): List<CustomPianoSong> {
        if (!catalogFile.exists()) return emptyList()
        return runCatching {
            val arr = JSONArray(catalogFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val parsed = CustomPianoSong.fromJson(obj) ?: continue
                    if (File(parsed.audioFilePath).let { it.exists() && it.length() > 1024L }) {
                        add(parsed)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun save(list: List<CustomPianoSong>) {
        runCatching {
            storageDir.mkdirs()
            val arr = JSONArray()
            list.forEach { arr.put(it.toJson()) }
            val tmp = File(storageDir, "catalog.json.tmp")
            tmp.writeText(arr.toString(2))
            if (!tmp.renameTo(catalogFile)) {
                catalogFile.writeText(arr.toString(2))
                tmp.delete()
            }
        }
    }
}
