#include <jni.h>

#include "d9300/c_api.h"

#include <android/log.h>

#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>

#define TAG "AndroAIAgentApex"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

std::mutex g_init_mutex;
apex_engine_t* g_engine = nullptr;
std::string g_storage_dir;

apex_engine_t* ensure_engine() {
    std::lock_guard<std::mutex> lk(g_init_mutex);
    if (!g_engine) {
        g_engine = apex_engine_create();
    }
    return g_engine;
}

std::string jstr_to_utf8(JNIEnv* env, jstring s) {
    if (!s) return {};
    const char* c = env->GetStringUTFChars(s, nullptr);
    if (!c) return {};
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}

jstring utf8_to_jstr(JNIEnv* env, const std::string& s) {
    return env->NewStringUTF(s.c_str());
}

jstring take_cstr_to_jstr(JNIEnv* env, char* p) {
    if (!p) {
        return env->NewStringUTF("{\"ok\":false,\"error\":\"null C-ABI response\"}");
    }
    jstring out = env->NewStringUTF(p);
    apex_string_free(p);
    return out;
}

std::string json_escape(const std::string& s) {
    std::string out;
    out.reserve(s.size() + 8);
    for (unsigned char c : s) {
        switch (c) {
            case '"':  out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\b': out += "\\b"; break;
            case '\f': out += "\\f"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) {
                    char buf[8];
                    std::snprintf(buf, sizeof(buf), "\\u%04x", static_cast<unsigned>(c));
                    out += buf;
                } else {
                    out.push_back(static_cast<char>(c));
                }
                break;
        }
    }
    return out;
}

struct StreamCallbackCtx {
    JNIEnv* env = nullptr;
    jobject cb = nullptr;
    jmethodID mid = nullptr;
};

int on_apex_token(const char* utf8_piece, void* user_data) {
    auto* ctx = static_cast<StreamCallbackCtx*>(user_data);
    if (!ctx || !ctx->env || !ctx->cb || !ctx->mid || !utf8_piece) return 1;
    jstring jpiece = ctx->env->NewStringUTF(utf8_piece);
    if (!jpiece) return 1;
    ctx->env->CallVoidMethod(ctx->cb, ctx->mid, jpiece);
    ctx->env->DeleteLocalRef(jpiece);
    if (ctx->env->ExceptionCheck()) {
        ctx->env->ExceptionClear();
        return 0;
    }
    return 1;
}

}  // namespace

extern "C" {

JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeInit(
    JNIEnv* env, jobject /*thiz*/, jstring native_lib_dir) {
    (void)native_lib_dir;
    ensure_engine();
    LOGI("Initialized Apex Infer C-ABI v%u", apex_abi_version());
    return take_cstr_to_jstr(env, apex_engine_probe_hw_json(g_storage_dir.c_str()));
}

JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeSystemInfo(
    JNIEnv* env, jobject /*thiz*/) {
    return take_cstr_to_jstr(env, apex_engine_probe_hw_json(g_storage_dir.c_str()));
}

JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeLoadModel(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring model_path,
    jint n_ctx,
    jint n_threads_decode,
    jint /*n_threads_prefill*/,
    jboolean /*flash_attn*/,
    jboolean kv_cache_q8,
    jint dory_loops,
    jstring backend_mode) {
    apex_engine_t* eng = ensure_engine();
    if (!eng) {
        return utf8_to_jstr(env, "{\"ok\":false,\"error\":\"Failed to create Apex engine\"}");
    }
    const std::string path = jstr_to_utf8(env, model_path);
    const std::string backend = jstr_to_utf8(env, backend_mode);
    const std::string kv_type = kv_cache_q8 ? "q8_0" : "q4_0";
    const std::string eff_backend = backend.empty() ? "hybrid" : backend;

    std::string req = "{";
    req += "\"model_path\":\"" + json_escape(path) + "\"";
    req += ",\"ctx_len\":" + std::to_string(static_cast<int>(n_ctx));
    req += ",\"num_threads\":" + std::to_string(static_cast<int>(n_threads_decode));
    req += ",\"kv_type\":\"" + kv_type + "\"";
    req += ",\"backend\":\"" + json_escape(eff_backend) + "\"";
    req += ",\"apk_mode\":true";
    if (dory_loops > 0) {
        req += ",\"dory_loops\":" + std::to_string(static_cast<int>(dory_loops));
    }
    req += "}";

    LOGI("Loading model via Apex C-ABI: %s (ctx=%d, threads=%d, kv=%s, backend=%s, dory_loops=%d)",
         path.c_str(), static_cast<int>(n_ctx), static_cast<int>(n_threads_decode),
         kv_type.c_str(), eff_backend.c_str(), static_cast<int>(dory_loops));
    return take_cstr_to_jstr(env, apex_engine_load_json(eng, req.c_str()));
}

JNIEXPORT void JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeUnloadModel(
    JNIEnv* /*env*/, jobject /*thiz*/) {
    apex_engine_t* eng = ensure_engine();
    if (eng) apex_engine_unload(eng);
}

JNIEXPORT void JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeCancel(
    JNIEnv* /*env*/, jobject /*thiz*/) {
    apex_engine_t* eng = ensure_engine();
    if (eng) apex_engine_cancel(eng);
}

JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeSetDoryLoops(
    JNIEnv* env, jobject /*thiz*/, jint loops) {
    apex_engine_t* eng = ensure_engine();
    if (!eng) return utf8_to_jstr(env, "{\"ok\":false,\"error\":\"Null engine\"}");
    return take_cstr_to_jstr(env, apex_engine_set_dory_loops_json(eng, static_cast<int>(loops)));
}

JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeGenerate(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring messages_json,
    jstring json_schema,
    jint max_tokens,
    jfloat temperature,
    jboolean enable_thinking,
    jstring stop_words_json,
    jobject callback) {
    apex_engine_t* eng = ensure_engine();
    if (!eng) {
        return utf8_to_jstr(env, "{\"ok\":false,\"error\":\"Null engine\"}");
    }

    const std::string msgs = jstr_to_utf8(env, messages_json);
    const std::string schema = jstr_to_utf8(env, json_schema);
    const std::string stops = jstr_to_utf8(env, stop_words_json);

    std::string req = "{";
    req += "\"messages\":" + (msgs.empty() ? std::string("[]") : msgs);
    req += ",\"max_tokens\":" + std::to_string(static_cast<int>(max_tokens));
    req += ",\"temperature\":" + std::to_string(static_cast<float>(temperature));
    req += ",\"enable_thinking\":";
    req += (enable_thinking ? "true" : "false");
    req += ",\"reasoning_effort\":";
    req += (enable_thinking ? "\"high\"" : "\"none\"");
    if (!schema.empty()) {
        req += ",\"json_schema\":" + schema;
    }
    if (!stops.empty() && stops != "[]") {
        req += ",\"stop\":" + stops;
    }
    req += "}";

    StreamCallbackCtx cb_ctx;
    apex_token_cb_t cb_fn = nullptr;
    if (callback != nullptr) {
        jclass cls = env->GetObjectClass(callback);
        if (cls) {
            cb_ctx.mid = env->GetMethodID(cls, "onToken", "(Ljava/lang/String;)V");
            env->DeleteLocalRef(cls);
        }
        if (cb_ctx.mid) {
            cb_ctx.env = env;
            cb_ctx.cb = callback;
            cb_fn = on_apex_token;
        }
    }

    return take_cstr_to_jstr(
        env, apex_engine_generate_chat_stream_json(eng, req.c_str(), cb_fn, cb_fn ? &cb_ctx : nullptr));
}

JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeRouteMcp(
    JNIEnv* env,
    jobject /*thiz*/,
    jstring messages_json,
    jstring json_schema,
    jint max_tokens) {
    apex_engine_t* eng = ensure_engine();
    if (!eng) {
        return utf8_to_jstr(env, "{\"ok\":false,\"error\":\"Null engine\"}");
    }
    const std::string msgs = jstr_to_utf8(env, messages_json);
    const std::string schema = jstr_to_utf8(env, json_schema);

    std::string req = "{";
    req += "\"messages\":" + (msgs.empty() ? std::string("[]") : msgs);
    req += ",\"max_tokens\":" + std::to_string(static_cast<int>(max_tokens));
    if (!schema.empty()) {
        req += ",\"json_schema\":" + schema;
    }
    req += "}";

    return take_cstr_to_jstr(env, apex_engine_route_isolated_json(eng, req.c_str()));
}

JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeBenchmark(
    JNIEnv* env, jobject /*thiz*/, jint pp, jint tg) {
    apex_engine_t* eng = ensure_engine();
    if (!eng) {
        return utf8_to_jstr(env, "{\"ok\":false,\"error\":\"Null engine\"}");
    }
    return take_cstr_to_jstr(
        env, apex_engine_benchmark_json(eng, static_cast<int>(pp), static_cast<int>(tg)));
}

}  // extern "C"
