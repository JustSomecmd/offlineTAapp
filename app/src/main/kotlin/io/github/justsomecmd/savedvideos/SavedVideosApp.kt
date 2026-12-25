package io.github.justsomecmd.savedvideos

import android.app.Application
import io.github.justsomecmd.savedvideos.library.Library
import io.github.justsomecmd.savedvideos.library.MyPlaylists
import io.github.justsomecmd.savedvideos.library.WatchHistory
import io.github.justsomecmd.savedvideos.tv.Tvs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class SavedVideosApp : Application() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val library by lazy { Library(this, scope) }
    val history by lazy { WatchHistory(this) }
    val playlists by lazy { MyPlaylists(this) }
    val tvs by lazy { Tvs(this, scope) }
    val playback by lazy { Playback(this, library, history, tvs, scope) }
}
