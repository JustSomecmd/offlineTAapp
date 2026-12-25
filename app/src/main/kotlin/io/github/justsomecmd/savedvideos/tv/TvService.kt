package io.github.justsomecmd.savedvideos.tv

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.media.MediaMetadata
import android.media.VolumeProvider
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.net.wifi.WifiManager
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.content.ContextCompat
import io.github.justsomecmd.savedvideos.MainActivity
import io.github.justsomecmd.savedvideos.R
import io.github.justsomecmd.savedvideos.SavedVideosApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Runs while a video plays on a TV: it keeps the phone giving the TV its video with the screen off,
 * and puts pause and the TV's volume on the lock screen.
 */
class TvService : Service() {
    private val scope = CoroutineScope(Dispatchers.Main.immediate)
    private lateinit var session: MediaSession
    private var awake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private var shown: Any? = null

    private val playback
        get() = (application as SavedVideosApp).playback

    private val tvs
        get() = (application as SavedVideosApp).tvs

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(
                NotificationChannel(
                    CHANNEL,
                    getString(R.string.playing_on_tv),
                    NotificationManager.IMPORTANCE_LOW,
                )
            )
        session = MediaSession(this, "tv")
        session.setCallback(
            object : MediaSession.Callback() {
                override fun onPlay() = resume(true)

                override fun onPause() = resume(false)

                override fun onStop() = tvs.disconnect()

                override fun onSeekTo(pos: Long) = playback.seek(pos)
            }
        )
        session.setPlaybackToRemote(
            object : VolumeProvider(VOLUME_CONTROL_RELATIVE, 0, 0) {
                override fun onAdjustVolume(direction: Int) {
                    if (direction != 0) playback.tv?.changeVolume(louder = direction > 0)
                }
            }
        )
        session.isActive = true
        show()
        val power = getSystemService(PowerManager::class.java)
        awake =
            power.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "savedvideos:tv").apply {
                setReferenceCounted(false)
            }
        @Suppress("DEPRECATION")
        val fast =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                WifiManager.WIFI_MODE_FULL_LOW_LATENCY
            } else WifiManager.WIFI_MODE_FULL_HIGH_PERF
        wifi =
            getSystemService(WifiManager::class.java)
                .createWifiLock(fast, "savedvideos:tv")
                .apply {
                    setReferenceCounted(false)
                    acquire()
                }
        scope.launch {
            while (true) {
                // Renewed while it plays, so it can't stay on should this ever get stuck
                if (playback.status.value.playing) awake?.acquire(AWAKE_MS) else awake?.release()
                show()
                delay(1_000)
            }
        }
    }

    private fun resume(play: Boolean) {
        if (playback.status.value.playing != play) playback.playOrPause()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            TOGGLE -> playback.playOrPause()
            STOP -> tvs.disconnect()
        }
        show()
        return START_NOT_STICKY
    }

    private fun show() {
        val status = playback.status.value
        val video = playback.video
        val tv = playback.tv?.name.orEmpty()
        session.setPlaybackState(
            PlaybackState.Builder()
                .setActions(
                    PlaybackState.ACTION_PLAY_PAUSE or
                        PlaybackState.ACTION_PLAY or
                        PlaybackState.ACTION_PAUSE or
                        PlaybackState.ACTION_STOP or
                        PlaybackState.ACTION_SEEK_TO
                )
                .setState(
                    if (status.playing) PlaybackState.STATE_PLAYING else PlaybackState.STATE_PAUSED,
                    status.positionMs,
                    if (status.playing) 1f else 0f,
                )
                .build()
        )
        // The notification itself only when it says something else
        val now = listOf(video?.id, tv, status.playing, status.durationMs)
        if (now == shown) return
        shown = now
        session.setMetadata(
            MediaMetadata.Builder()
                .putString(MediaMetadata.METADATA_KEY_TITLE, video?.title)
                .putString(MediaMetadata.METADATA_KEY_ARTIST, video?.channelName)
                .putLong(MediaMetadata.METADATA_KEY_DURATION, status.durationMs)
                .build()
        )
        val notification =
            Notification.Builder(this, CHANNEL)
                .setSmallIcon(R.drawable.ic_tv)
                .setContentTitle(video?.title ?: getString(R.string.app_name))
                .setContentText(getString(R.string.playing_on, tv))
                .setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PUBLIC)
                .setContentIntent(
                    PendingIntent.getActivity(
                        this,
                        0,
                        Intent(this, MainActivity::class.java),
                        PendingIntent.FLAG_IMMUTABLE,
                    )
                )
                .addAction(
                    if (status.playing) {
                        action(R.drawable.ic_pause_filled, R.string.pause, TOGGLE)
                    } else action(R.drawable.ic_play_filled, R.string.play, TOGGLE)
                )
                .addAction(action(R.drawable.ic_x, R.string.stop_on_tv, STOP))
                .setStyle(
                    Notification.MediaStyle()
                        .setMediaSession(session.sessionToken)
                        .setShowActionsInCompactView(0, 1)
                )
                .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
            )
        } else startForeground(NOTIFICATION, notification)
    }

    private fun action(icon: Int, label: Int, action: String): Notification.Action =
        Notification.Action.Builder(
                android.graphics.drawable.Icon.createWithResource(this, icon),
                getString(label),
                PendingIntent.getService(
                    this,
                    0,
                    Intent(this, TvService::class.java).setAction(action),
                    PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            .build()

    override fun onDestroy() {
        scope.cancel()
        awake?.release()
        wifi?.release()
        session.release()
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "tv"
        private const val NOTIFICATION = 1
        private const val TOGGLE = "toggle"
        private const val STOP = "stop"
        private const val AWAKE_MS = 60_000L

        fun start(context: Context) =
            ContextCompat.startForegroundService(context, Intent(context, TvService::class.java))

        fun stop(context: Context) {
            context.stopService(Intent(context, TvService::class.java))
        }
    }
}
