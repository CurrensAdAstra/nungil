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

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val nm = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            nm?.createNotificationChannel(NotificationChannel(CHANNEL, "안경 연결", NotificationManager.IMPORTANCE_LOW))
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        val n: Notification = Notification.Builder(this, CHANNEL)
            .setContentTitle("눈길")
            .setContentText("G2 안경과 연결 중")
            .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
            .setContentIntent(open)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            // 위치 권한이 있을 때만 location 형식을 붙인다(없이 붙이면 SecurityException).
            // 이걸 붙여 두면 화면이 꺼져도 운전 모드가 GPS를 계속 받는다.
            val loc = checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == android.content.pm.PackageManager.PERMISSION_GRANTED
            var type = ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE
            if (loc) type = type or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
            startForeground(NOTIF_ID, n, type)
        } else {
            startForeground(NOTIF_ID, n)
        }
        Hub.session(this).connect()
        return START_STICKY
    }

    override fun onDestroy() {
        Hub.session?.disconnect()
        super.onDestroy()
    }
}
