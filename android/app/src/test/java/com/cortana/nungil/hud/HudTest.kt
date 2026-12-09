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
        out["home"] = Pages.home(now, mapOf("카톡" to 2), np, Pages.Panel("◆ 할 일", "1/3", listOf("□ 장보기")), bat, "◐ 04:00", wx, 2, 1, 9)
        out["home-bare"] = Pages.home(now, emptyMap(), null, Pages.Panel("◆ 할 일", "", listOf("□ 장보기")))
        // 운전: 목적지 없음 / 목적지만(경로 받기 전) / 길안내 중(m, km) / 세 자리 속도
        out["drive-idle"] = Pages.driveHome(now, Pages.Drive(0, null, null, Arrows.Kind.NONE, null, null, "광진구", 1, null), bat, null, wx)
        out["drive-wait"] = Pages.driveHome(now, Pages.Drive(null, null, null, Arrows.Kind.NONE, null, null, null, null, "대관령주막"), bat, null, wx)
        out["drive-nav-m"] = Pages.driveHome(now, Pages.Drive(62, 350, "우회전", Arrows.Kind.RIGHT, "18:42", 12.4, "광진구 능동로", 1, "건국대"), bat, "◐ 04:00", wx)
        out["drive-nav-km"] = Pages.driveHome(now, Pages.Drive(108, 12_300, "고속도로 진입", Arrows.Kind.STRAIGHT, "00:12", 110.2, null, null, "대관령주막", true), bat, null, wx)
        out["drive-nav-nobat"] = Pages.driveHome(now, Pages.Drive(7, 40, "좌회전", Arrows.Kind.LEFT, "18:42", 0.4, "광진구", 0, "집"), null, null, null)
        for (i in 0..2) out["chooser$i"] = Pages.moveChooser(i, bat, "◐ 04:00")
        out["move-walk"] = Pages.moveHome(now, Pages.Move("걷기", 754_000, 1240.0, "7'30\"/km", 1650, 8200, 4.8), bat, null, wx)
        out["move-bike"] = Pages.moveHome(now, Pages.Move("자전거", 754_000, 12_400.0, "18.2km/h", null, null, 21.3), null, "◐ 04:00", null)
        out["full"] = Pages.full("◆ 메시지", "3/12", listOf("메시지 1", "메시지 2"), "탭: 자세히", bat, "◐ 04:00")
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
        val h = Pages.home(now, mapOf("카톡" to 1), null, Pages.Panel("◆ 일정", "", listOf("없음")), bat, null, wx, 0, 0, 9)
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
        assertEquals("12.3" to "km", Pages.nextDistParts(12_340)); assertEquals("100" to "km", Pages.nextDistParts(99_960)); assertEquals("123" to "km", Pages.nextDistParts(123_400))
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
        val card = Pages.home(now, mapOf("카톡" to 2), null, Pages.Panel("◆ 일정", "", listOf("없음")), bat3, null, wxS, 0, 0, 9)
        val p = Pages.home(now, mapOf("카톡" to 2), null, Pages.noticePanel(note), bat3, null, wxS, 0, 0, 9)
        assertEquals(card.layoutKey, p.layoutKey)                                               // 글만 바뀐다(깜빡임 없음)
        val panel = p.texts.first { it.name == "d_panel" }
        assertTrue(panel.text.contains("● 새 메시지") && panel.text.contains("홍길동:") && panel.text.contains("도면도"))
        assertTrue(panel.text.lines().size <= panel.rows && panel.text.lines().all { G2Font.width(it) <= panel.innerW })
        assertTrue(panel.text.lines().count { it.isNotBlank() } >= 6)                           // 카드 요약(2줄 제한)과 달리 내용을 여러 줄로
        val full = Pages.noticePage(note, bat3, null)
        inside(full)
        assertTrue(full.texts.first { it.name == "f_head" }.text.contains("카톡") && full.texts.first { it.name == "f_body" }.text.contains("확인 부탁드립니다"))
    }
}
