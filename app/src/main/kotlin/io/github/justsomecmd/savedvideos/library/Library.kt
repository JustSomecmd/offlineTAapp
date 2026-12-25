package io.github.justsomecmd.savedvideos.library

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

sealed interface LibraryState {
    data object Loading : LibraryState

    /** The app was just installed: a folder has to be picked. */
    data object NoFolder : LibraryState

    /** What was picked has no videos the app knows. */
    data object NothingThere : LibraryState

    /** The folder that was used before can't be read, as with a USB drive that's not plugged in. */
    data object Gone : LibraryState

    data class Ready(val channels: List<Channel>) : LibraryState
}

/** The channels and videos in the folder that was picked. */
class Library(private val context: Context, private val scope: CoroutineScope) {
    private val prefs = context.getSharedPreferences("library", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow<LibraryState>(LibraryState.Loading)
    val state = _state.asStateFlow()

    @Volatile
    var folder: VideoFolder? = null
        private set

    private var loading: Job? = null
    private val videos = ConcurrentHashMap<String, List<Video>>()
    private val reading = Mutex()

    init {
        reload()
    }

    /** Uses the folder [tree] from Android's picker from now on. */
    fun choose(tree: Uri) {
        val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
        val resolver = context.contentResolver
        try {
            resolver.takePersistableUriPermission(
                tree,
                read or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
        } catch (_: SecurityException) {
            // Playing them only takes reading
            try {
                resolver.takePersistableUriPermission(tree, read)
            } catch (e: SecurityException) {
                Log.w(TAG, "The folder can't be kept for next time", e)
            }
        }
        load(tree, picked = true)
    }

    /** Whether Android lets the app write in the folder. It does once the folder was picked for it. */
    fun canWrite(): Boolean =
        context.contentResolver.persistedUriPermissions.any {
            it.uri == folder?.tree && it.isWritePermission
        }

    fun reload() {
        val tree = prefs.getString(KEY_TREE, null)
        if (tree == null) _state.value = LibraryState.NoFolder else load(Uri.parse(tree), false)
    }

    private fun load(tree: Uri, picked: Boolean) {
        loading?.cancel()
        // Without a flash of the loading page when it only looks again
        if (_state.value !is LibraryState.Ready) _state.value = LibraryState.Loading
        loading = scope.launch {
            val found =
                withContext(Dispatchers.IO) {
                    val folder = VideoFolder.find(context, tree) ?: return@withContext null
                    try {
                        folder to channels(folder)
                    } catch (e: IOException) {
                        Log.w(TAG, "The export can't be read", e)
                        null
                    } catch (e: IllegalArgumentException) {
                        Log.w(TAG, "The export can't be read", e)
                        null
                    }
                }
            if (found == null) {
                _state.value = if (picked) LibraryState.NothingThere else LibraryState.Gone
                return@launch
            }
            prefs.edit().putString(KEY_TREE, tree.toString()).apply()
            folder = found.first
            videos.clear()
            _state.value = LibraryState.Ready(found.second)
        }
    }

    private fun channels(folder: VideoFolder): List<Channel> =
        ExportReader.index(folder.open("index.json"))
            .channels
            .map { ExportReader.channel(it, folder.openOrNull("${it.path}/channel.json")) }
            .sortedBy { it.name.lowercase() }

    fun channel(id: String): Channel? =
        (state.value as? LibraryState.Ready)?.channels?.firstOrNull { it.id == id }

    /** The address of a file in the export, for showing or playing it. */
    fun uri(path: String?): Uri? = path?.let { folder?.uri(it) }

    /** The channel's videos, newest first. Empty when they can't be read. */
    suspend fun videos(channel: Channel): List<Video> =
        videos[channel.id]
            ?: reading.withLock {
                videos[channel.id]
                    ?: withContext(Dispatchers.IO) { readVideos(channel) }
                        .sortedByDescending { it.day ?: Long.MIN_VALUE }
                        .also { if (it.isNotEmpty()) videos[channel.id] = it }
            }

    suspend fun allVideos(): List<Video> =
        (state.value as? LibraryState.Ready)?.channels.orEmpty().flatMap { videos(it) }

    private fun readVideos(channel: Channel): List<Video> {
        val folder = folder ?: return emptyList()
        // Reading a big channel from a USB drive takes a while, so it's kept until it's exported
        // again
        val kept = File(context.cacheDir, "videos-${channel.id}-${channel.exported.hashCode()}")
        if (channel.exported != null && kept.exists()) {
            try {
                return ExportReader.readVideos(kept.inputStream())
            } catch (e: Exception) {
                Log.w(TAG, "The kept list can't be read", e)
                kept.delete()
            }
        }
        return try {
            val list = folder.openOrNull("${channel.path}/videos.json")
            if (list != null) {
                val videos = ExportReader.videos(list, channel)
                if (channel.exported != null) keep(videos, channel, kept)
                videos
            } else {
                // The export was stopped before its list was written: every video says for itself
                folder.folders("${channel.path}/videos").mapNotNull { id ->
                    folder.openOrNull("${channel.path}/videos/$id/video.json")?.let {
                        ExportReader.video(it, channel)
                    }
                }
            }
        } catch (e: IOException) {
            Log.w(TAG, "The videos of ${channel.id} can't be read", e)
            emptyList()
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "The videos of ${channel.id} can't be read", e)
            emptyList()
        }
    }

    private fun keep(videos: List<Video>, channel: Channel, file: File) {
        try {
            context.cacheDir
                .listFiles { _, name -> name.startsWith("videos-${channel.id}-") }
                ?.forEach { it.delete() }
            val part = File(file.path + ".part")
            ExportReader.writeVideos(videos, part.outputStream())
            part.renameTo(file)
        } catch (e: IOException) {
            Log.w(TAG, "The list can't be kept", e)
        }
    }

    suspend fun playlists(channel: Channel): List<Playlist> {
        val videos = videos(channel)
        return withContext(Dispatchers.IO) {
            try {
                folder?.openOrNull("${channel.path}/playlists.json")?.let {
                    ExportReader.playlists(it, videos)
                }
            } catch (e: IOException) {
                Log.w(TAG, "The playlists of ${channel.id} can't be read", e)
                null
            } catch (e: IllegalArgumentException) {
                Log.w(TAG, "The playlists of ${channel.id} can't be read", e)
                null
            }
                .orEmpty()
                .sortedBy { it.name.lowercase() }
        }
    }

    suspend fun description(video: Video): String? =
        withContext(Dispatchers.IO) {
            try {
                folder?.openOrNull(video.file.substringBeforeLast('/') + "/video.json")?.let {
                    ExportReader.description(it)
                }
            } catch (_: IOException) {
                null
            } catch (_: IllegalArgumentException) {
                null
            }
        }

    private companion object {
        const val TAG = "Library"
        const val KEY_TREE = "tree"
    }
}
