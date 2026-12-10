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
import com.cortana.nungil.data.Assistant
import com.cortana.nungil.hud.CalEvent
import com.cortana.nungil.hud.Cards
import com.cortana.nungil.hud.Format
import com.cortana.nungil.hud.Msg
import com.cortana.nungil.hud.Page
import com.cortana.nungil.hud.Lrc
import com.cortana.nungil.hud.Layout
import com.cortana.nungil.hud.Pages
import com.cortana.nungil.hud.Voice
import java.time.LocalDateTime

/**
 * 안경 화면 엔진. 모든 동작은 메인 스레드에서.
 *
 * 입력 규칙:
 *  - 오른쪽 다리 탭 = SELECT, 왼쪽 다리 탭 = BACK
 *  - 위/아래 스와이프 = PREV/NEXT
 *  - 두 번 탭 = SCREEN(화면 켜기·끄기)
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
        Power.onChange { checkBattery(); invalidateLater() }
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
        // 운전·걷기·자전거 화면이 닫혀 있고 길안내도 없으면 DriveSource가 스스로 위치 받기를 끈다
        DriveSource.screenOpen = { home.isLive("drive") || home.isLive("activity") }
        // TMAP 앱에서 길안내를 시작하면 운전 화면을 띄운다(폰에서 목적지를 골랐을 때처럼 화면도 켠다)
        DriveSource.onTmapGuidance = {
            if (started && home.mayOpenDriveBySelf()) { wakeInternal(byUser = true); home.openLive("drive"); announce(); invalidate() }
        }
        // "헤이 이븐" 비서: 듣기 시작하면 하던 화면 위에 비서 화면을 얹고(화면도 켠다), 끝나면 걷어 낸다
        Assistant.init(ctx)
        Assistant.onChange { major ->
            if (Assistant.active) { home.openAssistant(); wakeInternal(byUser = true) } else home.closeAssistant()
            if (major) { announce(); invalidate() } else invalidateLater()
        }
        Assistant.onNavigate = {
            val target = if (DriveSource.travelMode == DriveSource.TravelMode.CAR) "drive" else "activity"
            wakeInternal(byUser = true); home.openLive(target); announce(); invalidate()
        }
        Assistant.onEventAdded = { home.refreshEventsNow() }
        DriveSource.onChange {
            if (!home.isLive("drive") && !home.isLive("activity") && DriveSource.destination == null && !DriveSource.tmapActive) { invalidateLater(); return@onChange }
            // 꺾을 곳이 가까워지면 화면을 켠다(두 번 탭으로 직접 꺼 둔 동안에는 켜지 않는다)
            val d = DriveSource.snapshot(LocalDateTime.now()).nextDistanceM
            val wakeM = if (DriveSource.travelMode == DriveSource.TravelMode.CAR) 300 else 120
            if (d != null && d < wakeM && !manualOff) wakeInternal()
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

    // ── 일정 미리 알림: 시작 N분 전(폰 앱 설정)에 안경에 한 번 알린다 ──
    private val reminded = HashSet<String>()
    private var remindCheckedAt = 0L
    private fun checkEventReminders(now: LocalDateTime) {
        val t = System.currentTimeMillis()
        if (t - remindCheckedAt < 15_000L) return
        remindCheckedAt = t
        for (e in Format.dueSoon(home.upcomingEvents(), now, AppSettings.eventRemindMin)) {
            if (!reminded.add(Format.remindKey(e))) continue
            Hub.log("일정 미리 알림: ${Pages.hm(e.start)} 시작")
            home.showMessage(Msg("event|${Format.remindKey(e)}", Format.inMinutes(e.start, now), Pages.hm(e.start), e.title, now))
            wakeInternal(); invalidate()
        }
        if (reminded.size > 300) reminded.clear()
    }

    // ── 배터리 부족 알림: 안경·안경집이 20%, 10% 아래로 내려갈 때 한 번씩(안경 화면 + 폰 알림) ──
    private val glassesBattery = com.cortana.nungil.hud.BatteryWatch()
    private val caseBattery = com.cortana.nungil.hud.BatteryWatch()
    private fun checkBattery() {
        if (!AppSettings.batteryAlert) return
        Power.glasses?.let { g -> if (glassesBattery.check(g.battery, g.charging) != null) alertBattery("안경", g.battery, 2001) }
        Power.case?.let { c -> if (caseBattery.check(c.battery, c.charging) != null) alertBattery("안경집", c.battery, 2002) }
    }
    private fun alertBattery(what: String, level: Int, id: Int) {
        Hub.log("$what 배터리 $level% → 알림")
        home.showMessage(Msg("battery|$what|$level", what, "$level% 남음", "$what 배터리가 $level% 남았습니다. 충전해 주세요.", LocalDateTime.now()))
        wakeInternal(); invalidate()
        com.cortana.nungil.PhoneNotice.show(ctx, id, "$what 배터리 $level%", "충전해 주세요")
    }

    /** 모드마다 마지막으로 보던 화면으로 돌아간다 */
    private val lastScreen = HashMap<Int, Int>()

    fun go(index: Int) = main.post { switchTo(index) }
    lateinit var home: HomeScreen; private set
    fun indexOf(key: String) = modes.indexOfFirst { it.key == key }.coerceAtLeast(0)
    /** 예전 모드 이름으로 부르면 그 카드를 확대해 연다(음악·운전·타이머·번역·녹음) */
    fun setModeKey(key: String) = main.post {
        if (!started) return@post
        wakeInternal(byUser = true)
        if (key == "daily") home.closeAll() else home.openLive(key)
        invalidate()
    }
    /** 폰 앱에서 카드 고르기: zoom이면 확대까지 */
    fun showCard(key: String, zoom: Boolean) = main.post {
        if (!started) return@post
        wakeInternal(byUser = true)
        home.show(key, zoom)
        announce(); invalidate()
    }
    fun setMode(index: Int) = main.post { switchMode(index) }

    private fun switchMode(index: Int) {
        lastActivity = System.currentTimeMillis(); asleep = false; manualOff = false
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

    // ── 화면 켜기·끄기: 두 번 탭으로 직접, 또는 시간이 지나면 저절로(설정은 폰 앱) ──
    private var lastActivity = System.currentTimeMillis()
    var asleep = false; private set
    /**
     * 두 번 탭으로 직접 꺼 둔 상태. 사용자가 다시 켤(두 번 탭이나 아무 터치) 때까지 이어진다:
     * 이동 메뉴의 "항상 켜기"나 꺾을 곳 300m 앞 자동 켜짐으로는 켜지지 않고,
     * 새 메시지·타이머처럼 알릴 일로 켜졌을 때는 PEEK_MS 뒤에 다시 끈다.
     */
    var manualOff = false; private set
    /** 터치로 화면을 켠 때. 바로 뒤따라오는 두 번 탭 이벤트로 다시 꺼지지 않게 한다(탭 → 두 번 탭 순서로 올 때) */
    private var lastUserWakeAt = 0L
    /** 마지막으로 켜기·끄기를 바꾼 때. 같은 두 번 탭이 겹쳐 오면(0.4초 안) 한 번만 친다 */
    private var lastToggleAt = 0L
    private const val PEEK_MS = 20_000L

    fun wake() = main.post { wakeInternal(byUser = true) }
    private fun wakeInternal(byUser: Boolean = false) {
        lastActivity = System.currentTimeMillis()
        if (byUser) manualOff = false
        if (!asleep) return
        if (byUser) lastUserWakeAt = lastActivity
        asleep = false
        invalidate()
    }

    private fun sleepNow() {
        asleep = true
        preview(Pages.blank())
        Renderer.show(Pages.blank())
    }

    /** 두 번 탭: 켜져 있으면 끄고, 꺼져 있으면 켠다 */
    private fun toggleScreen() {
        val now = System.currentTimeMillis()
        if (now - lastToggleAt < 400) return
        if (asleep) { lastToggleAt = now; wakeInternal(byUser = true); Hub.log("두 번 탭: 화면 켬"); return }
        if (now - lastUserWakeAt < 700) return
        lastToggleAt = now
        manualOff = true
        sleepNow()
        Hub.log("두 번 탭: 화면 끔(다시 두 번 탭하거나 터치하면 켜집니다)")
    }

    private fun checkSleep() {
        if (asleep) return
        val now = System.currentTimeMillis()
        // 직접 꺼 둔 동안 알림 때문에 잠깐 켜졌으면 다시 끈다
        if (manualOff) { if (now - lastActivity >= PEEK_MS) sleepNow(); return }
        val sec = AppSettings.screenOffSec
        if (sec <= 0) return
        // 이동 메뉴(고르기·운전·걷기·자전거)에 들어와 있거나 원고를 자동으로 넘기는 중에는 끄지 않는다.
        // 그 상태가 끝난 뒤에는 그때부터 다시 시간을 잰다(끝나자마자 바로 꺼지지 않게)
        if (::home.isInitialized && home.keepAwake()) { lastActivity = now; return }
        if (now - lastActivity < sec * 1000L) return
        sleepNow()
    }

    fun onCommand(c: Command) = main.post {
        if (c == Command.SCREEN) { toggleScreen(); return@post }
        if (c == Command.ASSIST) { Assistant.start("터치 동작"); return@post }   // 비서 부르기: 화면이 꺼져 있어도 바로 듣는다(비서가 화면을 켠다)
        if (asleep) { wakeInternal(byUser = true); return@post } // 꺼져 있을 때 첫 입력은 깨우기만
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

    /** 폰 앱의 안경 화면 미리보기. 폰 앱 화면이 안 보일 때는 만들지 않는다(그림을 글자로 바꾸는 일이라 자주 하면 아깝다) */
    private fun preview(page: Page) { if (Hub.uiVisible) Hub.emit("screenPage", Renderer.previewOf(page) + info()) }

    /** 폰 앱 화면이 다시 보일 때: 그동안 건너뛴 미리보기를 지금 것으로 한 번 보낸다 */
    fun resendPreview() = main.post {
        if (!started) return@post
        if (asleep) preview(Pages.blank()) else invalidate()
    }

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
        preview(page)
        Renderer.show(page)
    }

    private val ticker = object : Runnable {
        override fun run() {
            if (started) {
                val timerTick = TimerStore.check()
                runCatching { checkEventReminders(LocalDateTime.now()) }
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
 * "헤이 이븐" 비서: 듣는 중 → 생각하는 중 → 답(또는 길안내 후보 고르기). 상태는 Assistant가 쥐고 여기서는 그리기와 손짓만 맡는다.
 *  - 듣는 중: 오른쪽 탭 = 들은 데까지 바로 보내기, 왼쪽 탭 = 취소
 *  - 답: 스와이프 = 넘겨 보기, 오른쪽 탭 = 다시 말하기, 왼쪽 탭 = 닫기(가만히 두면 읽을 시간 뒤에 스스로 닫힌다)
 *  - 후보: 스와이프 = 고르기, 오른쪽 탭 = 그곳으로 길안내, 왼쪽 탭 = 취소
 */
class AssistantScreen : Screen {
    override val title = "비서"
    private var page = 0
    private var serial = -1
    private var lastKey = ""
    private val W = Pages.FULL_INNER - 20

    private fun view(): Voice.View {
        if (Assistant.serial != serial) { serial = Assistant.serial; page = 0 }    // 새 내용이면 첫 쪽부터
        val a = Assistant
        val phase = when (a.state) {
            Assistant.State.LISTENING -> Voice.Phase.LISTENING
            Assistant.State.THINKING -> Voice.Phase.THINKING
            Assistant.State.CHOOSE -> Voice.Phase.CHOOSE
            Assistant.State.CONFIRM -> Voice.Phase.CONFIRM
            else -> Voice.Phase.ANSWER
        }
        return Voice.View(phase, if (phase == Voice.Phase.CONFIRM) a.confirmTitle else a.status, a.heard, a.answer, page, a.choices.map { "${it.name}  ${it.address}" }, a.cursor)
    }

    override fun page(now: LocalDateTime): Page {
        val v = view()
        // 바닥 안내 한 줄을 뺀 만큼이 본문
        val s = Voice.screen(v, Pages.FULL_ROWS, W)
        page = page.coerceIn(0, s.pages - 1)
        lastKey = v.copy(page = page).toString()
        return Pages.full("▸ ${s.title}", s.pos, s.lines, s.footer, Power.batts(), ScreenManager.overlay())
    }

    override fun tick(now: LocalDateTime) = view().toString() != lastKey

    override fun onCommand(c: Command): Boolean {
        when (Assistant.state) {
            Assistant.State.LISTENING -> when (c) {
                Command.SELECT, Command.TOGGLE -> Assistant.sendNow()
                Command.BACK -> Assistant.close()
                else -> {}
            }
            Assistant.State.THINKING -> if (c == Command.BACK) Assistant.close()
            Assistant.State.ANSWER -> when (c) {
                Command.NEXT -> { page++; Assistant.touch() }
                Command.PREV -> { page = maxOf(0, page - 1); Assistant.touch() }
                Command.SELECT, Command.TOGGLE -> Assistant.start("다시 말하기")
                Command.BACK -> Assistant.close()
                else -> {}
            }
            Assistant.State.CHOOSE -> when (c) {
                Command.NEXT -> Assistant.move(1)
                Command.PREV -> Assistant.move(-1)
                Command.SELECT, Command.TOGGLE -> Assistant.pick()
                Command.BACK -> Assistant.close()
                else -> {}
            }
            Assistant.State.CONFIRM -> when (c) {
                Command.SELECT, Command.TOGGLE -> Assistant.confirm()
                Command.NEXT, Command.PREV -> Assistant.redo()
                Command.BACK -> Assistant.close()
                else -> {}
            }
            Assistant.State.IDLE -> {}
        }
        return true
    }
}

/**
 * 홈(일상 모드): 왼쪽 시계·지역·기온은 그대로, 오른쪽 카드가 돈다(제목 줄 오른쪽 끝 "3/9" = 위치).
 * 카드: 일정 / 할 일 / 메시지 / 음악 / 이동 / 타이머 / 번역 / 녹음 / 텔레프롬프터
 * 카드 모양(머리 그림 + 제목·요약, 항목 왼쪽·값 오른쪽)은 hud/Cards가 만든다.
 *  - 홈: 스와이프 = 카드 넘기기, 오른쪽 탭 = 카드 확대(들어가기), 왼쪽 탭 = 첫 카드로
 *  - 확대: 스와이프 = 항목 고르기, 오른쪽 탭 = 자세히(또는 실행), 왼쪽 탭 = 나오기
 *  - 자세히: 스와이프 = 쪽 넘기기, 오른쪽 탭 = (있으면) 실행, 왼쪽 탭 = 나오기
 * 두 번 탭은 화면 켜기·끄기(ScreenManager가 먼저 처리한다). 리모컨의 "확대 ↔ 일상" 버튼은 ZOOM.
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
    /** panel = 홈에 보이는 카드. live가 있으면 확대 = 그 화면, 없으면 확대 = 목록 */
    private class Card(val key: String, val panel: Pages.Panel, val live: String? = null, val items: () -> List<Item> = { emptyList() }) {
        /** 확대한 목록 화면의 제목 */
        val title get() = "◆ ${panel.title}"
    }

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
    /** 일정 미리 알림·배터리 알림도 같은 판을 쓴다(이름표 앞머리로 가른다) */
    private fun Msg.asNotice() = Pages.Notice(app, sender, text, when {
        key.startsWith("event|") -> "일정"
        key.startsWith("battery|") -> "배터리"
        else -> "새 메시지"
    })
    /** 메시지 자세히. 알림에 답장 길이 있으면 오른쪽 탭으로 말로 답장한다(받아쓴 글을 확인한 뒤에 보낸다) */
    private fun messageDetail(m: Msg): DetailLevel {
        val title = "${m.app} · ${m.sender}"; val body = "${Format.ago(m.time, LocalDateTime.now())}\n\n${m.text}"
        return if (com.cortana.nungil.data.ReplyStore.canReply(m.key)) detail(title, body, onTap = { Assistant.startReply(m.key, m.app, m.sender) }, tapHint = "오른쪽 탭: 말로 답장")
        else detail(title, body)
    }

    /** 이동 메뉴에 속한 화면(운전, 걷기·자전거) */
    private val moveLives = setOf("drive", "activity")

    /**
     * 화면을 끄면 안 되는 상태:
     *  - 원고를 자동으로 넘기는 중
     *  - 이동 메뉴(고르기·운전·걷기·자전거)에 들어와 있을 때(폰 앱 설정 "이동 중에는 항상 켜기", 기본 켜짐)
     */
    fun keepAwake(): Boolean {
        val top = stack.lastOrNull() ?: return false
        if (top is LiveLevel && top.key == "assistant") return true     // 비서는 답을 읽을 시간이 지나면 스스로 닫는다
        if (top is PrompterLevel && top.auto) return true
        return AppSettings.keepOnDriving && stack.any { it is ChooserLevel || (it is LiveLevel && it.key in moveLives) }
    }

    /** 한동안 입력이 없어도 일상으로 돌아가지 않고 계속 띄워 두는 화면 */
    private fun stays(l: Level): Boolean = when (l) {
        is LiveLevel -> l.key in setOf("drive", "translate", "record", "music", "activity", "assistant")
        is PrompterLevel -> l.auto
        is ChooserLevel -> AppSettings.keepOnDriving
        else -> false
    }

    val level: String get() = when (val t = stack.lastOrNull()) {
        null -> "home"; is ListLevel -> "list"; is DetailLevel -> "detail"; is PrompterLevel -> "prompter"; is LiveLevel -> "live:${t.key}"; is ChooserLevel -> "chooser"
    }
    fun isLive(key: String) = stack.any { it is LiveLevel && it.key == key }
    /** 스스로 운전 화면으로 바꿔도 되는지: 번역·녹음·텔레프롬프터처럼 하던 일이 끊기는 화면을 보고 있으면 바꾸지 않는다 */
    fun mayOpenDriveBySelf() = !isLive("drive") && stack.none { (it is LiveLevel && it.key in setOf("translate", "record")) || it is PrompterLevel }

    private fun enterLive(key: String) {
        val sc = lives[key] ?: return
        when (key) {
            "drive" -> DriveSource.start()
            "activity" -> if (DriveSource.destination != null && DriveSource.travelMode != DriveSource.TravelMode.CAR) DriveSource.start()
            "translate" -> TranslateSession.start()
        }
        sc.onEnter()
        liveCard[key]?.let { cardKey = it }
        stack += LiveLevel(key, sc)
    }

    private fun leave(l: Level) {
        if (l !is LiveLevel) return
        when (l.key) {
            "assistant" -> Assistant.close(silent = true)
            "drive", "activity" -> if (DriveSource.destination == null && !DriveSource.tmapActive && !isLive("drive") && !isLive("activity")) DriveSource.stop()
            "translate" -> TranslateSession.stop()
        }
    }

    fun closeAll() { while (stack.isNotEmpty()) pop() }

    // ── "헤이 이븐" 비서: 하던 화면을 닫지 않고 그 위에 얹는다. 끝나면 걷어 내고 하던 화면으로 돌아간다 ──
    private val assistant = AssistantScreen()
    fun openAssistant() {
        if (stack.none { it is LiveLevel && it.key == "assistant" }) stack += LiveLevel("assistant", assistant)
        lastInput = System.currentTimeMillis()
    }
    fun closeAssistant() { stack.removeAll { it is LiveLevel && it.key == "assistant" } }
    /** 일정을 새로 넣었을 때: 10분마다 읽는 오늘 일정을 지금 다시 읽는다 */
    fun refreshEventsNow() = refreshEvents(true)
    fun openLive(key: String) { closeAll(); enterLive(key); lastInput = System.currentTimeMillis() }
    fun show(key: String, zoom: Boolean) {
        closeAll(); cardKey = key; lastInput = System.currentTimeMillis()
        if (zoom) zoomCard(cards(LocalDateTime.now()).firstOrNull { it.key == key } ?: return)
    }

    private fun zoomCard(c: Card) {
        refreshEvents(true)
        if (c.key == "move") {
            when {
                ActivityTracker.active || (DriveSource.destination != null && DriveSource.travelMode != DriveSource.TravelMode.CAR) -> enterLive("activity")
                DriveSource.destination != null || DriveSource.tmapActive -> enterLive("drive")
                else -> stack += ChooserLevel()
            }
            return
        }
        val live = c.live
        if (live != null) enterLive(live) else stack += ListLevel(c.key)
    }
    private var events: List<CalEvent> = emptyList()
    private var tomorrow: List<CalEvent> = emptyList()
    private var eventsAt = 0L
    private var lastSig = ""
    /** 오늘과 내일 일정(미리 알림이 본다. 자정 직후에 시작하는 것까지 놓치지 않게 내일 것도 함께) */
    fun upcomingEvents(): List<CalEvent> = events + tomorrow
    private val W_FULL = Pages.FULL_INNER - 20

    private fun refreshEvents(force: Boolean = false) {
        val t = System.currentTimeMillis()
        if (!force && t - eventsAt < 10 * 60_000) return
        eventsAt = t
        events = CalendarSource.today(ctx)
        tomorrow = CalendarSource.day(ctx, java.time.LocalDate.now().plusDays(1))
    }

    override fun onEnter() { refreshEvents(true) }

    private fun pop() { if (stack.isNotEmpty()) leave(stack.removeAt(stack.size - 1)) }

    private fun detail(title: String, text: String, onTap: (() -> Unit)? = null, tapHint: String = "") =
        DetailLevel(title, text.split('\n').flatMap { if (it.isBlank()) listOf("") else Layout.wrap(it, W_FULL) }, onTap, tapHint)

    // ── 카드 9개(늘 같은 순서) ──
    private fun cards(now: LocalDateTime): List<Card> {
        val open = Format.sortTodos(Todos.list(ctx)).filter { !it.done }
        val np = MediaWatcher.nowPlaying()?.takeIf { it.title.isNotBlank() }
        val lyric = np?.let { MediaWatcher.lyrics?.let { ls -> ls.getOrNull(Lrc.indexAt(ls, it.positionMs))?.text } }
        val tr = TranslateSession
        return listOf(
            Card("events", Cards.events(now, events, tomorrow)) {
                val next = tomorrow.sortedWith(compareBy<CalEvent> { !it.allDay }.thenBy { it.start }).map { e -> "내일 ${if (e.allDay) "종일" else Pages.hm(e.start)}  ${e.title}" }
                (Pages.eventLines(now.withHour(0).withMinute(0), events).ifEmpty { listOf("오늘 일정 없음") } + next).map { l -> Item(l, open = { detail("일정", l) }) }
            },
            Card("todos", Cards.todos(now.toLocalDate(), open)) {
                Format.sortTodos(Todos.list(ctx)).take(40).map { t ->
                    Item("${Pages.todoMark(t, LocalDateTime.now().toLocalDate())} ${t.title}", open = {
                        detail("할 일", listOfNotNull(t.title, t.due?.let { "마감 $it" }, if (t.done) "끝남" else "할 일").joinToString("\n"),
                            onTap = { Todos.toggle(ctx, t.id) }, tapHint = if (t.done) "탭: 되돌리기" else "탭: 끝냄으로")
                    })
                }
            },
            Card("messages", Cards.messages(MessageStore.counts, MessageStore.recent())) {
                MessageStore.recent().take(40).map { m ->
                    Item("${m.app} ${m.sender}: ${m.text}", open = { detail("${m.app} · ${m.sender}", "${Format.ago(m.time, LocalDateTime.now())}\n\n${m.text}") })
                }.ifEmpty { listOf(Item("새 메시지 없음")) }
            },
            Card("music", Cards.music(np, lyric), live = "music"),
            Card("move", movePanel(now)),
            Card("timer", Cards.timer(TimerStore.totalMs, TimerStore.remainMs(), TimerStore.running, TimerStore.finished, TimerStore.label), live = "timer"),
            Card("translate", Cards.translate(
                TranslateSession.LANGS[tr.src] ?: tr.src, TranslateSession.LANGS[tr.dst] ?: tr.dst, tr.running, tr.paused,
                tr.lines.lastOrNull()?.let { it.refined ?: it.quick },
            ), live = "translate"),
            Card("record", Cards.record(
                Recorder.running, Recorder.elapsedMs(), Recorder.METHOD_NAMES[Recorder.method] ?: "", Recorder.useGlasses, Recorder.recent.lastOrNull(),
            ), live = "record") { recordItems() },
            Card("prompter", Cards.prompter(Scripts.list().map { it.first })) {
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

    /** 이동 카드: 길안내 중이면 목적지·다음 안내·남은 거리와 시간, 걷기·자전거 기록 중이면 그 기록, 그리고 오늘 걸음 */
    private fun movePanel(now: LocalDateTime): Pages.Panel {
        val d = if (DriveSource.destination != null || DriveSource.tmapActive) DriveSource.snapshot(now) else null
        val a = ActivityTracker.kind?.let { Cards.Activity(it.title, ActivityTracker.elapsedMs(), ActivityTracker.distanceM, ActivityTracker.paceText()) }
        return Cards.move(d, a, ActivityTracker.stepsToday)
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
        // 방금 온 메시지: 홈과 운전·이동 길안내 화면은 그 화면 안에서 보여 주고(글만 바뀜), 나머지 화면에서는 잠깐 화면 전체로 띄운다
        val n = activeNotice()
        val drive = stack.lastOrNull().let { it is LiveLevel && it.key == "drive" }
        val actNav = stack.lastOrNull().let { it is LiveLevel && it.key == "activity" } && DriveSource.travelMode != DriveSource.TravelMode.CAR && DriveSource.destination != null
        (lives["drive"] as? DriveScreen)?.notice = if (drive) n?.asNotice() else null
        (lives["activity"] as? ActivityScreen)?.notice = if (actNav) n?.asNotice() else null
        if (n != null && stack.isNotEmpty() && !drive && !actNav) return "notice|${n.key}|${n.text}|$ov" to Pages.noticePage(n.asNotice(), bat, ov)
        when (val top = stack.lastOrNull()) {
            null -> {
                val cs = cards(now); val i = current(cs); cardKey = cs[i].key
                val panel = if (n != null) Pages.noticePanel(n.asNotice()) else cs[i].panel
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
        // 안경 화면이 꺼져 있으면 바뀌었는지 볼 필요가 없다(켤 때 새로 그린다) → 0.5초마다 화면을 만들어 보는 일을 쉰다
        if (ScreenManager.asleep) return false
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
                // 먼저 이 화면을 닫고 나서 한다(하는 일이 다른 화면을 얹을 수 있다: 말로 답장)
                Command.SELECT -> { val f = top.onTap; pop(); f?.invoke(); true }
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
                // 비서 화면: 왼쪽 탭도 비서가 받는다(취소·닫기). 닫히면 비서가 알려 와서 이 단계를 걷어 낸다
                if (top.key == "assistant") return top.screen.onCommand(c)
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

/** 걷기·자전거 기록 및 길안내 화면(일상 모양, 시계 자리에 거리). 오른쪽 탭 = 기록 끝내기(또는 주소 갱신) */
class ActivityScreen : Screen {
    override val title = "걷기·자전거"
    private var lastKey = ""
    /** 방금 온 메시지(홈 화면이 넣어 준다). 길안내 중일 때 목적지·하단 줄만 잠깐 빌린다 */
    var notice: Pages.Notice? = null
    private fun activeNav(now: LocalDateTime): Pages.Drive? =
        if (DriveSource.travelMode != DriveSource.TravelMode.CAR) DriveSource.snapshot(now).takeIf { it.destination != null } else null
    private fun key(now: LocalDateTime) =
        "${now.minute}|${ActivityTracker.elapsedMs() / 1000}|${ActivityTracker.distanceM.toInt()}|${ActivityTracker.stepsToday}|${ActivityTracker.active}|${activeNav(now).hashCode()}|${notice.hashCode()}"
    override fun page(now: LocalDateTime): Page {
        lastKey = key(now)
        val a = ActivityTracker
        val nav = activeNav(now)
        val kindTitle = a.kind?.title ?: nav?.modeTitle ?: "끝남"
        val m = Pages.Move(kindTitle, a.elapsedMs(), a.distanceM, a.paceText(), a.sessionSteps(), a.stepsToday, a.speedKmh)
        return Pages.moveHome(now, m, Power.batts(), ScreenManager.overlay(), Env.weather(), nav, notice)
    }
    override fun tick(now: LocalDateTime) = key(now) != lastKey
    override fun onCommand(c: Command): Boolean = when (c) {
        Command.SELECT -> {
            if (ActivityTracker.active) ActivityTracker.stop()
            else if (DriveSource.destination != null && DriveSource.travelMode != DriveSource.TravelMode.CAR) DriveSource.refreshAddress(true)
            true
        }
        else -> false
    }
}
