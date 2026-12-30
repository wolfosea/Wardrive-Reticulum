package net.reticulum.wardrive.offline

import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/**
 * Serves the saved offline style files over HTTP on this phone only (127.0.0.1).
 *
 * MapLibre's offline downloader can only fetch a region's style over the network (a `file://` style
 * URL is handed to its HTTP client and rejected), so the style we prepared is offered at
 * `http://127.0.0.1:<port>/<name>.json`. Only files directly inside [dir] are served, and only to
 * loopback connections, so nothing on the network can reach it.
 */
class LocalStyleServer(private val dir: File) {
    @Volatile private var server: ServerSocket? = null

    /** The port the server is listening on, starting it if needed. A fixed port keeps a paused region's style URL valid after a restart. */
    @Synchronized
    fun start(): Int {
        server?.takeIf { !it.isClosed }?.let { return it.localPort }
        val loopback = InetAddress.getByName("127.0.0.1")
        val s = runCatching { ServerSocket(PREFERRED_PORT, 16, loopback) }.getOrElse { ServerSocket(0, 16, loopback) }
        server = s
        thread(name = "offline-style-server", isDaemon = true) {
            while (!s.isClosed) {
                val client = runCatching { s.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { handle(client) } }
            }
        }
        return s.localPort
    }

    fun urlFor(file: File): String = "http://127.0.0.1:${start()}/${file.name}"

    private fun handle(socket: Socket) = socket.use { sock ->
        sock.soTimeout = 10_000
        val request = sock.getInputStream().bufferedReader().readLine().orEmpty()       // "GET /name.json HTTP/1.1"
        val name = request.split(' ').getOrNull(1)?.substringBefore('?')?.removePrefix("/").orEmpty()
        val file = File(dir, name)
        val ok = isServable(name) && file.isFile
        val out = sock.getOutputStream()
        if (ok) {
            val body = file.readBytes()
            out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
            out.write(body)
        } else {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
        }
        out.flush()
    }

    companion object {
        const val PREFERRED_PORT = 47231

        /** A plain file name ending in .json: no directories, no parent references. */
        fun isServable(name: String): Boolean =
            name.isNotEmpty() && name.endsWith(".json") && !name.contains('/') && !name.contains('\\') && !name.contains("..")
    }
}
