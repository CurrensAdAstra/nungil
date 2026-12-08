package com.cortana.nungil.hud

/**
 * 픽셀 단위 줄바꿈·쪽 나누기. 폭은 G2 펌웨어 폰트 실측값(G2Font).
 * 화면 576x288, 줄 높이 27px → 한 화면 10줄.
 */
object Layout {
    /** 텍스트 컨테이너 한도(gotchas: 약 1,000바이트). 여유를 둔다. */
    const val MAX_BYTES = 900

    /** 한 줄에 쓸 수 있는 폭(px). 컨테이너 안쪽 여백을 감안해 조금 줄인다. */
    var maxPx = G2Font.SCREEN_W - 8
    var rows = 10

    fun width(s: String): Int = G2Font.width(s)

    /** 폭이 max(px)를 넘으면 잘라 끝에 … */
    fun truncate(s: String, max: Int = maxPx): String {
        if (width(s) <= max) return s
        val ell = width("…")
        val sb = StringBuilder()
        var w = 0
        var i = 0
        while (i < s.length) {
            val cp = s.codePointAt(i)
            val cw = G2Font.px(cp)
            if (w + cw + ell > max) break
            sb.appendCodePoint(cp); w += cw
            i += Character.charCount(cp)
        }
        return sb.append('…').toString()
    }

    /** 어절(띄어쓰기) 단위 줄바꿈. 한 어절이 한 줄보다 길면 글자 단위로 끊는다. */
    fun wrap(text: String, max: Int = maxPx): List<String> {
        val limit = maxOf(40, max)
        val space = width(" ")
        val out = ArrayList<String>()
        for (raw in text.split('\n')) {
            val para = raw.trimEnd()
            if (para.isEmpty()) { out += ""; continue }
            val line = StringBuilder()
            var w = 0
            for (word in para.split(' ').filter { it.isNotEmpty() }) {
                val ww = width(word)
                val sep = if (line.isEmpty()) 0 else space
                if (w + sep + ww <= limit) {
                    if (sep > 0) line.append(' ')
                    line.append(word); w += sep + ww
                    continue
                }
                if (line.isNotEmpty()) { out += line.toString(); line.setLength(0); w = 0 }
                if (ww <= limit) { line.append(word); w = ww } else {
                    var i = 0
                    while (i < word.length) {
                        val cp = word.codePointAt(i)
                        val cw = G2Font.px(cp)
                        if (w + cw > limit) { out += line.toString(); line.setLength(0); w = 0 }
                        line.appendCodePoint(cp); w += cw
                        i += Character.charCount(cp)
                    }
                }
            }
            if (line.isNotEmpty()) out += line.toString()
        }
        return out
    }

    /** 줄바꿈 후 rows줄씩, 그리고 UTF-8 maxBytes 이하로 쪽을 나눈다. 빈 입력이면 빈 쪽 하나. */
    fun paginate(text: String, max: Int = maxPx, rows: Int = this.rows, maxBytes: Int = MAX_BYTES): List<String> {
        val pages = ArrayList<String>()
        val cur = ArrayList<String>()
        var bytes = 0
        for (l in wrap(text, max)) {
            if (cur.isEmpty() && l.isEmpty()) continue
            val lb = l.toByteArray(Charsets.UTF_8).size + 1
            if (cur.size >= rows || bytes + lb > maxBytes) {
                pages += cur.joinToString("\n"); cur.clear(); bytes = 0
                if (l.isEmpty()) continue
            }
            cur += l; bytes += lb
        }
        if (cur.isNotEmpty() || pages.isEmpty()) pages += cur.joinToString("\n")
        return pages
    }

    /** 여러 줄을 rows줄·maxBytes로 자른다(넘치는 줄은 …). 한 화면짜리용. */
    fun fit(lines: List<String>, max: Int = maxPx, rows: Int = this.rows, maxBytes: Int = MAX_BYTES): String {
        val out = ArrayList<String>()
        var bytes = 0
        for (l in lines) {
            val t = truncate(l, max)
            val b = t.toByteArray(Charsets.UTF_8).size + 1
            if (out.size >= rows || bytes + b > maxBytes) break
            out += t; bytes += b
        }
        return out.joinToString("\n")
    }
}
