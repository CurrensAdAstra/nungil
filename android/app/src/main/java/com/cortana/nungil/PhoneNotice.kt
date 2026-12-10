package com.cortana.nungil

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent

/** 폰 알림창에 띄우는 알림(배터리 부족처럼 안경을 쓰고 있지 않을 때도 알아야 하는 것) */
object PhoneNotice {
    private const val CHANNEL = "alerts"

    fun show(context: Context, id: Int, title: String, text: String) {
        runCatching {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            nm.createNotificationChannel(NotificationChannel(CHANNEL, "알림", NotificationManager.IMPORTANCE_DEFAULT))
            val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
            val n = Notification.Builder(context, CHANNEL)
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            nm.notify(id, n)
        }.onFailure { Hub.log("폰 알림을 띄우지 못했습니다: ${it.message}") }
    }
}
