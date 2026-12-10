package com.activekids.game.motion

import android.util.Log
import java.nio.ByteBuffer

/** Bitmask constants matching `genesis_jni.c`. */
internal object GenesisButtons {
    const val UP = 1 shl 0
    const val DOWN = 1 shl 1
    const val LEFT = 1 shl 2
    const val RIGHT = 1 shl 3
    const val B = 1 shl 4
    const val C = 1 shl 5
    const val A = 1 shl 6
    const val START = 1 shl 7
    const val X = 1 shl 8
    const val Y = 1 shl 9
    const val Z = 1 shl 10
    const val MODE = 1 shl 11
}

/**
 * JNI bridge to the embedded Genesis Plus GX libretro core (`libgenesis_jni.so`).
 * Safe to reference in JVM unit tests: [isAvailable] returns false when the native library is absent.
 */
internal object GenesisCore {
    private const val TAG = "GenesisCore"

    val isAvailable: Boolean = try {
        System.loadLibrary("genesis_jni")
        true
    } catch (t: UnsatisfiedLinkError) {
        Log.w(TAG, "Native genesis_jni library not loaded: ${t.message}")
        false
    }

    @JvmStatic external fun nativeLoadRom(path: String, romData: ByteArray): Boolean
    @JvmStatic external fun nativeSetInput(port: Int, mask: Int)
    @JvmStatic external fun nativeRunFrame()
    @JvmStatic external fun nativeGetVideoWidth(): Int
    @JvmStatic external fun nativeGetVideoHeight(): Int
    @JvmStatic external fun nativeCopyVideoRgb565(directByteBuffer: ByteBuffer): Boolean
    @JvmStatic external fun nativeDrainAudio(dstArray: ShortArray): Int
    @JvmStatic external fun nativeGetSampleRate(): Int
    @JvmStatic external fun nativeGetFps(): Double
    @JvmStatic external fun nativeReset()
    @JvmStatic external fun nativeSerialize(): ByteArray?
    @JvmStatic external fun nativeUnserialize(data: ByteArray): Boolean
    @JvmStatic external fun nativeUnload()
}
