package com.cortana.nungil.hud

import java.time.LocalDateTime

/**
 * 안경 한 화면 = 텍스트 컨테이너 여러 개 + 이미지 컨테이너 여러 개(최대 이미지 4, 그 외 8).
 * 펌웨어 기능: 텍스트 컨테이너 테두리(두께 0~5, 회색 0~15, 둥근 모서리 0~10, 안쪽 여백 0~32). 배경 채우기는 없음.
 */
data class Border(val width: Int = 2, val color: Int = 12, val radius: Int = 10, val padding: Int = 10)

data class TextBox(
    val name: String, val id: Int,
    val x: Int, val y: Int, val w: Int, val h: Int,
    val text: String,
    val border: Border? = null,
    val capture: Boolean = false,
) {
    /** 글을 넣을 수 있는 폭(px): 테두리·여백 빼고 약간 여유 */
    val innerW get() = w - 2 * ((border?.padding ?: 0) + (border?.width ?: 0)) - 6
    val rows get() = maxOf(1, (h - 2 * ((border?.padding ?: 0) + (border?.width ?: 0))) / G2Font.lineHeight)
}

data class ImageBox(val name: String, val id: Int, val x: Int, val y: Int, val bitmap: Bitmap4) {
    val w get() = bitmap.w
    val h get() = bitmap.h
}

data class Page(val texts: List<TextBox>, val images: List<ImageBox> = emptyList()) {
    /** 모양(위치·크기·이름·테두리)이 같으면 글자/그림만 바꾸면 된다 */
    val layoutKey: String get() = buildString {
        texts.forEach { append("T${it.name}:${it.id}:${it.x},${it.y},${it.w},${it.h}:${it.border}:${it.capture};") }
        images.forEach { append("I${it.name}:${it.id}:${it.x},${it.y},${it.w},${it.h};") }
    }

    /** 폰 미리보기·로그용 글자 */
    fun plain(): String = texts.joinToString("\n\n") { it.text }

    init {
        require(images.size <= 4) { "이미지 컨테이너는 4개까지" }
        require(texts.size <= 8) { "텍스트 컨테이너는 8개까지" }
        require(texts.count { it.capture } <= 1) { "입력을 받는 컨테이너는 하나만" }
        (texts.map { it.name } + images.map { it.name }).forEach { require(it.length <= 14) { "이름 14자 초과: $it" } }
        // 번호·이름은 글·그림을 통틀어 하나씩만. 겹치면 안경이 그림을 엉뚱한 상자에 넣다가 화면 기능이 멈춘다(안경을 껐다 켜야 풀림)
        val ids = texts.map { it.id to it.name } + images.map { it.id to it.name }
        ids.groupBy { it.first }.values.firstOrNull { it.size > 1 }?.let { dup -> throw IllegalArgumentException("컨테이너 번호 ${dup[0].first} 중복: ${dup.map { it.second }}") }
        ids.groupBy { it.second }.values.firstOrNull { it.size > 1 }?.let { dup -> throw IllegalArgumentException("컨테이너 이름 중복: ${dup[0].second}") }
    }
}

/** 각 모드의 화면 배치(576x288). 안드로이드 의존성 없음 → 단위 테스트. */
object Pages {
    private const val W = G2Font.SCREEN_W
    private const val H = G2Font.SCREEN_H
    private const val LEFT_W = 196
    private const val PANEL_X = 204
    private val PANEL = Border(width = 2, color = 12, radius = 10, padding = 10)
    /** 홈 카드: 안쪽 여백을 조금 더 준다(9줄은 그대로 들어간다) */
    private val CARD = Border(width = 2, color = 12, radius = 12, padding = 12)
    /** 카드 머리에서 그림과 제목 사이(px) */
    private const val CARD_ICON_GAP = 14
    private const val RULE = "─"

    private fun rule(maxPx: Int) = RULE.repeat(maxOf(1, maxPx / G2Font.width(RULE)))

    private fun panelText(lines: List<String>, box: TextBox): String =
        Layout.fit(lines.map { G2Font.sanitize(it) }, box.innerW, box.rows)

    private fun centered(s: String, w: Int): String {
        val pad = (w - G2Font.width(s)) / 2 / G2Font.width(" ")
        return " ".repeat(maxOf(0, pad)) + s
    }

    /** 왼쪽 글과 오른쪽 글을 한 줄 양 끝에 놓는다(공백 폭으로 맞춤) */
    fun spread(left: String, right: String, w: Int): String {
        if (right.isBlank()) return Layout.truncate(left, w)
        val rw = G2Font.width(right)
        val l = Layout.truncate(left, w - rw - G2Font.width("  "))
        val gap = (w - G2Font.width(l) - rw) / G2Font.width(" ")
        return l + " ".repeat(maxOf(1, gap)) + right
    }

    /** 항목 이름은 왼쪽, 값은 오른쪽 끝에 맞춘 한 줄. 자리가 모자라면 값을 줄인다(이름은 그대로 둔다) */
    fun labeled(label: String, value: String, w: Int): String {
        val sp = G2Font.width(" ")
        val l = G2Font.sanitize(label)
        val v = Layout.truncate(G2Font.sanitize(value), maxOf(4 * sp, w - G2Font.width(l) - sp))
        return l + " ".repeat(maxOf(1, (w - G2Font.width(l) - G2Font.width(v)) / sp)) + v
    }

    /** 더 달려야 하는 시간: 22분, 2시간, 1시간 22분 */
    fun durationText(min: Int): String = when {
        min < 60 -> "${maxOf(0, min)}분"
        min % 60 == 0 -> "${min / 60}시간"
        else -> "${min / 60}시간 ${min % 60}분"
    }

    /** 배터리 그림 상자(모든 화면 공통 이름) */
    fun batteryImage(b: List<Batt>?, x: Int, y: Int): ImageBox? =
        if (b == null || b.size < 3) null else ImageBox("bat", 9, x, y, BatteryIcons.draw(b[0], b[1], b[2]))

    /** 화면 꺼짐: 아무것도 안 보이지만 입력은 계속 받는 빈 상자 하나 */
    fun blank(): Page = Page(listOf(TextBox("off", 1, 0, 0, W, H, " ", capture = true)))

    /** 12시간제/24시간제(폰 앱 설정) */
    @Volatile var hour24 = true
    fun hm(t: LocalDateTime): String = if (hour24) "%02d:%02d".format(t.hour, t.minute)
        else "${if (t.hour < 12) "오전" else "오후"} %d:%02d".format(((t.hour + 11) % 12) + 1, t.minute)
    fun clockHour(h: Int) = if (hour24) h else ((h + 11) % 12) + 1

    private fun shortDate(now: LocalDateTime) = "${now.monthValue}월 ${now.dayOfMonth}일 ${Format.dow(now.toLocalDate())}요일"

    // ───────────── 일상(대시보드) ─────────────
    fun daily(
        now: LocalDateTime,
        events: List<CalEvent>,
        todos: List<Todo>,
        counts: Map<String, Int>,
        playing: NowPlaying?,
        battery: List<Batt>? = null,
        timer: String? = null,
    ): Page {
        val today = now.toLocalDate()
        val panel0 = TextBox("d_panel", 4, PANEL_X, 4, W - PANEL_X - 2, H - 8, "", PANEL, capture = true)
        val inner = panel0.innerW
        val lines = ArrayList<String>()
        // 이미 끝난 일정은 숨긴다(끝 시각이 없으면 시작 시각 기준). 진행 중이면 ▶
        val todayEvents = events
            .filter { it.start.toLocalDate() == today }
            .filter { it.allDay || (it.end ?: it.start).isAfter(now) }
            .sortedWith(compareBy<CalEvent> { !it.allDay }.thenBy { it.start })
        val open = Format.sortTodos(todos).filter { !it.done }
        if (todayEvents.isEmpty()) lines += "○ 남은 일정 없음"
        todayEvents.take(4).forEach { e ->
            lines += when {
                e.allDay -> "● 종일  ${e.title}"
                !e.start.isAfter(now) -> "▶ ~${e.end?.let { hm(it) } ?: ""}  ${e.title}"
                else -> "● ${hm(e.start)}  ${e.title}"
            }
        }
        lines += rule(inner)
        if (open.isEmpty()) lines += "★ 할 일을 모두 끝냈어요"
        open.take(4).forEach { t ->
            val mark = when {
                t.due != null && t.due.isBefore(today) -> "▲"
                t.due == today -> "■"
                else -> "□"
            }
            lines += "$mark ${t.title}"
        }
        val panel = panel0.copy(text = panelText(lines, panel0))

        val date = TextBox("d_date", 1, 0, 0, LEFT_W, 34, centered(shortDate(now), LEFT_W - 8))
        val clockBmp = DotFont.stackedClock(clockHour(now.hour), now.minute)
        val clock = ImageBox("d_clock", 5, (LEFT_W - clockBmp.w) / 2, 40, clockBmp)

        val c = counts.filterValues { it > 0 }
        val status = ArrayList<String>()
        if (timer != null) status += "$timer"
        status += if (c.isEmpty()) "○ 새 메시지 없음" else "● " + c.entries.joinToString("  ") { "${it.key} ${it.value}" }
        if (playing != null && playing.title.isNotBlank()) status += "${if (playing.playing) "♪" else "□"} ${playing.title}"
        val st = TextBox("d_status", 2, 0, 190, LEFT_W, 68, "")
        val images = arrayListOf(clock)
        batteryImage(battery, (LEFT_W - BatteryIcons.W) / 2, 264)?.let { images += it }
        return Page(
            texts = listOf(date, st.copy(text = Layout.fit(status.map { G2Font.sanitize(it) }, st.w - 8, 2)), panel),
            images = images,
        )
    }

    // ───────────── 메시지(일상 모드의 두 번째 화면) ─────────────
    fun messages(header: String, body: String, battery: List<Batt>? = null, timer: String? = null): Page {
        val headW = W - 8 - (if (battery != null) BatteryIcons.W + 8 else 0)
        val h = (if (timer != null) "$timer  " else "") + G2Font.sanitize(header)
        val head = TextBox("m_head", 1, 4, 0, headW, 34, Layout.truncate(h, headW - 8))
        val panel0 = TextBox("m_panel", 2, 0, 36, W, H - 38, "", PANEL, capture = true)
        return Page(listOf(head, panel0.copy(text = panelText(body.split('\n'), panel0))), listOfNotNull(batteryImage(battery, W - BatteryIcons.W - 4, 7)))
    }

    // ───────────── 음악 ─────────────
    fun music(np: NowPlaying?, lyrics: List<Lrc.Line>?, lyricsState: String, battery: List<Batt>? = null, timer: String? = null): Page {
        val batImg = listOfNotNull(batteryImage(battery, W - BatteryIcons.W - 4, 6))
        val firstW = W - 8 - (if (battery != null) BatteryIcons.W + 8 else 0)
        val head0 = TextBox("u_head", 1, 0, 0, W, 92, "", Border(width = 0, color = 0, radius = 0, padding = 4))
        val panel0 = TextBox("u_panel", 2, 0, 96, W, H - 98, "", PANEL, capture = true)
        if (np == null || np.title.isBlank()) {
            return Page(listOf(
                head0.copy(text = "♪ 음악" + (if (timer != null) "   $timer" else "")),
                panel0.copy(text = panelText(listOf("재생 중인 음악이 없어요.", "유튜브 뮤직에서 재생하면 여기에 나옵니다.", "오른쪽 탭: 마지막 음악 다시 재생"), panel0)),
            ), batImg)
        }
        val barCells = 18
        val frac = if (np.durationMs > 0) np.positionMs.toDouble() / np.durationMs else 0.0
        val filled = (frac * barCells).toInt().coerceIn(0, barCells)
        val bar = "━".repeat(filled) + "─".repeat(barCells - filled)
        val head = listOf(
            Layout.truncate("${if (np.playing) "▶" else "□"} ${G2Font.sanitize(np.title)}", firstW),
            np.artist + (if (timer != null) "   $timer" else ""),
            "$bar  ${Format.mmss(np.positionMs)} / ${Format.mmss(np.durationMs)}",
        )
        val body = ArrayList<String>()
        if (lyrics.isNullOrEmpty()) {
            body += lyricsState.lines()
        } else {
            val i = Lrc.indexAt(lyrics, np.positionMs)
            lyrics.getOrNull(i - 1)?.text?.let { if (it.isNotBlank()) body += "  $it" }
            Layout.wrap("▶ " + (lyrics.getOrNull(i)?.text ?: "…"), panel0.innerW).forEach { body += it }
            lyrics.getOrNull(i + 1)?.text?.let { if (it.isNotBlank()) body += "  $it" }
            lyrics.getOrNull(i + 2)?.text?.let { if (it.isNotBlank()) body += "  $it" }
        }
        return Page(listOf(
            head0.copy(text = Layout.fit(head.map { G2Font.sanitize(it) }, head0.innerW, 3)),
            panel0.copy(text = panelText(body, panel0)),
        ), batImg)
    }

    // ───────────── 운전·이동 길안내 ─────────────
    data class Drive(
        val speedKmh: Int?,
        val nextDistanceM: Int?,
        val nextText: String?,
        val nextKind: Arrows.Kind,
        val etaText: String?,
        val remainKm: Double?,
        val address: String?,
        val addressAgeMin: Int?,
        val destination: String?,
        /** 경로를 벗어나 새 경로를 기다리는 중(예전 경로의 화살표·거리는 지우고 "다시 찾는 중"만 보인다) */
        val offRoute: Boolean = false,
        /** 다시 찾기가 실패했을 때 대신 보일 말 */
        val problem: String? = null,
        /** 도착까지 더 달려야 하는 시간(분) */
        val remainMin: Int? = null,
        /** 지금 GPS 지점 "위도, 경도" */
        val gps: String? = null,
        /** 이동 수단 이름(운전·걷기·자전거) */
        val modeTitle: String = "운전",
    )

    fun distText(m: Int): String = when {
        m >= 1000 -> "%.1fkm".format(m / 1000.0)
        m >= 100 -> "${(m / 10) * 10}m"
        else -> "${m}m"
    }

    fun drive(now: LocalDateTime, d: Drive, battery: List<Batt>? = null, timer: String? = null): Page {
        val top = if (timer != null) "${hm(now)}  $timer" else "${hm(now)}  ${now.monthValue}/${now.dayOfMonth} ${Format.dow(now.toLocalDate())}"
        val time = TextBox("v_time", 1, 0, 0, LEFT_W, 34, centered(top, LEFT_W - 8))
        val speedBmp = DotFont.number(d.speedKmh?.toString() ?: "-", 140, pitch = 7, dot = 5)
        val speed = ImageBox("v_speed", 5, 10, 40, speedBmp)
        val unit = TextBox("v_unit", 2, 150, 66, 46, 30, "km/h")
        val arrowBmp = Arrows.draw(d.nextKind, 120)
        val arrow = ImageBox("v_arrow", 6, (LEFT_W - 120) / 2, 160, arrowBmp)

        val panel0 = TextBox("v_panel", 3, PANEL_X, 4, W - PANEL_X - 2, H - 8, "", PANEL, capture = true)
        val inner = panel0.innerW
        val lines = ArrayList<String>()
        if (d.destination == null) {
            lines += "목적지 없음"
            lines += "폰 앱에서 목적지를 검색하면"
            lines += "다음 지시가 여기에 나옵니다."
        } else {
            if (d.offRoute) lines += "▲ 경로를 벗어남, 다시 찾는 중"
            lines += if (d.nextDistanceM != null) "${distText(d.nextDistanceM)} 앞" else "안내 준비 중"
            lines += d.nextText ?: ""
            lines += rule(inner)
            lines += "도착  ${d.etaText ?: "-"}" + (d.remainKm?.let { "   ${"%.1f".format(it)}km" } ?: "")
            lines += "→ ${d.destination}"
        }
        lines += rule(inner)
        lines += d.address ?: "위치 확인 중"
        if (d.addressAgeMin != null) lines += if (d.addressAgeMin <= 0) "방금 갱신" else "${d.addressAgeMin}분 전 갱신"
        val panel = panel0.copy(text = panelText(lines, panel0))
        return Page(listOf(time, unit, panel), listOfNotNull(speed, arrow, batteryImage(battery, (LEFT_W - BatteryIcons.W) / 2, 116)))
    }

    // ───────────── 타이머 ─────────────
    data class Timer(val totalMs: Long, val remainMs: Long, val running: Boolean, val finished: Boolean, val label: String, val blinkOn: Boolean = true)

    fun mmss(ms: Long): String {
        val s = ((ms + 999) / 1000).coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s / 60) % 60, s % 60) else "%02d:%02d".format(s / 60, s % 60)
    }

    fun timer(now: LocalDateTime, t: Timer, battery: List<Batt>? = null): Page {
        val head = TextBox("t_head", 1, 8, 0, W - 16 - BatteryIcons.W - 8, 34,
            Layout.truncate("◐ ${t.label.ifBlank { "타이머" }}   ${hm(now)}", W - 40 - BatteryIcons.W))
        val digits = mmss(t.remainMs)
        val pitch = if (digits.length > 5) 6 else 8
        val bw = minOf(286, DotFont.textWidth(digits, pitch) + 2)
        val big = DotFont.number(digits, bw, pitch = pitch, dot = pitch - 2)
        val img = ImageBox("t_big", 5, (W - big.w) / 2, 52, big)
        val cells = 24
        val frac = if (t.totalMs > 0) 1.0 - t.remainMs.toDouble() / t.totalMs else 0.0
        val filled = (frac * cells).toInt().coerceIn(0, cells)
        val bar = TextBox("t_bar", 2, 0, 150, W, 34, centered("━".repeat(filled) + "─".repeat(cells - filled), W - 8))
        val state = when {
            t.finished -> if (t.blinkOn) "▶ 끝났어요! 오른쪽 탭으로 닫기" else ""
            t.running -> "진행 중 · 오른쪽 탭 멈춤"
            t.remainMs < t.totalMs -> "멈춤 · 오른쪽 탭 계속, 왼쪽 탭 처음으로"
            else -> "오른쪽 탭 시작 · 오른쪽 스와이프 ±1분"
        }
        val foot = TextBox("t_foot", 3, 0, 200, W, 80, "", Border(width = 0, color = 0, radius = 0, padding = 4), capture = true)
        return Page(
            listOf(head, bar, foot.copy(text = centered(state, W - 16))),
            listOfNotNull(img, batteryImage(battery, W - BatteryIcons.W - 4, 7)),
        )
    }

    // ───────────── 번역 ─────────────
    data class TLine(val source: String, val text: String, val refined: Boolean)

    fun translate(now: LocalDateTime, title: String, status: String, lines: List<TLine>, partial: String, partialQuick: String, battery: List<Batt>? = null, timer: String? = null): Page {
        val headW = W - 8 - BatteryIcons.W - 8
        val h = "◇ $title" + (if (timer != null) "  $timer" else "")
        val head = TextBox("r_head", 1, 4, 0, headW, 34, Layout.truncate(G2Font.sanitize(h), headW - 8))
        val panel0 = TextBox("r_panel", 2, 0, 36, W, H - 38, "", PANEL, capture = true)
        val inner = panel0.innerW
        val body = ArrayList<String>()
        // 마지막 문장들: 원문(작게 들여쓰기) + 번역(▶). 화면 아래쪽이 가장 최근.
        for (l in lines) {
            Layout.wrap("  " + l.source, inner).take(2).forEach { body += it }
            if (l.text.isNotBlank()) Layout.wrap((if (l.refined) "▶ " else "▷ ") + l.text, inner).forEach { body += it }
        }
        if (partial.isNotBlank()) {
            Layout.wrap("  $partial…", inner).takeLast(2).forEach { body += it }
            if (partialQuick.isNotBlank()) Layout.wrap("▷ $partialQuick…", inner).takeLast(2).forEach { body += it }
        }
        if (body.isEmpty()) body += status
        val rows = panel0.rows
        val shown = body.map { G2Font.sanitize(it) }.takeLast(rows)
        return Page(
            listOf(head, panel0.copy(text = Layout.fit(shown, inner, rows))),
            listOfNotNull(batteryImage(battery, W - BatteryIcons.W - 4, 7)),
        )
    }

    // ───────────── 녹음·받아쓰기 ─────────────
    /**
     * recent = 이번 녹음에서 받아쓴 문장들(오래된 것부터).
     * viewEnd = 스와이프로 거슬러 올라가 보고 있는 끝 줄(줄바꿈한 뒤의 줄 번호). null이면 지금 내용을 따라간다.
     */
    data class Rec(
        val running: Boolean, val method: String, val glasses: Boolean, val elapsedMs: Long,
        val levelDb: Double, val receiving: Boolean, val recent: List<String>, val partial: String, val status: String, val file: String?,
        val viewEnd: Int? = null,
    )

    private val METHOD_TITLE = mapOf("audio" to "소리만", "both" to "소리+받아쓰기", "text" to "받아쓰기만")

    /** 소리 크기 막대: -60dB~0dB 를 8칸 */
    fun levelBar(db: Double, cells: Int = 8): String {
        val n = (((db + 60) / 60) * cells).toInt().coerceIn(0, cells)
        val bars = "▁▂▃▄▅▆▇█"
        return (0 until cells).joinToString("") { i -> if (i < n) bars[minOf(bars.length - 1, i)].toString() else "▁" }
    }

    private fun recPanel() = TextBox("rec_panel", 3, PANEL_X, 4, W - PANEL_X - 2, H - 8, "", PANEL, capture = true)

    /** 받아쓰는 중인 녹음의 판에 들어갈 줄(줄바꿈까지 끝낸 것). last가 있으면 마지막 문장 몇 개만 */
    private fun recLines(r: Rec, inner: Int, last: Int? = null): List<String> {
        val body = ArrayList<String>()
        for (l in (if (last != null) r.recent.takeLast(last) else r.recent)) Layout.wrap(G2Font.sanitize(l), inner).forEach { body += it }
        if (r.partial.isNotBlank()) Layout.wrap(G2Font.sanitize("${r.partial}…"), inner).takeLast(2).forEach { body += it }
        return body
    }

    /**
     * 받아쓰는 중 스와이프: 보고 있는 끝 줄을 한 쪽 앞(dir = -1)·뒤(dir = +1)로 옮긴 값.
     * 한 번에 판 높이보다 두 줄 적게 넘긴다. 맨 뒤까지 오면 null(= 다시 지금 내용을 따라감).
     */
    fun recordScroll(r: Rec, dir: Int): Int? {
        if (!r.running || r.method == "audio") return null
        val p = recPanel()
        val n = recLines(r, p.innerW).size
        if (n <= p.rows) return null
        val cur = r.viewEnd ?: n
        if (dir > 0 && n - cur <= p.rows) return null            // 남은 줄이 한 판에 다 들어오면 바로 지금 내용으로
        val next = cur + dir * maxOf(1, p.rows - 2)
        return if (next >= n) null else next.coerceAtLeast(p.rows - 1)
    }

    fun record(now: LocalDateTime, r: Rec, battery: List<Batt>? = null, timer: String? = null): Page {
        val headW = W - 8 - BatteryIcons.W - 8
        val dot = if (r.running) "●" else "○"
        val h = "$dot 녹음 · ${METHOD_TITLE[r.method] ?: r.method}" + (if (timer != null) "  $timer" else "")
        val head = TextBox("rec_head", 1, 4, 0, headW, 34, Layout.truncate(G2Font.sanitize(h), headW - 8))
        val t = mmss(r.elapsedMs)
        val img = ImageBox("rec_time", 5, 8, 46, DotFont.number(t, LEFT_W - 16, pitch = 6, dot = 4))
        val meta = ArrayList<String>()
        meta += (if (r.glasses) "안경 마이크" else "폰 마이크")
        meta += if (!r.running) "대기" else if (r.receiving) levelBar(r.levelDb) else "소리가 안 들어와요"
        if (r.running && r.method != "audio") meta += "스와이프: 앞 내용"
        val metaBox = TextBox("rec_meta", 2, 0, 104, LEFT_W, 108, Layout.fit(meta.map { G2Font.sanitize(it) }, LEFT_W - 8, 3))
        val panel0 = recPanel()
        val inner = panel0.innerW
        val rows = panel0.rows
        val shown: List<String>
        if (!r.running) {
            val body = ArrayList<String>()
            body += "오른쪽 탭: 녹음 시작"
            body += "스와이프: 지난 녹음 보기"
            body += rule(inner)
            r.file?.let { body += "저장: $it" }
            if (r.status.isNotBlank()) body += r.status
            shown = body.map { G2Font.sanitize(it) }.take(rows)
        } else if (r.method == "audio") {
            val body = ArrayList<String>()
            body += "녹음 중"
            body += "오른쪽 탭: 끝내기"
            body += "스와이프: 지난 녹음 보기"
            r.file?.let { body += rule(inner); body += it }
            shown = body.map { G2Font.sanitize(it) }.take(rows)
        } else {
            // 받아쓰는 중: 맨 아래가 지금. 스와이프로 거슬러 올라가면 그 자리에 머문다(새 문장이 와도 밀리지 않게 끝 줄 번호로 기억)
            val end = r.viewEnd
            if (end == null) {
                val all = recLines(r, inner, last = rows)
                shown = if (all.isEmpty()) listOf(G2Font.sanitize(r.status.ifBlank { "말을 하면 받아써요" })) else all.takeLast(rows)
            } else {
                val all = recLines(r, inner)
                val e = end.coerceIn(minOf(all.size, rows - 1), all.size)
                shown = all.subList(maxOf(0, e - (rows - 1)), e) + "▼ 아래로 넘기면 지금 내용"
            }
        }
        return Page(
            listOf(head, metaBox, panel0.copy(text = Layout.fit(shown, inner, rows))),
            listOfNotNull(img, batteryImage(battery, W - BatteryIcons.W - 4, 7)),
        )
    }

    // ───────────── 홈: 왼쪽 시계는 그대로, 오른쪽 카드가 돈다(공식 대시보드처럼) ─────────────
    /**
     * 오른쪽 판(카드 한 장).
     * 머리 두 줄 = 그림(왼쪽) + 제목과 한 줄 요약(오른쪽). 제목 줄 오른쪽 끝에는 카드 위치("3/9")를 적는다.
     * 그 아래 가로줄, 내용 줄, (있으면) 맨 아랫줄 가운데에 조작 안내. 카드 내용은 Cards가 만든다.
     */
    data class Panel(
        /** 머리 그림 이름(CardIcons.of) */
        val icon: String,
        val title: String,
        /** 제목 아래 한 줄 요약 */
        val sub: String,
        /** 내용. wrap = false면 이미 판 폭(CARD_INNER)에 맞춰 만든 줄이다(빈칸으로 오른쪽 맞춤·들여쓰기를 했으니 다시 줄바꿈하지 않는다) */
        val lines: List<String>,
        /** 제목 줄 오른쪽 끝에 적을 글. 비우면 카드 위치("3/9") */
        val pos: String = "",
        /** 맨 아랫줄 가운데(조작 안내) */
        val footer: String = "",
        /** 내용을 어절 단위로 줄바꿈한다(새 메시지처럼 길이를 모르는 글) */
        val wrap: Boolean = false,
    )

    /** 방금 온 메시지(잠깐 띄우는 알림) */
    /** title = 판의 제목(새 메시지 / 일정 / 배터리), app = 제목 줄 오른쪽, sender = 둘째 줄 */
    data class Notice(val app: String, val sender: String, val text: String, val title: String = "새 메시지")

    /** 홈 화면 오른쪽 판을 잠깐 새 메시지로 바꾼다(판의 글과 머리 그림만 바뀌므로 화면을 새로 짜지 않는다) */
    fun noticePanel(n: Notice) = Panel("notice", n.title, n.sender, listOf(n.text.replace('\n', ' ')), pos = n.app, footer = "오른쪽 탭: 자세히", wrap = true)

    /** 다른 화면(목록·자세히·음악 등) 위에 잠깐 띄우는 새 메시지 */
    fun noticePage(n: Notice, battery: List<Batt>? = null, overlay: String? = null): Page {
        val lines = Layout.wrap(G2Font.sanitize(n.text.replace('\n', ' ')), FULL_INNER)
        return full("● ${n.app}  ${n.sender}".trim(), "", lines, "오른쪽 탭: 자세히 · 왼쪽 탭: 닫기", battery, overlay)
    }

    /** 메뉴 목록 → 줄(커서 줄은 ▶, 넘치면 커서 주변만) */
    fun menuLines(items: List<String>, cursor: Int, rows: Int, maxPx: Int): List<String> {
        if (items.isEmpty()) return listOf("비어 있어요")
        val start = (cursor - rows / 2).coerceIn(0, maxOf(0, items.size - rows))
        return items.subList(start, minOf(items.size, start + rows)).mapIndexed { k, it ->
            Layout.truncate((if (start + k == cursor) "▶ " else "   ") + it, maxPx)
        }
    }

    /** 시계 쪽(왼쪽 기둥)에 넣을 날씨·지역·비 예보 */
    data class Weather(val region: String?, val text: String?, val code: Int?, val rain: String? = null)

    /** 왼쪽 기둥: 날짜 / 작은 도트 시계 / 네 줄(지역, 기온·날씨+그림, 일정, 메시지) / 맨 아래 배터리 */
    private fun leftColumn(now: LocalDateTime, wx: Weather?, lines34: List<String>, battery: List<Batt>?, overlay: String?,
                           clockArea: List<ImageBox>? = null, rows: List<String>? = null, statusY: Int = 150): Pair<List<TextBox>, List<ImageBox>> {
        val dateText = if (overlay != null) "${now.monthValue}/${now.dayOfMonth} ${Format.dow(now.toLocalDate())}  $overlay" else shortDate(now)
        val date = TextBox("d_date", 1, 0, 0, LEFT_W, 30, centered(Layout.truncate(G2Font.sanitize(dateText), LEFT_W - 8), LEFT_W - 8))
        val images = ArrayList<ImageBox>()
        if (clockArea != null) images += clockArea else {
            val clockBmp = DotFont.stackedClock(clockHour(now.hour), now.minute, pitch = 7, dot = 5, rowGap = 12)
            images += ImageBox("d_clock", 5, (LEFT_W - clockBmp.w) / 2, 34, clockBmp)
        }
        val statusRows = rows ?: listOf(wx?.region ?: "위치 확인 중", wx?.text ?: "날씨 확인 중") + lines34
        val nRows = minOf(4, (H - BatteryIcons.H - 4 - statusY) / G2Font.lineHeight)
        val st = TextBox("d_status", 2, 0, statusY, LEFT_W, nRows * G2Font.lineHeight + 4, statusRows.take(nRows).joinToString("\n") { Layout.truncate(G2Font.sanitize(it), LEFT_W - 8) })
        // 날씨 그림은 기온 글 바로 뒤
        if (rows == null && wx?.code != null && wx.text != null) {
            val x = 4 + G2Font.width(G2Font.sanitize(wx.text)) + 8
            if (x + 22 <= LEFT_W) images += ImageBox("d_wx", 8, x, 150 + G2Font.lineHeight + 2, WeatherIcon.draw(wx.code))
        }
        batteryImage(battery, (LEFT_W - BatteryIcons.W) / 2, H - BatteryIcons.H)?.let { images += it }
        return listOf(date, st) to images
    }

    /**
     * 카드 판(홈 화면 오른쪽). 글 폭이 가로줄 글자(─, 20px) 17개와 꼭 맞게(340px) 판을 잡는다:
     * 가로줄·재생 막대의 끝과 오른쪽 끝에 맞춘 값이 같은 자리에서 끝난다.
     */
    private const val CARD_X = 200
    private fun cardBox() = TextBox("d_panel", 4, CARD_X, 4, W - CARD_X - 2, H - 8, "", CARD, capture = true)
    /** 카드 판의 글 폭(px)과 줄 수 */
    val CARD_INNER get() = cardBox().innerW
    val CARD_ROWS get() = cardBox().rows
    /** 카드 머리(두 줄) + 가로줄이 쓰는 줄 수 */
    const val CARD_HEAD_ROWS = 3
    /** 머리 두 줄을 그림 옆으로 밀어 놓는 빈칸 */
    private val CARD_HEAD_PAD get() = " ".repeat((CardIcons.SIZE + CARD_ICON_GAP) / G2Font.width(" "))
    /** 머리 두 줄(제목 · 한 줄 요약)에 쓸 수 있는 글 폭(px) */
    val CARD_SUB_W get() = CARD_INNER - G2Font.width(CARD_HEAD_PAD)

    fun home(
        now: LocalDateTime,
        counts: Map<String, Int>,
        playing: NowPlaying?,
        panel: Panel,
        battery: List<Batt>? = null,
        overlay: String? = null,
        weather: Weather? = null,
        eventsLeft: Int? = null,
        cardIndex: Int? = null,
        cardCount: Int? = null,
    ): Page {
        val panel0 = cardBox()
        val inner = panel0.innerW
        val rows = panel0.rows
        // 머리 두 줄: 그림 자리만큼 빈칸으로 밀고, 제목(오른쪽 끝에 카드 위치) / 한 줄 요약
        val pad = CARD_HEAD_PAD
        val room = inner - G2Font.width(pad)
        val pos = panel.pos.ifEmpty { if (cardIndex != null && cardCount != null) "${cardIndex + 1}/$cardCount" else "" }
        val body = ArrayList<String>()
        body += pad + spread(G2Font.sanitize(panel.title), G2Font.sanitize(pos), room)
        body += pad + Layout.truncate(G2Font.sanitize(panel.sub), room)
        body += rule(inner)
        val foot = panel.footer.isNotBlank()
        val bodyRows = rows - body.size - (if (foot) 1 else 0)
        val lines = if (panel.wrap) panel.lines.flatMap { Layout.wrap(G2Font.sanitize(it), inner) }
            else panel.lines.map { Layout.truncate(G2Font.sanitize(it), inner) }
        body += lines.take(bodyRows)
        if (foot) { while (body.size < rows - 1) body += ""; body += centered(panel.footer, inner) }
        val panelBox = panel0.copy(text = Layout.fit(body, inner, rows))

        val msgs = counts.filterValues { it > 0 }.values.sum()
        val rain = weather?.rain?.takeIf { it.isNotBlank() }
        val l34 = if (rain != null) {
            val ev = eventsLeft?.let { if (it == 0) "일정 없음" else "일정 $it" } ?: "일정 확인 중"
            val ms = if (msgs == 0) "메시지 없음" else "메시지 $msgs"
            val summary = if (eventsLeft == 0 && msgs == 0) "일정·메시지 없음" else "$ev · $ms"
            listOf(rain, summary)
        } else listOf(
            eventsLeft?.let { if (it == 0) "남은 일정 없음" else "일정 ${it}개 있음" } ?: "일정 확인 중",
            if (msgs == 0) "새 메시지 없음" else "메시지 ${msgs}개 있음",
        )
        val (texts, images) = leftColumn(now, weather, l34, battery, overlay)
        // 머리 그림: 머리 두 줄(54px) 높이에 맞추고, 글이 시작하는 자리(테두리 + 여백)와 왼쪽을 맞춘다
        val imgs = images + ImageBox("d_icon", 7, CARD_X + CARD.width + CARD.padding + 2, 4 + CARD.width + CARD.padding - 1, CardIcons.of(panel.icon, now.dayOfMonth))
        return Page(texts + panelBox, imgs)
    }

    // ───────────── 운전(일상 모양) ─────────────
    // 왼쪽: "12월 8일 19:56" / 속도(큰 숫자) / 남은 거리·도착·지역 / 배터리(맨 아래)
    // 오른쪽 판: 목적지 / 방향 화살표 + 다음 방향 바꿀 곳까지 거리(큰 숫자) / 안내 문장 / 주소
    //
    // 그림 상자(속도·화살표·거리)는 내용이 달라져도 크기와 자리가 늘 같다. 예전에는 숫자 자릿수에 맞춰 상자 크기를 바꿨는데,
    // 그러면 속도가 9↔10·99↔100, 남은 거리가 90m↔100m·9.9km↔10km로 넘어갈 때와 경로를 다시 받을 때마다 배치가 달라져서
    // 안경이 화면을 처음부터 다시 만들고 그림 넷을 모두 다시 받느라 몇 초씩 멈췄다.
    private const val SPEED_AREA_H = 120          // 날짜(30) 아래 ~ 상태 줄(152) 위
    private const val STATUS_Y = 152              // 속도 아래 네 줄: km/h, 남은 거리, 도착, 남은 시간(152 + 4줄 = 264, 배터리 그림은 268부터)
    /** 도착지 표시. 펌웨어 글꼴에 깃발·핀 모양이 없어서 과녁 모양을 쓴다 */
    const val DEST_MARK = "◎"
    private const val SPEED_W = LEFT_W - 6
    private const val SPEED_H = 112               // 190x112 4비트 BMP = 3조각(126이면 4조각)
    private const val NEXT_H = 70                 // 200x70 = 2조각(84면 3조각)
    private const val ARROW_ROWS = 5              // 패널 9줄 = 목적지 1 + 화살표 5 + 안내 2 + 주소 1

    /**
     * 다음 안내까지 거리 → (큰 숫자, 단위). 멀 때는 성기게 바꿔서 그림을 덜 보낸다:
     * 10km 이상은 1km, 1km 이상은 0.1km, 300m 이상은 50m, 그 아래는 10m 단위.
     */
    fun nextDistParts(m: Int): Pair<String, String> {
        val tenths = (maxOf(0, m) + 50) / 100          // 0.1km 단위(반올림)
        return when {
            m >= 1000 && tenths >= 100 -> "${(tenths + 5) / 10}" to "km"   // 10km 이상은 소수 없이(고속도로에서 3~4초마다 그림을 바꾸지 않게)
            m >= 1000 -> "${tenths / 10}.${tenths % 10}" to "km"
            m >= 300 -> "${(m / 50) * 50}" to "m"
            else -> "${(maxOf(0, m) / 10) * 10}" to "m"
        }
    }

    /** 글을 어절 단위로 두 줄에 나눠 담는다. 한 줄이면 둘째 줄은 비우고, 두 줄을 넘으면 둘째 줄 끝을 …으로 줄인다 */
    fun twoLines(s: String, max: Int): List<String> {
        val w = Layout.wrap(s.replace('\n', ' '), max)
        return listOf(w.getOrElse(0) { "" }, if (w.size <= 2) w.getOrElse(1) { "" } else Layout.truncate(w.drop(1).joinToString(" "), max))
    }

    fun driveHome(now: LocalDateTime, d: Drive, battery: List<Batt>? = null, overlay: String? = null, weather: Weather? = null, notice: Notice? = null): Page {
        val navOn = d.destination != null
        val lw = LEFT_W - 8
        // 날짜와 시각은 숫자로: 날짜는 왼쪽, 시각은 오른쪽 끝("2026-12-09      13:40"). 녹음·타이머 표시가 있으면 날짜 자리에 그것을 둔다
        val clock = hm(now)
        val ymd = "%04d-%02d-%02d".format(now.year, now.monthValue, now.dayOfMonth)
        val day = if (G2Font.width(ymd) + G2Font.width(clock) + G2Font.width(" ") <= lw) ymd else ymd.substring(5)   // 오전·오후를 쓰는 설정이면 연도를 뺀다
        val date = TextBox("d_date", 1, 0, 0, LEFT_W, 30, spread(G2Font.sanitize(overlay ?: day), clock, lw))
        // 속도: 상자는 그대로 두고 그 안에서 자릿수에 맞는 가장 큰 숫자로
        val speed = ImageBox("v_speed", 5, 2, 32 + (SPEED_AREA_H - SPEED_H) / 2, DotFont.boxed(d.speedKmh?.toString() ?: "-", SPEED_W, SPEED_H, 16))
        // 속도 아래: 단위(km/h), 그 밑에 항목은 왼쪽·값은 오른쪽 끝. 순서는 남은 거리 → 남은 시간 → 도착 시각
        val rows = listOf(spread("", "km/h", lw)) + if (navOn) listOf(
            labeled("남은 거리", d.remainKm?.let { "%.1fkm".format(it) } ?: "-", lw),
            labeled("남은 시간", d.remainMin?.let { durationText(it) } ?: "-", lw),
            // 경로를 벗어났으면 도착 시각 자리에 그 사정을 보인다
            // (problem이 있으면 지금은 찾는 중이 아니다: 더 움직이기를 기다리거나, 받지 못해 다시 해 보려는 중)
            if (d.offRoute) (if (d.problem != null) "▲ 경로 벗어남" else "▲ 경로 다시 찾는 중")
            else labeled("$DEST_MARK 도착:", d.etaText ?: "-", lw),
        ) else listOf(weather?.region ?: "위치 확인 중", weather?.text ?: "", weather?.rain ?: "")
        val st = TextBox("d_status", 2, 0, STATUS_Y, LEFT_W, rows.size * G2Font.lineHeight + 4, rows.joinToString("\n") { Layout.truncate(G2Font.sanitize(it), lw) })

        val panel0 = TextBox("v_panel", 3, PANEL_X, 4, W - PANEL_X - 2, H - 8, "", PANEL, capture = true)
        val inner = panel0.innerW
        val lines = ArrayList<String>()
        val texts = arrayListOf(date, st)
        val nav = ArrayList<ImageBox>()
        if (navOn) {
            // 새 메시지가 오면 목적지 줄과 주소 줄만 잠깐 빌린다(화살표·거리·안내 문장은 그대로)
            lines += if (notice != null) Layout.truncate(G2Font.sanitize("● ${notice.app} ${notice.sender}".trim()), inner) else labeled("목적지", d.destination ?: "", inner)
            repeat(ARROW_ROWS) { lines += "" }                 // 큰 화살표·거리 자리(그림)
            // 안내 문장은 두 줄까지(한 줄에 안 들어가면 끝이 잘려서 어디서 꺾는지가 안 보였다). 한 줄이면 둘째 줄은 비워 둔다(현재 위치 줄은 늘 맨 아래)
            lines += twoLines(G2Font.sanitize(if (d.offRoute) (d.problem ?: "경로를 벗어났어요 · 다시 찾는 중") else (d.nextText ?: "안내 준비 중")), inner)
            lines += if (notice != null) Layout.truncate(G2Font.sanitize(notice.text.replace('\n', ' ')), inner) else labeled("현재 위치", d.address ?: "확인 중", inner)
            // 방향 화살표: 제목 줄 바로 아래부터 빈 줄 전체 높이만큼 크게
            val top = 4 + 12 + G2Font.lineHeight
            val area = ARROW_ROWS * G2Font.lineHeight
            val size = minOf(144, area - 2) and 1.inv()       // 펌웨어 그림 높이 한계 144. 다섯 줄 높이(135)에 맞춘 132
            val ax = PANEL_X + 10
            // 경로를 다시 찾는 동안에는 예전 경로의 화살표·거리를 지운다(이미 틀린 안내를 보고 따라가지 않게)
            val kind = if (d.offRoute) Arrows.Kind.NONE else d.nextKind
            val (num, unit) = d.nextDistanceM?.takeIf { !d.offRoute }?.let { nextDistParts(it) } ?: ("" to "")
            // 다음 방향 바꿀 곳까지 거리: 화살표 오른쪽 자리에 오른쪽 끝을 맞춘다. 거리가 없어도 상자는 그대로 둔다(빈 그림·빈 글)
            // 폭은 200까지만(200x70 = 2조각. 더 넓히면 3조각이 돼서 거리가 바뀔 때마다 보낼 것이 늘어난다)
            val nw = minOf(200, (W - 10 - (ax + size + 8)) and 1.inv())
            val nx = W - 10 - nw
            // 번호는 이 화면의 다른 상자와 겹치면 안 된다: 글 1·2·3·4, 그림 5(속도)·7(화살표)·8(거리)·9(배터리)
            nav += ImageBox("v_arrow", 7, ax, top + (area - size) / 2, Arrows.drawFit(kind, size))
            nav += ImageBox("v_next", 8, nx, top + (area - 40 - NEXT_H) / 2, DotFont.boxed(num, nw, NEXT_H, 10))
            texts += TextBox("v_unit", 4, nx, top + area - 38, nw, 32, if (unit.isEmpty()) " " else spread("", unit, nw - 8))
        } else if (notice != null) {
            lines += "● ${notice.title} · ${notice.app}"
            lines += rule(inner)
            if (notice.sender.isNotBlank()) lines += "${notice.sender}:"
            Layout.wrap(G2Font.sanitize(notice.text.replace('\n', ' ')), inner).forEach { lines += it }
        } else {
            lines += "◆ 운전"
            lines += rule(inner)
            lines += "목적지 없음"
            lines += "폰 앱에서 목적지를 고르거나"
            lines += "TMAP 길안내를 켜면 방향이 나옵니다"
            lines += rule(inner)
            lines += labeled("GPS", d.gps ?: "찾는 중", inner)
            lines += labeled("현재 위치", d.address ?: "확인 중", inner)
            if (d.addressAgeMin != null) lines += if (d.addressAgeMin <= 0) "방금 갱신 · 탭: 다시" else "${d.addressAgeMin}분 전 · 탭: 다시"
        }
        // 그림은 이 순서로 보낸다: 방향·거리를 먼저, 자주 바뀌는 속도는 그 뒤
        val images = nav + speed + listOfNotNull(batteryImage(battery, (LEFT_W - BatteryIcons.W) / 2, H - BatteryIcons.H))
        return Page(texts + panel0.copy(text = panelText(lines, panel0)), images.take(4))
    }

    // ───────────── 이동 고르기(큰 그림 셋) ─────────────
    val MOVE_NAMES = listOf("운전", "걷기", "자전거")

    /**
     * 그림 석 장은 고른 칸과 상관없이 늘 같은 한 장이다. 예전에는 고른 칸을 그림 안에서 밝게·테두리로 표시해서
     * 스와이프할 때마다 그림 전체(16KB)를 다시 보냈다. 이제 고른 칸은 아래 글(▶ 이름 + 밑줄)로만 표시하므로
     * 스와이프는 글 두 칸만 바뀌고, 그림은 이 화면에 들어올 때 한 번만 간다.
     */
    fun moveChooser(selected: Int, battery: List<Batt>? = null, overlay: String? = null): Page {
        val headW = W - 8 - BatteryIcons.W - 8
        val head = TextBox("c_head", 1, 4, 0, headW, 34, spread("◆ 이동", overlay ?: "", headW - 8))
        val x0 = (W - MoveIcons.CELL * 3) / 2
        val strip = ImageBox("c_icons", 5, x0 + MoveIcons.stripX, 52, MoveIcons.strip())
        val labels = MOVE_NAMES.mapIndexed { i, n ->
            val t = if (i == selected) centered("▶ $n", 88) + "\n" + centered("━━━━", 88) else centered(n, 88)
            TextBox("c_l$i", 2 + i, x0 + i * MoveIcons.CELL, 134, MoveIcons.CELL, 62, t)
        }
        val hint = TextBox("c_hint", 6, 0, 236, W, 40, centered("스와이프: 고르기 · 오른쪽 탭: 시작 · 왼쪽 탭: 나오기", W - 8), capture = true)
        return Page(listOf(head) + labels + hint, listOfNotNull(strip, batteryImage(battery, W - BatteryIcons.W - 4, 7)))
    }

    // ───────────── 걷기·자전거(일상 모양): 시계 자리에 거리, 목적지가 있으면 오른쪽에 길안내 ─────────────
    data class Move(val title: String, val elapsedMs: Long, val distanceM: Double, val pace: String?, val steps: Int?, val stepsToday: Int?, val speedKmh: Double?)

    fun moveHome(now: LocalDateTime, m: Move, battery: List<Batt>? = null, overlay: String? = null, weather: Weather? = null, nav: Drive? = null, notice: Notice? = null): Page {
        val km = m.distanceM / 1000
        if (nav != null && nav.destination != null) {
            val lw = LEFT_W - 8
            val clock = hm(now)
            val ymd = "%04d-%02d-%02d".format(now.year, now.monthValue, now.dayOfMonth)
            val day = if (G2Font.width(ymd) + G2Font.width(clock) + G2Font.width(" ") <= lw) ymd else ymd.substring(5)
            val date = TextBox("d_date", 1, 0, 0, LEFT_W, 30, spread(G2Font.sanitize(overlay ?: day), clock, lw))
            val distImg = ImageBox("m_km", 5, 2, 32 + (SPEED_AREA_H - SPEED_H) / 2, DotFont.boxed("%.2f".format(km), SPEED_W, SPEED_H, 10))
            val rows = listOf(
                spread("● ${m.title} ${mmss(m.elapsedMs)}", "km", lw),
                labeled("남은 거리", nav.remainKm?.let { "%.1fkm".format(it) } ?: "-", lw),
                labeled("남은 시간", nav.remainMin?.let { durationText(it) } ?: "-", lw),
                if (nav.offRoute) (if (nav.problem != null) "▲ 경로 벗어남" else "▲ 경로 다시 찾는 중")
                else labeled("$DEST_MARK 도착:", nav.etaText ?: "-", lw),
            )
            val st = TextBox("d_status", 2, 0, STATUS_Y, LEFT_W, rows.size * G2Font.lineHeight + 4, rows.joinToString("\n") { Layout.truncate(G2Font.sanitize(it), lw) })

            val panel0 = TextBox("m_panel", 3, PANEL_X, 4, W - PANEL_X - 2, H - 8, "", PANEL, capture = true)
            val inner = panel0.innerW
            val lines = ArrayList<String>()
            lines += if (notice != null) Layout.truncate(G2Font.sanitize("● ${notice.app} ${notice.sender}".trim()), inner) else labeled("목적지", nav.destination, inner)
            repeat(ARROW_ROWS) { lines += "" }
            lines += twoLines(G2Font.sanitize(if (nav.offRoute) (nav.problem ?: "경로를 벗어났어요 · 다시 찾는 중") else (nav.nextText ?: "안내 준비 중")), inner)
            val statLeft = if (m.title == "자전거") (m.speedKmh?.let { "%.1fkm/h".format(it) } ?: m.pace) else m.pace
            val statRight = m.steps?.let { "%,d걸음".format(it) } ?: weather?.rain?.takeIf { it.isNotBlank() } ?: nav.address
            lines += when {
                notice != null -> Layout.truncate(G2Font.sanitize(notice.text.replace('\n', ' ')), inner)
                statLeft != null && statRight != null -> spread(G2Font.sanitize(statLeft), G2Font.sanitize(statRight), inner)
                statLeft != null -> labeled(if (m.title == "걷기") "페이스" else "속도", statLeft, inner)
                weather?.rain != null -> labeled("예보", weather.rain, inner)
                else -> labeled("현재 위치", nav.address ?: "확인 중", inner)
            }

            val top = 4 + 12 + G2Font.lineHeight
            val area = ARROW_ROWS * G2Font.lineHeight
            val size = minOf(144, area - 2) and 1.inv()
            val ax = PANEL_X + 10
            val kind = if (nav.offRoute) Arrows.Kind.NONE else nav.nextKind
            val (num, unit) = nav.nextDistanceM?.takeIf { !nav.offRoute }?.let { nextDistParts(it) } ?: ("" to "")
            val nw = minOf(200, (W - 10 - (ax + size + 8)) and 1.inv())
            val nx = W - 10 - nw
            val navImgs = listOf(
                ImageBox("v_arrow", 7, ax, top + (area - size) / 2, Arrows.drawFit(kind, size)),
                ImageBox("v_next", 8, nx, top + (area - 40 - NEXT_H) / 2, DotFont.boxed(num, nw, NEXT_H, 10)),
            )
            val unitBox = TextBox("v_unit", 4, nx, top + area - 38, nw, 32, if (unit.isEmpty()) " " else spread("", unit, nw - 8))
            val images = navImgs + distImg + listOfNotNull(batteryImage(battery, (LEFT_W - BatteryIcons.W) / 2, H - BatteryIcons.H))
            return Page(listOf(date, st, unitBox, panel0.copy(text = panelText(lines, panel0))), images.take(4))
        }

        val clockArea = listOf(ImageBox("m_km", 5, 10, 44, DotFont.number("%.2f".format(km), 176, pitch = 6, dot = 5))) // 5 = 시계 자리 번호(배터리 9와 겹치지 않게)
        val rows = listOf("● ${m.title} ${mmss(m.elapsedMs)}", m.pace ?: "속도 재는 중", weather?.region ?: "", weather?.rain ?: weather?.text ?: "")
        val (texts0, images) = leftColumn(now, weather, listOf("", ""), battery, null, clockArea, rows, statusY = 130)
        val texts = texts0 + TextBox("m_kmu", 7, 150, 92, 44, 30, "km")
        val panel0 = TextBox("m_panel", 3, PANEL_X, 4, W - PANEL_X - 2, H - 8, "", PANEL, capture = true)
        val inner = panel0.innerW
        val lines = listOfNotNull(
            "◆ ${m.title}", rule(inner),
            "시간  ${mmss(m.elapsedMs)}",
            "거리  %.2fkm".format(km),
            m.pace?.let { "${if (m.title == "걷기") "페이스" else "평균"}  $it" },
            m.speedKmh?.takeIf { m.title == "자전거" }?.let { "지금  %.1fkm/h".format(it) },
            m.steps?.let { "걸음  ${"%,d".format(it)}" },
            m.stepsToday?.let { "오늘  ${"%,d".format(it)}걸음" },
            weather?.rain?.takeIf { it.isNotBlank() }?.let { "예보  $it" },
            "오른쪽 탭: 끝내기",
        )
        return Page(texts + panel0.copy(text = panelText(lines, panel0)), images)
    }
    /** 오늘 남은 일정 줄(끝난 일정 숨김, 진행 중 ▶) */
    fun eventLines(now: LocalDateTime, events: List<CalEvent>): List<String> {
        val today = now.toLocalDate()
        return events
            .filter { it.start.toLocalDate() == today }
            .filter { it.allDay || (it.end ?: it.start).isAfter(now) }
            .sortedWith(compareBy<CalEvent> { !it.allDay }.thenBy { it.start })
            .map { e ->
                when {
                    e.allDay -> "● 종일  ${e.title}"
                    !e.start.isAfter(now) -> "▶ ~${e.end?.let { hm(it) } ?: ""}  ${e.title}"
                    else -> "● ${hm(e.start)}  ${e.title}"
                }
            }
    }

    fun todoMark(t: Todo, today: java.time.LocalDate) = when {
        t.done -> "●"
        t.due != null && t.due.isBefore(today) -> "▲"
        t.due == today -> "■"
        else -> "□"
    }

    // ───────────── 확대 화면(카드 하나를 화면 가득) ─────────────
    /** 머리(제목·위치·배터리) + 큰 판. 판 줄은 부르는 쪽이 만든다(커서 ▶ 포함) */
    fun full(title: String, pos: String, lines: List<String>, footer: String, battery: List<Batt>? = null, overlay: String? = null): Page {
        val headW = W - 8 - BatteryIcons.W - 8
        val headText = spread(G2Font.sanitize(title), listOfNotNull(overlay, pos.ifBlank { null }).joinToString("  "), headW - 8)
        val head = TextBox("f_head", 1, 4, 0, headW, 34, headText)
        val body0 = TextBox("f_body", 2, 0, 36, W, H - 38, "", PANEL, capture = true)
        val inner = body0.innerW
        val rows = body0.rows
        val body = ArrayList<String>()
        val bodyRows = rows - (if (footer.isNotBlank()) 1 else 0)
        body += lines.map { Layout.truncate(G2Font.sanitize(it), inner) }.take(bodyRows)
        while (body.size < bodyRows && footer.isNotBlank()) body += ""
        if (footer.isNotBlank()) body += centered(G2Font.sanitize(footer), inner)
        return Page(listOf(head, body0.copy(text = Layout.fit(body, inner, rows))), listOfNotNull(batteryImage(battery, W - BatteryIcons.W - 4, 7)))
    }

    /** 확대 화면 판의 줄 수와 폭(부르는 쪽이 줄을 나눌 때) */
    val FULL_ROWS get() = TextBox("f_body", 2, 0, 36, W, H - 38, "", PANEL).rows - 1
    val FULL_INNER get() = TextBox("f_body", 2, 0, 36, W, H - 38, "", PANEL).innerW
}
