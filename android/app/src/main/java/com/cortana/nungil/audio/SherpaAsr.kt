package com.cortana.nungil.audio

import android.content.Context
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import com.cortana.nungil.Hub
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OnlineModelConfig
import com.k2fsa.sherpa.onnx.OnlineRecognizer
import com.k2fsa.sherpa.onnx.OnlineRecognizerConfig
import com.k2fsa.sherpa.onnx.OnlineStream
import com.k2fsa.sherpa.onnx.OnlineTransducerModelConfig
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * 폰 안에서 도는 음성인식 모델(sherpa-onnx, Apache-2.0). 인터넷 없이, 말하는 동안 중간 글자가 나온다.
 * 모델은 sherpa-onnx 공식 배포(GitHub)에서 한 번 내려받는다(압축을 풀면서 필요한 파일만 남김).
 * 이 개발 환경에서 같은 모델로 시험: 한국어 시험 문장 5개 중 4개가 거의 그대로, 1개는 한두 글자 차이.
 */
object SherpaModels {
    data class Model(
        val id: String, val lang: String, val title: String, val url: String,
        val dirInArchive: String, val encoder: String, val decoder: String, val joiner: String,
        val downloadMb: Int, val diskMb: Int,
    ) {
        val files get() = listOf(encoder, decoder, joiner, "tokens.txt")
    }

    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/"
    val ALL = listOf(
        Model("zipformer-ko", "ko", "한국어 실시간 (Zipformer)", BASE + "sherpa-onnx-streaming-zipformer-korean-2024-06-16.tar.bz2",
            "sherpa-onnx-streaming-zipformer-korean-2024-06-16",
            "encoder-epoch-99-avg-1.int8.onnx", "decoder-epoch-99-avg-1.int8.onnx", "joiner-epoch-99-avg-1.int8.onnx", 418, 130),
        Model("zipformer-en", "en", "영어 실시간 (Zipformer)", BASE + "sherpa-onnx-streaming-zipformer-en-2023-06-26.tar.bz2",
            "sherpa-onnx-streaming-zipformer-en-2023-06-26",
            "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx", "decoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
            "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx", 310, 72),
    )

    private lateinit var root: File
    fun init(c: Context) { if (!::root.isInitialized) root = File(c.applicationContext.filesDir, "asr").apply { mkdirs() } }
    fun dir(m: Model) = File(root, m.id)
    fun installed(m: Model) = File(dir(m), "ok").exists()
    /** "ko-KR" → 그 언어의 설치된 모델 */
    fun forLocale(locale: String): Model? = ALL.firstOrNull { it.lang == locale.take(2).lowercase() && installed(it) }

    // ── 내려받기(한 번에 하나) ──
    @Volatile var downloading: String? = null; private set
    @Volatile var progress = 0; private set
    @Volatile private var cancel = false
    var lastError: String? = null; private set

    fun status(): Map<String, Any?> = mapOf(
        "models" to ALL.map { mapOf("id" to it.id, "lang" to it.lang, "title" to it.title, "downloadMb" to it.downloadMb, "diskMb" to it.diskMb, "installed" to installed(it)) },
        "downloading" to downloading, "progress" to progress, "error" to lastError,
    )
    private fun emit() = Hub.emit("asrModels", status())

    fun download(id: String) {
        val m = ALL.firstOrNull { it.id == id } ?: return
        if (downloading != null) return
        downloading = id; progress = 0; cancel = false; lastError = null; emit()
        Thread({
            val r = runCatching { fetch(m) }
            downloading = null
            r.onFailure { lastError = if (cancel) "그만뒀어요" else "내려받기 실패: ${it.message}"; dir(m).deleteRecursively() }
            r.onSuccess { Hub.log("${m.title} 모델 준비됨") }
            emit()
        }, "asr-download").start()
    }

    fun cancelDownload() { cancel = true }

    fun delete(id: String) { ALL.firstOrNull { it.id == id }?.let { SherpaEngine.unload(it.id); dir(it).deleteRecursively() }; emit() }

    private fun fetch(m: Model) {
        val d = dir(m).apply { deleteRecursively(); mkdirs() }
        val c = URL(m.url).openConnection() as HttpURLConnection
        c.instanceFollowRedirects = true
        c.connectTimeout = 15_000; c.readTimeout = 60_000
        if (c.responseCode !in 200..299) error("HTTP ${c.responseCode}")
        val total = c.contentLengthLong.takeIf { it > 0 } ?: (m.downloadMb * 1_000_000L)
        var read = 0L; var lastPct = -1
        val counting = object : FilterInputStream(c.inputStream) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (cancel) error("취소")
                val n = super.read(b, off, len)
                if (n > 0) { read += n; val p = (read * 100 / total).toInt(); if (p != lastPct) { lastPct = p; progress = p; emit() } }
                return n
            }
        }
        val need = m.files.toSet()
        TarArchiveInputStream(BZip2CompressorInputStream(BufferedInputStream(counting, 1 shl 16))).use { tar ->
            while (true) {
                val e = tar.nextEntry ?: break
                val name = e.name.substringAfterLast('/')
                if (e.isDirectory || name !in need) continue
                val part = File(d, "$name.part")
                part.outputStream().use { o -> copy(tar, o) }
                if (!part.renameTo(File(d, name))) error("파일 저장 실패: $name")
            }
        }
        val missing = need.filter { !File(d, it).exists() }
        if (missing.isNotEmpty()) error("압축 안에 없음: $missing")
        File(d, "ok").writeText(m.url)
    }

    private fun copy(i: InputStream, o: java.io.OutputStream) {
        val buf = ByteArray(1 shl 16)
        while (true) { val n = i.read(buf); if (n < 0) break; o.write(buf, 0, n) }
    }
}

/** 불러온 인식기는 다시 쓰려고 보관(불러오기에 1~2초) */
object SherpaEngine {
    private val loaded = HashMap<String, OnlineRecognizer>()

    @Synchronized fun recognizer(m: SherpaModels.Model): OnlineRecognizer = loaded.getOrPut(m.id) {
        val d = SherpaModels.dir(m)
        val cfg = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = File(d, m.encoder).absolutePath,
                    decoder = File(d, m.decoder).absolutePath,
                    joiner = File(d, m.joiner).absolutePath,
                ),
                tokens = File(d, "tokens.txt").absolutePath,
                numThreads = 2,
                provider = "cpu",
            ),
            // 말이 끊긴 뒤 0.9초면 한 문장으로 끊는다(기본 1.2초보다 조금 빠르게)
            endpointConfig = EndpointConfig(
                rule1 = EndpointRule(false, 2.4f, 0.0f),
                rule2 = EndpointRule(true, 0.9f, 0.0f),
                rule3 = EndpointRule(false, 0.0f, 20.0f),
            ),
            enableEndpoint = true,
        )
        OnlineRecognizer(null, cfg)
    }

    @Synchronized fun unload(id: String) { loaded.remove(id)?.release() }
}

/**
 * sherpa 모델로 연속 인식: PCM을 받아 중간 글자(onPartial)와 문장(onFinal)을 낸다.
 * 콜백은 메인 스레드에서.
 */
class SherpaListener(
    private val model: SherpaModels.Model,
    private val source: PcmSource,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onStatus: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private val queue = ArrayBlockingQueue<ShortArray>(400)
    @Volatile private var running = false
    private var worker: Thread? = null
    private val tag = "sherpa-${System.identityHashCode(this)}"
    private val sink: (ShortArray) -> Unit = { p -> if (!queue.offer(p)) { queue.poll(); queue.offer(p) } }

    fun start() {
        if (running) return
        running = true
        onStatus("모델 불러오는 중")
        worker = Thread({
            val rec = runCatching { SherpaEngine.recognizer(model) }.getOrElse { e ->
                main.post { onStatus("모델을 불러오지 못함: ${e.message}") }; running = false; return@Thread
            }
            var stream: OnlineStream = rec.createStream("")
            source.addSink(sink); source.acquire(tag)
            main.post { onStatus("듣는 중") }
            var last = ""
            while (running) {
                val p = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
                val f = FloatArray(p.size) { p[it] / 32768f }
                stream.acceptWaveform(f, 16_000)
                while (rec.isReady(stream)) rec.decode(stream)
                val text = tidy(rec.getResult(stream).text)
                if (text != last) { last = text; if (text.isNotBlank()) main.post { onPartial(text) } }
                if (rec.isEndpoint(stream)) {
                    if (text.isNotBlank()) main.post { onFinal(text) }
                    rec.reset(stream); last = ""
                }
            }
            source.removeSink(sink); source.release(tag)
            stream.release()
        }, "sherpa-asr").apply { start() }
    }

    fun stop() { running = false; queue.clear() }

    /** 영어 모델은 대문자로만 낸다 → 문장 첫 글자만 크게 */
    private fun tidy(s: String): String {
        val t = s.trim()
        if (model.lang != "en" || t.isEmpty()) return t
        val low = t.lowercase().replace(Regex("\\bi\\b"), "I")
        return low.replaceFirstChar { it.uppercase() }
    }
}
