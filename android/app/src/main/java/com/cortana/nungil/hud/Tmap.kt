package com.cortana.nungil.hud

/**
 * TMAP Open API 응답 해석(안드로이드 의존성 없음, 시험 가능).
 *  - 장소 검색: GET /tmap/pois?version=1  → searchPoiInfo.pois.poi[] (숫자도 문자열로 옴)
 *  - 자동차 경로: POST /tmap/routes?version=1 → GeoJSON FeatureCollection
 *      Point: 안내 지점(turnType, description; 200 출발, 201 도착), 첫 Point에 totalDistance/totalTime
 *      LineString: 경로선 [[경도, 위도], ...]
 */
object Tmap {
    data class Poi(val name: String, val address: String, val lat: Double, val lon: Double)

    private fun num(v: Any?): Double? = when (v) {
        is Number -> v.toDouble()
        is String -> v.toDoubleOrNull()
        else -> null
    }

    @Suppress("UNCHECKED_CAST")
    private fun obj(v: Any?) = v as? Map<String, Any?>
    private fun arr(v: Any?) = v as? List<Any?>

    fun parsePois(body: String): List<Poi> {
        if (body.isBlank()) return emptyList()
        val root = obj(Json.parse(body)) ?: return emptyList()
        val list = arr(obj(obj(root["searchPoiInfo"])?.get("pois"))?.get("poi")) ?: return emptyList()
        return list.mapNotNull { p ->
            val m = obj(p) ?: return@mapNotNull null
            val lat = num(m["frontLat"]) ?: num(m["noorLat"]) ?: return@mapNotNull null
            val lon = num(m["frontLon"]) ?: num(m["noorLon"]) ?: return@mapNotNull null
            val road = listOfNotNull(m["roadName"] as? String, (m["firstBuildNo"] as? String)?.takeIf { it.isNotBlank() && it != "0" })
                .filter { it.isNotBlank() }.joinToString(" ")
            val addr = listOfNotNull(m["upperAddrName"] as? String, m["middleAddrName"] as? String,
                road.ifBlank { m["lowerAddrName"] as? String })
                .filter { it.isNotBlank() }.joinToString(" ")
            Poi((m["name"] as? String).orEmpty(), addr, lat, lon)
        }
    }

    fun parseRoute(body: String): Route {
        val root = obj(Json.parse(body)) ?: error("경로 응답이 비었음")
        val feats = arr(root["features"]) ?: error("경로 응답에 features 없음")
        val line = ArrayList<Pair<Double, Double>>()
        val guides = ArrayList<Route.Guide>()
        var totalD = 0; var totalT = 0
        for (f in feats) {
            val fm = obj(f) ?: continue
            val g = obj(fm["geometry"]) ?: continue
            val props = obj(fm["properties"]) ?: emptyMap()
            when (g["type"]) {
                "Point" -> {
                    val c = arr(g["coordinates"]) ?: continue
                    val lon = num(c.getOrNull(0)) ?: continue; val lat = num(c.getOrNull(1)) ?: continue
                    num(props["totalDistance"])?.let { totalD = it.toInt() }
                    num(props["totalTime"])?.let { totalT = it.toInt() }
                    // turnType이 아예 없으면 -1(번호 0은 TMAP 표에서 휴게소라 구분한다)
                    val turn = num(props["turnType"])?.toInt() ?: -1
                    // 출발지(200)와 알릴 것이 없는 지점(안내없음·휴게소·주의 정보)은 안내 목록에서 뺀다
                    if (turn != 200 && !Arrows.isPassThrough(turn))
                        guides += Route.Guide(lat, lon, turn, cleanDesc((props["description"] as? String).orEmpty()))
                }
                "LineString" -> {
                    for (c in arr(g["coordinates"]) ?: emptyList()) {
                        val cc = arr(c) ?: continue
                        val p = (num(cc.getOrNull(1)) ?: continue) to (num(cc.getOrNull(0)) ?: continue)
                        if (line.isEmpty() || line.last() != p) line += p
                    }
                }
            }
        }
        if (line.size < 2) error("경로선이 없음")
        return Route(line, guides, totalD, totalT)
    }

    /** "강남대로를 따라 500m 이동 후 역삼역사거리에서 우회전" 같은 문장을 안경 한 줄에 맞게 줄인다 */
    fun cleanDesc(s: String): String {
        val t = s.replace(Regex("\\s+"), " ").trim()
        val i = t.indexOf(" 이동 후 ")
        return if (i >= 0) t.substring(i + " 이동 후 ".length) else t
    }
}

/**
 * TMAP 앱이 길안내 중에 띄우는 알림을 읽어 쓰기(공개 API가 없어서). 알림 글 모양은 앱 판마다 다를 수 있어
 * 숫자 꼴만 느슨하게 뽑는다: "도착 18:42" / "18:42 도착", "12.3km", "350m", "25분".
 */
object TmapNotice {
    data class Info(val lines: List<String>, val eta: String?, val remainKm: Double?, val nextDistM: Int?, val remainMin: Int?, val next: String?)

    private val ETA = Regex("""(?:도착\s*(?:예정)?\s*(?:시각|시간)?\s*:?\s*(?:오전|오후)?\s*(\d{1,2}:\d{2}))|(?:(\d{1,2}:\d{2})\s*도착)""")
    private val KM = Regex("""(\d+(?:[.,]\d+)?)\s*km""", RegexOption.IGNORE_CASE)
    private val M = Regex("""(\d{1,4})\s*m(?![a-z])""", RegexOption.IGNORE_CASE)
    private val MIN = Regex("""(?:(\d+)\s*시간\s*)?(\d+)\s*분""")

    fun parse(fields: List<String?>): Info {
        val lines = fields.filterNotNull().flatMap { it.split('\n') }.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val all = lines.joinToString(" ")
        val eta = ETA.find(all)?.let { it.groupValues[1].ifBlank { it.groupValues[2] } }
        val km = KM.find(all)?.groupValues?.get(1)?.replace(',', '.')?.toDoubleOrNull()
        // "앞" 이 붙은 거리 = 다음 안내까지
        val nextM = Regex("""(\d{1,4})\s*m\s*(?:앞|후)""").find(all)?.groupValues?.get(1)?.toIntOrNull()
            ?: Regex("""(\d+(?:\.\d+)?)\s*km\s*(?:앞|후)""").find(all)?.groupValues?.get(1)?.toDoubleOrNull()?.let { (it * 1000).toInt() }
        val min = MIN.find(all)?.let { (it.groupValues[1].toIntOrNull() ?: 0) * 60 + (it.groupValues[2].toIntOrNull() ?: 0) }
        val next = lines.firstOrNull { l -> listOf("좌회전", "우회전", "직진", "유턴", "출구", "진입", "합류", "방면", "교차로", "고속").any { it in l } }
        return Info(lines, eta, km, nextM, min, next)
    }

    fun turnKind(text: String?): Arrows.Kind = when {
        text == null -> Arrows.Kind.NONE
        "유턴" in text || "U턴" in text -> Arrows.Kind.UTURN
        "좌회전" in text -> Arrows.Kind.LEFT
        "우회전" in text -> Arrows.Kind.RIGHT
        "왼쪽" in text -> Arrows.Kind.SLIGHT_LEFT
        "오른쪽" in text -> Arrows.Kind.SLIGHT_RIGHT
        "직진" in text -> Arrows.Kind.STRAIGHT
        "도착" in text -> Arrows.Kind.ARRIVE
        else -> Arrows.Kind.NONE
    }
}

/** 아주 작은 JSON 해석기(Map/List/String/Double/Boolean/null) */
object Json {
    fun parse(s: String): Any? = P(s).run { ws(); val v = value(); ws(); v }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            return when (val c = s[i]) {
                '{' -> { i++; val m = LinkedHashMap<String, Any?>(); ws()
                    if (s[i] == '}') { i++; return m }
                    while (true) { ws(); val k = str(); ws(); expect(':'); m[k] = value(); ws()
                        if (s[i] == ',') { i++; continue }; expect('}'); return m } }
                '[' -> { i++; val l = ArrayList<Any?>(); ws()
                    if (s[i] == ']') { i++; return l }
                    while (true) { l += value(); ws(); if (s[i] == ',') { i++; continue }; expect(']'); return l } }
                '"' -> str()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> { val st = i; while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
                    if (st == i) error("JSON 오류 @$i '$c'"); s.substring(st, i).toDouble() }
            }
        }
        fun expect(c: Char) { if (s[i] != c) error("JSON 오류 @$i: '$c' 필요"); i++ }
        fun str(): String {
            expect('"'); val b = StringBuilder()
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return b.toString()
                    '\\' -> when (val e = s[i++]) {
                        'n' -> b.append('\n'); 't' -> b.append('\t'); 'r' -> b.append('\r'); 'b' -> b.append('\b'); 'f' -> b.append('\u000c')
                        'u' -> { b.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                        else -> b.append(e)
                    }
                    else -> b.append(c)
                }
            }
        }
    }
}
