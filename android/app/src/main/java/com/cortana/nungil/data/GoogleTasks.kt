package com.cortana.nungil.data

import android.app.Activity
import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.GTasks
import com.cortana.nungil.hud.Todo
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.time.LocalDate
import java.util.concurrent.Executors

/**
 * Google 할 일(Google Tasks) 연동. 폰에 로그인된 구글 계정으로 권한을 받아 Tasks API를 쓴다.
 * 구글 할 일 앱은 다른 앱이 읽을 수 있는 폰 안 저장소가 없어서 이 길밖에 없다.
 * 필요한 것: Google Cloud에 이 앱(패키지 + 서명 SHA-1)의 Android OAuth 클라이언트, Tasks API 켜기.
 * 연결되면 눈길의 할 일(안경 대시보드·폰 할 일 탭)이 이 목록을 그대로 쓴다.
 */
object GoogleTasks {
    private const val SCOPE = "https://www.googleapis.com/auth/tasks"
    private const val API = "https://tasks.googleapis.com/tasks/v1"
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private lateinit var ctx: Context
    private var prefs: SharedPreferences? = null
    private val listeners = ArrayList<() -> Unit>()
    fun onChange(l: () -> Unit) { listeners += l }
    private fun changed() { listeners.forEach { it() }; Hub.emit("gtasks", status()) }

    fun init(c: Context) {
        if (prefs != null) return
        ctx = c.applicationContext
        prefs = ctx.getSharedPreferences("gtasks", Context.MODE_PRIVATE)
        cache = runCatching { GTasks.parseTasks(prefs?.getString("cache", "") ?: "") }.getOrDefault(emptyList())
        main.postDelayed(poll, 5_000)
    }

    val connected get() = prefs?.getBoolean("connected", false) == true
    var listId: String
        get() = prefs?.getString("list", "") ?: ""
        private set(v) { prefs?.edit()?.putString("list", v)?.apply() }
    private var lists: List<GTasks.TaskList> = emptyList()
    @Volatile var cache: List<Todo> = emptyList(); private set
    var lastSync = 0L; private set
    var error: String? = null; private set

    fun status(): Map<String, Any?> = mapOf(
        "connected" to connected, "listId" to listId, "lists" to lists.map { mapOf("id" to it.id, "title" to it.title) },
        "count" to cache.count { !it.done }, "lastSync" to (if (lastSync > 0) lastSync else null), "error" to error,
    )

    private fun request() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE))).build()

    /**
     * 권한 받기. 이미 허락했으면 화면 없이 바로 토큰이 온다.
     * 처음이면 resolve(결과)로 구글 동의 화면을 띄워야 한다(플러그인이 처리).
     */
    fun authorize(activity: Activity?, resolve: ((AuthorizationResult) -> Unit)?, cb: (String?, String?) -> Unit) {
        val client = if (activity != null) Identity.getAuthorizationClient(activity) else Identity.getAuthorizationClient(ctx)
        client.authorize(request())
            .addOnSuccessListener { r ->
                when {
                    !r.hasResolution() -> cb(r.accessToken, null)
                    resolve != null -> resolve(r)
                    else -> cb(null, "구글 할 일 연결이 풀렸어요. 폰 앱에서 다시 연결하세요")
                }
            }
            .addOnFailureListener { e -> cb(null, "구글 권한 요청 실패: ${e.message}") }
    }

    /** 동의 화면에서 돌아온 결과 */
    fun onAuthorized(token: String?, err: String?) {
        if (token == null) { error = err ?: "연결 안 됨"; changed(); return }
        prefs?.edit()?.putBoolean("connected", true)?.apply()
        error = null
        sync(token)
    }

    fun disconnect() {
        prefs?.edit()?.putBoolean("connected", false)?.putString("cache", "")?.apply()
        cache = emptyList(); lists = emptyList(); changed()
    }

    fun chooseList(id: String) { listId = id; syncNow() }

    // ── API ──
    private fun http(method: String, url: String, token: String, body: String? = null): String {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = if (method == "PATCH") "POST" else method
        if (method == "PATCH") c.setRequestProperty("X-HTTP-Method-Override", "PATCH")
        c.connectTimeout = 10_000; c.readTimeout = 20_000
        c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", "application/json; charset=utf-8"); c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        if (code == 401) error("구글 로그인이 만료됨")
        if (code == 403 && "accessNotConfigured" in text) error("Google Cloud에서 Tasks API를 켜야 해요")
        if (code !in 200..299) error("구글 할 일 응답 $code")
        return text
    }

    private fun withToken(work: (String) -> Unit) {
        if (!connected) return
        authorize(null, null) { tok, err ->
            if (tok == null) { error = err; changed(); return@authorize }
            io.execute {
                val r = runCatching { work(tok) }
                main.post { error = r.exceptionOrNull()?.message; changed() }
            }
        }
    }

    fun syncNow() = withToken { pull(it) }
    private fun sync(token: String) = io.execute { val r = runCatching { pull(token) }; main.post { error = r.exceptionOrNull()?.message; changed() } }

    private fun pull(token: String) {
        val ls = GTasks.parseLists(http("GET", "$API/users/@me/lists?maxResults=100", token))
        lists = ls
        val id = listId.takeIf { cur -> ls.any { it.id == cur } } ?: ls.firstOrNull()?.id ?: error("구글 할 일 목록이 없어요")
        if (id != listId) listId = id
        val all = ArrayList<Todo>()
        var page: String? = null
        var raw = ""
        do {
            val url = "$API/lists/${enc(id)}/tasks?showCompleted=true&showHidden=false&maxResults=100" + (page?.let { "&pageToken=${enc(it)}" } ?: "")
            raw = http("GET", url, token)
            all += GTasks.parseTasks(raw)
            page = GTasks.nextPage(raw)
        } while (page != null && all.size < 500)
        cache = all
        lastSync = System.currentTimeMillis()
        // 오프라인용 보관(첫 쪽만이 아니라 전부)
        prefs?.edit()?.putString("cache", "{\"items\":[" + all.joinToString(",") {
            "{\"id\":${com.cortana.nungil.hud.OpenAi.quote(it.id)},\"title\":${com.cortana.nungil.hud.OpenAi.quote(it.title)},\"status\":\"${if (it.done) "completed" else "needsAction"}\"" +
                (it.due?.let { d -> ",\"due\":\"${d}T00:00:00.000Z\"" } ?: "") + "}"
        } + "]}")?.apply()
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    fun add(title: String, due: LocalDate?) = withToken { t -> http("POST", "$API/lists/${enc(listId)}/tasks", t, GTasks.newTaskBody(title, due)); pull(t) }
    fun toggle(id: String) {
        val cur = cache.firstOrNull { it.id == id } ?: return
        cache = cache.map { if (it.id == id) it.copy(done = !it.done) else it }; changed() // 먼저 화면에
        withToken { t -> http("PATCH", "$API/lists/${enc(listId)}/tasks/${enc(id)}", t, GTasks.statusBody(!cur.done)); pull(t) }
    }
    fun delete(id: String) {
        cache = cache.filter { it.id != id }; changed()
        withToken { t -> http("DELETE", "$API/lists/${enc(listId)}/tasks/${enc(id)}", t); pull(t) }
    }

    /** 5분마다 새로 받기(연결돼 있을 때만) */
    private val poll = object : Runnable {
        override fun run() { if (connected) syncNow(); main.postDelayed(this, 5 * 60_000L) }
    }
}

/** 눈길이 쓰는 할 일: 구글 할 일에 연결돼 있으면 그것, 아니면 폰 안 목록 */
object Todos {
    fun list(ctx: Context): List<Todo> = if (GoogleTasks.connected) GoogleTasks.cache else TodoStore.list(ctx)
    fun add(ctx: Context, title: String, due: LocalDate?) { if (GoogleTasks.connected) GoogleTasks.add(title, due) else TodoStore.add(ctx, title, due) }
    fun toggle(ctx: Context, id: String) { if (GoogleTasks.connected) GoogleTasks.toggle(id) else TodoStore.toggle(ctx, id) }
    fun delete(ctx: Context, id: String) { if (GoogleTasks.connected) GoogleTasks.delete(id) else TodoStore.delete(ctx, id) }
}
