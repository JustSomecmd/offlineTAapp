package io.github.justsomecmd.savedvideos.library

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** How far a video was watched on this phone. */
@Serializable
data class Watched(
    val video: Video,
    val positionMs: Long,
    val durationMs: Long,
    val at: Long,
    /** The playlist it was played from, to go on with that too. */
    val playlist: PlaylistKey? = null,
) {
    val finished: Boolean
        get() = durationMs > 0 && positionMs >= durationMs * 95 / 100

    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/** What was watched and how far, newest first. Only kept on this phone. */
class WatchHistory(context: Context) {
    private val prefs = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(Watched.serializer())
    private val json = Json { ignoreUnknownKeys = true }

    private val _all = MutableStateFlow(read())
    val all = _all.asStateFlow()

    /** Where to start [video]: where it was left, or at the start once it was finished. */
    fun startOf(video: Video): Long =
        all.value.firstOrNull { it.video.id == video.id }?.takeIf { !it.finished }?.positionMs ?: 0L

    fun save(video: Video, positionMs: Long, durationMs: Long, playlist: PlaylistKey?) {
        // Opened by mistake
        if (durationMs <= 0 || positionMs < 5_000) return
        val watched = Watched(video, positionMs, durationMs, System.currentTimeMillis(), playlist)
        _all.value = (listOf(watched) + _all.value.filter { it.video.id != video.id }).take(MOST)
        prefs.edit().putString(KEY, json.encodeToString(serializer, _all.value)).apply()
    }

    private fun read(): List<Watched> =
        try {
            prefs.getString(KEY, null)?.let { json.decodeFromString(serializer, it) }.orEmpty()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }

    private companion object {
        const val KEY = "watched"
        const val MOST = 500
    }
}
