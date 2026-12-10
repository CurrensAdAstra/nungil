package com.cortana.nungil.g2

/**
 * 화면 조작(EvenHub 이벤트) 말고 안경이 보내는 다른 서비스의 신호에 뜻을 붙인다(실험 탭 "안경 입력" 목록).
 * 메시지 모양은 g2-kit(MIT)의 역분석 정의(g2_setting, glasses_case, sync_info, even_ai, service_id_def)를 따른다.
 * 정의를 모르는 신호도 버리지 않는다: 서비스 이름과 "칸 번호=값"으로 보여 준다(다음에 풀 실마리).
 */
object Signals {
    /**
     * service = 어느 서비스가 보냈는지, text = 풀이, known = 뜻을 풀었는지(false면 text는 칸 번호=값).
     * parts = 상태 보고의 항목들(이름 → 값). 같은 보고가 줄줄이 올 때 Tracker가 바뀐 것만 골라 보여 준다. kind = 보고 종류(견줄 짝)
     */
    data class Line(val service: String, val text: String, val known: Boolean, val parts: Map<String, String>? = null, val kind: String = "")

    /** 서비스 번호(sid) → 이름. g2-kit의 service_id_def */
    fun service(sid: Int): String = when (sid) {
        0x01 -> "대시보드"; 0x03 -> "메뉴"; 0x04 -> "알림"; 0x05 -> "번역"; 0x06 -> "텔레프롬프터"; EvenAi.SID -> "Even AI"; 0x08 -> "내비게이션"
        DeviceInfo.SID_SETTING -> "안경 설정"; 0x0a -> "받아쓰기"; 0x0b -> "대화"; 0x0c -> "빠른 목록"; SyncInfo.SID -> "화면 주인"; 0x0e -> "건강"
        0x0f -> "기록"; 0x10 -> "처음 설정"; 0x20 -> "모듈 설정"; 0x21 -> "시스템 알림"; 0x22 -> "시스템 닫기"; 0x80 -> "기기 설정"
        DeviceInfo.SID_CASE -> "안경집"; 0x90, 0x91 -> "반지"; in 0xc0..0xc7 -> "파일·펌웨어 전송"; Envelope.SID_EVENHUB -> "눈길 화면"
        else -> "서비스 0x%02x".format(sid)
    }

    /** 화면 주인 알림에 나오는 앱 번호 → 이름(서비스 번호와 같은 표) */
    fun app(id: Int): String = when (id) {
        SyncInfo.APP_EVENHUB -> "눈길"; SyncInfo.APP_EVEN_AI -> "Even AI"; 1 -> "대시보드"; 3 -> "메뉴"; 4 -> "알림"; 5 -> "번역"; 6 -> "텔레프롬프터"
        8 -> "내비게이션"; 9 -> "설정"; 10 -> "받아쓰기"; 11 -> "대화"; 12 -> "빠른 목록"; 14 -> "건강"; 16 -> "처음 설정"; 33 -> "시스템 알림"; 34 -> "시스템 닫기"
        else -> "이름 모르는 화면($id)"
    }

    fun describe(sid: Int, flag: Int, pb: ByteArray): Line {
        val name = service(sid)
        val m = PbReader.parse(pb) ?: return Line(name, "풀 수 없는 바이트 ${EvenHub.hex(pb).take(80)}", false)
        val known: Line? = when (sid) {
            EvenAi.SID -> EvenAi.decode(pb)?.let { Line(name, EvenAi.describe(it, magic = false), true) }
            SyncInfo.SID -> SyncInfo.decode(pb)?.let { Line(name, sync(it), true) }
            DeviceInfo.SID_SETTING -> setting(name, m)
            DeviceInfo.SID_CASE -> DeviceInfo.parseCase(pb)?.let { c ->
                val p = linkedMapOf("배터리" to "${c.battery}%" + (if (c.charging) " 충전 중" else ""), "뚜껑" to (if (c.lidOpen) "열림" else "닫힘"),
                    "안경" to (if (c.glassesInCase) "들어 있음" else "꺼냄"))
                Line(name, join(p), true, p, "case")
            }
            else -> null
        }
        return known ?: Line(name, dump(m), false)
    }

    private fun join(p: Map<String, String>) = p.entries.joinToString(" · ") { "${it.key} ${it.value}" }

    private fun sync(s: SyncInfo.State): String = when {
        s.background == SyncInfo.APP_EVENHUB && s.foreground == 0 -> "눈길 화면이 보임"
        s.background == SyncInfo.APP_EVENHUB -> "눈길 위에 뜬 화면: ${app(s.foreground)}"
        s.foreground == 0 -> "바탕 화면: ${app(s.background)}"
        else -> "바탕 화면: ${app(s.background)} · 위에 뜬 화면: ${app(s.foreground)}"
    }

    /** sid 0x09 G2SettingPackage: 1 commandId, 2 magic, 4 지금 설정·상태, 5 안경에서 바뀐 것, 6 설정 요청의 답 */
    private fun setting(name: String, m: PbMessage): Line? = when (m.uint(1)) {
        2 -> m.message(4)?.let { r ->
            val p = LinkedHashMap<String, String>()
            // settingInfoType: 1 = 기본 설정 전부, 0 = 밝기만. proto3라 0·꺼짐은 바이트로 오지 않는다 → 없는 칸은 0으로 읽는다
            val basic = r.uint(1) == 1
            if (basic) p["배터리"] = "${r.uint(12)}%" + (if (r.uint(13) != 0) " 충전 중" else "")
            p["밝기"] = "${r.uint(2)}" + (if (r.uint(18) != 0) "(자동)" else "")
            if (basic) {
                p["고개 들면 켜기"] = if (r.uint(7) != 0) "${r.uint(8)}°" else "끔"
                p["착용 감지"] = if (r.uint(10) != 0) "켬" else "끔"
                p["방해 금지"] = if (r.uint(14) != 0) "켬" else "끔"
                p["화면 위치"] = "가로 ${r.uint(4)} 세로 ${r.uint(3)}"
                val l = r.string(5); val rr = r.string(6)
                if (l.isNotBlank() || rr.isNotBlank()) p["펌웨어"] = if (l == rr) l else "왼쪽 $l 오른쪽 $rr"
                if (r.uint(19) != 0) p["안 읽은 알림"] = "${r.uint(19)}개"
            }
            Line(name, join(p), true, p, if (basic) "basic" else "brightness")
        }
        3 -> m.message(5)?.let { d ->
            Line(name, "안경에서 바뀜: 방해 금지 ${if (d.uint(2) != 0) "켬" else "끔"}" + (if (d.has(1)) " · 보정 상태 ${d.uint(1)}" else ""), true)
        }
        4 -> m.message(6)?.let { d -> Line(name, "설정 요청의 답: ${if (d.uint(2) == 0) "됨" else "값이 맞지 않음"}", true) }
        else -> null
    }

    /** 뜻을 모르는 메시지: 칸 번호=값. 하위 메시지는 { }, 글자는 따옴표, 나머지 바이트는 16진수 */
    fun dump(m: PbMessage, depth: Int = 0): String {
        val sb = StringBuilder()
        for (f in m.fieldNumbers) for (v in m.values(f)) {
            if (sb.isNotEmpty()) sb.append(' ')
            sb.append(f).append('=')
            when (v) {
                is Long -> sb.append(v)
                is ByteArray -> {
                    val text = v.toString(Charsets.UTF_8)
                    val printable = v.isNotEmpty() && text.all { it == ' ' || it.isLetterOrDigit() || it in ".,:;-_/()[]%+#@" }
                    val sub = if (printable || v.isEmpty() || depth >= 3) null else PbReader.parse(v)?.takeIf { s -> s.fieldNumbers.isNotEmpty() && s.fieldNumbers.all { it in 1..400 } }
                    when {
                        v.isEmpty() -> sb.append("{}")
                        sub != null -> sb.append('{').append(dump(sub, depth + 1)).append('}')
                        printable -> sb.append('"').append(text).append('"')
                        else -> sb.append(EvenHub.hex(v))
                    }
                }
            }
        }
        return if (depth == 0 && sb.length > 160) sb.substring(0, 160) + "…" else sb.toString()
    }

    /**
     * 같은 종류의 상태 보고가 이어질 때, 지난 보고와 견줘 바뀐 것만 말해 준다.
     * (자동 밝기가 바뀔 때마다 안경이 설정 전체를 다시 보내는데, 그때마다 긴 줄이 되풀이되지 않게)
     */
    class Tracker {
        private val last = HashMap<String, Map<String, String>>()

        fun line(sid: Int, flag: Int, pb: ByteArray): Line {
            val l = describe(sid, flag, pb)
            val parts = l.parts ?: return l
            val prev = last.put("$sid:${l.kind}", parts) ?: return l
            val changed = parts.filter { (k, v) -> prev[k] != v }.map { (k, v) -> "$k " + (prev[k]?.let { "$it → " } ?: "") + v } +
                prev.keys.filter { it !in parts }.map { "$it 없어짐" }
            return l.copy(text = if (changed.isEmpty()) "같은 상태를 다시 알림" else changed.joinToString(" · "))
        }
    }
}
