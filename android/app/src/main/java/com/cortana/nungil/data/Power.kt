package com.cortana.nungil.data

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.g2.DeviceInfo
import com.cortana.nungil.g2.G2Session

/**
 * 배터리 세 개: 폰(시스템 방송), 안경(설정 하위 시스템 0x09를 3분마다 읽음), 안경집(0x81, 안경이 안경집에 들어갔을 때 알려 준 마지막 값).
 */
object Power {
    private val main = Handler(Looper.getMainLooper())
    private var started = false
    private val listeners = ArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }

    var phone: Int? = null; private set
    var phoneCharging = false; private set
    var glasses: DeviceInfo.Glasses? = null; private set
    var case: DeviceInfo.Case? = null; private set
    var caseAt = 0L; private set

    private fun changed() { listeners.forEach { it() }; Hub.emit("power", toMap()) }

    fun start(ctx: Context) {
        if (started) return
        started = true
        val sticky = ctx.applicationContext.registerReceiver(object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) = onBattery(i)
        }, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        sticky?.let { onBattery(it) }
        main.post(poll)
    }

    private fun onBattery(i: Intent) {
        val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
        val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
        val st = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
        val p = if (level >= 0 && scale > 0) level * 100 / scale else null
        val ch = st == BatteryManager.BATTERY_STATUS_CHARGING || st == BatteryManager.BATTERY_STATUS_FULL
        if (p != phone || ch != phoneCharging) { phone = p; phoneCharging = ch; changed() }
    }

    /** 세션이 열릴 때마다 불러서 안경집 알림을 엿듣게 한다 */
    fun attach(s: G2Session) {
        s.onAnyPb = { _, sid, _, pb ->
            when (sid) {
                DeviceInfo.SID_CASE -> DeviceInfo.parseCase(pb)?.let { c -> main.post { case = c; caseAt = System.currentTimeMillis(); changed() } }
                DeviceInfo.SID_SETTING -> DeviceInfo.parseGlasses(pb)?.let { g -> main.post { if (g != glasses) { glasses = g; changed() } } }
            }
        }
    }

    fun refreshNow() = main.post { query() }

    private fun query() {
        val s = Hub.session ?: return
        if (s.status != G2Session.Status.READY) return
        val m = s.nextMagic()
        s.request(DeviceInfo.SID_SETTING, DeviceInfo.queryGlasses(m), m) { pb ->
            val g = pb?.let { DeviceInfo.parseGlasses(it) } ?: return@request
            main.post { if (g != glasses) { glasses = g; changed() } }
        }
        val m2 = s.nextMagic()
        s.request(DeviceInfo.SID_CASE, DeviceInfo.queryCase(m2), m2) { pb ->
            val c = pb?.let { DeviceInfo.parseCase(it) } ?: return@request
            main.post { case = c; caseAt = System.currentTimeMillis(); changed() }
        }
    }

    private val poll = object : Runnable {
        override fun run() { query(); main.postDelayed(this, 3 * 60_000L) }
    }

    fun batts(): List<com.cortana.nungil.hud.Batt> = listOf(
        com.cortana.nungil.hud.Batt(phone, phoneCharging),
        com.cortana.nungil.hud.Batt(glasses?.battery, glasses?.charging == true),
        com.cortana.nungil.hud.Batt(case?.battery, case?.charging == true),
    )

    /** 안경 설정 바꾸기(폰 앱에서). 끝나면 다시 읽어 화면에 반영 */
    fun applyGlasses(kind: String, on: Boolean, value: Int, cb: (Boolean) -> Unit) {
        val s = Hub.session
        if (s == null || s.status != G2Session.Status.READY) { cb(false); return }
        val m = s.nextMagic()
        val pb = when (kind) {
            "brightness" -> DeviceInfo.setBrightness(m, on, value)
            "headUp" -> DeviceInfo.setHeadUp(m, on, value)
            "wear" -> DeviceInfo.setWearDetect(m, on)
            "silent" -> DeviceInfo.setSilent(m, on)
            else -> { cb(false); return }
        }
        s.request(DeviceInfo.SID_SETTING, pb, m) { reply -> main.post { cb(reply != null); query() } }
    }

    /** 안경 화면용 한 줄: "폰82 안경64↑ 집90" (충전 중 ↑, 모르면 -) */
    fun short(): String {
        fun f(v: Int?, ch: Boolean) = if (v == null) "-" else "$v" + if (ch) "↑" else ""
        return "폰${f(phone, phoneCharging)} 안경${f(glasses?.battery, glasses?.charging == true)} 집${f(case?.battery, case?.charging == true)}"
    }

    fun toMap(): Map<String, Any?> = mapOf(
        "phone" to phone, "phoneCharging" to phoneCharging,
        "glasses" to glasses?.battery, "glassesCharging" to glasses?.charging,
        "case" to case?.battery, "caseCharging" to case?.charging, "caseAt" to (if (caseAt > 0) caseAt else null),
        "glassesInCase" to case?.glassesInCase, "fw" to glasses?.let { "${it.leftFw} / ${it.rightFw}" },
        "brightness" to glasses?.brightness, "brightnessAuto" to glasses?.brightnessAuto, "headUp" to glasses?.headUp,
        "headUpAngle" to glasses?.headUpAngle, "wearDetect" to glasses?.wearDetect, "silent" to glasses?.silent,
    )
}
