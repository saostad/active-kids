package com.activekids.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.Process
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.math.abs
import kotlin.math.roundToInt

/** Inputs come only from simulation ticks. A positive offset means the right-hand bank. */
internal data class FlightAudio(
    val speed: Float, val thrust: Float, val bank: Float, val skim: Float,
    val surge: Boolean, val impactPan: Float?, val pass: Float?,
)

/** One stereo stream keeps continuous engine pitch and edge noise independent of the frame rate. */
internal class FlightMixer(private val impactLevel: () -> Float = { 1f }, load: (String) -> ShortArray) {
    private val engine = load("engine")
    private val wind = load("wind")
    private val scrape = load("skim")
    private val surge = load("surge")
    private val impact = load("impact")
    private val pass = load("pass")
    private data class Hit(val data: ShortArray, val pan: Float, val isImpact: Boolean = false, var index: Int = 0)
    private val incoming = ConcurrentLinkedQueue<Hit>()
    private val playing = ArrayList<Hit>()
    private var enginePhase = 0f
    private var airPhase = 0f
    private var skimPhase = 0f
    private var pitch = .78f
    private var rush = 0f
    private var friction = 0f
    private var pan = 0f
    @Volatile private var target: FlightAudio? = null

    fun update(state: FlightAudio) {
        target = state
        state.impactPan?.let { incoming.add(Hit(impact, it, isImpact = true)) }
        if (state.surge) incoming.add(Hit(surge, 0f))
        state.pass?.let { incoming.add(Hit(pass, it.coerceIn(-1f, 1f))) }
    }

    private fun sample(data: ShortArray, phase: Float): Float {
        val i = phase.toInt()
        val a = data[i].toFloat()
        val b = data[if (i + 1 == data.size) 0 else i + 1]
        return a + (phase - i) * (b - a)
    }

    fun mix(out: ShortArray) {
        val state = checkNotNull(target)
        // A second pilot can hit the same wall a few samples later. Let the
        // first thud decay naturally instead of stacking or restarting it.
        while (true) {
            val hit = incoming.poll() ?: break
            if (!hit.isImpact || playing.none { it.isImpact }) playing.add(hit)
        }
        val level = impactLevel()
        val speed = state.speed / 1000f
        val nextPitch = .43f + speed * .64f + state.thrust * .21f
        val nextRush = .23f + speed * .43f + state.thrust * .25f
        val frames = out.size / 2
        for (i in 0 until frames) {
            // Interpolate across the hardware write block to avoid zipper noise.
            val blend = (i + 1f) / frames
            val rate = pitch + (nextPitch - pitch) * blend
            val gain = rush + (nextRush - rush) * blend
            val edge = friction + (state.skim - friction) * blend
            val side = pan + (state.bank - pan) * blend
            val motor = sample(engine, enginePhase) * (.54f + gain * .55f)
            val hiss = sample(wind, airPhase) * gain
            val wall = sample(scrape, skimPhase) * edge
            enginePhase += rate
            airPhase += .81f + gain * .3f
            skimPhase += 1f
            if (enginePhase >= engine.size) enginePhase -= engine.size
            if (airPhase >= wind.size) airPhase -= wind.size
            if (skimPhase >= scrape.size) skimPhase -= scrape.size
            var left = motor + hiss * (1f - side * .32f) + wall * (1f - side * .73f)
            var right = motor + hiss * (1f + side * .32f) + wall * (1f + side * .73f)
            for (j in playing.lastIndex downTo 0) {
                val hit = playing[j]
                val value = hit.data[hit.index++] * if (hit.isImpact) level else 1f
                left += value * (1f - hit.pan * .6f)
                right += value * (1f + hit.pan * .6f)
                if (hit.index == hit.data.size) playing.removeAt(j)
            }
            out[2*i] = pcm(left)
            out[2*i+1] = pcm(right)
        }
        pitch = nextPitch
        rush = nextRush
        friction = state.skim
        pan = state.bank
    }

    private fun pcm(value: Float): Short =
        (value / (1f + abs(value) / 32768f)).roundToInt().toShort()
}

/** Uses the same HDMI routing and focus owner as all other Active Kids audio. */
internal class JetstreamAudio(
    private val output: GameAudioOutput,
    attributes: AudioAttributes,
    private val mixer: FlightMixer,
    private val onError: (JetstreamAudio, RuntimeException) -> Unit,
) {
    private val track = AudioTrack.Builder()
        .setAudioAttributes(attributes)
        .setAudioFormat(AudioFormat.Builder().setSampleRate(SoundSamples.SAMPLE_RATE)
            .setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
        .setTransferMode(AudioTrack.MODE_STREAM)
        .setBufferSizeInBytes(AudioTrack.getMinBufferSize(SoundSamples.SAMPLE_RATE,
            AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_16BIT))
        .build()
    private val main = Handler(Looper.getMainLooper())
    private val worker = HandlerThread("Jetstream mix", Process.THREAD_PRIORITY_AUDIO).apply { start() }
    private val handler = Handler(worker.looper)
    // AudioTrack may allocate an odd number of frames. Round in frames before
    // converting to shorts, or the final sample would have no right channel.
    private val buffer = ShortArray(flightBlockSamples(track.bufferSizeInFrames))
    private var playing = false
    private var gain = -1f
    private var closed = false

    init { output.attach(track) }

    fun update(state: FlightAudio, volume: Float) {
        mixer.update(state)
        if (playing && gain == volume) return
        gain = volume
        val resume = !playing
        playing = true
        handler.post {
            guarded {
                check(track.setVolume(volume) == AudioTrack.SUCCESS)
                if (resume) {
                    track.play()
                    handler.post(write)
                }
            }
        }
    }

    private inline fun guarded(block: () -> Unit) {
        try {
            block()
        } catch (e: RuntimeException) {
            main.post { if (!closed) onError(this, e) }
        }
    }

    private val write = object : Runnable {
        override fun run() = guarded {
            mixer.mix(buffer)
            writeStereoBlock(buffer) { offset, count ->
                track.write(buffer, offset, count, AudioTrack.WRITE_BLOCKING)
            }
            handler.post(this)
        }
    }

    fun pause() {
        if (!playing) return
        playing = false
        handler.post {
            handler.removeCallbacks(write)
            guarded { track.pause() }
        }
    }

    fun close() {
        if (closed) return
        closed = true
        handler.post {
            handler.removeCallbacks(write)
            main.post { output.release(track) }
            worker.quitSafely()
        }
    }
}

internal fun flightBlockSamples(frames: Int) = (frames / 2).coerceAtLeast(1) * 2

internal inline fun writeStereoBlock(samples: ShortArray, write: (Int, Int) -> Int) {
    var offset = 0
    while (offset < samples.size) {
        val remaining = samples.size - offset
        val written = write(offset, remaining)
        check(written in 1..remaining && written % 2 == 0) {
            "Stereo output accepted $written of $remaining samples"
        }
        offset += written
    }
}
