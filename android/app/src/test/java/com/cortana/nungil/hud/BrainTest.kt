package com.cortana.nungil.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 폰 안 LLM 길: 날짜 말 풀기(KoTime), 폰 정보로 바로 답하기(LocalAnswer), LLM 답 풀기(Brain) */
class BrainTest {
    // 2026-12-10 목요일 14:00 (이번 주 월요일 12/7, 토요일 12/12, 다음 주 월요일 12/14)
    private val now = LocalDateTime.of(2026, 12, 10, 14, 0)
    private val today = now.toLocalDate()
    private fun d(m: Int, day: Int, y: Int = 2026) = LocalDate.of(y, m, day)
    private fun at(m: Int, day: Int, h: Int? = null, min: Int = 0, y: Int = 2026) = KoTime.At(d(m, day, y), h?.let { LocalTime.of(it, min) })
    private fun r(s: String, future: Boolean = true) = KoTime.resolve(s, now, future)

    @Test fun resolvesKoreanDatesAndTimes() {
        assertEquals(at(12, 11, 15), r("내일 오후 3시"))
        assertEquals(at(12, 12), r("모레"))
        assertEquals(at(12, 12, 14), r("내일모레 오후 2시"))
        assertEquals(at(12, 14, 10), r("다음 주 월요일 10시"))
        assertEquals(at(12, 22), r("다다음 주 화요일"))
        assertEquals(at(12, 11, 16), r("이번 주 금요일 오후 4시"))
        assertEquals(at(12, 11, 19), r("금요일 저녁 7시"))
        assertEquals(at(12, 10, 15), r("목요일 3시"))              // 오늘이 목요일, 아직 안 지남
        assertEquals(at(12, 17, 13), r("목요일 1시"))              // 오늘 13시는 지남 → 다음 주
        assertEquals(at(12, 10, 15), r("3시"))
        assertEquals(at(12, 11, 13), r("1시"))                     // 13시는 지남 → 내일
        assertEquals(at(12, 10, 21), r("9시"))                     // 오전 9시는 지났고 밤 9시는 남음
        assertEquals(at(12, 11, 9), r("오전 9시"))
        assertEquals(at(12, 10, 15, 30), r("오후 3시 반"))
        assertEquals(at(12, 10, 15), r("세 시"))
        assertEquals(at(12, 10, 17, 15), r("다섯 시 십오 분"))
        assertEquals(at(12, 11, 12), r("열두 시"))
        assertEquals(at(12, 10, 14, 30), r("14:30"))
        assertEquals(at(12, 25, 10), r("12/25 10시"))
        assertEquals(at(12, 10, 21), r("오늘 밤 9시"))
        assertEquals(at(12, 11, 0), r("밤 12시"))
        assertEquals(at(12, 11, 0), r("자정"))
        assertEquals(at(12, 11, 12), r("정오"))
        assertEquals(at(12, 11, 8), r("내일 아침"))
        assertEquals(at(12, 10, 19), r("저녁"))
        assertEquals(at(12, 11, 2), r("새벽 2시"))
    }

    @Test fun resolvesRelativeAndCalendarDates() {
        assertEquals(at(12, 10, 14, 30), r("30분 뒤"))
        assertEquals(at(12, 10, 15, 30), r("한 시간 반 뒤"))
        assertEquals(at(12, 10, 16), r("2시간 후"))
        assertEquals(at(12, 13), r("사흘 뒤"))
        assertEquals(at(12, 17), r("일주일 후"))
        assertEquals(at(1, 10, y = 2027), r("한 달 뒤"))
        assertEquals(at(12, 24), r("12월 24일"))
        assertEquals(at(12, 24, 14, 30), r("24일 오후 2시 30분"))
        assertEquals(at(1, 3, y = 2027), r("3일"))                 // 이번 달 3일은 지남 → 다음 달
        assertEquals(at(1, 5, y = 2027), r("1월 5일"))
        assertEquals(at(1, 3, y = 2027), r("다음 달 3일"))
        assertEquals(at(12, 12), r("주말"))
        assertEquals(at(12, 19), r("다음 주말"))
        assertEquals(at(12, 9), r("어제", future = false))
        assertEquals(null, r(""))
        assertEquals(null, r("회의"))
    }

    @Test fun resolvesEventEnd() {
        val s10 = at(12, 14, 10)
        assertEquals(at(12, 14, 12), KoTime.resolveEnd("12시", s10, now))
        assertEquals(at(12, 14, 14), KoTime.resolveEnd("2시", s10, now))
        assertEquals(at(12, 14, 17), KoTime.resolveEnd("오후 5시", s10, now))
        assertEquals(at(12, 14, 12), KoTime.resolveEnd("2시간", s10, now))
        assertEquals(at(12, 14, 11, 30), KoTime.resolveEnd("1시간 반", s10, now))
        assertEquals(at(12, 14, 22), KoTime.resolveEnd("10시", at(12, 14, 20), now))
        assertEquals(at(12, 12), KoTime.resolveEnd("모레", at(12, 11), now))
        assertEquals(null, KoTime.resolveEnd("", s10, now))
    }

    @Test fun spansForQuestions() {
        fun sp(s: String) = KoTime.span(s, today)
        assertEquals(KoTime.Span(d(12, 11), d(12, 11)), sp("내일"))
        assertEquals(KoTime.Span(d(12, 10), d(12, 13)), sp("이번 주"))
        assertEquals(KoTime.Span(d(12, 14), d(12, 20)), sp("다음 주"))
        assertEquals(KoTime.Span(d(12, 12), d(12, 13)), sp("주말"))
        assertEquals(KoTime.Span(d(12, 11), d(12, 11)), sp("금요일"))
        assertEquals(KoTime.Span(d(12, 9), d(12, 9)), sp("어제"))
        assertEquals(KoTime.Span(d(12, 24), d(12, 24)), sp("12월 24일"))
        assertEquals(KoTime.Span(d(1, 5, 2027), d(1, 5, 2027)), sp("1월 5일"))
        assertEquals(null, sp(""))
        assertEquals(null, sp("날씨 어때"))
    }

    @Test fun routesPhoneQuestionsWithoutAModel() {
        fun ro(s: String) = LocalAnswer.route(s, now)
        assertEquals(LocalAnswer.Ask.Weather(d(12, 10)), ro("오늘 날씨 어때"))
        assertEquals(LocalAnswer.Ask.Weather(d(12, 11)), ro("내일 비 와?"))
        assertEquals(LocalAnswer.Ask.Weather(d(12, 10)), ro("우산 챙겨야 돼?"))
        assertEquals(LocalAnswer.Ask.Schedule(d(12, 10), d(12, 10)), ro("오늘 일정 뭐 있어"))
        assertEquals(LocalAnswer.Ask.Schedule(d(12, 10), d(12, 13)), ro("이번 주 일정 알려 줘"))
        assertEquals(LocalAnswer.Ask.Schedule(d(12, 11), d(12, 11)), ro("내일 몇 시에 회의 있어?"))
        assertEquals(LocalAnswer.Ask.Todos, ro("할 일 뭐 남았지"))
        assertEquals(LocalAnswer.Ask.Time, ro("지금 몇 시야"))
        assertEquals(LocalAnswer.Ask.Time, ro("오늘 며칠이야"))
        // 시키는 말·그 밖의 질문은 모델로
        assertEquals(null, ro("내일 3시에 회의 일정 넣어 줘"))
        assertEquals(null, ro("우유 사기 할 일에 추가해 줘"))
        assertEquals(null, ro("서울역으로 안내해 줘"))
        assertEquals(null, ro("비 오는 날 듣기 좋은 노래 틀어 줘"))
        assertEquals(null, ro("세종대왕은 어떤 사람이야"))
    }

    @Test fun answersFromPhoneData() {
        Pages.hour24 = true
        assertEquals("지금은 14:00\n2026년 12월 10일 목요일", LocalAnswer.time(now))

        val w = LocalAnswer.WeatherNow("광진구", 3, "맑음", "15시부터 비 예보 (70%)", listOf(
            LocalAnswer.Day(d(12, 10), 0, 7, -2, 10), LocalAnswer.Day(d(12, 11), 3, 6, -1, 30), LocalAnswer.Day(d(12, 12), 61, 5, 1, 80)))
        assertEquals("지금 광진구 3° 맑음\n오늘 최고 7° · 최저 -2°\n15시부터 비 예보 (70%)", LocalAnswer.weather(d(12, 10), today, w))
        assertEquals("내일 12/11 (금)\n흐림 · 최고 6° · 최저 -1°\n비·눈 올 확률 30%", LocalAnswer.weather(d(12, 11), today, w))
        assertEquals("모레 12/12 (토)\n비 · 최고 5° · 최저 1°\n비·눈 올 확률 80%", LocalAnswer.weather(d(12, 12), today, w))
        assertEquals("모레(12/12 (토))까지만 알 수 있어요.", LocalAnswer.weather(d(12, 13), today, w))
        assertEquals("지난 날의 날씨는 알 수 없어요.", LocalAnswer.weather(d(12, 9), today, w))
        assertTrue(LocalAnswer.weather(today, today, null).startsWith("날씨를 아직 받지 못했어요."))

        val ev = mapOf(
            d(12, 11) to listOf(CalEvent("팀 회의", LocalDateTime.of(2026, 12, 11, 10, 0), false), CalEvent("휴가", d(12, 11).atStartOfDay(), true)),
            d(12, 12) to listOf(CalEvent("점심", LocalDateTime.of(2026, 12, 12, 11, 0), false)),
        )
        assertEquals("내일 12/11 (금) 일정 2개\n\n종일 휴가\n10:00 팀 회의", LocalAnswer.schedule(d(12, 11), d(12, 11), today, ev, true))
        assertEquals("오늘 12/10 (목)에는 일정이 없어요.", LocalAnswer.schedule(today, today, today, ev, true))
        assertEquals("12/10 (목) ~ 12/13 (일) 일정 3개\n\n내일 12/11 (금)\n종일 휴가\n10:00 팀 회의\n\n모레 12/12 (토)\n11:00 점심",
            LocalAnswer.schedule(today, d(12, 13), today, ev, true))
        assertTrue(LocalAnswer.schedule(today, today, today, ev, false).startsWith("캘린더 권한이 없어"))

        val todos = listOf(Todo("1", "우유 사기"), Todo("2", "보고서", due = d(12, 10)), Todo("3", "세금", due = d(12, 8)),
            Todo("4", "끝난 일", done = true), Todo("5", "택배", due = d(12, 12)))
        assertEquals("할 일 4개\n\n▲ 세금 (지남 12/8 (화))\n■ 보고서 (오늘)\n□ 택배 (~12/12 (토))\n□ 우유 사기", LocalAnswer.todos(todos, today))
        assertEquals("남은 할 일이 없어요.", LocalAnswer.todos(listOf(Todo("4", "끝난 일", done = true)), today))
    }

    private fun act(json: String, q: String) = (Brain.parse(json, q, now) as Brain.Intent.Act).action

    @Test fun parsesModelOutput() {
        assertEquals(Voice.Action.AddEvent("팀 회의", LocalDateTime.of(2026, 12, 11, 15, 0), null, false, ""),
            act("""{"do":"event","title":"팀 회의","when":"내일 오후 3시","end":"","place":""}""", "내일 오후 3시에 팀 회의 잡아 줘"))
        assertEquals(Voice.Action.AddEvent("세미나", LocalDateTime.of(2026, 12, 14, 10, 0), LocalDateTime.of(2026, 12, 14, 12, 0), false, ""),
            act("""{"do":"event","title":"세미나 일정","when":"다음 주 월요일 10시","end":"12시","place":""}""", "다음 주 월요일 10시부터 12시까지 세미나 일정 넣어 줘"))
        // 모델이 때를 옮기지 못했으면 말 전체에서 찾는다
        assertEquals(Voice.Action.AddEvent("치과", LocalDateTime.of(2026, 12, 12, 14, 0), null, false, ""),
            act("""{"do":"event","title":"치과","when":"","end":"","place":""}""", "모레 2시 치과 예약 추가"))
        assertEquals(Voice.Action.AddEvent("크리스마스 파티", d(12, 24).atStartOfDay(), null, true, "집"),
            act("""{"do":"event","title":"크리스마스 파티","when":"12월 24일","end":"","place":"집"}""", "12월 24일 집에서 크리스마스 파티 일정 추가"))
        assertTrue(act("""{"do":"event","title":"회의","when":"","end":"","place":""}""", "회의 일정 잡아 줘") is Voice.Action.Answer)
        assertEquals(Voice.Action.AddTodo("보고서 제출", d(12, 12)),
            act("""{"do":"todo","title":"보고서 제출","when":"모레"}""", "모레까지 보고서 제출하는 거 할 일로 넣어"))
        assertEquals(Voice.Action.AddTodo("우유 사기", null), act("""{"do":"todo","title":"우유 사기","when":""}""", "우유 사기 할 일에 추가해 줘"))
        assertEquals(Voice.Action.Navigate("시청", "walk"), act("""{"do":"nav","place":"시청","by":"car"}""", "걸어서 시청 가는 길 알려 줘"))
        assertEquals(Voice.Action.Navigate("서울역", "car"), act("""{"do":"nav","place":"서울역","by":"car"}""", "서울역으로 안내해 줘"))
        assertEquals(Voice.Action.Reply("엄마", "곧 도착해요"), act("""{"do":"reply","to":"엄마","text":"곧 도착해요"}""", "엄마한테 곧 도착한다고 답장해 줘"))

        fun local(json: String, q: String) = (Brain.parse(json, q, now) as Brain.Intent.Local).ask
        assertEquals(LocalAnswer.Ask.Weather(d(12, 11)), local("""{"do":"weather","when":"내일"}""", "내일 비 와?"))
        assertEquals(LocalAnswer.Ask.Schedule(d(12, 10), d(12, 13)), local("""{"do":"schedule","when":"이번 주"}""", "이번 주에 뭐 있었더라"))
        assertEquals(LocalAnswer.Ask.Todos, local("""{"do":"todos"}""", "해야 할 거 뭐야"))
        assertEquals(LocalAnswer.Ask.Time, local("""{"do":"time"}""", "지금 몇 시"))
        assertEquals(Brain.Intent.Ask, Brain.parse("""{"do":"ask"}""", "세종대왕은 어떤 사람이야", now))
        // 말과 어울리지 않는 답(일정·할 일을 시키지 않았는데 추가하려 함)은 그냥 질문으로
        assertEquals(Brain.Intent.Ask, Brain.parse("""{"do":"todo","title":"세종대왕","when":""}""", "세종대왕은 어떤 사람이야", now))
        assertEquals(Brain.Intent.Ask, Brain.parse("""{"do":"event","title":"세종대왕","when":"","end":"","place":""}""", "세종대왕은 어떤 사람이야", now))
        assertEquals(Brain.Intent.Ask, Brain.parse("이상한 글", "아무 말", now))
        // 작은 모델이 셈 같은 엉뚱한 말을 날씨·일정·할 일·시각으로 골라도 그냥 질문으로
        assertEquals(Brain.Intent.Ask, Brain.parse("""{"do":"weather"}""", "24 더하기 36분?", now))
        assertEquals(Brain.Intent.Ask, Brain.parse("""{"do":"schedule"}""", "24 더하기 36분?", now))
        assertEquals(Brain.Intent.Ask, Brain.parse("""{"do":"todos"}""", "블루투스가 뭐야", now))
        assertEquals(Brain.Intent.Ask, Brain.parse("""{"do":"time"}""", "세종대왕은 어떤 사람이야", now))
        // 앞의 말이 날씨였고 날만 바꿔 물으면 날씨로 받는다. 날을 말하지 않은 다른 질문은 아니다
        assertEquals(Brain.Intent.Local(LocalAnswer.Ask.Weather(d(12, 12))), Brain.parse("""{"do":"weather","when":"모레"}""", "그럼 모레는?", now, "내일 비 와?"))
        assertEquals(Brain.Intent.Ask, Brain.parse("""{"do":"weather"}""", "세종대왕은 어디서 태어났어", now, "오늘 날씨 어때"))
    }

    @Test fun calculatesSpokenArithmetic() {
        fun ro(s: String) = LocalAnswer.route(s, now)
        assertEquals(LocalAnswer.Ask.Calc("24 + 36 = 60"), ro("24 더하기 36분?"))      // 음성인식이 "36은"을 "36분"으로 받아씀
        assertEquals(LocalAnswer.Ask.Calc("2 + 3 × 4 = 14"), ro("2 더하기 3 곱하기 4는?"))
        assertEquals(LocalAnswer.Ask.Calc("10 ÷ 4 = 2.5"), ro("10 나누기 4"))
        assertEquals(LocalAnswer.Ask.Calc("100 ÷ 3 = 33.333333"), ro("100 나누기 3은 얼마야"))
        assertEquals(LocalAnswer.Ask.Calc("1,200 + 300 = 1,500"), ro("1,200 더하기 300은 얼마야"))
        assertEquals(LocalAnswer.Ask.Calc("100 - 150 = -50"), ro("계산해 줘 100 빼기 150"))
        assertEquals(LocalAnswer.Ask.Calc("0으로는 나눌 수 없어요."), ro("5 나누기 0"))
        // 셈만 있는 말이 아니면 셈하지 않는다
        assertEquals(null, ro("24 더하기 36분 후에 알람 맞춰 줘"))
        assertEquals(null, ro("2 더하기 2는 5야?"))
        assertEquals(null, ro("3 더하기 귀요미"))
        assertEquals(null, ro("010 더하기 1234"))
        // 안경 글꼴로 그대로 그려진다
        val a = (ro("2 더하기 3 곱하기 4 나누기 2") as LocalAnswer.Ask.Calc).text
        assertEquals("2 + 3 × 4 ÷ 2 = 8", a)
        assertEquals(a, G2Font.sanitize(a))
    }

    @Test fun listeningScreenShowsNoPrompt() {
        // 부르면 "응" 같은 말 없이 제목 줄에 "듣는 중"만. 들은 말은 본문 첫 줄부터
        val s = Voice.screen(Voice.View(Voice.Phase.LISTENING, "", "", ""), 8, 500)
        assertEquals("듣는 중", s.pos); assertTrue(s.lines.isEmpty())
        assertEquals(listOf("내일 날씨"), Voice.screen(Voice.View(Voice.Phase.LISTENING, "", "내일 날씨", ""), 8, 500).lines)
        assertEquals("홍길동에게 보낼 말을 하세요", Voice.screen(Voice.View(Voice.Phase.LISTENING, "홍길동에게 보낼 말을 하세요", "", ""), 8, 500).lines.first())
    }

    @Test fun fewShotExamplesInThePromptParse() {
        // 지시문에 든 예가 모두 우리 풀기 규칙을 통과해야 한다(예를 보고 배운 답이 버려지지 않게)
        val lines = Brain.SYSTEM.lines()
        var n = 0
        for (i in lines.indices) {
            if (!lines[i].startsWith("말: ")) continue
            val q = lines[i].removePrefix("말: "); val json = lines[i + 1]
            val it = Brain.parse(json, q, now)
            if (json.contains("\"ask\"")) assertEquals(Brain.Intent.Ask, it) else assertTrue("$q → $it", it !is Brain.Intent.Ask && !(it is Brain.Intent.Act && it.action is Voice.Action.Answer))
            n++
        }
        assertEquals(13, n)
    }

    @Test fun wakeWordAndFillersAreNotQuestions() {
        assertEquals("내일 날씨 어때", Voice.stripWake("헤이븐 내일 날씨 어때"))       // 음성인식이 한 낱말로 받아씀
        assertEquals("", Voice.stripWake("헤이븐"))
        assertEquals("응 내일 날씨", Voice.stripWake("헤이 이븐 응 내일 날씨"))
        assertEquals("내일 날씨 어때", Voice.stripFiller("응 내일 날씨 어때"))
        assertEquals("내일 회의 잡아 줘", Voice.stripFiller("어, 음… 내일 회의 잡아 줘"))
        assertEquals("", Voice.stripFiller("응"))
        assertTrue(Voice.isFiller("응응") && Voice.isFiller("어 음") && Voice.isFiller("네.") && Voice.isFiller("저기요"))
        assertTrue(!Voice.isFiller("") && !Voice.isFiller("응 서울역 가자"))
        // 잡음을 받아쓴 문장 부호는 말이 아니다
        assertTrue(!Voice.hasWords(".") && !Voice.hasWords(" ?! … ") && Voice.hasWords("응.") && Voice.hasWords("3"))
        // 한국어로 듣는데 일본어·중국어 글자뿐이면(다국어 모델이 "응"을 "う。"로 받아씀) 말이 아니다
        assertTrue(!Voice.hasWords("う。", "ko-KR") && !Voice.hasWords("嗯", "ko-KR") && Voice.hasWords("う。", "ja-JP"))
        assertTrue(Voice.hasWords("응", "ko-KR") && Voice.hasWords("OK", "ko-KR") && Voice.hasWords("ㅇㅇ", "ko-KR") && Voice.hasWords("3시", "ko-KR"))
        // 한국어로 들을 때 "응"을 일본어·중국어 글자로 받아쓴 것은 "응"으로 되돌린다(새로 부른 뒤면 군말)
        assertEquals("응.", Voice.koFix("う。", "ko-KR"))
        assertEquals("응", Voice.koFix("嗯", "ko-KR"))
        assertEquals("응. 내일 날씨", Voice.koFix("うん。 내일 날씨", "ko-KR"))
        assertEquals("う。", Voice.koFix("う。", "ja-JP"))
        assertTrue(Voice.isFiller(Voice.koFix("う。", "ko-KR")) && Voice.isFiller(Voice.koFix("うん", "ko-KR")) && Voice.isFiller("うん。"))
        assertEquals("내일 날씨", Voice.stripFiller(Voice.koFix("うん。 내일 날씨", "ko-KR")))
        assertEquals("내일 날씨", Voice.stripWake("Hey, Even. 내일 날씨"))
        // 군말처럼 보여도 뜻이 있는 말은 그대로
        assertEquals("네 시에 회의 잡아 줘", Voice.stripFiller("네 시에 회의 잡아 줘"))
        assertEquals("네이버 열어 줘", Voice.stripFiller("네이버 열어 줘"))
        assertEquals("그래서 내일은?", Voice.stripFiller("그래서 내일은?"))
        assertEquals("아홉 시 알람", Voice.stripFiller("아홉 시 알람"))
    }

    @Test fun buildsChatPrompts() {
        val p = Brain.commandPrompt("내일 비 와?")
        assertTrue(p.startsWith("<|im_start|>system\n" + Brain.SYSTEM + "<|im_end|>\n<|im_start|>user\n"))
        assertTrue(p.endsWith("말: 내일 비 와?<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n"))
        assertTrue(p.startsWith(Brain.systemPrefix()))
        assertTrue(Brain.commandPrompt("그럼 내일은?", "오늘 날씨 어때").contains("<|im_start|>user\n앞의 말: 오늘 날씨 어때\n말: 그럼 내일은?<|im_end|>"))
        assertTrue(Brain.answerPrompt("세종대왕은 누구야", now).contains("2026년 12월 10일 목요일 14:00"))
        // 이어지는 대화: 앞에 주고받은 말이 앞 차례로 들어가고, 폰 안 LLM 표시는 뺀다
        val conv = Brain.answerPrompt("응", now, listOf("세종대왕은 누구야" to "조선의 임금이에요. 더 알려 드릴까요?\n\n" + Brain.LOCAL_TAG))
        assertTrue(conv.contains("<|im_start|>user\n세종대왕은 누구야<|im_end|>\n<|im_start|>assistant\n조선의 임금이에요. 더 알려 드릴까요?<|im_end|>\n<|im_start|>user\n응<|im_end|>"))
        assertTrue(!conv.contains(Brain.LOCAL_TAG))
        assertEquals("세종대왕은 조선의 왕이에요.", Brain.cleanAnswer("<think>\n생각\n</think>\n\n**세종대왕**은 조선의 왕이에요.<|im_end|>"))
        // 문법: 모든 갈래가 root에 있고, 공백 없는 한 줄 JSON
        for (k in listOf("event", "todo", "nav", "reply", "weather", "schedule", "todos", "time", "ask")) assertTrue(k, Brain.GRAMMAR.contains("\"\\\"$k\\\""))
    }
}
