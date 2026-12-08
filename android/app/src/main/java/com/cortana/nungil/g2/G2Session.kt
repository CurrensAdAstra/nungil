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
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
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
        if (s == Status.READY) { everReady = true; backoff = 0; missed = 0 }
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
        19 -> "19 안경 쪽에서 끊음(다른 앱이 연결 중일 수 있음)"
        22 -> "22 폰 쪽에서 끊음"
        62 -> "62 연결 수립 실패"
        133 -> "133 GATT_ERROR(안드로이드 일반 오류, 재시도로 풀리는 경우 많음)"
        else -> "status=$st"
    }

    // ───────────────────── 검색 ─────────────────────

    private var scanCb: ScanCallback? = null
    private var scanToken = 0

    fun connect() = h.post { userStopped = false; backoff = 0; doConnect() }

    private fun doConnect() {
        if (status == Status.SCANNING || status == Status.CONNECTING || status == Status.PRELUDE || status == Status.READY) return
        val a = adapter
        if (a == null || !a.isEnabled) { setStatus(Status.FAILED, "블루투스가 꺼져 있습니다"); return }
        closeArms()
        // 다시 연결: 아는 기기가 있으면 검색 없이 바로(홀수 번째), 안 되면 검색(짝수 번째)
        val l0 = lastL; val r0 = lastR
        if (l0 != null && r0 != null && backoff % 2 == 1) { log("아는 안경에 바로 다시 연결"); connectArms(l0, r0); return }
        setStatus(Status.SCANNING)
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
                        stopScan()
                        connectArms(bySide['L']!!, bySide['R']!!)
                    }
                }
            }
            override fun onScanFailed(errorCode: Int) {
                h.post { setStatus(Status.FAILED, "검색 실패 $errorCode") }
            }
        }
        val scanner = a.bluetoothLeScanner
        if (scanner == null) { setStatus(Status.FAILED, "BLE 스캐너를 쓸 수 없습니다(블루투스를 껐다 켜 보세요)"); return }
        scanCb = cb
        scanner.startScan(null, ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).build(), cb)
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
            if (ack == null) { setStatus(Status.FAILED, "프렐류드 응답 없음"); return@waitAck }
            val name = "nungil"
            val m = nextMagic()
            waitAck(Envelope.SID_EVENHUB, m) { a2 ->
                if (a2 == null) { setStatus(Status.FAILED, "첫 화면 생성 응답 없음(다른 앱이 연결돼 있나요?)"); return@waitAck }
                createdName = name
                startHeartbeat()
                setStatus(Status.READY) // 첫 화면은 ScreenManager가 그린다
            }
            sendRawFrames(r, Envelope.frame(EvenHub.createStartupList(name, listOf("눈길"), m), nextSeq(), Envelope.SID_EVENHUB, Envelope.FLAG_REQUEST))
        }
        r.write(EvenHub.PRELUDE)
    }

    private fun nextSeq(): Int { val s = transportSeq; transportSeq = (transportSeq + 1) and 0xFF; return s }

    private fun sendRawFrames(arm: Arm, frames: List<ByteArray>) = frames.forEach { arm.write(it) }

    /** pb를 보내고(오른쪽 다리) ack를 기다린다. onAck(null)=시간 초과. */
    fun sendPb(sid: Int, pb: ByteArray, magic: Int, onAck: ((EvenHub.Event?) -> Unit)? = null) = h.post {
        val r = arms['R']
        if (r == null || status != Status.READY && status != Status.PRELUDE) { onAck?.invoke(null); return@post }
        if (onAck != null) waitAck(sid, magic, onAck)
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

    private fun waitAck(sid: Int, magic: Int, cb: (EvenHub.Event?) -> Unit) {
        val key = "$sid:$magic"
        ackWaiters[key] = cb
        h.postDelayed({ ackWaiters.remove(key)?.invoke(null) }, ACK_TIMEOUT_MS)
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
        h.post { thread.quitSafely() }
    }

    // ───────────────────── 수신 ─────────────────────

    private fun onMessage(arm: Arm, msg: Envelope.Reassembler.Message) {
        if (rawLog) listener.onRaw(arm.side, msg.sid, msg.flag, EvenHub.hex(msg.pb))
        // ack 매칭: sid + MagicRandom(필드 2)
        runCatching { onAnyPb?.invoke(arm.side, msg.sid, msg.flag, msg.pb) }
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
            log("$side 연결 중… (${attempts}번째, 본딩=${device.bondState})")
            gatt = device.connectGatt(context, false, cb, BluetoothDevice.TRANSPORT_LE)
        }

        /** 준비 전(서비스 구독 전)에 끊기면 최대 3번까지 다시 시도한다. */
        fun retryIfEarly(status: Int): Boolean {
            if (onReady == null || attempts >= 3) return false
            runCatching { gatt?.close() }
            gatt = null
            ops.clear(); busy = false
            log("$side 연결 실패(${statusName(status)}) → ${attempts + 1}번째 재시도")
            h.postDelayed({ connectOnce() }, 600L * attempts)
            return true
        }

        fun close() {
            runCatching { gatt?.disconnect(); gatt?.close() }
            gatt = null
            ops.clear(); busy = false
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
                        log("$side 연결됨, MTU 요청")
                        enqueue { g.requestMtu(MTU) }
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
                            heartbeatOn = false
                            closeArms()
                            setStatus(Status.DISCONNECTED, "오른쪽 다리 연결이 끊겼습니다(${statusName(st)}) — 자동으로 다시 연결합니다")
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
