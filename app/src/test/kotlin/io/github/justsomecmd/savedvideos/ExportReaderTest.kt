package io.github.justsomecmd.savedvideos

import io.github.justsomecmd.savedvideos.library.Channel
import io.github.justsomecmd.savedvideos.library.ExportReader
import io.github.justsomecmd.savedvideos.library.VideoKind
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ExportReaderTest {
    private val channel = Channel("UC1", "A channel", "channels/UC1", "2026", 2, null, null)

    private val videos =
        """
        [
        {"youtube_id":"a","title":"First","published":"2021-03-03T00:00:00+00:00","vid_type":"videos",
         "tags":["x"],"stats":{"view_count":1200,"like_count":3},"player":{"duration":61,"watched":true},
         "export":{"media":"videos/a/video.mp4","media_bytes":5,"thumbnail":"videos/a/thumb.jpg",
          "subtitles":[{"lang":"en","name":"English (auto)","source":"auto","file":"videos/a/subtitle.en.auto.vtt"},
                       {"lang":"en","name":"English","source":"user","file":"videos/a/subtitle.en.user.vtt"},
                       {"lang":"de","name":null,"source":"user","file":null}]}},
        {"youtube_id":"b","title":"Gone","export":{"media":null,"thumbnail":null,"subtitles":[]}},
        {"youtube_id":"c","title":"Short","published":null,"vid_type":"shorts","stats":{"view_count":null},
         "player":{"duration":12},"export":{"media":"videos/c/video.mp4","thumbnail":null,"subtitles":[]}}
        ]
        """

    @Test
    fun readsWhatTheAppShows() {
        val read = ExportReader.videos(videos.byteInputStream(), channel)

        assertEquals(listOf("a", "c"), read.map { it.id })
        val first = read[0]
        assertEquals(LocalDate.of(2021, 3, 3), first.date)
        assertEquals(1200, first.views)
        assertEquals(61, first.seconds)
        assertEquals("channels/UC1/videos/a/video.mp4", first.file)
        assertEquals("channels/UC1/videos/a/thumb.jpg", first.picture)
        // One for each language, the uploader's own first
        assertEquals(listOf("English"), first.subtitles.map { it.name })
        assertEquals(VideoKind.SHORT, read[1].kind)
        assertNull(read[1].date)
        assertNull(read[1].views)
    }

    @Test
    fun keptVideosReadBackTheSame() {
        val read = ExportReader.videos(videos.byteInputStream(), channel)
        val kept = ByteArrayOutputStream().also { ExportReader.writeVideos(read, it) }
        assertEquals(read, ExportReader.readVideos(kept.toByteArray().inputStream()))
    }

    @Test
    fun playlistsHaveOnlyVideosThatAreHere() {
        val read = ExportReader.videos(videos.byteInputStream(), channel)
        val playlists =
            """
            [{"playlist_id":"p","playlist_name":"Best","playlist_entries":[{"youtube_id":"c"},{"youtube_id":"b"},{"youtube_id":"a"}]},
             {"playlist_id":"q","playlist_name":"Elsewhere","playlist_entries":[{"youtube_id":"z"}]}]
            """
        val found = ExportReader.playlists(playlists.byteInputStream(), read)
        assertEquals(listOf("Best"), found.map { it.name })
        assertEquals(listOf("c", "a"), found[0].videos.map { it.id })
    }

    @Test
    fun anythingElseIsNotAnExport() {
        assertFailsWith<IllegalArgumentException> {
            ExportReader.index("""{"channels":[]}""".byteInputStream())
        }
        assertFailsWith<IllegalArgumentException> { ExportReader.index("hello".byteInputStream()) }
    }
}
