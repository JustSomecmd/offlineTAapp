package io.github.justsomecmd.savedvideos.ui

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.justsomecmd.savedvideos.R
import io.github.justsomecmd.savedvideos.library.Channel
import io.github.justsomecmd.savedvideos.library.Library
import io.github.justsomecmd.savedvideos.library.MyPlaylist
import io.github.justsomecmd.savedvideos.library.Playlist
import io.github.justsomecmd.savedvideos.library.PlaylistKey
import io.github.justsomecmd.savedvideos.library.Video
import io.github.justsomecmd.savedvideos.library.VideoKind
import io.github.justsomecmd.savedvideos.library.WatchHistory
import io.github.justsomecmd.savedvideos.library.Watched
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The list from [video] on, to play it and go on with what comes after it. */
private fun List<Video>.startingAt(video: Video): List<Video> = dropWhile { it.id != video.id }

internal val Edge = 16.dp

@Composable
private fun PageGrid(modifier: Modifier = Modifier, content: LazyGridScope.() -> Unit) {
    LazyVerticalGrid(
        columns = GridCells.Adaptive(minSize = 300.dp),
        contentPadding =
            PaddingValues(
                start = Edge,
                end = Edge,
                bottom =
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier.fillMaxSize(),
        content = content,
    )
}

private fun LazyGridScope.wide(key: String, content: @Composable () -> Unit) =
    item(key = key, span = { GridItemSpan(maxLineSpan) }) { content() }

@Composable
fun HomePage(
    channels: List<Channel>,
    library: Library,
    history: WatchHistory,
    onChannel: (Channel) -> Unit,
    myPlaylists: List<MyPlaylist>,
    onContinue: (Watched) -> Unit,
    onPlaylist: (MyPlaylist) -> Unit,
    onNewPlaylist: () -> Unit,
    onSearch: () -> Unit,
    onPickFolder: () -> Unit,
) {
    val watched by history.all.collectAsStateWithLifecycle()
    val here = remember(channels) { channels.map { it.id }.toSet() }
    val started =
        remember(watched, here) {
            watched.filter { !it.finished && it.video.channelId in here }.take(20)
        }
    var settings by remember { mutableStateOf(false) }

    PageGrid(modifier = Modifier.statusBarsPadding()) {
        wide("title") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                IconButton(onClick = onSearch) {
                    Glyph(R.drawable.ic_search, stringResource(R.string.search))
                }
                IconButton(onClick = { settings = true }) {
                    Glyph(R.drawable.ic_settings, stringResource(R.string.settings))
                }
            }
        }
        if (started.isNotEmpty()) {
            wide("started") {
                Column {
                    Heading(stringResource(R.string.continue_watching))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(started, key = { it.video.id }) { item ->
                            VideoCard(
                                library = library,
                                video = item.video,
                                watched = item,
                                onClick = { onContinue(item) },
                                modifier = Modifier.width(260.dp),
                                showChannel = true,
                            )
                        }
                    }
                }
            }
        }
        if (myPlaylists.isNotEmpty()) {
            wide("playlists") {
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Heading(stringResource(R.string.my_playlists), Modifier.weight(1f))
                        IconButton(onClick = onNewPlaylist) {
                            Glyph(R.drawable.ic_plus, stringResource(R.string.new_playlist))
                        }
                    }
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        items(myPlaylists, key = { it.id }) { playlist ->
                            MyPlaylistCard(library, playlist, onClick = { onPlaylist(playlist) })
                        }
                    }
                }
            }
        }
        if (started.isNotEmpty() || myPlaylists.isNotEmpty()) {
            wide("channels") { Heading(stringResource(R.string.channels)) }
        }
        items(channels, key = { it.id }) { channel ->
            ChannelCard(library, channel, onClick = { onChannel(channel) })
        }
    }

    if (settings) {
        AlertDialog(
            onDismissRequest = { settings = false },
            title = { Text(stringResource(R.string.settings)) },
            text = {
                Text(
                    text = stringResource(R.string.settings_folder),
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        settings = false
                        onPickFolder()
                    }
                ) {
                    Text(stringResource(R.string.pick_another))
                }
            },
            dismissButton = {
                TextButton(onClick = { settings = false }) {
                    Text(stringResource(R.string.close))
                }
            },
        )
    }
}

@Composable
private fun Heading(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleLarge,
        modifier = modifier.padding(top = 12.dp, bottom = 10.dp),
    )
}

@Composable
private fun ChannelCard(library: Library, channel: Channel, onClick: () -> Unit) {
    // An export that was stopped doesn't say how many there are, so they're counted
    val count by
        produceState(channel.videoCount, channel) {
            if (value == 0) value = library.videos(channel).size
        }
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainer,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            RoundPicture(library, channel.picture, channel.name)
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = channel.name,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (count > 0) Quiet(videoCount(count))
            }
        }
    }
}

private enum class Part(val label: Int) {
    VIDEOS(R.string.videos),
    SHORTS(R.string.shorts),
    STREAMS(R.string.streams),
    PLAYLISTS(R.string.playlists),
}

private enum class Order(val label: Int) {
    NEWEST(R.string.newest),
    OLDEST(R.string.oldest),
    POPULAR(R.string.popular),
}

@Composable
fun ChannelPage(
    channel: Channel,
    library: Library,
    history: WatchHistory,
    onPlay: (List<Video>, PlaylistKey?) -> Unit,
    onPlaylist: (Playlist) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
) {
    val all by
        produceState<List<Video>?>(null, channel) { value = library.videos(channel) }
    val playlists by
        produceState(emptyList<Playlist>(), channel) { value = library.playlists(channel) }
    val watched = watchedById(history)
    var picked by rememberSaveable { mutableStateOf<Part?>(null) }
    var order by rememberSaveable { mutableStateOf(Order.NEWEST) }

    Column {
        PageBar(title = channel.name, onBack = onBack) {
            IconButton(onClick = onSearch) {
                Glyph(R.drawable.ic_search, stringResource(R.string.search))
            }
        }
        val videos = all
        if (videos == null) {
            Loading(Modifier.fillMaxSize())
            return@Column
        }
        // Only what the channel has, so most show no choice at all
        val parts =
            remember(videos, playlists) {
                val kinds = videos.map { it.kind }.toSet()
                buildList {
                    if (VideoKind.VIDEO in kinds) add(Part.VIDEOS)
                    if (VideoKind.SHORT in kinds) add(Part.SHORTS)
                    if (VideoKind.STREAM in kinds) add(Part.STREAMS)
                    if (playlists.isNotEmpty()) add(Part.PLAYLISTS)
                }
            }
        val part = picked?.takeIf { it in parts } ?: parts.firstOrNull() ?: Part.VIDEOS
        val shown =
            remember(videos, part, order) {
                val kind =
                    when (part) {
                        Part.SHORTS -> VideoKind.SHORT
                        Part.STREAMS -> VideoKind.STREAM
                        else -> VideoKind.VIDEO
                    }
                val some = videos.filter { it.kind == kind }
                when (order) {
                    Order.NEWEST -> some
                    Order.OLDEST -> some.reversed()
                    Order.POPULAR -> some.sortedByDescending { it.views ?: 0L }
                }
            }
        PageGrid {
            if (channel.banner != null) {
                wide("banner") {
                    Picture(
                        library,
                        channel.banner,
                        Modifier.fillMaxWidth()
                            .aspectRatio(BANNER)
                            .clip(MaterialTheme.shapes.medium),
                    )
                }
            }
            if (parts.size > 1) {
                wide("parts") {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        parts.forEach {
                            FilterChip(
                                selected = it == part,
                                onClick = { picked = it },
                                label = {
                                    Text(
                                        text = stringResource(it.label),
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.padding(vertical = 10.dp),
                                    )
                                },
                            )
                        }
                    }
                }
            }
            if (part == Part.PLAYLISTS) {
                items(playlists, key = { "playlist:" + it.id }) { playlist ->
                    PlaylistCard(library, playlist, onClick = { onPlaylist(playlist) })
                }
                return@PageGrid
            }
            wide("order") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Quiet(videoCount(shown.size), Modifier.weight(1f))
                    OrderPicker(order, onPick = { order = it })
                }
            }
            items(shown, key = { it.id }, contentType = { "video" }) { video ->
                VideoCard(library, video, watched[video.id], onClick = { onPlay(shown.startingAt(video), null) })
            }
        }
    }
}

// As wide as YouTube's banners are on a phone
private const val BANNER = 3.6f

@Composable
private fun OrderPicker(order: Order, onPick: (Order) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        TextButton(onClick = { open = true }) {
            Text(stringResource(order.label))
            Glyph(R.drawable.ic_chevron_down, null, Modifier.padding(start = 6.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            Order.entries.forEach {
                DropdownMenuItem(
                    text = {
                        Text(stringResource(it.label), style = MaterialTheme.typography.bodyLarge)
                    },
                    onClick = {
                        open = false
                        onPick(it)
                    },
                    trailingIcon = {
                        if (it == order) Glyph(R.drawable.ic_check, null)
                    },
                )
            }
        }
    }
}

@Composable
fun SearchPage(
    channel: Channel?,
    library: Library,
    history: WatchHistory,
    onPlay: (List<Video>, PlaylistKey?) -> Unit,
    onBack: () -> Unit,
) {
    var words by rememberSaveable { mutableStateOf("") }
    val watched = watchedById(history)
    val videos by
        produceState<List<Video>?>(null, channel) {
            value = if (channel != null) library.videos(channel) else library.allVideos()
        }
    val found by
        produceState<List<Video>?>(null, words, videos) {
            val all = videos
            val asked = words.trim().split(' ').filter { it.isNotEmpty() }
            value =
                if (all == null || asked.isEmpty()) null
                else
                    withContext(Dispatchers.Default) {
                        all.filter { video ->
                            asked.all {
                                video.title.contains(it, ignoreCase = true) ||
                                    video.channelName.contains(it, ignoreCase = true)
                            }
                        }
                    }
        }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    // Only as it opens, not on coming back to what was found
    var opened by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (!opened) focus.requestFocus()
        opened = true
    }

    Column {
        PageBar(
            title =
                if (channel != null) stringResource(R.string.search_channel, channel.name)
                else stringResource(R.string.search_all),
            onBack = onBack,
        )
        OutlinedTextField(
            value = words,
            onValueChange = { words = it },
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge,
            leadingIcon = { Glyph(R.drawable.ic_search, null) },
            trailingIcon = {
                if (words.isNotEmpty()) {
                    IconButton(onClick = { words = "" }) {
                        Glyph(R.drawable.ic_x, stringResource(R.string.clear))
                    }
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { keyboard?.hide() }),
            shape = MaterialTheme.shapes.large,
            modifier =
                Modifier.fillMaxWidth()
                    .padding(horizontal = Edge)
                    .padding(bottom = 12.dp)
                    .heightIn(min = 60.dp)
                    .focusRequester(focus),
        )
        val shown = found
        when {
            words.isNotBlank() && videos == null -> Loading(Modifier.fillMaxSize())
            shown == null -> Unit
            shown.isEmpty() ->
                Quiet(stringResource(R.string.search_nothing), Modifier.padding(horizontal = Edge))
            else ->
                PageGrid {
                    items(shown, key = { it.id }, contentType = { "video" }) { video ->
                        VideoCard(
                            library,
                            video,
                            watched[video.id],
                            onClick = {
                                keyboard?.hide()
                                onPlay(shown.startingAt(video), null)
                            },
                            showChannel = channel == null,
                        )
                    }
                }
        }
    }
}

@Composable
fun watchedById(history: WatchHistory): Map<String, Watched> {
    val all by history.all.collectAsStateWithLifecycle()
    return remember(all) { all.associateBy { it.video.id } }
}
