package com.cortana.nungil.g2

/**
 * sid=0xe0 EvenHub 메시지 생성/해석. 필드 번호는 g2-kit ble/gen/EvenHub_pb.ts(proto3)에서 가져왔다.
 *
 * evenhub_main_msg_ctx:
 *   1 Cmd(enum)  2 MagicRandom  3 CreateMessage  7 RebuildContainer  9 TextUpgrade
 *   11 ShutDownCmd  13 DevEvent  14 HeartPacketCmd  16 DevPrivateEvent  18 AudioCtrCommand  22 ImuCtrl
 */
object EvenHub {
    object Cmd {
        const val CREATE_STARTUP_PAGE = 0
        const val OS_RESPONSE_CREATE = 1
        const val OS_NOTIFY_EVENT = 2
        const val UPDATE_IMAGE_RAW = 3
        const val UPDATE_TEXT = 5
        const val OS_RESPONSE_TEXT = 6
        const val REBUILD_PAGE = 7
        const val OS_RESPONSE_REBUILD = 8
        const val SHUTDOWN_PAGE = 9
        const val OS_PRIVATE_EVENT = 11
        const val HEARTBEAT = 12
        const val OS_RESPONSE_HEARTBEAT = 13
        const val AUDIO_CTR = 15
        const val OPEN_IMU = 19
    }

    /** OsEventTypeList. 9·10(길게 누르기)은 SDK 0.0.14+ 문서 기준. */
    object EventType {
        const val CLICK = 0
        const val SCROLL_TOP = 1
        const val SCROLL_BOTTOM = 2
        const val DOUBLE_CLICK = 3
        const val FOREGROUND_ENTER = 4
        const val FOREGROUND_EXIT = 5
        const val ABNORMAL_EXIT = 6
        const val SYSTEM_EXIT = 7
        const val IMU_DATA = 8
        const val LONG_PRESS = 9
        const val LONG_PRESS_RELEASE = 10
    }

    /** EventSourceType */
    object Source {
        const val UNKNOWN = 0
        const val GLASSES_R = 1
        const val RING = 2
        const val GLASSES_L = 3
    }

    const val MAX_NAME = 14

    private fun checkName(name: String) {
        require(name.length <= MAX_NAME) { "컨테이너 이름 '$name'이 14자를 넘습니다(펌웨어가 조용히 무시함)" }
    }

    private fun wrap(cmd: Int, magic: Int, body: PbWriter.() -> Unit): ByteArray =
        PbWriter().uint(1, cmd).uint(2, magic).apply(body).toByteArray()

    data class Box(val x: Int = 0, val y: Int = 0, val w: Int = 576, val h: Int = 288)

    // ListContainerProperty: 1 X 2 Y 3 W 4 H 9 ContainerID 10 Name 11 ItemContainer 12 IsEventCapture
    // List_ItemContainerProperty: 1 ItemCount 3 IsItemSelectBorderEn 4 ItemName(repeated)
    private fun PbWriter.listObject(field: Int, id: Int, name: String, items: List<String>, box: Box, capture: Boolean, border: Boolean) =
        message(field) {
            uint(1, box.x); uint(2, box.y); uint(3, box.w); uint(4, box.h)
            uint(9, id); string(10, name)
            message(11) {
                uint(1, items.size)
                uint(3, if (border) 1 else 0)
                repeatedString(4, items)
            }
            uint(12, if (capture) 1 else 0)
        }

    // TextContainerProperty: 1 X 2 Y 3 W 4 H 9 ContainerID 10 Name 11 IsEventCapture 12 Content
    private fun PbWriter.textObject(field: Int, id: Int, name: String, content: String, box: Box, capture: Boolean) =
        message(field) {
            uint(1, box.x); uint(2, box.y); uint(3, box.w); uint(4, box.h)
            uint(9, id); string(10, name)
            uint(11, if (capture) 1 else 0)
            string(12, content)
        }

    /** Cmd=0. 세션 첫 화면. g2-kit 기본값(280x130, widgetId 10000)을 따른다. */
    fun createStartupList(
        name: String,
        items: List<String>,
        magic: Int,
        box: Box = Box(0, 0, 280, 130),
        widgetId: Int = 10000,
        capture: Boolean = true,
        border: Boolean = true,
    ): ByteArray {
        checkName(name)
        return wrap(Cmd.CREATE_STARTUP_PAGE, magic) {
            message(3) {
                uint(1, 1)
                listObject(2, 1, name, items, box, capture, border)
                uint(5, widgetId)
            }
        }
    }

    /** Cmd=7 텍스트 한 장으로 화면 재구성. capture=true 여야 탭·스와이프 이벤트가 온다. */
    fun rebuildText(name: String, content: String, magic: Int, box: Box = Box(), capture: Boolean = true, id: Int = 1): ByteArray {
        checkName(name)
        return wrap(Cmd.REBUILD_PAGE, magic) {
            message(7) {
                uint(1, 1)
                textObject(3, id, name, content, box, capture)
            }
        }
    }

    /** Cmd=7 리스트로 화면 재구성. */
    fun rebuildList(name: String, items: List<String>, magic: Int, box: Box = Box(), capture: Boolean = true, id: Int = 1): ByteArray {
        checkName(name)
        return wrap(Cmd.REBUILD_PAGE, magic) {
            message(7) {
                uint(1, 1)
                listObject(2, id, name, items, box, capture, true)
            }
        }
    }

    /**
     * Cmd=5 글자만 바꾸기(깜빡임 없음). TextContainerUpgrade: 1 ID 2 Name 3 Offset 4 Length 5 Content.
     * Length는 g2-kit과 같이 UTF-16 글자 수(String.length)로 둔다. 한글이 깨지면 UTF-8 바이트 수로 바꿔 시험할 것.
     */
    fun textUpgrade(id: Int, name: String, content: String, magic: Int): ByteArray {
        checkName(name)
        return wrap(Cmd.UPDATE_TEXT, magic) {
            message(9) {
                uint(1, id); string(2, name); uint(3, 0); uint(4, content.length); string(5, content)
            }
        }
    }

    // ───────── 여러 컨테이너 화면(M3) ─────────

    data class TextSpec(
        val id: Int, val name: String, val box: Box, val content: String, val capture: Boolean = false,
        val borderWidth: Int = 0, val borderColor: Int = 0, val borderRadius: Int = 0, val padding: Int = 0,
    )
    data class ImageSpec(val id: Int, val name: String, val box: Box)

    /** Cmd=7 텍스트·이미지 컨테이너를 한 번에 배치. 이미지는 이후 Cmd=3으로 채워야 보인다. */
    fun rebuildPage(texts: List<TextSpec>, images: List<ImageSpec>, magic: Int): ByteArray {
        (texts.map { it.name } + images.map { it.name }).forEach(::checkName)
        return wrap(Cmd.REBUILD_PAGE, magic) {
            message(7) {
                uint(1, texts.size + images.size)
                for (t in texts) message(3) {
                    uint(1, t.box.x); uint(2, t.box.y); uint(3, t.box.w); uint(4, t.box.h)
                    uint(5, t.borderWidth); uint(6, t.borderColor); uint(7, t.borderRadius); uint(8, t.padding)
                    uint(9, t.id); string(10, t.name)
                    uint(11, if (t.capture) 1 else 0)
                    string(12, t.content)
                }
                // ImageContainerProperty: 1 X 2 Y 3 W 4 H 5 ContainerID 6 Name
                for (i in images) message(4) {
                    uint(1, i.box.x); uint(2, i.box.y); uint(3, i.box.w); uint(4, i.box.h)
                    uint(5, i.id); string(6, i.name)
                }
            }
        }
    }

    /** 이미지 조각 하나 보낼 때 최대 크기(펌웨어 4KB 제한, 여유를 둠) */
    const val IMAGE_FRAGMENT = 3800

    /**
     * Cmd=3 이미지 조각. ImageRawDataUpdate: 1 ID 2 Name 3 MapSessionId 4 MapTotalSize 5 CompressMode
     * 6 MapFragmentIndex 7 MapFragmentPacketSize 8 MapRawData(BMP 바이트)
     */
    fun imageRaw(id: Int, name: String, sessionId: Int, totalSize: Int, fragIndex: Int, data: ByteArray, magic: Int): ByteArray {
        checkName(name)
        return wrap(Cmd.UPDATE_IMAGE_RAW, magic) {
            message(5) {
                uint(1, id); string(2, name); uint(3, sessionId); uint(4, totalSize); uint(5, 0)
                uint(6, fragIndex); uint(7, data.size); bytes(8, data)
            }
        }
    }

    /** Cmd=12. 5초마다 보내야 플러그인 작업이 살아 있다(10초 끊기면 펌웨어가 정리). */
    fun heartbeat(magic: Int, cnt: Int = 0): ByteArray =
        wrap(Cmd.HEARTBEAT, magic) { message(14) { uint(1, cnt) } }

    fun shutdown(magic: Int, exitMode: Int = 0): ByteArray =
        wrap(Cmd.SHUTDOWN_PAGE, magic) { message(11) { uint(1, exitMode) } }

    /** Cmd=15 마이크 켜기/끄기. AudioCtrCmd: 1 AudoFuncEn */
    fun audioControl(enable: Boolean, magic: Int): ByteArray =
        wrap(Cmd.AUDIO_CTR, magic) { message(18) { uint(1, if (enable) 1 else 0) } }

    /**
     * 세션 시작 인사(sid=0x01, app-launch type=2). g2-kit이 실제 캡처에서 가져온 완성 프레임 그대로.
     * 이걸 먼저 보내지 않으면 이후 EvenHub 명령이 전부 무시된다.
     */
    val PRELUDE: ByteArray = intArrayOf(
        0xaa, 0x21, 0x92, 0x13, 0x01, 0x01, 0x01, 0x20, 0x08, 0x02, 0x10, 0x9c,
        0x01, 0x22, 0x0a, 0x1a, 0x08, 0x12, 0x06, 0x12, 0x04, 0x08, 0x00, 0x10,
        0x00, 0xa1, 0x42,
    ).map { it.toByte() }.toByteArray()
    const val PRELUDE_SID = 0x01
    const val PRELUDE_MAGIC = 156

    // ───────── 수신 해석 ─────────

    sealed class Event {
        data class ListSelect(val container: String, val index: Int, val item: String, val type: Int) : Event()
        data class Text(val container: String, val type: Int) : Event()
        data class Sys(val type: Int, val source: Int, val exitReason: Int) : Event()
        data class Private(val container: String, val eventId: Int, val data: Int) : Event()
        data class Ack(val cmd: Int, val magic: Int) : Event()
        data class Unknown(val sid: Int, val flag: Int, val hex: String) : Event()
    }

    fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    fun unhex(s: String) = ByteArray(s.length / 2) { s.substring(2 * it, 2 * it + 2).toInt(16).toByte() }

    /** 완성된 메시지(Reassembler 결과)를 해석. */
    fun decode(sid: Int, flag: Int, pb: ByteArray): Event {
        if (sid != Envelope.SID_EVENHUB) return Event.Unknown(sid, flag, hex(pb))
        val m = PbReader.parse(pb) ?: return Event.Unknown(sid, flag, hex(pb))
        val cmd = m.uint(1)
        val magic = m.uint(2)
        when (cmd) {
            Cmd.OS_NOTIFY_EVENT -> {
                val dev = m.message(13) ?: return Event.Unknown(sid, flag, hex(pb))
                dev.message(1)?.let { // List_ItemEvent: 1 ID 2 Name 3 ItemName 4 ItemIndex 5 EventType
                    return Event.ListSelect(it.string(2), it.uint(4), it.string(3), it.uint(5))
                }
                dev.message(2)?.let { // Text_ItemEvent: 1 ID 2 Name 3 EventType
                    return Event.Text(it.string(2), it.uint(3))
                }
                dev.message(3)?.let { // Sys_ItemEvent: 1 EventType 2 EventSource 3 IMU 4 exitReason
                    return Event.Sys(it.uint(1), it.uint(2), it.uint(4))
                }
                // DevEvent가 비어 있으면 = 모든 필드가 기본값 = 시스템 CLICK
                return Event.Sys(EventType.CLICK, Source.UNKNOWN, 0)
            }
            Cmd.OS_PRIVATE_EVENT -> {
                val p = m.message(16) ?: return Event.Unknown(sid, flag, hex(pb))
                return Event.Private(p.string(2), p.uint(3), p.uint(4))
            }
        }
        return Event.Ack(cmd, magic)
    }

    /** ack 대기용: 메시지 안의 MagicRandom(필드 2). */
    fun magicOf(pb: ByteArray): Int? = PbReader.parse(pb)?.let { if (it.has(2)) it.uint(2) else 0 }
}
