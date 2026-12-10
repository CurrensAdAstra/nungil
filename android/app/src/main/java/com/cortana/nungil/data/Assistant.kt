package com.cortana.nungil.data

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.audio.GlassesMic
import com.cortana.nungil.audio.SpeechStream
import com.cortana.nungil.g2.Envelope
import com.cortana.nungil.g2.EvenAi
import com.cortana.nungil.g2.EvenHub
import com.cortana.nungil.g2.G2Session
import com.cortana.nungil.g2.Signals
import com.cortana.nungil.g2.SyncInfo
import com.cortana.nungil.hud.Brain
import com.cortana.nungil.hud.CalEvent
import com.cortana.nungil.hud.LocalAnswer
import com.cortana.nungil.hud.Tmap
import com.cortana.nungil.hud.TmapFollow
import com.cortana.nungil.hud.Voice
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * "헤이 이븐" 비서. 모든 동작은 메인 스레드에서.
 *
 *  부르기 → 듣기(안경 마이크 → 폰의 음성인식) → 말 풀기 → 답 보여 주기, 또는 시킨 일 하기(할 일·일정 추가, 길안내, 답장)
 *
 * 말 풀기:
 *  1. 날씨·일정·할 일·지금 시각을 묻는 말은 폰에 있는 정보로 바로 답한다(LocalAnswer, 모델에 보내지 않음)
 *  2. 그 밖의 말은 폰 안 LLM(설정의 "폰 안 LLM", 모델을 받아 두었을 때)이 정해진 JSON으로 푼다(Brain).
 *     그냥 질문이면 ChatGPT에 로그인돼 있을 때 ChatGPT가, 아니면 폰 안 LLM이 짧게 답한다
 *  3. 폰 안 LLM이 없거나 "ChatGPT만"으로 골랐으면 예전처럼 ChatGPT가 푼다
 *
 * 부르는 길 셋: 안경이 "헤이 이븐"을 알아듣고 보내는 깨어남 신호(Even AI, sid 0x07), 터치 동작에 묶은 "비서 부르기", 폰 앱의 시험 단추.
 *
 * 깨어남 신호가 오면 안경은 자기 Even AI 화면으로 눈길 화면을 덮고, 폰이 답하지 않으면 20초 뒤에야 닫는다.
 * 그래서 신호를 받자마자 "끝냄"(안경이 스스로 닫을 때 보내는 것과 같은 메시지)을 보내 그 화면을 닫아 달라고 한다.
 * 이 요청을 안경이 들어주는지는 기기에서 확인해야 한다. 안 들어줘도 듣기와 답하기는 그대로 하고,
 * 답은 덮은 화면이 걷힌 뒤에 읽을 시간을 세기 시작한다.
 *
 * 듣기를 끝내는 때: 말이 끝났을 때(음성인식이 문장을 확정) / 가장 길게 10초 / 5초 동안 한 마디도 없으면 그만둔다.
 */
object Assistant {
    enum class State { IDLE, LISTENING, THINKING, ANSWER, CHOOSE, CONFIRM }
    /** 답장할 메시지: key = 알림 이름표 */
    data class ReplyTarget(val key: String, val app: String, val sender: String)

    private const val SILENCE_MS = 5_000L
    private const val MAX_LISTEN_MS = 10_000L
    private const val MIC_CHECK_MS = 1_200L
    /** ChatGPT·장소 찾기의 답을 기다리는 끝 */
    private const val THINK_TIMEOUT_MS = 45_000L
    /** "못 들었어요" 같은 짧은 알림을 띄워 두는 시간 */
    private const val BRIEF_MS = 6_000L
    private const val CHOOSE_MS = 60_000L
    /** 확인을 기다리는 시간. 지나면 하지 않고 닫는다 */
    private const val CONFIRM_MS = 60_000L
    /** 닫기 요청 뒤 이만큼 지나도 Even AI 화면이 떠 있으면 한 번 더 */
    private const val CLOSE_CHECK_MS = 1_500L
    private const val HISTORY_MS = 5 * 60_000L
    /** 덮은 화면이 걷히기를 기다리는 끝(걷혔다는 신호를 놓쳤을 때 화면이 영영 남지 않게) */
    private const val WAIT_UNCOVER_MS = 40_000L

    private val main = Handler(Looper.getMainLooper())
    private var ctx: Context? = null
    fun init(c: Context) { ctx = c.applicationContext; ChatGpt.init(c.applicationContext); LlmModels.init(c.applicationContext) }

    var state = State.IDLE; private set
    /** 지금 하는 일 한 줄(부르면 "응", "생각하는 중…") */
    var status = ""; private set
    /** 받아쓴 말(듣는 중에는 지금까지 들은 데까지) */
    var heard = ""; private set
    var answer = ""; private set
    /** 길안내 후보(스스로 한 곳으로 정하지 못했을 때) */
    var choices: List<Tmap.Poi> = emptyList(); private set
    var cursor = 0; private set
    /** CONFIRM: 무엇을 하려는지("홍길동(카톡)에게 답장"). 할 일은 confirm()을 불렀을 때만 한다 */
    var confirmTitle = ""; private set
    private var onConfirm: (() -> Unit)? = null
    private var replyTo: ReplyTarget? = null
    /** 화면 내용이 새로 바뀔 때마다 오른다(화면 쪽이 넘겨 보던 쪽을 처음으로 돌리는 데 쓴다) */
    var serial = 0; private set
    val active get() = state != State.IDLE

    private val listeners = ArrayList<(Boolean) -> Unit>()
    /** major = 상태가 바뀜(바로 다시 그릴 것). false = 받아쓰는 글이 늘어남 같은 잔변화 */
    fun onChange(l: (major: Boolean) -> Unit) { listeners += l }
    /** 길안내를 시작했다(운전 화면을 띄울 때) */
    var onNavigate: (() -> Unit)? = null
    /** 일정을 넣었다(홈의 오늘 일정을 다시 읽을 때) */
    var onEventAdded: (() -> Unit)? = null
    private fun changed(major: Boolean = true) {
        if (major) serial++
        listeners.forEach { it(major) }
        Hub.emit("assistant", toMap())
    }

    // 모의 시험에서 바꿔 끼우는 것들
    /** 안경으로 보내기. 보냈으면 그 메시지 번호, 연결이 없으면 null */
    internal var send: (sid: Int, build: (magic: Int) -> ByteArray) -> Int? = { sid, build ->
        Hub.session?.takeIf { it.status == G2Session.Status.READY }?.let { s -> val m = s.nextMagic(); s.sendPb(sid, build(m), m); m }
    }
    internal var glassesReady: () -> Boolean = { Hub.session?.status == G2Session.Status.READY }
    internal var addEvent: (Context, Voice.Action.AddEvent) -> CalendarWriter.Result = { c, a -> CalendarWriter.add(c, a.title, a.start, a.end, a.allDay, a.place) }
    internal var now: () -> LocalDateTime = { LocalDateTime.now() }
    // 폰 안 LLM과 폰 정보(모의 시험에서 바꿔 끼운다)
    internal var llmReady: () -> Boolean = { PhoneLlm.ready() }
    internal var llmWarm: () -> Unit = { PhoneLlm.warm() }
    internal var llmCommand: (q: String, previous: String?, cb: (String?, String?) -> Unit) -> Unit = { q, p, cb -> PhoneLlm.command(q, p, cb) }
    internal var llmAnswer: (q: String, now: LocalDateTime, history: List<Pair<String, String>>, cb: (String?, String?) -> Unit) -> Unit = { q, n, h, cb -> PhoneLlm.answer(q, n, h, cb) }
    internal var llmAbort: () -> Unit = { PhoneLlm.abort() }
    internal var weatherNow: () -> LocalAnswer.WeatherNow? = { Env.forAnswer() }
    internal var calendarAllowed: (Context) -> Boolean = { CalendarSource.canRead(it) }
    internal var dayEvents: (Context, LocalDate) -> List<CalEvent> = { c, d -> CalendarSource.day(c, d) }
    /** 폰 안 LLM이 지금 이 비서의 일을 계산하는 중(그만둘 때 멈추게 한다) */
    private var localBusy = false

    private var gen = 0
    private var stream: SpeechStream? = null
    private var usingGlasses = false
    private var micHeard = false
    private var speechError = ""
    private var retryWhenUncovered = false

    // ───── 안경이 보내는 신호(Even AI, 화면 주인) ─────
    /** 안경의 Even AI 화면이 떠 있는지(깨어남 ~ 끝냄) */
    var aiOpen = false; private set
    /** 눈길 화면이 다른 화면에 덮여 있는지 */
    var covered = false; private set
    private var aiSession = 0
    private var foreground = -1
    private var lastSig = ""
    private var lastSigAt = 0L

    /** 세션이 만들어질 때 한 번 부른다 */
    fun attach(s: G2Session) {
        s.pbTaps += { _, sid, flag, pb ->
            if (sid == EvenAi.SID || sid == SyncInfo.SID) { val copy = pb.copyOf(); main.post { onSignal(sid, flag, copy) } }
        }
    }

    /** 다시 연결되면 안경 쪽 화면 상태를 모른다 → 덮이지 않은 것으로 본다 */
    fun onSessionReady() = main.post { aiOpen = false; foreground = -1; setCovered(false) }

    /** EvenHub 시스템 이벤트 "화면 나감"(눈길을 덮었던 화면이 걷힘). 화면 주인 알림을 놓쳤을 때를 대비해 같이 본다 */
    fun onUncovered() = main.post { setCovered(false) }

    internal fun onSignal(sid: Int, flag: Int, pb: ByteArray) {
        val sig = "$sid:$flag:${EvenHub.hex(pb)}"
        val t = System.currentTimeMillis()
        if (sig == lastSig && t - lastSigAt < 300) return        // 양쪽 다리가 같은 알림을 보낼 때 한 번만
        lastSig = sig; lastSigAt = t
        if (sid == SyncInfo.SID) {
            val s = SyncInfo.decode(pb) ?: return
            if (s.foreground != foreground) { foreground = s.foreground; Hub.log("안경 화면: ${Signals.describe(sid, flag, pb).text}") }
            if (s.foreground != SyncInfo.APP_EVEN_AI) { aiOpen = false; main.removeCallbacks(closeCheck) }
            setCovered(s.foreground != 0)
            return
        }
        val m = EvenAi.decode(pb)
        if (m == null) { Hub.log("Even AI ← 풀지 못한 신호 ${EvenHub.hex(pb)}"); return }
        if (m.cmd != EvenAi.Cmd.HEARTBEAT) Hub.log("Even AI ← ${EvenAi.describe(m)}" + (if (flag == Envelope.FLAG_RESPONSE) " (보낸 요청의 답)" else ""))
        when {
            m.wake -> onWake(m)
            m.exit -> { aiOpen = false; main.removeCallbacks(closeCheck) }
        }
    }

    private fun setCovered(v: Boolean) {
        if (v == covered) return
        covered = v
        if (!v) {
            if (retryWhenUncovered && state == State.LISTENING) { begin("덮은 화면이 걷힘"); return }
            // 덮여 있는 동안 나온 답: 이제부터 읽을 시간을 센다
            if (state == State.ANSWER || state == State.CHOOSE || state == State.CONFIRM) armClose(closeDelay)
        }
        changed()       // 덮여 있는 동안 못 그린 화면을 다시 그리게 한다
    }

    private fun onWake(m: EvenAi.Msg) {
        aiOpen = true; aiSession = m.session; stockCount = 0
        if (!AppSettings.heyEven) { Hub.log("비서: \"헤이 이븐\" 받기가 꺼져 있어 그대로 둡니다(폰 앱 설정)"); return }
        if (AppSettings.heyEvenStock) Hub.log("비서(실험): Even AI 화면을 닫지 않고, 그 화면에 질문과 답을 보내 봅니다")
        else { closeTries = 1; sendExit(withSession = true); main.removeCallbacks(closeCheck); main.postDelayed(closeCheck, CLOSE_CHECK_MS) }
        val busy = busyWith()
        if (busy != null) { Hub.log("비서: $busy 중이라 듣지 않습니다"); return }
        begin("헤이 이븐")
    }

    /**
     * 비서가 끼어들면 안 되는 일. 번역·받아쓰기는 폰의 음성인식을 이미 쓰고 있어 같이 돌리면 서로 끊기고,
     * 녹음 중(회의·수업)에는 주변 말소리에 잘못 깨어나 그 말을 받아써 보내는 일이 없게 한다.
     */
    private fun busyWith(): String? = when {
        TranslateSession.running && !TranslateSession.paused -> "번역"
        Recorder.running -> "녹음"
        else -> null
    }

    private var closeTries = 0
    private val closeCheck = object : Runnable {
        override fun run() {
            if (!aiOpen) return
            if (closeTries == 1) {
                // 깨어남에 실려 온 번호를 붙인 요청에 닫히지 않았다 → 번호 없이 한 번 더
                closeTries = 2; sendExit(withSession = false); main.postDelayed(this, CLOSE_CHECK_MS)
            } else Hub.log("비서: Even AI 화면이 닫히지 않았습니다. 안경이 스스로 닫을 때까지(20초쯤) 눈길 화면이 가려져 있습니다")
        }
    }

    private fun sendExit(withSession: Boolean) {
        val m = send(EvenAi.SID) { magic -> EvenAi.ctrl(EvenAi.Status.EXIT, magic, if (withSession) aiSession else 0) }
        Hub.log(if (m == null) "Even AI → 닫기 요청을 보내지 못함(안경 연결 없음)" else "Even AI → 닫기 요청 #$m" + (if (withSession) "" else " (깨어남 번호 없이)"))
    }

    // ───── 실험: Even AI 화면에 질문·답 보내 보기 ─────
    private var stockCount = 0
    private fun sendStock(ask: String? = null, reply: String? = null) {
        val m = send(EvenAi.SID) { magic ->
            if (ask != null) EvenAi.ask(ask, ++stockCount, magic, aiSession) else EvenAi.reply((reply ?: "").take(600), ++stockCount, true, magic, aiSession)
        }
        Hub.log("Even AI → ${if (ask != null) "질문" else "답"}을 보내 봄(실험)" + (m?.let { " #$it" } ?: " · 보내지 못함"))
    }

    // ───── 부르기 ─────
    /** 터치 동작·폰 앱에서 부르기 */
    fun start(reason: String) = main.post {
        val busy = busyWith()
        if (busy != null) notice("$busy 중에는 비서를 쓸 수 없어요.") else begin(reason)
    }

    /** 폰 앱에서 그만두기(메인 스레드가 아닌 곳에서 부를 때) */
    fun cancel() = main.post { close() }

    /** 폰 앱 시험: 말 대신 글로 시키기 */
    fun askText(text: String) = main.post { text.trim().takeIf { it.isNotBlank() }?.let { replyTo = null; submit(it) } }

    /** 메시지에 말로 답장하기: 듣고 → 받아쓴 글을 보여 주고 → 확인(오른쪽 탭)을 받은 뒤에만 보낸다 */
    fun startReply(key: String, app: String, sender: String) = main.post {
        val busy = busyWith()
        when {
            !ReplyStore.canReply(key) -> notice("이 메시지에는 답장을 보낼 수 없어요.\n알림이 지워졌거나, 그 앱이 알림에서 답장하기를 지원하지 않아요.")
            busy != null -> notice("$busy 중에는 답장을 받아쓸 수 없어요.")
            else -> begin("답장", ReplyTarget(key, app, sender))
        }
    }

    /** 듣는 동안 띄우는 말: 부르면 아무것도 띄우지 않는다(제목 줄의 "듣는 중"이면 된다), 답장이면 누구에게 보낼 말인지 */
    private val prompt get() = replyTo?.let { "${it.sender}에게 보낼 말을 하세요" } ?: ""

    /** 답 화면에서 "다시 말하기"로 이어 듣는 중 */
    private var followUp = false

    /**
     * 이어지는 대화 중: 답 화면에서 "다시 말하기"(오른쪽 탭)로 이어 말한다. 이때 "응", "그래"는 앞의 답에 하는 대답이다.
     * "헤이 이븐"으로 새로 부른 뒤의 "응"은 언제나 군말이다(대답하지 않는다)
     */
    private fun inConversation() = followUp && recentHistory().isNotEmpty()

    /**
     * 받아쓴 말 다듬기: 부르는 말("헤이 이븐")을 뗀다. 새로 불렀을 때만 앞의 군말("응", "어")도 뗀다.
     * 이어지는 대화와 답장에서는 "응"도 할 말이다
     */
    private fun clean(t: String): String {
        val lang = AppSettings.recLang
        // 한국어로 들을 때 "う。"·"嗯"은 "응"으로 되돌린 다음에 군말을 뗀다
        val x = Voice.stripWake(Voice.koFix(t, lang)).let { if (replyTo == null && !inConversation()) Voice.stripFiller(it) else it }
        return if (Voice.hasWords(x, lang)) x else ""      // "."처럼 받아쓴 잡음이면 들은 말이 없는 것
    }

    /** 새로 불렀는데 "헤이 이븐"·"응"만 들렸다: 묻지 않고 계속 듣는다. 말할 시간을 처음부터 다시 준다 */
    private fun onlyFiller(t: String) {
        if (t.isBlank()) return
        Hub.log("비서: \"${t.trim()}\"만 들려 계속 듣습니다")
        if (heard.isNotEmpty()) { heard = ""; changed(false) }
        main.removeCallbacks(silence); main.postDelayed(silence, SILENCE_MS)
        main.removeCallbacks(tooLong); main.postDelayed(tooLong, MAX_LISTEN_MS)
    }

    /** reply = 답장할 메시지(그러면 들은 말을 ChatGPT에 묻지 않고, 보낼 글로 확인을 받는다) */
    private fun begin(reason: String, reply: ReplyTarget? = null) {
        val c = ctx ?: return
        stopListening()
        main.removeCallbacks(autoClose); main.removeCallbacks(thinkTimeout); main.removeCallbacks(giveUp)
        val my = ++gen
        if (localBusy) { localBusy = false; llmAbort() }
        followUp = reason == "다시 말하기"
        usingGlasses = glassesReady()
        replyTo = reply; onConfirm = null
        state = State.LISTENING; status = prompt; heard = ""; answer = ""; choices = emptyList(); cursor = 0
        micHeard = false; speechError = ""; retryWhenUncovered = false
        Hub.log("비서: 듣기 시작($reason, ${if (usingGlasses) "안경" else "폰"} 마이크)")
        stream = SpeechStream(c, usingGlasses, { AppSettings.recLang },
            onPartial = { t -> main.post { if (my == gen && state == State.LISTENING) clean(t).let { x -> if (x != heard) { heard = x; changed(false) } } } },
            // 들은 말이 없으면(부르는 말·군말뿐이면 말할 시간을 다시 준다. 잡음을 받아쓴 "."은 없던 일로)
            onFinal = { t -> main.post { if (my == gen && state == State.LISTENING) clean(t).let { x -> if (x.isNotBlank()) heardAll(x) else if (Voice.hasWords(Voice.koFix(t, AppSettings.recLang), AppSettings.recLang)) onlyFiller(t) } } },
            onStatus = { s -> main.post { if (my == gen && state == State.LISTENING) onSpeechStatus(s) } },
        ).also { it.start() }
        main.postDelayed(micCheck, MIC_CHECK_MS); main.postDelayed(silence, SILENCE_MS); main.postDelayed(tooLong, MAX_LISTEN_MS)
        // 말하는 동안 폰 안 LLM을 불러 두고 지시문을 계산해 둔다
        if (reply == null && AppSettings.assistEngine != "chatgpt" && llmReady()) llmWarm()
        changed()
    }

    private fun onSpeechStatus(s: String) {
        when {
            s.startsWith("듣는") -> { if (status != prompt) { status = prompt; changed(false) } }
            "오류 9" in s -> notice("마이크 권한이 없어서 들을 수 없어요.\n폰 앱에서 마이크 권한을 허용해 주세요.")
            "쓸 수 없어요" in s || "에서만 돼요" in s || "시작 실패" in s -> notice(s)
            else -> { if ("오류" in s) speechError = s.substringBefore(','); status = s; changed(false) }
        }
    }

    private fun stopListening() {
        stream?.stop(); stream = null
        main.removeCallbacks(micCheck); main.removeCallbacks(silence); main.removeCallbacks(tooLong)
    }

    private val micCheck = Runnable {
        if (state != State.LISTENING || !usingGlasses) return@Runnable
        micHeard = GlassesMic.receiving
        Hub.log("비서: 안경 마이크 소리 " + (if (micHeard) "들어옴" else "아직 안 들어옴") + (if (covered) " (눈길 화면이 가려져 있음)" else ""))
    }

    /** 5초 동안 한 마디도 못 들었다 */
    private val silence = Runnable {
        if (state != State.LISTENING || stream == null || heard.isNotBlank()) return@Runnable
        micHeard = micHeard || GlassesMic.receiving
        val noAudio = usingGlasses && !micHeard
        if (noAudio && covered) {
            // 다른 화면(Even AI)이 떠 있는 동안 안경 마이크 소리가 오지 않았다 → 그 화면이 걷히면 다시 듣는다
            stopListening(); retryWhenUncovered = true
            status = "앞의 화면이 닫히면 다시 듣습니다"
            Hub.log("비서: 눈길 화면이 가려져 있는 동안 안경 마이크 소리가 오지 않음 → 걷히면 다시 듣습니다")
            main.postDelayed(giveUp, WAIT_UNCOVER_MS)
            changed()
        } else notice(when {
            speechError.isNotBlank() -> "음성인식이 되지 않았어요($speechError).\n폰 앱 설정의 음성인식에서 엔진을 바꿔 보세요."
            noAudio -> "안경 마이크에서 소리가 오지 않았어요."
            else -> "말소리를 듣지 못했어요."
        })
    }
    private val giveUp = Runnable { if (retryWhenUncovered) close() }

    /** 가장 길게 10초: 들은 데까지로 보낸다 */
    private val tooLong = Runnable {
        if (state == State.LISTENING && stream != null) { if (heard.isNotBlank()) heardAll(heard) else silence.run() }
    }

    /** 오른쪽 탭: 말이 끝나기를 기다리지 않고 들은 데까지 바로 보낸다 */
    fun sendNow() { if (state == State.LISTENING && heard.isNotBlank()) heardAll(heard) }

    /** 다 들었다: 답장이면 보낼 글로 확인을 받고, 아니면 ChatGPT에 묻는다 */
    private fun heardAll(text: String) { val r = replyTo; if (r != null) confirmReply(r, text) else submit(text) }

    // ───── 답장: 확인을 받은 뒤에만 보낸다 ─────
    private fun confirmReply(r: ReplyTarget, text: String) {
        stopListening()
        main.removeCallbacks(thinkTimeout); main.removeCallbacks(giveUp)
        gen++
        replyTo = r
        heard = text; answer = ""; choices = emptyList(); state = State.CONFIRM; status = ""
        confirmTitle = "${r.sender}(${r.app})에게 답장"
        onConfirm = {
            val c = ctx
            val err = if (c == null) "보내지 못했어요." else ReplyStore.send(c, r.key, text)
            Hub.log("비서: 답장 " + if (err == null) "보냄" else "실패(${err.replace('\n', ' ')})")
            heard = ""; replyTo = null
            if (err == null) finish("${r.sender}에게 보냈어요.\n\n\"$text\"", brief = true) else finish(err)
        }
        armClose(CONFIRM_MS)        // 확인이 없으면 보내지 않고 닫는다
        changed()
    }

    /** 확인 화면에서 오른쪽 탭 */
    fun confirm() { if (state == State.CONFIRM) { val f = onConfirm; onConfirm = null; f?.invoke() } }

    /** 확인 화면에서 스와이프: 같은 사람에게 보낼 말을 다시 듣는다 */
    fun redo() { if (state == State.CONFIRM) replyTo?.let { begin("다시 말하기", it) } }

    // ───── 묻기 ─────
    private val thinkTimeout = Runnable {
        if (state != State.THINKING) return@Runnable
        if (localBusy) { localBusy = false; llmAbort() }
        finish("답이 오지 않았어요. 잠시 뒤에 다시 해 주세요.")
    }

    private fun submit(q: String) {
        val c = ctx ?: return
        stopListening()
        main.removeCallbacks(autoClose); main.removeCallbacks(giveUp)
        val my = ++gen
        onConfirm = null
        heard = q; answer = ""; choices = emptyList(); state = State.THINKING; status = "생각하는 중…"
        Hub.log("비서: 들은 말 \"$q\"")
        changed()
        if (AppSettings.heyEvenStock && aiOpen) sendStock(ask = q)
        // 1) 날씨·일정·할 일·지금 시각: 폰에 있는 정보로 바로 답한다
        LocalAnswer.route(q, now())?.let { finish(local(c, it), q); return }
        // 2) 이어지는 대화의 짧은 대답("응", "그래"): 명령으로 풀지 않고 앞의 대화와 함께 답하게 한다
        if (inConversation() && Voice.isFiller(q)) { converse(c, q, my); return }
        val engine = AppSettings.assistEngine
        when {
            engine != "chatgpt" && llmReady() -> askLocal(c, q, my)
            engine == "local" -> finish("폰 안 LLM 모델이 없어요.\n폰 앱 설정의 \"폰 안 LLM\"에서 모델을 받아 주세요.")
            else -> askChatGpt(c, q, my)
        }
    }

    private fun askChatGpt(c: Context, q: String, my: Int) {
        if (!ChatGpt.signedIn) { finish("ChatGPT에 로그인해야 대답할 수 있어요.\n폰 앱 설정의 ChatGPT에서 로그인하거나, \"폰 안 LLM\"에서 모델을 받아 주세요."); return }
        status = "생각하는 중…"; changed(false)
        main.removeCallbacks(thinkTimeout); main.postDelayed(thinkTimeout, THINK_TIMEOUT_MS)
        ChatGpt.ask(Voice.instructions(now(), ZoneId.systemDefault().id, recentHistory()), q) { text, err ->
            if (my != gen || state != State.THINKING) return@ask
            main.removeCallbacks(thinkTimeout)
            if (text.isNullOrBlank()) finish("ChatGPT에 묻지 못했어요.\n${err ?: "답이 비어 있어요"}") else act(c, q, Voice.parse(text))
        }
    }

    /** 대화 이어 가기: ChatGPT에 로그인돼 있으면 ChatGPT(앞의 대화를 함께 보냄), 아니면 폰 안 LLM */
    private fun converse(c: Context, q: String, my: Int) {
        val engine = AppSettings.assistEngine
        when {
            engine != "local" && ChatGpt.signedIn -> askChatGpt(c, q, my)
            engine != "chatgpt" && llmReady() -> answerLocal(q, my)
            engine == "local" -> finish("폰 안 LLM 모델이 없어요.\n폰 앱 설정의 \"폰 안 LLM\"에서 모델을 받아 주세요.")
            else -> askChatGpt(c, q, my)
        }
    }

    // ───── 폰 안 LLM ─────
    private fun askLocal(c: Context, q: String, my: Int) {
        status = "폰 안 LLM이 생각하는 중…"; changed(false)
        main.removeCallbacks(thinkTimeout); main.postDelayed(thinkTimeout, THINK_TIMEOUT_MS)
        localBusy = true
        val prev = recentHistory().lastOrNull()?.first
        llmCommand(q, prev) { json, err ->
            if (my != gen || state != State.THINKING) return@llmCommand
            localBusy = false
            main.removeCallbacks(thinkTimeout)
            val auto = AppSettings.assistEngine == "auto" && ChatGpt.signedIn
            if (json == null) {
                if (auto) { Hub.log("비서: 폰 안 LLM이 풀지 못함($err) → ChatGPT"); askChatGpt(c, q, my) }
                else finish("폰 안 LLM이 답하지 못했어요.\n${err ?: ""}".trim())
                return@llmCommand
            }
            val intent = Brain.parse(json, q, now(), prev)
            Hub.log("비서: 폰 안 LLM → ${Brain.kind(intent)}")
            when (intent) {
                is Brain.Intent.Act -> act(c, q, intent.action)
                is Brain.Intent.Local -> finish(local(c, intent.ask), q)
                Brain.Intent.Ask -> if (auto) askChatGpt(c, q, my) else answerLocal(q, my)
            }
        }
    }

    /** 그냥 질문인데 ChatGPT를 쓸 수 없다: 폰 안 LLM이 짧게 답한다 */
    private fun answerLocal(q: String, my: Int) {
        status = "폰 안 LLM이 답을 쓰는 중…"; changed(false)
        main.removeCallbacks(thinkTimeout); main.postDelayed(thinkTimeout, THINK_TIMEOUT_MS)
        localBusy = true
        llmAnswer(q, now(), recentHistory()) { text, err ->
            if (my != gen || state != State.THINKING) return@llmAnswer
            localBusy = false
            main.removeCallbacks(thinkTimeout)
            if (text.isNullOrBlank()) finish("폰 안 LLM이 답하지 못했어요.\n${err ?: "답이 비어 있어요"}")
            else finish("$text\n\n${Brain.LOCAL_TAG}", q)
        }
    }

    /** 폰에 있는 정보로 답한다(날씨·일정·할 일·지금 시각) */
    private fun local(c: Context, a: LocalAnswer.Ask): String {
        val n = now(); val today = n.toLocalDate()
        Hub.log("비서: 폰 정보로 답함(${a::class.simpleName})")
        return when (a) {
            is LocalAnswer.Ask.Weather -> LocalAnswer.weather(a.day, today, weatherNow())
            is LocalAnswer.Ask.Schedule -> {
                val ok = calendarAllowed(c)
                val days = generateSequence(a.from) { it.plusDays(1) }.takeWhile { !it.isAfter(a.to) }.take(14).toList()
                LocalAnswer.schedule(a.from, a.to, today, if (ok) days.associateWith { dayEvents(c, it) } else emptyMap(), ok)
            }
            LocalAnswer.Ask.Todos -> LocalAnswer.todos(Todos.list(c), today)
            LocalAnswer.Ask.Time -> LocalAnswer.time(n)
            is LocalAnswer.Ask.Calc -> a.text
        }
    }

    private fun act(c: Context, q: String, a: Voice.Action) {
        when (a) {
            is Voice.Action.Answer -> finish(a.text, q)
            is Voice.Action.AddTodo -> { Todos.add(c, a.title, a.due); Hub.log("비서: 할 일을 추가했습니다"); finish(Voice.todoDone(a), q) }
            is Voice.Action.AddEvent -> when (val r = addEvent(c, a)) {
                is CalendarWriter.Result.Ok -> { onEventAdded?.invoke(); finish(Voice.eventDone(a, r.calendar), q) }
                is CalendarWriter.Result.Fail -> { Hub.log("비서: 일정을 추가하지 못했습니다: ${r.why.replace('\n', ' ')}"); finish("일정을 추가하지 못했어요.\n${Voice.eventWhen(a)}  ${a.title}\n\n${r.why}") }
            }
            is Voice.Action.Navigate -> navigate(a.place, a.mode)
            is Voice.Action.Reply -> {
                // 누구에게 보낼지: 말한 이름이 있으면 그 사람의 가장 최근 메시지, 없으면 가장 최근에 온 메시지(답장 길이 있는 것만)
                val want = TmapFollow.norm(a.to)
                val m = MessageStore.recent().firstOrNull { ReplyStore.canReply(it.key) && (want.isEmpty() || want in TmapFollow.norm(it.sender)) }
                if (m == null) finish(if (want.isEmpty()) "답장할 수 있는 메시지가 없어요." else "\"${a.to}\"에게서 온, 답장할 수 있는 메시지가 없어요.")
                else confirmReply(ReplyTarget(m.key, m.app, m.sender), a.text)
            }
        }
    }

    private var navMode = "car"

    private fun navigate(place: String, mode: String = "car") {
        val my = gen
        navMode = mode
        status = "\"$place\" 찾는 중…"; changed(false)
        main.removeCallbacks(thinkTimeout); main.postDelayed(thinkTimeout, THINK_TIMEOUT_MS)
        DriveSource.search(place) { found, err ->
            if (my != gen || state != State.THINKING) return@search
            main.removeCallbacks(thinkTimeout)
            if (found == null) { finish("장소를 찾지 못했어요.\n${err ?: ""}".trim()); return@search }
            when (val pick = TmapFollow.choose(place, found)) {
                is TmapFollow.Pick.One -> go(pick.poi)
                is TmapFollow.Pick.Ask -> { gen++; choices = pick.candidates; cursor = 0; state = State.CHOOSE; status = ""; armClose(CHOOSE_MS); changed() }
                TmapFollow.Pick.None -> finish("\"$place\"을(를) 찾지 못했어요.")
            }
        }
    }

    private fun go(poi: Tmap.Poi) {
        val tm = DriveSource.TravelMode.fromKey(navMode)
        Hub.log("비서: ${tm.title} 길안내 시작 → ${poi.name}")
        if (tm == DriveSource.TravelMode.WALK && ActivityTracker.kind != ActivityTracker.Kind.WALK) ActivityTracker.start(ActivityTracker.Kind.WALK)
        if (tm == DriveSource.TravelMode.BIKE && ActivityTracker.kind != ActivityTracker.Kind.BIKE) ActivityTracker.start(ActivityTracker.Kind.BIKE)
        DriveSource.navigate(poi, mode = tm)
        close(silent = true)
        onNavigate?.invoke()
    }

    /** 길안내 후보 고르기 */
    fun move(d: Int) {
        if (state != State.CHOOSE || choices.isEmpty()) return
        cursor = (cursor + d + choices.size) % choices.size
        armClose(CHOOSE_MS); changed(false)
    }
    fun pick() { if (state == State.CHOOSE) choices.getOrNull(cursor)?.let { go(it) } }

    // ───── 답 보여 주기와 닫기 ─────
    private var closeDelay = BRIEF_MS
    private val autoClose = Runnable { close() }

    /** ms 뒤에 닫는다. 눈길 화면이 덮여 있으면 걷힌 다음부터 센다(걷히면 setCovered가 다시 부른다) */
    private fun armClose(ms: Long) {
        closeDelay = ms
        main.removeCallbacks(autoClose)
        main.postDelayed(autoClose, if (covered) WAIT_UNCOVER_MS + ms else ms)
    }

    /** 답을 넘겨 보는 동안에는 닫는 시간을 다시 센다 */
    fun touch() { if (state == State.ANSWER) armClose(closeDelay) }

    private fun finish(text: String, question: String? = null, brief: Boolean = false) {
        stopListening()
        main.removeCallbacks(thinkTimeout); main.removeCallbacks(giveUp)
        gen++
        state = State.ANSWER; answer = text; status = ""; choices = emptyList(); retryWhenUncovered = false; onConfirm = null
        if (question != null) remember(question, text)
        if (AppSettings.heyEvenStock && aiOpen) sendStock(reply = text)
        armClose(if (brief) BRIEF_MS else Voice.readingMs(text))
        changed()
    }

    /** 물은 말 없이 띄우는 짧은 알림("못 들었어요") */
    private fun notice(text: String) { heard = ""; finish(text, brief = true) }

    /** silent = 듣는 쪽에 알리지 않는다(화면 쪽이 스스로 닫는 중일 때) */
    fun close(silent: Boolean = false) {
        if (state == State.IDLE) return
        if (localBusy) { localBusy = false; llmAbort() }
        stopListening()
        main.removeCallbacks(autoClose); main.removeCallbacks(thinkTimeout); main.removeCallbacks(giveUp)
        gen++
        state = State.IDLE; status = ""; heard = ""; answer = ""; choices = emptyList(); cursor = 0; retryWhenUncovered = false
        onConfirm = null; replyTo = null; confirmTitle = ""
        if (silent) Hub.emit("assistant", toMap()) else changed()
    }

    // ───── 이어 묻기: 바로 앞에 주고받은 말을 함께 보낸다 ─────
    private val history = ArrayList<Triple<Long, String, String>>()
    private fun remember(q: String, a: String) { history += Triple(System.currentTimeMillis(), q, a); while (history.size > 3) history.removeAt(0) }
    private fun recentHistory(): List<Pair<String, String>> {
        val t = System.currentTimeMillis()
        return history.filter { t - it.first < HISTORY_MS }.takeLast(2).map { it.second to it.third }
    }

    fun toMap(): Map<String, Any?> = mapOf(
        "state" to state.name, "status" to (if (state == State.CONFIRM) confirmTitle else status), "heard" to heard, "answer" to answer, "cursor" to cursor,
        "choices" to choices.map { mapOf("name" to it.name, "address" to it.address) }, "covered" to covered, "aiOpen" to aiOpen,
    )
}
