#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <atomic>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <unistd.h>
#include <vector>

#if HAS_LLAMA_ENGINE
#include "llama.h"
#endif

#define LOG_TAG "Arq0nQwen"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {
#if HAS_LLAMA_ENGINE
std::mutex g_mutex;
llama_model* g_model = nullptr;
llama_context* g_ctx = nullptr;
const llama_vocab* g_vocab = nullptr;
llama_batch_ext* g_batch = nullptr;
std::vector<llama_token> g_last_tokens;
std::string g_loaded_path;
int g_loaded_ctx_size = 0;
bool g_backend_initialized = false;
constexpr int BATCH_CHUNK = 256;

void free_context_locked() {
    if (g_batch) {
        llama_batch_ext_free(g_batch);
        g_batch = nullptr;
    }
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    g_last_tokens.clear();
    g_loaded_ctx_size = 0;
}

void free_all_locked() {
    free_context_locked();
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_vocab = nullptr;
    g_loaded_path.clear();
}

int pick_threads(int requested) {
    if (requested > 0) return std::max(1, std::min(8, requested));
    long cores = sysconf(_SC_NPROCESSORS_ONLN);
    if (cores >= 8) return 4; // typical ARM64 big.LITTLE: stay on performance cluster
    if (cores >= 6) return 3;
    return std::max(2, static_cast<int>(cores) - 1);
}

std::vector<llama_token> tokenize_text(const llama_vocab* vocab, const std::string& text) {
    if (text.empty()) return {};
    int32_t cap = static_cast<int32_t>(text.size()) + 16;
    std::vector<llama_token> tokens(cap);
    int32_t n = llama_tokenize(
        vocab,
        text.c_str(),
        static_cast<int32_t>(text.size()),
        tokens.data(),
        cap,
        false, // Qwen3 add_bos_token = false
        true   // parse <|im_start|>, <|im_end|>, <think>, </think>
    );
    if (n < 0) {
        cap = -n + 8;
        tokens.resize(cap);
        n = llama_tokenize(
            vocab,
            text.c_str(),
            static_cast<int32_t>(text.size()),
            tokens.data(),
            cap,
            false,
            true
        );
    }
    if (n <= 0) return {};
    tokens.resize(static_cast<size_t>(n));
    return tokens;
}

std::string token_to_piece(const llama_vocab* vocab, llama_token token) {
    std::string out(64, '\0');
    int32_t n = llama_token_to_piece(vocab, token, out.data(), static_cast<int32_t>(out.size()), 0, false);
    if (n < 0) {
        out.resize(static_cast<size_t>(-n));
        n = llama_token_to_piece(vocab, token, out.data(), static_cast<int32_t>(out.size()), 0, false);
    }
    if (n <= 0) return {};
    out.resize(static_cast<size_t>(n));
    return out;
}

bool decode_tokens(llama_context* ctx, llama_batch_ext* batch, const std::vector<llama_token>& tokens, llama_pos start_pos) {
    const int total = static_cast<int>(tokens.size());
    for (int i = 0; i < total; i += BATCH_CHUNK) {
        const int chunk = std::min(BATCH_CHUNK, total - i);
        llama_batch_ext_clear(batch);
        for (int j = 0; j < chunk; ++j) {
            const int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i + j]);
            if (idx < 0) {
                LOGE("llama_batch_ext_add_token failed: %d", idx);
                return false;
            }
            const llama_pos pos = start_pos + i + j;
            llama_batch_ext_set_pos(batch, idx, &pos);
            const bool want_logit = (i + j == total - 1);
            llama_batch_ext_set_output_logits(batch, idx, want_logit);
        }
        const int32_t rc = llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (rc != 0) {
            LOGE("llama_process failed: %d", rc);
            return false;
        }
    }
    return true;
}

void android_llama_log(enum ggml_log_level level, const char* text, void*) {
    if (level >= GGML_LOG_LEVEL_ERROR) {
        __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "%s", text);
    }
}

// Truncate trailing incomplete UTF-8 byte sequence and drop raw NULs for JNI NewStringUTF safety.
std::string sanitize_utf8(const std::string& input) {
    std::string clean;
    clean.reserve(input.size());
    const size_t len = input.size();
    size_t i = 0;
    while (i < len) {
        const unsigned char c = static_cast<unsigned char>(input[i]);
        if (c == 0) {
            i++;
            continue;
        }
        if ((c & 0x80) == 0x00) {
            clean.push_back(static_cast<char>(c));
            i += 1;
        } else if ((c & 0xE0) == 0xC0 && i + 1 < len) {
            clean.append(input, i, 2);
            i += 2;
        } else if ((c & 0xF0) == 0xE0 && i + 2 < len) {
            clean.append(input, i, 3);
            i += 3;
        } else if ((c & 0xF8) == 0xF0 && i + 3 < len) {
            // Skip 4-byte supplementary code points (emoji) as JNI NewStringUTF uses Modified UTF-8.
            i += 4;
        } else {
            break;
        }
    }
    return clean;
}
#endif
} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_freefall_android_service_QwenChatEngine_nativeHasEngine(JNIEnv*, jobject) {
#if HAS_LLAMA_ENGINE
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jstring JNICALL
Java_com_freefall_android_service_QwenChatEngine_nativeLoad(
        JNIEnv* env,
        jobject,
        jstring modelPath,
        jint contextSize,
        jint threads) {
#if HAS_LLAMA_ENGINE
    std::lock_guard<std::mutex> lock(g_mutex);
    const char* cPath = env->GetStringUTFChars(modelPath, nullptr);
    std::string path(cPath ? cPath : "");
    if (cPath) env->ReleaseStringUTFChars(modelPath, cPath);

    const int n_ctx = std::max(512, std::min(8192, static_cast<int>(contextSize)));
    const int n_threads = pick_threads(static_cast<int>(threads));

    if (g_model && g_ctx && g_loaded_path == path && g_loaded_ctx_size == n_ctx) {
        llama_set_n_threads(g_ctx, n_threads, n_threads);
        return env->NewStringUTF("OK");
    }

    if (!g_backend_initialized) {
        llama_log_set(android_llama_log, nullptr);
        llama_backend_init();
        g_backend_initialized = true;
    }

    if (!g_model || g_loaded_path != path) {
        free_all_locked();
        llama_model_params mparams = llama_model_default_params();
        mparams.use_mmap = true;
        g_model = llama_model_load_from_file(path.c_str(), mparams);
        if (!g_model) {
            return env->NewStringUTF("ERROR: Failed to load Qwen3 GGUF model");
        }
        g_vocab = llama_model_get_vocab(g_model);
        g_loaded_path = path;
    } else {
        free_context_locked();
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(n_ctx);
    cparams.n_batch = BATCH_CHUNK;
    cparams.n_ubatch = BATCH_CHUNK;
    cparams.n_threads = n_threads;
    cparams.n_threads_batch = std::min(6, std::max(n_threads, static_cast<int>(sysconf(_SC_NPROCESSORS_ONLN)) - 2));

    g_ctx = llama_init_from_model(g_model, cparams);
    if (!g_ctx) {
        free_all_locked();
        return env->NewStringUTF("ERROR: Failed to create Qwen3 context");
    }
    g_batch = llama_batch_ext_init(g_ctx);
    if (!g_batch) {
        free_all_locked();
        return env->NewStringUTF("ERROR: Failed to allocate batch");
    }
    g_loaded_ctx_size = n_ctx;
    LOGI("Qwen3-0.6B loaded (%s, n_ctx=%d, threads=%d)", path.c_str(), n_ctx, n_threads);
    return env->NewStringUTF("OK");
#else
    return env->NewStringUTF("ERROR: Native llama.cpp engine not bundled in this build");
#endif
}

JNIEXPORT jstring JNICALL
Java_com_freefall_android_service_QwenChatEngine_nativeGenerate(
        JNIEnv* env,
        jobject,
        jstring prompt,
        jint maxNewTokens,
        jfloat temperature) {
#if HAS_LLAMA_ENGINE
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_ctx || !g_vocab || !g_batch) {
        return env->NewStringUTF("ERROR: Qwen3 not loaded");
    }

    const char* cPrompt = env->GetStringUTFChars(prompt, nullptr);
    std::string text(cPrompt ? cPrompt : "");
    if (cPrompt) env->ReleaseStringUTFChars(prompt, cPrompt);

    auto tokens = tokenize_text(g_vocab, text);
    if (tokens.empty()) {
        return env->NewStringUTF("ERROR: Empty tokenized prompt");
    }

    const int n_ctx = g_loaded_ctx_size;
    const int max_prompt_tokens = std::max(64, n_ctx - static_cast<int>(maxNewTokens) - 8);
    if (static_cast<int>(tokens.size()) > max_prompt_tokens) {
        // Keep the tail so the latest user turn is preserved.
        tokens.erase(tokens.begin(), tokens.begin() + (tokens.size() - max_prompt_tokens));
    }

    // KV-cache prefix reuse: skip re-decoding unchanged system prompt & earlier chat turns.
    size_t lcp = 0;
    const size_t max_lcp = std::min(g_last_tokens.size(), tokens.size());
    while (lcp < max_lcp && g_last_tokens[lcp] == tokens[lcp]) {
        lcp++;
    }
    // Always evaluate at least the final token so logits are fresh for sampling.
    if (lcp >= tokens.size()) {
        lcp = tokens.size() - 1;
    }

    llama_memory_t mem = llama_get_memory(g_ctx);
    if (lcp == 0 || !llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(lcp), -1)) {
        llama_memory_clear(mem, false);
        lcp = 0;
    }

    std::vector<llama_token> tail(tokens.begin() + static_cast<std::ptrdiff_t>(lcp), tokens.end());
    if (!decode_tokens(g_ctx, g_batch, tail, static_cast<llama_pos>(lcp))) {
        g_last_tokens.clear();
        return env->NewStringUTF("ERROR: Prompt decode failed");
    }
    g_last_tokens = tokens;

    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    llama_sampler* smpl = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(20));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.8f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(std::max(0.05f, std::min(1.5f, static_cast<float>(temperature)))));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(1337u));

    std::string result;
    llama_pos pos = static_cast<llama_pos>(tokens.size());
    const int limit = std::max(1, std::min(static_cast<int>(maxNewTokens), n_ctx - static_cast<int>(pos) - 2));

    for (int step = 0; step < limit; ++step) {
        const llama_token id = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(g_vocab, id)) {
            break;
        }
        std::string piece = token_to_piece(g_vocab, id);
        if (piece == "<|im_end|>" || piece == "<|endoftext|>") {
            break;
        }
        result += piece;
        g_last_tokens.push_back(id);

        llama_batch_ext_clear(g_batch);
        const int32_t idx = llama_batch_ext_add_token(g_batch, 0, id);
        if (idx < 0) break;
        llama_batch_ext_set_pos(g_batch, idx, &pos);
        llama_batch_ext_set_output_logits(g_batch, idx, true);
        if (llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, g_batch) != 0) {
            g_last_tokens.clear();
            break;
        }
        pos++;
    }

    llama_sampler_free(smpl);
    const std::string safe = sanitize_utf8(result);
    return env->NewStringUTF(safe.c_str());
#else
    return env->NewStringUTF("ERROR: Native llama.cpp engine not bundled in this build");
#endif
}

JNIEXPORT void JNICALL
Java_com_freefall_android_service_QwenChatEngine_nativeUnload(JNIEnv*, jobject) {
#if HAS_LLAMA_ENGINE
    std::lock_guard<std::mutex> lock(g_mutex);
    free_all_locked();
#endif
}

} // extern "C"
