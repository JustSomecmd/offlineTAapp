package io.github.justsomecmd.savedvideos.library

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

/** How far a video was watched. */
@Serializable
data class Watched(
    val video: Video,
    val positionMs: Long,
    val durationMs: Long,
    val at: Long,
    /** The playlist it was played from, to go on with that too. */
    val playlist: PlaylistKey? = null,
    /** Seen to the end before, or marked by hand. It stays so while it's watched again. */
    val watched: Boolean = false,
) {
    val atEnd: Boolean
        get() = durationMs > 0 && positionMs >= durationMs * 95 / 100

    val seen: Boolean
        get() = watched || atEnd

    /** It was left somewhere on the way. */
    val underway: Boolean
        get() = positionMs > 0 && !atEnd

    val fraction: Float
        get() = if (durationMs > 0) (positionMs.toFloat() / durationMs).coerceIn(0f, 1f) else 0f
}

/**
 * What was watched and how far, newest first. Kept on this phone, and in the export's folder too
 * when [Sharing] is on. Used on the main thread.
 */
class WatchHistory(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("history", Context.MODE_PRIVATE)
    private val serializer = ListSerializer(Watched.serializer())
    private val json = Json { ignoreUnknownKeys = true }
    private val storing = Dispatchers.IO.limitedParallelism(1)

    private val _all = MutableStateFlow(read())
    val all = _all.asStateFlow()

    private fun of(video: Video) = _all.value.firstOrNull { it.video.id == video.id }

    /** Where to start [video]: where it was left, or at the start once it was finished. */
    fun startOf(video: Video): Long = of(video)?.takeIf { it.underway }?.positionMs ?: 0L

    fun save(video: Video, positionMs: Long, durationMs: Long, playlist: PlaylistKey?) {
        // Opened by mistake
        if (durationMs <= 0 || positionMs < 5_000) return
        val seen = of(video)?.seen ?: false
        put(Watched(video, positionMs, durationMs, now(), playlist, watched = seen))
    }

    /** Marks [video] as watched, or as if it never was. Either way it starts at the start. */
    fun mark(video: Video, watched: Boolean) {
        if (watched) put(Watched(video, 0L, video.seconds * 1000, now(), watched = true))
        else set(_all.value.filter { it.video.id != video.id })
    }

    /** Adds what was watched on another phone. */
    fun takeIn(others: List<Watched>) {
        val merged = mergeHistory(_all.value, others)
        if (merged != _all.value) set(merged)
    }

    private fun put(watched: Watched) {
        // Subtitles are only needed to go on with it, and make up most of what's kept
        val kept =
            if (watched.underway) watched
            else watched.copy(video = watched.video.copy(subtitles = emptyList()))
        set(listOf(kept) + _all.value.filter { it.video.id != watched.video.id })
    }

    private fun set(all: List<Watched>) {
        val kept = all.take(MOST)
        _all.value = kept
        scope.launch(storing) {
            prefs.edit().putString(KEY, json.encodeToString(serializer, kept)).apply()
        }
    }

    private fun now() = System.currentTimeMillis()

    private fun read(): List<Watched> =
        try {
            prefs.getString(KEY, null)?.let { json.decodeFromString(serializer, it) }.orEmpty()
        } catch (_: IllegalArgumentException) {
            emptyList()
        }

    private companion object {
        const val KEY = "watched"
        const val MOST = 5_000
    }
}
