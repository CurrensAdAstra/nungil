package com.cortana.nungil.data

import android.annotation.SuppressLint
import android.content.Context
import android.location.Geocoder
import android.location.Location
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.Json
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 시계 옆에 띄울 지역·기온. 30분마다(대략 위치 → 동네 이름, Open-Meteo 현재 기온).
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
    var updatedAt = 0L; private set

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
        io.execute {
            val reg = runCatching {
                @Suppress("DEPRECATION")
                Geocoder(ctx, Locale.KOREA).getFromLocation(l.latitude, l.longitude, 1)?.firstOrNull()?.let { a ->
                    // "서울특별시 광진구", "경기도 성남시 분당구"
                    listOfNotNull(a.adminArea, a.locality, a.subLocality).distinct().joinToString(" ").ifBlank { null }
                }
            }.getOrNull()
            val w = runCatching { weather(l.latitude, l.longitude) }.getOrNull()
            main.post {
                if (reg != null) region = reg
                if (w != null) { tempC = w.first; sky = skyName(w.second); code = w.second }
                updatedAt = System.currentTimeMillis()
                listeners.forEach { it() }
                Hub.emit("env", mapOf("region" to region, "tempC" to tempC, "sky" to sky))
            }
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun weather(lat: Double, lon: Double): Pair<Int, Int> {
        val c = URL("https://api.open-meteo.com/v1/forecast?latitude=%.3f&longitude=%.3f&current=temperature_2m,weather_code".format(Locale.US, lat, lon)).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        val body = c.inputStream.bufferedReader().use { it.readText() }
        val cur = (Json.parse(body) as Map<String, Any?>)["current"] as Map<String, Any?>
        val t = (cur["temperature_2m"] as Number).toDouble()
        val code = (cur["weather_code"] as? Number)?.toInt() ?: -1
        return Math.round(t).toInt() to code
    }

    /** WMO 날씨 코드 → 짧은 말 */
    fun skyName(code: Int) = when (code) {
        0 -> "맑음"; 1 -> "대체로 맑음"; 2 -> "구름 조금"; 3 -> "흐림"
        45, 48 -> "안개"; in 51..57 -> "이슬비"; in 61..67 -> "비"; in 71..77 -> "눈"
        in 80..82 -> "소나기"; 85, 86 -> "눈"; in 95..99 -> "뇌우"; else -> ""
    }

    /** 시계 옆 표시용 */
    fun weather() = com.cortana.nungil.hud.Pages.Weather(region, tempC?.let { t -> "$t° " + (sky ?: "") }?.trim(), code)

    /** "광진구  3° 맑음" (모르는 건 빼고) */
    fun line(): String? {
        val parts = listOfNotNull(region, tempC?.let { "$it°" + (sky?.takeIf { s -> s.isNotBlank() }?.let { s -> " $s" } ?: "") })
        return parts.joinToString("  ").ifBlank { null }
    }
}
