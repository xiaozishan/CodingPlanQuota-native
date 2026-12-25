package io.paimon.quota.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import java.io.BufferedInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URLDecoder
import java.util.UUID

/**
 * 百炼控制台登录（对齐官方 CLI 的 console-login 流程）。
 *
 * 1. 本机 127.0.0.1 随机端口起一个只处理一次回调的 HTTP 服务
 * 2. 把 `{origin}/console-login?notice=127.0.0.1:{port}?state={state}` 丢给系统浏览器
 * 3. 浏览器登录完把 access_token 回传（query / JSON / 表单 / multipart 都认）
 *
 * 这样不用 WebView、也不碰 Cookie。默认 15 分钟超时。
 */
internal object QwenConsoleLogin {

    private const val TIMEOUT_MS = 15 * 60 * 1000L
    private val TOKEN_KEY = Regex("(?:access_token|accessToken)[\"']?\\s*[:=]\\s*[\"']?([A-Za-z0-9._~+/=\\-]{8,})")

    suspend fun login(context: Context, origin: String): String = withContext(Dispatchers.IO) {
        val server = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
        try {
            val port = server.localPort
            val state = UUID.randomUUID().toString().replace("-", "")
            val url = "$origin/console-login?notice=127.0.0.1:$port?state=$state"
            withContext(Dispatchers.Main) {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse(url))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }

            withTimeout(TIMEOUT_MS) {
                var token: String? = null
                while (token == null) {
                    server.soTimeout = 60_000
                    server.accept().use { sock ->
                        val input = BufferedInputStream(sock.getInputStream())
                        val head = readHead(input)
                        val path = head.lineSequence().firstOrNull()
                            ?.split(' ')?.getOrNull(1).orEmpty()

                        var found = tokenFromQuery(path)
                        if (found == null) {
                            val len = head.lineSequence()
                                .firstOrNull { it.startsWith("Content-Length:", true) }
                                ?.substringAfter(':')?.trim()?.toIntOrNull() ?: 0
                            if (len in 1..65536) {
                                val buf = ByteArray(len)
                                var read = 0
                                while (read < len) {
                                    val n = input.read(buf, read, len - read)
                                    if (n <= 0) break
                                    read += n
                                }
                                found = tokenFromBody(String(buf, 0, read, Charsets.UTF_8))
                            }
                        }

                        val html = if (found != null) {
                            "<meta charset=utf-8><h3>登录成功，可以回到额度盘了</h3>"
                        } else {
                            "<meta charset=utf-8><h3>没收到凭证，请回 App 重试</h3>"
                        }
                        val bytes = html.toByteArray(Charsets.UTF_8)
                        val resp = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                        sock.getOutputStream().apply {
                            write(resp.toByteArray(Charsets.UTF_8))
                            write(bytes)
                            flush()
                        }
                        token = found
                    }
                }
                token!!
            }
        } finally {
            runCatching { server.close() }
        }
    }

    private fun readHead(input: BufferedInputStream): String {
        val sb = StringBuilder()
        var last4 = ""
        while (sb.length < 16_384) {
            val b = input.read()
            if (b < 0) break
            val ch = b.toChar()
            sb.append(ch)
            last4 = (last4 + ch).takeLast(4)
            if (last4 == "\r\n\r\n") break
        }
        return sb.toString()
    }

    internal fun tokenFromQuery(path: String): String? {
        val q = path.substringAfter('?', "")
        if (q.isEmpty()) return null
        for (pair in q.split('&')) {
            val k = pair.substringBefore('=')
            if (k != "access_token" && k != "accessToken") continue
            val v = URLDecoder.decode(pair.substringAfter('=', ""), "UTF-8").trim()
            if (v.isNotEmpty()) return v
        }
        return null
    }

    internal fun tokenFromBody(body: String): String? {
        val m = TOKEN_KEY.find(body) ?: return null
        return m.groupValues[1].trim().takeIf { it.isNotEmpty() }
    }
}
