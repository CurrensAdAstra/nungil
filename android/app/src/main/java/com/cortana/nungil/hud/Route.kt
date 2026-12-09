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
    data class Guide(val lat: Double, val lon: Double, val turnType: Int, val text: String)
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
    private val guideAlong: List<Pair<Guide, Double>>
    private var hint = 0

    init {
        for (i in 1 until line.size) cum[i] = cum[i - 1] + dist(line[i - 1], line[i])
        // 안내 지점을 경로선 위 거리로 환산
        guideAlong = guides.map { g -> g to project(g.lat, g.lon, 0, line.size - 1).first }.sortedBy { it.second }
    }

    val lengthM get() = if (cum.isEmpty()) 0.0 else cum.last()

    /** 경로선에 가장 가까운 점: (경로 위 거리, 경로까지 거리) */
    private fun project(lat: Double, lon: Double, from: Int, to: Int): Pair<Double, Double> {
        var bestAlong = 0.0; var bestD = Double.MAX_VALUE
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
            if (d < bestD) { bestD = d; bestAlong = cum[i] + (cum[i + 1] - cum[i]) * tc; hint = i }
        }
        if (points.size == 1) return 0.0 to dist(points[0], p)
        return bestAlong to bestD
    }

    fun progress(lat: Double, lon: Double): Progress {
        // 지난번 위치 근처부터 찾되, 크게 벗어나면 전체에서 다시 찾는다
        var (along, off) = project(lat, lon, hint - 20, hint + 200)
        if (off > 80) { val r = project(lat, lon, 0, points.size); along = r.first; off = r.second }
        val nxt = guideAlong.firstOrNull { it.second > along + 8 }
        val remain = (lengthM - along).coerceAtLeast(0.0)
        val remainS = if (lengthM > 0) (totalTimeS * remain / lengthM).toInt() else 0
        val seg = hint.coerceIn(0, maxOf(0, points.size - 2))
        val brg = if (points.size >= 2) bearing(points[seg], points[seg + 1]) else null
        return Progress(along, off, nxt?.first, nxt?.let { it.second - along }, remain, remainS, brg)
    }

    companion object {
        private const val R = 6_371_000.0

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
         */
        fun offRoute(p: Progress, accuracyM: Float, bearingDeg: Float?, speedMps: Float?): Boolean {
            if (accuracyM >= 40f) return false
            if (p.offRouteM > 50) return true
            val rb = p.bearing ?: return false
            if (bearingDeg == null || speedMps == null || speedMps < 4f) return false
            return p.offRouteM > 30 && angleDiff(bearingDeg.toDouble(), rb) > 70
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
