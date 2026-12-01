package com.mownload.app.share

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.util.Log
import com.mownload.app.HistoryItem
import com.mownload.app.MownloadApp
import java.io.BufferedOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.SecureRandom
import java.util.concurrent.Executors

/** HTTP helpers for "Send to PC" — pure functions, unit-tested. */
object ShareHttp {
    sealed interface Route {
        data object Index : Route
        data class FileById(val id: String) : Route
        data object NotFound : Route
    }

    /** "GET /path HTTP/1.1" -> ("GET", "/path") */
    fun parseRequestLine(line: String?): Pair<String, String>? {
        val parts = line?.trim()?.split(' ') ?: return null
        if (parts.size < 2 || !parts[1].startsWith("/")) return null
        return parts[0].uppercase() to parts[1]
    }

    /** Only paths under the secret token are served: /<token>/ (list) and /<token>/f/<id> (file). */
    fun route(path: String, token: String): Route {
        val p = path.substringBefore('?').trimEnd('/')
        return when {
            p == "/$token" -> Route.Index
            p.startsWith("/$token/f/") -> p.removePrefix("/$token/f/").takeIf { it.isNotEmpty() && '/' !in it }
                ?.let { Route.FileById(it) } ?: Route.NotFound
            else -> Route.NotFound
        }
    }

    fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    /** RFC 5987 header so Arabic / emoji file names survive the download. */
    fun contentDisposition(name: String): String {
        val ascii = name.map { if (it.code in 32..126 && it != '"' && it != '\\') it else '_' }.joinToString("")
        return "attachment; filename=\"$ascii\"; filename*=UTF-8''" + URLEncoder.encode(name, "UTF-8").replace("+", "%20")
    }

    fun indexHtml(items: List<HistoryItem>, token: String, title: String, downloadLabel: String, rtl: Boolean,
                  size: (Long) -> String): String = buildString {
        append("<!doctype html><html dir=\"").append(if (rtl) "rtl" else "ltr")
            .append("\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            .append("<title>").append(escape(title)).append("</title><style>")
            .append("body{font-family:system-ui,sans-serif;margin:0;background:#f6f6f6;color:#222}")
            .append("header{background:linear-gradient(135deg,#FF5F6D,#FFA640);color:#fff;padding:18px 24px;font-size:20px;font-weight:700}")
            .append("ul{list-style:none;margin:0 auto;padding:16px;max-width:900px}")
            .append("li{background:#fff;border-radius:12px;margin:8px 0;padding:12px 16px;display:flex;align-items:center;gap:12px}")
            .append("li span{flex:1}small{color:#777;display:block}")
            .append("a{background:#FF5F6D;color:#fff;text-decoration:none;padding:8px 14px;border-radius:8px;white-space:nowrap}")
            .append("</style></head><body><header>").append(escape(title)).append("</header><ul>")
        for (h in items) {
            append("<li><span>").append(escape(h.title)).append("<small>").append(escape(h.fileName)).append(" • ")
                .append(escape(size(h.sizeBytes))).append("</small></span><a href=\"/").append(token).append("/f/")
                .append(escape(h.id)).append("\">⬇ ").append(escape(downloadLabel)).append("</a></li>")
        }
        append("</ul></body></html>")
    }

    fun newToken(): String {
        val chars = "abcdefghijkmnpqrstuvwxyz23456789"
        val r = SecureRandom()
        return (1..10).map { chars[r.nextInt(chars.length)] }.joinToString("")
    }
}

/**
 * Tiny web server on the phone: the computer opens http://<phone-ip>:<port>/<token>/ in any browser
 * (scan the QR code) and downloads files. Only works on the same Wi-Fi, only while the screen is open.
 */
class ShareServer(private val context: Context, private val items: () -> List<HistoryItem>,
                  private val page: (List<HistoryItem>) -> String) {
    val token = ShareHttp.newToken()
    private var server: ServerSocket? = null
    private val pool = Executors.newCachedThreadPool()

    fun start(): Int {
        val s = try { ServerSocket(8686) } catch (_: Exception) { ServerSocket(0) }
        server = s
        pool.execute {
            while (!s.isClosed) {
                val client = try { s.accept() } catch (_: Exception) { break }
                pool.execute { handle(client) }
            }
        }
        return s.localPort
    }

    fun stop() {
        try { server?.close() } catch (_: Exception) {}
        pool.shutdownNow()
    }

    private fun handle(socket: Socket) = socket.use { sock ->
        try {
            val input = sock.getInputStream().bufferedReader(Charsets.ISO_8859_1)
            val req = ShareHttp.parseRequestLine(input.readLine())
            while (true) { val l = input.readLine() ?: break; if (l.isEmpty()) break }   // skip headers
            val out = BufferedOutputStream(sock.getOutputStream(), 1 shl 16)
            if (req == null || req.first != "GET") return@use respond(out, 405, "text/plain", "Method not allowed".toByteArray())
            when (val r = ShareHttp.route(req.second, token)) {
                ShareHttp.Route.Index -> respond(out, 200, "text/html; charset=utf-8", page(items()).toByteArray())
                is ShareHttp.Route.FileById -> {
                    val h = items().firstOrNull { it.id == r.id } ?: return@use respond(out, 404, "text/plain", "Not found".toByteArray())
                    val stream: InputStream = context.contentResolver.openInputStream(Uri.parse(h.uri))
                        ?: return@use respond(out, 404, "text/plain", "Not found".toByteArray())
                    val type = context.contentResolver.getType(Uri.parse(h.uri)) ?: "application/octet-stream"
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: $type\r\n" +
                        (if (h.sizeBytes > 0) "Content-Length: ${h.sizeBytes}\r\n" else "") +
                        "Content-Disposition: ${ShareHttp.contentDisposition(h.fileName)}\r\nConnection: close\r\n\r\n").toByteArray())
                    stream.use { it.copyTo(out, 1 shl 16) }
                    out.flush()
                }
                ShareHttp.Route.NotFound -> respond(out, 404, "text/plain", "Not found".toByteArray())
            }
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "share request failed: ${e.message}")
        }
    }

    private fun respond(out: BufferedOutputStream, code: Int, type: String, body: ByteArray) {
        val status = when (code) { 200 -> "OK"; 404 -> "Not Found"; else -> "Method Not Allowed" }
        out.write("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        out.write(body); out.flush()
    }

    companion object {
        /** The phone's Wi-Fi IPv4 address, or null when not on Wi-Fi / hotspot. */
        fun wifiAddress(context: Context): String? {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val lp = cm.getLinkProperties(cm.activeNetwork) ?: return null
            return lp.linkAddresses.map { it.address }.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
        }
    }
}
