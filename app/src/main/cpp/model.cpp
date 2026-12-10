#include <jni.h>
#include <android/log.h>
#include "llama.h"
#include <algorithm>
#include <array>
#include <cmath>
#include <chrono>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

static std::mutex lock;
static std::once_flag initialized;
using Clock = std::chrono::steady_clock;
struct InferenceBudget { Clock::time_point deadline; };
static bool deadline_exceeded(void *data) {
    return Clock::now() >= static_cast<InferenceBudget *>(data)->deadline;
}
static bool load_progress(float, void *data) { return !deadline_exceeded(data); }

static std::string read_bytes(JNIEnv *env, jbyteArray arr) {
    if (!arr) return {};
    jsize n = env->GetArrayLength(arr);
    if (n <= 0 || n > 16384) return {};
    std::string value(n, '\0');
    env->GetByteArrayRegion(arr, 0, n, reinterpret_cast<jbyte *>(value.data()));
    return value;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_ru_health360_app_ai_NativeModel_generate(JNIEnv *env, jobject, jbyteArray path, jbyteArray prompt, jboolean diagnostic) {
    auto bytes = [env](const std::string &value) -> jbyteArray {
        auto result = env->NewByteArray(value.size());
        if (result && !value.empty()) env->SetByteArrayRegion(result, 0, value.size(), reinterpret_cast<const jbyte *>(value.data()));
        return result;
    };
    auto stage_log = [&](const char *stage) {
        if (diagnostic) __android_log_print(ANDROID_LOG_INFO, "MzModelFixture", "%s", stage);
    };
    auto fail = [&](const char *stage) -> jbyteArray {
        stage_log(stage);
        return diagnostic ? bytes(stage) : nullptr;
    };
    std::unique_lock<std::mutex> guard(lock, std::try_to_lock);
    if (!guard.owns_lock()) return fail("model busy");
    InferenceBudget budget{Clock::now() + std::chrono::seconds(45)};
    try {
        const auto model_path = read_bytes(env, path);
        const auto text = read_bytes(env, prompt);
        if (model_path.empty() || text.empty()) return fail("invalid input");
        stage_log("backend init");
        std::call_once(initialized, [] { llama_backend_init(); });
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.progress_callback = load_progress;
        mp.progress_callback_user_data = &budget;
        stage_log("model load start");
        std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
            llama_model_load_from_file(model_path.c_str(), mp), llama_model_free);
        if (!model) return fail(deadline_exceeded(&budget) ? "model load timed out" : "model load failed");
        if (deadline_exceeded(&budget)) return fail("model load timed out");
        stage_log("model load complete");
        const auto *vocab = llama_model_get_vocab(model.get());
        int count = -llama_tokenize(vocab, text.data(), text.size(), nullptr, 0, true, true);
        if (count <= 0 || count > 900) return fail("prompt token count invalid");
        std::vector<llama_token> tokens(count);
        if (llama_tokenize(vocab, text.data(), text.size(), tokens.data(), count, true, true) != count) return fail("prompt tokenization failed");
        auto cp = llama_context_default_params();
        cp.n_ctx = 1024;
        cp.n_batch = 1024;
        cp.n_threads = 2;
        cp.n_threads_batch = 2;
        cp.abort_callback = deadline_exceeded;
        cp.abort_callback_data = &budget;
        stage_log("context init start");
        std::unique_ptr<llama_context, decltype(&llama_free)> ctx(llama_init_from_model(model.get(), cp), llama_free);
        if (!ctx) return fail("context failed");
        if (deadline_exceeded(&budget)) return fail("context timed out");
        stage_log("context init complete");
        auto batch = llama_batch_get_one(tokens.data(), count);
        stage_log("decode start");
        if (llama_decode(ctx.get(), batch) != 0) return fail(deadline_exceeded(&budget) ? "decode timed out" : "decode failed");
        if (deadline_exceeded(&budget)) return fail("decode timed out");
        stage_log("decode complete");
        const float * logits = llama_get_logits_ith(ctx.get(), -1);
        if (!logits) return fail("logits unavailable");
        // Score only single-token labels. Never decode arbitrary model-generated text.
        std::array<float, 8> scores{};
        for (int label = 0; label < 8; ++label) {
            const char ch = static_cast<char>('0' + label);
            llama_token id;
            if (llama_tokenize(vocab, &ch, 1, &id, 1, false, false) != 1) return fail("label tokenization failed");
            scores[label] = logits[id];
            if (!std::isfinite(scores[label])) return fail("nonfinite logit");
        }
        int best = 0;
        for (int i = 1; i < 8; ++i) if (scores[i] > scores[best]) best = i;
        float runner_up = -INFINITY;
        for (int i = 0; i < 8; ++i) if (i != best) runner_up = std::max(runner_up, scores[i]);
        // Abstain on ties or weak relative confidence; 0 means no matching diary category.
        const std::string output(1, static_cast<char>('0' + (scores[best] - runner_up >= 0.5f ? best : 0)));
        if (diagnostic) {
            std::string report = "tokens=" + std::to_string(count) + "; best=" + std::to_string(best) +
                "; margin=" + std::to_string(scores[best] - runner_up) + "; accepted=" + output + "; logits=";
            for (float score : scores) report += std::to_string(score) + ",";
            return bytes(report);
        }
        return bytes(output);
    } catch (...) { return fail("native exception"); }
}
