package com.cortana.nungil.hud

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.temporal.TemporalAdjusters

/**
 * 한국어 날짜·시각 말 풀기(안드로이드 의존 없음 → 단위 시험).
 * 폰 안 LLM은 말한 표현을 그대로 옮기기만 하고("내일 오후 3시", "다음 주 금요일 10시 반"), 날짜 계산은 여기서 한다.
 *  - resolve: 일정·할 일의 때(지난 때보다 앞으로 올 때를 고른다)
 *  - resolveEnd: 일정이 끝나는 때("5시", "2시간", "모레")
 *  - span: 물어본 날(들) — 날씨·일정 보기("내일", "이번 주", "주말")
 */
object KoTime {
    /** time == null → 날짜만(종일) */
    data class At(val date: LocalDate, val time: LocalTime?) {
        fun dateTime(): LocalDateTime = date.atTime(time ?: LocalTime.MIDNIGHT)
    }

    /** from..to(둘 다 포함) */
    data class Span(val from: LocalDate, val to: LocalDate)

    private enum class Period { DAWN, MORNING, AM, NOON, DAY, PM, EVENING, NIGHT }

    private class P {
        var dayOffset: Int? = null
        var today = false
        var weekShift: Int? = null
        var weekday: Int? = null
        var weekend = false
        var year: Int? = null
        var month: Int? = null
        var dom: Int? = null
        var monthShift: Int? = null
        var relDays: Int? = null
        var relMonths: Int? = null
        var relMinutes: Long? = null
        var hour: Int? = null
        var minute: Int? = null
        var period: Period? = null
        var midnight = false
        var noon = false
        val hasDate get() = dayOffset != null || weekday != null || weekend || dom != null || month != null || relDays != null || relMonths != null || weekShift != null || monthShift != null
        val hasTime get() = hour != null || period != null || midnight || noon
    }

    private val NATIVE_HOUR = mapOf(
        "열두" to 12, "열한" to 11, "열" to 10, "아홉" to 9, "여덟" to 8, "일곱" to 7, "여섯" to 6, "다섯" to 5,
        "네" to 4, "세" to 3, "두" to 2, "한" to 1,
    )
    private const val NATIVE_ALT = "열두|열한|아홉|여덟|일곱|여섯|다섯|열|네|세|두|한"
    private val SINO = mapOf('일' to 1, '이' to 2, '삼' to 3, '사' to 4, '오' to 5, '육' to 6, '칠' to 7, '팔' to 8, '구' to 9)
    private val DAYS_WORD = mapOf("하루" to 1, "이틀" to 2, "사흘" to 3, "나흘" to 4, "닷새" to 5, "엿새" to 6, "이레" to 7)
    private val WEEKDAY = mapOf('월' to 1, '화' to 2, '수' to 3, '목' to 4, '금' to 5, '토' to 6, '일' to 7)

    /** "37", "삼십칠", "십오", "다섯"(작은 수) → 숫자 */
    private fun num(s: String): Int? {
        s.toIntOrNull()?.let { return it }
        NATIVE_HOUR[s]?.let { return it }
        if (s.isEmpty() || s.any { it != '십' && it !in SINO }) return null
        val i = s.indexOf('십')
        if (i < 0) return if (s.length == 1) SINO[s[0]] else null
        val tens = if (i == 0) 1 else SINO[s[0]] ?: return null
        if (i > 1) return null
        val ones = if (i == s.length - 1) 0 else if (i + 2 == s.length) SINO[s[i + 1]] ?: return null else return null
        return tens * 10 + ones
    }

    private const val AFTER = "(?:뒤|후|있다가|이따가|지나서|뒤에|후에)"
    private val REL_HM = Regex("(\\d+|$NATIVE_ALT|반)시간(반)?(?:(\\d+|[일이삼사오육칠팔구십]+)분)?$AFTER")
    private val REL_M = Regex("(\\d+|[일이삼사오육칠팔구십]+)분$AFTER")
    private val REL_D = Regex("(\\d+)일$AFTER")
    private val REL_DW = Regex("(하루|이틀|사흘|나흘|닷새|엿새|이레)$AFTER")
    private val REL_W = Regex("(\\d+|한|두|세|네)주(?:일)?$AFTER")
    private val REL_WEEK1 = Regex("일주일$AFTER")
    private val REL_MON = Regex("(\\d+|한|두|세|네)(?:달|개월)$AFTER")
    private val YEAR = Regex("(\\d{4})년")
    private val MD = Regex("(\\d{1,2})월(\\d{1,2})일")
    private val SLASH = Regex("(?<![\\d:])(\\d{1,2})[/.](\\d{1,2})(?![\\d:])")
    private val DOM = Regex("(?<!\\d)(\\d{1,2})일(?!간|동안|\\d)")
    private val CLOCK = Regex("(?<!\\d)(\\d{1,2}):(\\d{2})(?!\\d)")
    private val HOUR = Regex("(?<!\\d)(\\d{1,2})시(?!간)(?:(\\d{1,2}|[일이삼사오육칠팔구십]+)분|(반))?")
    private val HOUR_NATIVE = Regex("($NATIVE_ALT)시(?!간)(?:(\\d{1,2}|[일이삼사오육칠팔구십]+)분|(반))?")
    private val WEEKEND = Regex("(다다음|이번|다음|담|지난|저번)?주말")
    private val WEEK = Regex("(다다음|이번|다음|담|지난|저번)주")
    private val WD = Regex("([월화수목금토일])요일")
    private val MONTH_SHIFT = Regex("(이번|다음|담|지난|저번)달")

    /** 띄어쓰기를 없앤다(음성인식은 띄어쓰기가 들쭉날쭉). 숫자와 숫자 사이는 붙지 않게 "|"로 둔다("12/25 10시") */
    private fun compact(s: String) = s.replace(Regex("(?<=\\d)\\s+(?=\\d)"), "|").replace(Regex("\\s+"), "")

    private fun scan(text: String): P {
        val p = P()
        var s = compact(text)
        fun cut(r: Regex, f: (MatchResult) -> Unit) {
            r.find(s)?.let { m -> f(m); s = s.removeRange(m.range).let { it.substring(0, m.range.first) + " " + it.substring(m.range.first) } }
        }
        // 지금부터 얼마 뒤
        cut(REL_HM) { m ->
            val h = if (m.groupValues[1] == "반") 0 else num(m.groupValues[1]) ?: 0
            val half = m.groupValues[1] == "반" || m.groupValues[2].isNotEmpty()
            val mm = m.groupValues[3].takeIf { it.isNotEmpty() }?.let { num(it) } ?: 0
            p.relMinutes = h * 60L + (if (half) 30 else 0) + mm
        }
        if (p.relMinutes == null) cut(REL_M) { m -> num(m.groupValues[1])?.let { p.relMinutes = it.toLong() } }
        cut(REL_D) { m -> p.relDays = m.groupValues[1].toInt() }
        cut(REL_DW) { m -> p.relDays = DAYS_WORD[m.groupValues[1]] }
        cut(REL_WEEK1) { p.relDays = 7 }
        cut(REL_W) { m -> num(m.groupValues[1])?.let { p.relDays = it * 7 } }
        cut(REL_MON) { m -> num(m.groupValues[1])?.let { p.relMonths = it } }
        // 이름 있는 날(긴 말부터)
        for ((w, d) in listOf("내일모레" to 2, "내일모래" to 2, "그글피" to 4, "글피" to 3, "모레" to 2, "모래" to 2, "내일" to 1,
            "오늘" to 0, "금일" to 0, "그저께" to -2, "그제" to -2, "어제" to -1)) {
            val i = s.indexOf(w)
            if (i >= 0) { p.dayOffset = d; if (d == 0) p.today = true; s = s.replaceFirst(w, " "); break }
        }
        cut(YEAR) { m -> p.year = m.groupValues[1].toInt() }
        cut(MD) { m -> p.month = m.groupValues[1].toInt(); p.dom = m.groupValues[2].toInt() }
        if (p.dom == null) cut(SLASH) { m ->
            val mo = m.groupValues[1].toInt(); val d = m.groupValues[2].toInt()
            if (mo in 1..12 && d in 1..31) { p.month = mo; p.dom = d }
        }
        cut(MONTH_SHIFT) { m -> p.monthShift = when (m.groupValues[1]) { "이번" -> 0; "다음", "담" -> 1; else -> -1 } }
        fun shift(w: String) = when (w) { "이번" -> 0; "다음", "담" -> 1; "다다음" -> 2; "" -> null; else -> -1 }
        cut(WEEKEND) { m -> p.weekend = true; p.weekShift = shift(m.groupValues[1]) }
        cut(WEEK) { m -> p.weekShift = shift(m.groupValues[1]) }
        cut(WD) { m -> p.weekday = WEEKDAY[m.groupValues[1][0]] }
        // 시각
        cut(CLOCK) { m -> p.hour = m.groupValues[1].toInt(); p.minute = m.groupValues[2].toInt() }
        if (p.hour == null) cut(HOUR) { m ->
            p.hour = m.groupValues[1].toInt()
            p.minute = if (m.groupValues[3].isNotEmpty()) 30 else m.groupValues[2].takeIf { it.isNotEmpty() }?.let { num(it) }
        }
        if (p.hour == null) cut(HOUR_NATIVE) { m ->
            p.hour = NATIVE_HOUR[m.groupValues[1]]
            p.minute = if (m.groupValues[3].isNotEmpty()) 30 else m.groupValues[2].takeIf { it.isNotEmpty() }?.let { num(it) }
        }
        if (p.dom == null) cut(DOM) { m -> m.groupValues[1].toInt().takeIf { it in 1..31 }?.let { p.dom = it } }
        // 때를 이르는 말(시각 앞뒤 어디든)
        when {
            s.contains("자정") || s.contains("한밤중") -> p.midnight = true
            s.contains("정오") -> p.noon = true
        }
        p.period = when {
            s.contains("새벽") -> Period.DAWN
            s.contains("아침") -> Period.MORNING
            s.contains("오전") -> Period.AM
            s.contains("점심") -> Period.NOON
            s.contains("오후") -> Period.PM
            s.contains("저녁") -> Period.EVENING
            s.contains("밤") -> Period.NIGHT
            s.contains("낮") -> Period.DAY
            else -> null
        }
        return p
    }

    /** 시각이 없을 때 때를 이르는 말만으로 정하는 시각 */
    private fun periodDefault(pd: Period) = when (pd) {
        Period.DAWN -> 6; Period.MORNING -> 8; Period.AM -> 10; Period.NOON -> 12; Period.DAY -> 13
        Period.PM -> 14; Period.EVENING -> 19; Period.NIGHT -> 21
    }

    /** 말한 시(1~12 또는 0~23)를 24시간제로. 결과가 24 이상이면 다음 날(밤 12시) */
    private fun hour24(h: Int, pd: Period?): Int = when {
        h >= 13 || h == 0 -> h
        pd == null -> if (h in 1..6) h + 12 else h
        pd == Period.DAWN -> if (h == 12) 0 else h
        pd == Period.MORNING || pd == Period.AM -> if (h == 12) 0 else h
        pd == Period.NOON || pd == Period.DAY -> if (h in 1..6) h + 12 else h
        pd == Period.PM || pd == Period.EVENING -> if (h == 12) 12 else h + 12
        pd == Period.NIGHT -> when (h) { 12 -> 24; in 1..4 -> 24 + h; else -> h + 12 }
        else -> h
    }

    /** 날짜를 정한다. 말한 날짜가 없으면 null */
    private fun baseDate(p: P, today: LocalDate, future: Boolean): LocalDate? {
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        if (p.dom != null) {
            val month0 = today.plusMonths((p.monthShift ?: 0).toLong())
            val y = p.year ?: month0.year
            val mo = p.month ?: month0.monthValue
            var d = runCatching { LocalDate.of(y, mo, 1).let { it.withDayOfMonth(minOf(p.dom!!, it.lengthOfMonth())) } }.getOrNull() ?: return null
            if (future && d.isBefore(today) && p.year == null) {
                d = if (p.month != null) d.plusYears(1) else if (p.monthShift == null) d.plusMonths(1).let { n -> n.withDayOfMonth(minOf(p.dom!!, n.lengthOfMonth())) } else d
            }
            return d
        }
        if (p.weekday != null) {
            val wd = p.weekday!!
            if (p.weekShift != null) return monday.plusWeeks(p.weekShift!!.toLong()).plusDays((wd - 1).toLong())
            val ahead = ((wd - today.dayOfWeek.value) + 7) % 7
            return today.plusDays(ahead.toLong())
        }
        if (p.weekend) {
            val sat = monday.plusWeeks((p.weekShift ?: 0).toLong()).plusDays(5)
            return if (p.weekShift == null && sat.isBefore(today)) sat.plusWeeks(1) else sat
        }
        p.dayOffset?.let { return today.plusDays(it.toLong()) }
        p.relDays?.let { return today.plusDays(it.toLong()) }
        p.relMonths?.let { return today.plusMonths(it.toLong()) }
        p.weekShift?.let { return if (it == 0) today else monday.plusWeeks(it.toLong()) }
        p.monthShift?.let { return if (it == 0) today else today.plusMonths(it.toLong()).withDayOfMonth(1) }
        if (p.month != null) return null
        return null
    }

    /**
     * 일정·할 일의 때. future = 말하지 않은 부분은 앞으로 올 때로 고른다(지난 시각이면 다음 날, 지난 요일이면 다음 주).
     * 날짜도 시각도 못 읽으면 null
     */
    fun resolve(text: String, now: LocalDateTime, future: Boolean = true): At? {
        val p = scan(text)
        val today = now.toLocalDate()
        p.relMinutes?.let { m ->
            if (!p.hasDate && p.hour == null) {
                val t = now.plusMinutes(m).withSecond(0).withNano(0)
                return At(t.toLocalDate(), t.toLocalTime())
            }
        }
        var date = baseDate(p, today, future)
        if (date == null && !p.hasTime) return null
        // 시각(24 이상 = 다음 날)
        var h: Int? = null
        var min = 0
        when {
            p.hour != null -> { h = p.hour; min = (p.minute ?: 0).coerceIn(0, 59) }
            p.midnight -> h = 24
            p.noon -> h = 12
            p.period != null -> h = periodDefault(p.period!!)
        }
        if (h == null) return At(date!!, null)
        var hh = if (p.hour != null) hour24(h, p.period) else h
        if (p.hour != null && p.hour == 12 && p.midnight) hh = 24
        // 오전·오후를 말하지 않은 7~11시: 오늘이고 오전이 이미 지났으면 오후
        val day0 = date ?: today
        if (future && p.period == null && p.hour != null && p.hour in 7..11 && day0 == today) {
            val am = today.atTime(hh, min)
            if (!am.isAfter(now) && today.atTime(hh + 12, min).isAfter(now)) hh += 12
        }
        var d = day0.plusDays((hh / 24).toLong())
        var t = LocalTime.of(hh % 24, min)
        if (future && !d.atTime(t).isAfter(now)) {
            when {
                // 날짜를 말하지 않았다: 지난 시각이면 내일
                date == null -> d = d.plusDays(1)
                // 요일만 말했는데 오늘이고 시각이 지났다: 다음 주
                p.weekday != null && p.weekShift == null && day0 == today -> d = d.plusWeeks(1)
            }
        }
        if (date == null) date = d
        return At(d, t)
    }

    private val DURATION = Regex("(\\d+|$NATIVE_ALT|반)시간(반)?(?:(\\d+|[일이삼사오육칠팔구십]+)분)?(?:동안|짜리)?$|^(\\d+|[일이삼사오육칠팔구십]+)분(?:동안|짜리)?$")

    /** 일정이 끝나는 때. start 기준으로 "5시"(같은 날 그 뒤), "2시간"(길이), "모레"(날짜만). 못 읽으면 null */
    fun resolveEnd(text: String, start: At, now: LocalDateTime): At? {
        val c = compact(text).removeSuffix("까지")
        if (c.isEmpty()) return null
        DURATION.find(c)?.let { m ->
            val mins = if (m.groupValues[4].isNotEmpty()) num(m.groupValues[4])?.toLong() ?: return null
            else (if (m.groupValues[1] == "반") 0 else num(m.groupValues[1]) ?: return null) * 60L + (if (m.groupValues[1] == "반" || m.groupValues[2].isNotEmpty()) 30 else 0) + (m.groupValues[3].takeIf { it.isNotEmpty() }?.let { num(it) } ?: 0)
            if (start.time == null || mins <= 0) return null
            val e = start.dateTime().plusMinutes(mins)
            return At(e.toLocalDate(), e.toLocalTime())
        }
        val p = scan(c)
        var date = baseDate(p, now.toLocalDate(), true) ?: start.date
        if (date.isBefore(start.date) && p.weekday != null && p.weekShift == null) date = date.plusWeeks(1)
        if (date.isBefore(start.date)) return null
        if (p.hour == null && !p.midnight && !p.noon && p.period == null) return if (p.hasDate) At(date, null) else null
        var h = when {
            p.hour != null -> hour24(p.hour!!, p.period)
            p.midnight -> 24
            p.noon -> 12
            else -> periodDefault(p.period!!)
        }
        val min = (p.minute ?: 0).coerceIn(0, 59)
        val st = start.time ?: return At(date, null)
        // 오전·오후를 말하지 않았으면 시작보다 뒤가 되게: 10시 시작 · "2시" 끝 → 14시
        if (p.period == null && !p.hasDate && p.hour != null && p.hour!! in 1..11 && date == start.date && !LocalTime.of(h % 24, min).isAfter(st) && h < 12) h += 12
        var e = date.plusDays((h / 24).toLong()).atTime(h % 24, min)
        if (!p.hasDate && !e.isAfter(start.dateTime())) e = e.plusDays(1)
        return At(e.toLocalDate(), e.toLocalTime())
    }

    /** 물어본 날(들): "오늘"·"내일"·"금요일"·"이번 주"·"주말"·"12월 24일". 날을 말하지 않았으면 null */
    fun span(text: String, today: LocalDate): Span? {
        val p = scan(text)
        val monday = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        if (p.weekShift != null && p.weekday == null && !p.weekend) {
            return if (p.weekShift == 0) Span(today, monday.plusDays(6))
            else monday.plusWeeks(p.weekShift!!.toLong()).let { Span(it, it.plusDays(6)) }
        }
        if (p.weekend) {
            var sat = monday.plusWeeks((p.weekShift ?: 0).toLong()).plusDays(5)
            if (p.weekShift == null && today.dayOfWeek == DayOfWeek.SUNDAY) return Span(today, today)
            if (sat.isBefore(today)) sat = sat.plusWeeks(1)
            return Span(maxOf(sat, today), sat.plusDays(1))
        }
        if (!p.hasDate) return null
        var d = baseDate(p, today, false) ?: return null
        // "1월 5일"을 12월에 물으면 지난 1월이 아니라 다가오는 1월
        if (p.month != null && p.year == null && d.isBefore(today.minusDays(60))) d = d.plusYears(1)
        return Span(d, d)
    }
}
