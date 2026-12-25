package io.github.justsomecmd.savedvideos.tv

import android.util.Log
import java.io.IOException
import java.net.InetAddress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Plays on a [DlnaTv]. These don't say what they do by themselves, so they're asked every second. */
class DlnaLink(private val tv: DlnaTv, private val scope: CoroutineScope) : TvLink {
    private val remote = DlnaRemote(tv)

    // One thing at a time, in order: many TVs trip over two at once
    private val turn = Mutex()
    private var watching: Job? = null

    override val name = tv.name
    override val address: InetAddress = tv.address

    private val _status = MutableStateFlow(PlayStatus())
    override val status = _status.asStateFlow()

    override fun load(video: TvVideo, positionMs: Long) {
        watching?.cancel()
        _status.value =
            PlayStatus(positionMs, video.durationMs, playing = true, waiting = true)
        watching = scope.launch(Dispatchers.IO) {
            try {
                turn.withLock {
                    // Refused by TVs that have nothing playing
                    attempt("stop") { remote.stop() }
                    remote.load(video.url, video.type, video.title, video.picture)
                    remote.play()
                }
                watch(video, positionMs)
            } catch (e: IOException) {
                Log.w(TAG, "${tv.name} doesn't play it", e)
                _status.update { it.copy(playing = false, waiting = false, failed = true) }
            }
        }
    }

    private suspend fun watch(video: TvVideo, startMs: Long) {
        // Skipped to only once it plays: most TVs refuse before that
        var skipTo = startMs.takeIf { it > 3_000 }
        var started = false
        var lost = 0
        val asked = System.currentTimeMillis()
        while (true) {
            delay(1_000)
            try {
                val (state, position) = turn.withLock { remote.state() to remote.position() }
                lost = 0
                when (state) {
                    "PLAYING",
                    "PAUSED_PLAYBACK" -> {
                        started = true
                        val skip = skipTo
                        if (skip != null && state == "PLAYING") {
                            skipTo = null
                            turn.withLock { attempt("seek") { remote.seek(skip) } }
                            continue
                        }
                        _status.update {
                            it.copy(
                                positionMs = position.positionMs,
                                durationMs =
                                    position.durationMs.takeIf { ms -> ms > 0 }
                                        ?: video.durationMs,
                                playing = state == "PLAYING",
                                waiting = false,
                            )
                        }
                    }
                    "STOPPED",
                    "NO_MEDIA_PRESENT" -> {
                        if (started) {
                            // At its end, or stopped with the TV's own remote
                            _status.update {
                                val atEnd = it.positionMs >= it.durationMs - 10_000
                                it.copy(
                                    positionMs = if (atEnd) it.durationMs else it.positionMs,
                                    playing = false,
                                    waiting = false,
                                    ended = atEnd,
                                )
                            }
                            return
                        }
                        if (System.currentTimeMillis() - asked > START_WAIT_MS) {
                            throw DlnaException("It never started")
                        }
                    }
                    else -> _status.update { it.copy(waiting = true) }
                }
            } catch (e: IOException) {
                // Busy, or turned off
                if (e is DlnaException && !started || ++lost >= 10) throw e
            }
        }
    }

    private inline fun attempt(what: String, action: () -> Unit) {
        try {
            action()
        } catch (e: IOException) {
            Log.i(TAG, "${tv.name} refused to $what: ${e.message}")
        }
    }

    private fun tell(what: String, action: () -> Unit) {
        scope.launch(Dispatchers.IO) { turn.withLock { attempt(what, action) } }
    }

    override fun play() {
        _status.update { it.copy(playing = true) }
        tell("play") { remote.play() }
    }

    override fun pause() {
        _status.update { it.copy(playing = false) }
        tell("pause") { remote.pause() }
    }

    override fun seek(positionMs: Long) {
        _status.update { it.copy(positionMs = positionMs) }
        tell("seek") { remote.seek(positionMs) }
    }

    override fun changeVolume(louder: Boolean) = tell("change the volume") {
        remote.volume()?.let { remote.setVolume(it + if (louder) 4 else -4) }
    }

    override fun close() {
        watching?.cancel()
        _status.update { it.copy(playing = false) }
        tell("stop") { remote.stop() }
    }

    private companion object {
        const val TAG = "DlnaLink"
        const val START_WAIT_MS = 20_000L
    }
}
