package com.mownload.app.share

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiInfo
import android.os.Build
import android.util.Log
import com.mownload.app.HistoryItem
import com.mownload.app.MownloadApp
import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet4Address
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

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
        val parts = p.split('/')          // "", token, ["f", id]
        if (parts.size < 2 || !safeEquals(parts[1], token)) return Route.NotFound
        return when {
            parts.size == 2 -> Route.Index
            parts.size == 4 && parts[2] == "f" && parts[3].isNotEmpty() -> Route.FileById(parts[3])
            else -> Route.NotFound
        }
    }

    /** Constant-time comparison, so the token can't be guessed from response timing. */
    fun safeEquals(a: String, b: String) = MessageDigest.isEqual(a.toByteArray(), b.toByteArray())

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
            .append("<meta name=\"referrer\" content=\"no-referrer\">")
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
        return (1..16).map { chars[r.nextInt(chars.length)] }.joinToString("")   // 80 bits
    }

    /** Private (LAN) IPv4 only: 10/8, 172.16/12, 192.168/16. Never a public or mobile-data address. */
    fun isPrivateLanIpv4(ip: String): Boolean {
        val p = ip.split('.').mapNotNull { it.toIntOrNull() }
        if (p.size != 4 || p.any { it !in 0..255 }) return false
        return p[0] == 10 || (p[0] == 172 && p[1] in 16..31) || (p[0] == 192 && p[1] == 168)
    }

    /** Hotspot interfaces on Android are usually called wlanX / swlanX / apX / softapX. */
    fun isHotspotInterface(name: String) =
        listOf("wlan", "swlan", "ap", "softap").any { name.lowercase().startsWith(it) }

    /** Reads one header line (ASCII) of at most [max] bytes; longer lines are rejected (fix #8: memory/DoS). */
    fun readLineLimited(input: InputStream, max: Int = 8192): String? {
        val sb = StringBuilder()
        while (true) {
            val b = input.read()
            if (b == -1) return if (sb.isEmpty()) null else sb.toString()
            if (b == '\n'.code) return sb.toString().trimEnd('\r')
            if (sb.length >= max) throw IOException("header line too long")
            sb.append(b.toChar())
        }
    }
}

/**
 * Who may talk to the server (pure + unit-tested):
 *  - the session belongs to the FIRST address that opens the secret link; everyone else is refused (fix #2)
 *  - an address that keeps requesting wrong links is blocked (token guessing)
 *  - the session ends after [maxAgeMs]
 */
class ShareGuard(private val startedAt: Long, private val maxAgeMs: Long = 10 * 60_000L, private val maxMisses: Int = 10) {
    var owner: String? = null
        private set
    private val misses = HashMap<String, Int>()

    fun expired(now: Long) = now - startedAt > maxAgeMs

    fun isBlocked(ip: String) = (misses[ip] ?: 0) >= maxMisses || (owner != null && owner != ip)

    /** Call for every request: [validToken] = the path had the right token. Returns true if it may be served. */
    @Synchronized fun allow(ip: String, validToken: Boolean, now: Long): Boolean {
        if (expired(now) || isBlocked(ip)) return false
        if (!validToken) { misses[ip] = (misses[ip] ?: 0) + 1; return false }
        if (owner == null) owner = ip       // first device that knows the link owns the session
        return owner == ip
    }
}

/**
 * Tiny web server on the phone: the computer opens http://<phone-ip>:<port>/<token>/ in any browser
 * (scan the QR code) and downloads files. Only on Wi-Fi / hotspot, only while the screen is open, max 10 minutes.
 */
class ShareServer(private val context: Context, private val items: () -> List<HistoryItem>,
                  private val page: (List<HistoryItem>) -> String) {
    val token = ShareHttp.newToken()
    private var server: ServerSocket? = null
    private val guard = ShareGuard(System.currentTimeMillis())
    // fix #8: at most 4 requests at a time, 16 waiting; more are refused instead of creating endless threads
    private val pool = ThreadPoolExecutor(4, 4, 30, TimeUnit.SECONDS, ArrayBlockingQueue(16), ThreadPoolExecutor.AbortPolicy())
    private var acceptThread: Thread? = null

    /** Starts on [bindAddress] (a private Wi-Fi/hotspot address, fix #1). Returns the port. */
    fun start(bindAddress: InetAddress): Int {
        val s = try { ServerSocket(8686, 16, bindAddress) } catch (_: Exception) { ServerSocket(0, 16, bindAddress) }
        server = s
        acceptThread = Thread {
            while (!s.isClosed) {
                val client = try { s.accept() } catch (_: Exception) { break }
                if (guard.expired(System.currentTimeMillis())) { client.close(); stop(); break }
                try { pool.execute { handle(client) } } catch (_: Exception) { client.close() }   // too busy
            }
        }.apply { isDaemon = true; start() }
        return s.localPort
    }

    fun expired() = guard.expired(System.currentTimeMillis())

    fun stop() {
        try { server?.close() } catch (_: Exception) {}
        pool.shutdownNow()
    }

    private fun handle(socket: Socket) = socket.use { sock ->
        try {
            sock.soTimeout = 10_000   // fix #8: slow clients can't hold a thread forever
            val ip = sock.inetAddress?.hostAddress.orEmpty()
            val input = sock.getInputStream().buffered()
            val req = ShareHttp.parseRequestLine(ShareHttp.readLineLimited(input))
            var headers = 0
            while (true) {   // skip headers (max 50 lines of max 8 KB)
                val l = ShareHttp.readLineLimited(input) ?: break
                if (l.isEmpty()) break
                if (++headers > 50) throw IOException("too many headers")
            }
            val out = BufferedOutputStream(sock.getOutputStream(), 1 shl 16)
            if (req == null || req.first != "GET") return@use respond(out, 405, "text/plain", "Method not allowed".toByteArray())
            val route = ShareHttp.route(req.second, token)
            if (!guard.allow(ip, route != ShareHttp.Route.NotFound, System.currentTimeMillis())) {
                return@use respond(out, 404, "text/plain", "Not found".toByteArray())   // same answer: reveals nothing
            }
            when (route) {
                ShareHttp.Route.Index -> respond(out, 200, "text/html; charset=utf-8", page(items()).toByteArray())
                is ShareHttp.Route.FileById -> {
                    val h = items().firstOrNull { it.id == route.id } ?: return@use respond(out, 404, "text/plain", "Not found".toByteArray())
                    val stream: InputStream = context.contentResolver.openInputStream(Uri.parse(h.uri))
                        ?: return@use respond(out, 404, "text/plain", "Not found".toByteArray())
                    val type = context.contentResolver.getType(Uri.parse(h.uri)) ?: "application/octet-stream"
                    out.write(("HTTP/1.1 200 OK\r\nContent-Type: $type\r\n" +
                        (if (h.sizeBytes > 0) "Content-Length: ${h.sizeBytes}\r\n" else "") +
                        "Content-Disposition: ${ShareHttp.contentDisposition(h.fileName)}\r\n" +
                        "X-Content-Type-Options: nosniff\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n").toByteArray())
                    sock.soTimeout = 60_000   // big files: allow slow Wi-Fi
                    stream.use { it.copyTo(out, 1 shl 16) }
                    out.flush()
                }
                ShareHttp.Route.NotFound -> respond(out, 404, "text/plain", "Not found".toByteArray())
            }
        } catch (e: Exception) {
            Log.w(MownloadApp.TAG, "share request failed: ${e.javaClass.simpleName}")
        }
    }

    private fun respond(out: BufferedOutputStream, code: Int, type: String, body: ByteArray) {
        val status = when (code) { 200 -> "OK"; 404 -> "Not Found"; else -> "Method Not Allowed" }
        out.write(("HTTP/1.1 $code $status\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\n" +
            "X-Content-Type-Options: nosniff\r\nCache-Control: no-store\r\n" +
            "Content-Security-Policy: default-src 'none'; style-src 'unsafe-inline'\r\nConnection: close\r\n\r\n").toByteArray())
        out.write(body); out.flush()
    }

    companion object {
        /**
         * The address to share on (fix #1): the phone's Wi-Fi address, or its hotspot address when it IS the hotspot.
         * Only private LAN IPv4 addresses — never mobile data or a public IPv6 address. Null = can't share safely.
         */
        fun lanAddress(context: Context): InetAddress? {
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val caps = cm.getNetworkCapabilities(cm.activeNetwork)
            if (caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true ||
                caps?.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) == true) {
                cm.getLinkProperties(cm.activeNetwork)?.linkAddresses?.map { it.address }
                    ?.firstOrNull { it is Inet4Address && ShareHttp.isPrivateLanIpv4(it.hostAddress.orEmpty()) }?.let { return it }
            }
            // the phone is the hotspot: its hotspot interface has a private address
            return try {
                NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
                    .filter { it.isUp && ShareHttp.isHotspotInterface(it.name) }
                    .flatMap { it.inetAddresses.toList() }
                    .firstOrNull { it is Inet4Address && ShareHttp.isPrivateLanIpv4(it.hostAddress.orEmpty()) }
            } catch (_: Exception) { null }
        }

        /** Fix #2: open (password-less) Wi-Fi = anyone nearby can watch the traffic, so warn the user. */
        fun isOpenWifi(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < 31) return false
            val cm = context.getSystemService(ConnectivityManager::class.java)
            val info = cm.getNetworkCapabilities(cm.activeNetwork)?.transportInfo as? WifiInfo ?: return false
            return info.currentSecurityType == WifiInfo.SECURITY_TYPE_OPEN || info.currentSecurityType == WifiInfo.SECURITY_TYPE_OWE
        }
    }
}
