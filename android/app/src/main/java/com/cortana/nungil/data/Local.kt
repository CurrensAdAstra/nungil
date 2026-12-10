package com.cortana.nungil.data

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import com.cortana.nungil.hud.CalEvent
import com.cortana.nungil.hud.Todo
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/** 할 일: 폰 화면(TS)에서 편집, 안경 대시보드에서 표시. SharedPreferences에 JSON으로 저장. */
object TodoStore {
    private const val PREF = "nungil"
    private const val KEY = "todos"

    fun list(ctx: Context): List<Todo> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "[]") ?: "[]"
        val arr = runCatching { JSONArray(raw) }.getOrElse { JSONArray() }
        return (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            Todo(
                id = o.get("id").toString(),
                title = o.getString("title"),
                done = o.optBoolean("done"),
                due = o.optString("due").takeIf { it.isNotBlank() }?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
            )
        }
    }

    private fun save(ctx: Context, todos: List<Todo>) {
        val arr = JSONArray()
        todos.forEach { t ->
            arr.put(JSONObject().put("id", t.id).put("title", t.title).put("done", t.done).put("due", t.due?.toString() ?: ""))
        }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun add(ctx: Context, title: String, due: LocalDate?): Todo {
        val t = Todo(System.currentTimeMillis().toString(), title.trim(), false, due)
        save(ctx, list(ctx) + t)
        return t
    }

    fun toggle(ctx: Context, id: String) = save(ctx, list(ctx).map { if (it.id == id) it.copy(done = !it.done) else it })
    fun delete(ctx: Context, id: String) = save(ctx, list(ctx).filter { it.id != id })
}

/** 오늘 일정: 폰의 캘린더(구글 캘린더 동기화분 포함)에서 읽는다. READ_CALENDAR 권한 필요. */
object CalendarSource {
    fun today(ctx: Context): List<CalEvent> = day(ctx, LocalDate.now(ZoneId.systemDefault()))

    /** 캘린더를 읽을 권한이 있는지 */
    fun canRead(ctx: Context) = ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** 그날 하루의 일정(내일 일정 보기, 미리 알림) */
    fun day(ctx: Context, day: LocalDate): List<CalEvent> {
        if (!canRead(ctx)) return emptyList()
        val zone = ZoneId.systemDefault()
        val begin = day.atStartOfDay(zone).toInstant().toEpochMilli()
        val end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val proj = arrayOf(CalendarContract.Instances.TITLE, CalendarContract.Instances.BEGIN, CalendarContract.Instances.ALL_DAY, CalendarContract.Instances.END)
        val out = ArrayList<CalEvent>()
        runCatching {
            CalendarContract.Instances.query(ctx.contentResolver, proj, begin, end)?.use { c ->
                while (c.moveToNext()) {
                    val title = c.getString(0) ?: "(제목 없음)"
                    val allDay = c.getInt(2) == 1
                    // 종일 일정의 BEGIN은 UTC 자정 기준
                    val start = if (allDay) LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(1)), ZoneOffset.UTC)
                    else LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(1)), zone)
                    if (allDay && start.toLocalDate() != day) continue
                    val end = if (allDay) null else LocalDateTime.ofInstant(Instant.ofEpochMilli(c.getLong(3)), zone)
                    out += CalEvent(title, if (allDay) day.atStartOfDay() else start, allDay, end)
                }
            }
        }
        return out
    }
}
