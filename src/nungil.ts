// Kotlin 플러그인(NungilPlugin.kt)의 TS 쪽 선언.
import { registerPlugin, type PermissionState, type PluginListenerHandle } from '@capacitor/core'

export type GlassesStatus = 'IDLE' | 'SCANNING' | 'CONNECTING' | 'PRELUDE' | 'READY' | 'DISCONNECTED' | 'FAILED'
export type Command = 'NEXT' | 'PREV' | 'SELECT' | 'BACK' | 'HOME' | 'MODE_PREV' | 'CYCLE' | 'ZOOM' | 'TOGGLE' | 'NONE'
export type PermAlias = 'ble' | 'location' | 'notifications' | 'microphone' | 'calendar' | 'activity'

export interface GlassesEvent {
  kind: 'list' | 'text' | 'sys' | 'private' | 'ack' | 'unknown'
  arm: 'L' | 'R'
  type?: number
  source?: number
  container?: string
  index?: number
  item?: string
  hex?: string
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
export interface ChatGptState { signedIn: boolean; email: string; model: string; models: string[]; warning?: string | null }
export interface GTasksState { connected: boolean; listId: string; lists: { id: string; title: string }[]; count: number; lastSync?: number | null; error?: string | null }
export interface AsrModels {
  models: { id: string; lang: string; title: string; downloadMb: number; diskMb: number; installed: boolean }[]
  downloading?: string | null; progress: number; error?: string | null
}
export interface KeyBinding { code: number; name: string; command: Command }
export interface Settings {
  tmapKeySet: boolean; tmapKeyTail: string; mode: number; addressEveryMin: number
  screenOffSec: number; keepOnDriving: boolean; wakeOnMessage: boolean; gestures: GestureMap[]
  hour24: boolean; mutedApps: string[]; apps: string[]; quietStart: number; quietEnd: number
  transSrc: string; transDst: string; openAiKeySet: boolean; openAiKeyTail: string; openAiModel: string
  prompterSec: number; homeReturnSec: number; ignoreGlassesMediaKeys: boolean
  sttEngine: 'android' | 'android-online' | 'sherpa'; sttFix: boolean; captureOff: boolean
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
export interface DriveState {
  running: boolean; speed?: number | null; address?: string | null; destination?: string | null
  next?: string | null; nextDist?: number | null; eta?: string | null; remainKm?: number | null; error?: string | null
  tmap?: string[] | null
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
    tmapKey?: string; addressEveryMin?: number; screenOffSec?: number; keepOnDriving?: boolean; wakeOnMessage?: boolean
    gesture?: string; command?: Command; resetGestures?: boolean
    hour24?: boolean; mutedApps?: string; quietStart?: number; quietEnd?: number; openAiKey?: string; openAiModel?: string
    micRecord?: string; micTranslate?: string; recMethod?: string; recLang?: string
    prompterSec?: number; homeReturnSec?: number; ignoreGlassesMediaKeys?: boolean; sttEngine?: string; sttFix?: boolean; simpleGestures?: boolean; captureOff?: boolean
  }): Promise<Settings>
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
  asrModels(opts: { action?: 'get' | 'download' | 'cancel' | 'delete'; id?: string }): Promise<AsrModels>
  activity(opts: { action?: 'get' | 'walk' | 'bike' | 'stop' | 'steps' }): Promise<{ stepsToday?: number | null; kind?: string | null; distanceM: number; pace?: string | null }>
  env(): Promise<{ line?: string | null }>
  scripts(opts: { action?: 'list' | 'save' | 'delete'; name?: string; text?: string }): Promise<{ items: { name: string; text: string }[] }>
  music(opts: { action?: 'get' | 'play' | 'next' | 'prev' | 'openYt' | 'rescan' }): Promise<{ title?: string | null; artist?: string | null; playing?: boolean | null; app?: string | null }>
  keyMapGet(): Promise<{ keys: KeyBinding[]; learning?: Command | null }>
  keyLearn(opts: { command?: Command }): Promise<void>
  keyForget(opts: { code: number }): Promise<void>
  keyReset(): Promise<void>
  navSearch(opts: { query: string }): Promise<{ items: Place[] }>
  navGo(opts: Place): Promise<void>
  navCancel(): Promise<void>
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
  addListener(e: 'gesture', fn: (d: { gesture: string; command: Command; kind?: string }) => void): Promise<PluginListenerHandle>
  addListener(e: 'recorder', fn: (d: RecorderState) => void): Promise<PluginListenerHandle>
  addListener(e: 'chatgpt', fn: (d: ChatGptState) => void): Promise<PluginListenerHandle>
  addListener(e: 'gtasks', fn: (d: GTasksState) => void): Promise<PluginListenerHandle>
  addListener(e: 'translate', fn: (d: TranslateState) => void): Promise<PluginListenerHandle>
  addListener(e: 'timer', fn: (d: TimerState) => void): Promise<PluginListenerHandle>
  addListener(e: 'keyLearned', fn: (d: { code: number; name: string; command: Command }) => void): Promise<PluginListenerHandle>
  addListener(e: 'power', fn: (d: Power) => void): Promise<PluginListenerHandle>
  addListener(e: 'drive', fn: (d: DriveState) => void): Promise<PluginListenerHandle>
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
  ANY_TAP: '탭(쪽 모름)', ANY_UP: '위로 스와이프(쪽 모름)', ANY_DOWN: '아래로 스와이프(쪽 모름)', DOUBLE: '두 번 탭(안경 화면 켜기·끄기라 안 씀)', LONG: '길게 누름',
}
export const COMMAND_NAMES: Record<Command, string> = {
  SELECT: '선택·내용 보기', BACK: '뒤로·다음 화면', PREV: '위로', NEXT: '아래로',
  HOME: '다음 모드', MODE_PREV: '이전 모드', CYCLE: '다음 화면(끝나면 다음 모드)', ZOOM: '확대 ↔ 일상', TOGGLE: '재생·멈춤', NONE: '안 씀',
}
