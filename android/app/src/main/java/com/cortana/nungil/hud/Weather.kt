package com.cortana.nungil.hud

/**
 * Open-Meteo 현재 날씨 + 앞으로 12시간 비·눈 예보 해석(안드로이드 의존성 없음, 단위 시험 가능).
 * 무료 API(키 없음):
 *   current=temperature_2m,weather_code,precipitation
 *   hourly=precipitation_probability,precipitation,weather_code&forecast_hours=12&timezone=auto
 *   daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&forecast_days=3
 */
object WeatherForecast {
    /**
     * 한 시간 동안의 예보. Open-Meteo의 시간별 강수량·강수 확률은 "그 시각까지의 한 시간" 값이다(preceding hour):
     * "16:00" 줄 = 15:00~16:00. 그래서 hour는 그 한 시간이 시작하는 시(15)로 둔다.
     */
    data class HourSlot(val hour: Int, val prob: Int, val mm: Double, val code: Int)
    data class Result(
        val tempC: Int,
        val code: Int,
        val precipMm: Double,
        val hours: List<HourSlot>,
        /** 안경 화면용 짧은 비·눈 예보(예: "16시 비 70%", "비 · 18시 그침"). 맑으면 null */
        val rain: String?,
        /** 폰 앱용 설명 한 줄(예: "16시부터 비 예보 (70%)", "당분간 비 소식 없음") */
        val rainDetail: String,
        /** 오늘부터 며칠의 하루 예보("내일 날씨" 답에 쓴다). daily를 받지 않았으면 비어 있다 */
        val days: List<Day> = emptyList(),
    )
    /** 하루 예보: 날씨 코드, 최고·최저 기온, 가장 높은 강수 확률 */
    data class Day(val date: java.time.LocalDate, val code: Int, val tMax: Int?, val tMin: Int?, val pop: Int?)

    fun skyName(code: Int) = when (code) {
        0 -> "맑음"; 1 -> "대체로 맑음"; 2 -> "구름 조금"; 3 -> "흐림"
        45, 48 -> "안개"; in 51..57 -> "이슬비"; in 61..67 -> "비"; in 71..77 -> "눈"
        in 80..82 -> "소나기"; 85, 86 -> "눈"; in 95..99 -> "뇌우"; else -> ""
    }

    fun isSnow(code: Int) = code in 71..77 || code in 85..86
    fun isPrecipCode(code: Int) = code in 51..67 || code in 71..77 || code in 80..86 || code in 95..99

    @Suppress("UNCHECKED_CAST")
    fun parse(body: String): Result {
        val root = Json.parse(body) as Map<String, Any?>
        val cur = root["current"] as Map<String, Any?>
        val temp = Math.round((cur["temperature_2m"] as Number).toDouble()).toInt()
        val code = (cur["weather_code"] as? Number)?.toInt() ?: -1
        val precipMm = (cur["precipitation"] as? Number)?.toDouble() ?: 0.0

        // 지금 시각(timezone=auto면 그 지역 시각, "2026-12-10T14:15"). 이미 끝난 시간대(줄의 시각 ≤ 지금)는 뺀다:
        // forecast_hours로 받으면 첫 줄이 "지금 시의 정각" = 지난 한 시간이다
        val curTime = (cur["time"] as? String)?.trim()?.takeIf { it.length >= 13 }
        val hourly = root["hourly"] as? Map<String, Any?>
        val times = (hourly?.get("time") as? List<Any?>).orEmpty()
        val probs = (hourly?.get("precipitation_probability") as? List<Any?>).orEmpty()
        val mms = (hourly?.get("precipitation") as? List<Any?>).orEmpty()
        val codes = (hourly?.get("weather_code") as? List<Any?>).orEmpty()
        val slots = ArrayList<HourSlot>(times.size)
        for (i in times.indices) {
            val ts = times[i] as? String ?: continue
            if (curTime != null && ts <= curTime) continue
            val h = parseHour(ts)?.let { (it + 23) % 24 } ?: continue
            val p = (probs.getOrNull(i) as? Number)?.toInt()?.coerceIn(0, 100) ?: 0
            val mm = (mms.getOrNull(i) as? Number)?.toDouble()?.coerceAtLeast(0.0) ?: 0.0
            val c = (codes.getOrNull(i) as? Number)?.toInt() ?: -1
            slots += HourSlot(h, p, mm, c)
        }
        val (summary, detail) = summarizeRain(code, precipMm, slots)
        return Result(temp, code, precipMm, slots, summary, detail, parseDays(root["daily"] as? Map<String, Any?>))
    }

    /** daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max */
    @Suppress("UNCHECKED_CAST")
    private fun parseDays(daily: Map<String, Any?>?): List<Day> {
        if (daily == null) return emptyList()
        val times = (daily["time"] as? List<Any?>).orEmpty()
        fun col(k: String) = (daily[k] as? List<Any?>).orEmpty()
        val codes = col("weather_code"); val max = col("temperature_2m_max"); val min = col("temperature_2m_min"); val pops = col("precipitation_probability_max")
        return times.indices.mapNotNull { i ->
            val d = (times[i] as? String)?.let { runCatching { java.time.LocalDate.parse(it.take(10)) }.getOrNull() } ?: return@mapNotNull null
            Day(d, (codes.getOrNull(i) as? Number)?.toInt() ?: -1,
                (max.getOrNull(i) as? Number)?.let { Math.round(it.toDouble()).toInt() },
                (min.getOrNull(i) as? Number)?.let { Math.round(it.toDouble()).toInt() },
                (pops.getOrNull(i) as? Number)?.toInt()?.coerceIn(0, 100))
        }
    }

    private fun parseHour(iso: String): Int? {
        val t = iso.indexOf('T')
        if (t < 0 || t + 3 > iso.length) return null
        return iso.substring(t + 1, t + 3).toIntOrNull()?.takeIf { it in 0..23 }
    }

    /** 지금 강수 여부와 앞으로 12시간 예보로 짧은 요약(안경용)과 설명(폰 앱용)을 만든다 */
    fun summarizeRain(curCode: Int, curPrecipMm: Double, hours: List<HourSlot>): Pair<String?, String> {
        val rainingNow = isPrecipCode(curCode) || curPrecipMm >= 0.1
        if (rainingNow) {
            val word = if (isSnow(curCode)) "눈" else "비"
            // 다음 시간부터 처음으로 비·눈이 그치는 시각을 찾는다
            val dry = hours.drop(1).firstOrNull { !isPrecipCode(it.code) && it.prob < 30 && it.mm < 0.1 }
            return if (dry != null) {
                "$word · ${dry.hour}시 그침" to "지금 $word 내림 · ${dry.hour}시쯤 그칠 예정"
            } else {
                "$word 계속" to "당분간 ${word}가 이어질 예정"
            }
        }
        val wet = hours.firstOrNull { it.prob >= 40 || it.mm >= 0.2 || isPrecipCode(it.code) }
        if (wet != null) {
            val word = if (isSnow(wet.code)) "눈" else "비"
            val p = if (wet.prob > 0) " ${wet.prob}%" else ""
            return "${wet.hour}시 $word$p" to "${wet.hour}시부터 $word 예보" + (if (wet.prob > 0) " (${wet.prob}%)" else "")
        }
        val maxProb = hours.maxOfOrNull { it.prob } ?: 0
        if (maxProb >= 25) {
            return "강수 ${maxProb}%" to "앞으로 12시간 강수 확률 최대 ${maxProb}%"
        }
        return null to "당분간 비 소식 없음"
    }
}
