#include <jni.h>
#include "llama.h"
#include <algorithm>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

static std::mutex lock;
static std::once_flag initialized;

static std::string read_bytes(JNIEnv *env, jbyteArray arr) {
    if (!arr) return {};
    jsize n = env->GetArrayLength(arr);
    if (n <= 0 || n > 16384) return {};
    std::string value(n, '\0');
    env->GetByteArrayRegion(arr, 0, n, reinterpret_cast<jbyte *>(value.data()));
    return value;
}

extern "C" JNIEXPORT jbyteArray JNICALL
Java_ru_health360_app_ai_NativeModel_generate(JNIEnv *env, jobject, jbyteArray path, jbyteArray prompt) {
    std::lock_guard<std::mutex> guard(lock);
    try {
        const auto model_path = read_bytes(env, path);
        const auto text = read_bytes(env, prompt);
        if (model_path.empty() || text.empty()) return nullptr;
        std::call_once(initialized, [] { llama_backend_init(); });
        auto mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        std::unique_ptr<llama_model, decltype(&llama_model_free)> model(
            llama_model_load_from_file(model_path.c_str(), mp), llama_model_free);
        if (!model) return nullptr;
        const auto *vocab = llama_model_get_vocab(model.get());
        int count = -llama_tokenize(vocab, text.data(), text.size(), nullptr, 0, true, true);
        if (count <= 0 || count > 900) return nullptr;
        std::vector<llama_token> tokens(count);
        if (llama_tokenize(vocab, text.data(), text.size(), tokens.data(), count, true, true) != count) return nullptr;
        auto cp = llama_context_default_params();
        cp.n_ctx = 1024;
        cp.n_batch = 1024;
        cp.n_threads = 2;
        cp.n_threads_batch = 2;
        std::unique_ptr<llama_context, decltype(&llama_free)> ctx(llama_init_from_model(model.get(), cp), llama_free);
        if (!ctx) return nullptr;
        std::unique_ptr<llama_sampler, decltype(&llama_sampler_free)> sampler(llama_sampler_init_greedy(), llama_sampler_free);
        if (!sampler) return nullptr;
        auto batch = llama_batch_get_one(tokens.data(), count);
        std::string output;
        llama_token next;
        for (int i = 0; i < 12; ++i) {
            if (llama_decode(ctx.get(), batch) != 0) return nullptr;
            next = llama_sampler_sample(sampler.get(), ctx.get(), -1);
            if (llama_vocab_is_eog(vocab, next)) break;
            char buf[256];
            int n = llama_token_to_piece(vocab, next, buf, sizeof(buf), 0, true);
            if (n < 0 || output.size() + n > 256) return nullptr;
            output.append(buf, n);
            batch = llama_batch_get_one(&next, 1);
        }
        jbyteArray result = env->NewByteArray(output.size());
        if (result && !output.empty()) env->SetByteArrayRegion(result, 0, output.size(), reinterpret_cast<const jbyte *>(output.data()));
        return result;
    } catch (...) { return nullptr; }
}
