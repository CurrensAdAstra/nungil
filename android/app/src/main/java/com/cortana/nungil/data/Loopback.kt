package com.cortana.nungil.data

import com.cortana.nungil.hud.Oauth
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * 로그인 돌아오기용 작은 웹서버(이 폰 안, 127.0.0.1 / ::1 에서만).
 * 브라우저가 http://<host>:<port><path>?code=… 로 돌아오면 쿼리를 넘기고 닫는다.
 */
class Loopback(private val path: String, preferredPort: Int = 0, val host: String = "127.0.0.1") {
    private val sockets = ArrayList<ServerSocket>()
    val port: Int
    @Volatile private var done = false

    init {
        val v4 = try { ServerSocket(preferredPort, 4, InetAddress.getByName("127.0.0.1")) } catch (_: Exception) { ServerSocket(0, 4, InetAddress.getByName("127.0.0.1")) }
        sockets += v4
        port = v4.localPort
        // "localhost"는 ::1 로 갈 수도 있어서 같은 번호로 하나 더(실패하면 그만)
        if (host == "localhost") runCatching { sockets += ServerSocket(port, 4, InetAddress.getByName("::1")) }
    }

    val redirectUri get() = "http://$host:$port$path"

    /** 다른 스레드에서 기다린다. 시간 안에 안 오면 null */
    fun await(timeoutMs: Long, okHtml: String, cb: (Map<String, String>?) -> Unit) {
        val deadline = System.currentTimeMillis() + timeoutMs
        for (ss in sockets) Thread({
            ss.soTimeout = 1000
            while (!done && System.currentTimeMillis() < deadline) {
                val s: Socket = try { ss.accept() } catch (_: SocketTimeoutException) { continue } catch (_: Exception) { break }
                s.use {
                    val line = it.getInputStream().bufferedReader().readLine() ?: return@use
                    val target = line.split(' ').getOrNull(1) ?: ""
                    if (!target.startsWith(path)) { respond(it, 404, "Not found"); return@use }
                    val q = Oauth.query(target)
                    respond(it, 200, okHtml)
                    if (finish()) cb(q)
                }
            }
            if (System.currentTimeMillis() >= deadline && finish()) cb(null)
        }, "loopback").start()
    }

    /** 처음 부른 쪽만 true */
    @Synchronized private fun finish(): Boolean {
        if (done) return false
        done = true
        sockets.forEach { runCatching { it.close() } }
        return true
    }

    fun cancel() { finish() }

    private fun respond(s: Socket, code: Int, body: String) {
        val b = body.toByteArray()
        s.getOutputStream().apply {
            write("HTTP/1.1 $code OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${b.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(b); flush()
        }
    }

    companion object {
        fun page(title: String, msg: String) = """<!doctype html><meta charset="utf-8"><meta name="viewport" content="width=device-width"><title>$title</title>
<body style="font-family:system-ui;background:#0d1813;color:#74f0a2;display:grid;place-items:center;height:90vh;text-align:center"><div><h2>$title</h2><p style="color:#cfe">$msg</p></div>"""
    }
}
