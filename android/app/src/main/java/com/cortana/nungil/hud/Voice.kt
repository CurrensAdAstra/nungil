package com.cortana.nungil.hud

import java.time.LocalDate
import java.time.LocalDateTime

/**
 * "헤이 이븐" 비서의 글 다루기(안드로이드 의존 없음 → 단위 시험).
 *  - instructions: ChatGPT에 줄 지시문(지금 시각, 시킬 수 있는 일, 답 형식)
 *  - parse: ChatGPT의 답(JSON 하나) → 할 일(Action). JSON이 아니면 그 글을 그대로 답으로 본다
 *  - screen: 안경 화면에 보일 줄
 */
object Voice {
    sealed class Action {
        /** 그냥 대답 */
        data class Answer(val text: String) : Action()
        data class AddTodo(val title: String, val due: LocalDate?) : Action()
        /** end = 끝나는 때(없으면 한 시간짜리). 종일 일정이면 start·end의 날짜만 쓴다(end = 마지막 날) */
        data class AddEvent(val title: String, val start: LocalDateTime, val end: LocalDateTime?, val allDay: Boolean, val place: String) : Action()
        /** place = 찾을 장소 이름, mode = car / walk / bike */
        data class Navigate(val place: String, val mode: String = "car") : Action()
        /** 받은 메시지에 답장. to = 보낸 사람 이름(말하지 않았으면 빈 글), text = 보낼 글. 보내기 전에 안경에서 확인을 받는다 */
        data class Reply(val to: String, val text: String) : Action()
    }

    private val WEEKDAY = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")

    /** history = 바로 앞에 주고받은 말(묻고 → 답한 것). "그럼 내일은?" 같은 이어 묻기에 쓴다 */
    fun instructions(now: LocalDateTime, zone: String, history: List<Pair<String, String>> = emptyList()): String = buildString {
        append("You are the voice assistant of Nungil, an app for smart glasses with a small text display. ")
        append("The user's words come from speech recognition (mostly Korean) and may contain recognition errors; read them charitably.\n")
        append("Now: %04d-%02d-%02d (%s) %02d:%02d, time zone %s.\n\n".format(
            now.year, now.monthValue, now.dayOfMonth, WEEKDAY[now.dayOfWeek.value - 1], now.hour, now.minute, zone))
        append("Reply with exactly one JSON object and nothing else. Pick one of these:\n")
        append("{\"action\":\"todo\",\"title\":\"...\",\"due\":\"YYYY-MM-DD\"}\n")
        append("  when the user wants to add a to-do, task or reminder item. \"due\" is \"\" when no date was said.\n")
        append("{\"action\":\"event\",\"title\":\"...\",\"start\":\"YYYY-MM-DDTHH:MM\",\"end\":\"YYYY-MM-DDTHH:MM\",\"allDay\":false,\"place\":\"...\"}\n")
        append("  when the user wants to add a calendar event, schedule or appointment. \"end\" is \"\" when no end was said; \"place\" is \"\" when none was said. ")
        append("For an all-day event set \"allDay\" to true and give \"start\" as YYYY-MM-DD.\n")
        append("{\"action\":\"navigate\",\"place\":\"...\",\"mode\":\"car\"}\n")
        append("  when the user wants directions, route guidance, or to set a destination. \"place\" is the place name to search for, as the user said it. ")
        append("\"mode\" is \"walk\" if walking (걸어서/도보), \"bike\" if cycling (자전거), else \"car\".\n")
        append("{\"action\":\"reply\",\"to\":\"...\",\"text\":\"...\"}\n")
        append("  when the user wants to reply to a message they received (답장해 줘, ~라고 보내 줘). \"to\" is the sender's name if the user said one, else \"\". ")
        append("\"text\" is the message to send, written the way the user would type it to that person (not a description of it). The app asks the user to confirm before sending.\n")
        append("{\"action\":\"answer\",\"text\":\"...\"}\n")
        append("  for everything else: answer the question or request.\n\n")
        append("Rules:\n")
        append("- Resolve relative dates and times (내일, 모레, 다음 주 월요일, 오후 3시, 30분 뒤) against Now.\n")
        append("- If an hour could be a.m. or p.m., choose what a person most likely means (appointments are usually between 07:00 and 22:00) and never choose a time that is already past today unless the user said so.\n")
        append("- Titles are short, in the user's language, without the command words (for example without 추가해 줘).\n")
        append("- If a command lacks something essential (for example an event without a date), use \"answer\" to ask for it in one short sentence instead of guessing.\n")
        append("- \"answer\" text: in the user's language, plain text without markdown, lists or emoji, at most three short sentences. It is read on a tiny display.\n")
        if (history.isNotEmpty()) {
            append("\nEarlier in this conversation (oldest first):\n")
            for ((q, a) in history) append("User: ").append(oneLine(q, 200)).append("\nAssistant: ").append(oneLine(a, 300)).append('\n')
        }
    }

    private fun oneLine(s: String, max: Int) = s.replace('\n', ' ').trim().let { if (it.length > max) it.take(max) + "…" else it }

    /** ChatGPT의 답을 할 일로. 형식이 어긋나도 죽지 않고, 읽을 수 있는 만큼 읽는다 */
    @Suppress("UNCHECKED_CAST")
    fun parse(reply: String): Action {
        val text = reply.trim()
        val a = text.indexOf('{'); val b = text.lastIndexOf('}')
        val obj = if (a >= 0 && b > a) runCatching { Json.parse(text.substring(a, b + 1)) as? Map<String, Any?> }.getOrNull() else null
        if (obj == null) return Action.Answer(plain(text).ifBlank { "답을 받지 못했어요." })
        fun s(k: String) = (obj[k] as? String)?.trim() ?: ""
        return when (s("action").lowercase()) {
            "todo" -> {
                val title = s("title")
                if (title.isBlank()) Action.Answer("할 일의 제목을 알아듣지 못했어요. 다시 말해 주세요.") else Action.AddTodo(title, date(s("due")))
            }
            "event" -> {
                val title = s("title")
                val startText = s("start").replace(' ', 'T')
                val dayOnly = startText.length == 10
                val start = dateTime(startText)
                val allDay = obj["allDay"] == true || dayOnly
                when {
                    title.isBlank() -> Action.Answer("일정의 제목을 알아듣지 못했어요. 다시 말해 주세요.")
                    start == null -> Action.Answer("일정의 날짜를 알아듣지 못했어요. 날짜와 함께 다시 말해 주세요.")
                    else -> {
                        val end = dateTime(s("end").replace(' ', 'T'))?.takeIf { if (allDay) it.toLocalDate().isAfter(start.toLocalDate()) else it.isAfter(start) }
                        Action.AddEvent(title, if (allDay) start.toLocalDate().atStartOfDay() else start, end, allDay, s("place"))
                    }
                }
            }
            "reply" -> {
                val msg = s("text")
                if (msg.isBlank()) Action.Answer("보낼 말을 알아듣지 못했어요. 다시 말해 주세요.") else Action.Reply(s("to"), msg)
            }
            "navigate" -> {
                val place = s("place")
                val mode = s("mode").lowercase().let { if (it in setOf("walk", "bike")) it else "car" }
                if (place.isBlank()) Action.Answer("어디로 갈지 알아듣지 못했어요. 장소 이름을 다시 말해 주세요.") else Action.Navigate(place, mode)
            }
            else -> Action.Answer(plain(s("text")).ifBlank { "답을 받지 못했어요." })
        }
    }

    private fun date(s: String): LocalDate? = runCatching { LocalDate.parse(s.take(10)) }.getOrNull()
    /** "2026-12-11T15:00"(초·시간대가 붙어 있어도 앞부분만), 날짜만 오면 그날 0시 */
    private fun dateTime(s: String): LocalDateTime? = when {
        s.length >= 16 -> runCatching { LocalDateTime.parse(s.take(16)) }.getOrNull()
        s.length == 10 -> date(s)?.atStartOfDay()
        else -> null
    }

    /** 안경 글꼴로 못 그리는 꾸밈(마크다운 기호, 코드 울타리)을 걷어 낸다 */
    private fun plain(s: String) = s.replace("```json", "").replace("```", "").replace("**", "").trim()

    /** 받아쓴 말 앞에 붙은 부르는 말("헤이 이븐")을 뗀다. 음성인식이 한 낱말로 받아쓴 "헤이븐"도 */
    private val WAKE = Regex("""^\s*(?:(?:헤이|해이|hey)[\s,.!、。]*(?:이븐|이번|이분|이본|even|evan)|헤이븐|해이븐|heaven)[\s,.!?、。！？]*""", RegexOption.IGNORE_CASE)
    fun stripWake(text: String): String = text.replace(WAKE, "").trim()

    /** 부르고 나서 하는 군말. 이것만 들리면 묻지 않고 계속 듣는다 */
    private val FILLERS = setOf(
        "응", "웅", "엉", "으응", "응응", "어", "어어", "음", "음음", "으음", "흠", "네", "예", "넵", "그래", "그래요",
        "아", "저기", "저기요", "잠깐", "잠깐만", "있잖아", "오케이", "ok", "okay", "yes", "yeah", "um", "uh", "hmm",
        // 일본어·중국어로 들을 때의 군말(한국어로 들을 때는 koFix가 먼저 "응"·"네"로 바꾼다)
        "うん", "う", "ん", "ええ", "はい", "あの", "えっと", "嗯", "嗯嗯", "啊", "呃", "哦", "恩",
    )
    /** "네 시", "네 개"의 "네"는 군말이 아니다 */
    private val COUNTER = Regex("^(?:시|개|명|번|살|분|달|주|시간|군데|가지|장|병|잔)")
    private val WORD = Regex("""^([^\s,.!?…~。、！？]+)[\s,.!?…~。、！？]*""")

    /** 앞에 붙은 군말을 뗀다("응 내일 날씨 어때" → "내일 날씨 어때"). 군말뿐이면 빈 글 */
    fun stripFiller(text: String): String {
        var rest = text.trim()
        while (rest.isNotEmpty()) {
            val m = WORD.find(rest) ?: return rest
            val w = m.groupValues[1].lowercase()
            if (w !in FILLERS) return rest
            val after = rest.substring(m.range.last + 1).trim()
            if (w == "네" && COUNTER.containsMatchIn(after)) return rest
            rest = after
        }
        return rest
    }

    /** "응", "어 음" 같은 군말뿐인지 */
    fun isFiller(text: String) = text.isNotBlank() && stripFiller(text).isEmpty()

    /**
     * 알아들은 말이 있는지. 음성인식이 잡음이나 "응" 같은 짧은 소리를 "."·"う。"처럼 받아쓴 것은 말이 아니다.
     * lang이 한국어면 한글·영문·숫자가 하나라도 있어야 말로 본다(다국어 모델이 짧은 소리를 일본어·중국어 글자로 받아쓴다)
     */
    fun hasWords(text: String, lang: String = ""): Boolean =
        if (lang.startsWith("ko", ignoreCase = true)) text.any { it in '가'..'힣' || it in 'ㄱ'..'ㆎ' || it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' }
        else text.any { it.isLetterOrDigit() }

    /**
     * 한국어로 들을 때, 다국어 음성인식(SenseVoice·Whisper)이 짧은 소리를 일본어·중국어 글자로 받아쓴 것을 한국어로 되돌린다.
     * "う。"·"うん"·"嗯" → "응", "はい" → "네". 그 밖의 일본어·중국어 글자는 그대로 둔다(말이 아니면 hasWords가 거른다)
     */
    private val KO_SOUND = mapOf(
        "う" to "응", "うん" to "응", "ん" to "응", "うんうん" to "응응", "嗯" to "응", "嗯嗯" to "응응", "恩" to "응",
        "はい" to "네", "ええ" to "네", "ね" to "네", "あ" to "아", "あー" to "아", "啊" to "아", "え" to "어", "えー" to "어", "呃" to "어",
        "お" to "오", "哦" to "오", "うーん" to "음",
    )
    private val CJK_RUN = Regex("[\\u3040-\\u30ff\\u4e00-\\u9fff]+")
    fun koFix(text: String, lang: String): String {
        if (!lang.startsWith("ko", ignoreCase = true)) return text
        val t = text.replace('。', '.').replace('、', ',').replace('！', '!').replace('？', '?')
        return CJK_RUN.replace(t) { m -> KO_SOUND[m.value] ?: m.value }
    }

    // ───── 한 일을 알리는 글 ─────
    private fun day(d: LocalDate) = "${d.monthValue}/${d.dayOfMonth} (${Format.dow(d)})"

    fun todoDone(a: Action.AddTodo): String = "할 일에 추가했어요\n\n□ ${a.title}" + (a.due?.let { "\n마감 ${day(it)}" } ?: "")

    /** "12/11 (금) 15:00 ~ 16:00", 종일이면 "12/11 (금) 종일" */
    fun eventWhen(a: Action.AddEvent): String {
        val d0 = a.start.toLocalDate()
        if (a.allDay) return day(d0) + (a.end?.toLocalDate()?.takeIf { it.isAfter(d0) }?.let { " ~ ${day(it)}" } ?: " 종일")
        val end = a.end ?: a.start.plusHours(1)
        return "${day(d0)} ${Pages.hm(a.start)} ~ " + (if (end.toLocalDate() == d0) "" else day(end.toLocalDate()) + " ") + Pages.hm(end)
    }

    fun eventDone(a: Action.AddEvent, calendar: String): String =
        "일정을 추가했어요\n\n${eventWhen(a)}\n${a.title}" + (if (a.place.isNotBlank()) "\n장소 ${a.place}" else "") + (if (calendar.isNotBlank()) "\n캘린더 $calendar" else "")

    /** 답을 읽을 시간: 12초 + 글자 수만큼(가장 길게 90초). 그 뒤에 화면을 닫는다 */
    fun readingMs(text: String): Long = (12_000L + text.length * 90L).coerceIn(12_000L, 90_000L)

    // ───── 안경 화면 ─────
    enum class Phase { LISTENING, THINKING, ANSWER, CHOOSE, CONFIRM }

    /** status = 지금 하는 일 한 줄(부르면 빈 줄, 답장이면 누구에게, "생각하는 중"…), page = 답을 넘겨 보는 쪽, choices = 길안내 후보 */
    data class View(val phase: Phase, val status: String, val heard: String, val answer: String, val page: Int = 0,
                    val choices: List<String> = emptyList(), val cursor: Int = 0)
    data class Screen(val title: String, val pos: String, val lines: List<String>, val footer: String, val pages: Int = 1)

    /** rows = 본문 줄 수(바닥 안내 줄 빼고), widthPx = 한 줄 폭 */
    fun screen(v: View, rows: Int, widthPx: Int): Screen {
        // 안경 글꼴에 없는 글자를 먼저 바꾸거나 지운 다음에 줄을 나눈다(나눈 뒤에 바꾸면 폭이 달라진다)
        val heard = G2Font.sanitize(v.heard.replace('\n', ' ')).trim()
        val answer = G2Font.sanitize(v.answer)
        fun quote(max: Int): List<String> {
            if (heard.isBlank()) return emptyList()
            val l = Layout.wrap("\"$heard\"", widthPx)
            return if (l.size <= max) l else l.take(max - 1) + Layout.truncate(l[max - 1] + "…", widthPx)
        }
        return when (v.phase) {
            Phase.LISTENING -> {
                // 부르면 따로 띄우는 말이 없다(제목 줄의 "듣는 중"). 답장이면 누구에게 보낼 말인지, 탈이 나면 그 까닭
                val head = if (v.status.isBlank()) emptyList() else listOf(v.status, "")
                val said = if (heard.isBlank()) emptyList() else Layout.wrap(heard, widthPx).takeLast(rows - head.size)
                Screen("헤이 이븐", "듣는 중", head + said,
                    if (heard.isBlank()) "왼쪽 탭: 취소" else "오른쪽 탭: 바로 보내기 · 왼쪽 탭: 취소")
            }
            Phase.THINKING -> Screen("헤이 이븐", "", quote(3) + listOf("", v.status), "왼쪽 탭: 취소")
            Phase.ANSWER -> {
                val all = quote(2).let { if (it.isEmpty()) it else it + "" } + answer.split('\n').flatMap { if (it.isBlank()) listOf("") else Layout.wrap(it, widthPx) }
                val pages = maxOf(1, (all.size + rows - 1) / rows)
                val p = v.page.coerceIn(0, pages - 1)
                Screen("헤이 이븐", if (pages > 1) "${p + 1}/$pages" else "", all.drop(p * rows).take(rows),
                    (if (pages > 1) "스와이프: 넘기기 · " else "") + "오른쪽 탭: 다시 말하기 · 왼쪽 탭: 닫기", pages)
            }
            // 확인: status = 무엇을 하려는지, heard = 보낼 글. 오른쪽 탭을 해야만 한다
            Phase.CONFIRM -> {
                val body = Layout.wrap("\"$heard\"", widthPx)
                Screen("보낼까요?", "", listOf(Layout.truncate(G2Font.sanitize(v.status), widthPx), "") + (if (body.size <= rows - 2) body else body.take(rows - 3) + Layout.truncate(body[rows - 3] + "…", widthPx)),
                    "오른쪽 탭: 보내기 · 스와이프: 다시 · 왼쪽 탭: 취소")
            }
            Phase.CHOOSE -> Screen("어디로 갈까요?", if (v.choices.isEmpty()) "" else "${v.cursor + 1}/${v.choices.size}",
                Pages.menuLines(v.choices, v.cursor, rows, widthPx), "오른쪽 탭: 안내 시작 · 왼쪽 탭: 취소")
        }
    }
}
