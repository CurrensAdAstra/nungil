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

    fun walk(b: Bitmap4, ox: Int, oy: Int, v: Int) {
        val x = ox.toDouble(); val y = oy.toDouble()
        b.fillCircle(x + 42, y + 12, 6.5, v)                       // 머리
        b.thickLine(x + 40, y + 22, x + 36, y + 46, 7.0, v)        // 몸
        b.thickLine(x + 39, y + 27, x + 28, y + 38, 4.5, v)        // 팔(뒤)
        b.thickLine(x + 39, y + 27, x + 50, y + 36, 4.5, v)        // 팔(앞)
        b.thickLine(x + 36, y + 45, x + 26, y + 68, 5.5, v)        // 다리(뒤)
        b.thickLine(x + 36, y + 45, x + 48, y + 66, 5.5, v)        // 다리(앞)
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

    private fun roundRect(b: Bitmap4, x: Int, y: Int, w: Int, h: Int, r: Int, v: Int) {
        b.fillRect(x + r, y, w - 2 * r, h, v); b.fillRect(x, y + r, w, h - 2 * r, v)
        for ((cx, cy) in listOf(x + r to y + r, x + w - r - 1 to y + r, x + r to y + h - r - 1, x + w - r - 1 to y + h - r - 1))
            b.fillCircle(cx + 0.5, cy + 0.5, r.toDouble(), v)
    }

    /** 세 칸(96px씩) 한 장: 고른 칸은 밝게 + 둥근 테두리, 나머지는 흐리게 */
    fun strip(selected: Int): Bitmap4 {
        val b = Bitmap4(288, 112)
        for (i in 0 until 3) {
            val x0 = i * 96 + 3
            if (i == selected) { roundRect(b, x0, 2, 90, 108, 12, 15); roundRect(b, x0 + 3, 5, 84, 102, 9, 0) }
            val v = if (i == selected) 15 else 6
            val ox = i * 96 + 8; val oy = 18
            when (i) { 0 -> car(b, ox, oy, v); 1 -> walk(b, ox, oy, v); else -> bike(b, ox, oy, v) }
        }
        return b
    }
}
