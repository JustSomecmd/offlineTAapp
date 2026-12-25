package io.github.justsomecmd.savedvideos

import java.io.IOException
import java.net.DatagramPacket
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.MulticastSocket
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.URL
import java.util.Collections
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * A TV on the home network, as far as the app can tell. tools/try_it.py has the app play on it,
 * and this checks that it was told the right things and could fetch the video.
 */
class PretendTvTest {
    private val asked: MutableList<String> = Collections.synchronizedList(mutableListOf())
    private val stopped = CountDownLatch(1)
    @Volatile private var state = "NO_MEDIA_PRESENT"
    @Volatile private var played = 0L
    @Volatile private var fetched = -1L
    @Volatile private var status = 0
    private var volume = 20

    @Test
    fun playsWhatThePhoneGives() {
        val server = ServerSocket(0)
        thread(isDaemon = true) { answerSearches(server.localPort) }
        thread(isDaemon = true) { while (true) serve(server) }

        assertTrue("Never told to stop: $asked", stopped.await(110, TimeUnit.SECONDS))
        val actions = asked.toList()
        assertTrue(actions.toString(), actions.indexOf("SetAVTransportURI") < actions.indexOf("Play"))
        assertTrue(actions.toString(), "Pause" in actions)
        assertTrue(actions.toString(), "SetVolume" in actions)
        assertEquals("Part of the video", 206, status)
        assertEquals(1000L, fetched)
        // The app ends along with this test, and tools/try_it.py still looks at it
        Thread.sleep(25_000)
    }

    private fun ownAddress(): InetAddress =
        NetworkInterface.getNetworkInterfaces()
            .toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .first { it is java.net.Inet4Address }

    private fun answerSearches(port: Int) {
        val group = InetAddress.getByName("239.255.255.250")
        MulticastSocket(1900).use { socket ->
            NetworkInterface.getNetworkInterfaces()
                .toList()
                .filter { it.isUp && it.supportsMulticast() }
                .forEach {
                    try {
                        socket.joinGroup(InetSocketAddress(group, 1900), it)
                    } catch (_: IOException) {
                        // Not one that takes it
                    }
                }
            val buffer = ByteArray(2048)
            while (true) {
                val question = DatagramPacket(buffer, buffer.size)
                socket.receive(question)
                if (!String(question.data, 0, question.length).startsWith("M-SEARCH")) continue
                val answer =
                    ("HTTP/1.1 200 OK\r\nST: urn:schemas-upnp-org:device:MediaRenderer:1\r\n" +
                            "LOCATION: http://${ownAddress().hostAddress}:$port/tv.xml\r\n\r\n")
                        .toByteArray()
                socket.send(DatagramPacket(answer, answer.size, question.socketAddress))
            }
        }
    }

    private fun serve(server: ServerSocket) {
        try {
            server.accept().use { client ->
                val input = client.getInputStream()
                val head = StringBuilder()
                while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
                fun header(name: String) =
                    head
                        .lines()
                        .firstOrNull { it.startsWith("$name:", ignoreCase = true) }
                        ?.substringAfter(':')
                        ?.trim()
                val body = ByteArray(header("Content-Length")?.toInt() ?: 0)
                var read = 0
                while (read < body.size) read += input.read(body, read, body.size - read)
                val action = header("SOAPACTION")?.trim('"')?.substringAfter('#')
                val answer = if (action == null) DESCRIPTION else act(action, String(body))
                val bytes = answer.toByteArray()
                client.getOutputStream().apply {
                    write("HTTP/1.1 200 OK\r\nContent-Length: ${bytes.size}\r\n".toByteArray())
                    write("Content-Type: text/xml\r\nConnection: close\r\n\r\n".toByteArray())
                    write(bytes)
                    flush()
                }
            }
        } catch (_: IOException) {
            // The app went away in the middle
        }
    }

    private fun act(action: String, body: String): String {
        if (!action.startsWith("Get")) asked += action
        val values =
            when (action) {
                "SetAVTransportURI" -> {
                    fetch(body.substringAfter("<CurrentURI>").substringBefore("</CurrentURI>"))
                    ""
                }
                "Play" -> {
                    state = "PLAYING"
                    played = System.currentTimeMillis()
                    ""
                }
                "Pause" -> {
                    state = "PAUSED_PLAYBACK"
                    ""
                }
                "Stop" -> {
                    if (played > 0) stopped.countDown()
                    state = "STOPPED"
                    ""
                }
                "GetTransportInfo" -> "<CurrentTransportState>$state</CurrentTransportState>"
                "GetPositionInfo" -> {
                    val seconds = (System.currentTimeMillis() - played) / 1000 % 60
                    "<TrackDuration>0:01:00</TrackDuration>" +
                        "<RelTime>0:00:${seconds.toString().padStart(2, '0')}</RelTime>"
                }
                "GetVolume" -> "<CurrentVolume>$volume</CurrentVolume>"
                else -> ""
            }
        return "<?xml version=\"1.0\"?><s:Envelope " +
            "xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\"><s:Body>" +
            "<u:${action}Response xmlns:u=\"x\">$values</u:${action}Response></s:Body></s:Envelope>"
    }

    private fun fetch(url: String) {
        val connection = URL(url).openConnection() as HttpURLConnection
        connection.setRequestProperty("Range", "bytes=1000-1999")
        status = connection.responseCode
        fetched = connection.inputStream.use { it.readBytes().size.toLong() }
    }

    private companion object {
        const val DESCRIPTION =
            """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device>
            <friendlyName>Pretend TV</friendlyName><UDN>uuid:pretend</UDN><serviceList>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
            <controlURL>/av</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
            <controlURL>/rc</controlURL></service></serviceList></device></root>"""
    }
}
