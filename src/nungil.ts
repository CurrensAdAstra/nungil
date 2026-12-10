// Kotlin 플러그인(NungilPlugin.kt)의 TS 쪽 선언.
import { registerPlugin, type PermissionState, type PluginListenerHandle } from '@capacitor/core'

export type GlassesStatus = 'IDLE' | 'SCANNING' | 'CONNECTING' | 'PRELUDE' | 'READY' | 'DISCONNECTED' | 'FAILED'
export type Command = 'NEXT' | 'PREV' | 'SELECT' | 'BACK' | 'HOME' | 'MODE_PREV' | 'CYCLE' | 'ZOOM' | 'TOGGLE' | 'SCREEN' | 'ASSIST' | 'NONE'
export type PermAlias = 'ble' | 'location' | 'notifications' | 'microphone' | 'calendar' | 'calendarWrite' | 'activity'

export interface GlassesEvent {
  kind: 'list' | 'text' | 'sys' | 'private' | 'ack' | 'unknown'
  arm: 'L' | 'R'
  type?: number
  source?: number
  container?: string
  index?: number
  item?: string
  hex?: string
  /** kind = 'unknown'(다른 서비스의 신호)일 때: 어느 서비스인지, 뜻을 푼 글, 풀었는지 */
  sid?: number
  flag?: number
  service?: string
  text?: string
  known?: boolean
}

export interface KeyInfo { code: number; name: string; device: string; down: boolean; command: Command }

export interface SttProbeResult {
  services: string[]
  available: boolean
  onDeviceAvailable: boolean
  koInstalledOnDevice?: boolean
  koSupportedOnDevice?: boolean
  koPending?: boolean
  supportCheckError?: number
  sdk: number
  model: string
}

export interface TodoItem { id: string; title: string; done: boolean; due: string }

export interface SttEvent { phase: string; engine?: string; text?: string; message?: string; code?: number; ms?: number; bytes?: number; seconds?: number; peakDb?: number }

export interface PageText { x: number; y: number; w: number; h: number; text: string; border: number; radius: number; padding: number }
export interface PageImage { x: number; y: number; w: number; h: number; data: string }
export interface ModeInfo { key: string; title: string; screens: string[] }
export interface ScreenInfo { mode: number; index: number; title: string; asleep?: boolean; modes: ModeInfo[]; card?: string; level?: string }
export interface PagePreview extends ScreenInfo { texts: PageText[]; images: PageImage[] }
export interface GestureMap { gesture: string; command: Command }
export interface TimerState { label: string; totalMs: number; remainMs: number; running: boolean; finished: boolean; endAt?: number | null }
export interface TranslateState {
  running: boolean; paused: boolean; status: string; src: string; dst: string; partial: string; partialQuick: string; refine: boolean
  lines: { source: string; quick: string; refined?: string | null }[]
}
export interface RecorderState {
  running: boolean; method: 'audio' | 'both' | 'text'; mic: 'glasses' | 'phone'; elapsedMs: number
  audioFile?: string | null; noteFile?: string | null; partial: string; status: string; recent: string[]; receiving: boolean; levelDb: number
}
export interface NoteItem { name: string; kind: 'audio' | 'note'; bytes: number; modified: number; seconds?: number | null; preview?: string | null }
export interface ChatGptState { signedIn: boolean; email: string; model: string; models: string[]; modelsLoaded?: boolean; serverCount?: number; warning?: string | null }
export interface GTasksState { connected: boolean; listId: string; lists: { id: string; title: string }[]; count: number; lastSync?: number | null; error?: string | null }
export interface AsrModels {
  models: { id: string; lang: string; title: string; speed?: string; kind?: string; downloadMb: number; diskMb: number; installed: boolean }[]
  selected?: string
  downloading?: string | null; progress: number; error?: string | null
}
/** 폰 안 LLM: 이 폰에서 돌릴 수 있는지, 말을 푸는 곳, 모델 받기 상태 */
export type AssistEngine = 'auto' | 'local' | 'chatgpt'
export interface LlmState {
  supported: boolean; reason?: string | null; engine: AssistEngine
  selected: string; loaded: string; busy: boolean
  models: { id: string; title: string; note: string; mb: number; installed: boolean; partMb: number; license: string; credit: string }[]
  downloading?: string | null; progress: number; phase?: string; error?: string | null
  lastMs: number; lastOut: string
}
export interface KeyBinding { code: number; name: string; command: Command }
export interface Settings {
  tmapKeySet: boolean; tmapKeyTail: string; mode: number; addressEveryMin: number
  screenOffSec: number; keepOnDriving: boolean; wakeOnMessage: boolean; followTmap: boolean; gestures: GestureMap[]
  /** "헤이 이븐" 받기 / 실험: Even AI 화면에 질문·답 보내 보기 / 말로 추가한 일정을 넣을 캘린더("0" = 알아서) */
  heyEven: boolean; heyEvenStock: boolean; eventCalendar: string
  /** 헤이 이븐이 말을 푸는 곳 / 폰 안 LLM 모델 */
  assistEngine: AssistEngine; llmModel: string
  /** 앱을 열면 자동 연결 / 폰을 켜면 자동 연결 / 지난번에 연결해 둔 상태였는지 / 일정 미리 알림(분, 0 = 끔) / 배터리 부족 알림 */
  autoConnect: boolean; connectOnBoot: boolean; wantConnected: boolean; eventRemindMin: number; batteryAlert: boolean
  hour24: boolean; mutedApps: string[]; apps: string[]; quietStart: number; quietEnd: number
  transSrc: string; transDst: string; openAiKeySet: boolean; openAiKeyTail: string; openAiModel: string
  prompterSec: number; homeReturnSec: number; ignoreGlassesMediaKeys: boolean
  sttEngine: string; sherpaModel?: string; sttServices?: { id: string; title: string }[]; sttFix: boolean; captureOff: boolean
  micRecord: 'glasses' | 'phone'; micTranslate: 'glasses' | 'phone'; recMethod: 'audio' | 'both' | 'text'; recLang: string
}
export interface Power {
  phone?: number | null; phoneCharging?: boolean; glasses?: number | null; glassesCharging?: boolean | null
  case?: number | null; caseCharging?: boolean | null; caseAt?: number | null; glassesInCase?: boolean | null; fw?: string | null
  brightness?: number | null; brightnessAuto?: boolean | null; headUp?: boolean | null; headUpAngle?: number | null; wearDetect?: boolean | null; silent?: boolean | null
}
export interface Place { name: string; address: string; lat: number; lon: number }
/** 앱에 저장해 둔 안경 다리 하나: 주소 끝자리와 폰 블루투스 등록(본딩) 여부 */
export interface PairSide { tail: string; bonded: boolean; bonding: boolean }
export interface PairInfo { left?: PairSide | null; right?: PairSide | null }
/** "헤이 이븐" 비서의 지금 상태 */
export interface AssistantState {
  state: 'IDLE' | 'LISTENING' | 'THINKING' | 'ANSWER' | 'CHOOSE' | 'CONFIRM'
  status: string
  /** 받아쓴 말 */
  heard: string
  answer: string
  choices: { name: string; address: string }[]
  cursor: number
  /** 눈길 화면이 안경의 다른 화면(Even AI 등)에 덮여 있는지 */
  covered: boolean
  aiOpen: boolean
}
/** 일정을 넣을 수 있는 폰 캘린더 */
export interface CalendarList { allowed: boolean; selected: string; items: { id: string; name: string; account: string }[] }

export type TravelMode = 'car' | 'walk' | 'bike'

export interface EnvState {
  region?: string | null; tempC?: number | null; sky?: string | null; code?: number | null
  rain?: string | null; rainDetail?: string | null; line?: string | null
}

export interface ActivityState {
  stepsToday?: number | null; kind?: 'WALK' | 'BIKE' | null; elapsedMs: number; distanceM: number
  pace?: string | null; sessionSteps?: number | null; lastSession?: string | null
}

export interface DriveState {
  running: boolean; speed?: number | null; address?: string | null; destination?: string | null
  next?: string | null; nextDist?: number | null; eta?: string | null; remainKm?: number | null; error?: string | null
  tmap?: string[] | null
  /** 눈길 길안내 중인지, 그 목적지의 주소, 이동 수단 */
  navigating?: boolean; destAddress?: string | null; travelMode?: TravelMode
  /**
   * TMAP 앱 길안내 따라가기. tmapDest = TMAP 알림에서 읽은 목적지 이름(길안내 중일 때만).
   * tmapFollow: '' 하지 않음 · searching 찾는 중 · following 따라 안내 중 · choose 후보에서 골라야 함 · notfound 못 찾음 ·
   * failed 검색 실패 · nokey TMAP 키 없음 · stopped 안내를 끝냄 · arrived 도착
   */
  tmapDest?: string | null; tmapFollow?: string; followingTmap?: boolean; followTmapOn?: boolean; tmapChoices?: Place[]
}

export interface NungilPlugin {
  checkPermissions(): Promise<Record<PermAlias, PermissionState>>
  requestPermissions(opts: { permissions: PermAlias[] }): Promise<Record<PermAlias, PermissionState>>

  connect(): Promise<void>
  disconnect(): Promise<void>
  status(): Promise<{ status: GlassesStatus }>
  /** 폰 블루투스 등록 상태 보기. action=pair 면 앱에 저장된 안경을 폰에 다시 등록 */
  glassesPair(opts: { action?: 'get' | 'pair' }): Promise<PairInfo>
  showText(opts: { text: string }): Promise<void>
  updateText(opts: { text: string }): Promise<void>
  setRawLog(opts: { enabled: boolean }): Promise<void>
  setMic(opts: { on: boolean }): Promise<void>

  remoteStatus(): Promise<{ enabled: boolean; running: boolean; consume: boolean }>
  openAccessibilitySettings(): Promise<void>
  setConsumeKeys(opts: { enabled: boolean }): Promise<void>
  keyHistory(): Promise<{ lines: string[] }>
  clearKeyHistory(): Promise<void>

  notifAccess(): Promise<{ granted: boolean }>
  openNotificationAccess(): Promise<void>
  screenGo(opts: { index: number }): Promise<void>
  screenRefresh(): Promise<void>
  setMode(opts: { index: number }): Promise<void>
  showCard(opts: { key: string; zoom?: boolean }): Promise<void>
  screenInfo(): Promise<ScreenInfo>
  settingsGet(): Promise<Settings>
  settingsSet(opts: {
    tmapKey?: string; addressEveryMin?: number; screenOffSec?: number; keepOnDriving?: boolean; wakeOnMessage?: boolean; followTmap?: boolean
    heyEven?: boolean; heyEvenStock?: boolean; eventCalendar?: string; assistEngine?: AssistEngine
    autoConnect?: boolean; connectOnBoot?: boolean; eventRemindMin?: number; batteryAlert?: boolean
    gesture?: string; command?: Command; resetGestures?: boolean
    hour24?: boolean; mutedApps?: string; quietStart?: number; quietEnd?: number; openAiKey?: string; openAiModel?: string
    micRecord?: string; micTranslate?: string; recMethod?: string; recLang?: string
    prompterSec?: number; homeReturnSec?: number; ignoreGlassesMediaKeys?: boolean; sttEngine?: string; sherpaModel?: string; sttFix?: boolean; simpleGestures?: boolean; captureOff?: boolean
  }): Promise<Settings>
  settingsExport(opts?: { action?: 'share'; includeKeys?: boolean }): Promise<{ json?: string; name?: string }>
  settingsImport(opts: { json: string }): Promise<{ count: number; settings: Settings }>
  power(): Promise<Power>
  glassesSet(opts: { kind: string; on: boolean; value?: number }): Promise<void>
  timer(opts: { action?: 'get' | 'set' | 'start' | 'pause' | 'toggle' | 'reset' | 'dismiss' | 'add' | 'until'; seconds?: number; hour?: number; minute?: number; label?: string; show?: boolean }): Promise<TimerState>
  exactAlarm(opts: { open?: boolean }): Promise<{ granted: boolean }>
  translate(opts: { action?: 'get' | 'start' | 'stop' | 'pause' | 'swap' | 'clear' | 'langs'; src?: string; dst?: string }): Promise<TranslateState>
  recorder(opts: { action?: 'get' | 'start' | 'stop' | 'toggle' | 'mark' | 'show' }): Promise<RecorderState>
  notes(): Promise<{ items: NoteItem[] }>
  noteRead(opts: { name: string }): Promise<{ name: string; text: string }>
  noteDelete(opts: { name: string }): Promise<void>
  noteShare(opts: { name: string }): Promise<void>
  noteTidy(opts: { name: string }): Promise<void>
  chatgpt(opts: { action?: 'get' | 'signIn' | 'signOut' | 'models' | 'model' | 'test'; model?: string }): Promise<ChatGptState & { text?: string }>
  gtasks(opts: { action?: 'get' | 'connect' | 'disconnect' | 'sync' | 'list'; id?: string }): Promise<GTasksState>
  asrModels(opts: { action?: 'get' | 'download' | 'cancel' | 'delete' | 'select'; id?: string }): Promise<AsrModels>
  llm(opts: { action?: 'get' | 'download' | 'cancel' | 'delete' | 'select' | 'unload'; id?: string }): Promise<LlmState>
  activity(opts: { action?: 'get' | 'walk' | 'bike' | 'stop' | 'steps'; show?: boolean }): Promise<ActivityState>
  env(): Promise<EnvState>
  scripts(opts: { action?: 'list' | 'save' | 'delete'; name?: string; text?: string }): Promise<{ items: { name: string; text: string }[] }>
  music(opts: { action?: 'get' | 'play' | 'next' | 'prev' | 'openYt' | 'rescan' }): Promise<{ title?: string | null; artist?: string | null; playing?: boolean | null; app?: string | null }>
  keyMapGet(): Promise<{ keys: KeyBinding[]; learning?: Command | null }>
  keyLearn(opts: { command?: Command }): Promise<void>
  keyForget(opts: { code: number }): Promise<void>
  keyReset(): Promise<void>
  navSearch(opts: { query: string }): Promise<{ items: Place[] }>
  navGo(opts: Place & { mode?: TravelMode }): Promise<void>
  navCancel(): Promise<void>
  /** TMAP 앱 목적지의 장소를 후보에서 고른다(기억해 두고 그곳으로 안내) */
  navTmapPick(opts: Place): Promise<void>
  /** "다른 곳이에요": 기억해 둔 곳을 지우고 후보를 다시 받는다 */
  navTmapRechoose(): Promise<void>
  /** 끝냈던 TMAP 따라가기를 다시 시작 */
  navTmapFollow(): Promise<void>
  /** 폰에 쌓아 둔 최근 로그(오래된 것부터) */
  logRecent(opts: { n?: number }): Promise<{ lines: { t: number; line: string }[] }>
  /** share = 파일로 만들어 다른 앱으로 보내기, clear = 지우기, 없으면 글로 돌려준다(복사용) */
  logExport(opts: { action?: 'share' | 'clear' }): Promise<{ text?: string }>
  /** "헤이 이븐" 비서: listen = 듣기 시작, ask = text를 말 대신 글로 시키기, cancel = 그만두기. action이 없으면 상태만 */
  assistant(opts: { action?: 'listen' | 'ask' | 'cancel'; text?: string }): Promise<AssistantState>
  calendars(): Promise<CalendarList>
  driveState(): Promise<DriveState>
  todoList(): Promise<{ todos: TodoItem[] }>
  todoAdd(opts: { title: string; due?: string }): Promise<void>
  todoToggle(opts: { id: string }): Promise<void>
  todoDelete(opts: { id: string }): Promise<void>

  sttProbe(): Promise<SttProbeResult>
  sttDownloadKorean(): Promise<void>
  sttRecord(opts: { seconds: number }): Promise<void>
  sttRecognize(opts: { engine: string }): Promise<void>
  sttPlayback(): Promise<void>
  sttDirect(): Promise<void>

  addListener(e: 'status', fn: (d: { status: GlassesStatus; detail: string }) => void): Promise<PluginListenerHandle>
  addListener(e: 'glasses', fn: (d: GlassesEvent) => void): Promise<PluginListenerHandle>
  addListener(e: 'command', fn: (d: { command: Command; from: 'glasses' | 'remote' }) => void): Promise<PluginListenerHandle>
  addListener(e: 'key', fn: (d: KeyInfo) => void): Promise<PluginListenerHandle>
  addListener(e: 'raw', fn: (d: { arm: string; sid: number; flag: number; hex: string }) => void): Promise<PluginListenerHandle>
  addListener(e: 'render', fn: (d: { arm: string; bytes: number }) => void): Promise<PluginListenerHandle>
  addListener(e: 'stt', fn: (d: SttEvent) => void): Promise<PluginListenerHandle>
  addListener(e: 'screenText', fn: (d: { text: string; title: string }) => void): Promise<PluginListenerHandle>
  addListener(e: 'screen', fn: (d: ScreenInfo) => void): Promise<PluginListenerHandle>
  addListener(e: 'screenPage', fn: (d: PagePreview) => void): Promise<PluginListenerHandle>
  addListener(e: 'asrModels', fn: (d: AsrModels) => void): Promise<PluginListenerHandle>
  addListener(e: 'llm', fn: (d: LlmState) => void): Promise<PluginListenerHandle>
  addListener(e: 'gesture', fn: (d: { gesture: string; command: Command; kind?: string }) => void): Promise<PluginListenerHandle>
  addListener(e: 'recorder', fn: (d: RecorderState) => void): Promise<PluginListenerHandle>
  addListener(e: 'chatgpt', fn: (d: ChatGptState) => void): Promise<PluginListenerHandle>
  addListener(e: 'gtasks', fn: (d: GTasksState) => void): Promise<PluginListenerHandle>
  addListener(e: 'translate', fn: (d: TranslateState) => void): Promise<PluginListenerHandle>
  addListener(e: 'timer', fn: (d: TimerState) => void): Promise<PluginListenerHandle>
  addListener(e: 'keyLearned', fn: (d: { code: number; name: string; command: Command }) => void): Promise<PluginListenerHandle>
  addListener(e: 'power', fn: (d: Power) => void): Promise<PluginListenerHandle>
  addListener(e: 'drive', fn: (d: DriveState) => void): Promise<PluginListenerHandle>
  addListener(e: 'env', fn: (d: EnvState) => void): Promise<PluginListenerHandle>
  addListener(e: 'activity', fn: (d: ActivityState) => void): Promise<PluginListenerHandle>
  addListener(e: 'assistant', fn: (d: AssistantState) => void): Promise<PluginListenerHandle>
  addListener(e: 'counts', fn: (d: Record<string, number>) => void): Promise<PluginListenerHandle>
  addListener(e: 'message', fn: (d: { app: string; sender: string; text: string }) => void): Promise<PluginListenerHandle>
  addListener(e: 'log', fn: (d: { line: string; t: number }) => void): Promise<PluginListenerHandle>
  addListener(e: 'pair', fn: (d: PairInfo) => void): Promise<PluginListenerHandle>
}

export const Nungil = registerPlugin<NungilPlugin>('Nungil')

export const EVENT_NAMES: Record<number, string> = {
  0: '탭', 1: '위로 스와이프', 2: '아래로 스와이프', 3: '두 번 탭', 4: '화면 진입', 5: '화면 나감',
  6: '비정상 종료', 7: '시스템 종료', 8: 'IMU', 9: '길게 누름', 10: '길게 누름 뗌',
}
export const SOURCE_NAMES: Record<number, string> = { 0: '?', 1: '오른쪽 다리', 2: '반지', 3: '왼쪽 다리' }

export const GESTURE_NAMES: Record<string, string> = {
  R_TAP: '오른쪽 다리 탭', L_TAP: '왼쪽 다리 탭',
  R_UP: '오른쪽 위로 스와이프', R_DOWN: '오른쪽 아래로 스와이프',
  L_UP: '왼쪽 위로 스와이프', L_DOWN: '왼쪽 아래로 스와이프',
  ANY_TAP: '탭(쪽 모름)', ANY_UP: '위로 스와이프(쪽 모름)', ANY_DOWN: '아래로 스와이프(쪽 모름)', DOUBLE: '두 번 탭', LONG: '길게 누름',
}
export const COMMAND_NAMES: Record<Command, string> = {
  SELECT: '선택·내용 보기', BACK: '뒤로·다음 화면', PREV: '위로', NEXT: '아래로',
  HOME: '다음 모드', MODE_PREV: '이전 모드', CYCLE: '다음 화면(끝나면 다음 모드)', ZOOM: '확대 ↔ 일상', TOGGLE: '재생·멈춤', SCREEN: '화면 켜기·끄기', ASSIST: '비서 부르기(헤이 이븐)', NONE: '안 씀',
}
