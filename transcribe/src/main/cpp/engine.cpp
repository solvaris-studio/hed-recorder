#include "engine.h"
#include "whisper.h"
#include <algorithm>
#include <cmath>

namespace hed {

Engine::~Engine() {
    if (ctx) whisper_free(ctx);
    if (vad) whisper_vad_free(vad);
}

std::string Engine::load(const char *model, const char *vadModel, int n) {
    threads = n;
    whisper_log_set([](ggml_log_level, const char *, void *) {}, nullptr); // it would print what was said
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    cp.flash_attn = false; // the times of words are read from the attention, and flash attention does not keep it
    cp.dtw_token_timestamps = true;
    cp.dtw_aheads_preset = WHISPER_AHEADS_LARGE_V3_TURBO;
    ctx = whisper_init_from_file_with_params(model, cp);
    if (!ctx) return "model";
    if (whisper_model_n_text_layer(ctx) != 4) return "kind"; // the place of the times is known only for this family
    whisper_vad_context_params vp = whisper_vad_default_context_params();
    vp.n_threads = 1;
    vad = whisper_vad_init_from_file_with_params(vadModel, vp);
    return vad ? "" : "vad";
}

std::vector<Span> Engine::speech(const float *pcm, int n) {
    std::vector<Span> out;
    whisper_vad_params p = whisper_vad_default_params();
    p.min_silence_duration_ms = 200;
    p.speech_pad_ms = 120;
    whisper_vad_segments *s = whisper_vad_segments_from_samples(vad, p, pcm, n);
    if (!s) return out;
    for (int i = 0; i < whisper_vad_segments_n_segments(s); i++) {
        const int from = std::max(0, (int) (whisper_vad_segments_get_segment_t0(s, i) * (RATE / 100)));
        const int to = std::min(n, (int) (whisper_vad_segments_get_segment_t1(s, i) * (RATE / 100)));
        if (to > from) out.push_back({from, to});
    }
    whisper_vad_free_segments(s);
    return out;
}

/** The attention rests on a word a little after it began. Measured on speech whose times are known. */
static constexpr int LATE = 120;

/** The quietest tenth of a second between [from] and [to]. */
static int quietest(const float *pcm, int from, int to) {
    const int w = RATE / 10;
    int best = to;
    float least = INFINITY;
    for (int i = from; i + w <= to; i += w / 4) {
        float sum = 0;
        for (int k = i; k < i + w; k++) sum += pcm[k] * pcm[k];
        if (sum < least) { least = sum; best = i + w / 2; }
    }
    return best;
}

/** Whether the same one to eight words come four times in a row, five for a single word. */
static bool loops(const std::vector<Word> &w, size_t first) {
    for (size_t end = first + 4; end <= w.size(); end++)
        for (size_t n = 1; n <= 8; n++) {
            const size_t times = n == 1 ? 5 : 4;
            if (end - first < n * times) break;
            bool same = true;
            for (size_t i = end - n * (times - 1); same && i < end; i++) same = w[i].text == w[i - n].text;
            if (same) return true;
        }
    return false;
}

std::vector<Span> Engine::pieces(const std::vector<Span> &speech, const float *pcm, int n) {
    const int most = 28 * RATE;
    std::vector<Span> out;
    for (Span s : speech) {
        // Whoever reads a longer stretch understands it better, so neighbours share a piece, unless a long silence would come along.
        if (!out.empty() && s.to - out.back().from <= most && s.from - out.back().to < 4 * RATE) {
            out.back().to = s.to;
            continue;
        }
        while (s.to - s.from > most) {
            const int cut = quietest(pcm, s.from + most - 8 * RATE, s.from + most);
            out.push_back({s.from, cut});
            s.from = cut;
        }
        out.push_back(s);
    }
    return out;
}

bool Engine::words(const float *pcm, int n, const std::string &hint, const std::atomic<bool> &stop, std::vector<Word> &out) {
    whisper_full_params p = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    p.n_threads = threads;
    p.language = "he"; // set, because this model was trained that way. English words inside a sentence still come out in English
    p.no_context = true;
    p.no_timestamps = true; // one piece, one pass
    p.single_segment = true;
    p.print_progress = p.print_realtime = p.print_special = p.print_timestamps = false;
    p.initial_prompt = hint.empty() ? nullptr : hint.c_str();
    p.greedy.best_of = 1;
    p.temperature_inc = 0; // when it is not sure it would guess at random, up to words that do not exist, and keep the last guess
    // The model always looks at half a minute. Looking only at the piece and a little after it is up to six times faster
    // on a short message, with the same words and times. One step is 20 ms.
    p.audio_ctx = std::min(whisper_n_audio_ctx(ctx), n / (RATE / 50) + 128);
    p.abort_callback = [](void *s) { return ((const std::atomic<bool> *) s)->load(); };
    p.abort_callback_user_data = (void *) &stop;
    // Shorter than a second is refused, so the end is filled with silence.
    std::vector<float> padded;
    if (n < RATE * 5 / 4) {
        padded.assign(pcm, pcm + n);
        padded.resize(RATE * 5 / 4, 0.0f);
        pcm = padded.data();
    }
    if (whisper_full(ctx, p, pcm, std::max(n, RATE * 5 / 4)) != 0 || stop) return false;
    const int end = n / (RATE / 1000);
    const int eot = whisper_token_eot(ctx);
    // The model stops after 220 parts of words. Whoever speaks that fast is taken in two halves.
    int parts = 0;
    for (int s = 0; s < whisper_full_n_segments(ctx); s++) parts += whisper_full_n_tokens(ctx, s);
    if (parts >= 215 && n > 8 * RATE) return halves(pcm, n, hint, stop, out);
    const size_t before = out.size();
    float least = 1; // a word is as sure as its weakest part
    int count = 0;
    auto close = [&](int at) {
        if (out.empty()) return;
        Word &w = out.back();
        if (count) w.sure = least;
        w.to = std::max(w.from, at);
        least = 1;
        count = 0;
    };
    bool any = false;
    for (int s = 0; s < whisper_full_n_segments(ctx); s++) {
        if (whisper_full_get_segment_no_speech_prob(ctx, s) > 0.8f) continue;
        for (int i = 0; i < whisper_full_n_tokens(ctx, s); i++) {
            const whisper_token_data d = whisper_full_get_token_data(ctx, s, i);
            if (d.id >= eot) continue;
            const char *t = whisper_full_get_token_text(ctx, s, i);
            const int at = std::clamp((int) d.t_dtw * 10 - LATE, 0, end);
            if (*t == ' ' || !any) {
                if (any) close(at);
                while (*t == ' ') t++;
                out.push_back({"", at, at, 0});
                any = true;
            }
            out.back().text += t;
            least = std::min(least, d.p);
            count++;
        }
    }
    if (any) close(end);
    out.erase(std::remove_if(out.begin(), out.end(), [](const Word &w) { return w.text.empty(); }), out.end());
    if (!loops(out, before)) return true;
    // It lost its way. Without the names it may find it, and if not, then in shorter pieces. What still repeats is taken out by whoever called.
    std::vector<Word> again;
    if (!hint.empty()) {
        if (!words(pcm, n, "", stop, again)) return false;
    } else if (n > 12 * RATE) {
        if (!halves(pcm, n, hint, stop, again)) return false;
    } else return true;
    out.resize(before);
    out.insert(out.end(), again.begin(), again.end());
    return true;
}

bool Engine::halves(const float *pcm, int n, const std::string &hint, const std::atomic<bool> &stop, std::vector<Word> &out) {
    const int cut = quietest(pcm, n / 2 - 3 * RATE, n / 2 + 3 * RATE);
    std::vector<Word> second;
    if (!words(pcm, cut, hint, stop, out) || !words(pcm + cut, n - cut, hint, stop, second)) return false;
    for (Word &w : second) {
        w.from += cut / (RATE / 1000);
        w.to += cut / (RATE / 1000);
        out.push_back(w);
    }
    return true;
}

}
