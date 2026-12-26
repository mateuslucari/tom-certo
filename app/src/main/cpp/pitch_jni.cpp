// SPDX-License-Identifier: GPL-3.0-or-later
#include <jni.h>

#include "pitch_engine.h"

static PitchEngine *engine(jlong handle) { return reinterpret_cast<PitchEngine *>(handle); }

extern "C" {

JNIEXPORT jlong JNICALL
Java_io_github_tomcerto_NativePitch_create(JNIEnv *, jobject, jint sampleRate, jint channels) {
    return reinterpret_cast<jlong>(new PitchEngine(sampleRate, channels));
}

JNIEXPORT void JNICALL
Java_io_github_tomcerto_NativePitch_destroy(JNIEnv *, jobject, jlong handle) {
    delete engine(handle);
}

JNIEXPORT jint JNICALL
Java_io_github_tomcerto_NativePitch_latency(JNIEnv *, jobject, jlong handle) {
    return engine(handle)->latency();
}

JNIEXPORT void JNICALL
Java_io_github_tomcerto_NativePitch_setSemitones(JNIEnv *, jobject, jlong handle, jfloat semitones) {
    engine(handle)->setSemitones(semitones);
}

// input pode ser null (silêncio). Os buffers precisam ser diretos.
JNIEXPORT void JNICALL
Java_io_github_tomcerto_NativePitch_process(JNIEnv *env, jobject, jlong handle, jobject input,
                                            jint inputOffset, jobject output, jint frames) {
    const int16_t *in = nullptr;
    if (input != nullptr) {
        auto *base = static_cast<const uint8_t *>(env->GetDirectBufferAddress(input));
        if (base == nullptr) return;
        in = reinterpret_cast<const int16_t *>(base + inputOffset);
    }
    auto *out = static_cast<int16_t *>(env->GetDirectBufferAddress(output));
    if (out == nullptr) return;
    engine(handle)->process(in, out, frames);
}

}
