package com.cortana.nungil

import android.content.Context
import com.cortana.nungil.g2.EvenHub
import com.cortana.nungil.g2.G2Session
import com.cortana.nungil.screens.ScreenManager
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 앱 전체가 공유하는 중심점. 안경 세션 하나와, 그 소식을 듣는 쪽(플러그인=TS 화면, 서비스)을 잇는다.
 * 안경 세션은 액티비티가 아니라 이 객체에 매달려 있으므로 화면이 꺼져도 유지된다(포그라운드 서비스가 프로세스를 지킴).
 */
object Hub {
    interface Sink {
        fun emit(type: String, data: Map<String, Any?>)
    }

    private val sinks = CopyOnWriteArrayList<Sink>()

    /**
     * 폰 앱 화면(TS)이 지금 보이는지. 안 보이는 동안에는 안경 화면 미리보기·주행 상태처럼 자주 바뀌는 것을 만들지도 보내지도 않는다
     * (주행 중에는 1초마다 그림 넷을 글자로 바꿔 웹 화면으로 넘기고 있었다). 다시 보이면 플러그인이 지금 것을 한 번 보내게 한다.
     */
    @Volatile var uiVisible = false
    fun addSink(s: Sink) { sinks.add(s) }
    fun removeSink(s: Sink) { sinks.remove(s) }
    fun emit(type: String, data: Map<String, Any?>) = sinks.forEach { runCatching { it.emit(type, data) } }
    fun log(line: String) {
        // Logcat에도 남긴다(태그 Nungil): 폰 화면이 꺼져 있으면 앱 화면 쪽 기록은 Logcat에 안 나온다
        runCatching { android.util.Log.i("Nungil", line) }
        val t = System.currentTimeMillis()
        LogStore.add(t, line)       // 폰에도 쌓아 둔다(화면이 꺼져 있던 동안의 일, 내보내기)
        emit("log", mapOf("line" to line, "t" to t))
    }

    @Volatile var session: G2Session? = null
        private set

    fun session(context: Context): G2Session = session ?: synchronized(this) {
        session ?: G2Session(context.applicationContext, object : G2Session.Listener {
            override fun onStatus(status: G2Session.Status, detail: String) {
                emit("status", mapOf("status" to status.name, "detail" to detail))
                if (status == G2Session.Status.READY) {
                    ScreenManager.onSessionReady(); com.cortana.nungil.audio.GlassesMic.onSessionReady(); com.cortana.nungil.data.Assistant.onSessionReady()
                }
            }

            override fun onEvent(event: EvenHub.Event, arm: Char) {
                // 화면 조작이 아닌 다른 서비스의 신호(상태 보고, Even AI, 화면 주인 알림)도 목록에 올린다: eventMap이 뜻을 풀어 붙인다
                emit("glasses", eventMap(event) + ("arm" to arm.toString()))
                // "화면 나감" = 눈길 화면을 덮었던 안경의 다른 화면(Even AI 등)이 걷혔다
                if (event is EvenHub.Event.Sys && event.type == EvenHub.EventType.FOREGROUND_EXIT) com.cortana.nungil.data.Assistant.onUncovered()
                InputBus.fromGlasses(event)
            }

            override fun onRaw(arm: Char, sid: Int, flag: Int, pbHex: String) {
                // 원시 메시지 기록을 켠 동안에는 폰에 쌓는 로그에도 남긴다(내보낸 파일로 신호를 풀 수 있게)
                LogStore.add(System.currentTimeMillis(), "raw $arm sid=0x%x flag=0x%x %s".format(sid, flag, pbHex))
                emit("raw", mapOf("arm" to arm.toString(), "sid" to sid, "flag" to flag, "hex" to pbHex))
            }

            override fun onRender(arm: Char, data: ByteArray) {
                // 안경 마이크 LC3 묶음이 여기로 온다
                com.cortana.nungil.audio.GlassesMic.onPacket(arm, data)
                if (session?.rawLog == true) emit("render", mapOf("arm" to arm.toString(), "bytes" to data.size))
            }

            override fun onLog(line: String) = log(line)

            override fun onLeftArm(ready: Boolean) { if (ready) com.cortana.nungil.audio.GlassesMic.onSessionReady() }

            override fun onBondChanged() { session?.let { emit("pair", it.pairInfo()) } }
        }).also {
            LogStore.init(context)
            session = it
            ScreenManager.start(context)
            com.cortana.nungil.data.Assistant.attach(it)      // "헤이 이븐" 신호(Even AI, 화면 주인)를 듣는다
        }
    }

    fun eventMap(e: EvenHub.Event): Map<String, Any?> = when (e) {
        is EvenHub.Event.ListSelect -> mapOf("kind" to "list", "container" to e.container, "index" to e.index, "item" to e.item, "type" to e.type)
        is EvenHub.Event.Text -> mapOf("kind" to "text", "container" to e.container, "type" to e.type)
        is EvenHub.Event.Sys -> mapOf("kind" to "sys", "type" to e.type, "source" to e.source, "exitReason" to e.exitReason)
        is EvenHub.Event.Private -> mapOf("kind" to "private", "container" to e.container, "eventId" to e.eventId, "data" to e.data)
        is EvenHub.Event.Ack -> mapOf("kind" to "ack", "cmd" to e.cmd, "magic" to e.magic)
        // 다른 서비스의 신호: 뜻을 풀어서(service = 어느 서비스, text = 풀이). 못 푼 것(known = false)은 칸 번호=값으로 남긴다
        is EvenHub.Event.Unknown -> signals.line(e.sid, e.flag, EvenHub.unhex(e.hex)).let { l ->
            mapOf("kind" to "unknown", "sid" to e.sid, "flag" to e.flag, "hex" to e.hex, "service" to l.service, "text" to l.text, "known" to l.known)
        }
    }
    /** 상태 보고가 이어질 때 바뀐 것만 말해 주려고 지난 보고를 기억한다(세션 스레드에서만 쓴다) */
    private val signals = com.cortana.nungil.g2.Signals.Tracker()
}

/**
 * 입력 버스: 안경 터치·반지·리모컨 키를 같은 명령으로 바꾼다.
 * M1에서는 명령을 TS 화면으로 알리기만 한다(화면 엔진은 M3에서 Kotlin으로 붙인다).
 */
object InputBus {
    /** HOME = 다음 모드, MODE_PREV = 이전 모드 */
    /** CYCLE = 다음 화면, 모드의 마지막 화면이면 다음 모드 */
    /** ZOOM = 카드 확대 / 다시 일상으로 */
    /** SCREEN = 안경 화면 켜기·끄기(두 번 탭) */
    /** ASSIST = 비서 부르기("헤이 이븐"이라고 말하는 대신 손짓으로) */
    enum class Command { NEXT, PREV, SELECT, BACK, HOME, MODE_PREV, CYCLE, ZOOM, TOGGLE, SCREEN, ASSIST, NONE }

    /**
     * 안경 몸짓 → 명령. 폰 앱 설정에서 바꾼다(AppSettings.gestures).
     * 몸짓 이름: L_TAP R_TAP L_UP L_DOWN R_UP R_DOWN ANY_UP ANY_DOWN DOUBLE LONG
     * (두 번 탭은 화면 켜기·끄기. 앱 화면이 떠 있는 동안에는 안경이 스스로 화면을 끄고 켜지 않아서 앱이 한다.
     *  두 번 탭 이벤트가 앱까지 오는지는 실험 탭 "안경 입력"에 "두 번 탭"이 찍히는지로 확인한다)
     * (어느 쪽 다리인지 알려 주지 않는 이벤트는 ANY_*로 처리)
     */
    val DEFAULT_GESTURES: Map<String, Command> = linkedMapOf(
        "R_TAP" to Command.SELECT,
        "L_TAP" to Command.BACK,
        "R_UP" to Command.PREV,
        "R_DOWN" to Command.NEXT,
        "L_UP" to Command.PREV,
        "L_DOWN" to Command.NEXT,
        "ANY_UP" to Command.PREV,
        "ANY_DOWN" to Command.NEXT,
        "ANY_TAP" to Command.NONE,
        "DOUBLE" to Command.SCREEN,
        "LONG" to Command.TOGGLE,
    )
    @Volatile var gestures: Map<String, Command> = DEFAULT_GESTURES
    private var lastSide: String? = null
    private var lastSideAt = 0L

    /** 안경이 스와이프한 쪽을 알려 주지 않을 때 쓰는 배치: 왼쪽 탭 = 다음 화면(끝나면 다음 모드), 스와이프 = 위아래 */
    val SIMPLE_GESTURES: Map<String, Command> = linkedMapOf(
        "R_TAP" to Command.SELECT, "L_TAP" to Command.CYCLE,
        "R_UP" to Command.PREV, "R_DOWN" to Command.NEXT, "L_UP" to Command.PREV, "L_DOWN" to Command.NEXT,
        "ANY_UP" to Command.PREV, "ANY_DOWN" to Command.NEXT, "ANY_TAP" to Command.NONE, "DOUBLE" to Command.SCREEN, "LONG" to Command.BACK,
    )


    /** 리모컨 키코드 → 명령. 기본값은 MIT-BTR02 같은 페이지 넘김 리모컨 기준. 키 학습 기능으로 바꿀 수 있게 할 예정. */
    private fun defaultKeys(): Map<Int, Command> = mapOf(
        android.view.KeyEvent.KEYCODE_PAGE_DOWN to Command.NEXT,
        android.view.KeyEvent.KEYCODE_PAGE_UP to Command.PREV,
        android.view.KeyEvent.KEYCODE_DPAD_RIGHT to Command.NEXT,
        android.view.KeyEvent.KEYCODE_DPAD_LEFT to Command.PREV,
        android.view.KeyEvent.KEYCODE_DPAD_DOWN to Command.NEXT,
        android.view.KeyEvent.KEYCODE_DPAD_UP to Command.PREV,
        android.view.KeyEvent.KEYCODE_MEDIA_NEXT to Command.NEXT,
        android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS to Command.PREV,
        android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE to Command.TOGGLE,
        android.view.KeyEvent.KEYCODE_ENTER to Command.SELECT,
        android.view.KeyEvent.KEYCODE_DPAD_CENTER to Command.SELECT,
        android.view.KeyEvent.KEYCODE_BACK to Command.BACK,
        android.view.KeyEvent.KEYCODE_ESCAPE to Command.BACK,
        android.view.KeyEvent.KEYCODE_HOME to Command.HOME,
    )

    val keyMap: MutableMap<Int, Command> = java.util.concurrent.ConcurrentHashMap(defaultKeys())
    fun resetKeyMap() { keyMap.clear(); keyMap.putAll(defaultKeys()) }

    /** 키 배우기: 다음에 눌린 키를 이 명령에 묶는다(폰 앱 설정). */
    @Volatile var learning: Command? = null

    /** 리모컨 키를 가로챌지(true면 폰에 안 넘김). M1 기본값 false: 확인만 하고 폰 동작은 그대로. */
    @Volatile var consumeMappedKeys = false

    fun fromKey(keyCode: Int, keyName: String, device: String, down: Boolean): Boolean {
        val learn = learning
        if (learn != null) {
            if (!down) return true
            learning = null
            keyMap[keyCode] = learn
            com.cortana.nungil.data.AppSettings.saveKeys()
            Hub.emit("keyLearned", mapOf("code" to keyCode, "name" to keyName, "command" to learn.name))
            return true
        }
        // 안경(블루투스 입력 장치)이 보내는 미디어 키는 무시하고 삼킨다(왼쪽 탭에 음악이 멈추는 문제)
        val fromGlasses = Regex("even|g2", RegexOption.IGNORE_CASE).containsMatchIn(device)
        val media = keyCode in setOf(85, 86, 87, 88, 126, 127) // 재생·멈춤, 정지, 다음, 이전, 재생, 일시정지
        if (fromGlasses && media && com.cortana.nungil.data.AppSettings.ignoreGlassesMediaKeys) {
            Hub.emit("key", mapOf("code" to keyCode, "name" to keyName, "device" to device, "down" to down, "command" to "IGNORED"))
            return true
        }
        val cmd = keyMap[keyCode] ?: Command.NONE
        Hub.emit("key", mapOf("code" to keyCode, "name" to keyName, "device" to device, "down" to down, "command" to cmd.name))
        if (down && cmd != Command.NONE) dispatch(cmd, "remote")
        return consumeMappedKeys && cmd != Command.NONE
    }

    fun fromGlasses(e: EvenHub.Event) {
        val type = when (e) {
            is EvenHub.Event.Sys -> e.type
            is EvenHub.Event.Text -> e.type
            is EvenHub.Event.ListSelect -> e.type
            else -> return
        }
        // 어느 쪽 다리인지: 시스템 이벤트(Sys)만 알려 준다. 글 상자에서 온 스와이프(Text)에는 없다.
        // → 바로 앞(0.7초 안) 시스템 이벤트의 쪽을 빌려 쓰고, 그것도 없으면 "쪽 모름"
        val now = System.currentTimeMillis()
        val sysSide = when {
            e is EvenHub.Event.Sys && e.source == EvenHub.Source.GLASSES_L -> "L"
            e is EvenHub.Event.Sys && e.source == EvenHub.Source.GLASSES_R -> "R"
            else -> null
        }
        if (sysSide != null) { lastSide = sysSide; lastSideAt = now }
        val side = sysSide ?: if (now - lastSideAt < 700) lastSide else null
        val gesture = when (type) {
            // 어느 쪽인지 모르는 탭은 따로(기본: 무시) — 왼쪽 탭이 오른쪽(재생·멈춤)으로 잘못 가지 않게
            EvenHub.EventType.CLICK -> when (side) { "L" -> "L_TAP"; "R" -> "R_TAP"; else -> "ANY_TAP" }
            EvenHub.EventType.DOUBLE_CLICK -> "DOUBLE"
            EvenHub.EventType.SCROLL_TOP -> (side ?: "ANY") + "_UP"
            EvenHub.EventType.SCROLL_BOTTOM -> (side ?: "ANY") + "_DOWN"
            EvenHub.EventType.LONG_PRESS -> "LONG"
            else -> return
        }
        val kind = when (e) { is EvenHub.Event.Sys -> "sys(source=${e.source})"; is EvenHub.Event.Text -> "text"; else -> "list" }
        val cmd = gestures[gesture] ?: Command.NONE
        Hub.emit("gesture", mapOf("gesture" to gesture, "command" to cmd.name, "kind" to kind))
        if (cmd != Command.NONE) dispatch(cmd, "glasses")
    }

    private fun dispatch(cmd: Command, from: String) {
        Hub.emit("command", mapOf("command" to cmd.name, "from" to from))
        ScreenManager.onCommand(cmd)
    }
}
