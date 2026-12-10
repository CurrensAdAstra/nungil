package com.cortana.nungil.g2

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 기준 바이트는 같은 필드 번호로 만든 .proto를 Google protobuf(Python)로 직렬화해서 얻었다.
 * (tools/golden/ 참고) 프렐류드 프레임은 g2-kit이 실기기 캡처에서 가져온 값이다.
 */
class ProtocolTest {
    private fun h(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private fun hex(b: ByteArray) = EvenHub.hex(b)

    @Test fun crcAndEnvelopeReproducePreludeCapture() {
        val p = EvenHub.PRELUDE
        val pb = p.copyOfRange(8, p.size - 2)
        val frames = Envelope.frame(pb, seq = 0x92, sid = 0x01, flag = 0x20)
        assertEquals(1, frames.size)
        assertArrayEquals(p, frames[0])
    }

    @Test fun preludeMagicIs156() {
        val p = EvenHub.PRELUDE
        assertEquals(EvenHub.PRELUDE_MAGIC, EvenHub.magicOf(p.copyOfRange(8, p.size - 2)))
    }

    @Test fun createStartupList() = assertEquals(
        "10651a2d080112261898022082014801520568656c6c6f5a1308011801220d636f6e6e656374696e672e2e2e600128904e",
        hex(EvenHub.createStartupList("hello", listOf("connecting..."), magic = 101)),
    )

    @Test fun rebuildTextKorean() = assertEquals(
        "080710663a2a08011a2618c00420a002480152046d61696e58016214ec9588eb85952c20eb8888eab8b80a31343a3032",
        hex(EvenHub.rebuildText("main", "안녕, 눈길\n14:02", magic = 102)),
    )

    @Test fun rebuildList() = assertEquals(
        "080710673a270801122318c00420a002480152046c6973745a11080218012206ed9598eb8298220374776f6001",
        hex(EvenHub.rebuildList("list", listOf("하나", "two"), magic = 103)),
    )

    @Test fun textUpgrade() = assertEquals(
        "080510684a15080112046d61696e20032a09eab0b1ec8ba0eb90a8",
        hex(EvenHub.textUpgrade(1, "main", "갱신됨", magic = 104)),
    )

    @Test fun heartbeat() = assertEquals("080c10697200", hex(EvenHub.heartbeat(magic = 105)))

    @Test fun audioOn() = assertEquals("080f106a9201020801", hex(EvenHub.audioControl(true, magic = 106)))

    @Test fun decodeListSelect() = assertEquals(
        EvenHub.Event.ListSelect("list", 1, "two", EvenHub.EventType.CLICK),
        EvenHub.decode(0xe0, 0x01, h("08026a110a0f080112046c6973741a0374776f2001")),
    )

    @Test fun decodeRingDoubleClick() = assertEquals(
        EvenHub.Event.Sys(EvenHub.EventType.DOUBLE_CLICK, EvenHub.Source.RING, 0),
        EvenHub.decode(0xe0, 0x01, h("08026a061a0408031002")),
    )

    @Test fun decodeEmptySysEventIsClick() = assertEquals(
        EvenHub.Event.Sys(EvenHub.EventType.CLICK, 0, 0),
        EvenHub.decode(0xe0, 0x01, h("08026a021a00")),
    )

    @Test fun decodeTextScrollDown() = assertEquals(
        EvenHub.Event.Text("main", EvenHub.EventType.SCROLL_BOTTOM),
        EvenHub.decode(0xe0, 0x01, h("08026a0a120812046d61696e1802")),
    )

    @Test fun decodeAck() = assertEquals(
        EvenHub.Event.Ack(EvenHub.Cmd.OS_RESPONSE_HEARTBEAT, 105),
        EvenHub.decode(0xe0, 0x00, h("080d1069")),
    )

    @Test fun fragmentsShareSeqAndReassemble() {
        val text = "가".repeat(300) // 900바이트 → 여러 조각
        val pb = EvenHub.rebuildText("main", text, magic = 7)
        val frames = Envelope.frame(pb, seq = 0x41, sid = 0xe0, flag = 0x20)
        assertTrue(frames.size > 1)
        assertTrue(frames.all { (it[2].toInt() and 0xFF) == 0x41 })
        assertTrue(frames.all { it.size <= 8 + Envelope.DEFAULT_CHUNK })
        // 수신 쪽 재조립(방향 바이트만 RX로 바꿔서)
        val r = Envelope.Reassembler()
        var done: Envelope.Reassembler.Message? = null
        for (f in frames) {
            val rx = f.copyOf().also { it[1] = 0x12 }
            done = r.push(rx) ?: done
        }
        assertArrayEquals(pb, done!!.pb)
        assertEquals(Envelope.crc16CcittFalse(pb) and 0xFF, frames.last()[frames.last().size - 2].toInt() and 0xFF)
    }

    @Test fun rejectsGarbage() {
        assertNull(Envelope.parse(byteArrayOf(1, 2, 3)))
        assertNull(PbReader.parse(byteArrayOf(0x0a, 0x05, 0x01)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun rejectsLongContainerName() {
        EvenHub.rebuildText("fifteen_chars__", "x", magic = 1)
    }

    @Test fun rebuildPageWithBorderAndImage() = assertEquals(
        "080710783a6308031a1b18c401202248015206645f64617465620a3132ec9b942038ec9dbc1a2c08cc01100418f2022098022802300c380a400a48045207645f70616e656c5801620ae2978f20ec9dbceca095221408301028186420900128053207645f636c6f636b",
        hex(EvenHub.rebuildPage(
            listOf(
                EvenHub.TextSpec(1, "d_date", EvenHub.Box(0, 0, 196, 34), "12월 8일"),
                EvenHub.TextSpec(4, "d_panel", EvenHub.Box(204, 4, 370, 280), "● 일정", capture = true, borderWidth = 2, borderColor = 12, borderRadius = 10, padding = 10),
            ),
            listOf(EvenHub.ImageSpec(5, "d_clock", EvenHub.Box(48, 40, 100, 144))),
            magic = 120,
        )),
    )

    @Test fun imageRawFragment() = assertEquals(
        "080310792a1a08051207645f636c6f636b180320d83630013804420401020304",
        hex(EvenHub.imageRaw(5, "d_clock", 3, 7000, 1, byteArrayOf(1, 2, 3, 4), magic = 121)),
    )

    // ── 다른 서비스의 신호 ──
    // 아래 16진수는 펌웨어 2.5.0.14 안경에서 "헤이 이븐"을 불렀을 때 실제로 받은 것(2026-12-10 앱 로그)
    private val WAKE = "080110071a0808011a040801100170a8fbcfd70d"
    private val EXIT = "080110081a02080370a8fbcfd70d"

    @Test fun evenAiWakeAndExitFromCapture() {
        val wake = EvenAi.decode(h(WAKE))!!
        assertTrue(wake.wake && !wake.exit)
        assertEquals(7, wake.magic)
        val exit = EvenAi.decode(h(EXIT))!!
        assertTrue(exit.exit && !exit.wake)
        assertEquals("깨어남과 끝냄에 같은 회차 번호가 온다", wake.session, exit.session)
        assertTrue(wake.session != 0)
        // 우리가 보내는 닫기 요청은 안경이 스스로 끝낼 때 보내는 것과 같은 바이트다(메시지 번호만 다름)
        assertEquals(EXIT, hex(EvenAi.ctrl(EvenAi.Status.EXIT, 8, wake.session)))
        assertEquals("080110641a020803", hex(EvenAi.ctrl(EvenAi.Status.EXIT, 100)))
        assertEquals("깨어남(헤이 이븐) #7", EvenAi.describe(wake))
        assertEquals("끝냄", EvenAi.describe(exit, magic = false))
    }

    @Test fun evenAiAskAndReplyCarryText() {
        val ask = PbReader.parse(EvenAi.ask("내일 날씨", 1, 101, 5))!!
        assertEquals(EvenAi.Cmd.ASK, ask.uint(1)); assertEquals(101, ask.uint(2)); assertEquals(5, ask.uint(14))
        assertEquals("내일 날씨", ask.message(5)!!.string(4)); assertEquals(1, ask.message(5)!!.uint(1))
        val reply = PbReader.parse(EvenAi.reply("맑아요", 2, true, 102))!!
        assertEquals(EvenAi.Cmd.REPLY, reply.uint(1))
        assertEquals("맑아요", reply.message(7)!!.string(4)); assertEquals(1, reply.message(7)!!.uint(6)); assertTrue(!reply.has(14))
    }

    @Test fun syncInfoFromCapture() {
        assertEquals(SyncInfo.State(224, 7), SyncInfo.decode(h("08011a0508e0011007")))
        assertEquals(SyncInfo.State(224, 0), SyncInfo.decode(h("08011a0308e001")))
        assertEquals(SyncInfo.State(224, 279), SyncInfo.decode(h("08011a0608e001109702")))
    }

    /** 자동 밝기가 바뀔 때마다 오던 상태 보고와 같은 모양(받은 것의 머리: 0802 10.. 2227 …) */
    private fun settingReport(magic: Int, level: Int) = PbWriter().uint(1, 2).uint(2, magic).message(4) {
        uint(1, 1); uint(2, level); uint(3, 2); uint(4, 3); string(5, "2.5.0.14"); string(6, "2.5.0.14")
        uint(7, 1); uint(8, 30); uint(10, 1); uint(12, 47); uint(18, 1)
    }.toByteArray()

    @Test fun signalsGetMeaning() {
        val wake = Signals.describe(0x07, 0x01, h(WAKE))
        assertEquals("Even AI", wake.service); assertEquals("깨어남(헤이 이븐)", wake.text); assertTrue(wake.known)
        assertEquals("끝냄", Signals.describe(0x07, 0x01, h(EXIT)).text)
        val over = Signals.describe(0x0d, 0x01, h("08011a0508e0011007"))
        assertEquals("화면 주인", over.service); assertEquals("눈길 위에 뜬 화면: Even AI", over.text)
        assertEquals("눈길 화면이 보임", Signals.describe(0x0d, 0x01, h("08011a0308e001")).text)
        assertEquals("눈길 위에 뜬 화면: 이름 모르는 화면(279)", Signals.describe(0x0d, 0x01, h("08011a0608e001109702")).text)

        val report = settingReport(17, 35)
        assertTrue(hex(report), hex(report).startsWith("080210112227"))
        val st = Signals.describe(0x09, 0x01, report)
        assertEquals("안경 설정", st.service); assertTrue(st.known)
        assertEquals("배터리 47% · 밝기 35(자동) · 고개 들면 켜기 30° · 착용 감지 켬 · 방해 금지 끔 · 화면 위치 가로 3 세로 2 · 펌웨어 2.5.0.14", st.text)

        val case = Signals.describe(0x81, 0x01, PbWriter().uint(1, 1).uint(2, 5).message(3) { uint(1, 80); uint(2, 1); uint(3, 1); uint(4, 1) }.toByteArray())
        assertEquals("안경집", case.service); assertEquals("배터리 80% 충전 중 · 뚜껑 열림 · 안경 들어 있음", case.text)
    }

    @Test fun repeatedStatusReportsShowOnlyWhatChanged() {
        val t = Signals.Tracker()
        assertTrue(t.line(0x09, 0x01, settingReport(17, 35)).text.startsWith("배터리 47% · 밝기 35(자동)"))
        assertEquals("밝기 35(자동) → 50(자동)", t.line(0x09, 0x01, settingReport(18, 50)).text)
        assertEquals("같은 상태를 다시 알림", t.line(0x09, 0x01, settingReport(19, 50)).text)
        // 다른 서비스의 신호가 사이에 끼어도 견줄 짝은 그대로다
        t.line(0x0d, 0x01, h("08011a0308e001"))
        assertEquals("밝기 50(자동) → 70(자동)", t.line(0x09, 0x01, settingReport(20, 70)).text)
    }

    @Test fun undecodedSignalsAreKeptWithFieldDump() {
        val pb = PbWriter().uint(1, 3).message(4) { uint(1, 2); string(2, "ab") }.bytes(6, byteArrayOf(0x00, 0xff.toByte())).toByteArray()
        val l = Signals.describe(0x2b, 0x01, pb)
        assertEquals("서비스 0x2b", l.service); assertTrue(!l.known)
        assertEquals("1=3 4={1=2 2=\"ab\"} 6=00ff", l.text)
        // 이름은 알지만 모양을 모르는 서비스(알림 0x04)도 지우지 않는다
        val n = Signals.describe(0x04, 0x01, PbWriter().uint(1, 9).uint(2, 1).toByteArray())
        assertEquals("알림", n.service); assertEquals("1=9 2=1", n.text); assertTrue(!n.known)
        val bad = Signals.describe(0x09, 0x01, byteArrayOf(0x0a, 0x05, 0x01))
        assertTrue(!bad.known && bad.text.startsWith("풀 수 없는 바이트 0a0501"))
        assertArrayEquals(pb, EvenHub.unhex(hex(pb)))
    }
}
