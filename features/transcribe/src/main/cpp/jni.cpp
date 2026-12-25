#include "engine.h"
#include "ggml-backend.h"
#include <algorithm>
#include <dlfcn.h>
#include <fcntl.h>
#include <jni.h>
#include <mutex>
#include <unistd.h>

static hed::Engine *engine = nullptr;
static std::atomic<bool> stopped{false};
static std::mutex busy;

/** The library built for the newest processor this phone can run. They stay inside the APK, so the folder cannot be searched. */
static bool loadBest(const std::string &names) {
    std::string best;
    int top = 0;
    size_t at = 0;
    while (at < names.size()) {
        const size_t end = std::min(names.find(' ', at), names.size());
        const std::string name = names.substr(at, end - at);
        at = end + 1;
        void *lib = dlopen(name.c_str(), RTLD_NOW | RTLD_LOCAL);
        if (!lib) continue;
        auto score = (int (*)()) dlsym(lib, "ggml_backend_score");
        const int s = score ? score() : 0;
        if (s > top) { top = s; best = name; }
        dlclose(lib);
    }
    return top > 0 && ggml_backend_load(best.c_str());
}

static std::string text(JNIEnv *env, jstring s) {
    const char *c = env->GetStringUTFChars(s, nullptr);
    std::string out = c;
    env->ReleaseStringUTFChars(s, c);
    return out;
}

static std::vector<float> samples(JNIEnv *env, jstring path, int from, int to) {
    std::vector<short> raw(std::max(0, to - from));
    const int fd = open(text(env, path).c_str(), O_RDONLY | O_CLOEXEC);
    if (fd < 0) return {};
    size_t got = 0;
    const size_t want = raw.size() * 2;
    while (got < want) {
        const ssize_t n = pread64(fd, (char *) raw.data() + got, want - got, (off64_t) from * 2 + (off64_t) got);
        if (n <= 0) break;
        got += n;
    }
    close(fd);
    std::vector<float> out(got / 2);
    for (size_t i = 0; i < out.size(); i++) out[i] = raw[i] / 32768.0f;
    return out;
}

extern "C" JNIEXPORT jstring JNICALL
Java_app_hed_text_Native_load(JNIEnv *env, jclass, jstring model, jstring vad, jint threads, jstring libraries) {
    std::lock_guard<std::mutex> lock(busy);
    if (engine) return env->NewStringUTF("");
    if (ggml_backend_reg_count() == 0 && !loadBest(text(env, libraries))) return env->NewStringUTF("processor");
    auto *e = new hed::Engine();
    const std::string bad = e->load(text(env, model).c_str(), text(env, vad).c_str(), threads);
    if (bad.empty()) engine = e; else delete e;
    return env->NewStringUTF(bad.c_str());
}

extern "C" JNIEXPORT jintArray JNICALL
Java_app_hed_text_Native_plan(JNIEnv *env, jclass, jstring pcm, jint from) {
    std::lock_guard<std::mutex> lock(busy);
    const int window = 5 * 60 * hed::RATE;
    const std::vector<float> s = samples(env, pcm, from, from + window);
    std::vector<hed::Span> speech, pieces;
    int next = from + (int) s.size();
    if (engine && !s.empty()) {
        speech = engine->speech(s.data(), (int) s.size());
        pieces = hed::Engine::pieces(speech, s.data(), (int) s.size());
        // The last piece may go on after the window, so the next look begins with it.
        if ((int) s.size() == window && !pieces.empty() && pieces.back().to > window - 4 * hed::RATE) {
            const int cut = pieces.back().from;
            pieces.pop_back();
            while (!speech.empty() && speech.back().from >= cut) speech.pop_back();
            next = from + cut;
        }
    }
    std::vector<jint> out{next, (jint) speech.size()};
    for (auto &x : speech) { out.push_back(from + x.from); out.push_back(from + x.to); }
    for (auto &x : pieces) { out.push_back(from + x.from); out.push_back(from + x.to); }
    jintArray a = env->NewIntArray((jsize) out.size());
    env->SetIntArrayRegion(a, 0, (jsize) out.size(), out.data());
    return a;
}

/** The words as bytes, one in a line. [times] gets from and to, [sure] how sure. */
extern "C" JNIEXPORT jobjectArray JNICALL
Java_app_hed_text_Native_words(JNIEnv *env, jclass, jstring pcm, jint from, jint to, jstring hint) {
    std::lock_guard<std::mutex> lock(busy);
    if (!engine) return nullptr;
    const std::vector<float> s = samples(env, pcm, from, to);
    // A piece that cannot be read would be heard as silence, and its words would be lost with no sign.
    if ((int) s.size() < to - from) return nullptr;
    std::vector<hed::Word> words;
    if (!engine->words(s.data(), (int) s.size(), text(env, hint), stopped, words)) return nullptr;
    std::string all;
    std::vector<jint> times;
    std::vector<jfloat> sure;
    const int at = from / (hed::RATE / 1000);
    for (auto &w : words) {
        for (char c : w.text) if (c != '\n') all += c;
        all += '\n';
        times.push_back(at + w.from);
        times.push_back(at + w.to);
        sure.push_back(w.sure);
    }
    jobjectArray out = env->NewObjectArray(3, env->FindClass("java/lang/Object"), nullptr);
    jbyteArray b = env->NewByteArray((jsize) all.size());
    env->SetByteArrayRegion(b, 0, (jsize) all.size(), (const jbyte *) all.data());
    jintArray t = env->NewIntArray((jsize) times.size());
    env->SetIntArrayRegion(t, 0, (jsize) times.size(), times.data());
    jfloatArray f = env->NewFloatArray((jsize) sure.size());
    env->SetFloatArrayRegion(f, 0, (jsize) sure.size(), sure.data());
    env->SetObjectArrayElement(out, 0, b);
    env->SetObjectArrayElement(out, 1, t);
    env->SetObjectArrayElement(out, 2, f);
    return out;
}

extern "C" JNIEXPORT void JNICALL
Java_app_hed_text_Native_stop(JNIEnv *, jclass, jboolean on) { stopped = on; }
