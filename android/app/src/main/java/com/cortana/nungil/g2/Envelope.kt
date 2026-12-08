package com.cortana.nungil.g2

/**
 * G2 BLE 전송 봉투(envelope). g2-kit ble/envelope.ts, ble/crc.ts를 Kotlin으로 옮긴 것.
 *
 * 송신(폰→안경): aa 21 <seq> <len> <총조각> <조각번호(1부터)> <sid> <flag> <pb...> [마지막 조각에만 CRC 2바이트(LE)]
 * 수신(안경→폰): aa 12 … 같은 구조
 *
 * 주의(gotchas.md):
 *  - 한 메시지의 모든 조각은 같은 seq를 쓴다(조각마다 올리면 펌웨어가 통째로 버림).
 *  - CRC는 CRC-16/CCITT-FALSE, pb 전체(모든 조각을 이은 것)에 대해 계산.
 */
object Envelope {
    const val SYNC = 0xAA
    const val TX = 0x21
    const val RX = 0x12

    const val FLAG_REQUEST = 0x20
    const val FLAG_RESPONSE = 0x00
    const val FLAG_NOTIFY = 0x01
    const val FLAG_NOTIFY_ALT = 0x06

    const val SID_APP = 0x01
    const val SID_SETTING = 0x09
    const val SID_STATE_CHANGE = 0x0d
    const val SID_EVENHUB = 0xe0

    const val DEFAULT_CHUNK = 232

    fun crc16CcittFalse(data: ByteArray): Int {
        var crc = 0xFFFF
        for (byte in data) {
            crc = crc xor ((byte.toInt() and 0xFF) shl 8)
            repeat(8) {
                crc = if (crc and 0x8000 != 0) ((crc shl 1) xor 0x1021) and 0xFFFF else (crc shl 1) and 0xFFFF
            }
        }
        return crc and 0xFFFF
    }

    fun frame(pb: ByteArray, seq: Int, sid: Int, flag: Int, chunkSize: Int = DEFAULT_CHUNK): List<ByteArray> {
        val crc = crc16CcittFalse(pb)
        val total = maxOf(1, (pb.size + 2 + chunkSize - 1) / chunkSize)
        val frames = ArrayList<ByteArray>(total)
        var off = 0
        for (i in 0 until total) {
            val last = i == total - 1
            val chunk: ByteArray = if (last) {
                val rest = pb.copyOfRange(off, pb.size)
                off = pb.size
                rest + byteArrayOf((crc and 0xFF).toByte(), (crc shr 8 and 0xFF).toByte())
            } else {
                val c = pb.copyOfRange(off, off + chunkSize)
                off += chunkSize
                c
            }
            val f = ByteArray(8 + chunk.size)
            f[0] = SYNC.toByte()
            f[1] = TX.toByte()
            f[2] = (seq and 0xFF).toByte()
            f[3] = chunk.size.toByte()
            f[4] = total.toByte()
            f[5] = (i + 1).toByte()
            f[6] = sid.toByte()
            f[7] = flag.toByte()
            chunk.copyInto(f, 8)
            frames += f
        }
        return frames
    }

    data class Frame(
        val isTx: Boolean,
        val seq: Int,
        val totalFrags: Int,
        val fragIdx: Int,
        val sid: Int,
        val flag: Int,
        /** 이 조각의 내용(마지막 조각이면 CRC 제외) */
        val chunk: ByteArray,
    )

    fun parse(raw: ByteArray): Frame? {
        if (raw.size < 10 || (raw[0].toInt() and 0xFF) != SYNC) return null
        val dir = raw[1].toInt() and 0xFF
        if (dir != TX && dir != RX) return null
        val len = raw[3].toInt() and 0xFF
        val total = raw[4].toInt() and 0xFF
        val idx = raw[5].toInt() and 0xFF
        val isLast = idx >= total
        val end = minOf(raw.size, 8 + len)
        val chunkEnd = if (isLast) maxOf(8, end - 2) else end
        return Frame(
            isTx = dir == TX,
            seq = raw[2].toInt() and 0xFF,
            totalFrags = total,
            fragIdx = idx,
            sid = raw[6].toInt() and 0xFF,
            flag = raw[7].toInt() and 0xFF,
            chunk = raw.copyOfRange(8, chunkEnd),
        )
    }

    /** 수신 조각을 seq 기준으로 모아 완성된 메시지(sid, flag, pb)를 돌려준다. */
    class Reassembler {
        private data class Pending(val total: Int, val parts: Array<ByteArray?>, val sid: Int, val flag: Int)
        private val pending = HashMap<Int, Pending>()

        data class Message(val sid: Int, val flag: Int, val seq: Int, val pb: ByteArray)

        fun push(raw: ByteArray): Message? {
            val f = parse(raw) ?: return null
            if (f.totalFrags <= 1) return Message(f.sid, f.flag, f.seq, f.chunk)
            val p = pending.getOrPut(f.seq) { Pending(f.totalFrags, arrayOfNulls(f.totalFrags), f.sid, f.flag) }
            if (f.fragIdx !in 1..p.total) return null
            p.parts[f.fragIdx - 1] = f.chunk
            if (p.parts.any { it == null }) return null
            pending.remove(f.seq)
            val pb = p.parts.fold(ByteArray(0)) { acc, b -> acc + b!! }
            return Message(p.sid, p.flag, f.seq, pb)
        }
    }
}
