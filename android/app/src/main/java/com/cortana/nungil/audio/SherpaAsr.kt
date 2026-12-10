package com.cortana.nungil.audio

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.data.AppSettings
import com.k2fsa.sherpa.onnx.EndpointConfig
import com.k2fsa.sherpa.onnx.EndpointRule
import com.k2fsa.sherpa.onnx.FeatureConfig
import com.k2fsa.sherpa.onnx.OfflineModelConfig
import com.k2fsa.sherpa.onnx.OfflineRecognizer
import com.k2fsa.sherpa.onnx.OfflineRecognizerConfig
import com.k2fsa.sherpa.onnx.OfflineSenseVoiceModelConfig
import com.k2fsa.sherpa.onnx.OfflineWhisperModelConfig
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
import kotlin.math.sqrt

/**
 * 폰 안에서 도는 음성인식 모델(sherpa-onnx, Apache-2.0). 인터넷 없이 동작한다.
 *  - SenseVoice Small: 초고속 비자기회귀 모델(한·영·일·중 다국어, Zipformer보다 훨씬 빠름)
 *  - Whisper Tiny / Base: 다국어 모델(가벼움 / 정확도 균형)
 *  - Zipformer: 실시간 스트리밍 모델(한국어 / 영어)
 * 모델은 sherpa-onnx 공식 배포(GitHub)에서 한 번 내려받는다(압축을 풀면서 필요한 파일만 남김).
 */
object SherpaModels {
    enum class Kind { SENSE_VOICE, WHISPER, ZIPFORMER }

    data class Model(
        val id: String,
        val kind: Kind,
        /** "ko", "en", "multi" (ko/en/ja/zh 등 다국어) */
        val lang: String,
        val title: String,
        val speed: String,
        val url: String,
        val files: List<String>,
        val tokens: String,
        val downloadMb: Int,
        val diskMb: Int,
        val encoder: String = "",
        val decoder: String = "",
        val joiner: String = "",
        val singleModel: String = "",
    )

    private const val BASE = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/"
    private val SENSE_LANGS = setOf("ko", "en", "ja", "zh")

    val ALL = listOf(
        Model(
            id = "sensevoice-multi", kind = Kind.SENSE_VOICE, lang = "multi",
            title = "SenseVoice Small (한·영·일·중)", speed = "초고속 · 추천",
            url = BASE + "sherpa-onnx-sense-voice-zh-en-ja-ko-yue-int8-2024-07-17.tar.bz2",
            files = listOf("model.int8.onnx", "tokens.txt"), tokens = "tokens.txt",
            downloadMb = 156, diskMb = 228, singleModel = "model.int8.onnx",
        ),
        Model(
            id = "whisper-tiny", kind = Kind.WHISPER, lang = "multi",
            title = "Whisper Tiny (다국어)", speed = "가벼움 · 빠름",
            url = BASE + "sherpa-onnx-whisper-tiny.tar.bz2",
            files = listOf("tiny-encoder.int8.onnx", "tiny-decoder.int8.onnx", "tiny-tokens.txt"),
            tokens = "tiny-tokens.txt", downloadMb = 111, diskMb = 99,
            encoder = "tiny-encoder.int8.onnx", decoder = "tiny-decoder.int8.onnx",
        ),
        Model(
            id = "whisper-base", kind = Kind.WHISPER, lang = "multi",
            title = "Whisper Base (다국어)", speed = "균형",
            url = BASE + "sherpa-onnx-whisper-base.tar.bz2",
            files = listOf("base-encoder.int8.onnx", "base-decoder.int8.onnx", "base-tokens.txt"),
            tokens = "base-tokens.txt", downloadMb = 198, diskMb = 153,
            encoder = "base-encoder.int8.onnx", decoder = "base-decoder.int8.onnx",
        ),
        Model(
            id = "zipformer-ko", kind = Kind.ZIPFORMER, lang = "ko",
            title = "Zipformer 한국어", speed = "실시간 스트리밍",
            url = BASE + "sherpa-onnx-streaming-zipformer-korean-2024-06-16.tar.bz2",
            files = listOf("encoder-epoch-99-avg-1.int8.onnx", "decoder-epoch-99-avg-1.int8.onnx", "joiner-epoch-99-avg-1.int8.onnx", "tokens.txt"),
            tokens = "tokens.txt", downloadMb = 418, diskMb = 130,
            encoder = "encoder-epoch-99-avg-1.int8.onnx", decoder = "decoder-epoch-99-avg-1.int8.onnx", joiner = "joiner-epoch-99-avg-1.int8.onnx",
        ),
        Model(
            id = "zipformer-en", kind = Kind.ZIPFORMER, lang = "en",
            title = "Zipformer 영어", speed = "실시간 스트리밍",
            url = BASE + "sherpa-onnx-streaming-zipformer-en-2023-06-26.tar.bz2",
            files = listOf("encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx", "decoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx", "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx", "tokens.txt"),
            tokens = "tokens.txt", downloadMb = 310, diskMb = 72,
            encoder = "encoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx", decoder = "decoder-epoch-99-avg-1-chunk-16-left-128.int8.onnx", joiner = "joiner-epoch-99-avg-1-chunk-16-left-128.int8.onnx",
        ),
    )

    private lateinit var root: File
    fun init(c: Context) { if (!::root.isInitialized) root = File(c.applicationContext.filesDir, "asr").apply { mkdirs() } }
    fun dir(m: Model) = File(root, m.id)
    fun installed(m: Model) = ::root.isInitialized && File(dir(m), "ok").exists()

    fun supportsLocale(m: Model, locale: String): Boolean {
        val code = locale.take(2).lowercase()
        return when (m.kind) {
            Kind.WHISPER -> true
            Kind.SENSE_VOICE -> code in SENSE_LANGS
            Kind.ZIPFORMER -> m.lang == code
        }
    }

    /** 사용자가 고른 모델(설치되어 있고 언어를 지원하면 우선) → 아니면 설치된 것 중 가장 빠른 모델(ALL 순서) */
    fun forLocale(locale: String, preferredId: String = AppSettings.sherpaModel): Model? {
        if (preferredId.isNotBlank()) {
            ALL.firstOrNull { it.id == preferredId && installed(it) && supportsLocale(it, locale) }?.let { return it }
        }
        return ALL.firstOrNull { installed(it) && supportsLocale(it, locale) }
    }

    /** 지금 쓰려는 모델 ID(직접 고른 모델이 설치돼 있으면 그것, 아니면 설치된 첫 모델) */
    fun activeId(): String {
        val pref = AppSettings.sherpaModel
        if (pref.isNotBlank() && ALL.any { it.id == pref && installed(it) }) return pref
        return ALL.firstOrNull { installed(it) }?.id ?: ""
    }

    // ── 내려받기(한 번에 하나) ──
    @Volatile var downloading: String? = null; private set
    @Volatile var progress = 0; private set
    @Volatile private var cancel = false
    var lastError: String? = null; private set

    fun status(): Map<String, Any?> = mapOf(
        "models" to ALL.map {
            mapOf(
                "id" to it.id, "lang" to it.lang, "title" to it.title, "speed" to it.speed,
                "kind" to it.kind.name.lowercase(),
                "downloadMb" to it.downloadMb, "diskMb" to it.diskMb, "installed" to installed(it),
            )
        },
        "selected" to activeId(),
        "downloading" to downloading, "progress" to progress, "error" to lastError,
    )
    private fun emit() = Hub.emit("asrModels", status())

    fun select(id: String) {
        val m = ALL.firstOrNull { it.id == id && installed(it) } ?: return
        AppSettings.sherpaModel = m.id
        AppSettings.sttEngine = "sherpa"
        Hub.log("음성인식 모델 선택: ${m.title}")
        emit()
    }

    fun download(id: String) {
        val m = ALL.firstOrNull { it.id == id } ?: return
        if (downloading != null) return
        downloading = id; progress = 0; cancel = false; lastError = null; emit()
        Thread({
            val r = runCatching { fetch(m) }
            downloading = null
            r.onFailure { lastError = if (cancel) "그만뒀어요" else "내려받기 실패: ${it.message}"; dir(m).deleteRecursively() }
            r.onSuccess {
                // 새로 받은 모델이 빠른 모델이거나 아직 고른 모델이 없으면 자동으로 선택한다
                if (AppSettings.sherpaModel.isBlank() || m.kind != Kind.ZIPFORMER) AppSettings.sherpaModel = m.id
                Hub.log("${m.title} 모델 준비됨")
            }
            emit()
        }, "asr-download").start()
    }

    fun cancelDownload() { cancel = true }

    fun delete(id: String) {
        ALL.firstOrNull { it.id == id }?.let {
            SherpaEngine.unload(it.id)
            dir(it).deleteRecursively()
            if (AppSettings.sherpaModel == it.id) AppSettings.sherpaModel = ALL.firstOrNull { o -> o.id != it.id && installed(o) }?.id ?: ""
        }
        emit()
    }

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

/** 불러온 인식기는 다시 쓰려고 보관(CPU 스레드 4개로 속도를 높인다) */
object SherpaEngine {
    private val onlineLoaded = HashMap<String, OnlineRecognizer>()
    private val offlineLoaded = HashMap<String, OfflineRecognizer>()
    private val threads = minOf(4, maxOf(2, Runtime.getRuntime().availableProcessors() / 2))

    @Synchronized fun online(m: SherpaModels.Model): OnlineRecognizer = onlineLoaded.getOrPut(m.id) {
        val d = SherpaModels.dir(m)
        val cfg = OnlineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
            modelConfig = OnlineModelConfig(
                transducer = OnlineTransducerModelConfig(
                    encoder = File(d, m.encoder).absolutePath,
                    decoder = File(d, m.decoder).absolutePath,
                    joiner = File(d, m.joiner).absolutePath,
                ),
                tokens = File(d, m.tokens).absolutePath,
                numThreads = threads,
                provider = "cpu",
            ),
            endpointConfig = EndpointConfig(
                rule1 = EndpointRule(false, 2.4f, 0.0f),
                rule2 = EndpointRule(true, 0.9f, 0.0f),
                rule3 = EndpointRule(false, 0.0f, 20.0f),
            ),
            enableEndpoint = true,
        )
        OnlineRecognizer(null, cfg)
    }

    @Synchronized fun offline(m: SherpaModels.Model, lang: String): OfflineRecognizer {
        val langCode = lang.take(2).lowercase()
        val key = "${m.id}:$langCode"
        offlineLoaded[key]?.let { return it }
        // 메모리를 아끼기 위해 같은 모델의 다른 언어 인스턴스는 내린다
        offlineLoaded.keys.filter { it.startsWith("${m.id}:") }.forEach { offlineLoaded.remove(it)?.release() }
        val d = SherpaModels.dir(m)
        val modelCfg = when (m.kind) {
            SherpaModels.Kind.SENSE_VOICE -> OfflineModelConfig(
                senseVoice = OfflineSenseVoiceModelConfig(
                    model = File(d, m.singleModel).absolutePath,
                    language = if (langCode in setOf("ko", "en", "ja", "zh")) langCode else "auto",
                    useInverseTextNormalization = true,
                ),
                tokens = File(d, m.tokens).absolutePath,
                numThreads = threads,
                provider = "cpu",
            )
            SherpaModels.Kind.WHISPER -> OfflineModelConfig(
                whisper = OfflineWhisperModelConfig(
                    encoder = File(d, m.encoder).absolutePath,
                    decoder = File(d, m.decoder).absolutePath,
                    language = langCode,
                    task = "transcribe",
                ),
                tokens = File(d, m.tokens).absolutePath,
                numThreads = threads,
                provider = "cpu",
            )
            else -> error("오프라인 모델이 아닙니다: ${m.id}")
        }
        val cfg = OfflineRecognizerConfig(
            featConfig = FeatureConfig(sampleRate = 16_000, featureDim = 80),
            modelConfig = modelCfg,
        )
        return OfflineRecognizer(null, cfg).also { offlineLoaded[key] = it }
    }

    @Synchronized fun unload(id: String) {
        onlineLoaded.remove(id)?.release()
        offlineLoaded.keys.filter { it == id || it.startsWith("$id:") }.forEach { offlineLoaded.remove(it)?.release() }
    }
}

/**
 * sherpa 모델로 연속 인식: PCM을 받아 중간 글자(onPartial)와 문장(onFinal)을 낸다.
 *  - Zipformer: 실시간 스트리밍(OnlineRecognizer)
 *  - SenseVoice / Whisper: 적응형 말소리 감지(VAD) + 고속 오프라인 인식(OfflineRecognizer)
 * 콜백은 메인 스레드에서.
 */
class SherpaListener(
    private val model: SherpaModels.Model,
    private val source: PcmSource,
    private val locale: () -> String,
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
        onStatus("모델 불러오는 중 (${model.title})")
        worker = Thread({
            if (model.kind == SherpaModels.Kind.ZIPFORMER) runOnline() else runOffline()
        }, "sherpa-asr").apply { start() }
    }

    private fun runOnline() {
        val rec = runCatching { SherpaEngine.online(model) }.getOrElse { e ->
            main.post { onStatus("모델을 불러오지 못함: ${e.message}") }; running = false; return
        }
        val stream: OnlineStream = rec.createStream("")
        source.addSink(sink); source.acquire(tag)
        main.post { onStatus("듣는 중") }
        var last = ""
        while (running) {
            val p = queue.poll(200, TimeUnit.MILLISECONDS) ?: continue
            val f = FloatArray(p.size) { p[it] / 32768f }
            stream.acceptWaveform(f, 16_000)
            while (rec.isReady(stream)) rec.decode(stream)
            val text = tidy(rec.getResult(stream).text, locale())
            if (text != last) { last = text; if (text.isNotBlank()) main.post { onPartial(text) } }
            if (rec.isEndpoint(stream)) {
                if (text.isNotBlank()) main.post { onFinal(text) }
                rec.reset(stream); last = ""
            }
        }
        source.removeSink(sink); source.release(tag)
        stream.release()
    }

    private fun runOffline() {
        val lang = locale()
        val rec = runCatching { SherpaEngine.offline(model, lang) }.getOrElse { e ->
            main.post { onStatus("모델을 불러오지 못함: ${e.message}") }; running = false; return
        }
        source.addSink(sink); source.acquire(tag)
        main.post { onStatus("듣는 중") }

        val rate = 16_000
        val preRollCap = rate * 3 / 10       // 말 시작 전 0.3초를 미리 담아 첫 음절 잘림을 막는다
        val maxSamples = rate * 15           // 한 문장 최대 15초
        val minSpeechSamples = rate / 4      // 0.25초 이상 말소리만 인식
        val silenceEndMs = 750L              // 0.75초 조용하면 문장 끝
        val partialGapMs = if (model.kind == SherpaModels.Kind.SENSE_VOICE) 800L else 1500L

        val preRoll = ArrayDeque<ShortArray>()
        var preRollSamples = 0
        val speech = ArrayList<ShortArray>()
        var speechSamples = 0
        var speaking = false
        var silentSince = 0L
        var lastPartialAt = 0L
        var lastPartial = ""
        var noiseFloor = 0.008

        fun decodeBuf(chunks: List<ShortArray>, total: Int): String {
            if (total < minSpeechSamples) return ""
            val samples = FloatArray(total)
            var off = 0
            for (c in chunks) {
                val n = minOf(c.size, total - off)
                for (i in 0 until n) samples[off + i] = c[i] / 32768f
                off += n
                if (off >= total) break
            }
            val s = rec.createStream()
            return try {
                s.acceptWaveform(samples, rate)
                rec.decode(s)
                tidy(rec.getResult(s).text, lang)
            } finally {
                s.release()
            }
        }

        fun flush(final: Boolean) {
            if (!speaking || speechSamples < minSpeechSamples) {
                speech.clear(); speechSamples = 0; speaking = false; silentSince = 0L; lastPartial = ""
                return
            }
            val text = runCatching { decodeBuf(speech, speechSamples) }.getOrDefault("")
            if (final) {
                if (text.isNotBlank()) main.post { onFinal(text) }
                speech.clear(); speechSamples = 0; speaking = false; silentSince = 0L; lastPartial = ""
            } else if (text.isNotBlank() && text != lastPartial) {
                lastPartial = text
                main.post { onPartial(text) }
            }
        }

        while (running) {
            val p = queue.poll(120, TimeUnit.MILLISECONDS)
            val now = System.currentTimeMillis()
            if (p == null) {
                if (speaking && silentSince > 0L && now - silentSince >= silenceEndMs) flush(final = true)
                continue
            }
            val rms = chunkRms(p)
            val threshold = maxOf(0.012, noiseFloor * 2.8)
            val voice = rms >= threshold

            if (!speaking) {
                // 조용할 때는 배경 잡음 바닥을 천천히 따라간다
                if (!voice) noiseFloor = (noiseFloor * 0.94 + rms * 0.06).coerceIn(0.004, 0.028)
                preRoll.addLast(p); preRollSamples += p.size
                while (preRollSamples > preRollCap && preRoll.size > 1) preRollSamples -= preRoll.removeFirst().size
                if (voice) {
                    speaking = true; silentSince = 0L; lastPartialAt = now
                    while (preRoll.isNotEmpty()) { val c = preRoll.removeFirst(); speech += c; speechSamples += c.size }
                    preRollSamples = 0
                }
            } else {
                speech += p; speechSamples += p.size
                if (voice) {
                    silentSince = 0L
                } else if (silentSince == 0L) {
                    silentSince = now
                }
                if (speechSamples >= maxSamples || (silentSince > 0L && now - silentSince >= silenceEndMs)) {
                    flush(final = true)
                } else if (now - lastPartialAt >= partialGapMs && speechSamples >= rate / 2) {
                    lastPartialAt = now
                    flush(final = false)
                }
            }
        }
        source.removeSink(sink); source.release(tag)
    }

    fun stop() { running = false; queue.clear() }

    private fun chunkRms(p: ShortArray): Double {
        if (p.isEmpty()) return 0.0
        var s = 0.0
        for (v in p) s += v.toDouble() * v
        return sqrt(s / p.size) / 32768.0
    }

    /** 모델 출력 정리: 특수 태그 제거, 영어 Zipformer 대문자 보정 */
    private fun tidy(s: String, loc: String): String {
        // 한국어로 들을 때 짧은 "응"을 "う。"·"嗯"처럼 받아쓴 것은 "응"으로 되돌린다
        val t = com.cortana.nungil.hud.Voice.koFix(s.replace(Regex("<\\|[^|]+\\|>"), "").trim(), loc)
        // 잡음을 "."처럼 받아쓴 것은 버린다(말이 아니다)
        if (!com.cortana.nungil.hud.Voice.hasWords(t, loc)) return ""
        if (model.kind == SherpaModels.Kind.ZIPFORMER && loc.startsWith("en", ignoreCase = true)) {
            val low = t.lowercase().replace(Regex("\\bi\\b"), "I")
            return low.replaceFirstChar { it.uppercase() }
        }
        return t
    }
}
