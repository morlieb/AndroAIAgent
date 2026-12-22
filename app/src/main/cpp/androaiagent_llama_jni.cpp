#include <android/log.h>
#include <jni.h>
#include <unistd.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <sstream>
#include <string>
#include <vector>

#include "chat.h"
#include "common.h"
#include "ggml-backend.h"
#include "ggml.h"
#include "json-schema-to-grammar.h"
#include "json.h"
#include "llama.h"
#include "sampling.h"

#define LOG_TAG "AndroAIAgentLlama"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN,  LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int32_t DEFAULT_BATCH_SIZE  = 512;
constexpr int32_t DEFAULT_UBATCH_SIZE = 256;
constexpr int32_t CONTEXT_HEADROOM    = 8;
constexpr int32_t ROUTER_CTX_RESERVE  = 512;

std::mutex                  g_engine_mutex;
std::atomic<bool>           g_cancel{false};
bool                        g_backend_initialized = false;

llama_model               * g_model   = nullptr;
llama_context             * g_context = nullptr;
common_chat_templates_ptr   g_chat_templates;
std::vector<llama_token>    g_cached_tokens;

int32_t                     g_n_ctx             = 4096;
int32_t                     g_n_ctx_main        = 4096;
bool                        g_multi_seq         = false;
int32_t                     g_n_threads_decode  = 4;
int32_t                     g_n_threads_prefill = 6;
bool                        g_flash_attn        = true;
bool                        g_kv_cache_q8       = true;

static void android_llama_log_cb(ggml_log_level level, const char * text, void * /*user_data*/) {
    if (!text) return;
    switch (level) {
        case GGML_LOG_LEVEL_ERROR:
            __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, "%s", text);
            break;
        case GGML_LOG_LEVEL_WARN:
            __android_log_print(ANDROID_LOG_WARN, LOG_TAG, "%s", text);
            break;
        default:
            break;
    }
}

static bool abort_callback(void * /*data*/) {
    return g_cancel.load(std::memory_order_relaxed);
}

static std::string jstring_to_std(JNIEnv * env, jstring jstr) {
    if (!jstr) return "";
    const char * chars = env->GetStringUTFChars(jstr, nullptr);
    if (!chars) return "";
    std::string out(chars);
    env->ReleaseStringUTFChars(jstr, chars);
    return out;
}

static bool is_valid_utf8(const std::string & s) {
    const auto * bytes = reinterpret_cast<const unsigned char *>(s.data());
    size_t i = 0;
    const size_t n = s.size();
    while (i < n) {
        unsigned char c = bytes[i];
        size_t len = 0;
        if ((c & 0x80) == 0x00) {
            len = 1;
        } else if ((c & 0xE0) == 0xC0) {
            len = 2;
        } else if ((c & 0xF0) == 0xE0) {
            len = 3;
        } else if ((c & 0xF8) == 0xF0) {
            len = 4;
        } else {
            return false;
        }
        if (i + len > n) return false;
        for (size_t j = 1; j < len; ++j) {
            if ((bytes[i + j] & 0xC0) != 0x80) return false;
        }
        i += len;
    }
    return true;
}

static std::string active_backend_name() {
    std::vector<std::string> names;
    for (size_t i = 0; i < ggml_backend_reg_count(); ++i) {
        auto * reg = ggml_backend_reg_get(i);
        if (!reg) continue;
        std::string n = ggml_backend_reg_name(reg);
        if (!n.empty()) names.push_back(n);
    }
    if (names.empty()) return "CPU";
    std::ostringstream ss;
    for (size_t i = 0; i < names.size(); ++i) {
        if (i > 0) ss << "+";
        ss << names[i];
    }
    return ss.str();
}

static void unload_locked() {
    g_cached_tokens.clear();
    g_chat_templates.reset();
    if (g_context) {
        llama_free(g_context);
        g_context = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
}

static llama_context * create_context_for_model(
        llama_model * model,
        int32_t n_ctx,
        int32_t n_threads_decode,
        int32_t n_threads_prefill,
        bool flash_attn,
        bool kv_cache_q8,
        bool & out_multi_seq,
        int32_t & out_main_ctx) {
    llama_context_params cp = llama_context_default_params();
    const int32_t trained = llama_model_n_ctx_train(model);
    int32_t effective_ctx = std::clamp(n_ctx, 1024, 8192);
    if (trained > 0 && effective_ctx > trained) {
        effective_ctx = trained;
    }
    out_main_ctx = effective_ctx;
    cp.n_batch         = DEFAULT_BATCH_SIZE;
    cp.n_ubatch        = DEFAULT_UBATCH_SIZE;
    cp.n_threads       = std::clamp(n_threads_decode, 1, 8);
    cp.n_threads_batch = std::clamp(n_threads_prefill, 1, 8);
    cp.flash_attn_type = flash_attn ? LLAMA_FLASH_ATTN_TYPE_ENABLED : LLAMA_FLASH_ATTN_TYPE_DISABLED;
    if (kv_cache_q8) {
        cp.type_k = GGML_TYPE_Q8_0;
        cp.type_v = GGML_TYPE_Q8_0;
    }
    cp.abort_callback      = abort_callback;
    cp.abort_callback_data = nullptr;

    // Try unified 2-sequence KV cache (seq_id=0 main chat, seq_id=1 isolated MCP-Decider)
    int32_t total_ctx = effective_ctx + ROUTER_CTX_RESERVE;
    if (trained > 0 && total_ctx > trained) total_ctx = trained;
    cp.n_ctx      = static_cast<uint32_t>(total_ctx);
    cp.n_seq_max  = 2;
    cp.kv_unified = true;
    out_multi_seq = true;

    llama_context * ctx = llama_init_from_model(model, cp);
    if (!ctx) {
        LOGW("2-seq unified KV init failed; falling back to single-seq context.");
        cp.n_ctx      = static_cast<uint32_t>(effective_ctx);
        cp.n_seq_max  = 1;
        cp.kv_unified = false;
        out_multi_seq = false;
        ctx = llama_init_from_model(model, cp);
    }
    if (!ctx && kv_cache_q8) {
        LOGW("Context init with Q8_0 KV cache failed; retrying with F16 KV cache.");
        cp.type_k = GGML_TYPE_F16;
        cp.type_v = GGML_TYPE_F16;
        ctx = llama_init_from_model(model, cp);
    }
    if (!ctx && flash_attn) {
        LOGW("Context init with Flash Attention failed; retrying with Flash Attention auto.");
        cp.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_AUTO;
        ctx = llama_init_from_model(model, cp);
    }
    return ctx;
}

static std::string build_error_json(const std::string & msg) {
    common_json obj = common_json::object({
        {"ok", false},
        {"error", msg},
    });
    return obj.dump_safe();
}

static std::string format_chat_prompt(
        const std::vector<common_chat_msg> & msgs,
        bool enable_thinking) {
    if (g_chat_templates) {
        try {
            common_chat_templates_inputs inputs;
            inputs.messages              = msgs;
            inputs.add_generation_prompt = true;
            inputs.use_jinja             = true;
            inputs.enable_thinking       = enable_thinking;
            auto params = common_chat_templates_apply(g_chat_templates.get(), inputs);
            std::string rendered = params.prompt.str();
            if (!rendered.empty()) {
                return rendered;
            }
        } catch (const std::exception & e) {
            LOGW("Jinja chat template failed (%s); falling back to built-in formatter.", e.what());
        }
        try {
            common_chat_templates_inputs inputs;
            inputs.messages              = msgs;
            inputs.add_generation_prompt = true;
            inputs.use_jinja             = false;
            inputs.enable_thinking       = enable_thinking;
            auto params = common_chat_templates_apply(g_chat_templates.get(), inputs);
            std::string rendered = params.prompt.str();
            if (!rendered.empty()) {
                return rendered;
            }
        } catch (const std::exception & e) {
            LOGW("Fallback chat template failed (%s); using ChatML.", e.what());
        }
    }
    std::ostringstream ss;
    for (const auto & m : msgs) {
        ss << "<|im_start|>" << m.role << "\n" << m.content << "<|im_end|>\n";
    }
    ss << "<|im_start|>assistant\n";
    return ss.str();
}

static int decode_tokens_chunked(
        llama_context * ctx,
        const std::vector<llama_token> & tokens,
        size_t start_index,
        llama_pos start_pos,
        bool compute_last_logit,
        llama_seq_id seq_id = 0) {
    common_batch batch(ctx);
    const size_t total = tokens.size();
    for (size_t i = start_index; i < total; i += DEFAULT_BATCH_SIZE) {
        if (g_cancel.load(std::memory_order_relaxed)) {
            return -2;
        }
        const size_t chunk = std::min<size_t>(total - i, DEFAULT_BATCH_SIZE);
        batch.clear();
        for (size_t j = 0; j < chunk; ++j) {
            const bool want_logit = compute_last_logit && (i + j + 1 == total);
            batch.add(tokens[i + j], start_pos + static_cast<llama_pos>(i - start_index + j), seq_id, want_logit);
        }
        const int rc = llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get());
        if (rc != 0) {
            return rc;
        }
    }
    return 0;
}

}  // namespace

extern "C"
JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeInit(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring jNativeLibDir) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (!g_backend_initialized) {
        llama_log_set(android_llama_log_cb, nullptr);
        std::string lib_dir = jstring_to_std(env, jNativeLibDir);
        if (!lib_dir.empty()) {
            LOGI("Loading ggml CPU backend variants from: %s", lib_dir.c_str());
            ggml_backend_load_all_from_path(lib_dir.c_str());
        } else {
            ggml_backend_load_all();
        }
        llama_backend_init();
        g_backend_initialized = true;
    }
    const char * sys = llama_print_system_info();
    std::string summary = sys ? std::string(sys) : "CPU";
    return env->NewStringUTF(summary.c_str());
}

extern "C"
JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeSystemInfo(
        JNIEnv * env,
        jobject /*thiz*/) {
    const char * sys = llama_print_system_info();
    std::string info = sys ? std::string(sys) : "";
    return env->NewStringUTF(info.c_str());
}

extern "C"
JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeLoadModel(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring jModelPath,
        jint nCtx,
        jint nThreadsDecode,
        jint nThreadsPrefill,
        jboolean flashAttn,
        jboolean kvCacheQ8) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    g_cancel.store(false, std::memory_order_relaxed);
    unload_locked();

    const std::string model_path = jstring_to_std(env, jModelPath);
    if (model_path.empty()) {
        return env->NewStringUTF(build_error_json("Empty model path").c_str());
    }

    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers    = 0;
    mp.load_mode       = LLAMA_LOAD_MODE_MMAP;
    mp.use_extra_bufts = true;  // Enables ARM KleidiAI / i8mm / dotprod weight repacking

    LOGI("Loading GGUF model: %s", model_path.c_str());
    llama_model * model = llama_model_load_from_file(model_path.c_str(), mp);
    if (!model) {
        return env->NewStringUTF(build_error_json("llama_model_load_from_file failed (corrupt or unsupported GGUF)").c_str());
    }

    bool multi_seq = false;
    int32_t main_ctx = 0;
    llama_context * ctx = create_context_for_model(
            model, nCtx, nThreadsDecode, nThreadsPrefill, flashAttn == JNI_TRUE, kvCacheQ8 == JNI_TRUE,
            multi_seq, main_ctx);
    if (!ctx) {
        llama_model_free(model);
        return env->NewStringUTF(build_error_json("Failed to initialize llama_context (out of memory?)").c_str());
    }

    g_model             = model;
    g_context           = ctx;
    g_chat_templates    = common_chat_templates_init(g_model, "");
    g_cached_tokens.clear();
    g_n_ctx             = static_cast<int32_t>(llama_n_ctx(g_context));
    g_n_ctx_main        = std::min(main_ctx, g_n_ctx);
    g_multi_seq         = multi_seq;
    g_n_threads_decode  = std::clamp(static_cast<int32_t>(nThreadsDecode), 1, 8);
    g_n_threads_prefill = std::clamp(static_cast<int32_t>(nThreadsPrefill), 1, 8);
    g_flash_attn        = (flashAttn == JNI_TRUE);
    g_kv_cache_q8       = (kvCacheQ8 == JNI_TRUE);

    char desc_buf[256] = {0};
    llama_model_desc(g_model, desc_buf, sizeof(desc_buf));
    const double params_b = static_cast<double>(llama_model_n_params(g_model)) / 1e9;
    const double size_gb  = static_cast<double>(llama_model_size(g_model)) / (1024.0 * 1024.0 * 1024.0);

    common_json out = common_json::object({
        {"ok", true},
        {"desc", std::string(desc_buf)},
        {"params_b", params_b},
        {"size_gb", size_gb},
        {"n_ctx", g_n_ctx_main},
        {"multi_seq", g_multi_seq},
        {"backend", active_backend_name()},
    });
    return env->NewStringUTF(out.dump_safe().c_str());
}

extern "C"
JNIEXPORT void JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeUnloadModel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel.store(true, std::memory_order_relaxed);
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    unload_locked();
    g_cancel.store(false, std::memory_order_relaxed);
}

extern "C"
JNIEXPORT void JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeCancel(
        JNIEnv * /*env*/,
        jobject /*thiz*/) {
    g_cancel.store(true, std::memory_order_relaxed);
}

extern "C"
JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeGenerate(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring jMessagesJson,
        jstring jJsonSchema,
        jint maxTokens,
        jfloat temperature,
        jboolean enableThinking,
        jstring jStopWordsJson,
        jobject callback) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    g_cancel.store(false, std::memory_order_relaxed);

    if (!g_model || !g_context) {
        return env->NewStringUTF(build_error_json("No model loaded").c_str());
    }

    const std::string messages_str = jstring_to_std(env, jMessagesJson);
    const std::string schema_str   = jstring_to_std(env, jJsonSchema);
    const std::string stops_str    = jstring_to_std(env, jStopWordsJson);

    std::vector<common_chat_msg> msgs;
    try {
        common_json parsed = common_json::parse(messages_str);
        if (!parsed.is_array()) {
            return env->NewStringUTF(build_error_json("messagesJson must be an array").c_str());
        }
        for (size_t i = 0; i < parsed.size(); ++i) {
            const auto & item = parsed.at(i);
            common_chat_msg m;
            m.role    = item.value("role", "user");
            m.content = item.value("content", "");
            msgs.push_back(std::move(m));
        }
    } catch (const std::exception & e) {
        return env->NewStringUTF(build_error_json(std::string("Invalid messages JSON: ") + e.what()).c_str());
    }

    std::vector<std::string> stop_words;
    if (!stops_str.empty()) {
        try {
            common_json parsed_stops = common_json::parse(stops_str);
            if (parsed_stops.is_array()) {
                for (size_t i = 0; i < parsed_stops.size(); ++i) {
                    if (parsed_stops.at(i).is_string()) {
                        std::string sw = parsed_stops.at(i).get<std::string>();
                        if (!sw.empty()) stop_words.push_back(std::move(sw));
                    }
                }
            }
        } catch (...) {
            // Ignore malformed optional stop words
        }
    }

    // Format prompt with model's native chat template
    const std::string prompt_str = format_chat_prompt(msgs, enableThinking == JNI_TRUE);

    // Tokenize carefully (avoid duplicate BOS if template already rendered BOS)
    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    bool add_bos = llama_vocab_get_add_bos(vocab);
    if (add_bos) {
        const llama_token bos_id = llama_vocab_bos(vocab);
        if (bos_id != LLAMA_TOKEN_NULL) {
            const std::string bos_piece = common_token_to_piece(g_context, bos_id, true);
            if (!bos_piece.empty() && prompt_str.rfind(bos_piece, 0) == 0) {
                add_bos = false;
            }
        }
    }
    std::vector<llama_token> prompt_tokens = common_tokenize(g_context, prompt_str, add_bos, true);
    if (prompt_tokens.empty()) {
        return env->NewStringUTF(build_error_json("Prompt tokenized to 0 tokens").c_str());
    }

    const int32_t main_limit = g_multi_seq ? g_n_ctx_main : g_n_ctx;
    const int32_t max_prompt_budget = std::max(256, main_limit - std::min<int32_t>(maxTokens, main_limit / 2) - CONTEXT_HEADROOM);
    if (static_cast<int32_t>(prompt_tokens.size()) > max_prompt_budget) {
        // Keep system prompt prefix + most recent tail
        const size_t keep_head = std::min<size_t>(256, max_prompt_budget / 3);
        const size_t keep_tail = static_cast<size_t>(max_prompt_budget) - keep_head;
        std::vector<llama_token> trimmed;
        trimmed.reserve(max_prompt_budget);
        trimmed.insert(trimmed.end(), prompt_tokens.begin(), prompt_tokens.begin() + keep_head);
        trimmed.insert(trimmed.end(), prompt_tokens.end() - keep_tail, prompt_tokens.end());
        prompt_tokens.swap(trimmed);
    }

    // KV-cache prefix reuse on seq_id=0 (leaves seq_id=1 untouched)
    size_t common_prefix = 0;
    const size_t max_cmp = std::min(g_cached_tokens.size(), prompt_tokens.size());
    while (common_prefix < max_cmp && g_cached_tokens[common_prefix] == prompt_tokens[common_prefix]) {
        ++common_prefix;
    }
    if (common_prefix == prompt_tokens.size() && common_prefix > 0) {
        --common_prefix;  // Always decode at least 1 token to produce fresh logits
    }

    if (common_prefix == 0) {
        llama_memory_seq_rm(llama_get_memory(g_context), 0, 0, -1);
        g_cached_tokens.clear();
    } else if (common_prefix < g_cached_tokens.size()) {
        const bool removed = llama_memory_seq_rm(
                llama_get_memory(g_context), 0, static_cast<llama_pos>(common_prefix), -1);
        if (!removed) {
            LOGI("Model memory does not support partial seq_rm; clearing KV cache cleanly.");
            llama_memory_clear(llama_get_memory(g_context), false);
            g_cached_tokens.clear();
            common_prefix = 0;
        } else {
            g_cached_tokens.resize(common_prefix);
        }
    }

    const int64_t t_prefill_start = ggml_time_us();
    const size_t prefill_count = prompt_tokens.size() - common_prefix;
    const int prefill_rc = decode_tokens_chunked(
            g_context, prompt_tokens, common_prefix, static_cast<llama_pos>(common_prefix), true, 0);
    const int64_t t_prefill_end = ggml_time_us();

    if (prefill_rc == -2) {
        llama_memory_clear(llama_get_memory(g_context), false);
        g_cached_tokens.clear();
        common_json cancelled = common_json::object({
            {"ok", true},
            {"content", ""},
            {"finish_reason", "cancelled"},
            {"prefill_tps", 0.0},
            {"decode_tps", 0.0},
            {"prefix_reused", static_cast<int64_t>(common_prefix)},
        });
        return env->NewStringUTF(cancelled.dump_safe().c_str());
    }
    if (prefill_rc != 0) {
        llama_memory_clear(llama_get_memory(g_context), false);
        g_cached_tokens.clear();
        return env->NewStringUTF(build_error_json("Prefill decode failed").c_str());
    }

    g_cached_tokens = prompt_tokens;
    llama_pos cur_pos = static_cast<llama_pos>(prompt_tokens.size());

    // Configure sampler (+ optional native GBNF grammar from JSON Schema)
    common_params_sampling sparams;
    sparams.temp           = std::clamp(static_cast<float>(temperature), 0.0f, 2.0f);
    sparams.top_k          = 40;
    sparams.top_p          = 0.90f;
    sparams.min_p          = 0.05f;
    sparams.penalty_repeat = 1.08f;
    sparams.penalty_last_n = 64;

    if (!schema_str.empty()) {
        try {
            common_json schema_json = common_json::parse(schema_str);
            std::string gbnf = json_schema_to_grammar(schema_json, true);
            if (!gbnf.empty()) {
                sparams.grammar = common_grammar(COMMON_GRAMMAR_TYPE_USER, std::move(gbnf));
            }
        } catch (const std::exception & e) {
            LOGW("Failed to compile JSON schema to GBNF grammar (%s); proceeding unconstrained.", e.what());
        }
    }

    common_sampler_ptr sampler(common_sampler_init(g_model, sparams));
    if (!sampler) {
        return env->NewStringUTF(build_error_json("Failed to initialize common_sampler").c_str());
    }

    jmethodID on_token_mid = nullptr;
    if (callback) {
        jclass cb_cls = env->GetObjectClass(callback);
        if (cb_cls) {
            on_token_mid = env->GetMethodID(cb_cls, "onToken", "(Ljava/lang/String;)V");
            env->DeleteLocalRef(cb_cls);
        }
    }

    std::string generated;
    std::string pending_utf8;
    std::string finish_reason = "length";
    int32_t generated_tokens = 0;
    common_batch step_batch(g_context);

    const int64_t t_decode_start = ggml_time_us();
    for (int32_t step = 0; step < maxTokens; ++step) {
        if (g_cancel.load(std::memory_order_relaxed)) {
            finish_reason = "cancelled";
            break;
        }
        if (cur_pos >= main_limit - CONTEXT_HEADROOM) {
            finish_reason = "length";
            break;
        }

        const llama_token next_tok = common_sampler_sample(sampler.get(), g_context, -1);
        common_sampler_accept(sampler.get(), next_tok, true);

        if (llama_vocab_is_eog(vocab, next_tok)) {
            finish_reason = "stop";
            break;
        }

        const std::string piece = common_token_to_piece(g_context, next_tok, false);
        pending_utf8 += piece;
        if (is_valid_utf8(pending_utf8)) {
            generated += pending_utf8;
            if (callback && on_token_mid && !pending_utf8.empty()) {
                jstring jpiece = env->NewStringUTF(pending_utf8.c_str());
                if (jpiece) {
                    env->CallVoidMethod(callback, on_token_mid, jpiece);
                    env->DeleteLocalRef(jpiece);
                    if (env->ExceptionCheck()) {
                        env->ExceptionClear();
                    }
                }
            }
            pending_utf8.clear();
        }

        ++generated_tokens;

        // Check user stop words
        bool hit_stop = false;
        for (const auto & sw : stop_words) {
            if (generated.size() >= sw.size() &&
                generated.compare(generated.size() - sw.size(), sw.size(), sw) == 0) {
                generated.resize(generated.size() - sw.size());
                finish_reason = "stop";
                hit_stop = true;
                break;
            }
        }
        if (hit_stop) {
            break;
        }

        // Advance KV cache for the newly sampled token on seq_id=0
        if (step + 1 < maxTokens && cur_pos < main_limit - CONTEXT_HEADROOM) {
            step_batch.clear();
            step_batch.add(next_tok, cur_pos, 0, true);
            const int rc = llama_process(g_context, LLAMA_PROCESS_TYPE_DECODE, step_batch.get());
            if (rc != 0) {
                LOGW("Decode step stopped with rc=%d", rc);
                break;
            }
            g_cached_tokens.push_back(next_tok);
            ++cur_pos;
        }
    }
    const int64_t t_decode_end = ggml_time_us();

    const double prefill_sec = std::max(1e-6, static_cast<double>(t_prefill_end - t_prefill_start) / 1e6);
    const double decode_sec  = std::max(1e-6, static_cast<double>(t_decode_end - t_decode_start) / 1e6);
    const double prefill_tps = prefill_count > 0 ? static_cast<double>(prefill_count) / prefill_sec : 0.0;
    const double decode_tps  = generated_tokens > 0 ? static_cast<double>(generated_tokens) / decode_sec : 0.0;

    common_json out = common_json::object({
        {"ok", true},
        {"content", generated},
        {"finish_reason", finish_reason},
        {"prefill_tokens", static_cast<int64_t>(prefill_count)},
        {"generated_tokens", static_cast<int64_t>(generated_tokens)},
        {"prefill_tps", prefill_tps},
        {"decode_tps", decode_tps},
        {"prefix_reused", static_cast<int64_t>(common_prefix)},
    });
    return env->NewStringUTF(out.dump_safe().c_str());
}

/**
 * Isolated context-free MCP-Decider running on KV-cache seq_id=1.
 * Clears ONLY seq_id=1 before and after execution so seq_id=0's main conversation KV cache
 * remains 100% intact (zero re-prefill penalty!).
 */
extern "C"
JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeRouteMcp(
        JNIEnv * env,
        jobject /*thiz*/,
        jstring jMessagesJson,
        jstring jJsonSchema,
        jint maxTokens) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    if (!g_model || !g_context || !g_multi_seq) {
        return env->NewStringUTF(build_error_json("multi_seq_unavailable").c_str());
    }

    const std::string messages_str = jstring_to_std(env, jMessagesJson);
    const std::string schema_str   = jstring_to_std(env, jJsonSchema);
    std::vector<common_chat_msg> msgs;
    try {
        common_json parsed = common_json::parse(messages_str);
        for (size_t i = 0; i < parsed.size(); ++i) {
            const auto & item = parsed.at(i);
            common_chat_msg m;
            m.role    = item.value("role", "user");
            m.content = item.value("content", "");
            msgs.push_back(std::move(m));
        }
    } catch (const std::exception & e) {
        return env->NewStringUTF(build_error_json(std::string("Invalid router JSON: ") + e.what()).c_str());
    }

    const std::string prompt_str = format_chat_prompt(msgs, false);
    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    bool add_bos = llama_vocab_get_add_bos(vocab);
    if (add_bos) {
        const llama_token bos_id = llama_vocab_bos(vocab);
        if (bos_id != LLAMA_TOKEN_NULL) {
            const std::string bos_piece = common_token_to_piece(g_context, bos_id, true);
            if (!bos_piece.empty() && prompt_str.rfind(bos_piece, 0) == 0) add_bos = false;
        }
    }
    std::vector<llama_token> prompt_tokens = common_tokenize(g_context, prompt_str, add_bos, true);
    if (prompt_tokens.empty() || static_cast<int32_t>(prompt_tokens.size()) > ROUTER_CTX_RESERVE - 72) {
        return env->NewStringUTF(build_error_json("router_prompt_overflow").c_str());
    }

    llama_memory_t mem = llama_get_memory(g_context);
    if (!llama_memory_seq_rm(mem, 1, 0, -1)) {
        return env->NewStringUTF(build_error_json("seq_rm_unsupported").c_str());
    }

    const int64_t t_start = ggml_time_us();
    const int rc_pre = decode_tokens_chunked(g_context, prompt_tokens, 0, 0, true, 1);
    if (rc_pre != 0) {
        llama_memory_seq_rm(mem, 1, 0, -1);
        return env->NewStringUTF(build_error_json("router_prefill_failed").c_str());
    }

    common_params_sampling sparams;
    sparams.temp = 0.0f;
    sparams.top_k = 10;
    if (!schema_str.empty()) {
        try {
            common_json schema_json = common_json::parse(schema_str);
            std::string gbnf = json_schema_to_grammar(schema_json, true);
            if (!gbnf.empty()) sparams.grammar = common_grammar(COMMON_GRAMMAR_TYPE_USER, std::move(gbnf));
        } catch (...) {
        }
    }
    common_sampler_ptr sampler(common_sampler_init(g_model, sparams));
    if (!sampler) {
        llama_memory_seq_rm(mem, 1, 0, -1);
        return env->NewStringUTF(build_error_json("router_sampler_failed").c_str());
    }

    std::string generated;
    std::string pending;
    const int32_t limit = std::clamp<int32_t>(maxTokens, 8, 64);
    llama_pos cur_pos = static_cast<llama_pos>(prompt_tokens.size());
    common_batch step_batch(g_context);
    for (int32_t s = 0; s < limit; ++s) {
        const llama_token tok = common_sampler_sample(sampler.get(), g_context, -1);
        common_sampler_accept(sampler.get(), tok, true);
        if (llama_vocab_is_eog(vocab, tok)) break;
        pending += common_token_to_piece(g_context, tok, false);
        if (is_valid_utf8(pending)) {
            generated += pending;
            pending.clear();
        }
        if (s + 1 < limit) {
            step_batch.clear();
            step_batch.add(tok, cur_pos++, 1, true);
            if (llama_process(g_context, LLAMA_PROCESS_TYPE_DECODE, step_batch.get()) != 0) break;
        }
    }

    // Always clean seq_id=1 so seq_id=0 keeps full KV cache headroom
    llama_memory_seq_rm(mem, 1, 0, -1);
    const double ms = std::max(1.0, static_cast<double>(ggml_time_us() - t_start) / 1000.0);
    common_json out = common_json::object({
        {"ok", true},
        {"content", generated},
        {"elapsed_ms", ms},
    });
    return env->NewStringUTF(out.dump_safe().c_str());
}

extern "C"
JNIEXPORT jstring JNICALL
Java_de_androaiagent_app_core_inference_NativeLlamaBridge_nativeBenchmark(
        JNIEnv * env,
        jobject /*thiz*/,
        jint jpp,
        jint jtg) {
    std::lock_guard<std::mutex> lock(g_engine_mutex);
    g_cancel.store(false, std::memory_order_relaxed);

    if (!g_model || !g_context) {
        return env->NewStringUTF(build_error_json("No model loaded").c_str());
    }

    const int32_t pp = std::clamp(static_cast<int32_t>(jpp), 32, std::min(512, g_n_ctx - 32));
    const int32_t tg = std::clamp(static_cast<int32_t>(jtg), 16, std::min(128, g_n_ctx - 32));

    llama_memory_clear(llama_get_memory(g_context), false);
    g_cached_tokens.clear();

    common_batch batch(g_context);
    for (int32_t i = 0; i < pp; ++i) {
        batch.add(1, i, 0, i == pp - 1);
    }

    const int64_t t_pp_start = ggml_time_us();
    if (llama_process(g_context, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) {
        return env->NewStringUTF(build_error_json("Benchmark prefill failed").c_str());
    }
    const int64_t t_pp_end = ggml_time_us();

    llama_memory_clear(llama_get_memory(g_context), false);

    const int64_t t_tg_start = ggml_time_us();
    for (int32_t i = 0; i < tg; ++i) {
        if (g_cancel.load(std::memory_order_relaxed)) break;
        batch.clear();
        batch.add(1, i, 0, true);
        if (llama_process(g_context, LLAMA_PROCESS_TYPE_DECODE, batch.get()) != 0) {
            return env->NewStringUTF(build_error_json("Benchmark decode failed").c_str());
        }
    }
    const int64_t t_tg_end = ggml_time_us();

    llama_memory_clear(llama_get_memory(g_context), false);

    const double pp_tps = static_cast<double>(pp) / std::max(1e-6, static_cast<double>(t_pp_end - t_pp_start) / 1e6);
    const double tg_tps = static_cast<double>(tg) / std::max(1e-6, static_cast<double>(t_tg_end - t_tg_start) / 1e6);

    char desc_buf[256] = {0};
    llama_model_desc(g_model, desc_buf, sizeof(desc_buf));

    common_json out = common_json::object({
        {"ok", true},
        {"model_desc", std::string(desc_buf)},
        {"backend", active_backend_name()},
        {"pp", pp},
        {"tg", tg},
        {"pp_tps", pp_tps},
        {"tg_tps", tg_tps},
    });
    return env->NewStringUTF(out.dump_safe().c_str());
}
