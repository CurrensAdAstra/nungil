package com.cortana.nungil.data

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.os.Parcelable
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.Msg
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.CopyOnWriteArrayList

/**
 * 메시지 앱 알림 모음. 알림 리스너가 채우고 화면이 읽는다.
 * 개수 = 아직 지워지지 않은 알림 속 메시지 수(앱 아이콘 숫자와 다를 수 있음).
 */
object MessageStore {
    /** 패키지 → 짧은 이름. 여기에 없는 앱은 무시. */
    val APPS: Map<String, String> = linkedMapOf(
        "com.kakao.talk" to "카톡",
        "org.telegram.messenger" to "텔레",
        "org.telegram.messenger.web" to "텔레",
        "com.samsung.android.messaging" to "문자",
        "com.google.android.apps.messaging" to "문자",
        "com.google.android.gm" to "메일",
        "com.samsung.android.email.provider" to "메일",
        "com.Slack" to "슬랙",
        "com.discord" to "디코",
    )

    /** 안경에 안 띄울 앱(짧은 이름). 폰 앱 설정에서 고른다 */
    @Volatile var muted: Set<String> = emptySet()
    private var rawCounts: Map<String, Int> = emptyMap()
    val counts: Map<String, Int> get() = rawCounts.filterKeys { it !in muted }
    @Volatile var lastAdded: Msg? = null; private set
    private val recent = ArrayList<Msg>()
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    fun onChange(l: () -> Unit) { listeners += l }
    private fun changed() = listeners.forEach { runCatching { it() } }

    @Synchronized fun recent(): List<Msg> = recent.filter { it.app !in muted }
    val appNames: List<String> get() = APPS.values.distinct()

    @Synchronized fun add(m: Msg) {
        if (recent.any { it.key == m.key && it.text == m.text }) return
        recent.add(0, m)
        while (recent.size > 40) recent.removeAt(recent.size - 1)
        lastAdded = m
        Hub.emit("message", mapOf("app" to m.app, "sender" to m.sender, "text" to m.text))
        changed()
    }

    fun setCounts(c: Map<String, Int>) {
        if (c == rawCounts) return
        rawCounts = c
        lastAdded = null
        Hub.emit("counts", counts)
        changed()
    }

    fun isAccessGranted(ctx: Context): Boolean {
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(ctx, NotifService::class.java).flattenToString()
        return flat.split(':').any { it.equals(me, ignoreCase = true) }
    }
}

/**
 * 알림 리스너. 설정 > 알림 > 기기 및 앱 알림(알림 접근) 에서 "눈길"을 허용해야 동작한다.
 * 같은 권한으로 미디어 세션(유튜브 뮤직 등)도 읽는다 → MediaWatcher.
 */
class NotifService : NotificationListenerService() {

    override fun onListenerConnected() {
        Hub.log("알림 접근 연결됨")
        recount()
        MediaWatcher.start(this)
    }

    override fun onListenerDisconnected() {
        MediaWatcher.stop()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName in DriveSource.TMAP_PACKAGES) { tmap(sbn); return }
        val app = MessageStore.APPS[sbn.packageName] ?: return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) { recount(); return }
        val ex = n.extras ?: return
        val last = lastMessage(ex)
        val sender = last?.first?.takeIf { it.isNotBlank() }
            ?: ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = last?.second
            ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (text.isNotBlank()) {
            val t = LocalDateTime.ofInstant(Instant.ofEpochMilli(sbn.postTime), ZoneId.systemDefault())
            MessageStore.add(Msg(sbn.key, app, sender, text.trim(), t))
        }
        recount()
    }

    /** TMAP 길안내 알림: 글을 모두 넘긴다(어떤 칸에 뭐가 오는지는 판마다 다르다) */
    private fun tmap(sbn: StatusBarNotification) {
        val ex = sbn.notification?.extras ?: return
        val fields = listOf(
            ex.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            ex.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            ex.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            ex.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString(),
            ex.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString(),
        )
        val ongoing = (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT) != 0
        DriveSource.onTmapNotice(sbn.key, fields, ongoing)
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        if (sbn.packageName in DriveSource.TMAP_PACKAGES) { DriveSource.onTmapGone(sbn.key); return }
        if (MessageStore.APPS.containsKey(sbn.packageName)) recount()
    }

    private fun recount() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val c = LinkedHashMap<String, Int>()
        for (sbn in active) {
            val app = MessageStore.APPS[sbn.packageName] ?: continue
            val n = sbn.notification ?: continue
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            val msgs = n.extras?.let { messagesArray(it) }
            c[app] = (c[app] ?: 0) + (msgs?.size?.takeIf { it > 0 } ?: 1)
        }
        MessageStore.setCounts(c)
    }

    @Suppress("DEPRECATION")
    private fun messagesArray(ex: Bundle): Array<Parcelable>? = ex.getParcelableArray(Notification.EXTRA_MESSAGES)

    /** MessagingStyle 알림이면 마지막 메시지(보낸 사람, 내용). */
    private fun lastMessage(ex: Bundle): Pair<String?, String>? {
        val arr = messagesArray(ex) ?: return null
        val b = arr.lastOrNull() as? Bundle ?: return null
        val text = b.getCharSequence("text")?.toString() ?: return null
        val sender = b.getCharSequence("sender")?.toString()
        return sender to text
    }
}
