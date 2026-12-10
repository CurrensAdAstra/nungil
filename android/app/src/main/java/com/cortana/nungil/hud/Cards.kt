package com.cortana.nungil.hud

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 홈 화면 카드 9개의 내용. 안드로이드 의존성 없음(자료만 받아 글줄을 만든다).
 *
 * 카드 한 장 = 머리 두 줄(그림 + 제목 / 한 줄 요약) + 가로줄 + 내용 여섯 줄(Pages.home이 그린다).
 * 내용은 운전 화면처럼 항목을 왼쪽, 값을 오른쪽 끝에 맞춘다. 줄은 여기서 판 폭에 맞춰 만든다.
 * 글자 기호(◆ ● ▶)로 카드를 구분하지 않는다: 카드마다 머리 그림(CardIcons)이 있다.
 */
object Cards {
    /** 판의 글 폭(px) */
    private val W get() = Pages.CARD_INNER
    /** 내용 줄 수(판 9줄 − 머리 두 줄 − 가로줄) */
    val ROWS get() = Pages.CARD_ROWS - Pages.CARD_HEAD_ROWS
    /** 머리 요약 줄에 쓸 수 있는 폭(그림 옆) */
    private val SUB_W get() = Pages.CARD_SUB_W
    private val SP get() = G2Font.width(" ")
    /** 메시지 내용처럼 윗줄에 딸린 줄을 들여 쓰는 빈칸 */
    private const val INDENT = "  "

    private fun clean(s: String) = G2Font.sanitize(s.replace('\n', ' ')).trim()
    private fun fit(s: String, w: Int = W) = Layout.truncate(clean(s), w)
    /** 항목(왼쪽) · 값(오른쪽 끝) */
    private fun kv(k: String, v: String) = Pages.labeled(k, v.replace('\n', ' '), W)
    /** 글(왼쪽, 길면 줄인다) · 짧은 꼬리표(오른쪽 끝) */
    private fun tagged(text: String, tag: String) = Pages.spread(clean(text), clean(tag), W)
    /** 오른쪽 끝에만 적는 줄 */
    private fun right(s: String) = Pages.spread("", s, W)

    /** 첫 칸을 colW 폭에 맞추고 둘째 칸을 나란히 놓는다(빈칸 하나가 5px이라 2px까지 어긋날 수 있다) */
    private fun cols(a: String, colW: Int, b: String): String {
        val gap = maxOf(1, Math.round((colW - G2Font.width(a)) / SP.toDouble()).toInt())
        return Layout.truncate(a + " ".repeat(gap) + b, W)
    }

    /** 후보 가운데 폭에 들어가는 첫 글(없으면 마지막 것을 줄인다) */
    private fun firstFit(w: Int, vararg cand: String): String =
        cand.firstOrNull { G2Font.width(clean(it)) <= w }?.let { clean(it) } ?: Layout.truncate(clean(cand.last()), w)

    /** 줄이 여섯을 넘으면 다섯 줄만 보이고 마지막 줄 오른쪽에 나머지 개수를 적는다 */
    private fun capped(rows: List<String>, total: Int = rows.size): List<String> =
        if (rows.size <= ROWS && total <= rows.size) rows else rows.take(ROWS - 1) + right("+${total - (ROWS - 1)}개 더")

    private fun panel(key: String, name: String, sub: String, rows: List<String>) = Pages.Panel(key, name, sub, rows.take(ROWS))

    /** 들어가서 한 번 더 탭해야 하는 카드(타이머·녹음)의 안내 */
    private fun openHint(what: String) = "오른쪽 탭으로 열고, 한 번 더 탭하면 $what"

    /** 가로 막대(재생 위치): 판 폭을 채운다 */
    fun bar(pos: Long, dur: Long): String {
        val cells = maxOf(1, W / G2Font.width("━"))
        val f = if (dur > 0) (pos.toDouble() / dur * cells).toInt().coerceIn(0, cells) else 0
        return "━".repeat(f) + "─".repeat(cells - f)
    }

    // ───────────── 일정 ─────────────
    /** 오늘 남은 일정: 시각 칸 + 제목 칸. 하고 있는 일정은 "지금"(끝나는 시각을 제목 뒤에), 종일 일정은 "종일" */
    /** tomorrow = 내일 일정. 오늘 것을 다 적고 줄이 남으면(제목 줄 + 한 개 이상) 그 아래에 "내일"로 이어 적는다 */
    fun events(now: LocalDateTime, events: List<CalEvent>, tomorrow: List<CalEvent> = emptyList()): Pages.Panel {
        val today = now.toLocalDate()
        val left = events
            .filter { it.start.toLocalDate() == today }
            .filter { it.allDay || (it.end ?: it.start).isAfter(now) }
            .sortedWith(compareBy<CalEvent> { !it.allDay }.thenBy { it.start })
        val next = tomorrow.sortedWith(compareBy<CalEvent> { !it.allDay }.thenBy { it.start })
        if (left.isEmpty() && next.isEmpty()) return panel("events", "일정", "남은 일정 없음", listOf("오늘 남은 일정이 없어요"))
        // (시각 칸, 제목, 제목 뒤에 붙일 말)
        fun cell(e: CalEvent, isToday: Boolean) = when {
            e.allDay -> Triple("종일", e.title, "")
            isToday && !e.start.isAfter(now) -> Triple("지금", e.title, e.end?.let { " (~${Pages.hm(it)})" } ?: "")
            else -> Triple(Pages.hm(e.start), e.title, "")
        }
        // 오늘 것이 줄을 다 채우지 않을 때만 내일 것을 보인다: "내일" 한 줄 + 남는 줄만큼
        val todayRows = if (left.isEmpty()) 0 else minOf(left.size, ROWS)
        val room = if (left.size > ROWS) 0 else ROWS - todayRows - 1
        val shownNext = if (room >= 1) next.take(room) else emptyList()
        val cells = left.take(ROWS).map { cell(it, true) } + shownNext.map { cell(it, false) }
        val colW = (cells.maxOfOrNull { G2Font.width(it.first) } ?: 0) + 3 * SP
        fun row(c: Triple<String, String, String>): String {
            // 제목이 길면 제목을 줄이고 끝나는 시각은 남긴다
            val roomPx = W - colW - G2Font.width(c.third) - SP
            return cols(c.first, colW, Layout.truncate(clean(c.second), maxOf(4 * SP, roomPx)) + c.third)
        }
        val rows = ArrayList<String>()
        rows += if (left.size > ROWS) capped(left.take(ROWS).map { row(cell(it, true)) }, left.size) else left.map { row(cell(it, true)) }
        if (shownNext.isNotEmpty()) {
            rows += if (next.size > shownNext.size) "내일 (${next.size}개)" else "내일"
            rows += shownNext.map { row(cell(it, false)) }
        }
        val sub = when {
            left.isEmpty() -> "내일 ${next.size}개"
            else -> "오늘 ${left.size}개 남음"
        }
        return panel("events", "일정", sub, rows)
    }

    // ───────────── 할 일 ─────────────
    /** 남은 할 일: "□ 제목" + 오른쪽 끝에 마감(지남 / 오늘 / 12/12). open은 급한 순서로 놓인 남은 할 일 */
    fun todos(today: LocalDate, open: List<Todo>): Pages.Panel {
        if (open.isEmpty()) return panel("todos", "할 일", "모두 끝냄", listOf("남은 할 일이 없어요"))
        val over = open.count { it.due != null && it.due.isBefore(today) }
        val due = open.count { it.due == today }
        val n = "${open.size}개 남음"
        val sub = firstFit(SUB_W,
            listOfNotNull(n, if (over > 0) "지남 $over" else null, if (due > 0) "오늘 마감 $due" else null).joinToString(" · "),
            listOfNotNull(n, if (over > 0) "지남 $over" else null, if (due > 0) "오늘 $due" else null).joinToString(" · "),
            n)
        val rows = open.take(ROWS).map { t ->
            val tag = when {
                t.due == null -> ""
                t.due.isBefore(today) -> "지남"
                t.due == today -> "오늘"
                else -> "${t.due.monthValue}/${t.due.dayOfMonth}"
            }
            tagged("□ ${t.title}", tag)
        }
        return panel("todos", "할 일", sub, capped(rows, open.size))
    }

    // ───────────── 메시지 ─────────────
    /** 최근 메시지 셋: 보낸 사람(왼쪽) · 앱(오른쪽 끝), 그 아래 들여 쓴 내용 한 줄. msgs는 새것부터 */
    fun messages(counts: Map<String, Int>, msgs: List<Msg>): Pages.Panel {
        val unread = counts.filterValues { it > 0 }
        val sub = if (unread.isEmpty()) "새 메시지 없음" else firstFit(SUB_W, Format.counts(unread), "새 메시지 ${unread.values.sum()}개")
        if (msgs.isEmpty()) return panel("messages", "메시지", sub, listOf("받은 메시지가 없어요"))
        val rows = msgs.take(ROWS / 2).flatMap { m ->
            listOf(if (m.sender.isBlank()) fit(m.app) else tagged(m.sender, m.app), INDENT + fit(m.text, W - G2Font.width(INDENT)))
        }
        return panel("messages", "메시지", sub, rows)
    }

    // ───────────── 음악 ─────────────
    /** np = 지금 곡(없으면 null), lyric = 지금 부르는 가사 줄 */
    fun music(np: NowPlaying?, lyric: String?): Pages.Panel {
        if (np == null) return panel("music", "음악", "재생 중인 곡 없음", listOf("폰에서 곡을 틀면 여기에 나와요", "", "오른쪽 탭: 재생 화면"))
        val rows = ArrayList<String>()
        rows += fit(np.title)
        rows += fit(np.artist)
        if (np.durationMs > 0) { rows += bar(np.positionMs, np.durationMs); rows += kv(Format.mmss(np.positionMs), Format.mmss(np.durationMs)) }
        else { rows += ""; rows += Format.mmss(np.positionMs) }
        if (!lyric.isNullOrBlank()) { rows += ""; rows += fit("♪ ${clean(lyric)}") }
        return panel("music", "음악", if (np.playing) "재생 중" else "멈춤", rows)
    }

    // ───────────── 이동 ─────────────
    /** 걷기·자전거를 기록하는 중일 때의 값 */
    data class Activity(val kind: String, val elapsedMs: Long, val distanceM: Double, val pace: String?)

    /** d = 길안내 중일 때의 운전 자료(아니면 null), a = 걷기·자전거 기록 중일 때(아니면 null) */
    fun move(d: Pages.Drive?, a: Activity?, stepsToday: Int?): Pages.Panel {
        val rows = ArrayList<String>()
        val subs = ArrayList<String>()
        if (d != null) {
            val activeLabel = if (d.modeTitle == "운전") "운전 중" else "${d.modeTitle} 안내 중"
            subs += if (!d.offRoute) activeLabel else if (d.problem != null) "경로 벗어남" else "경로 다시 찾는 중"
            rows += kv("목적지", d.destination ?: "-")
            val next = if (d.offRoute) "" else listOfNotNull(d.nextDistanceM?.let { Pages.distText(it) + " 앞" }, d.nextText).joinToString(" ")
            rows += kv("다음 안내", next.ifBlank { "-" })
            rows += kv("남은 거리", d.remainKm?.let { "%.1fkm".format(it) } ?: "-")
            rows += kv("남은 시간", d.remainMin?.let { Pages.durationText(it) } ?: "-")
            rows += kv("도착", d.etaText ?: "-")
        }
        if (a != null) {
            subs += "${a.kind} 기록 중"
            rows += kv(if (d == null) "시간" else a.kind, Pages.mmss(a.elapsedMs))
            rows += kv("거리", "%.2fkm".format(a.distanceM / 1000))
            if (d == null) rows += kv("빠르기", a.pace ?: "-")
        }
        if (stepsToday != null) rows += kv("오늘 걸음", "%,d".format(stepsToday))
        if (d == null && a == null) { if (rows.isNotEmpty()) rows += ""; rows += "오른쪽 탭: 운전 · 걷기 · 자전거" }
        return panel("move", "이동", firstFit(SUB_W, subs.joinToString(" · ").ifBlank { "쉬는 중" }, subs.firstOrNull() ?: ""), rows)
    }

    // ───────────── 타이머 ─────────────
    fun timer(totalMs: Long, remainMs: Long, running: Boolean, finished: Boolean, label: String = ""): Pages.Panel {
        // 한 번이라도 돌린 타이머(돌고 있거나 멈춰 둔 것)는 남은 시간을 따로 보인다
        val started = !finished && (running || remainMs in 1 until totalMs)
        val state = when { finished -> "끝남"; running -> "가는 중"; started -> "멈춤"; else -> "대기" }
        val rows = ArrayList<String>()
        if (label.isNotBlank()) rows += kv("이름", label)
        rows += kv("맞춘 시간", Pages.mmss(totalMs))
        if (started) rows += kv("남은 시간", Pages.mmss(remainMs))
        rows += kv("상태", state)
        rows += ""
        rows += openHint(when { finished -> "닫기"; running -> "멈춤"; started -> "계속"; else -> "시작" })
        val sub = if (finished) "끝났어요" else "${Pages.mmss(if (started) remainMs else totalMs)} · $state"
        return panel("timer", "타이머", sub, rows)
    }

    // ───────────── 번역 ─────────────
    /** src·dst = 언어 이름, last = 가장 최근에 번역한 문장 */
    fun translate(src: String, dst: String, running: Boolean, paused: Boolean, last: String?): Pages.Panel {
        val rows = ArrayList<String>()
        rows += kv("상태", if (running) (if (paused) "멈춤" else "듣는 중") else "꺼짐")
        rows += ""
        if (!last.isNullOrBlank()) rows += Layout.wrap(clean(last), W).take(ROWS - rows.size)
        else rows += if (running) "말소리를 기다리는 중" else "오른쪽 탭으로 열면 듣기 시작"
        return panel("translate", "번역", fit("$src → $dst", SUB_W), rows)
    }

    // ───────────── 녹음 ─────────────
    /** method = 방식 이름(소리+받아쓰기 등), last = 방금 받아쓴 줄 */
    fun record(running: Boolean, elapsedMs: Long, method: String, glassesMic: Boolean, last: String?): Pages.Panel {
        val rows = ArrayList<String>()
        rows += kv("방식", method)
        rows += kv("마이크", if (glassesMic) "안경" else "폰")
        rows += ""
        if (running && !last.isNullOrBlank()) rows += Layout.wrap(clean(last), W).takeLast(ROWS - rows.size)
        else rows += openHint(if (running) "끝" else "녹음")
        return panel("record", "녹음", if (running) "녹음 중 · ${Pages.mmss(elapsedMs)}" else "대기", rows)
    }

    // ───────────── 텔레프롬프터 ─────────────
    fun prompter(names: List<String>): Pages.Panel {
        if (names.isEmpty()) return panel("prompter", "텔레프롬프터", "원고 없음", listOf("폰 앱 노트 탭에서 원고를 넣으세요"))
        val shown = names.take(ROWS)
        val colW = G2Font.width("${shown.size}") + 3 * SP
        return panel("prompter", "텔레프롬프터", "원고 ${names.size}개", capped(shown.mapIndexed { i, n -> cols("${i + 1}", colW, clean(n)) }, names.size))
    }
}
