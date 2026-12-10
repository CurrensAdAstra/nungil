// 눈길 폰 화면. 안경 렌즈 미리보기가 중심이고, 나머지는 조용하게.
import { Capacitor } from '@capacitor/core'
import { COMMAND_NAMES, EVENT_NAMES, GESTURE_NAMES, Nungil, SOURCE_NAMES, type ActivityState, type Command, type DriveState, type EnvState, type Power, type TimerState, type TranslateState, type RecorderState, type AssistantState, type NoteItem, type AsrModels, type LlmState, type AssistEngine, type ChatGptState, type GTasksState, type GlassesStatus, type PagePreview, type PairInfo, type PermAlias, type Place, type ScreenInfo, type TravelMode } from './nungil'
import { DEMO_BAT, DEMO_CLOCK, DEMO_ICON, DEMO_WX } from './demo'
import './fonts.css'
import './style.css'

const $ = <T extends HTMLElement>(sel: string) => document.querySelector(sel) as T

const STATUS_TEXT: Record<GlassesStatus, string> = {
  IDLE: '연결 안 됨', SCANNING: '안경 찾는 중', CONNECTING: '연결 중', PRELUDE: '시작하는 중',
  READY: '연결됨', DISCONNECTED: '연결 끊김', FAILED: '연결 실패',
}

$('#app').innerHTML = `
<header class="top">
  <h1>눈길</h1>
  <button id="conn" class="conn" data-state="IDLE"><span class="dot"></span><span id="conn-text">연결 안 됨</span></button>
</header>

<main>
<section id="tab-home" class="tab">
  <figure class="lens-wrap">
    <div class="lens"><div class="stage"><div id="screen" class="g2"></div></div></div>
    <figcaption><span id="lens-title">일상</span><span id="lens-sleep" class="sleep" hidden>화면 꺼짐</span></figcaption>
  </figure>

  <div class="gauges" id="power" aria-label="배터리">
    <div class="gauge" data-k="phone"><svg viewBox="0 0 16 22" aria-hidden="true"><rect x="2" y="1" width="12" height="20" rx="2.5"/><path d="M6.5 17.5h3"/></svg><div class="cell"><i></i></div><b>-</b><span>폰</span></div>
    <div class="gauge" data-k="glasses"><svg viewBox="0 0 26 22" aria-hidden="true"><circle cx="7" cy="12" r="5"/><circle cx="19" cy="12" r="5"/><path d="M12 11.5c.6-.7 1.4-.7 2 0M2 10 1 7M24 10l1-3"/></svg><div class="cell"><i></i></div><b>-</b><span>안경</span></div>
    <div class="gauge" data-k="case"><svg viewBox="0 0 26 22" aria-hidden="true"><rect x="2" y="5" width="22" height="14" rx="4"/><path d="M2 10h22M11.5 8.5h3v3h-3z"/></svg><div class="cell"><i></i></div><b>-</b><span>안경집</span></div>
  </div>

  <div id="wx-bar" class="wx-bar" hidden>
    <span id="wx-main"></span>
    <span id="wx-rain" class="wx-rain"></span>
  </div>

  <div class="modes" id="modes" role="tablist" aria-label="카드">
    <button data-card="events" class="on" role="tab"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3.5" y="4.5" width="17" height="16" rx="2.5"/><path d="M3.5 9.5h17M8 2.5v4M16 2.5v4"/></svg>일정</button>
    <button data-card="todos" role="tab"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 6.5l1.8 1.8L9 5M4 12.5l1.8 1.8L9 11M4 18.5l1.8 1.8L9 17M12 7h8M12 13h8M12 19h8"/></svg>할 일</button>
    <button data-card="messages" role="tab"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 5.5h16v11H9l-5 4z"/></svg>메시지</button>
    <button data-card="music" role="tab"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 18V5.5l11-2V16"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="17.5" cy="16" r="2.5"/></svg>음악</button>
    <button data-card="move" role="tab"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 2.5 19.5 21 12 17l-7.5 4z"/></svg>이동</button>
    <button data-card="timer" role="tab"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="13.5" r="7.5"/><path d="M12 9.5v4l2.5 2M9.5 2.5h5"/></svg>타이머</button>
    <button data-card="translate" role="tab"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M3.5 5.5h9M8 3.5v2M5.5 5.5c.8 3.5 3.3 6 6 7.5M10.5 5.5c-.8 3.5-3.3 6-6 7.5M12.5 20.5l4-10 4 10M14 17h5"/></svg>번역</button>
    <button data-card="record" role="tab"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="8.5" y="2.5" width="7" height="12" rx="3.5"/><path d="M5 11a7 7 0 0 0 14 0M12 18v3.5"/></svg>녹음</button>
    <button data-card="prompter" role="tab"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="3.5" y="4.5" width="17" height="12" rx="2"/><path d="M7 8.5h10M7 12h7M12 16.5v4M8 20.5h8"/></svg>원고</button>
  </div>

  <div id="nav" class="panel" hidden>
    <div class="seg3" id="nav-mode" role="radiogroup" aria-label="이동 수단">
      <button type="button" data-m="car" class="on">운전</button>
      <button type="button" data-m="walk">걷기</button>
      <button type="button" data-m="bike">자전거</button>
    </div>
    <div id="act-bar" class="act-bar" hidden>
      <div id="act-now" class="nav-now"></div>
      <div class="actions">
        <button type="button" id="act-toggle" class="primary">걷기 시작</button>
      </div>
    </div>
    <div id="nav-now" class="nav-now"></div>
    <div id="tmap-follow" class="tmap-follow" hidden>
      <p id="tmap-say" class="nav-now"></p>
      <ul id="tmap-picks" class="nav-results"></ul>
      <div class="row-buttons">
        <button id="tmap-other" class="ghost small" hidden>다른 곳이에요</button>
        <button id="tmap-again" class="small" hidden>다시 따라가기</button>
      </div>
    </div>
    <form id="nav-form" class="inline-form">
      <input id="nav-q" type="search" placeholder="어디로 갈까요? 예: 건국대학교" autocomplete="off" enterkeyhint="search" />
      <button class="primary">찾기</button>
    </form>
    <ul id="nav-results" class="nav-results"></ul>
    <button id="nav-cancel" class="ghost wide" hidden>안내 끝내기</button>
  </div>

  <div id="timer" class="panel" hidden>
    <div class="timer-face"><span id="tm-digits">05:00</span><span id="tm-state" class="hint">대기</span></div>
    <div class="track"><i id="tm-bar"></i></div>
    <div class="chips" id="tm-presets">
      <button data-sec="60">1분</button><button data-sec="180">3분</button><button data-sec="300">5분</button>
      <button data-sec="600">10분</button><button data-sec="1500">25분</button><button data-sec="3000">50분</button>
    </div>
    <form id="tm-until" class="inline-form until">
      <span class="hint">수업 끝</span><input type="time" id="tm-until-t" required /><button class="small">이때까지</button>
    </form>
    <div class="actions">
      <button id="tm-toggle" class="primary">시작</button>
      <button id="tm-add">+1분</button>
      <button id="tm-reset" class="ghost">처음으로</button>
    </div>
  </div>

  <p id="tm-exact" class="hint warnline" hidden>폰이 잠들면 타이머가 조금 늦게 끝날 수 있어요. <button id="tm-exact-btn" class="small ghost">정확한 알람 허용</button></p>

  <div id="trans" class="panel" hidden>
    <div class="lang-row">
      <select id="tr-src" aria-label="듣는 말"></select>
      <button id="tr-swap" class="icon-btn" aria-label="말하는 쪽 바꾸기"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M4 8h14l-3.5-3.5M20 16H6l3.5 3.5"/></svg></button>
      <select id="tr-dst" aria-label="번역할 말"></select>
    </div>
    <div class="tr-status"><span id="tr-state">꺼짐</span><span id="tr-refine" class="hint"></span></div>
    <ol id="tr-lines" class="tr-lines"></ol>
    <div class="actions">
      <button id="tr-pause" class="primary">멈춤</button>
      <button id="tr-clear" class="ghost">지우기</button>
    </div>
  </div>

  <div id="music" class="panel" hidden>
    <div id="mu-now" class="nav-now">재생 중인 음악을 찾는 중…</div>
    <div class="actions">
      <button id="mu-prev">이전</button><button id="mu-play" class="primary">재생·멈춤</button><button id="mu-next">다음</button>
    </div>
    <button id="mu-yt" class="ghost wide">유튜브 뮤직 열기</button>
    <p class="hint">눈길은 알림 접근 권한으로 음악 앱의 재생 정보를 읽고 조작합니다. 유튜브 뮤직이 오래 멈춰 있으면 정보가 사라지는데, 그때 "재생"을 누르면 마지막 음악 앱을 다시 깨웁니다.</p>
  </div>

  <div id="rec" class="panel" hidden>
    <div class="seg3" id="rec-method" role="radiogroup" aria-label="녹음 방식">
      <button data-v="audio">소리만</button><button data-v="both">소리+받아쓰기</button><button data-v="text">받아쓰기만</button>
    </div>
    <div class="rec-face">
      <span id="rec-time">00:00</span>
      <span class="rec-side"><span id="rec-mic" class="hint"></span><span class="meter" id="rec-meter"><i></i><i></i><i></i><i></i><i></i><i></i><i></i><i></i></span></span>
    </div>
    <ol id="rec-lines" class="tr-lines"></ol>
    <div class="actions">
      <button id="rec-toggle" class="primary">녹음 시작</button>
      <button id="rec-mark" class="ghost" disabled>★ 표시</button>
    </div>
    <p id="rec-status" class="hint"></p>
    <p class="hint">녹음 방식은 여기서만 바꿉니다(기본은 소리+받아쓰기). 안경에서는 오른쪽 탭으로 시작·끝, 스와이프로 녹음 내용을 봅니다: 받아쓰는 중에는 앞 내용을 넘겨 보고, 그 밖에는 지난 녹음 목록이 열립니다.</p>
  </div>

  <dl class="gestures-legend" id="legend"></dl>

  <div id="perms" class="perms"></div>
</section>

<section id="tab-todo" class="tab" hidden>
  <h2>할 일</h2>
  <p class="hint">안 끝난 할 일 중 마감이 가까운 네 개가 안경 대시보드에 나옵니다.</p>
  <div class="group gcard" id="gt-card">
    <div class="item"><span><span class="label">구글 할 일</span><br><span class="hint" id="gt-state">연결 안 됨 · 폰 안 목록을 씁니다</span></span>
      <button id="gt-connect" class="primary small">연결</button></div>
    <label class="item" id="gt-list-row" hidden><span>목록</span><select id="gt-list"></select></label>
    <div class="item" id="gt-actions" hidden><button id="gt-sync" class="small">지금 받기</button><button id="gt-off" class="ghost small">연결 끊기</button></div>
  </div>
  <form id="todo-form" class="todo-form">
    <input id="todo-title" placeholder="새 할 일" autocomplete="off" />
    <input id="todo-due" type="date" aria-label="마감일" />
    <button class="primary" type="submit">추가</button>
  </form>
  <ul id="todos" class="todos"></ul>
</section>

<section id="tab-remote" class="tab" hidden>
  <h2>리모컨</h2>
  <div class="row-between">
    <div>
      <div class="label">접근성 서비스 "눈길 리모컨 키"</div>
      <div class="hint">켜져 있어야 앱이 뒤에 있어도 버튼을 받습니다.</div>
    </div>
    <button id="btn-acc" class="ghost"><span id="acc-state">확인 중</span></button>
  </div>
  <label class="switch-row">
    <span>
      <span class="label">리모컨 버튼을 눈길이 독점</span>
      <span class="hint">켜면 배정된 버튼이 폰 볼륨 등 원래 동작을 하지 않습니다.</span>
    </span>
    <input type="checkbox" id="chk-consume" class="switch" />
  </label>

  <h3>버튼 지정</h3>
  <p class="hint">"지정"을 누른 뒤 리모컨 버튼을 누르면 그 버튼이 그 동작을 합니다. 한 동작에 버튼 여러 개를 둘 수 있어요.</p>
  <div class="group" id="keymap"></div>
  <button id="key-reset" class="ghost small">기본값으로</button>

  <h3>화면이 꺼졌을 때 시험</h3>
  <ol class="steps">
    <li>위의 독점을 켭니다.</li>
    <li>폰 화면을 끄고 리모컨 버튼을 하나씩 누릅니다.</li>
    <li>화면을 켜고 아래 기록을 새로 고칩니다. 달 표시가 붙은 줄이 꺼진 동안 받은 버튼입니다.</li>
  </ol>
  <div class="actions">
    <button id="btn-khist">기록 새로 고침</button>
    <button id="btn-kclear" class="ghost">기록 지우기</button>
  </div>
  <pre id="khist" class="record">기록 없음</pre>

  <h3>지금 누른 버튼</h3>
  <ul id="keys" class="feed"></ul>
</section>

<section id="tab-lab" class="tab" hidden>
  <h2>실험</h2>

  <h3>음성인식</h3>
  <p class="hint">폰에 내장된 음성인식에 녹음한 소리를 넣어 글자로 바뀌는지 봅니다. 되면 안경 마이크 소리도 같은 방식으로 쓸 수 있습니다.</p>
  <div class="stt-card">
    <div class="stt-row"><span class="k">녹음</span><span id="stt-rec" class="v">아직 없음</span></div>
    <div class="stt-row"><span class="k">엔진</span><span id="stt-eng" class="v">-</span></div>
    <div class="stt-result" id="stt-result">결과가 여기에 나옵니다</div>
  </div>
  <div class="actions">
    <button id="btn-rec" class="primary">4초 녹음</button>
    <button id="btn-play">녹음 듣기</button>
  </div>
  <div class="actions">
    <select id="engine" aria-label="음성인식 엔진">
      <option value="ondevice">기기 안 인식</option>
      <option value="default">기본 인식 서비스</option>
    </select>
    <button id="btn-recog">녹음으로 인식</button>
  </div>
  <div class="actions">
    <button id="btn-direct" class="ghost">폰 마이크로 바로 인식</button>
    <button id="btn-probe" class="ghost">엔진 목록</button>
  </div>
  <pre id="probe" class="record" hidden></pre>

  <h3>비서(헤이 이븐)</h3>
  <p class="hint">"헤이 이븐"이라고 부르지 않고 여기서 시험합니다. 안경이 연결돼 있으면 안경 마이크로, 아니면 폰 마이크로 듣습니다. 안경에 뜨는 화면과 같은 내용이 아래에 나옵니다.</p>
  <div class="stt-card">
    <div class="stt-row"><span class="k">상태</span><span id="as-state" class="v">쉬는 중</span></div>
    <div class="stt-row"><span class="k">들은 말</span><span id="as-heard" class="v">-</span></div>
    <div class="stt-result as-answer" id="as-answer">답이 여기에 나옵니다</div>
  </div>
  <div class="actions">
    <button id="as-listen" class="primary">듣기 시작</button>
    <button id="as-cancel">그만</button>
  </div>
  <form id="as-form" class="inline-form">
    <input id="as-text" type="text" placeholder="말 대신 글로: 내일 3시에 회의 일정 넣어 줘" autocomplete="off" enterkeyhint="send" />
    <button class="small">보내기</button>
  </form>

  <h3>안경 통신</h3>
  <textarea id="txt" rows="3">안녕하세요, 눈길입니다.
한글이 잘 보이나요?</textarea>
  <div class="actions">
    <button id="btn-show">화면 다시 그리기</button>
    <button id="btn-update">글자만 바꾸기</button>
  </div>
  <label class="switch-row">
    <span><span class="label">원시 메시지 기록</span><span class="hint">안경이 보내는 모든 신호의 원본 바이트를 앱 로그에 찍습니다(뜻을 더 풀어야 할 때).</span></span>
    <input type="checkbox" id="chk-raw" class="switch" />
  </label>
  <h3>안경 입력</h3>
  <ul id="events" class="feed"></ul>
  <details class="log-box">
    <summary>앱 로그</summary>
    <div class="row-buttons">
      <button id="log-copy" class="ghost small">복사</button>
      <button id="log-share" class="ghost small">파일로 보내기</button>
      <button id="log-clear" class="ghost small">지우기</button>
    </div>
    <p class="hint">로그는 폰에 쌓아 둡니다. 폰 화면이 꺼져 있던 동안의 일과 앱이 죽은 까닭도 남고, "복사"와 "파일로 보내기"는 쌓인 것 전체를 내보냅니다. 받아쓴 말이나 목적지 같은 내용이 들어 있으니 보낼 곳을 확인하세요.</p>
    <ul id="log" class="feed small"></ul>
  </details>
</section>
<section id="tab-notes" class="tab" hidden>
  <h2>노트</h2>
  <p class="hint">녹음 모드에서 저장한 소리와 받아쓴 노트입니다. 폰 안에만 있고, 보내기로 다른 앱에 옮길 수 있어요.</p>
  <ul id="notes" class="notes"></ul>

  <h3>텔레프롬프터 원고</h3>
  <p class="hint">여기 넣은 원고가 안경 일상의 "텔레프롬프터" 카드에 나옵니다. 안경에서 탭하면 자동으로 넘어가고, 스와이프로 앞뒤로 옮깁니다.</p>
  <label class="file-pick">
    <input type="file" id="sc-file" accept=".txt,.md,.pptx,.pdf,text/plain,application/pdf,application/vnd.openxmlformats-officedocument.presentationml.presentation" />
    <span>파일에서 가져오기 · txt, pptx(발표자 노트), pdf(메모)</span>
  </label>
  <p id="sc-file-note" class="hint"></p>
  <form id="sc-form" class="sc-form">
    <input id="sc-name" placeholder="원고 이름" autocomplete="off" />
    <textarea id="sc-text" rows="6" placeholder="발표·강의 원고를 붙여 넣으세요"></textarea>
    <button class="primary">저장</button>
  </form>
  <ul id="scripts" class="notes"></ul>
  <div id="note-view" class="panel" hidden>
    <div class="row-between"><b id="nv-title"></b><button id="nv-close" class="ghost small">닫기</button></div>
    <pre id="nv-text" class="note-text"></pre>
    <div class="actions">
      <button id="nv-tidy">ChatGPT로 정리</button>
      <button id="nv-share">보내기</button>
      <button id="nv-del" class="ghost">지우기</button>
    </div>
  </div>
</section>

<section id="tab-settings" class="tab" hidden>
  <h2>설정</h2>
  <p class="hint">안경에는 설정 화면이 없습니다. 여기서 바꾸면 바로 안경에 반영됩니다.</p>

  <h3>안경</h3>
  <div class="group" id="g-glasses">
    <label class="item"><span>밝기 자동</span><input type="checkbox" id="gl-auto" class="switch" /></label>
    <label class="item"><span>밝기 <output id="gl-bright-v">-</output></span><input type="range" id="gl-bright" min="0" max="100" step="5" /></label>
    <label class="item"><span>고개 들면 켜기</span><input type="checkbox" id="gl-headup" class="switch" /></label>
    <label class="item"><span>켜지는 각도 <output id="gl-angle-v">-</output></span><input type="range" id="gl-angle" min="0" max="60" step="5" /></label>
    <label class="item"><span>착용 감지</span><input type="checkbox" id="gl-wear" class="switch" /></label>
    <label class="item"><span>방해 금지</span><input type="checkbox" id="gl-silent" class="switch" /></label>
    <p class="item-note hint" id="gl-note">안경을 연결하면 지금 값을 읽어 옵니다.</p>
  </div>
  <div class="group" style="margin-top:10px">
    <div class="item"><span><span class="label">폰 블루투스 등록</span><br><span class="hint" id="pair-state">확인 중</span></span>
      <button id="pair-btn" class="small">다시 등록</button></div>
    <p class="item-note hint">폰 블루투스 설정에서 안경 등록을 지우면 안경이 30초쯤마다 연결을 끊습니다. "다시 등록"을 누르고, 폰에 뜨는 등록 요청을 오른쪽·왼쪽 다리 한 번씩 허용하세요.</p>
  </div>

  <h3>연결</h3>
  <div class="group">
    <label class="item"><span>앱을 열면 자동으로 연결</span><input type="checkbox" id="auto-connect" class="switch" /></label>
    <label class="item plain"><span>폰을 켜면 자동으로 연결<br><span class="hint">앱을 열지 않아도 폰이 켜지면 연결을 시작합니다. 화면 없이 시작하는 것이라 그때는 위치·음성인식이 제한될 수 있습니다.</span></span><input type="checkbox" id="boot-connect" class="switch" /></label>
    <p class="item-note hint">지난번에 연결해 둔 상태였을 때만 스스로 연결합니다(직접 끊었으면 연결하지 않습니다). 폰 알림창의 "눈길" 알림에는 지금 연결 상태와 안경 배터리가 나옵니다.</p>
  </div>

  <h3>화면</h3>
  <div class="group">
    <label class="item"><span>자동 꺼짐</span>
      <select id="off-sec"><option value="0">끄지 않음</option><option value="10">10초</option><option value="30">30초</option><option value="60">1분</option><option value="180">3분</option><option value="300">5분</option></select>
    </label>
    <label class="item"><span>24시간제</span><input type="checkbox" id="hour24" class="switch" /></label>
    <label class="item"><span>확대 화면에서 일상으로 저절로</span>
      <select id="home-return"><option value="0">안 돌아감</option><option value="10">10초 뒤</option><option value="20">20초 뒤</option><option value="30">30초 뒤</option><option value="60">1분 뒤</option></select></label>
    <label class="item"><span>텔레프롬프터 자동 넘김</span>
      <select id="prompter-sec"><option value="1">1초에 한 줄</option><option value="2">2초에 한 줄</option><option value="3">3초에 한 줄</option><option value="4">4초에 한 줄</option><option value="6">6초에 한 줄</option></select></label>
    <label class="item"><span>이동 메뉴에서는 항상 켜기</span><input type="checkbox" id="keep-drive" class="switch" /></label>
    <p class="item-note hint">안경 다리를 두 번 탭하면 화면을 바로 끄고 켭니다. 이렇게 끈 화면은 다시 두 번 탭하거나 터치할 때까지 꺼져 있습니다("항상 켜기"나 꺾을 곳 300m 앞에서도 안 켜짐). 그동안 새 메시지·타이머 알림은 20초쯤 보이고 다시 꺼집니다. 두 번 탭의 동작은 아래 "터치 동작"에서 바꿀 수 있습니다.</p>
    <p class="item-note hint">이동 메뉴 = 운전·걷기·자전거와 그 고르기 화면. 켜 두면 이 화면들에서는 꺼지지도, 일상으로 돌아가지도 않습니다. 텔레프롬프터는 자동으로 넘기는 동안 늘 켜져 있습니다. 꺼진 뒤 첫 터치는 화면을 켜기만 하고, 운전 중 꺾을 곳 300m 앞·타이머가 끝날 때는 저절로 켜집니다.</p>
  </div>

  <h3>알림</h3>
  <div class="group">
    <label class="item"><span>새 메시지가 오면 켜기</span><input type="checkbox" id="wake-msg" class="switch" /></label>
    <label class="item"><span>일정 미리 알림</span>
      <select id="event-remind"><option value="0">끔</option><option value="5">5분 전</option><option value="10">10분 전</option><option value="15">15분 전</option><option value="30">30분 전</option></select></label>
    <label class="item"><span>배터리 부족 알림<br><span class="hint">안경·안경집이 20%, 10% 아래로 내려가면 안경과 폰에 알립니다</span></span><input type="checkbox" id="bat-alert" class="switch" /></label>
    <div class="item col"><span>안경에 보일 앱</span><div class="chips toggle" id="apps"></div></div>
    <div class="item"><span>조용한 시간</span>
      <span class="range-pair"><input type="time" id="quiet-a" /> ~ <input type="time" id="quiet-b" /></span>
    </div>
    <p class="item-note hint">새 메시지가 오면 보낸 사람과 내용을 안경에 잠깐 띄웁니다(오른쪽 탭: 전체 보기, 왼쪽 탭: 닫기. 운전 화면에서는 두 줄만, 텔레프롬프터 자동 넘김 중에는 안 띄움). 조용한 시간에는 메시지가 와도 화면을 켜지도 띄우지도 않습니다. 개수는 계속 셉니다. 둘 다 비우면 꺼집니다.</p>
  </div>

  <h3>터치 동작</h3>
  <div class="group" id="gestures"></div>
  <div class="row-buttons">
    <button id="gesture-reset" class="ghost small">기본값으로</button>
    <button id="gesture-simple" class="ghost small">간단 조작으로</button>
  </div>
  <p class="hint">안경은 탭한 쪽은 알려 주지만, 글 상자 위 스와이프는 어느 쪽인지 알려 주지 않는 경우가 많습니다. 왼쪽 스와이프가 안 먹으면 "간단 조작"(왼쪽 탭 = 다음 화면·모드, 스와이프 = 위아래)을 쓰세요.</p>
  <label class="item plain"><span>안경이 보내는 음악 키 무시<br><span class="hint">왼쪽 탭에 음악이 멈추면 켜 두세요</span></span><input type="checkbox" id="ignore-media" class="switch" /></label>
  <label class="item plain"><span>시험: 글 상자가 입력을 잡지 않기<br><span class="hint">켜고 스와이프해서 실험 탭 기록에 "sys(source=…)"로 찍히는지 봐 주세요</span></span><input type="checkbox" id="capture-off" class="switch" /></label>

  <h3>ChatGPT</h3>
  <div class="group">
    <div class="item"><span><span class="label" id="cg-who">로그인 안 됨</span><br><span class="hint">Plus·Pro 구독 사용량으로 번역 다듬기·노트 정리·비서(헤이 이븐)를 합니다.</span></span>
      <button id="cg-sign" class="primary small">로그인</button></div>
    <div class="item" id="cg-model-row">
      <span>모델</span>
      <span class="key-right">
        <select id="cg-model" aria-label="ChatGPT 모델"></select>
        <button type="button" id="cg-refresh" class="ghost small" hidden>새로고침</button>
      </span>
    </div>
    <form id="cg-custom-form" class="item" hidden>
      <input id="cg-custom" type="text" placeholder="모델 ID 직접 입력 (예: gpt-5-mini)" autocomplete="off" spellcheck="false" />
      <button class="primary small">적용</button>
    </form>
    <p class="item-note hint" id="cg-model-note">로그인하면 계정에서 쓸 수 있는 모델 목록을 불러옵니다.</p>
    <div class="item" id="cg-actions" hidden><button id="cg-test" class="small">시험해 보기</button><button id="cg-out" class="ghost small">로그아웃</button></div>
  </div>

  <h3>헤이 이븐</h3>
  <div class="group">
    <label class="item plain"><span>"헤이 이븐" 받기<br><span class="hint">안경에 "헤이 이븐"이라고 부르면 눈길이 받아쓰고, 아래 "폰 안 LLM"이나 ChatGPT가 말을 풀어 답을 안경에 띄웁니다.</span></span><input type="checkbox" id="hey-even" class="switch" /></label>
    <label class="item" id="hey-cal-row" hidden><span>일정을 넣을 캘린더</span><select id="hey-cal"></select></label>
    <label class="item plain"><span>실험: Even AI 화면에 답 보내 보기<br><span class="hint">안경의 Even AI 화면을 닫지 않고, 그 화면에 질문과 답을 보내 봅니다. 닫기가 안 될 때만 켜 보세요.</span></span><input type="checkbox" id="hey-stock" class="switch" /></label>
    <p class="item-note hint">"우유 사기 할 일에 추가해 줘", "내일 3시에 회의 일정 넣어 줘", "서울역으로 안내해 줘"처럼 말하면 그 일을 하고, 그 밖의 말에는 대답합니다. 말이 끝나면 바로 보내고, 5초 동안 말이 없으면 그만둡니다(가장 길게 10초).</p>
    <p class="item-note hint">날씨·일정·할 일·지금 시각을 묻는 말은 폰에 있는 정보로 바로 답합니다. 그 밖의 말에는 폰 안 LLM 모델이나 ChatGPT 로그인이 필요합니다. 받아쓰기 언어는 아래 "마이크"의 받아쓰기 언어를 따릅니다. 말로 부르는 대신 "터치 동작"에서 길게 누름 같은 동작에 "비서 부르기"를 묶어 둘 수도 있습니다.</p>
  </div>

  <h3>폰 안 LLM</h3>
  <div class="group">
    <label class="item"><span>말을 푸는 곳</span>
      <select id="as-engine"><option value="auto">자동 (폰 안 LLM → ChatGPT)</option><option value="local">폰 안 LLM만 (인터넷 없이)</option><option value="chatgpt">ChatGPT만</option></select></label>
    <div id="llm-models"></div>
    <p class="item-note hint" id="llm-state"></p>
    <p class="item-note hint">일정·할 일 추가, 길안내, 답장 같은 말은 폰 안 LLM이 알아듣습니다(날짜 계산은 앱이 함). 그냥 질문은 ChatGPT에 로그인돼 있으면 ChatGPT가, 아니면 폰 안 LLM이 짧게 답합니다. 위 "비서" 칸에 글로 시켜 보면 앱 로그에 걸린 시간과 푼 결과가 남습니다. 모델은 Wi-Fi에서 받으세요.</p>
  </div>

  <h3>음성인식</h3>
  <div class="group">
    <label class="item"><span>엔진</span>
      <select id="stt-engine"><option value="android">안드로이드 기기 안 (빠름·오프라인)</option><option value="android-online">안드로이드 온라인 (구글 등)</option><option value="sherpa">폰 안 모델 (sherpa-onnx)</option></select></label>
    <div id="asr-models"></div>
    <label class="item"><span>받아쓴 문장을 ChatGPT로 고치기</span><input type="checkbox" id="stt-fix" class="switch" /></label>
    <p class="item-note hint">Zipformer가 느리면 위 엔진을 "안드로이드 기기 안"·설치된 기기 서비스로 바꾸거나, 폰 안 모델에서 <b>SenseVoice Small(초고속·한영일중)</b> 또는 <b>Whisper Tiny</b>를 받아 "사용"을 누르세요. 모델이 없는 언어는 안드로이드 음성인식을 씁니다.</p>
  </div>

  <h3>마이크</h3>
  <div class="group">
    <label class="item"><span>녹음·받아쓰기</span><select id="mic-rec"><option value="glasses">안경 마이크</option><option value="phone">폰 마이크</option></select></label>
    <label class="item"><span>번역</span><select id="mic-tr"><option value="glasses">안경 마이크</option><option value="phone">폰 마이크</option></select></label>
    <label class="item"><span>받아쓰기 언어</span><select id="rec-lang"><option value="ko-KR">한국어</option><option value="en-US">영어</option><option value="ja-JP">일본어</option><option value="zh-CN">중국어</option></select></label>
    <p class="item-note hint">안경 마이크 받아쓰기는 안드로이드 13 이상에서, 폰의 기기 안 음성인식이 외부 소리 입력을 받을 때 됩니다. 안 되면 폰 마이크로 바꾸세요.</p>
  </div>

  <h3>길안내</h3>
  <div class="group">
    <form id="tmap-form" class="item">
      <input id="tmap-key" type="password" placeholder="TMAP appKey" autocomplete="off" spellcheck="false" />
      <button class="primary small">저장</button>
      <button type="button" id="tmap-clear" class="ghost small" hidden>지우기</button>
    </form>
    <p class="item-note hint" id="tmap-state"></p>
    <label class="item plain"><span>TMAP 길안내 따라가기<br><span class="hint">TMAP 앱에서 길안내를 시작하면 그 목적지로 눈길도 안내를 시작하고 안경에 운전 화면을 띄웁니다. TMAP 길안내를 끝내면 같이 끝납니다.</span></span><input type="checkbox" id="follow-tmap" class="switch" /></label>
    <label class="item"><span>현재 주소 갱신</span>
      <select id="addr-every"><option value="1">1분마다</option><option value="3">3분마다</option><option value="5">5분마다</option><option value="10">10분마다</option></select>
    </label>
    <p class="item-note hint">주소는 이 시간이 지났고 300m 넘게 움직였을 때만 다시 찾습니다(서 있는 동안에는 묻지 않음). 경로는 벗어나 달릴 때만 다시 받고, 도착하면 길안내를 끝냅니다. 길안내가 없고 운전 화면도 닫혀 있으면 위치 받기를 끕니다.</p>
    <p class="item-note hint">위치 권한은 "앱 사용 중에만 허용"이면 됩니다. 안경이 연결돼 있으면 폰 화면이 꺼져도 위치를 받습니다.</p>
  </div>

  <h3>설정 백업 · 복원</h3>
  <div class="group">
    <label class="item"><span>API 키 포함 (TMAP 등)</span><input type="checkbox" id="bk-keys" class="switch" /></label>
    <div class="item">
      <span><span class="label">설정 내보내기</span><br><span class="hint">설정·터치 동작·리모컨 키·기억한 장소를 JSON으로 저장합니다.</span></span>
      <span class="row-buttons compact"><button type="button" id="bk-share" class="primary small">파일 보내기</button><button type="button" id="bk-copy" class="ghost small">복사</button></span>
    </div>
    <div class="item col">
      <label class="file-pick" style="margin:0">
        <input type="file" id="bk-file" accept=".json,application/json,text/plain" />
        <span>백업 파일(.json)에서 복원</span>
      </label>
    </div>
    <div class="item">
      <span><span class="label">붙여넣기로 복원</span><br><span class="hint">복사해 둔 설정 JSON 글로 복원합니다.</span></span>
      <button type="button" id="bk-paste" class="small">붙여넣기</button>
    </div>
    <p class="item-note hint" id="bk-note">백업 파일에 API 키를 포함했다면 안전한 곳에만 보관하세요. 복원하면 바뀐 설정이 안경에 바로 반영됩니다.</p>
  </div>
</section>
</main>



<nav class="tabbar" aria-label="메뉴">
  <button data-tab="home" class="on"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M2 11c0-2.2 1.8-3 4.5-3S11 9 11 11.5 9.5 16 6.5 16 2 13.5 2 11zm11 .5C13 9 14.8 8 17.5 8S22 8.8 22 11s-1.5 5-4.5 5S13 14 13 11.5zM11 11h2"/></svg>안경</button>
  <button data-tab="todo"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M5 6h14M5 12h14M5 18h9"/></svg>할 일</button>
  <button data-tab="notes"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M6 3.5h9l3.5 3.5v13.5H6z"/><path d="M14.5 3.5V7.5h4M9 12h6M9 15.5h6"/></svg>노트</button>
  <button data-tab="remote"><svg viewBox="0 0 24 24" aria-hidden="true"><rect x="8" y="2.5" width="8" height="19" rx="3"/><circle cx="12" cy="8" r="1.6"/><path d="M10.5 13h3M10.5 16h3"/></svg>리모컨</button>
  <button data-tab="settings"><svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="3"/><path d="M12 2.5v3M12 18.5v3M2.5 12h3M18.5 12h3M5.3 5.3l2.1 2.1M16.6 16.6l2.1 2.1M5.3 18.7l2.1-2.1M16.6 7.4l2.1-2.1"/></svg>설정</button>
  <button data-tab="lab"><svg viewBox="0 0 24 24" aria-hidden="true"><path d="M9 3h6M10 3v6l-5 9.5A1.7 1.7 0 0 0 6.5 21h11a1.7 1.7 0 0 0 1.5-2.5L14 9V3"/></svg>실험</button>
</nav>
`

// ── 공통 ──
const time = (at?: number) => (at ? new Date(at) : new Date()).toLocaleTimeString('ko-KR', { hour12: false })
/** at: 일이 실제로 일어난 시각(ms). 폰 화면이 꺼져 있다가 한꺼번에 받아도 시각이 뭉치지 않게 한다 */
function feed(sel: string, text: string, cls = '', max = 120, at?: number) {
  const ul = $(sel)
  const li = document.createElement('li')
  const t = document.createElement('time'); t.textContent = time(at)
  const s = document.createElement('span'); s.textContent = text
  li.append(t, s)
  if (cls) li.className = cls
  ul.prepend(li)
  while (ul.children.length > max) ul.lastElementChild?.remove()
}
const log = (s: string, cls = '', at?: number) => feed('#log', s, cls, 300, at)
let toastTimer = 0
function toast(msg: string, bad = false) {
  let el = document.querySelector<HTMLDivElement>('.toast')
  if (!el) { el = document.createElement('div'); el.className = 'toast'; el.setAttribute('role', 'status'); document.body.append(el) }
  el.textContent = msg
  el.classList.toggle('bad', bad)
  el.classList.add('show')
  clearTimeout(toastTimer)
  toastTimer = window.setTimeout(() => el!.classList.remove('show'), 2600)
}
const fail = (e: unknown) => { const m = e instanceof Error ? e.message : String(e); log(`오류: ${m}`, 'err'); toast(m, true) }

async function need(perms: PermAlias[]) {
  const r = await Nungil.requestPermissions({ permissions: perms })
  const denied = perms.filter((p) => r[p] !== 'granted')
  if (denied.length) throw new Error('권한을 허용해야 합니다')
}

// ── 탭 ──
document.querySelectorAll<HTMLButtonElement>('.tabbar button').forEach((b) =>
  b.addEventListener('click', () => {
    document.querySelectorAll('.tabbar button').forEach((x) => x.classList.toggle('on', x === b))
    document.querySelectorAll<HTMLElement>('.tab').forEach((t) => { t.hidden = t.id !== `tab-${b.dataset.tab}` })
    window.scrollTo({ top: 0 })
    if (b.dataset.tab === 'remote') void refreshRemote().catch(fail)
    if (b.dataset.tab === 'todo') { void renderTodos().catch(fail); void Nungil.gtasks({}).then(showGt).catch(() => {}) }
    if (b.dataset.tab === 'home') void refreshPerms().catch(fail)
    if (b.dataset.tab === 'settings') void refreshSettings().catch(fail)
    if (b.dataset.tab === 'notes') { void renderNotes().catch(fail); void renderScripts().catch(fail) }
  }),
)

// ── 연결 ──
let status: GlassesStatus = 'IDLE'
function setStatus(s: GlassesStatus, detail = '') {
  status = s
  const b = $('#conn')
  b.dataset.state = s
  $('#conn-text').textContent = STATUS_TEXT[s]
  if (detail) { log(`${STATUS_TEXT[s]}: ${detail}`); if (s === 'FAILED' || s === 'DISCONNECTED') toast(detail, true) }
}
$('#conn').onclick = async () => {
  try {
    if (status === 'READY' || status === 'SCANNING' || status === 'CONNECTING' || status === 'PRELUDE') {
      await Nungil.disconnect()
    } else {
      await need(['ble', 'notifications'])
      await Nungil.connect()
    }
  } catch (e) { fail(e) }
}

// ── 안경 화면(여러 상자 + 그림을 576×288 그대로 그린다) ──
// 카드 고르기: 안경에서 그 카드를 확대해 연다
document.querySelectorAll<HTMLButtonElement>('[data-card]').forEach((b) =>
  b.addEventListener('click', async () => {
    try {
      if (b.dataset.card === 'translate') await need(['microphone'])
      if (b.dataset.card === 'record' && recState?.mic === 'phone') await need(['microphone'])
      if (b.dataset.card === 'move') await need(['location'])
      await Nungil.showCard({ key: b.dataset.card!, zoom: true })
    } catch (e) { fail(e) }
  }),
)
let modeKey = 'daily'
let curLevel = 'home'
function markScreen(info: ScreenInfo) {
  const level = info.level ?? 'home'
  const card = info.card ?? 'events'
  curLevel = level
  // 폰에 보일 판: 확대한 예전 모드 화면이면 그것, 아니면 지금 카드
  const live = level.startsWith('live:') ? level.slice(5) : null
  modeKey = live ?? ({ move: 'drive', timer: 'timer', translate: 'translate', record: 'record', music: 'music' } as Record<string, string>)[card] ?? 'daily'
  document.querySelectorAll<HTMLButtonElement>('[data-card]').forEach((b) => b.classList.toggle('on', b.dataset.card === card))
  const cardName = document.querySelector(`[data-card="${card}"]`)?.textContent?.trim() ?? ''
  $('#lens-title').textContent = level === 'home' ? `일상 · ${cardName} 카드` : `${cardName} · ${level === 'list' ? '확대' : level === 'detail' ? '자세히' : level === 'prompter' ? '원고' : level === 'chooser' ? '고르기' : '확대'}`
  const showNav = modeKey === 'drive' || modeKey === 'activity'
  $('#nav').hidden = !showNav
  $('#timer').hidden = modeKey !== 'timer'
  $('#trans').hidden = modeKey !== 'translate'
  $('#rec').hidden = modeKey !== 'record'
  $('#music').hidden = modeKey !== 'music'
  if (modeKey === 'music') void Nungil.music({}).then(showMusic).catch(() => {})
  if (modeKey === 'record') void Nungil.recorder({}).then(showRec).catch(() => {})
  if (modeKey === 'timer') void checkExact()
  if (modeKey !== 'timer') $('#tm-exact').hidden = true
  if (modeKey === 'translate') void Nungil.translate({}).then(showTrans).catch(() => {})
  $('#lens-sleep').hidden = !info.asleep
  void renderLegend()
  if (showNav) {
    void Nungil.driveState().then(showDrive).catch(() => {})
    void Nungil.activity({}).then(showActivity).catch(() => {})
  }
}

function fitStage() {
  const stage = document.querySelector('.stage') as HTMLElement
  const k = Math.min(stage.clientWidth / 576, stage.clientHeight / 288)
  const el = $('#screen')
  el.style.transform = `scale(${k})`
  el.style.left = `${(stage.clientWidth - 576 * k) / 2}px`
  el.style.top = `${(stage.clientHeight - 288 * k) / 2}px`
}
new ResizeObserver(fitStage).observe(document.querySelector('.stage')!)

function drawPage(p: PagePreview) {
  const root = $('#screen')
  root.innerHTML = ''
  for (const t of p.texts) {
    const d = document.createElement('div')
    d.className = 'g2-text'
    Object.assign(d.style, {
      left: `${t.x}px`, top: `${t.y}px`, width: `${t.w}px`, height: `${t.h}px`,
      padding: `${t.padding}px`, borderWidth: `${t.border}px`, borderRadius: `${t.radius * 2}px`,
    })
    d.textContent = t.text
    root.append(d)
  }
  for (const im of p.images) {
    const c = document.createElement('canvas')
    c.width = im.w; c.height = im.h; c.className = 'g2-img'
    Object.assign(c.style, { left: `${im.x}px`, top: `${im.y}px`, width: `${im.w}px`, height: `${im.h}px` })
    const bytes = Uint8Array.from(atob(im.data), (ch) => ch.charCodeAt(0))
    const ctx = c.getContext('2d')!
    const img = ctx.createImageData(im.w, im.h)
    const rowBytes = (im.w + 1) >> 1
    for (let y = 0; y < im.h; y++) for (let x = 0; x < im.w; x++) {
      const b = bytes[y * rowBytes + (x >> 1)]
      const v = (x & 1) ? b & 15 : b >> 4
      const o = (y * im.w + x) * 4
      img.data[o] = 116; img.data[o + 1] = 240; img.data[o + 2] = 162; img.data[o + 3] = v * 17
    }
    ctx.putImageData(img, 0, 0)
    root.append(c)
  }
  fitStage()
}

// 브라우저 미리보기용 예시 화면
const DEMO: PagePreview = {
  mode: 0, index: 0, title: '홈', card: 'events', level: 'home', modes: [{ key: 'daily', title: '일상', screens: ['홈'] }, { key: 'music', title: '음악', screens: ['음악'] }, { key: 'drive', title: '운전', screens: ['운전'] }, { key: 'timer', title: '타이머', screens: ['타이머'] }, { key: 'translate', title: '번역', screens: ['번역'] }, { key: 'record', title: '녹음', screens: ['녹음'] }],
  texts: [
    { x: 0, y: 0, w: 196, h: 30, text: '   12월 8일 화요일', border: 0, radius: 0, padding: 0 },
    { x: 0, y: 150, w: 196, h: 112, text: '서울특별시 광진구\n7° 흐림\n일정 3개 있음\n메시지 4개 있음', border: 0, radius: 0, padding: 0 },
    { x: 200, y: 4, w: 374, h: 280, text: '              일정                                         1/9\n              오늘 3개 남음\n─────────────────\n지금     연구실 미팅 (~16:30)\n18:00   세미나\n19:30   학회 준비 통화', border: 2, radius: 12, padding: 12 },
  ],
  images: [DEMO_CLOCK, DEMO_WX, DEMO_BAT, DEMO_ICON],
}

// ── 날씨·비 예보 ──
function showEnv(e: EnvState) {
  const bar = $('#wx-bar')
  const main = [e.region, e.tempC != null ? `${e.tempC}°${e.sky ? ` ${e.sky}` : ''}` : null].filter(Boolean).join(' · ')
  const rain = e.rainDetail ?? e.rain ?? ''
  bar.hidden = !main && !rain
  if (bar.hidden) return
  $('#wx-main').textContent = main
  const rEl = $('#wx-rain')
  rEl.textContent = rain
  rEl.classList.toggle('wet', !!e.rain)
}

// ── 길안내(운전·걷기·자전거) ──
let navMode: TravelMode = 'car'
let actState: ActivityState | null = null
const MODE_LABEL: Record<TravelMode, string> = { car: '운전', walk: '걷기', bike: '자전거' }
const MODE_PH: Record<TravelMode, string> = {
  car: '어디로 운전할까요? 예: 건국대학교',
  walk: '어디로 걸어갈까요? 예: 건대입구역',
  bike: '어디로 자전거 탈까요? 예: 뚝섬한강공원',
}

function setNavMode(m: TravelMode) {
  navMode = m
  document.querySelectorAll<HTMLButtonElement>('#nav-mode button').forEach((b) => b.classList.toggle('on', b.dataset.m === m))
  $<HTMLInputElement>('#nav-q').placeholder = MODE_PH[m]
  paintActivity()
}
$('#nav-mode').addEventListener('click', (e) => {
  const b = (e.target as HTMLElement).closest('button')
  if (b?.dataset.m) setNavMode(b.dataset.m as TravelMode)
})

function fmtDur(ms: number) {
  const s = Math.max(0, Math.floor(ms / 1000))
  const m = Math.floor(s / 60)
  return s >= 3600 ? `${Math.floor(m / 60)}:${String(m % 60).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}` : `${String(m).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`
}

function showActivity(a: ActivityState) {
  actState = a
  if (a.kind === 'WALK' && navMode === 'car') setNavMode('walk')
  else if (a.kind === 'BIKE' && navMode === 'car') setNavMode('bike')
  else paintActivity()
}

function paintActivity() {
  const a = actState
  const active = !!a?.kind
  $('#act-bar').hidden = navMode === 'car' && !active
  if ($('#act-bar').hidden) return
  const btn = $('#act-toggle')
  if (active && a) {
    const title = a.kind === 'WALK' ? '걷기' : '자전거'
    const bits = [`● ${title} ${fmtDur(a.elapsedMs)}`, `${(a.distanceM / 1000).toFixed(2)}km`]
    if (a.pace) bits.push(a.pace)
    if (a.sessionSteps != null) bits.push(`${a.sessionSteps.toLocaleString()}걸음`)
    $('#act-now').textContent = bits.join(' · ')
    btn.textContent = `${title} 기록 끝내기`
    btn.classList.add('stop')
  } else {
    const title = navMode === 'bike' ? '자전거' : '걷기'
    const extra = [a?.stepsToday != null ? `오늘 ${a.stepsToday.toLocaleString()}걸음` : null, a?.lastSession ? `최근: ${a.lastSession}` : null].filter(Boolean).join('\n')
    $('#act-now').textContent = extra || `${title} 기록을 시작하거나 아래에서 목적지를 검색해 경로 안내를 받으세요.`
    btn.textContent = `${title} 기록 시작`
    btn.classList.remove('stop')
  }
}

$('#act-toggle').onclick = async () => {
  try {
    if (actState?.kind) {
      showActivity(await Nungil.activity({ action: 'stop' }))
      toast('운동 기록을 저장했습니다')
    } else {
      await need(['location'])
      const action = navMode === 'bike' ? 'bike' : 'walk'
      showActivity(await Nungil.activity({ action, show: true }))
      toast(`${action === 'bike' ? '자전거' : '걷기'} 기록을 시작했습니다`)
    }
  } catch (e) { fail(e) }
}

function showDrive(d: DriveState) {
  if (d.navigating && d.travelMode && d.travelMode !== navMode) setNavMode(d.travelMode)
  const parts: string[] = []
  const tag = d.travelMode ? `[${MODE_LABEL[d.travelMode]}] ` : ''
  if (d.destination) parts.push(`${tag}→ ${d.destination}${d.eta ? `  ${d.eta} 도착` : ''}${d.remainKm != null ? `  ${d.remainKm.toFixed(1)}km 남음` : ''}`)
  if (d.next) parts.push(`${d.nextDist != null ? `${d.nextDist}m 앞 ` : ''}${d.next}`)
  parts.push(d.running ? `${d.speed ?? '-'} km/h · ${d.address ?? '위치 확인 중'}` : (d.error ?? (navMode === 'car' ? '위치를 받고 있지 않아요' : '목적지를 검색하면 경로 안내를 시작합니다')))
  if (d.error && d.running) parts.push(`⚠ ${d.error}`)
  if (d.tmap?.length) parts.push(`TMAP 알림: ${d.tmap.join(' / ')}`)
  $('#nav-now').textContent = parts.join('\n')
  $('#nav-cancel').hidden = !(d.navigating ?? d.destination)
  showTmapFollow(d)
}

// ── TMAP 앱 길안내 따라가기: 알림에서 읽은 목적지와, 장소를 못 정했을 때 고를 후보 ──
let tmapPicksShown = ''
function showTmapFollow(d: DriveState) {
  const box = $('#tmap-follow')
  box.hidden = !d.tmapDest
  if (!d.tmapDest) { tmapPicksShown = ''; return }
  const st = d.tmapFollow ?? ''
  const say: Record<string, string> = {
    searching: '장소를 찾는 중…',
    following: `이 목적지로 안내하고 있습니다${d.destAddress ? ` (${d.destAddress})` : ''}`,
    choose: '장소를 하나로 정하지 못했어요. 맞는 곳을 고르면 다음부터는 묻지 않습니다. 아래에 없으면 검색해서 고르세요.',
    notfound: '이 이름으로 찾은 곳이 없어요. 아래에서 검색해 고르면 이 이름으로 기억합니다.',
    failed: '장소를 찾지 못했어요. 다시 해 보거나 아래에서 검색해 골라 주세요.',
    nokey: '설정에 TMAP 키가 없어서 따라가지 못합니다.',
    stopped: '안내를 끝냈습니다.',
    arrived: '도착했습니다.',
    '': d.followTmapOn === false ? '설정에서 "TMAP 길안내 따라가기"가 꺼져 있습니다.' : d.navigating ? '눈길에서 직접 고른 목적지로 안내하고 있어 따라가지 않습니다.' : '',
  }
  $('#tmap-say').textContent = `TMAP 목적지: ${d.tmapDest}${say[st] ? `\n${say[st]}` : ''}`
  $('#tmap-other').hidden = st !== 'following'
  $('#tmap-again').hidden = !(st === 'stopped' || st === 'failed')
  // 후보 목록은 바뀌었을 때만 다시 그린다(주행 상태가 1초마다 와도 누르던 단추가 사라지지 않게)
  const picks = st === 'choose' ? d.tmapChoices ?? [] : []
  const sig = JSON.stringify(picks)
  if (sig === tmapPicksShown) return
  tmapPicksShown = sig
  const ul = $('#tmap-picks')
  ul.innerHTML = ''
  for (const p of picks) ul.append(placeRow(p, async () => { await Nungil.navTmapPick(p); toast(`${p.name}(으)로 안내합니다. 다음부터는 묻지 않습니다`) }))
}
$('#tmap-other').onclick = () => Nungil.navTmapRechoose().then(() => toast('기억해 둔 곳을 지웠습니다. 맞는 곳을 골라 주세요')).catch(fail)
$('#tmap-again').onclick = () => Nungil.navTmapFollow().catch(fail)
$('#nav-form').onsubmit = async (e) => {
  e.preventDefault()
  const q = $<HTMLInputElement>('#nav-q').value.trim()
  if (!q) return
  const ul = $('#nav-results')
  ul.innerHTML = '<li class="hint">찾는 중…</li>'
  try {
    await need(['location'])
    const { items } = await Nungil.navSearch({ query: q })
    ul.innerHTML = ''
    if (!items.length) { ul.innerHTML = '<li class="hint">결과가 없어요. 다른 이름으로 찾아보세요.</li>'; return }
    for (const it of items.slice(0, 8)) ul.append(placeRow(it))
  } catch (err) {
    ul.innerHTML = ''
    const li = document.createElement('li'); li.className = 'hint bad'
    li.textContent = String((err as Error).message ?? err)
    ul.append(li)
  }
}
/** 장소 한 줄(누르면 go). go를 주지 않으면 그곳으로 길안내를 시작한다 */
function placeRow(p: Place, go?: () => Promise<void>) {
  const li = document.createElement('li')
  const b = document.createElement('button')
  b.className = 'place'
  b.innerHTML = '<span class="label"></span><span class="hint"></span>'
  b.querySelector('.label')!.textContent = p.name
  b.querySelector('.hint')!.textContent = p.address
  b.onclick = () => (go ?? (async () => {
    await Nungil.navGo({ ...p, mode: navMode })
    $('#nav-results').innerHTML = ''
    $<HTMLInputElement>('#nav-q').value = ''
    toast(`${p.name}(으)로 ${MODE_LABEL[navMode]} 안내를 시작합니다`)
  }))().catch(fail)
  li.append(b)
  return li
}
$('#nav-cancel').onclick = () => Nungil.navCancel().then(() => toast('안내를 끝냈습니다')).catch(fail)

/** 앱을 열었을 때: 지난번에 연결해 둔 상태였으면 스스로 연결한다(설정에서 끌 수 있다). 권한을 묻는 창은 여기서 띄우지 않는다 */
async function autoConnect(st: string) {
  try {
    if (st !== 'IDLE' && st !== 'DISCONNECTED' && st !== 'FAILED') return
    const set = await Nungil.settingsGet()
    if (!set.autoConnect || !set.wantConnected) return
    if ((await Nungil.checkPermissions()).ble !== 'granted') return
    await Nungil.connect()
    toast('안경에 자동으로 연결합니다')
  } catch (e) { fail(e) }
}

// ── 앱 로그 내보내기 ──
$('#log-copy').onclick = async () => {
  try {
    const { text } = await Nungil.logExport({})
    await navigator.clipboard.writeText(text ?? '')
    toast('로그를 복사했습니다')
  } catch (e) { fail(e) }
}
$('#log-share').onclick = () => Nungil.logExport({ action: 'share' }).catch(fail)
$('#log-clear').onclick = () => Nungil.logExport({ action: 'clear' }).then(() => { $('#log').innerHTML = ''; toast('로그를 지웠습니다') }).catch(fail)

// ── 비서(헤이 이븐) 시험 ──
const AS_STATE: Record<AssistantState['state'], string> = { IDLE: '쉬는 중', LISTENING: '듣는 중', THINKING: '생각하는 중', ANSWER: '답함', CHOOSE: '안경에서 고르는 중', CONFIRM: '안경에서 확인을 기다리는 중' }
function showAssistant(a: AssistantState) {
  $('#as-state').textContent = AS_STATE[a.state] + (a.status ? ` · ${a.status}` : '') + (a.covered ? ' · 안경의 다른 화면에 가려져 있음' : '')
  $('#as-heard').textContent = a.heard || '-'
  const box = $('#as-answer')
  box.textContent = a.state === 'CHOOSE'
    ? a.choices.map((c, i) => `${i === a.cursor ? '▶' : '　'} ${c.name}  ${c.address}`).join('\n')
    : a.answer || (a.state === 'IDLE' ? '답이 여기에 나옵니다' : '…')
  box.className = 'stt-result as-answer' + (a.state === 'ANSWER' ? ' ok' : '')
}
$('#as-listen').onclick = async () => {
  try { await need(['microphone']); showAssistant(await Nungil.assistant({ action: 'listen' })) } catch (e) { fail(e) }
}
$('#as-cancel').onclick = () => Nungil.assistant({ action: 'cancel' }).then(showAssistant).catch(fail)
$('#as-form').onsubmit = (e) => {
  e.preventDefault()
  const text = $<HTMLInputElement>('#as-text').value.trim()
  if (text) Nungil.assistant({ action: 'ask', text }).then(showAssistant).catch(fail)
}

// ── 설정 ──
let gestureMap: Record<string, Command> = {
  R_TAP: 'SELECT', L_TAP: 'BACK', R_UP: 'PREV', R_DOWN: 'NEXT', L_UP: 'PREV', L_DOWN: 'NEXT', ANY_UP: 'PREV', ANY_DOWN: 'NEXT', DOUBLE: 'SCREEN', LONG: 'TOGGLE',
}
const minToTime = (m: number) => (m < 0 ? '' : `${String(Math.floor(m / 60)).padStart(2, '0')}:${String(m % 60).padStart(2, '0')}`)
const timeToMin = (t: string) => (t ? Number(t.slice(0, 2)) * 60 + Number(t.slice(3, 5)) : -1)

async function refreshSettings() {
  if (!Capacitor.isNativePlatform()) { renderGestures(); return }
  const st = await Nungil.settingsGet()
  $('#tmap-state').textContent = st.tmapKeySet ? `저장된 키 …${st.tmapKeyTail}` : '키가 없으면 목적지 검색과 길안내를 못 합니다. SK open API 콘솔에서 TMAP 앱 키를 받아 넣으세요.'
  $('#tmap-clear').hidden = !st.tmapKeySet
  void Nungil.glassesPair({}).then(showPair).catch(() => {})
  $<HTMLSelectElement>('#addr-every').value = String(st.addressEveryMin)
  $<HTMLSelectElement>('#off-sec').value = String(st.screenOffSec)
  $<HTMLInputElement>('#keep-drive').checked = st.keepOnDriving
  $<HTMLInputElement>('#wake-msg').checked = st.wakeOnMessage
  $<HTMLInputElement>('#follow-tmap').checked = st.followTmap
  $<HTMLInputElement>('#hey-even').checked = st.heyEven
  $<HTMLInputElement>('#auto-connect').checked = st.autoConnect
  $<HTMLInputElement>('#boot-connect').checked = st.connectOnBoot
  $<HTMLSelectElement>('#event-remind').value = String(st.eventRemindMin)
  $<HTMLInputElement>('#bat-alert').checked = st.batteryAlert
  $<HTMLInputElement>('#hey-stock').checked = st.heyEvenStock
  void refreshCalendars().catch(() => {})
  $<HTMLInputElement>('#hour24').checked = st.hour24
  $<HTMLSelectElement>('#prompter-sec').value = String(st.prompterSec)
  $<HTMLSelectElement>('#home-return').value = String(st.homeReturnSec)
  $<HTMLInputElement>('#quiet-a').value = minToTime(st.quietStart)
  $<HTMLInputElement>('#quiet-b').value = minToTime(st.quietEnd)
  const apps = $('#apps'); apps.innerHTML = ''
  for (const a of st.apps) {
    const b = document.createElement('button'); b.type = 'button'; b.textContent = a
    b.classList.toggle('on', !st.mutedApps.includes(a)); b.setAttribute('aria-pressed', String(b.classList.contains('on')))
    b.onclick = () => {
      b.classList.toggle('on'); b.setAttribute('aria-pressed', String(b.classList.contains('on')))
      const muted = [...apps.querySelectorAll('button')].filter((x) => !x.classList.contains('on')).map((x) => x.textContent!)
      void saveSetting({ mutedApps: muted.join(',') })
    }
    apps.append(b)
  }
  const sttSel = $<HTMLSelectElement>('#stt-engine')
  sttSel.innerHTML = ''
  const baseEngines: [string, string][] = [
    ['android', '안드로이드 기기 안 (빠름·오프라인)'],
    ['android-online', '안드로이드 온라인 (구글 등)'],
    ['sherpa', '폰 안 모델 (sherpa-onnx)'],
  ]
  for (const [val, label] of baseEngines) { const o = document.createElement('option'); o.value = val; o.textContent = label; sttSel.append(o) }
  for (const svc of st.sttServices ?? []) {
    const o = document.createElement('option'); o.value = svc.id; o.textContent = `기기 서비스: ${svc.title}`; sttSel.append(o)
  }
  if (![...sttSel.options].some((o) => o.value === st.sttEngine)) {
    const o = document.createElement('option'); o.value = st.sttEngine; o.textContent = st.sttEngine.replace(/^service:/, ''); sttSel.append(o)
  }
  sttSel.value = st.sttEngine
  $<HTMLInputElement>('#stt-fix').checked = st.sttFix
  $<HTMLInputElement>('#capture-off').checked = st.captureOff
  $<HTMLInputElement>('#ignore-media').checked = st.ignoreGlassesMediaKeys
  showModels(await Nungil.asrModels({}))
  showLlm(await Nungil.llm({}))
  $<HTMLSelectElement>('#mic-rec').value = st.micRecord
  $<HTMLSelectElement>('#mic-tr').value = st.micTranslate
  $<HTMLSelectElement>('#rec-lang').value = st.recLang
  const cg = await Nungil.chatgpt({})
  showCg(cg)
  if (cg.signedIn && !cg.modelsLoaded) void Nungil.chatgpt({ action: 'models' }).then(showCg).catch(() => {})
  fillLangs(st.transSrc, st.transDst)
  gestureMap = Object.fromEntries(st.gestures.map((g) => [g.gesture, g.command]))
  renderGestures()
  void renderLegend()
  await refreshGlasses()
}
function renderGestures() {
  const box = $('#gestures')
  box.innerHTML = ''
  for (const [g, cmd] of Object.entries(gestureMap)) {
    const row = document.createElement('label'); row.className = 'item'
    const name = document.createElement('span'); name.textContent = GESTURE_NAMES[g] ?? g
    const sel = document.createElement('select')
    for (const [k, v] of Object.entries(COMMAND_NAMES)) {
      const o = document.createElement('option'); o.value = k; o.textContent = v; sel.append(o)
    }
    sel.value = cmd
    sel.onchange = () => { gestureMap[g] = sel.value as Command; void saveSetting({ gesture: g, command: sel.value as Command }); void renderLegend() }
    row.append(name, sel); box.append(row)
  }
}
/** 홈 화면 아래 몸짓 안내: 지금 모드에서 실제로 하는 일 */
const LEVEL_VERB: Record<string, Partial<Record<Command, string>>> = {
  home: { SELECT: '카드 확대', ZOOM: '카드 확대', BACK: '첫 카드로', PREV: '이전 카드', NEXT: '다음 카드' },
  list: { SELECT: '자세히·실행', ZOOM: '일상으로', BACK: '나오기', PREV: '위 항목', NEXT: '아래 항목' },
  detail: { SELECT: '실행(있으면)·나오기', ZOOM: '일상으로', BACK: '나오기', PREV: '앞쪽', NEXT: '뒤쪽' },
  prompter: { SELECT: '자동 넘김 켜기·끄기', ZOOM: '일상으로', BACK: '나오기', PREV: '3줄 앞으로', NEXT: '3줄 뒤로' },
  chooser: { SELECT: '고른 것 시작', ZOOM: '일상으로', BACK: '나오기', PREV: '왼쪽 그림', NEXT: '오른쪽 그림' },
}
const LIVE_VERB: Record<string, Partial<Record<Command, string>>> = {
  music: { SELECT: '재생·멈춤', PREV: '이전 곡', NEXT: '다음 곡' },
  drive: { SELECT: '주소 바로 갱신' },
  timer: { SELECT: '시작·멈춤', PREV: '+1분', NEXT: '−1분' },
  activity: { SELECT: '기록 끝내기' },
  record: { SELECT: '녹음 시작·끝', PREV: '녹음 내용 보기', NEXT: '녹음 내용 보기' },
  translate: { SELECT: '멈춤·계속', PREV: '말하는 쪽 바꾸기', NEXT: '말하는 쪽 바꾸기' },
  assistant: { SELECT: '바로 보내기·다시 말하기·확인', PREV: '앞쪽·위 후보', NEXT: '뒤쪽·아래 후보' },
}
async function renderLegend() {
  const dl = $('#legend'); dl.innerHTML = ''
  const verbs = {
    ...(curLevel.startsWith('live:')
      ? { ...LIVE_VERB[curLevel.slice(5)], BACK: '나오기', ZOOM: '일상으로' }
      : LEVEL_VERB[curLevel] ?? LEVEL_VERB.home),
    SCREEN: '화면 켜기·끄기',
  } as Partial<Record<Command, string>>
  const rows: [string, string][] = []
  for (const g of ['R_TAP', 'R_DOWN', 'R_UP', 'L_TAP', 'DOUBLE']) {
    const v = verbs[gestureMap[g]]
    if (v) rows.push([GESTURE_NAMES[g].replace('오른쪽 위로 스와이프', '위로 스와이프').replace('오른쪽 아래로 스와이프', '아래로 스와이프'), v])
  }
  for (const [k, v] of rows) {
    const dt = document.createElement('dt'); dt.textContent = k
    const dd = document.createElement('dd'); dd.textContent = v
    dl.append(dt, dd)
  }
}
const saveSetting = (o: Parameters<typeof Nungil.settingsSet>[0]) => Nungil.settingsSet(o).then(() => toast('저장했습니다')).catch(fail)
$<HTMLSelectElement>('#off-sec').onchange = (e) => saveSetting({ screenOffSec: Number((e.target as HTMLSelectElement).value) })
$<HTMLInputElement>('#keep-drive').onchange = (e) => saveSetting({ keepOnDriving: (e.target as HTMLInputElement).checked })
$<HTMLInputElement>('#wake-msg').onchange = (e) => saveSetting({ wakeOnMessage: (e.target as HTMLInputElement).checked })
$<HTMLInputElement>('#follow-tmap').onchange = (e) => saveSetting({ followTmap: (e.target as HTMLInputElement).checked })
$<HTMLInputElement>('#hey-even').onchange = async (e) => {
  const on = (e.target as HTMLInputElement).checked
  // 받아쓰려면 마이크 권한이 있어야 한다(안경 마이크로 들어도 폰의 음성인식이 이 권한을 본다)
  if (on) await need(['microphone']).catch(fail)
  await saveSetting({ heyEven: on })
}
$<HTMLInputElement>('#auto-connect').onchange = (e) => saveSetting({ autoConnect: (e.target as HTMLInputElement).checked })
$<HTMLInputElement>('#boot-connect').onchange = (e) => saveSetting({ connectOnBoot: (e.target as HTMLInputElement).checked })
$<HTMLSelectElement>('#event-remind').onchange = (e) => saveSetting({ eventRemindMin: Number((e.target as HTMLSelectElement).value) })
$<HTMLInputElement>('#bat-alert').onchange = (e) => saveSetting({ batteryAlert: (e.target as HTMLInputElement).checked })
$<HTMLInputElement>('#hey-stock').onchange = (e) => saveSetting({ heyEvenStock: (e.target as HTMLInputElement).checked })
$<HTMLSelectElement>('#hey-cal').onchange = (e) => saveSetting({ eventCalendar: (e.target as HTMLSelectElement).value })
/** 말로 추가한 일정을 넣을 캘린더 고르기(캘린더 권한이 있어야 목록이 나온다) */
async function refreshCalendars() {
  const c = await Nungil.calendars()
  const sel = $<HTMLSelectElement>('#hey-cal'); sel.innerHTML = ''
  const auto = document.createElement('option'); auto.value = '0'
  auto.textContent = c.items.length ? `알아서 고름 (${c.items[0].name})` : '알아서 고름'
  sel.append(auto)
  for (const it of c.items) {
    const o = document.createElement('option'); o.value = it.id
    o.textContent = it.account && it.account !== it.name ? `${it.name} · ${it.account}` : it.name
    sel.append(o)
  }
  sel.value = c.items.some((i) => i.id === c.selected) ? c.selected : '0'
  $('#hey-cal-row').hidden = !c.items.length
}
$<HTMLSelectElement>('#home-return').onchange = (e) => saveSetting({ homeReturnSec: Number((e.target as HTMLSelectElement).value) })
$<HTMLSelectElement>('#prompter-sec').onchange = (e) => saveSetting({ prompterSec: Number((e.target as HTMLSelectElement).value) })
$<HTMLInputElement>('#hour24').onchange = (e) => saveSetting({ hour24: (e.target as HTMLInputElement).checked })
const saveQuiet = () => saveSetting({ quietStart: timeToMin($<HTMLInputElement>('#quiet-a').value), quietEnd: timeToMin($<HTMLInputElement>('#quiet-b').value) })
$<HTMLInputElement>('#quiet-a').onchange = saveQuiet
$<HTMLInputElement>('#quiet-b').onchange = saveQuiet
$('#gesture-reset').onclick = () => Nungil.settingsSet({ resetGestures: true }).then(refreshSettings).then(() => toast('기본값으로 돌렸습니다')).catch(fail)

// 안경 자체 설정(밝기 등): 안경이 연결돼 있어야 읽고 쓸 수 있다
async function refreshGlasses() {
  const p = await Nungil.power()
  const ok = p.brightness != null
  $('#g-glasses').classList.toggle('off', !ok)
  $('#gl-note').textContent = ok ? (p.fw ? `펌웨어 ${p.fw}` : '') : '안경을 연결하면 지금 값을 읽어 옵니다.'
  if (!ok) return
  $<HTMLInputElement>('#gl-auto').checked = !!p.brightnessAuto
  $<HTMLInputElement>('#gl-bright').value = String(p.brightness ?? 0)
  $('#gl-bright-v').textContent = String(p.brightness ?? '-')
  $<HTMLInputElement>('#gl-headup').checked = !!p.headUp
  $<HTMLInputElement>('#gl-angle').value = String(p.headUpAngle ?? 0)
  $('#gl-angle-v').textContent = `${p.headUpAngle ?? '-'}°`
  $<HTMLInputElement>('#gl-wear').checked = !!p.wearDetect
  $<HTMLInputElement>('#gl-silent').checked = !!p.silent
}
const glassesSet = (kind: string, on: boolean, value = 0) =>
  Nungil.glassesSet({ kind, on, value }).then(() => toast('안경에 적용했습니다')).catch(fail)
const brightNow = () => glassesSet('brightness', $<HTMLInputElement>('#gl-auto').checked, Number($<HTMLInputElement>('#gl-bright').value))
const headNow = () => glassesSet('headUp', $<HTMLInputElement>('#gl-headup').checked, Number($<HTMLInputElement>('#gl-angle').value))
$<HTMLInputElement>('#gl-auto').onchange = brightNow
$<HTMLInputElement>('#gl-bright').oninput = (e) => { $('#gl-bright-v').textContent = (e.target as HTMLInputElement).value }
$<HTMLInputElement>('#gl-bright').onchange = brightNow
$<HTMLInputElement>('#gl-headup').onchange = headNow
$<HTMLInputElement>('#gl-angle').oninput = (e) => { $('#gl-angle-v').textContent = `${(e.target as HTMLInputElement).value}°` }
$<HTMLInputElement>('#gl-angle').onchange = headNow
$<HTMLInputElement>('#gl-wear').onchange = (e) => glassesSet('wear', (e.target as HTMLInputElement).checked)
$<HTMLInputElement>('#gl-silent').onchange = (e) => glassesSet('silent', (e.target as HTMLInputElement).checked)

// ── 폰 블루투스 등록(본딩): 앱에 저장해 둔 안경을 폰에 다시 등록 ──
function showPair(p: PairInfo) {
  const one = (name: string, s?: { tail: string; bonded: boolean; bonding: boolean } | null) =>
    s ? `${name} …${s.tail} ${s.bonded ? '등록됨' : s.bonding ? '등록하는 중' : '등록 안 됨'}` : `${name} 없음`
  const saved = !!(p.left && p.right)
  const done = saved && p.left!.bonded && p.right!.bonded
  $('#pair-state').textContent = p.left || p.right ? `${one('오른쪽', p.right)} · ${one('왼쪽', p.left)}` : '저장된 안경이 없습니다. 안경 탭에서 먼저 연결하세요.'
  const b = $<HTMLButtonElement>('#pair-btn')
  b.textContent = done ? '등록됨' : '다시 등록'
  b.disabled = done || !saved
}
$('#pair-btn').onclick = async () => {
  try {
    await need(['ble', 'notifications'])
    showPair(await Nungil.glassesPair({ action: 'pair' }))
    toast('폰에 뜨는 등록 요청을 허용해 주세요(오른쪽·왼쪽 한 번씩)')
  } catch (e) { fail(e) }
}

// ── 배터리(폰 화면도 안경처럼 칸으로) ──
function showPower(p: Power) {
  const set = (k: string, v: number | null | undefined, ch: boolean | null | undefined, note = '') => {
    const el = document.querySelector(`#power [data-k="${k}"]`) as HTMLElement
    el.querySelector('b')!.textContent = v == null ? '-' : `${v}%`
    ;(el.querySelector('.cell i') as HTMLElement).style.width = `${v ?? 0}%`
    el.classList.toggle('low', v != null && v <= 20)
    el.classList.toggle('charging', !!ch)
    el.classList.toggle('unknown', v == null)
    el.title = note
  }
  set('phone', p.phone, p.phoneCharging)
  set('glasses', p.glasses, p.glassesCharging, p.fw ? `펌웨어 ${p.fw}` : '')
  const ago = p.caseAt ? Math.round((Date.now() - p.caseAt) / 60000) : null
  set('case', p.case, p.caseCharging, ago != null ? `${ago}분 전 값` : '안경을 안경집에 넣었다 빼면 알려 줍니다')
}
$('#tmap-form').onsubmit = async (e) => {
  e.preventDefault()
  const k = $<HTMLInputElement>('#tmap-key').value.trim()
  if (!k) { toast('키를 입력하세요', true); return }
  await Nungil.settingsSet({ tmapKey: k }).catch(fail)
  $<HTMLInputElement>('#tmap-key').value = ''
  toast('TMAP 키를 저장했습니다')
  await refreshSettings()
}
$('#tmap-clear').onclick = async () => {
  if (!confirm('저장된 TMAP 키를 지울까요? 눈길 자체 길안내와 목적지 검색을 쓸 수 없게 됩니다.')) return
  await Nungil.settingsSet({ tmapKey: '' }).catch(fail)
  toast('TMAP 키를 지웠습니다')
  await refreshSettings()
}
$<HTMLSelectElement>('#addr-every').onchange = (e) =>
  Nungil.settingsSet({ addressEveryMin: Number((e.target as HTMLSelectElement).value) }).then(() => toast('저장했습니다')).catch(fail)

// ── 설정 백업 · 복원 ──
async function applyBackupJson(json: string) {
  const trimmed = json.trim()
  if (!trimmed) { toast('백업 내용이 비었어요', true); return }
  const { count } = await Nungil.settingsImport({ json: trimmed })
  await refreshSettings()
  await refreshKeymap().catch(() => {})
  toast(`설정 ${count}개 항목을 복원했습니다`)
}
$('#bk-share').onclick = async () => {
  try {
    const includeKeys = $<HTMLInputElement>('#bk-keys').checked
    if (!Capacitor.isNativePlatform()) { toast('폰 앱에서 백업 파일을 저장할 수 있습니다'); return }
    await Nungil.settingsExport({ action: 'share', includeKeys })
  } catch (e) { fail(e) }
}
$('#bk-copy').onclick = async () => {
  try {
    const includeKeys = $<HTMLInputElement>('#bk-keys').checked
    const { json } = await Nungil.settingsExport({ includeKeys })
    await navigator.clipboard.writeText(json ?? '')
    toast('설정 백업을 복사했습니다')
  } catch (e) { fail(e) }
}
$<HTMLInputElement>('#bk-file').onchange = async (e) => {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0]
  if (!f) return
  try {
    if (!confirm(`"${f.name}" 파일로 현재 설정을 덮어쓸까요?`)) return
    await applyBackupJson(await f.text())
  } catch (err) { fail(err) } finally { input.value = '' }
}
$('#bk-paste').onclick = async () => {
  try {
    let text = ''
    try { text = await navigator.clipboard.readText() } catch { text = window.prompt('백업 JSON 글을 붙여 넣으세요') ?? '' }
    if (!text.trim()) { toast('붙여 넣을 백업 내용이 없어요', true); return }
    if (!confirm('붙여 넣은 백업으로 현재 설정을 덮어쓸까요?')) return
    await applyBackupJson(text)
  } catch (e) { fail(e) }
}

// ── 타이머 ──
let timerState: TimerState | null = null
function showTimer(t: TimerState) {
  timerState = t
  paintTimer()
}
function paintTimer() {
  const t = timerState
  if (!t) return
  const remain = t.running && t.endAt ? Math.max(0, t.endAt - Date.now()) : t.remainMs
  const sec = Math.ceil(remain / 1000)
  const txt = sec >= 3600 ? `${Math.floor(sec / 3600)}:${String(Math.floor(sec / 60) % 60).padStart(2, '0')}:${String(sec % 60).padStart(2, '0')}`
    : `${String(Math.floor(sec / 60)).padStart(2, '0')}:${String(sec % 60).padStart(2, '0')}`
  $('#tm-digits').textContent = txt
  $('#tm-bar').style.width = `${t.totalMs ? (1 - remain / t.totalMs) * 100 : 0}%`
  $('#tm-state').textContent = t.finished ? '끝났어요' : t.running ? '진행 중' : remain < t.totalMs ? '멈춤' : '대기'
  $('#tm-toggle').textContent = t.finished ? '닫기' : t.running ? '멈춤' : remain < t.totalMs ? '계속' : '시작'
  $('#timer').classList.toggle('done', t.finished)
}
setInterval(() => { if (timerState?.running && !$('#timer').hidden) paintTimer() }, 250)
const timerAct = (o: Parameters<typeof Nungil.timer>[0]) => Nungil.timer(o).then(showTimer).catch(fail)
$('#tm-presets').addEventListener('click', (e) => {
  const b = (e.target as HTMLElement).closest('button')
  if (b) void timerAct({ action: 'set', seconds: Number(b.dataset.sec), label: `${Number(b.dataset.sec) / 60}분` })
})
$('#tm-toggle').onclick = () => timerAct({ action: timerState?.finished ? 'dismiss' : 'toggle' })
$('#tm-add').onclick = () => timerAct({ action: 'add', seconds: 60 })
$('#tm-reset').onclick = () => timerAct({ action: 'reset' })

$('#tm-until').onsubmit = (e) => {
  e.preventDefault()
  const v = $<HTMLInputElement>('#tm-until-t').value
  if (!v) return
  void timerAct({ action: 'until', hour: Number(v.slice(0, 2)), minute: Number(v.slice(3, 5)), label: `수업 ${v}까지` })
}
async function checkExact() {
  if (!Capacitor.isNativePlatform()) return
  const { granted } = await Nungil.exactAlarm({})
  $('#tm-exact').hidden = granted
}
$('#tm-exact-btn').onclick = () => Nungil.exactAlarm({ open: true }).catch(fail)

// ── 번역 ──
const LANGS: Record<string, string> = { ko: '한국어', en: '영어', ja: '일본어', zh: '중국어', es: '스페인어', fr: '프랑스어', de: '독일어', vi: '베트남어' }
function fillLangs(src: string, dst: string) {
  for (const [id, v] of [['#tr-src', src], ['#tr-dst', dst]] as const) {
    const sel = $<HTMLSelectElement>(id)
    if (!sel.options.length) for (const [k, n] of Object.entries(LANGS)) { const o = document.createElement('option'); o.value = k; o.textContent = n; sel.append(o) }
    sel.value = v
  }
}
function showTrans(t: TranslateState) {
  fillLangs(t.src, t.dst)
  $('#tr-state').textContent = t.paused ? '멈춤' : t.status
  $('#tr-state').className = t.running && !t.paused && t.status === '듣는 중' ? 'live' : ''
  $('#tr-refine').textContent = t.refine ? '다듬기 켜짐' : '폰 안 번역'
  $('#tr-pause').textContent = !t.running ? '시작' : t.paused ? '계속' : '멈춤'
  const ol = $('#tr-lines'); ol.innerHTML = ''
  const add = (src: string, out: string, cls: string) => {
    const li = document.createElement('li'); li.className = cls
    const a = document.createElement('div'); a.className = 'src'; a.textContent = src
    const b = document.createElement('div'); b.className = 'out'; b.textContent = out
    li.append(a, b); ol.append(li)
  }
  for (const l of t.lines.slice(-5)) add(l.source, l.refined ?? l.quick, l.refined ? 'refined' : '')
  if (t.partial) add(t.partial + '…', t.partialQuick ? t.partialQuick + '…' : '', 'partial')
  if (!ol.children.length) ol.innerHTML = '<li class="empty hint">말을 하면 여기와 안경에 원문과 번역이 나옵니다.</li>'
}
const transAct = (o: Parameters<typeof Nungil.translate>[0]) => Nungil.translate(o).then(showTrans).catch(fail)
const langChange = () => transAct({ action: 'langs', src: $<HTMLSelectElement>('#tr-src').value, dst: $<HTMLSelectElement>('#tr-dst').value })
$<HTMLSelectElement>('#tr-src').onchange = langChange
$<HTMLSelectElement>('#tr-dst').onchange = langChange
$('#tr-swap').onclick = () => transAct({ action: 'swap' })
$('#tr-pause').onclick = () => transAct({ action: 'pause' })
$('#tr-clear').onclick = () => transAct({ action: 'clear' })
$<HTMLSelectElement>('#stt-engine').onchange = (e) => saveSetting({ sttEngine: (e.target as HTMLSelectElement).value }).then(() => { if (Capacitor.isNativePlatform()) void Nungil.asrModels({}).then(showModels).catch(() => {}) })
$<HTMLInputElement>('#stt-fix').onchange = (e) => saveSetting({ sttFix: (e.target as HTMLInputElement).checked })
$<HTMLInputElement>('#ignore-media').onchange = (e) => saveSetting({ ignoreGlassesMediaKeys: (e.target as HTMLInputElement).checked })
$<HTMLInputElement>('#capture-off').onchange = (e) => saveSetting({ captureOff: (e.target as HTMLInputElement).checked })
$('#gesture-simple').onclick = () => Nungil.settingsSet({ simpleGestures: true }).then(refreshSettings).then(() => toast('간단 조작으로 바꿨습니다')).catch(fail)

// 폰 안 음성인식 모델 내려받기 · 선택
function showModels(a: AsrModels) {
  const box = $('#asr-models'); box.innerHTML = ''
  const usingSherpa = $<HTMLSelectElement>('#stt-engine').value === 'sherpa'
  for (const m of a.models) {
    const row = document.createElement('div'); row.className = 'item'
    const name = document.createElement('span')
    name.innerHTML = '<span></span><br><span class="hint"></span>'
    name.children[0].textContent = m.title
    const dl = a.downloading === m.id
    const picked = m.installed && a.selected === m.id
    const speedTag = m.speed ? `${m.speed} · ` : ''
    name.children[2].textContent = m.installed
      ? `${speedTag}설치됨 ${m.diskMb}MB${picked && usingSherpa ? ' · 현재 사용 중' : ''}`
      : dl ? `내려받는 중 ${a.progress}% (${m.downloadMb}MB)` : `${speedTag}내려받기 ${m.downloadMb}MB (저장 ${m.diskMb}MB)`
    const btns = document.createElement('span'); btns.className = 'row-buttons compact'
    if (m.installed) {
      const useBtn = document.createElement('button'); useBtn.type = 'button'
      useBtn.className = 'small' + (picked && usingSherpa ? ' ok' : ' primary')
      useBtn.textContent = picked && usingSherpa ? '사용 중' : '사용'
      useBtn.disabled = picked && usingSherpa
      useBtn.onclick = () => Nungil.asrModels({ action: 'select', id: m.id }).then((st) => {
        $<HTMLSelectElement>('#stt-engine').value = 'sherpa'
        showModels(st)
        toast(`${m.title} 모델로 바꿨습니다`)
      }).catch(fail)
      btns.append(useBtn)
    }
    const b = document.createElement('button'); b.type = 'button'; b.className = 'small' + (m.installed ? ' ghost' : '')
    b.textContent = m.installed ? '지우기' : dl ? '그만' : '받기'
    b.disabled = !!a.downloading && !dl
    b.onclick = () => Nungil.asrModels({ action: m.installed ? 'delete' : dl ? 'cancel' : 'download', id: m.id }).then(showModels).catch(fail)
    btns.append(b)
    if (dl) { const bar = document.createElement('div'); bar.className = 'track'; bar.innerHTML = `<i style="width:${a.progress}%"></i>`; name.append(bar) }
    row.append(name, btns); box.append(row)
  }
  if (a.error) { const p = document.createElement('p'); p.className = 'item-note hint bad'; p.textContent = a.error; box.append(p) }
}

// 폰 안 LLM: 말을 푸는 곳, 모델 받기 · 고르기 · 지우기
function showLlm(l: LlmState) {
  $<HTMLSelectElement>('#as-engine').value = l.engine
  const box = $('#llm-models'); box.innerHTML = ''
  for (const m of l.models) {
    const row = document.createElement('div'); row.className = 'item'
    const name = document.createElement('span')
    name.innerHTML = '<span></span><br><span class="hint"></span>'
    name.children[0].textContent = m.title
    const dl = l.downloading === m.id
    const picked = m.installed && l.selected === m.id
    const credit = m.credit ? ` · ${m.credit}` : ''
    name.children[2].textContent = m.installed
      ? `${m.note} · 설치됨 ${m.mb}MB${picked ? (l.loaded === m.id ? ' · 사용 중(불러옴)' : ' · 사용 중') : ''}${credit}`
      : dl ? `${l.phase || '받는 중'} ${l.progress}% (${m.mb}MB)` + credit
      : `${m.note} · 내려받기 ${m.mb}MB` + (m.partMb > 0 ? ` (${m.partMb}MB 받아 둠, 이어 받기)` : '') + ` · ${m.license}${credit}`
    const btns = document.createElement('span'); btns.className = 'row-buttons compact'
    if (m.installed) {
      const useBtn = document.createElement('button'); useBtn.type = 'button'
      useBtn.className = 'small' + (picked ? ' ok' : ' primary')
      useBtn.textContent = picked ? '사용 중' : '사용'
      useBtn.disabled = picked
      useBtn.onclick = () => Nungil.llm({ action: 'select', id: m.id }).then((st) => { showLlm(st); toast(`${m.title} 모델로 바꿨습니다`) }).catch(fail)
      btns.append(useBtn)
    }
    const b = document.createElement('button'); b.type = 'button'; b.className = 'small' + (m.installed ? ' ghost' : '')
    b.textContent = m.installed ? '지우기' : dl ? '그만' : '받기'
    b.disabled = (!!l.downloading && !dl) || (!l.supported && !m.installed)
    b.onclick = () => Nungil.llm({ action: m.installed ? 'delete' : dl ? 'cancel' : 'download', id: m.id }).then(showLlm).catch(fail)
    btns.append(b)
    if (dl) { const bar = document.createElement('div'); bar.className = 'track'; bar.innerHTML = `<i style="width:${l.progress}%"></i>`; name.append(bar) }
    row.append(name, btns); box.append(row)
  }
  if (l.error) { const p = document.createElement('p'); p.className = 'item-note hint bad'; p.textContent = l.error; box.append(p) }
  const st = $('#llm-state')
  st.classList.toggle('bad', !l.supported)
  st.textContent = !l.supported ? `이 폰에서는 폰 안 LLM을 쓸 수 없습니다: ${l.reason ?? ''}`
    : l.lastMs > 0 ? `마지막으로 푼 말: ${(l.lastMs / 1000).toFixed(1)}초 · ${l.lastOut}`
    : l.models.some((m) => m.installed) ? '처음 한 번은 모델을 불러오고 지시문을 계산하느라 몇 초 더 걸립니다.' : '모델을 받으면 인터넷 없이도 명령을 알아듣습니다.'
}
$<HTMLSelectElement>('#as-engine').onchange = (e) => saveSetting({ assistEngine: (e.target as HTMLSelectElement).value as AssistEngine }).then(() => { if (Capacitor.isNativePlatform()) void Nungil.llm({}).then(showLlm).catch(() => {}) })

$<HTMLSelectElement>('#mic-rec').onchange = (e) => saveSetting({ micRecord: (e.target as HTMLSelectElement).value })
$<HTMLSelectElement>('#mic-tr').onchange = (e) => saveSetting({ micTranslate: (e.target as HTMLSelectElement).value })
$<HTMLSelectElement>('#rec-lang').onchange = (e) => saveSetting({ recLang: (e.target as HTMLSelectElement).value })

// ── ChatGPT 구독 로그인 · 모델 선택 ──
const CG_CUSTOM = '__custom__'
const CG_FALLBACK_MODELS = ['gpt-5-mini', 'gpt-5', 'gpt-5-nano', 'gpt-4.1-mini', 'gpt-4.1', 'gpt-4o-mini', 'gpt-4o', 'o4-mini']
let cgState: ChatGptState = { signedIn: false, email: '', model: 'gpt-5-mini', models: CG_FALLBACK_MODELS }
function showCg(c: ChatGptState) {
  cgState = c
  $('#cg-who').textContent = c.signedIn ? (c.email || '로그인됨') : '로그인 안 됨'
  $('#cg-sign').hidden = c.signedIn
  $('#cg-refresh').hidden = !c.signedIn
  $('#cg-actions').hidden = !c.signedIn
  const sel = $<HTMLSelectElement>('#cg-model'); sel.innerHTML = ''
  const cur = (c.model || 'gpt-5-mini').trim()
  const base = c.models?.length ? c.models : CG_FALLBACK_MODELS
  const list = [...new Set([...base, ...(cur ? [cur] : [])])]
  for (const m of list) { const o = document.createElement('option'); o.value = m; o.textContent = m; sel.append(o) }
  const customOpt = document.createElement('option'); customOpt.value = CG_CUSTOM; customOpt.textContent = '직접 입력…'; sel.append(customOpt)
  sel.value = cur
  $('#cg-custom-form').hidden = true
  $('#cg-model-note').textContent = c.signedIn
    ? (c.modelsLoaded ? `현재 선택: ${cur} · 계정 모델 ${c.serverCount ?? base.length}개 불러옴` : `현재 선택: ${cur} · 기본 목록(새로고침으로 계정 모델 불러오기)`)
    : `현재 선택: ${cur} · 로그인하면 계정에서 쓸 수 있는 모델 목록을 불러옵니다.`
}
$('#cg-sign').onclick = () => {
  toast('브라우저에서 ChatGPT에 로그인하세요')
  Nungil.chatgpt({ action: 'signIn' }).then((c) => { showCg(c); toast('ChatGPT에 연결했습니다') }).catch(fail)
}
$('#cg-out').onclick = () => Nungil.chatgpt({ action: 'signOut' }).then((c) => { showCg(c); toast(c.warning ?? '로그아웃했습니다', !!c.warning) }).catch(fail)
$('#cg-refresh').onclick = () => {
  toast('모델 목록을 불러오는 중…')
  Nungil.chatgpt({ action: 'models' }).then((c) => { showCg(c); toast(`모델 ${c.serverCount ?? c.models.length}개를 불러왔습니다`) }).catch(fail)
}
$('#cg-test').onclick = () => Nungil.chatgpt({ action: 'test' }).then((r) => toast(`ChatGPT (${r.model}): ${r.text}`)).catch(fail)
$<HTMLSelectElement>('#cg-model').onchange = (e) => {
  const v = (e.target as HTMLSelectElement).value
  if (v === CG_CUSTOM) {
    $('#cg-custom-form').hidden = false
    $<HTMLInputElement>('#cg-custom').value = cgState.model || ''
    $<HTMLInputElement>('#cg-custom').focus()
    return
  }
  $('#cg-custom-form').hidden = true
  Nungil.chatgpt({ action: 'model', model: v }).then((c) => { showCg(c); toast(`모델을 ${c.model}(으)로 바꿨습니다`) }).catch(fail)
}
$('#cg-custom-form').onsubmit = (e) => {
  e.preventDefault()
  const v = $<HTMLInputElement>('#cg-custom').value.trim()
  if (!v) { toast('모델 이름을 입력하세요', true); return }
  Nungil.chatgpt({ action: 'model', model: v }).then((c) => { showCg(c); toast(`모델을 ${c.model}(으)로 바꿨습니다`) }).catch(fail)
}

// ── 녹음 ──
let recState: RecorderState | null = null
function showRec(r: RecorderState) {
  recState = r
  document.querySelectorAll<HTMLButtonElement>('#rec-method button').forEach((b) => {
    b.classList.toggle('on', b.dataset.v === r.method); b.disabled = r.running
  })
  $('#rec-mic').textContent = r.mic === 'glasses' ? '안경 마이크' : '폰 마이크'
  $('#rec-toggle').textContent = r.running ? '녹음 끝내기' : '녹음 시작'
  $('#rec-toggle').classList.toggle('stop', r.running)
  ;($('#rec-mark') as HTMLButtonElement).disabled = !r.running
  $('#rec').classList.toggle('live', r.running)
  const n = r.running && r.receiving ? Math.max(0, Math.min(8, Math.round(((r.levelDb + 60) / 60) * 8))) : 0
  document.querySelectorAll('#rec-meter i').forEach((el, i) => el.classList.toggle('on', i < n))
  $('#rec-status').textContent = r.running && !r.receiving ? '소리가 안 들어와요. 안경 연결과 마이크 설정을 확인하세요.' : (r.status === '저장함' ? `저장함: ${[r.audioFile, r.noteFile].filter(Boolean).join(', ')}` : r.status)
  const ol = $('#rec-lines'); ol.innerHTML = ''
  for (const l of r.recent.slice(-4)) { const li = document.createElement('li'); li.innerHTML = '<div class="out"></div>'; li.querySelector('.out')!.textContent = l; ol.append(li) }
  if (r.partial) { const li = document.createElement('li'); li.className = 'partial'; li.innerHTML = '<div class="out"></div>'; li.querySelector('.out')!.textContent = r.partial + '…'; ol.append(li) }
  paintRecTime()
}
function paintRecTime() {
  const r = recState
  if (!r) return
  const ms = r.running ? r.elapsedMs + (Date.now() - recStamp) : 0
  const s = Math.floor(ms / 1000)
  $('#rec-time').textContent = `${String(Math.floor(s / 60)).padStart(2, '0')}:${String(s % 60).padStart(2, '0')}`
}
let recStamp = Date.now()
setInterval(() => { if (recState?.running && !$('#rec').hidden) paintRecTime() }, 500)
const recAct = (o: Parameters<typeof Nungil.recorder>[0]) => Nungil.recorder(o).then((r) => { recStamp = Date.now(); showRec(r) }).catch(fail)
$('#rec-toggle').onclick = async () => {
  if (!recState?.running && recState?.mic === 'phone') await need(['microphone'])
  void recAct({ action: 'toggle' })
}
$('#rec-mark').onclick = () => recAct({ action: 'mark' })
$('#rec-method').addEventListener('click', (e) => {
  const b = (e.target as HTMLElement).closest('button')
  if (b?.dataset.v) void Nungil.settingsSet({ recMethod: b.dataset.v }).then(() => recAct({}))
})

// ── 노트 ──
async function renderNotes() {
  if (!Capacitor.isNativePlatform()) return
  const { items } = await Nungil.notes()
  const ul = $('#notes'); ul.innerHTML = ''
  if (!items.length) { ul.innerHTML = '<li class="empty hint">녹음 모드에서 녹음하면 여기에 쌓입니다.</li>'; return }
  for (const n of items) {
    const li = document.createElement('li')
    const b = document.createElement('button'); b.className = 'note ' + n.kind
    const when = new Date(n.modified)
    const meta = n.kind === 'audio' ? `소리 ${Math.floor((n.seconds ?? 0) / 60)}분 ${(n.seconds ?? 0) % 60}초` : (n.preview ?? '받아쓰기')
    b.innerHTML = '<span class="ico"></span><span class="txt"><span class="label"></span><span class="hint"></span></span>'
    b.querySelector('.label')!.textContent = `${when.getMonth() + 1}월 ${when.getDate()}일 ${String(when.getHours()).padStart(2, '0')}:${String(when.getMinutes()).padStart(2, '0')}`
    b.querySelector('.hint')!.textContent = meta
    b.onclick = () => openNote(n)
    li.append(b); ul.append(li)
  }
}
let openName = ''
async function openNote(n: NoteItem) {
  openName = n.name
  $('#nv-title').textContent = n.name.replace(/\.(md|wav)$/, '')
  $('#nv-text').textContent = n.kind === 'audio' ? '소리 파일입니다. "보내기"로 녹음 앱이나 드라이브에 옮겨 들을 수 있어요.' : (await Nungil.noteRead({ name: n.name })).text
  $('#nv-tidy').hidden = n.kind !== 'note'
  $('#note-view').hidden = false
  $('#note-view').scrollIntoView({ behavior: 'smooth' })
}
$('#nv-close').onclick = () => { $('#note-view').hidden = true }
$('#nv-share').onclick = () => Nungil.noteShare({ name: openName }).catch(fail)
$('#nv-del').onclick = async () => {
  if (!confirm('이 파일을 지울까요?')) return
  await Nungil.noteDelete({ name: openName }).catch(fail)
  $('#note-view').hidden = true; await renderNotes()
}
$('#nv-tidy').onclick = async () => {
  toast('ChatGPT가 정리하는 중…')
  try {
    await Nungil.noteTidy({ name: openName })
    $('#nv-text').textContent = (await Nungil.noteRead({ name: openName })).text
    toast('노트 끝에 정리를 붙였습니다')
  } catch (e) { fail(e) }
}

// ── 음악 ──
function showMusic(m: { title?: string | null; artist?: string | null; playing?: boolean | null; app?: string | null }) {
  $('#mu-now').textContent = m.title ? `${m.playing ? '▶' : '❚❚'} ${m.title}${m.artist ? ` · ${m.artist}` : ''}` : '재생 중인 음악을 못 찾았어요. 유튜브 뮤직에서 재생하거나 아래 "재생"을 눌러 보세요.'
}
const musicAct = (action: 'play' | 'next' | 'prev' | 'openYt') => Nungil.music({ action }).then((m) => setTimeout(() => Nungil.music({}).then(showMusic), 900) && showMusic(m)).catch(fail)
$('#mu-play').onclick = () => musicAct('play')
$('#mu-next').onclick = () => musicAct('next')
$('#mu-prev').onclick = () => musicAct('prev')
$('#mu-yt').onclick = () => musicAct('openYt')

// ── 텔레프롬프터 원고 ──
async function renderScripts() {
  if (!Capacitor.isNativePlatform()) return
  const { items } = await Nungil.scripts({})
  const ul = $('#scripts'); ul.innerHTML = ''
  for (const sc of items) {
    const li = document.createElement('li')
    const b = document.createElement('button'); b.className = 'note note'
    b.innerHTML = '<span class="ico"></span><span class="txt"><span class="label"></span><span class="hint"></span></span>'
    b.querySelector('.label')!.textContent = sc.name
    b.querySelector('.hint')!.textContent = `${sc.text.length}자 · ${sc.text.split('\n')[0]}`
    b.onclick = () => { $<HTMLInputElement>('#sc-name').value = sc.name; $<HTMLTextAreaElement>('#sc-text').value = sc.text; $('#sc-form').scrollIntoView({ behavior: 'smooth' }) }
    const del = document.createElement('button'); del.className = 'icon'; del.textContent = '×'; del.setAttribute('aria-label', '원고 지우기')
    del.onclick = async () => { if (confirm(`"${sc.name}" 원고를 지울까요?`)) { await Nungil.scripts({ action: 'delete', name: sc.name }); await renderScripts() } }
    li.className = 'sc-row'; li.append(b, del); ul.append(li)
  }
}
$<HTMLInputElement>('#sc-file').onchange = async (e) => {
  const input = e.target as HTMLInputElement
  const f = input.files?.[0]
  if (!f) return
  $('#sc-file-note').textContent = `${f.name} 읽는 중…`
  try {
    const { importScript } = await import('./script-import')
    const r = await importScript(f)
    $<HTMLInputElement>('#sc-name').value = r.name
    $<HTMLTextAreaElement>('#sc-text').value = r.text
    $('#sc-file-note').textContent = `${r.note} · ${r.text.length}자. 확인하고 "저장"을 누르세요.`
  } catch (err) {
    $('#sc-file-note').textContent = String((err as Error).message ?? err)
  } finally { input.value = '' }
}
$('#sc-form').onsubmit = async (e) => {
  e.preventDefault()
  const name = $<HTMLInputElement>('#sc-name').value.trim(); const text = $<HTMLTextAreaElement>('#sc-text').value
  if (!name || !text.trim()) { toast('이름과 원고를 넣으세요', true); return }
  await Nungil.scripts({ action: 'save', name, text }).catch(fail)
  $<HTMLInputElement>('#sc-name').value = ''; $<HTMLTextAreaElement>('#sc-text').value = ''
  toast('원고를 저장했습니다'); await renderScripts()
}

// ── 구글 할 일 ──
function showGt(g: GTasksState) {
  const when = g.lastSync ? new Date(g.lastSync) : null
  $('#gt-state').textContent = g.connected
    ? (g.error ? `⚠ ${g.error}` : `연결됨 · 남은 할 일 ${g.count}개${when ? ` · ${when.getHours()}:${String(when.getMinutes()).padStart(2, '0')} 받음` : ''}`)
    : (g.error ? `⚠ ${g.error}` : '연결 안 됨 · 폰 안 목록을 씁니다')
  $('#gt-connect').hidden = g.connected
  $('#gt-list-row').hidden = !g.connected || g.lists.length < 2
  $('#gt-actions').hidden = !g.connected
  const sel = $<HTMLSelectElement>('#gt-list'); sel.innerHTML = ''
  for (const l of g.lists) { const o = document.createElement('option'); o.value = l.id; o.textContent = l.title; sel.append(o) }
  sel.value = g.listId
}
$('#gt-connect').onclick = () => Nungil.gtasks({ action: 'connect' }).then(showGt).catch(fail)
$('#gt-sync').onclick = () => Nungil.gtasks({ action: 'sync' }).then(showGt).catch(fail)
$('#gt-off').onclick = () => Nungil.gtasks({ action: 'disconnect' }).then((g) => { showGt(g); void renderTodos() }).catch(fail)
$<HTMLSelectElement>('#gt-list').onchange = (e) => Nungil.gtasks({ action: 'list', id: (e.target as HTMLSelectElement).value }).then(showGt).catch(fail)

// ── 리모컨 버튼 지정 ──
const LEARNABLE: Command[] = ['ZOOM', 'NEXT', 'PREV', 'SELECT', 'BACK', 'TOGGLE', 'SCREEN', 'ASSIST']
async function refreshKeymap() {
  if (!Capacitor.isNativePlatform()) return
  const { keys, learning } = await Nungil.keyMapGet()
  const box = $('#keymap'); box.innerHTML = ''
  for (const c of LEARNABLE) {
    const row = document.createElement('div'); row.className = 'item'
    const name = document.createElement('span'); name.textContent = COMMAND_NAMES[c]
    const chips = document.createElement('span'); chips.className = 'chips keys'
    for (const k of keys.filter((k) => k.command === c)) {
      const chip = document.createElement('button'); chip.type = 'button'; chip.className = 'key'
      chip.textContent = k.name.replace(/_/g, ' ').toLowerCase()
      chip.title = '눌러서 빼기'
      chip.onclick = () => Nungil.keyForget({ code: k.code }).then(refreshKeymap).catch(fail)
      chips.append(chip)
    }
    const learn = document.createElement('button'); learn.type = 'button'; learn.className = 'small' + (learning === c ? ' listening' : '')
    learn.textContent = learning === c ? '버튼을 누르세요' : '지정'
    learn.onclick = () => Nungil.keyLearn({ command: learning === c ? undefined : c }).then(refreshKeymap).catch(fail)
    const right = document.createElement('span'); right.className = 'key-right'; right.append(chips, learn)
    row.append(name, right); box.append(row)
  }
}
$('#key-reset').onclick = () => Nungil.keyReset().then(refreshKeymap).then(() => toast('기본값으로 돌렸습니다')).catch(fail)

async function refreshPerms() {
  const items: { label: string; why: string; ok: boolean; act: () => Promise<void> }[] = []
  const n = await Nungil.notifAccess()
  items.push({ label: '알림 접근', why: '메시지 수와 재생 중인 음악을 읽습니다', ok: n.granted, act: () => Nungil.openNotificationAccess() })
  if (n.granted) void Nungil.music({ action: 'rescan' }).catch(() => {})
  const p = await Nungil.checkPermissions()
  items.push({
    label: '캘린더', why: '오늘 일정을 대시보드에 띄웁니다', ok: p.calendar === 'granted',
    act: async () => { await need(['calendar']); await Nungil.screenRefresh(); await refreshPerms() },
  })
  items.push({
    label: '캘린더 쓰기', why: '"헤이 이븐"으로 말한 일정을 폰 캘린더에 넣습니다', ok: p.calendarWrite === 'granted',
    act: async () => { await need(['calendarWrite']); await Nungil.screenRefresh(); await refreshCalendars(); await refreshPerms() },
  })
  items.push({
    label: '위치', why: '시계 옆 지역·기온, 운전·걷기 거리', ok: p.location === 'granted',
    act: async () => { await need(['location']); await Nungil.env(); await refreshPerms() },
  })
  items.push({
    label: '신체 활동', why: '오늘 걸음 수를 셉니다', ok: p.activity === 'granted',
    act: async () => { await need(['activity']); await Nungil.activity({ action: 'steps' }); await refreshPerms() },
  })
  const box = $('#perms')
  box.innerHTML = ''
  const missing = items.filter((i) => !i.ok)
  if (!missing.length) return
  const h = document.createElement('h3'); h.textContent = '허용이 필요한 권한'; box.append(h)
  for (const i of missing) {
    const row = document.createElement('div'); row.className = 'row-between perm'
    row.innerHTML = `<div><div class="label"></div><div class="hint"></div></div>`
    row.querySelector('.label')!.textContent = i.label
    row.querySelector('.hint')!.textContent = i.why
    const btn = document.createElement('button'); btn.textContent = '허용'; btn.className = 'primary small'
    btn.onclick = () => i.act().catch(fail)
    row.append(btn); box.append(row)
  }
}

// ── 할 일 ──
async function renderTodos() {
  const { todos } = await Nungil.todoList()
  todos.sort((a, b) => Number(a.done) - Number(b.done) || (a.due || '9999').localeCompare(b.due || '9999'))
  const ul = $('#todos')
  ul.innerHTML = ''
  if (!todos.length) { ul.innerHTML = '<li class="empty">할 일을 추가하면 안경에도 나옵니다.</li>'; return }
  const today = new Date().toISOString().slice(0, 10)
  for (const t of todos) {
    const li = document.createElement('li')
    if (t.done) li.classList.add('done')
    const cb = document.createElement('input'); cb.type = 'checkbox'; cb.checked = t.done; cb.setAttribute('aria-label', '완료')
    cb.onchange = () => Nungil.todoToggle({ id: t.id }).then(renderTodos).catch(fail)
    const body = document.createElement('div'); body.className = 'todo-body'
    const title = document.createElement('div'); title.textContent = t.title
    body.append(title)
    if (t.due) {
      const d = document.createElement('div'); d.className = 'due'
      d.textContent = t.due < today && !t.done ? `${t.due} 지남` : t.due === today ? '오늘 마감' : t.due
      if (t.due <= today && !t.done) d.classList.add('urgent')
      body.append(d)
    }
    const del = document.createElement('button'); del.className = 'icon'; del.setAttribute('aria-label', '삭제'); del.textContent = '×'
    del.onclick = () => Nungil.todoDelete({ id: t.id }).then(renderTodos).catch(fail)
    li.append(cb, body, del)
    ul.append(li)
  }
}
$<HTMLFormElement>('#todo-form').onsubmit = async (e) => {
  e.preventDefault()
  const title = $<HTMLInputElement>('#todo-title'); const due = $<HTMLInputElement>('#todo-due')
  if (!title.value.trim()) return
  try {
    await Nungil.todoAdd({ title: title.value, due: due.value || undefined })
    title.value = ''; due.value = ''
    await renderTodos()
  } catch (er) { fail(er) }
}

// ── 리모컨 ──
async function refreshRemote() {
  const s = await Nungil.remoteStatus()
  const el = $('#acc-state')
  el.textContent = s.enabled ? '켜짐' : '켜러 가기'
  $('#btn-acc').classList.toggle('ok', s.enabled)
  $<HTMLInputElement>('#chk-consume').checked = s.consume
  await refreshKeyHistory()
  await refreshKeymap()
}
async function refreshKeyHistory() {
  const { lines } = await Nungil.keyHistory()
  $('#khist').textContent = lines.length ? lines.map((l) => l.replace('☀', '☀︎').replace('☾', '☾')).join('\n') : '기록 없음'
}
$('#btn-acc').onclick = () => Nungil.openAccessibilitySettings().catch(fail)
$<HTMLInputElement>('#chk-consume').onchange = (e) => Nungil.setConsumeKeys({ enabled: (e.target as HTMLInputElement).checked }).catch(fail)
$('#btn-khist').onclick = () => refreshKeyHistory().catch(fail)
$('#btn-kclear').onclick = () => Nungil.clearKeyHistory().then(refreshKeyHistory).catch(fail)

// ── 실험: 음성인식 ──
function sttEngineName(e?: string) {
  if (!e) return ''
  if (e === 'direct') return '폰 마이크 직접'
  if (e === 'ondevice') return '기기 안 인식'
  if (e === 'default') return '기본 인식 서비스'
  return e.split('/')[0]
}
$('#btn-rec').onclick = async () => {
  try { await need(['microphone']); $('#stt-rec').textContent = '녹음 중… 지금 말하세요'; await Nungil.sttRecord({ seconds: 4 }) } catch (e) { fail(e) }
}
$('#btn-play').onclick = () => Nungil.sttPlayback().catch(fail)
$('#btn-recog').onclick = () => Nungil.sttRecognize({ engine: $<HTMLSelectElement>('#engine').value }).catch(fail)
$('#btn-direct').onclick = async () => { try { await need(['microphone']); await Nungil.sttDirect() } catch (e) { fail(e) } }
$('#btn-probe').onclick = async () => {
  try {
    const r = await Nungil.sttProbe()
    const box = $('#probe'); box.hidden = false
    box.textContent = [
      `기기: ${r.model} (API ${r.sdk})`,
      `음성인식 가능: ${r.available ? '예' : '아니오'}`,
      `기기 안 인식 가능: ${r.onDeviceAvailable ? '예' : '아니오'}`,
      `한국어 기기 안 모델: ${r.koInstalledOnDevice ? '설치됨' : r.koSupportedOnDevice ? '지원(미설치)' : '모름'}`,
      '', '설치된 엔진:', ...r.services.map((s) => `  ${s}`),
    ].join('\n')
    const sel = $<HTMLSelectElement>('#engine')
    for (const s of r.services) {
      if ([...sel.options].some((o) => o.value === s)) continue
      const o = document.createElement('option'); o.value = s; o.textContent = s.split('/')[0]; sel.append(o)
    }
  } catch (e) { fail(e) }
}

// ── 실험: 안경 통신 ──
$('#btn-show').onclick = () => Nungil.showText({ text: $<HTMLTextAreaElement>('#txt').value }).then(() => toast('안경에 다시 그렸습니다')).catch(fail)
$('#btn-update').onclick = () => Nungil.updateText({ text: $<HTMLTextAreaElement>('#txt').value }).then(() => toast('글자를 바꿨습니다')).catch(fail)
$<HTMLInputElement>('#chk-raw').onchange = (e) => Nungil.setRawLog({ enabled: (e.target as HTMLInputElement).checked }).catch(fail)

// ── 이벤트 ──
async function listen() {
  if (!Capacitor.isNativePlatform()) {
    drawPage(DEMO)
    markScreen(DEMO)
    showPower({ phone: 82, glasses: 64, glassesCharging: true, case: null })
    showEnv({ region: '서울특별시 광진구', tempC: 7, sky: '흐림', rain: '16시 비 70%', rainDetail: '16시부터 비 예보 (70%)' })
    showCg(cgState)
    showTimer({ label: '', totalMs: 300000, remainMs: 300000, running: false, finished: false })
    renderGestures()
    log('브라우저 미리보기입니다. 실제 동작은 폰 앱에서 확인하세요.')
    return
  }
  await Nungil.addListener('status', (d) => setStatus(d.status, d.detail))
  await Nungil.addListener('screenPage', (d) => { drawPage(d); markScreen(d) })
  await Nungil.addListener('screen', markScreen)
  await Nungil.addListener('drive', (d) => { if (modeKey === 'drive' || modeKey === 'activity') showDrive(d) })
  await Nungil.addListener('env', showEnv)
  await Nungil.addListener('activity', showActivity)
  await Nungil.addListener('power', (p) => { showPower(p); if (!$('#tab-settings').hidden) void refreshGlasses().catch(() => {}) })
  await Nungil.addListener('timer', showTimer)
  await Nungil.addListener('recorder', (r) => { recStamp = Date.now(); if (modeKey === 'record') showRec(r) })
  await Nungil.addListener('chatgpt', showCg)
  await Nungil.addListener('gtasks', (g) => { showGt(g); if (!$('#tab-todo').hidden) void renderTodos().catch(() => {}) })
  await Nungil.addListener('translate', (t) => { if (modeKey === 'translate') showTrans(t) })
  await Nungil.addListener('keyLearned', (d) => { toast(`${d.name} 버튼을 "${COMMAND_NAMES[d.command]}"에 지정했습니다`); void refreshKeymap() })
  await Nungil.addListener('gesture', (d) => feed('#events', `${GESTURE_NAMES[d.gesture] ?? d.gesture} → ${COMMAND_NAMES[d.command]}  [${d.kind ?? '?'}]`, 'cmd'))
  await Nungil.addListener('asrModels', (a) => { if (!$('#tab-settings').hidden) showModels(a) })
  await Nungil.addListener('llm', (l) => { if (!$('#tab-settings').hidden) showLlm(l) })
  // 폰 앱 화면이 닫혀 있던 동안 쌓인 로그를 먼저 채운다
  await Nungil.logRecent({ n: 300 }).then((r) => r.lines.forEach((l) => log(l.line, '', l.t))).catch(() => {})
  await Nungil.addListener('log', (d) => log(d.line, '', d.t))
  await Nungil.addListener('pair', showPair)
  await Nungil.addListener('assistant', showAssistant)
  await Nungil.addListener('glasses', (d) => {
    if (d.kind === 'ack') return
    // 화면 조작 말고 다른 서비스가 보낸 신호(안경 설정·Even AI·화면 주인 등): 앱이 뜻을 풀어 준 글로 보여 준다.
    // 아직 못 푼 신호(known = false)도 지우지 않고 서비스 이름과 "칸 번호=값"으로 보여 준다
    if (d.kind === 'unknown') {
      feed('#events', `${d.service ?? '신호'}: ${d.text ?? d.hex ?? ''}`, d.known ? 'sig' : 'raw')
      return
    }
    const what = d.type !== undefined ? EVENT_NAMES[d.type] ?? `type ${d.type}` : d.kind
    const src = d.source ? `, ${SOURCE_NAMES[d.source] ?? d.source}` : ''
    const extra = d.kind === 'list' ? `, ${d.index}번 "${d.item}"` : ''
    feed('#events', `${what}${src}${extra}`)
  })
  await Nungil.addListener('command', (d) => feed('#events', `명령 ${d.command} (${d.from === 'remote' ? '리모컨' : '안경'})`, 'cmd'))
  await Nungil.addListener('key', (d) => { if (d.down) feed('#keys', `${d.name} (${d.code})${d.command !== 'NONE' ? `  →  ${d.command}` : ''}`) })
  await Nungil.addListener('raw', (d) => log(`raw ${d.arm} sid=0x${d.sid.toString(16)} flag=0x${d.flag.toString(16)} ${d.hex}`, 'raw'))
  await Nungil.addListener('stt', (d) => {
    const eng = sttEngineName(d.engine)
    switch (d.phase) {
      case 'recording': $('#stt-rec').textContent = '녹음 중… 지금 말하세요'; break
      case 'recorded': {
        const db = (d as { peakDb?: number }).peakDb ?? -99
        const sec = ((d as { seconds?: number }).seconds ?? 0).toFixed(1)
        $('#stt-rec').textContent = `${sec}초, 최대 ${db} dB ${db > -30 ? '(잘 들림)' : db > -50 ? '(작음)' : '(거의 무음)'}`
        break
      }
      case 'playing': toast('녹음을 재생합니다'); break
      case 'started': $('#stt-eng').textContent = `${eng}: ${d.message ?? '시작'}`; $('#stt-result').textContent = '…'; $('#stt-result').className = 'stt-result'; break
      case 'ready': $('#stt-eng').textContent = `${eng}: 듣는 중`; break
      case 'speech-begin': $('#stt-eng').textContent = `${eng}: 말소리 감지`; break
      case 'partial': if (d.text) $('#stt-result').textContent = d.text; break
      case 'result':
        $('#stt-eng').textContent = `${eng}: 완료 (${d.ms}ms)`
        $('#stt-result').textContent = d.text || '(빈 결과)'
        $('#stt-result').className = 'stt-result ok'
        break
      case 'error':
        $('#stt-eng').textContent = `${eng || '음성인식'}: 실패`
        $('#stt-result').textContent = d.message ?? '알 수 없는 오류'
        $('#stt-result').className = 'stt-result bad'
        break
      case 'download-requested': toast('한국어 모델 내려받기를 요청했습니다'); break
    }
  })
  const s = await Nungil.status()
  setStatus(s.status)
  void autoConnect(s.status)
  markScreen(await Nungil.screenInfo())
  showPower(await Nungil.power())
  void Nungil.env().then(showEnv).catch(() => {})
  showTimer(await Nungil.timer({}))
  await refreshSettings().catch(() => {})
  await refreshPerms()
  document.addEventListener('visibilitychange', () => {
    if (document.hidden) return
    void refreshPerms().catch(() => {})
    if (!$('#tab-remote').hidden) void refreshRemote().catch(() => {})
  })
}
void listen().catch(fail)
