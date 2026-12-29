package app.pastetv

import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.net.Inet6Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.SynchronousQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

class Request(val method: String, val path: String, val headers: Map<String, String>, val body: String)

class Response(val status: Int, val type: String, val body: ByteArray)

/** A very small HTTP/1.1 server: one request per connection, home network only. */
class HttpServer(private val handler: (Request) -> Response) {
    private var socket: ServerSocket? = null
    private val pool = ThreadPoolExecutor(0, 16, 30, TimeUnit.SECONDS, SynchronousQueue())

    val port: Int get() = socket?.localPort ?: 0

    /** Tries each port in order and returns the one in use. */
    fun start(ports: Iterable<Int>): Int {
        for (p in ports) {
            val s = ServerSocket()
            try {
                s.reuseAddress = true
                s.bind(InetSocketAddress(p))
            } catch (e: IOException) {
                s.close()
                continue
            }
            socket = s
            thread(name = "pastetv-http", isDaemon = true) { accept(s) }
            return s.localPort
        }
        throw IOException("No free port")
    }

    fun stop() {
        socket?.close()
        pool.shutdownNow()
    }

    private fun accept(server: ServerSocket) {
        while (!server.isClosed) {
            val client = try {
                server.accept()
            } catch (e: IOException) {
                if (server.isClosed) return
                Thread.sleep(100)
                continue
            }
            if (!isLocal(client.inetAddress)) {
                client.close()
                continue
            }
            try {
                pool.execute { serve(client) }
            } catch (e: RejectedExecutionException) {
                client.close()
            }
        }
    }

    private fun serve(client: Socket) = client.use {
        try {
            it.soTimeout = 5_000
            it.tcpNoDelay = true
            val response = try {
                handler(read(BufferedInputStream(it.getInputStream())))
            } catch (e: BadRequest) {
                Response(e.status, "text/plain", e.message.orEmpty().toByteArray())
            } catch (e: IOException) {
                throw e
            } catch (e: Exception) {
                // One bad request must never take the keyboard down with it.
                Response(500, "text/plain", "Error".toByteArray())
            }
            write(it, response)
        } catch (e: IOException) {
            // The browser went away. Nothing to answer.
        }
    }

    private class BadRequest(val status: Int, message: String) : Exception(message)

    private fun read(input: InputStream): Request {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        val head = StringBuilder()
        while (!head.endsWith("\r\n\r\n")) {
            val c = input.read()
            if (c < 0) throw IOException("closed")
            if (head.length >= MAX_HEAD) throw BadRequest(431, "Headers too large")
            if (System.nanoTime() > deadline) throw IOException("too slow")
            head.append(c.toChar())
        }
        val lines = head.trimEnd().split("\r\n")
        val start = lines[0].split(' ')
        if (start.size != 3) throw BadRequest(400, "Bad request")
        val headers = lines.drop(1).associate {
            it.substringBefore(':').trim().lowercase() to it.substringAfter(':', "").trim()
        }
        if (!isAddressHost(headers["host"])) throw BadRequest(403, "Open PasteTV by its IP address")
        if ("transfer-encoding" in headers) throw BadRequest(411, "Length required")
        val length = headers["content-length"]?.let { it.toIntOrNull() ?: throw BadRequest(400, "Bad length") } ?: 0
        if (length < 0) throw BadRequest(400, "Bad length")
        if (length > MAX_BODY) throw BadRequest(413, "Text too long")
        val body = ByteArray(length)
        var got = 0
        while (got < length) {
            val n = input.read(body, got, length - got)
            if (n < 0) throw IOException("closed")
            if (System.nanoTime() > deadline) throw IOException("too slow")
            got += n
        }
        return Request(start[0], start[1].substringBefore('?'), headers, String(body, Charsets.UTF_8))
    }

    private fun write(client: Socket, r: Response) {
        val head = "HTTP/1.1 ${r.status} ${REASONS[r.status] ?: "Error"}\r\n" +
            "Content-Type: ${r.type}${if (r.type.startsWith("image/")) "" else "; charset=utf-8"}\r\n" +
            "Content-Length: ${r.body.size}\r\n" +
            "Cache-Control: no-store\r\n" +
            "X-Content-Type-Options: nosniff\r\n" +
            "Referrer-Policy: no-referrer\r\n" +
            "Content-Security-Policy: default-src 'none'; script-src 'self'; style-src 'self'; img-src 'self' blob:; " +
            "connect-src 'self'; base-uri 'none'; form-action 'none'; frame-ancestors 'none'\r\n" +
            "Connection: close\r\n\r\n"
        client.getOutputStream().apply {
            write(head.toByteArray() + r.body)
            flush()
        }
    }

    companion object {
        const val MAX_HEAD = 8 * 1024
        const val MAX_BODY = 64 * 1024
        private val REASONS = mapOf(
            200 to "OK", 400 to "Bad Request", 401 to "Unauthorized", 403 to "Forbidden", 404 to "Not Found",
            409 to "Conflict", 411 to "Length Required", 413 to "Content Too Large", 431 to "Request Header Fields Too Large",
            500 to "Internal Server Error",
        )

        /** True for addresses that only exist inside a private network. */
        fun isLocal(address: InetAddress): Boolean =
            address.isLoopbackAddress || address.isSiteLocalAddress || address.isLinkLocalAddress ||
                (address is Inet6Address && (address.address[0].toInt() and 0xfe) == 0xfc)

        /** Accepts only IP addresses as host, which blocks DNS rebinding attacks from websites. */
        fun isAddressHost(host: String?): Boolean {
            if (host == null) return false
            if (host.startsWith("[")) return true
            val name = host.substringBefore(':')
            return name == "localhost" || name.matches(Regex("""\d{1,3}(\.\d{1,3}){3}"""))
        }
    }
}
