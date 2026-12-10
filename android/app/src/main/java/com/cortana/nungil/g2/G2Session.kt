package com.cortana.nungil.g2

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import java.util.ArrayDeque
import java.util.UUID

/**
 * G2 안경과의 BLE 세션 (g2-kit ble/ble.ts + session.ts를 안드로이드로 옮김).
 *
 * - 안경 양쪽 다리는 별개의 BLE 기기다. 이름 예: "Even G2_12345_R_..."
 * - 화면·입력은 오른쪽(R) 다리로 주고받는다. 왼쪽(L)은 연결만 유지(마이크 오디오가 L의 6402로 옴).
 * - 모든 BLE 동작은 하나의 작업 스레드("g2")에서 순서대로 처리한다.
 *   안드로이드 GATT는 동시에 한 작업만 받으므로 다리마다 작업 큐를 둔다.
 */
@SuppressLint("MissingPermission") // 권한은 플러그인에서 먼저 확인한다
class G2Session(private val context: Context, private val listener: Listener) {

    interface Listener {
        fun onStatus(status: Status, detail: String)
        fun onEvent(event: EvenHub.Event, arm: Char)
        /** 원시 수신 로그(“hey Even” 같은 미확인 메시지 분석용). rawLog=true일 때만. */
        fun onRaw(arm: Char, sid: Int, flag: Int, pbHex: String)
        fun onRender(arm: Char, data: ByteArray)
        fun onLog(line: String)
        /** 왼쪽 다리(마이크)가 다시 붙었을 때 */
        fun onLeftArm(ready: Boolean) {}
        /** 폰 블루투스 등록(본딩) 상태가 바뀌었을 때(설정 화면 갱신용) */
        fun onBondChanged() {}
    }

    enum class Status { IDLE, SCANNING, CONNECTING, PRELUDE, READY, DISCONNECTED, FAILED }

    companion object {
        val NAME_RE = Regex("""(?:even\s+)?G\d+_(\d+)_([LR])_""", RegexOption.IGNORE_CASE)
        val WRITE_UUID: UUID = UUID.fromString("00002760-08c2-11e1-9073-0e8ac72e5401")
        val NOTIFY_UUID: UUID = UUID.fromString("00002760-08c2-11e1-9073-0e8ac72e5402")
        val RENDER_NOTIFY_UUID: UUID = UUID.fromString("00002760-08c2-11e1-9073-0e8ac72e6402")
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
        const val MTU = 247
        const val HEARTBEAT_MS = 5_000L
        const val SCAN_TIMEOUT_MS = 30_000L
        const val ACK_TIMEOUT_MS = 5_000L
        /** 첫 화면 만들기·다시 그리기 답은 보통 0.2초 안에 온다 → 오래 기다리지 않는다 */
        const val CREATE_TIMEOUT_MS = 2_000L
        /** 연결할 때: 폰에 뜬 등록(페어링) 창을 누르기를 이만큼만 기다리고, 넘으면 등록은 계속 진행되게 둔 채 연결을 먼저 마친다 */
        const val BOND_WAIT_MS = 10_000L
        /** 설정의 "다시 등록": 한쪽 다리의 등록이 끝나기를 기다리는 최대 시간(그 뒤 다른 쪽을 묻는다) */
        const val BOND_TIMEOUT_MS = 35_000L
    }

    private val thread = HandlerThread("g2").apply { start() }
    private val h = Handler(thread.looper)
    private val adapter: BluetoothAdapter? =
        (context.getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager).adapter

    @Volatile var status = Status.IDLE; private set
    @Volatile var rawLog = false

    private var arms = HashMap<Char, Arm>()
    private var transportSeq = 0x40
    private var magic = 100
    private val ackWaiters = HashMap<String, (EvenHub.Event?) -> Unit>()
    private var heartbeatOn = false
    private var missed = 0
    private var createdName: String? = null

    fun nextMagic(): Int { magic = if (magic >= 255) 100 else magic + 1; return magic }

    // ── 자동 다시 연결 ──
    /** 사용자가 직접 끊었으면 다시 붙지 않는다 */
    @Volatile private var userStopped = false
    @Volatile var autoReconnect = true
    private var everReady = false
    private var backoff = 0
    private val BACKOFF_S = intArrayOf(2, 5, 10, 20, 30, 60)
    private var reconnectToken = 0

    private fun setStatus(s: Status, detail: String = "") {
        status = s
        listener.onStatus(s, detail)
        log("상태: $s $detail")
        if (s == Status.READY || s == Status.FAILED || s == Status.DISCONNECTED) createResult = null
        if (s == Status.READY) { everReady = true; backoff = 0; missed = 0; preludeFails = 0 }
        if ((s == Status.DISCONNECTED || (s == Status.FAILED && everReady)) && !userStopped && autoReconnect) scheduleReconnect()
    }

    private fun scheduleReconnect() {
        val d = BACKOFF_S[minOf(backoff, BACKOFF_S.size - 1)]
        backoff++
        val tok = ++reconnectToken
        log("${d}초 뒤 다시 연결합니다")
        h.postDelayed({
            if (tok == reconnectToken && !userStopped && (status == Status.DISCONNECTED || status == Status.FAILED)) doConnect()
        }, d * 1000L)
    }

    private fun log(s: String) = listener.onLog(s)

    /** GATT 상태 코드 설명(로그용). */
    fun statusName(st: Int) = when (st) {
        0 -> "0 정상 종료"
        5, 15 -> "$st 인증/암호화 필요(페어링 필요할 수 있음)"
        8 -> "8 연결 시간 초과(거리·다른 기기 연결 확인)"
        19 -> "19 안경 쪽에서 끊음"
        22 -> "22 폰 쪽에서 끊음"
        62 -> "62 연결 수립 실패"
        133 -> "133 GATT_ERROR(안드로이드 일반 오류, 재시도로 풀리는 경우 많음)"
        else -> "status=$st"
    }

    // ───────────────────── 검색 ─────────────────────

    private var scanCb: ScanCallback? = null
    private var scanToken = 0

    fun connect() = h.post { userStopped = false; backoff = 0; bondFails.clear(); doConnect() }

    // ───────────────────── 폰 등록(페어링) ─────────────────────
    // 안경(순정 펌웨어)은 폰에 등록(본딩)되지 않은 연결을 약 30초 뒤에 스스로 끊는다(끊김 코드 19).
    // 폰 블루투스 설정에서 안경 등록을 지우면 이 상태가 된다 → 등록이 없으면 연결 직후 앱이 등록을 요청한다.

    private var bondReceiver: BroadcastReceiver? = null
    /** 등록이 연달아 안 된 횟수(기기 주소별). 두 번 안 되면 사용자가 다시 연결을 누를 때까지 묻지 않는다 */
    private val bondFails = HashMap<String, Int>()

    private fun watchBonding() {
        if (bondReceiver != null) return
        val rcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                if (i.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
                @Suppress("DEPRECATION")
                val dev: BluetoothDevice? =
                    if (Build.VERSION.SDK_INT >= 33) i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
                    else i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
                val address = dev?.address ?: return
                val state = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR)
                val prev = i.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.ERROR)
                h.post {
                    arms.values.firstOrNull { it.device.address == address }?.onBondState(state, prev)
                    if (address == prefs.getString("L", null) || address == prefs.getString("R", null)) listener.onBondChanged()
                }
            }
        }
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED)
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) context.registerReceiver(rcv, filter, Context.RECEIVER_EXPORTED)
            else context.registerReceiver(rcv, filter)
            bondReceiver = rcv
        }.onFailure { log("등록(페어링) 상태를 받을 수 없습니다: ${it.message}") }
    }

    /** 설정 화면용: 앱에 저장해 둔 안경(양쪽 다리)과 폰 블루투스 등록(본딩) 여부 */
    fun pairInfo(): Map<String, Any?> {
        fun side(key: String): Map<String, Any?>? {
            val address = prefs.getString(key, null) ?: return null
            val bond = runCatching { adapter?.getRemoteDevice(address)?.bondState }.getOrNull() ?: BluetoothDevice.BOND_NONE
            return mapOf("tail" to address.takeLast(5), "bonded" to (bond == BluetoothDevice.BOND_BONDED), "bonding" to (bond == BluetoothDevice.BOND_BONDING))
        }
        return mapOf("left" to side("L"), "right" to side("R"))
    }

    /**
     * 설정 화면의 "다시 등록": 앱에 저장해 둔 안경(양쪽 다리 주소)을 폰 블루투스에 다시 등록(본딩)한다.
     * 등록은 BLE 연결 위에서 해야 한다 → 연결돼 있으면 그 연결에서 오른쪽 → 왼쪽 순서로 한 번씩 묻고,
     * 아니면 연결부터 한다(연결 직후에 묻는다).
     */
    fun pairGlasses() = h.post {
        bondFails.clear()
        val k = known()
        if (k == null) { log("저장된 안경이 없습니다 — 먼저 연결해서 안경을 찾아 주세요"); return@post }
        val (l, r) = k
        if (l.bondState == BluetoothDevice.BOND_BONDED && r.bondState == BluetoothDevice.BOND_BONDED) {
            log("안경 양쪽 다리 모두 이미 폰에 등록돼 있습니다"); listener.onBondChanged(); return@post
        }
        log("저장된 안경(오른쪽 …${r.address.takeLast(5)}, 왼쪽 …${l.address.takeLast(5)})을 폰에 다시 등록합니다")
        when (status) {
            Status.READY, Status.PRELUDE -> {
                val right = arms['R']; val left = arms['L']
                val askLeft = { if (left != null) left.requestBond { listener.onBondChanged() } else listener.onBondChanged() }
                if (right != null) right.requestBond(askLeft) else askLeft()
            }
            Status.CONNECTING, Status.SCANNING -> log("연결하는 중입니다 — 연결되면 바로 등록을 묻습니다")
            else -> { userStopped = false; backoff = 0; doConnect() }
        }
    }

    // 아는 안경(주소)은 폰에 저장해 둔다 → 앱을 다시 켜도, 화면이 꺼져 있어도 검색 없이 바로 붙는다
    private val prefs by lazy { context.getSharedPreferences("glasses", Context.MODE_PRIVATE) }
    private fun known(): Pair<BluetoothDevice, BluetoothDevice>? {
        lastL?.let { l -> lastR?.let { r -> return l to r } }
        val a = adapter ?: return null
        val l = prefs.getString("L", null) ?: return null
        val r = prefs.getString("R", null) ?: return null
        return runCatching { a.getRemoteDevice(l) to a.getRemoteDevice(r) }.getOrNull()
    }
    /** 저장된 안경 잊기(다른 안경을 쓸 때) */
    fun forgetGlasses() = h.post { prefs.edit().clear().apply(); lastL = null; lastR = null; log("저장된 안경을 지웠습니다") }

    private var lastScanAt = 0L

    private fun doConnect() {
        if (status == Status.SCANNING || status == Status.CONNECTING || status == Status.PRELUDE || status == Status.READY) return
        val a = adapter
        if (a == null || !a.isEnabled) { setStatus(Status.FAILED, "블루투스가 꺼져 있습니다"); return }
        closeArms()
        // 아는 안경이면 처음 두 번은 검색 없이 바로, 그다음부터 검색과 번갈아
        val k = known()
        if (k != null && (backoff <= 1 || backoff % 2 == 1)) { log("아는 안경에 바로 다시 연결"); connectArms(k.first, k.second); return }
        // 안드로이드는 30초에 검색 5번을 넘기면 말없이 결과를 안 준다 → 검색 사이 최소 7초
        val wait = 7_000L - (System.currentTimeMillis() - lastScanAt)
        if (wait > 0) { h.postDelayed({ doConnect() }, wait); return }
        lastScanAt = System.currentTimeMillis()
        setStatus(Status.SCANNING)
        val prefer = prefs.getString("serial", null)
        val found = HashMap<String, HashMap<Char, BluetoothDevice>>() // serial → side → device
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                val name = result.scanRecord?.deviceName ?: result.device.name ?: return
                val m = NAME_RE.find(name) ?: return
                val serial = m.groupValues[1]
                val side = m.groupValues[2].uppercase()[0]
                h.post {
                    val bySide = found.getOrPut(serial) { HashMap() }
                    if (bySide.put(side, result.device) == null) log("발견: $name")
                    if (bySide.size == 2 && status == Status.SCANNING) {
                        // 저장된 안경과 다른 안경이 먼저 보이면 3초 더 기다려 본다(근처의 남의 G2)
                        val l = bySide['L']!!; val r = bySide['R']!!
                        val mine = prefs.getString("L", null).let { it == null || it == l.address } || serial == prefer
                        if (mine) { stopScan(); connectArms(l, r) }
                        else h.postDelayed({ if (status == Status.SCANNING) { log("저장된 안경이 안 보여 새 안경에 연결: $serial"); stopScan(); connectArms(l, r) } }, 3_000)
                    }
                }
            }
            override fun onScanFailed(errorCode: Int) {
                h.post { setStatus(Status.FAILED, "검색 실패 $errorCode" + if (errorCode == 2 || errorCode == 6) "(검색을 너무 자주 했어요. 잠시 뒤 다시)" else "") }
            }
        }
        val scanner = a.bluetoothLeScanner
        if (scanner == null) { setStatus(Status.FAILED, "BLE 스캐너를 쓸 수 없습니다(블루투스를 껐다 켜 보세요)"); return }
        scanCb = cb
        // 폰 화면이 꺼져 있으면 조건 없는 검색은 결과가 안 온다 → 아는 주소가 있으면 주소로 거른 검색
        val filters = k?.let { (l, r) -> listOf(ScanFilter.Builder().setDeviceAddress(l.address).build(), ScanFilter.Builder().setDeviceAddress(r.address).build()) }
        scanner.startScan(filters, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
        val token = ++scanToken // 이전 검색의 시간 초과가 새 검색을 끊지 않도록
        h.postDelayed({
            if (token == scanToken && status == Status.SCANNING) {
                stopScan()
                val seen = found.values.flatMap { it.keys }.joinToString(",")
                setStatus(Status.FAILED, "안경 양쪽 다리를 다 찾지 못했습니다(보인 쪽: ${seen.ifEmpty { "없음" }}). 안경을 케이스에서 꺼내 깨운 뒤 다시 시도하세요.")
            }
        }, SCAN_TIMEOUT_MS)
    }

    private fun stopScan() {
        scanCb?.let { runCatching { adapter?.bluetoothLeScanner?.stopScan(it) } }
        scanCb = null
    }

    // ───────────────────── 연결 ─────────────────────

    private var lastL: BluetoothDevice? = null
    private var lastR: BluetoothDevice? = null

    private fun connectArms(l: BluetoothDevice, r: BluetoothDevice) {
        lastL = l; lastR = r
        val serial = (l.name ?: "").let { NAME_RE.find(it)?.groupValues?.get(1) }
        prefs.edit().putString("L", l.address).putString("R", r.address).apply { serial?.let { putString("serial", it) } }.apply()
        setStatus(Status.CONNECTING)
        val right = Arm('R', r)
        val left = Arm('L', l)
        arms['R'] = right; arms['L'] = left
        // 삼성 기기는 검색을 멈춘 직후·동시 연결 시 status 133으로 잘 끊긴다 → 잠깐 쉬고, 오른쪽 → 왼쪽 순서로.
        val startPrelude = { h.postDelayed({ runPrelude() }, 800) } // g2-kit과 같이 잠깐 안정화
        h.postDelayed({
            right.open(
                ready = {
                    h.postDelayed({
                        left.open(
                            ready = { startPrelude() },
                            // 왼쪽은 화면·입력에 필수가 아니다(마이크 오디오만 L로 옴) → 실패해도 오른쪽만으로 진행
                            giveUp = { arms.remove('L'); log("경고: 왼쪽 다리 연결 실패 — 오른쪽만으로 진행합니다(마이크는 안 될 수 있음)"); startPrelude() },
                        )
                    }, 300)
                },
                giveUp = { setStatus(Status.FAILED, "오른쪽 다리에 연결하지 못했습니다") },
            )
        }, 400)
    }

    /** 준비 뒤 끊긴 왼쪽 다리를 다시 붙인다(오른쪽이 살아 있는 동안) */
    private fun reopenLeft(device: BluetoothDevice, n: Int) {
        h.postDelayed({
            if (status != Status.READY || arms['L'] != null || userStopped) return@postDelayed
            val left = Arm('L', device)
            arms['L'] = left
            left.open(
                ready = { log("왼쪽 다리 다시 연결됨"); listener.onLeftArm(true) },
                giveUp = { arms.remove('L'); if (n < 6) reopenLeft(device, n + 1) else log("왼쪽 다리를 다시 붙이지 못함(마이크 안 됨)") },
            )
        }, minOf(30_000L, 2_000L * n))
    }

    private fun runPrelude() {
        val r = arms['R'] ?: return
        setStatus(Status.PRELUDE)
        waitAck(EvenHub.PRELUDE_SID, EvenHub.PRELUDE_MAGIC) { ack ->
            if (ack == null) { preludeFailed("프렐류드 응답 없음"); return@waitAck }
            createStartup(r, attempt = 0)
        }
        r.write(EvenHub.PRELUDE)
    }

    /**
     * 첫 화면 만들기. 끊겼다 다시 붙으면 안경이 예전 화면(세션)을 아직 쥐고 있어서
     * '첫 화면 생성'(Cmd 0)에 답하지 않는 경우가 있다 → 순서대로 되살려 본다.
     *  0) 첫 화면 생성  1) 예전 화면 위에 다시 그리기(Cmd 7)  2) 예전 화면 닫기(Cmd 11) 후 첫 화면 생성
     */
    private fun createStartup(r: Arm, attempt: Int) {
        val name = "nungil"
        val m = nextMagic()
        val ok = {
            createdName = name
            startHeartbeat()
            setStatus(Status.READY) // 화면은 ScreenManager가 그린다
        }
        when (attempt) {
            0, 2 -> {
                var done = false
                val next = { why: String ->
                    if (attempt == 0) { log("$why → 예전 화면이 남았는지 확인"); createStartup(r, 1) }
                    else preludeFailed("$why(안경을 껐다 켜 보세요)")
                }
                // 안경은 생성 응답(Cmd 1)을 MagicRandom 없이 보내기도 한다 → 결과 코드로 따로 받는다
                createResult = { code ->
                    if (!done) {
                        done = true; ackWaiters.remove("${Envelope.SID_EVENHUB}:$m")
                        if (code == 0) ok() else next("첫 화면 생성 거절(코드 $code)")
                    }
                }
                waitAck(Envelope.SID_EVENHUB, m, CREATE_TIMEOUT_MS) { a ->
                    if (done) return@waitAck
                    done = true; createResult = null
                    if (a != null) ok() else next("첫 화면 생성 응답 없음")
                }
                sendRawFrames(r, Envelope.frame(EvenHub.createStartupList(name, listOf("눈길"), m), nextSeq(), Envelope.SID_EVENHUB, Envelope.FLAG_REQUEST))
            }
            1 -> {
                waitAck(Envelope.SID_EVENHUB, m, CREATE_TIMEOUT_MS) { a ->
                    if (a != null) { log("예전 화면이 살아 있어 이어서 씁니다"); ok(); return@waitAck }
                    log("예전 화면 닫고 첫 화면을 다시 만듭니다")
                    val m2 = nextMagic()
                    sendRawFrames(r, Envelope.frame(EvenHub.shutdown(m2), nextSeq(), Envelope.SID_EVENHUB, Envelope.FLAG_REQUEST))
                    h.postDelayed({
                        if (status != Status.PRELUDE || arms['R'] !== r) return@postDelayed
                        // 화면을 닫으면 안경 쪽 앱 시작 상태도 지워질 수 있다 → 인사(프렐류드)부터 다시 하고 첫 화면을 만든다
                        waitAck(EvenHub.PRELUDE_SID, EvenHub.PRELUDE_MAGIC, CREATE_TIMEOUT_MS) { _ ->
                            if (status == Status.PRELUDE && arms['R'] === r) createStartup(r, 2)
                        }
                        r.write(EvenHub.PRELUDE)
                    }, 1_500)
                }
                sendRawFrames(r, Envelope.frame(EvenHub.rebuildText(textName, "눈길", m), nextSeq(), Envelope.SID_EVENHUB, Envelope.FLAG_REQUEST))
            }
        }
    }

    /** 첫 화면을 못 만들면 연결을 붙잡고 있지 말고 깨끗이 끊은 뒤 짧게 쉬고 다시 붙는다(안경이 19로 끊기 전에) */
    private fun preludeFailed(why: String) {
        heartbeatOn = false
        closeArms()
        preludeFails++
        if (backoff > 2 && preludeFails <= 3) backoff = 2          // 처음 몇 번은 10초 안에 다시
        setStatus(Status.FAILED, why)
        if (!everReady && !userStopped && autoReconnect) scheduleReconnect()   // everReady면 setStatus가 이미 예약
    }
    private var preludeFails = 0
    /** 첫 화면 생성 결과(0=성공)를 기다리는 중이면 */
    private var createResult: ((Int) -> Unit)? = null

    private fun nextSeq(): Int { val s = transportSeq; transportSeq = (transportSeq + 1) and 0xFF; return s }

    private fun sendRawFrames(arm: Arm, frames: List<ByteArray>) = frames.forEach { arm.write(it) }

    /** pb를 보내고(오른쪽 다리) ack를 기다린다. onAck(null)=시간 초과. */
    fun sendPb(sid: Int, pb: ByteArray, magic: Int, onAck: ((EvenHub.Event?) -> Unit)? = null) = h.post {
        val r = arms['R']
        if (r == null || status != Status.READY && status != Status.PRELUDE) { onAck?.invoke(null); return@post }
        if (onAck != null) waitAck(sid, magic, ACK_TIMEOUT_MS, onAck)
        sendRawFrames(r, Envelope.frame(pb, nextSeq(), sid, Envelope.FLAG_REQUEST))
    }

    private val rawWaiters = HashMap<String, (ByteArray?) -> Unit>()
    /** 화면 말고 다른 하위 시스템(설정 0x09, 안경집 0x81 등): 응답 pb를 그대로 돌려준다 */
    fun request(sid: Int, pb: ByteArray, magic: Int, onReply: (ByteArray?) -> Unit) = h.post {
        val r = arms['R']
        if (r == null || status != Status.READY) { onReply(null); return@post }
        val key = "$sid:$magic"
        rawWaiters[key] = onReply
        h.postDelayed({ rawWaiters.remove(key)?.invoke(null) }, ACK_TIMEOUT_MS)
        sendRawFrames(r, Envelope.frame(pb, nextSeq(), sid, Envelope.FLAG_REQUEST))
    }

    /** 모든 수신 pb를 엿듣는다(배터리 알림 등) */
    @Volatile var onAnyPb: ((arm: Char, sid: Int, flag: Int, pb: ByteArray) -> Unit)? = null
    /** 엿듣는 쪽이 더 있을 때("헤이 이븐" 신호 등). 세션 스레드에서 부른다 */
    val pbTaps = java.util.concurrent.CopyOnWriteArrayList<(arm: Char, sid: Int, flag: Int, pb: ByteArray) -> Unit>()

    private fun waitAck(sid: Int, magic: Int, timeoutMs: Long = ACK_TIMEOUT_MS, cb: (EvenHub.Event?) -> Unit) {
        val key = "$sid:$magic"
        ackWaiters[key] = cb
        // 같은 번호로 새로 기다리기 시작한 것을 예전 시간 초과가 끊지 않게, 자기 것일 때만 정리한다
        h.postDelayed({ if (ackWaiters[key] === cb) { ackWaiters.remove(key); cb(null) } }, timeoutMs)
    }

    // ───────────────────── 화면 ─────────────────────

    private val textName = "nungil_t"

    /** 전체 화면 텍스트. 첫 번째는 REBUILD, 같은 모양이면 이후에도 REBUILD(가장 단순하고 확실). */
    fun showText(text: String, onDone: ((Boolean) -> Unit)? = null) {
        val m = nextMagic()
        sendPb(Envelope.SID_EVENHUB, EvenHub.rebuildText(textName, text.take(900), m), m) { onDone?.invoke(it != null) }
    }

    /** 깜빡임 없는 글자 갱신(Cmd=5). showText로 컨테이너를 만든 뒤에만. */
    fun updateText(text: String, onDone: ((Boolean) -> Unit)? = null) {
        val m = nextMagic()
        sendPb(Envelope.SID_EVENHUB, EvenHub.textUpgrade(1, textName, text.take(900), m), m) { onDone?.invoke(it != null) }
    }

    fun setMic(on: Boolean, onDone: ((Boolean) -> Unit)? = null) {
        val m = nextMagic()
        sendPb(Envelope.SID_EVENHUB, EvenHub.audioControl(on, m), m) { onDone?.invoke(it != null) }
    }

    private fun startHeartbeat() {
        if (heartbeatOn) return
        heartbeatOn = true
        val tick = object : Runnable {
            override fun run() {
                if (!heartbeatOn) return
                if (status == Status.READY) {
                    val m = nextMagic()
                    sendPb(Envelope.SID_EVENHUB, EvenHub.heartbeat(m), m) { ack ->
                        if (ack != null) { missed = 0; return@sendPb }
                        missed++
                        log("하트비트 응답 없음($missed)")
                        // 안경이 앱 화면을 닫은 것: 연결은 살아 있으니 인사부터 다시
                        if (missed >= 4 && status == Status.READY) { missed = 0; log("안경 앱 화면 다시 열기"); runPrelude() }
                    }
                }
                h.postDelayed(this, HEARTBEAT_MS)
            }
        }
        h.postDelayed(tick, HEARTBEAT_MS)
    }

    /** 사용자가 끊기(다시 붙지 않음) */
    fun disconnect() = h.post {
        userStopped = true
        reconnectToken++
        stopScan()
        heartbeatOn = false
        closeArms()
        setStatus(Status.DISCONNECTED)
    }

    private fun closeArms() {
        arms.values.forEach { it.close() }
        arms.clear()
        ackWaiters.clear()
        createdName = null
    }

    fun shutdown() {
        disconnect()
        h.post {
            bondReceiver?.let { runCatching { context.unregisterReceiver(it) } }
            bondReceiver = null
            thread.quitSafely()
        }
    }

    // ───────────────────── 수신 ─────────────────────

    private fun onMessage(arm: Arm, msg: Envelope.Reassembler.Message) {
        if (rawLog) listener.onRaw(arm.side, msg.sid, msg.flag, EvenHub.hex(msg.pb))
        // ack 매칭: sid + MagicRandom(필드 2)
        runCatching { onAnyPb?.invoke(arm.side, msg.sid, msg.flag, msg.pb) }
        for (t in pbTaps) runCatching { t(arm.side, msg.sid, msg.flag, msg.pb) }
        if (msg.sid == Envelope.SID_EVENHUB) createResult?.let { cb ->
            val m = PbReader.parse(msg.pb)
            if (m != null && m.uint(1) == EvenHub.Cmd.OS_RESPONSE_CREATE) {
                val code = m.message(3)?.uint(1) ?: 0
                log("첫 화면 생성 응답: 코드 $code")
                createResult = null; cb(code); return
            }
        }
        val magic = EvenHub.magicOf(msg.pb)
        if (magic != null) {
            rawWaiters.remove("${msg.sid}:$magic")?.let { cb -> cb(msg.pb); return }
            ackWaiters.remove("${msg.sid}:$magic")?.let { cb ->
                cb(EvenHub.decode(msg.sid, msg.flag, msg.pb)); return
            }
        }
        if (msg.flag == Envelope.FLAG_NOTIFY || msg.flag == Envelope.FLAG_NOTIFY_ALT) {
            val ev = EvenHub.decode(msg.sid, msg.flag, msg.pb)
            if (ev is EvenHub.Event.Sys && ev.type in listOf(EvenHub.EventType.SYSTEM_EXIT, EvenHub.EventType.ABNORMAL_EXIT)) {
                log("안경이 앱 화면을 닫았습니다(type=${ev.type})")
                // 비정상 종료면 바로 다시 연다(사용자가 메뉴로 나간 경우는 하트비트가 안 될 때만)
                if (ev.type == EvenHub.EventType.ABNORMAL_EXIT && status == Status.READY) h.postDelayed({ if (status == Status.READY) runPrelude() }, 1500)
            }
            listener.onEvent(ev, arm.side)
        }
    }

    // ───────────────────── 다리 하나(GATT) ─────────────────────

    private inner class Arm(val side: Char, val device: BluetoothDevice) {
        private var gatt: BluetoothGatt? = null
        private var writeChar: BluetoothGattCharacteristic? = null
        private val ops = ArrayDeque<() -> Boolean>() // true=콜백 대기, false=즉시 다음
        private var busy = false
        private val reasm = Envelope.Reassembler()
        private var onReady: (() -> Unit)? = null
        private var onGiveUp: (() -> Unit)? = null

        private var attempts = 0

        fun open(ready: () -> Unit, giveUp: (() -> Unit)? = null) {
            onReady = ready
            onGiveUp = giveUp
            attempts = 0
            connectOnce()
        }

        private fun connectOnce() {
            attempts++
            watchBonding()
            log("$side 연결 중… (${attempts}번째, 본딩=${device.bondState})")
            gatt = device.connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE)
        }

        // ── 폰 등록(페어링) ──
        // 등록이 진행되는 동안 서비스 찾기를 같이 하면 폰에 따라 꼬일 수 있어, 연결 직후 잠깐(BOND_WAIT_MS) 등록부터 기다린다.
        // 사용자가 등록 창을 늦게 누르거나 안 눌러도 연결은 예전처럼 진행되고, 등록은 뒤에서 계속된다.
        private var afterBond: (() -> Unit)? = null   // 등록이 끝나면(또는 기다리다 지치면) 이어서 할 일
        private var bondTimer: Runnable? = null
        private var bondPending = false                // 등록을 요청했고 아직 결과(됨/안 됨)를 못 받음

        private fun bondThen(waitMs: Long, next: () -> Unit) {
            val st = device.bondState
            if (st == BluetoothDevice.BOND_BONDED) { next(); return }
            if (st == BluetoothDevice.BOND_NONE) {
                if ((bondFails[device.address] ?: 0) >= 2) {
                    log("$side 등록(페어링) 없이 진행합니다 — 안경이 30초쯤 뒤 끊을 수 있어요. 설정의 \"다시 등록\"으로 다시 물을 수 있습니다")
                    next(); return
                }
                val started = runCatching { device.createBond() }.getOrDefault(false)
                if (!started) { log("$side 등록(페어링)을 시작하지 못했습니다(다른 쪽 등록이 진행 중일 수 있음) — 등록 없이 진행"); next(); return }
            }
            bondPending = true
            log("$side 폰에 등록(페어링) 요청 — 폰에 뜨는 등록 창(또는 알림)에서 허용해 주세요")
            afterBond = next
            val t = Runnable { if (afterBond != null) { log("$side 등록(페어링) 답이 아직 없습니다 — 기다리지 않고 다음으로 넘어갑니다(등록 창은 그대로 눌러도 됩니다)"); bondDone() } }
            bondTimer = t
            h.postDelayed(t, waitMs)
        }

        /** 연결된 채로 등록만 다시 요청(설정 화면의 "다시 등록"). 끝나면(되든 안 되든) next */
        fun requestBond(next: () -> Unit) {
            if (gatt == null || bondPending || afterBond != null || device.bondState != BluetoothDevice.BOND_NONE) { next(); return }
            bondThen(BOND_TIMEOUT_MS, next)
        }

        private fun bondFailed() { bondFails[device.address] = (bondFails[device.address] ?: 0) + 1 }

        /** 폰은 한 번에 한 기기만 등록한다 → 이쪽이 끝나면, 연결돼 있는데 아직 못 물어본 다른 쪽 다리를 이어서 묻는다 */
        private fun askOtherArm() = arms.values.forEach { if (it !== this) it.requestBond {} }

        private fun bondDone() {
            bondTimer?.let { h.removeCallbacks(it) }
            bondTimer = null
            val n = afterBond
            afterBond = null
            n?.invoke()
        }

        /** 연결을 버릴 때: 등록 결과를 기다리던 중이었다면 실패 한 번으로 센다 */
        private fun cancelBondWait() {
            if (bondPending) { bondPending = false; bondFailed() }
            bondTimer?.let { h.removeCallbacks(it) }
            bondTimer = null
            afterBond = null
        }

        /** 시스템이 알려 주는 등록 상태 변화(작업 스레드에서 불린다) */
        fun onBondState(state: Int, prev: Int) {
            when (state) {
                BluetoothDevice.BOND_BONDING -> log("$side 등록(페어링) 진행 중…")
                BluetoothDevice.BOND_BONDED -> {
                    bondPending = false; bondFails.remove(device.address)
                    log("$side 폰에 등록(페어링)됨")
                    bondDone(); askOtherArm()
                }
                BluetoothDevice.BOND_NONE -> when {
                    bondPending -> {
                        bondPending = false; bondFailed()
                        log("$side 등록(페어링)이 안 됐습니다(거절·시간 초과·안경이 거부) — 등록 없이 진행")
                        bondDone(); askOtherArm()
                    }
                    prev == BluetoothDevice.BOND_BONDED -> log("$side 폰 등록(페어링)이 풀렸습니다 — 안경이 30초쯤 뒤 끊을 수 있어요")
                    prev == BluetoothDevice.BOND_BONDING -> log("$side 등록(페어링)이 안 됐습니다")
                }
            }
        }

        /** 준비 전(서비스 구독 전)에 끊기면 최대 3번까지 다시 시도한다. */
        fun retryIfEarly(status: Int): Boolean {
            if (onReady == null || attempts >= 3) return false
            runCatching { gatt?.close() }
            gatt = null
            ops.clear(); busy = false
            cancelBondWait()
            log("$side 연결 실패(${statusName(status)}) → ${attempts + 1}번째 재시도")
            h.postDelayed({ connectOnce() }, 600L * attempts)
            return true
        }

        fun close() {
            runCatching { gatt?.disconnect(); gatt?.close() }
            gatt = null
            ops.clear(); busy = false
            cancelBondWait()
        }

        fun write(frame: ByteArray) = enqueue {
            val g = gatt; val c = writeChar
            if (g == null || c == null) return@enqueue false
            if (Build.VERSION.SDK_INT >= 33) {
                val rc = g.writeCharacteristic(c, frame, BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE)
                if (rc != BluetoothGatt.GATT_SUCCESS) log("$side 쓰기 거부 rc=$rc (조각 유실)")
                rc == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                @Suppress("DEPRECATION")
                c.value = frame
                @Suppress("DEPRECATION")
                g.writeCharacteristic(c)
            }
        }

        private fun enqueue(op: () -> Boolean) = h.post { ops.add(op); pump() }

        private var opToken = 0

        private fun pump() {
            while (!busy && ops.isNotEmpty()) {
                val op = ops.poll() ?: return
                busy = op()
                if (busy) {
                    val token = ++opToken
                    // 콜백이 끝내 안 오면 2초 뒤 다음 작업으로 넘어간다
                    h.postDelayed({ if (busy && token == opToken) { log("$side GATT 콜백 시간 초과"); busy = false; pump() } }, 2_000)
                }
            }
        }

        private fun opDone() {
            h.post { busy = false; pump() }
        }

        private fun subscribe(g: BluetoothGatt, ch: BluetoothGattCharacteristic) = enqueue {
            g.setCharacteristicNotification(ch, true)
            val d = ch.getDescriptor(CCCD) ?: return@enqueue false
            if (Build.VERSION.SDK_INT >= 33) {
                g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothGatt.GATT_SUCCESS
            } else {
                @Suppress("DEPRECATION")
                d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                @Suppress("DEPRECATION")
                g.writeDescriptor(d)
            }
        }

        private val cb = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(g: BluetoothGatt, st: Int, newState: Int) {
                h.post {
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        if (gatt !== g) return@post // 이미 버린 연결
                        log(if (device.bondState == BluetoothDevice.BOND_BONDED) "$side 연결됨, MTU 요청" else "$side 연결됨 — 폰에 등록(페어링) 안 된 안경(본딩=${device.bondState})")
                        bondThen(BOND_WAIT_MS) { if (gatt === g) enqueue { g.requestMtu(MTU) } }
                    } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                        log("$side 연결 끊김 (${statusName(st)})")
                        if (arms[side] !== this@Arm) return@post // 이미 버린 연결
                        if (retryIfEarly(st)) return@post
                        if (onReady != null) { // 준비 전에 재시도까지 다 실패
                            onReady = null
                            close()
                            onGiveUp?.invoke(); onGiveUp = null
                            return@post
                        }
                        if (side == 'L') { // 준비 후 왼쪽만 끊김: 화면은 계속 쓸 수 있다 → 마이크 때문에 다시 붙인다
                            arms.remove('L'); close()
                            log("왼쪽 다리 연결이 끊겼습니다(화면은 계속 동작) → 다시 붙이는 중")
                            listener.onLeftArm(false)
                            reopenLeft(device, 1)
                            return@post
                        }
                        if (status != Status.DISCONNECTED && status != Status.IDLE) {
                            // 등록 안 된 폰이면 안경이 약 30초 만에 끊는다(19) → 원인을 같이 알려 준다
                            val unbonded = st == 19 && device.bondState != BluetoothDevice.BOND_BONDED
                            val why = statusName(st) + if (unbonded) " · 폰에 안경이 등록(페어링)돼 있지 않아 30초쯤 뒤 끊긴 것으로 보입니다" else ""
                            heartbeatOn = false
                            closeArms()
                            setStatus(Status.DISCONNECTED, "오른쪽 다리 연결이 끊겼습니다($why) — 자동으로 다시 연결합니다")
                        }
                    }
                }
            }

            override fun onMtuChanged(g: BluetoothGatt, mtu: Int, st: Int) {
                h.post {
                    log("$side MTU=$mtu")
                    if (mtu < 8 + Envelope.DEFAULT_CHUNK + 3) log("경고: MTU가 작습니다($mtu). 조각 크기를 줄여야 할 수 있어요.")
                    enqueue { g.discoverServices() }
                }
                opDone()
            }

            override fun onServicesDiscovered(g: BluetoothGatt, st: Int) {
                h.post {
                    val all = g.services.flatMap { it.characteristics }
                    writeChar = all.firstOrNull { it.uuid == WRITE_UUID }
                    val notify = all.firstOrNull { it.uuid == NOTIFY_UUID }
                    val render = all.firstOrNull { it.uuid == RENDER_NOTIFY_UUID }
                    if (writeChar == null || notify == null) {
                        setStatus(Status.FAILED, "$side: 쓰기/알림 특성을 찾지 못했습니다")
                        return@post
                    }
                    subscribe(g, notify)
                    if (render != null) subscribe(g, render)
                    enqueue { val r = onReady; onReady = null; onGiveUp = null; r?.invoke(); false }
                }
                opDone()
            }

            override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, st: Int) {
                if (st != BluetoothGatt.GATT_SUCCESS) log("$side 알림 구독 실패 status=$st")
                opDone()
            }

            override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, st: Int) {
                if (st != BluetoothGatt.GATT_SUCCESS) log("$side 쓰기 실패 status=$st")
                opDone()
            }

            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) =
                handleNotify(c.uuid, value)

            @Deprecated("API 33 미만용")
            override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
                @Suppress("DEPRECATION")
                if (Build.VERSION.SDK_INT < 33) handleNotify(c.uuid, c.value ?: return)
            }
        }

        private fun handleNotify(uuid: UUID, value: ByteArray) {
            val copy = value.copyOf()
            h.post {
                if (uuid == RENDER_NOTIFY_UUID) { listener.onRender(side, copy); return@post }
                val msg = reasm.push(copy) ?: return@post
                onMessage(this, msg)
            }
        }
    }
}
