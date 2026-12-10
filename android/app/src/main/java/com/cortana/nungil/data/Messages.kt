package com.cortana.nungil.data

import android.app.Notification
import android.app.PendingIntent
import android.app.RemoteInput
import android.content.Intent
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

    /**
     * 이미 떠 있던 알림의 내용을 채워 넣는다(새 메시지로 치지 않는다: 화면을 켜거나 알림을 띄우지 않음).
     * 앱을 새로 깔거나 다시 켠 직후에는 알림 개수만 세어져서 "메시지 3개"인데 내용은 비어 있었다.
     */
    @Synchronized fun restore(list: List<Msg>): Int {
        var n = 0
        for (m in list) if (recent.none { it.key == m.key && it.text == m.text }) { recent += m; n++ }
        if (n == 0) return 0
        recent.sortByDescending { it.time }
        while (recent.size > 40) recent.removeAt(recent.size - 1)
        lastAdded = null
        changed()
        return n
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
 * 알림의 "답장"(빠른 답장) 길. 알림 이름표(sbn.key = Msg.key) → 보낼 길. 알림이 사라지면 같이 지운다.
 * 보내는 것은 사용자가 안경에서 확인(오른쪽 탭)했을 때만 한다: 이 저장소는 길만 쥐고 있고, 스스로 보내는 일은 없다.
 */
object ReplyStore {
    class Handle(val intent: PendingIntent, val inputs: Array<RemoteInput>)
    private val handles = java.util.concurrent.ConcurrentHashMap<String, Handle>()

    /** 실제로 보내기(모의 시험에서는 바꿔 끼운다): 알림의 답장 칸에 글을 넣고 그 동작을 실행한다 */
    internal var deliver: (Context, Handle, String) -> Unit = { ctx, h, text ->
        val intent = Intent()
        val results = Bundle()
        for (r in h.inputs) results.putCharSequence(r.resultKey, text)
        RemoteInput.addResultsToIntent(h.inputs, intent, results)
        h.intent.send(ctx, 0, intent)
    }

    /** 알림에 글을 써넣는 답장 동작이 있으면 기억한다(없으면 지운다) */
    fun put(key: String, n: Notification) {
        val h = n.actions?.firstNotNullOfOrNull { a ->
            val inputs = a.remoteInputs?.filter { it.allowFreeFormInput }.orEmpty()
            val send = a.actionIntent
            if (inputs.isEmpty() || send == null) null else Handle(send, inputs.toTypedArray())
        }
        if (h != null) handles[key] = h else handles.remove(key)
    }
    internal fun putHandle(key: String, h: Handle) { handles[key] = h }
    fun remove(key: String) { handles.remove(key) }
    fun canReply(key: String) = handles.containsKey(key)

    /** 보냈으면 null, 못 보냈으면 까닭 */
    fun send(ctx: Context, key: String, text: String): String? {
        val h = handles[key] ?: return "답장할 알림이 사라졌어요."
        return runCatching { deliver(ctx, h, text); null }.getOrElse { "보내지 못했어요.\n${it.message ?: it.javaClass.simpleName}" }
    }
}

/**
 * 알림 리스너. 설정 > 알림 > 기기 및 앱 알림(알림 접근) 에서 "눈길"을 허용해야 동작한다.
 * 같은 권한으로 미디어 세션(유튜브 뮤직 등)도 읽는다 → MediaWatcher.
 */
class NotifService : NotificationListenerService() {

    override fun onListenerConnected() {
        Hub.log("알림 접근 연결됨")
        importActive()
        recount()
        MediaWatcher.start(this)
    }

    /** 지금 떠 있는 메시지 알림들의 내용을 읽어 온다 */
    private fun importActive() {
        val active = runCatching { activeNotifications }.getOrNull() ?: return
        val found = ArrayList<Msg>()
        // 알림 하나를 읽다 문제가 생겨도(다른 앱이 넣은 알 수 없는 자료 등) 나머지는 계속 읽는다
        for (sbn in active) runCatching {
            // 앱이 다시 켜졌을 때 이미 떠 있던 TMAP 길안내 알림도 읽는다(다음에 내용이 바뀔 때까지 기다리지 않게)
            if (sbn.packageName in DriveSource.TMAP_PACKAGES) tmap(sbn) else found += messagesIn(sbn)
        }
        val n = MessageStore.restore(found)
        if (n > 0) Hub.log("이미 와 있던 메시지 ${n}개의 내용을 읽어 왔습니다")
    }

    /** 알림 하나에 든 메시지들(내가 보낸 답장은 빼고). 메시지 앱이 아니거나 묶음 알림이면 빈 목록 */
    private fun messagesIn(sbn: StatusBarNotification): List<Msg> {
        val app = MessageStore.APPS[sbn.packageName] ?: return emptyList()
        val n = sbn.notification ?: return emptyList()
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return emptyList()
        ReplyStore.put(sbn.key, n)
        val ex = n.extras ?: return emptyList()
        val title = ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val all = messagesArray(ex)?.mapNotNull { it as? Bundle } ?: emptyList()
        if (all.isEmpty()) {
            // 대화 모양이 아닌 알림: 제목 = 보낸 사람, 글 = 내용
            val text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString())?.trim().orEmpty()
            return if (text.isBlank()) emptyList() else listOf(Msg(sbn.key, app, title, text, localTime(sbn.postTime)))
        }
        return all.filter { !fromMe(it) }.mapNotNull { b ->
            val text = b.getCharSequence("text")?.toString()?.trim().orEmpty()
            if (text.isBlank()) null
            else Msg(sbn.key, app, b.getCharSequence("sender")?.toString()?.takeIf { it.isNotBlank() } ?: title, text,
                localTime(b.getLong("time", 0L).takeIf { it > 0 } ?: sbn.postTime))
        }
    }

    private fun localTime(ms: Long) = LocalDateTime.ofInstant(Instant.ofEpochMilli(ms), ZoneId.systemDefault())

    /** 대화 알림 속 한 줄이 내가 보낸 것인지(보낸 사람 이름도, 사람 정보도 없으면 나) */
    @Suppress("DEPRECATION")
    private fun fromMe(b: Bundle): Boolean =
        runCatching { b.getCharSequence("sender") == null && b.getParcelable<Parcelable>("sender_person") == null }.getOrDefault(false)

    override fun onListenerDisconnected() {
        MediaWatcher.stop()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName in DriveSource.TMAP_PACKAGES) { tmap(sbn); return }
        val app = MessageStore.APPS[sbn.packageName] ?: return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) { recount(); return }
        ReplyStore.put(sbn.key, n)       // 답장 길은 알림이 다시 올 때마다 새것으로 바꿔 둔다
        val ex = n.extras ?: return
        // 알림에서 바로 답장하면 내 답장이 마지막 줄로 붙어서 알림이 다시 온다 → 새 메시지가 아니다
        if ((messagesArray(ex)?.lastOrNull() as? Bundle)?.let { fromMe(it) } == true) { recount(); return }
        val last = lastMessage(ex)
        val sender = last?.first?.takeIf { it.isNotBlank() }
            ?: ex.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = last?.second
            ?: ex.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
            ?: ex.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        if (text.isNotBlank()) {
            MessageStore.add(Msg(sbn.key, app, sender, text.trim(), localTime(sbn.postTime)))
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
        if (MessageStore.APPS.containsKey(sbn.packageName)) { ReplyStore.remove(sbn.key); recount() }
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
