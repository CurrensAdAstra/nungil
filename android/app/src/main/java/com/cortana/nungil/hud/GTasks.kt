package com.cortana.nungil.hud

import java.time.LocalDate

/** Google Tasks API 응답 해석(안드로이드 의존성 없음, 시험 가능) */
object GTasks {
    data class TaskList(val id: String, val title: String)

    @Suppress("UNCHECKED_CAST")
    private fun items(json: String): List<Map<String, Any?>> =
        ((Json.parse(json) as? Map<String, Any?>)?.get("items") as? List<Any?>)?.mapNotNull { it as? Map<String, Any?> } ?: emptyList()

    fun parseLists(json: String): List<TaskList> = items(json).mapNotNull { m ->
        TaskList(m["id"] as? String ?: return@mapNotNull null, (m["title"] as? String).orEmpty())
    }

    /** 마감(due)은 날짜만 의미가 있다(RFC3339의 앞 10글자) */
    fun parseTasks(json: String): List<Todo> = items(json).mapNotNull { m ->
        if (m["deleted"] == true || m["hidden"] == true) return@mapNotNull null
        val title = (m["title"] as? String)?.trim().orEmpty()
        if (title.isEmpty()) return@mapNotNull null
        Todo(
            id = m["id"] as? String ?: return@mapNotNull null,
            title = title,
            done = m["status"] == "completed",
            due = (m["due"] as? String)?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
        )
    }

    fun nextPage(json: String): String? {
        @Suppress("UNCHECKED_CAST")
        return (Json.parse(json) as? Map<String, Any?>)?.get("nextPageToken") as? String
    }

    fun newTaskBody(title: String, due: LocalDate?): String =
        "{\"title\":${OpenAi.quote(title)}" + (due?.let { ",\"due\":\"${it}T00:00:00.000Z\"" } ?: "") + "}"

    fun statusBody(done: Boolean): String =
        if (done) "{\"status\":\"completed\"}" else "{\"status\":\"needsAction\",\"completed\":null}"
}
