package com.cortana.nungil

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder

/**
 * 포그라운드 서비스: 폰이 주머니에 있고 앱이 뒤로 가도 안경 BLE 연결과 하트비트가 끊기지 않게 프로세스를 지킨다.
 * 실제 연결 로직은 Hub.session 에 있다.
 */
class GlassesService : Service() {
    companion object {
        private const val CHANNEL = "glasses"
        private const val NOTIF_ID = 1001

        fun start(context: Context) {
            val i = Intent(context, GlassesService::class.java)
            if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(i) else context.startService(i)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, GlassesService::class.java))
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    /** 알림에 보이는 한 줄: 지금 연결 상태(와 안경 배터리) */
    private fun statusText() = com.cortana.nungil.hud.Format.connectionText(Hub.session?.status?.name ?: "IDLE", com.cortana.nungil.data.Power.glasses?.battery)
    private var shownText = ""
    private var statusSink: Hub.Sink? = null

    private fun notification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return Notification.Builder(this, CHANNEL)
            .setContentTitle("눈길")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        LogStore.init(this)
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm?.createNotificationChannel(NotificationChannel(CHANNEL, "안경 연결", NotificationManager.IMPORTANCE_LOW))
        }
        shownText = statusText()
        val n: Notification = notification(shownText)
        // 연결 상태나 안경 배터리가 바뀌면 알림의 글도 바꾼다(끊겼는데 "연결 중"으로 남지 않게)
        if (statusSink == null) statusSink = object : Hub.Sink {
            override fun emit(type: String, data: Map<String, Any?>) {
                if (type != "status" && type != "power") return
                val text = statusText()
                if (text == shownText) return
                shownText = text
                runCatching { getSystemService(NotificationManager::class.java)?.notify(NOTIF_ID, notification(text)) }
            }
        }.also { Hub.addSink(it) }
        if (Build.VERSION.SDK_INT >= 29) {
            fun granted(p: String) = checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED
            val base = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            // 위치 권한이 있을 때만 location 형식을 붙인다(없이 붙이면 SecurityException).
            // 이걸 붙여 두면 화면이 꺼져도 운전 모드가 GPS를 계속 받는다.
            val loc = if (granted(android.Manifest.permission.ACCESS_FINE_LOCATION)) ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION else 0
            // 마이크 권한이 있으면 microphone 형식도 붙인다: 폰 화면이 꺼져 있을 때도 음성인식("헤이 이븐", 받아쓰기)을 쓸 수 있게.
            // (안경 마이크 소리를 넣어 주더라도 폰의 음성인식이 부른 앱의 마이크 사용 자격을 확인할 수 있어서다. 화면이 꺼진 상태의 동작은 기기에서 확인해야 한다)
            val mic = if (Build.VERSION.SDK_INT >= 30 && granted(android.Manifest.permission.RECORD_AUDIO)) ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE else 0
            // 앱이 화면에 없을 때 서비스가 다시 시작되면 위치·마이크 형식은 거절될 수 있다 → 되는 데까지 줄여서 시작한다
            val tries = listOf(base or loc or mic, base or loc, base).distinct()
            for ((i, type) in tries.withIndex()) {
                try {
                    startForeground(NOTIF_ID, n, type)
                    if (i > 0) Hub.log("포그라운드 서비스를 줄인 형식($type)으로 시작했습니다")
                    break
                } catch (e: Exception) {
                    if (i == tries.size - 1) throw e
                    Hub.log("포그라운드 서비스 형식 $type 거절: ${e.message}")
                }
            }
        } else {
            startForeground(NOTIF_ID, n)
        }
        Hub.session(this).connect()
        return START_STICKY
    }

    override fun onDestroy() {
        statusSink?.let { Hub.removeSink(it) }
        statusSink = null
        Hub.session?.disconnect()
        super.onDestroy()
    }
}
