package com.cortana.nungil.audio

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Bundle
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.cortana.nungil.Hub
import com.cortana.nungil.g2.G2Session
import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.math.log10
import kotlin.math.sqrt

/** 16kHz 모노 PCM을 내보내는 소리 원천(안경 마이크 / 폰 마이크) */
interface PcmSource {
    val name: String
    fun addSink(s: (ShortArray) -> Unit)
    fun removeSink(s: (ShortArray) -> Unit)
    /** 쓰는 쪽이 하나라도 있으면 켜 둔다(이름표로 센다) */
    fun acquire(tag: String)
    fun release(tag: String)
    /** 최근 소리 크기(dBFS, -90~0) */
    val levelDb: Double
    /** 소리가 실제로 들어오고 있는지(마지막 묶음 후 1.5초 이내) */
    val receiving: Boolean
}

private fun rmsDb(p: ShortArray): Double {
    if (p.isEmpty()) return -90.0
    var s = 0.0
    for (v in p) s += v.toDouble() * v
    val rms = sqrt(s / p.size) / 32768.0
    return if (rms <= 0) -90.0 else (20 * log10(rms)).coerceIn(-90.0, 0.0)
}

/**
 * 안경 마이크: EvenHub Cmd 18로 켜면 왼쪽 다리 render 알림으로 LC3 묶음(205B)이 온다.
 * 해독은 별도 스레드에서. 쓰는 쪽(녹음·받아쓰기·번역)이 다 놓으면 끈다(배터리).
 */
object GlassesMic : PcmSource {
    override val name = "안경 마이크"
    private val thread = HandlerThread("glasses-mic").apply { start() }
    private val h = Handler(thread.looper)
    private val sinks = CopyOnWriteArrayList<(ShortArray) -> Unit>()
    private val users = HashSet<String>()
    private var decoder: G2MicDecoder? = null
    @Volatile override var levelDb = -90.0; private set
    @Volatile private var lastAt = 0L
    @Volatile var on = false; private set
    override val receiving get() = on && System.currentTimeMillis() - lastAt < 1500
    val lost get() = decoder?.lostPackets ?: 0

    override fun addSink(s: (ShortArray) -> Unit) { sinks += s }
    override fun removeSink(s: (ShortArray) -> Unit) { sinks -= s }

    @Synchronized override fun acquire(tag: String) {
        users += tag
        if (!on) switch(true)
    }

    @Synchronized override fun release(tag: String) {
        users -= tag
        if (users.isEmpty() && on) switch(false)
    }

    private fun switch(v: Boolean) {
        on = v
        val s = Hub.session
        if (s == null || s.status != G2Session.Status.READY) { if (v) Hub.log("안경이 연결돼 있지 않아 안경 마이크를 켤 수 없음"); return }
        s.setMic(v) { ok -> Hub.log("안경 마이크 ${if (v) "켜기" else "끄기"} ${if (ok) "확인" else "응답 없음"}") }
        if (v) h.post { decoder?.reset() }
    }

    /** 세션이 다시 열리면(재연결) 쓰는 쪽이 있으면 다시 켠다 */
    @Synchronized fun onSessionReady() { if (users.isNotEmpty()) { on = false; switch(true) } }

    /** G2Session이 render 알림을 받으면 */
    fun onPacket(arm: Char, data: ByteArray) {
        if (!G2MicDecoder.isAudio(data)) return
        h.post {
            val d = decoder ?: runCatching { G2MicDecoder() }.getOrElse {
                Hub.log("LC3 디코더를 불러오지 못함: ${it.message}"); return@post
            }.also { decoder = it }
            val pcm = d.decode(data) ?: return@post
            lastAt = System.currentTimeMillis()
            levelDb = rmsDb(pcm)
            for (s in sinks) runCatching { s(pcm) }
        }
    }
}

/** 폰 마이크(AudioRecord 16kHz). 안경이 없을 때나 설정으로 고를 때 */
object PhoneMic : PcmSource {
    override val name = "폰 마이크"
    private val sinks = CopyOnWriteArrayList<(ShortArray) -> Unit>()
    private val users = HashSet<String>()
    @Volatile override var levelDb = -90.0; private set
    @Volatile private var lastAt = 0L
    @Volatile private var running = false
    private var thread: Thread? = null
    override val receiving get() = running && System.currentTimeMillis() - lastAt < 1500

    override fun addSink(s: (ShortArray) -> Unit) { sinks += s }
    override fun removeSink(s: (ShortArray) -> Unit) { sinks -= s }

    @Synchronized override fun acquire(tag: String) { users += tag; if (!running) begin() }
    @Synchronized override fun release(tag: String) { users -= tag; if (users.isEmpty()) running = false }

    @SuppressLint("MissingPermission")
    private fun begin() {
        running = true
        thread = Thread({
            val min = AudioRecord.getMinBufferSize(16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, 16_000, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, 3200) * 2)
            } catch (e: SecurityException) { Hub.log("마이크 권한이 없음"); running = false; return@Thread }
            if (rec.state != AudioRecord.STATE_INITIALIZED) { Hub.log("폰 마이크를 열지 못함"); running = false; return@Thread }
            rec.startRecording()
            val buf = ShortArray(800)
            while (running) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                val pcm = buf.copyOf(n)
                lastAt = System.currentTimeMillis()
                levelDb = rmsDb(pcm)
                for (s in sinks) runCatching { s(pcm) }
            }
            rec.stop(); rec.release()
        }, "phone-mic").apply { start() }
    }
}

/** 16비트 모노 WAV를 흘려 쓰고, 닫을 때 머리의 길이를 채운다 */
class WavWriter(val file: File, private val rate: Int = 16_000) : AutoCloseable {
    private val raf = RandomAccessFile(file, "rw").apply { setLength(0); write(ByteArray(44)) }
    var samples = 0L; private set
    private val buf = ByteArray(3200)

    @Synchronized fun write(p: ShortArray) {
        var i = 0
        while (i < p.size) {
            val n = minOf(p.size - i, buf.size / 2)
            for (k in 0 until n) { val v = p[i + k].toInt(); buf[2 * k] = v.toByte(); buf[2 * k + 1] = (v shr 8).toByte() }
            raf.write(buf, 0, n * 2)
            i += n
        }
        samples += p.size
    }

    @Synchronized override fun close() {
        val data = (samples * 2).toInt()
        raf.seek(0)
        raf.write(header(data, rate))
        raf.close()
    }

    companion object {
        fun header(dataBytes: Int, rate: Int): ByteArray {
            val b = java.nio.ByteBuffer.allocate(44).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            b.put("RIFF".toByteArray()).putInt(36 + dataBytes).put("WAVE".toByteArray())
            b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(1).putInt(rate).putInt(rate * 2).putShort(2).putShort(16)
            b.put("data".toByteArray()).putInt(dataBytes)
            return b.array()
        }
    }
}

/**
 * 연속 음성인식.
 *  - 폰 마이크: 안드로이드 음성인식이 직접 마이크를 연다(가장 확실)
 *  - 안경 마이크: 해독한 PCM을 파이프로 음성인식에 넣는다(EXTRA_AUDIO_SOURCE, 안드로이드 13+)
 * 한 문장이 끝나면 바로 다시 듣는다. 메인 스레드에서 만들고 다룬다.
 */
class SpeechStream(
    private val ctx: Context,
    private val useGlasses: Boolean,
    private val locale: () -> String,
    private val onPartial: (String) -> Unit,
    private val onFinal: (String) -> Unit,
    private val onStatus: (String) -> Unit,
) {
    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var active = false
    private val tag = "speech-${System.identityHashCode(this)}"

    // 안경 PCM → 파이프(쓰기 전용 스레드: 음성인식이 늦게 읽어도 해독 스레드가 막히지 않게)
    private val queue = ArrayBlockingQueue<ShortArray>(200)
    @Volatile private var out: OutputStream? = null
    private var writer: Thread? = null
    private val sink: (ShortArray) -> Unit = { p -> if (!queue.offer(p)) { queue.poll(); queue.offer(p) } }

    private var sherpa: SherpaListener? = null
    private val engine get() = com.cortana.nungil.data.AppSettings.sttEngine

    fun start() {
        if (active) return
        active = true
        // 폰 안 모델(sherpa-onnx)이 골라져 있고 그 언어 모델이 있으면 그걸로
        if (engine == "sherpa") {
            val m = SherpaModels.forLocale(locale())
            if (m != null) {
                sherpa = SherpaListener(m, if (useGlasses) GlassesMic else PhoneMic, locale, onPartial, onFinal, onStatus).also { it.start() }
                return
            }
            onStatus("${locale()} 폰 안 모델이 없어 안드로이드 음성인식을 씁니다")
        }
        if (useGlasses) {
            if (android.os.Build.VERSION.SDK_INT < 33) { onStatus("안경 마이크 받아쓰기는 안드로이드 13 이상에서만 돼요"); active = false; return }
            GlassesMic.addSink(sink)
            GlassesMic.acquire(tag)
            writer = Thread({
                val bytes = ByteArray(1600)
                while (active) {
                    val p = queue.poll(200, java.util.concurrent.TimeUnit.MILLISECONDS) ?: continue
                    val o = out ?: continue
                    var i = 0
                    while (i < p.size) {
                        val n = minOf(p.size - i, bytes.size / 2)
                        for (k in 0 until n) { val v = p[i + k].toInt(); bytes[2 * k] = v.toByte(); bytes[2 * k + 1] = (v shr 8).toByte() }
                        try { o.write(bytes, 0, n * 2) } catch (_: Exception) { break }
                        i += n
                    }
                }
            }, "speech-pipe").apply { start() }
        }
        listen()
    }

    fun stop() {
        active = false
        sherpa?.stop(); sherpa = null
        main.removeCallbacks(restart)
        closePipe()
        recognizer?.let { runCatching { it.cancel(); it.destroy() } }
        recognizer = null
        if (useGlasses && writer != null) { GlassesMic.removeSink(sink); GlassesMic.release(tag) }
        writer = null
        queue.clear()
    }

    /** 언어가 바뀌면 다시 듣기 */
    fun restartNow() { if (active && sherpa == null) { recognizer?.cancel(); listen() } }

    private val restart = Runnable { if (active) listen() }

    private fun closePipe() { runCatching { out?.close() }; out = null }

    private fun listen() {
        recognizer?.let { runCatching { it.destroy() } }
        closePipe()
        val eng = engine
        val r = runCatching {
            when {
                eng.startsWith("service:") -> {
                    val cn = ComponentName.unflattenFromString(eng.removePrefix("service:"))
                    if (cn != null) SpeechRecognizer.createSpeechRecognizer(ctx, cn) else SpeechRecognizer.createSpeechRecognizer(ctx)
                }
                eng != "android-online" && android.os.Build.VERSION.SDK_INT >= 31 && SpeechRecognizer.isOnDeviceRecognitionAvailable(ctx) ->
                    SpeechRecognizer.createOnDeviceSpeechRecognizer(ctx)
                else -> SpeechRecognizer.createSpeechRecognizer(ctx)
            }
        }.getOrNull()
        if (r == null) { onStatus("이 폰에서 음성인식을 쓸 수 없어요"); return }
        recognizer = r
        r.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(p: Bundle?) = onStatus("듣는 중")
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(v: Float) {}
            override fun onBufferReceived(b: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onEvent(t: Int, p: Bundle?) {}
            override fun onPartialResults(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.takeIf { it.isNotBlank() }?.let(onPartial)
            }
            override fun onResults(b: Bundle?) {
                b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }?.let(onFinal)
                main.postDelayed(restart, 120)
            }
            override fun onError(code: Int) {
                if (code != 6 && code != 7) onStatus("음성인식 오류 $code, 다시 듣는 중")
                main.postDelayed(restart, if (code == 6 || code == 7) 100 else 1200)
            }
        })
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, locale())
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, eng == "android")
        }
        if (useGlasses) {
            val (rd, wr) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
            out = ParcelFileDescriptor.AutoCloseOutputStream(wr)
            queue.clear()
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, rd)
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, 16_000)
            i.putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
        }
        runCatching { r.startListening(i) }.onFailure { onStatus("듣기 시작 실패: ${it.message}") }
    }

    companion object {
        /** 폰에 설치된 안드로이드 음성인식 서비스 목록(설정에서 직접 고를 수 있게) */
        fun installedServices(ctx: Context): List<Map<String, String>> {
            val pm = ctx.packageManager
            return runCatching {
                pm.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).mapNotNull { ri ->
                    val si = ri.serviceInfo ?: return@mapNotNull null
                    val id = "service:" + ComponentName(si.packageName, si.name).flattenToString()
                    val appLabel = runCatching { ri.loadLabel(pm)?.toString() }.getOrNull()?.trim().orEmpty()
                    val shortPkg = si.packageName.substringAfterLast('.')
                    val title = if (appLabel.isNotBlank()) "$appLabel ($shortPkg)" else si.packageName
                    mapOf("id" to id, "title" to title)
                }.distinctBy { it["id"] }
            }.getOrDefault(emptyList())
        }
    }
}
