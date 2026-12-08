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
    } }

    var tmapKey: String
        get() = prefs?.getString("tmapKey", "") ?: ""
        set(v) { prefs?.edit()?.putString("tmapKey", v.trim())?.apply() }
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
    /** 운전 모드에서는 항상 켜 둠 */
    var keepOnDriving: Boolean
        get() = (prefs?.getInt("keepOnDriving", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("keepOnDriving", if (v) 1 else 0)?.apply() }
    /** 새 메시지가 오면 화면 켜기 */
    var wakeOnMessage: Boolean
        get() = (prefs?.getInt("wakeOnMessage", 1) ?: 1) == 1
        set(v) { prefs?.edit()?.putInt("wakeOnMessage", if (v) 1 else 0)?.apply() }

    // ── 마이크 쓰임새(안경/폰) ──
    var micRecord: String
        get() = prefs?.getString("micRecord", "glasses") ?: "glasses"
        set(v) { prefs?.edit()?.putString("micRecord", v)?.apply() }
    var micTranslate: String
        get() = prefs?.getString("micTranslate", "glasses") ?: "glasses"
        set(v) { prefs?.edit()?.putString("micTranslate", v)?.apply() }
    /** 녹음 방식: audio(소리만) / both(소리+받아쓰기) / text(받아쓰기만) */
    var recMethod: String
        get() = prefs?.getString("recMethod", "both") ?: "both"
        set(v) { prefs?.edit()?.putString("recMethod", v)?.apply() }
    /** 받아쓰기 언어(음성인식 로캘) */
    var recLang: String
        get() = prefs?.getString("recLang", "ko-KR") ?: "ko-KR"
        set(v) { prefs?.edit()?.putString("recLang", v)?.apply() }

    /** 음성인식 엔진: android(기기 안) / android-online(구글 서버) / sherpa(폰 안 모델) */
    var sttEngine: String
        get() = prefs?.getString("sttEngine", "android") ?: "android"
        set(v) { prefs?.edit()?.putString("sttEngine", v)?.apply() }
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
    var captureOff: Boolean
        get() = (prefs?.getInt("captureOff", 0) ?: 0) == 1
        set(v) { prefs?.edit()?.putInt("captureOff", if (v) 1 else 0)?.apply() }

    fun toMap() = mapOf("tmapKeySet" to tmapKey.isNotBlank(), "tmapKeyTail" to tmapKey.takeLast(4), "mode" to mode, "addressEveryMin" to addressEveryMin,
        "screenOffSec" to screenOffSec, "prompterSec" to prompterSec, "homeReturnSec" to homeReturnSec, "ignoreGlassesMediaKeys" to ignoreGlassesMediaKeys, "captureOff" to captureOff, "hour24" to hour24, "mutedApps" to mutedApps.toList(), "apps" to MessageStore.appNames,
        "quietStart" to quietStart, "quietEnd" to quietEnd,
        "sttEngine" to sttEngine, "sttFix" to sttFix, "micRecord" to micRecord, "micTranslate" to micTranslate, "recMethod" to recMethod, "recLang" to recLang,
        "transSrc" to transSrc, "transDst" to transDst, "openAiKeySet" to openAiKey.isNotBlank(), "openAiKeyTail" to openAiKey.takeLast(4), "openAiModel" to openAiModel, "keepOnDriving" to keepOnDriving, "wakeOnMessage" to wakeOnMessage,
        "gestures" to com.cortana.nungil.InputBus.gestures.map { mapOf("gesture" to it.key, "command" to it.value.name) })
}

/**
 * 운전 모드 데이터: GPS 속도, N분마다 주소, TMAP 경로 안내.
 * 운전 모드에 들어가면 start(), 나가면 stop() (배터리 절약). 모든 상태는 메인 스레드에서 바뀐다.
 */
object DriveSource {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var ctx: Context
    private var lm: LocationManager? = null
    private val listeners = ArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }
    private fun changed() { listeners.forEach { it() }; Hub.emit("drive", state()) }

    var running = false; private set
    private var last: Location? = null
    private var speedKmh: Int? = null
    private var address: String? = null
    private var addressAt = 0L
    private var addressBusy = false

    var destination: Tmap.Poi? = null; private set
    private var route: Route? = null
    private var progress: Route.Progress? = null
    private var routeBusy = false
    private var offCount = 0
    private var lastReroute = 0L
    var error: String? = null; private set

    fun init(context: Context) { ctx = context.applicationContext; AppSettings.init(ctx) }

    @SuppressLint("MissingPermission")
    fun start() {
        if (running) return
        val m = ctx.getSystemService(LocationManager::class.java) ?: return
        lm = m
        try {
            m.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1000L, 0f, gps, Looper.getMainLooper())
            runCatching { m.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 10_000L, 0f, net, Looper.getMainLooper()) }
            running = true
            error = null
            Hub.log("운전 모드: 위치 받기 시작")
        } catch (e: SecurityException) {
            error = "위치 권한이 없어요. 폰 앱 > 안경 탭에서 위치 권한을 허용하세요."
        }
        changed()
    }

    fun stop() {
        if (!running) return
        lm?.removeUpdates(gps); lm?.removeUpdates(net)
        running = false; speedKmh = null
        Hub.log("운전 모드: 위치 받기 멈춤")
        changed()
    }

    private val gps = object : LocationListener {
        override fun onLocationChanged(l: Location) = onFix(l, true)
    }
    private val net = object : LocationListener {
        override fun onLocationChanged(l: Location) { if (last == null) onFix(l, false) }
    }

    private fun onFix(l: Location, fromGps: Boolean) {
        val prev = last
        last = l
        speedKmh = when {
            !fromGps -> speedKmh
            l.hasSpeed() -> (l.speed * 3.6f).toInt()
            prev != null && l.time > prev.time -> (prev.distanceTo(l) / ((l.time - prev.time) / 1000f) * 3.6f).toInt()
            else -> null
        }
        refreshAddress(false)
        route?.let { r ->
            val p = r.progress(l.latitude, l.longitude)
            progress = p
            offCount = if (p.offRouteM > 60 && l.accuracy < 40) offCount + 1 else 0
            if (offCount >= 3 && System.currentTimeMillis() - lastReroute > 20_000) reroute()
            if (p.remainM < 30) { Hub.log("목적지 도착"); }
        }
        changed()
    }

    fun refreshAddress(force: Boolean) {
        val l = last ?: return
        val t = System.currentTimeMillis()
        if (addressBusy || (!force && t - addressAt < AppSettings.addressEveryMin * 60_000L)) return
        addressBusy = true
        io.execute {
            val a = runCatching {
                @Suppress("DEPRECATION")
                Geocoder(ctx, Locale.KOREA).getFromLocation(l.latitude, l.longitude, 1)?.firstOrNull()?.let { ad ->
                    shortAddress(ad.getAddressLine(0) ?: "")
                }
            }.getOrNull()
            main.post {
                addressBusy = false
                addressAt = System.currentTimeMillis()
                if (a != null) address = a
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
        c.connectTimeout = 8000; c.readTimeout = 10000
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
        if (code !in 200..299) error("TMAP 응답 $code: ${text.take(160)}")
        return text
    }

    /** 장소 검색(폰 앱에서 호출). 현재 위치가 있으면 가까운 곳 우선 */
    fun search(query: String, cb: (List<Tmap.Poi>?, String?) -> Unit) {
        val here = last
        io.execute {
            val r = runCatching {
                var u = "https://apis.openapi.sk.com/tmap/pois?version=1&count=15&searchKeyword=" + URLEncoder.encode(query, "UTF-8")
                if (here != null) u += "&centerLat=${here.latitude}&centerLon=${here.longitude}&searchtypCd=A"
                Tmap.parsePois(http("GET", u))
            }
            main.post { cb(r.getOrNull(), r.exceptionOrNull()?.message) }
        }
    }

    fun navigate(poi: Tmap.Poi) {
        destination = poi
        route = null; progress = null; offCount = 0
        if (!running) start()
        requestRoute()
        changed()
    }

    fun cancel() {
        destination = null; route = null; progress = null
        changed()
    }

    private fun reroute() {
        lastReroute = System.currentTimeMillis(); offCount = 0
        Hub.log("경로 이탈 → 다시 찾기")
        requestRoute()
    }

    private fun requestRoute() {
        val dest = destination ?: return
        val here = last
        if (here == null) { error = "현재 위치를 기다리는 중"; main.postDelayed({ if (route == null && destination == dest) requestRoute() }, 3000); changed(); return }
        if (routeBusy) return
        routeBusy = true
        val body = """{"startX":"${here.longitude}","startY":"${here.latitude}","endX":"${dest.lon}","endY":"${dest.lat}",""" +
            """"reqCoordType":"WGS84GEO","resCoordType":"WGS84GEO","searchOption":"0","trafficInfo":"N"""" +
            (if (here.hasBearing()) ""","angle":"${here.bearing.toInt()}"""" else "") +
            (speedKmh?.let { ""","speed":"$it"""" } ?: "") + "}"
        io.execute {
            val r = runCatching { Tmap.parseRoute(http("POST", "https://apis.openapi.sk.com/tmap/routes?version=1", body)) }
            main.post {
                routeBusy = false
                if (destination != dest) return@post
                r.onSuccess { route = it; error = null; progress = last?.let { l -> it.progress(l.latitude, l.longitude) }; Hub.log("경로 받음 ${"%.1f".format(it.totalDistanceM / 1000.0)}km, ${it.totalTimeS / 60}분") }
                r.onFailure { error = it.message; Hub.log("경로 실패: ${it.message}") }
                changed()
            }
        }
    }

    // ───── TMAP 앱 길안내(알림에서 읽기) ─────
    val TMAP_PACKAGES = setOf("com.skt.tmap.ku", "com.skt.skaf.l001mtm091", "com.skt.tmap")
    var tmap: com.cortana.nungil.hud.TmapNotice.Info? = null; private set
    private var tmapKey: String? = null
    private var tmapAt = 0L
    private var tmapLogged = ""

    fun onTmapNotice(key: String, fields: List<String?>, ongoing: Boolean) = main.post {
        val info = com.cortana.nungil.hud.TmapNotice.parse(fields)
        if (info.lines.isEmpty()) return@post
        // 길안내가 아닌 알림(업데이트 안내 등)은 거른다: 계속 떠 있는 알림이거나 거리·도착 정보가 있어야
        if (!ongoing && info.eta == null && info.remainKm == null && info.nextDistM == null) return@post
        tmap = info; tmapKey = key; tmapAt = System.currentTimeMillis()
        val sig = info.lines.joinToString(" | ")
        if (sig != tmapLogged) { tmapLogged = sig; Hub.log("TMAP 알림: $sig") }
        Hub.emit("tmap", mapOf("lines" to info.lines, "eta" to info.eta, "remainKm" to info.remainKm, "next" to info.next, "nextDist" to info.nextDistM))
        if (!running) start()
        changed()
    }

    fun onTmapGone(key: String) = main.post {
        if (key != tmapKey) return@post
        tmap = null; tmapKey = null
        Hub.log("TMAP 길안내 알림이 사라짐")
        changed()
    }

    /** 눈길 자체 길안내가 없을 때 TMAP 정보로 채운다 */
    val tmapActive get() = destination == null && tmap != null && System.currentTimeMillis() - tmapAt < 10 * 60_000L

    // ───── 화면용 ─────
    fun snapshot(now: LocalDateTime): Pages.Drive {
        if (tmapActive) {
            val t = tmap!!
            val ageMin = if (addressAt == 0L) null else ((System.currentTimeMillis() - addressAt) / 60_000).toInt()
            return Pages.Drive(
                speedKmh = speedKmh,
                nextDistanceM = t.nextDistM,
                nextText = t.next ?: t.lines.firstOrNull(),
                nextKind = com.cortana.nungil.hud.TmapNotice.turnKind(t.next),
                etaText = t.eta ?: t.remainMin?.let { m -> val e = now.plusMinutes(m.toLong()); "%02d:%02d".format(e.hour, e.minute) },
                remainKm = t.remainKm,
                address = address,
                addressAgeMin = if (address != null) ageMin else null,
                destination = "TMAP 안내 중",
            )
        }
        val p = progress
        val dest = destination
        val ageMin = if (addressAt == 0L) null else ((System.currentTimeMillis() - addressAt) / 60_000).toInt()
        return Pages.Drive(
            speedKmh = speedKmh,
            nextDistanceM = p?.nextDistM?.toInt(),
            nextText = p?.next?.text ?: (if (dest != null) error else null),
            nextKind = p?.next?.let { Arrows.fromTmapTurnType(it.turnType) } ?: Arrows.Kind.NONE,
            etaText = p?.let { val eta = now.plusSeconds(it.remainS.toLong()); "%02d:%02d".format(eta.hour, eta.minute) },
            remainKm = p?.remainM?.div(1000.0),
            address = address ?: (if (!running) (error ?: "위치 꺼짐") else null),
            addressAgeMin = if (address != null) ageMin else null,
            destination = dest?.name,
            offRoute = p != null && offCount > 0,
        )
    }

    fun state(): Map<String, Any?> {
        val s = snapshot(LocalDateTime.now())
        return mapOf(
            "running" to running, "speed" to s.speedKmh, "tmap" to tmap?.lines, "address" to s.address, "destination" to s.destination,
            "next" to s.nextText, "nextDist" to s.nextDistanceM, "eta" to s.etaText, "remainKm" to s.remainKm, "error" to error,
        )
    }
}
