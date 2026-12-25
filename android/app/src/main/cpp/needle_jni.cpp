#include <jni.h>
#include <android/log.h>
#include <cstdint>
#include <fstream>
#include <mutex>
#include <string>
#include <vector>

#if HAS_CACTUS_ENGINE
#include "cactus.h"
#endif

#define LOG_TAG "Arq0nNeedle"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

namespace {
std::mutex g_mutex;
bool g_loaded = false;
std::string g_loaded_path;
// Keep loaded weights alive for the entire lifetime of the process (cactus_load may retain pointer).
std::vector<unsigned char> g_model_buffer;

std::string json_escape(const std::string& input) {
    std::string out;
    out.reserve(input.size() + 8);
    for (char ch : input) {
        switch (ch) {
            case '\\': out += "\\\\"; break;
            case '"':  out += "\\\""; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:   out += ch; break;
        }
    }
    return out;
}
} // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_arq0n_android_service_Needle3Engine_nativeHasEngine(JNIEnv*, jobject) {
#if HAS_CACTUS_ENGINE
    return JNI_TRUE;
#else
    return JNI_FALSE;
#endif
}

JNIEXPORT jstring JNICALL
Java_com_arq0n_android_service_Needle3Engine_nativeLoad(
        JNIEnv* env,
        jobject,
        jstring modelPath,
        jint threads) {
#if HAS_CACTUS_ENGINE
    std::lock_guard<std::mutex> lock(g_mutex);
    const char* cPath = env->GetStringUTFChars(modelPath, nullptr);
    std::string path(cPath ? cPath : "");
    if (cPath) env->ReleaseStringUTFChars(modelPath, cPath);

    if (g_loaded && g_loaded_path == path) {
        cactus_set_threads(static_cast<int>(threads));
        return env->NewStringUTF("OK");
    }

    std::ifstream file(path, std::ios::binary | std::ios::ate);
    if (!file.is_open()) {
        return env->NewStringUTF("ERROR: Cannot open needle3.cact file");
    }
    const std::streamsize size = file.tellg();
    if (size <= 0) {
        return env->NewStringUTF("ERROR: needle3.cact file is empty");
    }
    file.seekg(0, std::ios::beg);
    std::vector<unsigned char> temp(static_cast<size_t>(size));
    if (!file.read(reinterpret_cast<char*>(temp.data()), size)) {
        return env->NewStringUTF("ERROR: Failed reading needle3.cact");
    }

    // Check Needle 3 magic (0x05E12A84 little-endian)
    if (temp.size() < 4) {
        return env->NewStringUTF("ERROR: Incomplete .cact file");
    }
    const uint32_t magic = static_cast<uint32_t>(temp[0]) |
                           (static_cast<uint32_t>(temp[1]) << 8) |
                           (static_cast<uint32_t>(temp[2]) << 16) |
                           (static_cast<uint32_t>(temp[3]) << 24);
    if (magic != 0x05E12A84u) {
        return env->NewStringUTF("ERROR: Invalid Needle 3 .cact header");
    }

    g_model_buffer.swap(temp);
    const int rc = cactus_load(g_model_buffer.data(), static_cast<unsigned long long>(g_model_buffer.size()));
    if (rc < 0) {
        const char* err = cactus_last_error();
        std::string msg = std::string("ERROR: ") + (err ? err : "cactus_load failed");
        g_model_buffer.clear();
        LOGE("%s", msg.c_str());
        return env->NewStringUTF(msg.c_str());
    }

    cactus_set_threads(static_cast<int>(threads));
    g_loaded = true;
    g_loaded_path = path;
    LOGI("Needle 3 loaded (%zu bytes, threads=%d)", g_model_buffer.size(), static_cast<int>(threads));
    return env->NewStringUTF("OK");
#else
    return env->NewStringUTF("ERROR: Native Cactus engine not bundled in this build");
#endif
}

JNIEXPORT jstring JNICALL
Java_com_arq0n_android_service_Needle3Engine_nativeInit(
        JNIEnv* env,
        jobject,
        jstring systemPrompt,
        jstring toolsJson) {
#if HAS_CACTUS_ENGINE
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_loaded) {
        return env->NewStringUTF("ERROR: Needle 3 not loaded");
    }
    const char* cSys = env->GetStringUTFChars(systemPrompt, nullptr);
    const char* cTools = env->GetStringUTFChars(toolsJson, nullptr);
    const int rc = cactus_init(cSys ? cSys : "", cTools ? cTools : "[]", nullptr);
    if (cSys) env->ReleaseStringUTFChars(systemPrompt, cSys);
    if (cTools) env->ReleaseStringUTFChars(toolsJson, cTools);

    if (rc < 0) {
        const char* err = cactus_last_error();
        std::string msg = std::string("ERROR: ") + (err ? err : "cactus_init failed");
        return env->NewStringUTF(msg.c_str());
    }
    return env->NewStringUTF("OK");
#else
    return env->NewStringUTF("ERROR: Native Cactus engine not bundled in this build");
#endif
}

JNIEXPORT jstring JNICALL
Java_com_arq0n_android_service_Needle3Engine_nativeComplete(
        JNIEnv* env,
        jobject,
        jstring prompt,
        jint maxNewTokens) {
#if HAS_CACTUS_ENGINE
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_loaded) {
        return env->NewStringUTF("{\"error\":\"Needle 3 not loaded\"}");
    }
    cactus_reset();
    const char* cPrompt = env->GetStringUTFChars(prompt, nullptr);
    std::vector<char> out(65536, 0);
    const int rc = cactus_complete(
            cPrompt ? cPrompt : "",
            nullptr,
            0,
            static_cast<int>(maxNewTokens),
            out.data(),
            static_cast<int>(out.size())
    );
    if (cPrompt) env->ReleaseStringUTFChars(prompt, cPrompt);

    if (rc < 0) {
        const char* err = cactus_last_error();
        LOGE("cactus_complete failed: %s", err ? err : "unknown");
        std::string safe = json_escape(err ? err : "cactus_complete failed");
        return env->NewStringUTF((std::string("{\"error\":\"") + safe + "\"}").c_str());
    }
    return env->NewStringUTF(out.data());
#else
    return env->NewStringUTF("{\"error\":\"Native Cactus engine not bundled in this build\"}");
#endif
}

} // extern "C"
