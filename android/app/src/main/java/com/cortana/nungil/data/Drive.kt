package com.cortana.nungil.data

import android.annotation.SuppressLint
import android.content.Context
import android.content.SharedPreferences
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.Arrows
import com.cortana.nungil.hud.Pages
import com.cortana.nungil.hud.Route
import com.cortana.nungil.hud.Tmap
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDateTime
import java.util.Locale
import java.util.concurrent.Executors

/** 모든 설정은 폰 앱에서만 바꾼다(안경에는 설정 화면이 없다). */
object AppSettings {
    private var prefs: SharedPreferences? = null
    fun init(ctx: Context) { if (prefs == null) { prefs = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
        loadGestures(); loadKeys()
        com.cortana.nungil.hud.Pages.hour24 = hour24
        MessageStore.muted = mutedApps
        // 녹음 방식의 기본은 "소리+받아쓰기". 예전에는 안경 스와이프가 방식을 바꿔서 저장값이 모르는 새 달라졌을 수 있다 → 한 번만 되돌린다
        prefs?.let { p -> if (p.getInt("recMethodReset", 0) < 1) p.edit().putString("recMethod", "both").putInt("recMethodReset", 1).apply() }
    } }

    var tmapKey: String
        get() = prefs?.getString("tmapKey", "") ?: ""
        set(v) {
            // 빈 값이면 저장된 키를 지운다
            val k = v.trim()
            prefs?.edit()?.let { e -> if (k.isEmpty()) e.remove("tmapKey") else e.putString("tmapKey", k) }?.apply()
        }
    var mode: Int
        get() = prefs?.getInt("mode", 0) ?: 0
        set(v) { prefs?.edit()?.putInt("mode", v)?.apply() }
    /** 주소 갱신 주기(분) */
    var addressEveryMin: Int
        get() = prefs?.getInt("addressEveryMin", 3) ?: 3
        set(v) { prefs?.edit()?.putInt("addressEveryMin", v.coerceIn(1, 30))?.apply() }

    /** 안경 화면 자동 꺼짐(초). 0 = 끄지 않음 */
    var screenOffSec: Int
        get() = prefs?.getInt("screenOffSec", 30) ?: 30
        set(v) { prefs?.edit()?.putInt("screenOffSec", v.coerceIn(0, 3600))?.apply() }
    /** 이동 메뉴(고르기·운전·걷기·자전거)에 들어와 있는 동안에는 화면을 항상 켜 둠 */
    var keepOnDriving: Boolean
        get() = (prefs?.getInt("keepOnDriving", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("keepOnDriving", if (v) 1 else 0)?.apply() }
    /** 새 메시지가 오면 화면 켜기 */
    var wakeOnMessage: Boolean
        get() = (prefs?.getInt("wakeOnMessage", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("wakeOnMessage", if (v) 1 else 0)?.apply() }
    /** TMAP 앱에서 길안내를 시작하면 그 목적지로 눈길 길안내도 시작하고 운전 화면을 띄운다 */
    var followTmap: Boolean
        get() = (prefs?.getInt("followTmap", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("followTmap", if (v) 1 else 0)?.apply() }

    // ── TMAP 목적지 이름 → 장소(한 번 정한 곳은 다시 찾지 않는다) ──
    private var tmapPlacesCache: List<Pair<String, Tmap.Poi>>? = null
    private fun tmapPlaces() = tmapPlacesCache ?: com.cortana.nungil.hud.TmapFollow.decode(prefs?.getString("tmapPlaces", "") ?: "").also { tmapPlacesCache = it }
    private fun saveTmapPlaces(l: List<Pair<String, Tmap.Poi>>) { tmapPlacesCache = l; prefs?.edit()?.putString("tmapPlaces", com.cortana.nungil.hud.TmapFollow.encode(l))?.apply() }
    fun tmapPlace(name: String): Tmap.Poi? = com.cortana.nungil.hud.TmapFollow.lookup(tmapPlaces(), name)
    fun rememberTmapPlace(name: String, poi: Tmap.Poi) = saveTmapPlaces(com.cortana.nungil.hud.TmapFollow.remember(tmapPlaces(), name, poi))
    fun forgetTmapPlace(name: String) = saveTmapPlaces(com.cortana.nungil.hud.TmapFollow.forget(tmapPlaces(), name))

    // ── 마이크 쓰임새(안경/폰) ──
    var micRecord: String
        get() = prefs?.getString("micRecord", "glasses") ?: "glasses"
        set(v) { prefs?.edit()?.putString("micRecord", v)?.apply() }
    var micTranslate: String
        get() = prefs?.getString("micTranslate", "glasses") ?: "glasses"
        set(v) { prefs?.edit()?.putString("micTranslate", v)?.apply() }
    /** 녹음 방식: audio(소리만) / both(소리+받아쓰기, 기본) / text(받아쓰기만). 폰 앱에서만 바꾼다 */
    var recMethod: String
        get() = prefs?.getString("recMethod", "both") ?: "both"
        set(v) { prefs?.edit()?.putString("recMethod", v)?.apply() }
    /** 받아쓰기 언어(음성인식 로캘) */
    var recLang: String
        get() = prefs?.getString("recLang", "ko-KR") ?: "ko-KR"
        set(v) { prefs?.edit()?.putString("recLang", v)?.apply() }

    /** 음성인식 엔진: android(기기 안) / android-online(구글 서버) / sherpa(폰 안 모델) / service:<ComponentName> */
    var sttEngine: String
        get() = prefs?.getString("sttEngine", "android") ?: "android"
        set(v) { prefs?.edit()?.putString("sttEngine", v)?.apply() }
    /** 폰 안 음성인식 모델 ID(빈 값이면 설치된 것 중 가장 빠른 모델) */
    var sherpaModel: String
        get() = prefs?.getString("sherpaModel", "") ?: ""
        set(v) { prefs?.edit()?.putString("sherpaModel", v.trim())?.apply() }
    /** 받아쓴 문장을 ChatGPT로 고치기 */
    var sttFix: Boolean
        get() = (prefs?.getInt("sttFix", 0) ?: 0) == 1
        set(v) { prefs?.edit()?.putInt("sttFix", if (v) 1 else 0)?.apply() }

    // ── 번역 ──
    var transSrc: String
        get() = prefs?.getString("transSrc", "en") ?: "en"
        set(v) { prefs?.edit()?.putString("transSrc", v)?.apply() }
    var transDst: String
        get() = prefs?.getString("transDst", "ko") ?: "ko"
        set(v) { prefs?.edit()?.putString("transDst", v)?.apply() }
    /** 문장 다듬기용 OpenAI API 키(없으면 기기 안 번역만) */
    var openAiKey: String
        get() = prefs?.getString("openAiKey", "") ?: ""
        set(v) { prefs?.edit()?.putString("openAiKey", v.trim())?.apply() }
    var openAiModel: String
        get() = prefs?.getString("openAiModel", "gpt-5-mini") ?: "gpt-5-mini"
        set(v) { prefs?.edit()?.putString("openAiModel", v.trim().ifBlank { "gpt-5-mini" })?.apply() }

    /** 안경이 블루투스로 보내는 미디어 키(재생·멈춤 등) 무시 */
    var ignoreGlassesMediaKeys: Boolean
        get() = (prefs?.getInt("ignoreGlassesMediaKeys", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("ignoreGlassesMediaKeys", if (v) 1 else 0)?.apply() }

    /** 확대·자세히에서 입력이 없으면 일상으로 돌아오는 시간(초). 0 = 안 돌아감 */
    var homeReturnSec: Int
        get() = prefs?.getInt("homeReturnSec", 20) ?: 20
        set(v) { prefs?.edit()?.putInt("homeReturnSec", v.coerceIn(0, 600))?.apply() }

    /** 텔레프롬프터 자동 넘김: 한 줄에 몇 초 */
    var prompterSec: Int
        get() = prefs?.getInt("prompterSec", 3) ?: 3
        set(v) { prefs?.edit()?.putInt("prompterSec", v.coerceIn(1, 20))?.apply() }

    /** 24시간제 */
    var hour24: Boolean
        get() = (prefs?.getInt("hour24", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("hour24", if (v) 1 else 0)?.apply(); com.cortana.nungil.hud.Pages.hour24 = v }
    /** 안경에 안 띄울 메시지 앱(짧은 이름, 쉼표로) */
    var mutedApps: Set<String>
        get() = (prefs?.getString("mutedApps", "") ?: "").split(',').filter { it.isNotBlank() }.toSet()
        set(v) { prefs?.edit()?.putString("mutedApps", v.joinToString(","))?.apply(); MessageStore.muted = v }
    /** 조용한 시간(분 단위, -1 = 안 씀). 이 시간에는 새 메시지로 화면을 켜지 않는다 */
    var quietStart: Int
        get() = prefs?.getInt("quietStart", -1) ?: -1
        set(v) { prefs?.edit()?.putInt("quietStart", v)?.apply() }
    var quietEnd: Int
        get() = prefs?.getInt("quietEnd", -1) ?: -1
        set(v) { prefs?.edit()?.putInt("quietEnd", v)?.apply() }
    fun isQuiet(now: java.time.LocalTime = java.time.LocalTime.now()): Boolean {
        val a = quietStart; val b = quietEnd
        if (a < 0 || b < 0 || a == b) return false
        val m = now.hour * 60 + now.minute
        return if (a < b) m in a until b else m >= a || m < b
    }

    /** 리모컨 키 설정: "92=NEXT;93=PREV" (기본값 위에 덮어씀) */
    fun loadKeys() {
        val raw = prefs?.getString("keymap", "") ?: ""
        raw.split(';').mapNotNull { it.split('=').takeIf { p -> p.size == 2 } }.forEach { (k, c) ->
            val code = k.toIntOrNull() ?: return@forEach
            val cmd = runCatching { com.cortana.nungil.InputBus.Command.valueOf(c) }.getOrNull() ?: return@forEach
            com.cortana.nungil.InputBus.keyMap[code] = cmd
        }
    }
    fun saveKeys() {
        prefs?.edit()?.putString("keymap", com.cortana.nungil.InputBus.keyMap.entries.joinToString(";") { "${it.key}=${it.value.name}" })?.apply()
    }
    fun resetKeys() {
        prefs?.edit()?.putString("keymap", "")?.apply()
        com.cortana.nungil.InputBus.resetKeyMap()
    }

    /** 몸짓 설정: "R_TAP=SELECT;L_UP=MODE_PREV;…" */
    fun loadGestures() {
        val raw = prefs?.getString("gestures", "") ?: ""
        val m = LinkedHashMap(com.cortana.nungil.InputBus.DEFAULT_GESTURES)
        raw.split(';').mapNotNull { it.split('=').takeIf { p -> p.size == 2 } }.forEach { (g, c) ->
            runCatching { com.cortana.nungil.InputBus.Command.valueOf(c) }.getOrNull()?.let { if (g in m) m[g] = it }
        }
        // 두 번 탭의 기본 동작이 "안 씀"에서 "화면 켜기·끄기"로 바뀌었다.
        // 예전 기본값 그대로 저장돼 있으면 한 번만 새 기본값으로 옮긴다(그 뒤에 "안 씀"으로 고르면 그대로 둔다)
        if ((prefs?.getInt("gesturesVer", 1) ?: 1) < 2) {
            if (m["DOUBLE"] == com.cortana.nungil.InputBus.Command.NONE) m["DOUBLE"] = com.cortana.nungil.InputBus.Command.SCREEN
            prefs?.edit()?.putInt("gesturesVer", 2)?.apply()
            if (raw.isNotEmpty()) prefs?.edit()?.putString("gestures", m.entries.joinToString(";") { "${it.key}=${it.value.name}" })?.apply()
        }
        com.cortana.nungil.InputBus.gestures = m
    }
    fun setGesture(g: String, c: String) {
        val cmd = runCatching { com.cortana.nungil.InputBus.Command.valueOf(c) }.getOrNull() ?: return
        val m = LinkedHashMap(com.cortana.nungil.InputBus.gestures); if (g !in m) return
        m[g] = cmd
        com.cortana.nungil.InputBus.gestures = m
        prefs?.edit()?.putString("gestures", m.entries.joinToString(";") { "${it.key}=${it.value.name}" })?.apply()
    }
    fun resetGestures() { prefs?.edit()?.putString("gestures", "")?.apply(); loadGestures() }
    /** 간단 조작 배치로 바꾸기 */
    fun simpleGestures() {
        val m = com.cortana.nungil.InputBus.SIMPLE_GESTURES
        com.cortana.nungil.InputBus.gestures = m
        prefs?.edit()?.putString("gestures", m.entries.joinToString(";") { "${it.key}=${it.value.name}" })?.apply()
    }
    /** 시험: 글 상자가 입력을 잡지 않게(스와이프가 시스템 이벤트로 오는지 보기) */
    /** 폰 앱을 열면, 지난번에 연결해 둔 상태였을 때 안경에 스스로 연결한다 */
    var autoConnect: Boolean
        get() = (prefs?.getInt("autoConnect", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("autoConnect", if (v) 1 else 0)?.apply() }
    /** 폰을 켰을 때(부팅 뒤) 앱을 열지 않아도 연결을 시작한다 */
    var connectOnBoot: Boolean
        get() = (prefs?.getInt("connectOnBoot", 0) ?: 0) == 1
        set(v) { prefs?.edit()?.putInt("connectOnBoot", if (v) 1 else 0)?.apply() }
    /** 사용자가 연결해 둔 상태인지(연결 단추로 켰고, 끊기 단추로 끄지 않았다). 자동 연결이 이것을 본다 */
    var wantConnected: Boolean
        get() = (prefs?.getInt("wantConnected", 0) ?: 0) == 1
        set(v) { prefs?.edit()?.putInt("wantConnected", if (v) 1 else 0)?.apply() }
    /** 일정이 시작되기 몇 분 전에 안경에 알릴지(0 = 알리지 않음) */
    var eventRemindMin: Int
        get() = prefs?.getInt("eventRemindMin", 10) ?: 10
        set(v) { prefs?.edit()?.putInt("eventRemindMin", v)?.apply() }
    /** 안경·안경집 배터리가 20%, 10% 아래로 내려가면 알린다 */
    var batteryAlert: Boolean
        get() = (prefs?.getInt("batteryAlert", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("batteryAlert", if (v) 1 else 0)?.apply() }
    /** "헤이 이븐"을 눈길이 받아서 처리한다(받아쓰기 → ChatGPT → 답·할 일·일정·길안내) */
    var heyEven: Boolean
        get() = (prefs?.getInt("heyEven", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("heyEven", if (v) 1 else 0)?.apply() }
    /** 실험: 안경의 Even AI 화면을 닫지 않고, 그 화면에 질문·답을 보내 본다 */
    var heyEvenStock: Boolean
        get() = (prefs?.getInt("heyEvenStock", 0) ?: 0) == 1
        set(v) { prefs?.edit()?.putInt("heyEvenStock", if (v) 1 else 0)?.apply() }
    /** 헤이 이븐이 받아쓴 말을 푸는 곳: auto(폰 안 LLM이 있으면 그것, 없으면 ChatGPT) / local(폰 안 LLM만) / chatgpt(ChatGPT만) */
    var assistEngine: String
        get() = prefs?.getString("assistEngine", "auto") ?: "auto"
        set(v) { prefs?.edit()?.putString("assistEngine", if (v in setOf("auto", "local", "chatgpt")) v else "auto")?.apply() }
    /** 폰 안 LLM 모델 ID(빈 값이면 받아 둔 첫 모델) */
    var llmModel: String
        get() = prefs?.getString("llmModel", "") ?: ""
        set(v) { prefs?.edit()?.putString("llmModel", v.trim())?.apply() }
    /** 말로 추가한 일정을 넣을 캘린더(폰 캘린더의 번호). 0 = 알아서 고름 */
    var eventCalendar: Long
        get() = prefs?.getLong("eventCalendar", 0L) ?: 0L
        set(v) { prefs?.edit()?.putLong("eventCalendar", v)?.apply() }

    var captureOff: Boolean
        get() = (prefs?.getInt("captureOff", 0) ?: 0) == 1
        set(v) { prefs?.edit()?.putInt("captureOff", if (v) 1 else 0)?.apply() }

    fun toMap() = mapOf("tmapKeySet" to tmapKey.isNotBlank(), "tmapKeyTail" to tmapKey.takeLast(4), "mode" to mode, "addressEveryMin" to addressEveryMin,
        "screenOffSec" to screenOffSec, "prompterSec" to prompterSec, "homeReturnSec" to homeReturnSec, "ignoreGlassesMediaKeys" to ignoreGlassesMediaKeys, "captureOff" to captureOff, "hour24" to hour24, "mutedApps" to mutedApps.toList(), "apps" to MessageStore.appNames,
        "quietStart" to quietStart, "quietEnd" to quietEnd,
        "sttEngine" to sttEngine, "sherpaModel" to sherpaModel, "sttFix" to sttFix, "micRecord" to micRecord, "micTranslate" to micTranslate, "recMethod" to recMethod, "recLang" to recLang,
        "transSrc" to transSrc, "transDst" to transDst, "openAiKeySet" to openAiKey.isNotBlank(), "openAiKeyTail" to openAiKey.takeLast(4), "openAiModel" to openAiModel, "keepOnDriving" to keepOnDriving, "wakeOnMessage" to wakeOnMessage, "followTmap" to followTmap,
        "heyEven" to heyEven, "heyEvenStock" to heyEvenStock, "eventCalendar" to eventCalendar.toString(), "assistEngine" to assistEngine, "llmModel" to llmModel,
        "autoConnect" to autoConnect, "connectOnBoot" to connectOnBoot, "wantConnected" to wantConnected, "eventRemindMin" to eventRemindMin, "batteryAlert" to batteryAlert,
        "gestures" to com.cortana.nungil.InputBus.gestures.map { mapOf("gesture" to it.key, "command" to it.value.name) })

    /** 현재 모든 설정을 JSON 글로 내보낸다. API 키는 includeKeys일 때만 넣는다 */
    fun exportBackup(includeKeys: Boolean = false): String {
        val snap = com.cortana.nungil.hud.SettingsBackup.Snapshot(
            addressEveryMin = addressEveryMin,
            screenOffSec = screenOffSec,
            keepOnDriving = keepOnDriving,
            wakeOnMessage = wakeOnMessage,
            followTmap = followTmap,
            heyEven = heyEven,
            heyEvenStock = heyEvenStock,
            eventCalendar = eventCalendar,
            autoConnect = autoConnect,
            connectOnBoot = connectOnBoot,
            eventRemindMin = eventRemindMin,
            batteryAlert = batteryAlert,
            hour24 = hour24,
            mutedApps = mutedApps.sorted(),
            quietStart = quietStart,
            quietEnd = quietEnd,
            sttEngine = sttEngine,
            sherpaModel = sherpaModel.takeIf { it.isNotBlank() },
            sttFix = sttFix,
            micRecord = micRecord,
            micTranslate = micTranslate,
            recMethod = recMethod,
            recLang = recLang,
            transSrc = transSrc,
            transDst = transDst,
            openAiModel = ChatGpt.model.ifBlank { openAiModel },
            ignoreGlassesMediaKeys = ignoreGlassesMediaKeys,
            homeReturnSec = homeReturnSec,
            prompterSec = prompterSec,
            captureOff = captureOff,
            assistEngine = assistEngine,
            llmModel = llmModel.takeIf { it.isNotBlank() },
            tmapKey = tmapKey.takeIf { it.isNotBlank() },
            openAiKey = openAiKey.takeIf { it.isNotBlank() },
            gestures = com.cortana.nungil.InputBus.gestures.mapValues { it.value.name },
            keymap = com.cortana.nungil.InputBus.keyMap.mapValues { it.value.name },
            tmapPlaces = tmapPlaces(),
        )
        val ts = LocalDateTime.now().format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME).take(19)
        return com.cortana.nungil.hud.SettingsBackup.encode(snap, exportedAt = ts, includeKeys = includeKeys)
    }

    /** 백업 JSON에서 설정을 복원하고 적용한 항목 수를 돌려준다 */
    fun importBackup(json: String): Int {
        val parsed = com.cortana.nungil.hud.SettingsBackup.decode(json)
        val s = parsed.snapshot
        s.addressEveryMin?.let { addressEveryMin = it }
        s.screenOffSec?.let { screenOffSec = it }
        s.keepOnDriving?.let { keepOnDriving = it }
        s.wakeOnMessage?.let { wakeOnMessage = it }
        s.followTmap?.let { followTmap = it }
        s.heyEven?.let { heyEven = it }
        s.heyEvenStock?.let { heyEvenStock = it }
        s.eventCalendar?.let { eventCalendar = it }
        s.autoConnect?.let { autoConnect = it }
        s.connectOnBoot?.let { connectOnBoot = it }
        s.eventRemindMin?.let { eventRemindMin = it }
        s.batteryAlert?.let { batteryAlert = it }
        s.hour24?.let { hour24 = it }
        s.mutedApps?.let { mutedApps = it.toSet() }
        s.quietStart?.let { quietStart = it }
        s.quietEnd?.let { quietEnd = it }
        s.sttEngine?.let { sttEngine = it }
        s.sherpaModel?.let { sherpaModel = it }
        s.sttFix?.let { sttFix = it }
        s.micRecord?.let { micRecord = it }
        s.micTranslate?.let { micTranslate = it }
        s.recMethod?.let { recMethod = it }
        s.recLang?.let { recLang = it }
        s.transSrc?.let { transSrc = it }
        s.transDst?.let { transDst = it }
        s.openAiModel?.let { openAiModel = it; ChatGpt.model = it }
        s.ignoreGlassesMediaKeys?.let { ignoreGlassesMediaKeys = it }
        s.homeReturnSec?.let { homeReturnSec = it }
        s.prompterSec?.let { prompterSec = it }
        s.captureOff?.let { captureOff = it }
        s.assistEngine?.let { assistEngine = it }
        s.llmModel?.let { llmModel = it }
        s.tmapKey?.let { tmapKey = it; if (it.isBlank()) DriveSource.keyRemoved() }
        s.openAiKey?.let { openAiKey = it }
        s.gestures?.let { gm ->
            val m = LinkedHashMap(com.cortana.nungil.InputBus.DEFAULT_GESTURES)
            gm.forEach { (g, c) ->
                runCatching { com.cortana.nungil.InputBus.Command.valueOf(c) }.getOrNull()?.let { if (g in m) m[g] = it }
            }
            com.cortana.nungil.InputBus.gestures = m
            prefs?.edit()?.putInt("gesturesVer", 2)?.putString("gestures", m.entries.joinToString(";") { "${it.key}=${it.value.name}" })?.apply()
        }
        s.keymap?.let { km ->
            com.cortana.nungil.InputBus.keyMap.clear()
            km.forEach { (code, c) ->
                runCatching { com.cortana.nungil.InputBus.Command.valueOf(c) }.getOrNull()?.let { com.cortana.nungil.InputBus.keyMap[code] = it }
            }
            saveKeys()
        }
        s.tmapPlaces?.let { saveTmapPlaces(it) }
        Hub.log("설정 백업 복원 완료(${parsed.count}개 항목)")
        return parsed.count
    }
}

/**
 * 운전 모드 데이터: GPS 속도, N분마다 주소, TMAP 경로 안내.
 * 운전 모드에 들어가면 start(), 나가면 stop() (배터리 절약). 모든 상태는 메인 스레드에서 바뀐다.
 */
object DriveSource {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    /** 주소 찾기는 따로: 망이 느리면 오래 걸리는데, 같은 줄에 세우면 경로 다시 찾기가 그 뒤에서 기다린다 */
    private val geo = Executors.newSingleThreadExecutor()
    private lateinit var ctx: Context
    private var lm: LocationManager? = null
    private val listeners = ArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }
    // 폰 앱 화면이 보일 때만 상태를 보낸다(주행 중에는 1초마다 바뀌는데, 화면이 꺼져 있으면 받을 쪽이 없다)
    private fun changed() { listeners.forEach { it() }; if (Hub.uiVisible) Hub.emit("drive", state()) }
    /** 폰 앱 화면이 다시 보일 때 지금 상태를 한 번 보낸다 */
    fun resend() = main.post { Hub.emit("drive", state()) }

    var running = false; private set
    private var last: Location? = null
    private var lastFixAt = 0L
    private var speedKmh: Int? = null
    private var address: String? = null
    private var addressAt = 0L
    private var addressBusy = false
    /** 주소를 마지막으로 찾은 자리 */
    private var addressFrom: Location? = null
    /** 망 위치(와이파이·기지국)를 받고 있는지. 첫 GPS 위치가 잡히면 끈다 */
    private var netOn = false

    /** 운전 화면이 안경에 떠 있는지(ScreenManager가 넣어 준다). 떠 있으면 길안내가 없어도 속도를 보여 줘야 하니 위치를 계속 받는다 */
    var screenOpen: () -> Boolean = { true }

    /** 길안내 이동 수단(자동차·걷기·자전거) */
    enum class TravelMode(val title: String, val key: String) {
        CAR("운전", "car"), WALK("걷기", "walk"), BIKE("자전거", "bike");
        companion object {
            fun fromKey(k: String?): TravelMode = when (k?.lowercase()) {
                "walk" -> WALK; "bike" -> BIKE; else -> CAR
            }
        }
    }

    var travelMode: TravelMode = TravelMode.CAR; private set
    var destination: Tmap.Poi? = null; private set
    private var route: Route? = null
    private var progress: Route.Progress? = null
    private var routeBusy = false
    private var offCount = 0
    /** 경로를 벗어나서 새 경로를 기다리는 중(화면에는 예전 안내 대신 "다시 찾는 중") */
    private var rerouting = false
    /** 키·권한·사용량 문제로 경로를 못 받았다 → 같은 요청을 되풀이해도 소용없으니 목적지를 다시 고를 때까지 청하지 않는다 */
    private var routeFatal = false
    /** 경로를 다시 청해도 되는지(지난번 청한 자리에서 얼마나 움직였는지 등) */
    private val gate = com.cortana.nungil.hud.RerouteGate()
    /** 경로를 받았을 때 이미 길에서 떨어져 있던 거리(주차장에서 출발 등). 길에 가까워지는 만큼 줄어든다 */
    private var offSlack = 0.0
    /** 도착해서 안내를 끝낸 뒤 잠깐 보여 줄 목적지 이름과 도착 시각 */
    private var arrivedName: String? = null
    private var arrivedAt = 0L
    private var arriveCount = 0
    /** 이번 길안내에서 마지막으로 달리고 있던 때(3m/s 이상). 아직 달린 적이 없으면 0 → 출발 전을 도착으로 보지 않는다 */
    private var lastDroveAt = 0L
    /**
     * 달리는 방향(도). 4m/s 이상이면 GPS가 준 방향을, 느릴 때는 20m 넘게 움직인 두 위치로 구한 방향을 쓴다(서 있으면 마지막 값 그대로).
     * 유턴해서 같은 길을 돌아오는 경로에서 가는 쪽과 오는 쪽을 가르는 데 쓴다.
     */
    private var heading: Double? = null
    private var headingFrom: Location? = null
    /**
     * 화면에 보여 줄 GPS 지점. 5m 넘게 움직였을 때만, 2초에 한 번까지만 바꾼다
     * (서 있을 때 위치가 조금씩 흔들릴 때마다 안경에 글을 다시 보내지 않게)
     */
    private var shownPoint: Location? = null
    private var shownPointAt = 0L
    private val arrivalShowing get() = arrivedName != null && System.currentTimeMillis() - arrivedAt < ARRIVED_SHOW_MS
    /** 이번 길안내에서 부른 횟수(기록에 남겨서 줄었는지 볼 수 있게) */
    private var routeCalls = 0
    private var addressCalls = 0
    private val speedFilter = com.cortana.nungil.hud.SpeedFilter()

    private const val ARRIVED_SHOW_MS = 60_000L
    /** 이보다 느리면 서 있는 것으로 본다(m/s). 서 있는 동안에는 경로를 벗어났는지 세지 않는다 */
    private const val MOVING_MPS = 1.5f
    /** 주소는 지난번 찾은 자리에서 이만큼 움직였을 때만 다시 찾는다(m) */
    private const val ADDRESS_MOVE_M = 300f
    private fun movingMps() = when (travelMode) { TravelMode.WALK -> 0.5f; TravelMode.BIKE -> 1.0f; TravelMode.CAR -> MOVING_MPS }
    private fun droveMps() = when (travelMode) { TravelMode.WALK -> 0.8f; TravelMode.BIKE -> 1.5f; TravelMode.CAR -> 3f }
    private fun arriveM() = when (travelMode) { TravelMode.WALK -> 25.0; TravelMode.BIKE -> 35.0; TravelMode.CAR -> 40.0 }
    var error: String? = null; private set

    fun init(context: Context) { ctx = context.applicationContext; AppSettings.init(ctx) }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        val m = ctx.getSystemService(LocationManager::class.java) ?: return
        lm = m
        try {
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gps, Looper.getMainLooper())
            // 망 위치는 첫 GPS 위치가 잡힐 때까지만(그 뒤에도 켜 두면 10초마다 주변 와이파이·기지국을 훑는다)
            netOn = runCatching { m.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10_000L, 0f, net, Looper.getMainLooper()) }.isSuccess
            running = true
            error = null
            main.removeCallbacks(watchdog); main.postDelayed(watchdog, 60_000L)
            Hub.log("운전 모드: 위치 받기 시작")
        } catch (e: SecurityException) {
            error = "위치 권한이 없어요. 폰 앱 > 안경 탭에서 위치 권한을 허용하세요."
        }
        changed()
    }

    fun stop() {
        if (!running) return
        lm?.removeUpdates(gps); lm?.removeUpdates(net); netOn = false
        main.removeCallbacks(watchdog)
        running = false; speedKmh = null; speedFilter.reset(); heading = null; headingFrom = null; shownPoint = null
        Hub.log("운전 모드: 위치 받기 멈춤")
        changed()
    }

    /**
     * 길안내도 없고 운전 화면도 닫혀 있으면 위치 받기를 끈다.
     * (도착했거나 폰 앱에서 안내를 취소한 뒤에도 GPS가 1초마다 계속 돌던 것을 막는다)
     */
    private fun stopIfIdle() {
        if (running && destination == null && !tmapActive && !screenOpen()) stop()
    }

    /** 1분마다: 위치가 끊긴 채 목적지 근처에 있으면 도착으로 보고, 더 받을 까닭이 없으면 끈다 */
    private val watchdog = object : Runnable {
        override fun run() {
            if (!running) return
            val l = last; val dest = destination
            // 달려서 목적지 300m 안까지 온 뒤에(안내만 켜 놓고 아직 출발하지 않은 것과 가른다)
            //  - 위치가 3분 넘게 끊기면(지하 주차장): 그대로 두면 위성을 찾느라 GPS가 계속 켜져 있다
            //  - 5분 넘게 달리지 않으면(경로 끝까지 가지 않고 근처 길가나 다른 주차장에 세움)
            // 도착으로 보고 안내를 끝낸다
            val now = System.currentTimeMillis()
            if (dest != null && l != null && lastDroveAt != 0L && Route.dist(l.latitude to l.longitude, dest.lat to dest.lon) < 300) {
                if (now - lastFixAt > 180_000L) { arrive("목적지 부근에서 위치가 끊김"); changed() }
                else if (now - lastDroveAt > 300_000L) { arrive("목적지 부근에서 5분 넘게 멈춤"); changed() }
            }
            stopIfIdle()
            if (running) main.postDelayed(this, 60_000L)
        }
    }

    private val gps = object : LocationListener {
        override fun onLocationChanged(l: Location) = onFix(l, true)
    }
    private val net = object : LocationListener {
        override fun onLocationChanged(l: Location) { if (last == null) onFix(l, false) }
    }

    private fun onFix(l: Location, fromGps: Boolean) {
        val prev = last
        last = l; lastFixAt = System.currentTimeMillis()
        if (fromGps && netOn) { netOn = false; runCatching { lm?.removeUpdates(net) } }
        // 속도는 흔들림을 걸러서(±1km/h로 오르내릴 때마다 큰 숫자 그림을 다시 보내지 않게)
        if (fromGps) speedKmh = speedFilter.feed(when {
            l.hasSpeed() -> (l.speed * 3.6f).toInt()
            prev != null && l.time > prev.time -> (prev.distanceTo(l) / ((l.time - prev.time) / 1000f) * 3.6f).toInt()
            else -> null
        })
        if (fromGps) {
            val sp = shownPoint
            if (sp == null || (lastFixAt - shownPointAt >= 2_000L && sp.distanceTo(l) >= 5f)) { shownPoint = l; shownPointAt = lastFixAt }
            updateHeading(l)
            if (destination != null && l.hasSpeed() && l.speed >= droveMps()) lastDroveAt = System.currentTimeMillis()
        }
        refreshAddress(false)
        route?.let { r ->
            val p = r.progress(l.latitude, l.longitude, heading)
            progress = p
            if (fromGps) judge(l, p)
        }
        stopIfIdle()
        changed()
    }

    private fun updateHeading(l: Location) {
        if (l.hasBearing() && l.hasSpeed() && l.speed >= 4f) { heading = l.bearing.toDouble(); headingFrom = l; return }
        val from = headingFrom
        if (from == null) { headingFrom = l; return }
        if (l.accuracy < 25f && from.distanceTo(l) >= 20f) {
            heading = Route.bearing(from.latitude to from.longitude, l.latitude to l.longitude); headingFrom = l
        }
    }

    /** GPS 위치 하나로 도착·경로 이탈을 판단한다(TMAP에 다시 묻기 전에 폰에서 알 수 있는 것은 폰에서 정한다) */
    private fun judge(l: Location, p: Route.Progress) {
        val dest = destination ?: return
        val now = System.currentTimeMillis()
        // 길에 올라섰으면(25m 안) 봐주던 거리를 없애고, 아직이면 가장 가까이 갔던 거리까지만 봐준다
        offSlack = if (p.offRouteM < 25) 0.0 else minOf(offSlack, p.offRouteM)
        val off = Route.offRoute(p, l.accuracy, if (l.hasBearing()) l.bearing else null, if (l.hasSpeed()) l.speed else null, offSlack)
        // 서 있는 동안에는 벗어났는지 세지 않는다(주차장에 서 있거나 길가에 댄 동안 경로를 다시 청하지 않게)
        val moving = !l.hasSpeed() || l.speed >= movingMps()
        if (!off) offCount = 0 else if (moving) offCount++
        val gone = offCount >= 2
        gate.seen(now, !gone)
        // 도착은 위치 두 번이 이어서 그럴 때만(위치가 한 번 튄 것으로 안내를 끝내지 않게)
        val there = Route.arrived(p, Route.dist(l.latitude to l.longitude, dest.lat to dest.lon), gone, heading, arriveM())
        arriveCount = if (there) arriveCount + 1 else 0
        when {
            arriveCount >= 2 -> arrive(if (gone) "목적지 부근에서 경로를 벗어남" else "목적지 도착")
            gone && !there -> { rerouting = true; if (moving) reroute(l) }
            !off && rerouting && !routeBusy -> rerouting = false   // 새 경로를 받기 전에 원래 경로로 돌아왔다
        }
    }

    /** 도착: 길안내를 끝낸다. 1분 동안은 화면에 "도착"을 보여 준다 */
    private fun arrive(why: String) {
        val name = destination?.name ?: return
        Hub.log("$why → 길안내를 끝냅니다(TMAP 경로 ${routeCalls}번, 주소 ${addressCalls}번 부름)")
        arrivedName = name; arrivedAt = System.currentTimeMillis(); arriveCount = 0
        destination = null; route = null; progress = null; rerouting = false; offCount = 0; error = null
        // TMAP 알림이 아직 떠 있어도 같은 목적지로 다시 시작하지 않는다(tmapTried가 그대로다)
        if (followingTmap) { followingTmap = false; if (tmapDest != null) tmapFollowState = "arrived" }
    }

    fun refreshAddress(force: Boolean) {
        val l = last ?: return
        val t = System.currentTimeMillis()
        if (addressBusy || (!force && t - addressAt < AppSettings.addressEveryMin * 60_000L)) return
        // 지난번에 찾은 자리에서 300m도 안 움직였으면 주소는 그대로다 → 다시 묻지 않는다(서 있는 동안에는 한 번도 안 부른다)
        val from = addressFrom
        if (!force && address != null && from != null && from.distanceTo(l) < ADDRESS_MOVE_M) { addressAt = t; return }
        addressBusy = true
        addressCalls++
        geo.execute {
            val a = runCatching {
                @Suppress("DEPRECATION")
                Geocoder(ctx, Locale.KOREA).getFromLocation(l.latitude, l.longitude, 1)?.firstOrNull()?.let { ad ->
                    shortAddress(ad.getAddressLine(0) ?: "")
                }
            }.getOrNull()
            main.post {
                addressBusy = false
                addressAt = System.currentTimeMillis()
                if (a != null) { address = a; addressFrom = l }
                changed()
            }
        }
    }

    private fun shortAddress(s: String) = s.removePrefix("대한민국").trim()
        .replace(Regex("^(서울특별시|[가-힣]+광역시|[가-힣]+특별자치시|[가-힣]+특별자치도|[가-힣]+도)\\s+"), "")

    // ───── TMAP ─────
    private fun http(method: String, url: String, body: String? = null): String {
        val key = AppSettings.tmapKey
        if (key.isBlank()) error("TMAP 키가 없어요. 폰 앱 > 설정에서 넣어 주세요.")
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 5000; c.readTimeout = 8000
        c.setRequestProperty("appKey", key)
        c.setRequestProperty("Accept", "application/json")
        if (body != null) {
            c.doOutput = true
            c.setRequestProperty("Content-Type", "application/json")
            c.outputStream.use { it.write(body.toByteArray()) }
        }
        val code = c.responseCode
        if (code == 204) return ""
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) error(tmapError(code, text))
        return text
    }

    /** TMAP 오류를 사람이 알아볼 말로 */
    private fun tmapError(code: Int, body: String): String {
        val msg = Regex("\"(?:errorMessage|message)\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
        return when (code) {
            401 -> "TMAP 키가 틀렸어요(401). 설정에서 키를 다시 넣어 주세요"
            403 -> "TMAP 키에 이 기능 권한이 없어요(403). SK open API에서 'TMAP API' 상품(경로안내 포함) 사용 신청을 확인하세요"
            429 -> "TMAP 하루 사용량을 다 썼어요(429)"
            else -> "TMAP 응답 $code" + (msg?.let { ": $it" } ?: "")
        }
    }

    /** TMAP에서 장소를 찾는 일(모의 시험에서는 가짜로 바꿔 끼운다). here = 지금 위치(있으면 가까운 곳 우선) */
    internal var fetchPois: (String, Location?) -> List<Tmap.Poi> = { query, here ->
        var u = "https://apis.openapi.sk.com/tmap/pois?version=1&count=15&searchKeyword=" + URLEncoder.encode(query, "UTF-8")
        if (here != null) u += "&centerLat=${here.latitude}&centerLon=${here.longitude}&searchtypCd=A"
        Tmap.parsePois(http("GET", u))
    }

    /** 장소 검색(폰 앱에서 호출). 현재 위치가 있으면 가까운 곳 우선 */
    fun search(query: String, cb: (List<Tmap.Poi>?, String?) -> Unit) {
        val here = last
        io.execute {
            val r = runCatching { fetchPois(query, here) }
            main.post { cb(r.getOrNull(), r.exceptionOrNull()?.message) }
        }
    }

    /** fromTmap = TMAP 앱의 목적지를 따라 시작하는 안내(TMAP 길안내가 끝나면 같이 끝난다) */
    fun navigate(poi: Tmap.Poi, fromTmap: Boolean = false, mode: TravelMode = TravelMode.CAR) {
        // TMAP 목적지의 장소를 스스로 정하지 못해 고르기를 기다리던 중에 직접 검색해 고른 곳 = 그 TMAP 목적지다 → 기억해 둔다
        val waiting = tmapDest?.takeIf { !fromTmap && mode == TravelMode.CAR && tmapFollowState in TMAP_WAITING }
        if (waiting != null) {
            AppSettings.rememberTmapPlace(waiting, poi); tmapTried = waiting
            Hub.log("TMAP 목적지 \"$waiting\" → ${poi.name}(${poi.address})(으)로 기억했습니다")
        }
        followingTmap = fromTmap || waiting != null
        if (tmapDest != null && mode == TravelMode.CAR) { tmapChoices = emptyList(); tmapFollowState = if (followingTmap) "following" else "" }
        travelMode = mode
        destination = poi
        route = null; progress = null; offCount = 0
        rerouting = false; routeFatal = false; gate.reset(); offSlack = 0.0; arrivedName = null; arriveCount = 0; lastDroveAt = 0L; routeCalls = 0; addressCalls = 0
        if (!running) start()
        Hub.log("${mode.title} 길안내 시작 → ${poi.name}")
        requestRoute()
        changed()
    }

    fun cancel() {
        destination = null; route = null; progress = null; rerouting = false; offCount = 0; arrivedName = null
        // TMAP을 따라가던 안내를 끝냈으면: TMAP 길안내가 이어지는 동안 스스로 다시 시작하지 않는다(폰 앱에서 다시 켤 수 있다)
        if (followingTmap) { followingTmap = false; if (tmapDest != null) tmapFollowState = "stopped" }
        stopIfIdle()
        changed()
    }

    /** 폰 앱에서 TMAP 키를 지웠을 때: 키가 있어야 하는 눈길 자체 길안내를 끝낸다(TMAP 앱 알림을 읽는 안내는 그대로) */
    fun keyRemoved() = main.post {
        if (destination != null) Hub.log("TMAP 키를 지워서 눈길 길안내를 끝냅니다")
        destination = null; route = null; progress = null; error = null; rerouting = false; offCount = 0; arrivedName = null
        followingTmap = false; if (tmapDest != null) { tmapChoices = emptyList(); tmapFollowState = "nokey" }
        stopIfIdle()
        changed()
    }

    /**
     * 경로를 벗어나 달리는 동안 위치가 올 때마다 불린다. 새 경로를 청하되, 폰 위치로 봐서 소용없는 요청은 하지 않는다:
     * 지난번 청한 자리에서 충분히 움직였을 때만(RerouteGate), 그리고 8초에 한 번까지만.
     */
    private fun reroute(l: Location) {
        if (routeFatal || routeBusy || !gate.mayReroute(System.currentTimeMillis(), l.latitude, l.longitude)) return
        Hub.log("경로 이탈(${progress?.offRouteM?.toInt() ?: 0}m) → 다시 찾기")
        requestRoute(reroute = true)
    }

    /** TMAP에서 경로를 받아 오는 일(모의 시험에서는 가짜로 바꿔 끼운다) */
    internal var fetchRoute: (String) -> Route = { body -> Tmap.parseRoute(http("POST", Tmap.routeUrl("car"), body)) }
    internal var fetchRouteForMode: (TravelMode, String) -> Route = { mode, body ->
        if (mode == TravelMode.CAR) fetchRoute(body)
        else Tmap.parseRoute(http("POST", Tmap.routeUrl(mode.key), body), bikeTime = mode == TravelMode.BIKE)
    }

    private fun requestRoute(reroute: Boolean = false) {
        val dest = destination ?: return
        val mode = travelMode
        val here = last
        if (here == null) { error = "현재 위치를 기다리는 중"; main.postDelayed({ if (route == null && destination == dest) requestRoute() }, 3000); changed(); return }
        if (routeBusy) return
        routeBusy = true
        routeCalls++
        gate.requested(System.currentTimeMillis(), here.latitude, here.longitude, reroute)
        val body = Tmap.routeRequestBody(
            here.latitude, here.longitude, dest.lat, dest.lon,
            mode = mode.key, endName = dest.name,
            bearingDeg = if (here.hasBearing()) here.bearing.toInt() else null,
            speedKmh = speedKmh,
        )
        io.execute {
            val r = runCatching { fetchRouteForMode(mode, body) }
            main.post {
                routeBusy = false
                // 기다리는 사이에 목적지나 이동 수단을 바꿨다: 이 답은 버린다.
                // 새 길안내의 요청은 이 요청이 끝나지 않아 막혔으므로(routeBusy) 아직 길이 없으면 지금 청한다
                if (destination != dest || travelMode != mode) { if (destination != null && route == null) requestRoute(); return@post }
                r.onSuccess {
                    route = it; error = null; rerouting = false; routeFatal = false; offCount = 0; arriveCount = 0
                    gate.succeeded()
                    progress = last?.let { l -> it.progress(l.latitude, l.longitude, heading) }
                    // 받자마자 이미 길에서 떨어져 있으면(주차장 안 등) 그만큼은 벗어난 것으로 치지 않는다
                    offSlack = minOf(progress?.offRouteM ?: 0.0, 300.0)
                    Hub.log("경로 받음 ${"%.1f".format(it.totalDistanceM / 1000.0)}km, ${it.totalTimeS / 60}분 (이번 안내 ${routeCalls}번째 요청)")
                }
                r.onFailure {
                    error = it.message; Hub.log("경로 실패: ${it.message}")
                    gate.failed()
                    // 키·권한 문제가 아니면(망 끊김 등) 다시 해 본다: 20초, 40초 … 최대 160초로 사이를 늘려 가며
                    val fatal = it.message?.let { m -> "(401)" in m || "(403)" in m || "(429)" in m } == true || AppSettings.tmapKey.isBlank()
                    routeFatal = fatal
                    // (그 사이에 위치가 와서 이미 다시 청했으면 건너뛴다. 그 요청이 실패하면 거기서 다음 일정을 잡는다)
                    if (!fatal) main.postDelayed({
                        val h = last
                        if (destination == dest && !routeBusy && (route == null || rerouting) &&
                            (h == null || gate.mayReroute(System.currentTimeMillis(), h.latitude, h.longitude))) requestRoute()
                    }, gate.retryWaitMs)
                }
                changed()
            }
        }
    }

    // ───── TMAP 앱 길안내(알림에서 읽기) ─────
    val TMAP_PACKAGES = setOf("com.skt.tmap.ku", "com.skt.skaf.l001mtm091", "com.skt.tmap")
    var tmap: com.cortana.nungil.hud.TmapNotice.Info? = null; private set
    private var tmapNoticeKey: String? = null
    private var tmapAt = 0L
    private var tmapLogged = ""

    fun onTmapNotice(key: String, fields: List<String?>, ongoing: Boolean) = main.post {
        val info = com.cortana.nungil.hud.TmapNotice.parse(fields)
        if (info.lines.isEmpty()) return@post
        // 길안내가 아닌 알림(업데이트 안내 등)은 거른다: 계속 떠 있는 알림이거나 거리·도착 정보가 있어야
        if (!ongoing && info.eta == null && info.remainKm == null && info.nextDistM == null) return@post
        main.removeCallbacks(tmapEnded)      // 사라졌다가 곧바로 다시 뜬 알림(내용 갱신)
        tmap = info; tmapNoticeKey = key; tmapAt = System.currentTimeMillis()
        val sig = info.lines.joinToString(" | ")
        if (sig != tmapLogged) { tmapLogged = sig; Hub.log("TMAP 알림: $sig") }
        Hub.emit("tmap", mapOf("lines" to info.lines, "eta" to info.eta, "remainKm" to info.remainKm, "next" to info.next, "nextDist" to info.nextDistM))
        if (!running) start()
        followTmap(info)
        changed()
    }

    fun onTmapGone(key: String) = main.post {
        if (key != tmapNoticeKey) return@post
        // 알림을 지웠다가 다시 띄우는 식으로 내용을 바꾸는 일이 있어서, 조금 기다렸다가 끝난 것으로 본다
        main.removeCallbacks(tmapEnded); main.postDelayed(tmapEnded, TMAP_GONE_GRACE_MS)
    }

    private val tmapEnded = Runnable {
        tmap = null; tmapNoticeKey = null; tmapLogged = ""
        Hub.log("TMAP 길안내 알림이 사라짐")
        val dest = destination
        val wasFollowing = followingTmap
        tmapDest = null; tmapTried = null; tmapChoices = emptyList(); tmapFollowState = ""; tmapSearchFails = 0; tmapRetryFor = null
        if (dest != null && wasFollowing) {
            // TMAP을 따라가던 안내: 목적지 가까이에서 끝났으면 도착한 것이고, 아니면 TMAP에서 안내를 그만둔 것이다
            val l = last
            val near = (l != null && Route.dist(l.latitude to l.longitude, dest.lat to dest.lon) < TMAP_END_NEAR_M) || (progress?.remainM ?: Double.MAX_VALUE) < TMAP_END_NEAR_M
            if (near) arrive("TMAP 길안내가 목적지 부근에서 끝남")
            else { Hub.log("TMAP 길안내가 끝나서 눈길 길안내도 끝냅니다"); cancel() }
        }
        stopIfIdle()
        changed()
    }

    /** 눈길 자체 길안내가 없을 때 TMAP 정보로 채운다 */
    val tmapActive get() = destination == null && tmap != null && System.currentTimeMillis() - tmapAt < 10 * 60_000L

    // ───── TMAP 앱 길안내 따라가기: 알림의 목적지 이름으로 눈길 길안내를 시작한다 ─────
    /** TMAP 앱이 안내하고 있는 목적지 이름(알림이 떠 있는 동안) */
    var tmapDest: String? = null; private set
    /** 지금 눈길 길안내가 TMAP을 따라 시작한 것인지. 그러면 TMAP 길안내가 끝날 때 같이 끝낸다 */
    var followingTmap = false; private set
    /** 이름만으로는 장소를 정하지 못했을 때 폰 앱에서 고를 후보 */
    var tmapChoices: List<Tmap.Poi> = emptyList(); private set
    /**
     * 따라가기 상태(폰 앱에 보여 준다). "" = 하지 않음, searching = 장소 찾는 중, following = 따라 안내 중,
     * choose = 후보에서 골라야 함, notfound = 못 찾음, failed = 검색 실패, nokey = TMAP 키 없음, stopped = 사용자가 안내를 끝냄, arrived = 도착
     */
    var tmapFollowState = ""; private set
    /** 이번 TMAP 길안내에서 이미 손댄 목적지 이름. 같은 이름으로 되풀이하지 않는다(도착했거나 안내를 끝낸 뒤에 다시 시작하지 않게) */
    private var tmapTried: String? = null
    private var tmapSearchBusy = false
    private var tmapSearchFails = 0
    /** 장소 찾기가 실패해서 다시 해 볼 때를 기다리는 목적지 이름(그동안 알림이 와도 따로 더 부르지 않는다) */
    private var tmapRetryFor: String? = null
    /** TMAP 길안내가 새로 시작됐을 때(목적지를 읽었을 때) 부른다. ScreenManager가 운전 화면을 띄운다 */
    var onTmapGuidance: (() -> Unit)? = null

    /** 장소를 골라 주기를 기다리는 상태: 이때 폰 앱에서 직접 검색해 고른 곳도 이 TMAP 목적지로 기억한다 */
    private val TMAP_WAITING = setOf("choose", "notfound", "failed")
    private const val TMAP_GONE_GRACE_MS = 5_000L
    private const val TMAP_END_NEAR_M = 500.0

    private fun followTmap(info: com.cortana.nungil.hud.TmapNotice.Info) {
        // 목적지 이름이 없는 알림(다음 안내만 실린 것 등)이 섞여 와도 읽어 둔 목적지는 그대로 둔다
        val name = info.destination ?: tmapDest ?: return
        if (name != tmapDest) {
            // 목적지를 처음 읽었거나, TMAP에서 다른 곳을 다시 골랐다
            if (followingTmap && destination != null) { Hub.log("TMAP 목적지가 바뀌어 지금 안내를 끝냅니다"); cancel() }
            tmapDest = name; tmapTried = null; tmapChoices = emptyList(); tmapFollowState = ""; tmapSearchFails = 0; tmapRetryFor = null
            Hub.log("TMAP 목적지: $name")
            if (AppSettings.followTmap) onTmapGuidance?.invoke()
        }
        if (!AppSettings.followTmap || name == tmapTried || tmapSearchBusy || name == tmapRetryFor) return
        // 눈길에서 직접 고른 목적지로 안내하는 중이면 건드리지 않는다
        if (destination != null && !followingTmap) return
        if (AppSettings.tmapKey.isBlank()) {
            tmapTried = name; tmapFollowState = "nokey"
            Hub.log("TMAP 키가 없어서 TMAP 목적지를 따라가지 못합니다(폰 앱 > 설정에서 키를 넣으세요)")
            return
        }
        val known = AppSettings.tmapPlace(name)
        if (known != null) {
            tmapTried = name
            Hub.log("TMAP 목적지 \"$name\" → 기억해 둔 곳(${known.address})으로 안내합니다")
            navigate(known, fromTmap = true)
            return
        }
        searchTmapPlace(name, info.remainKm, all = false)
    }

    /**
     * 목적지 이름으로 장소를 찾아, 이름이 꼭 같은 곳이 한 군데면 그곳으로 안내하고 아니면 후보를 내놓는다.
     * all = 스스로 정하지 않고 찾은 곳을 모두 후보로 내놓는다(폰 앱에서 "다른 곳이에요"를 눌렀을 때).
     */
    private fun searchTmapPlace(name: String, remainKm: Double?, all: Boolean) {
        if (tmapSearchBusy) return
        tmapSearchBusy = true; tmapFollowState = "searching"
        val here = last
        io.execute {
            val r = runCatching { fetchPois(name, here) }
            main.post {
                tmapSearchBusy = false
                if (tmapDest != name) return@post                                              // 그 사이 TMAP 길안내가 끝났거나 목적지가 바뀌었다
                if (destination != null && !followingTmap) { tmapFollowState = ""; return@post }  // 그 사이 눈길에서 직접 목적지를 골랐다
                r.onFailure { e ->
                    tmapSearchFails++
                    Hub.log("TMAP 목적지 \"$name\" 찾기 실패: ${e.message}")
                    // 키·권한·사용량 문제는 되풀이해도 소용없다. 망 문제는 20초, 40초 뒤에 두 번 더 해 본다
                    val fatal = e.message?.let { m -> "(401)" in m || "(403)" in m || "(429)" in m } == true || AppSettings.tmapKey.isBlank()
                    if (fatal || tmapSearchFails >= 3) { tmapTried = name; tmapFollowState = "failed" }
                    else {
                        tmapRetryFor = name
                        main.postDelayed({
                            if (tmapRetryFor == name) {
                                tmapRetryFor = null
                                if (tmapDest == name && tmapTried != name && destination == null) searchTmapPlace(name, remainKm, all)
                            }
                        }, 20_000L * tmapSearchFails)
                    }
                }
                r.onSuccess { found ->
                    tmapTried = name; tmapSearchFails = 0
                    val pick = when {
                        !all -> com.cortana.nungil.hud.TmapFollow.choose(name, found, remainKm, here?.let { it.latitude to it.longitude })
                        found.isEmpty() -> com.cortana.nungil.hud.TmapFollow.Pick.None
                        else -> com.cortana.nungil.hud.TmapFollow.Pick.Ask(found.take(com.cortana.nungil.hud.TmapFollow.MAX_CANDIDATES))
                    }
                    when (pick) {
                        is com.cortana.nungil.hud.TmapFollow.Pick.One -> {
                            AppSettings.rememberTmapPlace(name, pick.poi)
                            Hub.log("TMAP 목적지 \"$name\" → ${pick.poi.address}(으)로 안내합니다")
                            navigate(pick.poi, fromTmap = true)
                        }
                        is com.cortana.nungil.hud.TmapFollow.Pick.Ask -> {
                            tmapChoices = pick.candidates; tmapFollowState = "choose"
                            Hub.log("TMAP 목적지 \"$name\": 장소를 하나로 정하지 못했습니다 → 폰 앱 운전 탭에서 골라 주세요(후보 ${pick.candidates.size}곳)")
                        }
                        com.cortana.nungil.hud.TmapFollow.Pick.None -> {
                            tmapFollowState = "notfound"
                            Hub.log("TMAP 목적지 \"$name\"을(를) 찾지 못했습니다 → 폰 앱 운전 탭에서 직접 검색해 골라 주세요")
                        }
                    }
                }
                changed()
            }
        }
    }

    /** 폰 앱에서 TMAP 목적지의 장소를 골랐다: 기억해 두고(다음부터는 묻지 않는다) 그곳으로 안내한다 */
    fun pickTmapPlace(poi: Tmap.Poi) = main.post {
        val name = tmapDest
        if (name == null) { navigate(poi); return@post }
        AppSettings.rememberTmapPlace(name, poi); tmapTried = name
        Hub.log("TMAP 목적지 \"$name\" → ${poi.name}(${poi.address})(으)로 기억했습니다")
        navigate(poi, fromTmap = true)
    }

    /** 폰 앱에서 "다른 곳이에요": 기억해 둔 곳을 지우고 지금 안내를 멈춘 뒤, 찾은 곳을 모두 후보로 보여 준다 */
    fun rechooseTmapPlace() = main.post {
        val name = tmapDest ?: return@post
        AppSettings.forgetTmapPlace(name)
        if (followingTmap && destination != null) cancel()
        tmapTried = name; tmapChoices = emptyList(); tmapSearchFails = 0; tmapRetryFor = null
        searchTmapPlace(name, null, all = true)
        changed()
    }

    /** 폰 앱에서 "다시 따라가기": 끝냈던(또는 실패한) 따라가기를 다시 해 본다 */
    fun retryTmapFollow() = main.post {
        val info = tmap ?: return@post
        if (tmapDest == null || destination != null) return@post
        tmapTried = null; tmapSearchFails = 0; tmapRetryFor = null; tmapFollowState = ""
        followTmap(info)
        changed()
    }

    // ───── 화면용 ─────
    fun snapshot(now: LocalDateTime): Pages.Drive {
        if (tmapActive) {
            val t = tmap!!
            val ageMin = if (addressAt == 0L) null else ((System.currentTimeMillis() - addressAt) / 60_000).toInt()
            return Pages.Drive(
                speedKmh = speedKmh,
                nextDistanceM = t.nextDistM,
                nextText = t.next ?: when (tmapFollowState) {
                    "searching" -> "목적지를 찾는 중"
                    "choose", "notfound", "failed" -> "폰 앱 운전 탭에서 목적지를 골라 주세요"
                    "nokey" -> "TMAP 키가 없어 방향 안내를 못 해요"
                    else -> if (tmapDest != null) "TMAP 길안내 중" else t.lines.firstOrNull()
                },
                nextKind = com.cortana.nungil.hud.TmapNotice.turnKind(t.next),
                etaText = t.eta ?: t.remainMin?.let { m -> val e = now.plusMinutes(m.toLong()); "%02d:%02d".format(e.hour, e.minute) },
                remainKm = t.remainKm,
                address = address,
                addressAgeMin = if (address != null) ageMin else null,
                destination = tmapDest ?: "TMAP 안내 중",
                remainMin = t.remainMin ?: t.eta?.let { minutesUntil(now, it) },
                gps = gpsText(),
            )
        }
        val p = progress
        val dest = destination
        val ageMin = if (addressAt == 0L) null else ((System.currentTimeMillis() - addressAt) / 60_000).toInt()
        // 도착 직후 1분: 안내는 끝났지만 "도착"을 보여 준다
        if (dest == null && arrivalShowing) {
            val at = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(arrivedAt), java.time.ZoneId.systemDefault())
            return Pages.Drive(
                speedKmh = speedKmh, nextDistanceM = null, nextText = "도착했습니다 · 길안내를 끝냈어요", nextKind = Arrows.Kind.ARRIVE,
                etaText = "%02d:%02d".format(at.hour, at.minute), remainKm = 0.0,
                address = address, addressAgeMin = if (address != null) ageMin else null, destination = arrivedName,
                remainMin = 0, gps = gpsText(), modeTitle = travelMode.title,
            )
        }
        return Pages.Drive(
            speedKmh = speedKmh,
            nextDistanceM = p?.nextDistM?.toInt(),
            nextText = p?.next?.text ?: (if (dest != null) error else null),
            nextKind = p?.next?.let { Arrows.forGuide(it.turnType, it.text) } ?: Arrows.Kind.NONE,
            etaText = p?.let { val eta = now.plusSeconds(it.remainS.toLong()); "%02d:%02d".format(eta.hour, eta.minute) },
            remainKm = p?.remainM?.div(1000.0),
            address = address ?: (if (!running) (error ?: "위치 꺼짐") else null),
            addressAgeMin = if (address != null) ageMin else null,
            destination = dest?.name,
            offRoute = dest != null && rerouting,
            // 다시 찾기가 실패했으면 그 까닭을(TMAP 키·사용량 문제는 그대로, 망 문제 등은 짧게)
            problem = if (dest != null && rerouting) error?.let { if (it.startsWith("TMAP")) it else "경로를 못 받았어요 · 다시 시도합니다" }
                // 같은 자리에서 다시 청해 봐야 같은 경로라서, 조금 더 움직일 때까지 기다리는 중
                ?: (if (!routeBusy) "경로 벗어남 · 조금 더 가면 다시 찾아요" else null) else null,
            remainMin = p?.let { (it.remainS + 59) / 60 },
            gps = gpsText(),
            modeTitle = travelMode.title,
        )
    }

    private fun gpsText(): String? = shownPoint?.let { String.format(java.util.Locale.US, "%.5f, %.5f", it.latitude, it.longitude) }

    /**
     * 지금부터 "HH:mm"까지 몇 분인지. 모양이 다르면 null.
     * TMAP 알림이 오전·오후 없이 "2:05"처럼 줄 때가 있어서 12시간 안쪽으로 맞춘다(13:40에 "2:05" → 25분).
     */
    internal fun minutesUntil(now: LocalDateTime, hhmm: String): Int? {
        val m = Regex("""(\d{1,2}):(\d{2})""").find(hhmm) ?: return null
        val target = m.groupValues[1].toInt() * 60 + m.groupValues[2].toInt()
        return (((target - (now.hour * 60 + now.minute)) % 1440 + 1440) % 1440) % 720
    }

    fun state(): Map<String, Any?> {
        val s = snapshot(LocalDateTime.now())
        return mapOf(
            "running" to running, "speed" to s.speedKmh, "tmap" to tmap?.lines, "address" to s.address, "destination" to s.destination,
            "next" to s.nextText, "nextDist" to s.nextDistanceM, "eta" to s.etaText, "remainKm" to s.remainKm, "error" to error,
            // TMAP 앱 길안내 따라가기
            "navigating" to (destination != null), "destAddress" to destination?.address, "travelMode" to travelMode.key,
            "tmapDest" to tmapDest, "tmapFollow" to tmapFollowState, "followingTmap" to followingTmap, "followTmapOn" to AppSettings.followTmap,
            "tmapChoices" to tmapChoices.map { mapOf("name" to it.name, "address" to it.address, "lat" to it.lat, "lon" to it.lon) },
        )
    }
}
