package io.github.tomcerto

import java.nio.ByteBuffer

/** Ponte para pitch_jni.cpp. */
internal object NativePitch {
    init {
        System.loadLibrary("pitch")
    }

    external fun create(sampleRate: Int, channels: Int): Long
    external fun destroy(handle: Long)
    external fun latency(handle: Long): Int
    external fun setSemitones(handle: Long, semitones: Float)
    external fun process(handle: Long, input: ByteBuffer?, inputOffset: Int, output: ByteBuffer, frames: Int)
}
