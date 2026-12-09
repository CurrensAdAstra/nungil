package com.cortana.nungil.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.audio.GlassesMic
import com.cortana.nungil.audio.PcmSource
import com.cortana.nungil.audio.PhoneMic
import com.cortana.nungil.audio.SpeechStream
import com.cortana.nungil.audio.WavWriter
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** 녹음 파일(.wav)과 받아쓰기 노트(.md) 보관함: 앱 안 notes/ 폴더 */
object NoteStore {
    private lateinit var dir: File
    fun init(c: Context) { if (!::dir.isInitialized) dir = File(c.applicationContext.filesDir, "notes").apply { mkdirs() } }
    fun file(name: String) = File(dir, File(name).name) // 경로 넘어가기 막기

    fun list(): List<Map<String, Any?>> = (dir.listFiles() ?: emptyArray())
        .filter { it.isFile && (it.name.endsWith(".wav") || it.name.endsWith(".md")) }
        .sortedByDescending { it.lastModified() }
        .map {
            mapOf(
                "name" to it.name, "kind" to (if (it.name.endsWith(".wav")) "audio" else "note"),
                "bytes" to it.length(), "modified" to it.lastModified(),
                "seconds" to (if (it.name.endsWith(".wav")) ((it.length() - 44).coerceAtLeast(0) / 32_000) else null),
                "preview" to (if (it.name.endsWith(".md")) it.readLines().drop(2).firstOrNull { l -> l.isNotBlank() }?.take(80) else null),
            )
        }

    fun read(name: String) = file(name).takeIf { it.exists() }?.readText() ?: ""
    fun delete(name: String): Boolean { sessionsAt = 0L; return file(name).delete() }
    fun append(name: String, text: String) = file(name).appendText(text)

    /** 한 번의 녹음: 같은 시각에 시작한 소리 파일(.wav)과 받아쓰기 노트(.md) 묶음 */
    class Session(val name: String, val audio: String?, val note: String?, val seconds: Long?, val preview: String?, val modified: Long)

    private var sessionsCache: List<Session> = emptyList()
    private var sessionsAt = 0L
    /** 목록을 다시 읽게 한다(녹음을 시작·끝냈을 때) */
    fun invalidate() { sessionsAt = 0L }

    /** 안경의 "지난 녹음 보기" 목록(새것부터). 화면을 그릴 때마다 불리므로 몇 초 동안은 읽어 둔 것을 쓴다 */
    fun sessions(): List<Session> {
        val t = System.currentTimeMillis()
        if (t - sessionsAt < 5_000) return sessionsCache
        sessionsAt = t
        val files = (dir.listFiles() ?: emptyArray()).filter { it.isFile && (it.name.endsWith(".wav") || it.name.endsWith(".md")) }
        // 새것부터 40개만(미리보기를 읽는 양을 줄인다). 미리보기는 노트 앞부분만 읽는다
        sessionsCache = files.groupBy { com.cortana.nungil.hud.Format.recBase(it.name) ?: it.name }.values
            .sortedByDescending { fs -> fs.maxOf { it.lastModified() } }.take(40)
            .map { fs ->
                val audio = fs.firstOrNull { it.name.endsWith(".wav") }
                val note = fs.firstOrNull { it.name.endsWith(".md") }
                val head = note?.let { f -> runCatching { f.bufferedReader().use { r -> val buf = CharArray(600); val n = r.read(buf); if (n > 0) String(buf, 0, n) else "" } }.getOrNull() }
                Session(
                    name = (note ?: audio)!!.name, audio = audio?.name, note = note?.name,
                    seconds = audio?.let { (it.length() - 44).coerceAtLeast(0) / 32_000 },
                    preview = head?.let { com.cortana.nungil.hud.Format.notePreview(it.substringBeforeLast('\n', it)) },
                    modified = fs.maxOf { it.lastModified() },
                )
            }
        return sessionsCache
    }
}

/**
 * 녹음 모드. 방식(폰 앱 설정, 기본 소리+받아쓰기): 소리만 / 소리+받아쓰기 / 받아쓰기만. 마이크(설정): 안경 / 폰.
 * 받아쓰기는 문장마다 시각과 함께 노트(.md)에 붙여 쓴다.
 */
object Recorder {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var ctx: Context
    fun init(c: Context) { ctx = c.applicationContext; NoteStore.init(ctx) }

    val METHODS = listOf("audio", "both", "text")
    val METHOD_NAMES = mapOf("audio" to "소리만", "both" to "소리+받아쓰기", "text" to "받아쓰기만")

    var running = false; private set
    var startedAt = 0L; private set
    var audioFile: String? = null; private set
    var noteFile: String? = null; private set
    var partial = ""; private set
    var status = ""; private set
    val recent = ArrayList<String>()
    /** 이번 녹음에서 받아쓴 문장 전부(안경에서 스와이프로 거슬러 볼 때 쓴다). recent는 마지막 몇 개만 */
    val lines = ArrayList<String>()
    private var wav: WavWriter? = null
    private var stream: SpeechStream? = null
    private var source: PcmSource? = null
    private val listeners = ArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }
    private fun changed() { listeners.forEach { it() }; Hub.emit("recorder", toMap()) }

    private val wavSink: (ShortArray) -> Unit = { p -> runCatching { wav?.write(p) } }

    val method get() = AppSettings.recMethod
    val useGlasses get() = AppSettings.micRecord == "glasses"

    fun toggle() = if (running) stop() else start()

    fun start() {
        if (running) return
        val base = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm-ss"))
        val m = method
        recent.clear(); lines.clear(); partial = ""; status = "시작하는 중"
        if (m != "text") {
            val name = "$base 녹음.wav"
            wav = WavWriter(NoteStore.file(name))
            audioFile = name
            val src: PcmSource = if (useGlasses) GlassesMic else PhoneMic
            source = src
            src.addSink(wavSink); src.acquire("rec")
        } else audioFile = null
        if (m != "audio") {
            val name = "$base 받아쓰기.md"
            noteFile = name
            val title = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy년 M월 d일 HH:mm"))
            NoteStore.append(name, "# 받아쓰기 $title\n\n")
            if (!useGlasses && m == "both") status = "폰 마이크로 소리+받아쓰기를 같이 하면 폰에 따라 한쪽이 안 될 수 있어요"
            stream = SpeechStream(ctx, useGlasses, { AppSettings.recLang },
                onPartial = { partial = it; changed() },
                onFinal = { t ->
                    partial = ""
                    val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
                    recent += t; while (recent.size > 8) recent.removeAt(0)
                    lines += t; while (lines.size > 1000) lines.removeAt(0)
                    changed()
                    if (AppSettings.sttFix && ChatGpt.signedIn) fix(t, recent.dropLast(1).takeLast(3)) { fixed ->
                        NoteStore.append(name, "- [$stamp] $fixed\n")
                        val i = recent.lastIndexOf(t); if (i >= 0 && fixed != t) { recent[i] = fixed; changed() }
                        val j = lines.lastIndexOf(t); if (j >= 0 && fixed != t) lines[j] = fixed
                    } else NoteStore.append(name, "- [$stamp] $t\n")
                },
                onStatus = { s -> status = s; changed() },
            ).also { it.start() }
        } else noteFile = null
        running = true
        startedAt = System.currentTimeMillis()
        NoteStore.invalidate()
        Hub.log("녹음 시작: ${METHOD_NAMES[m]}, ${if (useGlasses) "안경" else "폰"} 마이크")
        changed()
    }

    fun stop() {
        if (!running) return
        running = false
        source?.let { it.removeSink(wavSink); it.release("rec") }
        source = null
        runCatching { wav?.close() }; wav = null
        stream?.stop(); stream = null
        if (partial.isNotBlank()) noteFile?.let { NoteStore.append(it, "- (끊김) $partial\n") }
        partial = ""
        status = "저장함"
        NoteStore.invalidate()
        Hub.log("녹음 끝: ${listOfNotNull(audioFile, noteFile).joinToString(", ")}")
        changed()
    }

    /** 녹음 중 왼쪽 탭: 노트에 표시(★) */
    fun mark() {
        if (!running) return
        val stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("HH:mm:ss"))
        noteFile?.let { NoteStore.append(it, "- [$stamp] ★ 표시\n") }
        recent += "★ 표시 $stamp"; lines += "★ 표시 $stamp"; changed()
    }

    fun elapsedMs() = if (running) System.currentTimeMillis() - startedAt else 0L
    val level get() = (if (useGlasses) GlassesMic else PhoneMic).levelDb
    val receiving get() = (if (useGlasses) GlassesMic else PhoneMic).receiving

    /** 받아쓴 한 문장을 ChatGPT로 고친다(잘못 들은 말·띄어쓰기). 실패하면 원문 그대로 */
    private fun fix(text: String, context: List<String>, cb: (String) -> Unit) {
        ChatGpt.ask(
            "너는 음성인식 교정기다. 사용자가 준 한 문장은 음성인식 결과라 잘못 들은 낱말이 있을 수 있다. " +
                "앞 문장 맥락을 참고해 발음이 비슷한 잘못된 낱말과 띄어쓰기만 고치고, 뜻을 바꾸거나 덧붙이지 마라. 고친 문장 하나만 출력하라.\n앞 문장들:\n" +
                context.joinToString("\n"),
            text,
        ) { out, _ -> cb(out?.trim()?.takeIf { it.isNotBlank() && it.length < text.length * 2 + 20 } ?: text) }
    }

    /** ChatGPT로 노트 정리(요약·할 일) → 노트 끝에 붙인다 */
    fun tidy(name: String, cb: (String?) -> Unit) {
        val text = NoteStore.read(name)
        if (text.isBlank()) { cb("노트가 비어 있어요"); return }
        ChatGpt.ask(
            "다음은 회의나 강의를 받아쓴 노트다. 한국어로 정리하라: 1) 세 줄 요약 2) 핵심 내용 목록 3) 할 일(있으면). 마크다운으로, 머리글은 ### 로.",
            text.take(60_000),
        ) { out, err ->
            if (out != null) { NoteStore.append(name, "\n## 정리 (ChatGPT)\n\n$out\n"); cb(null) } else cb(err)
        }
    }

    fun toMap(): Map<String, Any?> = mapOf(
        "running" to running, "method" to method, "mic" to AppSettings.micRecord, "elapsedMs" to elapsedMs(),
        "audioFile" to audioFile, "noteFile" to noteFile, "partial" to partial, "status" to status,
        "recent" to recent.toList(), "receiving" to receiving, "levelDb" to level,
    )
}
