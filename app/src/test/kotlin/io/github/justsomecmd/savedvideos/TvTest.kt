package io.github.justsomecmd.savedvideos

import io.github.justsomecmd.savedvideos.tv.CastTv
import io.github.justsomecmd.savedvideos.tv.DlnaException
import io.github.justsomecmd.savedvideos.tv.DlnaFinder
import io.github.justsomecmd.savedvideos.tv.DlnaRemote
import io.github.justsomecmd.savedvideos.tv.FileServer
import io.github.justsomecmd.savedvideos.tv.ServedFile
import io.github.justsomecmd.savedvideos.tv.Tvs
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URL
import java.util.Collections
import kotlin.concurrent.thread
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TvTest {
    private val here = InetAddress.getByName("127.0.0.1")
    private val server = FileServer()
    private val tv = PretendTv()

    @AfterTest
    fun stop() {
        server.close()
        tv.socket.close()
    }

    private val bytes = ByteArray(300_000) { (it * 7).toByte() }

    private fun shared(): String {
        val file =
            ServedFile("video/mp4", bytes.size.toLong()) { from ->
                bytes.inputStream().also { it.skip(from) }
            }
        return server.url(here, server.share(file, "mp4"))
    }

    private fun ask(url: String, range: String? = null, method: String = "GET") =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            range?.let { setRequestProperty("Range", it) }
        }

    @Test
    fun givesTheWholeFileOrPartOfIt() {
        val url = shared()
        val whole = ask(url)
        assertEquals(200, whole.responseCode)
        assertEquals("video/mp4", whole.contentType)
        assertContentEquals(bytes, whole.inputStream.readBytes())

        val rest = ask(url, "bytes=299990-")
        assertEquals(206, rest.responseCode)
        assertEquals("bytes 299990-299999/300000", rest.getHeaderField("Content-Range"))
        assertContentEquals(bytes.copyOfRange(299_990, 300_000), rest.inputStream.readBytes())

        assertContentEquals(
            bytes.copyOfRange(5, 10),
            ask(url, "bytes=5-9").inputStream.readBytes(),
        )
        assertContentEquals(
            bytes.copyOfRange(299_997, 300_000),
            ask(url, "bytes=-3").inputStream.readBytes(),
        )
        assertEquals(416, ask(url, "bytes=300000-").responseCode)
        assertEquals(300_000, ask(url, method = "HEAD").contentLength)
        assertEquals("*", ask(url).getHeaderField("Access-Control-Allow-Origin"))
    }

    @Test
    fun givesNothingThatIsNotSharedAnyMore() {
        val url = shared()
        assertEquals(404, ask("http://127.0.0.1:${server.port}/video.mp4").responseCode)
        server.forgetAll()
        assertEquals(404, ask(url).responseCode)
    }

    @Test
    fun findsWhereATvIs() {
        val answer = "HTTP/1.1 200 OK\r\nST: x\r\nLocation: http://10.0.0.5:80/d.xml\r\n\r\n"
        assertEquals("http://10.0.0.5:80/d.xml", DlnaFinder.location(answer))
    }

    @Test
    fun tellsATvWhatToDo() {
        val found = assertNotNull(DlnaFinder.describe(tv.location))
        assertEquals("Living room <TV>", found.name)
        assertEquals("uuid:1", found.id)
        val remote = DlnaRemote(found)
        tv.asked.clear()

        remote.load("http://phone/v.mp4?a&b", "video/mp4", "Cats & dogs", null)
        remote.play()
        remote.seek(3_723_000)
        assertEquals("PLAYING", remote.state())
        assertEquals(DlnaRemote.Position(65_000, 3_600_000), remote.position())
        remote.setVolume(140)

        val uri = tv.asked[0]
        assertEquals("urn:schemas-upnp-org:service:AVTransport:1#SetAVTransportURI", uri.action)
        assertTrue("<CurrentURI>http://phone/v.mp4?a&amp;b</CurrentURI>" in uri.body)
        // The details are XML inside XML
        assertTrue("&lt;dc:title&gt;Cats &amp;amp; dogs&lt;/dc:title&gt;" in uri.body)
        assertTrue("<Speed>1</Speed>" in tv.asked[1].body)
        assertTrue("<Target>1:02:03</Target>" in tv.asked[2].body)
        assertTrue("<DesiredVolume>100</DesiredVolume>" in tv.asked[5].body)

        tv.refuse = true
        assertFailsWith<DlnaException> { remote.pause() }
    }

    @Test
    fun leavesOutWhatOnlyPlaysSound() {
        // Sonos says it plays anything over its own protocol
        tv.plays = "http-get:*:audio/mpeg:*,x-rincon:*:*:*,http-get:*:application/ogg:*"
        assertNull(DlnaFinder.describe(tv.location))
        assertFalse("InstanceID" in tv.asked[0].body)

        tv.plays = "http-get:*:audio/mpeg:*,http-get:*:video/mp4:DLNA.ORG_PN=AVC_MP4_MP_SD"
        assertNotNull(DlnaFinder.describe(tv.location))
        tv.plays = "http-get:*:*:*"
        assertNotNull(DlnaFinder.describe(tv.location))
        // One that doesn't say may well play video
        tv.plays = ""
        assertNotNull(DlnaFinder.describe(tv.location))
    }

    @Test
    fun aTvThatCanBeReachedBothWaysIsThereOnce() {
        val other = DlnaFinder.describe(tv.location)!!
        val both = Tvs.merge(listOf(CastTv("1", "Living room", here)), listOf(other))
        assertEquals(1, both.size)
        assertEquals(other, both[0].dlna)
        assertEquals(2, Tvs.merge(listOf(CastTv("1", "Kitchen", null)), listOf(other)).size)
    }

    /** Answers like a TV. */
    private class PretendTv {
        class Asked(val action: String, val body: String)

        val socket = ServerSocket(0)
        val asked: MutableList<Asked> = Collections.synchronizedList(mutableListOf())
        var refuse = false
        var plays = "http-get:*:video/mp4:*"
        val location = "http://127.0.0.1:${socket.localPort}/description.xml"

        init {
            thread(isDaemon = true) {
                while (true) {
                    try {
                        socket.accept().use { client ->
                            val input = client.getInputStream()
                            val head = StringBuilder()
                            while (!head.endsWith("\r\n\r\n")) head.append(input.read().toChar())
                            val lines = head.lines()
                            fun header(name: String) =
                                lines
                                    .firstOrNull { it.startsWith("$name:", ignoreCase = true) }
                                    ?.substringAfter(':')
                                    ?.trim()
                            val size = header("Content-Length")?.toInt() ?: 0
                            val body = input.readNBytes(size).decodeToString()
                            val action = header("SOAPACTION")?.trim('"')
                            if (action != null) asked += Asked(action, body)
                            val answer = answer(action)
                            val status = if (refuse) "500 Internal Server Error" else "200 OK"
                            client
                                .getOutputStream()
                                .write(
                                    ("HTTP/1.1 $status\r\nContent-Length: ${answer.length}\r\n" +
                                            "Connection: close\r\n\r\n$answer")
                                        .toByteArray()
                                )
                        }
                    } catch (_: IOException) {
                        if (socket.isClosed) return@thread
                    }
                }
            }
        }

        private fun answer(action: String?): String {
            if (action == null) return DESCRIPTION
            val name = action.substringAfter('#')
            val values =
                when (name) {
                    "GetProtocolInfo" -> "<Source></Source><Sink>$plays</Sink>"
                    "GetTransportInfo" ->
                        "<CurrentTransportState>PLAYING</CurrentTransportState>"
                    "GetPositionInfo" ->
                        "<TrackDuration>1:00:00</TrackDuration><RelTime>0:01:05.250</RelTime>"
                    else -> ""
                }
            return "<?xml version=\"1.0\"?><s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\">" +
                "<s:Body><u:${name}Response xmlns:u=\"${action.substringBefore('#')}\">$values" +
                "</u:${name}Response></s:Body></s:Envelope>"
        }
    }

    private companion object {
        const val DESCRIPTION =
            """<?xml version="1.0"?><root xmlns="urn:schemas-upnp-org:device-1-0"><device>
            <deviceType>urn:schemas-upnp-org:device:MediaRenderer:1</deviceType>
            <friendlyName>Living room &lt;TV&gt;</friendlyName><UDN>uuid:1</UDN><serviceList>
            <service><serviceType>urn:schemas-upnp-org:service:ConnectionManager:1</serviceType>
            <controlURL>/cm</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:RenderingControl:1</serviceType>
            <controlURL>/rc</controlURL></service>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
            <controlURL>control/av</controlURL></service></serviceList></device></root>"""
    }
}
