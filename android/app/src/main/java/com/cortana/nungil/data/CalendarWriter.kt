package com.cortana.nungil.data

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract.Calendars
import android.provider.CalendarContract.Events
import com.cortana.nungil.Hub
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset

/**
 * 폰 캘린더에 일정 넣기("헤이 이븐"으로 말한 일정). 폰 캘린더에 넣으면 구글 캘린더 같은 계정 동기화는 폰이 알아서 한다.
 * READ_CALENDAR(캘린더 고르기)와 WRITE_CALENDAR 권한이 있어야 한다.
 */
object CalendarWriter {
    data class Cal(val id: Long, val name: String, val account: String, val primary: Boolean, val google: Boolean)

    sealed class Result {
        /** calendar = 일정을 넣은 캘린더 이름 */
        data class Ok(val calendar: String) : Result()
        data class Fail(val why: String) : Result()
    }

    fun allowed(ctx: Context) =
        ctx.checkSelfPermission(Manifest.permission.WRITE_CALENDAR) == PackageManager.PERMISSION_GRANTED &&
            ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** 일정을 넣을 수 있는 캘린더들. 알아서 고를 때 쓸 것이 맨 앞: 구글 계정의 기본 캘린더 → 다른 계정의 기본 캘린더 → 그 밖 */
    fun calendars(ctx: Context): List<Cal> {
        if (ctx.checkSelfPermission(Manifest.permission.READ_CALENDAR) != PackageManager.PERMISSION_GRANTED) return emptyList()
        val proj = arrayOf(Calendars._ID, Calendars.CALENDAR_DISPLAY_NAME, Calendars.ACCOUNT_NAME, Calendars.ACCOUNT_TYPE, Calendars.OWNER_ACCOUNT, Calendars.IS_PRIMARY)
        val out = ArrayList<Cal>()
        runCatching {
            ctx.contentResolver.query(Calendars.CONTENT_URI, proj, "${Calendars.CALENDAR_ACCESS_LEVEL} >= ?", arrayOf(Calendars.CAL_ACCESS_CONTRIBUTOR.toString()), null)?.use { cur ->
                while (cur.moveToNext()) {
                    val account = cur.getString(2) ?: ""
                    // 기본 캘린더 표시(isPrimary)를 채우지 않는 계정이 있어서, 주인 계정 = 계정 이름인 것도 기본으로 본다
                    val primary = cur.getInt(5) == 1 || (cur.getString(4) ?: "").let { it.isNotBlank() && it == account }
                    out += Cal(cur.getLong(0), cur.getString(1) ?: "(이름 없음)", account, primary, cur.getString(3) == "com.google")
                }
            }
        }.onFailure { Hub.log("캘린더 목록을 읽지 못했습니다: ${it.message}") }
        return out.sortedWith(compareByDescending<Cal> { it.primary && it.google }.thenByDescending { it.primary }.thenByDescending { it.google }.thenBy { it.id })
    }

    /** end가 없으면 한 시간짜리. 종일 일정은 start(와 end)의 날짜만 쓴다(end = 마지막 날) */
    fun add(ctx: Context, title: String, start: LocalDateTime, end: LocalDateTime?, allDay: Boolean, place: String): Result {
        if (!allowed(ctx)) return Result.Fail("캘린더에 쓸 권한이 없어요.\n폰 앱 설정의 \"허용이 필요한 권한\"에서 캘린더 쓰기를 허용해 주세요.")
        val all = calendars(ctx)
        val cal = all.firstOrNull { it.id == AppSettings.eventCalendar } ?: all.firstOrNull() ?: return Result.Fail("일정을 넣을 수 있는 캘린더가 폰에 없어요.")
        val v = ContentValues()
        v.put(Events.CALENDAR_ID, cal.id)
        v.put(Events.TITLE, title)
        if (allDay) {
            // 종일 일정은 UTC 자정부터 (마지막 날 다음 날) UTC 자정까지로 적는다
            val first = start.toLocalDate()
            val last = end?.toLocalDate()?.takeIf { it.isAfter(first) } ?: first
            v.put(Events.DTSTART, first.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            v.put(Events.DTEND, last.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
            v.put(Events.ALL_DAY, 1)
            v.put(Events.EVENT_TIMEZONE, "UTC")
        } else {
            val zone = ZoneId.systemDefault()
            v.put(Events.DTSTART, start.atZone(zone).toInstant().toEpochMilli())
            v.put(Events.DTEND, (end?.takeIf { it.isAfter(start) } ?: start.plusHours(1)).atZone(zone).toInstant().toEpochMilli())
            v.put(Events.EVENT_TIMEZONE, zone.id)
        }
        if (place.isNotBlank()) v.put(Events.EVENT_LOCATION, place)
        val uri = runCatching { ctx.contentResolver.insert(Events.CONTENT_URI, v) }.getOrElse { return Result.Fail("일정을 저장하지 못했어요: ${it.message}") }
        if (uri == null) return Result.Fail("일정을 저장하지 못했어요.")
        Hub.log("일정을 \"${cal.name}\" 캘린더에 넣었습니다")
        return Result.Ok(cal.name)
    }
}
