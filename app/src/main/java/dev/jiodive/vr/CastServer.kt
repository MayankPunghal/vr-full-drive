package dev.jiodive.vr

import java.io.DataInputStream
import java.io.IOException
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom
import kotlin.concurrent.thread

/**
 * Laptop casting, phone side. Runs only while the Laptop page is open, on the local network.
 *
 * GET /                 the sender page (cast-sender.html with this phone's address filled in), as a download
 * POST /offer?code=N    the laptop's WebRTC offer (SDP); handed to [onOffer]
 * GET /answer?code=N    the phone's answer once [setAnswer] has it, else 204
 *
 * Only SDP text passes through here; video and audio go straight from the laptop's Chrome to the WebView.
 * Five wrong codes lock the server until the Laptop page is opened again.
 */
class CastServer(senderPage: String, private val onOffer: (String) -> Unit) {
    val host: String = lanIp() ?: "?"
    val code = (1000 + SecureRandom().nextInt(9000)).toString()
    private val sender = senderPage.replace("__PHONE__", "$host:$PORT")
    private val sock = ServerSocket(PORT)
    @Volatile private var answer: String? = null
    @Volatile private var fails = 0

    init {
        thread(isDaemon = true, name = "cast") {
            while (!sock.isClosed) try { sock.accept().use(::serve) } catch (_: IOException) {}
        }
    }

    fun close() = sock.close()

    /** The WebView offers mDNS (.local) candidates the laptop may not resolve; use this phone's real address. */
    fun setAnswer(sdp: String) { answer = unmask(sdp, host) }

    private fun serve(s: Socket) {
        s.soTimeout = 5000
        val inp = DataInputStream(s.getInputStream().buffered())
        val (method, target) = (line(inp) ?: return).split(' ').let { (it.getOrNull(0) ?: "") to (it.getOrNull(1) ?: "") }
        var len = 0
        while (true) {
            val h = line(inp) ?: return
            if (h.isEmpty()) break
            if (h.startsWith("content-length:", ignoreCase = true)) len = h.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        if (len !in 0..65536) return reply(s, 413)
        val body = ByteArray(len).also(inp::readFully).decodeToString()
        val path = target.substringBefore('?')
        val given = Regex("(?:^|&)code=(\\d+)").find(target.substringAfter('?', ""))?.groupValues?.get(1)
        when {
            method == "GET" && path == "/" -> reply(s, 200, sender, "text/html; charset=utf-8", "jiodive-cast.html")
            path != "/offer" && path != "/answer" -> reply(s, 404)
            fails >= 5 || given != code -> { if (path == "/offer") fails++; reply(s, 403) }
            method == "POST" && path == "/offer" -> {
                answer = null
                onOffer(unmask(body, s.inetAddress.hostAddress?.removePrefix("::ffff:") ?: ""))
                reply(s, 200)
            }
            method == "GET" && path == "/answer" -> answer?.let { reply(s, 200, it) } ?: reply(s, 204)
            else -> reply(s, 405)
        }
    }

    private fun reply(s: Socket, status: Int, body: String = "", type: String = "text/plain", download: String? = null) {
        val b = body.encodeToByteArray()
        val head = buildString {
            append("HTTP/1.1 $status X\r\nContent-Type: $type\r\nContent-Length: ${b.size}\r\n")
            append("Access-Control-Allow-Origin: *\r\nCache-Control: no-store\r\nConnection: close\r\n")
            if (download != null) append("Content-Disposition: attachment; filename=\"$download\"\r\n")
            append("\r\n")
        }
        s.getOutputStream().apply { write(head.encodeToByteArray()); write(b); flush() }
    }

    private fun line(inp: DataInputStream): String? {
        val sb = StringBuilder()
        while (sb.length < 8192) {
            val c = inp.read()
            if (c < 0) return null
            if (c == '\n'.code) return sb.toString().trimEnd('\r')
            sb.append(c.toChar())
        }
        return null
    }

    companion object {
        const val PORT = 8787

        /** Replaces mDNS host names in ICE candidates with a known address. */
        fun unmask(sdp: String, ip: String) = if (ip.isEmpty()) sdp else sdp.replace(Regex("[0-9a-fA-F-]{36}\\.local"), ip)

        /** This phone's Wi-Fi address (wlan first; mobile data addresses are no use to a laptop). */
        fun lanIp(): String? = NetworkInterface.getNetworkInterfaces()?.toList().orEmpty()
            .filter { it.isUp && !it.isLoopback }
            .sortedBy { if (it.name.startsWith("wlan")) 0 else 1 }
            .flatMap { it.inetAddresses.toList() }
            .firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }
}
