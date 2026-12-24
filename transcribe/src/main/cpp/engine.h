#pragma once
#include <atomic>
#include <functional>
#include <string>
#include <vector>

struct whisper_context;
struct whisper_vad_context;

namespace hed {

constexpr int RATE = 16000;

struct Span { int from, to; }; // samples

struct Word {
    std::string text;
    int from, to; // milliseconds from the start of the piece
    float sure;   // 0 to 1
};

/** Finds speech, and turns one piece of up to half a minute into words. Knows nothing about files, recordings or Android. */
class Engine {
public:
    ~Engine();
    /** Both files. Returns an empty string, or what went wrong. */
    std::string load(const char *model, const char *vad, int threads);
    /** Where somebody speaks. */
    std::vector<Span> speech(const float *pcm, int n);
    /** Pieces of at most 28 seconds that begin and end between words. */
    static std::vector<Span> pieces(const std::vector<Span> &speech, const float *pcm, int n);
    /** [hint] is a list of names and terms. False when it was stopped or failed. */
    bool words(const float *pcm, int n, const std::string &hint, const std::atomic<bool> &stop, std::vector<Word> &out);

private:
    /** The same in two parts, cut where it is quietest. */
    bool halves(const float *pcm, int n, const std::string &hint, const std::atomic<bool> &stop, std::vector<Word> &out);
    whisper_context *ctx = nullptr;
    whisper_vad_context *vad = nullptr;
    int threads = 4;
};

}
