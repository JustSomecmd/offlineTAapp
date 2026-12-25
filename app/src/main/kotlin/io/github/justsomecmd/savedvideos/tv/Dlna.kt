package io.github.justsomecmd.savedvideos.tv

import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL
import javax.xml.parsers.DocumentBuilderFactory
import org.w3c.dom.Element
import org.w3c.dom.Node

/**
 * A TV that plays what it's told to over the home network, which nearly all smart TVs do (the
 * standard is called UPnP AV, or DLNA). It needs no internet, on either side.
 */
data class DlnaTv(
    val id: String,
    val name: String,
    val address: InetAddress,
    val transport: Service,
    val sound: Service?,
) {
    data class Service(val type: String, val control: URL)
}

/** What a TV answered when it refused something. */
class DlnaException(message: String) : IOException(message)

object DlnaFinder {
    private const val ADDRESS = "239.255.255.250"
    private const val PORT = 1900
    private const val RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"

    /** Asks the network for TVs, and calls [onFound] with the address of each one's description. */
    fun search(forMs: Int, onFound: (location: String) -> Unit) {
        DatagramSocket().use { socket ->
            val question =
                ("M-SEARCH * HTTP/1.1\r\nHOST: $ADDRESS:$PORT\r\nMAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\nST: $RENDERER\r\n\r\n")
                    .toByteArray()
            val packet =
                DatagramPacket(question, question.size, InetAddress.getByName(ADDRESS), PORT)
            // Twice, as these can get lost
            repeat(2) { socket.send(packet) }
            val end = System.nanoTime() + forMs * 1_000_000L
            val buffer = ByteArray(4096)
            while (true) {
                val left = (end - System.nanoTime()) / 1_000_000
                if (left <= 0) return
                socket.soTimeout = left.toInt().coerceAtLeast(1)
                val answer = DatagramPacket(buffer, buffer.size)
                try {
                    socket.receive(answer)
                } catch (_: SocketTimeoutException) {
                    return
                }
                location(String(answer.data, 0, answer.length))?.let(onFound)
            }
        }
    }

    internal fun location(answer: String): String? =
        answer
            .lineSequence()
            .firstOrNull { it.startsWith("location:", ignoreCase = true) }
            ?.substringAfter(':')
            ?.trim()

    /** Reads what the TV says about itself, or null when it can't play videos. */
    fun describe(location: String): DlnaTv? {
        val url = URL(location)
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = TIMEOUT
        connection.readTimeout = TIMEOUT
        val root = connection.inputStream.use { parse(it.readBytes()) }
        val base = root.text("URLBase")?.let { runCatching { URL(it) }.getOrNull() } ?: url
        fun service(name: String): DlnaTv.Service? =
            root.all("service").firstNotNullOfOrNull { service ->
                val type = service.text("serviceType").orEmpty()
                val control = service.text("controlURL")
                if (":service:$name:" in type && control != null) {
                    DlnaTv.Service(type, URL(base, control))
                } else null
            }
        val transport = service("AVTransport") ?: return null
        if (service("ConnectionManager")?.let(::playsVideo) == false) return null
        return DlnaTv(
            id = root.text("UDN") ?: location,
            name = root.text("friendlyName") ?: url.host,
            address = InetAddress.getByName(url.host),
            transport = transport,
            sound = service("RenderingControl"),
        )
    }

    /** Speakers and soundbars answer to the same question as TVs, but only play sound. */
    private fun playsVideo(connections: DlnaTv.Service): Boolean {
        val kinds =
            try {
                DlnaRemote.call(connections, "GetProtocolInfo").text("Sink")
            } catch (_: Exception) {
                // It doesn't say, so it gets the benefit of the doubt
                null
            }
        return kinds.isNullOrEmpty() || hasVideo(kinds)
    }

    /** Whether there's video among what a TV says it plays, such as `http-get:*:video/mp4:*,…`. */
    internal fun hasVideo(kinds: String): Boolean =
        kinds.split(',').any { kind ->
            val parts = kind.trim().split(':')
            val type = parts.getOrNull(2).orEmpty()
            parts[0].equals("http-get", ignoreCase = true) &&
                (type.startsWith("video/", ignoreCase = true) || type == "*" || type == "*/*")
        }

    internal fun parse(xml: ByteArray): Element {
        val factory = DocumentBuilderFactory.newInstance()
        factory.isNamespaceAware = true
        factory.isExpandEntityReferences = false
        // Some TVs end with a zero byte
        val text = String(xml).trim { it <= ' ' }
        return factory
            .newDocumentBuilder()
            .parse(ByteArrayInputStream(text.toByteArray()))
            .documentElement
    }

    internal fun Element.all(name: String): List<Element> {
        val found = getElementsByTagNameNS("*", name)
        return (0 until found.length).map { found.item(it) }.filterIsInstance<Element>()
    }

    internal fun Element.text(name: String): String? =
        all(name).firstOrNull()?.let(Node::getTextContent)?.trim()?.ifEmpty { null }

    internal const val TIMEOUT = 5_000
}

/** Tells a [DlnaTv] what to do. Every call waits for the TV's answer. */
class DlnaRemote(private val tv: DlnaTv) {
    data class Position(val positionMs: Long, val durationMs: Long)

    fun load(url: String, type: String, title: String, picture: String?) {
        call(
            tv.transport,
            "SetAVTransportURI",
            "CurrentURI" to url,
            "CurrentURIMetaData" to details(url, type, title, picture),
        )
    }

    fun play() {
        call(tv.transport, "Play", "Speed" to "1")
    }

    fun pause() {
        call(tv.transport, "Pause")
    }

    fun stop() {
        call(tv.transport, "Stop")
    }

    fun seek(positionMs: Long) {
        call(tv.transport, "Seek", "Unit" to "REL_TIME", "Target" to clock(positionMs))
    }

    /** Such as PLAYING, PAUSED_PLAYBACK, TRANSITIONING, STOPPED or NO_MEDIA_PRESENT. */
    fun state(): String = with(DlnaFinder) {
        call(tv.transport, "GetTransportInfo").text("CurrentTransportState").orEmpty()
    }

    fun position(): Position = with(DlnaFinder) {
        val answer = call(tv.transport, "GetPositionInfo")
        Position(
            millis(answer.text("RelTime")) ?: 0L,
            millis(answer.text("TrackDuration")) ?: 0L,
        )
    }

    fun volume(): Int? = with(DlnaFinder) {
        tv.sound?.let {
            call(it, "GetVolume", "Channel" to "Master").text("CurrentVolume")?.toIntOrNull()
        }
    }

    fun setVolume(volume: Int) {
        val sound = tv.sound ?: return
        call(
            sound,
            "SetVolume",
            "Channel" to "Master",
            "DesiredVolume" to volume.coerceIn(0, 100).toString(),
        )
    }

    companion object {
        /** Asks [service] to do something, and gives its answer. */
        internal fun call(
            service: DlnaTv.Service,
            action: String,
            vararg values: Pair<String, String>,
        ): Element {
            val body = buildString {
                append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
                append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
                append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\"><s:Body>")
                append("<u:$action xmlns:u=\"${service.type}\">")
                // The one service that has no instances
                if (":ConnectionManager:" !in service.type) {
                    append("<InstanceID>0</InstanceID>")
                }
                values.forEach { (name, value) -> append("<$name>${escape(value)}</$name>") }
                append("</u:$action></s:Body></s:Envelope>")
            }
            val connection = service.control.openConnection() as HttpURLConnection
            connection.requestMethod = "POST"
            connection.connectTimeout = DlnaFinder.TIMEOUT
            connection.readTimeout = DlnaFinder.TIMEOUT
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "text/xml; charset=\"utf-8\"")
            connection.setRequestProperty("SOAPACTION", "\"${service.type}#$action\"")
            connection.outputStream.use { it.write(body.toByteArray()) }
            val code = connection.responseCode
            if (code != 200) {
                val said = connection.errorStream?.use { it.readBytes().decodeToString() }.orEmpty()
                throw DlnaException("$action: $code ${said.take(500)}")
            }
            return connection.inputStream.use { DlnaFinder.parse(it.readBytes()) }
        }

        internal fun details(url: String, type: String, title: String, picture: String?): String =
            buildString {
                append("<DIDL-Lite xmlns=\"urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/\" ")
                append("xmlns:dc=\"http://purl.org/dc/elements/1.1/\" ")
                append("xmlns:upnp=\"urn:schemas-upnp-org:metadata-1-0/upnp/\">")
                append("<item id=\"0\" parentID=\"-1\" restricted=\"1\">")
                append("<dc:title>${escape(title)}</dc:title>")
                append("<upnp:class>object.item.videoItem.movie</upnp:class>")
                picture?.let { append("<upnp:albumArtURI>${escape(it)}</upnp:albumArtURI>") }
                append("<res protocolInfo=\"http-get:*:$type:${FileServer.DLNA_FEATURES}\">")
                append("${escape(url)}</res></item></DIDL-Lite>")
            }

        internal fun escape(text: String): String =
            text
                .replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;")
                .replace("\"", "&quot;")

        internal fun clock(ms: Long): String {
            val seconds = ms / 1000
            return "%d:%02d:%02d".format(java.util.Locale.ROOT, seconds / 3600, seconds / 60 % 60, seconds % 60)
        }

        internal fun millis(clock: String?): Long? {
            val parts = clock?.substringBefore('.')?.split(':') ?: return null
            if (parts.size != 3) return null
            val (hours, minutes, seconds) = parts.map { it.toLongOrNull() ?: return null }
            return (hours * 3600 + minutes * 60 + seconds) * 1000
        }
    }
}
