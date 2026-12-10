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

    /** 이동 수단(car / walk / bike)에 맞는 TMAP 경로 API 주소 */
    fun routeUrl(mode: String): String = when (mode) {
        "walk", "bike" -> "https://apis.openapi.sk.com/tmap/routes/pedestrian?version=1"
        else -> "https://apis.openapi.sk.com/tmap/routes?version=1"
    }

    /** 이동 수단에 맞는 TMAP 경로 요청 JSON. 자전거는 계단 제외 보행자 경로(searchOption=30)를 쓴다 */
    fun routeRequestBody(
        startLat: Double, startLon: Double, endLat: Double, endLon: Double,
        mode: String = "car", endName: String = "목적지",
        bearingDeg: Int? = null, speedKmh: Int? = null,
    ): String = if (mode == "walk" || mode == "bike") {
        val sn = java.net.URLEncoder.encode("출발", "UTF-8")
        val en = java.net.URLEncoder.encode(endName.trim().ifBlank { "목적지" }.take(40), "UTF-8")
        val opt = if (mode == "bike") "30" else "0"       // 30 = 최단거리 + 계단 제외
        """{"startX":$startLon,"startY":$startLat,"endX":$endLon,"endY":$endLat,""" +
            """"reqCoordType":"WGS84GEO","resCoordType":"WGS84GEO","startName":"$sn","endName":"$en","searchOption":"$opt"}"""
    } else {
        """{"startX":"$startLon","startY":"$startLat","endX":"$endLon","endY":"$endLat",""" +
            """"reqCoordType":"WGS84GEO","resCoordType":"WGS84GEO","searchOption":"0","trafficInfo":"N"""" +
            (bearingDeg?.let { ""","angle":"$it"""" } ?: "") +
            (speedKmh?.let { ""","speed":"$it"""" } ?: "") + "}"
    }

    /** bikeTime = true면 보행자 경로 거리를 자전거 평균 빠르기(약 15km/h) 기준 시간으로 환산한다 */
    fun parseRoute(body: String, bikeTime: Boolean = false): Route {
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
                    // 응답은 선 → 안내 지점 → 선 … 순서로 오므로, 이 지점은 지금까지 이은 선의 마지막 꼭짓점에 있다
                    if (turn != 200 && !Arrows.isPassThrough(turn))
                        guides += Route.Guide(lat, lon, turn, cleanDesc((props["description"] as? String).orEmpty()), line.size - 1)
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
        val finalT = if (bikeTime && totalD > 0) maxOf(60, Math.round(totalD / 4.17).toInt()) else totalT
        return Route(line, guides, totalD, finalT)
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
    data class Info(
        val lines: List<String>, val eta: String?, val remainKm: Double?, val nextDistM: Int?, val remainMin: Int?, val next: String?,
        /** 길안내 목적지 이름("출발지 > 목적지"의 뒤쪽). 알림에서 못 찾으면 null */
        val destination: String? = null,
    )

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
        return Info(lines, eta, km, nextM, min, next, destinationOf(lines))
    }

    /**
     * "출발지 > 목적지"를 가르는 표. 실제 TMAP 길안내 알림에서 본 것은 ">" 하나뿐이고
     * ("경로주행" / "출발한 곳 > 대관령주막"), 나머지는 비슷한 표기를 대비한 것이다.
     */
    private val ARROW = Regex("""\s*(?:>|›|→|➔|➜|▶|⇒)\s*""")
    private val DEST_LABEL = Regex("""^(?:목적지|도착지)\s*[:：]\s*(.+)$""")
    /** "350m 앞", "1.2km 후"가 든 줄은 다음 안내이지 출발·도착 줄이 아니다 */
    private val AHEAD = Regex("""\d\s*k?m\s*(?:앞|후|전방)""", RegexOption.IGNORE_CASE)
    /** 이름이 아니라 거리·시간·시각으로 보이는 글("12.3km", "25분", "18:42 도착") */
    private val NOT_NAME = Regex("""^[\d\s.,:]+(?:km|m|분|시간|초)?(?:\s*(?:남음|도착|예정|후|앞))*$""", RegexOption.IGNORE_CASE)

    private fun isName(s: String) = s.isNotBlank() && s.length <= 60 && !NOT_NAME.matches(s)

    /** 길안내 알림의 글줄에서 목적지 이름을 찾는다. 경유지가 있으면("A > B > C") 마지막이 목적지 */
    fun destinationOf(lines: List<String>): String? {
        for (l in lines) {
            if (AHEAD.containsMatchIn(l)) continue
            val parts = l.split(ARROW).map { it.trim() }
            if (parts.size >= 2 && parts.first().isNotEmpty() && isName(parts.last())) return parts.last()
        }
        for (l in lines) DEST_LABEL.find(l)?.groupValues?.get(1)?.trim()?.let { if (isName(it)) return it }
        return null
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

/**
 * TMAP 앱이 안내하는 목적지를 이름만 보고 장소로 바꾸기(안드로이드 의존성 없음).
 * 알림에는 목적지 이름만 있고 좌표가 없어서 장소 검색으로 찾는다. 엉뚱한 곳으로 안내하면 안 되므로
 * 이름이 꼭 같은 곳이 한 군데일 때만 스스로 정하고, 아니면 폰 앱에서 고르게 한다(고른 곳은 기억해 둔다).
 */
object TmapFollow {
    sealed class Pick {
        /** 이곳으로 안내한다 */
        data class One(val poi: Tmap.Poi) : Pick()
        /** 스스로 정하지 못했다: 후보를 보여 주고 고르게 한다 */
        data class Ask(val candidates: List<Tmap.Poi>) : Pick()
        /** 검색 결과가 없다 */
        object None : Pick()
    }

    /** 같은 곳이 좌표만 조금 달리 여러 번 올라 있는 것(정문·주차장 입구 등)으로 보는 거리(m) */
    const val SAME_PLACE_M = 300.0
    const val MAX_CANDIDATES = 8
    /** 이보다 짧은 이름(글자·숫자만 셈)은 스스로 정하지 않는다 */
    const val MIN_NAME_LEN = 3
    const val MAX_PLACES = 50

    /** 이름 견주기: 빈칸·기호·대소문자는 무시한다 */
    fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    /**
     * found = 목적지 이름으로 찾은 장소들(정확도 순).
     * remainKm(알림에 남은 거리가 있을 때)과 here(지금 위치)를 알면, 그 거리로는 갈 수 없는 곳을 뺀다:
     * 직선거리가 남은 길보다 길 수는 없고, 길이 돌아가도 직선의 몇 배를 넘지는 않는다.
     */
    fun choose(name: String, found: List<Tmap.Poi>, remainKm: Double? = null, here: Pair<Double, Double>? = null): Pick {
        if (found.isEmpty()) return Pick.None
        val key = norm(name)
        var exact = found.filter { norm(it.name) == key }
        if (remainKm != null && here != null) exact = exact.filter {
            val straight = Route.dist(here, it.lat to it.lon) / 1000.0
            straight <= remainKm * 1.1 + 0.5 && remainKm <= straight * 3 + 3
        }
        if (exact.isEmpty()) return Pick.Ask(found.take(MAX_CANDIDATES))
        // "집" "회사" 같은 한두 글자 이름은 TMAP에 저장해 둔 내 장소일 때가 많다: 같은 이름의 가게로 안내하지 않게 묻는다
        if (key.length < MIN_NAME_LEN) return Pick.Ask(exact.take(MAX_CANDIDATES))
        val first = exact.first()
        return if (exact.all { Route.dist(first.lat to first.lon, it.lat to it.lon) <= SAME_PLACE_M }) Pick.One(first)
        else Pick.Ask(exact.take(MAX_CANDIDATES))
    }

    // ── 기억해 둔 곳: 목적지 이름 → 장소(새것이 앞). 한 줄에 하나, 칸은 탭으로 가른다 ──
    private fun cell(s: String) = s.replace('\t', ' ').replace('\n', ' ')

    fun encode(places: List<Pair<String, Tmap.Poi>>): String =
        places.joinToString("\n") { (n, p) -> listOf(n, p.name, p.address, p.lat.toString(), p.lon.toString()).joinToString("\t") { cell(it) } }

    fun decode(s: String): List<Pair<String, Tmap.Poi>> = s.split('\n').mapNotNull { l ->
        val f = l.split('\t')
        if (f.size != 5 || f[0].isBlank()) return@mapNotNull null
        val lat = f[3].toDoubleOrNull() ?: return@mapNotNull null
        val lon = f[4].toDoubleOrNull() ?: return@mapNotNull null
        f[0] to Tmap.Poi(f[1], f[2], lat, lon)
    }

    fun lookup(places: List<Pair<String, Tmap.Poi>>, name: String): Tmap.Poi? = norm(name).let { k -> places.firstOrNull { norm(it.first) == k }?.second }

    /** name을 맨 앞에 넣는다(같은 이름이 있었으면 바꾼다). 오래된 것은 MAX_PLACES개를 넘으면 버린다 */
    fun remember(places: List<Pair<String, Tmap.Poi>>, name: String, poi: Tmap.Poi): List<Pair<String, Tmap.Poi>> =
        (listOf(cell(name) to poi) + forget(places, name)).take(MAX_PLACES)

    fun forget(places: List<Pair<String, Tmap.Poi>>, name: String): List<Pair<String, Tmap.Poi>> = norm(name).let { k -> places.filter { norm(it.first) != k } }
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
