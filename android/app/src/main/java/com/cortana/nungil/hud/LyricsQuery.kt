package com.cortana.nungil.hud

/**
 * 유튜브 뮤직이 넘기는 제목·가수를 가사 DB 검색용으로 다듬는다. 안드로이드 의존성 없음.
 * 예) "밤편지 (Through the Night)" / "IU - Topic" → 제목 후보 ["밤편지 (Through the Night)", "밤편지", "Through the Night"], 가수 "IU"
 */
object LyricsQuery {
    private val BRACKETS = Regex("""\s*[(\[【][^)\]】]*[)\]】]""")
    private val NOISE = Regex("""(?i)\s*[-–|]\s*(official|lyric|audio|m/?v|music video|live|remaster(ed)?).*$""")
    private val FEAT = Regex("""(?i)\s*\(?\b(feat\.?|ft\.?|with)\b.*$""")

    fun cleanArtist(artist: String): String =
        artist.replace(Regex("""(?i)\s*-\s*topic$"""), "")
            .split(Regex("""\s*(,|&| x | X |/|·)\s*"""))
            .first().trim()

    /** 괄호 안 내용(영문 제목 등)도 후보로 쓴다. 중복 없이 순서 유지. */
    fun titleCandidates(title: String): List<String> {
        val out = LinkedHashSet<String>()
        val t = title.trim()
        out += t
        val noNoise = NOISE.replace(t, "").trim()
        out += noNoise
        val noFeat = FEAT.replace(noNoise, "").trim()
        out += noFeat
        val bare = BRACKETS.replace(noFeat, "").trim()
        out += bare
        Regex("""[(\[]([^)\]]+)[)\]]""").findAll(noFeat).map { it.groupValues[1].trim() }
            .filter { it.isNotEmpty() && !it.contains(Regex("(?i)feat|ft\\.|official|remaster|live")) }
            .forEach { out += it }
        return out.filter { it.isNotBlank() }
    }
}
