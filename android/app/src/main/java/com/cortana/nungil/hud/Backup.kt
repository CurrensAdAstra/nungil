package com.cortana.nungil.hud

/**
 * 설정 백업·복원 JSON 변환(안드로이드 의존성 없음, 단위 시험 가능).
 * 알 수 없는 항목은 무시하고, 숫자·선택지 범위가 벗어난 값은 안전한 범위로 맞춰 복원한다.
 */
object SettingsBackup {
    const val FORMAT_APP = "nungil"
    const val FORMAT_VERSION = 1

    private val VALID_STT = setOf("android", "android-online", "sherpa")
    private val VALID_ENGINE = setOf("auto", "local", "chatgpt")
    private val VALID_MIC = setOf("glasses", "phone")
    private val VALID_REC = setOf("audio", "both", "text")

    data class Snapshot(
        val addressEveryMin: Int? = null,
        val screenOffSec: Int? = null,
        val keepOnDriving: Boolean? = null,
        val wakeOnMessage: Boolean? = null,
        val followTmap: Boolean? = null,
        val heyEven: Boolean? = null,
        val heyEvenStock: Boolean? = null,
        val eventCalendar: Long? = null,
        val autoConnect: Boolean? = null,
        val connectOnBoot: Boolean? = null,
        val eventRemindMin: Int? = null,
        val batteryAlert: Boolean? = null,
        val hour24: Boolean? = null,
        val mutedApps: List<String>? = null,
        val quietStart: Int? = null,
        val quietEnd: Int? = null,
        val sttEngine: String? = null,
        val sherpaModel: String? = null,
        val sttFix: Boolean? = null,
        val micRecord: String? = null,
        val micTranslate: String? = null,
        val recMethod: String? = null,
        val recLang: String? = null,
        val transSrc: String? = null,
        val transDst: String? = null,
        val openAiModel: String? = null,
        val ignoreGlassesMediaKeys: Boolean? = null,
        val homeReturnSec: Int? = null,
        val prompterSec: Int? = null,
        val captureOff: Boolean? = null,
        val tmapKey: String? = null,
        val openAiKey: String? = null,
        val gestures: Map<String, String>? = null,
        val keymap: Map<Int, String>? = null,
        val tmapPlaces: List<Pair<String, Tmap.Poi>>? = null,
        /** 헤이 이븐이 말을 푸는 곳(auto/local/chatgpt), 폰 안 LLM 모델 ID */
        val assistEngine: String? = null,
        val llmModel: String? = null,
    )

    data class Parsed(val snapshot: Snapshot, val count: Int, val version: Int)

    private fun esc(s: String): String = buildString(s.length + 2) {
        append('"')
        for (ch in s) when (ch) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (ch.code < 0x20) append("\\u%04x".format(ch.code)) else append(ch)
        }
        append('"')
    }

    private fun jsonVal(v: Any?): String = when (v) {
        null -> "null"
        is Boolean, is Int, is Long, is Double -> v.toString()
        is String -> esc(v)
        is List<*> -> v.joinToString(", ", "[", "]") { jsonVal(it) }
        is Map<*, *> -> v.entries.joinToString(", ", "{", "}") { (k, x) -> "${esc(k.toString())}: ${jsonVal(x)}" }
        else -> esc(v.toString())
    }

    /** 설정 묶음을 사람이 읽을 수 있는 JSON 글로 만든다. API 키는 includeKeys=true일 때만 넣는다(기본은 뺀다) */
    fun encode(s: Snapshot, exportedAt: String = "", includeKeys: Boolean = false): String {
        val settings = LinkedHashMap<String, Any?>()
        s.addressEveryMin?.let { settings["addressEveryMin"] = it }
        s.screenOffSec?.let { settings["screenOffSec"] = it }
        s.keepOnDriving?.let { settings["keepOnDriving"] = it }
        s.wakeOnMessage?.let { settings["wakeOnMessage"] = it }
        s.followTmap?.let { settings["followTmap"] = it }
        s.heyEven?.let { settings["heyEven"] = it }
        s.heyEvenStock?.let { settings["heyEvenStock"] = it }
        s.eventCalendar?.let { settings["eventCalendar"] = it.toString() }
        s.autoConnect?.let { settings["autoConnect"] = it }
        s.connectOnBoot?.let { settings["connectOnBoot"] = it }
        s.eventRemindMin?.let { settings["eventRemindMin"] = it }
        s.batteryAlert?.let { settings["batteryAlert"] = it }
        s.hour24?.let { settings["hour24"] = it }
        s.mutedApps?.let { settings["mutedApps"] = it }
        s.quietStart?.let { settings["quietStart"] = it }
        s.quietEnd?.let { settings["quietEnd"] = it }
        s.sttEngine?.let { settings["sttEngine"] = it }
        s.sherpaModel?.let { settings["sherpaModel"] = it }
        s.sttFix?.let { settings["sttFix"] = it }
        s.micRecord?.let { settings["micRecord"] = it }
        s.micTranslate?.let { settings["micTranslate"] = it }
        s.recMethod?.let { settings["recMethod"] = it }
        s.recLang?.let { settings["recLang"] = it }
        s.transSrc?.let { settings["transSrc"] = it }
        s.transDst?.let { settings["transDst"] = it }
        s.openAiModel?.let { settings["openAiModel"] = it }
        s.ignoreGlassesMediaKeys?.let { settings["ignoreGlassesMediaKeys"] = it }
        s.homeReturnSec?.let { settings["homeReturnSec"] = it }
        s.prompterSec?.let { settings["prompterSec"] = it }
        s.captureOff?.let { settings["captureOff"] = it }
        s.assistEngine?.let { settings["assistEngine"] = it }
        s.llmModel?.let { settings["llmModel"] = it }
        if (includeKeys) {
            if (!s.tmapKey.isNullOrBlank()) settings["tmapKey"] = s.tmapKey
            if (!s.openAiKey.isNullOrBlank()) settings["openAiKey"] = s.openAiKey
        }

        val sb = StringBuilder()
        sb.append("{\n")
        sb.append("  \"app\": ").append(esc(FORMAT_APP)).append(",\n")
        sb.append("  \"version\": ").append(FORMAT_VERSION).append(",\n")
        if (exportedAt.isNotBlank()) sb.append("  \"exportedAt\": ").append(esc(exportedAt)).append(",\n")
        sb.append("  \"settings\": {\n")
        val entries = settings.entries.toList()
        entries.forEachIndexed { idx, (k, v) ->
            sb.append("    ").append(esc(k)).append(": ").append(jsonVal(v))
            if (idx < entries.lastIndex) sb.append(',')
            sb.append('\n')
        }
        sb.append("  }")
        if (s.gestures != null) {
            sb.append(",\n  \"gestures\": ").append(jsonVal(s.gestures))
        }
        if (s.keymap != null) {
            val km = LinkedHashMap<String, String>()
            s.keymap.toSortedMap().forEach { (k, v) -> km[k.toString()] = v }
            sb.append(",\n  \"keymap\": ").append(jsonVal(km))
        }
        if (s.tmapPlaces != null) {
            val arr = s.tmapPlaces.map { (label, p) ->
                linkedMapOf("label" to label, "name" to p.name, "address" to p.address, "lat" to p.lat, "lon" to p.lon)
            }
            sb.append(",\n  \"tmapPlaces\": ").append(jsonVal(arr))
        }
        sb.append("\n}\n")
        return sb.toString()
    }

    /** 백업 JSON을 읽어 검증·범위 보정된 Snapshot으로 바꾼다. 형식이 틀리면 IllegalArgumentException */
    @Suppress("UNCHECKED_CAST")
    fun decode(json: String): Parsed {
        val root = runCatching { Json.parse(json) as? Map<String, Any?> }.getOrNull()
            ?: throw IllegalArgumentException("올바른 JSON 형식이 아닙니다")
        val app = root["app"] as? String
        if (app != null && app != FORMAT_APP) throw IllegalArgumentException("눈길 설정 백업 파일이 아닙니다")
        val version = (root["version"] as? Number)?.toInt() ?: 1
        val m = (root["settings"] as? Map<String, Any?>) ?: emptyMap()

        var count = 0
        fun intOf(k: String, min: Int, max: Int): Int? = (m[k] as? Number)?.toInt()?.coerceIn(min, max)?.also { count++ }
        fun boolOf(k: String): Boolean? = (m[k] as? Boolean)?.also { count++ }
        fun strOf(k: String, allowed: Set<String>? = null): String? {
            val v = (m[k] as? String)?.trim() ?: return null
            if (allowed != null && v !in allowed) return null
            if (allowed == null && v.isEmpty()) return null
            count++
            return v
        }
        fun keyOf(k: String): String? {
            if (!m.containsKey(k)) return null
            val v = (m[k] as? String)?.trim() ?: return null
            count++
            return v
        }
        fun longOf(k: String): Long? {
            val v = when (val raw = m[k]) {
                is Number -> raw.toLong()
                is String -> raw.trim().toLongOrNull()
                else -> null
            } ?: return null
            count++
            return v
        }

        val muted = (m["mutedApps"] as? List<Any?>)?.mapNotNull { (it as? String)?.trim()?.takeIf { s -> s.isNotBlank() } }?.also { count++ }

        val gestures = (root["gestures"] as? Map<String, Any?>)?.let { gm ->
            val out = LinkedHashMap<String, String>()
            for ((k, v) in gm) if (v is String && v.isNotBlank()) out[k] = v.trim()
            if (out.isNotEmpty()) { count++; out } else null
        }

        val keymap = (root["keymap"] as? Map<String, Any?>)?.let { km ->
            val out = LinkedHashMap<Int, String>()
            for ((k, v) in km) {
                val code = k.toIntOrNull() ?: continue
                if (v is String && v.isNotBlank()) out[code] = v.trim()
            }
            count++
            out
        }

        val places = (root["tmapPlaces"] as? List<Any?>)?.let { list ->
            val out = ArrayList<Pair<String, Tmap.Poi>>()
            for (item in list) {
                val o = item as? Map<String, Any?> ?: continue
                val label = (o["label"] as? String)?.trim()?.takeIf { it.isNotBlank() } ?: continue
                val name = (o["name"] as? String)?.trim().orEmpty()
                val addr = (o["address"] as? String)?.trim().orEmpty()
                val lat = (o["lat"] as? Number)?.toDouble() ?: continue
                val lon = (o["lon"] as? Number)?.toDouble() ?: continue
                out += label to Tmap.Poi(name, addr, lat, lon)
            }
            count++
            out.take(TmapFollow.MAX_PLACES)
        }

        val sttEngine = (m["sttEngine"] as? String)?.trim()?.takeIf { it in VALID_STT || (it.startsWith("service:") && it.length > 8) }?.also { count++ }

        val snap = Snapshot(
            addressEveryMin = intOf("addressEveryMin", 1, 30),
            screenOffSec = intOf("screenOffSec", 0, 3600),
            keepOnDriving = boolOf("keepOnDriving"),
            wakeOnMessage = boolOf("wakeOnMessage"),
            followTmap = boolOf("followTmap"),
            heyEven = boolOf("heyEven"),
            heyEvenStock = boolOf("heyEvenStock"),
            eventCalendar = longOf("eventCalendar"),
            autoConnect = boolOf("autoConnect"),
            connectOnBoot = boolOf("connectOnBoot"),
            eventRemindMin = intOf("eventRemindMin", 0, 120),
            batteryAlert = boolOf("batteryAlert"),
            hour24 = boolOf("hour24"),
            mutedApps = muted,
            quietStart = intOf("quietStart", -1, 1439),
            quietEnd = intOf("quietEnd", -1, 1439),
            sttEngine = sttEngine,
            sherpaModel = strOf("sherpaModel"),
            sttFix = boolOf("sttFix"),
            micRecord = strOf("micRecord", VALID_MIC),
            micTranslate = strOf("micTranslate", VALID_MIC),
            recMethod = strOf("recMethod", VALID_REC),
            recLang = strOf("recLang"),
            transSrc = strOf("transSrc"),
            transDst = strOf("transDst"),
            openAiModel = strOf("openAiModel"),
            ignoreGlassesMediaKeys = boolOf("ignoreGlassesMediaKeys"),
            homeReturnSec = intOf("homeReturnSec", 0, 600),
            prompterSec = intOf("prompterSec", 1, 20),
            captureOff = boolOf("captureOff"),
            tmapKey = keyOf("tmapKey"),
            openAiKey = keyOf("openAiKey"),
            gestures = gestures,
            keymap = keymap,
            tmapPlaces = places,
            assistEngine = strOf("assistEngine", VALID_ENGINE),
            llmModel = strOf("llmModel"),
        )
        if (count == 0) throw IllegalArgumentException("복원할 설정 항목이 없습니다")
        return Parsed(snap, count, version)
    }
}
