package io.github.justsomecmd.savedvideos.tv

import java.net.InetAddress
import kotlinx.coroutines.flow.StateFlow

/** How playing goes, on the phone or on a TV. */
data class PlayStatus(
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    /** It plays, or is about to. */
    val playing: Boolean = false,
    /** Nothing to see yet: it's still loading. */
    val waiting: Boolean = false,
    val ended: Boolean = false,
    val failed: Boolean = false,
)

/** What a TV is given to play. */
data class TvVideo(
    val url: String,
    val type: String,
    val title: String,
    val channel: String,
    val picture: String?,
    val durationMs: Long,
    val subtitles: String?,
    val subtitlesLanguage: String?,
)

/** A TV that's connected. Called on the main thread. */
interface TvLink {
    val name: String

    /** Where the TV is, to know which of the phone's own addresses it can reach. */
    val address: InetAddress?
    val status: StateFlow<PlayStatus>

    fun load(video: TvVideo, positionMs: Long)

    fun play()

    fun pause()

    fun seek(positionMs: Long)

    fun changeVolume(louder: Boolean)

    /** Stops what plays and lets go of the TV. */
    fun close()
}
