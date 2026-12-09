package com.cortana.nungil.screens

import android.os.Handler
import android.os.Looper
import com.cortana.nungil.Hub
import com.cortana.nungil.g2.Envelope
import com.cortana.nungil.g2.EvenHub
import com.cortana.nungil.g2.G2Session
import com.cortana.nungil.hud.Bitmap4
import com.cortana.nungil.hud.ImageBox
import com.cortana.nungil.hud.Page

/**
 * 화면(Page)을 안경에 반영한다. 메인 스레드 전용.
 *  - 배치(위치·크기·이름)가 바뀌면 Cmd 7로 다시 배치
 *  - 글자만 바뀐 컨테이너는 Cmd 5(깜빡임 없음)
 *  - 그림이 바뀐 이미지 컨테이너만 Cmd 3 조각 전송(순서대로, 조각마다 응답 확인)
 *  - 보내는 중에 새 화면이 오면 마지막 것만 기억했다가 이어서 보낸다(연타 묶기)
 * 이미지 주의(gotchas): 새로 만든 이미지 컨테이너의 첫 전송은 펌웨어가 버린다 → 이름별로 한 번 버릴 프레임을 먼저 보낸다.
 */
object Renderer {
    private val main = Handler(Looper.getMainLooper())
    private var shown: Page? = null
    private val shownImages = HashMap<String, Int>()
    private val warmed = HashSet<String>()
    private var busy = false
    private var pending: Page? = null
    private var sessionCounter = 0
    private var captureShown = false

    /** 세션이 새로 열리면 처음부터 */
    fun reset() {
        shown = null; shownImages.clear(); warmed.clear(); busy = false; pending = null
        sessionCounter = (sessionCounter + 2) and 0xff // gotchas: 끊긴 세션 번호를 피한다
    }

    fun show(page: Page) {
        if (busy) { pending = page; return }
        val s = Hub.session ?: return
        if (s.status != G2Session.Status.READY) return
        busy = true
        apply(s, page) {
            busy = false
            pending?.let { pending = null; show(it) }
        }
    }

    private fun spec(t: com.cortana.nungil.hud.TextBox) = EvenHub.TextSpec(
        t.id, t.name, EvenHub.Box(t.x, t.y, t.w, t.h), t.text, t.capture && !com.cortana.nungil.data.AppSettings.captureOff,
        t.border?.width ?: 0, t.border?.color ?: 0, t.border?.radius ?: 0, t.border?.padding ?: 0,
    )

    private fun apply(s: G2Session, page: Page, done: () -> Unit) {
        val steps = ArrayList<(next: (Boolean) -> Unit) -> Unit>()
        val what = ArrayList<String>() // 단계 이름(실패했을 때 로그에 남긴다)
        val prev = shown
        val rebuild = prev == null || prev.layoutKey != page.layoutKey || captureShown != com.cortana.nungil.data.AppSettings.captureOff
        if (rebuild) {
            shownImages.clear()
            what += "배치(글 ${page.texts.size}·그림 ${page.images.size})"
            steps += { next ->
                val m = s.nextMagic()
                val pb = EvenHub.rebuildPage(page.texts.map(::spec), page.images.map { EvenHub.ImageSpec(it.id, it.name, EvenHub.Box(it.x, it.y, it.w, it.h)) }, m)
                s.sendPb(Envelope.SID_EVENHUB, pb, m) { next(it != null) }
            }
        } else {
            for (t in page.texts) {
                val old = prev!!.texts.firstOrNull { it.name == t.name }
                if (old?.text == t.text) continue
                what += "글 ${t.name}"
                steps += { next ->
                    val m = s.nextMagic()
                    s.sendPb(Envelope.SID_EVENHUB, EvenHub.textUpgrade(t.id, t.name, t.text.take(1900), m), m) { next(it != null) }
                }
            }
        }
        for (img in page.images) {
            val fp = img.bitmap.fingerprint()
            if (shownImages[img.name] == fp) continue
            if (img.name !in warmed) {
                what += "그림 ${img.name} 준비"
                steps += { next -> stream(s, img, Bitmap4(img.w, img.h)) { next(true) } } // 버려지는 첫 전송
                warmed += img.name
            }
            what += "그림 ${img.name}(${img.w}x${img.h})"
            steps += { next -> stream(s, img, img.bitmap) { ok -> if (ok) shownImages[img.name] = fp; next(ok) } }
        }
        run(steps, 0) { failedAt ->
            if (failedAt < 0) {
                shown = page
                captureShown = com.cortana.nungil.data.AppSettings.captureOff
            } else {
                shown = null // 다음에 처음부터 다시 배치
                Hub.log("안경 화면 갱신 실패: ${what.getOrNull(failedAt) ?: "?"} 응답 없음 → 다음에 다시 배치")
            }
            done()
        }
    }

    /** 단계를 차례로 실행한다. done(-1) = 모두 성공, done(i) = i번째 단계에서 실패 */
    private fun run(steps: List<(next: (Boolean) -> Unit) -> Unit>, i: Int, done: (Int) -> Unit) {
        if (i >= steps.size) { done(-1); return }
        steps[i] { ok -> main.post { if (ok) run(steps, i + 1, done) else done(i) } }
    }

    /** 이미지 하나를 BMP 조각으로 보낸다. 응답 누락은 3번까지 봐준다(gotchas). */
    private fun stream(s: G2Session, img: ImageBox, bmp4: Bitmap4, done: (Boolean) -> Unit) {
        val bmp = bmp4.toBmp()
        val sid = sessionCounter
        sessionCounter = (sessionCounter + 1) and 0xff
        val frags = (0 until bmp.size step EvenHub.IMAGE_FRAGMENT).map { bmp.copyOfRange(it, minOf(bmp.size, it + EvenHub.IMAGE_FRAGMENT)) }
        var misses = 0
        fun send(i: Int) {
            if (i >= frags.size) { done(true); return }
            val m = s.nextMagic()
            s.sendPb(Envelope.SID_EVENHUB, EvenHub.imageRaw(img.id, img.name, sid, bmp.size, i, frags[i], m), m) { ack ->
                main.post {
                    if (ack == null) {
                        misses++
                        if (misses > 3) { done(false); return@post }
                    } else misses = 0
                    send(i + 1)
                }
            }
        }
        send(0)
    }

    /** 폰 미리보기용: 컨테이너 위치와 글자, 이미지는 4비트 묶음(base64) */
    fun previewOf(p: Page): Map<String, Any?> = mapOf(
        "texts" to p.texts.map {
            mapOf("x" to it.x, "y" to it.y, "w" to it.w, "h" to it.h, "text" to it.text,
                "border" to (it.border?.width ?: 0), "radius" to (it.border?.radius ?: 0), "padding" to (it.border?.padding ?: 0))
        },
        "images" to p.images.map {
            mapOf("x" to it.x, "y" to it.y, "w" to it.w, "h" to it.h,
                "data" to android.util.Base64.encodeToString(it.bitmap.packed(), android.util.Base64.NO_WRAP))
        },
    )
}
