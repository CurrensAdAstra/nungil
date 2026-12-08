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
    }
}

/** 각 모드의 화면 배치(576x288). 안드로이드 의존성 없음 → 단위 테스트. */
object Pages {
    private const val W = G2Font.SCREEN_W
    private const val H = G2Font.SCREEN_H
    private const val LEFT_W = 196
    private const val PANEL_X = 204
    private val PANEL = Border(width = 2, color = 12, radius = 10, padding = 10)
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

    // ───────────── 운전 ─────────────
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
        val offRoute: Boolean = false,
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
    data class Rec(
        val running: Boolean, val method: String, val glasses: Boolean, val elapsedMs: Long,
        val levelDb: Double, val receiving: Boolean, val recent: List<String>, val partial: String, val status: String, val file: String?,
    )

    private val METHOD_TITLE = mapOf("audio" to "소리만", "both" to "소리+받아쓰기", "text" to "받아쓰기만")

    /** 소리 크기 막대: -60dB~0dB 를 8칸 */
    fun levelBar(db: Double, cells: Int = 8): String {
        val n = (((db + 60) / 60) * cells).toInt().coerceIn(0, cells)
        val bars = "▁▂▃▄▅▆▇█"
        return (0 until cells).joinToString("") { i -> if (i < n) bars[minOf(bars.length - 1, i)].toString() else "▁" }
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
        val metaBox = TextBox("rec_meta", 2, 0, 104, LEFT_W, 108, Layout.fit(meta.map { G2Font.sanitize(it) }, LEFT_W - 8, 3))
        val panel0 = TextBox("rec_panel", 3, PANEL_X, 4, W - PANEL_X - 2, H - 8, "", PANEL, capture = true)
        val inner = panel0.innerW
        val body = ArrayList<String>()
        if (!r.running) {
            body += "오른쪽 탭: 녹음 시작"
            body += "스와이프: 방식 바꾸기"
            body += rule(inner)
            r.file?.let { body += "저장: $it" }
            if (r.status.isNotBlank()) body += r.status
        } else if (r.method == "audio") {
            body += "녹음 중"
            body += "오른쪽 탭: 끝내기"
            body += "왼쪽 탭: ★ 표시"
            r.file?.let { body += rule(inner); body += it }
        } else {
            for (l in r.recent) Layout.wrap(l, inner).forEach { body += it }
            if (r.partial.isNotBlank()) Layout.wrap("${r.partial}…", inner).takeLast(2).forEach { body += it }
            if (body.isEmpty()) body += r.status.ifBlank { "말을 하면 받아써요" }
        }
        val rows = panel0.rows
        val shown = body.map { G2Font.sanitize(it) }.takeLast(rows)
        return Page(
            listOf(head, metaBox, panel0.copy(text = Layout.fit(shown, inner, rows))),
            listOfNotNull(img, batteryImage(battery, W - BatteryIcons.W - 4, 7)),
        )
    }

    // ───────────── 홈: 왼쪽 시계는 그대로, 오른쪽 카드가 돈다(공식 대시보드처럼) ─────────────
    /** 오른쪽 판 하나: 카드(제목·위치·줄들·아래 점) 또는 메뉴(커서 있는 목록) */
    data class Panel(val title: String, val pos: String, val lines: List<String>, val footer: String = "")

    /** 카드 개수만큼 점: 지금 카드는 ● */
    fun dots(i: Int, n: Int) = (0 until n).joinToString(" ") { if (it == i) "●" else "○" }

    /** 메뉴 목록 → 줄(커서 줄은 ▶, 넘치면 커서 주변만) */
    fun menuLines(items: List<String>, cursor: Int, rows: Int, maxPx: Int): List<String> {
        if (items.isEmpty()) return listOf("비어 있어요")
        val start = (cursor - rows / 2).coerceIn(0, maxOf(0, items.size - rows))
        return items.subList(start, minOf(items.size, start + rows)).mapIndexed { k, it ->
            Layout.truncate((if (start + k == cursor) "▶ " else "   ") + it, maxPx)
        }
    }

    /** 카드 위치를 세로 점으로(지금 카드는 크고 밝게, 나머지는 작고 흐리게) */
    fun dotRail(i: Int, n: Int): Bitmap4 {
        val step = 14
        val b = Bitmap4(20, maxOf(20, n * step + 6))
        for (k in 0 until n) {
            val cy = 3 + k * step + step / 2.0
            if (k == i) b.fillCircle(10.0, cy, 4.2, 15) else b.fillCircle(10.0, cy, 2.0, 7)
        }
        return b
    }

    /** 시계 쪽(왼쪽 기둥)에 넣을 날씨·지역 */
    data class Weather(val region: String?, val text: String?, val code: Int?)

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
        // 카드 위치 점은 판 왼쪽(시계와 판 사이)
        val railW = if (cardCount != null) 22 else 0
        val panel0 = TextBox("d_panel", 4, PANEL_X + railW, 4, W - PANEL_X - railW - 2, H - 8, "", PANEL, capture = true)
        val inner = panel0.innerW
        val rows = panel0.rows
        val body = ArrayList<String>()
        body += spread(G2Font.sanitize(panel.title), panel.pos, inner)
        body += rule(inner)
        val bodyRows = rows - 2 - (if (panel.footer.isNotBlank()) 1 else 0)
        val wrapped = panel.lines.flatMap { l -> Layout.wrap(G2Font.sanitize(l), inner).take(2) }
        body += wrapped.take(bodyRows)
        while (body.size < rows - 1 && panel.footer.isNotBlank()) body += ""
        if (panel.footer.isNotBlank()) body += centered(panel.footer, inner)
        val panelBox = panel0.copy(text = Layout.fit(body, inner, rows))

        val msgs = counts.filterValues { it > 0 }.values.sum()
        val l34 = listOf(
            eventsLeft?.let { if (it == 0) "남은 일정 없음" else "일정 ${it}개 있음" } ?: "일정 확인 중",
            if (msgs == 0) "새 메시지 없음" else "메시지 ${msgs}개 있음",
        )
        val (texts, images) = leftColumn(now, weather, l34, battery, overlay)
        val imgs = ArrayList(images)
        if (cardCount != null && cardIndex != null) {
            val rail = dotRail(cardIndex, cardCount)
            imgs += ImageBox("d_dots", 7, PANEL_X, (H - rail.h) / 2, rail)
        }
        return Page(texts + panelBox, imgs)
    }

    // ───────────── 운전(일상 모양) ─────────────
    // 왼쪽: "12월 8일 19:56" / 속도(큰 숫자) km/h / 남은 거리·도착·지역 / 배터리(맨 아래)
    // 오른쪽 판: 목적지 / 방향 화살표 + 다음 방향 바꿀 곳까지 거리(큰 숫자) / 안내 문장 / 주소
    private const val SPEED_AREA_H = 126          // 날짜(30) 아래 ~ 상태 줄(160) 위
    private const val ARROW_ROWS = 6              // 패널 9줄 = 목적지 1 + 화살표 6 + 안내 1 + 주소 1

    /** 글자 수에 맞춰 폭·높이 안에 들어가는 가장 큰 점 간격 */
    private fun fitPitch(text: String, w: Int, h: Int, max: Int): Int {
        val units = maxOf(1, DotFont.textWidth(text, 1))
        return minOf(max, w / units, h / 7).coerceAtLeast(2)
    }

    fun driveHome(now: LocalDateTime, d: Drive, battery: List<Batt>? = null, overlay: String? = null, weather: Weather? = null): Page {
        val navOn = d.destination != null
        val dateText = "${now.monthValue}월 ${now.dayOfMonth}일 ${hm(now)}" + (overlay?.let { "  $it" } ?: "")
        val date = TextBox("d_date", 1, 0, 0, LEFT_W, 30, centered(Layout.truncate(G2Font.sanitize(dateText), LEFT_W - 8), LEFT_W - 8))
        // 속도: 왼쪽 칸(날짜 아래~상태 줄 위)을 꽉 채우도록 자릿수에 맞춰 점 크기를 고른다
        val speedText = d.speedKmh?.toString() ?: "-"
        val speedPitch = fitPitch(speedText, LEFT_W - 6, SPEED_AREA_H, 18)
        val speedBmp = DotFont.number(speedText, LEFT_W - 6, pitch = speedPitch, dot = speedPitch - maxOf(1, speedPitch / 5))
        val speed = ImageBox("v_speed", 5, 2, 32 + (SPEED_AREA_H - 7 * speedPitch) / 2, speedBmp)
        val rows = if (navOn) listOf(
            d.remainKm?.let { "남은 거리 %.1fkm".format(it) } ?: "남은 거리 -",
            "도착 ${d.etaText ?: "-"}",
            if (d.offRoute) "▲ 경로 다시 찾는 중" else (weather?.region ?: ""),
        ) else listOf(weather?.region ?: "위치 확인 중", weather?.text ?: "", "")
        val st = TextBox("d_status", 2, 0, 160, LEFT_W, 3 * G2Font.lineHeight + 4, rows.joinToString("\n") { Layout.truncate(G2Font.sanitize(it), LEFT_W - 8) })
        val images = arrayListOf(speed)
        batteryImage(battery, (LEFT_W - BatteryIcons.W) / 2, H - BatteryIcons.H)?.let { images += it }

        val panel0 = TextBox("v_panel", 3, PANEL_X, 4, W - PANEL_X - 2, H - 8, "", PANEL, capture = true)
        val inner = panel0.innerW
        val lines = ArrayList<String>()
        val texts = arrayListOf(date, st)
        if (navOn) {
            lines += Layout.truncate(G2Font.sanitize("◆ ${d.destination}"), inner)
            repeat(ARROW_ROWS) { lines += "" }                 // 큰 화살표·거리 자리(그림)
            lines += Layout.truncate(G2Font.sanitize(d.nextText ?: "안내 준비 중"), inner)
            lines += Layout.truncate(G2Font.sanitize(d.address ?: "위치 확인 중"), inner)
            // 방향 화살표: 제목 줄 바로 아래부터 빈 줄 전체 높이만큼 크게
            val top = 4 + 12 + G2Font.lineHeight
            val area = ARROW_ROWS * G2Font.lineHeight
            val size = minOf(144, area) and 1.inv()           // 펌웨어 그림 높이 한계 144
            images += ImageBox("v_arrow", 7, PANEL_X + 10, top + (area - size) / 2, Arrows.drawFit(d.nextKind, size))
            // 다음 방향 바꿀 곳까지 거리: 화살표 오른쪽 남은 자리를 채운다
            d.nextDistanceM?.let { m ->
                val (num, unit) = if (m >= 1000) "%.1f".format(m / 1000.0) to "km" else "${(m / 10) * 10}" to "m"
                val nx = PANEL_X + 10 + size + 8
                val nw = (W - 10 - nx) and 1.inv()
                val p = fitPitch(num, nw, area - 40, 12)
                images += ImageBox("v_next", 9, nx, top + (area - 40 - 7 * p) / 2, DotFont.number(num, nw, pitch = p, dot = p - maxOf(1, p / 5)))
                texts += TextBox("v_unit", 7, nx, top + area - 38, nw, 32, spread("", unit, nw - 8))
            }
        } else {
            lines += "◆ 운전"
            lines += rule(inner)
            lines += "목적지 없음"
            lines += "폰 앱에서 목적지를 고르거나"
            lines += "TMAP 길안내를 켜면 방향이 나옵니다"
            lines += rule(inner)
            lines += d.address ?: "위치 확인 중"
            if (d.addressAgeMin != null) lines += if (d.addressAgeMin <= 0) "방금 갱신 · 탭: 다시" else "${d.addressAgeMin}분 전 · 탭: 다시"
        }
        return Page(texts + panel0.copy(text = panelText(lines, panel0)), images.take(4))
    }

    // ───────────── 이동 고르기(큰 그림 셋) ─────────────
    val MOVE_NAMES = listOf("운전", "걷기", "자전거")

    fun moveChooser(selected: Int, battery: List<Batt>? = null, overlay: String? = null): Page {
        val headW = W - 8 - BatteryIcons.W - 8
        val head = TextBox("c_head", 1, 4, 0, headW, 34, spread("◆ 이동", overlay ?: "", headW - 8))
        val strip = ImageBox("c_icons", 5, (W - 288) / 2, 44, MoveIcons.strip(selected))
        val labels = MOVE_NAMES.mapIndexed { i, n ->
            val t = if (i == selected) "▶ $n" else n
            TextBox("c_l$i", 2 + i, (W - 288) / 2 + i * 96, 160, 96, 34, centered(t, 88))
        }
        val hint = TextBox("c_hint", 6, 0, 236, W, 40, centered("스와이프: 고르기 · 오른쪽 탭: 시작 · 왼쪽 탭: 나오기", W - 8), capture = true)
        return Page(listOf(head) + labels + hint, listOfNotNull(strip, batteryImage(battery, W - BatteryIcons.W - 4, 7)))
    }

    // ───────────── 걷기·자전거(일상 모양): 시계 자리에 거리 ─────────────
    data class Move(val title: String, val elapsedMs: Long, val distanceM: Double, val pace: String?, val steps: Int?, val stepsToday: Int?, val speedKmh: Double?)

    fun moveHome(now: LocalDateTime, m: Move, battery: List<Batt>? = null, overlay: String? = null, weather: Weather? = null): Page {
        val km = m.distanceM / 1000
        val clockArea = listOf(ImageBox("m_km", 9, 10, 44, DotFont.number("%.2f".format(km), 176, pitch = 6, dot = 5)))
        val rows = listOf("● ${m.title} ${mmss(m.elapsedMs)}", m.pace ?: "속도 재는 중", weather?.region ?: "")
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
