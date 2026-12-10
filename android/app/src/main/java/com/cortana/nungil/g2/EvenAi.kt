package com.cortana.nungil.g2

/**
 * Even AI 서비스(sid 0x07): "헤이 이븐"을 알아들었을 때 안경이 쓰는 통로.
 *
 * 메시지 모양은 공개된 역분석 정의(g2-kit의 even_ai: EvenAIDataPackage)를 따른다. 펌웨어 2.5.0.14에서 실제로 본 것:
 *   깨어남  08 01 | 10 <번호> | 1a { 08 01, 1a { 08 01, 10 01 } } | 70 <회차>     CTRL, status = WAKE_UP
 *   끝냄    08 01 | 10 <번호> | 1a { 08 03 } | 70 <회차>                           CTRL, status = EXIT
 * 깨어나면 안경은 자기 Even AI 화면으로 눈길 화면을 덮고(EvenHub 시스템 이벤트 4, 화면 주인 알림 sid 0x0d),
 * 폰이 아무 답도 하지 않으면 20초 뒤에 스스로 끝낸다(끝냄 신호 → 시스템 이벤트 5).
 *
 * 필드 14(회차)는 정의에 없는 필드로, 깨어남과 끝냄에 같은 값이 온다. 뜻은 짐작이라 우리가 보낼 때는 받은 값을 그대로 돌려준다.
 * 폰이 보내는 쪽(닫기·질문·답)은 정의만 보고 만든 것이라 안경이 받아 주는지는 기기에서 확인해야 한다.
 */
object EvenAi {
    const val SID = 0x07

    object Cmd {
        const val CTRL = 1; const val VAD_INFO = 2; const val ASK = 3; const val ANALYSE = 4; const val REPLY = 5
        const val SKILL = 6; const val PROMPT = 7; const val EVENT = 8; const val HEARTBEAT = 9; const val CONFIG = 10
        const val COMM_RSP = 161
    }
    object Status { const val WAKE_UP = 1; const val ENTER = 2; const val EXIT = 3 }
    object Vad { const val START = 1; const val END = 2; const val TIMEOUT = 3 }

    data class Msg(
        val cmd: Int, val magic: Int,
        /** CTRL: 깨어남·들어감·끝냄 */
        val status: Int = 0,
        /** VAD_INFO: 말소리 시작·끝·시간 초과 */
        val vad: Int = 0,
        /** EVENT: 1 스크롤, 2 글 다 보여 줌 */
        val event: Int = 0,
        /** PROMPT: 안경이 띄우는 오류 안내 종류 */
        val prompt: Int = 0,
        /** 필드 14: 이번 깨어남의 번호(짐작) */
        val session: Int = 0,
        /** 응답·제어에 실린 오류 코드(0 = 없음) */
        val error: Int = 0,
    ) {
        val wake get() = cmd == Cmd.CTRL && status == Status.WAKE_UP
        val exit get() = cmd == Cmd.CTRL && status == Status.EXIT
    }

    fun decode(pb: ByteArray): Msg? {
        val m = PbReader.parse(pb) ?: return null
        if (!m.has(1)) return null
        return Msg(
            cmd = m.uint(1), magic = m.uint(2),
            status = m.message(3)?.uint(1) ?: 0,
            vad = m.message(4)?.uint(1) ?: 0,
            prompt = m.message(9)?.uint(1) ?: 0,
            event = m.message(10)?.uint(1) ?: 0,
            session = m.uint(14),
            error = (m.message(12)?.uint(1) ?: 0).takeIf { it != 0 } ?: m.message(3)?.uint(2) ?: 0,
        )
    }

    /** 기록에 남길 풀이. magic = 메시지 번호(#n)도 붙일지 */
    fun describe(m: Msg, magic: Boolean = true): String = when (m.cmd) {
        Cmd.CTRL -> when (m.status) { Status.WAKE_UP -> "깨어남(헤이 이븐)"; Status.ENTER -> "들어감"; Status.EXIT -> "끝냄"; else -> "제어 ${m.status}" }
        Cmd.VAD_INFO -> when (m.vad) { Vad.START -> "말소리 시작"; Vad.END -> "말소리 끝"; Vad.TIMEOUT -> "말소리 없음(시간 초과)"; else -> "말소리 ${m.vad}" }
        Cmd.EVENT -> when (m.event) { 1 -> "스크롤"; 2 -> "글 다 보여 줌"; else -> "이벤트 ${m.event}" }
        Cmd.PROMPT -> "안내 ${m.prompt}"
        Cmd.HEARTBEAT -> "살아 있음"
        Cmd.COMM_RSP -> "응답"
        else -> "명령 ${m.cmd}"
    } + (if (magic) " #${m.magic}" else "") + (if (m.error != 0) " 오류 ${m.error}" else "")

    private fun pkg(cmd: Int, magic: Int, session: Int, body: PbWriter.() -> Unit): ByteArray =
        PbWriter().uint(1, cmd).uint(2, magic).apply(body).uint(14, session).toByteArray()

    /** CTRL: Even AI 화면에 들어가라(ENTER) / 닫아라(EXIT). 안경이 스스로 보내는 끝냄 신호와 같은 모양 */
    fun ctrl(status: Int, magic: Int, session: Int = 0): ByteArray = pkg(Cmd.CTRL, magic, session) { message(3) { uint(1, status) } }

    /** ASK: 받아쓴 질문을 Even AI 화면에 보여 주기(정의: cmdCnt 1, streamEnable 2, textMode 3, text 4) */
    fun ask(text: String, count: Int, magic: Int, session: Int = 0): ByteArray =
        pkg(Cmd.ASK, magic, session) { message(5) { uint(1, count); bytes(4, text.toByteArray(Charsets.UTF_8)) } }

    /** REPLY: 답을 Even AI 화면에 보여 주기(정의: cmdCnt 1, streamEnable 2, textMode 3, text 4, fTextEnd 6) */
    fun reply(text: String, count: Int, end: Boolean, magic: Int, session: Int = 0): ByteArray =
        pkg(Cmd.REPLY, magic, session) { message(7) { uint(1, count); bytes(4, text.toByteArray(Charsets.UTF_8)); uint(6, if (end) 1 else 0) } }
}

/** 화면 주인 알림(sid 0x0d): 뒤에 깔린 앱과 그 위를 덮은 앱. 눈길(EvenHub 앱)은 224, Even AI는 7 */
object SyncInfo {
    const val SID = 0x0d
    const val APP_EVENHUB = 224
    const val APP_EVEN_AI = 7

    data class State(val background: Int, val foreground: Int)

    fun decode(pb: ByteArray): State? {
        val m = PbReader.parse(pb) ?: return null
        if (m.uint(1) != 1) return null              // OS_NOTIFY_SYNC_INFO
        val d = m.message(3) ?: return null
        return State(d.uint(1), d.uint(2))
    }
}
