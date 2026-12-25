package io.github.justsomecmd.savedvideos

import io.github.justsomecmd.savedvideos.library.MyPlaylist
import io.github.justsomecmd.savedvideos.library.MyPlaylists
import io.github.justsomecmd.savedvideos.library.UserData
import io.github.justsomecmd.savedvideos.library.Video
import io.github.justsomecmd.savedvideos.library.VideoKind
import io.github.justsomecmd.savedvideos.library.Watched
import io.github.justsomecmd.savedvideos.library.mergeHistory
import io.github.justsomecmd.savedvideos.library.mergePlaylists
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class UserDataTest {
    private fun video(id: String, channel: String = "UC1") =
        Video(id, channel, "A channel", id, null, null, 100, VideoKind.VIDEO, "$id.mp4", null, emptyList())

    private val a = video("a")
    private val b = video("b")
    private val elsewhere = video("x", "UC2")
    private val known = listOf(a, b).associateBy { it.id }

    private val playlists =
        listOf(
            MyPlaylist("1", "Baking", listOf(b, elsewhere, a), changed = 5),
            MyPlaylist(MyPlaylists.LATER, null, listOf(a), changed = 6),
            MyPlaylist("2", "Of another folder", listOf(elsewhere), changed = 7),
            MyPlaylist("3", "Empty", changed = 8),
        )
    private val history =
        listOf(
            Watched(a, 64_999, 100_000, at = 9),
            Watched(elsewhere, 10_000, 100_000, at = 8),
            Watched(b, 99_000, 100_000, at = 7),
        )

    private fun data() =
        UserData.of(playlists, history, setOf("UC1"), "Later kijken", Instant.ofEpochMilli(1))

    @Test
    fun saysOnlyWhatIsAboutTheFolder() {
        val data = data()
        assertEquals(listOf("Baking", "Later kijken", "Empty"), data.playlists.map { it.name })
        assertEquals(listOf("b", "a"), data.playlists[0].entries.map { it.videoId })
        assertEquals(listOf("a", "b"), data.videos.map { it.videoId })
        assertEquals(listOf(false, true), data.videos.map { it.watched })
        assertEquals(listOf(64.999, 0.0), data.videos.map { it.position })
        assertEquals(setOf("UC1"), data.channelIds)
    }

    @Test
    fun readsBackTheSame() {
        val data = data()
        val text = UserData.write(data)
        assertTrue("\"youtube_id\": \"a\"" in text)
        val read = assertNotNull(UserData.read(text))
        assertEquals(data, read)
        // And taken in on a phone that has nothing, it says the same again
        val again =
            UserData.of(
                mergePlaylists(emptyList(), read.playlists(known)),
                mergeHistory(emptyList(), read.history(known)),
                setOf("UC1"),
                "Later kijken",
                Instant.ofEpochMilli(1),
            )
        assertEquals(data, again)
        assertTrue(read.playlists(known)[1].isLater)
    }

    @Test
    fun aBrokenFileIsNoFile() {
        assertNull(UserData.read(UserData.write(data()).dropLast(20)))
        assertNull(UserData.read(""))
        assertNull(UserData.read("""{"format":"something else","updated":""}"""))
    }

    @Test
    fun whatHappenedLastCounts() {
        val mine = listOf(Watched(a, 50_000, 100_000, at = 3))
        val theirs =
            listOf(Watched(b, 1_000, 100_000, at = 4), Watched(a, 0, 100_000, at = 5, watched = true))
        val merged = mergeHistory(mine, theirs)
        assertEquals(listOf("a", "b"), merged.map { it.video.id })
        assertTrue(merged[0].seen)
        assertEquals(mine, mergeHistory(mine, listOf(Watched(a, 1, 100_000, at = 3))))
    }

    @Test
    fun noVideoGetsLostFromAPlaylistOnTwoPhones() {
        val mine = listOf(MyPlaylist("1", "Old name", listOf(a), changed = 1))
        val theirs =
            listOf(
                MyPlaylist("1", "New name", listOf(b), changed = 2),
                MyPlaylist("2", "Theirs", listOf(a), changed = 1),
            )
        val merged = mergePlaylists(mine, theirs)
        assertEquals(listOf("New name", "Theirs"), merged.map { it.name })
        assertEquals(listOf(b, a), merged[0].videos)
        assertEquals(mine, mergePlaylists(mine, mine))
    }

    @Test
    fun aVideoStaysWatchedWhileItPlaysAgain() {
        assertTrue(Watched(a, 96_000, 100_000, 1).seen)
        val again = Watched(a, 20_000, 100_000, 1, watched = true)
        assertTrue(again.seen && again.underway)
        assertTrue(!Watched(a, 0, 100_000, 1, watched = true).underway)
    }
}
