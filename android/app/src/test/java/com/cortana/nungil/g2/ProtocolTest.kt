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
}
