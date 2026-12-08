package com.cortana.nungil.hud

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime

/** 화면에 쓰는 데이터 모델(안드로이드 의존성 없음 → 단위 테스트 가능). */
data class Todo(val id: String, val title: String, val done: Boolean = false, val due: LocalDate? = null)
data class CalEvent(val title: String, val start: LocalDateTime, val allDay: Boolean, val end: LocalDateTime? = null)
data class Msg(val key: String, val app: String, val sender: String, val text: String, val time: LocalDateTime)
data class NowPlaying(val title: String, val artist: String, val durationMs: Long, val positionMs: Long, val playing: Boolean, val app: String)

object Format {
    private val WEEK = arrayOf("월", "화", "수", "목", "금", "토", "일") // DayOfWeek 1..7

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

}
