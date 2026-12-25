package io.github.justsomecmd.savedvideos.library

import android.content.Context
import android.util.Log
import io.github.justsomecmd.savedvideos.R
import java.io.IOException
import java.time.Instant
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Keeps [UserData] in the export's folder up to date, when that's turned on in the settings. The
 * app itself goes by what it keeps on the phone: from the file it only takes in what another phone
 * wrote there, or this one before it was installed again. Used on the main thread.
 */
class Sharing(
    private val context: Context,
    private val library: Library,
    private val history: WatchHistory,
    private val playlists: MyPlaylists,
    private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("sharing", Context.MODE_PRIVATE)
    private val _on = MutableStateFlow(prefs.getBoolean(KEY_ON, false))
    val on = _on.asStateFlow()

    /** The folder couldn't be written to the last time. */
    private val _failed = MutableStateFlow(false)
    val failed = _failed.asStateFlow()

    private var planned: Job? = null
    private var plannedAt = Long.MAX_VALUE
    private val writing = Mutex()

    init {
        scope.launch {
            library.state.collect { if (it is LibraryState.Ready) plan(0) }
        }
        scope.launch {
            var before = playlists.all.value
            playlists.all.collect {
                if (it !== before) plan(SOON_MS)
                before = it
            }
        }
        scope.launch {
            var before = history.all.value
            history.all.collect { now ->
                val last = now.firstOrNull()
                val same =
                    now.size == before.size &&
                        last?.video?.id == before.firstOrNull()?.video?.id &&
                        last?.seen == before.firstOrNull()?.seen
                // How far a video is changes all the time while it plays, and drives wear out
                if (now !== before) plan(if (same) WHILE_PLAYING_MS else SOON_MS)
                before = now
            }
        }
    }

    fun turn(on: Boolean) {
        _on.value = on
        _failed.value = false
        prefs.edit().putBoolean(KEY_ON, on).apply()
        look()
    }

    /** Sees whether another phone wrote something, and brings the file up to date. */
    fun look() = plan(SOON_MS)

    /** Writes what's still waiting to be, as the app is left and the drive may be taken out. */
    fun flush() {
        if (planned?.isActive == true) plan(0)
    }

    private fun plan(inMs: Long) {
        if (!_on.value) return
        val at = System.currentTimeMillis() + inMs
        if (planned?.isActive == true && plannedAt <= at) return
        planned?.cancel()
        plannedAt = at
        // Never right away, as it has to be known here before it starts
        planned = scope.launch(Dispatchers.Main) {
            delay(inMs)
            // From here on it isn't stopped halfway any more, and new changes plan their own
            planned = null
            sync()
        }
    }

    private suspend fun sync() = writing.withLock {
        val folder = library.folder ?: return@withLock
        val channels = (library.state.value as? LibraryState.Ready)?.channels ?: return@withLock
        val there =
            withContext(Dispatchers.IO) { folder.readText(UserData.FILE)?.let(UserData::read) }
        if (there != null && there.updated != prefs.getString(KEY_WRITTEN, null)) {
            val known =
                channels
                    .filter { it.id in there.channelIds }
                    .flatMap { library.videos(it) }
                    .associateBy { it.id }
            history.takeIn(there.history(known))
            playlists.takeIn(there.playlists(known))
        }
        val data =
            UserData.of(
                playlists = playlists.all.value,
                history = history.all.value,
                here = channels.map { it.id }.toSet(),
                laterName = context.getString(R.string.watch_later),
                now = Instant.now(),
            )
        if (there != null && there.copy(updated = data.updated) == data) {
            prefs.edit().putString(KEY_WRITTEN, there.updated).apply()
            _failed.value = false
            return@withLock
        }
        val written =
            withContext(Dispatchers.IO) {
                try {
                    folder.writeText(UserData.FILE, UserData.write(data))
                    true
                } catch (e: IOException) {
                    Log.w(TAG, "The playlists can't be written to the folder", e)
                    false
                }
            }
        if (written) prefs.edit().putString(KEY_WRITTEN, data.updated).apply()
        _failed.value = !written
    }

    private companion object {
        const val TAG = "Sharing"
        const val KEY_ON = "on"
        const val KEY_WRITTEN = "written"
        const val SOON_MS = 1_500L
        const val WHILE_PLAYING_MS = 60_000L
    }
}
