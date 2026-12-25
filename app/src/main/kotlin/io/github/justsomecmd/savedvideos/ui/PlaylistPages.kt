package io.github.justsomecmd.savedvideos.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.justsomecmd.savedvideos.R
import io.github.justsomecmd.savedvideos.library.Library
import io.github.justsomecmd.savedvideos.library.MyPlaylist
import io.github.justsomecmd.savedvideos.library.MyPlaylists
import io.github.justsomecmd.savedvideos.library.Playlist
import io.github.justsomecmd.savedvideos.library.PlaylistKey
import io.github.justsomecmd.savedvideos.library.Video
import io.github.justsomecmd.savedvideos.library.WatchHistory
import io.github.justsomecmd.savedvideos.library.Watched

@Composable
fun nameOf(playlist: MyPlaylist): String = playlist.name ?: stringResource(R.string.watch_later)

/** One of a channel's playlists, in its list of them. */
@Composable
fun PlaylistCard(library: Library, playlist: Playlist, onClick: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick)
                .padding(vertical = 4.dp),
    ) {
        Picture(
            library,
            playlist.videos.first().picture,
            Modifier.width(150.dp).aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium),
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Quiet(videoCount(playlist.videos.size))
        }
    }
}

/** One of the playlists made in the app, on the first page. */
@Composable
fun MyPlaylistCard(library: Library, playlist: MyPlaylist, onClick: () -> Unit) {
    Column(
        modifier =
            Modifier.width(200.dp)
                .clip(MaterialTheme.shapes.medium)
                .clickable(onClick = onClick)
    ) {
        Picture(
            library,
            playlist.videos.firstOrNull()?.picture,
            Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(MaterialTheme.shapes.medium),
        )
        Column(modifier = Modifier.padding(start = 4.dp, end = 4.dp, top = 8.dp, bottom = 8.dp)) {
            Text(
                text = nameOf(playlist),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Quiet(videoCount(playlist.videos.size))
        }
    }
}

/**
 * A playlist's videos, played one after the other from any of them. With [mine] it's one made in
 * the app, which can be changed: that's behind a menu, so nothing moves or goes by accident.
 */
@Composable
fun PlaylistPage(
    name: String,
    videos: List<Video>,
    key: PlaylistKey,
    library: Library,
    history: WatchHistory,
    mine: MyPlaylists?,
    onPlay: (List<Video>, PlaylistKey?) -> Unit,
    onBack: () -> Unit,
) {
    val watched = watchedById(history)
    var editing by rememberSaveable { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }

    Column {
        PageBar(title = name, onBack = onBack) {
            if (mine != null && editing) {
                TextButton(onClick = { editing = false }) { Text(stringResource(R.string.done)) }
            } else if (mine != null) {
                PlaylistMenu(
                    canRename = key.id != MyPlaylists.LATER,
                    hasVideos = videos.isNotEmpty(),
                    onEdit = { editing = true },
                    onRename = { renaming = true },
                    onDelete = { deleting = true },
                )
            }
        }
        if (videos.isEmpty()) {
            Text(
                text = stringResource(R.string.playlist_empty),
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(Edge),
            )
        } else if (mine != null && editing) {
            EditList(library, videos, key.id, mine)
        } else {
            LazyColumn(contentPadding = listPadding(), modifier = Modifier.fillMaxSize()) {
                item(key = "play") {
                    PlayButtons(
                        onPlay = { onPlay(videos, key) },
                        onShuffle = { onPlay(videos.shuffled(), key) },
                    )
                }
                item(key = "count") {
                    Quiet(videoCount(videos.size), Modifier.padding(vertical = 10.dp))
                }
                itemsIndexed(videos, contentType = { _, _ -> "video" }) { index, video ->
                    VideoRow(library, video, watched[video.id]) { onPlay(videos.drop(index), key) }
                }
            }
        }
    }
    if (mine != null && renaming) {
        NameDialog(
            title = stringResource(R.string.rename_playlist),
            name = name,
            onName = { mine.rename(key.id, it) },
            onDone = { renaming = false },
        )
    }
    if (mine != null && deleting) {
        AlertDialog(
            onDismissRequest = { deleting = false },
            title = { Text(stringResource(R.string.delete_question, name)) },
            text = {
                Text(
                    text = stringResource(R.string.delete_text),
                    style = MaterialTheme.typography.bodyLarge,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleting = false
                        onBack()
                        mine.delete(key.id)
                    }
                ) {
                    Text(stringResource(R.string.delete))
                }
            },
            dismissButton = {
                TextButton(onClick = { deleting = false }) { Text(stringResource(R.string.cancel)) }
            },
        )
    }
}

@Composable
private fun listPadding() =
    PaddingValues(
        start = Edge,
        end = Edge,
        bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + 24.dp,
    )

@Composable
private fun PlayButtons(onPlay: () -> Unit, onShuffle: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Button(onClick = onPlay, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
            Glyph(R.drawable.ic_play_filled, null, Modifier.padding(end = 10.dp))
            Text(stringResource(R.string.play_all))
        }
        FilledTonalButton(onClick = onShuffle, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
            Glyph(R.drawable.ic_shuffle, null, Modifier.padding(end = 10.dp))
            Text(stringResource(R.string.shuffle))
        }
    }
}

/** A video on one line, with its picture at the side. */
@Composable
fun VideoRow(library: Library, video: Video, watched: Watched?, onClick: () -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .opens(video, onClick)
                .padding(vertical = 6.dp),
    ) {
        VideoPicture(library, video, watched, Modifier.width(150.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = video.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Quiet(aboutVideo(video), maxLines = 2)
        }
    }
}

@Composable
private fun PlaylistMenu(
    canRename: Boolean,
    hasVideos: Boolean,
    onEdit: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }

    @Composable
    fun Choice(icon: Int, label: Int, onClick: () -> Unit) {
        DropdownMenuItem(
            leadingIcon = { Glyph(icon, null) },
            text = { Text(stringResource(label), style = MaterialTheme.typography.bodyLarge) },
            onClick = {
                open = false
                onClick()
            },
            modifier = Modifier.heightIn(min = 56.dp),
        )
    }
    Box {
        IconButton(onClick = { open = true }) {
            Glyph(R.drawable.ic_more_vertical, stringResource(R.string.playlist_menu))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            if (hasVideos) Choice(R.drawable.ic_grip, R.string.edit_playlist, onEdit)
            if (canRename) Choice(R.drawable.ic_pencil, R.string.rename_playlist, onRename)
            Choice(R.drawable.ic_trash, R.string.delete_playlist, onDelete)
        }
    }
}

/** The videos with a handle to drag them by, and a button to take them out. */
@Composable
private fun EditList(library: Library, videos: List<Video>, id: String, mine: MyPlaylists) {
    val list = rememberLazyListState()
    val reorder =
        rememberLazyReorderState(list, videos.map { it.id }) { _, order -> mine.reorder(id, order) }
    val byId = videos.associateBy { it.id }
    LazyColumn(state = list, contentPadding = listPadding(), modifier = Modifier.fillMaxSize()) {
        items(reorder.order.mapNotNull(byId::get), key = { it.id }) { video ->
            ReorderableItem(reorder, video.id) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(56.dp).reorderHandle(reorder, video.id),
                    ) {
                        Glyph(R.drawable.ic_grip, stringResource(R.string.move))
                    }
                    Picture(
                        library,
                        video.picture,
                        Modifier.width(96.dp)
                            .aspectRatio(16f / 9f)
                            .clip(MaterialTheme.shapes.medium),
                    )
                    Text(
                        text = video.title,
                        style = MaterialTheme.typography.bodyMedium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(start = 12.dp),
                    )
                    IconButton(
                        onClick = { mine.set(id, video, inside = false) },
                        modifier = Modifier.size(56.dp),
                    ) {
                        Glyph(R.drawable.ic_x, stringResource(R.string.remove))
                    }
                }
            }
        }
    }
}

/**
 * The playlists made in the app, ticked where [video] is in them. With [onWatched] it also has
 * whether the video was watched, which is then [watched].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SaveSheet(
    video: Video,
    playlists: List<MyPlaylist>,
    mine: MyPlaylists,
    watched: Boolean,
    onWatched: ((Boolean) -> Unit)?,
    onDone: () -> Unit,
) {
    var naming by remember { mutableStateOf(false) }
    ModalBottomSheet(
        onDismissRequest = onDone,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier =
                Modifier.verticalScroll(rememberScrollState())
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
        ) {
            if (onWatched != null) {
                Text(
                    text = video.title,
                    style = MaterialTheme.typography.headlineSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                Tick(stringResource(R.string.watched), watched, onWatched)
                Text(
                    text = stringResource(R.string.save_to_playlist),
                    style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                )
            } else {
                Text(
                    text = stringResource(R.string.save_to_playlist),
                    style = MaterialTheme.typography.headlineSmall,
                )
                Quiet(video.title, Modifier.padding(top = 4.dp, bottom = 8.dp), maxLines = 1)
            }
            val later =
                playlists.firstOrNull { it.isLater } ?: MyPlaylist(MyPlaylists.LATER, null)
            // In a set order, as the one ticked would jump to the front under the finger
            val shown =
                listOf(later) + playlists.filter { !it.isLater }.sortedBy { it.name?.lowercase() }
            shown.forEach { playlist ->
                Tick(nameOf(playlist), video in playlist) { mine.set(playlist.id, video, it) }
            }
            TextButton(
                onClick = { naming = true },
                modifier = Modifier.heightIn(min = 56.dp),
            ) {
                Glyph(R.drawable.ic_plus, null, Modifier.padding(end = 10.dp))
                Text(stringResource(R.string.new_playlist))
            }
            BigButton(stringResource(R.string.done), onDone)
        }
    }
    if (naming) {
        NameDialog(
            title = stringResource(R.string.new_playlist),
            onName = { mine.create(it, video) },
            onDone = { naming = false },
        )
    }
}

/** Something that's so or not, on a line that's easy to hit. */
@Composable
private fun Tick(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        modifier =
            Modifier.fillMaxWidth()
                .clip(MaterialTheme.shapes.medium)
                .toggleable(value = on, role = Role.Checkbox, onValueChange = onChange)
                .heightIn(min = 60.dp)
                .padding(horizontal = 4.dp),
    ) {
        Checkbox(checked = on, onCheckedChange = null)
        Text(
            text = label,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
fun NameDialog(
    title: String,
    onName: (String) -> Unit,
    onDone: () -> Unit,
    name: String = "",
) {
    var text by rememberSaveable { mutableStateOf(name) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    val save = {
        if (text.isNotBlank()) {
            onName(text)
            onDone()
        }
    }
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                label = { Text(stringResource(R.string.playlist_name)) },
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyLarge,
                keyboardOptions =
                    KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Done,
                    ),
                keyboardActions = KeyboardActions(onDone = { save() }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
        },
        confirmButton = {
            TextButton(onClick = save, enabled = text.isNotBlank()) {
                Text(stringResource(R.string.save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDone) { Text(stringResource(R.string.cancel)) }
        },
    )
}
