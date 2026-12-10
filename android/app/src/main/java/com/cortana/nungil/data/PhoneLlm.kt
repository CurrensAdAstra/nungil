package com.cortana.nungil.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.Brain
import java.io.File
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.time.LocalDateTime
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger

/**
 * 폰 안 LLM 모델(GGUF) 받기·고르기·지우기. 한 번에 하나만 받는다.
 * 받다가 끊기면 이어 받는다(Range). 다 받으면 크기와 SHA-256을 원본과 견준 뒤에만 쓴다.
 */
object LlmModels {
    data class Model(
        val id: String,
        val title: String,
        val note: String,
        val url: String,
        val file: String,
        val bytes: Long,
        val sha256: String,
        val license: String,
        /** 라이선스가 요구하는 표시(Kanana: "Powered by Kanana") */
        val credit: String = "",
    )

    val ALL = listOf(
        Model(
            id = "qwen3-1.7b", title = "Qwen3 1.7B", note = "추천 · 빠름",
            url = "https://huggingface.co/bartowski/Qwen_Qwen3-1.7B-GGUF/resolve/main/Qwen_Qwen3-1.7B-Q4_K_M.gguf",
            file = "Qwen_Qwen3-1.7B-Q4_K_M.gguf", bytes = 1_282_439_584L,
            sha256 = "72c5c3cb38fa32d5256e2fe30d03e7a64c6c79e668ad84057e3bd66e250b24fb", license = "Apache-2.0",
        ),
        Model(
            id = "kanana2-3b", title = "Kanana-2 3B", note = "한국어에 강함 · 느림",
            url = "https://huggingface.co/DKTechin/kanana/resolve/main/kanana-2-3b-instruct-Q4_K_M.gguf",
            file = "kanana-2-3b-instruct-Q4_K_M.gguf", bytes = 2_161_793_408L,
            sha256 = "48e5f32692387a07e11bcc75d12327b7232998b560bbabf3ced41f7df2647610", license = "Kanana Open License",
            credit = "Powered by Kanana",
        ),
    )

    private lateinit var root: File
    fun init(c: Context) { if (!::root.isInitialized) root = File(c.applicationContext.filesDir, "llm").apply { mkdirs() } }
    val ready get() = ::root.isInitialized
    fun dir(): File = root
    fun file(m: Model) = File(root, m.file)
    private fun part(m: Model) = File(root, m.file + ".part")
    private fun okMark(m: Model) = File(root, m.file + ".ok")
    fun installed(m: Model) = ::root.isInitialized && okMark(m).exists() && file(m).length() == m.bytes
    fun byId(id: String) = ALL.firstOrNull { it.id == id }

    /** 지금 쓸 모델: 고른 것이 받아져 있으면 그것, 아니면 받아 둔 첫 모델 */
    fun current(): Model? {
        if (!::root.isInitialized) return null
        byId(AppSettings.llmModel)?.takeIf { installed(it) }?.let { return it }
        return ALL.firstOrNull { installed(it) }
    }

    /** 지시문 KV를 둘 파일(모델과 지시문마다 하나) */
    fun stateFile(m: Model, key: String) = File(root, "${m.id}-$key.kv")

    // ── 받기 ──
    @Volatile var downloading: String? = null; private set
    @Volatile var progress = 0; private set
    @Volatile var phase = ""; private set
    @Volatile private var cancel = false
    @Volatile var lastError: String? = null; private set

    fun status(): Map<String, Any?> = mapOf(
        "supported" to PhoneLlm.supported, "reason" to PhoneLlm.unsupportedReason,
        "engine" to AppSettings.assistEngine,
        "selected" to (current()?.id ?: ""), "loaded" to PhoneLlm.loadedId, "busy" to PhoneLlm.busy,
        "models" to ALL.map {
            mapOf(
                "id" to it.id, "title" to it.title, "note" to it.note, "mb" to it.bytes / 1_000_000,
                "installed" to installed(it), "partMb" to (if (::root.isInitialized) part(it).length() / 1_000_000 else 0L),
                "license" to it.license, "credit" to it.credit,
            )
        },
        "downloading" to downloading, "progress" to progress, "phase" to phase, "error" to lastError,
        "lastMs" to PhoneLlm.lastMs, "lastOut" to PhoneLlm.lastOut,
    )
    private var lastEmit = 0L
    fun emit() { lastEmit = System.currentTimeMillis(); Hub.emit("llm", status()) }

    fun select(id: String) {
        val m = byId(id)?.takeIf { installed(it) } ?: return
        AppSettings.llmModel = m.id
        if (PhoneLlm.loadedId != m.id) PhoneLlm.unload()
        Hub.log("폰 안 LLM 모델 선택: ${m.title}")
        emit()
    }

    fun download(id: String) {
        val m = byId(id) ?: return
        if (downloading != null || installed(m)) return
        downloading = id; progress = 0; phase = "받는 중"; cancel = false; lastError = null; emit()
        Thread({
            val r = runCatching { fetch(m) }
            downloading = null; phase = ""
            r.onFailure { e ->
                lastError = if (cancel) "그만뒀어요. 다시 받으면 이어서 받아요." else "받지 못했어요: ${e.message}"
                Hub.log("폰 안 LLM 모델 받기 실패: ${e.message}")
            }
            r.onSuccess {
                if (AppSettings.llmModel.isBlank() || byId(AppSettings.llmModel)?.let { s -> !installed(s) } == true) AppSettings.llmModel = m.id
                Hub.log("폰 안 LLM 모델 준비됨: ${m.title}")
            }
            emit()
        }, "llm-download").start()
    }

    fun cancelDownload() { cancel = true }

    fun delete(id: String) {
        val m = byId(id) ?: return
        if (downloading == id) return
        if (PhoneLlm.loadedId == m.id) PhoneLlm.unload()
        file(m).delete(); part(m).delete(); okMark(m).delete()
        root.listFiles()?.filter { it.name.startsWith("${m.id}-") && it.name.endsWith(".kv") }?.forEach { it.delete() }
        if (AppSettings.llmModel == m.id) AppSettings.llmModel = ALL.firstOrNull { it.id != m.id && installed(it) }?.id ?: ""
        Hub.log("폰 안 LLM 모델 지움: ${m.title}")
        emit()
    }

    @Suppress("DEPRECATION")
    private fun fetch(m: Model) {
        val part = part(m)
        if (part.length() > m.bytes) part.delete()
        var have = part.length()
        val need = (m.bytes - have) + 64L * 1024 * 1024
        if (root.usableSpace < need) error("저장 공간이 모자라요(${need / 1_000_000}MB 필요)")
        if (have < m.bytes) {
            var url = m.url
            var hops = 0
            var conn: HttpURLConnection
            while (true) {
                conn = URL(url).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects = false   // 넘겨받는 곳에도 Range를 다시 붙이려고 직접 따라간다
                conn.connectTimeout = 15_000; conn.readTimeout = 60_000
                conn.setRequestProperty("User-Agent", "Nungil")
                if (have > 0) conn.setRequestProperty("Range", "bytes=$have-")
                val code = conn.responseCode
                if (code in 300..399) {
                    val loc = conn.getHeaderField("Location") ?: error("HTTP $code")
                    conn.disconnect()
                    url = URL(URL(url), loc).toString()
                    if (++hops > 8) error("주소를 너무 많이 넘겨받았어요")
                    continue
                }
                if (code == 416 && have > 0) { conn.disconnect(); part.delete(); have = 0; continue }   // 이어 받을 수 없음 → 처음부터
                if (code == 200 && have > 0) have = 0                                                    // 이어 받기를 안 받아 줌 → 처음부터
                if (code != 200 && code != 206) { conn.disconnect(); error("HTTP $code") }
                break
            }
            try {
                RandomAccessFile(part, "rw").use { raf ->
                    raf.setLength(have); raf.seek(have)
                    conn.inputStream.use { inp ->
                        val buf = ByteArray(1 shl 16)
                        var got = have
                        while (true) {
                            if (cancel) error("취소")
                            val n = inp.read(buf)
                            if (n < 0) break
                            raf.write(buf, 0, n); got += n
                            val p = (got * 100 / m.bytes).toInt().coerceIn(0, 100)
                            if (p != progress) { progress = p; emit() }
                        }
                    }
                }
            } finally { conn.disconnect() }
        }
        if (part.length() != m.bytes) error("받은 크기가 달라요(${part.length()} / ${m.bytes}). 다시 받으면 이어서 받아요.")
        phase = "확인 중"; progress = 0; emit()
        val md = MessageDigest.getInstance("SHA-256")
        part.inputStream().use { inp ->
            val buf = ByteArray(1 shl 20)
            var read = 0L
            while (true) {
                if (cancel) error("취소")
                val n = inp.read(buf)
                if (n < 0) break
                md.update(buf, 0, n); read += n
                val p = (read * 100 / m.bytes).toInt()
                if (p != progress && System.currentTimeMillis() - lastEmit > 300) { progress = p; emit() }
            }
        }
        val sha = md.digest().joinToString("") { "%02x".format(it) }
        if (!sha.equals(m.sha256, ignoreCase = true)) { part.delete(); error("받은 파일이 원본과 달라요(SHA-256). 다시 받아 주세요.") }
        if (!part.renameTo(file(m))) error("파일을 저장하지 못했어요")
        okMark(m).writeText(m.sha256)
    }
}

/**
 * 폰 안 LLM(llama.cpp). 모든 계산은 스레드 하나에서 차례로 한다. 답(cb)은 메인 스레드에서.
 *  - warm: 듣기 시작할 때 모델을 불러 두고 지시문을 미리 계산해 둔다(말하는 동안)
 *  - command: 받아쓴 말 → 정해진 JSON 하나(Brain.GRAMMAR)
 *  - answer: 그냥 질문에 짧은 답(ChatGPT를 쓸 수 없을 때)
 * 3분 동안 쓰지 않으면 모델을 내려놓아 메모리를 돌려준다(지시문 KV는 파일로 남아 다음엔 빨리 연다).
 */
object PhoneLlm {
    private const val CTX = 2048
    private const val IDLE_MS = 3 * 60_000L
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "phone-llm").apply { isDaemon = true } }
    private val main by lazy { Handler(Looper.getMainLooper()) }
    @Volatile private var llama: Llama? = null
    @Volatile var loadedId = ""; private set
    @Volatile var busy = false; private set
    @Volatile var lastMs = 0L; private set
    @Volatile var lastOut = ""; private set
    @Volatile private var lastUse = 0L
    private val seq = AtomicInteger(0)
    @Volatile private var abortedUpTo = 0

    /** 이 폰에서 못 돌리는 이유(돌릴 수 있으면 null). 라이브러리는 이 폰의 CPU가 dotprod·i8mm·fp16을 가질 때만 연다 */
    val unsupportedReason: String? by lazy { probe() }
    val supported get() = unsupportedReason == null

    /** 모델이 받아져 있고 이 폰에서 돌릴 수 있다 */
    fun ready() = LlmModels.ready && LlmModels.current() != null && supported

    private fun probe(): String? {
        val arch = System.getProperty("os.arch") ?: ""
        if (arch != "aarch64" && arch != "arm64") return "64비트 ARM 폰에서만 돌아가요($arch)"
        val feats = runCatching {
            File("/proc/cpuinfo").readLines().filter { it.startsWith("Features") }.flatMap { it.substringAfter(':').trim().split(' ') }.toSet()
        }.getOrDefault(emptySet())
        if (feats.isEmpty()) return "CPU 기능을 읽지 못했어요"
        val miss = listOf("asimddp" to "dotprod", "i8mm" to "i8mm", "asimdhp" to "fp16").filter { it.first !in feats }.map { it.second }
        if (miss.isNotEmpty()) return "이 폰의 CPU에 없는 기능이 있어요(${miss.joinToString()})"
        return runCatching { Llama.loadLibrary(); null }.getOrElse { "LLM 라이브러리를 열지 못했어요: ${it.message}" }
    }

    /** 큰 코어 수(최대 클럭의 70% 넘는 코어), 2~4개 */
    private val threads: Int by lazy {
        val n = Runtime.getRuntime().availableProcessors()
        val freqs = (0 until n).mapNotNull { i -> runCatching { File("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq").readText().trim().toLong() }.getOrNull() }
        val big = if (freqs.size == n && freqs.isNotEmpty()) freqs.count { it * 10 >= freqs.max() * 7 } else n / 2
        big.coerceIn(2, 4).coerceAtMost(maxOf(1, n - 1))
    }

    private fun ensure(m: LlmModels.Model): Llama {
        llama?.let { if (loadedId == m.id) return it; unloadNow("모델을 바꿈") }
        val t0 = System.nanoTime()
        val l = Llama.open(LlmModels.file(m).path, CTX, threads, threads)
        llama = l; loadedId = m.id
        Hub.log("폰 안 LLM: ${m.title} 불러옴 (${(System.nanoTime() - t0) / 1_000_000}ms, 스레드 $threads)")
        main.post { LlmModels.emit() }
        return l
    }

    private fun key(s: String) = MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).take(6).joinToString("") { "%02x".format(it) }

    /** 지시문 KV: 처음 한 번 계산해 파일로 두고, 다음부터는 파일에서 읽는다(지시문이 바뀌면 옛 파일은 지운다) */
    private fun prefill(l: Llama, m: LlmModels.Model, prefix: String, alive: () -> Boolean) {
        if (!alive()) throw IllegalStateException("aborted")
        val f = LlmModels.stateFile(m, key(prefix))
        LlmModels.dir().listFiles()?.filter { it.name.startsWith("${m.id}-") && it.name.endsWith(".kv") && it.name != f.name }?.forEach { it.delete() }
        val t0 = System.nanoTime()
        val r = l.prefill(prefix, f.path)
        val ms = (System.nanoTime() - t0) / 1_000_000
        when {
            r == 2 -> Hub.log("폰 안 LLM: 지시문 계산 ${ms}ms (다음부터는 파일에서 읽음)")
            r == 1 -> Hub.log("폰 안 LLM: 지시문을 파일에서 읽음 ${ms}ms")
            r == -2 -> throw IllegalStateException("aborted")
            r < 0 -> throw IllegalStateException("지시문을 계산하지 못했어요($r)")
        }
    }

    private fun job(what: String, block: (Llama, LlmModels.Model, () -> Boolean) -> String, cb: ((String?, String?) -> Unit)?) {
        val m = LlmModels.current()
        if (m == null || !supported) { cb?.let { main.post { it(null, unsupportedReason ?: "폰 안 LLM 모델이 없어요") } }; return }
        val id = seq.incrementAndGet()
        val alive = { id > abortedUpTo }
        main.removeCallbacks(idle)
        exec.execute {
            busy = true; lastUse = System.nanoTime()
            val t0 = System.nanoTime()
            val r = runCatching { if (!alive()) throw IllegalStateException("aborted"); block(ensure(m), m, alive) }
            val ms = (System.nanoTime() - t0) / 1_000_000
            busy = false; lastUse = System.nanoTime()
            r.onSuccess { if (cb != null) { lastMs = ms; lastOut = it.take(300); Hub.log("폰 안 LLM: $what ${ms}ms → ${it.take(200)}") } }
            r.onFailure { e -> if (e.message != "aborted") Hub.log("폰 안 LLM: $what 실패 ${e.message}") }
            main.post {
                main.removeCallbacks(idle); main.postDelayed(idle, IDLE_MS)
                if (cb != null) r.fold({ cb(it, null) }, { e -> cb(null, if (e.message == "aborted") "그만뒀어요" else e.message ?: e.toString()) })
                LlmModels.emit()
            }
        }
    }

    /** 듣기 시작할 때 부른다: 말하는 동안 모델을 불러 두고 지시문을 계산해 둔다 */
    fun warm() { if (ready()) job("준비", { l, m, alive -> prefill(l, m, Brain.systemPrefix(), alive); "" }, null) }

    /** 받아쓴 말 → JSON 한 줄(Brain.GRAMMAR). previous = 바로 앞에 한 말 */
    fun command(q: String, previous: String?, cb: (String?, String?) -> Unit) = job("명령", { l, m, alive ->
        prefill(l, m, Brain.systemPrefix(), alive)
        if (!alive()) throw IllegalStateException("aborted")
        l.generate(Brain.commandPrompt(q, previous), Brain.GRAMMAR, 256)
    }, cb)

    /** 그냥 질문에 짧게. history = 바로 앞에 주고받은 말(이어지는 대화) */
    fun answer(q: String, now: LocalDateTime, history: List<Pair<String, String>>, cb: (String?, String?) -> Unit) = job("답", { l, _, _ ->
        Brain.cleanAnswer(l.generate(Brain.answerPrompt(q, now, history), null, 200))
    }, cb)

    /** 지금 하는 계산과 기다리는 일을 그만둔다(아무 스레드에서나) */
    fun abort() { abortedUpTo = seq.get(); llama?.abort() }

    private val idle = Runnable {
        exec.execute { if (!busy && System.nanoTime() - lastUse >= (IDLE_MS - 1_000) * 1_000_000) unloadNow("3분 동안 쓰지 않음") }
    }

    /** 모델을 내려놓는다(고른 모델을 바꾸거나 지울 때, 오래 쓰지 않을 때) */
    fun unload() { abort(); exec.execute { unloadNow("내려놓음") } }

    private fun unloadNow(why: String) {
        val l = llama ?: return
        llama = null; loadedId = ""
        l.close()
        Hub.log("폰 안 LLM: 모델을 내려놓음($why)")
        main.post { LlmModels.emit() }
    }
}
