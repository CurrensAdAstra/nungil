package com.cortana.nungil.screens

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.InputBus.Command
import com.cortana.nungil.data.CalendarSource
import com.cortana.nungil.data.MediaWatcher
import com.cortana.nungil.data.MessageStore
import com.cortana.nungil.data.TodoStore
import com.cortana.nungil.data.DriveSource
import com.cortana.nungil.data.Power
import com.cortana.nungil.data.TimerStore
import com.cortana.nungil.data.TranslateSession
import com.cortana.nungil.data.Recorder
import com.cortana.nungil.data.GoogleTasks
import com.cortana.nungil.data.Todos
import com.cortana.nungil.data.Env
import com.cortana.nungil.data.ActivityTracker
import com.cortana.nungil.data.Scripts
import com.cortana.nungil.data.NoteStore
import com.cortana.nungil.data.AppSettings
import com.cortana.nungil.hud.CalEvent
import com.cortana.nungil.hud.Format
import com.cortana.nungil.hud.Msg
import com.cortana.nungil.hud.Page
import com.cortana.nungil.hud.Lrc
import com.cortana.nungil.hud.Layout
import com.cortana.nungil.hud.Pages
import java.time.LocalDateTime

/**
 * 안경 화면 엔진. 모든 동작은 메인 스레드에서.
 *
 * 입력 규칙(순정 펌웨어는 두 번 탭·길게 누르기를 앱에 안 넘기므로):
 *  - 오른쪽 다리 탭 = SELECT, 왼쪽 다리 탭 = BACK
 *  - 위/아래 스와이프 = PREV/NEXT
 *  - 리모컨: 키 매핑대로(HOME = 다음 화면)
 *  - 화면이 BACK을 쓰지 않으면(맨 위 단계) BACK = 다음 화면
 */
interface Screen {
    val title: String
    fun page(now: LocalDateTime): Page
    /** 처리했으면 true */
    fun onCommand(c: Command): Boolean
    /** 주기 점검(0.5초). 다시 그려야 하면 true */
    fun tick(now: LocalDateTime): Boolean = false
    fun onEnter() {}
}

/** 모드 = 상황별 화면 묶음. 설정은 폰 앱에서만 한다. */
class Mode(val key: String, val title: String, val screens: List<Screen>, val onEnter: () -> Unit = {}, val onLeave: () -> Unit = {})

object ScreenManager {
    private val main = Handler(Looper.getMainLooper())
    private lateinit var ctx: Context
    private var started = false
    lateinit var modes: List<Mode>; private set
    var mode = 0; private set
    var current = 0; private set
    private val screen get() = modes[mode].screens[current]

    fun start(context: Context) {
        if (started) return
        started = true
        ctx = context.applicationContext
        AppSettings.init(ctx)
        DriveSource.init(ctx)
        // 음악·운전·타이머·번역·녹음은 모두 일상의 카드로 들어갔다(카드를 확대하면 그 화면)
        home = HomeScreen(ctx)
        modes = listOf(Mode("daily", "일상", listOf(home)))
        com.cortana.nungil.audio.SherpaModels.init(ctx)
        Recorder.init(ctx)
        Recorder.onChange { invalidateLater() }
        GoogleTasks.init(ctx)
        GoogleTasks.onChange { invalidateLater() }
        Scripts.init(ctx)
        Env.start(ctx)
        Env.onChange { invalidateLater() }
        ActivityTracker.init(ctx)
        ActivityTracker.onChange { invalidateLater() }
        TranslateSession.init(ctx)
        TranslateSession.onChange { invalidateLater() }
        TimerStore.init(ctx)
        TimerStore.onChange { invalidateLater() }
        TimerStore.onFinished = { wakeInternal(); home.openLive("timer"); invalidate() }
        mode = AppSettings.mode.coerceIn(0, modes.size - 1)
        modes[mode].onEnter()
        Power.start(ctx)
        Power.onChange { invalidateLater() }
        MessageStore.onChange {
            val m = MessageStore.lastAdded
            // 새 메시지: 내용을 화면에 잠깐 띄운다(조용한 시간·안 띄울 앱은 빼고). 설정에 따라 꺼진 화면도 켠다
            if (m != null && m.app !in MessageStore.muted && !AppSettings.isQuiet() && m !== noticed) {
                noticed = m
                home.showMessage(m)
                if (AppSettings.wakeOnMessage) wakeInternal()
            }
            invalidateLater()
        }
        MediaWatcher.onChange { invalidateLater() }
        DriveSource.onChange {
            if (!home.isLive("drive") && DriveSource.destination == null && !DriveSource.tmapActive) { invalidateLater(); return@onChange }
            // 꺾을 곳이 가까워지면 화면을 켠다
            val d = DriveSource.snapshot(LocalDateTime.now()).nextDistanceM
            if (d != null && d < 300) wakeInternal()
            invalidateLater()
        }
        main.post(ticker)
    }

    /** 세션이 READY가 되면(재연결 포함) 처음부터 다시 그린다. */
    fun onSessionReady() = main.post {
        Renderer.reset()
        Hub.session?.let { Power.attach(it) }
        Power.refreshNow()
        lastActivity = System.currentTimeMillis(); asleep = false
        screen.onEnter()
        invalidate()
    }

    /** 화면에 한 번 띄운 메시지(같은 알림 변화로 두 번 띄우지 않게) */
    private var noticed: Msg? = null

    /** 모드마다 마지막으로 보던 화면으로 돌아간다 */
    private val lastScreen = HashMap<Int, Int>()

    fun go(index: Int) = main.post { switchTo(index) }
    lateinit var home: HomeScreen; private set
    fun indexOf(key: String) = modes.indexOfFirst { it.key == key }.coerceAtLeast(0)
    /** 예전 모드 이름으로 부르면 그 카드를 확대해 연다(음악·운전·타이머·번역·녹음) */
    fun setModeKey(key: String) = main.post {
        if (!started) return@post
        wakeInternal()
        if (key == "daily") home.closeAll() else home.openLive(key)
        invalidate()
    }
    /** 폰 앱에서 카드 고르기: zoom이면 확대까지 */
    fun showCard(key: String, zoom: Boolean) = main.post {
        if (!started) return@post
        wakeInternal()
        home.show(key, zoom)
        announce(); invalidate()
    }
    fun setMode(index: Int) = main.post { switchMode(index) }

    private fun switchMode(index: Int) {
        lastActivity = System.currentTimeMillis(); asleep = false
        val n = ((index % modes.size) + modes.size) % modes.size
        if (n != mode) { modes[mode].onLeave(); mode = n; modes[mode].onEnter() }
        AppSettings.mode = mode
        current = (lastScreen[mode] ?: 0).coerceIn(0, modes[mode].screens.size - 1)
        screen.onEnter()
        announce()
        invalidate()
    }

    private fun switchTo(index: Int) {
        val ss = modes[mode].screens
        current = ((index % ss.size) + ss.size) % ss.size
        lastScreen[mode] = current
        screen.onEnter()
        announce()
        invalidate()
    }

    private fun announce() = Hub.emit("screen", info())

    fun info(): Map<String, Any?> = mapOf(
        "mode" to mode, "index" to current, "title" to screen.title, "asleep" to asleep,
        "card" to (if (::home.isInitialized) home.cardKey else null), "level" to (if (::home.isInitialized) home.level else null),
        "modes" to modes.map { mapOf("key" to it.key, "title" to it.title, "screens" to it.screens.map { s -> s.title }) },
    )

    // ── 화면 자동 꺼짐(설정은 폰 앱) ──
    private var lastActivity = System.currentTimeMillis()
    var asleep = false; private set

    fun wake() = main.post { wakeInternal() }
    private fun wakeInternal() {
        lastActivity = System.currentTimeMillis()
        if (!asleep) return
        asleep = false
        invalidate()
    }

    private fun checkSleep() {
        val sec = AppSettings.screenOffSec
        if (asleep || sec <= 0) return
        // 이동 메뉴(고르기·운전·걷기·자전거)에 들어와 있거나 원고를 자동으로 넘기는 중에는 끄지 않는다.
        // 그 상태가 끝난 뒤에는 그때부터 다시 시간을 잰다(끝나자마자 바로 꺼지지 않게)
        if (::home.isInitialized && home.keepAwake()) { lastActivity = System.currentTimeMillis(); return }
        if (System.currentTimeMillis() - lastActivity < sec * 1000L) return
        asleep = true
        Hub.emit("screenPage", Renderer.previewOf(Pages.blank()) + info())
        Renderer.show(Pages.blank())
    }

    fun onCommand(c: Command) = main.post {
        if (asleep) { wakeInternal(); return@post } // 꺼져 있을 때 첫 입력은 깨우기만
        lastActivity = System.currentTimeMillis()
        when {
            c == Command.HOME -> switchMode(mode + 1)
            c == Command.MODE_PREV -> switchMode(mode - 1)
            c == Command.CYCLE -> if (current < modes[mode].screens.size - 1) switchTo(current + 1) else { lastScreen[(mode + 1) % modes.size] = 0; switchMode(mode + 1) }
            screen.onCommand(c) -> invalidate()
            // 왼쪽 탭을 화면이 쓰지 않으면: 다음 화면, 마지막(또는 화면 하나)이면 다음 모드
            c == Command.BACK -> if (current < modes[mode].screens.size - 1) switchTo(current + 1) else { lastScreen[(mode + 1) % modes.size] = 0; switchMode(mode + 1) }
        }
    }

    private var invalidatePosted = false
    private fun invalidateLater() {
        if (invalidatePosted) return
        invalidatePosted = true
        main.postDelayed({ invalidatePosted = false; invalidate() }, 300)
    }

    /** 폰 화면(TS)에서 데이터가 바뀌었을 때 */
    fun invalidateFromUi() = main.post { if (started) invalidate() }

    /** 다른 모드 위에 띄울 작은 표시: 녹음 중 ● 03:12, 타이머 ◐ 04:32 */
    fun overlay(): String? = listOfNotNull(
        if (Recorder.running) "● " + Pages.mmss(Recorder.elapsedMs()) else null,
        TimerStore.overlay(),
        ActivityTracker.overlay(),
    ).joinToString("  ").ifBlank { null }

    private var overlayShown: String? = null
    private var pageError: String? = null
    fun invalidate() {
        if (asleep) return
        overlayShown = overlay()
        // 규칙에 안 맞는 화면(번호 중복 등)은 안경에 보내지 않는다: 보내면 안경 화면 기능이 멈출 수 있다
        val page = try { screen.page(LocalDateTime.now()) } catch (e: Exception) {
            val why = e.message ?: e.javaClass.simpleName
            if (why != pageError) { pageError = why; Hub.log("화면을 만들지 못했습니다: $why") }
            return
        }
        pageError = null
        Hub.emit("screenPage", Renderer.previewOf(page) + info())
        Renderer.show(page)
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (started) {
                val timerTick = TimerStore.check()
                // tick도 화면을 만들어 본다 → 만들다 실패해도 앱이 죽지 않게(다시 그리기에서 이유를 한 번 남긴다)
                val changed = try { screen.tick(LocalDateTime.now()) } catch (e: Exception) { true }
                if (!asleep && (changed || ((timerTick || Recorder.running || ActivityTracker.active) && overlay() != overlayShown))) invalidate()
                checkSleep()
            }
            main.postDelayed(this, 500)
        }
    }
}

/** 스크린 1: 시계·이번 주·오늘 일정·할 일·메시지 수·재생 중 */
class DashboardScreen(private val ctx: Context) : Screen {
    override val title = "대시보드"
    private var events: List<CalEvent> = emptyList()
    private var eventsAt = 0L
    private var lastMinute = -1

    override fun onEnter() { refreshEvents(force = true) }

    private fun refreshEvents(force: Boolean = false) {
        val t = System.currentTimeMillis()
        if (!force && t - eventsAt < 10 * 60_000) return
        eventsAt = t
        events = CalendarSource.today(ctx)
    }

    override fun page(now: LocalDateTime): Page {
        lastMinute = now.minute
        return Pages.daily(now, events, Todos.list(ctx), MessageStore.counts, MediaWatcher.nowPlaying(), Power.batts(), ScreenManager.overlay())
    }

    override fun tick(now: LocalDateTime): Boolean {
        refreshEvents()
        return now.minute != lastMinute
    }

    override fun onCommand(c: Command): Boolean = when (c) {
        Command.SELECT -> { refreshEvents(force = true); true } // 탭 = 새로고침
        else -> false
    }
}

/** 스크린 2: 메시지 목록 → 탭하면 본문, 스와이프로 이동/쪽 넘김, 왼쪽 탭 = 목록으로 */
class MessagesScreen : Screen {
    override val title = "메시지"
    private var cursor = 0
    private var detail: List<String>? = null
    private var page = 0

    override fun onEnter() { detail = null; cursor = 0 }

    override fun page(now: LocalDateTime): Page {
        val d = detail
        if (d != null) return Pages.messages(if (d.size > 1) "◆ 메시지  ${page + 1}/${d.size}" else "◆ 메시지", d[page], Power.batts(), ScreenManager.overlay())
        val msgs = MessageStore.recent()
        cursor = cursor.coerceIn(0, maxOf(0, msgs.size - 1))
        val head = "◆ 메시지  " + Format.counts(MessageStore.counts).ifBlank { "새 메시지 없음" }
        return Pages.messages(head, Format.messageList(msgs, cursor, now, rows = 8), Power.batts(), ScreenManager.overlay())
    }

    override fun onCommand(c: Command): Boolean {
        val d = detail
        if (d != null) return when (c) {
            Command.NEXT -> { if (page < d.size - 1) page++; true }
            Command.PREV -> { if (page > 0) page--; true }
            Command.BACK, Command.SELECT -> { detail = null; true }
            else -> false
        }
        val msgs = MessageStore.recent()
        return when (c) {
            Command.NEXT -> { cursor = minOf(cursor + 1, maxOf(0, msgs.size - 1)); true }
            Command.PREV -> { cursor = maxOf(0, cursor - 1); true }
            Command.SELECT -> {
                val m = msgs.getOrNull(cursor) ?: return true
                detail = Format.messageDetail(m, LocalDateTime.now()); page = 0; true
            }
            else -> false
        }
    }
}

/** 스크린 3: 지금 재생 중 + 싱크 가사. 탭 = 재생/일시정지, 스와이프 = 이전/다음 곡 */
class MusicScreen : Screen {
    override val title = "음악"
    private var lastKey = ""

    private fun key(): String {
        val np = MediaWatcher.nowPlaying() ?: return "none"
        val ls = MediaWatcher.lyrics
        val idx = if (ls != null) com.cortana.nungil.hud.Lrc.indexAt(ls, np.positionMs) else -2
        return "${np.title}|${np.playing}|${np.positionMs / 1000}|$idx|${MediaWatcher.lyricsState}"
    }

    override fun page(now: LocalDateTime): Page {
        lastKey = key()
        return Pages.music(MediaWatcher.nowPlaying(), MediaWatcher.lyrics, MediaWatcher.lyricsState, Power.batts(), ScreenManager.overlay())
    }

    // 1초마다(재생 시간 표시) 또는 가사 줄이 바뀔 때 다시 그린다
    override fun tick(now: LocalDateTime) = key() != lastKey

    override fun onCommand(c: Command): Boolean = when (c) {
        Command.SELECT, Command.TOGGLE -> { MediaWatcher.playPause(); true }
        Command.NEXT -> { MediaWatcher.next(); true }
        Command.PREV -> { MediaWatcher.prev(); true }
        else -> false
    }
}

/** 운전: 시각·속도(큰 점 숫자)·다음 방향 화살표·남은 거리·도착 시각·주소(N분마다). 목적지는 폰 앱에서 고른다. */
class DriveScreen : Screen {
    override val title = "운전"
    private var lastKey = ""
    /** 방금 온 메시지(홈 화면이 넣어 준다). 길안내를 가리지 않게 목적지 줄과 주소 줄만 잠깐 빌려 보여 준다 */
    var notice: Pages.Notice? = null
    private fun key(now: LocalDateTime) = "${now.minute}|${DriveSource.snapshot(now).hashCode()}|${notice.hashCode()}"
    override fun page(now: LocalDateTime): Page { lastKey = key(now); return Pages.driveHome(now, DriveSource.snapshot(now), Power.batts(), ScreenManager.overlay(), Env.weather(), notice) }
    override fun tick(now: LocalDateTime) = key(now) != lastKey
    override fun onEnter() { DriveSource.refreshAddress(true) }
    override fun onCommand(c: Command): Boolean = when (c) {
        Command.SELECT -> { DriveSource.refreshAddress(true); true } // 탭 = 주소 바로 갱신
        else -> false
    }
}

/** 타이머: 큰 도트 숫자. 오른쪽 탭 시작·멈춤(끝나면 닫기), 오른쪽 스와이프 ±1분, 왼쪽 탭 처음으로 */
class TimerScreen : Screen {
    override val title = "타이머"
    private var lastKey = ""
    private fun blink() = (System.currentTimeMillis() / 700) % 2 == 0L
    private fun key() = "${TimerStore.remainMs() / 1000}|${TimerStore.running}|${TimerStore.finished}|${if (TimerStore.finished) blink() else true}|${LocalDateTime.now().minute}"
    override fun page(now: LocalDateTime): Page { lastKey = key(); return Pages.timer(now, TimerStore.page(blink()), Power.batts()) }
    override fun tick(now: LocalDateTime) = key() != lastKey
    override fun onCommand(c: Command): Boolean = when (c) {
        Command.SELECT, Command.TOGGLE -> { TimerStore.toggle(); true }
        Command.PREV -> { TimerStore.adjust(60_000); true }
        Command.NEXT -> { TimerStore.adjust(-60_000); true }
        Command.BACK -> { TimerStore.reset(); true }
        else -> false
    }
}

/** 번역: 최근 문장(원문 + 번역). 오른쪽 탭 멈춤·계속, 스와이프 말하는 쪽 바꾸기, 왼쪽 탭 지우기 */
class TranslateScreen : Screen {
    override val title = "번역"
    private var lastKey = ""
    private fun key() = TranslateSession.toMap().hashCode().toString() + LocalDateTime.now().minute
    override fun page(now: LocalDateTime): Page {
        lastKey = key()
        val t = TranslateSession
        val langs = "${TranslateSession.LANGS[t.src] ?: t.src} → ${TranslateSession.LANGS[t.dst] ?: t.dst}"
        val st = if (t.paused) "멈춤" else if (t.status == "듣는 중") "" else t.status
        val lines = t.lines.takeLast(4).map { Pages.TLine(it.source, it.refined ?: it.quick, it.refined != null) }
        return Pages.translate(now, "$langs  $st".trim(), t.status, lines, t.partial, t.partialQuick, Power.batts(), ScreenManager.overlay())
    }
    override fun tick(now: LocalDateTime) = key() != lastKey
    override fun onCommand(c: Command): Boolean = when (c) {
        Command.SELECT, Command.TOGGLE -> { TranslateSession.togglePause(); true }
        Command.PREV, Command.NEXT -> { TranslateSession.swap(); true }
        Command.BACK -> { TranslateSession.clear(); true }
        else -> false
    }
}

/**
 * 녹음: 오른쪽 탭 시작·끝. 방식(기본 소리+받아쓰기)은 폰 앱에서만 바꾼다.
 * 스와이프 = 녹음 내용 확인: 받아쓰는 중에는 앞 내용을 한 쪽씩 거슬러 보고, 그 밖에는(대기·소리만) 홈 화면이 지난 녹음 목록을 연다.
 * 왼쪽 탭은 나가기(다른 화면으로 가도 녹음은 계속된다).
 */
class RecordScreen : Screen {
    override val title = "녹음"
    private var lastKey = ""
    /** 받아쓰는 중에 거슬러 올라가 보고 있는 끝 줄(null = 지금 내용을 따라감) */
    private var viewEnd: Int? = null
    private fun key(): String { val r = Recorder; return "${r.running}|${r.elapsedMs() / 1000}|${r.method}|${r.lines.size}|${r.recent.lastOrNull()}|${r.partial}|${r.status}|${(r.level / 6).toInt()}|${r.receiving}|$viewEnd" }
    private fun rec(): Pages.Rec {
        val r = Recorder
        if (!r.running) viewEnd = null
        return Pages.Rec(r.running, r.method, r.useGlasses, r.elapsedMs(), r.level, r.receiving, r.lines.toList(), r.partial, r.status,
            (r.noteFile ?: r.audioFile), viewEnd)
    }
    override fun page(now: LocalDateTime): Page {
        val rec = rec()
        lastKey = key()
        return Pages.record(now, rec, Power.batts(), ScreenManager.overlay())
    }
    override fun tick(now: LocalDateTime) = key() != lastKey
    override fun onCommand(c: Command): Boolean = when (c) {
        Command.SELECT, Command.TOGGLE -> { viewEnd = null; Recorder.toggle(); true }
        Command.PREV, Command.NEXT ->
            if (Recorder.running && Recorder.method != "audio") { viewEnd = Pages.recordScroll(rec(), if (c == Command.PREV) -1 else 1); true }
            else false   // 홈 화면이 지난 녹음 목록을 연다
        else -> false
    }
}

/**
 * 홈(일상 모드): 왼쪽 시계·지역·기온은 그대로, 오른쪽 카드가 세로로 돈다(오른쪽 끝 세로 점 = 위치).
 * 카드: 일정 / 할 일 / 메시지 / 음악 / 이동 / 타이머 / 번역 / 녹음 / 텔레프롬프터
 *  - 홈: 스와이프 = 카드 넘기기, 오른쪽 탭 = 카드 확대(들어가기), 왼쪽 탭 = 첫 카드로
 *  - 확대: 스와이프 = 항목 고르기, 오른쪽 탭 = 자세히(또는 실행), 왼쪽 탭 = 나오기
 *  - 자세히: 스와이프 = 쪽 넘기기, 오른쪽 탭 = (있으면) 실행, 왼쪽 탭 = 나오기
 * 두 번 탭은 순정 펌웨어에서 안경 화면 켜기/끄기라 쓰지 않는다. 리모컨의 "확대 ↔ 일상" 버튼은 ZOOM.
 */
class HomeScreen(private val ctx: Context) : Screen {
    override val title = "홈"

    /** 확대 화면의 한 줄. open = 탭했을 때 열 자세히 화면, act = 탭했을 때 바로 할 일 */
    private class Item(val label: String, val open: (() -> Level)? = null, val act: (() -> Unit)? = null)
    private sealed class Level
    private class ListLevel(val key: String) : Level() { var cursor = 0 }
    private class DetailLevel(val title: String, val lines: List<String>, val onTap: (() -> Unit)? = null, val tapHint: String = "") : Level() { var page = 0 }
    private class PrompterLevel(val name: String, val text: String) : Level() {
        var line = 0; var auto = false; var lastStep = 0L
        /** 화면 폭에 맞춰 줄바꿈한 원고 */
        val lines: List<String> by lazy { text.split('\n').flatMap { if (it.isBlank()) listOf("") else Layout.wrap(it, Pages.FULL_INNER) } }
    }
    /** 예전 모드 화면(음악·운전·타이머·번역·녹음)을 그대로 띄운다 */
    private class LiveLevel(val key: String, val screen: Screen) : Level()
    /** 이동: 운전·걷기·자전거 큰 그림 고르기 */
    private class ChooserLevel : Level() { var cursor = 0 }
    /** live가 있으면 확대 = 그 화면, 없으면 확대 = 목록 */
    private class Card(val key: String, val title: String, val summary: List<String>, val live: String? = null, val items: () -> List<Item> = { emptyList() })

    private val stack = ArrayList<Level>()
    var cardKey = "events"; private set
    private var lastInput = System.currentTimeMillis()
    private val lives: Map<String, Screen> = mapOf(
        "music" to MusicScreen(), "drive" to DriveScreen(), "timer" to TimerScreen(), "translate" to TranslateScreen(), "record" to RecordScreen(),
        "activity" to ActivityScreen(),
    )
    /** 어느 카드에 속하는지(위치 점 맞추기) */
    private val liveCard = mapOf("music" to "music", "drive" to "move", "activity" to "move", "timer" to "timer", "translate" to "translate", "record" to "record")

    // ── 방금 온 메시지를 잠깐 띄우기 ──
    private var notice: Msg? = null
    private var noticeUntil = 0L

    /** 새 메시지가 왔다(ScreenManager가 부른다). 원고를 자동으로 넘기는 중에는 띄우지 않는다 */
    fun showMessage(m: Msg) {
        val top = stack.lastOrNull()
        if (top is PrompterLevel && top.auto) return
        notice = m
        // 읽을 시간: 8초 + 글자 수만큼(최대 20초)
        noticeUntil = System.currentTimeMillis() + (8_000L + m.text.length * 60L).coerceAtMost(20_000L)
    }
    private fun activeNotice(): Msg? = notice?.takeIf { System.currentTimeMillis() < noticeUntil }
    private fun Msg.asNotice() = Pages.Notice(app, sender, text)
    private fun messageDetail(m: Msg) = detail("${m.app} · ${m.sender}", "${Format.ago(m.time, LocalDateTime.now())}\n\n${m.text}")

    /** 이동 메뉴에 속한 화면(운전, 걷기·자전거) */
    private val moveLives = setOf("drive", "activity")

    /**
     * 화면을 끄면 안 되는 상태:
     *  - 원고를 자동으로 넘기는 중
     *  - 이동 메뉴(고르기·운전·걷기·자전거)에 들어와 있을 때(폰 앱 설정 "이동 중에는 항상 켜기", 기본 켜짐)
     */
    fun keepAwake(): Boolean {
        val top = stack.lastOrNull() ?: return false
        if (top is PrompterLevel && top.auto) return true
        return AppSettings.keepOnDriving && stack.any { it is ChooserLevel || (it is LiveLevel && it.key in moveLives) }
    }

    /** 한동안 입력이 없어도 일상으로 돌아가지 않고 계속 띄워 두는 화면 */
    private fun stays(l: Level): Boolean = when (l) {
        is LiveLevel -> l.key in setOf("drive", "translate", "record", "music", "activity")
        is PrompterLevel -> l.auto
        is ChooserLevel -> AppSettings.keepOnDriving
        else -> false
    }

    val level: String get() = when (val t = stack.lastOrNull()) {
        null -> "home"; is ListLevel -> "list"; is DetailLevel -> "detail"; is PrompterLevel -> "prompter"; is LiveLevel -> "live:${t.key}"; is ChooserLevel -> "chooser"
    }
    fun isLive(key: String) = stack.any { it is LiveLevel && it.key == key }

    private fun enterLive(key: String) {
        val sc = lives[key] ?: return
        when (key) { "drive" -> DriveSource.start(); "translate" -> TranslateSession.start() }
        sc.onEnter()
        liveCard[key]?.let { cardKey = it }
        stack += LiveLevel(key, sc)
    }

    private fun leave(l: Level) {
        if (l !is LiveLevel) return
        when (l.key) {
            "drive" -> if (DriveSource.destination == null && !DriveSource.tmapActive) DriveSource.stop()
            "translate" -> TranslateSession.stop()
        }
    }

    fun closeAll() { while (stack.isNotEmpty()) pop() }
    fun openLive(key: String) { closeAll(); enterLive(key); lastInput = System.currentTimeMillis() }
    fun show(key: String, zoom: Boolean) {
        closeAll(); cardKey = key; lastInput = System.currentTimeMillis()
        if (zoom) zoomCard(cards(LocalDateTime.now()).firstOrNull { it.key == key } ?: return)
    }

    private fun zoomCard(c: Card) {
        refreshEvents(true)
        if (c.key == "move") {
            when {
                ActivityTracker.active -> enterLive("activity")
                DriveSource.destination != null || DriveSource.tmapActive -> enterLive("drive")
                else -> stack += ChooserLevel()
            }
            return
        }
        val live = c.live
        if (live != null) enterLive(live) else stack += ListLevel(c.key)
    }
    private var events: List<CalEvent> = emptyList()
    private var eventsAt = 0L
    private var lastSig = ""
    private val W_FULL = Pages.FULL_INNER - 20

    private fun refreshEvents(force: Boolean = false) {
        val t = System.currentTimeMillis()
        if (!force && t - eventsAt < 10 * 60_000) return
        eventsAt = t
        events = CalendarSource.today(ctx)
    }

    override fun onEnter() { refreshEvents(true) }

    private fun pop() { if (stack.isNotEmpty()) leave(stack.removeAt(stack.size - 1)) }

    private fun detail(title: String, text: String, onTap: (() -> Unit)? = null, tapHint: String = "") =
        DetailLevel(title, text.split('\n').flatMap { if (it.isBlank()) listOf("") else Layout.wrap(it, W_FULL) }, onTap, tapHint)

    // ── 카드 9개(늘 같은 순서) ──
    private fun cards(now: LocalDateTime): List<Card> {
        val today = now.toLocalDate()
        val ev = Pages.eventLines(now, events)
        val todos = Format.sortTodos(Todos.list(ctx))
        val open = todos.filter { !it.done }
        val msgs = MessageStore.recent()
        val np = MediaWatcher.nowPlaying()?.takeIf { it.title.isNotBlank() }
        val tr = TranslateSession
        val scripts = Scripts.list()
        return listOf(
            Card("events", "◆ 일정", ev.ifEmpty { listOf("○ 남은 일정 없음") }) {
                Pages.eventLines(now.withHour(0).withMinute(0), events).ifEmpty { listOf("오늘 일정 없음") }.map { l -> Item(l, open = { detail("일정", l) }) }
            },
            Card("todos", "◆ 할 일", open.take(5).map { "${Pages.todoMark(it, today)} ${it.title}" }.ifEmpty { listOf("★ 할 일을 모두 끝냈어요") }) {
                Format.sortTodos(Todos.list(ctx)).take(40).map { t ->
                    Item("${Pages.todoMark(t, LocalDateTime.now().toLocalDate())} ${t.title}", open = {
                        detail("할 일", listOfNotNull(t.title, t.due?.let { "마감 $it" }, if (t.done) "끝남" else "할 일").joinToString("\n"),
                            onTap = { Todos.toggle(ctx, t.id) }, tapHint = if (t.done) "탭: 되돌리기" else "탭: 끝냄으로")
                    })
                }
            },
            Card("messages", "◆ 메시지", listOf(Format.counts(MessageStore.counts).ifBlank { "새 메시지 없음" }) + msgs.take(4).map { "${it.app} ${it.sender}: ${it.text}" }) {
                MessageStore.recent().take(40).map { m ->
                    Item("${m.app} ${m.sender}: ${m.text}", open = { detail("${m.app} · ${m.sender}", "${Format.ago(m.time, LocalDateTime.now())}\n\n${m.text}") })
                }.ifEmpty { listOf(Item("새 메시지 없음")) }
            },
            Card("music", "◆ 음악", if (np == null) listOf("재생 중인 음악 없음", "확대: 재생 화면") else listOfNotNull(
                "${if (np.playing) "▶" else "□"} ${np.title}", np.artist,
                bar(np.positionMs, np.durationMs, 12) + "  " + Format.mmss(np.positionMs),
                MediaWatcher.lyrics?.let { ls -> ls.getOrNull(Lrc.indexAt(ls, np.positionMs))?.text }?.takeIf { it.isNotBlank() }?.let { "♪ $it" },
            ), live = "music"),
            Card("move", "◆ 이동", moveSummary(now)),
            Card("timer", "◆ 타이머", listOf(TimerStore.overlay() ?: "◐ " + Pages.mmss(TimerStore.totalMs),
                if (TimerStore.running) "진행 중" else if (TimerStore.finished) "끝났어요" else "확대: 탭 시작, 스와이프 ±1분"), live = "timer"),
            Card("translate", "◆ 번역", listOfNotNull(
                "${TranslateSession.LANGS[tr.src] ?: tr.src} → ${TranslateSession.LANGS[tr.dst] ?: tr.dst}  " + if (tr.running) (if (tr.paused) "멈춤" else "듣는 중") else "확대하면 시작",
                tr.lines.lastOrNull()?.let { it.refined ?: it.quick }?.takeIf { it.isNotBlank() }?.let { "▶ $it" },
            ), live = "translate"),
            Card("record", "◆ 녹음", if (Recorder.running) listOfNotNull("● " + Pages.mmss(Recorder.elapsedMs()) + "  " + (Recorder.METHOD_NAMES[Recorder.method] ?: ""), Recorder.recent.lastOrNull())
                else listOf("대기 · ${Recorder.METHOD_NAMES[Recorder.method]}", "${if (Recorder.useGlasses) "안경" else "폰"} 마이크"), live = "record") { recordItems() },
            Card("prompter", "◆ 텔레프롬프터", if (scripts.isEmpty()) listOf("원고 없음", "폰 앱 노트 탭에서 원고를 넣으세요") else scripts.take(4).map { "□ ${it.first}" }) {
                Scripts.list().map { (name, text) -> Item(name, open = { PrompterLevel(name, text) }) }.ifEmpty { listOf(Item("원고 없음 · 폰 앱에서 넣기")) }
            },
        )
    }

    /** 녹음 화면에서 스와이프하면 여는 목록: 저장된 녹음·받아쓰기(새것부터). 오른쪽 탭으로 내용을 본다 */
    private fun recordItems(): List<Item> = NoteStore.sessions().take(40).map { s ->
        val now = Recorder.running && (s.note != null && s.note == Recorder.noteFile || s.audio != null && s.audio == Recorder.audioFile)
        Item(Format.recLabel(s.name, s.seconds, s.preview, now), open = {
            val head = listOfNotNull(
                if (now) "● 지금 녹음 중" else null,
                s.seconds?.let { "소리 ${Format.mmss(it * 1000)}" },
                if (s.note != null) "받아쓰기" else null,
            ).joinToString(" · ")
            val body = s.note?.let { Format.noteText(NoteStore.read(it)) }?.takeIf { it.isNotBlank() }
                ?: if (s.note == null) "받아쓴 내용이 없어요(소리만 녹음).\n소리는 폰 앱 노트 탭에서 들을 수 있습니다." else "아직 받아쓴 내용이 없어요."
            detail("녹음 ${Format.recStamp(s.name)}", "$head\n\n$body")
        })
    }.ifEmpty { listOf(Item("저장된 녹음이 없어요")) }

    private fun bar(pos: Long, dur: Long, cells: Int): String {
        val f = if (dur > 0) (pos.toDouble() / dur * cells).toInt().coerceIn(0, cells) else 0
        return "━".repeat(f) + "─".repeat(cells - f)
    }

    private fun moveSummary(now: LocalDateTime): List<String> {
        val out = ArrayList<String>()
        if (DriveSource.destination != null || DriveSource.tmapActive) {
            val d = DriveSource.snapshot(now)
            out += "운전 → ${d.destination}"
            out += if (d.offRoute) "경로 다시 찾는 중" else listOfNotNull(d.nextDistanceM?.let { Pages.distText(it) + " 앞" }, d.nextText).joinToString(" ")
            d.etaText?.let { out += "도착 $it" }
        }
        if (ActivityTracker.active) out += ActivityTracker.cardLines().take(2)
        else ActivityTracker.stepsToday?.let { out += "오늘 ${"%,d".format(it)}걸음" }
        if (out.isEmpty() || (!ActivityTracker.active && DriveSource.destination == null && !DriveSource.tmapActive)) out += "확대: 운전 · 걷기 · 자전거"
        return out
    }

    private fun current(cs: List<Card>): Int = cs.indexOfFirst { it.key == cardKey }.let { if (it < 0) 0 else it }

    // ── 그리기 ──
    override fun page(now: LocalDateTime): Page {
        val p = render(now)
        lastSig = "${now.minute}|${Env.line()}|${p.first}"
        return p.second
    }

    /** (비교용 글, 화면) */
    private fun render(now: LocalDateTime): Pair<String, Page> {
        val bat = Power.batts(); val ov = ScreenManager.overlay()
        // 방금 온 메시지: 홈과 운전 화면은 그 화면 안에서 보여 주고(글만 바뀜), 나머지 화면에서는 잠깐 화면 전체로 띄운다
        val n = activeNotice()
        val drive = stack.lastOrNull().let { it is LiveLevel && it.key == "drive" }
        (lives["drive"] as? DriveScreen)?.notice = if (drive) n?.asNotice() else null
        if (n != null && stack.isNotEmpty() && !drive) return "notice|${n.key}|${n.text}|$ov" to Pages.noticePage(n.asNotice(), bat, ov)
        when (val top = stack.lastOrNull()) {
            null -> {
                val cs = cards(now); val i = current(cs); cardKey = cs[i].key
                val panel = if (n != null) Pages.noticePanel(n.asNotice()) else Pages.Panel(cs[i].title, "", cs[i].summary, "")
                return "home|$i|$panel|$ov|${Env.line()}" to Pages.home(now, MessageStore.counts, MediaWatcher.nowPlaying(), panel, bat, ov,
                    Env.weather(), Pages.eventLines(now, events).size, i, cs.size)
            }
            is ListLevel -> {
                val card = cards(now).firstOrNull { it.key == top.key } ?: run { stack.clear(); return render(now) }
                val items = card.items()
                top.cursor = top.cursor.coerceIn(0, maxOf(0, items.size - 1))
                val lines = Pages.menuLines(items.map { it.label }, top.cursor, Pages.FULL_ROWS, W_FULL + 20)
                val hint = if (items.getOrNull(top.cursor)?.open != null) "오른쪽 탭: 자세히 · 왼쪽 탭: 나오기" else "오른쪽 탭: 실행 · 왼쪽 탭: 나오기"
                return "list|${top.key}|${top.cursor}|$lines|$ov" to Pages.full(card.title, "${top.cursor + 1}/${items.size}", lines, hint, bat, ov)
            }
            is DetailLevel -> {
                val rows = Pages.FULL_ROWS
                val pages = maxOf(1, (top.lines.size + rows - 1) / rows)
                top.page = top.page.coerceIn(0, pages - 1)
                val lines = top.lines.drop(top.page * rows).take(rows)
                val hint = listOfNotNull(top.tapHint.ifBlank { null }, if (pages > 1) "스와이프: 넘기기" else null, "왼쪽 탭: 뒤로").joinToString(" · ")
                return "detail|${top.title}|${top.page}|$lines|$ov" to Pages.full("▸ ${top.title}", if (pages > 1) "${top.page + 1}/$pages" else "", lines, hint, bat, ov)
            }
            is ChooserLevel -> return "chooser|${top.cursor}|$ov" to Pages.moveChooser(top.cursor, bat, ov)
            is LiveLevel -> {
                val pg = top.screen.page(now)
                return "live|${top.key}|${pg.plain()}|$ov" to pg
            }
            is PrompterLevel -> {
                val all = top.lines
                val rows = Pages.FULL_ROWS
                top.line = top.line.coerceIn(0, maxOf(0, all.size - 1))
                val lines = all.drop(top.line).take(rows)
                val pct = if (all.isEmpty()) 100 else (top.line + rows).coerceAtMost(all.size) * 100 / all.size
                val hint = (if (top.auto) "자동 넘김 중 · 탭: 멈춤" else "탭: 자동 넘김 · 스와이프: 줄 넘기기")
                return "prompt|${top.name}|${top.line}|${top.auto}|$ov" to Pages.full("▸ ${top.name}", "$pct%", lines, hint, bat, ov)
            }
        }
    }

    override fun tick(now: LocalDateTime): Boolean {
        refreshEvents()
        val t = System.currentTimeMillis()
        if (notice != null && t >= noticeUntil) notice = null       // 띄워 둔 메시지 시간이 끝남 → 아래 비교에서 다시 그린다
        // 자동 일상 복귀: 확대·자세히에서 한동안 입력이 없으면 돌아간다. 계속 띄워 두는 화면(운전·번역·녹음·음악·걷기,
        // 자동 넘김 중인 원고, 이동 고르기)은 그대로 두고, 그 화면이 끝난 뒤에는 그때부터 다시 시간을 잰다.
        val sec = AppSettings.homeReturnSec
        val top = stack.lastOrNull()
        if (top != null && stays(top)) lastInput = t
        else if (top != null && sec > 0 && t - lastInput > sec * 1000L) {
            // 아래에 계속 띄워 두는 화면이 있으면(운전 위에서 메시지를 열었거나, 녹음 위에서 지난 녹음을 봤을 때) 거기까지만 돌아간다
            while (stack.isNotEmpty() && !stays(stack.last())) pop()
            lastInput = t
            return true
        }
        if (top is LiveLevel && top.screen.tick(now)) return true
        (stack.lastOrNull() as? PrompterLevel)?.let { p ->
            if (p.auto && t - p.lastStep > AppSettings.prompterSec * 1000L) {
                p.lastStep = t
                // 마지막 줄까지 올렸으면 자동 넘김을 끝낸다(그때부터는 보통 화면처럼 시간이 지나면 일상으로 돌아가고 꺼진다)
                if (p.line >= p.lines.size - 1) { p.auto = false; lastInput = t } else p.line++
            }
        }
        return "${now.minute}|${Env.line()}|${render(now).first}" != lastSig
    }

    override fun onCommand(c: Command): Boolean {
        val now = LocalDateTime.now()
        lastInput = System.currentTimeMillis()
        // 방금 온 메시지가 떠 있을 때: 오른쪽 탭 = 메시지 전체 보기, 왼쪽 탭 = 닫기, 스와이프 = 닫고 하던 일 계속
        val shownMsg = activeNotice()
        if (shownMsg != null) {
            notice = null
            val whole = stack.isNotEmpty() && !stack.last().let { it is LiveLevel && it.key == "drive" }   // 화면 전체로 띄운 경우
            if (c == Command.SELECT || c == Command.TOGGLE) { stack += messageDetail(shownMsg); return true }
            if (c == Command.BACK) return true
            if (whole && (c == Command.PREV || c == Command.NEXT)) return true
        }
        if (c == Command.ZOOM && stack.isNotEmpty()) { closeAll(); return true } // 리모컨 "확대 ↔ 일상": 일상으로
        when (val top = stack.lastOrNull()) {
            null -> {
                val cs = cards(now); val i = current(cs)
                return when (c) {
                    Command.NEXT -> { cardKey = cs[(i + 1) % cs.size].key; true }
                    Command.PREV -> { cardKey = cs[(i - 1 + cs.size) % cs.size].key; true }
                    Command.SELECT, Command.ZOOM -> { zoomCard(cs[i]); true }
                    Command.BACK -> if (i != 0) { cardKey = cs[0].key; true } else false // 왼쪽 탭: 첫 카드로
                    else -> false
                }
            }
            is ListLevel -> {
                val items = cards(now).firstOrNull { it.key == top.key }?.items() ?: emptyList()
                return when (c) {
                    Command.NEXT -> { if (items.isNotEmpty()) top.cursor = (top.cursor + 1) % items.size; true }
                    Command.PREV -> { if (items.isNotEmpty()) top.cursor = (top.cursor - 1 + items.size) % items.size; true }
                    Command.SELECT, Command.TOGGLE -> {
                        val it = items.getOrNull(top.cursor)
                        it?.act?.invoke()
                        it?.open?.invoke()?.let { l -> stack += l }
                        true
                    }
                    Command.BACK -> { pop(); true }
                    else -> false
                }
            }
            is DetailLevel -> return when (c) {
                Command.NEXT -> { top.page++; true }
                Command.PREV -> { top.page = maxOf(0, top.page - 1); true }
                Command.SELECT -> { top.onTap?.invoke(); pop(); true }
                Command.BACK -> { pop(); true }
                else -> false
            }
            is ChooserLevel -> return when (c) {
                Command.NEXT -> { top.cursor = (top.cursor + 1) % 3; true }
                Command.PREV -> { top.cursor = (top.cursor + 2) % 3; true }
                Command.SELECT, Command.TOGGLE -> {
                    pop()
                    when (top.cursor) {
                        0 -> enterLive("drive")
                        1 -> { ActivityTracker.start(ActivityTracker.Kind.WALK); enterLive("activity") }
                        else -> { ActivityTracker.start(ActivityTracker.Kind.BIKE); enterLive("activity") }
                    }
                    true
                }
                Command.BACK -> { pop(); true }
                else -> false
            }
            // 예전 모드 화면: 왼쪽 탭은 늘 "나오기", 나머지는 그 화면이 쓴다
            is LiveLevel -> {
                if (c == Command.BACK) { pop(); return true }
                val used = top.screen.onCommand(c)
                // 녹음 화면의 스와이프: 화면이 쓰지 않으면(받아쓰는 중이 아니면) 지난 녹음 목록을 연다
                if (!used && top.key == "record" && (c == Command.PREV || c == Command.NEXT)) { stack += ListLevel("record"); return true }
                return used
            }
            is PrompterLevel -> return when (c) {
                Command.NEXT -> { top.line += 3; true }
                Command.PREV -> { top.line = maxOf(0, top.line - 3); true }
                Command.SELECT, Command.TOGGLE -> { top.auto = !top.auto; top.lastStep = System.currentTimeMillis(); true }
                Command.BACK -> { pop(); true }
                else -> false
            }
        }
    }
}

/** 걷기·자전거 기록 중 화면(일상 모양, 시계 자리에 거리). 오른쪽 탭 = 끝내기 */
class ActivityScreen : Screen {
    override val title = "걷기·자전거"
    private var lastKey = ""
    private fun key() = "${ActivityTracker.elapsedMs() / 1000}|${ActivityTracker.distanceM.toInt()}|${ActivityTracker.stepsToday}|${ActivityTracker.active}"
    override fun page(now: LocalDateTime): Page {
        lastKey = key()
        val a = ActivityTracker
        val m = Pages.Move(a.kind?.title ?: "끝남", a.elapsedMs(), a.distanceM, a.paceText(), a.sessionSteps(), a.stepsToday, a.speedKmh)
        return Pages.moveHome(now, m, Power.batts(), null, Env.weather())
    }
    override fun tick(now: LocalDateTime) = key() != lastKey
    override fun onCommand(c: Command): Boolean = when (c) {
        Command.SELECT -> { if (ActivityTracker.active) ActivityTracker.stop(); true }
        else -> false
    }
}
