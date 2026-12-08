package com.cortana.nungil.hud

/** OpenAI Responses API 요청·응답 다루기(안드로이드 의존성 없음, 시험 가능) */
object OpenAi {
    fun quote(s: String) = buildString {
        append('"')
        for (ch in s) when (ch) {
            '"' -> append("\\\""); '\\' -> append("\\\\"); '\n' -> append("\\n"); '\r' -> {}; '\t' -> append("\\t")
            else -> if (ch < ' ') append("\\u%04x".format(ch.code)) else append(ch)
        }
        append('"')
    }

    fun requestBody(model: String, instructions: String, input: String, stream: Boolean = false) =
        "{\"model\":${quote(model)},\"instructions\":${quote(instructions)},\"input\":${quote(input)},\"store\":false" +
            (if (stream) ",\"stream\":true}" else "}")

    /** 응답에서 글자만: output_text 또는 output[].content[].text (type=output_text) */
    @Suppress("UNCHECKED_CAST")
    fun outputText(json: String): String {
        val root = Json.parse(json) as? Map<String, Any?> ?: return ""
        (root["output_text"] as? String)?.let { return it }
        val out = root["output"] as? List<Any?> ?: return ""
        return out.flatMap { (it as? Map<String, Any?>)?.get("content") as? List<Any?> ?: emptyList() }
            .mapNotNull { c -> (c as? Map<String, Any?>)?.takeIf { it["type"] == "output_text" }?.get("text") as? String }
            .joinToString("")
    }
}
