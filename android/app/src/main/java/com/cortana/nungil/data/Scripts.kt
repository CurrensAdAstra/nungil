package com.cortana.nungil.data

import android.content.Context
import java.io.File

/** 텔레프롬프터 원고: 폰 앱에서 쓰거나 붙여 넣는다(앱 안 scripts/ 폴더, 글 파일 하나에 원고 하나) */
object Scripts {
    private lateinit var dir: File
    fun init(c: Context) { if (!::dir.isInitialized) dir = File(c.applicationContext.filesDir, "scripts").apply { mkdirs() } }
    private fun safe(name: String) = name.trim().replace(Regex("[\\\\/:*?\"<>|]"), " ").take(60).ifBlank { "원고" }

    private var cache: List<Pair<String, String>>? = null
    fun list(): List<Pair<String, String>> = cache ?: (dir.listFiles() ?: emptyArray())
        .filter { it.isFile && it.name.endsWith(".txt") }
        .sortedByDescending { it.lastModified() }
        .map { it.name.removeSuffix(".txt") to it.readText() }
        .also { cache = it }

    fun save(name: String, text: String) { File(dir, safe(name) + ".txt").writeText(text); cache = null }
    fun delete(name: String) { File(dir, safe(name) + ".txt").delete(); cache = null }
    fun read(name: String) = File(dir, safe(name) + ".txt").takeIf { it.exists() }?.readText() ?: ""
}
