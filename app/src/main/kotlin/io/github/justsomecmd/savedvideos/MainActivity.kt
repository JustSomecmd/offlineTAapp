package io.github.justsomecmd.savedvideos

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import io.github.justsomecmd.savedvideos.library.LibraryState
import io.github.justsomecmd.savedvideos.ui.Dutch
import io.github.justsomecmd.savedvideos.ui.SavedVideosTheme
import io.github.justsomecmd.savedvideos.ui.SavedVideosUi

class MainActivity : ComponentActivity() {
    private val app
        get() = application as SavedVideosApp

    /** What Android itself says in the app, such as for the text field, is in Dutch too. */
    override fun attachBaseContext(base: Context) {
        super.attachBaseContext(base)
        // Only the language: text size, dark mode and the rest go on following the phone, for which
        // the text size has to be unset
        applyOverrideConfiguration(
            Configuration().apply {
                fontScale = 0f
                setLocale(Dutch)
            }
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            SavedVideosTheme {
                SavedVideosUi(
                    app.library,
                    app.history,
                    app.playlists,
                    app.sharing,
                    app.playback,
                    app.tvs,
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // The drive may have been plugged in, or taken out, while the app was away
        if (app.library.state.value !is LibraryState.Loading) app.library.reload()
        app.sharing.look()
    }

    override fun onStop() {
        super.onStop()
        app.playback.hidden()
        app.sharing.flush()
    }

    /** The volume buttons change the TV's sound while it plays there. */
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val tv = app.playback.tv
        val louder =
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_UP -> true
                KeyEvent.KEYCODE_VOLUME_DOWN -> false
                else -> null
            }
        if (tv == null || louder == null) return super.dispatchKeyEvent(event)
        if (event.action == KeyEvent.ACTION_DOWN) tv.changeVolume(louder)
        return true
    }
}
