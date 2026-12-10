// 폰 안 LLM: llama.cpp(MIT)를 감싼 얇은 JNI.
// 부르는 쪽(LocalLlm)이 한 스레드에서만 부른다. nativeAbort만 다른 스레드에서 불러도 된다.
// 글은 UTF-8 바이트로 주고받는다(JNI의 "변형 UTF-8"은 4바이트 글자와 잘린 글자를 다루지 못한다).
#include <jni.h>

#include <algorithm>
#include <atomic>
#include <cmath>
#include <cstdarg>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOG_TAG "nungil-llm"
#endif

namespace {

std::mutex g_err_mu;
std::string g_last_err;   // llama.cpp가 마지막으로 남긴 경고·오류 한 줄(실패 이유를 알려 줄 때 붙인다)

void on_log(ggml_log_level level, const char * text, void *) {
    if (level != GGML_LOG_LEVEL_WARN && level != GGML_LOG_LEVEL_ERROR) return;
    {
        std::lock_guard<std::mutex> lk(g_err_mu);
        g_last_err = text ? text : "";
        while (!g_last_err.empty() && (g_last_err.back() == '\n' || g_last_err.back() == '\r')) g_last_err.pop_back();
    }
#ifdef __ANDROID__
    __android_log_print(level == GGML_LOG_LEVEL_ERROR ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, LOG_TAG, "%s", text ? text : "");
#else
    fputs(text ? text : "", stderr);
#endif
}

std::string last_err() {
    std::lock_guard<std::mutex> lk(g_err_mu);
    return g_last_err;
}

void clear_err() {
    std::lock_guard<std::mutex> lk(g_err_mu);
    g_last_err.clear();
}

struct Llm {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    llama_batch_ext * batch = nullptr;
    int n_batch = 0;
    int n_ctx = 0;
    std::vector<llama_token> cached;   // 지금 KV(순서 0)에 들어 있는 토큰들
    std::vector<llama_token_data> cand;
    std::atomic<bool> abort{false};
};

bool abort_cb(void * data) { return static_cast<Llm *>(data)->abort.load(); }

void throw_java(JNIEnv * env, const std::string & msg) {
    std::string m = msg;
    std::string e = last_err();
    if (!e.empty()) m += " (" + e + ")";
    jclass c = env->FindClass("java/lang/IllegalStateException");
    if (c) env->ThrowNew(c, m.c_str());
}

std::string bytes_of(JNIEnv * env, jbyteArray a) {
    if (!a) return {};
    jsize n = env->GetArrayLength(a);
    std::string s(static_cast<size_t>(n), '\0');
    if (n > 0) env->GetByteArrayRegion(a, 0, n, reinterpret_cast<jbyte *>(&s[0]));
    return s;
}

std::string string_of(JNIEnv * env, jstring s) {
    if (!s) return {};
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string r = c ? c : "";
    if (c) env->ReleaseStringUTFChars(s, c);
    return r;
}

jbyteArray to_bytes(JNIEnv * env, const std::string & s) {
    jbyteArray a = env->NewByteArray(static_cast<jsize>(s.size()));
    if (a && !s.empty()) env->SetByteArrayRegion(a, 0, static_cast<jsize>(s.size()), reinterpret_cast<const jbyte *>(s.data()));
    return a;
}

bool tokenize(const Llm * L, const std::string & text, std::vector<llama_token> & out) {
    out.clear();
    if (text.empty()) return true;
    int32_t n = llama_tokenize(L->vocab, text.data(), static_cast<int32_t>(text.size()), nullptr, 0, true, true);
    if (n == INT32_MIN) return false;
    if (n < 0) n = -n;
    out.resize(static_cast<size_t>(n));
    int32_t got = llama_tokenize(L->vocab, text.data(), static_cast<int32_t>(text.size()), out.data(), n, true, true);
    if (got < 0) return false;
    out.resize(static_cast<size_t>(got));
    return true;
}

size_t common_prefix(const std::vector<llama_token> & a, const std::vector<llama_token> & b) {
    size_t n = std::min(a.size(), b.size()), i = 0;
    while (i < n && a[i] == b[i]) i++;
    return i;
}

// toks[from:]를 KV에 넣는다(이미 들어 있는 앞부분 뒤에 이어서). 마지막 토큰의 로짓을 남긴다.
// 반환: 0 성공, 2 그만둠, 그 밖 실패
int32_t decode_from(Llm * L, const std::vector<llama_token> & toks, size_t from) {
    for (size_t i = from; i < toks.size(); i += static_cast<size_t>(L->n_batch)) {
        const size_t n = std::min(static_cast<size_t>(L->n_batch), toks.size() - i);
        llama_batch_ext_clear(L->batch);
        for (size_t k = 0; k < n; k++) {
            const int32_t idx = llama_batch_ext_add_token(L->batch, 0, toks[i + k]);
            if (idx < 0) return -100 + idx;
            const llama_pos pos = static_cast<llama_pos>(i + k);
            llama_batch_ext_set_pos(L->batch, idx, &pos);
        }
        if (i + n == toks.size()) llama_batch_ext_set_output_logits(L->batch, static_cast<int32_t>(n - 1), true);
        const int32_t rc = llama_process(L->ctx, LLAMA_PROCESS_TYPE_DECODE, L->batch);
        if (rc != 0) {
            // 그만뒀거나 실패: 어디까지 들어갔는지 모르므로 KV를 비운다
            llama_memory_clear(llama_get_memory(L->ctx), true);
            L->cached.clear();
            return rc;
        }
        L->cached.insert(L->cached.end(), toks.begin() + static_cast<long>(i), toks.begin() + static_cast<long>(i + n));
    }
    return 0;
}

// 앞에 들어 있는 것 중 같은 앞부분은 두고 나머지를 지운 뒤 이어 넣는다. 반환은 decode_from과 같다
int32_t feed(Llm * L, const std::vector<llama_token> & toks) {
    size_t keep = common_prefix(L->cached, toks);
    if (keep == toks.size() && keep > 0) keep--;   // 마지막 토큰은 로짓을 얻으려고 다시 넣는다
    llama_memory_t mem = llama_get_memory(L->ctx);
    if (keep < L->cached.size()) {
        if (!llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(keep), -1)) {
            llama_memory_clear(mem, true);
            keep = 0;
        }
        L->cached.resize(keep);
    }
    return decode_from(L, toks, keep);
}

// 탐욕 선택. 문법이 있으면 가장 그럴듯한 토큰이 문법에 맞는지 먼저 보고, 아니면 전체에 문법을 씌워 고른다
llama_token pick(Llm * L, const float * logits, llama_sampler * grammar) {
    const int32_t n_vocab = llama_vocab_n_tokens(L->vocab);
    llama_token best = 0;
    for (llama_token t = 1; t < n_vocab; t++) if (logits[t] > logits[best]) best = t;
    if (!grammar) return best;
    llama_token_data one = {best, logits[best], 0.0f};
    llama_token_data_array arr1 = {&one, 1, -1, false};
    llama_sampler_apply(grammar, &arr1);
    if (std::isfinite(arr1.data[0].logit)) return best;
    L->cand.resize(static_cast<size_t>(n_vocab));
    for (llama_token t = 0; t < n_vocab; t++) L->cand[static_cast<size_t>(t)] = {t, logits[t], 0.0f};
    llama_token_data_array arr = {L->cand.data(), L->cand.size(), -1, false};
    llama_sampler_apply(grammar, &arr);
    llama_token pick = -1;
    float bl = -INFINITY;
    for (size_t k = 0; k < arr.size; k++) {
        if (std::isfinite(arr.data[k].logit) && arr.data[k].logit > bl) { bl = arr.data[k].logit; pick = arr.data[k].id; }
    }
    return pick;
}

std::string piece(const Llm * L, llama_token t) {
    char buf[256];
    int32_t n = llama_token_to_piece(L->vocab, t, buf, sizeof(buf), 0, false);
    if (n >= 0) return std::string(buf, static_cast<size_t>(n));
    std::string big(static_cast<size_t>(-n), '\0');
    n = llama_token_to_piece(L->vocab, t, &big[0], static_cast<int32_t>(big.size()), 0, false);
    return n >= 0 ? big.substr(0, static_cast<size_t>(n)) : std::string();
}

void free_llm(Llm * L) {
    if (!L) return;
    if (L->batch) llama_batch_ext_free(L->batch);
    if (L->ctx) llama_free(L->ctx);
    if (L->model) llama_model_free(L->model);
    delete L;
}

Llm * get(jlong h) { return reinterpret_cast<Llm *>(static_cast<intptr_t>(h)); }

}  // namespace

extern "C" {

JNIEXPORT void JNICALL Java_com_cortana_nungil_data_LlmNative_nativeInit(JNIEnv *, jclass) {
    static std::once_flag once;
    std::call_once(once, [] {
        llama_log_set(on_log, nullptr);
        llama_backend_init();
    });
}

JNIEXPORT jstring JNICALL Java_com_cortana_nungil_data_LlmNative_nativeSystemInfo(JNIEnv * env, jclass) {
    return env->NewStringUTF(llama_print_system_info());
}

/** 모델을 불러온다. 실패하면 IllegalStateException */
JNIEXPORT jlong JNICALL Java_com_cortana_nungil_data_LlmNative_nativeLoad(JNIEnv * env, jclass, jstring jpath, jint n_ctx, jint n_threads, jint n_threads_batch) {
    const std::string path = string_of(env, jpath);
    clear_err();
    Llm * L = new Llm();
    llama_model_params mp = llama_model_default_params();
    L->model = llama_model_load_from_file(path.c_str(), mp);
    if (!L->model) { free_llm(L); throw_java(env, "모델을 불러오지 못함"); return 0; }
    L->vocab = llama_model_get_vocab(L->model);
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = static_cast<uint32_t>(n_ctx);
    cp.n_batch = 512;
    cp.n_ubatch = 512;
    cp.n_seq_max = 1;
    cp.n_threads = n_threads;
    cp.n_threads_batch = n_threads_batch;
    cp.no_perf = true;
    cp.abort_callback = abort_cb;
    cp.abort_callback_data = L;
    L->ctx = llama_init_from_model(L->model, cp);
    if (!L->ctx) { free_llm(L); throw_java(env, "LLM 문맥을 만들지 못함"); return 0; }
    L->n_batch = static_cast<int>(llama_n_batch(L->ctx));
    L->n_ctx = static_cast<int>(llama_n_ctx(L->ctx));
    L->batch = llama_batch_ext_init(L->ctx);
    if (!L->batch || L->n_batch <= 0) { free_llm(L); throw_java(env, "LLM 배치를 만들지 못함"); return 0; }
    return static_cast<jlong>(reinterpret_cast<intptr_t>(L));
}

JNIEXPORT void JNICALL Java_com_cortana_nungil_data_LlmNative_nativeFree(JNIEnv *, jclass, jlong h) { free_llm(get(h)); }

/** 다른 스레드에서 불러도 된다: 지금 하는 계산을 멈추게 한다(다음 호출 때 풀린다) */
JNIEXPORT void JNICALL Java_com_cortana_nungil_data_LlmNative_nativeAbort(JNIEnv *, jclass, jlong h) {
    Llm * L = get(h);
    if (L) L->abort.store(true);
}

/** "설명, 매개변수 수, 학습 문맥 길이, 층 수" */
JNIEXPORT jstring JNICALL Java_com_cortana_nungil_data_LlmNative_nativeInfo(JNIEnv * env, jclass, jlong h) {
    Llm * L = get(h);
    if (!L) return env->NewStringUTF("");
    char desc[256] = {0};
    llama_model_desc(L->model, desc, sizeof(desc));
    char out[512];
    snprintf(out, sizeof(out), "%s|%llu|%d|%d|%d", desc, static_cast<unsigned long long>(llama_model_n_params(L->model)),
             llama_model_n_ctx_train(L->model), llama_model_n_layer(L->model), L->n_ctx);
    return env->NewStringUTF(out);
}

/**
 * 앞부분(시스템 지시문)을 미리 계산해 둔다. statePath가 있으면 계산한 KV를 그 파일에 두고, 다음에는 파일에서 읽는다.
 * 반환: 0 이미 들어 있음, 1 파일에서 읽음, 2 새로 계산(파일이 있으면 저장), 음수 실패(-2 그만둠)
 */
JNIEXPORT jint JNICALL Java_com_cortana_nungil_data_LlmNative_nativePrefill(JNIEnv * env, jclass, jlong h, jbyteArray jtext, jstring jstate) {
    Llm * L = get(h);
    if (!L) return -1;
    L->abort.store(false);
    clear_err();
    std::vector<llama_token> toks;
    if (!tokenize(L, bytes_of(env, jtext), toks) || toks.empty()) return -3;
    if (static_cast<int>(toks.size()) >= L->n_ctx) return -4;
    if (L->cached.size() >= toks.size() && common_prefix(L->cached, toks) == toks.size()) return 0;
    const std::string state = string_of(env, jstate);
    llama_memory_t mem = llama_get_memory(L->ctx);
    if (!state.empty()) {
        FILE * f = fopen(state.c_str(), "rb");
        if (f) {
            fclose(f);
            std::vector<llama_token> got(toks.size());
            size_t n = 0;
            llama_memory_clear(mem, true);
            L->cached.clear();
            const size_t r = llama_state_seq_load_file(L->ctx, state.c_str(), 0, got.data(), got.size(), &n);
            if (r > 0 && n == toks.size() && std::equal(got.begin(), got.end(), toks.begin())) {
                L->cached = toks;
                return 1;
            }
            llama_memory_clear(mem, true);   // 다른 지시문·모델의 파일: 버리고 새로 계산한다
            remove(state.c_str());
        }
    }
    const int32_t rc = feed(L, toks);
    if (rc != 0) return rc == 2 ? -2 : -5;
    if (!state.empty()) {
        if (llama_state_seq_save_file(L->ctx, state.c_str(), 0, toks.data(), toks.size()) == 0) remove(state.c_str());
    }
    return 2;
}

/**
 * prompt(대화 서식을 입힌 전체 글) 뒤를 이어 쓴다. grammar(GBNF)가 있으면 그 문법에 맞는 글만 나온다.
 * 같은 앞부분은 다시 계산하지 않는다. 반환: 만든 글(UTF-8). 실패하면 IllegalStateException, 그만두면 "aborted"
 */
JNIEXPORT jbyteArray JNICALL Java_com_cortana_nungil_data_LlmNative_nativeGenerate(JNIEnv * env, jclass, jlong h, jbyteArray jprompt, jstring jgrammar, jint max_tokens) {
    Llm * L = get(h);
    if (!L) { throw_java(env, "모델이 없음"); return nullptr; }
    L->abort.store(false);
    clear_err();
    std::vector<llama_token> toks;
    if (!tokenize(L, bytes_of(env, jprompt), toks) || toks.empty()) { throw_java(env, "글을 토큰으로 바꾸지 못함"); return nullptr; }
    int budget = std::min(static_cast<int>(max_tokens), L->n_ctx - static_cast<int>(toks.size()) - 1);
    if (budget <= 0) { throw_java(env, "글이 너무 김"); return nullptr; }

    llama_sampler * grammar = nullptr;
    const std::string g = string_of(env, jgrammar);
    if (!g.empty()) {
        grammar = llama_sampler_init_grammar(L->vocab, g.c_str(), "root");
        if (!grammar) { throw_java(env, "문법을 읽지 못함"); return nullptr; }
    }

    int32_t rc = feed(L, toks);
    std::string out;
    bool failed = false, aborted = rc == 2;
    if (rc != 0 && !aborted) failed = true;
    for (int i = 0; i < budget && !failed && !aborted; i++) {
        const float * logits = llama_get_logits_ith(L->ctx, -1);
        if (!logits) { failed = true; break; }
        const llama_token t = pick(L, logits, grammar);
        // 문법이 더 받을 글자가 없다: 문법을 다 채웠는데 모델에 끝 토큰이 없을 때. 만든 글이 있으면 그것으로 끝낸다
        if (t < 0) { if (out.empty()) failed = true; break; }
        if (llama_vocab_is_eog(L->vocab, t)) break;
        if (grammar) llama_sampler_accept(grammar, t);
        out += piece(L, t);
        if (L->abort.load()) { aborted = true; break; }
        // 지금까지의 토큰 뒤에 하나를 잇는다
        llama_batch_ext_clear(L->batch);
        const int32_t idx = llama_batch_ext_add_token(L->batch, 0, t);
        const llama_pos pos = static_cast<llama_pos>(L->cached.size());
        llama_batch_ext_set_pos(L->batch, idx, &pos);
        llama_batch_ext_set_output_logits(L->batch, idx, true);
        rc = llama_process(L->ctx, LLAMA_PROCESS_TYPE_DECODE, L->batch);
        if (rc != 0) {
            llama_memory_clear(llama_get_memory(L->ctx), true);
            L->cached.clear();
            if (rc == 2) aborted = true; else failed = true;
            break;
        }
        L->cached.push_back(t);
    }
    if (grammar) llama_sampler_free(grammar);
    if (aborted) { throw_java(env, "aborted"); return nullptr; }
    if (failed) { throw_java(env, "글을 만들지 못함"); return nullptr; }
    return to_bytes(env, out);
}

/** 이 글이 몇 토큰인지(지시문 길이를 재 볼 때) */
JNIEXPORT jint JNICALL Java_com_cortana_nungil_data_LlmNative_nativeCount(JNIEnv * env, jclass, jlong h, jbyteArray jtext) {
    Llm * L = get(h);
    if (!L) return -1;
    std::vector<llama_token> toks;
    return tokenize(L, bytes_of(env, jtext), toks) ? static_cast<jint>(toks.size()) : -1;
}

}  // extern "C"
