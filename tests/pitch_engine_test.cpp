// Teste no host:  g++ -O2 -std=c++17 -Iapp/src/main/cpp -Iapp/src/main/cpp/vendor tests/pitch_engine_test.cpp -o /tmp/t && /tmp/t
#include <cstdio>
#include <cstdlib>
#include <vector>

#include "pitch_engine.h"

static const double PI = 3.14159265358979323846;

// Reproduz o que o PitchAudioProcessor faz: descarta o atraso inicial e esvazia o final.
static std::vector<int16_t> run(const std::vector<int16_t> &input, int rate, int ch, float semitones, int chunk) {
    PitchEngine engine(rate, ch);
    engine.setSemitones(semitones);
    std::vector<int16_t> result, buffer;
    int discard = engine.latency();
    const int total = static_cast<int>(input.size()) / ch;
    auto push = [&](const int16_t *data, int frames) {
        buffer.resize(static_cast<size_t>(frames) * ch);
        engine.process(data, buffer.data(), frames);
        const int skip = std::min(discard, frames);
        discard -= skip;
        result.insert(result.end(), buffer.begin() + skip * ch, buffer.end());
    };
    for (int pos = 0; pos < total; pos += chunk) push(input.data() + pos * ch, std::min(chunk, total - pos));
    push(nullptr, engine.latency());
    return result;
}

// Frequência por cruzamentos de zero no canal 0, no miolo do sinal.
static double frequency(const std::vector<int16_t> &x, int rate, int ch) {
    int frames = static_cast<int>(x.size()) / ch, from = frames / 4, to = 3 * frames / 4;
    double first = -1, last = -1;
    int count = 0;
    for (int i = from + 1; i < to; ++i) {
        double a = x[(i - 1) * ch], b = x[i * ch];
        if (a < 0 && b >= 0) {
            double t = i - 1 + a / (a - b);
            if (first < 0) first = t; else ++count;
            last = t;
        }
    }
    return count * rate / (last - first);
}

static int failures = 0;
static void check(bool ok, const char *what) {
    std::printf("%s %s\n", ok ? "ok  " : "FALHA", what);
    if (!ok) ++failures;
}

int main() {
    const int ch = 2;
    for (int rate : {44100, 48000}) {
        const int frames = rate * 3;
        std::vector<int16_t> tone(static_cast<size_t>(frames) * ch);
        for (int i = 0; i < frames; ++i)
            for (int c = 0; c < ch; ++c) tone[i * ch + c] = static_cast<int16_t>(12000 * std::sin(2 * PI * 440 * i / rate));

        for (int st : {-12, -4, -2, 0, 2, 4, 12}) {
            auto out = run(tone, rate, ch, static_cast<float>(st), 1024);
            double expected = 440 * std::pow(2.0, st / 12.0), got = frequency(out, rate, ch);
            double cents = 1200 * std::log2(got / expected);
            std::printf("     %d Hz %+3d st: %.2f Hz (esperado %.2f, erro %.1f cents)\n", rate, st, got, expected, cents);
            check(out.size() == tone.size(), "duracao preservada");
            check(std::fabs(cents) < 10, "tom correto");
        }

        // Sincronia: um trecho que começa em 1,0 s deve continuar começando em 1,0 s.
        std::vector<int16_t> burst(tone.size(), 0);
        for (int i = rate; i < 2 * rate; ++i)
            for (int c = 0; c < ch; ++c) burst[i * ch + c] = tone[i * ch + c];
        for (int st : {-4, 0, 4}) {
            for (int chunk : {512, 4096}) {
                auto out = run(burst, rate, ch, static_cast<float>(st), chunk);
                // Centro de energia do trecho: deve ficar em 1,5 s.
                double sum = 0, weighted = 0;
                for (size_t i = 0; i < out.size() / ch; ++i) {
                    double e = static_cast<double>(out[i * ch]) * out[i * ch];
                    sum += e;
                    weighted += e * static_cast<double>(i);
                }
                double offsetMs = (weighted / sum / rate - 1.5) * 1000;
                std::printf("     %d Hz %+d st bloco %d: desvio %.1f ms\n", rate, st, chunk, offsetMs);
                check(std::fabs(offsetMs) < 30, "audio alinhado com o original");
            }
        }
    }
    return failures == 0 ? 0 : EXIT_FAILURE;
}
