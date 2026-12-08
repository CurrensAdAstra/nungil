package com.cortana.nungil.data

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.cortana.nungil.Hub
import com.cortana.nungil.hud.Lrc
import com.cortana.nungil.hud.LyricsQuery
import com.cortana.nungil.hud.NowPlaying
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * 지금 재생 중인 음악(유튜브 뮤직 등). 알림 접근 권한이 있으면 미디어 세션을 읽고 조작할 수 있다.
 * 가사는 미디어 세션에 없으므로 LRCLIB(lrclib.net)에서 곡 정보로 찾아온다(개인 사용 목적).
 */
object MediaWatcher {
    private val main = Handler(Looper.getMainLooper())
    private val io = Executors.newSingleThreadExecutor()
    private var msm: MediaSessionManager? = null
    private var controller: MediaController? = null
    private val listeners = CopyOnWriteArrayList<() -> Unit>()

    /** 유튜브 뮤직을 먼저 고르고, 없으면 재생 중인 아무 세션. */
    private val PREFERRED = listOf("com.google.android.apps.youtube.music", "com.google.android.youtube", "com.spotify.music", "com.iloen.melon")

    @Volatile var lyrics: List<Lrc.Line>? = null; private set
    @Volatile var lyricsState: String = ""; private set
    private var lyricsKey = ""

    fun onChange(l: () -> Unit) { listeners += l }
    private fun changed() = listeners.forEach { runCatching { it() } }

    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pick(list ?: emptyList()) }

    private val cb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) { onTrack(); changed() }
        override fun onPlaybackStateChanged(state: PlaybackState?) { changed() }
        override fun onSessionDestroyed() { controller = null; changed() }
    }

    private var appCtx: Context? = null

    fun start(ctx: Context) = main.post {
        appCtx = ctx.applicationContext
        val m = ctx.getSystemService(MediaSessionManager::class.java) ?: return@post
        msm = m
        val cn = ComponentName(ctx, NotifService::class.java)
        runCatching {
            m.addOnActiveSessionsChangedListener(sessionsListener, cn, main)
            pick(m.getActiveSessions(cn))
        }.onFailure { Hub.log("미디어 세션 읽기 실패: ${it.message}") }
    }

    fun stop() = main.post {
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        controller?.unregisterCallback(cb); controller = null
    }

    private fun pick(list: List<MediaController>) {
        Hub.log("미디어 세션: " + list.joinToString { "${it.packageName}(${it.playbackState?.state ?: "-"})" }.ifBlank { "없음" })
        val playing = list.filter { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        val best = PREFERRED.firstNotNullOfOrNull { p -> playing.firstOrNull { it.packageName == p } }
            ?: playing.firstOrNull()
            ?: PREFERRED.firstNotNullOfOrNull { p -> list.firstOrNull { it.packageName == p } }
            ?: list.firstOrNull()
        if (best?.sessionToken == controller?.sessionToken) return
        controller?.unregisterCallback(cb)
        controller = best
        best?.registerCallback(cb, main)
        onTrack(); changed()
    }

    fun nowPlaying(): NowPlaying? {
        val c = controller ?: return null
        val md = c.metadata ?: return null
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: return null
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: ""
        val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val st = c.playbackState
        val playing = st?.state == PlaybackState.STATE_PLAYING
        var pos = st?.position ?: 0L
        if (playing && st != null && st.lastPositionUpdateTime > 0) {
            pos += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        }
        return NowPlaying(title, artist, dur, pos.coerceIn(0, if (dur > 0) dur else Long.MAX_VALUE), playing, c.packageName)
    }

    // ───────── 조작(리모컨·안경 입력용) ─────────
    /**
     * 재생·멈춤. 세션이 없거나(유튜브 뮤직이 오래 멈춰 있으면 세션이 사라짐) 안 먹을 때는
     * 미디어 버튼을 시스템에 보내 마지막으로 쓴 음악 앱을 깨운다.
     */
    fun playPause() {
        val c = controller
        if (c == null) { mediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY); return }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
        // 0.8초 뒤에도 안 바뀌었으면 미디어 버튼으로 한 번 더
        val was = c.playbackState?.state
        main.postDelayed({ if (controller?.playbackState?.state == was) mediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }, 800)
    }
    fun next() { controller?.transportControls?.skipToNext() ?: mediaKey(android.view.KeyEvent.KEYCODE_MEDIA_NEXT) }
    fun prev() { controller?.transportControls?.skipToPrevious() ?: mediaKey(android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS) }

    private fun mediaKey(code: Int) {
        val am = appCtx?.getSystemService(android.media.AudioManager::class.java) ?: return
        am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, code))
        Hub.log("미디어 버튼 보냄($code)")
    }

    /** 유튜브 뮤직 앱 열기(세션이 없을 때) */
    fun openYtMusic() {
        val c = appCtx ?: return
        val i = c.packageManager.getLaunchIntentForPackage("com.google.android.apps.youtube.music") ?: return
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { c.startActivity(i) }
    }

    /** 세션을 다시 찾아본다(알림 접근 권한을 방금 줬을 때 등) */
    fun rescan() = main.post {
        val c = appCtx ?: return@post
        runCatching { msm?.getActiveSessions(ComponentName(c, NotifService::class.java))?.let { pick(it) } }
    }

    // ───────── 가사(LRCLIB) ─────────
    private fun onTrack() {
        val np = nowPlaying() ?: return
        val key = "${np.artist}|${np.title}"
        if (key == lyricsKey) return
        lyricsKey = key
        lyrics = null
        lyricsState = "가사 찾는 중…"
        io.execute {
            val (ls, state) = runCatching { fetchLyrics(np.title, np.artist, np.durationMs / 1000) }
                .getOrElse { null to "가사 서버 연결 실패: ${it.message ?: it.javaClass.simpleName}" }
            main.post {
                if (lyricsKey != key) return@post
                lyrics = ls; lyricsState = state; changed()
            }
        }
    }

    private fun get(url: String): Pair<Int, String> {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000; conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "Nungil/0.2 (personal G2 HUD)")
        return try {
            val code = conn.responseCode
            code to (if (code in 200..299) conn.inputStream.bufferedReader().readText() else "")
        } finally { conn.disconnect() }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun hasSynced(o: JSONObject) = o.optString("syncedLyrics").let { it.isNotBlank() && it != "null" }
    private fun hasPlain(o: JSONObject) = o.optString("plainLyrics").let { it.isNotBlank() && it != "null" }

    /** 검색 결과 중 싱크 가사가 있고 길이가 가장 가까운 것(±tol초). */
    private fun bestOf(arr: JSONArray, durSec: Long, tol: Long): JSONObject? {
        var best: JSONObject? = null
        var bestDiff = Long.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            if (!hasSynced(o)) continue
            val diff = if (durSec > 0) kotlin.math.abs(o.optLong("duration") - durSec) else 0
            if (diff < bestDiff) { best = o; bestDiff = diff }
        }
        return if (best != null && bestDiff <= tol) best else null
    }

    /**
     * (가사 줄들 또는 null, 상태 문구). 넓혀 가며 찾는다:
     *  1) 제목 후보 × 가수로 정확 조회  2) 제목+가수 검색  3) 제목만 검색(길이 ±3초로 확인)
     */
    private fun fetchLyrics(title: String, artist: String, durSec: Long): Pair<List<Lrc.Line>?, String> {
        val titles = LyricsQuery.titleCandidates(title)
        val artists = listOf(artist, LyricsQuery.cleanArtist(artist)).filter { it.isNotBlank() }.distinct()
        var plainFound = false
        Hub.log("가사 검색: 제목 $titles / 가수 $artists / ${durSec}초")
        for (t in titles) for (a in artists) {
            var url = "https://lrclib.net/api/get?track_name=${enc(t)}&artist_name=${enc(a)}"
            if (durSec > 0) url += "&duration=$durSec"
            val (code, body) = get(url)
            if (code == 200) {
                val o = JSONObject(body)
                if (hasSynced(o)) return Lrc.parse(o.optString("syncedLyrics")) to ""
                if (hasPlain(o)) plainFound = true
            }
        }
        for (t in titles) for (a in artists) {
            val (code, body) = get("https://lrclib.net/api/search?track_name=${enc(t)}&artist_name=${enc(a)}")
            if (code == 200) bestOf(JSONArray(body), durSec, 5)?.let { return Lrc.parse(it.optString("syncedLyrics")) to "" }
        }
        for (t in titles.take(3)) {
            val (code, body) = get("https://lrclib.net/api/search?q=${enc(t)}")
            if (code == 200) bestOf(JSONArray(body), durSec, 3)?.let { return Lrc.parse(it.optString("syncedLyrics")) to "" }
        }
        val what = "${LyricsQuery.cleanArtist(artist)} - ${titles.last()}"
        return null to if (plainFound) "싱크 가사 없음(일반 가사만 있음)\n$what" else "가사 DB에 없음\n$what"
    }
}
