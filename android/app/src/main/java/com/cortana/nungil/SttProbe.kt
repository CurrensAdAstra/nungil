package com.cortana.nungil

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.speech.RecognitionListener
import android.speech.RecognitionService
import android.speech.RecognitionSupport
import android.speech.RecognitionSupportCallback
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * 갤럭시(삼성·Google) 내장 음성인식을 "안경 오디오처럼 외부에서 넣은 PCM"으로 쓸 수 있는지 확인하는 실험.
 *
 * 1) probe(): 설치된 음성인식 서비스 목록, 기기 내 인식 가능 여부, ko-KR 오프라인 지원 상태
 * 2) record(): 폰 마이크로 몇 초 녹음해 16kHz mono PCM으로 보관(= 안경 마이크 PCM 대용)
 * 3) recognize(engine): 보관한 PCM을 EXTRA_AUDIO_SOURCE(파이프)로 넣고 결과를 받는다
 *    engine = "default" | "ondevice" | 서비스 컴포넌트 이름(예: 삼성 서비스)
 *
 * 3)이 결과를 내면 안경 오디오를 내장 엔진에 그대로 넣을 수 있다는 뜻.
 */
object SttProbe {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    @Volatile private var pcm: ByteArray? = null
    private var recognizer: SpeechRecognizer? = null

    const val RATE = 16_000

    private fun emit(data: Map<String, Any?>) = Hub.emit("stt", data)

    fun probe(context: Context, done: (Map<String, Any?>) -> Unit) {
        val pm = context.packageManager
        val services = pm.queryIntentServices(Intent(RecognitionService.SERVICE_INTERFACE), 0).mapNotNull {
            val si = it.serviceInfo ?: return@mapNotNull null
            ComponentName(si.packageName, si.name).flattenToString()
        }
        val result = mutableMapOf<String, Any?>(
            "services" to services,
            "available" to SpeechRecognizer.isRecognitionAvailable(context),
            "onDeviceAvailable" to (if (Build.VERSION.SDK_INT >= 31) SpeechRecognizer.isOnDeviceRecognitionAvailable(context) else false),
            "sdk" to Build.VERSION.SDK_INT,
            "model" to "${Build.MANUFACTURER} ${Build.MODEL}",
        )
        if (Build.VERSION.SDK_INT >= 33 && SpeechRecognizer.isOnDeviceRecognitionAvailable(context)) {
            main.post {
                val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                r.checkRecognitionSupport(koIntent(), context.mainExecutor, object : RecognitionSupportCallback {
                    override fun onSupportResult(s: RecognitionSupport) {
                        result["koInstalledOnDevice"] = s.installedOnDeviceLanguages.any { it.startsWith("ko") }
                        result["koSupportedOnDevice"] = s.supportedOnDeviceLanguages.any { it.startsWith("ko") }
                        result["koPending"] = s.pendingOnDeviceLanguages.any { it.startsWith("ko") }
                        r.destroy(); done(result)
                    }
                    override fun onError(error: Int) {
                        result["supportCheckError"] = error
                        r.destroy(); done(result)
                    }
                })
            }
        } else done(result)
    }

    /** ko-KR 오프라인 모델 내려받기 요청(API 33+). 이미 있으면 아무 일 없음. */
    fun downloadKorean(context: Context) {
        if (Build.VERSION.SDK_INT < 33) return
        main.post {
            val r = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            r.triggerModelDownload(koIntent())
            main.postDelayed({ r.destroy() }, 2_000)
            emit(mapOf("phase" to "download-requested"))
        }
    }

    private fun koIntent() = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "ko-KR")
    }

    @SuppressLint("MissingPermission") // RECORD_AUDIO는 플러그인에서 먼저 확인
    fun record(seconds: Int) {
        io.execute {
            val minBuf = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = AudioRecord(MediaRecorder.AudioSource.VOICE_RECOGNITION, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(minBuf, 4096))
            val out = ByteArrayOutputStream()
            val buf = ByteArray(3200) // 100ms
            emit(mapOf("phase" to "recording", "seconds" to seconds))
            rec.startRecording()
            val end = System.currentTimeMillis() + seconds * 1000L
            while (System.currentTimeMillis() < end) {
                val n = rec.read(buf, 0, buf.size)
                if (n > 0) out.write(buf, 0, n)
            }
            rec.stop(); rec.release()
            val data = out.toByteArray()
            pcm = data
            // 녹음이 제대로 됐는지: 최대 음량(dBFS). -50 dB보다 작으면 거의 무음.
            var peak = 0
            var i = 0
            while (i + 1 < data.size) {
                val v = (data[i].toInt() and 0xFF) or (data[i + 1].toInt() shl 8)
                peak = maxOf(peak, kotlin.math.abs(v.toShort().toInt()))
                i += 2
            }
            val db = if (peak == 0) -99.0 else 20 * kotlin.math.log10(peak / 32768.0)
            emit(mapOf("phase" to "recorded", "bytes" to data.size, "seconds" to data.size / (RATE * 2.0), "peakDb" to Math.round(db).toInt()))
        }
    }

    /** 녹음한 것을 폰 스피커로 다시 듣기(녹음이 됐는지 귀로 확인). */
    fun playback() {
        val data = pcm ?: run { emit(mapOf("phase" to "error", "message" to "먼저 녹음하세요")); return }
        io.execute {
            val t = android.media.AudioTrack.Builder()
                .setAudioFormat(AudioFormat.Builder().setSampleRate(RATE).setEncoding(AudioFormat.ENCODING_PCM_16BIT).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).build())
                .setTransferMode(android.media.AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(data.size)
                .build()
            t.write(data, 0, data.size)
            emit(mapOf("phase" to "playing"))
            t.play()
            Thread.sleep(data.size * 1000L / (RATE * 2) + 300)
            t.release()
            emit(mapOf("phase" to "played"))
        }
    }

    /** 비교용: 외부 주입 없이 폰 마이크로 바로 인식(엔진 자체가 한국어를 되는지 확인). */
    fun recognizeDirect(context: Context) = start(context, "ondevice", inject = false)

    fun recognize(context: Context, engine: String) = start(context, engine, inject = true)

    private var watchdog: Runnable? = null

    private fun start(context: Context, engine: String, inject: Boolean) {
        val data = pcm
        if (inject && data == null) { emit(mapOf("phase" to "error", "message" to "먼저 녹음하세요")); return }
        if (inject && Build.VERSION.SDK_INT < 33) { emit(mapOf("phase" to "error", "message" to "오디오 주입은 안드로이드 13 이상 필요")); return }
        val label = if (inject) engine else "direct"
        main.post {
            recognizer?.destroy()
            val r = when (engine) {
                "ondevice" -> SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
                "default" -> SpeechRecognizer.createSpeechRecognizer(context)
                else -> {
                    val cn = ComponentName.unflattenFromString(engine)
                    if (cn == null) { emit(mapOf("phase" to "error", "message" to "엔진 이름이 잘못됐습니다: $engine")); return@post }
                    SpeechRecognizer.createSpeechRecognizer(context, cn)
                }
            }
            recognizer = r
            val t0 = System.currentTimeMillis()
            var finished = false
            emit(mapOf("phase" to "started", "engine" to label, "message" to if (inject) "녹음한 소리를 엔진에 넣는 중…" else "지금 폰에 대고 말하세요"))
            watchdog?.let { main.removeCallbacks(it) }
            val wd = Runnable {
                if (!finished) emit(mapOf("phase" to "error", "engine" to label, "message" to "15초 동안 엔진 응답 없음(오디오 주입을 무시했을 가능성)"))
            }
            watchdog = wd
            main.postDelayed(wd, 15_000)
            r.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) = emit(mapOf("phase" to "ready", "engine" to label))
                override fun onBeginningOfSpeech() = emit(mapOf("phase" to "speech-begin"))
                override fun onRmsChanged(rmsdB: Float) {}
                override fun onBufferReceived(buffer: ByteArray?) {}
                override fun onEndOfSpeech() = emit(mapOf("phase" to "speech-end"))
                override fun onError(error: Int) { finished = true; emit(mapOf("phase" to "error", "engine" to label, "code" to error, "message" to errorName(error))) }
                override fun onPartialResults(b: Bundle?) =
                    emit(mapOf("phase" to "partial", "text" to b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()))
                override fun onResults(b: Bundle?) = run { finished = true }.let { emit(mapOf(
                    "phase" to "result", "engine" to label,
                    "text" to b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull(),
                    "ms" to (System.currentTimeMillis() - t0),
                )) }
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
            if (!inject) {
                r.startListening(koIntent().apply { putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true); putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true) })
                return@post
            }
            val (readFd, writeFd) = ParcelFileDescriptor.createPipe().let { it[0] to it[1] }
            val intent = koIntent().apply {
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE, readFd)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_ENCODING, AudioFormat.ENCODING_PCM_16BIT)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_SAMPLING_RATE, RATE)
                putExtra(RecognizerIntent.EXTRA_AUDIO_SOURCE_CHANNEL_COUNT, 1)
            }
            r.startListening(intent)
            // 실제 마이크처럼 실시간 속도로 흘려 보낸 뒤, 1초 무음을 붙이고 닫는다.
            io.execute {
                runCatching {
                    ParcelFileDescriptor.AutoCloseOutputStream(writeFd).use { os ->
                        var off = 0
                        val d = data!!
                        while (off < d.size) {
                            val n = minOf(3200, d.size - off)
                            os.write(d, off, n); off += n
                            Thread.sleep(100)
                        }
                        os.write(ByteArray(RATE * 2))
                    }
                }.onFailure { emit(mapOf("phase" to "error", "message" to "파이프 쓰기 실패: ${it.message}")) }
                runCatching { readFd.close() }
            }
        }
    }

    fun errorName(code: Int) = when (code) {
        SpeechRecognizer.ERROR_AUDIO -> "ERROR_AUDIO(오디오 입력 문제 — 주입을 지원하지 않을 수 있음)"
        SpeechRecognizer.ERROR_CLIENT -> "ERROR_CLIENT"
        SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "ERROR_INSUFFICIENT_PERMISSIONS"
        SpeechRecognizer.ERROR_NETWORK -> "ERROR_NETWORK(서버 인식을 시도함 — 오프라인 아님)"
        SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "ERROR_NETWORK_TIMEOUT"
        SpeechRecognizer.ERROR_NO_MATCH -> "ERROR_NO_MATCH(들리긴 했지만 인식 실패)"
        SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "ERROR_RECOGNIZER_BUSY"
        SpeechRecognizer.ERROR_SERVER -> "ERROR_SERVER"
        SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "ERROR_SPEECH_TIMEOUT(소리를 못 받음 — 주입 무시 가능성)"
        SpeechRecognizer.ERROR_LANGUAGE_NOT_SUPPORTED -> "ERROR_LANGUAGE_NOT_SUPPORTED"
        SpeechRecognizer.ERROR_LANGUAGE_UNAVAILABLE -> "ERROR_LANGUAGE_UNAVAILABLE(한국어 모델 미설치)"
        else -> "ERROR_$code"
    }
}
