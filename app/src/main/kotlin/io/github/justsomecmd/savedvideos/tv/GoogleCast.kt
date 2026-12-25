package io.github.justsomecmd.savedvideos.tv

import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastDevice
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.MediaInfo
import com.google.android.gms.cast.MediaLoadRequestData
import com.google.android.gms.cast.MediaMetadata
import com.google.android.gms.cast.MediaSeekOptions
import com.google.android.gms.cast.MediaStatus
import com.google.android.gms.cast.MediaTrack
import com.google.android.gms.cast.framework.CastContext
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.CastSession
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionManagerListener
import com.google.android.gms.cast.framework.SessionProvider
import com.google.android.gms.cast.framework.media.CastMediaOptions
import com.google.android.gms.cast.framework.media.RemoteMediaClient
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.common.images.WebImage
import java.net.InetAddress
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull

/** Found by the Cast library through the manifest. */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder()
            .setReceiverApplicationId(
                CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
            )
            .setStopReceiverApplicationWhenEndingSession(true)
            // The TV gets its video from the app, so without the app there's nothing to resume
            .setResumeSavedSession(false)
            .setEnableReconnectionService(false)
            // The app has its own notification, the same for every kind of TV
            .setCastMediaOptions(
                CastMediaOptions.Builder()
                    .setNotificationOptions(null)
                    .setMediaSessionEnabled(false)
                    .build()
            )
            .build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/** A Chromecast, or a TV with Google Cast in it. */
class CastTv(val id: String, val name: String, val address: InetAddress?)

/**
 * TVs that take Google Cast, on phones with Google's services. The TV itself needs the internet for
 * it, as it loads Google's player.
 */
class GoogleCast(private val context: Context, private val scope: CoroutineScope) {
    private var cast: CastContext? = null
    private var looking = false
    private val router by lazy { MediaRouter.getInstance(context) }
    private val selector by lazy {
        MediaRouteSelector.Builder()
            .addControlCategory(
                CastMediaControlIntent.categoryForCast(
                    CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID
                )
            )
            .build()
    }

    private val _tvs = MutableStateFlow<List<CastTv>>(emptyList())
    val tvs = _tvs.asStateFlow()

    /** Called when the TV ends it, or the connection is lost. */
    var onEnded: () -> Unit = {}

    private val sessions =
        object : SessionManagerListener<CastSession> {
            override fun onSessionStarting(session: CastSession) = Unit

            override fun onSessionStarted(session: CastSession, sessionId: String) {
                waiting?.invoke(session)
            }

            override fun onSessionStartFailed(session: CastSession, error: Int) {
                Log.w(TAG, "The TV can't be connected to: $error")
                waiting?.invoke(null)
            }

            override fun onSessionEnding(session: CastSession) = Unit

            override fun onSessionEnded(session: CastSession, error: Int) = onEnded()

            override fun onSessionResuming(session: CastSession, sessionId: String) = Unit

            override fun onSessionResumed(session: CastSession, wasSuspended: Boolean) = Unit

            override fun onSessionResumeFailed(session: CastSession, error: Int) = onEnded()

            override fun onSessionSuspended(session: CastSession, reason: Int) = Unit
        }
    private var waiting: ((CastSession?) -> Unit)? = null

    private val routes =
        object : MediaRouter.Callback() {
            override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = list()

            override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = list()

            override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = list()
        }

    init {
        try {
            val google = GoogleApiAvailabilityLight.getInstance()
            if (google.isGooglePlayServicesAvailable(context) == ConnectionResult.SUCCESS) {
                CastContext.getSharedInstance(context, Executors.newSingleThreadExecutor())
                    .addOnSuccessListener { ready ->
                        cast = ready
                        ready.sessionManager.addSessionManagerListener(
                            sessions,
                            CastSession::class.java,
                        )
                        if (looking) look()
                    }
                    .addOnFailureListener { Log.w(TAG, "No Google Cast on this phone", it) }
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "No Google Cast on this phone", e)
        }
    }

    fun startLooking() {
        looking = true
        look()
    }

    private fun look() {
        if (cast == null) return
        router.addCallback(selector, routes, MediaRouter.CALLBACK_FLAG_PERFORM_ACTIVE_SCAN)
        list()
    }

    fun stopLooking() {
        looking = false
        if (cast != null) router.removeCallback(routes)
    }

    private fun castRoutes(): List<MediaRouter.RouteInfo> {
        if (cast == null) return emptyList()
        return router.routes.filter {
            it.isEnabled &&
                !it.isDefaultOrBluetooth &&
                it.matchesSelector(selector) &&
                // Speakers take Google Cast too, as do groups of them
                CastDevice.getFromBundle(it.extras)
                    ?.hasCapability(CastDevice.CAPABILITY_VIDEO_OUT) != false
        }
    }

    private fun list() {
        _tvs.value = castRoutes().map { route ->
            CastTv(route.id, route.name, CastDevice.getFromBundle(route.extras)?.inetAddress)
        }
    }

    /** Connects to the TV, or gives null when that doesn't work. */
    suspend fun connect(tv: CastTv): TvLink? {
        val route = castRoutes().firstOrNull { it.id == tv.id } ?: return null
        val session =
            withTimeoutOrNull(CONNECT_MS) {
                suspendCancellableCoroutine { continuation ->
                    waiting = { session ->
                        waiting = null
                        if (continuation.isActive) continuation.resume(session)
                    }
                    continuation.invokeOnCancellation { waiting = null }
                    route.select()
                }
            }
        val client = session?.remoteMediaClient
        if (client == null) {
            disconnect()
            return null
        }
        return Link(tv, session, client)
    }

    private fun disconnect() {
        cast?.sessionManager?.endCurrentSession(true)
        if (!router.selectedRoute.isDefault) router.unselect(MediaRouter.UNSELECT_REASON_STOPPED)
    }

    private inner class Link(
        private val tv: CastTv,
        private val session: CastSession,
        private val client: RemoteMediaClient,
    ) : TvLink {
        override val name = tv.name
        override val address = tv.address

        private val _status = MutableStateFlow(PlayStatus())
        override val status = _status.asStateFlow()
        private var watching: Job? = null
        private var expectedMs = 0L

        override fun load(video: TvVideo, positionMs: Long) {
            watching?.cancel()
            expectedMs = video.durationMs
            _status.value =
                PlayStatus(positionMs, video.durationMs, playing = true, waiting = true)
            val about =
                MediaMetadata(MediaMetadata.MEDIA_TYPE_MOVIE).apply {
                    putString(MediaMetadata.KEY_TITLE, video.title)
                    putString(MediaMetadata.KEY_SUBTITLE, video.channel)
                    video.picture?.let { addImage(WebImage(Uri.parse(it))) }
                }
            val media =
                MediaInfo.Builder(video.url)
                    .setStreamType(MediaInfo.STREAM_TYPE_BUFFERED)
                    .setContentType(video.type)
                    .setMetadata(about)
                    .setStreamDuration(video.durationMs)
            if (video.subtitles != null) {
                media.setMediaTracks(
                    listOf(
                        MediaTrack.Builder(SUBTITLES, MediaTrack.TYPE_TEXT)
                            .setSubtype(MediaTrack.SUBTYPE_SUBTITLES)
                            .setContentId(video.subtitles)
                            .setContentType("text/vtt")
                            .setLanguage(video.subtitlesLanguage)
                            .build()
                    )
                )
            }
            val request =
                MediaLoadRequestData.Builder()
                    .setMediaInfo(media.build())
                    .setAutoplay(true)
                    .setCurrentTime(positionMs)
            if (video.subtitles != null) request.setActiveTrackIds(longArrayOf(SUBTITLES))
            client.load(request.build()).setResultCallback { result ->
                if (!result.status.isSuccess) {
                    Log.w(TAG, "${tv.name} doesn't play it: ${result.status}")
                    fail()
                }
            }
            watching = scope.launch { watch() }
        }

        private fun fail() {
            watching?.cancel()
            _status.value = _status.value.copy(playing = false, waiting = false, failed = true)
        }

        private suspend fun watch() {
            var started = false
            while (true) {
                delay(500)
                val state = client.playerState
                if (state == MediaStatus.PLAYER_STATE_PLAYING) started = true
                when (state) {
                    MediaStatus.PLAYER_STATE_IDLE -> {
                        when (client.idleReason) {
                            MediaStatus.IDLE_REASON_ERROR -> return fail()
                            MediaStatus.IDLE_REASON_FINISHED -> if (started) {
                                _status.value =
                                    _status.value.let {
                                        it.copy(
                                            positionMs = it.durationMs,
                                            playing = false,
                                            waiting = false,
                                            ended = true,
                                        )
                                    }
                                return
                            }
                        }
                    }
                    MediaStatus.PLAYER_STATE_UNKNOWN -> Unit
                    else -> if (started || state == MediaStatus.PLAYER_STATE_PAUSED) {
                        _status.value =
                            PlayStatus(
                                positionMs = client.approximateStreamPosition,
                                durationMs =
                                    client.streamDuration.takeIf { it > 0 } ?: expectedMs,
                                playing = state != MediaStatus.PLAYER_STATE_PAUSED,
                                waiting = state != MediaStatus.PLAYER_STATE_PLAYING &&
                                    state != MediaStatus.PLAYER_STATE_PAUSED,
                            )
                    }
                }
            }
        }

        override fun play() {
            client.play()
        }

        override fun pause() {
            client.pause()
        }

        override fun seek(positionMs: Long) {
            _status.value = _status.value.copy(positionMs = positionMs)
            client.seek(MediaSeekOptions.Builder().setPosition(positionMs).build())
        }

        override fun changeVolume(louder: Boolean) {
            try {
                val volume = session.volume + if (louder) 0.05 else -0.05
                session.volume = volume.coerceIn(0.0, 1.0)
            } catch (e: Exception) {
                Log.w(TAG, "The volume can't be changed", e)
            }
        }

        override fun close() {
            watching?.cancel()
            disconnect()
        }
    }

    private companion object {
        const val TAG = "GoogleCast"
        const val CONNECT_MS = 25_000L
        const val SUBTITLES = 1L
    }
}
