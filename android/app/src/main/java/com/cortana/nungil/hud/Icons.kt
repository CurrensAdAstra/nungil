package com.cortana.nungil.hud

/** 배터리 하나(퍼센트 모르면 null) */
data class Batt(val pct: Int?, val charging: Boolean = false)

/**
 * 배터리를 숫자 대신 그림으로: [폰 그림][배터리 통] [안경 그림][통] [안경집 그림][통]
 * 통 안 채움 = 남은 양(5칸 눈금), 충전 중이면 번개를 파낸다, 모르면 점선 테두리만.
 */
object BatteryIcons {
    const val SLOT = 54
    const val W = SLOT * 3
    const val H = 20

    fun draw(phone: Batt, glasses: Batt, case: Batt): Bitmap4 {
        val b = Bitmap4(W, H)
        listOf(phone, glasses, case).forEachIndexed { i, bt ->
            val x = i * SLOT
            when (i) {
                0 -> phoneGlyph(b, x, 3)
                1 -> glassesGlyph(b, x, 3)
                else -> caseGlyph(b, x, 3)
            }
            if (bt.charging) bolt(b, x + 17, 5)
            cell(b, x + 24, 4, bt)
        }
        return b
    }

    private fun outline(b: Bitmap4, x: Int, y: Int, w: Int, h: Int, v: Int) {
        b.fillRect(x, y, w, 1, v); b.fillRect(x, y + h - 1, w, 1, v)
        b.fillRect(x, y, 1, h, v); b.fillRect(x + w - 1, y, 1, h, v)
    }

    private fun phoneGlyph(b: Bitmap4, x: Int, y: Int) {
        outline(b, x + 3, y, 9, 14, 13)
        b.fillRect(x + 4, y + 1, 7, 1, 13)
        b.fillRect(x + 6, y + 11, 3, 1, 15)
    }

    private fun glassesGlyph(b: Bitmap4, x: Int, y: Int) {
        val cy = y + 8.0
        for ((cx) in listOf(4.0 to 0, 11.0 to 0)) {
            b.fillCircle(x + cx, cy, 4.0, 13); b.fillCircle(x + cx, cy, 2.6, 0)
        }
        b.fillRect(x + 7, y + 6, 1, 2, 13)
        b.fillRect(x, y + 5, 1, 2, 13); b.fillRect(x + 15, y + 5, 1, 2, 13)
    }

    private fun caseGlyph(b: Bitmap4, x: Int, y: Int) {
        outline(b, x + 1, y + 3, 14, 10, 13)
        b.fillRect(x + 2, y + 6, 12, 1, 13)       // 뚜껑 이음매
        b.fillRect(x + 7, y + 5, 2, 3, 15)        // 걸쇠
    }

    /** 통: 24x12 + 꼭지 2x6 */
    private fun cell(b: Bitmap4, x: Int, y: Int, bt: Batt) {
        val w = 24; val h = 12
        val p = bt.pct
        if (p == null) {
            for (i in 0 until w step 3) { b.fillRect(x + i, y, 2, 1, 9); b.fillRect(x + i, y + h - 1, 2, 1, 9) }
            for (j in 0 until h step 3) { b.fillRect(x, y + j, 1, 2, 9); b.fillRect(x + w - 1, y + j, 1, 2, 9) }
            b.fillRect(x + w, y + 3, 2, 6, 9)
            return
        }
        outline(b, x, y, w, h, 15)
        b.fillRect(x + w, y + 3, 2, 6, 15)
        // 5칸 눈금(칸 사이 1px 틈): 1칸=0~20%
        val cells = when { p <= 0 -> 0; p >= 100 -> 5; else -> (p + 19) / 20 }
        val low = p <= 20
        for (c in 0 until cells) b.fillRect(x + 2 + c * 4, y + 2, 3, h - 4, if (low) 11 else 15)
    }

    /** 충전 중 번개(5x10 픽셀 그림) */
    private fun bolt(b: Bitmap4, x: Int, y: Int) {
        val rows = listOf("...##", "..##.", ".##..", "#####", "..##.", ".##..", "##...", "#....")
        for ((r, row) in rows.withIndex()) for ((c, ch) in row.withIndex()) if (ch == '#') b[x + c, y + r + 1] = 15
    }
}

/** 날씨 그림(22x22): 맑음·구름·흐림·비·눈·안개·뇌우 */
object WeatherIcon {
    fun kind(code: Int) = when (code) {
        0 -> "sun"; 1, 2 -> "partly"; 3 -> "cloud"; 45, 48 -> "fog"
        in 51..67, in 80..82 -> "rain"; in 71..77, 85, 86 -> "snow"; in 95..99 -> "storm"; else -> "cloud"
    }

    private fun cloud(b: Bitmap4, ox: Double, oy: Double, v: Int) {
        b.fillCircle(ox + 7, oy + 10, 4.5, v); b.fillCircle(ox + 12, oy + 7, 5.5, v); b.fillCircle(ox + 16.5, oy + 10.5, 4.0, v)
        b.fillRect((ox + 7).toInt(), (oy + 10).toInt(), 10, 5, v)
    }

    fun draw(code: Int): Bitmap4 {
        val b = Bitmap4(22, 22)
        when (kind(code)) {
            "sun" -> {
                b.fillCircle(11.0, 11.0, 5.0, 15)
                for (k in 0 until 8) {
                    val a = Math.PI / 4 * k
                    b.thickLine(11 + 7.5 * Math.cos(a), 11 + 7.5 * Math.sin(a), 11 + 10.0 * Math.cos(a), 11 + 10.0 * Math.sin(a), 1.6, 15)
                }
            }
            "partly" -> { b.fillCircle(15.0, 6.0, 4.5, 15); cloud(b, -1.0, 4.0, 12) }
            "cloud" -> cloud(b, 0.0, 3.0, 13)
            "fog" -> { for (y in listOf(6, 11, 16)) b.fillRect(2, y, 18, 2, 12) }
            "rain" -> { cloud(b, 0.0, 0.0, 13); for (x in listOf(6.0, 11.0, 16.0)) b.thickLine(x, 16.0, x - 2, 21.0, 1.6, 15) }
            "snow" -> { cloud(b, 0.0, 0.0, 13); for (x in listOf(6.0, 11.0, 16.0)) b.fillCircle(x, 19.0, 1.4, 15) }
            "storm" -> { cloud(b, 0.0, 0.0, 13); b.fillPolygon(listOf(12.0 to 14.0, 8.0 to 19.0, 11.0 to 19.0, 9.0 to 22.0, 15.0 to 16.5, 12.0 to 16.5, 14.0 to 14.0), 15) }
        }
        return b
    }
}

/** 이동 고르기 큰 그림(80x80): 운전·걷기·자전거 */
object MoveIcons {
    private fun ring(b: Bitmap4, cx: Double, cy: Double, r: Double, t: Double, v: Int) { b.fillCircle(cx, cy, r, v); b.fillCircle(cx, cy, r - t, 0) }

    fun car(b: Bitmap4, ox: Int, oy: Int, v: Int) {
        val x = ox.toDouble(); val y = oy.toDouble()
        b.fillPolygon(listOf(x + 20 to y + 34, x + 28 to y + 20, x + 52 to y + 20, x + 60 to y + 34), v)          // 지붕
        b.fillPolygon(listOf(x + 31 to y + 32, x + 35 to y + 24, x + 45 to y + 24, x + 49 to y + 32), 0)          // 창
        b.fillRect(ox + 10, oy + 34, 60, 18, v)                                                                    // 몸통
        b.fillRect(ox + 14, oy + 39, 7, 4, 0); b.fillRect(ox + 59, oy + 39, 7, 4, 0)                             // 불빛
        ring(b, x + 24, y + 54, 8.0, 3.0, v); ring(b, x + 56, y + 54, 8.0, 3.0, v)                                // 바퀴
    }

    /** k = 크기 배율(그림 가운데 기준). 세 그림 가운데 사람이 가장 커서, 한 장으로 묶을 때는 조금 줄여 높이를 맞춘다 */
    fun walk(b: Bitmap4, ox: Int, oy: Int, v: Int, k: Double = 1.0) {
        fun px(a: Double) = ox + 38 + (a - 38) * k
        fun py(c: Double) = oy + 38.5 + (c - 38.5) * k
        b.fillCircle(px(42.0), py(12.0), 6.5 * k, v)                           // 머리
        b.thickLine(px(40.0), py(22.0), px(36.0), py(46.0), 7.0 * k, v)        // 몸
        b.thickLine(px(39.0), py(27.0), px(28.0), py(38.0), 4.5 * k, v)        // 팔(뒤)
        b.thickLine(px(39.0), py(27.0), px(50.0), py(36.0), 4.5 * k, v)        // 팔(앞)
        b.thickLine(px(36.0), py(45.0), px(26.0), py(68.0), 5.5 * k, v)        // 다리(뒤)
        b.thickLine(px(36.0), py(45.0), px(48.0), py(66.0), 5.5 * k, v)        // 다리(앞)
    }

    fun bike(b: Bitmap4, ox: Int, oy: Int, v: Int) {
        val x = ox.toDouble(); val y = oy.toDouble()
        ring(b, x + 18, y + 52, 13.0, 3.0, v); ring(b, x + 62, y + 52, 13.0, 3.0, v)   // 바퀴
        b.thickLine(x + 18, y + 52, x + 34, y + 34, 3.5, v)                            // 뒤 → 안장 아래
        b.thickLine(x + 34, y + 34, x + 56, y + 34, 3.5, v)                            // 위 관
        b.thickLine(x + 18, y + 52, x + 40, y + 52, 3.5, v)                            // 아래 뒤
        b.thickLine(x + 40, y + 52, x + 56, y + 34, 3.5, v)                            // 아래 관
        b.thickLine(x + 40, y + 52, x + 34, y + 34, 3.5, v)                            // 안장 관
        b.thickLine(x + 56, y + 34, x + 62, y + 52, 3.5, v)                            // 앞 포크
        b.thickLine(x + 30, y + 30, x + 40, y + 30, 4.0, v)                            // 안장
        b.thickLine(x + 54, y + 28, x + 58, y + 22, 3.5, v); b.thickLine(x + 56, y + 22, x + 64, y + 22, 3.5, v) // 손잡이
    }

    /** 한 칸 폭(아래 이름 글 상자와 같은 간격) */
    const val CELL = 96
    /** 사람 그림 배율: 묶은 그림 높이가 56줄 이하가 되어 4비트 BMP가 두 조각(7,600바이트)에 들어간다 */
    private const val WALK_SCALE = 0.86

    /** (그림, 세 칸 묶음 왼쪽 끝에서 그림까지 x 거리) — 한 번만 만든다 */
    private val built: Pair<Bitmap4, Int> by lazy {
        val full = Bitmap4(CELL * 3, 80)
        for (i in 0 until 3) {
            val ox = i * CELL + 8
            when (i) { 0 -> car(full, ox, 0, 15); 1 -> walk(full, ox, 0, 15, WALK_SCALE); else -> bike(full, ox, 0, 15) }
        }
        // 켜진 점이 있는 범위만 남긴다(빈 가장자리만큼 보낼 양이 준다). 폭·x는 짝수로
        val bb = full.bounds() ?: intArrayOf(0, 0, full.w - 1, full.h - 1)
        val x = bb[0] and 1.inv()
        val w = (bb[2] - x + 2) and 1.inv()
        full.crop(x, bb[1], minOf(w, full.w - x), bb[3] - bb[1] + 1) to x
    }

    /**
     * 세 칸(96px씩) 한 장. 고른 칸과 상관없이 늘 같은 그림이라, 이동 화면에 들어올 때 한 번만 보내면 된다
     * (고른 칸은 그림 아래 글로 표시한다 → 스와이프할 때 그림을 다시 보내지 않는다).
     */
    fun strip(): Bitmap4 = built.first
    val stripX: Int get() = built.second
}

/**
 * 부드러운 그림을 그리는 붓: 네 배 크게 그린 뒤 줄여서 가장자리를 16단계 밝기로 다듬는다.
 * 좌표는 완성된 그림 기준(px, 소수 가능). v = 밝기 0~15(0은 지우기).
 */
class IconPen(val w: Int, val h: Int, private val k: Int = 4) {
    private val hi = Bitmap4(w * k, h * k)

    fun circle(cx: Double, cy: Double, r: Double, v: Int = 15) = hi.fillCircle(cx * k, cy * k, r * k, v)
    fun ring(cx: Double, cy: Double, r: Double, t: Double, v: Int = 15, inside: Int = 0) { circle(cx, cy, r, v); circle(cx, cy, r - t, inside) }
    fun poly(vararg p: Pair<Double, Double>, v: Int = 15) = hi.fillPolygon(p.map { it.first * k to it.second * k }, v)
    fun rect(x: Double, y: Double, rw: Double, rh: Double, v: Int = 15) = poly(x to y, x + rw to y, x + rw to y + rh, x to y + rh, v = v)

    /** 둥근 끝 선 */
    fun line(x1: Double, y1: Double, x2: Double, y2: Double, t: Double, v: Int = 15) {
        hi.thickLine(x1 * k, y1 * k, x2 * k, y2 * k, t * k, v)
        circle(x1, y1, t / 2, v); circle(x2, y2, t / 2, v)
    }

    /** 모서리가 둥근 네모(채움) */
    fun rrect(x: Double, y: Double, rw: Double, rh: Double, r: Double, v: Int = 15) {
        val q = minOf(r, rw / 2, rh / 2)
        rect(x + q, y, rw - 2 * q, rh, v); rect(x, y + q, rw, rh - 2 * q, v)
        circle(x + q, y + q, q, v); circle(x + rw - q, y + q, q, v); circle(x + q, y + rh - q, q, v); circle(x + rw - q, y + rh - q, q, v)
    }

    /** 모서리가 둥근 네모(테두리 굵기 t, 안쪽은 inside 밝기) */
    fun frame(x: Double, y: Double, rw: Double, rh: Double, r: Double, t: Double, v: Int = 15, inside: Int = 0) {
        rrect(x, y, rw, rh, r, v); rrect(x + t, y + t, rw - 2 * t, rh - 2 * t, maxOf(0.5, r - t), inside)
    }

    /** 원호(각도는 도, 3시 방향이 0, 시계 방향) */
    fun arc(cx: Double, cy: Double, r: Double, a0: Double, a1: Double, t: Double, v: Int = 15) {
        val n = maxOf(8, (Math.abs(a1 - a0) / 6).toInt())
        var px = cx + r * Math.cos(Math.toRadians(a0)); var py = cy + r * Math.sin(Math.toRadians(a0))
        for (i in 1..n) {
            val a = Math.toRadians(a0 + (a1 - a0) * i / n)
            val x = cx + r * Math.cos(a); val y = cy + r * Math.sin(a)
            line(px, py, x, y, t, v); px = x; py = y
        }
    }

    fun done(): Bitmap4 {
        val out = Bitmap4(w, h)
        for (y in 0 until h) for (x in 0 until w) {
            var s = 0
            for (j in 0 until k) for (i in 0 until k) s += hi[x * k + i, y * k + j]
            out[x, y] = (s + k * k / 2) / (k * k)
        }
        return out
    }
}

/**
 * 홈 화면 카드 머리에 놓는 그림(56x56). 카드마다 하나: 일정·할 일·메시지·음악·이동·타이머·번역·녹음·텔레프롬프터.
 * 밝기 두세 단계(밝은 선 15, 어두운 면 5~8)로 그려서 글자 기호(◆ ● ▶)보다 알아보기 쉽게 한다.
 */
object CardIcons {
    const val SIZE = 56
    private const val DIM = 6
    private const val MID = 9

    /** 일정: 달력. 몸통에 오늘 날짜 */
    fun events(day: Int): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.rrect(5.0, 9.0, 46.0, 42.0, 7.0)                    // 달력 몸통(밝게)
        p.rrect(8.0, 22.0, 40.0, 26.0, 4.0, 0)                // 날짜 칸을 판다
        p.rrect(8.0, 22.0, 40.0, 26.0, 4.0, 2)                // 아주 옅은 바탕
        for (x in listOf(18.0, 38.0)) { p.circle(x, 15.5, 3.2, 0); p.line(x, 4.5, x, 14.0, 3.6) }   // 고리 둘
        val b = p.done()
        val t = day.coerceIn(1, 31).toString()
        val pitch = 3
        DotFont.draw(b, t, 8 + (40 - DotFont.textWidth(t, pitch)) / 2, 25, pitch, 3, 15)
        return b
    }

    /** 할 일: 집게판과 확인 목록 */
    fun todos(): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.frame(8.0, 8.0, 40.0, 44.0, 6.0, 3.0, 15, 2)
        p.rrect(19.0, 3.0, 18.0, 10.0, 3.5)                   // 집게
        p.circle(28.0, 8.0, 1.8, 0)
        // 첫 줄: 끝낸 일(체크 + 어두운 줄), 둘째·셋째 줄: 남은 일(빈 칸 + 밝은 줄)
        p.line(14.0, 23.0, 17.0, 26.0, 2.6); p.line(17.0, 26.0, 22.5, 19.5, 2.6)
        p.line(27.0, 23.0, 41.0, 23.0, 3.0, MID)
        for (y in listOf(33.0, 43.0)) { p.frame(14.0, y - 3.5, 7.5, 7.5, 1.5, 1.6, 15, 2); p.line(27.0, y, 41.0, y, 3.0) }
        return p.done()
    }

    /** 메시지: 말풍선 */
    fun messages(): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.rrect(4.0, 7.0, 48.0, 34.0, 10.0)
        p.poly(13.0 to 38.0, 13.0 to 51.0, 27.0 to 38.0)      // 꼬리
        p.rrect(7.0, 10.0, 42.0, 28.0, 7.5, 2)
        p.poly(16.0 to 37.5, 16.0 to 44.5, 23.5 to 37.5, v = 2)
        for (x in listOf(17.0, 28.0, 39.0)) p.circle(x, 24.0, 3.3)
        return p.done()
    }

    /** 음악: 이어진 음표 둘 */
    fun music(): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.poly(19.0 to 11.0, 48.0 to 5.0, 48.0 to 14.0, 19.0 to 20.0)     // 가로대
        p.line(20.5, 13.0, 20.5, 43.0, 3.2); p.line(46.5, 8.0, 46.5, 38.0, 3.2)
        p.circle(14.0, 43.5, 7.2); p.circle(40.0, 38.5, 7.2)
        p.circle(13.0, 42.5, 2.6, MID); p.circle(39.0, 37.5, 2.6, MID)    // 음표 머리에 빛
        return p.done()
    }

    /** 이동: 나침반(가리키는 바늘) */
    fun move(): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.ring(28.0, 28.0, 24.0, 3.0, 15, 2)
        for (a in 0 until 8) {                                                // 눈금
            val r = Math.toRadians(a * 45.0); val long = a % 2 == 0
            p.line(28 + 20.0 * Math.cos(r), 28 + 20.0 * Math.sin(r), 28 + (if (long) 16.5 else 18.0) * Math.cos(r), 28 + (if (long) 16.5 else 18.0) * Math.sin(r), 1.6, if (long) 15 else MID)
        }
        // 바늘: 오른쪽 위를 가리키는 마름모(밝은 쪽 = 가는 쪽)
        p.poly(40.0 to 16.0, 31.5 to 31.5, 24.5 to 24.5)
        p.poly(16.0 to 40.0, 31.5 to 31.5, 24.5 to 24.5, v = DIM + 1)
        p.circle(28.0, 28.0, 2.2, 0)
        return p.done()
    }

    /** 타이머: 초시계 */
    fun timer(): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.rrect(22.0, 2.0, 12.0, 5.0, 2.0); p.rect(25.5, 6.0, 5.0, 5.0)       // 꼭지
        p.line(43.5, 13.5, 46.5, 10.5, 4.0)                                    // 옆 단추
        p.ring(28.0, 32.0, 21.0, 3.2, 15, 2)
        for (a in 0 until 12) {
            val r = Math.toRadians(a * 30.0); val long = a % 3 == 0
            p.line(28 + 15.5 * Math.cos(r), 32 + 15.5 * Math.sin(r), 28 + (if (long) 12.5 else 14.0) * Math.cos(r), 32 + (if (long) 12.5 else 14.0) * Math.sin(r), 1.5, if (long) 15 else DIM)
        }
        p.line(28.0, 32.0, 28.0, 20.0, 2.8); p.line(28.0, 32.0, 36.0, 37.0, 2.4, MID + 2)
        p.circle(28.0, 32.0, 3.0)
        return p.done()
    }

    /** 번역: 겹친 두 쪽지에 A와 가 */
    fun translate(): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.rrect(3.0, 4.0, 31.0, 31.0, 6.0, DIM)                                // 뒤 쪽지(어두운 면)
        p.line(11.0, 28.0, 18.5, 10.0, 2.8); p.line(18.5, 10.0, 26.0, 28.0, 2.8); p.line(14.0, 22.0, 23.0, 22.0, 2.4)   // A
        p.rrect(20.0, 21.0, 33.0, 32.0, 6.0, 0)                                // 앞 쪽지 자리를 비우고
        p.frame(22.0, 23.0, 31.0, 30.0, 6.0, 2.8, 15, 2)
        p.line(28.5, 31.0, 37.5, 31.0, 2.6); p.line(37.5, 31.0, 31.0, 45.0, 2.6)                                         // ㄱ
        p.line(44.0, 28.5, 44.0, 47.5, 2.6); p.line(44.0, 37.0, 48.5, 37.0, 2.6)                                         // ㅏ
        return p.done()
    }

    /** 녹음: 마이크 */
    fun record(): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.arc(28.0, 25.0, 16.0, 0.0, 180.0, 3.0)                               // 받침 고리
        p.line(28.0, 41.0, 28.0, 49.0, 3.0); p.line(18.0, 51.0, 38.0, 51.0, 3.6)
        p.rrect(18.0, 2.0, 20.0, 33.0, 10.0, 0)                                // 마이크 둘레를 비우고
        p.rrect(20.0, 3.0, 16.0, 30.0, 8.0)
        for (y in listOf(11.0, 17.0, 23.0)) p.line(24.0, y, 32.0, y, 1.8, DIM - 1)   // 망
        return p.done()
    }

    /** 텔레프롬프터: 글줄이 올라가는 화면 */
    fun prompter(): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.frame(4.0, 6.0, 48.0, 36.0, 6.0, 3.0, 15, 2)
        p.line(11.0, 15.0, 37.0, 15.0, 2.6, DIM); p.line(11.0, 24.0, 45.0, 24.0, 3.2); p.line(11.0, 33.0, 41.0, 33.0, 2.6, MID)
        p.poly(21.0 to 46.0, 35.0 to 46.0, 28.0 to 54.0)                       // 아래로 넘어감
        return p.done()
    }

    /** 새 메시지 알림: 종 */
    fun notice(): Bitmap4 {
        val p = IconPen(SIZE, SIZE)
        p.circle(28.0, 8.0, 3.5)
        p.poly(12.0 to 40.0, 15.0 to 34.0, 15.0 to 24.0, 41.0 to 24.0, 41.0 to 34.0, 44.0 to 40.0)
        p.circle(28.0, 24.0, 13.0); p.rrect(8.0, 39.0, 40.0, 5.0, 2.5)
        p.circle(28.0, 47.0, 5.0); p.rect(20.0, 40.0, 16.0, 5.0)
        p.arc(28.0, 24.0, 8.0, 200.0, 250.0, 2.0, MID)
        return p.done()
    }

    private val cache = java.util.concurrent.ConcurrentHashMap<String, Bitmap4>()

    /**
     * 카드 이름 → 그림(모르는 이름은 빈 그림). 한 번 그린 그림은 그대로 다시 쓴다:
     * 홈 화면은 바뀐 데가 있는지 보려고 0.5초마다 화면을 만들어 보는데, 그때마다 새로 그리지 않게 한다.
     * 돌려준 그림은 고치지 말 것.
     */
    fun of(key: String, day: Int = 1): Bitmap4 = cache.getOrPut(if (key == "events") "events$day" else key) { draw(key, day) }

    private fun draw(key: String, day: Int): Bitmap4 = when (key) {
        "events" -> events(day); "todos" -> todos(); "messages" -> messages(); "music" -> music(); "move" -> move()
        "timer" -> timer(); "translate" -> translate(); "record" -> record(); "prompter" -> prompter(); "notice" -> notice()
        else -> Bitmap4(SIZE, SIZE)
    }
}
