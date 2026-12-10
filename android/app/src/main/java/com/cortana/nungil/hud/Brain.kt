package com.cortana.nungil.hud

import java.time.LocalDateTime

/**
 * 폰 안 LLM(llama.cpp)에게 "헤이 이븐"의 말을 풀게 하는 글(안드로이드 의존 없음 → 단위 시험).
 *  - commandPrompt: 지시문 + 받아쓴 말 → 대화 서식(ChatML, 생각 끄기)
 *  - GRAMMAR: 답을 정해진 JSON 하나로만 나오게 묶는 GBNF 문법(작은 모델도 형식을 틀리지 않는다)
 *  - parse: 그 JSON → 할 일(Voice.Action) 또는 폰 정보로 답할 물음(LocalAnswer.Ask) 또는 그냥 질문
 * 날짜·시각은 모델이 말한 표현을 그대로 옮기고(when), 계산은 KoTime이 한다(작은 모델은 날짜 셈을 자주 틀린다).
 */
object Brain {
    /** 앞부분(지시문). 바뀌지 않아서 KV를 한 번 계산해 파일로 두고 다시 쓴다 */
    const val SYSTEM = """너는 스마트 안경 음성 비서의 명령 해석기다. 사용자의 말은 음성인식 결과라 틀린 글자가 있을 수 있다. 말을 읽고 아래 형식 가운데 하나인 JSON 한 줄만 출력한다.

{"do":"event","title":"제목","when":"날짜·시각","end":"끝나는 때","place":"장소"} 캘린더에 일정·약속·회의를 추가
{"do":"todo","title":"할 일","when":"마감"} 할 일·해야 할 것·살 것을 추가
{"do":"nav","place":"장소 이름","by":"car"} 길안내·길찾기 (by: 걸어서=walk, 자전거=bike, 그 밖에는 car)
{"do":"reply","to":"받는 사람","text":"보낼 말"} 받은 메시지에 답장
{"do":"weather","when":"언제"} 날씨·기온·비 소식을 물음
{"do":"schedule","when":"언제"} 일정이 무엇이 있는지 물음
{"do":"todos"} 할 일 목록을 물음
{"do":"time"} 지금 시각·오늘 날짜·요일을 물음
{"do":"ask"} 그 밖의 질문·대화·부탁

규칙:
- when과 end에는 사용자가 말한 날짜·시각 표현을 그대로 옮긴다(예: "내일 오후 3시", "다음 주 금요일"). 날짜를 계산하지 않는다. 말하지 않았으면 "".
- title은 짧게 쓰고 명령하는 말(추가해 줘, 넣어 줘, 잡아 줘)과 날짜·시각은 뺀다.
- place, to, text는 사용자가 말한 그대로 옮긴다. 없으면 "".

예:
말: 내일 오후 3시에 팀 회의 잡아 줘
{"do":"event","title":"팀 회의","when":"내일 오후 3시","end":"","place":""}
말: 금요일 저녁 7시 강남역에서 민수랑 저녁 약속 추가
{"do":"event","title":"민수와 저녁 약속","when":"금요일 저녁 7시","end":"","place":"강남역"}
말: 다음 주 월요일 10시부터 12시까지 세미나 일정 넣어 줘
{"do":"event","title":"세미나","when":"다음 주 월요일 10시","end":"12시","place":""}
말: 우유 사기 할 일에 추가해 줘
{"do":"todo","title":"우유 사기","when":""}
말: 모레까지 보고서 제출하는 거 할 일로 넣어
{"do":"todo","title":"보고서 제출","when":"모레"}
말: 서울역으로 안내해 줘
{"do":"nav","place":"서울역","by":"car"}
말: 걸어서 시청 가는 길 알려 줘
{"do":"nav","place":"시청","by":"walk"}
말: 엄마한테 곧 도착한다고 답장해 줘
{"do":"reply","to":"엄마","text":"곧 도착해요"}
말: 내일 비 와?
{"do":"weather","when":"내일"}
말: 오늘 일정 뭐 있어
{"do":"schedule","when":"오늘"}
말: 할 일 뭐 남았지
{"do":"todos"}
말: 지금 몇 시야
{"do":"time"}
말: 세종대왕은 어떤 사람이야
{"do":"ask"}"""

    /**
     * 답의 문법. 공백 없는 JSON 한 줄, 글자는 따옴표·역슬래시·제어 문자 없이, 길이 제한(끝없이 늘어지지 않게).
     * 문법이 끝나면 모델은 끝 토큰만 낼 수 있어 거기서 멈춘다.
     */
    val GRAMMAR = """
root ::= "{\"do\":" ( event | todo | nav | reply | weather | schedule | todos | time | ask ) "}"
event ::= "\"event\",\"title\":" s40 ",\"when\":" s40 ",\"end\":" s40 ",\"place\":" s40
todo ::= "\"todo\",\"title\":" s60 ",\"when\":" s40
nav ::= "\"nav\",\"place\":" s40 ",\"by\":" ( "\"car\"" | "\"walk\"" | "\"bike\"" )
reply ::= "\"reply\",\"to\":" s40 ",\"text\":" s160
weather ::= "\"weather\",\"when\":" s40
schedule ::= "\"schedule\",\"when\":" s40
todos ::= "\"todos\""
time ::= "\"time\""
ask ::= "\"ask\""
s40 ::= "\"" c{0,40} "\""
s60 ::= "\"" c{0,60} "\""
s160 ::= "\"" c{0,160} "\""
c ::= [^"\\\x00-\x1F]
""".trim()

    private fun oneLine(s: String, max: Int) = s.replace('\n', ' ').replace('\r', ' ').trim().let { if (it.length > max) it.take(max) else it }

    /** 대화 서식 앞부분(시스템). 이 글까지가 늘 같다 */
    fun systemPrefix(system: String = SYSTEM) = "<|im_start|>system\n$system<|im_end|>\n"

    /**
     * 받아쓴 말 → 모델에 줄 전체 글. previous = 몇 분 안에 바로 앞에서 한 말("그럼 내일은?" 같은 이어 묻기용).
     * 끝의 빈 생각 칸은 Qwen3·Kanana-2의 "생각 끄기" 서식이다
     */
    fun commandPrompt(q: String, previous: String? = null): String = buildString {
        append(systemPrefix())
        append("<|im_start|>user\n")
        previous?.takeIf { it.isNotBlank() }?.let { append("앞의 말: ").append(oneLine(it, 120)).append('\n') }
        append("말: ").append(oneLine(q, 240))
        append("<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n")
    }

    /** 그냥 질문에 짧게 답하기(ChatGPT를 쓸 수 없을 때) */
    fun answerSystem(now: LocalDateTime) =
        "너는 스마트 안경의 음성 비서다. 지금은 ${now.year}년 ${now.monthValue}월 ${now.dayOfMonth}일 ${Format.dow(now.toLocalDate())}요일 %02d:%02d이다. ".format(now.hour, now.minute) +
            "질문에 한국어로 세 문장 이내로 짧고 정확하게 답한다. 목록·마크다운·이모지는 쓰지 않는다. 확실하지 않으면 모른다고 말한다."

    /** 폰 안 LLM이 쓴 답 끝에 붙이는 표시 */
    const val LOCAL_TAG = "(폰 안 LLM)"

    /** history = 바로 앞에 주고받은 말(오래된 것부터). 이어지는 대화("응", "그럼 내일은?")를 알아듣게 앞 차례로 넣는다 */
    fun answerPrompt(q: String, now: LocalDateTime, history: List<Pair<String, String>> = emptyList()): String = buildString {
        append(systemPrefix(answerSystem(now)))
        for ((pq, pa) in history) {
            append("<|im_start|>user\n").append(oneLine(pq, 300)).append("<|im_end|>\n")
            append("<|im_start|>assistant\n").append(oneLine(pa.trim().removeSuffix(LOCAL_TAG), 500)).append("<|im_end|>\n")
        }
        append("<|im_start|>user\n").append(oneLine(q, 400)).append("<|im_end|>\n<|im_start|>assistant\n<think>\n\n</think>\n\n")
    }

    /** 모델이 낸 답 다듬기: 생각 칸·마크다운 기호를 걷어 내고 앞뒤 공백을 지운다 */
    fun cleanAnswer(raw: String): String {
        var s = raw
        while (true) {
            val a = s.indexOf("<think>"); if (a < 0) break
            val b = s.indexOf("</think>", a)
            s = if (b < 0) s.substring(0, a) else s.removeRange(a, b + "</think>".length)
        }
        return s.replace("</think>", "").replace("**", "").replace("```", "").replace("<|im_end|>", "").trim()
    }

    // ───── 답(JSON) 풀기 ─────
    sealed class Intent {
        /** 할 일(일정·할 일 추가, 길안내, 답장) 또는 바로 보여 줄 말 */
        data class Act(val action: Voice.Action) : Intent()
        /** 폰 정보로 답할 물음 */
        data class Local(val ask: LocalAnswer.Ask) : Intent()
        /** 그 밖의 질문: ChatGPT(로그인돼 있으면)나 폰 안 LLM이 답한다 */
        object Ask : Intent()
    }

    private val EVENT_HINT = Regex("일정|약속|회의|미팅|추가|넣|잡아|잡자|등록|예약|캘린더|스케줄|모임|면접|수업|진료|생일|기념")
    private val TODO_HINT = Regex("할일|할것|해야|추가|넣|적어|기록|메모|사야|살것|사기|투두|리마인드|잊지|챙기")
    private val NAV_HINT = Regex("안내|길|가자|가는|가줘|갈래|가야|가고|데려|이동|목적지|내비|네비|어떻게가")
    private val REPLY_HINT = Regex("답장|답해|회신|보내|전해|라고|다고|한다고|간다고|문자|카톡|메시지")
    private val WEATHER_HINT = Regex("날씨|기온|몇도|온도|더워|더운|덥|추워|추운|춥|쌀쌀|비|눈|우산|강수|바람|미세먼지|황사|맑|흐리|흐림|구름|하늘|예보|기상|습도|체감")
    private val SCHEDULE_HINT = Regex("일정|스케줄|약속|회의|미팅|캘린더|계획|예정|모임|수업|면접|진료|바빠|바쁘|뭐해|뭐하|뭐있|무슨일")
    private val TODOS_HINT = Regex("할일|할것|할거|해야|투두|목록|리스트|챙길|챙겨")
    private val TIME_HINT = Regex("몇시|시간|시각|며칠|몇일|요일|날짜|몇월|몇년|오늘이")

    private fun compact(s: String) = s.replace(Regex("\\s+"), "")

    /** 제목 끝에 남은 군말("팀 회의 일정" → "팀 회의") */
    private fun tidyTitle(t: String) = t.trim().trim('"', '\'', '.', ',').removeSuffix(" 일정").removeSuffix(" 할 일").trim()

    @Suppress("UNCHECKED_CAST")
    /** previous = 바로 앞에 한 말("내일 비 와?" 다음의 "그럼 모레는?"을 날씨로 받아 주려고) */
    fun parse(json: String, q: String, now: LocalDateTime, previous: String? = null): Intent {
        val a = json.indexOf('{'); val b = json.lastIndexOf('}')
        val obj = if (a >= 0 && b > a) runCatching { Json.parse(json.substring(a, b + 1)) as? Map<String, Any?> }.getOrNull() else null
        obj ?: return Intent.Ask
        fun s(k: String) = (obj[k] as? String)?.trim() ?: ""
        val cq = compact(q)
        val today = now.toLocalDate()
        // 폰 정보 답의 낱말이 이 말에 있거나, 앞의 말에 있고 이 말은 날만 바꿔 묻는다("그럼 모레는?")
        fun hinted(re: Regex) = re.containsMatchIn(cq) || (previous != null && re.containsMatchIn(compact(previous)) && KoTime.span(q, today) != null)
        return when (s("do")) {
            "event" -> {
                if (!EVENT_HINT.containsMatchIn(cq) && KoTime.resolve(q, now) == null) return Intent.Ask
                val title = tidyTitle(s("title"))
                // 모델이 때를 옮기지 못했으면 말 전체에서 찾아본다
                val at = KoTime.resolve(s("when"), now) ?: KoTime.resolve(q, now)
                when {
                    title.isBlank() -> Intent.Act(Voice.Action.Answer("일정의 제목을 알아듣지 못했어요. 다시 말해 주세요."))
                    at == null -> Intent.Act(Voice.Action.Answer("언제인지 알아듣지 못했어요. 날짜와 함께 다시 말해 주세요."))
                    at.time == null -> {
                        val end = KoTime.resolveEnd(s("end"), at, now)?.date?.takeIf { it.isAfter(at.date) }
                        Intent.Act(Voice.Action.AddEvent(title, at.date.atStartOfDay(), end?.atStartOfDay(), true, s("place")))
                    }
                    else -> {
                        val start = at.dateTime()
                        val end = KoTime.resolveEnd(s("end"), at, now)?.let { e -> if (e.time == null) null else e.dateTime() }?.takeIf { it.isAfter(start) }
                        Intent.Act(Voice.Action.AddEvent(title, start, end, false, s("place")))
                    }
                }
            }
            "todo" -> {
                if (!TODO_HINT.containsMatchIn(cq)) return Intent.Ask
                val title = tidyTitle(s("title"))
                if (title.isBlank()) Intent.Act(Voice.Action.Answer("할 일의 제목을 알아듣지 못했어요. 다시 말해 주세요."))
                else Intent.Act(Voice.Action.AddTodo(title, KoTime.resolve(s("when"), now)?.date))
            }
            "nav" -> {
                if (!NAV_HINT.containsMatchIn(cq)) return Intent.Ask
                val place = s("place").trim('"', '\'', '.', ',').trim()
                val by = s("by").lowercase().let { if (it == "walk" || it == "bike") it else "car" }
                // 모델이 이동 수단을 놓쳤어도 말에 "걸어서"·"자전거"가 있으면 따른다
                val mode = when {
                    Regex("걸어|도보|걷기|걸을").containsMatchIn(cq) -> "walk"
                    cq.contains("자전거") -> "bike"
                    else -> by
                }
                if (place.isBlank()) Intent.Act(Voice.Action.Answer("어디로 갈지 알아듣지 못했어요. 장소 이름을 다시 말해 주세요."))
                else Intent.Act(Voice.Action.Navigate(place, mode))
            }
            "reply" -> {
                if (!REPLY_HINT.containsMatchIn(cq)) return Intent.Ask
                val text = s("text")
                if (text.isBlank()) Intent.Act(Voice.Action.Answer("보낼 말을 알아듣지 못했어요. 다시 말해 주세요."))
                else Intent.Act(Voice.Action.Reply(s("to"), text))
            }
            // 폰 정보로 답하는 것도 말에 그럴 만한 낱말이 있을 때만(작은 모델이 "24 더하기 36은?"을 날씨로 고른 적이 있다)
            "weather" -> if (!hinted(WEATHER_HINT)) Intent.Ask
                else Intent.Local(LocalAnswer.Ask.Weather((KoTime.span(s("when"), today) ?: KoTime.span(q, today))?.from ?: today))
            "schedule" -> {
                if (!hinted(SCHEDULE_HINT) && KoTime.span(q, today) == null) return Intent.Ask
                val sp = KoTime.span(s("when"), today) ?: KoTime.span(q, today) ?: KoTime.Span(today, today)
                Intent.Local(LocalAnswer.Ask.Schedule(sp.from, sp.to))
            }
            "todos" -> if (hinted(TODOS_HINT)) Intent.Local(LocalAnswer.Ask.Todos) else Intent.Ask
            "time" -> if (hinted(TIME_HINT)) Intent.Local(LocalAnswer.Ask.Time) else Intent.Ask
            else -> Intent.Ask
        }
    }

    /** 이 답이 "그냥 질문"이 아닌지(시험·기록용) */
    fun kind(i: Intent): String = when (i) {
        is Intent.Act -> i.action::class.simpleName ?: "act"
        is Intent.Local -> i.ask::class.simpleName ?: "local"
        Intent.Ask -> "ask"
    }

}
