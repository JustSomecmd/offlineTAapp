package io.github.justsomecmd.savedvideos

import android.content.Context
import android.net.Uri
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import io.github.justsomecmd.savedvideos.library.Library
import io.github.justsomecmd.savedvideos.library.PlaylistKey
import io.github.justsomecmd.savedvideos.library.Subtitle
import io.github.justsomecmd.savedvideos.library.Video
import io.github.justsomecmd.savedvideos.library.WatchHistory
import io.github.justsomecmd.savedvideos.tv.FileServer
import io.github.justsomecmd.savedvideos.tv.PlayStatus
import io.github.justsomecmd.savedvideos.tv.ServedFile
import io.github.justsomecmd.savedvideos.tv.TvConnection
import io.github.justsomecmd.savedvideos.tv.TvLink
import io.github.justsomecmd.savedvideos.tv.TvService
import io.github.justsomecmd.savedvideos.tv.TvVideo
import io.github.justsomecmd.savedvideos.tv.Tvs
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Plays one video at a time: on the phone, or on the TV while one is connected. The pages only know
 * this, so both look and work the same. Used on the main thread.
 */
class Playback(
    private val context: Context,
    private val library: Library,
    private val history: WatchHistory,
    private val tvs: Tvs,
    private val scope: CoroutineScope,
) {
    private val prefs = context.getSharedPreferences("playback", Context.MODE_PRIVATE)
    private val server by lazy { FileServer() }

    var video by mutableStateOf<Video?>(null)
        private set

    /** What comes after [video] in the list it was picked from. */
    var next by mutableStateOf<List<Video>>(emptyList())
        private set

    /** The playlist it plays from, if it does. Its videos follow each other by themselves. */
    var playlist by mutableStateOf<PlaylistKey?>(null)
        private set

    /** The subtitles that show, or null for none. The language is kept for the next videos. */
    var subtitle by mutableStateOf<Subtitle?>(null)
        private set

    /** The TV it plays on, or null for the phone. */
    var tv by mutableStateOf<TvLink?>(null)
        private set

    /** Taller than it's wide, so it fills the screen upright. */
    var upright by mutableStateOf(false)
        private set

    private val _status = MutableStateFlow(PlayStatus())
    val status = _status.asStateFlow()

    private var loadingOnTv: Job? = null
    private var savedAt = 0L

    /** It was marked by hand as it played, which how far it is shouldn't undo. */
    private var settled = false

    /** Where it will start on the TV, until the TV has been told of it. */
    private var forTv: Long? = null
    private var failed = false

    val player: ExoPlayer =
        ExoPlayer.Builder(context)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                    .build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setSeekBackIncrementMs(SKIP_MS)
            .setSeekForwardIncrementMs(SKIP_MS)
            .build()

    init {
        player.addListener(
            object : Player.Listener {
                override fun onPlayerError(error: PlaybackException) {
                    Log.w(TAG, "The video can't be played", error)
                    failed = true
                    // The drive it's on may have been taken out
                    if (generateSequence<Throwable>(error) { it.cause }
                            .any { it is FileNotFoundException }
                    ) {
                        library.reload()
                    }
                }

                override fun onVideoSizeChanged(size: VideoSize) {
                    if (size.height > 0) upright = size.height > size.width
                }

                override fun onEvents(player: Player, events: Player.Events) = update()
            }
        )
        scope.launch {
            while (true) {
                update()
                delay(300)
            }
        }
        scope.launch { tvs.connection.collect(::follow) }
    }

    /**
     * Plays the first of [list], from where it was left, with the others to go on with after it.
     * They're from [playlist] when that's given.
     */
    fun open(list: List<Video>, playlist: PlaylistKey?) {
        val video = list.firstOrNull() ?: return
        next = list.drop(1)
        this.playlist = playlist
        if (video.id == this.video?.id && !_status.value.ended && !_status.value.failed) {
            // Still there from before, as after looking at another page
            if (tv == null) player.play()
            return
        }
        save()
        this.video = video
        val language = prefs.getString(KEY_SUBTITLES, null)
        subtitle = video.subtitles.firstOrNull { it.language == language }
        start(history.startOf(video))
    }

    private fun start(positionMs: Long) {
        val video = video ?: return
        failed = false
        settled = false
        savedAt = System.currentTimeMillis()
        val tv = tv
        if (tv != null) playOnTv(tv, video, positionMs) else playHere(video, positionMs, true)
    }

    private fun playHere(video: Video, positionMs: Long, play: Boolean) {
        val file = library.uri(video.file) ?: return
        upright = false
        val item =
            MediaItem.Builder()
                .setUri(file)
                .setSubtitleConfigurations(
                    video.subtitles.mapNotNull { subtitle ->
                        library.uri(subtitle.file)?.let {
                            MediaItem.SubtitleConfiguration.Builder(it)
                                .setMimeType(MimeTypes.TEXT_VTT)
                                .setLanguage(subtitle.language)
                                .build()
                        }
                    }
                )
                .build()
        showSubtitles()
        player.setMediaItem(item, positionMs)
        player.playWhenReady = play
        player.prepare()
    }

    private fun showSubtitles() {
        player.trackSelectionParameters =
            player.trackSelectionParameters
                .buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, subtitle == null)
                .setPreferredTextLanguage(subtitle?.language)
                .build()
    }

    fun choose(subtitle: Subtitle?) {
        this.subtitle = subtitle
        prefs.edit().putString(KEY_SUBTITLES, subtitle?.language).apply()
        val tv = tv
        val video = video
        if (tv == null) showSubtitles()
        else if (video != null) playOnTv(tv, video, _status.value.positionMs)
    }

    fun playOrPause() {
        val status = _status.value
        val tv = tv
        when {
            status.ended || status.failed -> start(if (status.ended) 0L else status.positionMs)
            tv != null -> if (status.playing) tv.pause() else tv.play()
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }

    fun pause() {
        val tv = tv
        if (tv != null) tv.pause() else player.pause()
    }

    fun seek(positionMs: Long) {
        settled = false
        val end = _status.value.durationMs
        val to = positionMs.coerceIn(0L, if (end > 0) end else Long.MAX_VALUE)
        val tv = tv
        if (tv == null) player.seekTo(to)
        else if (_status.value.ended) start(to)
        else tv.seek(to)
        update()
    }

    fun skip(byMs: Long) = seek(_status.value.positionMs + byMs)

    /** Marks any video as watched or not, also the one that's playing. */
    fun mark(video: Video, watched: Boolean) {
        history.mark(video, watched)
        if (video.id == this.video?.id) {
            val status = _status.value
            settled = watched || status.ended || status.positionMs >= status.durationMs * 95 / 100
        }
    }

    /** Leaves the video. On a TV it plays on. */
    fun leave() {
        if (tv != null) return
        save()
        player.stop()
        player.clearMediaItems()
        video = null
        next = emptyList()
        playlist = null
    }

    /** The app isn't on screen any more: on the phone the video waits for it to be back. */
    fun hidden() {
        if (tv == null) player.pause()
        save()
    }

    private fun update() {
        val tv = tv
        val forTv = forTv
        _status.value =
            if (tv != null && forTv != null) {
                PlayStatus(forTv, (video?.seconds ?: 0L) * 1000, playing = true, waiting = true)
            } else tv?.status?.value
                ?: PlayStatus(
                    positionMs = player.currentPosition.coerceAtLeast(0L),
                    durationMs =
                        player.duration.takeIf { it != C.TIME_UNSET }
                            ?: ((video?.seconds ?: 0L) * 1000),
                    playing =
                        player.playWhenReady &&
                            player.playbackState != Player.STATE_ENDED &&
                            !failed,
                    waiting = player.playbackState == Player.STATE_BUFFERING,
                    ended = player.playbackState == Player.STATE_ENDED,
                    failed = failed,
                )
        val now = System.currentTimeMillis()
        if (_status.value.ended || (_status.value.playing && now - savedAt > SAVE_EVERY_MS)) save()
        // A playlist goes on by itself, also on the TV with the phone put away
        if (_status.value.ended && playlist != null && next.isNotEmpty()) open(next, playlist)
    }

    private fun save() {
        val video = video ?: return
        val status = _status.value
        savedAt = System.currentTimeMillis()
        if (settled || status.failed || status.waiting) return
        val kept = history.all.value.firstOrNull()
        if (kept?.video?.id == video.id && kept.positionMs == status.positionMs) return
        history.save(video, status.positionMs, status.durationMs, playlist)
    }

    // The TV

    private fun follow(connection: TvConnection) {
        val link = (connection as? TvConnection.Connected)?.link
        if (link === tv) return
        val before = _status.value
        save()
        if (link != null) {
            player.pause()
            tv = link
            TvService.start(context)
            video?.let { playOnTv(link, it, if (before.ended) 0L else before.positionMs) }
        } else {
            loadingOnTv?.cancel()
            forTv = null
            tv = null
            TvService.stop(context)
            server.forgetAll()
            // Ready to go on with on the phone, where the TV was
            video?.let { playHere(it, if (before.ended) 0L else before.positionMs, play = false) }
        }
        update()
    }

    private fun playOnTv(tv: TvLink, video: Video, positionMs: Long) {
        loadingOnTv?.cancel()
        forTv = positionMs
        val subtitle = subtitle
        loadingOnTv = scope.launch {
            val shared =
                withContext(Dispatchers.IO) {
                    try {
                        share(tv, video, subtitle)
                    } catch (e: IOException) {
                        Log.w(TAG, "The video can't be given to the TV", e)
                        null
                    } catch (e: SecurityException) {
                        Log.w(TAG, "The video can't be given to the TV", e)
                        null
                    }
                }
            if (shared != null) tv.load(shared, positionMs) else library.reload()
            forTv = null
        }
    }

    private fun share(tv: TvLink, video: Video, subtitle: Subtitle?): TvVideo {
        server.forgetAll()
        val here = Tvs.addressTowards(tv.address ?: throw IOException("The TV has no address"))
        fun url(path: String, type: String): String {
            val uri = library.uri(path) ?: throw FileNotFoundException(path)
            val ending = path.substringAfterLast('.')
            return server.url(here, server.share(served(uri, type), ending))
        }
        val type = typeOf(video.file) ?: "video/mp4"
        return TvVideo(
            url = url(video.file, type),
            type = type,
            title = video.title,
            channel = video.channelName,
            picture =
                video.picture?.let {
                    try {
                        url(it, typeOf(it) ?: "image/jpeg")
                    } catch (_: IOException) {
                        null
                    }
                },
            durationMs = video.seconds * 1000,
            subtitles =
                subtitle?.let {
                    try {
                        url(it.file, "text/vtt; charset=utf-8")
                    } catch (_: IOException) {
                        null
                    }
                },
            subtitlesLanguage = subtitle?.language,
        )
    }

    private fun served(uri: Uri, type: String): ServedFile {
        val resolver = context.contentResolver
        val size =
            resolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
                ?: throw FileNotFoundException(uri.toString())
        return ServedFile(type, size) { from ->
            val file =
                resolver.openFileDescriptor(uri, "r")
                    ?: throw FileNotFoundException(uri.toString())
            object : FileInputStream(file.fileDescriptor) {
                    override fun close() {
                        super.close()
                        file.close()
                    }
                }
                .apply { channel.position(from) }
        }
    }

    private fun typeOf(path: String): String? =
        MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(path.substringAfterLast('.').lowercase())

    companion object {
        private const val TAG = "Playback"
        private const val KEY_SUBTITLES = "subtitles"
        private const val SAVE_EVERY_MS = 5_000L

        /** How far the skip buttons go. */
        const val SKIP_MS = 10_000L
    }
}
