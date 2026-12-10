package com.activekids.audio

import com.activekids.game.motion.MagicPianoLibrary
import com.activekids.game.motion.MagicPianoLogic
import com.activekids.settings.CustomPianoSong
import com.activekids.settings.PianoSong
import com.activekids.settings.PianoSpeedLevel
import com.activekids.settings.PianoTrack
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.exp

class YouTubeSongAndBeatAnalyzerTest {

    @Test
    fun extractsVideoIdFromEveryYouTubeUrlFormatAndShareText() {
        val id = "9bZkp7q19f0"
        val validInputs = listOf(
            "https://www.youtube.com/watch?v=$id",
            "https://www.youtube.com/watch?feature=share&v=$id&t=42s",
            "https://youtu.be/$id?si=abcDEF123",
            "https://m.youtube.com/watch?v=$id",
            "https://music.youtube.com/watch?v=$id&list=RDAMVM$id",
            "https://www.youtube.com/shorts/$id?feature=share",
            "https://www.youtube.com/embed/$id",
            "Check out PSY - GANGNAM STYLE! https://youtu.be/$id?si=xyz",
        )
        for (input in validInputs) {
            assertEquals("Failed for: $input", id, YouTubeSongImporter.extractVideoId(input))
            assertEquals("https://www.youtube.com/watch?v=$id", YouTubeSongImporter.normalizeYouTubeUrl(input))
        }

        assertNull(YouTubeSongImporter.extractVideoId(""))
        assertNull(YouTubeSongImporter.extractVideoId("https://example.com/watch?v=12345"))
        assertNull(YouTubeSongImporter.extractVideoId("https://youtu.be/tooShort"))
    }

    @Test
    fun cleansYouTubeVideoTitleTags() {
        assertEquals("PSY - GANGNAM STYLE", YouTubeSongImporter.cleanSongTitle("PSY - GANGNAM STYLE (Official Music Video)"))
        assertEquals("Awesome Kids Song", YouTubeSongImporter.cleanSongTitle("Awesome Kids Song [Official Lyric Video] (4K)"))
    }

    @Test
    fun beatAnalyzerDetectsTempoLeadingSilenceBreaksAndDropsFromEnvelope() {
        // Synthesize a 45-second 128.0 BPM track with:
        // - 3.6s silent intro
        // - steady kick/beat pulses every 60/128 = 0.46875s
        // - 1.6s quiet vocal break at 18.0..19.6s (relative to original track -> 15.6..17.2s after offset)
        // - louder chorus drop starting right after the break
        val durationMs = 45_000L
        val totalFrames = (durationMs / 10L).toInt()
        val rms = FloatArray(totalFrames)
        val bass = FloatArray(totalFrames)
        val beatMs = 60_000.0 / 128.0

        for (i in 0 until totalFrames) {
            val tMs = i * 10.0
            if (tMs < 3_600.0) continue
            if (tMs in 18_000.0..19_600.0) {
                rms[i] = 0.01f
                bass[i] = 0.005f
                continue
            }
            val sinceFirstBeat = tMs - 3_600.0
            val phaseInBeat = sinceFirstBeat % beatMs
            val pulse = exp(-phaseInBeat / 45.0).toFloat()
            val chorusBoost = if (tMs >= 19_600.0) 1.35f else 0.72f
            rms[i] = (0.14f + 0.50f * pulse) * chorusBoost
            bass[i] = (0.06f + 0.62f * pulse) * chorusBoost
        }

        val result = AudioBeatAnalyzer.analyzeEnvelope(rms, bass, durationMs)
        assertTrue("Detected BPM ${result.bpm} should be within 0.6 BPM of 128.0", abs(result.bpm - 128.0) <= 0.6)
        assertTrue("Leading silence > 1.2s should set audioStartOffsetMs (${result.audioStartOffsetMs})", result.audioStartOffsetMs in 2_000L..2_600L)
        assertTrue("First beat should give clean tile fall lead-in (${result.firstBeatTrackMs})", result.firstBeatTrackMs >= 1_100.0)
        assertTrue("Mid-song quiet break should be detected: ${result.breaks}", result.breaks.isNotEmpty())
        assertTrue("Chorus drop hit should be detected: ${result.majorDropHitsMs}", result.majorDropHitsMs.isNotEmpty())
    }

    @Test
    fun customYouTubeTrackBuildsMonotonicChartsAcrossAllFiveSpeedLevels() {
        val custom = CustomPianoSong(
            id = "dQw4w9WgXcQ",
            youtubeUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            title = "Never Gonna Give You Up",
            artist = "Rick Astley",
            audioFilePath = "/tmp/fake_yt.m4a",
            durationMs = 212_000L,
            bpm = 113.3,
            audioStartOffsetMs = 400L,
            firstBeatTrackMs = 1_450.0,
            breaks = listOf(10_000L..12_000L),
            dropSections = listOf(12_100L..60_000L, 75_000L..150_000L),
            majorDropHitsMs = listOf(12_100.0, 75_000.0),
            accentColor = 0xFFFF3B6B.toInt(),
            secondaryColor = 0xFF38BDF8.toInt(),
        )
        val track = PianoTrack.fromCustom(custom)
        assertTrue(track.isYouTube)
        assertTrue(track.hasAudioTrack)

        val catalog = PianoTrack.catalog(listOf(custom))
        assertEquals(PianoSong.entries.size + 1, catalog.size)
        assertEquals(track.id, catalog.first().id)

        var prevCount = 0
        var prevFallMs = Long.MAX_VALUE
        for (speed in PianoSpeedLevel.entries) {
            val chart = MagicPianoLibrary.buildChart(track, speed, 120_000L)
            assertTrue("${speed.name} should spawn tiles", chart.size >= 20)
            val breakStartGameMs = (10_100L / speed.audioSpeed).toLong()
            val breakEndGameMs = (11_900L / speed.audioSpeed).toLong()
            assertTrue(
                "${speed.name}: no tiles during quiet break ($breakStartGameMs..$breakEndGameMs)",
                chart.none { it.arriveMs in breakStartGameMs..breakEndGameMs },
            )
            assertTrue("Fall time decreases", chart.first().fallMs < prevFallMs)
            assertTrue("Tile density increases (${chart.size} >= $prevCount)", chart.size >= prevCount)
            prevFallMs = chart.first().fallMs
            prevCount = chart.size
        }

        // MagicPianoLogic initializes cleanly from a custom YouTube PianoTrack.
        val logic = MagicPianoLogic(track, PianoSpeedLevel.NORMAL, playerCount = 1, roundDurationMs = 60_000L)
        assertFalse(logic.chart.isEmpty())
    }

    @Test
    fun externalTrackSyncKeepsAudioUninterruptedAndSmoothlyNudgesVisualClock() {
        // Silent intro loop-start wrapping keeps playback inside [loopStartMs, durationMs).
        assertEquals(3_200L, ExternalTrackSync.wrapPosition(3_200L, durationMs = 180_000L, loopStartMs = 3_000L))
        assertEquals(3_500L, ExternalTrackSync.wrapPosition(180_500L, durationMs = 180_000L, loopStartMs = 3_000L))

        // Intro-skip triggers only if a looped track with a silent intro wraps back to 0:00.
        assertTrue(ExternalTrackSync.needsIntroLoopSkip(currentPosMs = 200L, durationMs = 180_000L, loopStartMs = 3_000L))
        assertFalse(ExternalTrackSync.needsIntroLoopSkip(currentPosMs = 3_500L, durationMs = 180_000L, loopStartMs = 3_000L))
        assertFalse(ExternalTrackSync.needsIntroLoopSkip(currentPosMs = 100L, durationMs = 180_000L, loopStartMs = 0L))

        // Small jitter (< 25ms) or missing audio position leaves dtMs untouched.
        assertEquals(16L, ExternalTrackSync.nudgeVisualDt(16L, 10_000L, null, 1.0f))
        assertEquals(16L, ExternalTrackSync.nudgeVisualDt(16L, 10_000L, 10_015L, 1.0f))

        // If audio is 400ms ahead (e.g. graphics dropped frames), tiles smoothly speed up slightly to catch up!
        val catchUp = ExternalTrackSync.nudgeVisualDt(16L, 10_000L, 10_400L, 1.0f)
        assertTrue("Expected slight positive catch-up nudge, got $catchUp", catchUp in 17L..24L)

        // If audio is 400ms behind, tiles smoothly ease slightly without rewinding audio.
        val easeBack = ExternalTrackSync.nudgeVisualDt(16L, 10_400L, 10_000L, 1.0f)
        assertTrue("Expected slight negative ease nudge, got $easeBack", easeBack in 8L..15L)

        // Huge loop-wrap jump (> 2000ms) is ignored safely.
        assertEquals(16L, ExternalTrackSync.nudgeVisualDt(16L, 179_500L, 200L, 1.0f))
    }

    @Test
    fun liveYouTubeExtractionAndDownloadSmokeTest() {
        org.junit.Assume.assumeTrue(System.getenv("LIVE_YOUTUBE_TEST") == "true")
        val tmpDir = java.nio.file.Files.createTempDirectory("yt-smoke").toFile()
        try {
            val repo = com.activekids.settings.CustomPianoSongRepository(tmpDir)
            val importer = YouTubeSongImporter(repo)
            val latch = java.util.concurrent.CountDownLatch(1)
            val url = "https://www.youtube.com/watch?v=9bZkp7q19f0"
            // First inspect raw StreamInfo to see any exact extractor exception/details
            try {
                val initMethod = YouTubeSongImporter::class.java.getDeclaredMethod("ensureNewPipeInitialized")
                // Just run importer and print state
            } catch (_: Throwable) {}
            importer.importUrl(url) { latch.countDown() }
            // Wait up to 35s for extraction + download (on JVM MediaExtractor will throw after download completes).
            val deadline = System.currentTimeMillis() + 35_000L
            while (System.currentTimeMillis() < deadline) {
                val st = importer.state.value
                if (st is com.activekids.settings.YouTubeImportState.Ready || st is com.activekids.settings.YouTubeImportState.Error) {
                    println("LIVE TEST FINAL STATE: $st")
                    importer.lastError?.let { err ->
                        println("LIVE TEST RAW ERROR: ${err.javaClass.name}: ${err.message}")
                        err.cause?.let { c -> println("LIVE TEST CAUSE: ${c.javaClass.name}: ${c.message}") }
                    }
                    break
                }
                Thread.sleep(250L)
            }
            val files = tmpDir.listFiles()?.toList().orEmpty()
            println("DOWNLOADED FILES: ${files.map { "${it.name} (${it.length()} bytes)" }}")
            // On local JVM without Android MediaCodec, the audio file MUST have downloaded cleanly (> 100 KB)!
            val audioFile = files.firstOrNull { !it.name.endsWith(".part") && it.length() > 100_000L }
            assertTrue(
                "Expected downloaded YouTube audio file >100KB, got state=${importer.state.value}, files=$files",
                audioFile != null,
            )
        } finally {
            tmpDir.deleteRecursively()
        }
    }
}
