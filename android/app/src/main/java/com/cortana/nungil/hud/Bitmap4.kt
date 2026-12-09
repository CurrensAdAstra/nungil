package com.cortana.nungil.hud

import kotlin.math.cos
import kotlin.math.sin

/**
 * 안경 이미지 컨테이너용 4비트 비트맵(0=투명/꺼짐, 15=가장 밝음). 안드로이드 의존성 없음.
 * 펌웨어에는 4bpp BMP 파일 그대로 보낸다(g2-kit ble/image.ts 형식: 16단계 회색 팔레트, 아래→위 행, 4바이트 정렬).
 */
class Bitmap4(val w: Int, val h: Int) {
    val px = ByteArray(w * h)

    operator fun get(x: Int, y: Int): Int = if (x in 0 until w && y in 0 until h) px[y * w + x].toInt() else 0
    operator fun set(x: Int, y: Int, v: Int) { if (x in 0 until w && y in 0 until h) px[y * w + x] = (v and 15).toByte() }

    fun fillRect(x0: Int, y0: Int, rw: Int, rh: Int, v: Int = 15) {
        for (y in maxOf(0, y0) until minOf(h, y0 + rh)) for (x in maxOf(0, x0) until minOf(w, x0 + rw)) px[y * w + x] = v.toByte()
    }

    /** 다각형 채우기(짝-홀 규칙, 픽셀 중심 표본) */
    fun fillPolygon(pts: List<Pair<Double, Double>>, v: Int = 15) {
        if (pts.size < 3) return
        val minY = maxOf(0, pts.minOf { it.second }.toInt())
        val maxY = minOf(h - 1, pts.maxOf { it.second }.toInt() + 1)
        for (y in minY..maxY) {
            val cy = y + 0.5
            val xs = ArrayList<Double>()
            for (i in pts.indices) {
                val (x1, y1) = pts[i]; val (x2, y2) = pts[(i + 1) % pts.size]
                if ((y1 <= cy && y2 > cy) || (y2 <= cy && y1 > cy)) xs += x1 + (cy - y1) * (x2 - x1) / (y2 - y1)
            }
            xs.sort()
            var i = 0
            while (i + 1 < xs.size) {
                val a = maxOf(0, Math.round(xs[i]).toInt()); val b = minOf(w, Math.round(xs[i + 1]).toInt())
                for (x in a until b) px[y * w + x] = v.toByte()
                i += 2
            }
        }
    }

    /** 굵은 선(양 끝 둥글게 대신 사각) */
    fun thickLine(x1: Double, y1: Double, x2: Double, y2: Double, t: Double, v: Int = 15) {
        val dx = x2 - x1; val dy = y2 - y1
        val len = Math.hypot(dx, dy).takeIf { it > 0 } ?: return
        val nx = -dy / len * t / 2; val ny = dx / len * t / 2
        fillPolygon(listOf(x1 + nx to y1 + ny, x2 + nx to y2 + ny, x2 - nx to y2 - ny, x1 - nx to y1 - ny), v)
    }

    fun fillCircle(cx: Double, cy: Double, r: Double, v: Int = 15) {
        for (y in maxOf(0, (cy - r).toInt()) .. minOf(h - 1, (cy + r).toInt() + 1))
            for (x in maxOf(0, (cx - r).toInt()) .. minOf(w - 1, (cx + r).toInt() + 1))
                if (Math.hypot(x + 0.5 - cx, y + 0.5 - cy) <= r) px[y * w + x] = v.toByte()
    }

    /** 켜진 점이 있는 범위 [x0, y0, x1, y1]. 모두 꺼져 있으면 null */
    fun bounds(): IntArray? {
        var x0 = w; var y0 = h; var x1 = -1; var y1 = -1
        for (y in 0 until h) for (x in 0 until w) if (px[y * w + x].toInt() != 0) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        return if (x1 < 0) null else intArrayOf(x0, y0, x1, y1)
    }

    /** 한 부분만 잘라 낸 새 비트맵 */
    fun crop(x0: Int, y0: Int, cw: Int, ch: Int): Bitmap4 {
        val out = Bitmap4(cw, ch)
        for (y in 0 until ch) for (x in 0 until cw) out[x, y] = this[x0 + x, y0 + y]
        return out
    }

    /** 같은 내용인지 비교용 지문 */
    fun fingerprint(): Int = px.contentHashCode() * 31 + w * 7 + h

    /** 4bpp BMP 파일 바이트 */
    fun toBmp(): ByteArray {
        val rowBytes = (w + 1) / 2
        val stride = (rowBytes + 3) and 3.inv()
        val dataSize = stride * h
        val pixOff = 14 + 40 + 64
        val out = ByteArray(pixOff + dataSize)
        fun u16(o: Int, v: Int) { out[o] = v.toByte(); out[o + 1] = (v shr 8).toByte() }
        fun u32(o: Int, v: Int) { u16(o, v and 0xFFFF); u16(o + 2, (v ushr 16) and 0xFFFF) }
        out[0] = 'B'.code.toByte(); out[1] = 'M'.code.toByte()
        u32(2, out.size); u32(10, pixOff)
        u32(14, 40); u32(18, w); u32(22, h); u16(26, 1); u16(28, 4); u32(30, 0); u32(34, dataSize)
        u32(46, 16)
        for (i in 0 until 16) { val c = (i * 17).toByte(); out[54 + i * 4] = c; out[55 + i * 4] = c; out[56 + i * 4] = c }
        for (row in 0 until h) {
            val srcY = h - 1 - row
            val o = pixOff + row * stride
            var x = 0
            while (x < w) {
                val hi = this[x, srcY]; val lo = if (x + 1 < w) this[x + 1, srcY] else 0
                out[o + (x shr 1)] = ((hi shl 4) or lo).toByte()
                x += 2
            }
        }
        return out
    }

    /** 폰 미리보기용: 위→아래 행, 한 바이트에 두 픽셀(상위 니블 먼저) */
    fun packed(): ByteArray {
        val rowBytes = (w + 1) / 2
        val out = ByteArray(rowBytes * h)
        for (y in 0 until h) for (x in 0 until w step 2) {
            out[y * rowBytes + (x shr 1)] = ((this[x, y] shl 4) or this[x + 1, y]).toByte()
        }
        return out
    }
}

/** 도트 매트릭스 숫자(5x7) — 공식 대시보드의 큰 시계 느낌 */
object DotFont {
    private val GLYPHS = mapOf(
        '0' to listOf("01110", "10001", "10011", "10101", "11001", "10001", "01110"),
        '1' to listOf("00100", "01100", "00100", "00100", "00100", "00100", "01110"),
        '2' to listOf("01110", "10001", "00001", "00010", "00100", "01000", "11111"),
        '3' to listOf("11110", "00001", "00001", "01110", "00001", "00001", "11110"),
        '4' to listOf("00010", "00110", "01010", "10010", "11111", "00010", "00010"),
        '5' to listOf("11111", "10000", "11110", "00001", "00001", "10001", "01110"),
        '6' to listOf("00110", "01000", "10000", "11110", "10001", "10001", "01110"),
        '7' to listOf("11111", "00001", "00010", "00100", "01000", "01000", "01000"),
        '8' to listOf("01110", "10001", "10001", "01110", "10001", "10001", "01110"),
        '9' to listOf("01110", "10001", "10001", "01111", "00001", "00010", "01100"),
        '-' to listOf("00000", "00000", "00000", "11111", "00000", "00000", "00000"),
        ':' to listOf("00000", "00100", "00100", "00000", "00100", "00100", "00000"),
        '.' to listOf("00000", "00000", "00000", "00000", "00000", "01100", "01100"),
        ' ' to listOf("00000", "00000", "00000", "00000", "00000", "00000", "00000"),
    )

    fun textWidth(text: String, pitch: Int, gapDots: Int = 1) = if (text.isEmpty()) 0 else (text.length * (5 + gapDots) - gapDots) * pitch

    /** pitch=점 간격(px), dot=점 크기(px). 점은 작은 사각형(도트 LED 느낌). */
    fun draw(b: Bitmap4, text: String, x0: Int, y0: Int, pitch: Int, dot: Int, v: Int = 15, gapDots: Int = 1) {
        var x = x0
        for (ch in text) {
            val g = GLYPHS[ch] ?: GLYPHS[' ']!!
            for (row in 0 until 7) for (col in 0 until 5) if (g[row][col] == '1') b.fillRect(x + col * pitch, y0 + row * pitch, dot, dot, v)
            x += (5 + gapDots) * pitch
        }
    }

    /** 시:분을 위아래 두 줄로(공식 대시보드처럼 09 / 41) */
    fun stackedClock(hh: Int, mm: Int, pitch: Int = 9, dot: Int = 7, rowGap: Int = 18): Bitmap4 {
        val w = textWidth("00", pitch)
        val h = 7 * pitch * 2 + rowGap
        val b = Bitmap4(w + (w and 1), h)
        draw(b, "%02d".format(hh), 0, 0, pitch, dot)
        draw(b, "%02d".format(mm), 0, 7 * pitch + rowGap, pitch, dot)
        return b
    }

    /** 오른쪽 정렬 숫자(속도 등) */
    fun number(text: String, width: Int, pitch: Int = 7, dot: Int = 5): Bitmap4 {
        val h = 7 * pitch
        val b = Bitmap4(width + (width and 1), h)
        val tw = textWidth(text, pitch)
        draw(b, text, maxOf(0, width - tw), 0, pitch, dot)
        return b
    }

    /** w×h 안에 이 글자 수가 들어가는 가장 큰 점 간격(최대 max) */
    fun fitPitch(text: String, w: Int, h: Int, max: Int): Int =
        minOf(max, w / maxOf(1, textWidth(text, 1)), h / 7).coerceAtLeast(2)

    /**
     * 크기가 정해진 상자(w×h) 안에 숫자를 가장 크게 그린다(오른쪽 정렬, 세로 가운데).
     * 자릿수가 달라져도 그림 크기는 그대로라, 안경에서 배치를 다시 하지 않고 이 그림만 바꾸면 된다.
     */
    fun boxed(text: String, w: Int, h: Int, maxPitch: Int): Bitmap4 {
        val b = Bitmap4(w + (w and 1), h)
        if (text.isBlank()) return b
        val pitch = fitPitch(text, w, h, maxPitch)
        draw(b, text, maxOf(0, w - textWidth(text, pitch)), (h - 7 * pitch) / 2, pitch, pitch - maxOf(1, pitch / 5))
        return b
    }
}

/** 운전 방향 화살표 */
object Arrows {
    enum class Kind { STRAIGHT, LEFT, RIGHT, SLIGHT_LEFT, SLIGHT_RIGHT, SHARP_LEFT, SHARP_RIGHT, UTURN, ARRIVE, NONE }

    /** 화살표 모양만 잘라 size×size를 꽉 채우도록 키운다(굵기도 함께 커짐) */
    fun drawFit(kind: Kind, size: Int, margin: Int = 2): Bitmap4 {
        val src = draw(kind, size)
        var x0 = size; var y0 = size; var x1 = -1; var y1 = -1
        for (y in 0 until size) for (x in 0 until size) if (src[x, y] != 0) {
            if (x < x0) x0 = x; if (x > x1) x1 = x; if (y < y0) y0 = y; if (y > y1) y1 = y
        }
        if (x1 < 0) return src
        val bw = x1 - x0 + 1; val bh = y1 - y0 + 1
        val room = size - 2 * margin
        val k = minOf(room.toDouble() / bw, room.toDouble() / bh)
        val ow = (bw * k).toInt(); val oh = (bh * k).toInt()
        val ox = (size - ow) / 2; val oy = (size - oh) / 2
        val out = Bitmap4(size, size)
        for (y in 0 until oh) for (x in 0 until ow) {
            val v = src[x0 + minOf(bw - 1, (x / k).toInt()), y0 + minOf(bh - 1, (y / k).toInt())]
            if (v != 0) out[ox + x, oy + y] = v
        }
        return out
    }

    /** size×size 비트맵에 회전 화살표를 그린다. 아래 중앙에서 출발해 꺾이는 모양. */
    fun draw(kind: Kind, size: Int = 120): Bitmap4 {
        val b = Bitmap4(size, size)
        val s = size.toDouble()
        val t = s * 0.14            // 줄기 굵기
        val head = s * 0.30          // 화살촉 크기
        val cx = s / 2
        fun arrowTo(fromX: Double, fromY: Double, angleDeg: Double, len: Double) {
            val a = Math.toRadians(angleDeg)
            val ex = fromX + cos(a) * len; val ey = fromY - sin(a) * len
            val bx = ex - cos(a) * head * 0.8; val by = ey + sin(a) * head * 0.8
            b.thickLine(fromX, fromY, bx, by, t)
            val px = -sin(a); val py = -cos(a)
            b.fillPolygon(listOf(ex to ey, bx + px * head * 0.6 to by + py * head * 0.6, bx - px * head * 0.6 to by - py * head * 0.6))
        }
        val baseY = s * 0.95
        val elbowY = s * 0.50
        when (kind) {
            Kind.NONE -> {}
            Kind.STRAIGHT -> arrowTo(cx, baseY, 90.0, s * 0.88)
            Kind.ARRIVE -> {
                b.fillCircle(cx, s * 0.40, s * 0.26)
                b.fillCircle(cx, s * 0.40, s * 0.11, 0)
                b.fillPolygon(listOf(cx - s * 0.19 to s * 0.58, cx + s * 0.19 to s * 0.58, cx to s * 0.95))
            }
            Kind.LEFT, Kind.RIGHT -> {
                val dir = if (kind == Kind.LEFT) -1 else 1
                val sx = cx - dir * s * 0.12
                b.thickLine(sx, baseY, sx, elbowY - t / 2, t)
                arrowTo(sx - dir * t / 2, elbowY, if (dir < 0) 180.0 else 0.0, s * 0.42)
            }
            Kind.SLIGHT_LEFT, Kind.SLIGHT_RIGHT -> {
                val dir = if (kind == Kind.SLIGHT_LEFT) -1 else 1
                b.thickLine(cx, baseY, cx, elbowY + s * 0.05, t)
                arrowTo(cx, elbowY + s * 0.08, if (dir < 0) 135.0 else 45.0, s * 0.50)
            }
            Kind.SHARP_LEFT, Kind.SHARP_RIGHT -> {
                val dir = if (kind == Kind.SHARP_LEFT) -1 else 1
                b.thickLine(cx, baseY, cx, s * 0.30, t)
                arrowTo(cx, s * 0.32, if (dir < 0) 225.0 else -45.0, s * 0.48)
            }
            Kind.UTURN -> {
                val r = s * 0.20
                val rx = cx + r; val lx = cx - r
                b.thickLine(rx, baseY, rx, s * 0.40, t)
                // 위쪽 반원
                for (i in 0..24) {
                    val a1 = Math.PI * i / 24; val a2 = Math.PI * (i + 1) / 24
                    b.thickLine(cx + r * cos(a1), s * 0.40 - r * sin(a1), cx + r * cos(a2), s * 0.40 - r * sin(a2), t)
                }
                arrowTo(lx, s * 0.40, -90.0, s * 0.42)
            }
        }
        return b
    }

    /**
     * TMAP 자동차 경로안내 turnType → 화살표. SK open API 문서의 표를 모두 옮겼다.
     * 예전에는 일부 번호만 있어서 지하차도·고가도로·터널·교량·도시고속도로처럼 "그대로 직진"인 곳에서 화살표가 비었다.
     * 방향을 번호만으로 알 수 없는 것(15 P턴, 123·124 옆길 등)과 모르는 번호는 NONE → forGuide가 안내 문장에서 찾는다.
     */
    fun fromTmapTurnType(t: Int): Kind = when (t) {
        11, 51, 233 -> Kind.STRAIGHT                  // 직진, 직진 방향, 직진 임시
        in 54..63 -> Kind.STRAIGHT                    // 1~10차선으로
        103, 106, 113, 116 -> Kind.STRAIGHT           // 전방 고속도로·도시고속도로 입구·출구
        119, 120, 121, 122, 130 -> Kind.STRAIGHT      // 지하차도, 고가도로, 터널, 교량, 토끼굴 진입
        142 -> Kind.STRAIGHT                          // 12시 방향
        12, 139, 75, 76 -> Kind.LEFT                  // 좌회전, 9시 방향, 첫·두 번째 왼쪽 길
        13, 133, 73, 74 -> Kind.RIGHT                 // 우회전, 3시 방향, 첫·두 번째 오른쪽 길
        14, 136 -> Kind.UTURN                         // U턴, 6시 방향
        16, 137, 138 -> Kind.SHARP_LEFT               // 8시 방향 좌회전, 7·8시 방향
        19, 134, 135 -> Kind.SHARP_RIGHT              // 4시 방향 우회전, 4·5시 방향
        17, 140, 141 -> Kind.SLIGHT_LEFT              // 10시 방향 좌회전, 10·11시 방향
        18, 131, 132 -> Kind.SLIGHT_RIGHT             // 2시 방향 우회전, 1·2시 방향
        44, 52, 118 -> Kind.SLIGHT_LEFT               // 왼쪽, 왼쪽 차선, 왼쪽 방향
        43, 53, 117 -> Kind.SLIGHT_RIGHT              // 오른쪽, 오른쪽 차선, 오른쪽 방향
        102, 105, 112, 115 -> Kind.SLIGHT_LEFT        // 왼쪽 고속도로·도시고속도로 입구·출구
        101, 104, 111, 114 -> Kind.SLIGHT_RIGHT       // 오른쪽 고속도로·도시고속도로 입구·출구
        71, 72 -> Kind.SLIGHT_RIGHT                   // 첫·두 번째 출구
        201, 203, 182, 183, in 184..189 -> Kind.ARRIVE // 도착지, 목적지 건너편, 왼쪽·오른쪽 방향 도착, 경유지
        else -> Kind.NONE
    }

    /** 안내 지점 하나의 화살표: 번호로 방향을 알 수 없으면 안내 문장의 낱말(직진·좌회전·오른쪽 …)로 정한다 */
    fun forGuide(turnType: Int, text: String?): Kind =
        fromTmapTurnType(turnType).takeIf { it != Kind.NONE } ?: TmapNotice.turnKind(text)

    /**
     * 운전자에게 알릴 것이 없는 지점(TMAP 표의 "안내없음"·휴게소·주의 정보). 이런 점을 "다음 안내"로 삼으면
     * 화살표 없이 거리만 보이고, 바로 뒤의 진짜 회전이 그 점을 지날 때까지 가려진다 → 경로를 읽을 때 뺀다.
     */
    fun isPassThrough(turnType: Int): Boolean = when (turnType) {
        in 0..7 -> true            // 휴게소, 도곽·타일에 의한 점, 안내없음(고속도로·일반도로·특수·Y자)
        150, 151 -> true           // 졸음쉼터, 휴게소
        in 191..194 -> true        // 제한속도, 사고다발, 급커브, 낙석주의
        else -> false
    }
}
