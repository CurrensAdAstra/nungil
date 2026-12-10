package com.cortana.nungil.hud

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** 화면에 쓰는 데이터 모델(안드로이드 의존성 없음 → 단위 테스트 가능). */
data class Todo(val id: String, val title: String, val done: Boolean = false, val due: LocalDate? = null)
data class CalEvent(val title: String, val start: LocalDateTime, val allDay: Boolean, val end: LocalDateTime? = null)
data class Msg(val key: String, val app: String, val sender: String, val text: String, val time: LocalDateTime)
data class NowPlaying(val title: String, val artist: String, val durationMs: Long, val positionMs: Long, val playing: Boolean, val app: String)

/**
 * 배터리가 문턱(20%, 10%) 아래로 내려갈 때 한 번씩만 알린다.
 * 충전을 시작하면 처음부터, 충전 없이도 알린 문턱보다 5% 넘게 올라오면(다시 읽은 값이 달라졌을 때) 그 아래 문턱부터 다시 알릴 수 있다.
 */
class BatteryWatch(private val thresholds: List<Int> = listOf(20, 10)) {
    /** 이미 알린 가장 낮은 문턱 */
    private var warned: Int? = null

    /** 알려야 하면 그 문턱(20 또는 10), 아니면 null */
    fun check(level: Int?, charging: Boolean): Int? {
        if (level == null) return null
        if (charging) { warned = null; return null }
        warned?.let { w -> if (level > w + 5) warned = thresholds.filter { it >= level }.minOrNull() }
        val hit = thresholds.sorted().firstOrNull { level <= it } ?: return null
        if (warned?.let { hit >= it } == true) return null
        warned = hit
        return hit
    }
}

object Format {
    private val WEEK = arrayOf("월", "화", "수", "목", "금", "토", "일") // DayOfWeek 1..7

    /** 곧 시작하는 일정: 지금부터 leadMin분 안에 시작하는 것(종일 일정과 이미 시작한 것은 빼고) */
    fun dueSoon(events: List<CalEvent>, now: LocalDateTime, leadMin: Int): List<CalEvent> =
        if (leadMin <= 0) emptyList()
        else events.filter { !it.allDay && it.start.isAfter(now) && !it.start.isAfter(now.plusMinutes(leadMin.toLong())) }.sortedBy { it.start }

    /** 같은 일정을 두 번 알리지 않으려고 쓰는 이름표 */
    fun remindKey(e: CalEvent) = "${e.title}|${e.start}"

    /** "10분 뒤"(분은 올림). 1분도 안 남았으면 "곧" */
    fun inMinutes(t: LocalDateTime, now: LocalDateTime): String {
        val m = (java.time.Duration.between(now, t).seconds + 59) / 60
        return if (m <= 0) "곧" else "${m}분 뒤"
    }

    /** 폰 알림창의 연결 알림 한 줄. status = G2Session.Status 이름 */
    fun connectionText(status: String, glassesBattery: Int?): String = when (status) {
        "READY" -> "G2 안경 연결됨" + (glassesBattery?.let { " · 안경 배터리 $it%" } ?: "")
        "SCANNING" -> "G2 안경을 찾는 중"
        "CONNECTING", "PRELUDE" -> "G2 안경에 연결하는 중"
        "DISCONNECTED" -> "안경과 연결이 끊겼습니다 · 다시 찾는 중"
        "FAILED" -> "안경에 연결하지 못했습니다"
        else -> "G2 안경 연결 준비 중"
    }

    fun dow(d: LocalDate) = WEEK[d.dayOfWeek.value - 1]

    /** "14:02  12월 8일 (화)" */
    fun clock(now: LocalDateTime) =
        "%02d:%02d  %d월 %d일 (%s)".format(now.hour, now.minute, now.monthValue, now.dayOfMonth, dow(now.toLocalDate()))

    /** 일~토 한 줄, 오늘은 [8] */
    fun weekStrip(today: LocalDate): String {
        val sunday = today.minusDays((today.dayOfWeek.value % 7).toLong())
        return (0L until 7L).joinToString(" ") { i ->
            val d = sunday.plusDays(i)
            if (d == today) "[${d.dayOfMonth}]" else d.dayOfMonth.toString()
        }
    }

    /** 미완료 먼저 → 마감 빠른 순(없으면 뒤) → id */
    fun sortTodos(todos: List<Todo>): List<Todo> = todos.sortedWith(
        compareBy<Todo> { it.done }.thenBy { it.due == null }.thenBy { it.due }.thenBy { it.id },
    )

    /** 지난 마감 ▲, 오늘 마감 ■, 그 외 □, 완료 ● */
    fun todoLine(t: Todo, today: LocalDate): String {
        // 펌웨어 폰트에 있는 글자만 쓴다(‼ ✓ 는 없음)
        val mark = when {
            t.done -> "●"
            t.due != null && t.due.isBefore(today) -> "▲"
            t.due == today -> "■"
            else -> "□"
        }
        return "$mark ${t.title}"
    }

    fun eventLine(e: CalEvent) = if (e.allDay) "종일 ${e.title}" else "%02d:%02d %s".format(e.start.hour, e.start.minute, e.title)

    /** "카톡 3 · 텔레 1 · 문자 2" (0인 앱은 생략) */
    fun counts(counts: Map<String, Int>): String =
        counts.filterValues { it > 0 }.entries.joinToString(" · ") { "${it.key} ${it.value}" }


    fun ago(t: LocalDateTime, now: LocalDateTime): String {
        val min = java.time.Duration.between(t, now).toMinutes()
        return when {
            min < 1 -> "방금"
            min < 60 -> "${min}분 전"
            t.toLocalDate() == now.toLocalDate() -> "%02d:%02d".format(t.hour, t.minute)
            else -> "${t.monthValue}/${t.dayOfMonth}"
        }
    }

    /** 메시지 목록 한 화면: 커서가 보이도록 창을 옮긴다. */
    fun messageList(msgs: List<Msg>, cursor: Int, now: LocalDateTime, rows: Int = Layout.rows): String {
        if (msgs.isEmpty()) return "새 메시지 없음\n\n알림이 오면 여기에 모입니다."
        val visible = rows - 1
        val start = (cursor - visible + 1).coerceAtLeast(0).coerceAtMost(maxOf(0, msgs.size - visible))
        val lines = ArrayList<String>()
        lines += "메시지 ${cursor + 1}/${msgs.size}"
        for (i in start until minOf(msgs.size, start + visible)) {
            val m = msgs[i]
            val one = m.text.replace('\n', ' ')
            lines += "${if (i == cursor) "▶" else " "} ${m.app} ${m.sender}: $one"
        }
        return Layout.fit(lines)
    }

    fun messageDetail(m: Msg, now: LocalDateTime): List<String> =
        Layout.paginate("${m.app} · ${m.sender} · ${ago(m.time, now)}\n\n${m.text}")

    fun mmss(ms: Long): String { val s = maxOf(0, ms / 1000); return "%d:%02d".format(s / 60, s % 60) }

    // ── 녹음 내용 보기(안경에서 지난 녹음·받아쓰기를 넘겨 보기) ──
    private val REC_BASE = Regex("""^(\d{4})-(\d\d)-(\d\d) (\d\d)-(\d\d)-(\d\d)""")
    /** 받아쓰기 노트의 한 줄: "- [23:10:05] 문장" */
    private val NOTE_LINE = Regex("""^- \[(\d\d:\d\d):\d\d\] (.*)$""")
    private val NOTE_STAMP = Regex("""^\d\d:\d\d """)

    /** 녹음 파일 이름에서 시작 시각 부분("2026-12-08 23-10-05"). 그런 모양이 아니면 null */
    fun recBase(fileName: String): String? = REC_BASE.find(fileName)?.value

    /** "2026-12-08 23-10-05 받아쓰기.md" → "12/8 23:10" (모양이 다르면 확장자만 뗀 이름) */
    fun recStamp(fileName: String): String {
        val m = REC_BASE.find(fileName) ?: return fileName.substringBeforeLast('.')
        val g = m.groupValues
        return "${g[2].toInt()}/${g[3].toInt()} ${g[4]}:${g[5]}"
    }

    /** 목록 한 줄: "12/8 23:10 · 3:12 · 첫 문장…" (소리 길이·첫 문장은 있을 때만, 받아쓴 것이 없으면 "소리만") */
    fun recLabel(fileName: String, audioSeconds: Long?, preview: String?, recordingNow: Boolean = false): String =
        listOfNotNull(
            (if (recordingNow) "● " else "") + recStamp(fileName),
            audioSeconds?.let { mmss(it * 1000) },
            preview?.takeIf { it.isNotBlank() } ?: (if (audioSeconds != null) "소리만" else null),
        ).joinToString(" · ")

    /**
     * 받아쓰기 노트(.md) → 안경에 보여 줄 글.
     *  "# 받아쓰기 …" 제목 줄은 빼고, "- [23:10:05] 문장" → "23:10 문장", "## 정리" → "◆ 정리", "### 요약" → "■ 요약", 굵게(**)는 푼다.
     */
    fun noteText(md: String): String {
        val out = ArrayList<String>()
        var first = true
        for (raw in md.split('\n')) {
            val l = raw.trimEnd()
            if (first && l.startsWith("# ")) { first = false; continue }
            if (l.isNotBlank()) first = false
            val stamped = NOTE_LINE.find(l)
            val t = when {
                stamped != null -> "${stamped.groupValues[1]} ${stamped.groupValues[2]}"
                l.startsWith("### ") -> "■ " + l.substring(4)
                l.startsWith("## ") -> "◆ " + l.substring(3)
                l.startsWith("# ") -> "◆ " + l.substring(2)
                l.startsWith("- ") -> "· " + l.substring(2)
                else -> l
            }.replace("**", "")
            if (t.isBlank() && (out.isEmpty() || out.last().isBlank())) continue   // 빈 줄은 하나만
            out += t
        }
        while (out.isNotEmpty() && out.last().isBlank()) out.removeAt(out.size - 1)
        return out.joinToString("\n")
    }

    /** 노트의 첫 문장(목록 미리보기): 시각·기호를 뗀 첫 줄 */
    fun notePreview(md: String): String? =
        noteText(md).split('\n').firstOrNull { it.isNotBlank() && !it.startsWith("◆") }?.replace(NOTE_STAMP, "")?.take(60)
}
