package com.cortana.nungil

import android.content.Context
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * 앱 로그를 폰에 쌓아 둔다: 폰 화면이 꺼져 있던 동안의 일("헤이 이븐", 길안내)과 앱이 죽은 까닭을 나중에 볼 수 있게.
 *  - 메모리에 최근 MAX_LINES줄(폰 앱 화면이 다시 열릴 때 보여 줌)
 *  - 파일 logs/nungil.log 에 이어 쓰기. MAX_BYTES를 넘으면 nungil.1.log 로 넘기고 새로 시작(두 파일까지)
 *  - 잡지 못한 예외로 앱이 죽으면 그 까닭(스택)을 파일에 남기고 원래 처리로 넘긴다
 * 내보내기(export)는 두 파일을 이어 붙인 글을 돌려준다. 로그에는 받아쓴 말·목적지 같은 내용이 들어 있으니 보낼 곳은 사용자가 고른다.
 */
object LogStore {
    private const val MAX_LINES = 2000
    const val MAX_BYTES = 600_000L
    private val STAMP = DateTimeFormatter.ofPattern("MM-dd HH:mm:ss.SSS")

    private val recent = ArrayDeque<Pair<Long, String>>()
    private var dir: File? = null
    private var handlerSet = false

    /** 여러 번 불러도 된다(액티비티·서비스 어느 쪽이 먼저 뜨든) */
    @Synchronized fun init(context: Context) {
        if (dir == null) dir = context.applicationContext.filesDir?.let { File(it, "logs").apply { mkdirs() } }
        if (!handlerSet) {
            handlerSet = true
            val prev = Thread.getDefaultUncaughtExceptionHandler()
            Thread.setDefaultUncaughtExceptionHandler { t, e ->
                runCatching { add(System.currentTimeMillis(), "앱이 죽었습니다(스레드 ${t.name}): " + stack(e)) }
                prev?.uncaughtException(t, e)
            }
        }
    }

    fun stack(e: Throwable): String = StringWriter().also { e.printStackTrace(PrintWriter(it)) }.toString().trim()

    fun format(t: Long, line: String): String = STAMP.format(LocalDateTime.ofInstant(Instant.ofEpochMilli(t), ZoneId.systemDefault())) + "  " + line

    @Synchronized fun add(t: Long, line: String) {
        recent.addLast(t to line)
        while (recent.size > MAX_LINES) recent.removeFirst()
        val d = dir ?: return
        runCatching {
            val f = File(d, "nungil.log")
            if (f.length() > MAX_BYTES) { val old = File(d, "nungil.1.log"); old.delete(); f.renameTo(old) }
            f.appendText(format(t, line) + "\n")
        }
    }

    /** 최근 n줄(오래된 것부터) */
    @Synchronized fun recent(n: Int): List<Pair<Long, String>> = recent.toList().takeLast(n)

    /** 파일에 남은 로그 전체(앞 파일 + 지금 파일). 파일을 못 쓰는 상황이면 메모리에 있는 것 */
    @Synchronized fun export(header: String = ""): String {
        val d = dir
        val body = if (d == null) recent.joinToString("\n") { format(it.first, it.second) }
        else listOf(File(d, "nungil.1.log"), File(d, "nungil.log")).filter { it.exists() }.joinToString("") { runCatching { it.readText() }.getOrDefault("") }
        return (if (header.isBlank()) "" else header.trimEnd() + "\n\n") + body
    }

    @Synchronized fun clear() {
        recent.clear()
        dir?.let { d -> File(d, "nungil.log").delete(); File(d, "nungil.1.log").delete() }
    }
}
