package com.cortana.nungil.g2

/**
 * 안경·안경집 상태(배터리) 주고받기. 출처: g2-kit(MIT)의 g2_setting.proto, glasses_case.proto 필드 번호.
 *  - sid 0x09 G2SettingPackage{1 commandId, 2 magic, 4 DeviceReceiveRequestFromAPP{1 settingInfoType, 12 battery, 13 chargingStatus, 5/6 L/R 펌웨어}}
 *    읽기: commandId=2(DeviceReceiveRequest), settingInfoType=1(BASIC_SETTING) → 응답에 같은 4번 칸이 채워져 온다
 *  - sid 0x81 GlassesCaseDataPackage{1 commandId(1=CASE_INFO), 2 magic, 3 GlassesCaseInfo{1 soc, 2 chargeStatus, 3 lidStatus, 4 inCaseStatus}}
 *    안경이 안경집에 들어갔다 나올 때 알려 주는 값이라 '마지막으로 본 값'으로 보여 준다
 */
object DeviceInfo {
    const val SID_SETTING = 0x09
    const val SID_CASE = 0x81

    data class Glasses(
        val battery: Int, val charging: Boolean, val leftFw: String, val rightFw: String,
        val brightness: Int = 0, val brightnessAuto: Boolean = false, val headUp: Boolean = false, val headUpAngle: Int = 0,
        val wearDetect: Boolean = false, val silent: Boolean = false,
    )
    data class Case(val battery: Int, val charging: Boolean, val lidOpen: Boolean, val glassesInCase: Boolean)

    fun queryGlasses(magic: Int): ByteArray = PbWriter()
        .uint(1, 2).uint(2, magic)
        .message(4) { uint(1, 1) }
        .toByteArray()

    // ── 설정 바꾸기: G2SettingPackage{1 commandId=1(DeviceReceiveInfo), 2 magic, 3 DeviceReceiveInfoFromAPP{…}} ──
    private fun setting(magic: Int, field: Int, build: PbWriter.() -> Unit) =
        PbWriter().uint(1, 1).uint(2, magic).message(3) { message(field, build) }.toByteArray()

    /** 밝기: 1 autoAdjust, 2 brightnessLevel(0~100) */
    fun setBrightness(magic: Int, auto: Boolean, level: Int) = setting(magic, 1) { uint(1, if (auto) 1 else 0); uint(2, level.coerceIn(0, 100)) }
    /** 고개 들면 켜기: 1 headUpSwitch, 2 headUpAngle */
    fun setHeadUp(magic: Int, on: Boolean, angle: Int) = setting(magic, 4) { uint(1, if (on) 1 else 0); uint(2, angle.coerceIn(0, 60)) }
    /** 착용 감지 */
    fun setWearDetect(magic: Int, on: Boolean) = setting(magic, 5) { uint(1, if (on) 1 else 0) }
    /** 방해 금지 */
    fun setSilent(magic: Int, on: Boolean) = setting(magic, 6) { uint(1, if (on) 1 else 0) }

    fun queryCase(magic: Int): ByteArray = PbWriter().uint(1, 1).uint(2, magic).toByteArray()

    fun parseGlasses(pb: ByteArray): Glasses? {
        val m = PbReader.parse(pb) ?: return null
        val r = m.message(4) ?: return null
        if (!r.has(12)) return null
        return Glasses(
            r.uint(12), r.uint(13) != 0, r.string(5), r.string(6),
            brightness = r.uint(2), brightnessAuto = r.uint(18) != 0, headUp = r.uint(7) != 0, headUpAngle = r.uint(8),
            wearDetect = r.uint(10) != 0, silent = r.uint(14) != 0,
        )
    }

    fun parseCase(pb: ByteArray): Case? {
        val m = PbReader.parse(pb) ?: return null
        val c = m.message(3) ?: return null
        if (!c.has(1)) return null
        return Case(c.uint(1), c.uint(2) != 0, c.uint(3) != 0, c.uint(4) != 0)
    }
}
