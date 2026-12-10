package com.cortana.nungil.data

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.Json
import com.cortana.nungil.hud.OpenAi
import com.cortana.nungil.hud.Oauth
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

/**
 * ChatGPT 구독으로 로그인(Sign in with ChatGPT, 오픈소스 앱용 "plan usage").
 * 문서: developers.openai.com/siwc/token-sharing-open-source
 *  - 처음: client_id=dynamic_agent_client 로 등록 → 돌아올 때 발급된 client_id(oaiapp_…)를 저장
 *  - 돌아오는 주소는 이 폰 안의 http://127.0.0.1:<port>/auth/callback (localhost 금지)
 *  - 범위: openid profile email offline_access resource.invoke chatgpt.tokens.use.direct, resource=https://api.openai.com/v1
 *  - 요청: POST https://api.openai.com/v1/responses, store=false, stream=true, temperature 등은 넣지 않음
 * 토큰은 이 폰 앱 저장소에만 둔다.
 */
object ChatGpt {
    private const val AUTH = "https://auth.openai.com/api/accounts/authorize"
    private const val TOKEN = "https://auth.openai.com/api/accounts/oauth/token"
    private const val OIDC = "https://auth.openai.com/.well-known/openid-configuration"
    private const val RESOURCE = "https://api.openai.com/v1"
    private const val SCOPE = "openid profile email offline_access resource.invoke chatgpt.tokens.use.direct"

    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor() // 토큰 갱신을 한 줄로 세운다
    private val net = Executors.newFixedThreadPool(2)
    private var prefs: SharedPreferences? = null
    private var pending: Loopback? = null

    fun init(c: Context) { if (prefs == null) prefs = c.applicationContext.getSharedPreferences("chatgpt", Context.MODE_PRIVATE) }
    private fun get(k: String) = prefs?.getString(k, "") ?: ""
    private fun put(vararg kv: Pair<String, String>) { prefs?.edit()?.apply { kv.forEach { putString(it.first, it.second) } }?.apply() }

    val DEFAULT_MODELS = listOf("gpt-5-mini", "gpt-5", "gpt-5-nano", "gpt-4.1-mini", "gpt-4.1", "gpt-4o-mini", "gpt-4o", "o4-mini")
    const val DEFAULT_MODEL = "gpt-5-mini"

    val signedIn get() = get("refresh").isNotBlank() || (get("access").isNotBlank() && expiresAt() > System.currentTimeMillis())
    val email get() = get("email")
    var model: String
        get() = get("model").ifBlank { AppSettings.openAiModel.ifBlank { DEFAULT_MODEL } }
        set(v) {
            val clean = v.trim()
            if (clean.isEmpty()) return
            put("model" to clean)
            AppSettings.openAiModel = clean
            Hub.log("ChatGPT 모델 설정: $clean")
            main.post { changed() }
        }
    private fun expiresAt() = get("exp").toLongOrNull() ?: 0L

    /** 이 폰을 가리키는 고정 이름(인증 수단 아님) */
    private fun hostId(): String = get("hostId").ifBlank { "urn:uuid:${UUID.randomUUID()}".also { put("hostId" to it) } }

    private fun changed() = Hub.emit("chatgpt", status())
    fun serverModels(): List<String> = get("models").split(',').map { it.trim() }.filter { it.isNotBlank() }.distinct()
    fun status(): Map<String, Any?> {
        val fetched = serverModels()
        val cur = model
        val list = ((if (fetched.isNotEmpty()) fetched else DEFAULT_MODELS) + listOf(cur)).filter { it.isNotBlank() }.distinct()
        return mapOf(
            "signedIn" to signedIn,
            "email" to email,
            "model" to cur,
            "models" to list,
            "modelsLoaded" to fetched.isNotEmpty(),
            "serverCount" to fetched.size,
        )
    }

    // ── 로그인 ──
    fun signIn(activity: Activity, cb: (String?) -> Unit) {
        pending?.cancel()
        val lb = try { Loopback("/auth/callback", 1455) } catch (e: Exception) { cb("로그인 대기 서버를 열지 못함: ${e.message}"); return }
        pending = lb
        val state = Oauth.randomToken(); val nonce = Oauth.randomToken(); val verifier = Oauth.randomToken(48)
        val savedClient = get("client")
        val params = arrayListOf(
            "response_type" to "code",
            "client_id" to savedClient.ifBlank { "dynamic_agent_client" },
            "redirect_uri" to lb.redirectUri,
            "scope" to SCOPE,
            "resource" to RESOURCE,
            "state" to state, "nonce" to nonce,
            "code_challenge" to Oauth.challenge(verifier), "code_challenge_method" to "S256",
            "ext_agent_host_id" to hostId(),
        )
        if (savedClient.isBlank()) params += "agent_name_hint" to "눈길 (Nungil)"
        if (email.isNotBlank()) params += "login_hint" to email
        lb.await(5 * 60_000L, Loopback.page("눈길에 연결됐어요", "이 창을 닫고 눈길 앱으로 돌아가세요.")) { q ->
            val err = when {
                q == null -> "로그인 시간이 지났어요"
                q["state"] != state -> "로그인 응답이 맞지 않아요(state)"
                q["error"] != null -> if (q["error"] == "access_denied") "로그인을 취소했어요" else "로그인 오류: ${q["error"]}"
                q["code"].isNullOrBlank() -> "로그인 코드가 없어요"
                else -> null
            }
            if (err != null) { main.post { cb(err) }; return@await }
            val issued = q!!["client_id"]
            val client = when {
                savedClient.isBlank() && issued.isNullOrBlank() -> { main.post { cb("앱 등록이 끝나지 않았어요(client_id 없음)") }; return@await }
                savedClient.isNotBlank() && !issued.isNullOrBlank() && issued != savedClient -> { main.post { cb("다른 앱 등록으로 돌아왔어요. 다시 시도하세요") }; return@await }
                else -> issued?.takeIf { it.isNotBlank() } ?: savedClient
            }
            io.execute {
                val r = runCatching { exchange(client, q["code"]!!, verifier, lb.redirectUri, nonce) }
                main.post { cb(r.exceptionOrNull()?.message); changed() }
            }
        }
        activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Oauth.url(AUTH, *params.toTypedArray()))))
    }

    private fun http(method: String, url: String, body: String? = null, contentType: String = "application/x-www-form-urlencoded", bearer: String? = null): Pair<Int, String> {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = method; c.connectTimeout = 10_000; c.readTimeout = 30_000
        c.setRequestProperty("Accept", "application/json")
        bearer?.let { c.setRequestProperty("Authorization", "Bearer $it") }
        if (body != null) { c.doOutput = true; c.setRequestProperty("Content-Type", contentType); c.outputStream.use { it.write(body.toByteArray()) } }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
        return code to text
    }

    @Suppress("UNCHECKED_CAST")
    private fun json(s: String) = Json.parse(s) as? Map<String, Any?> ?: emptyMap()

    private fun exchange(client: String, code: String, verifier: String, redirect: String, nonce: String) {
        val (st, body) = http("POST", TOKEN, Oauth.form(
            "grant_type" to "authorization_code", "client_id" to client, "code" to code,
            "code_verifier" to verifier, "redirect_uri" to redirect, "resource" to RESOURCE,
        ))
        if (st !in 200..299) error(if ("invalid_grant" in body) "로그인 코드가 만료됐어요. 다시 시도하세요" else "토큰 교환 실패 $st")
        val t = json(body)
        val scope = t["scope"] as? String ?: ""
        val idTok = t["id_token"] as? String ?: error("ID 토큰이 없어요")
        // ID 토큰 확인(서명·발급자·대상·만료·nonce)
        val oidc = json(http("GET", OIDC).second)
        val issuer = oidc["issuer"] as? String ?: "https://auth.openai.com"
        val jwks = http("GET", oidc["jwks_uri"] as? String ?: "https://auth.openai.com/.well-known/jwks.json").second
        val jwt = Oauth.decodeJwt(idTok)
        Oauth.checkIdToken(jwt, jwks, issuer, client, nonce, System.currentTimeMillis() / 1000)?.let { error(it) }
        if ("chatgpt.tokens.use.direct" !in scope.split(' ')) {
            put("client" to client)
            error("ChatGPT 요금제 사용을 허락받지 못했어요(Plus·Pro 계정만 가능)")
        }
        save(client, t)
        put("email" to (jwt.str("email") ?: ""), "sub" to (jwt.str("sub") ?: ""), "idToken" to idTok, "revoke" to (oidc["revocation_endpoint"] as? String ?: ""))
        runCatching { refreshModels() }
    }

    private fun save(client: String, t: Map<String, Any?>) {
        val exp = System.currentTimeMillis() + ((t["expires_in"] as? Number)?.toLong() ?: 3600L) * 1000
        put("client" to client, "access" to (t["access_token"] as? String ?: ""), "exp" to exp.toString(), "scope" to (t["scope"] as? String ?: get("scope")))
        (t["refresh_token"] as? String)?.let { put("refresh" to it) }
    }

    /** 유효한 접근 토큰(만료 2분 전이면 갱신). io 스레드에서만 */
    private fun accessToken(): String {
        if (get("access").isNotBlank() && expiresAt() - System.currentTimeMillis() > 120_000) return get("access")
        val rt = get("refresh").ifBlank { error("다시 로그인해야 해요") }
        val (st, body) = http("POST", TOKEN, Oauth.form("grant_type" to "refresh_token", "client_id" to get("client"), "refresh_token" to rt, "resource" to RESOURCE))
        if (st !in 200..299) {
            if (st in 400..499) { put("access" to "", "refresh" to ""); main.post { changed() } }
            error("로그인 갱신 실패($st). 다시 로그인하세요")
        }
        save(get("client"), json(body))
        return get("access")
    }

    fun refreshModels(): List<String> {
        val (st, body) = http("GET", "$RESOURCE/models", bearer = accessToken())
        if (st !in 200..299) {
            Hub.log("ChatGPT 모델 목록 실패($st): ${body.take(120)}")
            error("모델 목록 실패 $st")
        }
        val list = Oauth.listModels(body)
        put("models" to list.joinToString(","))
        // 아직 사용자가 고른 모델이 없을 때만 빠른 기본 모델을 고른다(직접 고른 모델은 유지)
        if (get("model").isBlank() && list.isNotEmpty()) {
            Oauth.pickFast(list)?.let { put("model" to it); AppSettings.openAiModel = it }
        }
        Hub.log("ChatGPT 모델 목록 ${list.size}개 불러옴 (현재: $model)")
        main.post { changed() }
        return list
    }

    /** io 스레드에서 안전하게 모델 목록을 새로고침하고 메인 스레드로 결과를 알린다 */
    fun refreshModelsAsync(cb: (String?) -> Unit) {
        if (!signedIn) { main.post { cb("ChatGPT에 로그인하지 않았어요") }; return }
        io.execute {
            val r = runCatching { refreshModels() }
            main.post { cb(r.exceptionOrNull()?.message) }
        }
    }

    /** 한 번 묻기(스트림으로 받아 끝까지 모은다). 콜백은 메인 스레드 */
    fun ask(instructions: String, input: String, cb: (String?, String?) -> Unit) {
        if (!signedIn) { cb(null, "ChatGPT에 로그인하지 않았어요"); return }
        io.execute {
            val r = runCatching {
                val tok = accessToken()
                if (get("model").isBlank()) runCatching { refreshModels() }
                val m = model.ifBlank { DEFAULT_MODEL }
                tok to m
            }
            val (tok, m) = r.getOrElse { e -> main.post { cb(null, e.message) }; return@execute }
            net.execute {
                val res = runCatching {
                    val c = URL("$RESOURCE/responses").openConnection() as HttpURLConnection
                    c.requestMethod = "POST"; c.connectTimeout = 10_000; c.readTimeout = 60_000; c.doOutput = true
                    c.setRequestProperty("Authorization", "Bearer $tok")
                    c.setRequestProperty("Content-Type", "application/json")
                    c.setRequestProperty("Accept", "text/event-stream")
                    c.outputStream.use { it.write(OpenAi.requestBody(m, instructions, input, stream = true).toByteArray()) }
                    val code = c.responseCode
                    if (code !in 200..299) {
                        val t = c.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                        error(when (code) { 401 -> "로그인이 풀렸어요"; 429 -> "ChatGPT 사용 한도에 걸렸어요"; else -> "ChatGPT 응답 $code ($m) ${t.take(100)}" })
                    }
                    val sse = Oauth.Sse()
                    c.inputStream.bufferedReader().useLines { lines ->
                        Oauth.collect(lines.mapNotNull { sse.line(it) })
                    }
                }
                main.post {
                    res.onSuccess { (text, err) -> cb(text, err) }
                    res.onFailure { cb(null, it.message) }
                }
            }
        }
    }

    fun signOut(cb: (String?) -> Unit) {
        io.execute {
            val rt = get("refresh"); val ep = get("revoke").ifBlank { runCatching { json(http("GET", OIDC).second)["revocation_endpoint"] as? String }.getOrNull() ?: "" }
            var warn: String? = null
            if (rt.isNotBlank() && ep.isNotBlank()) {
                val ok = runCatching { http("POST", ep, Oauth.form("token" to rt, "token_type_hint" to "refresh_token", "client_id" to get("client"))).first in 200..299 }.getOrDefault(false)
                if (!ok) warn = "연결 끊기를 확인하지 못했어요. ChatGPT 설정 > 연결된 앱에서 직접 끊을 수 있어요"
            }
            put("access" to "", "refresh" to "", "exp" to "0", "idToken" to "")
            main.post { cb(warn); changed() }
        }
    }
}
