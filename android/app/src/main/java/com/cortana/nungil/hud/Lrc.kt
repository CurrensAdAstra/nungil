package com.cortana.nungil.hud

/** 싱크 가사(LRC) 파서. "[mm:ss.xx] 가사" 줄들을 시간순 목록으로. 안드로이드 의존성 없음. */
object Lrc {
    data class Line(val ms: Long, val text: String)

    private val TAG = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")

    fun parse(lrc: String): List<Line> {
        val out = ArrayList<Line>()
        for (raw in lrc.lines()) {
            val tags = TAG.findAll(raw).toList()
            if (tags.isEmpty()) continue
            val text = raw.substring(tags.last().range.last + 1).trim()
            for (t in tags) {
                val (mm, ss, frac) = t.destructured
                val f = when (frac.length) { 0 -> 0L; 1 -> frac.toLong() * 100; 2 -> frac.toLong() * 10; else -> frac.take(3).toLong() }
                out += Line(mm.toLong() * 60_000 + ss.toLong() * 1000 + f, text)
            }
        }
        return out.sortedBy { it.ms }
    }

    /** position(ms) 시점의 현재 줄 번호. 첫 줄 전이면 -1. */
    fun indexAt(lines: List<Line>, positionMs: Long): Int {
        var lo = 0; var hi = lines.size - 1; var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) ushr 1
            if (lines[mid].ms <= positionMs) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }
}
