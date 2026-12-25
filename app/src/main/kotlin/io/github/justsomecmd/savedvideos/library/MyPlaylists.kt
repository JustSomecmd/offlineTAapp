package io.github.justsomecmd.savedvideos.library

import android.content.Context
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** A playlist made in the app. [name] is null for Watch later, which is called that in any language. */
@Serializable
data class MyPlaylist(val id: String, val name: String?, val videos: List<Video> = emptyList()) {
    val isLater: Boolean
        get() = id == MyPlaylists.LATER

    operator fun contains(video: Video): Boolean = videos.any { it.id == video.id }
}

/**
 * The playlists made in the app, the one changed last first. Only kept on this phone: the export is
 * never written to. They hold what the lists show of a video, so they stay whole while its drive is
 * away.
 */
class MyPlaylists(context: Context) {
    private val prefs = context.getSharedPreferences("playlists", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(MyPlaylist.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    private val _all = MutableStateFlow(read())
    val all = _all.asStateFlow()

    fun create(name: String, video: Video? = null) {
        val made = MyPlaylist(UUID.randomUUID().toString(), name.trim(), listOfNotNull(video))
        save(listOf(made) + _all.value)
    }

    fun rename(id: String, name: String) = change(id) { it.copy(name = name.trim()) }

    fun delete(id: String) = save(_all.value.filter { it.id != id })

    /** Puts [video] at the end of the playlist, or takes it out. Watch later is made when needed. */
    fun set(id: String, video: Video, inside: Boolean) {
        val known = _all.value.firstOrNull { it.id == id }
        val playlist = known ?: if (id == LATER && inside) MyPlaylist(LATER, null) else return
        val without = playlist.videos.filter { it.id != video.id }
        val changed = playlist.copy(videos = if (inside) without + video else without)
        save(listOf(changed) + _all.value.filter { it.id != id })
    }

    /** Puts the videos in the order of [ids]. Any that it leaves out keep to the end. */
    fun reorder(id: String, ids: List<String>) = change(id) { playlist ->
        val byId = playlist.videos.associateBy { it.id }
        val first = ids.mapNotNull(byId::get)
        playlist.copy(videos = first + playlist.videos.filter { it.id !in ids })
    }

    private fun change(id: String, action: (MyPlaylist) -> MyPlaylist) =
        save(_all.value.map { if (it.id == id) action(it) else it })

    private fun save(playlists: List<MyPlaylist>) {
        _all.value = playlists
        prefs.edit().putString(KEY, json.encodeToString(serializer, playlists)).apply()
    }

    private fun read(): List<MyPlaylist> =
        try {
            prefs.getString(KEY, null)?.let { json.decodeFromString(serializer, it) }.orEmpty()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }

    companion object {
        const val LATER = "later"
        private const val KEY = "playlists"
    }
}
