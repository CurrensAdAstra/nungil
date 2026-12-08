package com.cortana.nungil

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 블루투스 리모컨 키를 앱이 백그라운드여도 받기 위한 접근성 서비스.
 * 설정 > 접근성 > 설치된 앱 > 눈길 리모컨 키 에서 켜야 동작한다.
 *
 * 화면 꺼짐 진단: 화면이 꺼진 동안 들어온 키도 기록(history)에 남겨 두고,
 * 화면을 켠 뒤 폰 앱에서 확인한다(꺼진 동안엔 웹 화면이 이벤트를 못 받을 수 있으므로).
 */
class RemoteKeyService : AccessibilityService() {
    companion object {
        @Volatile var running = false
            private set

        private val history = ArrayDeque<String>()
        private val fmt = SimpleDateFormat("HH:mm:ss", Locale.KOREA)

        @Synchronized fun record(line: String) {
            history.addFirst("${fmt.format(Date())}  $line")
            while (history.size > 80) history.removeLast()
        }

        @Synchronized fun history(): List<String> = history.toList()
        @Synchronized fun clearHistory() = history.clear()

        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = ComponentName(context, RemoteKeyService::class.java).flattenToString()
            return enabled.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }

    private var power: PowerManager? = null

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {
            when (i?.action) {
                Intent.ACTION_SCREEN_OFF -> record("── 화면 꺼짐 ──")
                Intent.ACTION_SCREEN_ON -> record("── 화면 켜짐 ──")
            }
        }
    }

    override fun onServiceConnected() {
        running = true
        power = getSystemService(PowerManager::class.java)
        val f = IntentFilter().apply { addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_SCREEN_ON) }
        registerReceiver(screenReceiver, f)
        Hub.log("리모컨 키 서비스 켜짐")
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        if (event.repeatCount > 0) return InputBus.consumeMappedKeys && InputBus.keyMap.containsKey(event.keyCode)
        val name = KeyEvent.keyCodeToString(event.keyCode)
        val screenOn = power?.isInteractive ?: true
        if (down) {
            val cmd = InputBus.keyMap[event.keyCode]?.name ?: "-"
            record("${if (screenOn) "☀" else "☾"} $name (${event.keyCode}) → $cmd · ${event.device?.name ?: "?"}")
        }
        return InputBus.fromKey(event.keyCode, name, event.device?.name ?: "알 수 없음", down)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        running = false
        runCatching { unregisterReceiver(screenReceiver) }
        super.onDestroy()
    }
}
