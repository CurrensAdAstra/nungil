package com.cortana.nungil.data

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.VibrationEffect
import android.os.Vibrator
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.Pages

/**
 * 타이머 하나. 모든 모드 위에 떠 있다(다른 화면에서는 구석에 ◐ 04:32).
 * 끝나면: 안경 화면을 켜고 타이머 화면으로 바꾼 뒤 '끝' 글자를 깜빡이고, 폰을 진동시킨다.
 * 메인 스레드에서만 다룬다(ScreenManager 시계가 check()를 부른다).
 */
object TimerStore {
    private lateinit var ctx: Context
    fun init(c: Context) { ctx = c.applicationContext }

    var label = ""; private set
    var totalMs = 5 * 60_000L; private set
    private var remainPaused = totalMs
    private var endAt = 0L
    var running = false; private set
    var finished = false; private set
    var onFinished: (() -> Unit)? = null
    private val listeners = ArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }
    private fun changed() { listeners.forEach { it() }; Hub.emit("timer", toMap()) }

    fun remainMs(now: Long = System.currentTimeMillis()): Long = if (running) (endAt - now).coerceAtLeast(0) else remainPaused

    fun set(ms: Long, name: String = "") {
        cancelAlarm()
        totalMs = ms.coerceIn(10_000L, 24 * 3_600_000L); remainPaused = totalMs
        label = name; running = false; finished = false
        changed()
    }

    fun start() {
        if (finished) { dismiss(); return }
        if (running) return
        if (remainPaused <= 0) remainPaused = totalMs
        endAt = System.currentTimeMillis() + remainPaused
        running = true
        schedule()
        changed()
    }

    fun pause() {
        if (!running) return
        remainPaused = remainMs(); running = false
        cancelAlarm()
        changed()
    }

    /** 수업 타이머 등: 지정한 시각까지(오늘, 지났으면 내일) 바로 시작 */
    fun until(hour: Int, minute: Int, name: String) {
        val now = java.time.LocalDateTime.now()
        var end = now.withHour(hour).withMinute(minute).withSecond(0).withNano(0)
        if (!end.isAfter(now)) end = end.plusDays(1)
        val ms = java.time.Duration.between(now, end).toMillis()
        set(ms, name.ifBlank { "%02d:%02d까지".format(hour, minute) })
        start()
    }

    // ── 폰이 잠들어도 정확히 끝나게: 정확한 알람(허용 안 됐으면 조금 늦을 수 있는 알람) ──
    private fun alarmIntent() = PendingIntent.getBroadcast(ctx, 7, Intent(ctx, TimerAlarmReceiver::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    private fun schedule() = runCatching {
        val am = ctx.getSystemService(AlarmManager::class.java) ?: return@runCatching
        val exact = android.os.Build.VERSION.SDK_INT < 31 || am.canScheduleExactAlarms()
        if (exact) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, alarmIntent())
        else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, alarmIntent())
    }
    private fun cancelAlarm() = runCatching { ctx.getSystemService(AlarmManager::class.java)?.cancel(alarmIntent()) }

    fun toggle() = if (running) pause() else start()

    fun reset() { running = false; finished = false; remainPaused = totalMs; cancelAlarm(); changed() }

    fun dismiss() { finished = false; running = false; remainPaused = totalMs; cancelAlarm(); changed() }

    /** 멈춘 상태에서는 전체 시간을, 도는 중에는 남은 시간을 ±로 바꾼다 */
    fun adjust(deltaMs: Long) {
        if (finished) return
        if (running) { endAt = maxOf(System.currentTimeMillis() + 10_000L, endAt + deltaMs); totalMs = maxOf(totalMs + deltaMs, 10_000L); schedule() }
        else if (remainPaused == totalMs) { totalMs = (totalMs + deltaMs).coerceIn(60_000L, 24 * 3_600_000L); remainPaused = totalMs }
        else remainPaused = (remainPaused + deltaMs).coerceIn(10_000L, 24 * 3_600_000L)
        changed()
    }

    /** 0.5초마다. 화면을 다시 그려야 하면 true */
    fun check(): Boolean {
        if (!running) return false
        if (remainMs() > 0) return true
        running = false; finished = true; remainPaused = 0
        vibrate()
        changed()
        onFinished?.invoke()
        return true
    }

    private fun vibrate() = runCatching {
        @Suppress("DEPRECATION")
        val v = ctx.getSystemService(Vibrator::class.java) ?: return@runCatching
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 400, 200, 400, 200, 800), -1))
    }

    /** 다른 화면 구석에 띄울 남은 시간(안 쓰는 중이면 null) */
    fun overlay(): String? = when {
        finished -> "◐ 끝"
        running || remainPaused < totalMs -> "◐ " + Pages.mmss(remainMs()) + if (running) "" else " ‖"
        else -> null
    }

    fun page(blinkOn: Boolean) = Pages.Timer(totalMs, remainMs(), running, finished, label, blinkOn)

    fun toMap(): Map<String, Any?> = mapOf(
        "label" to label, "totalMs" to totalMs, "remainMs" to remainMs(), "running" to running, "finished" to finished,
        "endAt" to (if (running) endAt else null),
    )
}

/** 타이머 끝 알람: 프로세스를 깨워 바로 확인한다 */
class TimerAlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        TimerStore.init(context)
        com.cortana.nungil.Hub.session(context) // 화면 엔진이 아직 없으면 띄운다
        android.os.Handler(android.os.Looper.getMainLooper()).post { TimerStore.check() }
    }
}
