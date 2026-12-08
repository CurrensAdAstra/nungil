package com.cortana.nungil.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.Pages
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/**
 * 걷기·자전거.
 *  - 오늘 걸음 수: 폰 걸음 센서(TYPE_STEP_COUNTER, 활동 인식 권한). 자정 기준으로 센다.
 *  - 기록: 걷기/자전거를 시작하면 GPS로 거리·시간·빠르기를 재고, 끝내면 노트(운동 기록.md)에 한 줄 남긴다.
 */
object ActivityTracker {
    private lateinit var ctx: Context
    private var prefs: SharedPreferences? = null
    private val listeners = ArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }
    private fun changed() { listeners.forEach { it() }; Hub.emit("activity", toMap()) }

    // ── 걸음 ──
    @Volatile private var counter = -1L
    val stepsToday: Int?
        get() {
            if (counter < 0) return null
            val p = prefs ?: return null
            val today = LocalDate.now().toString()
            var base = p.getLong("stepBase", -1)
            if (p.getString("stepDay", "") != today || base < 0 || counter < base) { // 새 날 또는 재부팅
                base = if (p.getString("stepDay", "") == today && counter < base) 0 else counter
                p.edit().putString("stepDay", today).putLong("stepBase", base).apply()
            }
            return (counter - base).toInt()
        }

    fun init(c: Context) {
        if (prefs != null) return
        ctx = c.applicationContext
        prefs = ctx.getSharedPreferences("activity", Context.MODE_PRIVATE)
        startSteps()
    }

    /** 권한을 받은 뒤 다시 부른다 */
    fun startSteps() {
        val sm = ctx.getSystemService(SensorManager::class.java) ?: return
        val s = sm.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return
        runCatching { sm.unregisterListener(stepListener) }
        runCatching { sm.registerListener(stepListener, s, SensorManager.SENSOR_DELAY_NORMAL) }
    }

    private var lastStepEmit = 0L
    private val stepListener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) {
            counter = e.values[0].toLong()
            stepsToday // 기준 맞추기
            val t = System.currentTimeMillis()
            if (t - lastStepEmit > 5_000) { lastStepEmit = t; changed() }
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    }

    // ── 기록(걷기/자전거) ──
    enum class Kind(val title: String) { WALK("걷기"), BIKE("자전거") }
    var kind: Kind? = null; private set
    var startedAt = 0L; private set
    var distanceM = 0.0; private set
    var speedKmh: Double? = null; private set
    private var stepsAtStart = -1L
    private var last: Location? = null
    val active get() = kind != null

    @SuppressLint("MissingPermission")
    fun start(k: Kind) {
        if (active) stop()
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        try {
            lm.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gps, Looper.getMainLooper())
        } catch (e: SecurityException) { Hub.log("위치 권한이 없어 거리는 못 재요"); }
        kind = k; startedAt = System.currentTimeMillis(); distanceM = 0.0; speedKmh = null; last = null
        stepsAtStart = counter
        Hub.log("${k.title} 기록 시작")
        changed()
    }

    fun stop() {
        val k = kind ?: return
        runCatching { ctx.getSystemService(LocationManager::class.java)?.removeUpdates(gps) }
        kind = null
        val min = (System.currentTimeMillis() - startedAt) / 60_000.0
        val line = "- ${LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))} ${k.title} " +
            "%.2fkm %d분".format(distanceM / 1000, min.toInt()) +
            (sessionSteps()?.let { " ${"%,d".format(it)}걸음" } ?: "") +
            (if (min > 0.5 && distanceM > 50) " 평균 %.1fkm/h".format(distanceM / 1000 / (min / 60)) else "") + "\n"
        runCatching {
            val f = NoteStore.file("운동 기록.md")
            if (!f.exists()) f.writeText("# 운동 기록\n\n")
            f.appendText(line)
        }
        prefs?.edit()?.putString("lastSession", line.removePrefix("- ").trim())?.apply()
        Hub.log("${k.title} 기록 끝: ${line.trim()}")
        changed()
    }

    fun sessionSteps(): Int? = if (stepsAtStart >= 0 && counter >= stepsAtStart) (counter - stepsAtStart).toInt() else null
    val lastSession get() = prefs?.getString("lastSession", null)

    private val gps = object : LocationListener {
        override fun onLocationChanged(l: Location) {
            if (l.hasSpeed()) speedKmh = l.speed * 3.6
            val p = last
            if (l.accuracy <= 25f) {
                if (p != null) {
                    val d = p.distanceTo(l).toDouble()
                    // 서 있을 때 GPS 흔들림은 빼고(2m 미만), 순간이동(초당 30m 넘게)도 뺀다
                    val dt = ((l.time - p.time) / 1000.0).coerceAtLeast(0.5)
                    if (d >= 2 && d / dt < 30) distanceM += d
                }
                last = l
            }
            changed()
        }
    }

    // ── 화면용 ──
    fun elapsedMs() = if (active) System.currentTimeMillis() - startedAt else 0L

    /** 걷기는 페이스(분'초"/km), 자전거는 km/h */
    fun paceText(): String? {
        val k = kind ?: return null
        val hours = elapsedMs() / 3_600_000.0
        if (distanceM < 30 || hours <= 0) return null
        val avg = distanceM / 1000 / hours
        return if (k == Kind.WALK) {
            val secPerKm = (3600 / avg).toInt()
            "%d'%02d\"/km".format(secPerKm / 60, secPerKm % 60)
        } else "%.1fkm/h".format(speedKmh ?: avg)
    }

    fun overlay(): String? = kind?.let { "${it.title} %.1fkm".format(distanceM / 1000) }

    fun cardLines(): List<String> {
        val k = kind
        return if (k != null) listOfNotNull(
            "● ${k.title} " + Pages.mmss(elapsedMs()),
            "%.2fkm".format(distanceM / 1000) + (paceText()?.let { "   $it" } ?: ""),
            sessionSteps()?.let { "${"%,d".format(it)}걸음" },
            stepsToday?.let { "오늘 ${"%,d".format(it)}걸음" },
        ) else listOfNotNull(
            stepsToday?.let { "오늘 ${"%,d".format(it)}걸음" } ?: "걸음 수: 활동 권한 필요",
            lastSession?.let { "지난 기록: $it" },
            "탭해서 걷기·자전거 시작",
        )
    }

    fun toMap(): Map<String, Any?> = mapOf(
        "stepsToday" to stepsToday, "kind" to kind?.name, "elapsedMs" to elapsedMs(), "distanceM" to distanceM,
        "pace" to paceText(), "sessionSteps" to sessionSteps(), "lastSession" to lastSession,
    )
}
