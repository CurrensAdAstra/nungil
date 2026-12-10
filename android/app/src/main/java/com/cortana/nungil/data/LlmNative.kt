package com.cortana.nungil.data

/**
 * llama.cpp(MIT)를 감싼 JNI 함수들(libnungil_llm.so, cpp/llm_jni.cpp). 글은 UTF-8 바이트로 주고받는다.
 * 실패하면 IllegalStateException(그만두게 했으면 메시지 "aborted").
 */
object LlmNative {
    @JvmStatic external fun nativeInit()
    @JvmStatic external fun nativeSystemInfo(): String
    @JvmStatic external fun nativeLoad(path: String, nCtx: Int, nThreads: Int, nThreadsBatch: Int): Long
    @JvmStatic external fun nativeFree(h: Long)
    @JvmStatic external fun nativeAbort(h: Long)
    @JvmStatic external fun nativeInfo(h: Long): String
    @JvmStatic external fun nativePrefill(h: Long, text: ByteArray, statePath: String?): Int
    @JvmStatic external fun nativeGenerate(h: Long, prompt: ByteArray, grammar: String?, maxTokens: Int): ByteArray
    @JvmStatic external fun nativeCount(h: Long, text: ByteArray): Int
}

/**
 * 불러온 모델 하나. generate·prefill은 한 스레드에서만 부른다. abort는 아무 스레드에서나(지금 계산을 멈춘다).
 */
class Llama private constructor(private var h: Long) : AutoCloseable {
    companion object {
        @Volatile private var libLoaded = false

        /** path == null → 앱에 든 libnungil_llm.so. 한 번만 연다 */
        @Synchronized fun loadLibrary(path: String? = null) {
            if (libLoaded) return
            if (path == null) System.loadLibrary("nungil_llm") else System.load(path)
            LlmNative.nativeInit()
            libLoaded = true
        }

        fun systemInfo(): String = LlmNative.nativeSystemInfo()

        fun open(model: String, nCtx: Int, threads: Int, threadsBatch: Int): Llama = Llama(LlmNative.nativeLoad(model, nCtx, threads, threadsBatch))
    }

    val isOpen get() = h != 0L

    /** "설명|매개변수 수|학습 문맥|층 수|문맥" */
    fun info(): String = if (h == 0L) "" else LlmNative.nativeInfo(h)

    /**
     * 앞부분을 미리 계산해 둔다(statePath가 있으면 파일에 두고 다음엔 읽는다).
     * 반환: 0 이미 들어 있음, 1 파일에서 읽음, 2 새로 계산함, 음수 실패(-2 그만둠)
     */
    fun prefill(text: String, statePath: String?): Int = LlmNative.nativePrefill(check(), text.toByteArray(Charsets.UTF_8), statePath)

    /** prompt(대화 서식을 입힌 전체 글)을 이어 쓴다. grammar(GBNF)가 있으면 그 형식만 나온다 */
    fun generate(prompt: String, grammar: String?, maxTokens: Int): String =
        String(LlmNative.nativeGenerate(check(), prompt.toByteArray(Charsets.UTF_8), grammar, maxTokens), Charsets.UTF_8)

    fun count(text: String): Int = LlmNative.nativeCount(check(), text.toByteArray(Charsets.UTF_8))

    @Synchronized fun abort() { if (h != 0L) LlmNative.nativeAbort(h) }

    @Synchronized override fun close() { if (h != 0L) { LlmNative.nativeFree(h); h = 0L } }

    private fun check(): Long = h.takeIf { it != 0L } ?: throw IllegalStateException("모델이 닫혔음")
}
