#include <jni.h>
#include <string>
#include <vector>
#include <android/log.h>
#include "llama.h"

#define LOG_TAG "LocalLlmJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {
llama_model *g_model = nullptr;
llama_context *g_ctx = nullptr;
const llama_vocab *g_vocab = nullptr;
bool g_backend_ready = false;

void batch_set_tokens(llama_batch_ext *batch, const llama_token *tokens, int32_t n_tokens, llama_pos pos_0) {
    llama_batch_ext_clear(batch);
    for (int32_t i = 0; i < n_tokens; ++i) {
        const int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
        const llama_pos pos = pos_0 + i;
        llama_batch_ext_set_pos(batch, idx, &pos);
    }
    llama_batch_ext_set_output_logits(batch, n_tokens - 1, true);
}

void free_model() {
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_vocab = nullptr;
}
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ainsx_todoassistant_LocalLlmPlugin_nativeLoadModel(JNIEnv *env, jobject, jstring jPath, jint nCtx) {
    const char *path = env->GetStringUTFChars(jPath, nullptr);

    if (!g_backend_ready) {
        llama_backend_init();
        g_backend_ready = true;
    }
    free_model();

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;

    g_model = llama_model_load_from_file(path, mparams);
    env->ReleaseStringUTFChars(jPath, path);

    if (!g_model) {
        LOGE("failed to load model");
        return JNI_FALSE;
    }

    g_vocab = llama_model_get_vocab(g_model);

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = nCtx > 0 ? (uint32_t) nCtx : 1024;
    cparams.n_batch = cparams.n_ctx;

    g_ctx = llama_init_from_model(g_model, cparams);
    if (!g_ctx) {
        LOGE("failed to create context");
        free_model();
        return JNI_FALSE;
    }

    LOGI("model loaded, n_ctx=%d", (int) cparams.n_ctx);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_ainsx_todoassistant_LocalLlmPlugin_nativeGenerate(JNIEnv *env, jobject, jstring jPrompt, jint maxTokens) {
    if (!g_model || !g_ctx) {
        return env->NewStringUTF("");
    }

    // Each call is an independent single-turn prompt, so start with a clean KV cache.
    llama_memory_clear(llama_get_memory(g_ctx), true);

    const char *promptChars = env->GetStringUTFChars(jPrompt, nullptr);
    std::string userPrompt(promptChars);
    env->ReleaseStringUTFChars(jPrompt, promptChars);

    // Wrap the raw user prompt in the model's own chat template, if it has one.
    std::string formatted = userPrompt;
    const char *tmpl = llama_model_chat_template(g_model, nullptr);
    if (tmpl) {
        llama_chat_message msg{"user", userPrompt.c_str()};
        std::vector<char> buf(userPrompt.size() * 2 + 256);
        int32_t n = llama_chat_apply_template(tmpl, &msg, 1, true, buf.data(), (int32_t) buf.size());
        if (n > (int32_t) buf.size()) {
            buf.resize(n);
            n = llama_chat_apply_template(tmpl, &msg, 1, true, buf.data(), (int32_t) buf.size());
        }
        if (n > 0) {
            formatted.assign(buf.data(), n);
        }
    }

    const int n_prompt = -llama_tokenize(g_vocab, formatted.c_str(), (int32_t) formatted.size(), nullptr, 0, true, true);
    std::vector<llama_token> promptTokens(n_prompt);
    if (llama_tokenize(g_vocab, formatted.c_str(), (int32_t) formatted.size(), promptTokens.data(), (int32_t) promptTokens.size(), true, true) < 0) {
        LOGE("tokenize failed");
        return env->NewStringUTF("");
    }

    const uint32_t nCtx = llama_n_ctx(g_ctx);
    if ((uint32_t) (n_prompt + maxTokens) > nCtx) {
        maxTokens = (int) nCtx - n_prompt - 1;
        if (maxTokens < 1) maxTokens = 1;
    }

    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    llama_sampler *smpl = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(smpl, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(smpl, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(smpl, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(smpl, llama_sampler_init_dist(1234));

    llama_batch_ext *batch = llama_batch_ext_init(g_ctx);
    int n_tokens = n_prompt;
    batch_set_tokens(batch, promptTokens.data(), n_prompt, 0);

    std::string result;
    int n_pos = 0;
    int n_decoded = 0;

    while (n_pos + n_tokens < n_prompt + maxTokens) {
        if (llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
            LOGE("decode failed");
            break;
        }
        n_pos += n_tokens;

        llama_token newToken = llama_sampler_sample(smpl, g_ctx, -1);
        if (llama_vocab_is_eog(g_vocab, newToken)) {
            break;
        }

        char piece[256];
        int n = llama_token_to_piece(g_vocab, newToken, piece, sizeof(piece), 0, true);
        if (n < 0) break;
        result.append(piece, n);

        batch_set_tokens(batch, &newToken, 1, n_pos);
        n_tokens = 1;
        n_decoded++;
    }

    llama_batch_ext_free(batch);
    llama_sampler_free(smpl);

    LOGI("generated %d tokens", n_decoded);
    return env->NewStringUTF(result.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_ainsx_todoassistant_LocalLlmPlugin_nativeUnload(JNIEnv *, jobject) {
    free_model();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_ainsx_todoassistant_LocalLlmPlugin_nativeIsLoaded(JNIEnv *, jobject) {
    return (g_model && g_ctx) ? JNI_TRUE : JNI_FALSE;
}
