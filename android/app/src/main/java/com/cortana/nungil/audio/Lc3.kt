package com.cortana.nungil.audio

/**
 * LC3 디코더(google/liblc3, JNI). 안경 마이크는 10ms·16kHz·모노 프레임(40바이트)을 보낸다.
 */
class Lc3(dtUs: Int = 10_000, srHz: Int = 16_000) : AutoCloseable {
    private var h: Long = nativeNew(dtUs, srHz)
    val frameSamples: Int = if (h != 0L) nativeFrameSamples(h) else 0

    init { require(h != 0L) { "LC3 디코더를 만들지 못함" } }

    /** 반환: 0 성공, 1 손실 보정, 음수 오류 */
    fun decode(src: ByteArray, off: Int, len: Int, out: ShortArray, outOff: Int): Int = nativeDecode(h, src, off, len, out, outOff)
    /** 프레임을 잃어버렸을 때 앞뒤를 이어 메운다 */
    fun conceal(out: ShortArray, outOff: Int): Int = nativeDecode(h, null, 0, 0, out, outOff)

    override fun close() { if (h != 0L) { nativeFree(h); h = 0 } }

    companion object {
        init { System.loadLibrary("nungil_lc3") }
        @JvmStatic private external fun nativeNew(dtUs: Int, srHz: Int): Long
        @JvmStatic private external fun nativeDecode(h: Long, src: ByteArray?, off: Int, len: Int, out: ShortArray, outOff: Int): Int
        @JvmStatic private external fun nativeFrameSamples(h: Long): Int
        @JvmStatic private external fun nativeFree(h: Long)
    }
}

/**
 * 안경 마이크 묶음(왼쪽 다리 render 알림): 205바이트 = 40바이트 LC3 프레임 5개(각 10ms) + 5바이트 꼬리.
 * 꼬리 마지막 바이트(204)는 0~255로 도는 묶음 번호 → 빠진 묶음은 손실 보정으로 메운다.
 * 출처: g2-kit(MIT) ble/lc3-decoder.ts
 */
class G2MicDecoder : AutoCloseable {
    companion object {
        const val PACKET = 205
        const val FRAME = 40
        const val FRAMES = 5
        const val RATE = 16_000
        const val SAMPLES = 160 * FRAMES // 50ms
        fun isAudio(b: ByteArray) = b.size == PACKET
    }

    private val lc3 = Lc3()
    private var last = -1
    var lostPackets = 0; private set
    var packets = 0; private set

    /** 묶음 하나 → PCM(빠진 묶음이 있으면 그만큼 메운 소리가 앞에 붙는다) */
    fun decode(p: ByteArray): ShortArray? {
        if (p.size != PACKET) return null
        val counter = p[PACKET - 1].toInt() and 0xff
        val gap = if (last < 0) 0 else ((counter - last - 1) and 0xff).let { if (it > 20) 0 else it }
        last = counter
        packets++
        lostPackets += gap
        val out = ShortArray((gap + 1) * SAMPLES)
        var o = 0
        repeat(gap * FRAMES) { lc3.conceal(out, o); o += 160 }
        for (f in 0 until FRAMES) { lc3.decode(p, f * FRAME, FRAME, out, o); o += 160 }
        return out
    }

    fun reset() { last = -1 }
    override fun close() = lc3.close()
}
