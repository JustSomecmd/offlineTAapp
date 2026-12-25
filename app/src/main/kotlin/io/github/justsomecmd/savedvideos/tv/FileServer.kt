package io.github.justsomecmd.savedvideos.tv

import java.io.BufferedOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/** A file for the TV to fetch from the phone. */
class ServedFile(
    val type: String,
    val size: Long,
    /** Opens it at a byte, or throws an IOException. */
    val open: (from: Long) -> InputStream,
)

/**
 * Hands the TV the files it plays, over the home network. Only what was shared with [share] can be
 * asked for, by an address that can't be guessed.
 */
class FileServer {
    private val files = ConcurrentHashMap<String, ServedFile>()
    private val threads = Executors.newCachedThreadPool()
    private val socket = ServerSocket(0)

    val port: Int
        get() = socket.localPort

    init {
        threads.execute {
            while (!socket.isClosed) {
                try {
                    val client = socket.accept()
                    threads.execute { serve(client) }
                } catch (_: IOException) {
                    // Closed, or a connection that went away
                }
            }
        }
    }

    /** Shares [file] and gives its path. [ending] is for TVs that go by a file's name. */
    fun share(file: ServedFile, ending: String): String {
        val path = "/${UUID.randomUUID()}.$ending"
        files[path] = file
        return path
    }

    fun url(host: InetAddress, path: String): String = "http://${host.hostAddress}:$port$path"

    /** Nothing shared before can be asked for any more. */
    fun forgetAll() = files.clear()

    fun close() {
        socket.close()
        threads.shutdownNow()
    }

    private fun serve(client: Socket) {
        try {
            client.use {
                client.soTimeout = 15_000
                client.tcpNoDelay = true
                val input = client.getInputStream().bufferedReader(Charsets.ISO_8859_1)
                val request = input.readLine()?.split(' ') ?: return
                if (request.size < 2) return
                val headers = HashMap<String, String>()
                while (true) {
                    val line = input.readLine() ?: return
                    if (line.isEmpty()) break
                    headers[line.substringBefore(':').trim().lowercase()] =
                        line.substringAfter(':').trim()
                }
                // A TV that shows a while of what it has already takes its time
                client.soTimeout = 0
                answer(client, request[0], request[1].substringBefore('?'), headers)
            }
        } catch (_: IOException) {
            // TVs close connections all the time, such as when skipping ahead
        } catch (_: RuntimeException) {
            // A file that went away with its drive
        }
    }

    private fun answer(
        client: Socket,
        method: String,
        path: String,
        headers: Map<String, String>,
    ) {
        val out = BufferedOutputStream(client.getOutputStream(), BUFFER)
        fun head(status: String, vararg lines: Pair<String, String>) {
            val text = buildString {
                append("HTTP/1.1 $status\r\n")
                lines.forEach { (name, value) -> append("$name: $value\r\n") }
                // Google Cast's player is a web page, which may only read what allows it
                append("Access-Control-Allow-Origin: *\r\n")
                append("Access-Control-Allow-Headers: Content-Type, Accept-Encoding, Range\r\n")
                append("Access-Control-Expose-Headers: Content-Length, Content-Range\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(text.toByteArray(Charsets.ISO_8859_1))
        }
        if (method == "OPTIONS") {
            head("204 No Content", "Access-Control-Allow-Methods" to "GET, HEAD, OPTIONS")
            out.flush()
            return
        }
        val file = files[path]
        if (file == null || (method != "GET" && method != "HEAD")) {
            head("404 Not Found", "Content-Length" to "0")
            out.flush()
            return
        }
        val range = headers["range"]?.let { range(it, file.size) }
        if (range != null && range.isEmpty()) {
            head(
                "416 Range Not Satisfiable",
                "Content-Range" to "bytes */${file.size}",
                "Content-Length" to "0",
            )
            out.flush()
            return
        }
        val from = range?.first ?: 0L
        val length = if (range != null) range.last - range.first + 1 else file.size
        val dlna =
            if (file.type.startsWith("video/")) {
                arrayOf(
                    "transferMode.dlna.org" to "Streaming",
                    "contentFeatures.dlna.org" to DLNA_FEATURES,
                )
            } else emptyArray()
        head(
            if (range != null) "206 Partial Content" else "200 OK",
            "Content-Type" to file.type,
            "Content-Length" to "$length",
            "Accept-Ranges" to "bytes",
            *(if (range != null) {
                arrayOf("Content-Range" to "bytes ${range.first}-${range.last}/${file.size}")
            } else emptyArray()),
            *dlna,
        )
        if (method == "GET") {
            file.open(from).use { input ->
                val buffer = ByteArray(BUFFER)
                var left = length
                while (left > 0) {
                    val read = input.read(buffer, 0, minOf(left, BUFFER.toLong()).toInt())
                    if (read < 0) break
                    out.write(buffer, 0, read)
                    left -= read
                }
            }
        }
        out.flush()
    }

    companion object {
        private const val BUFFER = 128 * 1024

        /** Says in DLNA's way that a video can be skipped through. */
        const val DLNA_FEATURES =
            "DLNA.ORG_OP=01;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

        /**
         * The bytes a Range header asks for of a file of [size], empty when it has none of them, or
         * null for the whole file.
         */
        internal fun range(header: String, size: Long): LongRange? {
            val value = header.removePrefix("bytes=").trim()
            if (value == header || ',' in value || '-' !in value) return null
            val first = value.substringBefore('-').trim()
            val last = value.substringAfter('-').trim()
            return when {
                first.isEmpty() -> {
                    val count = last.toLongOrNull() ?: return null
                    if (count <= 0) LongRange.EMPTY else maxOf(0, size - count)..size - 1
                }
                else -> {
                    val from = first.toLongOrNull() ?: return null
                    val to = if (last.isEmpty()) size - 1 else last.toLongOrNull() ?: return null
                    if (from >= size || to < from) LongRange.EMPTY else from..minOf(to, size - 1)
                }
            }
        }
    }
}
