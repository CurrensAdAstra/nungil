package com.cortana.nungil

import android.Manifest
import android.content.Intent
import android.provider.Settings
import com.getcapacitor.JSArray
import com.getcapacitor.JSObject
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission
import com.cortana.nungil.data.DriveSource
import com.cortana.nungil.data.TimerStore
import com.cortana.nungil.data.TranslateSession
import com.cortana.nungil.data.ChatGpt
import com.cortana.nungil.data.GoogleTasks
import com.cortana.nungil.data.NoteStore
import com.cortana.nungil.data.Recorder
import com.cortana.nungil.data.Todos
import com.cortana.nungil.data.MessageStore
import com.cortana.nungil.data.AppSettings
import com.cortana.nungil.data.Assistant
import com.cortana.nungil.data.CalendarWriter
import com.cortana.nungil.hud.Tmap
import com.cortana.nungil.data.TodoStore
import com.cortana.nungil.screens.ScreenManager
import java.time.LocalDate

/**
 * TS 화면 ↔ Kotlin 다리. 이벤트는 notifyListeners 로 보낸다:
 *  status / glasses / command / key / raw / render / stt / log
 * 권한은 기본 제공 requestPermissions({ permissions: [...] }) 로 요청한다(별칭은 아래).
 */
@CapacitorPlugin(
    name = "Nungil",
    permissions = [
        Permission(alias = "ble", strings = [Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT]),
        Permission(alias = "location", strings = [Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION]),
        Permission(alias = "notifications", strings = [Manifest.permission.POST_NOTIFICATIONS]),
        Permission(alias = "microphone", strings = [Manifest.permission.RECORD_AUDIO]),
        Permission(alias = "calendar", strings = [Manifest.permission.READ_CALENDAR]),
        Permission(alias = "calendarWrite", strings = [Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR]),
        Permission(alias = "activity", strings = [Manifest.permission.ACTIVITY_RECOGNITION]),
    ],
)
class NungilPlugin : Plugin() {

    private val sink = object : Hub.Sink {
        override fun emit(type: String, data: Map<String, Any?>) {
            notifyListeners(type, toJs(data))
        }
    }

    /** 구글 동의 화면(IntentSender) 결과 받기: 액티비티가 시작되기 전에 등록해야 한다 */
    private var authLauncher: androidx.activity.result.ActivityResultLauncher<androidx.activity.result.IntentSenderRequest>? = null

    override fun load() {
        LogStore.init(context)
        Hub.addSink(sink)
        Hub.uiVisible = true
        ChatGpt.init(context); GoogleTasks.init(context); Recorder.init(context); NoteStore.init(context)
        com.cortana.nungil.audio.SherpaModels.init(context)
        com.cortana.nungil.data.LlmModels.init(context)
        authLauncher = runCatching {
            activity.registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartIntentSenderForResult()) { res ->
                val r = runCatching {
                    com.google.android.gms.auth.api.identity.Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(res.data)
                }
                GoogleTasks.onAuthorized(r.getOrNull()?.accessToken, r.exceptionOrNull()?.message ?: if (r.getOrNull()?.accessToken == null) "허락하지 않았어요" else null)
            }
        }.onFailure { Hub.log("구글 권한 화면 준비 실패: ${it.message}") }.getOrNull()
    }

    override fun handleOnDestroy() {
        Hub.uiVisible = false
        Hub.removeSink(sink)
    }

    // 폰 앱 화면이 보이는 동안에만 안경 화면 미리보기·주행 상태를 받는다.
    // 안 보일 때(화면 꺼짐·다른 앱)는 만들지도 보내지도 않고, 다시 보이면 지금 것을 한 번 받는다.
    override fun handleOnStart() {
        Hub.uiVisible = true
        ScreenManager.resendPreview()
        DriveSource.resend()
    }

    override fun handleOnStop() {
        Hub.uiVisible = false
    }

    // ───────── 안경 ─────────

    @PluginMethod
    fun connect(call: PluginCall) {
        AppSettings.init(context)
        AppSettings.wantConnected = true      // 다음에 앱을 열면(설정에 따라 폰을 켜면) 스스로 연결한다
        GlassesService.start(context)
        call.resolve()
    }

    @PluginMethod
    fun disconnect(call: PluginCall) {
        AppSettings.init(context)
        AppSettings.wantConnected = false     // 직접 끊었으면 스스로 다시 연결하지 않는다
        Hub.session?.disconnect()
        GlassesService.stop(context)
        call.resolve()
    }

    @PluginMethod
    fun status(call: PluginCall) {
        call.resolve(JSObject().put("status", Hub.session?.status?.name ?: "IDLE"))
    }

    /** 폰 블루투스 등록(본딩) 상태 보기. action=pair 이면 앱에 저장해 둔 안경을 폰에 다시 등록한다 */
    @PluginMethod
    fun glassesPair(call: PluginCall) {
        val s = Hub.session(context)
        if (call.getString("action") == "pair") {
            GlassesService.start(context) // 연결이 없으면 연결부터(연결 직후 등록을 묻는다). 이미 돌고 있으면 그대로
            s.pairGlasses()
        }
        call.resolve(toJs(s.pairInfo()))
    }

    @PluginMethod
    fun showText(call: PluginCall) {
        val text = call.getString("text") ?: return call.reject("text가 없습니다")
        Hub.session(context).showText(text) { ok -> if (ok) call.resolve() else call.reject("안경 응답 없음") }
    }

    @PluginMethod
    fun updateText(call: PluginCall) {
        val text = call.getString("text") ?: return call.reject("text가 없습니다")
        Hub.session(context).updateText(text) { ok -> if (ok) call.resolve() else call.reject("안경 응답 없음") }
    }

    @PluginMethod
    fun setRawLog(call: PluginCall) {
        Hub.session(context).rawLog = call.getBoolean("enabled", false) ?: false
        call.resolve()
    }

    @PluginMethod
    fun setMic(call: PluginCall) {
        val on = call.getBoolean("on", false) ?: false
        Hub.session(context).setMic(on) { ok -> if (ok) call.resolve() else call.reject("안경 응답 없음") }
    }

    // ───────── 리모컨 ─────────

    @PluginMethod
    fun remoteStatus(call: PluginCall) {
        call.resolve(
            JSObject()
                .put("enabled", RemoteKeyService.isEnabled(context))
                .put("running", RemoteKeyService.running)
                .put("consume", InputBus.consumeMappedKeys),
        )
    }

    @PluginMethod
    fun openAccessibilitySettings(call: PluginCall) {
        activity.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        call.resolve()
    }

    @PluginMethod
    fun keyHistory(call: PluginCall) {
        val arr = JSArray()
        RemoteKeyService.history().forEach { arr.put(it) }
        call.resolve(JSObject().put("lines", arr))
    }

    @PluginMethod
    fun clearKeyHistory(call: PluginCall) {
        RemoteKeyService.clearHistory()
        call.resolve()
    }

    @PluginMethod
    fun setConsumeKeys(call: PluginCall) {
        InputBus.consumeMappedKeys = call.getBoolean("enabled", false) ?: false
        call.resolve()
    }

    // ───────── 화면·데이터(M2) ─────────

    @PluginMethod
    fun notifAccess(call: PluginCall) {
        call.resolve(JSObject().put("granted", MessageStore.isAccessGranted(context)))
    }

    @PluginMethod
    fun openNotificationAccess(call: PluginCall) {
        activity.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
        call.resolve()
    }

    @PluginMethod
    fun screenGo(call: PluginCall) {
        ScreenManager.go(call.getInt("index", 0) ?: 0)
        call.resolve()
    }

    @PluginMethod
    fun setMode(call: PluginCall) {
        val i = call.getInt("index", 0) ?: 0
        // 앱이 앞에 있을 때 서비스를 다시 올려 위치 형식을 붙인다(화면 꺼진 뒤에도 GPS 유지)
        if (i == ScreenManager.indexOf("drive") && Hub.session != null) GlassesService.start(context)
        ScreenManager.setMode(i)
        call.resolve()
    }

    /** 폰 앱에서 카드 고르기(zoom=true면 안경에서 그 카드를 확대) */
    @PluginMethod
    fun showCard(call: PluginCall) {
        Hub.session(context)
        val key = call.getString("key") ?: return call.reject("카드 이름이 없어요")
        if (key == "move" && Hub.session != null) GlassesService.start(context) // 위치 형식 붙이기
        ScreenManager.showCard(key, call.getBoolean("zoom", false) == true)
        call.resolve()
    }

    @PluginMethod
    fun screenInfo(call: PluginCall) {
        Hub.session(context) // ScreenManager 준비
        call.resolve(toJs(ScreenManager.info()))
        ScreenManager.invalidateFromUi()
    }

    // ───────── 설정(폰 앱에서만) ─────────

    @PluginMethod
    fun settingsGet(call: PluginCall) {
        AppSettings.init(context)
        val services = com.cortana.nungil.audio.SpeechStream.installedServices(context)
        call.resolve(toJs(AppSettings.toMap() + ("sttServices" to services)))
    }

    @PluginMethod
    fun settingsSet(call: PluginCall) {
        AppSettings.init(context)
        // 빈 값이면 저장된 키를 지운다
        call.getString("tmapKey")?.let { AppSettings.tmapKey = it; if (it.isBlank()) DriveSource.keyRemoved() }
        call.getInt("addressEveryMin")?.let { AppSettings.addressEveryMin = it }
        call.getBoolean("hour24", null)?.let { AppSettings.hour24 = it; ScreenManager.invalidateFromUi() }
        call.getString("mutedApps")?.let { AppSettings.mutedApps = it.split(',').filter { s -> s.isNotBlank() }.toSet(); ScreenManager.invalidateFromUi() }
        call.getString("sttEngine")?.let { AppSettings.sttEngine = it; TranslateSession.languagesChanged() }
        call.getString("sherpaModel")?.let { AppSettings.sherpaModel = it; TranslateSession.languagesChanged() }
        call.getBoolean("sttFix", null)?.let { AppSettings.sttFix = it }
        call.getString("micRecord")?.let { AppSettings.micRecord = it }
        call.getString("micTranslate")?.let { AppSettings.micTranslate = it; TranslateSession.languagesChanged() }
        call.getString("recMethod")?.let { AppSettings.recMethod = it; ScreenManager.invalidateFromUi() }
        call.getString("recLang")?.let { AppSettings.recLang = it }
        call.getString("openAiKey")?.let { AppSettings.openAiKey = it }
        call.getString("openAiModel")?.let { AppSettings.openAiModel = it; ChatGpt.init(context); ChatGpt.model = it }
        call.getInt("quietStart")?.let { AppSettings.quietStart = it }
        call.getInt("quietEnd")?.let { AppSettings.quietEnd = it }
        call.getBoolean("ignoreGlassesMediaKeys", null)?.let { AppSettings.ignoreGlassesMediaKeys = it }
        call.getInt("homeReturnSec")?.let { AppSettings.homeReturnSec = it }
        call.getInt("prompterSec")?.let { AppSettings.prompterSec = it }
        call.getInt("screenOffSec")?.let { AppSettings.screenOffSec = it; ScreenManager.wake() }
        call.getBoolean("keepOnDriving", null)?.let { AppSettings.keepOnDriving = it }
        call.getBoolean("wakeOnMessage", null)?.let { AppSettings.wakeOnMessage = it }
        call.getBoolean("followTmap", null)?.let { AppSettings.followTmap = it }
        call.getBoolean("heyEven", null)?.let { AppSettings.heyEven = it }
        call.getBoolean("autoConnect", null)?.let { AppSettings.autoConnect = it }
        call.getBoolean("connectOnBoot", null)?.let { AppSettings.connectOnBoot = it }
        call.getInt("eventRemindMin")?.let { AppSettings.eventRemindMin = it }
        call.getBoolean("batteryAlert", null)?.let { AppSettings.batteryAlert = it }
        call.getBoolean("heyEvenStock", null)?.let { AppSettings.heyEvenStock = it }
        call.getString("assistEngine")?.let { AppSettings.assistEngine = it; com.cortana.nungil.data.LlmModels.emit() }
        call.getString("eventCalendar")?.let { AppSettings.eventCalendar = it.toLongOrNull() ?: 0L }
        val g = call.getString("gesture"); val c = call.getString("command")
        if (g != null && c != null) AppSettings.setGesture(g, c)
        if (call.getBoolean("resetGestures", false) == true) AppSettings.resetGestures()
        if (call.getBoolean("simpleGestures", false) == true) AppSettings.simpleGestures()
        call.getBoolean("captureOff", null)?.let { AppSettings.captureOff = it; ScreenManager.invalidateFromUi() }
        call.resolve(toJs(AppSettings.toMap()))
    }

    /** 설정 백업 내보내기: action = share(파일로 공유) / 없으면 JSON 글로 돌려준다 */
    @PluginMethod
    fun settingsExport(call: PluginCall) {
        AppSettings.init(context)
        val includeKeys = call.getBoolean("includeKeys", false) ?: false   // 키는 켰을 때만 넣는다
        val json = AppSettings.exportBackup(includeKeys)
        if (call.getString("action") == "share") {
            val name = "nungil-settings-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".json"
            context.cacheDir.listFiles()?.filter { it.name.startsWith("nungil-settings-") }?.forEach { it.delete() }
            val f = java.io.File(context.cacheDir, name)
            f.writeText(json)
            val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "application/json"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, name)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(send, name))
            call.resolve(JSObject().put("name", name))
            return
        }
        call.resolve(JSObject().put("json", json))
    }

    /** 설정 백업 복원: json 글을 검증해 저장하고 안경 화면에 바로 반영한다 */
    @PluginMethod
    fun settingsImport(call: PluginCall) {
        AppSettings.init(context)
        val json = call.getString("json") ?: return call.reject("백업 내용이 비었어요")
        try {
            val count = AppSettings.importBackup(json)
            TranslateSession.languagesChanged()
            ScreenManager.invalidateFromUi()
            call.resolve(toJs(mapOf("count" to count, "settings" to AppSettings.toMap())))
        } catch (e: Exception) {
            call.reject(e.message ?: "설정을 복원하지 못했어요")
        }
    }

    // ───────── 운전 길안내 ─────────

    @PluginMethod
    fun navSearch(call: PluginCall) {
        DriveSource.init(context)
        val q = call.getString("query")?.trim().orEmpty()
        if (q.isEmpty()) { call.reject("검색어가 비었어요"); return }
        DriveSource.search(q) { list, err ->
            if (list == null) { call.reject(err ?: "검색 실패"); return@search }
            call.resolve(toJs(mapOf("items" to list.map { mapOf("name" to it.name, "address" to it.address, "lat" to it.lat, "lon" to it.lon) })))
        }
    }

    @PluginMethod
    fun navGo(call: PluginCall) {
        DriveSource.init(context)
        com.cortana.nungil.data.ActivityTracker.init(context)
        val lat = call.getDouble("lat"); val lon = call.getDouble("lon")
        if (lat == null || lon == null) { call.reject("좌표가 없어요"); return }
        if (Hub.session != null) GlassesService.start(context)
        val mode = DriveSource.TravelMode.fromKey(call.getString("mode"))
        val poi = Tmap.Poi(call.getString("name") ?: "목적지", call.getString("address") ?: "", lat, lon)
        if (mode == DriveSource.TravelMode.WALK && com.cortana.nungil.data.ActivityTracker.kind != com.cortana.nungil.data.ActivityTracker.Kind.WALK) {
            com.cortana.nungil.data.ActivityTracker.start(com.cortana.nungil.data.ActivityTracker.Kind.WALK)
        } else if (mode == DriveSource.TravelMode.BIKE && com.cortana.nungil.data.ActivityTracker.kind != com.cortana.nungil.data.ActivityTracker.Kind.BIKE) {
            com.cortana.nungil.data.ActivityTracker.start(com.cortana.nungil.data.ActivityTracker.Kind.BIKE)
        }
        DriveSource.navigate(poi, mode = mode)
        ScreenManager.setModeKey(if (mode == DriveSource.TravelMode.CAR) "drive" else "activity")
        call.resolve()
    }

    @PluginMethod
    fun navCancel(call: PluginCall) {
        DriveSource.cancel()
        call.resolve()
    }

    // ───────── 앱 로그 ─────────

    /** 폰에 쌓아 둔 최근 로그(폰 앱 화면이 닫혀 있던 동안의 것도 들어 있다). n = 줄 수 */
    @PluginMethod
    fun logRecent(call: PluginCall) {
        LogStore.init(context)
        val n = call.getInt("n") ?: 300
        call.resolve(toJs(mapOf("lines" to LogStore.recent(n).map { mapOf("t" to it.first, "line" to it.second) })))
    }

    /** action = share(파일로 만들어 다른 앱으로 보내기) / clear(지우기) / 없으면 글로 돌려준다(복사용, 끝에서 20만 자까지) */
    @PluginMethod
    fun logExport(call: PluginCall) {
        LogStore.init(context)
        val version = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
        val header = "눈길 로그 · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL} · Android ${android.os.Build.VERSION.RELEASE} · 앱 $version"
        when (call.getString("action")) {
            "clear" -> { LogStore.clear(); call.resolve() }
            "share" -> {
                val name = "nungil-log-" + java.time.LocalDateTime.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")) + ".txt"
                context.cacheDir.listFiles()?.filter { it.name.startsWith("nungil-log-") }?.forEach { it.delete() }
                val f = java.io.File(context.cacheDir, name)
                f.writeText(LogStore.export(header))
                val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
                val send = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_STREAM, uri)
                    putExtra(Intent.EXTRA_SUBJECT, name)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                activity.startActivity(Intent.createChooser(send, name))
                call.resolve()
            }
            else -> call.resolve(JSObject().put("text", LogStore.export(header).takeLast(200_000)))
        }
    }

    // ───────── "헤이 이븐" 비서 ─────────

    /** action = listen(듣기 시작) / ask(text를 말 대신 글로 시키기) / cancel. 없으면 지금 상태만 돌려준다 */
    @PluginMethod
    fun assistant(call: PluginCall) {
        AppSettings.init(context); DriveSource.init(context); ChatGpt.init(context)
        Hub.session(context)      // 안경을 한 번도 연결하지 않았어도 화면 엔진과 비서가 준비되게
        when (call.getString("action")) {
            "listen" -> Assistant.start("폰 앱")
            "ask" -> Assistant.askText(call.getString("text") ?: "")
            "cancel" -> Assistant.cancel()
        }
        call.resolve(toJs(Assistant.toMap()))
    }

    /** 말로 추가한 일정을 넣을 수 있는 캘린더들(캘린더 권한이 있어야 보인다). allowed = 쓰기 권한까지 있는지 */
    @PluginMethod
    fun calendars(call: PluginCall) {
        AppSettings.init(context)
        call.resolve(toJs(mapOf(
            "allowed" to CalendarWriter.allowed(context), "selected" to AppSettings.eventCalendar.toString(),
            "items" to CalendarWriter.calendars(context).map { mapOf("id" to it.id.toString(), "name" to it.name, "account" to it.account) },
        )))
    }

    /** TMAP 앱 목적지의 장소를 후보에서 골랐다: 기억해 두고 그곳으로 안내한다 */
    @PluginMethod
    fun navTmapPick(call: PluginCall) {
        DriveSource.init(context)
        val lat = call.getDouble("lat"); val lon = call.getDouble("lon")
        if (lat == null || lon == null) { call.reject("좌표가 없어요"); return }
        if (Hub.session != null) GlassesService.start(context)
        DriveSource.pickTmapPlace(Tmap.Poi(call.getString("name") ?: "목적지", call.getString("address") ?: "", lat, lon))
        ScreenManager.setModeKey("drive")
        call.resolve()
    }

    /** "다른 곳이에요": 기억해 둔 곳을 지우고 후보를 다시 보여 준다 */
    @PluginMethod
    fun navTmapRechoose(call: PluginCall) {
        DriveSource.init(context)
        DriveSource.rechooseTmapPlace()
        call.resolve()
    }

    /** 끝냈던 TMAP 따라가기를 다시 시작한다 */
    @PluginMethod
    fun navTmapFollow(call: PluginCall) {
        DriveSource.init(context)
        if (Hub.session != null) GlassesService.start(context)
        DriveSource.retryTmapFollow()
        ScreenManager.setModeKey("drive")
        call.resolve()
    }

    @PluginMethod
    fun power(call: PluginCall) {
        com.cortana.nungil.data.Power.start(context)
        com.cortana.nungil.data.Power.refreshNow()
        call.resolve(toJs(com.cortana.nungil.data.Power.toMap()))
    }

    // ───────── 타이머 ─────────

    @PluginMethod
    fun timer(call: PluginCall) {
        Hub.session(context)
        when (call.getString("action") ?: "get") {
            "set" -> TimerStore.set(((call.getInt("seconds") ?: 300).toLong()) * 1000L, call.getString("label") ?: "")
            "start" -> TimerStore.start()
            "pause" -> TimerStore.pause()
            "toggle" -> TimerStore.toggle()
            "reset" -> TimerStore.reset()
            "dismiss" -> TimerStore.dismiss()
            "add" -> TimerStore.adjust(((call.getInt("seconds") ?: 60).toLong()) * 1000L)
            "until" -> TimerStore.until(call.getInt("hour") ?: 0, call.getInt("minute") ?: 0, call.getString("label") ?: "")
        }
        if (call.getBoolean("show", false) == true) ScreenManager.setModeKey("timer")
        call.resolve(toJs(TimerStore.toMap()))
    }

    @PluginMethod
    fun exactAlarm(call: PluginCall) {
        val am = context.getSystemService(android.app.AlarmManager::class.java)
        val ok = android.os.Build.VERSION.SDK_INT < 31 || am?.canScheduleExactAlarms() == true
        if (call.getBoolean("open", false) == true && !ok && android.os.Build.VERSION.SDK_INT >= 31) {
            activity.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, android.net.Uri.parse("package:" + context.packageName)))
        }
        call.resolve(toJs(mapOf("granted" to ok)))
    }

    // ───────── 번역 ─────────

    @PluginMethod
    fun translate(call: PluginCall) {
        Hub.session(context)
        TranslateSession.init(context)
        when (call.getString("action") ?: "get") {
            "start" -> { ScreenManager.setModeKey("translate") }
            "stop" -> TranslateSession.stop()
            "pause" -> TranslateSession.togglePause()
            "swap" -> TranslateSession.swap()
            "clear" -> TranslateSession.clear()
            "langs" -> {
                call.getString("src")?.let { AppSettings.transSrc = it }
                call.getString("dst")?.let { AppSettings.transDst = it }
                TranslateSession.languagesChanged()
            }
        }
        call.resolve(toJs(TranslateSession.toMap()))
    }

    // ───────── 폰 안 음성인식 모델 ─────────

    @PluginMethod
    fun asrModels(call: PluginCall) {
        val M = com.cortana.nungil.audio.SherpaModels
        AppSettings.init(context); M.init(context)
        when (call.getString("action") ?: "get") {
            "download" -> call.getString("id")?.let { M.download(it) }
            "cancel" -> M.cancelDownload()
            "delete" -> call.getString("id")?.let { M.delete(it) }
            "select" -> call.getString("id")?.let { M.select(it); TranslateSession.languagesChanged() }
        }
        call.resolve(toJs(M.status()))
    }

    // ───────── 폰 안 LLM(헤이 이븐이 말을 푸는 모델) ─────────

    /** action = get / download / cancel / delete / select(id) / unload. 늘 지금 상태를 돌려준다 */
    @PluginMethod
    fun llm(call: PluginCall) {
        val M = com.cortana.nungil.data.LlmModels
        AppSettings.init(context); M.init(context)
        when (call.getString("action") ?: "get") {
            "download" -> call.getString("id")?.let { M.download(it) }
            "cancel" -> M.cancelDownload()
            "delete" -> call.getString("id")?.let { M.delete(it) }
            "select" -> call.getString("id")?.let { M.select(it) }
            "unload" -> com.cortana.nungil.data.PhoneLlm.unload()
        }
        call.resolve(toJs(M.status()))
    }

    // ───────── 걷기·자전거, 날씨 ─────────

    @PluginMethod
    fun activity(call: PluginCall) {
        Hub.session(context); com.cortana.nungil.data.ActivityTracker.init(context)
        val A = com.cortana.nungil.data.ActivityTracker
        when (call.getString("action") ?: "get") {
            "walk" -> {
                if (Hub.session != null) GlassesService.start(context)
                A.start(com.cortana.nungil.data.ActivityTracker.Kind.WALK)
                if (call.getBoolean("show", false) == true) ScreenManager.setModeKey("activity")
            }
            "bike" -> {
                if (Hub.session != null) GlassesService.start(context)
                A.start(com.cortana.nungil.data.ActivityTracker.Kind.BIKE)
                if (call.getBoolean("show", false) == true) ScreenManager.setModeKey("activity")
            }
            "stop" -> A.stop()
            "steps" -> A.startSteps() // 권한을 받은 뒤
        }
        call.resolve(toJs(A.toMap()))
    }

    @PluginMethod
    fun env(call: PluginCall) {
        Hub.session(context)
        com.cortana.nungil.data.Env.refresh()
        call.resolve(toJs(com.cortana.nungil.data.Env.toMap()))
    }

    // ───────── 음악 ─────────

    @PluginMethod
    fun music(call: PluginCall) {
        val M = com.cortana.nungil.data.MediaWatcher
        when (call.getString("action") ?: "get") {
            "play" -> M.playPause()
            "next" -> M.next()
            "prev" -> M.prev()
            "openYt" -> M.openYtMusic()
            "rescan" -> M.rescan()
        }
        val np = M.nowPlaying()
        call.resolve(toJs(mapOf("title" to np?.title, "artist" to np?.artist, "playing" to np?.playing, "app" to np?.app, "lyrics" to M.lyricsState)))
    }

    // ───────── 텔레프롬프터 원고 ─────────

    @PluginMethod
    fun scripts(call: PluginCall) {
        com.cortana.nungil.data.Scripts.init(context)
        val S = com.cortana.nungil.data.Scripts
        when (call.getString("action") ?: "list") {
            "save" -> { val n = call.getString("name") ?: ""; S.save(n, call.getString("text") ?: ""); ScreenManager.invalidateFromUi() }
            "delete" -> { call.getString("name")?.let { S.delete(it) }; ScreenManager.invalidateFromUi() }
        }
        call.resolve(toJs(mapOf("items" to S.list().map { mapOf("name" to it.first, "text" to it.second) })))
    }

    // ───────── 녹음·노트 ─────────

    @PluginMethod
    fun recorder(call: PluginCall) {
        Hub.session(context); Recorder.init(context)
        when (call.getString("action") ?: "get") {
            "start" -> Recorder.start()
            "stop" -> Recorder.stop()
            "toggle" -> Recorder.toggle()
            "mark" -> Recorder.mark()
            "show" -> ScreenManager.setModeKey("record")
        }
        call.resolve(toJs(Recorder.toMap()))
    }

    @PluginMethod
    fun notes(call: PluginCall) {
        NoteStore.init(context)
        call.resolve(toJs(mapOf("items" to NoteStore.list())))
    }

    @PluginMethod
    fun noteRead(call: PluginCall) {
        val n = call.getString("name") ?: return call.reject("이름이 없어요")
        call.resolve(toJs(mapOf("name" to n, "text" to NoteStore.read(n))))
    }

    @PluginMethod
    fun noteDelete(call: PluginCall) {
        val n = call.getString("name") ?: return call.reject("이름이 없어요")
        NoteStore.delete(n); call.resolve()
    }

    /** 다른 앱으로 보내기(공유 시트) */
    @PluginMethod
    fun noteShare(call: PluginCall) {
        val n = call.getString("name") ?: return call.reject("이름이 없어요")
        val f = NoteStore.file(n)
        if (!f.exists()) return call.reject("파일이 없어요")
        val uri = androidx.core.content.FileProvider.getUriForFile(context, context.packageName + ".fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = if (n.endsWith(".wav")) "audio/wav" else "text/markdown"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, n)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        activity.startActivity(Intent.createChooser(send, n))
        call.resolve()
    }

    @PluginMethod
    fun noteTidy(call: PluginCall) {
        val n = call.getString("name") ?: return call.reject("이름이 없어요")
        Recorder.tidy(n) { err -> if (err == null) call.resolve() else call.reject(err) }
    }

    // ───────── ChatGPT 구독 로그인 ─────────

    @PluginMethod
    fun chatgpt(call: PluginCall) {
        AppSettings.init(context); ChatGpt.init(context)
        when (call.getString("action") ?: "get") {
            "signIn" -> { ChatGpt.signIn(activity) { err -> if (err == null) call.resolve(toJs(ChatGpt.status())) else call.reject(err) }; return }
            "signOut" -> { ChatGpt.signOut { warn -> call.resolve(toJs(ChatGpt.status() + ("warning" to warn))) }; return }
            "models" -> { ChatGpt.refreshModelsAsync { err -> if (err == null) call.resolve(toJs(ChatGpt.status())) else call.reject(err) }; return }
            "model" -> {
                val m = call.getString("model")?.trim().orEmpty()
                if (m.isEmpty()) { call.reject("모델 이름이 비었어요"); return }
                ChatGpt.model = m
            }
            "test" -> { ChatGpt.ask("Reply with one short Korean sentence.", "안녕?") { out, err -> if (out != null) call.resolve(toJs(ChatGpt.status() + ("text" to out))) else call.reject(err ?: "실패") }; return }
        }
        call.resolve(toJs(ChatGpt.status()))
    }

    // ───────── 구글 할 일 ─────────

    @PluginMethod
    fun gtasks(call: PluginCall) {
        GoogleTasks.init(context)
        when (call.getString("action") ?: "get") {
            "connect" -> {
                GoogleTasks.authorize(activity, { r ->
                    val pi = r.pendingIntent
                    val l = authLauncher
                    if (pi == null || l == null) GoogleTasks.onAuthorized(null, "구글 동의 화면을 열 수 없어요")
                    else l.launch(androidx.activity.result.IntentSenderRequest.Builder(pi.intentSender).build())
                }) { tok, err -> GoogleTasks.onAuthorized(tok, err) }
            }
            "disconnect" -> GoogleTasks.disconnect()
            "sync" -> GoogleTasks.syncNow()
            "list" -> call.getString("id")?.let { GoogleTasks.chooseList(it) }
        }
        call.resolve(toJs(GoogleTasks.status()))
    }

    // ───────── 리모컨 키 배우기 ─────────

    @PluginMethod
    fun keyMapGet(call: PluginCall) {
        AppSettings.init(context)
        call.resolve(toJs(mapOf("keys" to InputBus.keyMap.entries.sortedBy { it.value.ordinal }.map {
            mapOf("code" to it.key, "name" to android.view.KeyEvent.keyCodeToString(it.key).removePrefix("KEYCODE_"), "command" to it.value.name)
        }, "learning" to InputBus.learning?.name)))
    }

    @PluginMethod
    fun keyLearn(call: PluginCall) {
        AppSettings.init(context)
        val c = call.getString("command")
        InputBus.learning = c?.let { runCatching { InputBus.Command.valueOf(it) }.getOrNull() }
        call.resolve()
    }

    @PluginMethod
    fun keyForget(call: PluginCall) {
        val code = call.getInt("code")
        if (code != null) { InputBus.keyMap.remove(code); AppSettings.saveKeys() }
        call.resolve()
    }

    @PluginMethod
    fun keyReset(call: PluginCall) {
        AppSettings.init(context)
        AppSettings.resetKeys()
        call.resolve()
    }

    // ───────── 안경 설정(밝기 등) ─────────

    @PluginMethod
    fun glassesSet(call: PluginCall) {
        val kind = call.getString("kind") ?: run { call.reject("kind 없음"); return }
        com.cortana.nungil.data.Power.applyGlasses(kind, call.getBoolean("on", false) == true, call.getInt("value") ?: 0) { ok ->
            if (ok) call.resolve() else call.reject("안경이 연결돼 있지 않거나 응답이 없어요")
        }
    }

    @PluginMethod
    fun driveState(call: PluginCall) {
        DriveSource.init(context)
        call.resolve(toJs(DriveSource.state()))
    }

    @PluginMethod
    fun screenRefresh(call: PluginCall) {
        ScreenManager.invalidateFromUi()
        call.resolve()
    }

    @PluginMethod
    fun todoList(call: PluginCall) {
        val arr = JSArray()
        GoogleTasks.init(context)
        Todos.list(context).forEach { t ->
            arr.put(JSObject().put("id", t.id).put("title", t.title).put("done", t.done).put("due", t.due?.toString() ?: ""))
        }
        call.resolve(JSObject().put("todos", arr))
    }

    @PluginMethod
    fun todoAdd(call: PluginCall) {
        val title = call.getString("title")?.trim().orEmpty()
        if (title.isEmpty()) return call.reject("제목이 비었습니다")
        val due = call.getString("due")?.takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        Todos.add(context, title, due)
        ScreenManager.invalidateFromUi()
        call.resolve()
    }

    @PluginMethod
    fun todoToggle(call: PluginCall) {
        val id = call.getString("id") ?: return call.reject("id가 없습니다")
        Todos.toggle(context, id)
        ScreenManager.invalidateFromUi()
        call.resolve()
    }

    @PluginMethod
    fun todoDelete(call: PluginCall) {
        val id = call.getString("id") ?: return call.reject("id가 없습니다")
        Todos.delete(context, id)
        ScreenManager.invalidateFromUi()
        call.resolve()
    }

    // ───────── 음성인식 실험 ─────────

    @PluginMethod
    fun sttProbe(call: PluginCall) {
        SttProbe.probe(context) { call.resolve(toJs(it)) }
    }

    @PluginMethod
    fun sttDownloadKorean(call: PluginCall) {
        SttProbe.downloadKorean(context)
        call.resolve()
    }

    @PluginMethod
    fun sttRecord(call: PluginCall) {
        SttProbe.record(call.getInt("seconds", 4) ?: 4)
        call.resolve()
    }

    @PluginMethod
    fun sttPlayback(call: PluginCall) {
        SttProbe.playback()
        call.resolve()
    }

    @PluginMethod
    fun sttDirect(call: PluginCall) {
        SttProbe.recognizeDirect(context)
        call.resolve()
    }

    @PluginMethod
    fun sttRecognize(call: PluginCall) {
        SttProbe.recognize(context, call.getString("engine", "ondevice") ?: "ondevice")
        call.resolve()
    }

    // ───────── 변환 ─────────

    private fun toJs(map: Map<String, Any?>): JSObject {
        val o = JSObject()
        for ((k, v) in map) {
            when (v) {
                null -> o.put(k, org.json.JSONObject.NULL)
                is Map<*, *> -> @Suppress("UNCHECKED_CAST") o.put(k, toJs(v as Map<String, Any?>))
                is Collection<*> -> o.put(k, JSArray().also { arr ->
                    v.forEach {
                        @Suppress("UNCHECKED_CAST")
                        when (it) {
                            is Map<*, *> -> arr.put(toJs(it as Map<String, Any?>))
                            is Number, is Boolean -> arr.put(it)
                            else -> arr.put(it?.toString())
                        }
                    }
                })
                is Boolean -> o.put(k, v)
                is Int -> o.put(k, v)
                is Long -> o.put(k, v)
                is Double -> o.put(k, v)
                is Float -> o.put(k, v.toDouble())
                else -> o.put(k, v.toString())
            }
        }
        return o
    }
}
