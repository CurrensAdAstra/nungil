package com.cortana.nungil.hud

import java.math.BigInteger
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.RSAPublicKeySpec
import java.util.Base64

/** OAuth(PKCE)·JWT·SSE 도우미(안드로이드 의존성 없음, 시험 가능) */
object Oauth {
    private val rnd = SecureRandom()
    private val b64url = Base64.getUrlEncoder().withoutPadding()

    fun randomToken(bytes: Int = 32): String = ByteArray(bytes).also { rnd.nextBytes(it) }.let { b64url.encodeToString(it) }

    /** PKCE S256: base64url(SHA-256(verifier)), 채움 없음 */
    fun challenge(verifier: String): String = b64url.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))

    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    fun form(vararg kv: Pair<String, String>): String = kv.joinToString("&") { "${enc(it.first)}=${enc(it.second)}" }
    fun url(base: String, vararg kv: Pair<String, String>): String = base + "?" + form(*kv)

    /** "GET /auth/callback?code=..&state=.. HTTP/1.1" 또는 쿼리 문자열 → 맵 */
    fun query(s: String): Map<String, String> {
        val q = s.substringAfter('?', "").substringBefore(' ').substringBefore('#')
        if (q.isEmpty()) return emptyMap()
        return q.split('&').filter { it.isNotEmpty() }.associate {
            val k = it.substringBefore('='); val v = it.substringAfter('=', "")
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }
    }

    // ── JWT ──
    class Jwt(val header: Map<String, Any?>, val claims: Map<String, Any?>, val signingInput: ByteArray, val signature: ByteArray) {
        val kid get() = header["kid"] as? String
        val alg get() = header["alg"] as? String
        fun str(k: String) = claims[k] as? String
        fun num(k: String) = (claims[k] as? Number)?.toLong()
        fun audience(): List<String> = when (val a = claims["aud"]) { is String -> listOf(a); is List<*> -> a.filterIsInstance<String>(); else -> emptyList() }
    }

    @Suppress("UNCHECKED_CAST")
    fun decodeJwt(token: String): Jwt {
        val p = token.split('.')
        require(p.size == 3) { "JWT 모양이 아님" }
        val d = Base64.getUrlDecoder()
        val h = Json.parse(String(d.decode(p[0]), Charsets.UTF_8)) as Map<String, Any?>
        val c = Json.parse(String(d.decode(p[1]), Charsets.UTF_8)) as Map<String, Any?>
        return Jwt(h, c, "${p[0]}.${p[1]}".toByteArray(Charsets.US_ASCII), d.decode(p[2]))
    }

    /** JWKS(JSON) 안의 RSA 공개키로 RS256 서명 확인 */
    @Suppress("UNCHECKED_CAST")
    fun verifyRs256(jwt: Jwt, jwksJson: String): Boolean {
        if (jwt.alg != "RS256") return false
        val keys = (Json.parse(jwksJson) as? Map<String, Any?>)?.get("keys") as? List<Any?> ?: return false
        val k = keys.mapNotNull { it as? Map<String, Any?> }.firstOrNull { (jwt.kid == null || it["kid"] == jwt.kid) && it["kty"] == "RSA" } ?: return false
        val d = Base64.getUrlDecoder()
        val n = BigInteger(1, d.decode(k["n"] as String)); val e = BigInteger(1, d.decode(k["e"] as String))
        val pub = KeyFactory.getInstance("RSA").generatePublic(RSAPublicKeySpec(n, e))
        return Signature.getInstance("SHA256withRSA").run { initVerify(pub); update(jwt.signingInput); verify(jwt.signature) }
    }

    /** ID 토큰 점검: 서명, 발급자, 대상, 만료, nonce. 문제가 있으면 이유를, 없으면 null */
    fun checkIdToken(jwt: Jwt, jwks: String, issuer: String, clientId: String, nonce: String, nowSec: Long): String? = when {
        !verifyRs256(jwt, jwks) -> "ID 토큰 서명이 맞지 않음"
        jwt.str("iss") != issuer -> "ID 토큰 발급자가 다름(${jwt.str("iss")})"
        clientId !in jwt.audience() -> "ID 토큰 대상이 이 앱이 아님"
        (jwt.num("exp") ?: 0) < nowSec - 60 -> "ID 토큰이 만료됨"
        jwt.str("nonce") != nonce -> "ID 토큰 nonce가 다름"
        else -> null
    }

    // ── Server-Sent Events(Responses API stream) ──
    /** 줄을 하나씩 넣으면 사건(type, data JSON 맵)을 돌려준다 */
    class Sse {
        private val data = StringBuilder()
        @Suppress("UNCHECKED_CAST")
        fun line(l: String): Map<String, Any?>? {
            if (l.isEmpty()) {
                if (data.isEmpty()) return null
                val s = data.toString(); data.clear()
                if (s == "[DONE]") return mapOf("type" to "done")
                return runCatching { Json.parse(s) as? Map<String, Any?> }.getOrNull()
            }
            if (l.startsWith("data:")) { if (data.isNotEmpty()) data.append('\n'); data.append(l.removePrefix("data:").trimStart()) }
            return null
        }
    }

    /** 스트림 사건들로 글자 모으기: 끝났으면 (글자, null), 실패면 (null, 이유) */
    @Suppress("UNCHECKED_CAST")
    fun collect(events: Sequence<Map<String, Any?>>): Pair<String?, String?> {
        val out = StringBuilder()
        for (e in events) when (e["type"]) {
            "response.output_text.delta" -> out.append(e["delta"] as? String ?: "")
            "response.completed" -> return out.toString() to null
            "response.failed" -> {
                val err = ((e["response"] as? Map<String, Any?>)?.get("error") as? Map<String, Any?>)
                return null to (err?.get("code") as? String ?: err?.get("message") as? String ?: "응답 실패")
            }
            "response.incomplete" -> return null to "응답이 중간에 끊김"
            "error" -> return null to ((e["message"] as? String) ?: (e["code"] as? String) ?: "오류")
        }
        return null to "스트림이 끝나지 않고 끊김"
    }

    /** /v1/models 응답에서 고를 수 있는 모델(visibility == "hide" 제외). data[] 또는 models[], id 또는 slug 지원 */
    @Suppress("UNCHECKED_CAST")
    fun listModels(json: String): List<String> {
        val root = Json.parse(json) as? Map<String, Any?> ?: return emptyList()
        val data = (root["data"] as? List<Any?>) ?: (root["models"] as? List<Any?>) ?: return emptyList()
        return data.mapNotNull { it as? Map<String, Any?> }
            .filter { (it["visibility"] as? String ?: "list") != "hide" }
            .mapNotNull { (it["id"] as? String ?: it["slug"] as? String)?.trim()?.takeIf { s -> s.isNotBlank() } }
            .distinct()
    }

    /** 번역처럼 짧고 빠른 일에 알맞은 모델을 고른다(mini 우선) */
    fun pickFast(models: List<String>): String? =
        models.firstOrNull { "mini" in it } ?: models.firstOrNull { "nano" in it } ?: models.firstOrNull()
}
