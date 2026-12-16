package com.activekids.audio

import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.AudioRouting
import android.media.AudioTrack
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import com.activekids.core.NoticeCenter
import com.activekids.i18n.tr
import com.activekids.settings.AppSettings

/** Tracks the active Android audio objects separately from the lifetime of a TV connection. */
internal class HdmiRoutes<P : Any, D : Any>(
    private val request: (P, D?) -> Boolean,
    private val reportMismatch: (Boolean) -> Unit,
) {
    private val players = mutableMapOf<P, () -> Boolean>()
    private val mismatches = mutableSetOf<P>()
    private var target: D? = null

    fun update(enabled: Boolean, hdmi: D?) {
        val next = hdmi.takeIf { enabled }
        if (target == next) return
        target = next
        players.keys.forEach { mismatch(it, !request(it, next)) }
    }

    fun attach(player: P, playing: () -> Boolean = { true }) {
        if (players.put(player, playing) == null && target != null) mismatch(player, !request(player, target))
    }

    fun detach(player: P) {
        players.remove(player)
        mismatch(player, false)
    }

    fun observed(player: P, device: D?) {
        val playing = players[player] ?: return
        if (device != null && target != null) mismatch(player, playing() && device != target)
    }

    fun contains(player: P) = player in players

    private fun mismatch(player: P, failed: Boolean) {
        val wasClear = mismatches.isEmpty()
        if (failed) mismatches.add(player) else mismatches.remove(player)
        if (wasClear != mismatches.isEmpty()) reportMismatch(mismatches.isNotEmpty())
    }
}

/** App-scoped playback preferences. Never change system volume or routing for other apps. */
internal class GameAudioOutput(
    private val manager: AudioManager,
    val notices: NoticeCenter,
) : AudioDeviceCallback(), AudioRouting.OnRoutingChangedListener {
    private val main = Handler(Looper.getMainLooper())
    private var preferHdmi = AppSettings().preferHdmiAudio
    private val routes = HdmiRoutes<AudioRouting, AudioDeviceInfo>(::request, ::reportMismatch)

    init {
        manager.registerAudioDeviceCallback(this, main)
        refresh()
    }

    fun configure(enabled: Boolean) {
        if (enabled == preferHdmi) return
        preferHdmi = enabled
        refresh()
    }

    override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>) = refresh()
    override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>) = refresh()

    private fun refresh() {
        val hdmi = manager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).firstOrNull {
            it.type == AudioDeviceInfo.TYPE_HDMI || it.type == AudioDeviceInfo.TYPE_HDMI_ARC ||
                it.type == AudioDeviceInfo.TYPE_HDMI_EARC
        }
        routes.update(preferHdmi, hdmi)
    }

    fun attach(player: AudioRouting, staticFrames: Int? = null) {
        routes.attach(player) {
            when (player) {
                // Android can report the idle speaker after a one-shot has finished, even
                // while the cached track's play state still says PLAYING.
                is AudioTrack -> player.playState == AudioTrack.PLAYSTATE_PLAYING &&
                    (staticFrames == null || player.playbackHeadPosition < staticFrames)
                is MediaPlayer -> player.isPlaying
                else -> false
            }
        }
        player.addOnRoutingChangedListener(this, main)
    }

    override fun onRoutingChanged(router: AudioRouting) {
        if (routes.contains(router)) routes.observed(router, router.routedDevice)
    }

    private fun request(player: AudioRouting, device: AudioDeviceInfo?): Boolean = try {
        player.setPreferredDevice(device)
    } catch (e: RuntimeException) {
        notices.error("audio-route-error", tr("Couldn’t switch audio. Reconnect HDMI and try again.",
            "تغییر خروجی صدا ممکن نشد. کابل HDMI را دوباره وصل کنید."), "audio", "Set preferred output failed", e)
        false
    }

    private fun reportMismatch(failed: Boolean) {
        if (failed) {
            notices.fallback(
                "audio-route", tr("Using Android’s audio output. Select the TV in the phone’s volume panel.",
                    "صدا از خروجی اندروید پخش می‌شود. تلویزیون را در پنل صدای گوشی انتخاب کنید."),
                "audio", "Use preferred game output", "Android did not route playback as requested", "Android audio output",
            )
        } else {
            notices.clear("audio-route")
            notices.clear("audio-route-error")
        }
    }

    fun release(player: AudioRouting) {
        if (routes.contains(player)) {
            routes.detach(player)
            player.removeOnRoutingChangedListener(this)
        }
        when (player) {
            is AudioTrack -> player.release()
            is MediaPlayer -> player.release()
        }
    }

    fun close() = manager.unregisterAudioDeviceCallback(this)
}
