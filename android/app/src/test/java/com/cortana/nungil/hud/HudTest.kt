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
        assertEquals("""{"model":"m","instructions":"say \"hi\"\n","input":"a\\b","store":false}""", OpenAi.requestBody("m", "say \"hi\"\n", "a\\b"))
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
        val p = Pages.home(now, mapOf("카톡" to 2), null,
            Pages.Panel("◆ 메시지", "3/5", listOf("카톡 2", "카톡 홍길동: 오늘 회의 몇 시에 하나요? 자료는 미리 보내 주세요 길게 길게 쓰는 문장", "문자 엄마: 저녁 먹었니"), Pages.dots(2, 5)),
            listOf(Batt(80), Batt(60), Batt(null)), "◐ 04:00")
        val panel = p.texts.first { it.capture }
        val lines = panel.text.lines()
        println(panel.text)
        assertTrue(lines[0].startsWith("◆ 메시지") && lines[0].endsWith("3/5"))
        assertTrue(lines.last().trim() == "○ ○ ● ○ ○")
        assertTrue(lines.size <= panel.rows)
        // 카드만 바뀌면 배치는 같다(글자만 바꿔 깜빡임 없음)
        val q = Pages.home(now, mapOf("카톡" to 2), null, Pages.Panel("◆ 할 일", "2/5", listOf("□ 장보기"), Pages.dots(1, 5)), listOf(Batt(80), Batt(60), Batt(null)), "◐ 04:00")
        assertEquals(p.layoutKey, q.layoutKey)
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
        val p = Pages.home(now, mapOf("카톡" to 2, "문자" to 1), null, Pages.Panel("◆ 할 일", "1/3", listOf("□ 장보기")), null, null, Pages.Weather("서울특별시 광진구", "3° 맑음", 0), 2)
        val st = p.texts.first { it.name == "d_status" }.text
        assertTrue(st.startsWith("서울특별시 광진구\n3° 맑음\n"))
        assertEquals("일정 2개 있음", st.lines()[2]); assertEquals("메시지 3개 있음", st.lines()[3])
    }

    @Test fun railAndFull() {
        val p = Pages.home(now, emptyMap(), null, Pages.Panel("◆ 할 일", "", listOf("□ 장보기")), listOf(Batt(80), Batt(60), Batt(null)), null, Pages.Weather("광진구", "3°", 3), 1, 1, 9)
        val rail = p.images.first { it.name == "d_dots" }
        assertTrue(rail.x + rail.w <= 576 && rail.h <= 144 && rail.y >= 0)
        assertTrue(rail.x >= 196 && rail.x + rail.w <= p.texts.first { it.capture }.x)
        assertTrue(p.images.size <= 4)
        // 다른 카드로 넘겨도 배치는 같고 점 그림만 바뀐다
        val q = Pages.home(now, emptyMap(), null, Pages.Panel("◆ 메시지", "", listOf("없음")), listOf(Batt(80), Batt(60), Batt(null)), null, Pages.Weather("광진구", "3°", 3), 1, 2, 9)
        assertEquals(p.layoutKey, q.layoutKey)
        assertTrue(p.images.first { it.name == "d_dots" }.bitmap.fingerprint() != q.images.first { it.name == "d_dots" }.bitmap.fingerprint())
        val f = Pages.full("◆ 메시지", "3/12", Pages.menuLines((1..12).map { "메시지 $it" }, 2, Pages.FULL_ROWS, Pages.FULL_INNER), "탭: 자세히", listOf(Batt(80), Batt(60), Batt(null)))
        val body = f.texts.first { it.capture }
        assertTrue(body.text.lines().size <= body.rows)
        assertTrue(body.text.lines().last().trim() == "탭: 자세히")
        assertTrue(f.texts.first { it.name == "f_head" }.text.endsWith("3/12"))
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
        val h = Pages.home(now, mapOf("카톡" to 1), null, Pages.Panel("◆ 일정", "", listOf("없음")), bat, null, wx, 0, 0, 9)
        inside(h)
        assertTrue(h.images.any { it.name == "d_wx" })
    }
}
