package com.cortana.nungil

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.cortana.nungil.data.AppSettings

/**
 * 폰이 켜졌을 때(부팅이 끝났을 때): 설정 "폰을 켜면 자동으로 연결"이 켜져 있고 지난번에 연결해 둔 상태였으면 연결 서비스를 시작한다.
 * 앱 화면 없이 시작하는 것이라 위치·마이크 형식은 거절될 수 있고, 그때는 GlassesService가 형식을 줄여서 시작한다.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != "android.intent.action.BOOT_COMPLETED") return
        LogStore.init(context)
        AppSettings.init(context)
        if (!AppSettings.connectOnBoot || !AppSettings.wantConnected) return
        Hub.log("폰이 켜짐 → 안경 연결을 시작합니다")
        runCatching { GlassesService.start(context) }.onFailure { Hub.log("폰이 켜진 뒤 연결 서비스를 시작하지 못했습니다: ${it.message}") }
    }
}
