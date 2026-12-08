package com.cortana.nungil.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.audio.SpeechStream
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions

/**
 * 실시간 번역(번역 모드).
 *  1) 듣기: 폰 마이크 + 안드로이드 음성인식(가능하면 기기 안 모델). 끝나면 바로 다시 듣는다.
 *  2) 바로 번역: ML Kit 기기 안 번역(인터넷 없이, 말하는 중간 글자도 번역해서 즉시 보여 줌)
 *  3) 다듬기(선택): 문장이 끝나면 ChatGPT(구독 로그인)로 더 자연스러운 번역으로 바꿔 끼운다.
 * 마이크는 설정으로 고른다(폰 / 안경).
 */
object TranslateSession {
    data class Line(val id: Int, val source: String, val quick: String, val refined: String? = null)

    /** 화면에 보일 언어 이름(ML Kit 코드 → 한국어) */
    val LANGS = linkedMapOf("ko" to "한국어", "en" to "영어", "ja" to "일본어", "zh" to "중국어", "es" to "스페인어", "fr" to "프랑스어", "de" to "독일어", "vi" to "베트남어")
    /** 음성인식 로캘 */
    private val LOCALE = mapOf("ko" to "ko-KR", "en" to "en-US", "ja" to "ja-JP", "zh" to "zh-CN", "es" to "es-ES", "fr" to "fr-FR", "de" to "de-DE", "vi" to "vi-VN")

    private val main = Handler(Looper.getMainLooper())
    private lateinit var ctx: Context
    fun init(c: Context) { ctx = c.applicationContext }

    var running = false; private set
    var paused = false; private set
    var status = "꺼짐"; private set
    var partial = ""; private set
    var partialQuick = ""; private set
    val lines = ArrayList<Line>()
    private var nextId = 1
    private var translator: Translator? = null
    private var translatorKey = ""
    private var modelReady = false
    private val listeners = ArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }
    private fun changed() { listeners.forEach { it() }; Hub.emit("translate", toMap()) }

    val src get() = AppSettings.transSrc
    val dst get() = AppSettings.transDst

    fun start() {
        if (running) return
        running = true; paused = false
        ensureTranslator()
        listen()
        changed()
    }

    fun stop() {
        running = false
        stream?.stop(); stream = null
        status = "꺼짐"; partial = ""; partialQuick = ""
        changed()
    }

    fun togglePause() {
        if (!running) { start(); return }
        paused = !paused
        if (paused) { stream?.stop(); stream = null; status = "멈춤" } else listen()
        changed()
    }

    /** 말하는 쪽과 듣는 쪽 언어를 맞바꾼다(대화할 때) */
    fun swap() {
        val a = AppSettings.transSrc
        AppSettings.transSrc = AppSettings.transDst
        AppSettings.transDst = a
        ensureTranslator()
        if (running && !paused) listen()
        changed()
    }

    fun clear() { lines.clear(); partial = ""; partialQuick = ""; changed() }

    fun languagesChanged() {
        ensureTranslator()
        if (running && !paused) listen()
        changed()
    }

    // ── 번역기(ML Kit) ──
    private fun ensureTranslator() {
        val key = "$src>$dst"
        if (key == translatorKey && translator != null) return
        translator?.close()
        translatorKey = key; modelReady = false
        val t = Translation.getClient(TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(dst).build())
        translator = t
        status = "번역 모델 준비 중"
        t.downloadModelIfNeeded(DownloadConditions.Builder().build())
            .addOnSuccessListener { if (translator === t) { modelReady = true; if (status.startsWith("번역 모델")) status = "듣는 중"; changed() } }
            .addOnFailureListener { e -> if (translator === t) { status = "번역 모델을 받지 못함: ${e.message}"; changed() } }
        changed()
    }

    private fun quick(text: String, cb: (String) -> Unit) {
        val t = translator
        if (t == null || !modelReady || text.isBlank()) { cb(""); return }
        t.translate(text).addOnSuccessListener { cb(it) }.addOnFailureListener { cb("") }
    }

    // ── 듣기: 폰 마이크 또는 안경 마이크(설정) ──
    private var stream: SpeechStream? = null

    private fun listen() {
        stream?.stop()
        val st = SpeechStream(ctx, AppSettings.micTranslate == "glasses", { LOCALE[src] ?: src },
            onPartial = { text ->
                if (text != partial) {
                    partial = text
                    quick(text) { q -> if (partial == text) { partialQuick = q; changed() } }
                    changed()
                }
            },
            onFinal = { text -> partial = ""; partialQuick = ""; commit(text); changed() },
            onStatus = { s -> if (modelReady || !s.startsWith("듣는")) { status = s; changed() } },
        )
        stream = st
        st.start()
    }

    private fun commit(text: String) {
        val id = nextId++
        lines += Line(id, text, "")
        while (lines.size > 12) lines.removeAt(0)
        quick(text) { q -> update(id) { it.copy(quick = q) } }
        refine(id, text)
    }

    private fun update(id: Int, f: (Line) -> Line) {
        val i = lines.indexOfFirst { it.id == id }
        if (i >= 0) { lines[i] = f(lines[i]); changed() }
    }

    // ── 다듬기(ChatGPT 구독, 선택) ──
    private fun refine(id: Int, text: String) {
        if (!ChatGpt.signedIn) return
        val context = lines.takeLast(4).dropLast(1).joinToString("\n") { it.source }
        val instr = "Translate the user's spoken ${LANGS[src] ?: src} into natural ${LANGS[dst] ?: dst} for subtitles on smart glasses. " +
            "Output only the translation, one short line. Earlier lines for context (do not translate them):\n$context"
        ChatGpt.ask(instr, text) { out, err ->
            if (out != null && out.isNotBlank()) update(id) { it.copy(refined = out.trim()) }
            else if (err != null) Hub.log("번역 다듬기 실패: $err")
        }
    }

    fun toMap(): Map<String, Any?> = mapOf(
        "running" to running, "paused" to paused, "status" to status, "src" to src, "dst" to dst,
        "partial" to partial, "partialQuick" to partialQuick, "refine" to ChatGpt.signedIn, "mic" to AppSettings.micTranslate,
        "lines" to lines.takeLast(8).map { mapOf("source" to it.source, "quick" to it.quick, "refined" to it.refined) },
    )
}
