package com.cortana.nungil.hud

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime

class HudTest {
    private val now = LocalDateTime.of(2026, 12, 8, 14, 2)
    private val today = now.toLocalDate()

    @Test fun firmwareGlyphWidths() {
        assertEquals(18, G2Font.px('가'.code))      // 294/16 반올림
        assertEquals(14, G2Font.px('A'.code))
        assertEquals(20, G2Font.px('─'.code))
        assertEquals(5, G2Font.px(' '.code))
        assertEquals(36, Layout.width("가나"))
        assertTrue(G2Font.has('╭'.code) && G2Font.has('█'.code) && G2Font.has('♪'.code))
        assertTrue(!G2Font.has('‼'.code) && !G2Font.has('✓'.code) && !G2Font.has(0x1F697))
        assertEquals(27, G2Font.lineHeight)
    }

    @Test fun sanitizeReplacesMissingGlyphs() =
        assertEquals("!! ● ok", G2Font.sanitize("‼ ✓ ok\uD83D\uDE97"))

    @Test fun wrapsKoreanByEojeol() =
        assertEquals(listOf("안녕하세요", "반갑습니다", "오늘은"), Layout.wrap("안녕하세요 반갑습니다 오늘은", 100))

    @Test fun breaksLongWord() = assertEquals(listOf("가나", "다라", "마바"), Layout.wrap("가나다라마바", 40))

    @Test fun paginateRespectsRowsAndBytes() {
        val text = (0 until 25).joinToString("\n") { "줄$it" }
        val pages = Layout.paginate(text, max = 200, rows = 10)
        assertEquals(3, pages.size)
        val big = Layout.paginate("가".repeat(5000), max = 4000, rows = 50)
        assertTrue(big.all { it.toByteArray().size <= Layout.MAX_BYTES })
    }

    @Test fun truncate() = assertEquals("가나…", Layout.truncate("가나다라", 46))

    @Test fun clockAndWeek() {
        assertEquals("14:02  12월 8일 (화)", Format.clock(now))
        assertEquals("6 7 [8] 9 10 11 12", Format.weekStrip(today))
        assertEquals("[13] 14 15 16 17 18 19", Format.weekStrip(LocalDate.of(2026, 12, 13))) // 일요일
    }

    @Test fun todoOrderAndMarks() {
        val t = listOf(
            Todo("1", "끝남", done = true),
            Todo("2", "마감없음"),
            Todo("3", "내일", due = today.plusDays(1)),
            Todo("4", "지남", due = today.minusDays(2)),
            Todo("5", "오늘", due = today),
        )
        assertEquals(listOf("4", "5", "3", "2", "1"), Format.sortTodos(t).map { it.id })
        assertEquals("▲ 지남", Format.todoLine(t[3], today))
        assertEquals("■ 오늘", Format.todoLine(t[4], today))
    }


    @Test fun messageListScrollsWithCursor() {
        val msgs = (0 until 15).map { Msg("k$it", "카톡", "사람$it", "내용 $it", now) }
        val s = Format.messageList(msgs, cursor = 12, now = now, rows = 10)
        assertTrue(s.startsWith("메시지 13/15"))
        assertTrue(s.contains("▶ 카톡 사람12: 내용 12"))
        assertEquals(10, s.lines().size)
    }

    @Test fun lrcParseAndIndex() {
        val l = Lrc.parse("[ar:x]\n[00:01.50] 첫 줄\n[00:05.00][00:20.00] 후렴\n[00:10.1] 둘째")
        assertEquals(listOf(1500L, 5000L, 10100L, 20000L), l.map { it.ms })
        assertEquals(-1, Lrc.indexAt(l, 1000))
        assertEquals("후렴", l[Lrc.indexAt(l, 6000)].text)
        assertEquals("후렴", l[Lrc.indexAt(l, 25000)].text)
    }


    @Test fun lyricsQueryCleanup() {
        assertEquals("IU", LyricsQuery.cleanArtist("IU - Topic"))
        assertEquals("아이유", LyricsQuery.cleanArtist("아이유, 지코"))
        assertEquals(
            listOf("밤편지 (Through the Night)", "밤편지", "Through the Night"),
            LyricsQuery.titleCandidates("밤편지 (Through the Night)"),
        )
        val c = LyricsQuery.titleCandidates("Love wins all (feat. V) - Official Audio")
        assertTrue(c.contains("Love wins all"))
    }

    @Test fun bitmapBmpFormat() {
        val b = Bitmap4(5, 2)
        b[0, 0] = 15; b[4, 1] = 7
        val bmp = b.toBmp()
        assertEquals('B'.code.toByte(), bmp[0]); assertEquals('M'.code.toByte(), bmp[1])
        val off = 118
        // 행 폭 3바이트 → 4바이트 정렬, 아래 행(y=1)이 먼저
        assertEquals(off + 8, bmp.size)
        assertEquals(0x70.toByte(), bmp[off + 2])          // y=1: x=4 → 상위 니블
        assertEquals(0xF0.toByte(), bmp[off + 4])          // y=0: x=0
        assertEquals(17.toByte(), bmp[54 + 4])              // 팔레트 1번 = 17
    }

    @Test fun dotClockSize() {
        val c = DotFont.stackedClock(9, 41)
        assertEquals(100, c.w); assertEquals(144, c.h)      // 이미지 컨테이너 한도(288x144) 안
        assertTrue(c.px.any { it.toInt() == 15 })
    }

    @Test fun arrowsDrawSomething() {
        for (k in Arrows.Kind.values().filter { it != Arrows.Kind.NONE }) {
            val b = Arrows.draw(k, 120)
            assertTrue(b.px.count { it.toInt() == 15 } > 300)
        }
        assertEquals(Arrows.Kind.RIGHT, Arrows.fromTmapTurnType(13))
    }

    @Test fun dailyPageRespectsLimits() {
        val p = Pages.daily(now, listOf(CalEvent("연구실 미팅", now.withHour(16).withMinute(0), false)), listOf(Todo("1", "논문 리비전", due = today)),
            mapOf("카톡" to 3), NowPlaying("밤편지", "아이유", 1, 0, true, "yt"))
        val panel = p.texts.first { it.name == "d_panel" }
        assertTrue(panel.text.lines().size <= panel.rows)
        assertTrue(panel.text.contains("16:00") && panel.text.contains("■ 논문 리비전"))
        assertTrue(panel.text.lines().all { G2Font.width(it) <= panel.innerW })
        assertTrue(p.texts.all { t -> t.text.codePoints().allMatch { G2Font.has(it) || it == ' '.code } })
        assertEquals(1, p.images.size)
    }

    @Test fun drivePage() {
        val p = Pages.drive(now, Pages.Drive(62, 340, "역삼로로 우회전", Arrows.Kind.RIGHT, "14:37", 21.4, "서울 강남구 역삼동", 2, "강남역"))
        val panel = p.texts.first { it.capture }
        assertTrue(panel.text.startsWith("340m 앞\n역삼로로 우회전"))
        assertEquals(2, p.images.size)
        assertTrue(p.images.all { it.w in 20..288 && it.h in 20..144 })
    }

    @Test fun routeProgress() {
        // 남쪽→북쪽 1km 직선 후 동쪽으로 꺾는 경로(위도 0.009 ≈ 1km)
        val line = listOf(37.0 to 127.0, 37.009 to 127.0, 37.009 to 127.0113)
        val r = Route(line, listOf(Route.Guide(37.009, 127.0, 13, "우회전"), Route.Guide(37.009, 127.0113, 201, "도착")), 2000, 240)
        assertTrue(kotlin.math.abs(r.lengthM - 2000) < 30)
        val p = r.progress(37.0045, 127.0001)       // 직선 중간, 경로에서 약 9m 옆
        assertTrue(kotlin.math.abs(p.alongM - 500) < 10)
        assertTrue(p.offRouteM < 15)
        assertEquals(13, p.next!!.turnType)
        assertTrue(kotlin.math.abs(p.nextDistM!! - 500) < 15)
        assertTrue(p.remainS in 170..190)
        val q = r.progress(37.009, 127.005)        // 꺾은 뒤 → 다음은 도착
        assertEquals(201, q.next!!.turnType)
        assertTrue(r.progress(37.02, 127.02).offRouteM > 500)
    }

    @Test fun pastEventsHidden() {
        val ev = listOf(
            CalEvent("아침 회의", now.withHour(9).withMinute(0), false, now.withHour(10).withMinute(0)),   // 끝남
            CalEvent("점심", now.withHour(13).withMinute(30), false, now.withHour(14).withMinute(30)),     // 진행 중
            CalEvent("세미나", now.withHour(16).withMinute(0), false, now.withHour(17).withMinute(0)),
            CalEvent("학회", now.withHour(0), true),
        )
        val panel = Pages.daily(now, ev, emptyList(), emptyMap(), null).texts.first { it.capture }.text
        assertTrue(!panel.contains("아침 회의"))
        assertTrue(panel.contains("▶ ~14:30  점심"))
        assertTrue(panel.contains("● 16:00  세미나") && panel.contains("● 종일  학회"))
    }

    @Test fun tmapParse() {
        val pois = Tmap.parsePois("""{"searchPoiInfo":{"totalCount":"2","pois":{"poi":[
            {"name":"건국대학교","frontLat":"37.5412","frontLon":"127.0794","upperAddrName":"서울","middleAddrName":"광진구","lowerAddrName":"화양동","roadName":"능동로","firstBuildNo":"120"},
            {"name":"건대입구역 2호선","noorLat":"37.5403","noorLon":"127.0702","upperAddrName":"서울","middleAddrName":"광진구","lowerAddrName":"화양동","roadName":"","firstBuildNo":"0"}]}}}""")
        assertEquals(2, pois.size)
        assertEquals("서울 광진구 능동로 120", pois[0].address)
        assertEquals("서울 광진구 화양동", pois[1].address)
        assertTrue(kotlin.math.abs(pois[1].lon - 127.0702) < 1e-9)
        assertTrue(Tmap.parsePois("").isEmpty())

        val r = Tmap.parseRoute("""{"type":"FeatureCollection","features":[
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.0]},"properties":{"totalDistance":2000,"totalTime":240,"description":"출발","turnType":200,"pointType":"S"}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.0],[127.0,37.009]]},"properties":{"description":"강남대로"}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.009]},"properties":{"description":"강남대로를 따라 1000m 이동 후  역삼역사거리에서 우회전","turnType":13}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.009],[127.0113,37.009]]},"properties":{}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0113,37.009]},"properties":{"description":"도착","turnType":201,"pointType":"E"}}]}""")
        assertEquals(240, r.totalTimeS)
        assertEquals(3, r.points.size)
        val p = r.progress(37.0045, 127.0)
        assertEquals("역삼역사거리에서 우회전", p.next!!.text)
        assertEquals(Arrows.Kind.RIGHT, Arrows.fromTmapTurnType(p.next!!.turnType))
    }

    @Test fun batteryAndBlank() {
        val bat = listOf(Batt(82), Batt(64, true), Batt(null))
        val d = Pages.drive(now, Pages.Drive(42, 340, "우회전", Arrows.Kind.RIGHT, "17:05", 3.2, "광진구 능동로", 1, "건국대"), bat, "◐ 04:32")
        assertTrue(d.images.any { it.name == "bat" })
        assertTrue(d.texts.first { it.name == "v_time" }.text.contains("◐ 04:32"))
        val m = Pages.messages("◆ 메시지  카톡 3", "본문", bat)
        assertTrue(G2Font.width(m.texts.first().text) <= m.texts.first().innerW)
        val bm = m.images.first { it.name == "bat" }
        assertTrue(bm.x + bm.w <= 576 && bm.h >= 20)
        val daily = Pages.daily(now, emptyList(), emptyList(), mapOf("카톡" to 1), null, bat)
        assertEquals(2, daily.images.size)
        val ib = daily.images.first { it.name == "bat" }
        assertTrue(ib.y + ib.h <= 288)
        // 그림이 실제로 다르게 그려지는지(충전·모름)
        assertTrue(BatteryIcons.draw(Batt(82), Batt(64, true), Batt(null)).fingerprint() != BatteryIcons.draw(Batt(82), Batt(64), Batt(null)).fingerprint())
        assertEquals(1, Pages.blank().texts.count { it.capture })
    }
    @Test fun timerPage() {
        val p = Pages.timer(now, Pages.Timer(300_000, 272_000, true, false, "라면"), listOf(Batt(50), Batt(50), Batt(50)))
        val big = p.images.first { it.name == "t_big" }
        assertTrue(big.w in 20..288 && big.h in 20..144)
        assertEquals(1, p.texts.count { it.capture })
        assertEquals("04:32", Pages.mmss(272_000))
        assertEquals("1:00:00", Pages.mmss(3_600_000))
        val long = Pages.timer(now, Pages.Timer(5_400_000, 5_000_000, false, false, ""), null)
        assertTrue(long.images.first().w <= 288)
        Pages.hour24 = false
        assertEquals("오후 4:02", Pages.hm(now.withHour(16).withMinute(2)))
        Pages.hour24 = true
    }
    @Test fun deviceInfoParse() {
        val q = com.cortana.nungil.g2.DeviceInfo.queryGlasses(120)
        assertEquals("08021078220208 01".replace(" ", ""), com.cortana.nungil.g2.EvenHub.hex(q).replace(" ", ""))
        val reply = com.cortana.nungil.g2.PbWriter().uint(1, 2).uint(2, 120).message(4) { uint(1, 1); string(5, "2.5.0.14"); string(6, "2.5.0.14"); uint(12, 64); uint(13, 1) }.toByteArray()
        val g = com.cortana.nungil.g2.DeviceInfo.parseGlasses(reply)!!
        assertEquals(64, g.battery); assertTrue(g.charging)
        val cs = com.cortana.nungil.g2.PbWriter().uint(1, 1).uint(2, 7).message(3) { uint(1, 90); uint(3, 1); uint(4, 1) }.toByteArray()
        val c = com.cortana.nungil.g2.DeviceInfo.parseCase(cs)!!
        assertEquals(90, c.battery); assertTrue(c.lidOpen && c.glassesInCase && !c.charging)
    }

    @Test fun translatePageAndOpenAi() {
        val lines = listOf(Pages.TLine("Where is the station?", "역이 어디예요?", true), Pages.TLine("How long does it take?", "얼마나 걸려요?", false))
        val p = Pages.translate(now, "영어 → 한국어", "듣는 중", lines, "I think we", "제 생각엔", listOf(Batt(80), Batt(50), Batt(null)))
        val panel = p.texts.first { it.capture }.text
        assertTrue(panel.contains("▶ 역이 어디예요?") && panel.contains("▷ 얼마나 걸려요?") && panel.endsWith("▷ 제 생각엔…"))
        assertTrue(panel.lines().size <= p.texts.first { it.capture }.rows)
        assertEquals("""{"model":"m","instructions":"say \"hi\"\n","input":[{"type":"message","role":"user","content":[{"type":"input_text","text":"a\\b"}]}],"store":false}""",
            OpenAi.requestBody("m", "say \"hi\"\n", "a\\b"))
        // 묻는 말은 메시지 목록(ChatGPT 로그인 서버는 글 하나를 받지 않는다: "Input must be a list")
        @Suppress("UNCHECKED_CAST")
        val body = Json.parse(OpenAi.requestBody("gpt-6.2-astra", "짧게 답해", "오늘 날씨 \"어떻지\"\n", stream = true)) as Map<String, Any?>
        @Suppress("UNCHECKED_CAST")
        val input = body["input"] as List<Map<String, Any?>>
        assertEquals(1, input.size); assertEquals("user", input[0]["role"]); assertEquals("message", input[0]["type"])
        assertEquals(listOf(mapOf("type" to "input_text", "text" to "오늘 날씨 \"어떻지\"\n")), input[0]["content"])
        assertEquals("짧게 답해", body["instructions"]); assertEquals(false, body["store"]); assertEquals(true, body["stream"]); assertEquals("gpt-6.2-astra", body["model"])
        assertEquals("안녕하세요", OpenAi.outputText("""{"id":"r","output":[{"type":"reasoning","summary":[]},{"type":"message","content":[{"type":"output_text","text":"안녕하세요","annotations":[]}]}]}"""))
        assertEquals("hi", OpenAi.outputText("""{"output_text":"hi"}"""))
    }

    @Test fun oauthHelpers() {
        // 파이썬 hashlib로 계산한 값과 같아야 한다
        assertEquals("bwWFMyPfdG9qreDhH2lmftFx_dFeLDalzcT1gb_j68g", Oauth.challenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r7wW1gFWFOEjXk"))
        val q = Oauth.query("GET /auth/callback?code=ab%2Fc&state=x%20y&client_id=oaiapp_1 HTTP/1.1")
        assertEquals("ab/c", q["code"]); assertEquals("x y", q["state"]); assertEquals("oaiapp_1", q["client_id"])
        assertEquals("a=1%202&b=%26", Oauth.form("a" to "1 2", "b" to "&"))
        // JWT 서명 확인: 키를 만들어 서명하고 JWKS로 검증
        val kp = java.security.KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val pub = kp.public as java.security.interfaces.RSAPublicKey
        val b = java.util.Base64.getUrlEncoder().withoutPadding()
        fun u(x: java.math.BigInteger) = b.encodeToString(x.toByteArray().let { if (it[0] == 0.toByte()) it.copyOfRange(1, it.size) else it })
        val jwks = """{"keys":[{"kty":"RSA","kid":"k1","n":"${u(pub.modulus)}","e":"${u(pub.publicExponent)}"}]}"""
        val h = b.encodeToString("""{"alg":"RS256","kid":"k1"}""".toByteArray())
        val c = b.encodeToString("""{"iss":"https://auth.openai.com","aud":"oaiapp_1","exp":2000000000,"nonce":"n1","email":"a@b.c"}""".toByteArray())
        val sig = java.security.Signature.getInstance("SHA256withRSA").run { initSign(kp.private); update("$h.$c".toByteArray()); sign() }
        val jwt = Oauth.decodeJwt("$h.$c.${b.encodeToString(sig)}")
        assertEquals(null, Oauth.checkIdToken(jwt, jwks, "https://auth.openai.com", "oaiapp_1", "n1", 1_800_000_000))
        assertEquals("ID 토큰 nonce가 다름", Oauth.checkIdToken(jwt, jwks, "https://auth.openai.com", "oaiapp_1", "n2", 1_800_000_000))
        val bad = Oauth.decodeJwt("$h.${b.encodeToString("""{"iss":"x"}""".toByteArray())}.${b.encodeToString(sig)}")
        assertEquals("ID 토큰 서명이 맞지 않음", Oauth.checkIdToken(bad, jwks, "https://auth.openai.com", "oaiapp_1", "n1", 1_800_000_000))
        // SSE
        val sse = Oauth.Sse()
        val lines = listOf("event: response.output_text.delta", "data: {\"type\":\"response.output_text.delta\",\"delta\":\"안녕\"}", "",
            "data: {\"type\":\"response.output_text.delta\",\"delta\":\"하세요\"}", "", "event: response.completed", "data: {\"type\":\"response.completed\",\"response\":{}}", "")
        assertEquals("안녕하세요" to null, Oauth.collect(lines.asSequence().mapNotNull { sse.line(it) }))
        val failed = listOf("data: {\"type\":\"response.failed\",\"response\":{\"error\":{\"code\":\"subscription_sharing_usage_limit_exceeded\"}}}", "")
        assertEquals(null to "subscription_sharing_usage_limit_exceeded", Oauth.collect(failed.asSequence().mapNotNull { Oauth.Sse().let { s2 -> null } ?: sse.line(it) }))
        assertEquals(listOf("gpt-6.2-sol", "gpt-6.1-mini"), Oauth.listModels("""{"data":[{"id":"gpt-6.2-sol","visibility":"list"},{"id":"x-hidden","visibility":"hide"},{"id":"gpt-6.1-mini"}]}"""))
        assertEquals(listOf("gpt-5", "gpt-5-mini"), Oauth.listModels("""{"models":[{"slug":"gpt-5"},{"slug":"gpt-5-mini"},{"slug":"gpt-5"},{"slug":"secret","visibility":"hide"}]}"""))
        assertEquals("gpt-6.1-mini", Oauth.pickFast(listOf("gpt-6.2-sol", "gpt-6.1-mini")))
        assertTrue(OpenAi.requestBody("m", "i", "x", stream = true).endsWith(",\"store\":false,\"stream\":true}"))
    }
    @Test fun googleTasksParse() {
        val lists = GTasks.parseLists("""{"kind":"tasks#taskLists","items":[{"id":"L1","title":"내 할 일"},{"id":"L2","title":"연구"}]}""")
        assertEquals(listOf("L1", "L2"), lists.map { it.id })
        val t = GTasks.parseTasks("""{"items":[
          {"id":"a","title":"논문 리비전","status":"needsAction","due":"2026-12-09T00:00:00.000Z"},
          {"id":"b","title":"끝난 일","status":"completed"},
          {"id":"c","title":"","status":"needsAction"},
          {"id":"d","title":"숨김","status":"completed","hidden":true}],"nextPageToken":"P2"}""")
        assertEquals(listOf("a", "b"), t.map { it.id })
        assertEquals(java.time.LocalDate.of(2026, 12, 9), t[0].due)
        assertTrue(t[1].done)
        assertEquals("P2", GTasks.nextPage("""{"nextPageToken":"P2"}"""))
        assertEquals("{\"title\":\"장보기\",\"due\":\"2026-12-10T00:00:00.000Z\"}", GTasks.newTaskBody("장보기", java.time.LocalDate.of(2026, 12, 10)))
        assertEquals("{\"status\":\"needsAction\",\"completed\":null}", GTasks.statusBody(false))
    }
    @Test fun recordPage() {
        val r = Pages.Rec(true, "both", true, 192_000, -20.0, true, listOf("오늘 회의 안건은 세 가지입니다", "첫째 예산"), "둘째", "듣는 중", "x.md")
        val p = Pages.record(now, r, listOf(Batt(80), Batt(60), Batt(null)), "◐ 04:00")
        assertTrue(p.texts.first { it.name == "rec_head" }.text.startsWith("● 녹음 · 소리+받아쓰기"))
        assertTrue(p.texts.first { it.capture }.text.endsWith("둘째…"))
        assertTrue(p.images.first { it.name == "rec_time" }.w <= 196)
        assertEquals("▁▂▃▄▅▆▁▁", Pages.levelBar(-15.0))
    }

    @Test fun homeCards() {
        val bat = listOf(Batt(80), Batt(60), Batt(null))
        val p = Pages.home(now, mapOf("카톡" to 2), null,
            Pages.Panel("messages", "메시지", "카톡 2", listOf(Pages.labeled("홍길동", "카톡", Pages.CARD_INNER), "  오늘 회의 몇 시에 하나요?")), bat, "◐ 04:00", null, 2, 2, 9)
        val panel = p.texts.first { it.capture }
        val lines = panel.text.lines()
        println(panel.text)
        // 머리 두 줄: 그림 자리만큼 들여 쓴 제목(오른쪽 끝에 카드 위치)과 한 줄 요약, 그 아래 가로줄
        assertTrue(lines[0].trimStart().startsWith("메시지") && lines[0].endsWith("3/9"))
        assertEquals("카톡 2", lines[1].trim())
        assertTrue(lines[2].isNotEmpty() && lines[2].all { it == '─' })
        assertEquals(panel.innerW, G2Font.width(lines[2]))                              // 가로줄이 글 폭을 꼭 채운다 → 오른쪽 끝에 맞춘 값과 같은 자리에서 끝난다
        assertTrue(G2Font.width(lines[0]) in (panel.innerW - 4)..panel.innerW && G2Font.width(lines[3]) in (panel.innerW - 4)..panel.innerW)
        assertTrue(panel.x >= 196 + 4 && panel.x + panel.w <= 576)                       // 왼쪽 기둥(196px)과 겹치지 않는다
        assertTrue(lines[3].startsWith("홍길동") && lines[3].endsWith("카톡") && lines[4].startsWith("  오늘"))
        assertTrue(lines.size <= panel.rows && lines.all { G2Font.width(it) <= panel.innerW })
        assertEquals(panel.innerW, Pages.CARD_INNER); assertEquals(panel.rows, Pages.CARD_ROWS)
        // 머리 그림: 판 안, 머리 두 줄 높이. 제목·요약은 그림 오른쪽에서 시작한다(겹치지 않는다)
        val icon = p.images.first { it.name == "d_icon" }
        assertEquals(CardIcons.SIZE, icon.w); assertEquals(CardIcons.SIZE, icon.h)
        assertTrue(icon.x > panel.x && icon.y > panel.y && icon.y + icon.h <= panel.y + 2 + 12 + 2 * G2Font.lineHeight + 2)
        val indent = G2Font.width(lines[0].takeWhile { it == ' ' })
        assertEquals(indent, G2Font.width(lines[1].takeWhile { it == ' ' }))
        assertTrue(panel.x + 2 + 12 + indent >= icon.x + icon.w + 8)
        assertEquals(Pages.CARD_SUB_W, panel.innerW - indent)
        // 카드만 바뀌면 배치는 같다(글과 머리 그림만 바뀌어 깜빡임 없음)
        val q = Pages.home(now, mapOf("카톡" to 2), null, Pages.Panel("todos", "할 일", "1개 남음", listOf("□ 장보기")), bat, "◐ 04:00", null, 2, 1, 9)
        assertEquals(p.layoutKey, q.layoutKey)
        assertTrue(icon.bitmap.fingerprint() != q.images.first { it.name == "d_icon" }.bitmap.fingerprint())
        assertTrue(q.texts.first { it.capture }.text.lines()[0].endsWith("2/9"))
        // 카드 위치를 모르면(시험·미리보기) 제목만
        assertEquals("할 일", Pages.home(now, emptyMap(), null, Pages.Panel("todos", "할 일", "", listOf("□ 장보기"))).texts.first { it.capture }.text.lines()[0].trim())
        val m = Pages.menuLines((1..20).map { "항목 $it" }, 10, 6, 320)
        assertEquals(6, m.size)
        assertTrue(m.any { it.startsWith("▶ 항목 11") })
    }

    @Test fun tmapNoticeAndHomeStatus() {
        val a = TmapNotice.parse(listOf("건국대학교", "350m 앞 우회전", "남은 거리 12.4km · 도착 18:42", null))
        assertEquals("18:42", a.eta); assertEquals(12.4, a.remainKm); assertEquals(350, a.nextDistM)
        assertEquals("350m 앞 우회전", a.next); assertEquals(Arrows.Kind.RIGHT, TmapNotice.turnKind(a.next))
        val b = TmapNotice.parse(listOf("T map 길안내 중", "1시간 5분 남음", "오후 7:30 도착"))
        assertEquals(65, b.remainMin); assertEquals("7:30", b.eta)
        val p = Pages.home(now, mapOf("카톡" to 2, "문자" to 1), null, Pages.Panel("todos", "할 일", "1개 남음", listOf("□ 장보기")), null, null, Pages.Weather("서울특별시 광진구", "3° 맑음", 0), 2)
        val st = p.texts.first { it.name == "d_status" }.text
        assertTrue(st.startsWith("서울특별시 광진구\n3° 맑음\n"))
        assertEquals("일정 2개 있음", st.lines()[2]); assertEquals("메시지 3개 있음", st.lines()[3])
    }

    @Test fun cardIconsAndFull() {
        val bat = listOf(Batt(80), Batt(60), Batt(null))
        val keys = listOf("events", "todos", "messages", "music", "move", "timer", "translate", "record", "prompter", "notice")
        // 카드마다 다른 그림, 모두 56x56(조각 하나로 보낸다), 빈 그림 없음
        val icons = keys.map { CardIcons.of(it, 8) }
        assertEquals(keys.size, icons.map { it.fingerprint() }.toSet().size)
        icons.forEach { b ->
            assertEquals(CardIcons.SIZE, b.w); assertEquals(CardIcons.SIZE, b.h)
            assertEquals(1, fragments(b))
            assertTrue(b.px.count { it.toInt() != 0 } > 200)
        }
        assertTrue(CardIcons.of("events", 8).fingerprint() != CardIcons.of("events", 9).fingerprint())     // 달력에는 오늘 날짜
        assertTrue(CardIcons.of("timer") === CardIcons.of("timer"))                                        // 한 번 그린 그림은 다시 쓴다
        assertTrue(CardIcons.of("없는 이름").px.all { it.toInt() == 0 })
        // 홈 화면의 그림은 넷까지(시계·날씨·배터리·카드 그림): 카드 위치는 그림(점) 대신 제목 줄의 "2/9"로
        val p = Pages.home(now, emptyMap(), null, Pages.Panel("todos", "할 일", "1개 남음", listOf("□ 장보기")), bat, null, Pages.Weather("광진구", "3°", 3), 1, 1, 9)
        assertEquals(listOf("d_clock", "d_wx", "bat", "d_icon"), p.images.map { it.name })
        inside(p)
        val f = Pages.full("◆ 메시지", "3/12", Pages.menuLines((1..12).map { "메시지 $it" }, 2, Pages.FULL_ROWS, Pages.FULL_INNER), "탭: 자세히", bat)
        val body = f.texts.first { it.capture }
        assertTrue(body.text.lines().size <= body.rows)
        assertTrue(body.text.lines().last().trim() == "탭: 자세히")
        assertTrue(f.texts.first { it.name == "f_head" }.text.endsWith("3/12"))
    }

    /** 한 화면 안의 컨테이너 번호·이름은 글·그림을 통틀어 하나씩만: 겹치면 안경이 그림을 엉뚱한 상자에 넣다가 멈춘다 */
    private fun allPages(): Map<String, Page> {
        val bat = listOf(Batt(80), Batt(60, true), Batt(null))
        val wx = Pages.Weather("서울특별시 광진구", "7° 흐림", 3)
        val np = NowPlaying("밤편지", "아이유", 200_000, 10_000, true, "yt")
        val out = LinkedHashMap<String, Page>()
        out["blank"] = Pages.blank()
        out["daily"] = Pages.daily(now, listOf(CalEvent("미팅", now.withHour(16), false)), listOf(Todo("1", "논문", due = today)), mapOf("카톡" to 3), np, bat, "◐ 04:32")
        out["messages"] = Pages.messages("◆ 메시지  카톡 3", "본문", bat, "◐ 04:32")
        out["music"] = Pages.music(np, listOf(Lrc.Line(0, "첫 줄"), Lrc.Line(5000, "둘째 줄")), "", bat, "◐ 04:32")
        out["music-none"] = Pages.music(null, null, "가사 없음", bat)
        out["drive-old"] = Pages.drive(now, Pages.Drive(62, 340, "역삼로로 우회전", Arrows.Kind.RIGHT, "14:37", 21.4, "서울 강남구 역삼동", 2, "강남역"), bat, "◐ 04:32")
        out["timer"] = Pages.timer(now, Pages.Timer(300_000, 272_000, true, false, "라면"), bat)
        out["translate"] = Pages.translate(now, "영어 → 한국어", "듣는 중", listOf(Pages.TLine("Hi", "안녕", true)), "I think", "제 생각엔", bat, "◐ 04:32")
        out["record"] = Pages.record(now, Pages.Rec(true, "both", true, 192_000, -20.0, true, listOf("첫째"), "둘째", "듣는 중", "x.md"), bat, "◐ 04:00")
        out["home"] = Pages.home(now, mapOf("카톡" to 2), np, Pages.Panel("todos", "할 일", "1개 남음", listOf("□ 장보기")), bat, "◐ 04:00", wx, 2, 1, 9)
        out["home-bare"] = Pages.home(now, emptyMap(), null, Pages.Panel("todos", "할 일", "", listOf("□ 장보기")))
        sampleCards().forEachIndexed { i, c -> out["home-card-${c.icon}"] = Pages.home(now, mapOf("카톡" to 2), np, c, bat, null, wx, 2, i, 9) }
        // 운전: 목적지 없음 / 목적지만(경로 받기 전) / 길안내 중(m, km) / 세 자리 속도
        out["drive-idle"] = Pages.driveHome(now, Pages.Drive(0, null, null, Arrows.Kind.NONE, null, null, "광진구", 1, null), bat, null, wx)
        out["drive-wait"] = Pages.driveHome(now, Pages.Drive(null, null, null, Arrows.Kind.NONE, null, null, null, null, "대관령주막"), bat, null, wx)
        out["drive-nav-m"] = Pages.driveHome(now, Pages.Drive(62, 350, "우회전", Arrows.Kind.RIGHT, "18:42", 12.4, "광진구 능동로", 1, "건국대"), bat, "◐ 04:00", wx)
        out["drive-nav-km"] = Pages.driveHome(now, Pages.Drive(108, 12_300, "고속도로 진입", Arrows.Kind.STRAIGHT, "00:12", 110.2, null, null, "대관령주막", true), bat, null, wx)
        out["drive-nav-nobat"] = Pages.driveHome(now, Pages.Drive(7, 40, "좌회전", Arrows.Kind.LEFT, "18:42", 0.4, "광진구", 0, "집"), null, null, null)
        for (i in 0..2) out["chooser$i"] = Pages.moveChooser(i, bat, "◐ 04:00")
        out["move-walk"] = Pages.moveHome(now, Pages.Move("걷기", 754_000, 1240.0, "7'30\"/km", 1650, 8200, 4.8), bat, null, wx)
        out["move-walk-nav"] = Pages.moveHome(now, Pages.Move("걷기", 754_000, 1240.0, "7'30\"/km", 1650, 8200, 4.8), bat, null, wx.copy(rain = "16시 비 70%"),
            Pages.Drive(4, 120, "횡단보도 건너 좌회전", Arrows.Kind.LEFT, "14:25", 0.8, "광진구 능동로", 1, "건대입구역", remainMin = 12, modeTitle = "걷기"))
        out["move-bike"] = Pages.moveHome(now, Pages.Move("자전거", 754_000, 12_400.0, "18.2km/h", null, null, 21.3), null, "◐ 04:00", null)
        out["move-bike-nav"] = Pages.moveHome(now, Pages.Move("자전거", 754_000, 12_400.0, "18.2km/h", null, null, 21.3), bat, "◐ 04:00", wx,
            Pages.Drive(18, 450, "한강공원 방면 우회전", Arrows.Kind.RIGHT, "14:40", 5.2, "광진구 자양동", 1, "뚝섬한강공원", remainMin = 21, modeTitle = "자전거"))
        out["full"] = Pages.full("◆ 메시지", "3/12", listOf("메시지 1", "메시지 2"), "탭: 자세히", bat, "◐ 04:00")
        // "헤이 이븐" 비서: 듣는 중·생각하는 중·답·길안내 후보
        for (v in voiceViews()) out["assistant-${v.phase}"] = voicePage(v)
        // 새 메시지 알림(홈 판·운전 화면 안·화면 전체), 경로 다시 찾는 중, 녹음 대기·소리만·거슬러 보기
        val note = Pages.Notice("카톡", "홍길동", "오늘 회의 몇 시에 하나요? 자료는 미리 보내 주세요")
        out["home-notice"] = Pages.home(now, mapOf("카톡" to 2), np, Pages.noticePanel(note), bat, null, wx, 2, 1, 9)
        out["notice-page"] = Pages.noticePage(note, bat, "◐ 04:00")
        out["drive-notice"] = Pages.driveHome(now, Pages.Drive(62, 350, "우회전", Arrows.Kind.RIGHT, "18:42", 12.4, "광진구 능동로", 1, "건국대"), bat, null, wx, note)
        out["drive-idle-notice"] = Pages.driveHome(now, Pages.Drive(0, null, null, Arrows.Kind.NONE, null, null, "광진구", 1, null), bat, null, wx, note)
        out["drive-reroute"] = Pages.driveHome(now, Pages.Drive(47, 800, "좌회전", Arrows.Kind.LEFT, "18:42", 12.4, "광진구 능동로", 1, "건국대", true), bat, null, wx)
        out["record-idle"] = Pages.record(now, Pages.Rec(false, "both", true, 0, -60.0, false, emptyList(), "", "저장함", "x.md"), bat)
        out["record-audio"] = Pages.record(now, Pages.Rec(true, "audio", false, 65_000, -20.0, true, emptyList(), "", "", "x.wav"), bat)
        out["record-back"] = Pages.record(now, Pages.Rec(true, "both", true, 192_000, -20.0, true, (1..20).map { "받아쓴 문장 ${it}번입니다 조금 길게 써서 줄이 넘어가게" }, "", "", "x.md", viewEnd = 12), bat)
        return out
    }

    @Test fun containerIdsAndNamesAreUniquePerPage() {
        val bad = ArrayList<String>()
        for ((name, p) in allPages()) {
            val ids = p.texts.map { it.id to it.name } + p.images.map { it.id to it.name }
            ids.groupBy { it.first }.filter { it.value.size > 1 }.forEach { (id, who) -> bad += "$name: 번호 $id = ${who.map { it.second }}" }
            ids.groupBy { it.second }.filter { it.value.size > 1 }.forEach { (n, _) -> bad += "$name: 이름 $n 중복" }
            assertEquals("$name: 입력을 받는 상자", 1, p.texts.count { it.capture })
            inside(p)
        }
        assertTrue(bad.joinToString("\n"), bad.isEmpty())
    }

    private fun inside(p: Page) {
        assertTrue(p.images.size <= 4 && p.texts.size <= 8)
        p.texts.forEach { assertTrue(it.x >= 0 && it.y >= 0 && it.x + it.w <= 576 && it.y + it.h <= 288) }
        p.images.forEach { assertTrue(it.x >= 0 && it.y >= 0 && it.x + it.w <= 576 && it.y + it.h <= 288 && it.w in 20..288 && it.h in 20..144) }
    }
    @Test fun driveMoveLayouts() {
        val bat = listOf(Batt(80), Batt(60), Batt(null))
        val wx = Pages.Weather("서울특별시 광진구", "7° 흐림", 3)
        val nav = Pages.driveHome(now, Pages.Drive(62, 350, "우회전", Arrows.Kind.RIGHT, "18:42", 12.4, "광진구 능동로", 1, "건국대"), bat, null, wx)
        inside(nav)
        assertTrue(nav.images.any { it.name == "v_arrow" } && nav.images.any { it.name == "v_next" } && nav.images.any { it.name == "v_speed" } && nav.images.any { it.name == "bat" && it.y + it.h == 288 })
        val idle = Pages.driveHome(now, Pages.Drive(0, null, null, Arrows.Kind.NONE, null, null, "광진구", 1, null), bat, null, wx)
        inside(idle)
        for (i in 0..2) inside(Pages.moveChooser(i, bat))
        inside(Pages.moveHome(now, Pages.Move("걷기", 754_000, 1240.0, "7'30\"/km", 1650, 8200, 4.8), bat, null, wx))
        val h = Pages.home(now, mapOf("카톡" to 1), null, Cards.events(now, emptyList()), bat, null, wx, 0, 0, 9)
        inside(h)
        assertTrue(h.images.any { it.name == "d_wx" })
    }

    // ───────────── 운전 화면: 숫자가 달라져도 배치(상자 크기·자리)는 그대로 ─────────────
    private val bat3 = listOf(Batt(80), Batt(60), Batt(null))
    private val wxS = Pages.Weather("서울특별시 광진구", "7° 흐림", 3)
    private fun nav(speed: Int?, dist: Int?, kind: Arrows.Kind = Arrows.Kind.RIGHT, off: Boolean = false, notice: Pages.Notice? = null) =
        Pages.driveHome(now, Pages.Drive(speed, dist, "우회전", kind, "18:42", 12.4, "광진구 능동로", 1, "건국대", off), bat3, null, wxS, notice)
    private fun fragments(b: Bitmap4) = (b.toBmp().size + 3799) / 3800

    @Test fun driveLayoutStaysWhenNumbersChange() {
        val base = nav(62, 350)
        // 예전에는 9↔10, 99↔100km/h, 90↔100m, 9.9↔10km, 거리 있음↔없음마다 배치가 달라져서 안경이 화면을 통째로 다시 만들었다
        for (s in listOf(null, 0, 9, 10, 99, 100, 180)) for (d in listOf(null, 0, 90, 100, 990, 1000, 9_900, 10_000, 99_900, 123_000))
            assertEquals("속도 $s, 거리 $d", base.layoutKey, nav(s, d).layoutKey)
        for (k in Arrows.Kind.values()) assertEquals(base.layoutKey, nav(62, 350, k).layoutKey)
        assertEquals(base.layoutKey, nav(47, 800, Arrows.Kind.LEFT, off = true).layoutKey)
        assertEquals(base.layoutKey, nav(47, 800, notice = Pages.Notice("카톡", "홍길동", "안녕하세요")).layoutKey)
        inside(base)
        // 목적지가 없을 때도 속도 자릿수와 상관없이 같은 배치
        fun idle(s: Int?) = Pages.driveHome(now, Pages.Drive(s, null, null, Arrows.Kind.NONE, null, null, "광진구", 1, null), bat3, null, wxS)
        assertEquals(idle(0).layoutKey, idle(120).layoutKey)
        // 방향·거리 그림을 속도보다 먼저 보낸다
        assertEquals(listOf("v_arrow", "v_next", "v_speed", "bat"), base.images.map { it.name })
        // 한 번에 보내는 양(BMP 조각 수): 속도 3, 거리 2
        assertEquals(3, fragments(base.images.first { it.name == "v_speed" }.bitmap))
        assertEquals(2, fragments(base.images.first { it.name == "v_next" }.bitmap))
        // 숫자가 같으면 그림도 같다(다시 안 보냄), 다르면 다르다
        fun fp(p: Page, n: String) = p.images.first { it.name == n }.bitmap.fingerprint()
        assertEquals(fp(nav(62, 350), "v_next"), fp(nav(70, 380), "v_next"))      // 350m와 380m는 둘 다 "350"
        assertTrue(fp(nav(62, 350), "v_next") != fp(nav(62, 290), "v_next"))
        assertTrue(fp(nav(62, 350), "v_speed") != fp(nav(63, 350), "v_speed"))
        // 세 자리 속도도 상자 안에 다 들어간다(오른쪽 끝 열까지 그려짐, 왼쪽이 잘리지 않음)
        val wide = nav(188, 350).images.first { it.name == "v_speed" }.bitmap
        assertTrue(wide.bounds()!![0] >= 0 && wide.bounds()!![2] < wide.w && wide.bounds()!![3] < wide.h)
    }

    @Test fun driveGuidanceUsesTwoLines() {
        fun page(text: String?, notice: Pages.Notice? = null) =
            Pages.driveHome(now, Pages.Drive(47, 350, text, Arrows.Kind.LEFT, "18:42", 12.4, "광진구 능동로 120", 1, "건국대"), bat3, null, wxS, notice)
        fun rows(text: String?, notice: Pages.Notice? = null) = page(text, notice).texts.first { it.name == "v_panel" }.text.lines()
        val inner = page("좌회전").texts.first { it.name == "v_panel" }.innerW
        // 한 줄에 안 들어가는 안내 문장: 두 줄에 나눠 끝까지 보인다(예전에는 한 줄에서 …으로 잘렸다)
        val mid = "역삼역 에서 좌회전 후 논현로 을 따라 1.2km 이동"
        assertTrue(G2Font.width(mid) > inner)
        val l = rows(mid)
        assertEquals(9, l.size)
        assertEquals(mid, l[6] + " " + l[7]); assertTrue(l[6].isNotBlank() && l[7].isNotBlank() && !l[7].endsWith("…"))
        val addr = Pages.labeled("현재 위치", "광진구 능동로 120", inner)
        assertTrue(addr.startsWith("현재 위치  ") && addr.endsWith("  광진구 능동로 120"))
        assertEquals(addr, l[8])
        // 짧은 문장: 첫 줄에만 쓰고 둘째 줄은 비운다. 현재 위치는 제자리(마지막 줄)
        assertEquals(listOf("좌회전", "", addr), rows("좌회전").subList(6, 9))
        assertEquals(listOf("안내 준비 중", "", addr), rows(null).subList(6, 9))
        // 두 줄로도 모자라면 둘째 줄 끝만 …
        val long = "강변북로 을 따라 구리, 강변북로 방면으로 오른쪽 방향 후 동부간선도로 을 따라 3.4km 이동"
        val g = rows(long)
        assertEquals(9, g.size); assertTrue(!g[6].endsWith("…") && g[7].endsWith("…"))
        assertTrue(g.all { G2Font.width(it) <= inner })
        assertTrue(long.startsWith(g[6] + " " + g[7].dropLast(1)))
        assertEquals(addr, g[8])
        // 띄어쓰기 없는 긴 말도 글자 단위로 나눠 두 줄에
        val glued = "가나다라마바사아자차카타파하".repeat(2)
        assertEquals(glued, rows(glued)[6] + rows(glued)[7])
        // 문장 길이가 달라져도 배치는 그대로다(안경이 화면을 다시 만들지 않는다)
        for (t in listOf(mid, long, glued, null)) assertEquals(page("좌회전").layoutKey, page(t).layoutKey)
        // 화살표·거리·단위는 안내 줄(패널 일곱째 줄) 위에서 끝난다
        val p = page(mid); val row7 = 4 + 12 + 6 * G2Font.lineHeight
        assertTrue(p.images.filter { it.name == "v_arrow" || it.name == "v_next" }.all { it.y + it.bitmap.h <= row7 })
        assertTrue(p.texts.first { it.name == "v_unit" }.let { it.y + it.h <= row7 })
        assertEquals(132, p.images.first { it.name == "v_arrow" }.bitmap.w)
        assertEquals(2, fragments(p.images.first { it.name == "v_next" }.bitmap))
        inside(p)
        // 경로를 벗어났을 때의 안내도 같은 자리에
        val off = Pages.driveHome(now, Pages.Drive(47, 350, mid, Arrows.Kind.LEFT, "18:42", 12.4, "광진구 능동로 120", 1, "건국대", true, "경로 벗어남 · 조금 더 가면 다시 찾아요"), bat3, null, wxS)
        assertEquals(listOf("경로 벗어남 · 조금 더 가면 다시 찾아요", "", addr), off.texts.first { it.name == "v_panel" }.text.lines().subList(6, 9))
        // 길안내 중 새 메시지: 안내 두 줄은 그대로 두고 목적지 줄과 주소 줄만 빌린다
        val n = rows(mid, Pages.Notice("카톡", "홍길동", "어디쯤이야?"))
        assertEquals(l.subList(6, 8), n.subList(6, 8)); assertTrue(n[0].contains("카톡 홍길동") && n[8].contains("어디쯤이야?"))
    }

    @Test fun driveSpeedColumnAndCardLabels() {
        val t = LocalDateTime.of(2026, 12, 9, 13, 40)
        fun drive(min: Int? = 22, km: Double? = 12.4, eta: String? = "14:02", off: Boolean = false, problem: String? = null, dest: String? = "건국대", gps: String? = "37.54071, 127.07935",
                  text: String? = "좌회전", addr: String? = "광진구 능동로 120") = Pages.Drive(47, 350, text, Arrows.Kind.LEFT, eta, km, addr, 1, dest, off, problem, min, gps)
        fun page(d: Pages.Drive, overlay: String? = null, notice: Pages.Notice? = null) = Pages.driveHome(t, d, bat3, overlay, wxS, notice)
        fun box(p: Page, n: String) = p.texts.first { it.name == n }
        val lw = 196 - 8
        /** 값이 오른쪽 끝에 붙었는지: 줄 폭이 자리(w)를 넘지 않으면서 빈칸 하나(5px) 안쪽까지 찼다 */
        fun rightAligned(line: String, w: Int) = G2Font.width(line) <= w && G2Font.width(line) > w - G2Font.width(" ")
        val p = page(drive())
        // 맨 위: 날짜와 시각을 숫자로. 날짜는 왼쪽, 시각은 오른쪽 끝
        val date = box(p, "d_date").text
        assertTrue(date.startsWith("2026-12-09  ") && date.endsWith("  13:40") && rightAligned(date, lw))
        // 속도 아래 네 줄: 단위, 남은 거리, 남은 시간, 도착(도착지 표시와 함께). 항목은 왼쪽, 값은 오른쪽 끝
        val st = box(p, "d_status").text.lines()
        assertEquals(4, st.size)
        assertEquals("km/h", st[0].trim()); assertTrue(st[0].startsWith("   ") && rightAligned(st[0], lw))
        assertTrue(st[1].startsWith("남은 거리 ") && st[1].endsWith(" 12.4km") && rightAligned(st[1], lw))
        assertTrue(st[2].startsWith("남은 시간 ") && st[2].endsWith(" 22분") && rightAligned(st[2], lw))
        assertTrue(st[3].startsWith("◎ 도착: ") && st[3].endsWith(" 14:02") && rightAligned(st[3], lw))
        assertTrue(st.none { it.contains("광진구") })                                  // 지역 이름은 길안내 중에는 보이지 않는다
        assertTrue(box(page(drive(min = 82)), "d_status").text.lines()[2].endsWith(" 1시간 22분"))
        assertEquals("2시간", Pages.durationText(120)); assertEquals("0분", Pages.durationText(0)); assertEquals("59분", Pages.durationText(59)); assertEquals("10시간 5분", Pages.durationText(605))
        assertTrue(box(page(drive(min = 605, km = 1234.5)), "d_status").text.lines().all { G2Font.width(it) <= lw })
        // 아직 모르는 값은 -
        val unknown = box(page(drive(min = null, km = null, eta = null)), "d_status").text.lines()
        assertTrue(unknown[1].endsWith(" -") && unknown[2].endsWith(" -") && unknown[3].endsWith(" -") && unknown[2].startsWith("남은 시간") && unknown[3].startsWith("◎ 도착:"))
        // 경로를 벗어났을 때는 마지막 줄(도착 시각 자리)에 그 사정을 보인다
        val offSt = box(page(drive(off = true, problem = "경로 벗어남 · 조금 더 가면 다시 찾아요")), "d_status").text.lines()
        assertEquals("▲ 경로 벗어남", offSt[3]); assertTrue(offSt[2].startsWith("남은 시간 "))
        assertEquals("▲ 경로 다시 찾는 중", box(page(drive(off = true)), "d_status").text.lines()[3])
        // 목적지가 없을 때: 단위 아래에 지역·날씨(예전 그대로)
        val idle = page(drive(dest = null, min = null, km = null, eta = null))
        assertEquals(listOf("km/h", "서울특별시 광진구", "7° 흐림", ""), box(idle, "d_status").text.lines().map { it.trim() })
        // 속도 그림 · 네 줄 · 배터리 그림이 서로 겹치지 않는다
        val speed = p.images.first { it.name == "v_speed" }; val stBox = box(p, "d_status"); val bat = p.images.first { it.name == "bat" }
        assertTrue(box(p, "d_date").let { it.y + it.h } <= speed.y && speed.y + speed.bitmap.h <= stBox.y && stBox.y + stBox.h <= bat.y)
        assertEquals(3, fragments(speed.bitmap))
        inside(p); inside(idle)
        // 녹음·타이머 표시가 있으면 날짜 자리에
        val rec = box(page(drive(), overlay = "● 03:12"), "d_date").text
        assertTrue(rec.startsWith("● 03:12 ") && rec.endsWith(" 13:40") && rightAligned(rec, lw))
        // 오전·오후로 보는 설정이면 연도를 빼서 한 줄에 맞춘다
        Pages.hour24 = false
        try {
            val d12 = box(page(drive()), "d_date").text
            assertTrue(d12, d12.startsWith("12-09 ") && d12.endsWith(" 오후 1:40") && G2Font.width(d12) <= lw)
        } finally { Pages.hour24 = true }

        // 카드: 맨 위는 "목적지" + 이름, 맨 아래는 "현재 위치" + 주소(값은 오른쪽 끝). 안내가 한 줄이면 그 아래 줄은 비운다
        val inner = box(p, "v_panel").innerW
        val card = box(p, "v_panel").text.lines()
        assertEquals(9, card.size)
        assertTrue(card[0].startsWith("목적지  ") && card[0].endsWith("  건국대") && rightAligned(card[0], inner))
        assertEquals("좌회전", card[6]); assertEquals("", card[7])
        assertTrue(card[8].startsWith("현재 위치  ") && card[8].endsWith("  광진구 능동로 120") && rightAligned(card[8], inner))
        assertTrue(card.none { it.startsWith("GPS") })
        // 안내가 두 줄이면 두 줄을 다 쓴다
        val two = box(page(drive(text = "역삼역 에서 좌회전 후 논현로 을 따라 1.2km 이동")), "v_panel").text.lines()
        assertTrue(two.size == 9 && two[6].isNotBlank() && two[7].isNotBlank() && two[8].startsWith("현재 위치"))
        // 목적지 이름이나 주소가 길 때(항목 이름은 그대로 두고 값을 줄인다)
        val longDest = box(page(drive(dest = "서울특별시 광진구 능동로 120 건국대학교 새천년관 대공연장")), "v_panel").text.lines()[0]
        assertTrue(longDest.startsWith("목적지 ") && longDest.endsWith("…") && G2Font.width(longDest) <= inner)
        val longAddr = box(page(drive(addr = "경기도 성남시 분당구 판교역로 235 에이치스퀘어 엔동")), "v_panel").text.lines()[8]
        assertTrue(longAddr.startsWith("현재 위치 ") && longAddr.endsWith("…") && G2Font.width(longAddr) <= inner)
        // 새 메시지가 오면 맨 윗줄(보낸 곳·사람)과 맨 아랫줄(내용)만 메시지로, 안내 줄은 그대로
        val msg = box(page(drive(), notice = Pages.Notice("카톡", "홍길동", "어디쯤이야?")), "v_panel").text.lines()
        assertEquals("● 카톡 홍길동", msg[0]); assertEquals("어디쯤이야?", msg[8]); assertEquals(card.subList(6, 8), msg.subList(6, 8))
        // 목적지가 없을 때의 카드에도 GPS와 현재 위치
        val idleCard = box(idle, "v_panel").text.lines()
        assertEquals(9, idleCard.size)
        assertTrue(idleCard[6].startsWith("GPS  ") && idleCard[7].startsWith("현재 위치  ") && idleCard[8].contains("탭: 다시"))
        // 글이 달라져도 배치는 그대로(화면을 다시 만들지 않는다)
        for (d in listOf(drive(min = 82), drive(min = null, km = null, eta = null), drive(off = true), drive(gps = null), drive(text = "역삼역 에서 좌회전 후 논현로 을 따라 1.2km 이동")))
            assertEquals(p.layoutKey, page(d).layoutKey)
        assertEquals(p.layoutKey, page(drive(), overlay = "● 03:12").layoutKey)
    }

    @Test fun driveRerouteHidesOldGuidance() {
        val p = nav(47, 800, Arrows.Kind.LEFT, off = true)
        assertTrue(p.images.first { it.name == "v_arrow" }.bitmap.bounds() == null)     // 예전 화살표는 지운다
        assertTrue(p.images.first { it.name == "v_next" }.bitmap.bounds() == null)      // 예전 거리도
        assertTrue(p.texts.first { it.name == "v_unit" }.text.isBlank())
        assertTrue(p.texts.first { it.name == "v_panel" }.text.contains("다시 찾는 중"))
        assertTrue(p.texts.first { it.name == "d_status" }.text.contains("경로 다시 찾는 중"))
        assertTrue(p.images.first { it.name == "v_speed" }.bitmap.bounds() != null)     // 속도는 계속 보인다
        // 길안내 중 새 메시지: 화살표·거리·안내 문장은 그대로, 목적지 줄과 주소 줄에 메시지
        val n = nav(47, 800, Arrows.Kind.LEFT, notice = Pages.Notice("카톡", "홍길동", "어디쯤이야?"))
        val lines = n.texts.first { it.name == "v_panel" }.text.lines()
        assertTrue(lines.first().contains("카톡 홍길동") && lines.last().contains("어디쯤이야?") && lines.any { it.contains("우회전") })
        assertTrue(n.images.first { it.name == "v_arrow" }.bitmap.bounds() != null)
    }

    @Test fun nextDistanceSteps() {
        assertEquals("0" to "m", Pages.nextDistParts(-5)); assertEquals("90" to "m", Pages.nextDistParts(95)); assertEquals("290" to "m", Pages.nextDistParts(299))
        assertEquals("300" to "m", Pages.nextDistParts(349)); assertEquals("950" to "m", Pages.nextDistParts(999))      // 300m부터는 50m 단위
        assertEquals("1.0" to "km", Pages.nextDistParts(1000)); assertEquals("1.1" to "km", Pages.nextDistParts(1050))
        assertEquals("9.9" to "km", Pages.nextDistParts(9_940)); assertEquals("10" to "km", Pages.nextDistParts(9_950))                // 10km부터는 1km 단위
        assertEquals("12" to "km", Pages.nextDistParts(12_340)); assertEquals("13" to "km", Pages.nextDistParts(12_500))
        assertEquals("100" to "km", Pages.nextDistParts(99_960)); assertEquals("123" to "km", Pages.nextDistParts(123_400))
    }

    // ───────────── 이동 고르기: 스와이프해도 그림은 그대로 ─────────────
    @Test fun chooserSwipeSendsNoImage() {
        val a = Pages.moveChooser(0, bat3); val b = Pages.moveChooser(2, bat3)
        assertEquals(a.layoutKey, b.layoutKey)
        assertEquals(a.images.map { it.bitmap.fingerprint() }, b.images.map { it.bitmap.fingerprint() })
        assertTrue(a.texts.first { it.name == "c_l0" }.text.contains("▶ 운전") && !a.texts.first { it.name == "c_l2" }.text.contains("▶"))
        assertTrue(b.texts.first { it.name == "c_l2" }.text.contains("▶ 자전거") && !b.texts.first { it.name == "c_l0" }.text.contains("▶"))
        val strip = a.images.first { it.name == "c_icons" }
        assertEquals(2, fragments(strip.bitmap))                       // 예전 288x112는 5조각
        inside(a)
        // 세 칸 모두에 그림이 있고, 각 그림은 제 칸(이름 글 상자) 안에 있다
        for (i in 0..2) {
            val label = a.texts.first { it.name == "c_l$i" }
            var lit = 0
            for (y in 0 until strip.h) for (x in 0 until strip.w) if (strip.bitmap[x, y] != 0 && strip.x + x in label.x until label.x + label.w) lit++
            assertTrue("칸 $i", lit > 300)
        }
    }

    // ───────────── TMAP 안내 번호 → 화살표 ─────────────
    @Test fun tmapTurnTypes() {
        // "그대로 직진"인 곳: 예전에는 11·51·103·106만 화살표가 있었다
        for (t in listOf(11, 51, 233, 103, 106, 113, 116, 119, 120, 121, 122, 130, 142, 54, 63))
            assertEquals("turnType $t", Arrows.Kind.STRAIGHT, Arrows.fromTmapTurnType(t))
        assertEquals(Arrows.Kind.LEFT, Arrows.fromTmapTurnType(12)); assertEquals(Arrows.Kind.RIGHT, Arrows.fromTmapTurnType(13))
        assertEquals(Arrows.Kind.UTURN, Arrows.fromTmapTurnType(14)); assertEquals(Arrows.Kind.SHARP_LEFT, Arrows.fromTmapTurnType(16))
        assertEquals(Arrows.Kind.SLIGHT_LEFT, Arrows.fromTmapTurnType(17)); assertEquals(Arrows.Kind.SLIGHT_RIGHT, Arrows.fromTmapTurnType(18))
        assertEquals(Arrows.Kind.SHARP_RIGHT, Arrows.fromTmapTurnType(19))
        for (t in listOf(101, 104, 111, 114, 117, 43, 53)) assertEquals("turnType $t", Arrows.Kind.SLIGHT_RIGHT, Arrows.fromTmapTurnType(t))
        for (t in listOf(102, 105, 112, 115, 118, 44, 52)) assertEquals("turnType $t", Arrows.Kind.SLIGHT_LEFT, Arrows.fromTmapTurnType(t))
        for (t in listOf(201, 203, 182, 183, 184, 189)) assertEquals("turnType $t", Arrows.Kind.ARRIVE, Arrows.fromTmapTurnType(t))
        // 번호만으로 방향을 모르면 안내 문장에서 찾는다
        assertEquals(Arrows.Kind.NONE, Arrows.fromTmapTurnType(15)); assertEquals(Arrows.Kind.NONE, Arrows.fromTmapTurnType(124))
        assertEquals(Arrows.Kind.STRAIGHT, Arrows.forGuide(999, "능동사거리에서 직진"))
        assertEquals(Arrows.Kind.SLIGHT_RIGHT, Arrows.forGuide(124, "고가도로 옆 오른쪽 도로"))
        assertEquals(Arrows.Kind.UTURN, Arrows.forGuide(-1, "U턴"))
        assertEquals(Arrows.Kind.NONE, Arrows.forGuide(15, "P턴"))
        assertEquals(Arrows.Kind.LEFT, Arrows.forGuide(12, "오른쪽 길이 보이면 좌회전"))    // 번호가 있으면 번호가 먼저
        // 화살표가 실제로 그려진다
        assertTrue(Arrows.drawFit(Arrows.Kind.STRAIGHT, 144).bounds() != null)
        // 알릴 것이 없는 지점
        for (t in listOf(0, 1, 4, 7, 150, 151, 191, 194)) assertTrue("turnType $t", Arrows.isPassThrough(t))
        for (t in listOf(-1, 11, 12, 119, 200, 201, 233)) assertTrue("turnType $t", !Arrows.isPassThrough(t))
    }

    @Test fun routeSkipsNoGuidancePoints() {
        // 출발 → 300m 앞 "안내없음"(4) → 600m 앞 급커브 주의(193) → 1km 앞 좌회전 → 도착
        val r = Tmap.parseRoute("""{"type":"FeatureCollection","features":[
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.0]},"properties":{"totalDistance":2000,"totalTime":240,"description":"출발","turnType":200}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.0],[127.0,37.0027],[127.0,37.0054],[127.0,37.009]]},"properties":{}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.0027]},"properties":{"description":"능동로 을 따라 300m 이동","turnType":4}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.0054]},"properties":{"description":"급커브","turnType":193}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.009]},"properties":{"description":"능동사거리 에서 좌회전","turnType":12}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.009],[126.9887,37.009]]},"properties":{}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[126.9887,37.009]},"properties":{"description":"도착","turnType":201}}]}""")
        val p = r.progress(37.0001, 127.0)
        assertEquals(12, p.next!!.turnType)                       // 안내없음·주의 지점이 진짜 회전을 가리지 않는다
        assertTrue(kotlin.math.abs(p.nextDistM!! - 990) < 20)
        // turnType이 아예 없는 지점은 버리지 않는다(문장으로 방향을 찾는다)
        val r2 = Tmap.parseRoute("""{"type":"FeatureCollection","features":[
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.0],[127.0,37.009]]},"properties":{}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.009]},"properties":{"description":"사거리에서 직진"}}]}""")
        val g = r2.progress(37.0001, 127.0).next!!
        assertEquals(Arrows.Kind.STRAIGHT, Arrows.forGuide(g.turnType, g.text))
    }

    // ───────────── 경로 이탈 판단 ─────────────
    @Test fun offRouteRules() {
        val r = Route(listOf(37.0 to 127.0, 37.009 to 127.0), emptyList(), 1000, 120)   // 북쪽으로 1km
        val lon10 = 0.0001125                                                           // 이 위도에서 경도 10m
        val on = r.progress(37.004, 127.0 + lon10)
        assertTrue(kotlin.math.abs(on.offRouteM - 10) < 2 && kotlin.math.abs(on.bearing!!) < 1)
        assertTrue(!Route.offRoute(on, 10f, 0f, 14f))
        assertTrue(!Route.offRoute(on, 10f, 90f, 14f))                                  // 길 위에서 방향만 다른 것은(차선 바꾸기·회전 중) 이탈이 아니다
        val far = r.progress(37.004, 127.0 + lon10 * 6)                                 // 60m 옆
        assertTrue(Route.offRoute(far, 10f, 0f, 14f))
        assertTrue(Route.offRoute(far, 10f, null, null))
        assertTrue(!Route.offRoute(far, 50f, 0f, 14f))                                  // 위치가 부정확하면 판단하지 않는다
        val mid = r.progress(37.004, 127.0 + lon10 * 4)                                 // 40m 옆
        assertTrue(!Route.offRoute(mid, 10f, 0f, 14f))                                  // 경로와 같은 방향이면 아직 아님
        assertTrue(Route.offRoute(mid, 10f, 90f, 14f))                                  // 경로와 엇갈려 달리면 일찍 알아챈다
        assertTrue(Route.offRoute(mid, 10f, 180f, 14f))
        assertTrue(!Route.offRoute(mid, 10f, 90f, 2f))                                  // 거의 서 있으면 방향을 믿지 않는다
        assertTrue(!Route.offRoute(mid, 10f, null, 14f))
        assertEquals(10.0, Route.angleDiff(355.0, 5.0), 1e-9); assertEquals(180.0, Route.angleDiff(90.0, 270.0), 1e-9)
        assertEquals(90.0, Route.bearing(37.0 to 127.0, 37.0 to 127.01), 0.1)
    }

    @Test fun speedFilterIgnoresJitter() {
        val f = SpeedFilter()
        assertEquals(59, f.feed(59))
        assertEquals(59, f.feed(60)); assertEquals(59, f.feed(59)); assertEquals(59, f.feed(60))    // ±1 흔들림은 그대로
        assertEquals(59, f.feed(60)); assertEquals(60, f.feed(60))                                  // 같은 값이 세 번 이어지면 바꾼다
        assertEquals(63, f.feed(63))                                                                // 2 이상 차이는 바로
        assertEquals(1, f.feed(1)); assertEquals(0, f.feed(0))                                      // 멈추면 바로 0
        assertEquals(null, f.feed(null)); assertEquals(5, f.feed(5))
        f.reset(); assertEquals(null, f.shown)
    }

    // ───────────── 녹음: 스와이프 = 내용 확인 ─────────────
    @Test fun recordingReview() {
        val md = "# 받아쓰기 2026년 12월 8일 23:10\n\n- [23:10:09] 회의를 시작하겠습니다\n- [23:10:20] ★ 표시\n- (끊김) 그리고\n\n\n## 정리 (ChatGPT)\n\n### 요약\n- **핵심** 하나\n"
        assertEquals("23:10 회의를 시작하겠습니다\n23:10 ★ 표시\n· (끊김) 그리고\n\n◆ 정리 (ChatGPT)\n\n■ 요약\n· 핵심 하나", Format.noteText(md))
        assertEquals("회의를 시작하겠습니다", Format.notePreview(md))
        assertEquals(null, Format.notePreview("# 받아쓰기 2026년 12월 8일 23:10\n\n"))
        assertEquals("12/8 23:10", Format.recStamp("2026-12-08 23-10-05 받아쓰기.md"))
        assertEquals("메모", Format.recStamp("메모.md"))
        assertEquals("2026-12-08 23-10-05", Format.recBase("2026-12-08 23-10-05 녹음.wav"))
        assertEquals("12/8 23:10 · 1:15 · 회의를 시작하겠습니다", Format.recLabel("2026-12-08 23-10-05 받아쓰기.md", 75, "회의를 시작하겠습니다"))
        assertEquals("12/8 23:10 · 0:10 · 소리만", Format.recLabel("2026-12-08 23-10-05 녹음.wav", 10, null))
        assertEquals("● 12/8 23:10 · 첫 문장", Format.recLabel("2026-12-08 23-10-05 받아쓰기.md", null, "첫 문장", recordingNow = true))

        // 대기·소리만: 스와이프는 지난 녹음 보기(방식 바꾸기가 아니다)
        val idle = Pages.record(now, Pages.Rec(false, "both", true, 0, -60.0, false, emptyList(), "", "저장함", "x.md"), bat3)
        assertTrue(idle.texts.first { it.capture }.text.contains("스와이프: 지난 녹음 보기") && !idle.plain().contains("방식 바꾸기"))
        val audio = Pages.Rec(true, "audio", true, 65_000, -20.0, true, emptyList(), "", "", "x.wav")
        assertTrue(Pages.record(now, audio, bat3).plain().contains("스와이프: 지난 녹음 보기"))
        assertEquals(null, Pages.recordScroll(audio, -1))

        // 받아쓰는 중: 위로 넘기면 앞 내용, 아래로 넘기면 지금 내용
        val live = Pages.Rec(true, "both", true, 192_000, -20.0, true, (1..20).map { "받아쓴 문장 ${it}번입니다 조금 길게 써서 줄이 넘어가게" }, "말하는 중", "", "x.md")
        val panel = { r: Pages.Rec -> Pages.record(now, r, bat3).texts.first { it.capture } }
        assertTrue(panel(live).text.endsWith("말하는 중…") && panel(live).text.contains("문장 20번"))
        val up = Pages.recordScroll(live, -1)!!
        val back = panel(live.copy(viewEnd = up))
        assertTrue(back.text.lines().size <= back.rows && back.text.lines().last().startsWith("▼") && !back.text.contains("문장 20번"))
        assertEquals(Pages.record(now, live, bat3).layoutKey, Pages.record(now, live.copy(viewEnd = up), bat3).layoutKey)
        val up2 = Pages.recordScroll(live.copy(viewEnd = up), -1)!!
        assertTrue(up2 < up)
        var e: Int? = up2; var guard = 0
        while (e != null && guard++ < 50) e = Pages.recordScroll(live.copy(viewEnd = e), -1).takeIf { it != e }   // 맨 위에서 멈춘다
        assertTrue(panel(live.copy(viewEnd = 0)).text.contains("문장 1번"))
        assertEquals(null, Pages.recordScroll(live.copy(viewEnd = up), 1))                      // 한 쪽 아래 = 다시 지금 내용
        // 짧으면 넘길 것이 없다
        assertEquals(null, Pages.recordScroll(live.copy(recent = listOf("한 줄"), partial = ""), -1))
    }

    // ───────────── 새 메시지 내용 띄우기 ─────────────
    @Test fun newMessageNotice() {
        val note = Pages.Notice("카톡", "홍길동", "오늘 회의 몇 시에 하나요? 자료는 미리 보내 주세요. 그리고 지난번에 말씀하신 도면도 같이 확인 부탁드립니다.")
        val card = Pages.home(now, mapOf("카톡" to 2), null, Cards.events(now, emptyList()), bat3, null, wxS, 0, 0, 9)
        val p = Pages.home(now, mapOf("카톡" to 2), null, Pages.noticePanel(note), bat3, null, wxS, 0, 0, 9)
        assertEquals(card.layoutKey, p.layoutKey)                                               // 글과 머리 그림만 바뀐다(깜빡임 없음)
        val panel = p.texts.first { it.name == "d_panel" }
        val lines = panel.text.lines()
        // 머리: 종 그림 + "새 메시지"(오른쪽 끝에 앱 이름) / 보낸 사람. 내용은 여러 줄, 맨 아래 조작 안내
        assertTrue(lines[0].trimStart().startsWith("새 메시지") && lines[0].endsWith("카톡"))
        assertEquals("홍길동", lines[1].trim())
        assertTrue(panel.text.contains("도면도") && lines.last().trim() == "오른쪽 탭: 자세히")
        assertTrue(lines.size <= panel.rows && lines.all { G2Font.width(it) <= panel.innerW })
        assertTrue(lines.drop(3).dropLast(1).count { it.isNotBlank() } >= 3)                    // 내용을 여러 줄로
        assertEquals(CardIcons.of("notice").fingerprint(), p.images.first { it.name == "d_icon" }.bitmap.fingerprint())
        assertTrue(card.images.first { it.name == "d_icon" }.bitmap.fingerprint() != CardIcons.of("notice").fingerprint())
        // 보낸 사람을 모르면 둘째 줄을 비운다(앱 이름은 제목 줄에 있다)
        val anon = Pages.home(now, emptyMap(), null, Pages.noticePanel(Pages.Notice("문자", "", "인증번호 123456")), bat3, null, wxS, 0, 0, 9).texts.first { it.name == "d_panel" }.text.lines()
        assertTrue(anon[0].endsWith("문자") && anon[1].isBlank() && anon[3] == "인증번호 123456")
        val full = Pages.noticePage(note, bat3, null)
        inside(full)
        assertTrue(full.texts.first { it.name == "f_head" }.text.contains("카톡") && full.texts.first { it.name == "f_body" }.text.contains("확인 부탁드립니다"))
    }

    // ───────────── 홈 카드 9개의 내용(Cards): 머리 그림 + 제목·요약, 항목 왼쪽·값 오른쪽 ─────────────
    private fun at(h: Int, m: Int) = now.withHour(h).withMinute(m)
    private val cardW get() = Pages.CARD_INNER
    private val sampleEvents get() = listOf(
        CalEvent("연구실 미팅", at(13, 30), false, at(15, 30)),          // 지금(14:02) 하고 있는 일정
        CalEvent("세미나", at(16, 0), false, at(17, 0)),
        CalEvent("학회 준비 통화", at(19, 30), false, at(20, 0)),
    )
    private val sampleTodos get() = listOf(
        Todo("1", "논문 수정본 제출", false, today.minusDays(1)), Todo("2", "시험 문제 출제", false, today),
        Todo("3", "명세서 검토", false, LocalDate.of(2026, 12, 12)), Todo("4", "장보기"),
    )
    private val sampleMsgs get() = listOf(
        Msg("a", "카톡", "홍길동", "오늘 회의 몇 시에 하나요?\n자료는 미리 보내 주세요", now), Msg("b", "문자", "", "인증번호 123456", now),
        Msg("c", "카톡", "김철수", "넵", now), Msg("d", "카톡", "넷째", "안 보임", now),
    )
    private val sampleDrive get() = Pages.Drive(62, 350, "우회전", Arrows.Kind.RIGHT, "18:42", 12.4, "광진구 능동로", 1, "건국대", remainMin = 82)
    private val sampleSong get() = NowPlaying("밤편지", "아이유", 253_000, 134_000, true, "yt")

    /** 카드 아홉 장(늘 같은 순서) */
    private fun sampleCards(): List<Pages.Panel> = listOf(
        Cards.events(now, sampleEvents),
        Cards.todos(today, sampleTodos),
        Cards.messages(mapOf("카톡" to 3, "문자" to 1), sampleMsgs),
        Cards.music(sampleSong, "가사 한 줄"),
        Cards.move(sampleDrive, null, 4215),
        Cards.timer(300_000, 300_000, false, false),
        Cards.translate("영어", "한국어", false, false, null),
        Cards.record(false, 0, "소리+받아쓰기", true, null),
        Cards.prompter(listOf("최종 발표", "학회 발표 15분")),
    )

    /** "항목      값" 줄 → (항목, 값) */
    private fun pair(l: String): Pair<String, String> = l.split(Regex(" {2,}")).let { it[0] to it.getOrElse(1) { "" } }
    /** 값이 오른쪽 끝에 붙어 있다(빈칸 하나가 5px이라 4px까지 모자랄 수 있다) */
    private fun flushRight(l: String) = G2Font.width(l) in (cardW - 4)..cardW
    /** 카드를 홈 화면에 올렸을 때 판의 글줄 */
    private fun shown(c: Pages.Panel): List<String> = Pages.home(now, emptyMap(), null, c, bat3, null, wxS, 0, 0, 9).texts.first { it.name == "d_panel" }.text.lines()

    @Test fun cardsFitThePanel() {
        assertEquals(6, Cards.ROWS)
        assertEquals(listOf("events", "todos", "messages", "music", "move", "timer", "translate", "record", "prompter"), sampleCards().map { it.icon })
        assertEquals(listOf("일정", "할 일", "메시지", "음악", "이동", "타이머", "번역", "녹음", "텔레프롬프터"), sampleCards().map { it.title })
        // 평소 모습: 줄임표로 잘린 글이 없다(정해 둔 안내 글이 판 폭에 다 들어간다). 긴 메시지 내용은 줄이므로 짧은 것으로 본다
        val usual = sampleCards().filter { it.icon != "messages" } + listOf(
            Cards.messages(mapOf("카톡" to 1), listOf(Msg("a", "카톡", "홍길동", "넵", now))),
            Cards.events(now, emptyList()), Cards.todos(today, emptyList()), Cards.messages(emptyMap(), emptyList()), Cards.music(null, null),
            Cards.move(null, null, 8200), Cards.move(null, null, null), Cards.timer(1_500_000, 754_000, true, false, "수업"), Cards.timer(300_000, 120_000, false, false),
            Cards.timer(300_000, 0, false, true), Cards.translate("한국어", "영어", true, false, null), Cards.record(true, 5_000, "소리만", false, null),
            Cards.prompter(emptyList()),
        )
        usual.forEach { c -> assertTrue("${c.icon}: ${c.lines}", (c.lines + c.sub).none { it.contains("…") }) }
        // 가장 긴 글을 넣어도: 여섯 줄 안, 줄마다 판 폭 안, 화면에 올렸을 때 빠지는 줄이 없다(글 상자 한도 안)
        val long = "아주 길어서 한 줄에 다 들어가지 않는 글입니다 정말로 길고 긴 글자들이 계속 이어집니다"
        val worst = listOf(
            Cards.events(at(0, 1), (1..12).map { CalEvent("$long $it", at(8 + it, 0), false, at(8 + it, 50)) } + CalEvent(long, at(0, 0), true)),
            Cards.events(now, listOf(CalEvent(long, at(13, 0), false, at(23, 30)))),
            Cards.todos(today, (1..30).map { Todo("$it", "$long $it", false, today.plusDays(it - 14L)) }),
            Cards.messages(mapOf("카톡" to 12, "문자" to 3, "텔레그램" to 7, "디스코드" to 9, "Gmail" to 4), (1..5).map { Msg("$it", "카카오톡 오픈채팅", long, "$long\n둘째 줄", now) }),
            Cards.music(NowPlaying(long, long, 0, 5_000, false, "yt"), long),
            Cards.music(NowPlaying(long, long, 36_000_000, 18_000_000, true, "yt"), long),
            Cards.move(Pages.Drive(162, 12_300, long, Arrows.Kind.RIGHT, "오후 11:42", 412.4, null, null, long, remainMin = 305), Cards.Activity("자전거", 7_300_000, 41_200.0, "18.2km/h"), 123_456),
            Cards.move(Pages.Drive(null, null, null, Arrows.Kind.NONE, null, null, null, null, "건국대", true), null, null),
            Cards.move(null, Cards.Activity("걷기", 754_000, 1240.0, null), null),
            Cards.timer(86_400_000, 86_399_000, true, false, long),
            Cards.translate(long, long, true, false, "$long $long $long $long"),
            Cards.record(true, 7_200_000, long, false, "$long $long $long $long"),
            Cards.prompter((1..20).map { "$long $it" }),
        )
        for (c in usual + worst) {
            val name = "${c.icon} / ${c.sub}"
            assertTrue(name, c.lines.size in 1..Cards.ROWS)
            assertTrue(name, c.lines.all { G2Font.width(it) <= cardW })
            assertTrue(name, G2Font.width(c.sub) <= Pages.CARD_SUB_W)
            assertTrue(name, c.pos.isEmpty() && c.footer.isEmpty() && !c.wrap)
            val lines = shown(c)
            assertEquals(name, c.lines, lines.drop(Pages.CARD_HEAD_ROWS))
            assertEquals(name, c.sub, lines[1].trim())
            assertTrue(name, lines.joinToString("\n").toByteArray().size <= Layout.MAX_BYTES)
        }
    }

    @Test fun eventsCard() {
        val c = Cards.events(now, sampleEvents + CalEvent("학회 등록 마감", at(0, 0), true) + CalEvent("끝난 일정", at(9, 0), false, at(10, 0)) + CalEvent("내일 일정", now.plusDays(1), false))
        assertEquals("오늘 4개 남음", c.sub)
        assertEquals(4, c.lines.size)
        // 시각 칸 + 제목 칸: 종일 → 지금 하는 일정(끝나는 시각) → 앞으로 있을 일정
        assertTrue(c.lines[0].startsWith("종일 ") && c.lines[0].endsWith(" 학회 등록 마감"))
        assertTrue(c.lines[1].startsWith("지금 ") && c.lines[1].endsWith(" 연구실 미팅 (~15:30)"))
        assertTrue(c.lines[2].startsWith("16:00 ") && c.lines[2].endsWith(" 세미나"))
        assertTrue(c.lines[3].startsWith("19:30 ") && c.lines[3].endsWith(" 학회 준비 통화"))
        // 제목 칸은 같은 자리에서 시작한다(빈칸 하나가 5px이라 조금 어긋날 수 있다)
        val xs = c.lines.map { l -> val i = l.indexOf(' '); G2Font.width(l.substring(0, i + l.substring(i).takeWhile { ch -> ch == ' ' }.length)) }
        assertTrue("$xs", xs.max() - xs.min() <= 4)
        // 제목이 길면 제목을 줄이고 끝나는 시각은 남긴다
        val long = Cards.events(now, listOf(CalEvent("아주 길어서 한 줄에 다 들어가지 않는 일정 제목입니다 정말로", at(13, 0), false, at(15, 30))))
        assertTrue(long.lines[0], long.lines[0].endsWith("… (~15:30)") && G2Font.width(long.lines[0]) <= cardW)
        // 여섯 개를 넘으면 다섯 줄 + 나머지 개수(오른쪽 끝)
        val many = Cards.events(at(8, 0), (9..18).map { CalEvent("수업 $it", at(it, 0), false, at(it, 50)) })
        assertEquals("오늘 10개 남음", many.sub); assertEquals(6, many.lines.size)
        assertTrue(many.lines[4].startsWith("13:00") && many.lines[5].trim() == "+5개 더" && flushRight(many.lines[5]))
        assertEquals(6, Cards.events(at(8, 0), (9..14).map { CalEvent("수업 $it", at(it, 0), false, at(it, 50)) }).lines.count { it.contains("수업") })
        val none = Cards.events(now, listOf(CalEvent("끝난 일정", at(9, 0), false, at(10, 0))))
        assertEquals("남은 일정 없음", none.sub); assertEquals(listOf("오늘 남은 일정이 없어요"), none.lines)
        // 12시간제(폰 앱 설정): 시각 칸이 넓어져도 줄은 판 폭 안
        Pages.hour24 = false
        try {
            val h12 = Cards.events(now, sampleEvents)
            assertTrue(h12.lines[1], h12.lines[1].startsWith("오후 4:00 ") && h12.lines[0].endsWith("(~오후 3:30)") && h12.lines.all { G2Font.width(it) <= cardW })
        } finally { Pages.hour24 = true }
    }

    @Test fun todosCard() {
        val c = Cards.todos(today, sampleTodos)
        assertEquals("4개 남음 · 지남 1 · 오늘 마감 1", c.sub)
        assertEquals(listOf("□ 논문 수정본 제출" to "지남", "□ 시험 문제 출제" to "오늘", "□ 명세서 검토" to "12/12"), c.lines.take(3).map(::pair))
        assertEquals("□ 장보기", c.lines[3])                                                     // 마감이 없으면 제목만
        assertTrue(c.lines.take(3).all(::flushRight))
        // 긴 제목은 마감 표시를 가리지 않게 줄인다
        val l = Cards.todos(today, listOf(Todo("1", "아주 길어서 한 줄에 다 들어가지 않는 할 일 제목입니다 정말로", false, today))).lines[0]
        assertTrue(l, l.startsWith("□ 아주 길어서") && l.contains("…") && l.endsWith(" 오늘") && flushRight(l))
        // 일곱 개부터는 다섯 줄 + 나머지 개수
        val many = Cards.todos(today, (1..9).map { Todo("$it", "할 일 $it") })
        assertEquals("9개 남음", many.sub); assertEquals("□ 할 일 5", many.lines[4]); assertEquals("+4개 더", many.lines[5].trim())
        assertEquals(6, Cards.todos(today, (1..6).map { Todo("$it", "할 일 $it") }).lines.count { it.startsWith("□") })
        // 요약이 길면 짧은 말로 바꾼다(줄임표를 쓰지 않는다)
        val busy = Cards.todos(today, (1..30).map { Todo("$it", "할 일", false, if (it <= 12) today.minusDays(1) else if (it <= 23) today else null) })
        assertEquals("30개 남음 · 지남 12 · 오늘 11", busy.sub)
        val done = Cards.todos(today, emptyList())
        assertEquals("모두 끝냄", done.sub); assertEquals(listOf("남은 할 일이 없어요"), done.lines)
    }

    @Test fun messagesCard() {
        val c = Cards.messages(mapOf("카톡" to 3, "문자" to 1, "메일" to 0), sampleMsgs)
        assertEquals("카톡 3 · 문자 1", c.sub)
        // 최근 셋: 보낸 사람(왼쪽) · 앱(오른쪽 끝), 그 아래 들여 쓴 내용 한 줄
        assertEquals(6, c.lines.size)
        assertEquals("홍길동" to "카톡", pair(c.lines[0])); assertTrue(flushRight(c.lines[0]))
        assertTrue(c.lines[1], c.lines[1].startsWith("  오늘 회의 몇 시에 하나요? 자료는") && G2Font.width(c.lines[1]) <= cardW)
        assertEquals("문자", c.lines[2]); assertEquals("  인증번호 123456", c.lines[3])        // 보낸 사람을 모르면 앱 이름만
        assertEquals("김철수" to "카톡", pair(c.lines[4])); assertEquals("  넵", c.lines[5])
        assertTrue(c.lines.none { it.contains("안 보임") })
        // 앱이 많아 요약이 길면 개수만
        assertEquals("새 메시지 35개", Cards.messages(mapOf("카톡" to 12, "문자" to 3, "텔레그램" to 7, "디스코드" to 9, "Gmail" to 4), sampleMsgs).sub)
        // 새 메시지는 없어도 받아 둔 메시지는 보인다
        val read = Cards.messages(mapOf("카톡" to 0), sampleMsgs)
        assertEquals("새 메시지 없음", read.sub); assertEquals(6, read.lines.size)
        val none = Cards.messages(emptyMap(), emptyList())
        assertEquals("새 메시지 없음", none.sub); assertEquals(listOf("받은 메시지가 없어요"), none.lines)
    }

    @Test fun musicCard() {
        val c = Cards.music(sampleSong, "가사 한 줄")
        assertEquals("재생 중", c.sub)
        assertEquals(listOf("밤편지", "아이유"), c.lines.take(2))
        // 막대는 판 폭을 채우고(가로줄과 같은 길이) 재생한 만큼 굵다. 그 아래 지난 시간(왼쪽) · 전체 시간(오른쪽 끝)
        val bar = c.lines[2]
        assertTrue(bar.all { it == '━' || it == '─' } && G2Font.width(bar) == G2Font.width(shown(c)[2]))
        assertEquals((bar.length * 134_000L / 253_000).toInt(), bar.count { it == '━' })
        assertEquals("2:14" to "4:13", pair(c.lines[3])); assertTrue(flushRight(c.lines[3]))
        assertEquals("", c.lines[4]); assertEquals("♪ 가사 한 줄", c.lines[5])
        assertEquals(4, Cards.music(sampleSong, null).lines.size)
        assertEquals(4, Cards.music(sampleSong, "  ").lines.size)
        assertEquals("멈춤", Cards.music(sampleSong.copy(playing = false), null).sub)
        // 길이를 모르는 곡: 막대 없이 지난 시간만
        assertEquals(listOf("밤편지", "아이유", "", "2:14"), Cards.music(sampleSong.copy(durationMs = 0), null).lines)
        assertEquals(bar.length, Cards.bar(10, 10).count { it == '━' }); assertEquals(bar.length, Cards.bar(5, 0).count { it == '─' })
        val none = Cards.music(null, null)
        assertEquals("재생 중인 곡 없음", none.sub); assertEquals("오른쪽 탭: 재생 화면", none.lines.last())
    }

    @Test fun moveCard() {
        val c = Cards.move(sampleDrive, null, 4215)
        assertEquals("운전 중", c.sub)
        assertEquals(listOf("목적지" to "건국대", "다음 안내" to "350m 앞 우회전", "남은 거리" to "12.4km", "남은 시간" to "1시간 22분", "도착" to "18:42", "오늘 걸음" to "4,215"), c.lines.map(::pair))
        assertTrue(c.lines.all(::flushRight))
        // 긴 안내는 값을 줄인다(항목 이름은 그대로)
        val far = Cards.move(sampleDrive.copy(nextDistanceM = 12_300, nextText = "오른쪽 방향, 강변북로 진입 후 왼쪽 차로를 유지하세요"), null, null)
        assertTrue(far.lines[1], Regex("^다음 안내 +12\\.3km 앞 오른쪽 방향.*…$").matches(far.lines[1]) && flushRight(far.lines[1]))
        // 경로를 벗어났을 때: 예전 경로의 다음 안내는 보이지 않는다
        val off = Cards.move(sampleDrive.copy(offRoute = true), null, null)
        assertEquals("경로 다시 찾는 중", off.sub); assertEquals("다음 안내" to "-", pair(off.lines[1])); assertEquals(5, off.lines.size)
        assertEquals("경로 벗어남", Cards.move(sampleDrive.copy(offRoute = true, problem = "조금 더 가면 다시 찾아요"), null, null).sub)
        // 경로를 받기 전: 모르는 값은 "-"
        val wait = Cards.move(Pages.Drive(null, null, null, Arrows.Kind.NONE, null, null, null, null, "대관령주막"), null, null)
        assertEquals(listOf("목적지" to "대관령주막", "다음 안내" to "-", "남은 거리" to "-", "남은 시간" to "-", "도착" to "-"), wait.lines.map(::pair))
        // 걷기·자전거 기록 중
        val walk = Cards.move(null, Cards.Activity("걷기", 754_000, 1240.0, "7'30\"/km"), 8200)
        assertEquals("걷기 기록 중", walk.sub)
        assertEquals(listOf("시간" to "12:34", "거리" to "1.24km", "빠르기" to "7'30\"/km", "오늘 걸음" to "8,200"), walk.lines.map(::pair))
        assertEquals("빠르기" to "-", pair(Cards.move(null, Cards.Activity("자전거", 5_000, 0.0, null), null).lines[2]))
        // 운전하면서 기록도 하는 중: 여섯 줄까지(운전 다섯 줄 + 기록 시간)
        val both = Cards.move(sampleDrive, Cards.Activity("자전거", 754_000, 1240.0, "18.2km/h"), 8200)
        assertEquals("운전 중 · 자전거 기록 중", both.sub); assertEquals(6, both.lines.size); assertEquals("자전거" to "12:34", pair(both.lines[5]))
        // 쉬는 중
        val idle = Cards.move(null, null, 8200)
        assertEquals("쉬는 중", idle.sub); assertEquals("오늘 걸음" to "8,200", pair(idle.lines[0])); assertEquals(listOf("", "오른쪽 탭: 운전 · 걷기 · 자전거"), idle.lines.drop(1))
        assertEquals(listOf("오른쪽 탭: 운전 · 걷기 · 자전거"), Cards.move(null, null, null).lines)
    }

    @Test fun timerCard() {
        val idle = Cards.timer(300_000, 300_000, false, false)
        assertEquals("05:00 · 대기", idle.sub)
        assertEquals(listOf("맞춘 시간" to "05:00", "상태" to "대기"), idle.lines.take(2).map(::pair))
        assertEquals(listOf("", "오른쪽 탭으로 열고, 한 번 더 탭하면 시작"), idle.lines.drop(2))
        // 가는 중: 이름(있을 때)·맞춘 시간·남은 시간·상태
        val run = Cards.timer(1_500_000, 754_000, true, false, "수업")
        assertEquals("12:34 · 가는 중", run.sub)
        assertEquals(listOf("이름" to "수업", "맞춘 시간" to "25:00", "남은 시간" to "12:34", "상태" to "가는 중"), run.lines.take(4).map(::pair))
        assertTrue(run.lines.take(4).all(::flushRight) && run.lines.last().endsWith("탭하면 멈춤"))
        val paused = Cards.timer(300_000, 120_000, false, false)
        assertEquals("02:00 · 멈춤", paused.sub); assertEquals("남은 시간" to "02:00", pair(paused.lines[1])); assertTrue(paused.lines.last().endsWith("탭하면 계속"))
        val done = Cards.timer(300_000, 0, false, true)
        assertEquals("끝났어요", done.sub); assertEquals("상태" to "끝남", pair(done.lines[1]))
        assertTrue(done.lines.none { it.startsWith("남은 시간") } && done.lines.last().endsWith("탭하면 닫기"))
    }

    @Test fun translateRecordPrompterCards() {
        // 번역
        val off = Cards.translate("영어", "한국어", false, false, null)
        assertEquals("영어 → 한국어", off.sub); assertEquals("상태" to "꺼짐", pair(off.lines[0])); assertEquals(listOf("", "오른쪽 탭으로 열면 듣기 시작"), off.lines.drop(1))
        val on = Cards.translate("영어", "한국어", true, false, "오늘 회의는 세 시에 시작합니다. 발표 자료는 미리 올려 두었습니다. 질문은 끝난 뒤에 받겠습니다.")
        assertEquals("상태" to "듣는 중", pair(on.lines[0]))
        assertTrue("${on.lines}", on.lines.size in 4..6 && on.lines[1].isEmpty() && on.lines[2].startsWith("오늘 회의는") && on.lines.last().endsWith("받겠습니다."))
        assertEquals("상태" to "멈춤", pair(Cards.translate("영어", "한국어", true, true, null).lines[0]))
        assertEquals("말소리를 기다리는 중", Cards.translate("영어", "한국어", true, false, " ").lines.last())
        // 녹음
        val rec = Cards.record(false, 0, "소리+받아쓰기", true, null)
        assertEquals("대기", rec.sub); assertEquals(listOf("방식" to "소리+받아쓰기", "마이크" to "안경"), rec.lines.take(2).map(::pair))
        assertEquals(listOf("", "오른쪽 탭으로 열고, 한 번 더 탭하면 녹음"), rec.lines.drop(2))
        val recOn = Cards.record(true, 72_000, "소리만", false, null)
        assertEquals("녹음 중 · 01:12", recOn.sub); assertEquals("마이크" to "폰", pair(recOn.lines[1])); assertTrue(recOn.lines.last().endsWith("탭하면 끝"))
        // 받아쓰는 중이면 방금 받아쓴 말의 마지막 세 줄
        val said = Cards.record(true, 72_000, "소리+받아쓰기", true, (1..12).joinToString(" ") { "받아쓴 말 ${it}번입니다" })
        assertEquals(6, said.lines.size); assertTrue(said.lines[2].isEmpty() && said.lines.last().endsWith("12번입니다"))
        // 대기 중에는 지난번에 받아쓴 말을 보이지 않는다
        assertTrue(Cards.record(false, 0, "소리+받아쓰기", true, "지난번에 받아쓴 말").lines.none { it.contains("지난번") })
        // 텔레프롬프터
        val pr = Cards.prompter(listOf("최종 발표", "학회 발표 15분"))
        assertEquals("원고 2개", pr.sub)
        assertTrue(pr.lines[0].startsWith("1 ") && pr.lines[0].endsWith(" 최종 발표") && pr.lines[1].startsWith("2 ") && pr.lines[1].endsWith(" 학회 발표 15분"))
        val many = Cards.prompter((1..8).map { "원고 $it" })
        assertEquals("원고 8개", many.sub); assertTrue(many.lines[4].endsWith(" 원고 5")); assertEquals("+3개 더", many.lines[5].trim())
        val none = Cards.prompter(emptyList())
        assertEquals("원고 없음", none.sub); assertEquals(listOf("폰 앱 노트 탭에서 원고를 넣으세요"), none.lines)
    }

    // ───────────── TMAP 앱 길안내 따라가기: 알림의 목적지 이름 → 장소 ─────────────
    @Test fun tmapNoticeDestination() {
        // 실제 TMAP 길안내 알림에서 본 모양: 제목 "경로주행", 내용 "출발한 곳 > 목적지"
        val a = TmapNotice.parse(listOf("경로주행", "서울 광진구 능동로 > 대관령주막", null))
        assertEquals("대관령주막", a.destination)
        assertEquals(null, a.eta); assertEquals(null, a.next)
        // 경유지가 있으면 마지막이 목적지. 가름표 둘레의 빈칸은 없어도 된다
        assertEquals("강릉역", TmapNotice.destinationOf(listOf("경로주행", "집 > 횡성휴게소 > 강릉역")))
        assertEquals("강릉역", TmapNotice.destinationOf(listOf("집>강릉역")))
        assertEquals("강남역 11번 출구", TmapNotice.destinationOf(listOf("경로주행", "내 위치 → 강남역 11번 출구")))
        assertEquals("건국대학교", TmapNotice.destinationOf(listOf("T map 길안내 중", "목적지: 건국대학교")))
        // 다음 안내 줄("350m 앞 …")이나 거리·시각만 있는 줄은 목적지로 보지 않는다
        assertEquals(null, TmapNotice.destinationOf(listOf("350m 앞 우회전 > 강변북로", "남은 거리 12.4km · 도착 18:42")))
        assertEquals(null, TmapNotice.destinationOf(listOf("경로주행", "집 > 12.4km")))
        assertEquals(null, TmapNotice.destinationOf(listOf("경로주행", "> 강릉역")))                 // 출발한 곳이 없는 줄은 믿지 않는다
        assertEquals(null, TmapNotice.destinationOf(listOf("TMAP", "새 버전이 나왔습니다")))
        assertEquals(null, TmapNotice.parse(listOf("건국대학교", "350m 앞 우회전", "남은 거리 12.4km · 도착 18:42", null)).destination)
        // 목적지와 다음 안내가 함께 있는 알림
        val b = TmapNotice.parse(listOf("회사 > 건국대학교", "350m 앞 우회전", "남은 거리 12.4km · 도착 18:42"))
        assertEquals("건국대학교", b.destination); assertEquals(350, b.nextDistM); assertEquals(12.4, b.remainKm); assertEquals("18:42", b.eta)
    }

    @Test fun tmapFollowChoosesPlace() {
        val here = 37.5407 to 127.0793
        fun poi(name: String, lat: Double, lon: Double, addr: String = "주소") = Tmap.Poi(name, addr, lat, lon)
        val inn = poi("대관령주막", 37.6870, 128.7190, "강원 평창군 대관령면")
        // 이름이 꼭 같은 곳이 한 군데 → 그곳(빈칸·대소문자·기호는 무시하고 견준다)
        val one = TmapFollow.choose("대관령주막", listOf(poi("대관령주막 주차장", 37.6871, 128.7192), inn, poi("대관령 양떼목장", 37.69, 128.75)))
        assertEquals(TmapFollow.Pick.One(inn), one)
        assertEquals(TmapFollow.Pick.One(inn), TmapFollow.choose("대관령 주막", listOf(inn)))
        assertEquals("starbucks건대점", TmapFollow.norm("Starbucks 건대점"))
        // 같은 이름이 같은 자리에 여러 번 올라 있으면(정문·주차장 입구) 하나로 본다
        val twin = TmapFollow.choose("대관령주막", listOf(inn, poi("대관령주막", 37.6872, 128.7195)))
        assertEquals(TmapFollow.Pick.One(inn), twin)
        // 같은 이름이 떨어진 여러 곳 → 스스로 정하지 않고 그 곳들을 후보로
        val a = poi("중앙공원", 37.50, 127.00); val b = poi("중앙공원", 35.10, 129.00)
        val many = TmapFollow.choose("중앙공원", listOf(a, b, poi("중앙공원 관리사무소", 37.5001, 127.0001)))
        assertEquals(TmapFollow.Pick.Ask(listOf(a, b)), many)
        // 알림에 남은 거리가 있으면 그 거리로 갈 수 없는 곳은 뺀다(직선으로 5km인 곳에 320km가 남았을 리 없고, 그 반대도 마찬가지)
        val near = poi("중앙공원", 37.58, 127.08); val far = poi("중앙공원", 35.10, 129.00)
        assertEquals(TmapFollow.Pick.One(near), TmapFollow.choose("중앙공원", listOf(far, near), remainKm = 6.2, here = here))
        assertEquals(TmapFollow.Pick.One(far), TmapFollow.choose("중앙공원", listOf(far, near), remainKm = 398.0, here = here))
        // 이름이 같은 곳이 하나뿐이어도 남은 거리와 맞지 않으면 다른 곳일 수 있다 → 후보로 묻는다
        assertEquals(TmapFollow.Pick.Ask(listOf(far)), TmapFollow.choose("중앙공원", listOf(far), remainKm = 6.2, here = here))
        // 꼭 맞는 이름이 없으면 찾은 곳들을 후보로(여덟 곳까지)
        val none = TmapFollow.choose("서울 광진구 능동로 120", (1..12).map { poi("건물 $it", 37.54, 127.07 + it * 0.001) })
        assertEquals(8, (none as TmapFollow.Pick.Ask).candidates.size)
        // "집" "회사"처럼 한두 글자 이름은 같은 이름의 가게가 있어도 스스로 정하지 않는다
        assertEquals(TmapFollow.Pick.Ask(listOf(poi("집", 37.1, 127.1))), TmapFollow.choose("집", listOf(poi("집", 37.1, 127.1))))
        assertEquals(TmapFollow.Pick.Ask(listOf(poi("회사", 37.1, 127.1))), TmapFollow.choose("회사", listOf(poi("회사", 37.1, 127.1))))
        assertEquals(TmapFollow.Pick.None, TmapFollow.choose("대관령주막", emptyList()))
    }

    @Test fun tmapPlacesAreRemembered() {
        val home = Tmap.Poi("래미안아파트 101동", "서울 광진구 능동로 1", 37.5407, 127.0793)
        val inn = Tmap.Poi("대관령주막", "강원 평창군 대관령면", 37.6870, 128.7190)
        var list = TmapFollow.remember(emptyList(), "집", home)
        list = TmapFollow.remember(list, "대관령주막", inn)
        assertEquals(listOf("대관령주막", "집"), list.map { it.first })                      // 새것이 앞
        // 글로 바꿨다가 되돌려도 그대로(좌표 포함)
        assertEquals(list, TmapFollow.decode(TmapFollow.encode(list)))
        assertEquals(home, TmapFollow.lookup(list, "집")); assertEquals(inn, TmapFollow.lookup(list, "대관령 주막")); assertEquals(null, TmapFollow.lookup(list, "회사"))
        // 같은 이름을 다시 정하면 바꾼다(다른 곳이에요 → 다시 고름)
        val other = Tmap.Poi("대관령주막 2호점", "강원 강릉시", 37.75, 128.87)
        list = TmapFollow.remember(list, "대관령 주막", other)
        assertEquals(2, list.size); assertEquals(other, TmapFollow.lookup(list, "대관령주막"))
        assertEquals(listOf("집"), TmapFollow.forget(list, "대관령주막").map { it.first })
        // 쉰 개를 넘으면 오래된 것부터 버린다. 이름에 탭·줄바꿈이 있어도 칸이 깨지지 않는다
        var big = emptyList<Pair<String, Tmap.Poi>>()
        for (i in 1..60) big = TmapFollow.remember(big, "곳 $i", inn)
        assertEquals(50, big.size); assertEquals("곳 60", big.first().first); assertEquals("곳 11", big.last().first)
        val odd = TmapFollow.remember(emptyList(), "이름\t둘째\n줄", Tmap.Poi("가\t나", "다\n라", 1.5, 2.5))
        assertEquals(listOf("이름 둘째 줄" to Tmap.Poi("가 나", "다 라", 1.5, 2.5)), TmapFollow.decode(TmapFollow.encode(odd)))
        assertEquals(emptyList<Pair<String, Tmap.Poi>>(), TmapFollow.decode("")); assertEquals(emptyList<Pair<String, Tmap.Poi>>(), TmapFollow.decode("깨진 줄\t1\t2"))
    }

    // ───────────── TMAP 호출 아끼기: 폰 GPS 위치로 판단 ─────────────
    @Test fun rerouteGateAsksOnlyAfterMoving() {
        val g = RerouteGate(); var t = 1_000_000L
        val lat = 37.0; val lon = 127.0; val m100 = 0.0009                // 위도 0.0009도 = 100m
        g.requested(t, lat, lon, reroute = false); g.succeeded()          // 처음 경로
        assertEquals(0, g.streak)
        assertTrue(!g.mayReroute(t + 5_000, lat, lon))                    // 지난 요청 뒤 8초 안에는 안 청한다
        assertTrue(g.mayReroute(t + 9_000, lat, lon))                     // 첫 이탈은 바로
        // 이어서 벗어날수록 지난번 청한 자리에서 더 멀리 가야 한다: 100 → 200 → 400 → 800 → 1000 → 1000
        var at = lat
        for (need in listOf(100, 200, 400, 800, 1000, 1000)) {
            t += 9_000; g.requested(t, at, lon, reroute = true); g.succeeded()
            assertEquals(need, g.needMoveM)
            assertTrue("제자리 ${need}m", !g.mayReroute(t + 600_000, at, lon))                              // 안 움직였으면 10분이 지나도 안 청한다
            assertTrue("${need}m 미만", !g.mayReroute(t + 600_000, at + m100 * (need - 20) / 100.0, lon))
            assertTrue("${need}m 이상", g.mayReroute(t + 9_000, at + m100 * (need + 20) / 100.0, lon))
            assertTrue("8초 안", !g.mayReroute(t + 3_000, at + m100 * (need + 20) / 100.0, lon))
            at += m100 * (need + 20) / 100.0
        }
        assertEquals(6, g.streak)
        // 경로 위에서 1분을 달리면 처음 기준으로. 그 사이에 한 번이라도 벗어나면 다시 센다
        g.seen(t, true); g.seen(t + 30_000, true); assertEquals(6, g.streak)
        g.seen(t + 40_000, false); g.seen(t + 50_000, true); g.seen(t + 100_000, true); assertEquals(6, g.streak)
        g.seen(t + 111_000, true); assertEquals(0, g.streak); assertEquals(0, g.needMoveM)
        // 실패(망 끊김 등): 거리와 상관없이 다시 청하되 20초 → 40초 → 80초 → 160초 → 160초
        t += 200_000
        for (wait in listOf(20_000L, 40_000L, 80_000L, 160_000L, 160_000L)) {
            g.requested(t, at, lon, reroute = true); g.failed()
            assertEquals(wait, g.retryWaitMs)
            assertTrue(!g.mayReroute(t + wait - 1_000, at + 1.0, lon))    // 멀리 갔어도 아직
            assertTrue(g.mayReroute(t + wait, at, lon))                   // 제자리여도 시간이 되면
            t += wait
        }
        assertEquals(0, g.streak)                                          // 실패한 요청은 벗어난 횟수로 치지 않는다
        g.requested(t, at, lon, reroute = true); g.succeeded()
        assertEquals(0L, g.retryWaitMs); assertEquals(1, g.streak)
        g.reset(); assertEquals(0, g.streak); assertTrue(g.mayReroute(t, at, lon))
    }

    @Test fun arrivalAndOffRoadStart() {
        val r = Route(listOf(37.0 to 127.0, 37.009 to 127.0), listOf(Route.Guide(37.009, 127.0, 201, "도착")), 1000, 120)
        val lon10 = 0.0001125
        // 주차장에서 출발: 경로를 받았을 때 이미 80m 떨어져 있었으면 그만큼은 벗어난 것으로 치지 않는다
        val lot = r.progress(37.001, 127.0 + lon10 * 8)
        assertTrue(Route.offRoute(lot, 10f, 0f, 3f))
        assertTrue(!Route.offRoute(lot, 10f, 0f, 3f, slackM = 80.0))
        assertTrue(!Route.offRoute(lot, 10f, 90f, 6f, slackM = 80.0))                                       // 엇갈린 방향이어도 110m(30+80) 안이면 아님
        assertTrue(Route.offRoute(r.progress(37.001, 127.0 + lon10 * 14), 10f, 0f, 3f, slackM = 80.0))      // 140m > 50+80
        assertTrue(Route.offRoute(r.progress(37.001, 127.0 + lon10 * 12), 10f, 90f, 6f, slackM = 80.0))     // 120m > 30+80, 엇갈림
        // 도착: 경로 끝 40m 안(경로선 가까이)
        assertTrue(Route.arrived(r.progress(37.0088, 127.0), 22.0, false))
        assertTrue(!Route.arrived(r.progress(37.008, 127.0), 111.0, false))
        // 끝을 지나쳐 멀어진 경우: 남은 거리는 0이지만 경로선에서 멀다 → 그냥은 도착이 아니고, 벗어난 것으로 확인되면 "목적지 부근"으로 끝낸다
        val past = r.progress(37.0098, 127.0)
        assertTrue(past.remainM < 1 && past.offRouteM > 80)
        assertTrue(!Route.arrived(past, 89.0, false)); assertTrue(Route.arrived(past, 89.0, true))
        // 목적지에서 먼 곳에서 벗어난 것은 도착이 아니다(경로를 다시 찾아야 한다)
        assertTrue(!Route.arrived(r.progress(37.004, 127.0 + lon10 * 8), 560.0, true))
        assertTrue(!Route.arrived(r.progress(37.004, 127.0 + lon10 * 8), 160.0, true))
        assertTrue(Route.arrived(r.progress(37.0080, 127.0 + lon10 * 8), 140.0, true))
    }

    // ───────────── 같은 길을 되돌아오거나 스스로 가로지르는 경로(유턴·P턴) ─────────────
    /** 비스듬한 길을 따라 m미터, 오른쪽으로 side미터인 점 */
    private fun slant(m: Double, side: Double = 0.0): Pair<Double, Double> {
        val n10 = 0.00009; val e10 = 0.0001125
        return (37.0 + n10 * m / 10.0 * 0.8 - n10 * side / 10.0 * 0.6) to (127.0 + e10 * m / 10.0 * 0.6 + e10 * side / 10.0 * 0.8)
    }

    @Test fun uturnRouteStaysOnTheSideBeingDriven() {
        // 600m 갔다가 유턴해서 같은 길로 300m 돌아와 도착(목적지가 길 건너편). 가는 선과 오는 선이 겹친다
        val out = (0..12).map { slant(it * 50.0) }
        val back = listOf(575.0, 520.0, 441.0, 380.0, 300.0).map { slant(it) }
        val uturn = Route.Guide(out.last().first, out.last().second, 14, "유턴")
        val end = Route.Guide(back.last().first, back.last().second, 201, "도착")
        val hdOut = Route.bearing(slant(0.0), slant(100.0)); val hdBack = (hdOut + 180) % 360
        for (withHeading in listOf(false, true)) {
            val r = Route(out + back, listOf(uturn, end), 900, 180)
            val rnd = java.util.Random(11)
            // "도착"은 돌아오는 쪽 끝에 있다(예전에는 가는 쪽 300m 지점에 붙어서 유턴보다 먼저 나왔다)
            val first = r.progress(slant(280.0).first, slant(280.0).second, if (withHeading) hdOut else null)
            assertEquals("유턴", first.next!!.text); assertEquals(320.0, first.nextDistM!!, 3.0); assertEquals(620.0, first.remainM, 3.0)
            var m = 0.0
            while (m < 590) {                                    // 가는 길: 좌우 ±8m 흔들려도 돌아오는 구간으로 건너뛰지 않는다
                val q = slant(m, (rnd.nextDouble() * 2 - 1) * 8)
                val p = r.progress(q.first, q.second, if (withHeading) hdOut else null)
                assertEquals("가는 길 ${m}m(방향 $withHeading)", m, p.alongM, 12.0)
                assertEquals("유턴", p.next?.text)
                assertTrue(!Route.arrived(p, Route.dist(q, back.last()), false, if (withHeading) hdOut else null))   // 목적지 건너편을 지나갈 때 도착으로 보지 않는다
                m += 7
            }
            r.progress(slant(600.0).first, slant(600.0).second, if (withHeading) hdOut else null)             // 유턴 지점
            m = 593.0
            var arrivedFrom = -1.0
            while (m >= 300) {                                   // 돌아오는 길: 같은 선 위지만 경로 위 거리는 계속 늘어난다
                val q = slant(m, (rnd.nextDouble() * 2 - 1) * 8)
                val p = r.progress(q.first, q.second, if (withHeading) hdBack else null)
                assertEquals("오는 길 ${m}m(방향 $withHeading)", 1200 - m, p.alongM, 12.0)
                if (m < 580 && m > 325) assertEquals("도착", p.next?.text)
                if (arrivedFrom < 0 && Route.arrived(p, Route.dist(q, back.last()), false, if (withHeading) hdBack else null)) arrivedFrom = m
                m -= 7
            }
            assertEquals(338.0, arrivedFrom, 12.0)               // 끝 40m 앞부터 도착
        }
        // 정해진 곳보다 일찍 유턴했을 때: 방향이 바뀐 것을 보고 돌아오는 구간으로 옮겨 간다
        val r = Route(out + back, listOf(uturn, end), 900, 180)
        r.progress(slant(400.0).first, slant(400.0).second, hdOut)
        assertEquals(400.0, r.progress(slant(407.0).first, slant(407.0).second, hdOut).alongM, 12.0)
        assertEquals(800.0, r.progress(slant(400.0).first, slant(400.0).second, hdBack).alongM, 5.0)
        // 가는 선과 오는 선이 따로 그려진 길(8m 떨어짐)에서 위치가 건너편 선 쪽으로 쏠려도(10m), 달리는 방향이 맞는 쪽을 고른다
        val back2 = listOf(600.0, 575.0, 520.0, 441.0, 380.0, 300.0).map { slant(it, 8.0) }
        val r2 = Route(out + back2, listOf(uturn, Route.Guide(back2.last().first, back2.last().second, 201, "도착")), 908, 180)
        var m = 0.0
        while (m < 590) { val q = slant(m, 10.0); assertEquals(m, r2.progress(q.first, q.second, hdOut).alongM, 12.0); m += 9 }
    }

    @Test fun tmapGuidesFollowResponseOrder() {
        // TMAP 응답: 선 → 안내 지점 → 선 … 순서. 북쪽으로 200m 가서 유턴, 같은 길로 100m 돌아와 도착
        val r = Tmap.parseRoute("""{"type":"FeatureCollection","features":[
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.0]},"properties":{"totalDistance":300,"totalTime":60,"turnType":200,"description":"출발"}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.0],[127.0,37.0009],[127.0,37.0018]]},"properties":{}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.0018]},"properties":{"turnType":14,"description":"유턴"}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.0018],[127.0,37.0009]]},"properties":{}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.0009]},"properties":{"turnType":201,"description":"도착"}}]}""")
        val p = r.progress(37.0005, 127.0, 0.0)                  // 출발해서 55m: 목적지(100m 지점) 건너편을 아직 지나기 전
        assertEquals("유턴", p.next!!.text); assertEquals(145.0, p.nextDistM!!, 3.0); assertEquals(245.0, p.remainM, 3.0)
        val q = r.progress(37.0010, 127.0, 0.0)                  // 목적지 건너편을 막 지남(111m): 아직 190m 남았다
        assertEquals("유턴", q.next!!.text); assertEquals(189.0, q.remainM, 3.0)
        assertTrue(!Route.arrived(q, 11.0, false, 0.0))
        val b = r.progress(37.0012, 127.0, 180.0)                // 유턴하고 돌아오는 중: 도착 33m 앞
        assertEquals("도착", b.next!!.text); assertEquals(33.0, b.nextDistM!!, 3.0)
        assertTrue(Route.arrived(b, 33.0, false, 180.0))
    }

    @Test fun selfCrossingRouteDoesNotJumpAhead() {
        // P턴(좌회전 대신 우회전 세 번): 북쪽으로 네거리(200m 지점)를 지나 300m에서 우회전 → 100m → 우회전 → 100m → 우회전 → 서쪽으로 네거리를 건넌다
        fun pt(n: Double, e: Double) = (37.0 + 0.00009 * n / 10.0) to (127.0 + 0.0001125 * e / 10.0)
        val line = ArrayList<Pair<Double, Double>>()
        for (i in 0..10) line += pt(i * 30.0, 0.0)
        for (i in 1..10) line += pt(300.0, i * 10.0)
        for (i in 1..10) line += pt(300.0 - i * 10.0, 100.0)
        for (i in 1..30) line += pt(200.0, 100.0 - i * 10.0)
        val guides = listOf(Route.Guide(pt(300.0, 0.0).first, pt(300.0, 0.0).second, 13, "우회전"), Route.Guide(pt(300.0, 100.0).first, pt(300.0, 100.0).second, 13, "우회전"),
            Route.Guide(pt(200.0, 100.0).first, pt(200.0, 100.0).second, 13, "우회전"), Route.Guide(line.last().first, line.last().second, 201, "도착"))
        for (seed in 1L..40L) for (withHeading in listOf(false, true)) {
            val r = Route(line, guides, 800, 160)
            val rnd = java.util.Random(seed)
            var north = 100.0
            while (north < 300) {                                // 네거리를 처음(북쪽으로) 지나간다: 나중에 서쪽으로 지나갈 구간으로 건너뛰면 안 된다
                val q = pt(north, (rnd.nextDouble() * 2 - 1) * 4)
                val p = r.progress(q.first, q.second, if (withHeading) 0.0 else null)
                assertEquals("seed $seed ${north}m", north, p.alongM, 8.0)
                assertTrue(!Route.offRoute(p, 8f, 0f, 12f))      // 예전에는 여기서 경로 이탈로 보고 경로를 다시 청하는 일이 있었다
                north += 8 + rnd.nextInt(8)
            }
            // 돌아 나와서 네거리를 서쪽으로 건널 때는 그 구간에 맞는다
            for (e in listOf(40.0, 10.0, 0.0, -10.0, -40.0)) {
                if (e == 40.0) for (k in 0..9) { val w = pt(300.0, k * 10.0); r.progress(w.first, w.second, if (withHeading) 90.0 else null) }
                if (e == 40.0) for (k in 0..9) { val w = pt(300.0 - k * 10.0, 100.0); r.progress(w.first, w.second, if (withHeading) 180.0 else null) }
                val q = pt(200.0 + (rnd.nextDouble() * 2 - 1) * 4, e)
                assertEquals("seed $seed 서쪽 $e", 500.0 + (100 - e), r.progress(q.first, q.second, if (withHeading) 270.0 else null).alongM, 8.0)
            }
        }
    }

    @Test fun matchingStillFollowsRealJumps() {
        val r = Route((0..100).map { slant(it * 50.0) }, listOf(Route.Guide(slant(5000.0).first, slant(5000.0).second, 201, "도착")), 5000, 600)
        val hd = Route.bearing(slant(0.0), slant(100.0))
        assertEquals(100.0, r.progress(slant(100.0).first, slant(100.0).second, hd).alongM, 1.0)
        // 터널을 지나 2km 앞에서 다시 잡힘 → 그 자리로
        val far = r.progress(slant(2100.0, 5.0).first, slant(2100.0, 5.0).second, hd)
        assertEquals(2100.0, far.alongM, 1.0); assertEquals(5.0, far.offRouteM, 0.5)
        // 한 번에 훨씬 더 멀리(찾는 범위 밖) → 전체에서 다시 찾는다
        assertEquals(4900.0, r.progress(slant(4900.0).first, slant(4900.0).second, hd).alongM, 1.0)
        // 되돌아감(유턴해서 반대로 달림): 방향이 반대여도 가까운 구간을 따라간다. 경로에서 떨어진 거리는 실제 거리 그대로
        val backHd = (hd + 180) % 360
        assertEquals(4850.0, r.progress(slant(4850.0).first, slant(4850.0).second, backHd).alongM, 31.0)
        assertEquals(4800.0, r.progress(slant(4800.0).first, slant(4800.0).second, backHd).alongM, 1.0)
        val off = r.progress(slant(4700.0, 60.0).first, slant(4700.0, 60.0).second, backHd)
        assertEquals(60.0, off.offRouteM, 0.5)
        assertTrue(Route.offRoute(off, 8f, backHd.toFloat(), 12f))
        // 서 있을 때 위치가 앞뒤로 10m씩 흔들려도 그대로 따라간다
        for (d in listOf(1000.0, 990.0, 1005.0, 995.0, 1010.0)) assertEquals(d, r.progress(slant(d).first, slant(d).second, null).alongM, 1.0)
    }

    @Test fun arrivalNeedsMatchingDirection() {
        val r = Route(listOf(37.0 to 127.0, 37.009 to 127.0), listOf(Route.Guide(37.009, 127.0, 201, "도착")), 1000, 120)
        val p = r.progress(37.0088, 127.0)                       // 끝 22m 앞, 경로는 북쪽(0도)
        assertTrue(Route.arrived(p, 22.0, false)); assertTrue(Route.arrived(p, 22.0, false, 0.0)); assertTrue(Route.arrived(p, 22.0, false, 100.0))
        assertTrue(!Route.arrived(p, 22.0, false, 180.0)); assertTrue(!Route.arrived(p, 22.0, false, 130.0))   // 반대쪽으로 달리는 중이면 도착이 아니다
        // 벗어나서 끝낼 때는 방향을 보지 않는다(주차장으로 꺾어 들어감). 다만 경로가 500m 넘게 남았으면 끝내지 않는다
        assertTrue(Route.arrived(r.progress(37.0080, 127.0 + 0.0001125 * 8), 140.0, true, 180.0))
        val far = Route(listOf(37.0 to 127.0, 37.018 to 127.0, 37.018 to 126.9995, 37.0 to 126.9995), emptyList(), 4000, 480)
        assertTrue(!Route.arrived(far.progress(37.0005, 127.0 + 0.0001125 * 8), 120.0, true, 0.0))             // 출발하자마자: 끝점이 직선으로 120m여도 경로는 4km 남았다
    }

    // ───────────── "헤이 이븐" 비서: 지시문, 답 읽기, 화면 ─────────────
    private val voiceRows get() = Pages.FULL_ROWS
    private val voiceW get() = Pages.FULL_INNER - 20
    private val longAnswer = (1..12).joinToString(" ") { "블루투스는 가까운 거리에서 기기끼리 무선으로 자료를 주고받는 기술이에요." }
    private fun voiceViews() = listOf(
        Voice.View(Voice.Phase.LISTENING, "말씀하세요", "", ""),
        Voice.View(Voice.Phase.THINKING, "생각하는 중…", "내일 오후 세 시에 회의 일정 추가해 줘", ""),
        Voice.View(Voice.Phase.ANSWER, "", "블루투스가 뭐야", longAnswer),
        Voice.View(Voice.Phase.CHOOSE, "", "스타벅스 가자", "", choices = listOf("스타벅스 건대입구점  서울 광진구 아차산로 지하 243", "스타벅스 성수점  서울 성동구"), cursor = 1),
        Voice.View(Voice.Phase.CONFIRM, "홍길동(카톡)에게 답장", "지금 가는 중이야. 십 분쯤 걸릴 것 같아", ""),
    )
    private fun voicePage(v: Voice.View): Page = Voice.screen(v, voiceRows, voiceW).let { Pages.full("▸ ${it.title}", it.pos, it.lines, it.footer, bat3, "◐ 04:00") }

    @Test fun voiceInstructionsCarryNowAndFormats() {
        val t = Voice.instructions(LocalDateTime.of(2026, 12, 10, 17, 30), "Asia/Seoul")
        assertTrue(t, "Now: 2026-12-10 (Thursday) 17:30, time zone Asia/Seoul." in t)
        for (a in listOf("\"action\":\"todo\"", "\"action\":\"event\"", "\"action\":\"navigate\"", "\"action\":\"reply\"", "\"action\":\"answer\"")) assertTrue(a, a in t)
        assertTrue("Earlier in this conversation" !in t)
        val h = Voice.instructions(now, "Asia/Seoul", listOf("내일 날씨 어때" to "내일은 맑아요.\n기온은 7도예요."))
        assertTrue(h, "User: 내일 날씨 어때\nAssistant: 내일은 맑아요. 기온은 7도예요.\n" in h)
    }

    @Test fun voiceParsesActions() {
        assertEquals(Voice.Action.AddTodo("우유 사기", LocalDate.of(2026, 12, 12)), Voice.parse("""{"action":"todo","title":"우유 사기","due":"2026-12-12"}"""))
        assertEquals(Voice.Action.AddTodo("논문 수정", null), Voice.parse("""{"action":"todo","title":" 논문 수정 ","due":""}"""))
        assertEquals(Voice.Action.AddEvent("회의", LocalDateTime.of(2026, 12, 11, 15, 0), LocalDateTime.of(2026, 12, 11, 16, 30), false, "본관 3층"),
            Voice.parse("""{"action":"event","title":"회의","start":"2026-12-11T15:00","end":"2026-12-11T16:30","allDay":false,"place":"본관 3층"}"""))
        // 끝이 없거나 시작보다 앞서면 비워 둔다(넣을 때 한 시간짜리로). 초·시간대가 붙어 와도 읽는다
        assertEquals(Voice.Action.AddEvent("회의", LocalDateTime.of(2026, 12, 11, 15, 0), null, false, ""),
            Voice.parse("""{"action":"event","title":"회의","start":"2026-12-11 15:00:00+09:00","end":"2026-12-11T14:00","allDay":false,"place":""}"""))
        // 종일: 날짜만 와도, allDay만 와도
        assertEquals(Voice.Action.AddEvent("학회", LocalDateTime.of(2026, 12, 14, 0, 0), LocalDateTime.of(2026, 12, 16, 0, 0), true, "부산"),
            Voice.parse("""{"action":"event","title":"학회","start":"2026-12-14","end":"2026-12-16","allDay":true,"place":"부산"}"""))
        assertEquals(Voice.Action.AddEvent("휴가", LocalDateTime.of(2026, 12, 24, 0, 0), null, true, ""),
            Voice.parse("""{"action":"event","title":"휴가","start":"2026-12-24T09:00","end":"","allDay":true,"place":""}"""))
        assertTrue(Voice.parse("""{"action":"event","title":"회의","start":"","end":""}""").let { it is Voice.Action.Answer && "날짜" in it.text })
        assertEquals(Voice.Action.Navigate("서울역"), Voice.parse("""{"action":"navigate","place":"서울역"}"""))
        assertTrue(Voice.parse("""{"action":"navigate","place":""}""") is Voice.Action.Answer)
        assertEquals(Voice.Action.Answer("목요일이에요."), Voice.parse("""{"action":"answer","text":"목요일이에요."}"""))
        // 답장: 보낼 글이 있어야 하고, 받는 사람은 말하지 않았으면 빈 글
        assertEquals(Voice.Action.Reply("홍길동", "지금 가는 중이야"), Voice.parse("""{"action":"reply","to":"홍길동","text":"지금 가는 중이야"}"""))
        assertEquals(Voice.Action.Reply("", "알겠어"), Voice.parse("""{"action":"reply","to":"","text":"알겠어"}"""))
        assertTrue(Voice.parse("""{"action":"reply","to":"홍길동","text":""}""") is Voice.Action.Answer)
        // 꾸밈이 붙어 와도(코드 울타리, 앞뒤 말), JSON이 아니어도, 깨져 있어도 죽지 않는다
        assertEquals(Voice.Action.Navigate("건국대학교"), Voice.parse("```json\n{\"action\": \"navigate\", \"place\": \"건국대학교\"}\n```"))
        assertEquals(Voice.Action.Answer("네, 맞아요."), Voice.parse("여기 있어요: {\"action\":\"answer\",\"text\":\"네, **맞아요**.\"} 끝"))
        assertEquals(Voice.Action.Answer("그냥 글로 온 답"), Voice.parse("  그냥 글로 온 답  "))
        assertEquals(Voice.Action.Answer("{\"action\":"), Voice.parse("{\"action\":"))
        assertTrue(Voice.parse("") is Voice.Action.Answer)
        assertTrue(Voice.parse("""{"action":"dance","text":"모르는 일"}""").let { it is Voice.Action.Answer && it.text == "모르는 일" })
    }

    @Test fun voiceStripsWakeWordAndTellsWhatWasDone() {
        assertEquals("내일 날씨 어때", Voice.stripWake("헤이 이븐, 내일 날씨 어때"))
        assertEquals("what time is it", Voice.stripWake("Hey Even what time is it"))
        assertEquals("", Voice.stripWake(" 헤이이븐! "))
        assertEquals("이븐하게 익었어", Voice.stripWake("이븐하게 익었어"))
        assertEquals("할 일에 추가했어요\n\n□ 우유 사기\n마감 12/12 (토)", Voice.todoDone(Voice.Action.AddTodo("우유 사기", LocalDate.of(2026, 12, 12))))
        assertEquals("할 일에 추가했어요\n\n□ 우유 사기", Voice.todoDone(Voice.Action.AddTodo("우유 사기", null)))
        val at3 = LocalDateTime.of(2026, 12, 11, 15, 0)
        assertEquals("12/11 (금) 15:00 ~ 16:00", Voice.eventWhen(Voice.Action.AddEvent("회의", at3, null, false, "")))
        assertEquals("12/11 (금) 15:00 ~ 12/12 (토) 01:00", Voice.eventWhen(Voice.Action.AddEvent("밤샘", at3, at3.plusHours(10), false, "")))
        assertEquals("12/11 (금) 종일", Voice.eventWhen(Voice.Action.AddEvent("휴가", at3.toLocalDate().atStartOfDay(), null, true, "")))
        assertEquals("12/11 (금) ~ 12/13 (일)", Voice.eventWhen(Voice.Action.AddEvent("학회", at3.toLocalDate().atStartOfDay(), at3.plusDays(2), true, "")))
        assertEquals("일정을 추가했어요\n\n12/11 (금) 15:00 ~ 16:00\n회의\n장소 본관\n캘린더 내 캘린더", Voice.eventDone(Voice.Action.AddEvent("회의", at3, null, false, "본관"), "내 캘린더"))
        // 읽을 시간: 12초에 글자마다 0.09초를 더하고, 90초를 넘지 않는다
        assertEquals(12_000L, Voice.readingMs("")); assertEquals(12_180L, Voice.readingMs("네.")); assertEquals(90_000L, Voice.readingMs("가".repeat(2000)))
    }

    @Test fun voiceScreensFitTheDisplay() {
        for (v in voiceViews()) {
            val s = Voice.screen(v, voiceRows, voiceW)
            assertTrue("${v.phase}: 줄 수 ${s.lines.size}", s.lines.size <= voiceRows)
            s.lines.forEach { assertTrue("${v.phase}: 넘치는 줄 '$it'", Layout.width(it) <= voiceW + 20) }
            assertTrue("${v.phase}: 바닥 안내가 넘침 '${s.footer}'", Layout.width(s.footer) <= Pages.FULL_INNER)
            val body = voicePage(v).texts.first { it.name == "f_body" }.text
            assertTrue("${v.phase}: 글 상자 한도", body.toByteArray().size <= Layout.MAX_BYTES)
            assertTrue("${v.phase}: 바닥 안내가 그대로 보임", body.lines().last().trim() == s.footer)
        }
        // 긴 답: 쪽이 나뉘고, 넘기면 이어지는 줄이 나온다. 모든 쪽을 이으면 답 전체다
        val a = Voice.View(Voice.Phase.ANSWER, "", "블루투스가 뭐야", longAnswer)
        val p1 = Voice.screen(a, voiceRows, voiceW)
        assertTrue(p1.pages > 1 && p1.pos == "1/${p1.pages}" && p1.lines.first() == "\"블루투스가 뭐야\"" && "스와이프: 넘기기" in p1.footer)
        val all = (0 until p1.pages).flatMap { Voice.screen(a.copy(page = it), voiceRows, voiceW).lines }
        assertEquals(longAnswer, all.drop(2).joinToString(" "))
        assertEquals("${p1.pages}/${p1.pages}", Voice.screen(a.copy(page = 99), voiceRows, voiceW).pos)
        // 짧은 답은 한 쪽, 물은 말이 없으면(알림) 답만
        val short = Voice.screen(Voice.View(Voice.Phase.ANSWER, "", "", "말소리를 듣지 못했어요."), voiceRows, voiceW)
        assertEquals(listOf("말소리를 듣지 못했어요."), short.lines); assertEquals("", short.pos); assertTrue("스와이프" !in short.footer)
        // 길게 받아쓰는 중에는 가장 최근 줄들이 보인다
        val long = Voice.screen(Voice.View(Voice.Phase.LISTENING, "말씀하세요", (1..60).joinToString(" ") { "말$it" }, ""), voiceRows, voiceW)
        assertTrue(long.lines.size == voiceRows && long.lines.last().endsWith("말60") && "바로 보내기" in long.footer)
        // 물은 말이 길면 두 줄까지만 보이고 끝을 줄인다. 안경 글꼴로 바꿔 그릴 글자(둥근 따옴표 등)는 줄을 나누기 전에 바꾼다
        val q = Voice.screen(Voice.View(Voice.Phase.ANSWER, "", (1..40).joinToString(" ") { "질문$it" }, "“네” 알겠어요"), voiceRows, voiceW)
        assertTrue(q.lines.toString(), q.lines[1].endsWith("…") && q.lines[2] == "" && q.lines[3] == "\"네\" 알겠어요")
        // 답장 확인: 누구에게, 무슨 글을. 글이 길어도 화면을 넘지 않고 끝을 줄인다
        val cf = Voice.screen(voiceViews()[4], voiceRows, voiceW)
        assertTrue(cf.lines.toString(), cf.title == "보낼까요?" && cf.lines[0] == "홍길동(카톡)에게 답장" && cf.lines[1] == "" && cf.lines[2].startsWith("\"지금 가는 중이야.") && "보내기" in cf.footer && "취소" in cf.footer)
        val cfLong = Voice.screen(Voice.View(Voice.Phase.CONFIRM, "홍길동(카톡)에게 답장", (1..80).joinToString(" ") { "말$it" }, ""), voiceRows, voiceW)
        assertTrue(cfLong.lines.size == voiceRows && cfLong.lines.last().endsWith("…"))
        // 후보 고르기: 지금 고른 줄에 ▶
        val c = Voice.screen(voiceViews()[3], voiceRows, voiceW)
        assertTrue(c.title == "어디로 갈까요?" && c.pos == "2/2" && c.lines[1].startsWith("▶ 스타벅스 성수점") && c.lines[0].startsWith("   스타벅스 건대입구점"))
    }

    // ───────────── 알림: 배터리 문턱, 곧 시작하는 일정, 연결 알림 문구, 내일 일정 ─────────────
    @Test fun batteryWatchWarnsOncePerThreshold() {
        val w = BatteryWatch()
        assertEquals(null, w.check(55, false)); assertEquals(null, w.check(21, false))
        assertEquals(20, w.check(20, false))
        assertEquals("같은 문턱은 한 번만", null, w.check(18, false)); assertEquals(null, w.check(11, false))
        assertEquals(10, w.check(10, false)); assertEquals(null, w.check(4, false))
        // 충전을 시작하면 처음부터
        assertEquals(null, w.check(6, true)); assertEquals(null, w.check(60, false))
        assertEquals(20, w.check(19, false))
        // 충전 표시 없이도 값이 5% 넘게 올라왔다 다시 내려가면 다시 알린다
        assertEquals(null, w.check(40, false)); assertEquals(20, w.check(20, false))
        // 처음 읽은 값이 이미 낮으면 그 구간의 문턱 하나만
        assertEquals(10, BatteryWatch().check(8, false)); assertEquals(20, BatteryWatch().check(15, false))
        assertEquals(null, BatteryWatch().check(null, false)); assertEquals(null, BatteryWatch().check(5, true))
    }

    @Test fun eventRemindersAndConnectionText() {
        val evs = listOf(CalEvent("회의", at(14, 10), false, at(15, 0)), CalEvent("종일 행사", now.withHour(0).withMinute(0), true), CalEvent("이미 시작", at(13, 50), false, at(14, 30)),
            CalEvent("세미나", at(14, 12), false), CalEvent("저녁", at(19, 0), false))
        assertEquals(listOf("회의", "세미나"), Format.dueSoon(evs, now, 10).map { it.title })       // now = 14:02
        assertEquals(listOf("회의"), Format.dueSoon(evs, now, 8).map { it.title })
        assertEquals(emptyList<CalEvent>(), Format.dueSoon(evs, now, 0))
        assertEquals("8분 뒤", Format.inMinutes(at(14, 10), now)); assertEquals("1분 뒤", Format.inMinutes(now.plusSeconds(20), now)); assertEquals("곧", Format.inMinutes(now, now))
        assertTrue(Format.remindKey(evs[0]) != Format.remindKey(evs[0].copy(start = at(14, 11))))
        assertEquals("G2 안경 연결됨 · 안경 배터리 47%", Format.connectionText("READY", 47))
        assertEquals("G2 안경 연결됨", Format.connectionText("READY", null))
        assertEquals("안경과 연결이 끊겼습니다 · 다시 찾는 중", Format.connectionText("DISCONNECTED", 47))
        assertEquals("G2 안경에 연결하는 중", Format.connectionText("PRELUDE", null))
        // 알림 판 제목: 메시지가 아니면 그 종류 이름
        assertEquals("일정", Pages.noticePanel(Pages.Notice("8분 뒤", "14:10", "회의", "일정")).title)
        assertEquals("새 메시지", Pages.noticePanel(Pages.Notice("카톡", "홍길동", "안녕")).title)
    }

    @Test fun eventsCardShowsTomorrowWhenThereIsRoom() {
        val tom = now.plusDays(1)
        val tomorrow = listOf(CalEvent("조찬", tom.withHour(8).withMinute(0), false), CalEvent("워크숍", tom.withHour(0).withMinute(0), true), CalEvent("수업", tom.withHour(10).withMinute(30), false))
        fun rows(c: Pages.Panel) = shown(c).drop(Pages.CARD_HEAD_ROWS).map { it.trimEnd() }.filter { it.isNotBlank() }
        // 오늘 두 개 + "내일" + 내일 세 개 = 여섯 줄
        val two = Cards.events(now, listOf(CalEvent("회의", at(16, 0), false), CalEvent("저녁", at(19, 0), false)), tomorrow)
        val r = rows(two)
        assertEquals(two.toString(), 6, r.size)
        assertTrue(r.toString(), r[0].startsWith("16:00") && r[2] == "내일" && r[3].startsWith("종일") && r[3].contains("워크숍") && r[4].startsWith("08:00") && r[5].startsWith("10:30"))
        assertEquals("오늘 2개 남음", two.sub)
        // 오늘 네 개면 내일 것은 한 개만 들어가고, 몇 개인지 적는다
        val four = rows(Cards.events(now, (15..18).map { CalEvent("일 $it", at(it, 0), false) }, tomorrow))
        assertTrue(four.toString(), four.size == 6 && four[4] == "내일 (3개)" && four[5].contains("워크숍"))
        // 오늘 것이 줄을 다 채우면 내일 것은 안 보인다(예전 그대로)
        val full = Cards.events(now, (15..21).map { CalEvent("일 $it", at(it, 0), false) }, tomorrow)
        assertEquals(Cards.events(now, (15..21).map { CalEvent("일 $it", at(it, 0), false) }), full)
        // 오늘 남은 것이 없으면 내일 것부터
        val none = Cards.events(now, emptyList(), tomorrow)
        assertEquals("내일 3개", none.sub); assertEquals("내일", rows(none)[0])
        assertEquals("남은 일정 없음", Cards.events(now, emptyList(), emptyList()).sub)
        for (c in listOf(two, none)) shown(c).forEach { assertTrue("넘치는 줄 '$it'", G2Font.width(it) <= cardW) }
    }

    // ───────────── 자연스러운 방향 화살표, 비 예보, 걷기·자전거 길안내, 설정 백업·복원 ─────────────
    @Test fun smoothCurvedArrowsAndPedestrianTurns() {
        // 모든 회전 화살표는 4배 부드럽게 그려 중간 밝기(1..14)가 있고, 좌/우는 정확히 거울 대칭이다
        for (k in Arrows.Kind.values().filter { it != Arrows.Kind.NONE }) {
            val b = Arrows.drawFit(k, 132)
            assertEquals(132, b.w); assertEquals(132, b.h)
            assertTrue("$k 밝은 점", b.px.count { it.toInt() == 15 } > 500)
            assertTrue("$k 부드러운 경계", b.px.any { it.toInt() in 1..14 })
            assertTrue("$k 캐시", Arrows.drawFit(k, 132) === b)
        }
        // 좌/우 회전은 직사각형 모서리가 아니라 둥근 곡선이라 바깥 모서리 꼭짓점은 비어 있다
        val right = Arrows.drawFit(Arrows.Kind.RIGHT, 120)
        val left = Arrows.drawFit(Arrows.Kind.LEFT, 120)
        // 좌회전과 우회전은 좌우 대칭(오차 1px 안)
        var symDiff = 0
        for (y in 0 until 120) for (x in 0 until 120) if (kotlin.math.abs(left[x, y] - right[119 - x, y]) > 2) symDiff++
        assertTrue("좌/우 대칭 어긋남: $symDiff", symDiff < 30)
        // 우회전 바깥쪽(왼쪽 위 모서리 부근 x=18, y=38)은 곡선으로 깎여 있어 0이다
        assertEquals(0, right[18, 38])
        // 보행자 경로 turnType(횡단보도·육교·계단)
        assertEquals(Arrows.Kind.STRAIGHT, Arrows.fromTmapTurnType(211))
        assertEquals(Arrows.Kind.LEFT, Arrows.fromTmapTurnType(212))
        assertEquals(Arrows.Kind.RIGHT, Arrows.fromTmapTurnType(213))
        assertEquals(Arrows.Kind.SHARP_LEFT, Arrows.fromTmapTurnType(214))
        assertEquals(Arrows.Kind.SLIGHT_LEFT, Arrows.fromTmapTurnType(215))
        assertEquals(Arrows.Kind.SLIGHT_RIGHT, Arrows.fromTmapTurnType(216))
        assertEquals(Arrows.Kind.SHARP_RIGHT, Arrows.fromTmapTurnType(217))
        assertEquals(Arrows.Kind.STRAIGHT, Arrows.fromTmapTurnType(125))
        assertEquals(Arrows.Kind.STRAIGHT, Arrows.fromTmapTurnType(127))
    }

    @Test fun weatherRainForecastAndPages() {
        // 1) 곧 비가 올 예정
        val upcoming = WeatherForecast.parse("""{"current":{"temperature_2m":11.4,"weather_code":3,"precipitation":0.0},
            "hourly":{"time":["2026-12-10T14:00","2026-12-10T15:00","2026-12-10T16:00"],
            "precipitation_probability":[10,20,70],"precipitation":[0.0,0.0,2.5],"weather_code":[3,3,61]}}""")
        // "16:00" 줄은 15~16시에 내리는 비(Open-Meteo: 그 시각까지의 한 시간) → 15시부터
        assertEquals(11, upcoming.tempC); assertEquals("15시 비 70%", upcoming.rain)
        assertTrue(upcoming.rainDetail.contains("15시부터 비 예보"))

        // 2) 지금 비 오는 중 → 17시에 그침
        val raining = WeatherForecast.parse("""{"current":{"temperature_2m":8.2,"weather_code":61,"precipitation":1.4},
            "hourly":{"time":["2026-12-10T15:00","2026-12-10T16:00","2026-12-10T17:00"],
            "precipitation_probability":[90,80,10],"precipitation":[1.2,0.5,0.0],"weather_code":[61,61,3]}}""")
        assertEquals("비 · 16시 그침", raining.rain)       // "17:00" 줄(16~17시)이 마른다 → 16시쯤 그침

        // 3) 눈 예보
        val snow = WeatherForecast.parse("""{"current":{"temperature_2m":-2.1,"weather_code":2,"precipitation":0.0},
            "hourly":{"time":["2026-12-10T18:00","2026-12-10T19:00"],
            "precipitation_probability":[15,65],"precipitation":[0.0,1.0],"weather_code":[2,73]}}""")
        assertEquals("18시 눈 65%", snow.rain)

        // 5) 지금 시각(current.time)까지 끝난 시간대는 보지 않는다: 13~14시에 왔던 비는 "앞으로 올 비"가 아니다
        val past = WeatherForecast.parse("""{"current":{"time":"2026-12-10T14:15","temperature_2m":9.0,"weather_code":3,"precipitation":0.0},
            "hourly":{"time":["2026-12-10T14:00","2026-12-10T15:00","2026-12-10T16:00","2026-12-10T17:00"],
            "precipitation_probability":[90,10,10,60],"precipitation":[2.0,0.0,0.0,0.8],"weather_code":[61,3,3,61]}}""")
        assertEquals("16시 비 60%", past.rain)
        assertEquals(listOf(14, 15, 16), past.hours.map { it.hour })
        // 자정을 넘는 줄: "00:00" 줄 = 23~24시
        val night = WeatherForecast.parse("""{"current":{"time":"2026-12-10T22:30","temperature_2m":1.0,"weather_code":2,"precipitation":0.0},
            "hourly":{"time":["2026-12-10T22:00","2026-12-10T23:00","2026-12-11T00:00"],
            "precipitation_probability":[0,0,70],"precipitation":[0.0,0.0,1.0],"weather_code":[2,2,71]}}""")
        assertEquals("23시 눈 70%", night.rain)

        // 4) 맑음(비 소식 없음)
        val dry = WeatherForecast.parse("""{"current":{"temperature_2m":18.0,"weather_code":0,"precipitation":0.0},
            "hourly":{"time":["2026-12-10T14:00","2026-12-10T15:00"],
            "precipitation_probability":[0,10],"precipitation":[0.0,0.0],"weather_code":[0,1]}}""")
        assertEquals(null, dry.rain); assertEquals("당분간 비 소식 없음", dry.rainDetail)

        // 홈·운전 대기·걷기 화면에 비 예보가 표시된다
        val wxRain = Pages.Weather("서울특별시 광진구", "11° 흐림", 3, "16시 비 70%")
        val home = Pages.home(now, mapOf("카톡" to 2), null, Cards.events(now, emptyList()), bat3, null, wxRain, 3, 0, 9)
        val st = home.texts.first { it.name == "d_status" }.text.lines()
        assertEquals("16시 비 70%", st[2]); assertEquals("일정 3 · 메시지 2", st[3])
        inside(home)
        val driveIdle = Pages.driveHome(now, Pages.Drive(0, null, null, Arrows.Kind.NONE, null, null, "광진구", 1, null), bat3, null, wxRain)
        assertTrue(driveIdle.texts.first { it.name == "d_status" }.text.contains("16시 비 70%"))
        val walk = Pages.moveHome(now, Pages.Move("걷기", 600_000, 800.0, "12'30\"/km", 1100, 4200, 4.8), bat3, null, wxRain)
        assertTrue(walk.texts.first { it.name == "m_panel" }.text.contains("예보  16시 비 70%"))
    }

    @Test fun walkAndBikeRouteGuidance() {
        assertTrue(Tmap.routeUrl("walk").contains("/routes/pedestrian"))
        assertTrue(Tmap.routeUrl("bike").contains("/routes/pedestrian"))
        assertTrue(!Tmap.routeUrl("car").contains("pedestrian"))
        val walkBody = Tmap.routeRequestBody(37.54, 127.07, 37.55, 127.08, mode = "walk", endName = "건대입구역")
        assertTrue(walkBody.contains("\"searchOption\":\"0\"") && walkBody.contains("\"startName\"") && walkBody.contains("\"endName\""))
        val bikeBody = Tmap.routeRequestBody(37.54, 127.07, 37.55, 127.08, mode = "bike", endName = "한강공원")
        assertTrue(bikeBody.contains("\"searchOption\":\"30\"")) // 계단 제외

        val samplePed = """{"type":"FeatureCollection","features":[
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.0]},"properties":{"totalDistance":4170,"totalTime":3600,"description":"출발","turnType":200}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.0],[127.0,37.01]]},"properties":{}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[127.0,37.01]},"properties":{"description":"횡단보도 건너 좌회전","turnType":212}},
          {"type":"Feature","geometry":{"type":"LineString","coordinates":[[127.0,37.01],[126.99,37.01]]},"properties":{}},
          {"type":"Feature","geometry":{"type":"Point","coordinates":[126.99,37.01]},"properties":{"description":"도착","turnType":201}}]}"""
        val rWalk = Tmap.parseRoute(samplePed, bikeTime = false)
        val rBike = Tmap.parseRoute(samplePed, bikeTime = true)
        assertEquals(3600, rWalk.totalTimeS)
        assertEquals(1000, rBike.totalTimeS) // 4170m / 4.17m/s ≈ 1000초(약 17분)

        // 걷기·자전거 길안내 화면: 숫자가 바뀌어도 배치(layoutKey)가 그대로고 4개 이미지 한도 안
        fun moveNav(km: Double, dist: Int?, kind: Arrows.Kind) = Pages.moveHome(
            now, Pages.Move("자전거", 900_000, km * 1000, "18.5km/h", null, null, 20.4), bat3, null, wxS,
            Pages.Drive(20, dist, "자전거도로 우회전", kind, "14:40", 4.5, "광진구 자양동", 1, "뚝섬한강공원", remainMin = 18, modeTitle = "자전거"),
        )
        val base = moveNav(1.25, 350, Arrows.Kind.RIGHT)
        assertEquals(base.layoutKey, moveNav(12.34, 1500, Arrows.Kind.LEFT).layoutKey)
        assertEquals(base.layoutKey, moveNav(0.0, null, Arrows.Kind.NONE).layoutKey)
        assertEquals(listOf("v_arrow", "v_next", "m_km", "bat"), base.images.map { it.name })
        inside(base)
        // 이동 카드에 걷기/자전거 안내 표시
        val cWalk = Cards.move(Pages.Drive(4, 80, "좌회전", Arrows.Kind.LEFT, "14:20", 0.6, null, null, "건대입구역", remainMin = 9, modeTitle = "걷기"),
            Cards.Activity("걷기", 300_000, 400.0, "12'00\"/km"), 3200)
        assertEquals("걷기 안내 중 · 걷기 기록 중", cWalk.sub)
        // 음성 비서 걷기·자전거 길안내 모드 해석
        val vn = Voice.parse("""{"action":"navigate","place":"건대입구역","mode":"walk"}""") as Voice.Action.Navigate
        assertEquals("건대입구역", vn.place); assertEquals("walk", vn.mode)
    }

    @Test fun settingsBackupRoundTripAndValidation() {
        val place = Tmap.Poi("건국대학교", "서울 광진구 능동로 120", 37.5412, 127.0794)
        val snap = SettingsBackup.Snapshot(
            addressEveryMin = 5, screenOffSec = 60, keepOnDriving = false, wakeOnMessage = true, followTmap = false,
            heyEven = true, heyEvenStock = false, eventCalendar = 3L, autoConnect = false, connectOnBoot = true,
            eventRemindMin = 15, batteryAlert = false, hour24 = false, mutedApps = listOf("문자", "메일"),
            quietStart = 1380, quietEnd = 420, sttEngine = "sherpa", sherpaModel = "sensevoice-multi", sttFix = true,
            micRecord = "phone", micTranslate = "glasses", recMethod = "text", recLang = "en-US",
            transSrc = "ja", transDst = "ko", openAiModel = "gpt-5-mini", ignoreGlassesMediaKeys = false,
            homeReturnSec = 30, prompterSec = 4, captureOff = false, tmapKey = "secret-tmap-1234", openAiKey = "sk-test",
            gestures = mapOf("R_TAP" to "SELECT", "DOUBLE" to "NONE"),
            keymap = mapOf(92 to "NEXT", 93 to "PREV"),
            tmapPlaces = listOf("학교" to place),
            assistEngine = "local", llmModel = "qwen3-1.7b",
        )
        val withKeys = SettingsBackup.encode(snap, exportedAt = "2026-12-10T21:00:00", includeKeys = true)
        val parsed = SettingsBackup.decode(withKeys)
        assertEquals(snap, parsed.snapshot)
        assertTrue(parsed.count >= 30)

        // 기본은 키를 넣지 않는다
        val dflt = SettingsBackup.encode(snap)
        assertTrue(!dflt.contains("secret-tmap-1234") && !dflt.contains("sk-test") && !dflt.contains("tmapKey"))
        // includeKeys = false이면 키가 빠지고, 복원 시에도 null(기존 기기 키 유지)
        val noKeys = SettingsBackup.encode(snap, includeKeys = false)
        assertTrue(!noKeys.contains("secret-tmap-1234") && !noKeys.contains("sk-test"))
        val pNoKeys = SettingsBackup.decode(noKeys)
        assertEquals(null, pNoKeys.snapshot.tmapKey); assertEquals(null, pNoKeys.snapshot.openAiKey)
        assertEquals(5, pNoKeys.snapshot.addressEveryMin)

        // 범위를 벗어난 숫자·알 수 없는 선택지는 안전하게 보정·무시
        val clamped = SettingsBackup.decode("""{"app":"nungil","version":1,"settings":{"addressEveryMin":999,"screenOffSec":-10,"sttEngine":"unknown","recMethod":"both","prompterSec":0}}""").snapshot
        assertEquals(30, clamped.addressEveryMin); assertEquals(0, clamped.screenOffSec)
        assertEquals(null, clamped.sttEngine); assertEquals("both", clamped.recMethod); assertEquals(1, clamped.prompterSec)
        val svc = SettingsBackup.decode("""{"app":"nungil","version":1,"settings":{"sttEngine":"service:com.google.android.as/foo","sherpaModel":"whisper-tiny"}}""").snapshot
        assertEquals("service:com.google.android.as/foo", svc.sttEngine); assertEquals("whisper-tiny", svc.sherpaModel)
        val eng = SettingsBackup.decode("""{"app":"nungil","version":1,"settings":{"assistEngine":"gpu","llmModel":"kanana2-3b","hour24":true}}""").snapshot
        assertEquals(null, eng.assistEngine); assertEquals("kanana2-3b", eng.llmModel)

        // 다른 앱 파일·빈 백업·깨진 JSON은 거부한다
        assertTrue(runCatching { SettingsBackup.decode("""{"app":"other","settings":{"hour24":true}}""") }.isFailure)
        assertTrue(runCatching { SettingsBackup.decode("""{"app":"nungil","settings":{}}""") }.isFailure)
        assertTrue(runCatching { SettingsBackup.decode("not json") }.isFailure)
    }
}
