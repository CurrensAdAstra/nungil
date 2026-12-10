package com.cortana.nungil.g2

import java.io.ByteArrayOutputStream

/**
 * 아주 작은 protobuf(proto3) 인코더/디코더.
 * G2 펌웨어 메시지 몇 개만 다루므로 코드 생성기 없이 직접 쓴다.
 * proto3 규칙대로 기본값(0, 빈 문자열)은 쓰지 않는다 — g2-kit(protobuf-es)과 같은 바이트가 나온다.
 */
class PbWriter {
    private val out = ByteArrayOutputStream()

    fun toByteArray(): ByteArray = out.toByteArray()

    private fun varint(v: Long) {
        var x = v
        while (true) {
            if (x and 0x7FL.inv() == 0L) {
                out.write(x.toInt())
                return
            }
            out.write(((x and 0x7F) or 0x80).toInt())
            x = x ushr 7
        }
    }

    private fun tag(field: Int, wire: Int) = varint(((field shl 3) or wire).toLong())

    /** uint32 / enum. 0이면 생략(proto3). */
    fun uint(field: Int, v: Int): PbWriter {
        if (v != 0) {
            tag(field, 0)
            varint(v.toLong() and 0xFFFFFFFFL)
        }
        return this
    }

    /** string. 빈 문자열이면 생략(proto3). */
    fun string(field: Int, v: String?): PbWriter {
        if (!v.isNullOrEmpty()) bytes(field, v.toByteArray(Charsets.UTF_8))
        return this
    }

    /** repeated string 은 빈 값도 원소이므로 생략하지 않는다. */
    fun repeatedString(field: Int, values: List<String>): PbWriter {
        for (v in values) {
            val b = v.toByteArray(Charsets.UTF_8)
            tag(field, 2)
            varint(b.size.toLong())
            out.write(b)
        }
        return this
    }

    fun bytes(field: Int, v: ByteArray): PbWriter {
        tag(field, 2)
        varint(v.size.toLong())
        out.write(v)
        return this
    }

    /** 하위 메시지. 비어 있어도 필드가 "설정됨"을 알리기 위해 항상 쓴다(protobuf-es와 동일). */
    fun message(field: Int, build: PbWriter.() -> Unit): PbWriter {
        val inner = PbWriter().apply(build).toByteArray()
        return bytes(field, inner)
    }
}

/** 필드 번호 → 값 목록. varint는 Long, length-delimited는 ByteArray. */
class PbMessage(private val fields: Map<Int, List<Any>>) {
    fun uint(field: Int): Int = (fields[field]?.lastOrNull() as? Long)?.toInt() ?: 0
    fun has(field: Int): Boolean = fields.containsKey(field)
    fun bytes(field: Int): ByteArray? = fields[field]?.lastOrNull() as? ByteArray
    fun string(field: Int): String = bytes(field)?.toString(Charsets.UTF_8) ?: ""
    fun message(field: Int): PbMessage? = bytes(field)?.let { PbReader.parse(it) }
    fun strings(field: Int): List<String> =
        fields[field].orEmpty().filterIsInstance<ByteArray>().map { it.toString(Charsets.UTF_8) }
    /** 들어 있는 칸 번호(처음 나온 순서) */
    val fieldNumbers: Set<Int> get() = fields.keys
    /** 그 칸의 값들: varint는 Long, 길이가 있는 값(문자열·하위 메시지·고정 폭)은 ByteArray */
    fun values(field: Int): List<Any> = fields[field].orEmpty()
}

object PbReader {
    /** 잘못된 입력이면 null. */
    fun parse(b: ByteArray): PbMessage? {
        val map = LinkedHashMap<Int, MutableList<Any>>()
        var i = 0
        fun readVarint(): Long? {
            var result = 0L
            var shift = 0
            while (i < b.size && shift < 64) {
                val c = b[i++].toInt() and 0xFF
                result = result or ((c and 0x7F).toLong() shl shift)
                if (c and 0x80 == 0) return result
                shift += 7
            }
            return null
        }
        while (i < b.size) {
            val key = readVarint() ?: return null
            val field = (key ushr 3).toInt()
            val wire = (key and 7).toInt()
            if (field == 0) return null
            val v: Any = when (wire) {
                0 -> readVarint() ?: return null
                1 -> { if (i + 8 > b.size) return null; val s = b.copyOfRange(i, i + 8); i += 8; s }
                2 -> {
                    val len = readVarint()?.toInt() ?: return null
                    if (len < 0 || i + len > b.size) return null
                    val s = b.copyOfRange(i, i + len); i += len; s
                }
                5 -> { if (i + 4 > b.size) return null; val s = b.copyOfRange(i, i + 4); i += 4; s }
                else -> return null
            }
            map.getOrPut(field) { mutableListOf() }.add(v)
        }
        return PbMessage(map)
    }
}
