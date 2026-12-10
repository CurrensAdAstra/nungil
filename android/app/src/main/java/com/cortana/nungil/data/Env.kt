package com.cortana.nungil.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.WeatherForecast
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 시계 옆에 띄울 지역·기온·비 예보. 30분마다(대략 위치 → 동네 이름, Open-Meteo 현재 기온 + 12시간 강수 예보).
 * Open-Meteo는 키 없이 쓰는 무료 날씨 API.
 */
object Env {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var ctx: Context
    private var started = false
    private val listeners = ArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }

    var region: String? = null; private set
    var tempC: Int? = null; private set
    var sky: String? = null; private set
    var code: Int? = null; private set
    var rain: String? = null; private set
    var rainDetail: String? = null; private set
    /** 오늘·내일·모레 하루 예보("내일 날씨" 답) */
    var days: List<com.cortana.nungil.hud.WeatherForecast.Day> = emptyList(); private set
    var updatedAt = 0L; private set
    /** 지역 이름을 마지막으로 찾은 자리. 여기서 2km 안이면 이름은 그대로 쓴다(주소 찾기 호출을 줄인다) */
    private var regionAt: Location? = null

    fun start(c: Context) {
        if (started) return
        started = true; ctx = c.applicationContext
        main.post(loop)
    }

    private val loop = object : Runnable {
        override fun run() { refresh(); main.postDelayed(this, 30 * 60_000L) }
    }

    @SuppressLint("MissingPermission")
    fun refresh() {
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        val last = runCatching {
            listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, "fused")
                .mapNotNull { p -> runCatching { lm.getLastKnownLocation(p) }.getOrNull() }
                .maxByOrNull { it.time }
        }.getOrNull()
        val fresh = last != null && System.currentTimeMillis() - last.time < 20 * 60_000L
        if (fresh) { update(last!!); return }
        // 오래됐으면 한 번 새로 받기(네트워크 위치, 배터리 적게)
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, null, ctx.mainExecutor) { l -> (l ?: last)?.let { update(it) } }
            } else last?.let { update(it) }
        } catch (e: SecurityException) { /* 위치 권한 없음 */ }
    }

    private fun update(l: Location) {
        // 지역 이름은 멀리(2km 넘게) 움직였을 때만 다시 찾는다. 기온은 30분마다 그대로 받는다
        val needRegion = region == null || (regionAt?.distanceTo(l) ?: Float.MAX_VALUE) >= 2000f
        io.execute {
            val reg = if (!needRegion) null else runCatching {
                @Suppress("DEPRECATION")
                Geocoder(ctx, Locale.KOREA).getFromLocation(l.latitude, l.longitude, 1)?.firstOrNull()?.let { a ->
                    // "서울특별시 광진구", "경기도 성남시 분당구"
                    listOfNotNull(a.adminArea, a.locality, a.subLocality).distinct().joinToString(" ").ifBlank { null }
                }
            }.getOrNull()
            val w = runCatching { fetchWeather(l.latitude, l.longitude) }.getOrNull()
            main.post {
                if (reg != null) { region = reg; regionAt = l }
                if (w != null) {
                    tempC = w.tempC; sky = WeatherForecast.skyName(w.code); code = w.code
                    rain = w.rain; rainDetail = w.rainDetail; days = w.days
                }
                updatedAt = System.currentTimeMillis()
                listeners.forEach { it() }
                Hub.emit("env", toMap())
            }
        }
    }

    private fun fetchWeather(lat: Double, lon: Double): WeatherForecast.Result {
        val url = "https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code,precipitation&hourly=precipitation_probability,precipitation,weather_code&forecast_hours=12&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&forecast_days=3&timezone=auto"
            .format(Locale.US, lat, lon)
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        val body = c.inputStream.bufferedReader().use { it.readText() }
        return WeatherForecast.parse(body)
    }

    /** WMO 날씨 코드 → 짧은 말 */
    fun skyName(code: Int) = WeatherForecast.skyName(code)

    /** 헤이 이븐이 날씨 물음에 답할 때 쓰는 것(아직 아무것도 받지 못했으면 null) */
    fun forAnswer(): com.cortana.nungil.hud.LocalAnswer.WeatherNow? =
        if (tempC == null && days.isEmpty()) null
        else com.cortana.nungil.hud.LocalAnswer.WeatherNow(region, tempC, sky, rainDetail, days.map { com.cortana.nungil.hud.LocalAnswer.Day(it.date, it.code, it.tMax, it.tMin, it.pop) })

    /** 시계 옆 표시용 */
    fun weather() = com.cortana.nungil.hud.Pages.Weather(region, tempC?.let { t -> "$t° " + (sky ?: "") }?.trim(), code, rain)

    /** "광진구  3° 맑음  16시 비 70%" (모르는 건 빼고) */
    fun line(): String? {
        val parts = listOfNotNull(
            region,
            tempC?.let { "$it°" + (sky?.takeIf { s -> s.isNotBlank() }?.let { s -> " $s" } ?: "") },
            rain?.takeIf { it.isNotBlank() },
        )
        return parts.joinToString("  ").ifBlank { null }
    }

    fun toMap(): Map<String, Any?> = mapOf(
        "region" to region, "tempC" to tempC, "sky" to sky, "code" to code,
        "rain" to rain, "rainDetail" to rainDetail, "line" to line(),
    )
}
