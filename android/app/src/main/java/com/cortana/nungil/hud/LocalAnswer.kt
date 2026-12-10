package com.cortana.nungil.hud

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * 폰에 있는 정보로 바로 답하는 물음(날씨·일정·할 일·지금 시각). ChatGPT·폰 안 LLM에 보내지 않는다(안드로이드 의존 없음 → 단위 시험).
 *  - route: 받아쓴 말이 이런 물음인지 낱말로 가린다. 시키는 말(추가해 줘, 안내해 줘…)이거나 애매하면 null → LLM이 푼다
 *  - weather / schedule / todos / time: 안경에 띄울 답
 */
object LocalAnswer {
    sealed class Ask {
        /** day = 물어본 날(말하지 않았으면 오늘) */
        data class Weather(val day: LocalDate) : Ask()
        data class Schedule(val from: LocalDate, val to: LocalDate) : Ask()
        object Todos : Ask()
        object Time : Ask()
        /** 셈: text = 답("24 + 36 = 60") */
        data class Calc(val text: String) : Ask()
    }

    /** 날씨 답에 쓰는 것들(Env가 가진 것) */
    data class Day(val date: LocalDate, val code: Int, val tMax: Int?, val tMin: Int?, val pop: Int?)
    data class WeatherNow(val region: String?, val tempC: Int?, val sky: String?, val rainDetail: String?, val days: List<Day>)

    private fun compact(s: String) = s.replace(Regex("\\s+"), "")

    /** 이런 말이 들어 있으면 묻는 말이 아니라 시키는 말 */
    private val COMMAND = Regex("추가|넣어|넣고|넣자|잡아|등록|만들|저장|적어|기록|메모|예약|취소|삭제|지워|빼줘|완료|끝냈|다했|답장|보내|전송|안내|가자|가줘|데려|길찾|가는길|틀어|재생|켜줘|꺼줘|알람|맞춰|바꿔|옮겨|미뤄")
    private val WEATHER = Regex("날씨|기온|몇도|비와|비오|비가와|비가오|비내리|비소식|눈와|눈오|눈이와|눈이오|우산|강수|미세먼지")
    private val SCHEDULE_NOUN = Regex("일정|스케줄|약속|회의|미팅|캘린더")
    private val TODO_NOUN = Regex("할일|할것|투두|해야할|해야될")
    private val ASKING = Regex("뭐|무슨|있|알려|확인|어때|보여|몇개|언제|남았|남은|목록|어떻게|말해|읽어|\\?")
    private val TIME = Regex("몇시|지금시간|현재시간|시간알려|시각|며칠|몇일|무슨요일|무슨날|날짜|오늘이몇|오늘몇")

    fun route(q: String, now: LocalDateTime): Ask? {
        val c = compact(q)
        if (c.isEmpty() || COMMAND.containsMatchIn(c)) return null
        calc(c)?.let { return Ask.Calc(it) }
        val today = now.toLocalDate()
        if (SCHEDULE_NOUN.containsMatchIn(c) && ASKING.containsMatchIn(c)) {
            val s = KoTime.span(q, today) ?: KoTime.Span(today, today)
            return Ask.Schedule(s.from, s.to)
        }
        if (WEATHER.containsMatchIn(c)) {
            val s = KoTime.span(q, today)
            return Ask.Weather(s?.from ?: today)
        }
        if (TODO_NOUN.containsMatchIn(c) && ASKING.containsMatchIn(c)) return Ask.Todos
        if (TIME.containsMatchIn(c)) return Ask.Time
        return null
    }

    // ───── 셈("24 더하기 36은?") ─────
    private val NUM = Regex("""\d{1,3}(?:,\d{3})+(?:\.\d+)?|\d+(?:\.\d+)?""")
    private val OPS = listOf("더하기" to '+', "플러스" to '+', "+" to '+', "빼기" to '-', "마이너스" to '-', "곱하기" to '×', "×" to '×', "나누기" to '÷', "÷" to '÷')
    /** 숫자 뒤에 붙어도 되는 단위("36분" — 음성인식이 "36은"을 "36분"으로 받아쓰기도 한다) */
    private val UNITS = listOf("시간", "분", "초", "원", "개", "명", "살")
    /** 셈 앞뒤에 와도 되는 말("계산해 줘", "은 얼마야?") */
    private val AROUND = Regex("""(?:계산해줘|계산해|계산|얼마예요|얼마야|얼마지|얼마|몇이야|몇|뭐야|뭐지|해줘|해봐|알려줘|정답|결과|이야|이에요|예요|에요|은|는|이|가|을|를|요|야|지|냐|니|=|[?.!~,])*""")

    /** 숫자와 더하기·빼기·곱하기·나누기로만 된 말이면 셈한 답("24 + 36 = 60"), 아니면 null. c = 띄어쓰기를 뺀 말 */
    fun calc(c: String): String? {
        val start = c.indexOfFirst { it.isDigit() }
        if (start < 0 || !AROUND.matches(c.substring(0, start))) return null
        var i = start
        val nums = ArrayList<BigDecimal>(); val ops = ArrayList<Char>()
        while (true) {
            val n = NUM.find(c, i)?.takeIf { it.range.first == i } ?: return null
            if (n.value.length > 1 && n.value[0] == '0' && n.value[1] != '.') return null      // 010… 같은 번호는 셈이 아니다
            nums += BigDecimal(n.value.replace(",", "")); i = n.range.last + 1
            UNITS.firstOrNull { c.startsWith(it, i) }?.let { i += it.length }
            val op = OPS.firstOrNull { c.startsWith(it.first, i) } ?: break
            ops += op.second; i += op.first.length
        }
        if (ops.isEmpty() || !AROUND.matches(c.substring(i))) return null
        // 곱하기·나누기를 먼저
        val terms = arrayListOf(nums[0]); val adds = ArrayList<Char>()
        for (k in ops.indices) {
            val b = nums[k + 1]
            when (ops[k]) {
                '×' -> terms[terms.lastIndex] = terms.last().multiply(b)
                '÷' -> { if (b.signum() == 0) return "0으로는 나눌 수 없어요."; terms[terms.lastIndex] = terms.last().divide(b, 12, RoundingMode.HALF_UP) }
                else -> { adds += ops[k]; terms += b }
            }
        }
        var r = terms[0]
        for (k in adds.indices) r = if (adds[k] == '+') r.add(terms[k + 1]) else r.subtract(terms[k + 1])
        val expr = nums.indices.joinToString(" ") { k -> (if (k == 0) "" else "${ops[k - 1]} ") + num(nums[k]) }
        return "$expr = ${num(r.setScale(6, RoundingMode.HALF_UP))}"
    }

    /** 1500 → "1,500", 2.500000 → "2.5" */
    private fun num(b: BigDecimal): String {
        val s = b.stripTrailingZeros().toPlainString()
        val neg = s.startsWith("-"); val body = s.removePrefix("-")
        val ip = body.substringBefore('.'); val fp = body.substringAfter('.', "")
        return (if (neg) "-" else "") + ip.reversed().chunked(3).joinToString(",").reversed() + (if (fp.isEmpty()) "" else ".$fp")
    }

    private fun md(d: LocalDate) = "${d.monthValue}/${d.dayOfMonth} (${Format.dow(d)})"

    private fun dayName(d: LocalDate, today: LocalDate) = when (d.toEpochDay() - today.toEpochDay()) {
        0L -> "오늘"; 1L -> "내일"; 2L -> "모레"; -1L -> "어제"; else -> md(d)
    }

    fun time(now: LocalDateTime): String =
        "지금은 ${Pages.hm(now)}\n${now.year}년 ${now.monthValue}월 ${now.dayOfMonth}일 ${Format.dow(now.toLocalDate())}요일"

    /** w == null → 아직 날씨를 받지 못했다 */
    fun weather(day: LocalDate, today: LocalDate, w: WeatherNow?): String {
        if (w == null || (w.tempC == null && w.days.isEmpty())) return "날씨를 아직 받지 못했어요.\n위치 권한과 인터넷 연결을 확인해 주세요."
        val d = w.days.firstOrNull { it.date == day }
        if (day == today) {
            val lines = ArrayList<String>()
            val head = listOfNotNull(w.region, w.tempC?.let { "$it°" }, w.sky?.takeIf { it.isNotBlank() }).joinToString(" ")
            if (head.isNotBlank()) lines += "지금 $head"
            if (d != null && (d.tMax != null || d.tMin != null)) lines += "오늘 " + listOfNotNull(d.tMax?.let { "최고 $it°" }, d.tMin?.let { "최저 $it°" }).joinToString(" · ")
            w.rainDetail?.takeIf { it.isNotBlank() }?.let { lines += it }
            return lines.joinToString("\n").ifBlank { "날씨를 아직 받지 못했어요." }
        }
        if (day.isBefore(today)) return "지난 날의 날씨는 알 수 없어요."
        if (d == null) {
            val last = w.days.maxOfOrNull { it.date }
            return if (last != null && last.isAfter(today)) "${dayName(last, today)}(${md(last)})까지만 알 수 있어요." else "${dayName(day, today)} 날씨는 아직 알 수 없어요."
        }
        val name = dayName(day, today)
        val head = if (name == md(day)) md(day) else "$name ${md(day)}"
        val sky = WeatherForecast.skyName(d.code).ifBlank { null }
        val temps = listOfNotNull(d.tMax?.let { "최고 $it°" }, d.tMin?.let { "최저 $it°" }).joinToString(" · ")
        val lines = arrayListOf(head)
        listOfNotNull(sky, temps.ifBlank { null }).joinToString(" · ").takeIf { it.isNotBlank() }?.let { lines += it }
        d.pop?.let { lines += if (it > 0) "비·눈 올 확률 $it%" else "비 소식 없음" }
        return lines.joinToString("\n")
    }

    /** events = 날마다 일정. allowed = 캘린더를 읽을 수 있는지 */
    fun schedule(from: LocalDate, to: LocalDate, today: LocalDate, events: Map<LocalDate, List<CalEvent>>, allowed: Boolean): String {
        if (!allowed) return "캘린더 권한이 없어 일정을 볼 수 없어요.\n폰 앱에서 캘린더 권한을 허용해 주세요."
        val sorted = { l: List<CalEvent> -> l.sortedWith(compareBy<CalEvent> { !it.allDay }.thenBy { it.start }) }
        if (from == to) {
            val l = sorted(events[from].orEmpty())
            val name = dayName(from, today).let { if (it == md(from)) it else "$it ${md(from)}" }
            if (l.isEmpty()) return "${name}에는 일정이 없어요."
            return "$name 일정 ${l.size}개\n\n" + l.take(8).joinToString("\n") { Format.eventLine(it) } + (if (l.size > 8) "\n외 ${l.size - 8}개" else "")
        }
        val days = generateSequence(from) { it.plusDays(1) }.takeWhile { !it.isAfter(to) }.toList()
        val withEvents = days.filter { events[it].orEmpty().isNotEmpty() }
        val range = "${md(from)} ~ ${md(to)}"
        if (withEvents.isEmpty()) return "$range 일정이 없어요."
        val out = StringBuilder("$range 일정 ${withEvents.sumOf { events[it]!!.size }}개")
        var shown = 0
        for (d in withEvents) {
            if (shown >= 10) { out.append("\n…"); break }
            out.append("\n\n").append(dayName(d, today).let { if (it == md(d)) it else "$it ${md(d)}" })
            for (e in sorted(events[d]!!)) { if (shown >= 10) break; out.append('\n').append(Format.eventLine(e)); shown++ }
        }
        return out.toString()
    }

    fun todos(list: List<Todo>, today: LocalDate): String {
        val open = Format.sortTodos(list.filter { !it.done })
        if (open.isEmpty()) return "남은 할 일이 없어요."
        fun due(t: Todo) = t.due?.let { d -> when { d == today -> " (오늘)"; d.isBefore(today) -> " (지남 ${md(d)})"; else -> " (~${md(d)})" } } ?: ""
        return "할 일 ${open.size}개\n\n" + open.take(8).joinToString("\n") { Format.todoLine(it, today) + due(it) } + (if (open.size > 8) "\n외 ${open.size - 8}개" else "")
    }
}
