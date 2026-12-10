package com.cortana.nungil.hud

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * 경로 안내 계산(안드로이드 의존성 없음). TMAP 경로 응답을 파싱한 결과(경로선 + 안내 지점)를 받아
 * 현재 위치에서 진행 거리·다음 안내·남은 거리·이탈 여부를 계산한다.
 */
class Route(
    /** 경로선 (위도, 경도) */
    line: List<Pair<Double, Double>>,
    /** 안내 지점(출발지 제외) */
    guides: List<Guide>,
    val totalDistanceM: Int,
    val totalTimeS: Int,
) {
    /** at = 경로선에서 이 안내 지점이 놓인 꼭짓점 번호(TMAP 응답은 선과 안내 지점이 순서대로 와서 알 수 있다). 모르면 -1 */
    data class Guide(val lat: Double, val lon: Double, val turnType: Int, val text: String, val at: Int = -1)
    data class Progress(
        val alongM: Double,           // 출발점부터 경로를 따라 온 거리
        val offRouteM: Double,        // 경로선까지의 거리
        val next: Guide?,
        val nextDistM: Double?,
        val remainM: Double,
        val remainS: Int,
        /** 지금 올라탄 경로 구간이 향하는 방위(도, 북=0·동=90). 구간이 없으면 null */
        val bearing: Double? = null,
    )

    val points = line
    private val cum = DoubleArray(line.size)
    /** 구간마다 향하는 방위(도) */
    private val segBrg = DoubleArray(maxOf(0, line.size - 1))
    private val guideAlong: List<Pair<Guide, Double>>
    private var hint = 0
    /** 지난번에 맞춘 경로 위 거리. 경로는 지금 위치에서 시작하므로 처음에는 0 */
    private var lastAlong = 0.0
    // match()가 고른 점: 경로 위 거리, 경로까지 실제 거리, 구간 번호
    private var mAlong = 0.0
    private var mOff = 0.0
    private var mSeg = 0

    init {
        for (i in 1 until line.size) { cum[i] = cum[i - 1] + dist(line[i - 1], line[i]); segBrg[i - 1] = bearing(line[i - 1], line[i]) }
        // 안내 지점을 경로선 위 거리로 환산한다. 안내는 경로 순서대로 오므로 앞 안내보다 뒤에서만 찾는다
        // (같은 길을 갔다가 유턴해 돌아오는 경로에서, 돌아오는 쪽에 있는 "도착"이 가는 쪽에 붙지 않게)
        var fromSeg = 0; var prev = 0.0
        guideAlong = guides.map { g ->
            val a = when {
                g.at in line.indices && dist(line[g.at], g.lat to g.lon) < 30 -> { fromSeg = maxOf(fromSeg, g.at - 1); cum[g.at] }
                match(g.lat, g.lon, fromSeg, line.size - 1, null, prev, 0.0) -> { fromSeg = mSeg; mAlong }
                else -> prev
            }
            prev = maxOf(prev, a)
            g to prev
        }
    }

    val lengthM get() = if (cum.isEmpty()) 0.0 else cum.last()

    /**
     * 경로선에서 이 위치에 맞는 점을 골라 mAlong·mOff·mSeg에 넣는다(구간이 없으면 false).
     * 가장 가까운 구간을 고르되, 같은 길을 되돌아오는 경로(유턴·P턴)에서 건너편이나 나중 구간으로 건너뛰지 않도록
     *  - 달리는 방향(headingDeg)과 100도 넘게 어긋나는 구간은 40m 더 먼 것으로 치고
     *  - 지난 위치(near)에서 경로를 따라 150m 넘게 앞이거나 30m 넘게 뒤인 구간은 jumpM만큼 더 먼 것으로 친다.
     *    거리가 같으면 지난 위치에서 이어지는 쪽, 그중에서도 앞으로 가는 쪽을 고른다.
     * mOff는 고른 구간까지의 실제 거리다.
     */
    private fun match(lat: Double, lon: Double, from: Int, to: Int, headingDeg: Double?, near: Double?, jumpM: Double): Boolean {
        var bestCost = Double.MAX_VALUE; var found = false
        val p = lat to lon
        for (i in maxOf(0, from) until minOf(points.size - 1, to)) {
            val a = points[i]; val b = points[i + 1]
            // 국소 평면 근사(미터)
            val (ax, ay) = local(a, p); val (bx, by) = local(b, p)
            val dx = bx - ax; val dy = by - ay
            val len2 = dx * dx + dy * dy
            val t = if (len2 <= 0) 0.0 else ((-ax) * dx + (-ay) * dy) / len2
            val tc = t.coerceIn(0.0, 1.0)
            val qx = ax + dx * tc; val qy = ay + dy * tc
            val d = sqrt(qx * qx + qy * qy)
            val along = cum[i] + (cum[i + 1] - cum[i]) * tc
            var cost = d
            if (headingDeg != null && len2 > 1.0 && angleDiff(headingDeg, segBrg[i]) > 100) cost += AGAINST_M
            if (near != null) {
                val jump = along - near
                if (jump > 150 || jump < -30) cost += jumpM
                // 거리가 같을 때 가르는 작은 값(최대 2m): 가까이 이어지는 쪽, 그리고 뒤로 가는 쪽보다 앞으로 가는 쪽
                cost += minOf(if (jump >= 0) jump * 0.01 else -jump * 0.05, 2.0)
            }
            if (cost < bestCost) { bestCost = cost; mAlong = along; mOff = d; mSeg = i; found = true }
        }
        return found
    }

    /**
     * 지금 위치가 경로의 어디쯤인지. headingDeg = 달리는 방향(도, 믿을 만할 때만. 모르면 null):
     * 유턴해서 같은 길을 돌아오는 경로에서 가는 쪽과 오는 쪽을 가르는 데 쓴다.
     */
    fun progress(lat: Double, lon: Double, headingDeg: Double? = null): Progress {
        if (points.size < 2) {
            mAlong = 0.0; mSeg = 0; mOff = if (points.isEmpty()) 0.0 else dist(points[0], lat to lon)
        } else {
            // 지난번 위치 근처부터 찾되, 크게 벗어나면 전체에서 다시 찾는다
            val ok = match(lat, lon, hint - 20, hint + 200, headingDeg, lastAlong, JUMP_M)
            if (!ok || mOff > 80) match(lat, lon, 0, points.size, headingDeg, lastAlong, JUMP_M)
        }
        val along = mAlong; val off = mOff
        hint = mSeg; lastAlong = along
        val nxt = guideAlong.firstOrNull { it.second > along + 8 }
        val remain = (lengthM - along).coerceAtLeast(0.0)
        val remainS = if (lengthM > 0) (totalTimeS * remain / lengthM).toInt() else 0
        val brg = if (points.size >= 2) segBrg[hint.coerceIn(0, points.size - 2)] else null
        return Progress(along, off, nxt?.first, nxt?.let { it.second - along }, remain, remainS, brg)
    }

    companion object {
        private const val R = 6_371_000.0
        /** 달리는 방향과 반대로 가는 구간에 얹는 거리(m) */
        private const val AGAINST_M = 40.0
        /** 지난 위치에서 경로를 따라 멀리 건너뛴 구간에 얹는 거리(m) */
        private const val JUMP_M = 25.0

        /** a에서 b를 보는 방위(도, 북=0·동=90) */
        fun bearing(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
            val f1 = Math.toRadians(a.first); val f2 = Math.toRadians(b.first); val dl = Math.toRadians(b.second - a.second)
            val deg = Math.toDegrees(atan2(sin(dl) * cos(f2), cos(f1) * sin(f2) - sin(f1) * cos(f2) * cos(dl)))
            return (deg + 360) % 360
        }

        /** 두 방위의 차이(0~180도) */
        fun angleDiff(a: Double, b: Double): Double { val d = Math.abs(a - b) % 360; return if (d > 180) 360 - d else d }

        /**
         * 이 위치 하나만 보고 경로를 벗어났다고 볼지. (두 번 이어서 그러면 경로를 다시 찾는다.)
         *  - 위치가 부정확하면(오차 40m 이상) 판단하지 않는다
         *  - 경로선에서 50m 넘게 떨어졌거나
         *  - 30m 넘게 떨어진 채로 경로와 70도 넘게 엇갈린 방향으로 달리고 있을 때(잘못 꺾었거나 꺾을 곳을 지나친 경우를 일찍 알아챈다)
         * slackM = 경로를 받았을 때 이미 길에서 떨어져 있던 거리(주차장·건물 안에서 출발). 그만큼은 벗어난 것으로 치지 않는다.
         */
        fun offRoute(p: Progress, accuracyM: Float, bearingDeg: Float?, speedMps: Float?, slackM: Double = 0.0): Boolean {
            if (accuracyM >= 40f) return false
            if (p.offRouteM > 50 + slackM) return true
            val rb = p.bearing ?: return false
            if (bearingDeg == null || speedMps == null || speedMps < 4f) return false
            return p.offRouteM > 30 + slackM && angleDiff(bearingDeg.toDouble(), rb) > 70
        }

        /**
         * 도착으로 볼지(도착하면 길안내를 끝낸다 → 경로를 다시 청하지 않고, 운전 화면이 닫혀 있으면 위치 받기도 끈다).
         *  - 경로 끝 40m 안에 왔을 때. 경로선 가까이에서, 경로와 같은 쪽으로 가고 있을 때만
         *    (목적지가 길 건너편이라 지나쳤다가 유턴해 돌아오는 경로에서, 건너편을 지나갈 때 도착으로 잘못 보지 않게)
         *  - 경로를 벗어났는데 목적지까지 직선으로 150m 안이고 경로도 500m 안 남았을 때:
         *    주차장으로 들어갔거나 건물 앞에 댄 것이므로 다시 찾지 않는다
         * headingDeg = 달리는 방향(도, 믿을 만할 때만. 모르면 null)
         */
        fun arrived(p: Progress, directM: Double, offRoute: Boolean, headingDeg: Double? = null, arriveM: Double = 40.0): Boolean {
            val rb = p.bearing
            val against = rb != null && headingDeg != null && angleDiff(headingDeg, rb) > 120
            return (p.remainM < arriveM && p.offRouteM < 60 && !against) || (offRoute && directM < 150 && p.remainM < 500)
        }
        fun dist(a: Pair<Double, Double>, b: Pair<Double, Double>): Double {
            val dLat = Math.toRadians(b.first - a.first); val dLon = Math.toRadians(b.second - a.second)
            val h = sin(dLat / 2) * sin(dLat / 2) + cos(Math.toRadians(a.first)) * cos(Math.toRadians(b.first)) * sin(dLon / 2) * sin(dLon / 2)
            return 2 * R * atan2(sqrt(h), sqrt(1 - h))
        }
        /** p를 원점으로 한 a의 국소 좌표(미터) */
        private fun local(a: Pair<Double, Double>, p: Pair<Double, Double>): Pair<Double, Double> {
            val x = Math.toRadians(a.second - p.second) * R * cos(Math.toRadians(p.first))
            val y = Math.toRadians(a.first - p.first) * R
            return x to y
        }
    }
}

/**
 * 화면에 보일 속도(km/h). GPS 속도는 일정하게 달려도 ±1km/h씩 흔들려서, 그대로 보이면 큰 숫자 그림을 1초마다 다시 보내게 된다.
 *  - 2km/h 이상 달라졌거나 0이 되면(멈춤) 바로 바꾼다
 *  - 1km/h 차이는 같은 값이 세 번 이어서 올 때만 바꾼다
 */
class SpeedFilter {
    var shown: Int? = null; private set
    private var cand: Int? = null
    private var count = 0

    fun feed(raw: Int?): Int? {
        val s = shown
        if (raw == null || s == null || raw == 0 || Math.abs(raw - s) >= 2) { shown = raw; cand = null; count = 0; return raw }
        if (raw == s) { cand = null; count = 0; return s }
        if (raw == cand) count++ else { cand = raw; count = 1 }
        if (count >= 3) { shown = raw; cand = null; count = 0 }
        return shown
    }

    fun reset() { shown = null; cand = null; count = 0 }
}

/**
 * 경로를 다시 청해도 되는지 정한다. TMAP 호출을 아끼려고 폰의 GPS 위치만으로 판단한다.
 *  - 지난 요청 뒤 8초가 안 됐으면 청하지 않는다
 *  - 지난번에 경로를 청한 자리에서 충분히 움직였을 때만 청한다(같은 자리에서 다시 청하면 같은 경로가 올 뿐이다).
 *    안내를 따르지 않고 이어서 벗어날수록 필요한 거리가 늘어난다: 바로 → 100m → 200m → 400m → 800m → 1km.
 *    경로 위로 돌아와 1분을 달리면 처음으로 돌아간다.
 *  - 지난 요청이 실패했으면(망 끊김 등) 거리와 상관없이 다시 청하되, 사이를 20초 → 40초 → … 최대 160초로 늘린다
 */
class RerouteGate {
    private var lastAt = 0L
    private var lastPos: Pair<Double, Double>? = null
    private var lastOk = true
    private var pendingReroute = false
    private var onRouteSince = 0L
    /** 이어서 경로를 다시 받은 횟수(경로 위에서 1분을 달리면 0) */
    var streak = 0; private set
    /** 실패 뒤 다시 시도하기까지 기다릴 시간(ms). 지난 요청이 성공했으면 0 */
    var retryWaitMs = 0L; private set

    fun reset() { lastAt = 0L; lastPos = null; lastOk = true; pendingReroute = false; onRouteSince = 0L; streak = 0; retryWaitMs = 0L }

    /** 경로를 청했다. reroute = 벗어나서 다시 청한 것(처음 청한 것·실패 뒤 다시 시도는 false) */
    fun requested(now: Long, lat: Double, lon: Double, reroute: Boolean) { lastAt = now; lastPos = lat to lon; pendingReroute = reroute }
    fun succeeded() { lastOk = true; retryWaitMs = 0L; if (pendingReroute) streak++; pendingReroute = false; onRouteSince = 0L }
    fun failed() { lastOk = false; pendingReroute = false; retryWaitMs = if (retryWaitMs == 0L) 20_000L else minOf(retryWaitMs * 2, 160_000L) }

    /** 위치가 올 때마다: 경로 위에 있는지 */
    fun seen(now: Long, onRoute: Boolean) {
        if (!onRoute) { onRouteSince = 0L; return }
        if (onRouteSince == 0L) onRouteSince = now
        if (now - onRouteSince >= 60_000L) streak = 0
    }

    /** 다시 청하려면 지난번 청한 자리에서 움직여야 하는 거리(m) */
    val needMoveM: Int get() = if (streak <= 0) 0 else minOf(1000, 100 shl minOf(streak - 1, 4))

    fun mayReroute(now: Long, lat: Double, lon: Double): Boolean {
        if (now - lastAt < MIN_GAP_MS) return false
        if (!lastOk) return now - lastAt >= retryWaitMs
        val from = lastPos ?: return true
        return Route.dist(from, lat to lon) >= needMoveM
    }

    companion object { const val MIN_GAP_MS = 8_000L }
}
