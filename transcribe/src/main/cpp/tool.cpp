// The engine on a computer, for measuring: tool <model> <vad> <threads> <pcm s16le 16k mono> [hint]
// Prints one line per word: from, to (ms), how sure, text. The last line on stderr is the time it took.
#include "engine.h"
#include "ggml-backend.h"
#include "ggml.h"
#include <cstdio>
#include <cstdlib>
#include <fstream>
#include <iterator>

int main(int argc, char **argv) {
    if (argc < 5) return 2;
    ggml_time_init();
    std::ifstream f(argv[4], std::ios::binary);
    std::vector<char> raw((std::istreambuf_iterator<char>(f)), {});
    std::vector<float> pcm(raw.size() / 2);
    for (size_t i = 0; i < pcm.size(); i++) pcm[i] = ((const short *) raw.data())[i] / 32768.0f;
    std::string hint;
    if (argc > 5) { std::ifstream h(argv[5], std::ios::binary); hint.assign((std::istreambuf_iterator<char>(h)), {}); }
    hed::Engine e;
    const std::string bad = e.load(argv[1], argv[2], atoi(argv[3]));
    if (!bad.empty()) { fprintf(stderr, "failed: %s\n", bad.c_str()); return 1; }
    const int64_t t0 = ggml_time_ms();
    const auto speech = e.speech(pcm.data(), (int) pcm.size());
    const auto pieces = hed::Engine::pieces(speech, pcm.data(), (int) pcm.size());
    const int64_t t1 = ggml_time_ms();
    std::atomic<bool> stop{false};
    for (const auto &p : pieces) {
        std::vector<hed::Word> words;
        if (!e.words(pcm.data() + p.from, p.to - p.from, hint, stop, words)) return 1;
        const int at = p.from / 16;
        for (const auto &w : words) printf("%d\t%d\t%.3f\t%s\n", at + w.from, at + w.to, w.sure, w.text.c_str());
    }
    fprintf(stderr, "audio %.1f s, speech %lld ms, words %lld ms, pieces %zu\n", pcm.size() / 16000.0, (long long) (t1 - t0), (long long) (ggml_time_ms() - t1), pieces.size());
}
