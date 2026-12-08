package com.cortana.nungil.hud

/**
 * G2 펌웨어 폰트(LVGL)의 글자 폭. 데이터: resources/g2font.txt (@evenrealities/pretext, MIT).
 * 폰트 순서: evenroster → evenroster_crylgrek → cn(한중일·기호) → evenemoji. 없는 글자는 펌웨어가 빈칸(4px)으로 그린다.
 * 커닝은 무시한다(오차 1~2px).
 */
object G2Font {
    const val SCREEN_W = 576
    const val SCREEN_H = 288
    var lineHeight = 27; private set

    private val glyphs = HashMap<Int, Int>(1024)   // cp → 1/16px
    private var cnDefault = 320
    private var cnStarts = IntArray(0)
    private var cnEnds = IntArray(0)
    private val cnExceptions = HashMap<Int, Int>(4096)

    init { load() }

    private fun load() {
        val stream = G2Font::class.java.classLoader?.getResourceAsStream("g2font.txt")
            ?: G2Font::class.java.getResourceAsStream("/g2font.txt")
            ?: return
        val starts = ArrayList<Int>(); val ends = ArrayList<Int>()
        stream.bufferedReader().useLines { lines ->
            for (line in lines) {
                if (line.length < 2 || line[0] == '#') continue
                val body = line.substring(2)
                when (line[0]) {
                    'L' -> lineHeight = body.trim().toInt()
                    'D' -> cnDefault = body.trim().toInt()
                    'G' -> body.split(' ').forEach { kv ->
                        val i = kv.indexOf(':'); if (i > 0) glyphs.putIfAbsent(kv.substring(0, i).toInt(), kv.substring(i + 1).toInt())
                    }
                    'X' -> body.split(' ').forEach { kv ->
                        val i = kv.indexOf(':'); if (i > 0) cnExceptions[kv.substring(0, i).toInt()] = kv.substring(i + 1).toInt()
                    }
                    'R' -> body.split(' ').forEach { r ->
                        val i = r.indexOf('-'); if (i > 0) { starts += r.substring(0, i).toInt(); ends += r.substring(i + 1).toInt() }
                    }
                }
            }
        }
        cnStarts = starts.toIntArray(); cnEnds = ends.toIntArray()
    }

    private fun inCn(cp: Int): Boolean {
        var lo = 0; var hi = cnStarts.size - 1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            when {
                cp < cnStarts[mid] -> hi = mid - 1
                cp > cnEnds[mid] -> lo = mid + 1
                else -> return true
            }
        }
        return false
    }

    /** 1/16px 단위 폭, 없는 글자면 0 */
    fun rawAdvance(cp: Int): Int {
        glyphs[cp]?.let { return it }
        if (inCn(cp)) return cnExceptions[cp] ?: cnDefault
        return 0
    }

    fun has(cp: Int): Boolean = cp == '\n'.code || rawAdvance(cp) > 0

    /** 한 글자의 픽셀 폭(펌웨어처럼 글자마다 반올림) */
    fun px(cp: Int): Int {
        if (cp == '\n'.code) return 0
        val raw = rawAdvance(cp)
        if (raw == 0) return if (cp >= 32) 4 else 0
        return (raw + 8) shr 4
    }

    fun width(s: String): Int {
        var w = 0; var i = 0
        while (i < s.length) { val cp = s.codePointAt(i); w += px(cp); i += Character.charCount(cp) }
        return w
    }

    /** 펌웨어 폰트에 없는 글자를 비슷한 글자로 바꾸거나 지운다(이모지 등). */
    private val SUBST = mapOf(
        '‼'.code to "!!", '✓'.code to "●", '✔'.code to "●", '❚'.code to "|", '▪'.code to "■",
        '⚠'.code to "!", '“'.code to "\"", '”'.code to "\"", '‘'.code to "'", '’'.code to "'",
        '\t'.code to " ", '\r'.code to "", 0x00A0 to " ", 0x200B to "",
    )

    fun sanitize(s: String): String {
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            i += Character.charCount(cp)
            val sub = SUBST[cp]
            when {
                sub != null -> sb.append(sub)
                has(cp) -> sb.appendCodePoint(cp)
                else -> {} // 없는 글자(이모지 등)는 버린다
            }
        }
        return sb.toString()
    }
}
