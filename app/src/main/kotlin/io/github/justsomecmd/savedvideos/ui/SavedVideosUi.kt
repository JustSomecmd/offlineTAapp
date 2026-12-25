package io.github.justsomecmd.savedvideos.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.justsomecmd.savedvideos.Playback
import io.github.justsomecmd.savedvideos.R
import io.github.justsomecmd.savedvideos.library.Library
import io.github.justsomecmd.savedvideos.library.LibraryState
import io.github.justsomecmd.savedvideos.library.MyPlaylists
import io.github.justsomecmd.savedvideos.library.Playlist
import io.github.justsomecmd.savedvideos.library.PlaylistKey
import io.github.justsomecmd.savedvideos.library.Sharing
import io.github.justsomecmd.savedvideos.library.Video
import io.github.justsomecmd.savedvideos.library.WatchHistory
import io.github.justsomecmd.savedvideos.library.Watched
import io.github.justsomecmd.savedvideos.tv.Tvs
import kotlinx.coroutines.launch

/** The pages, each on top of the one it was opened from. */
sealed interface Page {
    data object Home : Page

    data class OfChannel(val channelId: String) : Page

    /** One of a channel's. */
    data class OfPlaylist(val channelId: String, val playlist: Playlist) : Page

    /** One made in the app. */
    data class OfMine(val id: String) : Page

    /** In one channel, or everywhere. */
    data class Search(val channelId: String?) : Page

    data object Watching : Page
}

@Composable
fun SavedVideosUi(
    library: Library,
    history: WatchHistory,
    playlists: MyPlaylists,
    sharing: Sharing,
    playback: Playback,
    tvs: Tvs,
) {
    val state by library.state.collectAsStateWithLifecycle()
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
            tree?.let(library::choose)
        }
    val pick = { picker.launch(null) }
    // Android only lets the app write in a folder that was picked since it asks for that
    val pickToShare =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
            if (tree != null) {
                library.choose(tree)
                sharing.turn(true)
            }
        }
    val share: (Boolean) -> Unit = { on ->
        if (on && !library.canWrite()) pickToShare.launch(library.folder?.tree) else sharing.turn(on)
    }

    Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxSize()) {
        when (val now = state) {
            LibraryState.Loading -> Loading(Modifier.fillMaxSize())
            LibraryState.NoFolder ->
                Message(
                    icon = R.drawable.ic_folder,
                    title = stringResource(R.string.welcome_title),
                    text = stringResource(R.string.welcome_text),
                    button = stringResource(R.string.pick_folder),
                    onClick = pick,
                )
            LibraryState.NothingThere ->
                Message(
                    icon = R.drawable.ic_folder,
                    title = stringResource(R.string.nothing_there_title),
                    text = stringResource(R.string.nothing_there_text),
                    button = stringResource(R.string.pick_another),
                    onClick = pick,
                )
            LibraryState.Gone ->
                Message(
                    icon = R.drawable.ic_folder,
                    title = stringResource(R.string.gone_title),
                    text = stringResource(R.string.gone_text),
                    button = stringResource(R.string.try_again),
                    onClick = library::reload,
                    other = stringResource(R.string.pick_another),
                    onOther = pick,
                )
            is LibraryState.Ready -> 
                Pages(now, library, history, playlists, sharing, playback, tvs, share, pick)
        }
    }
}

@Composable
private fun Pages(
    state: LibraryState.Ready,
    library: Library,
    history: WatchHistory,
    playlists: MyPlaylists,
    sharing: Sharing,
    playback: Playback,
    tvs: Tvs,
    onShare: (Boolean) -> Unit,
    onPickFolder: () -> Unit,
) {
    val pages = remember { mutableStateListOf<Page>(Page.Home) }
    // Every page is found scrolled to where it was left
    val kept = rememberSaveableStateHolder()
    val page = pages.last()
    val back: () -> Unit = {
        if (pages.size > 1) {
            if (pages.last() is Page.Watching) playback.leave()
            kept.removeState(pages.size - 1)
            pages.removeAt(pages.lastIndex)
        }
    }
    val watch: (List<Video>, PlaylistKey?) -> Unit = { list, playlist ->
        playback.open(list, playlist)
        if (pages.last() !is Page.Watching) pages += Page.Watching
    }
    // Only with the videos of channels that are here
    val here = remember(state) { state.channels.map { it.id }.toSet() }
    val saved by playlists.all.collectAsStateWithLifecycle()
    val mine =
        remember(saved, here) {
            saved.map { list -> list.copy(videos = list.videos.filter { it.channelId in here }) }
        }
    var saving by remember { mutableStateOf<Video?>(null) }
    var held by remember { mutableStateOf<Video?>(null) }
    var settings by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val goOn: (Watched) -> Unit = { watched ->
        scope.launch {
            val key = watched.playlist
            val list =
                when {
                    key == null -> null
                    key.channelId == null -> mine.firstOrNull { it.id == key.id }?.videos
                    else ->
                        library
                            .channel(key.channelId)
                            ?.let { library.playlists(it) }
                            ?.firstOrNull { it.id == key.id }
                            ?.videos
                }
            val rest = list.orEmpty().dropWhile { it.id != watched.video.id }
            if (rest.isEmpty()) watch(listOf(watched.video), null) else watch(rest, key)
        }
    }
    BackHandler(enabled = pages.size > 1, onBack = back)

    CompositionLocalProvider(
        LocalSave provides { saving = it },
        LocalHold provides { held = it },
    ) {
        Column {
            Box(modifier = Modifier.weight(1f)) {
                kept.SaveableStateProvider(pages.size - 1) {
                    when (page) {
                        Page.Home ->
                            HomePage(
                                channels = state.channels,
                                library = library,
                                history = history,
                                onChannel = { pages += Page.OfChannel(it.id) },
                                // An empty Watch later has nothing to show
                                myPlaylists = mine.filter { !it.isLater || it.videos.isNotEmpty() },
                                onContinue = goOn,
                                onPlaylist = { pages += Page.OfMine(it.id) },
                                onNewPlaylist = { naming = true },
                                onSearch = { pages += Page.Search(null) },
                                onSettings = { settings = true },
                            )
                        is Page.OfChannel -> {
                            val channel = state.channels.firstOrNull { it.id == page.channelId }
                            if (channel != null) {
                                ChannelPage(
                                    channel = channel,
                                    library = library,
                                    history = history,
                                    onPlay = watch,
                                    onPlaylist = { pages += Page.OfPlaylist(channel.id, it) },
                                    onSearch = { pages += Page.Search(channel.id) },
                                    onBack = back,
                                )
                            }
                        }
                        is Page.OfPlaylist ->
                            PlaylistPage(
                                name = page.playlist.name,
                                videos = page.playlist.videos,
                                key = PlaylistKey(page.playlist.id, page.channelId),
                                library = library,
                                history = history,
                                mine = null,
                                onPlay = watch,
                                onBack = back,
                            )
                        is Page.OfMine -> {
                            val playlist = mine.firstOrNull { it.id == page.id }
                            if (playlist != null) {
                                PlaylistPage(
                                    name = nameOf(playlist),
                                    videos = playlist.videos,
                                    key = PlaylistKey(playlist.id),
                                    library = library,
                                    history = history,
                                    mine = playlists,
                                    onPlay = watch,
                                    onBack = back,
                                )
                            }
                        }
                        is Page.Search ->
                            SearchPage(
                                channel = state.channels.firstOrNull { it.id == page.channelId },
                                library = library,
                                history = history,
                                onPlay = watch,
                                onBack = back,
                            )
                        Page.Watching ->
                            WatchPage(playback, tvs, library, history, onPlay = watch, onBack = back)
                    }
                }
            }
            AnimatedVisibility(playback.tv != null && playback.video != null && page != Page.Watching) {
                TvBar(playback, onOpen = { pages += Page.Watching })
            }
        }
    }

    (held ?: saving)?.let { video ->
        val watched = watchedById(history)[video.id]?.seen == true
        val onWatched: (Boolean) -> Unit = { playback.mark(video, it) }
        SaveSheet(
            video = video,
            playlists = mine,
            mine = playlists,
            watched = watched,
            onWatched = onWatched.takeIf { held != null },
            onDone = {
                saving = null
                held = null
            },
        )
    }
    if (settings) {
        val on by sharing.on.collectAsStateWithLifecycle()
        val failed by sharing.failed.collectAsStateWithLifecycle()
        SettingsDialog(
            sharing = on,
            sharingFailed = failed,
            onSharing = onShare,
            onPickFolder = {
                settings = false
                onPickFolder()
            },
            onDone = { settings = false },
        )
    }
    if (naming) {
        NameDialog(
            title = stringResource(R.string.new_playlist),
            onName = { playlists.create(it) },
            onDone = { naming = false },
        )
    }
}

/** What plays on the TV, while looking around for something else. */
@Composable
private fun TvBar(playback: Playback, onOpen: () -> Unit) {
    val status by playback.status.collectAsStateWithLifecycle()
    Surface(color = MaterialTheme.colorScheme.primaryContainer) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            modifier =
                Modifier.fillMaxWidth()
                    .clickable(onClick = onOpen)
                    .navigationBarsPadding()
                    .padding(start = 18.dp, end = 10.dp, top = 8.dp, bottom = 8.dp),
        ) {
            Glyph(R.drawable.ic_tv, null)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = playback.video?.title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = stringResource(R.string.playing_on, playback.tv?.name.orEmpty()),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            IconButton(onClick = playback::playOrPause, modifier = Modifier.size(56.dp)) {
                if (status.playing) {
                    Glyph(
                        R.drawable.ic_pause_filled,
                        stringResource(R.string.pause),
                        Modifier.size(30.dp),
                    )
                } else {
                    Glyph(
                        R.drawable.ic_play_filled,
                        stringResource(R.string.play),
                        Modifier.size(30.dp),
                    )
                }
            }
        }
    }
}

/** A page that says one thing, with one thing to do about it. */
@Composable
private fun Message(
    icon: Int,
    title: String,
    text: String,
    button: String,
    onClick: () -> Unit,
    other: String? = null,
    onOther: () -> Unit = {},
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier =
            Modifier.fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(32.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier =
                Modifier.size(112.dp)
                    .background(
                        MaterialTheme.colorScheme.primaryContainer,
                        MaterialTheme.shapes.large,
                    ),
        ) {
            androidx.compose.material3.Icon(
                painter = androidx.compose.ui.res.painterResource(icon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.size(56.dp),
            )
        }
        Spacer(Modifier.height(28.dp))
        Text(
            text = title,
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier.widthIn(max = 480.dp),
        )
        Spacer(Modifier.height(32.dp))
        BigButton(button, onClick)
        if (other != null) {
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = onOther,
                modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 56.dp),
            ) {
                Text(other)
            }
        }
    }
}

@Composable
fun BigButton(text: String, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = Modifier.widthIn(max = 420.dp).fillMaxWidth().heightIn(min = 60.dp),
    ) {
        Text(text)
    }
}
