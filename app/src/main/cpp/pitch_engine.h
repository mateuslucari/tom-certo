// SPDX-License-Identifier: GPL-3.0-or-later
// Mudança de tom sobre PCM 16 bits intercalado. Sem dependência do Android, para ser testável no host.
#pragma once

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <vector>

#include "signalsmith-stretch.h"

class PitchEngine {
public:
    PitchEngine(int sampleRate, int channels) : channels_(channels), in_(channels), out_(channels) {
        stretch_.presetDefault(channels, static_cast<float>(sampleRate));
    }

    // Pode ser chamado de outra thread enquanto o áudio toca.
    void setSemitones(float semitones) { semitones_.store(semitones, std::memory_order_relaxed); }

    // Atraso, em frames, entre a entrada e a saída.
    int latency() const { return stretch_.inputLatency() + stretch_.outputLatency(); }

    void reset() { stretch_.reset(); }

    // Gera exatamente `frames` frames. Entrada nula equivale a silêncio (usado para esvaziar o final).
    void process(const int16_t *input, int16_t *output, int frames) {
        if (frames <= 0) return;
        for (int c = 0; c < channels_; ++c) {
            in_[c].assign(frames, 0.0f);
            out_[c].assign(frames, 0.0f);
            if (input == nullptr) continue;
            for (int i = 0; i < frames; ++i) in_[c][i] = input[i * channels_ + c] / 32768.0f;
        }
        stretch_.setTransposeSemitones(semitones_.load(std::memory_order_relaxed));
        stretch_.process(in_, frames, out_, frames);
        for (int c = 0; c < channels_; ++c) {
            for (int i = 0; i < frames; ++i) {
                long v = std::lround(softLimit(out_[c][i]) * 32768.0f);
                output[i * channels_ + c] = static_cast<int16_t>(std::clamp(v, -32768L, 32767L));
            }
        }
    }

private:
    // Picos podem crescer após a transposição; comprime só o topo para evitar estalos.
    static float softLimit(float x) {
        constexpr float knee = 0.95f;
        const float a = std::fabs(x);
        if (a <= knee) return x;
        const float y = knee + (1.0f - knee) * std::tanh((a - knee) / (1.0f - knee));
        return std::copysign(y, x);
    }

    const int channels_;
    std::atomic<float> semitones_{0.0f};
    signalsmith::stretch::SignalsmithStretch<float> stretch_;
    std::vector<std::vector<float>> in_, out_;
};
