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
        return Progress(along, off, nxt?.first, nxt?.let { it.second - along }, remain, remainS)
    }

    companion object {
        private const val R = 6_371_000.0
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
